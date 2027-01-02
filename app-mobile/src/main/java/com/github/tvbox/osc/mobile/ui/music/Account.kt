package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 音乐账号：网易云 / QQ / 酷狗 / 汽水扫码登录拉自己歌单，歌单歌曲可播放、列表里也可下载。
 * 登录态（cookie/token）只存本机应用私有 SharedPreferences，退出即清除，不上传任何服务器。
 * 播放仍走用户导入的 LX 音源按平台歌曲 ID 取链，本文件只负责登录与歌单读取。
 */
internal data class MusicAccount(
    val platform: String,
    val name: String = "",
    val avatar: String = "",
    val cookie: String = "",
)

internal object AccountStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences("music.account", Context.MODE_PRIVATE)

    fun load(context: Context, platform: String): MusicAccount? {
        val raw = prefs(context).getString(platform, null) ?: return null
        return try {
            val o = JSONObject(raw)
            val cookie = o.optString("cookie")
            if (cookie.isBlank()) null else MusicAccount(
                platform, o.optString("name"), o.optString("avatar"), cookie,
            )
        } catch (e: Exception) {
            null
        }
    }

    fun save(context: Context, account: MusicAccount) {
        prefs(context).edit().putString(
            account.platform,
            JSONObject().put("name", account.name).put("avatar", account.avatar)
                .put("cookie", account.cookie).toString(),
        ).apply()
    }

    fun clear(context: Context, platform: String) {
        prefs(context).edit().remove(platform).apply()
        if (platform == "qs") {
            // 汽水登录态也在 WebView CookieManager 里，退出一并清掉
            runCatching {
                val cm = CookieManager.getInstance()
                for (host in listOf("https://api.qishui.com", "https://www.qishui.com", "https://qishui.com")) {
                    for (name in listOf("sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt", "uid_tt_ss")) {
                        cm.setCookie(host, "$name=; Max-Age=0; Path=/")
                    }
                }
                cm.flush()
            }
        }
    }
}

/** 一次扫码登录会话：start 出码，poll 轮询状态，成功返回账号。 */
internal class QrSession(val platform: String) {
    var qrContent: String = ""
    var qrImage: ByteArray? = null
    var hint: String = ""
    internal val jar = linkedMapOf<String, String>()
    internal var key: String = ""
    internal var extra: String = ""
}

internal sealed class QrPoll {
    data class Waiting(val message: String) : QrPoll()
    data class Scanned(val message: String) : QrPoll()
    object Expired : QrPoll()
    data class Success(val account: MusicAccount) : QrPoll()
    data class Failed(val message: String) : QrPoll()
}

internal object Account {
    val platforms = listOf(
        "wy" to "网易云", "tx" to "QQ音乐", "kg" to "酷狗", "qs" to "汽水",
    )
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    fun platformName(code: String): String = platforms.firstOrNull { it.first == code }?.second ?: code

    // ---------- cookie 工具 ----------
    internal fun parseCookies(text: String): LinkedHashMap<String, String> {
        val out = linkedMapOf<String, String>()
        for (part in text.split(";")) {
            val p = part.trim().removePrefix("Cookie:").trim()
            val i = p.indexOf('=')
            if (i > 0) out[p.substring(0, i).trim()] = p.substring(i + 1).trim().trim('"')
        }
        return out
    }

    internal fun cookieHeader(jar: Map<String, String>): String =
        jar.entries.joinToString("; ") { "${it.key}=${it.value}" }

    private fun absorb(jar: MutableMap<String, String>, result: HttpResult) {
        for (sc in result.setCookies) {
            val first = sc.substringBefore(";").trim()
            val i = first.indexOf('=')
            if (i > 0) {
                val name = first.substring(0, i).trim()
                val value = first.substring(i + 1).trim()
                if (value.isBlank() || value == "deleted") jar.remove(name) else jar[name] = value
            }
        }
    }

    private fun form(fields: Map<String, String>): ByteArray =
        fields.entries.joinToString("&") { "${Http.enc(it.key)}=${Http.enc(it.value)}" }
            .toByteArray(Charsets.UTF_8)

    private fun md5(s: String): String = MessageDigest.getInstance("MD5")
        .digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    // ---------- 出码 ----------
    fun startQr(platform: String): QrSession = when (platform) {
        "wy" -> startNetease()
        "tx" -> startQq()
        "kg" -> startKugou()
        else -> throw IllegalStateException("汽水在内置浏览器里扫码")
    }

    fun pollQr(session: QrSession): QrPoll = when (session.platform) {
        "wy" -> pollNetease(session)
        "tx" -> pollQq(session)
        "kg" -> pollKugou(session)
        else -> QrPoll.Failed("汽水在内置浏览器里扫码")
    }

    // ---------- 网易云：网页二维码 unikey，803 拿 MUSIC_U ----------
    private fun startNetease(): QrSession {
        val session = QrSession("wy")
        session.hint = "打开网易云音乐 App 扫一扫"
        val unikey = runCatching {
            val r = Http.request(
                "https://interface.music.163.com/api/login/qrcode/unikey",
                "POST",
                mapOf(
                    "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                    "Content-Type" to "application/x-www-form-urlencoded",
                ),
                form(mapOf("type" to "3")),
            )
            absorb(session.jar, r)
            JSONObject(r.text).optString("unikey")
        }.getOrDefault("")
        session.key = unikey.ifBlank {
            // 新接口被风控时退回 weapi 老路子
            val r = Http.request(
                "https://music.163.com/weapi/login/qrcode/unikey",
                "POST",
                mapOf(
                    "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                    "Content-Type" to "application/x-www-form-urlencoded",
                ),
                weapiForm(JSONObject().put("type", 1).toString()),
            )
            absorb(session.jar, r)
            session.extra = "weapi"
            JSONObject(r.text).optString("unikey")
        }
        if (session.key.isBlank()) throw IllegalStateException("网易云二维码获取失败，稍后再试")
        session.qrContent = "https://music.163.com/login?codekey=${session.key}"
        return session
    }

