package com.github.tvbox.osc.mobile.node

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.github.tvbox.osc.mobile.ui.local.LocalConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest

/** 一条 node 接口（与普通接口同存于 HawkConfig.API_LINE_LIST，靠 URL 分流） */
data class NodeJsApi(val name: String, val url: String) {
    val isLocal: Boolean get() = !url.startsWith("http", ignoreCase = true)
}

/**
 * node 接口的判定与缓存键。接口列表本身由「接口配置」页维护，
 * 这里只做 URL 识别、目录归一化和当前项读取。
 */
object NodeJsApiStore {
    private const val CACHE_ROOT = "nodejs_cache"
    private const val KEY_START_PENDING = "nodejs_start_pending_url"

    // 防堵标记：Node 真正开始启动前落盘，成功或正常失败后清除。若下次冷启动
    // 还看到标记，说明上个进程是在启动中途强退/被杀的（libnode 在同进程，
    // 原生崩溃救不回来），本次就暂停自动启动这个接口，先让用户进首页/设置
    // 切换接口；手动在接口页点它重试时再解除。只拦自动启动，不删接口。
    @Volatile private var startGuardChecked = false
    @Volatile private var startBlockedUrl = ""

    fun consumeCrashedStartup(url: String): Boolean {
        if (url.isBlank()) return false
        if (startGuardChecked) return startBlockedUrl == url
        startGuardChecked = true
        val pending = Hawk.get<String>(KEY_START_PENDING, "").orEmpty()
        if (pending.isNotEmpty()) Hawk.delete(KEY_START_PENDING)
        if (pending == url) startBlockedUrl = url
        return startBlockedUrl == url
    }

    fun markStartupPending(url: String) {
        if (url.isNotBlank()) Hawk.put(KEY_START_PENDING, url)
    }

    fun clearStartupPending(url: String) {
        if (Hawk.get<String>(KEY_START_PENDING, "").orEmpty() == url) {
            Hawk.delete(KEY_START_PENDING)
        }
    }

    /** 用户在接口页手动重试：解除本次暂停，允许再启动一次。 */
    fun clearStartupBlock(url: String) {
        if (startBlockedUrl == url) startBlockedUrl = ""
        clearStartupPending(url)
    }

    private fun cachePolicyKey(url: String) = "nodejs_cache_duration_${md5(normalizeUrlForCache(url))}"

    // By default, validate remote MD5 on every launch. Reuse without
    // network access only for the duration explicitly chosen for this entry.
    fun cacheDurationMinutes(url: String): Int = Hawk.get(cachePolicyKey(url), 0).coerceAtLeast(0)

    fun setCacheDurationMinutes(url: String, minutes: Int) {
        if (minutes <= 0) Hawk.delete(cachePolicyKey(url)) else Hawk.put(cachePolicyKey(url), minutes)
    }

