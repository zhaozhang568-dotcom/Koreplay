package com.github.tvbox.osc.mobile.data.backup

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import androidx.annotation.WorkerThread
import androidx.room.RoomDatabase
import com.github.tvbox.osc.data.AppDataManager
import com.github.tvbox.osc.mobile.BuildConfig
import com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter
import com.github.tvbox.osc.util.LocalConfigSources
import com.orhanobut.hawk.DefaultHawkFacade
import com.orhanobut.hawk.HawkBuilder
import com.orhanobut.hawk.Hawk
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipEntry
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.concurrent.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

private const val LOCAL_CONFIG_GROUP = "local_configs"

data class BackupSummary(
    val createdAt: Long,
    val records: Int,
    val collections: Int,
    val cacheEntries: Int,
    val preferences: Int,
    val files: Int,
    val appVersion: String,
)

/** 使用逻辑快照备份，数据库始终由 Room 管理，恢复结束后由界面重启应用。 */
object LocalBackupManager {
    private val operationLock = ReentrantLock()
    // 备份内容格式标识保持不变，旧 .korebackup 与新 .yingshichebackup 都能恢复；只换文件名。
    private const val FORMAT = "koreplay.mobile.backup"
    private const val VERSION = 1
    private const val MAX_JSON_BYTES = 32L * 1024 * 1024
    private const val MAX_FILE_BYTES = 64L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
    private const val MAX_ARCHIVE_BYTES = 192L * 1024 * 1024
    private const val MAX_ENTRIES = 4096
    // The importer allows 32 nested directories below each package's UUID directory.
    private const val MAX_LOCAL_CONFIG_DEPTH = 32

    @WorkerThread
    fun export(context: Context, uri: Uri): BackupSummary = guarded("备份失败") {
        operationLock.withLock {
            withWorkspace(context) { workspace ->
                val archive = File(workspace, "export.yingshichebackup")
                val summary = exportToFile(BackupStore.create(context), archive)
                val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("无法写入所选备份文件")
                output.use { destination -> archive.inputStream().use { copyLimited(it, destination, MAX_ARCHIVE_BYTES) } }
                summary
            }
        }
    }

    @WorkerThread
    fun inspect(context: Context, uri: Uri): BackupSummary = guarded("无法读取备份") {
        operationLock.withLock {
            withWorkspace(context) { workspace ->
                val archive = copyDocument(context, uri, workspace)
                inspectFile(BackupStore.create(context), archive)
            }
        }
    }

    @WorkerThread
    fun restore(context: Context, uri: Uri): BackupSummary = guarded("恢复失败") {
        operationLock.withLock {
            withWorkspace(context) { workspace ->
                val archive = copyDocument(context, uri, workspace)
                restoreFile(BackupStore.create(context), archive).also {
                    runCatching { WebDavAutoBackup.onBackupRestored(context) }
                }
            }
        }
    }

    internal fun exportToFile(store: BackupStore, archive: File): BackupSummary = guarded("备份失败") {
        withWorkspace(store.context) { workspace ->
            // SAF reads can block. Complete linked-source snapshots outside the publication lock;
            // COPY packages keep their current cached bytes until explicitly refreshed by the user.
            val linkedSnapshots = snapshotLinkedPackages(store, workspace)
            val schema = readBackupSchema(store.database.openHelper.writableDatabase)
            var databaseJson: JSONObject? = null
            store.database.runInTransaction {
                databaseJson = exportDatabase(store.database.openHelper.writableDatabase, schema)
            }
            val preferences = portablePreferences(snapshotPreferences(store))
            val snapshot = JSONObject().put("database", requireNotNull(databaseJson)).put("preferences", encodePreferences(preferences))
            val snapshotFile = File(workspace, "snapshot.json")
            val snapshotBytes = snapshot.toString().toByteArray(Charsets.UTF_8)
            if (snapshotBytes.size > MAX_JSON_BYTES) throw IOException("历史和设置数据超过 32 MB 备份上限")
            snapshotFile.writeBytes(snapshotBytes)
            val stagedAssets = synchronized(LocalConfigSources.IO_LOCK) {
                val assets = collectAssets(store, linkedSnapshots = linkedSnapshots)
                if (assets.size + 2 > MAX_ENTRIES) throw IOException("配套文件数量超过备份上限")
                var total = snapshotFile.length()
                assets.entries.mapIndexed { index, (path, source) ->
                    val staged = File(workspace, "asset-$index")
                    source.inputStream().use { input -> staged.outputStream().use { copyLimited(input, it, MAX_FILE_BYTES) } }
                    total += staged.length()
                    if (total > MAX_TOTAL_BYTES) throw IOException("备份内容超过 256 MB 上限")
                    path to staged
                }
            }
            val manifestFiles = JSONArray()
            stagedAssets.forEach { (path, staged) ->
                manifestFiles.put(JSONObject().put("path", path).put("size", staged.length()).put("sha256", sha256(staged)))
            }
            val manifest = JSONObject().put("format", FORMAT).put("version", VERSION)
                .put("createdAt", System.currentTimeMillis()).put("appVersion", BuildConfig.VERSION_NAME)
                .put("roots", JSONObject(store.assetRoots().mapValues { it.value.absolutePath }))
                .put("rootUris", JSONObject(store.assetUris()))
                .put("snapshotSha256", sha256(snapshotFile)).put("files", manifestFiles)
            ZipOutputStream(archive.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                writeZipFile(zip, "snapshot.json", snapshotFile)
                stagedAssets.forEach { (path, staged) -> writeZipFile(zip, "assets/$path", staged) }
            }
            if (archive.length() > MAX_ARCHIVE_BYTES) throw IOException("备份文件超过 192 MB 上限")
            // 导出前复用恢复校验，确保保存的文件能被当前应用完整读取。
            inspectFile(store, archive)
        }
    }

