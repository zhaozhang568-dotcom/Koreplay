package com.github.tvbox.osc.mobile.ui.music

import org.json.JSONObject

/**
 * 三个平台的公开搜索接口（2026-12-18 沙箱实测可返回）：
 * - kw 酷我 search.kuwo.cn/r.s（单引号伪 JSON，逐字段正则提取）
 * - tx QQ smartbox（正式搜索接口对部分 IP 返回空，smartbox 稳定但条数少）
 * - wy 网易云 music.163.com/api/search/get
 * 搜不到就返回空列表，由 UI 如实提示，不伪造。
 */
internal object Search {
    val platforms = listOf(
        "kw" to "酷我", "tx" to "QQ音乐", "wy" to "网易云",
        "kg" to "酷狗", "qs" to "汽水", "mg" to "咪咕",
    )

    fun search(platform: String, keyword: String): List<Song> = when (platform) {
        "kw" -> searchKuwo(keyword)
        "tx" -> searchQq(keyword)
        "wy" -> searchNetease(keyword)
        "kg" -> searchKugou(keyword)
        "qs" -> searchQishui(keyword)
        "mg" -> searchMigu(keyword)
        else -> emptyList()
    }

    private fun searchKuwo(keyword: String): List<Song> {
        val url = "http://search.kuwo.cn/r.s?all=${Http.enc(keyword)}&ft=music&itemset=web_2013" +
            "&client=kt&pn=0&rn=30&rformat=json&encoding=utf8"
        val text = Http.get(url).text
        return parseKuwo(text)
    }

    internal fun parseKuwo(text: String): List<Song> {
        val songs = mutableListOf<Song>()
        // 每条记录以 'AARTIST' 开头
        val items = text.split("'AARTIST'")
        for (item in items.drop(1)) {
            fun field(name: String): String =
                Regex("'$name':'([^']*)'").find(item)?.groupValues?.get(1) ?: ""
            val rid = field("MUSICRID").removePrefix("MUSIC_")
            val name = cleanText(field("SONGNAME").ifBlank { field("NAME") })
            if (rid.isBlank() || name.isBlank()) continue
            val picShort = field("web_albumpic_short")
            songs.add(
                Song(
                    source = "kw",
                    songmid = rid,
                    name = name,
                    singer = cleanText(field("ARTIST")),
                    albumName = cleanText(field("ALBUM")),
                    albumId = field("ALBUMID"),
                    intervalSec = field("DURATION").toIntOrNull() ?: 0,
                    img = if (picShort.isNotBlank()) "https://img1.kuwo.cn/star/albumcover/$picShort" else "",
                    isVip = Regex("'feeType':\\{'album':'[^']*','bookvip':'[^']*','song':'[^']*','vip':'(1)'").containsMatchIn(item),
                )
            )
        }
        return songs
    }

    private fun searchQq(keyword: String): List<Song> {
        val url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?key=${Http.enc(keyword)}" +
            "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8" +
            "&notice=0&platform=yqq.json&needNewCode=0"
        val text = Http.get(url, mapOf("Referer" to "https://y.qq.com/")).text
        return parseQq(text)
    }

