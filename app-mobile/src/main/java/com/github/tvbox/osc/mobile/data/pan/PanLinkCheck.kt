package com.github.tvbox.osc.mobile.data.pan

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * 网盘分享链接有效性检测。
 *
 * 详情页选集里经常直接挂网盘分享链接（夸克/UC/阿里/百度/115/123/天翼等），
 * 链接失效只能点进去播放失败才知道。这里用各网盘公开的分享信息接口做轻量检测，
 * 结果在详情页选集上以徽标展示（有效 / 已失效 / 需提取码）。
 *
 * 原则：只在接口明确返回「分享不存在/已取消/已过期」时判失效；
 * 网络错误、接口改版、无法识别的响应一律 [PanLinkStatus.Unknown]，不误报。
 */

enum class PanProvider(val label: String) {
    QUARK("夸克"), UC("UC"), ALI("阿里"), BAIDU("百度"),
    PAN115("115"), PAN123("123"), TIANYI("天翼"), YIDONG("移动"), GUANGYA("光鸭"),
}

enum class PanLinkStatus { Valid, Invalid, NeedPassword, Unknown }

data class PanLink(val provider: PanProvider, val url: String, val shareId: String, val password: String)

object PanLinkCheck {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private data class Cached(val status: PanLinkStatus, val at: Long)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val inFlight = ConcurrentHashMap<String, Deferred<PanLinkStatus>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** 详情页一屏可能挂几十条网盘链接，限制并发避免打爆接口/触发风控 */
    private val gate = Semaphore(4)
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** 从任意文本（选集 URL 可能带前缀/提取码）里识别网盘分享链接，识别不到返回 null。 */
    fun parse(raw: String?): PanLink? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val url = Regex("""https?://[^\s"'<>|$]+""").find(s)?.value?.trimEnd(')', ']', '}', ',') ?: return null
        val password = passwordOf(url)
        fun link(provider: PanProvider, id: String?) =
            id?.takeIf { it.isNotBlank() }?.let { PanLink(provider, url, it, password) }
        return when {
            "pan.quark.cn" in url ->
                link(PanProvider.QUARK, Regex("""/s/([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1))
            "drive.uc.cn" in url ->
                link(PanProvider.UC, Regex("""/s/([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1))
            Regex("""(?:alipan|aliyundrive)\.com""").containsMatchIn(url) ->
                link(PanProvider.ALI, Regex("""/s/([^/?#]+)""").find(url)?.groupValues?.get(1))
            "pan.baidu.com" in url ->
                link(
                    PanProvider.BAIDU,
                    Regex("""/s/1?([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1)
                        ?: Regex("""[?&]surl=([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1),
                )
            Regex("""(?:115|anxia|115cdn)\.com""").containsMatchIn(url) ->
                link(PanProvider.PAN115, Regex("""/s/([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1))
            Regex("""(?:123684|123865|123912|123pan|123592)\.(?:com|cn)""").containsMatchIn(url) ->
                link(PanProvider.PAN123, Regex("""/(?:s|123pan)/([^/?#]+)""").find(url)?.groupValues?.get(1))
            "cloud.189.cn" in url ->
                link(
                    PanProvider.TIANYI,
                    Regex("""[?&]code=([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1)
                        ?: Regex("""/t/([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1),
                )
            "yun.139.com" in url -> link(PanProvider.YIDONG, url)
            "guangyapan.com" in url ->
                link(PanProvider.GUANGYA, Regex("""/s/([^/?#]+)""").find(url)?.groupValues?.get(1))
            else -> null
        }
    }

    /** 提取码：?pwd= / ?password= / ?passcode= / ?code=（天翼的 code 是分享码，排除）或 #xxxx。 */
    internal fun passwordOf(url: String): String {
        val m = Regex("""[?&](?:pwd|password|passcode)=([^&#\s]+)""", RegexOption.IGNORE_CASE).find(url)
        if (m != null) return runCatching { java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") }
            .getOrDefault(m.groupValues[1]).trim()
        val hash = url.substringAfter('#', "").trim()
        Regex("""(?:pwd|password|passcode)=([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
            .find(hash)?.let { return it.groupValues[1] }
        return if (Regex("""^[A-Za-z0-9]{4}$""").matches(hash)) hash else ""
    }

    suspend fun check(raw: String?): PanLinkStatus {
        val link = parse(raw) ?: return PanLinkStatus.Unknown
        val key = "${link.provider}:${link.shareId}:${link.password}"
        cache[key]?.takeIf { System.currentTimeMillis() - it.at < CACHE_TTL_MS }
            ?.let { return it.status }
        // 同一链接多处展示时合并为一次请求；缓存与 inFlight 清理绑在共享任务生命周期上，
        // 避免某个 Composable 滑出取消 await 时提前移除 inFlight 导致重复请求或漏缓存。
        val deferred = inFlight.computeIfAbsent(key) {
            scope.async {
                gate.withPermit {
                    runCatching { checkRemote(link) }.getOrDefault(PanLinkStatus.Unknown)
                }.also { status ->
                    if (status != PanLinkStatus.Unknown) {
                        cache[key] = Cached(status, System.currentTimeMillis())
                    }
                }
            }.also { job ->
                job.invokeOnCompletion { inFlight.remove(key, job) }
            }
        }
        return deferred.await()
    }

    private fun checkRemote(link: PanLink): PanLinkStatus = when (link.provider) {
        PanProvider.QUARK -> quarkLike("https://drive-h.quark.cn", link)
        PanProvider.UC -> quarkLike("https://pc-api.uc.cn", link)
        PanProvider.ALI -> ali(link)
        PanProvider.BAIDU -> baidu(link)
        PanProvider.PAN115 -> pan115(link)
        PanProvider.PAN123 -> pan123(link)
        PanProvider.TIANYI -> tianyi(link)
        // 移动/光鸭暂无稳定的公开分享信息接口，不误报
        PanProvider.YIDONG, PanProvider.GUANGYA -> PanLinkStatus.Unknown
    }

    private fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8")

    private fun postJson(url: String, json: JSONObject, referer: String): JSONObject? {
        val body = RequestBody.create(MediaType.parse("application/json"), json.toString())
        val req = Request.Builder().url(url).post(body)
            .header("User-Agent", UA).header("Referer", referer).build()
        return client.newCall(req).execute().use { resp ->
            resp.body()?.string()?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        }
    }

    private fun getJson(url: String, referer: String): JSONObject? {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("Referer", referer)
            .header("Accept", "application/json;charset=UTF-8").build()
        return client.newCall(req).execute().use { resp ->
            resp.body()?.string()?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        }
    }

    /** 夸克/UC 同源接口：sharepage/token，code=0 有效；41006/41007 等为失效，41008 需提取码。 */
    internal fun quarkStatus(code: Int): PanLinkStatus = when (code) {
        0 -> PanLinkStatus.Valid
        41008, 41009 -> PanLinkStatus.NeedPassword
        41004, 41006, 41007, 41010, 41011, 41012 -> PanLinkStatus.Invalid
        else -> PanLinkStatus.Unknown
    }

    private fun quarkLike(host: String, link: PanLink): PanLinkStatus {
        val json = postJson(
            "$host/1/clouddrive/share/sharepage/token?pr=ucpro&fr=pc",
            JSONObject().put("pwd_id", link.shareId).put("passcode", link.password),
            link.url,
        ) ?: return PanLinkStatus.Unknown
        return quarkStatus(json.optInt("code", -1))
    }

    private fun ali(link: PanLink): PanLinkStatus {
        // 与 CatVod 生态一致的匿名分享令牌接口：拿到 expire_time 即分享有效
        val json = postJson(
            "https://api.aliyundrive.com/v2/share_link/get_share_token",
            JSONObject().put("share_id", link.shareId).put("share_pwd", link.password),
            "https://www.aliyundrive.com/",
        ) ?: return PanLinkStatus.Unknown
        if (json.has("expire_time") || json.has("share_token")) return PanLinkStatus.Valid
        val code = json.optString("code")
        val msg = json.optString("message")
        return when {
            code.contains("Password", true) || "提取码" in msg ->
                if (link.password.isEmpty()) PanLinkStatus.NeedPassword else PanLinkStatus.Invalid
            code.contains("NotFound", true) || code.contains("Cancelled", true) ||
                code.contains("Expired", true) || code.contains("Invalid", true) -> PanLinkStatus.Invalid
            else -> PanLinkStatus.Unknown
        }
    }

    private fun baidu(link: PanLink): PanLinkStatus {
        // 百度分享页是 HTML：失效页标题为「页面不存在」，有效页含 share_uk/file_list，
        // 带提取码未验证时出现「请输入提取码」。只认明确文案，其余 Unknown。
        val req = Request.Builder()
            .url("https://pan.baidu.com/s/1${enc(link.shareId)}")
            .header("User-Agent", UA).header("Referer", "https://pan.baidu.com/").build()
        val html = client.newCall(req).execute().use { it.body()?.string().orEmpty() }
        if (html.isEmpty()) return PanLinkStatus.Unknown
        return baiduStatus(html, link.password)
    }

    internal fun baiduStatus(html: String, password: String): PanLinkStatus = when {
        "页面不存在" in html || "分享已失效" in html || "链接已过期" in html ||
            "分享的文件已经被取消" in html -> PanLinkStatus.Invalid
        "请输入提取码" in html ->
            if (password.isEmpty()) PanLinkStatus.NeedPassword else PanLinkStatus.Unknown
        "share_uk" in html || "file_list" in html || "yunData" in html -> PanLinkStatus.Valid
        else -> PanLinkStatus.Unknown
    }

    private fun pan115(link: PanLink): PanLinkStatus {
        val json = getJson(
            "https://webapi.115.com/share/snap?share_code=${enc(link.shareId)}&receive_code=${enc(link.password)}&offset=0&limit=1",
            "https://115.com/",
        ) ?: return PanLinkStatus.Unknown
        if (json.optBoolean("state")) return PanLinkStatus.Valid
        val msg = json.optString("error") + json.optString("msg")
        return when {
            "提取码" in msg || "访问码" in msg ->
                if (link.password.isEmpty()) PanLinkStatus.NeedPassword else PanLinkStatus.Invalid
            "不存在" in msg || "失效" in msg || "取消" in msg || "过期" in msg -> PanLinkStatus.Invalid
            else -> PanLinkStatus.Unknown
        }
    }

    private fun pan123(link: PanLink): PanLinkStatus {
        val json = getJson(
            "https://www.123684.com/b/api/share/info?shareKey=${enc(link.shareId)}&SharePwd=${enc(link.password)}",
            "https://www.123pan.com/",
        ) ?: return PanLinkStatus.Unknown
        val msg = json.optString("message")
        return when {
            json.optInt("code", -1) == 0 -> PanLinkStatus.Valid
            "提取码" in msg || "密码" in msg ->
                if (link.password.isEmpty()) PanLinkStatus.NeedPassword else PanLinkStatus.Invalid
            "不存在" in msg || "失效" in msg || "过期" in msg || "取消" in msg -> PanLinkStatus.Invalid
            else -> PanLinkStatus.Unknown
        }
    }

    private fun tianyi(link: PanLink): PanLinkStatus {
        val json = getJson(
            "https://cloud.189.cn/api/open/share/getShareInfoByCodeV2.action?key=noCache&shareCode=${enc(link.shareId)}",
            "https://cloud.189.cn/",
        ) ?: return PanLinkStatus.Unknown
        if (json.has("fileName") || json.has("shareId")) {
            val need = json.optInt("needAccessCode", 0) == 1 && link.password.isEmpty()
            return if (need) PanLinkStatus.NeedPassword else PanLinkStatus.Valid
        }
        val msg = json.optString("res_message") + json.optString("errorMsg") + json.optString("res_code")
        return if ("ShareInfoNotFound" in msg || "不存在" in msg || "失效" in msg || "过期" in msg) PanLinkStatus.Invalid
        else PanLinkStatus.Unknown
    }
}
