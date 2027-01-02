package com.github.tvbox.osc.mobile.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.ui.local.LocalConfig
import com.github.tvbox.osc.util.LocalConfigSources
import com.github.tvbox.osc.util.MD5
import com.orhanobut.hawk.Hawk
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** 自定义站源的本地脚本聚合存储。 */
object LocalScriptSourceStore {
    private const val STORAGE_KEY = "koreplay_local_script_sources"
    private const val CUSTOM_CONFIG_NAME = "自定义站源"
    private val gson = Gson()

    data class Record(
        val id: String,
        val name: String,
        val key: String,
        val path: String,
        val type: String,
        val apiUrl: String? = null,
        val siteType: Int? = null,
        val ext: String? = null,
        val header: String? = null,
        val sourceId: String? = null,
        val category: String? = null,
        val genre: String? = null,
    )

    data class SyncResult(
        val readable: Boolean,
        val added: Int = 0,
        val removed: Int = 0,
        val total: Int = 0,
    ) {
        val changed: Boolean get() = added > 0 || removed > 0
    }


    /**
     * 本地 py/js 自动注入当前接口：以后新写的/AI修py保存的脚本刷新登记后，
     * 不用切到自定义站源接口，在当前接口（影视车接口等）首页/搜索/详情/播放就能用。
     * 名字带 [本地] 标记可辨识且能按标签筛选；用户取消过注入的不会被刷新复活
     * （ApiConfig 排除名单），手动长按再注入可恢复。只注入本地脚本，HTTP 源不自动注入。
     */
    private val dramaDecl = Regex("""(?i)(category|genre)["']?\s*[:=]\s*["'](短剧|short_?drama)["']""")
    private val readingDecl = Regex("""(?i)(category|genre)["']?\s*[:=]\s*["'](小说|漫画|听书|novel|comic|manga|audio|audiobook)["']""")

    /**
     * 洛雪(LX)音乐音源识别：音源 .js 与影视站源 .js 同后缀，用户把音源文件放进
     * peekpro_sources 或误选站源导入时会被当站源登记注入。只认 LX 协议强特征组合
     * （globalThis.lx/window.lx 宿主面 + EVENT_NAMES/qualitys/musicUrl+songmid），
     * 单个词不判；带站源蜘蛛标记的不判，避免误伤真站源。读头尾各 256KB，
     * 打包音源的 inited 发送常在文件尾。只跳过登记/注入，不删用户文件。
     */
    fun isLxMusicScript(file: File, assumeJs: Boolean = false): Boolean {
        if ((!assumeJs && !file.name.endsWith(".js", ignoreCase = true)) || !file.isFile) return false
        val text = runCatching {
            file.inputStream().use { input ->
                val head = ByteArray(256 * 1024)
                var total = 0
                while (total < head.size) {
                    val n = input.read(head, total, head.size - total)
                    if (n <= 0) break
                    total += n
                }
                val headText = String(head, 0, total, Charsets.UTF_8)
                val tailText = if (file.length() > head.size) {
                    java.io.RandomAccessFile(file, "r").use { raf ->
                        val tailSize = minOf(256L * 1024, file.length()).toInt()
                        val tail = ByteArray(tailSize)
                        raf.seek(file.length() - tailSize)
                        raf.readFully(tail)
                        String(tail, Charsets.UTF_8)
                    }
                } else ""
                headText + "\n" + tailText
            }
        }.getOrDefault("")
        if (text.isEmpty()) return false
        if (text.contains("__JS_SPIDER__") || text.contains("__jsEvalReturn")) return false
        val lxHost = text.contains("globalThis.lx") || text.contains("window.lx") ||
            text.contains("lx.EVENT_NAMES")
        val lxEvent = text.contains("EVENT_NAMES.inited") || text.contains("EVENT_NAMES.request") ||
            text.contains("EVENT_NAMES.updateAlert")
        val lxQuality = text.contains("qualitys")
        val lxAction = text.contains("musicUrl") && text.contains("songmid")
        return (lxHost && (lxEvent || lxQuality || lxAction)) ||
            (lxEvent && lxQuality) || (lxHost && lxAction)
    }

