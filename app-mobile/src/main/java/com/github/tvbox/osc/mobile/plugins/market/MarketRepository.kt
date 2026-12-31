package com.github.tvbox.osc.mobile.plugins.market

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.FileProvider
import com.github.tvbox.osc.mobile.BuildConfig
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipException
import java.util.zip.ZipFile
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

internal class MarketRepository(private val context: Context) {
    private val preferences = context.getSharedPreferences("plugin-market", Context.MODE_PRIVATE)
    private val cache = File(context.noBackupFilesDir, "market/catalog.json")
    private val cacheLock = Any()
    private val network by lazy { MarketNetwork() }
    // 浏览插件市场直接用影视车自己的市场，地址预填好，不需要用户自己填写；
    // 旧版本保存的空白、官方 Koreplay 或第三方（JmwPower 等）市场地址自动迁移覆盖为影视车官网清单。
    val sourceUrl: String get() {
        val saved = preferences.getString("source", DEFAULT_MARKET_SOURCE).orEmpty().trim()
        if (saved.isNotBlank() && !isForeignMarketSource(saved)) return saved
        if (saved != DEFAULT_MARKET_SOURCE) {
            preferences.edit().putString("source", DEFAULT_MARKET_SOURCE).putLong("checkedAt", 0).apply()
            synchronized(cacheLock) { cache.delete() }
        }
        return DEFAULT_MARKET_SOURCE
    }
    val proxyPrefix: String get() = preferences.getString("proxy", "").orEmpty()
    val checkedAt: Long get() = preferences.getLong("checkedAt", 0)
    val homeUpdateNoticesEnabled: Boolean get() = preferences.getBoolean("homeNotices", true)
    val ignoredHomeUpdates: Map<String, String> get() = parseIgnoredHomeUpdates(preferences.getString("ignoredUpdates", "").orEmpty())

    fun setHomeUpdateNoticesEnabled(enabled: Boolean) { preferences.edit().putBoolean("homeNotices", enabled).apply() }
    fun ignoreHomeUpdates(updates: List<MarketUpdate>): Map<String, String> {
        val additions = updates.associate { it.entryId to it.latestVersion }
        val ignored = (additions + (ignoredHomeUpdates - additions.keys)).entries.take(500).associate { it.toPair() }
        preferences.edit().putString("ignoredUpdates", JSONObject(ignored).toString()).apply()
        return ignored
    }

    fun saveSource(source: String, prefix: String) = synchronized(cacheLock) {
        // 留空或填官方地址都直接落到影视车自己的市场，不需要用户自己填写。
        val effective = source.trim().takeIf { it.isNotBlank() && !isForeignMarketSource(it) } ?: DEFAULT_MARKET_SOURCE
        marketDownloadAddress(effective, prefix)
        val changed = effective != sourceUrl
        preferences.edit().putString("source", effective).putString("proxy", prefix).putLong("checkedAt", 0).commit()
        if (changed) cache.delete()
        Unit
    }

    fun cachedCatalog(): MarketCatalog? = synchronized(cacheLock) {
        if (sourceUrl.isBlank() || !cache.isFile) null else
            runCatching { parseMarketCatalog(cache.readText(), sourceUrl) }.getOrNull()
                ?.takeIf { catalog ->
                    // 旧第三方市场缓存（JmwPower 等）直接丢弃，避免顶着影视车地址显示别家市场。
                    val name = catalog.name.lowercase()
                    "jmw" !in name && "dsplayer" !in name
                } ?: run { cache.delete(); null }
    }