    private fun pollNetease(session: QrSession): QrPoll {
        val r = if (session.extra == "weapi") {
            Http.request(
                "https://music.163.com/weapi/login/qrcode/client/login",
                "POST",
                mapOf(
                    "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Cookie" to cookieHeader(session.jar),
                ),
                weapiForm(JSONObject().put("key", session.key).put("type", 1).toString()),
            )
        } else {
            Http.request(
                "https://interface.music.163.com/api/login/qrcode/client/login",
                "POST",
                mapOf(
                    "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Cookie" to cookieHeader(session.jar),
                ),
                form(mapOf("key" to session.key, "type" to "3")),
            )
        }
        absorb(session.jar, r)
        val root = runCatching { JSONObject(r.text) }.getOrNull()
            ?: return QrPoll.Failed("网易云登录状态读取失败")
        // 成功时 cookie 也可能只在响应体里
        root.optString("cookie").takeIf { it.isNotBlank() }?.let { session.jar.putAll(parseCookies(it)) }
        return when (root.optInt("code")) {
            800 -> QrPoll.Expired
            801 -> QrPoll.Waiting("等待扫码…")
            802 -> QrPoll.Scanned("已扫码，请在手机上确认")
            803 -> {
                if (session.jar["MUSIC_U"].isNullOrBlank()) {
                    QrPoll.Failed("登录成功但没拿到登录态，请重试")
                } else {
                    QrPoll.Success(profile("wy", cookieHeader(session.jar)))
                }
            }
            else -> QrPoll.Failed(root.optString("message").ifBlank { "网易云登录失败（${root.optInt("code")}）" })
        }
    }