    internal fun inspectFile(store: BackupStore, archive: File): BackupSummary = guarded("无法读取备份") {
        withWorkspace(store.context) { workspace -> validate(store, archive, workspace).summary }
    }

    internal fun restoreFile(store: BackupStore, archive: File): BackupSummary = guarded("恢复失败") {
        withWorkspace(store.context) { workspace ->
            val backup = validate(store, archive, workspace)
            val beforePreferences = snapshotPreferences(store)
            val preferenceNames = (beforePreferences.keys + backup.preferences.keys).sorted()
            val files = prepareFiles(store, backup.assets, backup.assetGroups)
            var completed = false
            try {
                store.database.runInTransaction {
                    val currentSchema = readBackupSchema(store.database.openHelper.writableDatabase)
                    if (currentSchema != backup.database.schema) throw IOException("数据库结构已变化，请重新选择备份")
                    restoreDatabase(store.database.openHelper.writableDatabase, backup.database)
                    files.forEach { it.install() }
                    preferenceNames.forEach { name ->
                        if (!replacePreferences(store.preferences(name), backup.preferences[name].orEmpty())) {
                            throw IOException("保存设置失败，正在还原原有数据")
                        }
                    }
                    store.rebindPreferences()
                    // A restored queue is historical, not a new instruction to mutate a real account.
                    // Store the fence in the restored namespace. If this fails, roll everything back.
                    if (backup.preferences["Hawk2"].orEmpty().keys.any { it.startsWith("trakt_") || it == "zhuiju_follows" } &&
                        !DefaultHawkFacade(HawkBuilder(store.context)).put("trakt_reconcile_after_restore", true))
                        throw IOException("无法保存 Trakt 恢复状态，正在还原原有数据")
                }
                completed = true
                backup.summary
            } catch (failure: Throwable) {
                preferenceNames.forEach { name ->
                    try {
                        if (!replacePreferences(store.preferences(name), beforePreferences[name].orEmpty())) {
                            failure.addSuppressed(IOException("还原设置失败：$name"))
                        }
                    } catch (rollback: Throwable) {
                        failure.addSuppressed(rollback)
                    }
                }
                files.asReversed().forEach { plan ->
                    try { plan.rollback() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                }
                try { store.rebindPreferences() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                throw failure
            } finally {
                files.forEach { it.cleanup(completed) }
            }
        }
    }

    private data class ValidatedBackup(
        val summary: BackupSummary,
        val database: ValidatedDatabase,
        val preferences: PreferenceValues,
        val assets: Map<String, File>,
        val assetGroups: Set<String>,
    )

    private fun validate(store: BackupStore, archive: File, workspace: File): ValidatedBackup {
        if (!archive.isFile || archive.length() == 0L || archive.length() > MAX_ARCHIVE_BYTES) throw IOException("备份文件为空或超过 192 MB 上限")
        val extracted = linkedMapOf<String, File>()
        var total = 0L
        ZipFile(archive).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (entry.isDirectory || extracted.containsKey(name) || extracted.size >= MAX_ENTRIES ||
                    (name != "manifest.json" && name != "snapshot.json" && (!name.startsWith("assets/") || !validAssetName(name.removePrefix("assets/"))))
                ) throw IOException("备份包含重复、无效或过多的文件")
                val target = File(workspace, "entry-${extracted.size}")
                val limit = if (name == "manifest.json" || name == "snapshot.json") MAX_JSON_BYTES else MAX_FILE_BYTES
                val checksum = CRC32()
                val size = CheckedInputStream(zip.getInputStream(entry), checksum).use { input ->
                    target.outputStream().use { copyLimited(input, it, minOf(limit, MAX_TOTAL_BYTES - total)) }
                }
                if (size != entry.size || checksum.value != entry.crc) throw IOException("备份文件校验失败，文件可能已损坏")
                total += size
                extracted[name] = target
            }
        }
        val manifest = JSONObject(extracted["manifest.json"]?.readText(Charsets.UTF_8) ?: throw IOException("不是有效的影视车备份文件"))
        if (manifest.getString("format") != FORMAT || manifest.getInt("version") != VERSION) throw IOException("备份格式或版本不受支持")
        if (manifest.getLong("createdAt") <= 0) throw IOException("备份时间无效")
        val snapshotFile = extracted["snapshot.json"] ?: throw IOException("备份缺少数据库和设置")
        if (sha256(snapshotFile) != manifest.getString("snapshotSha256")) throw IOException("备份内容校验失败，文件可能已损坏")
        val snapshot = JSONObject(snapshotFile.readText(Charsets.UTF_8))
        val databaseJson = snapshot.getJSONObject("database")
        val preferences = portablePreferences(decodePreferences(snapshot.getJSONObject("preferences")))
        val assets = linkedMapOf<String, File>()
        val manifestFiles = manifest.getJSONArray("files")
        if (manifestFiles.length() != extracted.size - 2) throw IOException("备份文件清单不完整")
        for (index in 0 until manifestFiles.length()) {
            val file = manifestFiles.getJSONObject(index)
            val path = file.getString("path")
            if (!validAssetName(path) || assets.containsKey(path)) throw IOException("备份配套文件名称无效")
            val asset = extracted["assets/$path"] ?: throw IOException("备份配套文件缺失")
            if (asset.length() != file.getLong("size") || sha256(asset) != file.getString("sha256")) throw IOException("备份配套文件校验失败")
            assets[path] = asset
        }
        val oldRoots = manifest.getJSONObject("roots")
        val currentRoots = store.assetRoots()
        if (oldRoots.has(LOCAL_CONFIG_GROUP) && !currentRoots.containsKey(LOCAL_CONFIG_GROUP)) {
            throw IOException("本地配置包存储不可用，请稍后重新恢复")
        }
        // Version 1 backups created before local package support have no such root. They must
        // neither require it nor delete packages that were imported after that backup was made.
        val assetGroups = currentRoots.keys.filter { it != LOCAL_CONFIG_GROUP || oldRoots.has(it) }.toSet()
        if (assets.keys.any { it.substringBefore('/') !in assetGroups }) throw IOException("备份配套文件缺少原始目录")
        val relocation = currentRoots.filterKeys { it in assetGroups }.map { (key, directory) ->
            val original = oldRoots.getString(key)
            if (!original.startsWith('/') || original.length > 4096 || original.contains('\u0000')) throw IOException("备份中的原始目录无效")
            original to directory.absolutePath
        }.toMap()
        val configRelocation = linkedMapOf<String, String>()
        if (LOCAL_CONFIG_GROUP in assetGroups) {
            configRelocation[oldRoots.getString(LOCAL_CONFIG_GROUP)] = currentRoots.getValue(LOCAL_CONFIG_GROUP).absolutePath
            val oldUri = manifest.optJSONObject("rootUris")?.optString(LOCAL_CONFIG_GROUP).orEmpty()
            if (oldUri.isNotEmpty()) {
                if (!oldUri.startsWith("clan://localhost/") || !oldUri.endsWith("/local_configs") ||
                    oldUri.length > 4096 || oldUri.any { it.isISOControl() }
                ) throw IOException("备份中的本地配置地址无效")
                val newUri = store.assetUris()[LOCAL_CONFIG_GROUP]
                    ?: throw IOException("当前设备无法定位恢复后的本地配置地址")
                configRelocation[oldUri] = newUri
            }
        }
        val database = validateDatabase(databaseJson, readBackupSchema(store.database.openHelper.writableDatabase), configRelocation.toList())
        val relocated = relocatePreferences(store.context, preferences, relocation, configRelocation)
        return ValidatedBackup(summary(manifest, databaseJson, preferences), database, relocated, assets, assetGroups)
    }

