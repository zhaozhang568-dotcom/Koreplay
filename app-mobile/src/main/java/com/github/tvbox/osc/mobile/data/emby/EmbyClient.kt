package com.github.tvbox.osc.mobile.data.emby

import com.github.tvbox.osc.util.ApiLinkCrypto
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Emby 集成：登录 / 片库 / 浏览 / 搜索 / 详情 / 选集 / 直连播放地址。
 * 所有请求经 EmbyProxy.wrap：选了节点就走节点（只对 Emby 生效），没选直连。
 * 账号密码与 token 加密存储（ApiLinkCrypto），不回显密码。
 */
object EmbyClient {

    data class Item(
        val id: String,
        val name: String,
        val type: String,
        val year: Int = 0,
        val overview: String = "",
        val rating: Double = 0.0,
        val runtimeMin: Int = 0,
        val seriesName: String = "",
        val season: Int = 0,
        val episode: Int = 0,
        val resumeTicks: Long = 0,
        val genres: String = "",
    )

    private const val KEY_SERVER = "emby_server"
    private const val KEY_USER = "emby_user"
    private const val KEY_PASS = "emby_pass"
    private const val KEY_TOKEN = "emby_token"
    private const val KEY_USER_ID = "emby_user_id"
    const val DEFAULT_SERVER = "https://yuchu.tv:443"