    internal fun parseQq(text: String): List<Song> {
        val root = JSONObject(text)
        val list = root.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("itemlist")
            ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val mid = item.optString("mid")
            val name = cleanText(item.optString("name"))
            if (mid.isBlank() || name.isBlank()) continue
            songs.add(
                Song(
                    source = "tx",
                    songmid = mid,
                    name = name,
                    singer = cleanText(item.optString("singer")),
                    img = item.optString("pic"),
                )
            )
        }
        return songs
    }

    private fun searchNetease(keyword: String): List<Song> {
        val url = "https://music.163.com/api/search/get?s=${Http.enc(keyword)}&type=1&offset=0&limit=30"
        val text = Http.get(url, mapOf("Referer" to "https://music.163.com/")).text
        return parseNetease(text)
    }

    internal fun parseNetease(text: String): List<Song> {
        val root = JSONObject(text)
        val list = root.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            val name = cleanText(item.optString("name"))
            if (id <= 0 || name.isBlank()) continue
            val artists = item.optJSONArray("artists")
            val singer = buildString {
                if (artists != null) for (j in 0 until artists.length()) {
                    val a = artists.optJSONObject(j)?.optString("name") ?: continue
                    if (isNotEmpty()) append(" / ")
                    append(a)
                }
            }
            val album = item.optJSONObject("album")
            songs.add(
                Song(
                    source = "wy",
                    songmid = id.toString(),
                    name = name,
                    singer = singer,
                    albumName = cleanText(album?.optString("name") ?: ""),
                    albumId = album?.optLong("id")?.toString() ?: "",
                    intervalSec = (item.optLong("duration") / 1000).toInt(),
                    img = album?.optString("picUrl") ?: "",
                    isVip = item.optInt("fee") == 1,
                )
            )
        }
        return songs
    }


    /** 热歌榜（2026-12-23 沙箱实测三家均可直连返回）：
     * - kw 酷我热歌榜 kbangserver id=16
     * - tx QQ 热歌榜 topid=26
     * - wy 网易云热歌榜歌单 3778678
     * 取前 50 首，点歌走 LX 音源取链，与搜索结果同构。 */
    val chartKinds = listOf("hot" to "热歌榜", "new" to "新歌榜", "rise" to "飙升榜")

    fun chart(platform: String, kind: String = "hot"): List<Song> = when (platform) {
        "kw" -> chartKuwo(when (kind) { "new" -> 17; "rise" -> 93; else -> 16 })
        "tx" -> chartQq(when (kind) { "new" -> 27; "rise" -> 62; else -> 26 })
        "wy" -> chartNetease(when (kind) { "new" -> "3779629"; "rise" -> "19723756"; else -> "3778678" })
        "kg" -> chartKugou(when (kind) { "new" -> 74534; "rise" -> 6666; else -> 8888 })
        "mg" -> chartMigu(when (kind) { "new" -> "27553319"; "rise" -> "75959118"; else -> "27186466" })
        // 汽水无公开榜单接口，用对应关键词的真实搜索结果充当榜单
        "qs" -> searchQishui(when (kind) { "new" -> "新歌"; "rise" -> "抖音热歌"; else -> "热歌" })
        else -> emptyList()
    }

    /** 网易云推荐/精品歌单（2026-12-23 实测可直连）。kind: rec 为你推荐 / hq 精品榜单 */
    fun playlists(kind: String): List<Playlist> {
        val url = if (kind == "hq")
            "https://music.163.com/api/playlist/highquality/list?cat=%E5%85%A8%E9%83%A8&limit=12"
        else "https://music.163.com/api/personalized/playlist?limit=12"
        val root = JSONObject(Http.get(url, mapOf("Referer" to "https://music.163.com/")).text)
        val list = root.optJSONArray("playlists") ?: root.optJSONArray("result") ?: return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            val name = cleanText(item.optString("name"))
            if (id <= 0 || name.isBlank()) continue
            out.add(Playlist("wy:$id", name,
                item.optString("picUrl").ifBlank { item.optString("coverImgUrl") },
                item.optLong("playCount")))
        }
        return out
    }

    fun playlistTracks(id: String): List<Song> = chartNetease(id)

    /** 酷我歌单推荐（平台公开接口），id 带 kw: 前缀区分网易云歌单。 */
    fun kuwoPlaylists(): List<Playlist> {
        val url = "https://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList" +
            "?loginUid=0&loginSid=0&appUid=76039576&pn=1&rn=24&order=hot&httpsStatus=1"
        val root = JSONObject(Http.get(url, mapOf("Referer" to "https://www.kuwo.cn/")).text)
        val list = root.optJSONObject("data")?.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val name = cleanText(item.optString("name"))
            if (id.isBlank() || name.isBlank()) continue
            out.add(Playlist("kw:$id", name, item.optString("img"),
                item.optString("listencnt").toLongOrNull() ?: 0L))
        }
        return out
    }

    fun kuwoPlaylistTracks(pid: String): List<Song> {
        val url = "https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=$pid&pn=0&rn=100" +
            "&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.1.1.2_W1&newver=1"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONArray("musiclist") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").ifBlank { item.optString("musicrid").removePrefix("MUSIC_") }
            val name = cleanText(item.optString("name"))
            if (id.isBlank() || name.isBlank()) continue
            songs.add(Song(source = "kw", songmid = id, name = name,
                singer = cleanText(item.optString("artist")),
                albumName = cleanText(item.optString("album")),
                albumId = item.optString("albumid"),
                intervalSec = item.optString("duration").toIntOrNull() ?: 0,
                img = item.optString("albumpic").ifBlank {
                    "https://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=$id"
                },
                isVip = item.optJSONObject("payInfo")?.optJSONObject("feeType")?.optString("vip") == "1"))
        }
        return songs
    }

    /** 首页甄选歌单（各平台甄选拉法，2026-12-25实测）：
     * kw getRcmPlayList / tx fcg_get_diss_by_tag / wy personalized / kg search/special。
     * mg、qs 需登录态接口（汽水 luna discover免登录404），无免登录歌单接口，返回空保留榜单首页。 */
    fun homePlaylists(platform: String): List<Playlist> = when (platform) {
        "kw" -> kuwoPlaylists()
        "tx" -> qqPlaylists()
        "wy" -> playlists("rec") + playlists("hq")
        "kg" -> kugouPlaylists()
        else -> emptyList()
    }

    /** 按歌单id前缀分发拉歌曲，不跨平台冒充。cookie 为账号登录态（我的歌单私密单靠它）。 */
    fun playlistTracksById(fullId: String, cookie: String = ""): List<Song> = when {
        fullId.startsWith("kw:") -> kuwoPlaylistTracks(fullId.removePrefix("kw:"))
        fullId.startsWith("tx:") -> qqPlaylistTracks(fullId.removePrefix("tx:"), cookie)
        fullId.startsWith("kg:gcid:") -> Account.kugouTracks(fullId.removePrefix("kg:gcid:"), cookie)
        fullId.startsWith("kg:") -> kugouPlaylistTracks(fullId.removePrefix("kg:"))
        fullId.startsWith("qs:") -> Account.qishuiTracks(fullId.removePrefix("qs:"), cookie)
        else -> chartNetease(fullId.removePrefix("wy:"), cookie)
    }

    private fun qqPlaylists(): List<Playlist> {
        val url = "https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?picmid=1&rnd=0.5" +
            "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8" +
            "&notice=0&platform=yqq.json&needNewCode=0&categoryId=10000000&sortId=5&sin=0&ein=23"
        val root = JSONObject(Http.get(url, mapOf("Referer" to "https://y.qq.com/")).text)
        val list = root.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("dissid")
            val name = cleanText(item.optString("dissname"))
            if (id.isBlank() || name.isBlank()) continue
            out.add(Playlist("tx:$id", name, item.optString("imgurl"), item.optLong("listennum")))
        }
        return out
    }

    private fun qqPlaylistTracks(dissId: String, cookie: String = ""): List<Song> {
        val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg" +
            "?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$dissId"
        val headers = if (cookie.isBlank()) mapOf("Referer" to "https://y.qq.com/")
            else mapOf("Referer" to "https://y.qq.com/", "Cookie" to cookie)
        var text = Http.get(url, headers).text.trim()
        if (text.startsWith("jsonCallback(")) text = text.removePrefix("jsonCallback(").removeSuffix(")")
        val list = JSONObject(text).optJSONArray("cdlist")?.optJSONObject(0)
            ?.optJSONArray("songlist") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until minOf(list.length(), 100)) {
            val item = list.optJSONObject(i) ?: continue
            val mid = item.optString("mid")
            val name = cleanText(item.optString("name"))
            if (mid.isBlank() || name.isBlank()) continue
            val singers = item.optJSONArray("singer")
            val singer = buildString {
                if (singers != null) for (j in 0 until singers.length()) {
                    val n = singers.optJSONObject(j)?.optString("name") ?: continue
                    if (isNotEmpty()) append(" / ")
                    append(n)
                }
            }
            val album = item.optJSONObject("album")
            val albumMid = album?.optString("mid") ?: ""
            songs.add(Song(source = "tx", songmid = mid, name = name,
                singer = cleanText(singer),
                albumName = cleanText(album?.optString("name") ?: ""),
                albumId = albumMid, intervalSec = item.optInt("interval"),
                img = if (albumMid.isNotBlank())
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else "",
                isVip = item.optJSONObject("pay")?.optInt("payplay") == 1))
        }
        return songs
    }

    private fun kugouPlaylists(): List<Playlist> {
        val url = "http://mobilecdn.kugou.com/api/v3/search/special?version=9108&highlight=0" +
            "&keyword=${Http.enc("热门歌单")}&page=1&pagesize=24"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optLong("specialid").toString()
            val name = cleanText(item.optString("specialname").replace(Regex("</?\\d+>"), ""))
            if (id == "0" || name.isBlank()) continue
            val img = (item.optString("imgurl").ifBlank { item.optString("img") })
                .replace("{size}", "240")
            out.add(Playlist("kg:$id", name, img, item.optLong("playcount")))
        }
        return out
    }

    private fun kugouPlaylistTracks(specialId: String): List<Song> {
        val url = "http://mobilecdnbj.kugou.com/api/v3/special/song?version=9108&plat=0" +
            "&pagesize=100&area_code=1&page=1&specialid=$specialId"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val hash = item.optString("hash")
            val filename = cleanText(item.optString("filename"))
            val name = cleanText(item.optString("songname"))
                .ifBlank { filename.substringAfter(" - ", filename) }
            val singer = cleanText(item.optString("singername"))
                .ifBlank { filename.substringBefore(" - ", "") }
            if (hash.isBlank() || name.isBlank()) continue
            songs.add(Song(source = "kg", songmid = hash, name = name, singer = singer,
                albumId = item.optString("album_id"), intervalSec = item.optInt("duration"),
                img = (item.optJSONObject("trans_param")?.optString("union_cover") ?: "")
                    .replace("{size}", "240"),
                hash = hash, isVip = item.optInt("pay_type") == 3))
        }
        return songs
    }

    private fun chartKuwo(bangId: Int): List<Song> {
        // 多取一倍，过滤 DJ/改编/翻唱版后仍凑满 50 首原唱
        val url = "http://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=0&rn=120" +
            "&type=bang&data=content&id=$bangId&show_copyright_off=1&pcmp4=1&isbang=1"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONArray("musiclist") ?: return emptyList()
        val songs = mutableListOf<Song>()
        val remixRe = Regex(
            "dj|remix|改编|翻唱|cover|伴奏|变速|加速版|抖音版|快手版|\\([^)]*版\\)|（[^）]*版）",
            RegexOption.IGNORE_CASE,
        )
        for (i in 0 until list.length()) {
            if (songs.size >= 50) break
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val name = cleanText(item.optString("name"))
            if (id.isBlank() || name.isBlank()) continue
            if (remixRe.containsMatchIn(name)) continue
            songs.add(
                Song(
                    source = "kw",
                    songmid = id,
                    name = name,
                    singer = cleanText(item.optString("artist")),
                    albumName = cleanText(item.optString("album")),
                    albumId = item.optString("albumid"),
                    intervalSec = item.optString("duration").toIntOrNull()
                        ?: item.optInt("song_duration"),
                    img = "https://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=$id",
                    isVip = item.optJSONObject("payInfo")?.optJSONObject("feeType")?.optString("vip") == "1",
                )
            )
        }
        return songs
    }

    private fun chartQq(topId: Int): List<Song> {
        val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?tpl=3&page=detail" +
            "&topid=$topId&type=top&song_begin=0&song_num=50&g_tk=5381&loginUin=0&hostUin=0" +
            "&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0"
        val root = JSONObject(Http.get(url, mapOf("Referer" to "https://y.qq.com/")).text)
        val list = root.optJSONArray("songlist") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val data = list.optJSONObject(i)?.optJSONObject("data") ?: continue
            val mid = data.optString("songmid")
            val name = cleanText(data.optString("songname"))
            if (mid.isBlank() || name.isBlank()) continue
            val singers = data.optJSONArray("singer")
            val singer = buildString {
                if (singers != null) for (j in 0 until singers.length()) {
                    val n = singers.optJSONObject(j)?.optString("name") ?: continue
                    if (isNotEmpty()) append(" / ")
                    append(n)
                }
            }
            val albumMid = data.optString("albummid")
            songs.add(
                Song(
                    source = "tx",
                    songmid = mid,
                    name = name,
                    singer = cleanText(singer),
                    albumName = cleanText(data.optString("albumname")),
                    albumId = albumMid,
                    intervalSec = data.optInt("interval"),
                    img = if (albumMid.isNotBlank())
                        "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else "",
                    isVip = data.optJSONObject("pay")?.optInt("payplay") == 1,
                )
            )
        }
        return songs
    }

    private fun chartNetease(playlistId: String, cookie: String = ""): List<Song> {
        val url = "https://music.163.com/api/playlist/detail?id=$playlistId"
        val headers = if (cookie.isBlank()) mapOf("Referer" to "https://music.163.com/")
            else mapOf("Referer" to "https://music.163.com/", "Cookie" to cookie)
        val root = JSONObject(Http.get(url, headers).text)
        val list = root.optJSONObject("result")?.optJSONArray("tracks") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until minOf(list.length(), 50)) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            val name = cleanText(item.optString("name"))
            if (id <= 0 || name.isBlank()) continue
            val artists = item.optJSONArray("artists")
            val singer = buildString {
                if (artists != null) for (j in 0 until artists.length()) {
                    val a = artists.optJSONObject(j)?.optString("name") ?: continue
                    if (isNotEmpty()) append(" / ")
                    append(a)
                }
            }
            val album = item.optJSONObject("album")
            songs.add(
                Song(
                    source = "wy",
                    songmid = id.toString(),
                    name = name,
                    singer = singer,
                    albumName = cleanText(album?.optString("name") ?: ""),
                    albumId = album?.optLong("id")?.toString() ?: "",
                    intervalSec = (item.optLong("duration") / 1000).toInt(),
                    img = album?.optString("picUrl") ?: "",
                    isVip = item.optInt("fee") == 1,
                )
            )
        }
        return songs
    }


    /** 酷狗移动端公开接口（2026-12-24 沙箱实测搜索/榜单均可直连）。
     *  songmid 与 hash 都填歌曲 hash，LX 音源 kg 取链靠 hash。 */
    private fun searchKugou(keyword: String): List<Song> {
        val url = "http://mobilecdn.kugou.com/api/v3/search/song?format=json" +
            "&keyword=${Http.enc(keyword)}&page=1&pagesize=30&showtype=1"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val hash = item.optString("hash")
            val name = cleanText(item.optString("songname"))
            if (hash.isBlank() || name.isBlank()) continue
            songs.add(
                Song(
                    source = "kg",
                    songmid = hash,
                    name = name,
                    singer = cleanText(item.optString("singername")),
                    albumName = cleanText(item.optString("album_name")),
                    albumId = item.optString("album_id"),
                    intervalSec = item.optInt("duration"),
                    img = (item.optJSONObject("trans_param")?.optString("union_cover") ?: "")
                        .replace("{size}", "240"),
                    hash = hash, isVip = item.optInt("pay_type") == 3,
                )
            )
        }
        return songs
    }

    private fun chartKugou(rankId: Int): List<Song> {
        val url = "http://mobilecdn.kugou.com/api/v3/rank/song?version=9108&ranktype=1" +
            "&plat=0&pagesize=50&area_code=1&page=1&rankid=$rankId"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val hash = item.optString("hash")
            val name = cleanText(item.optString("songname"))
            if (hash.isBlank() || name.isBlank()) continue
            val authors = item.optJSONArray("authors")
            val singer = buildString {
                if (authors != null) for (j in 0 until authors.length()) {
                    val n = authors.optJSONObject(j)?.optString("author_name") ?: continue
                    if (isNotEmpty()) append(" / ")
                    append(n)
                }
            }
            val avatar = authors?.optJSONObject(0)?.optString("sizable_avatar") ?: ""
            songs.add(
                Song(
                    source = "kg",
                    songmid = hash,
                    name = name,
                    singer = cleanText(singer),
                    albumId = item.optString("album_id"),
                    intervalSec = item.optInt("duration"),
                    img = avatar.replace("{size}", "240"),
                    hash = hash, isVip = item.optInt("pay_type") == 3,
                )
            )
        }
        return songs
    }

    /** 汽水车机搜索接口（2026-12-24 沙箱实测可直连，与用户导入音源同源）。
     *  songmid=item_id，LX 音源 qs 取链靠它。 */
    private fun searchQishui(keyword: String): List<Song> {
        val url = "https://api-vehicle.volcengine.com/v2/search/type?keyword=${Http.enc(keyword)}" +
            "&search_type=music&limit=30&real_offset=0&search_source=qishui"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("item_id")
            val name = cleanText(item.optString("title"))
            if (id.isBlank() || name.isBlank()) continue
            songs.add(
                Song(
                    source = "qs",
                    songmid = id,
                    name = name,
                    singer = cleanText(item.optJSONObject("author_info")?.optString("name") ?: ""),
                    intervalSec = item.optInt("duration"),
                    img = item.optString("cover_url"),
                    isVip = item.optJSONObject("qishui_label_info")?.optBoolean("only_vip_playable") == true,
                )
            )
        }
        return songs
    }

    /** 咪咕搜索需签名头（LX 同款签名，2026-12-24 沙箱实测可返回）。
     *  songmid=songId，copyrightId 一并带上，LX 音源 mg 取链靠它。 */
    private fun searchMigu(keyword: String): List<Song> {
        val time = System.currentTimeMillis().toString()
        val deviceId = "963B7AA0D21511ED807EE5846EC87D20"
        val sign = md5(keyword + "6cdc72a439cef99a3418d2a78aa28c73" +
            "yyapp2d16148780a1dcc7408e06336b98cfd50" + deviceId + time)
        val url = "https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0&isCopyright=1" +
            "&searchSwitch=%7B%22song%22%3A1%2C%22album%22%3A0%2C%22singer%22%3A0%2C%22tagSong%22%3A1" +
            "%2C%22mvSong%22%3A0%2C%22bestShow%22%3A1%2C%22songlist%22%3A0%2C%22lyricSong%22%3A0%7D" +
            "&pageSize=30&text=${Http.enc(keyword)}&pageNo=1&sort=0&sid=USS"
        val root = JSONObject(Http.get(url, mapOf(
            "uiVersion" to "A_music_3.6.1",
            "deviceId" to deviceId,
            "timestamp" to time,
            "sign" to sign,
            "channel" to "0146921",
        )).text)
        val groups = root.optJSONObject("songResultData")?.optJSONArray("resultList")
            ?: return emptyList()
        val songs = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        for (g in 0 until groups.length()) {
            val list = groups.optJSONArray(g) ?: continue
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val songId = item.optString("songId")
                val copyrightId = item.optString("copyrightId")
                val name = cleanText(item.optString("name"))
                if (songId.isBlank() || name.isBlank() || !seen.add(copyrightId)) continue
                val singers = item.optJSONArray("singerList")
                val singer = buildString {
                    if (singers != null) for (j in 0 until singers.length()) {
                        val n = singers.optJSONObject(j)?.optString("name") ?: continue
                        if (isNotEmpty()) append(" / ")
                        append(n)
                    }
                }
                var img = item.optString("img3").ifBlank { item.optString("img2") }
                    .ifBlank { item.optString("img1") }
                if (img.isNotBlank() && !img.startsWith("http")) img = "https://d.musicapp.migu.cn$img"
                songs.add(
                    Song(
                        source = "mg",
                        songmid = songId,
                        name = name,
                        singer = cleanText(singer),
                        albumName = cleanText(item.optString("album")),
                        albumId = item.optString("albumId"),
                        intervalSec = item.optInt("duration"),
                        img = img,
                        copyrightId = copyrightId,
                        lrcUrl = item.optString("lrcUrl"),
                    )
                )
            }
        }
        return songs
    }

    private fun chartMigu(columnId: String): List<Song> {
        val url = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/querycontentbyId.do" +
            "?columnId=$columnId&needAll=0"
        val root = JSONObject(Http.get(url, mapOf("channel" to "0146921")).text)
        val list = root.optJSONObject("columnInfo")?.optJSONArray("contents") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until minOf(list.length(), 50)) {
            val item = list.optJSONObject(i)?.optJSONObject("objectInfo") ?: continue
            val songId = item.optString("songId")
            val name = cleanText(item.optString("songName"))
            if (songId.isBlank() || name.isBlank()) continue
            val imgs = item.optJSONArray("albumImgs")
            val img = if (imgs != null && imgs.length() > 0)
                imgs.optJSONObject(minOf(1, imgs.length() - 1))?.optString("img") ?: "" else ""
            songs.add(
                Song(
                    source = "mg",
                    songmid = songId,
                    name = name,
                    singer = cleanText(item.optString("singer")),
                    albumName = cleanText(item.optString("album")),
                    albumId = item.optString("albumId"),
                    img = img,
                    copyrightId = item.optString("copyrightId"),
                    isVip = item.optString("vipFlag") == "1",
                )
            )
        }
        return songs
    }

    private fun md5(s: String): String =
        java.security.MessageDigest.getInstance("MD5")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** 歌词：只取歌曲所在平台自家歌词（同平台逻辑），不跨平台猜配，宁可暂无歌词。 */
    fun lyric(song: Song): String = lyricOwn(song)

    private fun kugouLyricByKeyword(song: Song): String {
        val baseName = song.name.substringBefore('(').substringBefore('（').trim()
        val keyword = "$baseName ${song.singer.substringBefore('/').trim()}"
        val durMs = song.intervalSec * 1000
        val url = "http://krcs.kugou.com/search?ver=1&man=yes&client=mobi" +
            "&keyword=${Http.enc(keyword)}&duration=$durMs"
        val cands = JSONObject(Http.get(url).text).optJSONArray("candidates") ?: return ""
        var best: JSONObject? = null
        var bestDiff = Int.MAX_VALUE
        for (i in 0 until cands.length()) {
            val c = cands.optJSONObject(i) ?: continue
            if (lyricTitleKey(c.optString("song")) != lyricTitleKey(song.name)) continue
            if (lyricSingerScore(song.singer, c.optString("singer")) <= 0) continue
            val diff = if (durMs > 0) kotlin.math.abs(c.optInt("duration") - durMs) else 0
            if (durMs > 0 && diff > 5000) continue
            if (diff < bestDiff) { bestDiff = diff; best = c }
        }
        val cand = best ?: return ""
        val dlUrl = "http://lyrics.kugou.com/download?ver=1&client=pc" +
            "&id=${cand.optString("id")}&accesskey=${cand.optString("accesskey")}" +
            "&fmt=lrc&charset=utf8"
        val content = JSONObject(Http.get(dlUrl).text).optString("content")
        if (content.isBlank()) return ""
        val text = String(java.util.Base64.getDecoder().decode(content), Charsets.UTF_8)
        val candDur = cand.optInt("duration")
        return if (durMs > 0 && candDur > 0) scaleLrc(text, durMs.toDouble() / candDur) else text
    }

    /** 按比例缩放 LRC 时间戳，修版本时长不同导致的越往后差越多。 */
    private fun scaleLrc(lrc: String, ratio: Double): String {
        if (ratio < 0.8 || ratio > 1.25 || kotlin.math.abs(ratio - 1.0) < 0.003) return lrc
        val re = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")
        return re.replace(lrc) { m ->
            val frac = (m.groupValues[3] + "000").take(3).toIntOrNull() ?: 0
            val ms = ((m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()) * 1000 + frac) * ratio
            val total = ms.toInt()
            String.format("[%02d:%02d.%03d]", total / 60000, (total / 1000) % 60, total % 1000)
        }
    }

    private fun lyricTitleKey(name: String): String =
        name.lowercase()
            .substringBefore('(').substringBefore('（')
            .substringBefore('[').substringBefore('【')
            .replace(Regex("[\\s\\p{Punct}·・_-]"), "")

    private fun lyricSingerScore(want: String, got: String): Int {
        fun tokens(s: String) = s.lowercase()
            .split(Regex("[/、,&+×x]|feat\\.?|ft\\.?", RegexOption.IGNORE_CASE))
            .map { it.replace(Regex("[\\s\\p{Punct}·・_-]"), "") }
            .filter { it.length >= 2 }
            .toSet()
        val w = tokens(want)
        val g = tokens(got)
        if (w.isEmpty() || g.isEmpty()) return 0
        return w.intersect(g).size
    }

    private fun lyricOwn(song: Song): String {
        return try {
            when (song.source) {
                "tx" -> {
                    val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg" +
                        "?songmid=${Http.enc(song.songmid)}&format=json&nobase64=1&g_tk=5381"
                    val root = JSONObject(Http.get(url, mapOf("Referer" to "https://y.qq.com/")).text)
                    root.optString("lyric")
                }
                "wy" -> {
                    val url = "https://music.163.com/api/song/lyric?id=${song.songmid}&lv=1&kv=1&tv=-1"
                    val root = JSONObject(Http.get(url, mapOf("Referer" to "https://music.163.com/")).text)
                    root.optJSONObject("lrc")?.optString("lyric") ?: ""
                }
                "kg" -> {
                    val searchUrl = "http://krcs.kugou.com/search?ver=1&man=yes&client=mobi" +
                        "&hash=${Http.enc(song.hash.ifBlank { song.songmid })}"
                    val cand = JSONObject(Http.get(searchUrl).text)
                        .optJSONArray("candidates")?.optJSONObject(0)
                    if (cand == null) "" else {
                        val dlUrl = "http://lyrics.kugou.com/download?ver=1&client=pc" +
                            "&id=${cand.optString("id")}&accesskey=${cand.optString("accesskey")}" +
                            "&fmt=lrc&charset=utf8"
                        val content = JSONObject(Http.get(dlUrl).text).optString("content")
                        if (content.isBlank()) ""
                        else String(java.util.Base64.getDecoder().decode(content), Charsets.UTF_8)
                    }
                }
                "kw" -> {
                    // 酷我歌词接口 openapi getlyric，按 rid 精确取；
                    // 新歌 songinfoandlrc 返回data:null，openapi能取到（2026-12-25实测）
                    val url = "https://www.kuwo.cn/openapi/v1/www/lyric/getlyric?musicId=${Http.enc(song.songmid)}"
                    val list = JSONObject(Http.get(url, mapOf("Referer" to "https://www.kuwo.cn/")).text)
                        .optJSONObject("data")?.optJSONArray("lrclist")
                    if (list == null) "" else buildString {
                        for (i in 0 until list.length()) {
                            val o = list.optJSONObject(i) ?: continue
                            val sec = o.optString("time").toDoubleOrNull() ?: continue
                            val line = o.optString("lineLyric").trim()
                            if (line.isBlank()) continue
                            val m = (sec / 60).toInt()
                            val s = sec - m * 60
                            append(String.format("[%02d:%05.2f]%s\n", m, s, line))
                        }
                    }
                }
                "mg" -> if (song.lrcUrl.isNotBlank()) Http.get(song.lrcUrl).text else ""
                else -> ""
            }
        } catch (e: Exception) {
            ""
        }
    }
}
