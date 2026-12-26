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

    /**
     * 直连播放地址（Static=true 原文件直出，内核自己解码；经节点时走中继）。
     * 拿不到 PlaybackInfo 时音轨编码未知，带 yingshiche_mpv 标记让播放会话
     * 切 EXO+FFmpeg 音频软解，避免系统解码器解不了 DTS/TrueHD/AC3 时有画面没声音。
     */
    fun streamUrl(item: Item): String =
        EmbyProxy.wrap("${base()}/Videos/${item.id}/stream?Static=true&yingshiche_mpv=1&api_key=${enc(token())}")

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /**
     * EXO 在多数手机上能直接解的音频编码。AC3/EAC3/DTS/TrueHD 不在内：
     * Media3 本体不带这些解码器、手机系统也常没有，EXO 会静默跳过音轨，
     * 表现为有画面没声音（《魔女》MKV 实测）。这类音轨改走 EXO 内置 FFmpeg 音频软解（扩展渲染器已随包）。
     */
    private val EXO_AUDIO = setOf("aac", "mp3", "opus", "vorbis", "flac")

    /**
     * 播放能力声明。按 EXO+FFmpeg 本地解码能力声明直放（含 DTS/TrueHD/AC3/EAC3），
     * 让服务器给原文件直连信息；不依赖服务器转码——公益服常禁用转码，
     * 且 DirectStream 重封装不改音轨编码，EXO 照样解不了、还是没声音。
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
                .put("AudioCodec", "aac,mp3,ac3,eac3,dts,truehd,opus,vorbis,flac,alac,pcm_s16le,pcm_s24le"))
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
     * 播放前先问服务器要 PlaybackInfo（带 DeviceProfile）拿媒体源 Id 与容器，
     * 一律拼 Static=true 原文件直连（带容器后缀与 MediaSourceId，全轨保留）：
     * 旧拼法没后缀没 MediaSourceId 不少服务器直接 404/400。
     * 不再走服务器转码/DirectStreamUrl：公益服常禁用转码，且 DirectStream
     * 重封装不改音轨编码，DTS/TrueHD/AC3/EAC3 在 EXO 上仍是没声音。
     * 音轨系统解码器解不了（或编码未知）时在地址上带 yingshiche_mpv=1 标记
     * （历史标记名保留兼容旧历史地址），播放会话见标记只把这一集切到
     * EXO+FFmpeg 音频软解并剥掉该参数再起播（不改默认内核设置）；
     * 不再强切 MPV——实测 MPV 对 Emby https MKV 起播失败后自动切回
     * EXO 仍没声音，Yamby 同片正常靠的是 FFmpeg 软解路线。
     * PlaybackInfo 拿不到回退旧地址。
     * 须在 IO 线程调用。
     */
    fun playbackUrl(item: Item): String = runCatching {
        withRelogin {
            val body = JSONObject()
                .put("UserId", userId())
                .put("MaxStreamingBitrate", 140_000_000)
                .put("EnableDirectPlay", true)
                .put("EnableDirectStream", true)
                .put("EnableTranscoding", false)
                .put("AutoOpenLiveStream", true)
                .put("DeviceProfile", deviceProfile())
            val resp = request("POST", "/Items/${item.id}/PlaybackInfo?UserId=${userId()}", body)
            val src = resp.optJSONArray("MediaSources")?.optJSONObject(0)
                ?: throw IOException("服务器没返回媒体源")
            val msId = src.optString("Id").ifBlank { item.id }
            val container = src.optString("Container")
                .substringBefore(',').trim().lowercase()
            val ext = if (container.isNotBlank()) ".$container" else ""

            // 任一音轨系统解码器解不了就标记走 FFmpeg 软解：只看默认轨会漏——
            // 服务器标的默认轨与播放器实际选的轨（语言偏好/轨道记忆）未必一致。
            // MKV/TS 等容器几乎必带 AC3/DTS，编码报告再说是 AAC 也一并标记；
            // MP4/WebM 的 AAC 仍走 EXO 自动模式不拖 4K。
            val streams = src.optJSONArray("MediaStreams")
            val audioCodecs = mutableListOf<String>()
            if (streams != null) {
                for (i in 0 until streams.length()) {
                    val st = streams.optJSONObject(i) ?: continue
                    if (!st.optString("Type").equals("Audio", ignoreCase = true)) continue
                    audioCodecs += st.optString("Codec").lowercase()
                }
            }
            val riskyContainer = container in setOf("mkv", "ts", "m2ts", "avi", "wmv", "flv", "mpg", "mpeg")
            val needFfmpegAudio = riskyContainer || audioCodecs.isEmpty() ||
                audioCodecs.any { it !in EXO_AUDIO }

            val url = "${base()}/Videos/${item.id}/stream$ext" +
                "?Static=true&MediaSourceId=${enc(msId)}" +
                (if (needFfmpegAudio) "&yingshiche_mpv=1" else "") +
                "&api_key=${enc(token())}"
            EmbyProxy.wrap(url)
        }
    }.getOrElse { streamUrl(item) }

    fun serverHostPort(): Pair<String, Int> {
        val u = URL(base())
        return u.host to if (u.port > 0) u.port else if (u.protocol == "https") 443 else 80
    }
}
