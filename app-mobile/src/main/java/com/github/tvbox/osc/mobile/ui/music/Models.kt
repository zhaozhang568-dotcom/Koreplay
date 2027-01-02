package com.github.tvbox.osc.mobile.ui.music

import org.json.JSONArray
import org.json.JSONObject

/** 一首搜索结果。source 为 LX 平台代号：kw 酷我 / tx QQ / wy 网易云 / kg 酷狗 / qs 汽水 / mg 咪咕。 */
internal data class Song(
    val source: String,
    val songmid: String,
    val name: String,
    val singer: String,
    val albumName: String = "",
    val albumId: String = "",
    val intervalSec: Int = 0,
    val img: String = "",
    val hash: String = "",
    val copyrightId: String = "",
    val lrcUrl: String = "",
    /** 平台字段明确标示 VIP 才为 true，无字段不乱标。 */
    val isVip: Boolean = false,
) {
    val intervalText: String
        get() = if (intervalSec > 0) "%d:%02d".format(intervalSec / 60, intervalSec % 60) else ""

    /** LX 音源 musicUrl 请求的 musicInfo。 */
    fun toMusicInfo(): JSONObject {
        val types = JSONArray()
        val typeMap = JSONObject()
        for (q in listOf("128k", "320k", "flac", "flac24bit")) {
            types.put(JSONObject().put("type", q).put("size", JSONObject.NULL))
            typeMap.put(q, JSONObject().put("size", JSONObject.NULL))
        }
        return JSONObject()
            .put("name", name)
            .put("singer", singer)
            .put("source", source)
            .put("songmid", songmid)
            .put("albumName", albumName)
            .put("albumId", albumId)
            .put("interval", intervalText)
            .put("img", img)
            .put("types", types)
            .put("_types", typeMap)
            .put("id", songmid)
            // 空 hash 不能传：音源用 hash ?? songmid 取 ID，空字符串会挡住 songmid 报无法获取歌曲ID
            .apply {
                if (hash.isNotBlank()) put("hash", hash)
                if (copyrightId.isNotBlank()) put("copyrightId", copyrightId)
            }
    }
}

internal data class Playlist(val id: String, val name: String, val img: String = "", val playCount: Long = 0)

/** 用户导入的一个 LX 音源脚本。 */
internal data class LxSourceFile(
    val id: String,
    val name: String,
    val version: String = "",
    val author: String = "",
    val origin: String = "",
    /** inited 后音源声明支持的平台代号，空表示未知 */
    val platforms: List<String> = emptyList(),
)

internal fun parseScriptHeader(script: String): Map<String, String> {
    val head = script.take(4000)
    val out = mutableMapOf<String, String>()
    for (key in listOf("name", "description", "version", "author", "homepage")) {
        val m = Regex("""@""" + key + """\s+([^\r\n*]+)""").find(head)
        if (m != null) out[key] = m.groupValues[1].trim()
    }
    return out
}

internal fun cleanText(s: String): String = s
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace(Regex("<[^>]+>"), "")
    .trim()