    private fun summary(manifest: JSONObject, database: JSONObject, preferences: PreferenceValues): BackupSummary {
        val tables = database.getJSONArray("tables")
        val counts = (0 until tables.length()).associate { index ->
            tables.getJSONObject(index).let { it.getString("name") to it.getJSONArray("rows").length() }
        }
        return BackupSummary(manifest.getLong("createdAt"), counts.getValue("vodRecord"), counts.getValue("vodCollect"),
            counts.getValue("cache"), preferences.values.sumOf { it.size }, manifest.getJSONArray("files").length(), manifest.getString("appVersion"))
    }

    private fun snapshotPreferences(store: BackupStore): PreferenceValues =
        (store.preferenceNames() + setOf("Hawk2", "crypto.KEY_256")).associateWith { name ->
            store.preferences(name).all.mapNotNull { (key, value) ->
                if (value == null) null else key to if (value is Set<*>) value.toSet() else value
            }.toMap()
        }

    private data class LinkedSnapshots(val root: File, val packages: Set<String>)

    private fun snapshotLinkedPackages(store: BackupStore, workspace: File): LinkedSnapshots? {
        val snapshot = store.snapshotLinkedPackages ?: return null
        val root = File(workspace, "linked-config-snapshots")
        if (!root.mkdirs()) throw IOException("无法创建本地源备份快照目录")
        val packages = snapshot(root).toSet()
        val children = root.listFiles() ?: throw IOException("无法读取本地源备份快照")
        if (packages.any { id -> runCatching { UUID.fromString(id).toString() != id }.getOrDefault(true) } ||
            children.map { it.name }.toSet() != packages || children.any { !it.isDirectory } ||
            (packages.isNotEmpty() && store.localConfigsDir == null)
        ) throw IOException("本地源备份快照不完整或目录无效")
        return LinkedSnapshots(root, packages)
    }

