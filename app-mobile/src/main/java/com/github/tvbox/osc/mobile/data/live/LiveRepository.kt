package com.github.tvbox.osc.mobile.data.live

import android.net.Uri
import android.util.Base64
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.LiveChannelGroup
import com.github.tvbox.osc.server.ControlManager
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.OkGoHelper
import com.github.tvbox.osc.util.live.TxtSubscribe
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper
import kotlin.coroutines.resume

/** 一次加载的结果：频道 + 配置级回看/台标 + lives[] 子配置名 */
data class LiveLoadResult(
    val groups: List<LiveGroup>,
    val configCatchup: JsonObject?,
    val logoTemplate: String?,
    val variants: List<String>,
    val variantIndex: Int,
)

/**
 * 直播源加载：loadLiveConfig → initLiveObj → (占位代理分组) loadProxyLives → TxtSubscribe + ApiConfig.loadLives。
 */
object LiveRepository {

    suspend fun load(useCache: Boolean): Result<LiveLoadResult> = withContext(Dispatchers.IO) {
        // TV启动慢：进频道时接口强制刷新/爬虫运行时可能还没就绪，代理直播源首拉为空。
        // 手机快撞不上，TV撞上就卡死在「没有返回频道」。自动重试几轮，后两轮不用缓存重拉配置。
        var lastError = "直播源没有返回频道"
        for (attempt in 0 until 3) {
            if (attempt > 0) delay(1500L * attempt)
            val error = loadConfig(useCache && attempt == 0)
            if (error != null) { lastError = error; continue }
            val obj = currentLivesObject()
            initLiveJar(obj)
            var groups = ApiConfig.get().channelGroupList.toList()
            if (groups.size == 1 && groups[0].groupName.orEmpty().startsWith("http://127.0.0.1")) {
                val proxyGroups = loadProxyLives(groups[0].groupName)
                if (proxyGroups == null) { lastError = "直播源没有返回频道"; continue }
                groups = proxyGroups
            }
            val snapshot = groups.map(::snapshot).filter { it.channels.isNotEmpty() }
            if (snapshot.isEmpty()) { lastError = "当前直播源没有解析出频道"; continue }
            return@withContext Result.success(
                LiveLoadResult(
                    groups = snapshot,
                    configCatchup = obj?.takeIf { it.has("catchup") && it.get("catchup").isJsonObject }?.getAsJsonObject("catchup"),
                    logoTemplate = obj?.takeIf { it.has("logo") }?.let { runCatching { it.get("logo").asString }.getOrNull() },
                    variants = variantNames(),
                    variantIndex = ApiConfig.getLiveGroupIndex(),
                ),
            )
        }
        Result.failure(IllegalStateException(lastError))
    }

    /** 多源切换：选 lives[] 的另一项重新走 loadLiveApi */
    suspend fun switchVariant(index: Int): Result<LiveLoadResult> = withContext(Dispatchers.IO) {
        val list = liveGroupList()
        if (index !in 0 until list.size()) return@withContext Result.failure(IllegalArgumentException("子配置不存在"))
        ApiConfig.setLiveGroupIndex(index)
        ApiConfig.get().loadLiveApi(list.get(index).asJsonObject)
        val obj = currentLivesObject()
        initLiveJar(obj)
        var groups = ApiConfig.get().channelGroupList.toList()
        if (groups.size == 1 && groups[0].groupName.orEmpty().startsWith("http://127.0.0.1")) {
            groups = loadProxyLives(groups[0].groupName)
                ?: return@withContext Result.failure(IllegalStateException("直播源没有返回频道"))
        }
        val snapshot = groups.map(::snapshot).filter { it.channels.isNotEmpty() }
        if (snapshot.isEmpty()) return@withContext Result.failure(IllegalStateException("该子配置没有解析出频道"))
        Result.success(
            LiveLoadResult(
                groups = snapshot,
                configCatchup = obj?.takeIf { it.has("catchup") && it.get("catchup").isJsonObject }?.getAsJsonObject("catchup"),
                logoTemplate = obj?.takeIf { it.has("logo") }?.let { runCatching { it.get("logo").asString }.getOrNull() },
                variants = variantNames(),
                variantIndex = index,
            ),
        )
    }

