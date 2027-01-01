package com.github.tvbox.osc.mobile.ui.music

import org.json.JSONArray

/** 电台台：广播电台 / DJ 两类，直播流直接交给现有音乐播放器。 */
internal data class RadioStation(
    val id: String,
    val name: String,
    val streamUrl: String,
    val cover: String = "",
    val tags: String = "",
    val country: String = "",
    val language: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val kind: String = "broadcast",
) {
    fun toSong(): Song = Song(
        source = "radio",
        songmid = streamUrl,
        name = name,
        singer = listOf(
            if (kind == "dj") "DJ 电台" else "广播电台",
            country,
            language,
        ).filter { it.isNotBlank() }.distinct().joinToString(" · "),
        albumName = "直播中",
        img = cover,
    )
}

internal object Radio {
    // Radio Browser 社区电台索引：免费、无需钥匙，台站每日在线检测。
    private val servers = listOf(
        "https://de1.api.radio-browser.info",
        "https://api.radio-browser.info",
    )

    fun load(kind: String): List<RadioStation> {
        val queries = if (kind == "dj") {
            listOf("dj", "electronic", "dance", "house", "techno").map { tag ->
                "tag=${Http.enc(tag)}&order=clickcount&reverse=true&hidebroken=true&limit=40"
            }
        } else {
            listOf(
                "countrycode=CN&order=clickcount&reverse=true&hidebroken=true&limit=80",
                "language=chinese&order=clickcount&reverse=true&hidebroken=true&limit=40",
            )
        }
        val out = LinkedHashMap<String, RadioStation>()
        var lastError: Exception? = null
        for (query in queries) {
            var got = false
            for (server in servers) {
                try {
                    val r = Http.get(
                        "$server/json/stations/search?$query",
                        headers = mapOf("User-Agent" to "Yingshiche/1.8 (Android)"),
                        timeoutMs = 20000,
                    )
                    if (r.status !in 200..299) throw IllegalStateException("电台列表 HTTP ${r.status}")
                    parse(r.text, kind).forEach { out.putIfAbsent(it.id, it) }
                    got = true
                    break
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (!got && out.isEmpty()) continue
        }
        if (out.isEmpty()) throw lastError ?: IllegalStateException("电台列表没拉到")
        return out.values.toList()
    }

    private fun parse(text: String, kind: String): List<RadioStation> {
        val arr = JSONArray(text)
        val out = mutableListOf<RadioStation>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("lastcheckok", 1) != 1) continue
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
            val name = cleanText(o.optString("name"))
            if (!url.startsWith("http") || name.isBlank()) continue
            out.add(
                RadioStation(
                    id = o.optString("stationuuid").ifBlank { url },
                    name = name,
                    streamUrl = url,
                    cover = o.optString("favicon").trim(),
                    tags = cleanText(o.optString("tags")).replace(",", " · "),
                    country = cleanText(o.optString("country")),
                    language = cleanText(o.optString("language")),
                    codec = o.optString("codec").trim(),
                    bitrate = o.optInt("bitrate", 0),
                    kind = kind,
                )
            )
        }
        return out
    }
}