    suspend fun loadCatalog(source: String, prefix: String): MarketCatalog {
        val raw = network.text(marketDownloadAddress(source, prefix), MAX_CATALOG_BYTES)
        val catalog = parseMarketCatalog(raw, source)
        synchronized(cacheLock) { if (source == sourceUrl && prefix == proxyPrefix) {
            cache.parentFile?.mkdirs()
            val temporary = File(cache.parentFile, "catalog.json.tmp")
            try {
                temporary.writeText(raw)
                java.nio.file.Files.move(temporary.toPath(), cache.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } finally { temporary.delete() }
            preferences.edit().putLong("checkedAt", System.currentTimeMillis()).apply()
        } }
        return catalog
    }

    fun installedState(current: PluginMarketState): PluginMarketState {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val host = readMarketProtection(context)
        val packageCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode.toLong()
        val identity = resolveMarketHostIdentity(host, packageCode, BuildConfig.DEBUG,
            BuildConfig.HOST_COMPONENT_VERSION, BuildConfig.HOST_COMPONENT_VERSION_CODE.toLong())
        val installed = PluginPackageInstaller.installedPlugins(context)
        val guards = linkedMapOf<String, String>()
        val guardPath = Regex("lib/([^/]+)/libmobile_guard\\.so")
        host?.optJSONArray("files")?.let { files ->
            for (index in 0 until files.length()) {
                val item = files.getJSONObject(index)
                val match = guardPath.matchEntire(item.optString("path"))
                if (match != null) guards[match.groupValues[1]] = item.getString("sha256")
            }
        }
        return current.copy(
            installedVersions = installedVersionHints(installed.mapTo(hashSetOf()) { it.file }) + installed.associate { it.id to it.version },
            hostVersion = identity.version,
            hostVersionCode = identity.versionCode,
            hostVersionKnown = identity.versionKnown,
            hostVersionLabel = identity.label,
            releaseInstallSupported = identity.installSupported,
            installationUnsupportedReason = identity.unsupportedReason,
            hostApi = host?.optJSONObject("pluginSystem")?.optInt("hostApi"),
            supportedAbis = (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).toList(),
            deviceAbis = Build.SUPPORTED_ABIS.toList(),
            sdkInt = Build.VERSION.SDK_INT,
            guardDigests = guards,
            acceptsSignedGuardChanges = host?.optJSONObject("pluginSystem")?.optBoolean("acceptsSignedGuardChanges") == true,
        )
    }

    /** Retain update hints when a host upgrade makes an installed plugin's old ABI contract unusable.
     * These local manifest values are display metadata only; every installation still validates its signature and contracts. */
    private fun installedVersionHints(known: Set<File>): Map<String, String> {
        val versions = linkedMapOf<String, String>()
        File(context.noBackupFilesDir, "plugins").listFiles { file -> file !in known && file.isFile && file.name.endsWith(".koreplugin") }
            ?.forEach { file -> runCatching {
                ZipFile(file).use { zip ->
                    val item = zip.getEntry("plugin.json") ?: return@use
                    require(item.size in 1..8L * 1024 * 1024)
                    val raw = zip.getInputStream(item).use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) { val count = input.read(buffer); if (count < 0) break
                            require(out.size() + count <= 8 * 1024 * 1024); out.write(buffer, 0, count) }
                        out.toString("UTF-8")
                    }
                    val manifest = JSONObject(raw)
                    val id = manifest.getString("pluginId")
                    val version = manifest.getString("pluginVersion")
                    val abi = manifest.getJSONArray("abis").getString(0)
                    require(id.matches(Regex("[a-z][a-z0-9-]{0,39}")) && version.matches(Regex("[0-9]+(?:\\.[0-9]+){0,3}")))
                    require(file.name == "$id-$abi.koreplugin")
                    versions[id] = version
                }
            } }
        return versions
    }

    suspend fun download(entry: MarketEntry, version: MarketVersion, prefix: String, progress: (Long, Long?) -> Unit): File =
        network.download(marketDownloadAddress(version.url, prefix), File(context.cacheDir, "market-downloads"),
            if (entry.kind == "host") MAX_APK_BYTES else PluginPackageInstaller.MAX_PACKAGE_SIZE, progress)

    fun verifyDownload(file: File, version: MarketVersion, active: () -> Boolean = { true }) {
        verifyMarketDownload(file, version, active)
    }

    fun installPlugin(file: File, entry: MarketEntry, version: MarketVersion) {
        // 未签包（自编版市场）：plugin-request.json + classes*.dex，先与所选条目绑定再直装，
        // 与插件管理手动安装走同一条未签路径；签发包仍走下面的官方校验。
        PluginPackageInstaller.readUnsignedRequest(file)?.let { request ->
            val abis = request.optJSONArray("abis")?.let { array ->
                (0 until array.length()).map { array.getString(it) }
            } ?: emptyList()
            require(request.getString("pluginId") == entry.id &&
                request.optString("pluginVersion") == version.version &&
                (abis.isEmpty() || version.abi in abis)) { "插件包与所选目录条目不符，请联系市场维护者" }
            PluginPackageInstaller.install(context, Uri.fromFile(file))
            return
        }
        check(!BuildConfig.DEBUG) { "当前为开发版，无法安装官方发行插件；请安装正式本体后使用市场安装" }
        // A catalog may point at a different, otherwise correctly signed package: bind it to the selection first.
        val manifest = PluginPackageInstaller.validate(context, file).manifest
        require(manifest.getString("pluginId") == entry.id && manifest.getString("pluginVersion") == version.version &&
            manifest.getJSONArray("abis").getString(0) == version.abi) { "插件包与所选目录条目不符，请联系市场维护者" }
        PluginPackageInstaller.install(context, Uri.fromFile(file))
    }

    fun prepareApk(file: File, version: MarketVersion): File {
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
            ?: error("下载文件不是可安装的 APK")
        require(archive.packageName == context.packageName) { "APK 包名与当前本体不同，无法作为本体更新安装" }
        @Suppress("DEPRECATION")
        val installed = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        @Suppress("DEPRECATION")
        require(!archive.signatures.isNullOrEmpty() && archive.signatures.orEmpty().toSet() == installed.signatures.orEmpty().toSet()) {
            "APK 签名与当前本体不一致，已阻止安装"
        }
        val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else @Suppress("DEPRECATION") archive.versionCode.toLong()
        require(version.versionCode == null || code == version.versionCode) { "APK 版本与市场目录不符，请刷新市场后重试" }
        val installedCode = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else @Suppress("DEPRECATION") installed.versionCode.toLong()
        hostApkDowngradeReason(installedCode, code)?.let { error(it) }
        val componentVersion = ZipFile(file).use { apk ->
            apk.getEntry("assets/koreplay/protection.json")?.let { manifest ->
                apk.getInputStream(manifest).use { JSONObject(it.reader(Charsets.UTF_8).readText()).optString("releaseVersion") }
            }
        }
        require(componentVersion == null || componentVersion == version.version) { "APK 本体版本与所选市场版本不符" }
        val directory = File(context.cacheDir, "market-apks").apply { mkdirs() }
        // Only the complete verified APK is shared with the system package installer.
        val destination = File(directory, "koreplay-${version.sha256.take(16)}.apk")
        java.nio.file.Files.move(file.toPath(), destination.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        return destination
    }

    /** False means the settings page was opened; the UI keeps an explicit 'continue installation' action. */
    fun launchApkInstaller(file: File): Boolean {
        check(file.isFile) { "安装文件已清理，请重新下载" }
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return true
    }

    private fun isForeignMarketSource(source: String): Boolean {
        val value = source.lowercase()
        if ("yingshiche.pages.dev" in value) return false
        return "ingriddaleusag-dotcom" in value || "koreplay-site" in value ||
            "jmwpower" in value || "dsplayer" in value || value.endsWith("catalog.json")
    }

    companion object {
        const val DEFAULT_MARKET_SOURCE = "https://yingshiche.pages.dev/plugins.json"
        const val MAX_CATALOG_BYTES = 16L * 1024 * 1024
        const val MAX_APK_BYTES = 512L * 1024 * 1024
    }
}