    /**
     * 本地脚本是否短剧类：文件名/站源名带短剧标记、脚本声明 category/genre=短剧，
     * 或实现短剧协议扩展方法（dramaReview/dramaInfo/dramaActor）。只认正信号，
     * 普通影视脚本不会被误判进短剧。读文件上限 512KB，读不到返回 false。
     */
    fun isShortDramaScript(record: Record): Boolean {
        val label = (record.name + " " + File(record.path).name).lowercase()
        if (listOf("短剧", "短劇", "漫短", "[短]", "shortdrama", "short_drama", "short-drama").any { label.contains(it) }) return true
        if (record.path.isBlank()) return false
        val text = runCatching {
            File(record.path).inputStream().use { input ->
                val buf = ByteArray(512 * 1024)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                String(buf, 0, total, Charsets.UTF_8)
            }
        }.getOrDefault("")
        if (text.isEmpty()) return false
        return dramaDecl.containsMatchIn(text) ||
            text.contains("dramaReview") || text.contains("dramaInfo") || text.contains("dramaActor")
    }

    /**
     * 本地脚本的阅读分类（小说/漫画/听书）：先看站源名/脚本文件名的文字标识
     * （[书]/小说、[画]/漫画、[听]/听书，注入后即自动归类），再看脚本内
     * category/genre 声明；都没有返回 null。方括号标记优先于裸词，
     * 裸词按听书、漫画、小说顺序认，避免「小说听书」这类名字认错类。
     */
    fun detectedReadingCategory(record: Record): String? {
        val label = (record.name + " " + File(record.path).name).lowercase()
        val bracket = listOf(
            "[听]" to "听书", "[聽]" to "听书", "[听书]" to "听书", "[聽書]" to "听书",
            "[有声]" to "听书", "[有聲]" to "听书",
            "[画]" to "漫画", "[畫]" to "漫画", "[漫画]" to "漫画", "[漫畫]" to "漫画", "[漫]" to "漫画",
            "[书]" to "小说", "[書]" to "小说", "[小说]" to "小说", "[小說]" to "小说",
        )
        bracket.firstOrNull { label.contains(it.first) }?.let { return it.second }
        val plain = listOf(
            "听书" to "听书", "聽書" to "听书", "有声书" to "听书", "有聲書" to "听书", "audiobook" to "听书",
            "漫画" to "漫画", "漫畫" to "漫画", "manga" to "漫画", "comic" to "漫画",
            "小说" to "小说", "小說" to "小说", "novel" to "小说",
        )
        plain.firstOrNull { label.contains(it.first) }?.let { return it.second }
        if (record.path.isBlank()) return null
        val text = runCatching {
            File(record.path).inputStream().use { input ->
                val buf = ByteArray(512 * 1024)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                String(buf, 0, total, Charsets.UTF_8)
            }
        }.getOrDefault("")
        val raw = readingDecl.find(text)?.groupValues?.getOrNull(2)?.lowercase() ?: return null
        return when (raw) {
            "小说", "novel" -> "小说"
            "漫画", "comic", "manga" -> "漫画"
            else -> "听书"
        }
    }

    /** 给本地脚本记录补 category：短剧类写「短剧」，阅读类写小说/漫画/听书，其余保留原值不乱改。 */
    fun withDetectedCategory(record: Record): Record {
        if (isShortDramaScript(record)) {
            return if (record.category != "短剧") record.copy(category = "短剧") else record
        }
        val reading = detectedReadingCategory(record) ?: return record
        return if (record.category != reading) record.copy(category = reading) else record
    }

    fun autoInjectLocalScripts(list: List<Record> = records()) {
        // 注入前现补短剧 category：旧记录/导入覆盖的记录没存 category 也能认
        list.filter { it.path.isNotBlank() && !isLxMusicScript(File(it.path)) }.map(::withDetectedCategory).forEach { record ->
            val bean = SourceBean().apply {
                setKey(record.key)
                setName(if (record.name.startsWith("[本地]")) record.name else "[本地]" + record.name)
                setType(record.siteType ?: 3)
                setApi(record.apiUrl ?: (LocalConfig.toApi(File(record.path)) ?: record.path))
                setExt(record.ext.orEmpty()); setHeader(record.header.orEmpty())
                setSearchable(1); setQuickSearch(1); setChangeable(1); setFilterable(1)
                // 短剧类本地脚本注入时必须保留 category=短剧，否则短剧模式认不到注入源；
                // [本地] 标记走 genre 保留标签筛选，非短剧仍 category=本地注入。
                val cat = record.category?.trim().orEmpty()
                if (cat.isNotEmpty() && cat != "本地注入") {
                    setCategory(cat); setGenre(record.genre?.trim()?.ifEmpty { "本地注入" } ?: "本地注入")
                } else {
                    setCategory("本地注入"); setGenre(record.genre.orEmpty())
                }
            }
            runCatching { ApiConfig.get().injectSourceBean(bean, true) }
        }
    }