    /** weapi 加密：双层 AES-CBC + RSA encSecKey，网页版同款。 */
    private fun weapiForm(json: String): ByteArray {
        val preset = "0CoJUm6Qyw8W8jud"
        val iv = "0102030405060708"
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val rnd = SecureRandom()
        val secret = (1..16).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        fun aes(data: ByteArray, key: String): ByteArray {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
                IvParameterSpec(iv.toByteArray(Charsets.UTF_8)),
            )
            return cipher.doFinal(data)
        }
        val params = android.util.Base64.encodeToString(
            aes(
                android.util.Base64.encodeToString(
                    aes(json.toByteArray(Charsets.UTF_8), preset), android.util.Base64.NO_WRAP,
                ).toByteArray(Charsets.UTF_8),
                secret,
            ),
            android.util.Base64.NO_WRAP,
        )
        val modulus = BigInteger(
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7" +
                "b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280" +
                "104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932" +
                "575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b" +
                "3ece0462db0a22b8e7",
            16,
        )
        val encSecKey = BigInteger(1, secret.reversed().toByteArray(Charsets.UTF_8))
            .modPow(BigInteger.valueOf(0x10001), modulus)
            .toString(16).padStart(256, '0')
        return form(mapOf("params" to params, "encSecKey" to encSecKey))
    }

    // ---------- QQ音乐：ptqrlogin 扫码 -> OAuth code -> musicu 换 musickey ----------
    private fun hash33(s: String): Int {
        var e = 0
        for (c in s) e += (e shl 5) + c.code
        return e and 0x7fffffff
    }

    private fun startQq(): QrSession {
        val session = QrSession("tx")
        session.hint = "打开手机 QQ 扫一扫"
        val r = Http.request(
            "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4" +
                "&t=${Math.random()}&daid=383&pt_3rd_aid=100497308",
            "GET",
            mapOf("Referer" to "https://xui.ptlogin2.qq.com/", "User-Agent" to DESKTOP_UA),
            null, 15000, followRedirects = false,
        )
        absorb(session.jar, r)
        if (r.body.isEmpty() || session.jar["qrsig"].isNullOrBlank()) {
            throw IllegalStateException("QQ 二维码获取失败，稍后再试")
        }
        session.qrImage = r.body
        session.key = session.jar["qrsig"] ?: ""
        return session
    }

    private fun pollQq(session: QrSession): QrPoll {
        val token = hash33(session.key)
        val url = "https://ssl.ptlogin2.qq.com/ptqrlogin" +
            "?u1=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump" +
            "&ptqrtoken=$token&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052" +
            "&action=0-0-${System.currentTimeMillis()}&js_ver=20102616&js_type=1" +
            "&login_sig=&pt_uistyle=40&aid=716027609&daid=383&pt_3rd_aid=100497308&has_onekey=1"
        val r = Http.request(
            url, "GET",
            mapOf(
                "Referer" to "https://xui.ptlogin2.qq.com/", "User-Agent" to DESKTOP_UA,
                "Cookie" to cookieHeader(session.jar),
            ),
            null, 15000, followRedirects = false,
        )
        absorb(session.jar, r)
        val args = Regex("'([^']*)'").findAll(r.text).map { it.groupValues[1] }.toList()
        return when (args.getOrNull(0)) {
            "66" -> QrPoll.Waiting("等待扫码…")
            "67" -> QrPoll.Scanned("已扫码，请在手机上确认")
            "65" -> QrPoll.Expired
            "0" -> {
                val checkUrl = args.getOrNull(2).orEmpty()
                if (checkUrl.isBlank()) QrPoll.Failed("QQ 登录回调缺失，请重试")
                else QrPoll.Success(qqExchange(session, checkUrl))
            }
            else -> QrPoll.Failed(args.getOrNull(4)?.ifBlank { null } ?: "QQ 登录失败，请重试")
        }
    }

    private fun qqExchange(session: QrSession, checkUrlIn: String): MusicAccount {
        val jar = LinkedHashMap(session.jar)
        var checkUrl = checkUrlIn
        // ptqrlogin 回调里带 ptsigx/uin 时改走 graph 域 check_sig（与只音同路子）
        val ptsigx = Regex("[?&]ptsigx=([^&]+)").find(checkUrl)?.groupValues?.get(1).orEmpty()
        val uinIn = Regex("[?&]uin=([^&]+)").find(checkUrl)?.groupValues?.get(1).orEmpty()
        if (ptsigx.isNotBlank() && uinIn.isNotBlank()) {
            checkUrl = "https://ssl.ptlogin2.graph.qq.com/check_sig?uin=${Http.enc(uinIn)}" +
                "&pttype=1&service=ptqrlogin&nodirect=0&ptsigx=${Http.enc(ptsigx)}" +
                "&s_url=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump&ptlang=2052" +
                "&ptredirect=100&aid=716027609&daid=383&j_later=0&low_login_hour=0" +
                "&regmaster=0&pt_login_type=3&pt_aid=0&pt_aaid=16&pt_light=0&pt_3rd_aid=100497308"
        }
        var next = checkUrl
        repeat(3) {
            if (next.isBlank()) return@repeat
            val r = Http.request(
                next, "GET",
                mapOf(
                    "Referer" to "https://xui.ptlogin2.qq.com/", "User-Agent" to DESKTOP_UA,
                    "Cookie" to cookieHeader(jar),
                ),
                null, 15000, followRedirects = false,
            )
            absorb(jar, r)
            val loc = r.headers["location"].orEmpty()
            next = if (jar["p_skey"].isNullOrBlank() && loc.isNotBlank()) {
                java.net.URL(java.net.URL(checkUrl), loc).toString()
            } else ""
        }
        val pSkey = jar["p_skey"]?.ifBlank { null } ?: jar["skey"].orEmpty()
        if (pSkey.isBlank()) throw IllegalStateException("未能提取 QQ 登录凭据，请重试")
        val auth = Http.request(
            "https://graph.qq.com/oauth2.0/authorize", "POST",
            mapOf(
                "Referer" to "https://graph.qq.com/oauth2.0/show?which=Login&display=pc" +
                    "&response_type=code&client_id=100497308" +
                    "&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D1&state=state",
                "Origin" to "https://graph.qq.com", "User-Agent" to DESKTOP_UA,
                "Content-Type" to "application/x-www-form-urlencoded",
                "Cookie" to cookieHeader(jar),
            ),
            form(
                mapOf(
                    "response_type" to "code", "client_id" to "100497308",
                    "redirect_uri" to "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/",
                    "scope" to "get_user_info,get_app_friends", "state" to "state", "switch" to "",
                    "from_ptlogin" to "1", "src" to "1", "update_auth" to "1",
                    "openapi" to "1010_1030", "g_tk" to hash33(pSkey).toString(),
                    "auth_time" to System.currentTimeMillis().toString(),
                    "ui" to java.util.UUID.randomUUID().toString().replace("-", "").uppercase(),
                ),
            ),
            15000, followRedirects = false,
        )
        absorb(jar, auth)
        var code = Regex("[?&]code=([^&\"'#\\s]+)").find(auth.headers["location"].orEmpty())
            ?.groupValues?.get(1).orEmpty()
        if (code.isBlank()) {
            code = Regex("[?&]code=([^&\"'#\\s]+)").find(auth.text)?.groupValues?.get(1).orEmpty()
        }
        var loc = auth.headers["location"].orEmpty()
        var hops = 0
        while (code.isBlank() && loc.isNotBlank() && hops < 6) {
            hops++
            val r = Http.request(
                java.net.URL(java.net.URL("https://graph.qq.com/oauth2.0/authorize"), loc).toString(),
                "GET",
                mapOf(
                    "Referer" to "https://graph.qq.com/", "User-Agent" to DESKTOP_UA,
                    "Cookie" to cookieHeader(jar),
                ),
                null, 15000, followRedirects = false,
            )
            absorb(jar, r)
            loc = r.headers["location"].orEmpty()
            code = Regex("[?&]code=([^&\"'#\\s]+)").find(loc)?.groupValues?.get(1).orEmpty()
                .ifBlank {
                    Regex("[?&]code=([^&\"'#\\s]+)").find(r.text)?.groupValues?.get(1).orEmpty()
                }
        }
        if (code.isBlank()) throw IllegalStateException("未能获取 QQ 音乐授权，请确认 QQ 号已绑定 QQ 音乐")
        val body = JSONObject()
            .put(
                "comm", JSONObject().put("g_tk", 5381).put("platform", "yqq")
                    .put("ct", 24).put("cv", 0).put("tmeAppID", "qqmusic").put("tmeLoginType", 2),
            )
            .put(
                "req_0", JSONObject().put("module", "QQConnectLogin.LoginServer")
                    .put("method", "QQLogin")
                    .put("param", JSONObject().put("code", java.net.URLDecoder.decode(code, "UTF-8"))),
            )
        val login = Http.request(
            "https://u.y.qq.com/cgi-bin/musicu.fcg", "POST",
            mapOf(
                "Referer" to "https://y.qq.com/", "Origin" to "https://y.qq.com",
                "User-Agent" to DESKTOP_UA, "Content-Type" to "application/json",
            ),
            body.toString().toByteArray(Charsets.UTF_8),
        )
        val data = JSONObject(login.text).optJSONObject("req_0")?.optJSONObject("data")
            ?: throw IllegalStateException("QQ 音乐登录服务返回空数据")
        val musickey = data.optString("musickey")
        if (musickey.isBlank()) throw IllegalStateException("未能换取 QQ 音乐登录凭据，请重试")
        val musicid = data.optString("str_musicid").ifBlank { data.optString("musicid") }
            .ifBlank { (jar["uin"] ?: "").removePrefix("o").trimStart('0') }
        val out = linkedMapOf<String, String>()
        if (musicid.isNotBlank()) {
            out["uin"] = musicid; out["qqmusic_uin"] = musicid
            out["musicid"] = musicid; out["str_musicid"] = musicid
        }
        out["qm_keyst"] = musickey; out["qqmusic_key"] = musickey; out["musickey"] = musickey
        out["tmeLoginType"] = "2"
        data.optString("refresh_token").takeIf { it.isNotBlank() }?.let { out["refresh_token"] = it }
        data.optString("refresh_key").takeIf { it.isNotBlank() }?.let { out["refresh_key"] = it }
        return profile("tx", cookieHeader(out))
    }

    // ---------- 酷狗：Web 签名二维码，status=4 拿 token/userid ----------
    private fun kugouWebSign(params: Map<String, String>): String {
        val salt = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
        val joined = params.entries.sortedBy { it.key }.joinToString("") { "${it.key}=${it.value}" }
        return md5(salt + joined + salt)
    }

    private fun kugouAndroidSign(params: Map<String, String>, body: String = ""): String {
        val salt = "OIlwieks28dk2k092lksi2UIkp"
        val joined = params.entries.sortedBy { it.key }.joinToString("") { "${it.key}=${it.value}" }
        return md5(salt + joined + body + salt)
    }

    private fun kugouQuery(params: Map<String, String>): String =
        params.entries.joinToString("&") { "${it.key}=${Http.enc(it.value)}" }

    private fun startKugou(): QrSession {
        val session = QrSession("kg")
        session.hint = "打开酷狗音乐 App 扫一扫"
        val params = linkedMapOf(
            "plat" to "4", "appid" to "1005", "srcappid" to "2919", "qrcode" to "1",
        )
        val signed = params + ("signature" to kugouWebSign(params))
        val r = Http.get(
            "https://login-user.kugou.com/v2/qrcode?${kugouQuery(signed)}",
            mapOf("Referer" to "https://www.kugou.com/", "User-Agent" to DESKTOP_UA),
        )
        val data = JSONObject(r.text).optJSONObject("data")
            ?: throw IllegalStateException("酷狗二维码获取失败，稍后再试")
        session.key = data.optString("qrcode")
        if (session.key.isBlank()) throw IllegalStateException("酷狗二维码获取失败，稍后再试")
        val img = data.optString("qrcode_img")
        if (img.isNotBlank()) {
            session.qrImage = runCatching {
                android.util.Base64.decode(img.substringAfter("base64,", img), android.util.Base64.DEFAULT)
            }.getOrNull()
        }
        session.qrContent = data.optString("qrcode_url").ifBlank {
            "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1005&qrcode=${session.key}"
        }
        return session
    }

    private fun pollKugou(session: QrSession): QrPoll {
        val params = linkedMapOf(
            "plat" to "4", "appid" to "1005", "srcappid" to "2919", "qrcode" to session.key,
        )
        val signed = params + ("signature" to kugouWebSign(params))
        val r = Http.get(
            "https://login-user.kugou.com/v2/get_userinfo_qrcode?${kugouQuery(signed)}",
            mapOf("Referer" to "https://www.kugou.com/", "User-Agent" to DESKTOP_UA),
        )
        val root = runCatching { JSONObject(r.text) }.getOrNull()
            ?: return QrPoll.Failed("酷狗登录状态读取失败")
        val data = root.optJSONObject("data") ?: JSONObject()
        return when (data.optInt("status", -1)) {
            0 -> QrPoll.Expired
            1 -> QrPoll.Waiting("等待扫码…")
            2, 3 -> QrPoll.Scanned("已扫码，请在手机上确认")
            4 -> {
                val token = data.optString("token")
                val userid = data.optString("userid").ifBlank {
                    data.optLong("userid").takeIf { it > 0 }?.toString() ?: ""
                }
                if (token.isBlank() || userid.isBlank()) {
                    QrPoll.Failed("登录成功但没拿到登录态，请重试")
                } else {
                    val cookie = cookieHeader(
                        linkedMapOf(
                            "token" to token, "userid" to userid, "dfid" to "-", "mid" to "1",
                        ),
                    )
                    val account = profile("kg", cookie)
                    QrPoll.Success(
                        account.copy(
                            name = account.name.ifBlank { data.optString("nickname") },
                            avatar = account.avatar.ifBlank { data.optString("pic") },
                        ),
                    )
                }
            }
            else -> QrPoll.Failed(root.optString("error").ifBlank { "酷狗登录失败，请重试" })
        }
    }

    // ---------- 账号资料 / 我的歌单 / 歌单歌曲 ----------
    fun profile(platform: String, cookie: String): MusicAccount {
        val base = MusicAccount(platform, cookie = cookie)
        return runCatching {
            when (platform) {
                "wy" -> {
                    val r = Http.get(
                        "https://music.163.com/api/nuser/account/get",
                        mapOf(
                            "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                            "Cookie" to cookie,
                        ),
                    )
                    val p = JSONObject(r.text).optJSONObject("profile") ?: JSONObject()
                    base.copy(
                        name = p.optString("nickname"),
                        avatar = p.optString("avatarUrl"),
                    )
                }
                "tx" -> {
                    val uin = parseCookies(cookie)["uin"].orEmpty().removePrefix("o")
                    val r = Http.get(
                        "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg" +
                            "?format=json&inCharset=utf-8&outCharset=utf-8&notice=0" +
                            "&platform=yqq.json&needNewCode=0&cid=205360838&ct=20&userid=$uin",
                        mapOf(
                            "Referer" to "https://y.qq.com/", "User-Agent" to DESKTOP_UA,
                            "Cookie" to cookie,
                        ),
                    )
                    val creator = JSONObject(r.text).optJSONObject("data")
                        ?.optJSONObject("creator") ?: JSONObject()
                    base.copy(
                        name = creator.optString("nick").ifBlank { creator.optString("nickname") },
                        avatar = creator.optString("headpic").ifBlank { creator.optString("avatar") },
                    )
                }
                "kg" -> base
                else -> {
                    // 汽水：资料接口字段不一，递归找昵称/头像，找不到不硬凑
                    var name = ""
                    var avatar = ""
                    for (url in listOf(
                        "https://api.qishui.com/luna/pc/me?aid=386088",
                        "https://api.qishui.com/luna/pc/user/me?aid=386088",
                    )) {
                        val r = Http.get(
                            url,
                            mapOf(
                                "Referer" to "https://www.qishui.com/",
                                "User-Agent" to DESKTOP_UA, "Cookie" to cookie,
                            ),
                        )
                        val found = findProfileFields(runCatching { JSONObject(r.text) }.getOrNull())
                        if (found.first.isNotBlank()) { name = found.first; avatar = found.second; break }
                    }
                    base.copy(name = name, avatar = avatar)
                }
            }
        }.getOrDefault(base)
    }

    private fun findProfileFields(node: Any?): Pair<String, String> {
        var name = ""
        var avatar = ""
        fun walk(n: Any?) {
            when (n) {
                is JSONObject -> {
                    if (name.isBlank()) {
                        name = n.optString("nickname").ifBlank { n.optString("nick_name") }
                            .ifBlank { n.optString("name") }
                    }
                    if (avatar.isBlank()) {
                        avatar = n.optString("avatar_url").ifBlank { n.optString("avatar") }
                            .ifBlank { n.optString("head_url") }
                    }
                    val keys = n.keys()
                    while (keys.hasNext()) walk(n.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until n.length()) walk(n.opt(i))
            }
        }
        walk(node)
        return name to avatar
    }

    fun myPlaylists(account: MusicAccount): List<Playlist> = when (account.platform) {
        "wy" -> neteasePlaylists(account.cookie)
        "tx" -> qqPlaylists(account.cookie)
        "kg" -> kugouPlaylists(account.cookie)
        else -> qishuiPlaylists(account.cookie)
    }

    private fun neteasePlaylists(cookie: String): List<Playlist> {
        val account = Http.get(
            "https://music.163.com/api/nuser/account/get",
            mapOf(
                "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                "Cookie" to cookie,
            ),
        )
        val uid = JSONObject(account.text).optJSONObject("profile")?.optLong("userId") ?: 0L
        if (uid <= 0) throw IllegalStateException("网易云登录态失效，请重新扫码")
        val r = Http.get(
            "https://music.163.com/api/user/playlist?uid=$uid&limit=1000&offset=0",
            mapOf(
                "Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA,
                "Cookie" to cookie,
            ),
        )
        val list = JSONObject(r.text).optJSONArray("playlist") ?: return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            val name = cleanText(item.optString("name"))
            if (id <= 0 || name.isBlank()) continue
            out.add(
                Playlist(
                    "wy:$id", name, item.optString("coverImgUrl"),
                    item.optLong("playCount"),
                ),
            )
        }
        return out
    }

    private fun qqPlaylists(cookie: String): List<Playlist> {
        val uin = parseCookies(cookie)["uin"].orEmpty().removePrefix("o")
        if (uin.isBlank()) throw IllegalStateException("QQ 登录态失效，请重新扫码")
        val out = mutableListOf<Playlist>()
        val seen = mutableSetOf<String>()
        fun addFrom(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val dissid = node.optString("dissid").ifBlank {
                        node.optLong("dissid").takeIf { it > 0 }?.toString() ?: ""
                    }
                    val name = cleanText(
                        node.optString("dissname").ifBlank { node.optString("title") },
                    )
                    if (dissid.isNotBlank() && dissid != "0" && name.isNotBlank() && seen.add(dissid)) {
                        out.add(
                            Playlist(
                                "tx:$dissid", name,
                                node.optString("picurl").ifBlank { node.optString("pic_url") }
                                    .ifBlank { node.optString("cover") },
                                node.optLong("listennum"),
                            ),
                        )
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) addFrom(node.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until node.length()) addFrom(node.opt(i))
            }
        }
        // 创建的歌单（主页）+ 收藏的歌单（order asset），两边都拉、去重
        for (url in listOf(
            "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg" +
                "?format=json&inCharset=utf-8&outCharset=utf-8&notice=0" +
                "&platform=yqq.json&needNewCode=0&cid=205360838&ct=20&userid=$uin",
            "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg" +
                "?format=json&inCharset=utf-8&outCharset=utf-8&notice=0" +
                "&platform=yqq.json&needNewCode=0&cid=205360956&ct=20&userid=$uin",
        )) {
            runCatching {
                val r = Http.get(
                    url,
                    mapOf(
                        "Referer" to "https://y.qq.com/", "User-Agent" to DESKTOP_UA,
                        "Cookie" to cookie,
                    ),
                )
                addFrom(JSONObject(r.text))
            }
        }
        if (out.isEmpty()) throw IllegalStateException("没拉到 QQ 歌单，登录态可能失效，请重新扫码")
        return out
    }

    private fun kugouPlaylists(cookie: String): List<Playlist> {
        val jar = parseCookies(cookie)
        val token = jar["token"].orEmpty()
        val userid = jar["userid"].orEmpty()
        if (token.isBlank() || userid.isBlank()) throw IllegalStateException("酷狗登录态失效，请重新扫码")
        val body = JSONObject().put("userid", userid.toLongOrNull() ?: userid)
            .put("token", token).put("type", 2).put("page", 1).put("pagesize", 100).toString()
        val params = linkedMapOf(
            "appid" to "1005", "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "clientver" to "11083", "dfid" to (jar["dfid"] ?: "-"),
            "mid" to (jar["mid"] ?: "1"), "plat" to "1", "userid" to userid,
            "token" to token, "uuid" to "-",
        )
        val signed = params + ("signature" to kugouAndroidSign(params, body))
        val r = Http.request(
            "https://gateway.kugou.com/v7/get_all_list?${kugouQuery(signed)}", "POST",
            mapOf(
                "User-Agent" to "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi",
                "dfid" to (jar["dfid"] ?: "-"), "mid" to (jar["mid"] ?: "1"),
                "kg-rc" to "1", "kg-thash" to "5d816a0", "kg-rec" to "1",
                "x-router" to "pubsongs.kugou.com", "Content-Type" to "application/json",
            ),
            body.toByteArray(Charsets.UTF_8),
        )
        val root = JSONObject(r.text)
        val list = root.optJSONObject("data")?.optJSONArray("info")
            ?: root.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val gcid = item.optString("global_collection_id")
            val name = cleanText(item.optString("name").ifBlank { item.optString("specialname") })
            if (gcid.isBlank() || name.isBlank()) continue
            out.add(
                Playlist(
                    "kg:gcid:$gcid", name,
                    item.optString("pic").replace("{size}", "240"),
                    item.optLong("count"),
                ),
            )
        }
        if (out.isEmpty()) throw IllegalStateException("没拉到酷狗歌单，登录态可能失效，请重新扫码")
        return out
    }

    fun kugouTracks(globalCollectionId: String, cookie: String): List<Song> {
        val jar = parseCookies(cookie)
        val params = linkedMapOf(
            "appid" to "1005", "area_code" to "1", "begin_idx" to "0",
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "clientver" to "11083", "dfid" to (jar["dfid"] ?: "-"),
            "extend_fields" to "abtags,hot_cmt,popularization",
            "global_collection_id" to globalCollectionId, "mid" to (jar["mid"] ?: "1"),
            "mode" to "1", "module" to "CloudMusic", "need_hash_offset" to "1",
            "page" to "1", "pagesize" to "100", "personal_switch" to "1", "plat" to "1",
            "specialid" to "0", "type" to "1", "userid" to (jar["userid"] ?: "0"),
            "uuid" to "-",
        )
        jar["token"]?.takeIf { it.isNotBlank() }?.let { params["token"] = it }
        val signed = params + ("signature" to kugouAndroidSign(params))
        val r = Http.get(
            "https://gateway.kugou.com/pubsongs/v2/get_other_list_file_nofilt?${kugouQuery(signed)}",
            mapOf(
                "User-Agent" to "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi",
                "dfid" to (jar["dfid"] ?: "-"), "mid" to (jar["mid"] ?: "1"),
                "kg-rc" to "1", "kg-thash" to "5d816a0", "kg-rec" to "1",
            ),
        )
        val root = JSONObject(r.text)
        val list = root.optJSONObject("data")?.optJSONArray("info")
            ?: root.optJSONArray("data") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val hash = item.optString("hash")
            val filename = cleanText(item.optString("filename"))
            val name = cleanText(item.optString("songname").ifBlank { item.optString("name") })
                .ifBlank { filename.substringAfter(" - ", filename) }
            val singer = cleanText(item.optString("singername").ifBlank { item.optString("author_name") })
                .ifBlank { filename.substringBefore(" - ", "") }
            if (hash.isBlank() || name.isBlank()) continue
            songs.add(
                Song(
                    source = "kg", songmid = hash, name = name, singer = singer,
                    albumName = cleanText(item.optString("album_name")),
                    albumId = item.optString("album_id"),
                    intervalSec = item.optInt("duration"),
                    img = item.optString("cover").replace("{size}", "240")
                        .ifBlank {
                            (item.optJSONObject("trans_param")?.optString("union_cover") ?: "")
                                .replace("{size}", "240")
                        },
                    hash = hash, isVip = item.optInt("pay_type") == 3,
                ),
            )
        }
        return songs
    }

    private fun qishuiPlaylists(cookie: String): List<Playlist> {
        if (!cookie.contains("sessionid")) throw IllegalStateException("汽水登录态失效，请重新扫码")
        val out = mutableListOf<Playlist>()
        val seen = mutableSetOf<String>()
        fun addFrom(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val id = node.optString("playlist_id").ifBlank { node.optString("id") }
                    val name = cleanText(
                        node.optString("title").ifBlank { node.optString("name") },
                    )
                    val cover = node.optString("cover_url").ifBlank {
                        node.optJSONObject("cover")?.optString("url_list") ?: ""
                    }.ifBlank {
                        node.optJSONObject("cover")?.optJSONArray("url_list")
                            ?.optString(0) ?: ""
                    }
                    val looksPlaylist = node.has("playlist_id") ||
                        (node.has("track_count") && name.isNotBlank()) ||
                        (node.has("count_track") && name.isNotBlank())
                    if (looksPlaylist && id.isNotBlank() && name.isNotBlank() && seen.add(id)) {
                        out.add(Playlist("qs:$id", name, cover, 0))
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) addFrom(node.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until node.length()) addFrom(node.opt(i))
            }
        }
        for (url in listOf(
            "https://api.qishui.com/luna/pc/me/playlist?aid=386088",
            "https://api.qishui.com/luna/pc/user/playlist?aid=386088",
            "https://api.qishui.com/luna/pc/me/collection?aid=386088",
        )) {
            runCatching {
                val r = Http.get(
                    url,
                    mapOf(
                        "Referer" to "https://www.qishui.com/", "User-Agent" to DESKTOP_UA,
                        "Cookie" to cookie,
                    ),
                )
                addFrom(JSONObject(r.text))
            }
            if (out.isNotEmpty()) break
        }
        if (out.isEmpty()) throw IllegalStateException("没拉到汽水歌单，登录态可能失效，请重新扫码")
        return out
    }

    fun qishuiTracks(playlistId: String, cookie: String): List<Song> {
        val songs = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        fun addFrom(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val id = node.optString("track_id").ifBlank {
                        if (node.has("artists") || node.has("duration")) node.optString("id") else ""
                    }
                    val name = cleanText(
                        node.optString("title").ifBlank { node.optString("name") },
                    )
                    if (id.isNotBlank() && name.isNotBlank() && seen.add(id)) {
                        val artists = node.optJSONArray("artists")
                        val singer = buildString {
                            if (artists != null) for (j in 0 until artists.length()) {
                                val n = artists.optJSONObject(j)?.optString("name") ?: continue
                                if (isNotEmpty()) append(" / ")
                                append(n)
                            }
                        }.ifBlank {
                            node.optJSONObject("artist")?.optString("name") ?: ""
                        }
                        val cover = node.optJSONObject("album")?.optJSONObject("cover")
                            ?.optJSONArray("url_list")?.optString(0)
                            ?: node.optString("cover_url")
                        songs.add(
                            Song(
                                source = "qs", songmid = id, name = name,
                                singer = cleanText(singer),
                                albumName = cleanText(
                                    node.optJSONObject("album")?.optString("name") ?: "",
                                ),
                                intervalSec = (node.optLong("duration") / 1000).toInt()
                                    .takeIf { it > 0 } ?: node.optInt("duration"),
                                img = cover,
                                isVip = node.optJSONObject("qishui_label_info")
                                    ?.optBoolean("only_vip_playable") == true ||
                                    node.optJSONObject("label_info")
                                        ?.optBoolean("only_vip_playable") == true,
                            ),
                        )
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) addFrom(node.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until node.length()) addFrom(node.opt(i))
            }
        }
        for (url in listOf(
            "https://api.qishui.com/luna/pc/playlist/detail?aid=386088&playlist_id=$playlistId",
            "https://beta-luna.douyin.com/luna/playlist/detail?playlist_id=$playlistId",
        )) {
            runCatching {
                val r = Http.get(
                    url,
                    mapOf(
                        "Referer" to "https://www.qishui.com/", "User-Agent" to DESKTOP_UA,
                        "Cookie" to cookie,
                    ),
                )
                addFrom(JSONObject(r.text))
            }
            if (songs.isNotEmpty()) break
        }
        return songs
    }

    /** 手动粘贴 Cookie 登录（扫码不便时兜底，与只音同款入口）。 */
    fun manualLogin(platform: String, text: String): MusicAccount {
        val jar = parseCookies(text.trim())
        val cookie = when (platform) {
            "wy" -> {
                if (jar["MUSIC_U"].isNullOrBlank()) {
                    // 只粘了裸 MUSIC_U 值也认
                    val bare = text.trim()
                    if (bare.length < 20 || bare.contains("=")) {
                        throw IllegalStateException("粘贴内容里没有 MUSIC_U")
                    }
                    "MUSIC_U=$bare"
                } else cookieHeader(jar)
            }
            "tx" -> {
                val key = jar["qm_keyst"] ?: jar["qqmusic_key"] ?: jar["musickey"]
                val uin = jar["uin"] ?: jar["musicid"] ?: jar["str_musicid"]
                if (key.isNullOrBlank() || uin.isNullOrBlank()) {
                    throw IllegalStateException("需要含 uin 与 qm_keyst 的 Cookie")
                }
                cookieHeader(
                    linkedMapOf(
                        "uin" to uin.removePrefix("o"), "qqmusic_uin" to uin.removePrefix("o"),
                        "musicid" to uin.removePrefix("o"), "str_musicid" to uin.removePrefix("o"),
                        "qm_keyst" to key, "qqmusic_key" to key, "musickey" to key,
                        "tmeLoginType" to (jar["tmeLoginType"] ?: "2"),
                    ),
                )
            }
            "kg" -> {
                val token = jar["token"] ?: Regex("token=([^;\\s]+)").find(text)?.groupValues?.get(1)
                val userid = jar["userid"] ?: Regex("userid=(\\d+)").find(text)?.groupValues?.get(1)
                if (token.isNullOrBlank() || userid.isNullOrBlank()) {
                    throw IllegalStateException("需要含 token 与 userid 的凭据")
                }
                cookieHeader(
                    linkedMapOf(
                        "token" to token, "userid" to userid,
                        "dfid" to (jar["dfid"] ?: "-"), "mid" to (jar["mid"] ?: "1"),
                    ),
                )
            }
            else -> {
                if (jar["sessionid"].isNullOrBlank()) {
                    throw IllegalStateException("粘贴内容里没有 sessionid")
                }
                cookieHeader(jar)
            }
        }
        val account = profile(platform, cookie)
        // 拉一次歌单验证登录态真有效，失效不保存假登录
        myPlaylists(account)
        return account
    }
}