/** Standalone, cancellable transport with Android's normal TLS trust and hostname verification. */
internal class MarketNetwork(private val calls: Call.Factory = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).followRedirects(true).build()) {
    suspend fun text(address: String, limit: Long): String = transfer(address, limit) { response, active ->
        val output = java.io.ByteArrayOutputStream()
        readResponse(response, limit, active) { bytes, count, _, _ -> output.write(bytes, 0, count) }
        String(output.toByteArray(), Charsets.UTF_8).removePrefix("\uFEFF")
    }

    suspend fun download(address: String, directory: File, limit: Long, progress: (Long, Long?) -> Unit): File {
        val temporary = withContext(kotlinx.coroutines.Dispatchers.IO) {
            check(directory.isDirectory || directory.mkdirs()) { "无法创建下载目录" }
            File.createTempFile("market-", ".download", directory)
        }
        return try {
            transfer(address, limit, onAborted = { temporary.delete() }) { response, active ->
                var lastUpdate = 0L
                temporary.outputStream().use { output ->
                    progress(0, response.body()?.contentLength()?.takeIf { it >= 0 })
                    readResponse(response, limit, active) { bytes, count, received, total ->
                        output.write(bytes, 0, count)
                        val now = System.nanoTime()
                        if (now - lastUpdate >= 100_000_000L || received == total) { progress(received, total); lastUpdate = now }
                    }
                }
                temporary
            }
        } catch (error: Throwable) { temporary.delete(); throw error }
    }