    private fun collectAssets(store: BackupStore, groups: Set<String> = store.assetRoots().keys,
        linkedSnapshots: LinkedSnapshots? = null): Map<String, File> {
        val result = sortedMapOf<String, File>()
        store.assetRoots().filterKeys { it in groups }.forEach { (group, directory) ->
            if (group == LOCAL_CONFIG_GROUP) {
                // Exclude the complete old package, so source-side deletions cannot survive in the archive.
                if (directory.exists()) collectLocalConfigs(directory, result, linkedSnapshots?.packages.orEmpty())
                linkedSnapshots?.let { collectLocalConfigs(it.root, result) }
                return@forEach
            }
            if (directory.exists()) {
                val children = directory.listFiles() ?: throw IOException("无法读取配套文件目录：$group")
                children.filter { it.isFile && validAssetName("$group/${it.name}") }.forEach { file ->
                    if (file.canonicalFile.parentFile != directory.canonicalFile) throw IOException("配套文件指向了目录之外")
                    result["$group/${file.name}"] = file
                }
            }
        }
        return result
    }

    private fun collectLocalConfigs(directory: File, result: MutableMap<String, File>, excludedPackages: Set<String> = emptySet()) {
        val canonicalRoot = directory.canonicalFile
        if (canonicalRoot != File(directory.parentFile!!.canonicalFile, directory.name)) throw IOException("本地配置目录不能是符号链接")
        fun collect(folder: File, prefix: String, depth: Int) {
            if (depth > MAX_LOCAL_CONFIG_DEPTH + 1) throw IOException("本地配置目录层级过深")
            val children = folder.listFiles() ?: throw IOException("无法读取本地配置目录")
            children.forEach { child ->
                if (depth == 0 && child.name in excludedPackages) return@forEach
                val relative = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                val path = "$LOCAL_CONFIG_GROUP/$relative"
                if (!validAssetName(path) || child.canonicalFile != File(canonicalRoot, relative)) {
                    throw IOException("本地配置包含无效或越界的文件路径")
                }
                when {
                    child.isDirectory -> collect(child, relative, depth + 1)
                    child.isFile -> {
                        result[path] = child
                        if (result.size + 2 > MAX_ENTRIES) throw IOException("配套文件数量超过备份上限")
                    }
                    else -> throw IOException("本地配置包含不可读取的文件")
                }
            }
        }
        collect(directory, "", 0)
    }