// ---------- 我的歌单页 UI ----------
private val AccAccent = Color(0xFFE94A56)
private val AccCard = Color(0xFF55555B)
private val AccField = Color(0xFF6E6E72)
private val AccText = Color(0xFFFFFFFF)
private val AccGray = Color(0xFFC9C9CC)

private fun accPlatformColor(code: String): Color = when (code) {
    "tx" -> Color(0xFF2E7D5B)
    "wy" -> Color(0xFF8E3B3B)
    "kg" -> Color(0xFF3B6EA5)
    "qs" -> Color(0xFF5555A8)
    else -> Color(0xFF5A5A60)
}

private fun qrBitmap(content: String, sizePx: Int = 640): Bitmap? = runCatching {
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    for (x in 0 until sizePx) for (y in 0 until sizePx) {
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    bmp
}.getOrNull()

@Composable
internal fun AccountPane(context: Context, modifier: Modifier) {
    var platform by remember { mutableStateOf("wy") }
    var accounts by remember {
        mutableStateOf(Account.platforms.associate { it.first to AccountStore.load(context, it.first) })
    }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var qrSession by remember { mutableStateOf<QrSession?>(null) }
    var qrStatus by remember { mutableStateOf("") }
    var qrBitmapState by remember { mutableStateOf<Bitmap?>(null) }
    var showManual by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var showQishuiWeb by remember { mutableStateOf(false) }

    fun refreshAccounts() {
        accounts = Account.platforms.associate { it.first to AccountStore.load(context, it.first) }
    }

    fun loadPlaylists(code: String) {
        val account = AccountStore.load(context, code) ?: run {
            playlists = emptyList(); return
        }
        loading = true
        MusicState.scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { Account.myPlaylists(account) }
                if (platform == code) {
                    playlists = list
                    message = if (list.isEmpty()) "这个账号还没有歌单" else null
                }
            } catch (e: Exception) {
                if (platform == code) {
                    playlists = emptyList()
                    message = e.message ?: "歌单加载失败"
                }
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(platform) {
        qrSession = null
        qrBitmapState = null
        qrStatus = ""
        showQishuiWeb = false
        playlists = emptyList()
        message = null
        if (accounts[platform] != null) loadPlaylists(platform)
    }

    // 扫码轮询：出码后每 2 秒查一次，成功保存登录态并拉歌单
    LaunchedEffect(qrSession) {
        val session = qrSession ?: return@LaunchedEffect
        while (isActive) {
            delay(2000)
            val poll = runCatching {
                withContext(Dispatchers.IO) { Account.pollQr(session) }
            }.getOrElse { QrPoll.Failed(it.message ?: "登录状态读取失败") }
            when (poll) {
                is QrPoll.Waiting -> qrStatus = poll.message
                is QrPoll.Scanned -> qrStatus = poll.message
                QrPoll.Expired -> {
                    qrStatus = "二维码已过期，点刷新二维码重新出码"
                    break
                }
                is QrPoll.Failed -> {
                    qrStatus = poll.message
                    break
                }
                is QrPoll.Success -> {
                    AccountStore.save(context, poll.account)
                    refreshAccounts()
                    qrSession = null
                    qrBitmapState = null
                    qrStatus = ""
                    message = "登录成功"
                    loadPlaylists(session.platform)
                    break
                }
            }
        }
    }

    fun startQr() {
        if (platform == "qs") {
            showQishuiWeb = true
            qrStatus = "用汽水音乐 App 扫页面里的二维码确认"
            return
        }
        qrStatus = "二维码生成中…"
        MusicState.scope.launch {
            try {
                val session = withContext(Dispatchers.IO) { Account.startQr(platform) }
                qrBitmapState = session.qrImage?.let {
                    BitmapFactory.decodeByteArray(it, 0, it.size)
                } ?: qrBitmap(session.qrContent)
                qrStatus = session.hint
                qrSession = session
            } catch (e: Exception) {
                qrStatus = e.message ?: "二维码生成失败"
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 平台切换胶囊
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(AccCard).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for ((code, label) in Account.platforms) {
                val on = platform == code
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .background(if (on) accPlatformColor(code) else Color.Transparent)
                        .clickable { platform = code }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label + if (accounts[code] != null) " ✓" else "",
                        color = if (on) Color.White else AccGray, fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }

        val account = accounts[platform]
        if (account == null) {
            // 未登录：扫码卡
            Column(
                Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(accPlatformColor(platform), Color(0xFF3C3C40)),
                        ),
                    )
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "扫码登录${Account.platformName(platform)}",
                    color = AccText, fontSize = 20.sp, fontWeight = FontWeight.Black,
                )
                Text(
                    "登录后拉你自己的歌单，歌曲可播放也可下载；登录态只存这台手机，退出即清除",
                    color = AccText.copy(alpha = 0.82f), fontSize = 13.sp,
                )
                if (platform == "qs" && showQishuiWeb) {
                    QishuiLoginWebView(
                        Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(16.dp)),
                    ) { cookie ->
                        MusicState.scope.launch {
                            try {
                                val acc = withContext(Dispatchers.IO) {
                                    val a = Account.profile("qs", cookie)
                                    Account.myPlaylists(a)
                                    a
                                }
                                AccountStore.save(context, acc)
                                refreshAccounts()
                                showQishuiWeb = false
                                message = "登录成功"
                                loadPlaylists("qs")
                            } catch (e: Exception) {
                                qrStatus = e.message ?: "汽水登录态验证失败，请重试"
                            }
                        }
                    }
                } else if (qrBitmapState != null) {
                    Box(
                        Modifier.size(228.dp).clip(RoundedCornerShape(18.dp))
                            .background(Color.White).padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            qrBitmapState!!.asImageBitmap(), null,
                            Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                        )
                    }
                }
                if (qrStatus.isNotBlank()) {
                    Text(qrStatus, color = AccText, fontSize = 14.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (qrSession == null && !showQishuiWeb) "生成二维码" else "刷新二维码",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(AccAccent)
                            .clickable { startQr() }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                    Text(
                        "粘贴 Cookie",
                        color = AccText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.18f))
                            .clickable { showManual = !showManual }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                }
                if (showManual) {
                    OutlinedTextField(
                        value = manualText, onValueChange = { manualText = it },
                        placeholder = {
                            Text(
                                when (platform) {
                                    "wy" -> "粘贴含 MUSIC_U 的 Cookie"
                                    "tx" -> "粘贴含 uin 与 qm_keyst 的 Cookie"
                                    "kg" -> "粘贴含 token 与 userid 的凭据"
                                    else -> "粘贴含 sessionid 的 Cookie"
                                },
                                color = AccGray, fontSize = 13.sp,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AccText, unfocusedTextColor = AccText,
                            focusedContainerColor = AccField, unfocusedContainerColor = AccField,
                            focusedBorderColor = AccAccent, unfocusedBorderColor = Color.Transparent,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        minLines = 2, maxLines = 4,
                    )
                    Text(
                        "保存登录",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(AccAccent)
                            .clickable {
                                val code = platform
                                val text = manualText
                                MusicState.scope.launch {
                                    try {
                                        val acc = withContext(Dispatchers.IO) {
                                            Account.manualLogin(code, text)
                                        }
                                        AccountStore.save(context, acc)
                                        refreshAccounts()
                                        manualText = ""
                                        showManual = false
                                        message = "登录成功"
                                        loadPlaylists(code)
                                    } catch (e: Exception) {
                                        message = e.message ?: "Cookie 登录失败"
                                    }
                                }
                            }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                }
            }
        } else {
            // 已登录：账号卡 + 退出
            Row(
                Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(accPlatformColor(platform), Color(0xFF3C3C40)),
                        ),
                    )
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (account.avatar.isNotBlank()) {
                    AccountCover(account.avatar, 54)
                } else {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            Account.platformName(platform).take(1),
                            color = accPlatformColor(platform), fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        account.name.ifBlank { "${Account.platformName(platform)}账号" },
                        color = AccText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${Account.platformName(platform)} · 我的歌单 ${playlists.size} 个",
                        color = AccText.copy(alpha = 0.82f), fontSize = 13.sp,
                    )
                }
                Text(
                    "刷新",
                    color = AccText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { loadPlaylists(platform) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "退出",
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(AccAccent)
                        .clickable {
                            AccountStore.clear(context, platform)
                            refreshAccounts()
                            playlists = emptyList()
                            message = "已退出，登录态已清除"
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        message?.let {
            Text(it, color = AccAccent, fontSize = 13.sp, maxLines = 2)
        }

        if (account != null) {
            when {
                loading -> Box(
                    Modifier.fillMaxWidth().height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = AccAccent)
                }
                playlists.isEmpty() -> Box(
                    Modifier.fillMaxWidth().height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("暂无歌单，点刷新再拉一次", color = AccGray, fontSize = 15.sp)
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    gridItemsIndexed(playlists) { _, playlist ->
                        Column(
                            Modifier.shadow(6.dp, RoundedCornerShape(20.dp))
                                .clip(RoundedCornerShape(20.dp)).background(AccCard)
                                .clickable {
                                    MusicState.openPlaylist(context, playlist, account.cookie)
                                    MusicState.pendingTab = 0
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AccountCover(playlist.img, 0)
                            Text(
                                playlist.name, color = AccText, fontSize = 15.sp,
                                fontWeight = FontWeight.Bold, maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (playlist.playCount > 0) {
                                Text(
                                    "${playlist.playCount} 首/播放",
                                    color = AccGray, fontSize = 12.sp, maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Text(
                        "四家账号分别登录、分别退出，互不影响。歌单里的歌点开走已导入音源播放，还没导入音源先到设置页导入。",
                        color = AccGray, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountCover(url: String, sizeDp: Int) {
    var bmp by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNotBlank()) {
            bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = Http.get(url, timeoutMs = 10000).body
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            }
        }
    }
    val modifier = if (sizeDp > 0) {
        Modifier.size(sizeDp.dp).clip(CircleShape)
    } else {
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))
    }
    Box(modifier.background(AccField), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(
                b.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("♪", color = AccGray, fontSize = 26.sp, fontWeight = FontWeight.Black)
        }
    }
}

/** 汽水内置浏览器扫码：加载登录页，轮询 CookieManager 拿到 sessionid 即成功。 */
@Composable
private fun QishuiLoginWebView(modifier: Modifier, onCookie: (String) -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var done by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }
    LaunchedEffect(Unit) {
        while (isActive && !done) {
            delay(2000)
            val cookie = CookieManager.getInstance().getCookie("https://api.qishui.com").orEmpty()
            if (cookie.contains("sessionid=") &&
                !cookie.contains("sessionid=;") && !cookie.endsWith("sessionid=")
            ) {
                done = true
                onCookie(cookie)
            }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            // 出码前清掉旧登录态，避免拿旧账号误报成功
            for (host in listOf("https://api.qishui.com", "https://www.qishui.com", "https://qishui.com")) {
                for (name in listOf("sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt", "uid_tt_ss")) {
                    cm.setCookie(host, "$name=; Max-Age=0; Path=/")
                }
            }
            cm.flush()
            WebView(ctx).apply {
                cm.setAcceptThirdPartyCookies(this, true)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.userAgentString =
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
                webViewClient = WebViewClient()
                loadUrl("https://api.qishui.com/__ntb_login__")
                webView = this
            }
        },
    )
}
