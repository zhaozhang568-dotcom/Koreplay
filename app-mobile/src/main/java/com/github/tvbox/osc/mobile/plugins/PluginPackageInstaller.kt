package com.github.tvbox.osc.mobile.plugins

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import android.util.Base64
import com.github.tvbox.osc.mobile.BuildConfig
import com.github.tvbox.osc.mobile.security.NativeIdentity
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity.hex
import com.github.tvbox.osc.mobile.plugins.manager.PluginCompatibility
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

object PluginPackageInstaller {
    /** [extension]: a feature plugin outside the host's fixed list; [title]/[description] come from its signed manifest. */
    data class InstalledPlugin(
        val id: String,
        val abi: String,
        val version: String,
        val file: File,
        val extension: Boolean = false,
        val title: String = id,
        val description: String = "",
    )

    /** 验证通过的插件：清单来自官方签名，[payloadKey] 只能由 native 解出。 */
    class Validated(val manifest: JSONObject, val payloadKey: ByteArray, val manifestBytes: ByteArray, val signature: ByteArray)

    // Process-local display data only. Loading and installation always authenticate the file itself.
    private data class Listing(val size: Long, val modified: Long, val plugin: InstalledPlugin)
    private val listings = java.util.concurrent.ConcurrentHashMap<File, Listing>()

    @JvmStatic
    fun rememberInstalled(file: File, manifest: JSONObject): InstalledPlugin {
        val id = manifest.getString("pluginId")
        val abi = manifest.getJSONArray("abis").getString(0)
        require(file.name == "$id-$abi.koreplugin")
        val plugin = InstalledPlugin(
            id, abi, manifest.optString("pluginVersion", "未知"), file,
            extension = manifest.optString("kind") == "extension",
            title = manifest.optString("title").ifBlank { id },
            description = manifest.optString("description"),
        )
        listings[file] = Listing(file.length(), file.lastModified(), plugin)
        return plugin
    }

    fun installedPlugins(context: Context): List<InstalledPlugin> = (signedPlugins(context) + unsignedPlugins(context))
        .sortedBy { it.id }

    private fun unsignedPlugins(context: Context): List<InstalledPlugin> = File(context.noBackupFilesDir, "plugins")
        .listFiles { file -> file.isFile && file.name.endsWith(".unsigned.zip") }
        ?.mapNotNull { file ->
            runCatching {
                val request = readUnsignedRequest(file) ?: return@runCatching null
                val id = request.getString("pluginId")
                val abi = pickAbi(request)
                require(file.name == "$id-$abi.unsigned.zip")
                InstalledPlugin(
                    id, abi, request.optString("pluginVersion", "未知"), file,
                    extension = true,
                    title = request.optString("title").ifBlank { id },
                    description = request.optString("description"),
                )
            }.getOrNull()
        } ?: emptyList()

    private fun signedPlugins(context: Context): List<InstalledPlugin> = File(context.noBackupFilesDir, "plugins")
        .listFiles { file -> file.isFile && file.name.endsWith(".koreplugin") }
        ?.mapNotNull { file ->
            runCatching {
                listings[file]?.takeIf { it.size == file.length() && it.modified == file.lastModified() }?.plugin
                    ?: rememberInstalled(file, validate(context, file).manifest)
            }.getOrNull()
        }
        ?: emptyList()

    fun installedIds(context: Context): Set<String> = installedPlugins(context).mapTo(mutableSetOf()) { it.id }

    /**
     * 用户主动卸载过的插件编号。内嵌插件包随本体打包、启动时会释放到插件目录，
     * 不记这笔账的话卸载后重启就被自动装回来（计算器就是这样，还连带反复提示升级）。
     * 手动/市场重新安装同一插件时清掉标记；启动失败页「清除旧插件并重启」清全部标记恢复内嵌。
     */
    @JvmStatic
    fun removedPluginIds(context: Context): Set<String> =
        context.getSharedPreferences(REMOVED_PREFS, Context.MODE_PRIVATE)
            .getStringSet(REMOVED_KEY, emptySet())?.toSet() ?: emptySet()