    private fun readResponse(response: Response, limit: Long, active: () -> Boolean,
        write: (ByteArray, Int, Long, Long?) -> Unit) {
        if (!response.isSuccessful) throw IOException("请求失败（HTTP ${response.code()}）")
        val body = response.body() ?: throw IOException("服务器返回内容为空")
        if (body.contentType()?.subtype()?.contains("html", true) == true)
            throw IOException("链接返回的是网页，请填写 JSON 或安装文件的直接链接")
        val total = body.contentLength().takeIf { it >= 0 }
        if (total != null && total > limit) throw IOException("文件超过允许大小")
        var received = 0L
        body.byteStream().use { input ->
            val buffer = ByteArray(65536)
            while (active()) {
                val count = input.read(buffer)
                if (count < 0) break
                received += count
                if (received > limit) throw IOException("文件超过允许大小")
                write(buffer, count, received, total)
            }
        }
        if (!active()) throw CancellationException("已取消下载")
        if (received == 0L || (total != null && received != total)) throw IOException("下载不完整，请重试")
    }

    private suspend fun <T> transfer(
        address: String,
        limit: Long,
        onAborted: () -> Unit = {},
        read: (Response, () -> Boolean) -> T,
    ): T {
        require(limit > 0)
        val url = marketHttpUrl(address)
        val completed = CompletableDeferred<Unit>()
        try {
            return suspendCancellableCoroutine { continuation ->
                val call = calls.newCall(Request.Builder().url(url).header("Accept", "application/json, application/octet-stream, */*").build())
                // SSLSocket.close() 不能在主线程执行（会触发 NetworkOnMainThreadException 导致取消失败），转后台线程取消连接
                continuation.invokeOnCancellation {
                    marketCancelExecutor.execute { runCatching { call.cancel() } }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!continuation.isActive) onAborted()
                        completed.complete(Unit)
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use {
                                if (!continuation.isActive) return
                                val result = read(it) { continuation.isActive }
                                if (continuation.isActive) continuation.resume(result)
                            }
                        } catch (error: Throwable) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        } finally {
                            if (!continuation.isCompleted || continuation.isCancelled) onAborted()
                            completed.complete(Unit)
                        }
                    }
                })
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { withTimeoutOrNull(1_500L) { completed.await() } }
            throw cancelled
        }
    }
}

private val marketCancelExecutor = Executors.newCachedThreadPool { task ->
    Thread(task, "market-cancel").apply { isDaemon = true }
}

internal fun marketHttpUrl(address: String): HttpUrl = HttpUrl.parse(address.trim())
    ?: throw IllegalArgumentException("请输入有效的 HTTP 或 HTTPS 链接")

internal fun verifyMarketDownload(file: File, version: MarketVersion, active: () -> Boolean = { true }) {
    require(file.length() == version.size) { "下载文件大小与目录不符，请刷新市场后重试" }
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            if (!active()) throw CancellationException("已取消下载")
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    if (!active()) throw CancellationException("已取消下载")
    require(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }.equals(version.sha256, true)) {
        "下载文件校验失败，请切换线路或联系市场维护者"
    }
}

internal fun marketDownloadAddress(address: String, prefix: String): String {
    val target = marketHttpUrl(address).toString()
    val head = prefix.trim()
    if (head.isEmpty()) return target
    val combined = if (head.contains("{url}")) head.replace("{url}", target)
        else (if (head.endsWith('/') || head.endsWith('=') || head.endsWith('?')) head else "$head/") + target
    return marketHttpUrl(combined).toString()
}