    /** 直播请求头：LIVE_WEB_HEADER + 频道头 + TVBox-Format；配置项 UA 兜底 */
    fun playHeaders(channel: LiveChannel, fallbackUa: String): Map<String, String> {
        val header = LinkedHashMap<String, String>()
        if (fallbackUa.isNotBlank()) header["User-Agent"] = fallbackUa
        runCatching { Hawk.get<HashMap<String, String>>(HawkConfig.LIVE_WEB_HEADER) }.getOrNull()?.let { header.putAll(it) }
        header.putAll(channel.headers)
        if (channel.format.isNotEmpty()) header[ExoMediaSourceHelper.HEADER_FORMAT] = channel.format
        return header
    }

    private suspend fun loadConfig(useCache: Boolean): String? = suspendCancellableCoroutine { cont ->
        ApiConfig.get().loadLiveConfig(useCache, object : ApiConfig.LoadConfigCallback {
            override fun success() {
                if (cont.isActive) cont.resume(null)
            }

            override fun error(msg: String) {
                if (cont.isActive) cont.resume(if (msg == "-1") "还没有直播配置" else msg.ifBlank { "直播配置加载失败" })
            }

            override fun notice(msg: String) = Unit
        })
    }

    private fun liveGroupList(): JsonArray =
        runCatching { Hawk.get(HawkConfig.LIVE_GROUP_LIST, JsonArray()) }.getOrNull() ?: JsonArray()

    private fun currentLivesObject(): JsonObject? {
        val list = liveGroupList()
        val position = ApiConfig.getLiveGroupIndex()
        if (position !in 0 until list.size()) return null
        return runCatching { list.get(position).asJsonObject }.getOrNull()
    }

    private fun variantNames(): List<String> {
        val list = liveGroupList()
        return (0 until list.size()).map { i ->
            runCatching { list.get(i).asJsonObject.get("name").asString }.getOrNull() ?: "线路${i + 1}"
        }
    }

    /** type=3 时把直播 spider 设为当前 */
    private fun initLiveJar(obj: JsonObject?) {
        obj ?: return
        val type = runCatching { obj.get("type").asString }.getOrDefault("0")
        if (type != "3") return
        val jar = when {
            obj.has("jar") -> obj.get("jar").asString
            obj.has("api") -> {
                val api = obj.get("api").asString
                val ext = when {
                    !obj.has("ext") -> ""
                    obj.get("ext").isJsonObject || obj.get("ext").isJsonArray -> obj.get("ext").toString()
                    else -> DefaultConfig.safeJsonString(obj, "ext", "")
                }
                if (ext.isNotEmpty()) "$api?extend=$ext" else api
            }
            else -> ""
        }
        runCatching { ApiConfig.get().setLiveJar(jar) }
    }

    /** 本地代理地址解出真实源，py/js 走 spider.liveContent，其余直接拉 */
    private suspend fun loadProxyLives(proxyUrl: String): List<LiveChannelGroup>? {
        val body = liveSourceBody(proxyUrl) ?: run {
            android.util.Log.i("echo-live", "no live body: $proxyUrl")
            return null
        }
        ApiConfig.get().loadLives(TxtSubscribe.parseToJsonArray(localLinkFix(body)))
        return ApiConfig.get().channelGroupList.toList().takeIf { it.isNotEmpty() }
    }

    /** 一条直播源的订阅正文 */
    private suspend fun liveSourceBody(proxyUrl: String): String? {
        val uri = runCatching { Uri.parse(proxyUrl) }.getOrNull() ?: return null
        val host = uri.host.orEmpty()
        if (host == "127.0.0.1" || host == "localhost") {
            if (uri.path.orEmpty().startsWith("/proxy")) {
                // do=live 只是把订阅地址塞进 ext，本机代理没有这个动作，直接解 ext
                if (uri.getQueryParameter("do") == "live") return extSourceBody(uri)
                return proxyBody(uri)
            }
            // 127.0.0.1:8767 这类是 py 爬虫自带的端口，本机没人监听就改问爬虫要订阅
            fetchText(proxyUrl)?.takeIf { it.contains("#EXTM3U") }?.let { return it }
            return spiderPlaylist()
        }
        return extSourceBody(uri)
    }