    fun server(): String = (Hawk.get<String>(KEY_SERVER, "") ?: "").ifBlank { DEFAULT_SERVER }
    fun username(): String = Hawk.get<String>(KEY_USER, "") ?: ""
    fun token(): String = ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_TOKEN, "") ?: "")
    fun userId(): String = Hawk.get<String>(KEY_USER_ID, "") ?: ""
    val loggedIn: Boolean get() = token().isNotBlank() && userId().isNotBlank()

    fun logout() {
        Hawk.delete(KEY_TOKEN); Hawk.delete(KEY_USER_ID); Hawk.delete(KEY_PASS)
    }

    private fun base(): String = server().trim().trimEnd('/')

    private fun authHeader(): String =
        "MediaBrowser Client=\"影视车\", Device=\"Android\", DeviceId=\"yingshiche-emby\", Version=\"1.6.1\"" +
            if (token().isNotBlank()) ", Token=\"${token()}\"" else ""

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val url = EmbyProxy.wrap(base() + path)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20000; conn.readTimeout = 30000
        conn.setRequestProperty("X-Emby-Authorization", authHeader())
        conn.setRequestProperty("Accept", "application/json")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = runCatching {
            (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
        }.getOrDefault("")
        if (code !in 200..299) {
            throw IOException(
                when (code) {
                    401 -> "登录失败：账号或密码不对"
                    404 -> "服务器地址不对（404）"
                    else -> "Emby 请求失败 HTTP $code ${text.take(120)}"
                }
            )
        }
        // Emby 各接口返回格式不一：多数是 {"Items":[...]}，最新入库（Items/Latest）
        // 返回裸数组 [...]，个别服务器/插件还包成 {"Value":[...]}。统一归一成
        // {"Items":[...]} 再交给上层，解析失败只给短提示、不把响应原文甩到界面。
        val trimmed = text.trim()
        if (trimmed.isBlank()) return JSONObject()
        return try {
            when {
                trimmed.startsWith("[") -> JSONObject().put("Items", JSONArray(trimmed))
                else -> {
                    val obj = JSONObject(trimmed)
                    if (!obj.has("Items") && obj.optJSONArray("Value") != null) {
                        obj.put("Items", obj.getJSONArray("Value"))
                    }
                    obj
                }
            }
        } catch (e: Exception) {
            throw IOException("Emby 返回数据无法解析（HTTP $code）")
        }
    }

    fun login(serverUrl: String, user: String, pass: String) {
        Hawk.put(KEY_SERVER, serverUrl.trim().trimEnd('/'))
        Hawk.put(KEY_USER, user.trim())
        Hawk.put(KEY_PASS, ApiLinkCrypto.encryptSecret(pass))
        Hawk.delete(KEY_TOKEN); Hawk.delete(KEY_USER_ID)
        val resp = request(
            "POST", "/Users/AuthenticateByName",
            JSONObject().put("Username", user.trim()).put("Pw", pass),
        )
        val accessToken = resp.optString("AccessToken")
        val uid = resp.optJSONObject("User")?.optString("Id").orEmpty()
        if (accessToken.isBlank() || uid.isBlank()) throw IOException("登录失败：服务器没返回 token")
        Hawk.put(KEY_TOKEN, ApiLinkCrypto.encryptSecret(accessToken))
        Hawk.put(KEY_USER_ID, uid)
    }

    /** token 失效时用存的账号密码自动重登一次。 */
    private fun <T> withRelogin(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        val pass = ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_PASS, "") ?: "")
        if (e.message?.contains("401") == true || e.message?.contains("登录失败") == true) {
            if (pass.isNotEmpty() && username().isNotBlank()) {
                login(server(), username(), pass)
                block()
            } else throw e
        } else throw e
    }

    private fun parseItem(o: JSONObject): Item {
        val ticks = o.optLong("RunTimeTicks", 0)
        return Item(
            id = o.optString("Id"),
            name = o.optString("Name"),
            type = o.optString("Type"),
            year = o.optInt("ProductionYear", 0),
            overview = o.optString("Overview"),
            rating = o.optDouble("CommunityRating", 0.0),
            runtimeMin = if (ticks > 0) (ticks / 600_000_000L).toInt() else 0,
            seriesName = o.optString("SeriesName"),
            season = o.optInt("ParentIndexNumber", 0),
            episode = o.optInt("IndexNumber", 0),
            resumeTicks = o.optJSONObject("UserData")?.optLong("PlaybackPositionTicks", 0) ?: 0,
            genres = o.optJSONArray("Genres")?.let { arr ->
                (0 until arr.length()).joinToString(" / ") { arr.optString(it) }
            } ?: "",
        )
    }

    private fun itemsOf(resp: JSONObject): List<Item> {
        // 兼容 {"Items":[...]} 与 {"Value":[...]} 两种包法
        val arr = resp.optJSONArray("Items") ?: resp.optJSONArray("Value") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseItem) }
    }

    fun libraries(): List<Item> = withRelogin {
        itemsOf(request("GET", "/Users/${userId()}/Views"))
    }

    fun browse(parentId: String, startIndex: Int = 0, limit: Int = 60): Pair<List<Item>, Int> = withRelogin {
        val path = "/Users/${userId()}/Items?ParentId=$parentId&Recursive=true" +
            "&IncludeItemTypes=Movie,Series&SortBy=SortName&SortOrder=Ascending" +
            "&Fields=Overview,Genres&StartIndex=$startIndex&Limit=$limit"
        val resp = request("GET", path)
        itemsOf(resp) to resp.optInt("TotalRecordCount", 0)
    }

    fun latest(limit: Int = 30): List<Item> = withRelogin {
        itemsOf(request("GET", "/Users/${userId()}/Items/Latest?Limit=$limit&Fields=Overview"))
    }

    fun search(keyword: String): List<Item> = withRelogin {
        val q = URLEncoder.encode(keyword.trim(), "UTF-8")
        val path = "/Users/${userId()}/Items?Recursive=true&SearchTerm=$q" +
            "&IncludeItemTypes=Movie,Series&Limit=60&Fields=Overview,Genres"
        itemsOf(request("GET", path))
    }

    fun detail(itemId: String): Item = withRelogin {
        parseItem(request("GET", "/Users/${userId()}/Items/$itemId"))
    }

    fun seasons(seriesId: String): List<Item> = withRelogin {
        itemsOf(request("GET", "/Shows/$seriesId/Seasons?UserId=${userId()}"))
    }

    fun episodes(seriesId: String, seasonId: String): List<Item> = withRelogin {
        itemsOf(request("GET", "/Shows/$seriesId/Episodes?SeasonId=$seasonId&UserId=${userId()}&Fields=Overview"))
    }

    fun imageUrl(item: Item, maxWidth: Int = 400): String =
        EmbyProxy.wrap("${base()}/Items/${item.id}/Images/Primary?maxWidth=$maxWidth&api_key=${token()}")

    /** 直连播放地址（Static=true 原文件直出，内核自己解码；经节点时走中继）。 */
    fun streamUrl(item: Item): String =
        EmbyProxy.wrap("${base()}/Videos/${item.id}/stream?Static=true&api_key=${enc(token())}")

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** 内核（EXO 为主）能直接解的音频编码；DTS/TrueHD 等不在内，EXO 会静默跳过音轨。 */
    private val SUPPORTED_AUDIO = setOf("aac", "mp3", "ac3", "eac3", "opus", "vorbis", "flac", "alac", "pcm_s16le", "pcm_s24le")

    /**
     * 播放能力声明。必须带：不带 DeviceProfile 时服务器不知道客户端能解什么，
     * 给的 DirectStreamUrl 重封装可能不带音频轨，表现为有画面没声音。
     * 直放只声明内核能解的音频编码，不可解的（如 DTS/TrueHD）让服务器转 AAC。
     */
    private fun deviceProfile(): JSONObject = JSONObject()
        .put("Name", "影视车")
        .put("MaxStreamingBitrate", 140_000_000)
        .put("MusicStreamingTranscodingBitrate", 384_000)
        .put("TimelineOffsetSeconds", 5)
        .put("DirectPlayProfiles", JSONArray()
            .put(JSONObject()
                .put("Container", "mkv,mp4,mov,avi,ts,m2ts,mpeg,mpg,webm,wmv,flv")
                .put("Type", "Video")
                .put("VideoCodec", "h264,hevc,mpeg4,vp8,vp9,av1")
                .put("AudioCodec", SUPPORTED_AUDIO.joinToString(",")))
            .put(JSONObject()
                .put("Container", "mp3,aac,flac,opus,ogg,wav,m4a")
                .put("Type", "Audio")))
        .put("TranscodingProfiles", JSONArray()
            .put(JSONObject()
                .put("Container", "ts")
                .put("Type", "Video")
                .put("AudioCodec", "aac")
                .put("VideoCodec", "h264,hevc")
                .put("Context", "Streaming")
                .put("Protocol", "hls")
                .put("MaxAudioChannels", "6")
                .put("MinSegments", 1)
                .put("BreakOnNonKeyFrames", true))
            .put(JSONObject()
                .put("Container", "mkv")
                .put("Type", "Video")
                .put("AudioCodec", "aac")
                .put("VideoCodec", "h264,hevc")
                .put("Context", "Streaming")
                .put("Protocol", "http")
                .put("MaxAudioChannels", "6")))
        .put("SubtitleProfiles", JSONArray()
            .put(JSONObject().put("Format", "srt").put("Method", "External"))
            .put(JSONObject().put("Format", "ass").put("Method", "External"))
            .put(JSONObject().put("Format", "ssa").put("Method", "External")))

    /**
     * 播放前先问服务器要 PlaybackInfo（带 DeviceProfile），按默认音轨选地址：
     * - 默认音轨内核能解：拼 Static=true 原文件直连（带容器后缀与 MediaSourceId，
     *   全部音轨保留）。旧拼法没后缀没 MediaSourceId 不少服务器直接 404/400；
     *   而服务器的 DirectStreamUrl 重封装在没声明能力时可能丢音频轨，只作兜底。
     * - 默认音轨是 DTS/TrueHD 等 EXO 解不了的：用服务器转码/重封装地址
     *   （TranscodingUrl 优先，其次 DirectStreamUrl），音频转 AAC 才有声；
     *   服务器没给就自己拼 Static=false 流地址并指定 AudioStreamIndex 与
     *   AudioCodec=aac，强制带上该音轨。
     * PlaybackInfo 拿不到时回退旧地址，不挡播放。须在 IO 线程调用。
     */
    fun playbackUrl(item: Item): String = runCatching {
        withRelogin {
            val body = JSONObject()
                .put("UserId", userId())
                .put("MaxStreamingBitrate", 140_000_000)
                .put("EnableDirectPlay", true)
                .put("EnableDirectStream", true)
                .put("EnableTranscoding", true)
                .put("AutoOpenLiveStream", true)
                .put("DeviceProfile", deviceProfile())
            val resp = request("POST", "/Items/${item.id}/PlaybackInfo?UserId=${userId()}", body)
            val src = resp.optJSONArray("MediaSources")?.optJSONObject(0)
                ?: throw IOException("服务器没返回媒体源")
            val msId = src.optString("Id").ifBlank { item.id }
            val container = src.optString("Container")
                .substringBefore(',').trim().lowercase()
            val ext = if (container.isNotBlank()) ".$container" else ""
            val staticUrl = "${base()}/Videos/${item.id}/stream$ext" +
                "?Static=true&MediaSourceId=${enc(msId)}&api_key=${enc(token())}"

            // 默认音轨（IsDefault 优先，否则第一条音频轨）编码是否可解
            val streams = src.optJSONArray("MediaStreams")
            var audioIndex = -1
            var audioCodec = ""
            var fallbackIndex = -1
            var fallbackCodec = ""
            if (streams != null) {
                for (i in 0 until streams.length()) {
                    val st = streams.optJSONObject(i) ?: continue
                    if (!st.optString("Type").equals("Audio", ignoreCase = true)) continue
                    if (fallbackIndex < 0) {
                        fallbackIndex = st.optInt("Index", -1)
                        fallbackCodec = st.optString("Codec").lowercase()
                    }
                    if (st.optBoolean("IsDefault", false)) {
                        audioIndex = st.optInt("Index", -1)
                        audioCodec = st.optString("Codec").lowercase()
                        break
                    }
                }
            }
            if (audioIndex < 0) { audioIndex = fallbackIndex; audioCodec = fallbackCodec }
            val audioOk = audioCodec.isBlank() || audioCodec in SUPPORTED_AUDIO

            fun absolutize(u: String): String = when {
                u.startsWith("http") -> u
                u.startsWith("/") -> base() + u
                else -> base() + "/" + u
            }

            val url = if (audioOk) {
                staticUrl
            } else {
                val transcoding = src.optString("TranscodingUrl")
                val direct = src.optString("DirectStreamUrl")
                when {
                    transcoding.isNotBlank() -> absolutize(transcoding)
                    direct.isNotBlank() -> absolutize(direct)
                    else -> "${base()}/Videos/${item.id}/stream$ext" +
                        "?Static=false&MediaSourceId=${enc(msId)}" +
                        (if (audioIndex >= 0) "&AudioStreamIndex=$audioIndex" else "") +
                        "&AudioCodec=aac&VideoCodec=h264,hevc" +
                        "&TranscodingMaxAudioChannels=6&api_key=${enc(token())}"
                }
            }
            // 服务器给的地址可能没带 api_key，补上免得内核请求被 401
            val withKey = if (url.contains("api_key=")) url
                else url + (if (url.contains('?')) "&" else "?") + "api_key=${enc(token())}"
            EmbyProxy.wrap(withKey)
        }
    }.getOrElse { streamUrl(item) }

    fun serverHostPort(): Pair<String, Int> {
        val u = URL(base())
        return u.host to if (u.port > 0) u.port else if (u.protocol == "https") 443 else 80
    }
}