    @JvmStatic
    fun clearRemovedPlugins(context: Context) {
        context.getSharedPreferences(REMOVED_PREFS, Context.MODE_PRIVATE)
            .edit().remove(REMOVED_KEY).commit()
    }

    private fun markRemoved(context: Context, id: String) {
        val prefs = context.getSharedPreferences(REMOVED_PREFS, Context.MODE_PRIVATE)
        // commit 同步落盘：卸载完立刻杀进程/重启也不能丢标记，否则内嵌包又被释放回来。
        prefs.edit().putStringSet(REMOVED_KEY, removedPluginIds(context) + id).commit()
    }

    private fun clearRemoved(context: Context, id: String) {
        val removed = removedPluginIds(context)
        if (id !in removed) return
        context.getSharedPreferences(REMOVED_PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(REMOVED_KEY, removed - id).commit()
    }

    @Synchronized
    fun uninstall(context: Context, id: String): Boolean {
        require(id.matches(Regex("[a-z][a-z0-9-]{0,39}"))) { "插件编号无效" }
        val files = File(context.noBackupFilesDir, "plugins").listFiles { file ->
            file.isFile && file.name.startsWith("$id-") &&
                (file.name.endsWith(".koreplugin") || file.name.endsWith(".unsigned.zip"))
        }
        val removed = files?.all { listings.remove(it); it.delete() } ?: true
        if (removed) markRemoved(context, id)
        return removed
    }

    @Synchronized
    fun install(context: Context, uri: Uri): InstalledPlugin {
        val root = File(context.noBackupFilesDir, "plugins")
        check(root.isDirectory || root.mkdirs()) { "无法创建插件目录" }
        val temporary = File.createTempFile("incoming-", ".koreplugin", root)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PACKAGE_SIZE) { "插件文件过大" }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            } ?: error("无法读取插件文件")

            // 未签直装（自编版）：plugin-request.json + classes*.dex 的明文包，
            // 与市场签发包并行，签发包原校验路径不变。
            readUnsignedRequest(temporary)?.let { request ->
                val id = request.getString("pluginId")
                require(id.matches(Regex("[a-z][a-z0-9-]{0,39}"))) { "插件编号无效" }
                val abi = pickAbi(request)
                val destination = File(root, "$id-$abi.unsigned.zip")
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                clearRemoved(context, id)
                android.util.Log.i("PluginInstaller", "Installed unsigned $id ($abi)")
                return InstalledPlugin(
                    id, abi, request.optString("pluginVersion", "未知"), destination,
                    extension = true,
                    title = request.optString("title").ifBlank { id },
                    description = request.optString("description"),
                )
            }
            check(!BuildConfig.DEBUG) { "发行插件只能安装到官方发行版" }
            check(NativeIdentity.verify(context)) { "本体发行签名校验失败" }
            val validated = validate(context, temporary)
            val manifest = validated.manifest
            ZipFile(temporary).use { zip ->
                val payload = manifest.getJSONObject("payload")
                zip.getInputStream(zip.getEntry("payload.kpg")).use { input ->
                    verifyIncomingPayload(input, payload.getLong("size"), payload.getString("sha256"))
                }
            }
            // Updating one plugin must not silently break another installed plugin.
            root.listFiles { candidate -> candidate.isFile && candidate.name.endsWith(".koreplugin") && candidate != temporary }
                ?.forEach { candidate ->
                    val existing = runCatching { validate(context, candidate).manifest }.getOrNull() ?: return@forEach
                    if (existing.getString("pluginId") != manifest.getString("pluginId")) {
                        PluginCompatibility.checkPair(manifest, existing)
                        PluginCompatibility.checkPair(existing, manifest)
                    }
                }
            val id = manifest.getString("pluginId")
            val abi = manifest.getJSONArray("abis").getString(0)
            val destination = File(root, "$id-$abi.koreplugin")
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            clearRemoved(context, id)
            android.util.Log.i("PluginInstaller", "Installed $id ($abi)")
            return rememberInstalled(destination, manifest)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /** 未签包识别：有 plugin-request.json 与 classes*.dex，且不是签发包结构。 */
    internal fun readUnsignedRequest(file: File): JSONObject? = runCatching {
        ZipFile(file).use { zip ->
            if (zip.getEntry("plugin.json") != null) return@use null
            val requestEntry = zip.getEntry("plugin-request.json") ?: return@use null
            val hasDex = zip.entries().asSequence().any { it.name.matches(Regex("classes[0-9]*\\.dex")) }
            if (!hasDex) return@use null
            JSONObject(String(zip.getInputStream(requestEntry).use { it.readBytes() }, Charsets.UTF_8))
        }
    }.getOrNull()