internal fun parseMarketCatalog(raw: String, source: String): MarketCatalog {
    val base = marketHttpUrl(source)
    val root = JSONObject(raw.removePrefix("\uFEFF"))
    require(root.getInt("schemaVersion") == 1) { "不支持的市场 JSON 格式，请使用 schemaVersion: 1" }
    val items = root.optJSONArray("currentEntries") ?: root.getJSONArray("entries")
    require(items.length() <= 500) { "市场条目过多" }
    val ids = hashSetOf<String>()
    var count = 0
    val entries = (0 until items.length()).map { index ->
        val item = items.getJSONObject(index)
        val id = item.getString("id")
        require(id.matches(Regex("[a-z][a-z0-9-]{0,39}")) && ids.add(id)) { "市场插件编号无效或重复" }
        val kind = item.getString("kind")
        require(kind == "host" || kind == "plugin") { "市场条目类型必须为 host 或 plugin" }
        val releases = item.getJSONArray("versions")
        count += releases.length()
        require(count <= 20000) { "市场版本条目过多" }
        val identities = hashSetOf<String>()
        val versions = (0 until releases.length()).map { releaseIndex ->
            val value = releases.getJSONObject(releaseIndex)
            val version = value.getString("version")
            val abi = value.getString("abi")
            require(version.matches(Regex("v?[0-9]+(?:\\.[0-9]+){0,3}(?:[-+][0-9A-Za-z.-]+)?")) &&
                version.length <= 80 && abi.matches(Regex("[A-Za-z0-9_-]{1,40}")) && identities.add("$version/$abi")) {
                "市场版本或架构无效，或出现重复版本"
            }
            val url = base.resolve(value.getString("url")) ?: error("市场下载链接无效")
            val size = value.getLong("size")
            val hash = value.getString("sha256").lowercase()
            val maximumSize = if (kind == "host") MarketRepository.MAX_APK_BYTES else PluginPackageInstaller.MAX_PACKAGE_SIZE
            require(size in 1..maximumSize && hash.matches(Regex("[0-9a-f]{64}"))) { "市场文件大小或 SHA-256 无效" }
            val minSdk = value.optInt("minSdk", 26)
            require(minSdk in 1..10000) { "最低 Android 版本无效" }
            MarketVersion(version, abi, url.toString(), size, hash,
                notes = value.optString("notes").take(32768), publishedAt = value.optString("publishedAt").take(80),
                versionCode = value.optionalLong("versionCode"), minHostVersion = value.optionalString("minHostVersion"),
                maxHostVersion = value.optionalString("maxHostVersion"), minSdk = minSdk,
                minHostApi = value.optionalLong("minHostApi")?.toInt(), maxHostApi = value.optionalLong("maxHostApi")?.toInt(),
                guardSha256 = value.optionalString("guardSha256"),
                incompatibleHostVersions = if (kind != "plugin") emptyList() else
                    value.optJSONArray("incompatibleHostVersions")?.let { list ->
                        require(list.length() <= 2000) { "本体版本提示过多" }
                        (0 until list.length()).mapNotNull { (list.opt(it) as? String)?.removePrefix("v") }
                            .filter { it.matches(Regex("[0-9]{1,9}(?:[.][0-9]{1,9}){1,3}")) }
                            .distinct().sortedWith { a, b -> compareMarketVersions(b, a) }
                    }.orEmpty())
        }.sortedWith { a, b -> compareMarketVersions(b.version, a.version).takeIf { it != 0 } ?: a.abi.compareTo(b.abi) }
        val iconValue = item.optionalString("icon")?.trim().orEmpty()
        require(iconValue.length <= 2048) { "插件图标链接过长" }
        val icon = if (iconValue.isEmpty()) "" else base.resolve(iconValue)?.toString() ?: error("插件图标必须为 HTTP 或 HTTPS 链接")
        require(icon.length <= 4096) { "插件图标链接过长" }
        MarketEntry(id, item.optString("name", id).take(100), kind, item.optString("description").take(4000), versions, icon)
    }
    require(entries.count { it.kind == "host" } <= 1) { "一个市场只能有一个本体条目" }
    val mirrors = root.optJSONArray("mirrors")?.let { values ->
        require(values.length() <= 20) { "加速线路过多" }
        (0 until values.length()).map { index ->
            val mirror = values.getJSONObject(index)
            val prefix = mirror.getString("prefix").trim()
            require(prefix.length <= 2048 && prefix.isNotEmpty()) { "加速头无效" }
            marketDownloadAddress(source, prefix)
            MarketMirror(mirror.optString("name", "加速线路 ${index + 1}").take(80), prefix)
        }
    }.orEmpty()
    return MarketCatalog(root.optString("name", "插件市场").take(100), root.optString("description").take(4000),
        root.optString("updatedAt").take(80), mirrors, entries)
}