    private fun validAssetName(path: String): Boolean {
        val pieces = path.split('/')
        if (pieces.firstOrNull() == LOCAL_CONFIG_GROUP) {
            // group / UUID / up to 32 directories / file
            return path.length <= 4096 && pieces.size in 2..(MAX_LOCAL_CONFIG_DEPTH + 3) && pieces.drop(1).all(::validAssetSegment)
        }
        if (pieces.size != 2) return false
        val (group, name) = pieces
        if (!validAssetSegment(name)) return false
        return when (group) {
            "fonts" -> name.substringAfterLast('.', "").lowercase() in setOf("ttf", "otf", "ttc")
            "wallpapers" -> name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")
            "sources" -> name == "sources.json" || name.substringAfterLast('.', "").lowercase() in setOf("js", "py")
            else -> false
        }
    }

    private fun validAssetSegment(name: String): Boolean =
        name.isNotBlank() && name.length <= 240 && name != "." && name != ".." &&
            name.none { it == '\\' || it == ':' || it.isISOControl() }

    private fun prepareFiles(store: BackupStore, incoming: Map<String, File>, groups: Set<String>): List<FileReplacement> {
        val existing = collectAssets(store, groups)
        val roots = store.assetRoots()
        val plans = mutableListOf<FileReplacement>()
        try {
            (existing.keys + incoming.keys).filter { it.substringBefore('/') != LOCAL_CONFIG_GROUP }.sorted().forEach { path ->
                val root = roots.getValue(path.substringBefore('/'))
                if (!root.exists() && !root.mkdirs()) throw IOException("无法创建配套文件目录")
                val destination = File(root, path.substringAfter('/'))
                if (destination.canonicalFile.parentFile != root.canonicalFile) throw IOException("配套文件路径越界")
                val token = UUID.randomUUID().toString()
                val temporary = File(root, ".backup-stage-$token")
                val rollback = File(root, ".backup-rollback-$token")
                val plan = FileReplacement(destination, temporary, rollback, incoming.containsKey(path))
                plans += plan
                incoming[path]?.inputStream()?.use { input -> temporary.outputStream().use { output -> copyLimited(input, output, MAX_FILE_BYTES) } }
            }
            if (LOCAL_CONFIG_GROUP in groups) {
                val root = roots.getValue(LOCAL_CONFIG_GROUP)
                val parent = root.parentFile ?: throw IOException("本地配置目录无效")
                if (!parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建本地配置目录")
                val token = UUID.randomUUID().toString()
                val temporary = File(parent, ".backup-stage-$token")
                val rollback = File(parent, ".backup-rollback-$token")
                val plan = FileReplacement(root, temporary, rollback, hasIncoming = true, directory = true)
                plans += plan
                if (!temporary.mkdirs()) throw IOException("无法创建本地配置恢复目录")
                incoming.filterKeys { it.startsWith("$LOCAL_CONFIG_GROUP/") }.forEach { (path, source) ->
                    val destination = File(temporary, path.substringAfter('/'))
                    if (!destination.canonicalPath.startsWith(temporary.canonicalPath + File.separator)) throw IOException("本地配置路径越界")
                    val destinationParent = requireNotNull(destination.parentFile)
                    if (!destinationParent.isDirectory && !destinationParent.mkdirs()) throw IOException("无法创建本地配置子目录")
                    source.inputStream().use { input -> destination.outputStream().use { output -> copyLimited(input, output, MAX_FILE_BYTES) } }
                }
            }
            return plans
        } catch (failure: Throwable) {
            plans.forEach { it.cleanup(false) }
            throw failure
        }
    }

    private class FileReplacement(val target: File, val temporary: File, val previous: File, val hasIncoming: Boolean, val directory: Boolean = false) {
        private var movedOriginal = false
        private var installed = false
        fun install() {
            if (target.exists()) {
                if ((if (directory) !target.isDirectory else !target.isFile) || !target.renameTo(previous)) throw IOException("无法保存配套文件的恢复副本")
                movedOriginal = true
            }
            if (hasIncoming) {
                if (!temporary.renameTo(target)) throw IOException("无法写入恢复的配套文件")
                installed = true
            }
        }
        fun rollback() {
            if (installed && target.exists() && !(if (directory) target.deleteRecursively() else target.delete())) throw IOException("无法撤销配套文件更新")
            if (movedOriginal && !previous.renameTo(target)) throw IOException("无法还原配套文件")
            installed = false
            movedOriginal = false
        }
        fun cleanup(success: Boolean) {
            if (directory) temporary.deleteRecursively() else temporary.delete()
            if (success) {
                if (directory) previous.deleteRecursively() else previous.delete()
            }
        }
    }

    private fun copyDocument(context: Context, uri: Uri, workspace: File): File {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("无法读取所选备份文件")
        return File(workspace, "import.yingshichebackup").also { file ->
            input.use { source -> file.outputStream().use { copyLimited(source, it, MAX_ARCHIVE_BYTES) } }
        }
    }

    private fun writeZipFile(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun copyLimited(input: InputStream, output: OutputStream, maximum: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return count
            count += read
            if (count > maximum) throw IOException("备份文件超过大小限制")
            output.write(buffer, 0, read)
        }
    }

    private inline fun <T> withWorkspace(context: Context, block: (File) -> T): T {
        val directory = File(context.cacheDir, "local-backup-${UUID.randomUUID()}")
        if (!directory.mkdirs()) throw IOException("无法创建备份临时目录")
        return try { block(directory) } finally { directory.deleteRecursively() }
    }

    private inline fun <T> guarded(message: String, action: () -> T): T = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: IOException) {
        throw error
    } catch (error: SecurityException) {
        throw IOException("未获得文件访问权限，请重新选择文件或存储位置", error)
    } catch (error: Exception) {
        throw IOException("$message：文件损坏、不兼容或存储不可用", error)
    }
}