    /** ext 参数里的真实直播源地址，py/js 走 spider.liveContent，其余直接拉 */
    private suspend fun extSourceBody(uri: Uri): String? {
        val ext = uri.getQueryParameter("ext")?.takeIf { it.isNotBlank() } ?: return null
        val url = decodeExt(ext)
        val lower = url.trim().lowercase()
        if (lower.startsWith("clan://localhost/")) {
            // 本地聚合配置的直播源是 clan 地址，换成本机文件服务地址再拉
            val address = runCatching { ControlManager.get().getAddress(true) }.getOrNull().orEmpty()
            if (address.isBlank()) return null
            return fetchText(address + "file/" + url.substring("clan://localhost/".length))
        }
        if (!(lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("rtsp://") ||
                lower.startsWith("rtmp://") || lower.startsWith("rtp://"))
        ) {
            android.util.Log.i("echo-live", "unsupported live source: $url")
            return null
        }
        if (!url.contains(".py") && !url.contains(".js")) return fetchText(url)
        return withTimeoutOrNull(ApiConfig.get().liveConnectTimeoutSeconds * 1000L) {
            runCatching { ApiConfig.get().getLiveCSP(url).liveContent(url) }.getOrNull()
        }
    }

    /** ext 一般是 base64 的地址，个别配置直接写地址 */
    private fun decodeExt(ext: String): String {
        if (ext.startsWith("http")) return ext
        return runCatching {
            String(Base64.decode(ext, Base64.DEFAULT or Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun proxyBody(uri: Uri): String? {
        val params = LinkedHashMap<String, String>()
        uri.queryParameterNames.forEach { name -> params[name] = uri.getQueryParameter(name).orEmpty() }
        return readProxy(runCatching { ApiConfig.get().proxyLocal(params) }.getOrNull())
    }

    /** 本地端口型直播源：让配置里的 py 爬虫用 type=link 出整份订阅 */
    private fun spiderPlaylist(): String? {
        for (key in ApiConfig.get().pySiteKeys) {
            val params = HashMap<String, String>()
            params["do"] = "py"
            params["siteKey"] = key
            params["type"] = "link"
            val body = readProxy(runCatching { ApiConfig.get().proxyLocal(params) }.getOrNull()) ?: continue
            if (body.contains("#EXTM3U")) return body
        }
        return null
    }

    /** 爬虫代理返回 [code, mime, body]，只要正文 */
    private fun readProxy(result: Array<Any?>?): String? {
        if (result == null || result.size < 3) return null
        val body = when (val data = result[2]) {
            is java.io.InputStream -> runCatching { data.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            is ByteArray -> String(data, Charsets.UTF_8)
            is String -> data
            else -> null
        }
        return body?.takeIf { it.isNotBlank() }
    }

    private fun fetchText(url: String): String? = runCatching {
        val base = OkGoHelper.getDefaultClient() ?: com.github.catvod.net.OkHttp.client()
        val client = base.newBuilder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val builder = Request.Builder().url(url)
        // 带上配置声明的直播请求头/UA，部分订阅只认这个 UA，裸请求被拒就返回空
        runCatching { Hawk.get<HashMap<String, String>>(HawkConfig.LIVE_WEB_HEADER) }.getOrNull()
            ?.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body()?.string()?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    /** 爬虫按默认 9978 拼的本地代理地址换成实际端口 */
    private fun localLinkFix(body: String): String {
        val address = runCatching { ControlManager.get().getAddress(true) }.getOrNull().orEmpty().trimEnd('/')
        if (address.isEmpty() || address == "http://127.0.0.1:9978") return body
        return body.replace("http://127.0.0.1:9978", address)
    }

    /** 本地代理的直播链接没有 .m3u8 后缀，补个格式提示才解析成 HLS */
    private fun proxyFormat(urls: List<String>): String {
        val url = urls.firstOrNull { it.contains("/proxy?") }.orEmpty()
        return when {
            url.contains("type=live") || url.contains("type=play") || url.contains("type=m3u8") -> "hls"
            else -> ""
        }
    }

    private fun snapshot(group: LiveChannelGroup): LiveGroup = LiveGroup(
        name = group.groupName.orEmpty(),
        password = group.groupPassword.orEmpty(),
        channels = group.liveChannels.orEmpty().map { item ->
            val urls = item.channelUrls.orEmpty().toList()
            LiveChannel(
                name = item.channelName.orEmpty(),
                number = item.channelNum,
                logo = item.channelLogo,
                urls = urls,
                lineNames = urls.indices.map { i -> item.channelSourceNames?.getOrNull(i) ?: "源${i + 1}" },
                headers = runCatching { item.headers }.getOrNull().orEmpty(),
                format = item.channelFormat.orEmpty().ifEmpty { proxyFormat(urls) },
                catchup = item.channelCatchup.takeIf { !item.isEmptyCatchup },
                parse = item.channelParse,
            )
        },
    )
}