    private fun pickAbi(request: JSONObject): String {
        val supported = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        val declared = request.optJSONArray("abis")?.let { array ->
            (0 until array.length()).map { array.getString(it) }
        } ?: emptyList()
        return supported.firstOrNull { it in declared } ?: supported.first()
    }

    internal fun verifyIncomingPayload(input: java.io.InputStream, size: Long, expected: String) {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= size) { "插件载荷长度异常，请重新下载" }
            md.update(buffer, 0, n)
        }
        require(total == size && hex(md.digest()) == expected) { "插件文件校验失败，请重新下载后再安装" }
    }

    @JvmStatic
    fun validate(context: Context, file: File): Validated =
        readSignedPackage(context, file).also { PluginCompatibility.check(it.manifest, hostCatalog(context)) }

    /** Bootstrap checks host and peer contracts together, after authenticating every candidate. */
    @JvmStatic
    fun readSignedPackage(context: Context, file: File): Validated {
        ZipFile(file).use { zip ->
            val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
            val names = entries.map { it.name }
            require(names.size == names.toSet().size) { "插件包含有重复文件" }
            require(names.toSet() == setOf("plugin.json", "plugin.sig", "payload.kpg")) { "插件包结构无效" }
            require(zip.getEntry("plugin.json").size in 1..MAX_MANIFEST_SIZE.toLong()) { "插件清单过大" }
            require(zip.getEntry("plugin.sig").size in 1..MAX_SIGNATURE_SIZE.toLong()) { "插件签名大小无效" }
            require(zip.getEntry("payload.kpg").size in 1..MAX_PACKAGE_SIZE) { "插件载荷大小无效" }
            val manifestBytes = zip.getInputStream(zip.getEntry("plugin.json")).use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_MANIFEST_SIZE) { "插件清单过大" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            require(manifestBytes.size <= MAX_MANIFEST_SIZE) { "插件清单过大" }
            val manifest = JSONObject(String(manifestBytes, Charsets.UTF_8))
            require(manifest.getInt("schema") in 1..2) { "不支持的插件格式" }
            require(manifest.getString("applicationId") == BuildConfig.APPLICATION_ID) { "插件不适用于此软件" }
            require(manifest.getString("variant") == BuildConfig.FLAVOR) { "插件与本体版本不匹配" }
            val id = manifest.getString("pluginId")
            require(id.matches(Regex("[a-z][a-z0-9-]{0,39}"))) { "插件编号无效" }
            require(manifest.optString("pluginVersion").matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+|[0-9]+"))) { "插件版本无效" }
            require(manifest.optString("kind", "builtin") in setOf("builtin", "extension")) { "不支持的插件类型" }
            require(manifest.optString("title").length <= 40 && manifest.optString("description").length <= 200) { "插件说明过长" }

            val encodedCertificate = Base64.decode(manifest.getString("signingCertificate"), Base64.DEFAULT)
            val certificateHash = hex(sha(encodedCertificate))
            require(certificateHash == BuildConfig.RELEASE_CERTIFICATE_SHA256) { "插件不是官方发行版本" }
            require(manifest.getString("signerSha256") == certificateHash) { "插件签发者信息无效" }
            val signature = zip.getInputStream(zip.getEntry("plugin.sig")).use { it.readBytes() }
            val sealedAbi = manifest.getJSONArray("abis").getString(0)
            val manifestDigest = hex(sha(manifestBytes))
            // A package that already passed the RSA check keeps a token derived from the plugin key and
            // the manifest digest; matching it proves the manifest is the one we verified last time.
            val tokenFile = File(file.parentFile, ".$id-$sealedAbi.token")
            val cachedToken = runCatching { tokenFile.takeIf { it.isFile }?.readText() }.getOrNull()
            val expectedToken = NativeIdentity.pluginToken(context, id, sealedAbi, manifestDigest)
            val trusted = cachedToken != null && expectedToken != null &&
                cachedToken == hex(expectedToken)
            if (!trusted) {
                val certificate = CertificateFactory.getInstance("X.509")
                    .generateCertificate(encodedCertificate.inputStream()) as X509Certificate
                val verifier = Signature.getInstance(if (certificate.publicKey.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
                verifier.initVerify(certificate)
                verifier.update(manifestBytes)
                require(verifier.verify(signature)) { "插件签名无效" }
                if (expectedToken != null) {
                    runCatching { tokenFile.writeText(hex(expectedToken)) }
                }
            }
            val supportedAbis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
            val pluginAbis = manifest.getJSONArray("abis").let { array -> (0 until array.length()).map { array.getString(it) } }
            require(pluginAbis.size == 1 && pluginAbis.single() in supportedAbis) { "请选择与设备匹配的插件版本" }
            // 发行公钥只存在于 native：这段 Kotlin 被删掉也拿不到插件密钥
            val payloadKey = NativeIdentity.pluginKey(
                context, id, sealedAbi, manifest.getJSONObject("payload").getString("plainSha256"),
                manifestBytes, signature,
            )
            require(payloadKey != null) { "插件不是官方发行版本" }

            val payloadInfo = manifest.getJSONObject("payload")
            require(payloadInfo.getString("path") == "payload.kpg") { "插件载荷路径无效" }
            // Size is checked here; the payload digest is proven by the GCM tag when it is decrypted,
            // so hashing tens of megabytes again on every launch only costs startup time.
            require(zip.getEntry("payload.kpg").size == payloadInfo.getLong("size")) { "插件文件已损坏或被修改" }
            require(Base64.decode(payloadInfo.getString("iv"), Base64.DEFAULT).size == 12) { "插件加密信息无效" }
            val files = manifest.getJSONArray("files")
            require(files.length() > 0) { "插件没有可安装内容" }
            val paths = HashSet<String>()
            for (index in 0 until files.length()) {
                val file = files.getJSONObject(index)
                val path = file.getString("path")
                require(!path.startsWith('/') && path.split('/').none { it == ".." } && paths.add(path)) { "插件文件清单无效" }
                require(file.getLong("size") >= 0 && file.getString("sha256").matches(digestPattern)) { "插件文件摘要无效" }
            }
            return Validated(manifest, payloadKey, manifestBytes, signature)
        }
    }

    private var cachedCatalog: Pair<String, JSONObject>? = null

    /** The host catalog (~2 MB of JSON) only changes with the installed APK; parse it once per APK. */
    @Synchronized
    private fun hostCatalog(context: Context): JSONObject {
        ReleaseIntegrity.manifest?.let { return it }
        val apk = File(context.applicationInfo.sourceDir)
        val identity = apk.path + ':' + apk.length() + ':' + apk.lastModified()
        cachedCatalog?.let { (key, catalog) -> if (key == identity) return catalog }
        val catalog = ZipFile(apk).use { host ->
            JSONObject(host.getInputStream(host.getEntry("assets/koreplay/protection.json")).use { String(it.readBytes(), Charsets.UTF_8) })
        }
        cachedCatalog = identity to catalog
        return catalog
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    private const val REMOVED_PREFS = "plugin-removed"
    private const val REMOVED_KEY = "ids"
    private val digestPattern = Regex("[0-9a-f]{64}")
    internal const val MAX_PACKAGE_SIZE = 256L * 1024 * 1024
    private const val MAX_MANIFEST_SIZE = 8 * 1024 * 1024
    private const val MAX_SIGNATURE_SIZE = 64 * 1024
}