    fun aggregateApi(): String = LocalConfigSources.SCRIPT_CATALOG_URL

    fun configName(): String = CUSTOM_CONFIG_NAME

    fun managedDirectory(): File =
        File(Environment.getExternalStorageDirectory(), LocalConfigSources.SCRIPT_DIRECTORY).apply {
            // 影视车自己的本地脚本目录，不存在就自动创建（无文件访问权限时静默失败，授权后再建）
            if (!exists()) mkdirs()
        }

    fun records(): List<Record> {
        val raw = Hawk.get(STORAGE_KEY, "[]") ?: "[]"
        return runCatching {
            gson.fromJson(raw, Array<Record>::class.java)?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * 扫描 /storage/emulated/0/Yingshiche/peekpro_sources/ 目录，双向同步本地 .py/.js 文件：
     * - 目录里新增的 .py/.js 自动登记进自定义站源并重建 sources.json；
     * - 目录里已删除的 .py/.js 自动从记录和 sources.json 中移除；
     * - HTTP/T4 自定义站源和现有脚本的自定义名称/ext/header 原样保留；
     * - 目录不可读（如缺少存储权限）时不做任何破坏性变更。
     */
    @Synchronized
    fun syncDirectory(directory: File = managedDirectory()): SyncResult {
        // 旧版目录 Koreplay/peekpro_sources 的脚本复制迁移到影视车目录（旧文件保留），
        // 记录路径同步改指新目录，避免刷新时把旧自定义站源当空目录清掉或重复登记。
        val migratedPaths = migrateLegacyScripts(directory)
        val current = records().map { record ->
            val migrated = migratedPaths[canonicalPathOf(File(record.path))]
            if (migrated != null && record.path != migrated) record.copy(path = migrated) else record
        }
        val pathsRemapped = current != records()
        val diskFiles = listReadableScripts(directory)
            ?: return SyncResult(readable = false, total = current.size)
        val managedRoot = canonicalPathOf(directory)
        val byCanonical = LinkedHashMap<String, File>(diskFiles.size)
        for (file in diskFiles) {
            byCanonical[canonicalPathOf(file)] = file
        }

        val kept = mutableListOf<Record>()
        val matched = mutableSetOf<String>()
        val removedKeys = mutableListOf<String>()
        var removed = 0
        for (record in current) {
            if (record.path.isBlank()) {
                kept += record
                continue
            }
            val file = File(record.path)
            // 存量误登记的洛雪音源：摘登记并清注入，文件本身保留不删
            if (isLxMusicScript(file)) {
                removed++
                removedKeys += record.key
                continue
            }
            val canonical = canonicalPathOf(file)
            val diskFile = byCanonical[canonical]
            when {
                diskFile != null -> {
                    matched += canonical
                    val ext = extension(diskFile.name) ?: record.type
                    val normalized = if (record.path != diskFile.absolutePath || record.type != ext) {
                        record.copy(path = diskFile.absolutePath, type = ext)
                    } else record
                    kept += normalized
                }
                isInside(canonical, managedRoot) -> removed++
                file.isFile -> kept += record
                else -> removed++
            }
        }

        var added = 0
        for ((canonical, file) in byCanonical) {
            if (canonical in matched) continue
            val ext = extension(file.name) ?: continue
            kept += newRecord(file, ext, digest(canonical), kept)
            added++
        }

        val catalog = File(directory, LocalConfigSources.SCRIPT_CATALOG_NAME)
        // 已登记脚本补短剧 category（旧记录没有 category 字段，注入后短剧模式认不到）
        for (i in kept.indices) kept[i] = withDetectedCategory(kept[i])
        val categoryChanged = kept != records().map { record ->
            val migrated = migratedPaths[canonicalPathOf(File(record.path))]
            if (migrated != null && record.path != migrated) record.copy(path = migrated) else record
        } && kept.any { it.category in setOf("短剧", "小说", "漫画", "听书") }
        val needRebuild = added > 0 || removed > 0 || pathsRemapped || categoryChanged ||
            (kept.isNotEmpty() && !catalog.isFile)
        if (needRebuild) {
            val persisted = runCatching {
                if (kept.isEmpty()) {
                    Hawk.put(STORAGE_KEY, "[]")
                    catalog.delete()
                } else {
                    rebuildAggregate(kept, directory)
                    saveRecords(kept)
                }
            }.isSuccess
            if (!persisted) {
                return SyncResult(readable = false, total = current.size)
            }
        }
        removedKeys.forEach { key -> runCatching { ApiConfig.get().clearInjectedSource(key) } }
        autoInjectLocalScripts(kept)
        return SyncResult(readable = true, added = added, removed = removed, total = kept.size)
    }

    /** AI修py保存：写到 Yingshiche/peekpro_sources/（不存在自动创建），同名先备份.bak，写完同步登记自定义站源。返回文件路径。 */
    @Synchronized
    fun saveFixedPy(fileName: String, code: String): String {
        val dir = managedDirectory()
        if (!dir.exists()) dir.mkdirs()
        var clean = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
            .replace(Regex("[^\\w\\-\\.\\u4e00-\\u9fa5]"), "_")
        if (clean.isBlank() || clean == ".py") clean = "ai_fixed.py"
        if (!clean.endsWith(".py", ignoreCase = true)) clean += ".py"
        val target = File(dir, clean)
        if (target.isFile) {
            runCatching { target.copyTo(File(dir, clean + ".bak"), overwrite = true) }
        }
        target.writeText(code, Charsets.UTF_8)
        runCatching { syncDirectory(dir) }
        return target.absolutePath
    }

    fun importUris(context: Context, uris: List<Uri>): Int = importSources(uris) { uri ->
        val name = displayName(context, uri) ?: return@importSources null
        val identity = if (uri.scheme == "file") uri.path?.let { File(it).canonicalPath } else uri.toString()
        ScriptInput(name, identity ?: return@importSources null) { context.contentResolver.openInputStream(uri) }
    }

    fun importFiles(files: List<File>): Int = importSources(files) { file ->
        if (file.isFile) ScriptInput(file.name, file.canonicalPath) { file.inputStream() } else null
    }

    private data class ScriptInput(val name: String, val identity: String, val open: () -> InputStream?)

    @Synchronized
    private fun <T> importSources(sources: List<T>, describe: (T) -> ScriptInput?): Int {
        val directory = managedDirectory().apply { mkdirs() }
        syncDirectory(directory)
        val merged = records().toMutableList()
        var imported = 0
        for (source in sources) {
            val input = runCatching { describe(source) }.getOrNull() ?: continue
            val ext = extension(input.name) ?: continue
            val sourceId = digest(input.identity)
            val known = merged.firstOrNull { it.sourceId == sourceId }
            val record = runCatching {
                val temp = File.createTempFile(".import-", ".tmp", directory)
                try {
                    val stream = input.open() ?: return@runCatching null
                    stream.use { temp.outputStream().use(it::copyTo) }
                    // 洛雪音乐音源误选站源导入：不落盘不登记，请到音乐里导入（原文件不动）
                    if (ext == "js" && isLxMusicScript(temp, assumeJs = true)) return@runCatching null
                    // Legacy records have no source ID. Never overwrite a different script just because its name matches.
                    val old = known ?: merged.firstOrNull {
                        val file = File(it.path)
                        it.sourceId == null && file.name.equals(input.name, ignoreCase = true) && file.isFile &&
                            file.length() == temp.length() && MD5.getFileMd5(file).let { it.isNotEmpty() && it == MD5.getFileMd5(temp) }
                    }
                    val target = File(directory, old?.let { File(it.path).name } ?: uniqueFileName(directory, input.name))
                    // 同名覆盖导入前先备份 .bak，用户原文件不被静默冲掉
                    if (target.isFile && target.length() != temp.length()) {
                        runCatching { target.copyTo(File(directory, target.name + ".bak"), overwrite = true) }
                    }
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    old?.copy(sourceId = sourceId) ?: newRecord(target, ext, sourceId, merged)
                } finally { temp.delete() }
            }.getOrNull() ?: continue
            val index = merged.indexOfFirst { it.id == record.id }
            if (index >= 0) merged[index] = record else merged.add(record)
            imported++
        }
        if (imported > 0) {
            saveRecords(merged)
            rebuildAggregate(merged, directory)
        }
        if (imported > 0) autoInjectLocalScripts(merged)
        return imported
    }

    @Synchronized
    fun addHttpSource(
        name: String,
        key: String,
        apiUrl: String,
        siteType: Int,
        ext: String? = null,
        header: String? = null,
    ): Boolean {
        val cleanUrl = apiUrl.trim()
        if (name.isBlank() || key.isBlank() || cleanUrl.isBlank()) return false
        val merged = records().toMutableList()
        val record = Record(
            id = digest("http|$cleanUrl|$key").take(16),
            name = name.trim(),
            key = key.trim(),
            path = "",
            type = "t4",
            apiUrl = cleanUrl,
            siteType = siteType,
            ext = ext?.trim()?.takeIf { it.isNotBlank() },
            header = header?.trim()?.takeIf { it.isNotBlank() },
        )
        val index = merged.indexOfFirst { it.id == record.id || it.key == record.key || it.apiUrl == cleanUrl }
        if (index >= 0) merged[index] = record else merged += record
        saveRecords(merged)
        rebuildAggregate(merged)
        return true
    }

    @Synchronized
    fun updateRecord(record: Record): Boolean {
        val cleanName = record.name.trim()
        val cleanKey = record.key.trim()
        val cleanUrl = record.apiUrl?.trim().orEmpty()
        if (cleanName.isBlank() || cleanKey.isBlank()) return false
        if (record.path.isBlank() && cleanUrl.isBlank()) return false
        val merged = records().toMutableList()
        val index = merged.indexOfFirst { it.id == record.id }
        if (index < 0) return false
        if (merged.withIndex().any { it.index != index && it.value.key == cleanKey }) return false
        merged[index] = record.copy(
            name = cleanName,
            key = cleanKey,
            apiUrl = cleanUrl.takeIf { it.isNotBlank() },
            ext = record.ext?.trim()?.takeIf { it.isNotBlank() },
            header = record.header?.trim()?.takeIf { it.isNotBlank() },
        )
        saveRecords(merged)
        rebuildAggregate(merged)
        autoInjectLocalScripts(merged)
        return true
    }

    @Synchronized
    fun deleteRecord(id: String, directory: File = managedDirectory()): Boolean {
        val current = records()
        val target = current.firstOrNull { it.id == id } ?: return false
        val merged = current.filterNot { it.id == id }
        return runCatching {
            // 上游：删除前先自动备份（记录+托管脚本文件），备份失败则不删任何东西
            backups(directory).save(listOf(target), current.indexOf(target))
            deleteManagedScriptFile(target, merged, directory)
            if (merged.isEmpty()) {
                val catalog = File(directory, LocalConfigSources.SCRIPT_CATALOG_NAME)
                check(!catalog.exists() || catalog.delete())
            } else {
                rebuildAggregate(merged, directory)
            }
            check(Hawk.put(STORAGE_KEY, gson.toJson(merged)))
            // 影视车定制：本地 py 直派注入一并清掉，刷新不复活（备份恢复时再自动注入）
            runCatching { ApiConfig.get().clearInjectedSource(target.key) }
            forgetShortDramaSnapshots(setOf(target.key))
        }.isSuccess
    }

    @Synchronized
    fun deleteRecordByKey(key: String, directory: File = managedDirectory()): Boolean {
        val target = records().firstOrNull { it.key == key } ?: return false
        return deleteRecord(target.id, directory)
    }

    fun recordByKey(key: String): Record? = records().firstOrNull { it.key == key }

    fun isLocalScriptByKey(key: String): Boolean = recordByKey(key)?.path?.isNotBlank() == true

    @Synchronized
    fun reorderRecordsByKeys(orderedKeys: List<String>, directory: File = managedDirectory()): Boolean {
        val current = records()
        val reordered = reorderByKeys(current, orderedKeys)
        if (reordered.map { it.id } == current.map { it.id }) return false
        saveRecords(reordered)
        rebuildAggregate(reordered, directory)
        return true
    }

    @Synchronized
    fun pinRecordByKey(key: String, directory: File = managedDirectory()): Boolean {
        val current = records()
        val pinned = pinByKey(current, key)
        if (pinned.map { it.id } == current.map { it.id }) return false
        saveRecords(pinned)
        rebuildAggregate(pinned, directory)
        return true
    }

    @Synchronized
    fun moveRecord(fromIndex: Int, toIndex: Int, directory: File = managedDirectory()): Boolean {
        val current = records()
        val moved = moveRecordAt(current, fromIndex, toIndex)
        if (moved.map { it.id } == current.map { it.id }) return false
        saveRecords(moved)
        rebuildAggregate(moved, directory)
        return true
    }

    internal fun reorderByKeys(current: List<Record>, orderedKeys: List<String>): List<Record> {
        if (current.size <= 1 || orderedKeys.isEmpty()) return current
        val byKey = current.associateBy { it.key }
        val reordered = ArrayList<Record>(current.size)
        val seen = HashSet<String>(current.size)
        for (key in orderedKeys) {
            val record = byKey[key] ?: continue
            if (seen.add(record.key)) reordered += record
        }
        for (record in current) {
            if (seen.add(record.key)) reordered += record
        }
        return reordered
    }

    internal fun pinByKey(current: List<Record>, key: String): List<Record> {
        val index = current.indexOfFirst { it.key == key }
        if (index <= 0) return current
        val result = ArrayList<Record>(current.size)
        result += current[index]
        current.forEachIndexed { i, record -> if (i != index) result += record }
        return result
    }

    internal fun moveRecordAt(current: List<Record>, fromIndex: Int, toIndex: Int): List<Record> {
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return current
        val result = current.toMutableList()
        val moved = result.removeAt(fromIndex)
        result.add(toIndex, moved)
        return result
    }

    private fun backups(directory: File = managedDirectory()) =
        SourceBackups(directory, LocalConfigSources.SCRIPT_CATALOG_NAME)

    fun backupTimes() = backups().times()

    @Synchronized
    fun restoreBackup(time: Long): Boolean = runCatching {
        val current = records()
        backups().restore(time, current) { merged ->
            if (merged.isNotEmpty()) rebuildAggregate(merged)
            check(Hawk.put(STORAGE_KEY, gson.toJson(merged)))
        }
        // 无条件重新扫描托管目录登记+注入：备份时登记已空、只恢复了 py/js 文件的，
        // 也能自动登记回自定义站源并注入当前接口，不用再手动刷新。
        // 用户取消过注入的由 ApiConfig 排除名单挡住，不会被恢复复活。
        val sync = runCatching { syncDirectory(managedDirectory()) }.getOrNull()
        if (sync?.readable != true) runCatching { autoInjectLocalScripts(records()) }
        runCatching { ApiConfig.get().clearSpiderCache() }
    }.isSuccess

    /** 删站源时同步摘掉短剧全局快照里的对应源，避免源名还在、按已删脚本加载失败。 */
    private fun forgetShortDramaSnapshots(keys: Set<String>) {
        if (keys.isEmpty()) return
        runCatching {
            val raw = Hawk.get("short_drama_sources_global_v2", "[]") ?: "[]"
            val array = JsonParser.parseString(raw).takeIf { it.isJsonArray }?.asJsonArray ?: return
            val kept = JsonArray()
            array.forEach { element ->
                val key = element.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("key")?.takeIf { it.isJsonPrimitive }?.asString
                if (key == null || key !in keys) kept.add(element)
            }
            if (kept.size() != array.size()) Hawk.put("short_drama_sources_global_v2", kept.toString())
        }
    }

    /**
     * 清除全部自定义站源登记：先自动备份到「备份」文件夹（保留最近 5 次），备份成功后
     * 只清登记、聚合 sources.json 与注入，托管目录里的 .py/.js 文件一律保留——
     * 刷新本地站源或恢复备份即可重新登记注入，不会把红果等本地脚本真删掉。
     * 备份/清理任一步失败返回 false，调用方提示用户且不移除接口行。
     */
    @Synchronized
    fun deleteAll(): Boolean = runCatching {
        val directory = managedDirectory()
        val current = records()
        backups(directory).backupOnly(current)
        val catalog = File(directory, LocalConfigSources.SCRIPT_CATALOG_NAME)
        check(!catalog.exists() || catalog.delete())
        check(Hawk.put(STORAGE_KEY, "[]"))
        current.forEach { runCatching { ApiConfig.get().clearInjectedSource(it.key) } }
        forgetShortDramaSnapshots(current.map { it.key }.toSet())
        runCatching { ApiConfig.get().clearSpiderCache() }
    }.isSuccess

    /**
     * 是否为自定义本地站源聚合接口。除当前影视车目录地址外，也认旧版
     * Koreplay/peekpro_sources 目录的 sources.json——目录换名后旧接口行
     * 若不认，菜单里就没有「刷新」入口、编辑/删除也走普通接口逻辑。
     */
    fun isAggregate(url: String): Boolean {
        val normalized = url.trim().substringBefore('?').substringBefore('#').lowercase()
        if (normalized == aggregateApi().lowercase()) return true
        val localCatalog = (normalized.startsWith("clan://localhost/") ||
            normalized.startsWith("file:///")) && normalized.endsWith("/sources.json")
        return localCatalog && (normalized.contains("/peekpro_sources/") ||
            normalized.contains("/yingshiche/") || normalized.contains("/koreplay/"))
    }

    /** 把旧版 Koreplay/peekpro_sources 里的 .py/.js 复制到当前目录（同名已存在不覆盖、旧文件保留）。 */
    private fun migrateLegacyScripts(directory: File): Map<String, String> {
        // 只迁移一次：之后用户删掉新目录里的脚本，刷新不能再从旧目录复制回来
        if (Hawk.get("yingshiche_legacy_scripts_migrated_v1", false)) return emptyMap()
        if (canonicalPathOf(directory) != canonicalPathOf(managedDirectory())) return emptyMap()
        val legacy = File(Environment.getExternalStorageDirectory(), "Koreplay/peekpro_sources")
        if (canonicalPathOf(legacy) == canonicalPathOf(directory)) return emptyMap()
        val legacyFiles = listReadableScripts(legacy) ?: return emptyMap()
        if (legacyFiles.isEmpty()) return emptyMap()
        if (!directory.exists()) directory.mkdirs()
        if (!directory.isDirectory) return emptyMap()
        val migrated = LinkedHashMap<String, String>()
        for (file in legacyFiles) {
            val target = File(directory, file.name)
            val copied = target.isFile || runCatching {
                file.copyTo(target, overwrite = false)
                true
            }.getOrDefault(false)
            if (copied && target.isFile) {
                migrated[canonicalPathOf(file)] = target.absolutePath
            }
        }
        if (migrated.size == legacyFiles.size) {
            Hawk.put("yingshiche_legacy_scripts_migrated_v1", true)
        }
        return migrated
    }

    private fun newRecord(file: File, extension: String, sourceId: String, existing: List<Record>): Record {
        val path = file.absolutePath
        val baseId = digest(path).take(16)
        val type = extension.lowercase()
        val prefix = if (type == "py") "py_" else "js_"
        val baseKey = prefix + digest(path).take(12)
        val usedIds = existing.mapTo(HashSet()) { it.id }
        val usedKeys = existing.mapTo(HashSet()) { it.key }
        var id = baseId
        var idSuffix = 2
        while (id in usedIds) {
            id = "${baseId}_$idSuffix"
            idSuffix++
        }
        var key = baseKey
        var keySuffix = 2
        while (key in usedKeys) {
            key = "${baseKey}_$keySuffix"
            keySuffix++
        }
        val record = Record(
            id = id,
            name = file.nameWithoutExtension,
            key = key,
            path = path,
            type = type,
            sourceId = sourceId,
        )
        return withDetectedCategory(record)
    }

    private fun rebuildAggregate(items: List<Record>, directory: File = managedDirectory()) {
        val sites = JsonArray()
        items.forEach { item ->
            val site = JsonObject()
            site.addProperty("key", item.key)
            site.addProperty("name", item.name)
            site.addProperty("type", item.siteType ?: 3)
            site.addProperty(
                "api",
                item.apiUrl ?: (LocalConfig.toApi(File(item.path)) ?: item.path),
            )
            addFlexibleProperty(site, "ext", item.ext)
            addFlexibleProperty(site, "header", item.header)
            item.category?.trim()?.takeIf { it.isNotEmpty() }?.let { site.addProperty("category", it) }
            item.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { site.addProperty("genre", it) }
            site.addProperty("searchable", 1)
            site.addProperty("quickSearch", 1)
            site.addProperty("changeable", 1)
            sites.add(site)
        }
        val root = JsonObject().apply { add("sites", sites) }
        val output = File(directory, LocalConfigSources.SCRIPT_CATALOG_NAME)
        output.parentFile?.mkdirs()
        output.writeText(gson.toJson(root), Charsets.UTF_8)
    }

    private fun listReadableScripts(directory: File): List<File>? {
        val externalRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val underExternal = externalRoot != null && isInside(canonicalPathOf(directory), canonicalPathOf(externalRoot))
        if (underExternal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            // Android 11+ 未授予所有文件访问权限时，listFiles() 会隐藏其他应用放入的文件，必须视为不可读
            return null
        }
        if (directory.isDirectory) {
            val listed = directory.listFiles() ?: return null
            return listed
                .filter { it.isFile && !it.name.startsWith(".") && extension(it.name) != null && !isLxMusicScript(it) }
                .sortedBy { it.name.lowercase() }
        }
        if (directory.exists()) return null
        val storageReadable = if (underExternal) {
            Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED &&
                (directory.parentFile?.listFiles() != null || externalRoot.listFiles() != null)
        } else {
            directory.parentFile?.listFiles() != null
        }
        return if (storageReadable) emptyList() else null
    }

    /**
     * 用户确认删除单个本地脚本后删除该 .py/.js 文件本身；调用方 deleteRecord
     * 已先自动备份（记录+文件），可在接口配置中恢复。只删登记路径指向的这一个
     * 文件：不在受管目录内、或还有其他登记共用同一路径时不删。删除失败抛错，
     * 由 deleteRecord 返回 false 提示用户（备份已保留）。删全部只清登记不删文件；
     * 刷新同步、取消注入、覆盖安装等自动路径不删文件。
     */
    private fun deleteManagedScriptFile(target: Record, remaining: List<Record>, directory: File) {
        if (target.path.isBlank()) return
        val file = File(target.path)
        val canonical = canonicalPathOf(file)
        if (!isInside(canonical, canonicalPathOf(directory))) return
        if (remaining.any { it.path.isNotBlank() && canonicalPathOf(File(it.path)) == canonical }) return
        check(!file.exists() || file.delete())
    }

    private fun canonicalPathOf(file: File): String = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    private fun isInside(childCanonical: String, parentCanonical: String): Boolean {
        val normalizedParent = parentCanonical.trimEnd(File.separatorChar)
        return childCanonical.startsWith(normalizedParent + File.separatorChar)
    }

    private fun addFlexibleProperty(target: JsonObject, name: String, raw: String?) {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return
        val json = runCatching { JsonParser.parseString(value) }.getOrNull()
        if (json != null && !json.isJsonNull) target.add(name, json) else target.addProperty(name, value)
    }

    private fun saveRecords(items: List<Record>) {
        Hawk.put(STORAGE_KEY, gson.toJson(items))
    }

    private fun extension(name: String): String? = when {
        name.endsWith(".py", ignoreCase = true) -> "py"
        name.endsWith(".js", ignoreCase = true) -> "js"
        else -> null
    }

    private fun uniqueFileName(directory: File, original: String): String {
        val clean = original.substringAfterLast('/').substringAfterLast('\\').ifBlank { "source.js" }
        val base = clean.substringBeforeLast('.', clean)
        val suffix = clean.substringAfterLast('.', "js")
        var candidate = clean
        var index = 2
        while (File(directory, candidate).exists()) {
            candidate = "$base-$index.$suffix"
            index++
        }
        return candidate
    }

    private fun displayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path?.substringAfterLast('/')
        val cursor: Cursor? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        }.getOrNull()
        cursor?.use { if (it.moveToFirst()) return it.getString(0) }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun digest(value: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(value.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
