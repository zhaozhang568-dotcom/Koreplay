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
    val platforms = listOf("kw" to "酷我", "tx" to "QQ音乐", "wy" to "网易云")

    fun search(platform: String, keyword: String): List<Song> = when (platform) {
        "kw" -> searchKuwo(keyword)
        "tx" -> searchQq(keyword)
        "wy" -> searchNetease(keyword)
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
            out.add(Playlist(id.toString(), name,
                item.optString("picUrl").ifBlank { item.optString("coverImgUrl") },
                item.optLong("playCount")))
        }
        return out
    }

    fun playlistTracks(id: String): List<Song> = chartNetease(id)

    private fun chartKuwo(bangId: Int): List<Song> {
        val url = "http://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=0&rn=50" +
            "&type=bang&data=content&id=$bangId&show_copyright_off=1&pcmp4=1&isbang=1"
        val root = JSONObject(Http.get(url).text)
        val list = root.optJSONArray("musiclist") ?: return emptyList()
        val songs = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val name = cleanText(item.optString("name"))
            if (id.isBlank() || name.isBlank()) continue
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
                )
            )
        }
        return songs
    }

    private fun chartNetease(playlistId: String): List<Song> {
        val url = "https://music.163.com/api/playlist/detail?id=$playlistId"
        val root = JSONObject(Http.get(url, mapOf("Referer" to "https://music.163.com/")).text)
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
                )
            )
        }
        return songs
    }

    /** 歌词：QQ / 网易云公开接口，酷我暂无稳定公开接口返回空。 */
    fun lyric(song: Song): String {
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
                else -> ""
            }
        } catch (e: Exception) {
            ""
        }
    }
}