    fun isNodeUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val name = if (clean.startsWith('/')) {
            // Literal # and ? are valid filesystem characters, not URL delimiters.
            clean.substringAfterLast('/')
        } else runCatching {
            val uri = Uri.parse(clean)
            if (uri.scheme.equals("assets", ignoreCase = true)) null else uri.lastPathSegment
        }.getOrNull()
        return name.equals("index.js.md5", ignoreCase = true)
    }

    fun activeUrl(): String {
        val current = Hawk.get(HawkConfig.API_URL, "").orEmpty().trim()
        return if (isNodeUrl(current)) current else ""
    }

    /** 只同步内存镜像，不改 HawkConfig.API_URL（由接口配置页写入） */
    fun setActive(url: String) {
        if (NodeSpiderRegistry.activeConfigUrl.value == url) return
        NodeSpiderRegistry.activeConfigUrl.value = url
        NodeSpiderRegistry.clearSpiders()
    }

    fun clearActive() {
        NodeSpiderRegistry.activeConfigUrl.value = ""
        NodeSpiderRegistry.clearSpiders()
    }

    fun list(): List<NodeJsApi> {
        val lines: List<String> = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
        return lines.mapNotNull { line ->
            val url = HistoryHelper.getApiLineUrl(line)
            if (!isNodeUrl(url)) return@mapNotNull null
            val name = HistoryHelper.getApiLineName(line).ifBlank { url }
            NodeJsApi(name, url)
        }
    }

    fun nameOf(url: String): String =
        list().firstOrNull { it.url == url }?.name ?: url

    /**
     * Keep the saved source if present, otherwise use list order. indexs=1 and baseset are valid home
     * sources, not reasons to skip a source.
     */
    fun preferredSource(): com.github.tvbox.osc.bean.SourceBean? {
        val nodes = com.github.tvbox.osc.api.ApiConfig.get().getSwitchSourceBeanList()
            .filter { com.github.tvbox.osc.api.ApiConfig.isNodeJsSource(it) }
        val saved = Hawk.get(HawkConfig.HOME_API, "").orEmpty().removePrefix("nodejs_")
        return nodes.firstOrNull { saved.isNotEmpty() && it.key.removePrefix("nodejs_") == saved }
            ?: nodes.firstOrNull { it.hide != 1 }
            ?: nodes.firstOrNull()
    }

    fun isLocal(url: String): Boolean = !url.startsWith("http", ignoreCase = true)

    /** Resolves picker URLs before the Node runtime accesses the original or imported package. */
    fun localEntryFile(url: String, context: Context? = null): File? = runCatching {
        val raw = url.trim()
        if (raw.isEmpty()) return@runCatching null
        // A plain filesystem path may contain literal #, ? and % characters.
        if (raw.startsWith('/')) return@runCatching File(raw)
        val uri = Uri.parse(raw)
        when (uri.scheme?.lowercase(java.util.Locale.ROOT)) {
            null -> File(raw)
            "file" -> uri.path?.takeIf { uri.authority.isNullOrEmpty() || uri.authority == "localhost" }?.let(::File)
            "clan" -> if (uri.authority == "localhost") {
                uri.path?.let { File(Environment.getExternalStorageDirectory(), it.removePrefix("/")) }
            } else null
            "content" -> context?.let { LocalConfig.fromContentUri(it, uri) }?.let(::File)
            else -> null
        }
    }.getOrNull()

    fun localIndexFile(url: String): File? {
        val file = localEntryFile(url) ?: return null
        return if (file.exists()) file else file.parentFile?.let { File(it, "index.js") }?.takeIf { f -> f.exists() }
    }

    data class LocalPackage(val entry: File, val index: File, val expectedMd5: String)

    /** Shared by the picker and runtime; inspecting a package never changes the source files. */
    fun validateLocalPackage(entry: File): LocalPackage {
        if (!entry.name.equals("index.js.md5", ignoreCase = true)) {
            throw IOException("Node 接口请选择 index.js.md5，并保留同目录的 index.js")
        }
        if (!entry.isFile || !entry.canRead()) throw IOException("本地 index.js.md5 不存在或无法读取：${entry.path}")
        if (entry.length() !in 1..4096) throw IOException("本地 index.js.md5 格式无效")
        val expected = Regex("(?i)\\b[0-9a-f]{32}\\b").find(entry.readText(Charsets.UTF_8))?.value?.lowercase()
            ?: throw IOException("本地 index.js.md5 格式无效")
        val index = File(entry.parentFile ?: throw IOException("无效的 Node 配置目录：${entry.path}"), "index.js")
        if (!index.isFile || !index.canRead()) throw IOException("本地 index.js 不存在或无法读取：${index.path}")
        if (fileMd5(index) != expected) {
            throw IOException("本地 index.js 校验失败，请重新选择完整配置包，确保 index.js 与 index.js.md5 配套")
        }
        return LocalPackage(entry, index, expected)
    }

    internal fun fileMd5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun cacheDirFor(context: android.content.Context, url: String): File =
        File(File(context.filesDir, CACHE_ROOT), md5(normalizeUrlForCache(url))).apply { mkdirs() }

    fun profileDir(context: android.content.Context): File =
        File(context.filesDir, "nodejs_profile").apply { mkdirs() }

    /**
     * md5 只按 URL 的协议/主机/端口/路径/查询/片段算，去掉 user:pass，
     * 否则同一接口带不带 Basic Auth 会落到两个缓存目录。
     */
    fun normalizeUrlForCache(url: String): String {
        val raw = url.trim()
        if (!raw.startsWith("http", ignoreCase = true)) return raw.removePrefix("file://")
        return try {
            val uri = URI(raw)
            val host = uri.host ?: return raw
            val scheme = (uri.scheme ?: "http").lowercase()
            val port = if (uri.port > 0) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
            "$scheme://${host.lowercase()}$port$path$query$fragment"
        } catch (_: Exception) {
            raw
        }
    }

    fun basicAuthHeader(url: String): String? {
        val match = Regex("^(https?)://([^/@]+)@").find(url) ?: return null
        val credentials = java.net.URLDecoder.decode(match.groupValues[2], "UTF-8")
        val encoded = android.util.Base64.encodeToString(
            credentials.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP,
        )
        return "Basic $encoded"
    }

    fun stripBasicAuth(url: String): String =
        url.replace(Regex("^(https?)://([^/@]+)@"), "$1://")

    fun md5(text: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