internal class BackupStore(
    val context: Context,
    val database: RoomDatabase,
    val preferenceNames: () -> Set<String>,
    val preferences: (String) -> SharedPreferences,
    val filesDir: File,
    val scriptsDir: File,
    val rebindPreferences: () -> Unit = {},
    val localConfigsDir: File? = null,
    val externalStorageRoot: File = Environment.getExternalStorageDirectory(),
    val snapshotLinkedPackages: ((File) -> Set<String>)? = null,
) {
    fun assetRoots() = linkedMapOf("fonts" to File(filesDir, "danmaku_fonts"), "wallpapers" to File(filesDir, "wallpaper_cache"), "sources" to scriptsDir).apply {
        localConfigsDir?.let { put(LOCAL_CONFIG_GROUP, it) }
    }

    fun assetUris(): Map<String, String> {
        val directory = localConfigsDir?.canonicalFile ?: return emptyMap()
        val storage = externalStorageRoot.canonicalFile
        if (directory == storage || !directory.toPath().startsWith(storage.toPath())) return emptyMap()
        val relative = storage.toPath().relativize(directory.toPath()).toString().replace(File.separatorChar, '/')
        return mapOf(LOCAL_CONFIG_GROUP to "clan://localhost/" + Uri.encode(relative, "/"))
    }

    companion object {
        fun create(context: Context): BackupStore {
            val app = context.applicationContext
            val directory = File(app.applicationInfo.dataDir, "shared_prefs")
            return BackupStore(app, AppDataManager.get(), {
                directory.listFiles().orEmpty().mapNotNull { file ->
                    when {
                        file.name.endsWith(".xml") -> file.name.removeSuffix(".xml")
                        file.name.endsWith(".xml.bak") -> file.name.removeSuffix(".xml.bak")
                        else -> null
                    }
                }.toSet() + setOf("Hawk2", "crypto.KEY_256", "audio_track_prefs", "local-file-browser", "rand_thunder_id")
            }, { name -> app.getSharedPreferences(name, Context.MODE_PRIVATE) }, app.filesDir,
                File(Environment.getExternalStorageDirectory(), LocalConfigSources.SCRIPT_DIRECTORY), {
                    Hawk.init(app).build()
                    com.github.tvbox.osc.mobile.extension.purgeLegacyExtensionPreferences()
                },
                localConfigsDir = app.getExternalFilesDir(null)?.let { File(it, LOCAL_CONFIG_GROUP) },
                snapshotLinkedPackages = { target -> runBlocking { LocalConfigImporter(app).snapshotLinkedPackages(target) } })
        }
    }
}