private fun JSONObject.optionalString(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
private fun JSONObject.optionalLong(key: String): Long? = if (isNull(key)) null else getLong(key)

internal fun readMarketHostIdentity(context: Context): MarketHostIdentity {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    return resolveMarketHostIdentity(readMarketProtection(context), code, BuildConfig.DEBUG,
        BuildConfig.HOST_COMPONENT_VERSION, BuildConfig.HOST_COMPONENT_VERSION_CODE.toLong())
}

private fun readMarketProtection(context: Context): JSONObject? =
    com.github.tvbox.osc.mobile.security.ReleaseIntegrity.manifest ?: runCatching {
        ZipFile(context.applicationInfo.sourceDir).use { apk ->
            val entry = apk.getEntry("assets/koreplay/protection.json") ?: return@use null
            require(entry.size in 1..4L * 1024 * 1024)
            apk.getInputStream(entry).use { JSONObject(it.reader(Charsets.UTF_8).readText()) }
        }
    }.getOrNull()

/** The product versionName (for example 1.6.0) never identifies the separately released host component. */
internal fun resolveMarketHostIdentity(protection: JSONObject?, packageVersionCode: Long, debug: Boolean,
    debugComponentVersion: String = "", debugComponentVersionCode: Long = 0): MarketHostIdentity {
    if (debug) {
        val known = debugComponentVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")) && debugComponentVersionCode > 0
        return MarketHostIdentity(version = if (known) debugComponentVersion else "",
            versionCode = if (known) debugComponentVersionCode else 0,
            label = if (known) "本体 v$debugComponentVersion（开发版）" else "开发版 · 组件版本未知",
            installSupported = false,
            unsupportedReason = "当前为开发版，无法安装官方发行插件或覆盖安装正式本体。请安装正式本体后使用市场安装。")
    }
    val version = protection?.optString("releaseVersion").orEmpty()
    val code = protection?.optLong("versionCode", 0) ?: 0
    if (!version.matches(Regex("[0-9]+(?:\\.[0-9]+){1,3}")) || code <= 0 || code != packageVersionCode)
        return MarketHostIdentity(label = "本体组件版本未知", installSupported = false,
            unsupportedReason = "本体组件版本信息缺失或与安装包不一致，请重新安装正式本体")
    return MarketHostIdentity(version, code, "本体 v$version", installSupported = true)
}

internal fun parseIgnoredHomeUpdates(raw: String): Map<String, String> {
    if (raw.isBlank() || raw.length > 65536) return emptyMap()
    return runCatching {
        val value = JSONObject(raw)
        require(value.length() <= 500)
        value.keys().asSequence().map { id ->
            val version = value.getString(id)
            require(id.matches(Regex("[a-z][a-z0-9-]{0,39}")) && version.length in 1..80)
            id to version
        }.toMap()
    }.getOrDefault(emptyMap())
}

internal fun marketNetworkFailure(error: Throwable): String = when (error) {
    is UnknownHostException -> "无法解析服务器地址，请检查链接、网络或切换加速线路"
    is ConnectException -> "无法连接服务器，请检查网络、端口或切换线路"
    is SocketTimeoutException -> "网络请求超时，请重试或切换加速线路"
    is SSLPeerUnverifiedException -> "HTTPS 主机名与证书不匹配，请检查服务器地址和证书"
    is SSLHandshakeException -> "HTTPS 证书验证失败，请检查设备日期、服务器证书链或已安装的 CA 证书"
    is SSLException -> "HTTPS 连接失败，请检查服务器 TLS 配置或切换线路"
    is ZipException -> "下载文件不是有效安装包，请刷新市场后重试"
    is org.json.JSONException -> "市场 JSON 格式有误，请检查目录文件是否符合 schemaVersion: 1"
    else -> error.message ?: "操作失败，请重试"
}
