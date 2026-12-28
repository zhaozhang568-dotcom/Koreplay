package com.github.tvbox.osc.mobile.ext.audio.data

import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray

/** 一条可播放的音轨 */
data class AudioTrack(val url: String, val title: String = "", val headers: Map<String, String> = emptyMap())

/**
 * 听书的唯一数据出口。
 * 列表/详情照 drpy 五接口走；`play` 返回的 JSON 里取音频直链（`{"url":"http://…mp3"}`），
 * 兼容 `url` 是数组、或外面再套一层 `data` 的写法。
 */
object AudioRepository {

    private const val MAX_DETAIL_CACHE = 16

    private val detailCache = object : LinkedHashMap<String, com.github.tvbox.osc.mobile.reading.data.ReadingDetail>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.github.tvbox.osc.mobile.reading.data.ReadingDetail>?): Boolean =
            size > MAX_DETAIL_CACHE
    }

    fun cachedDetail(source: ReadingSource, id: String): com.github.tvbox.osc.mobile.reading.data.ReadingDetail? =
        synchronized(detailCache) { detailCache[source.key + "|" + id] }

    suspend fun home(source: ReadingSource) =
        withContext(Dispatchers.IO) { DrpyReadingSite.home(source) }

    suspend fun category(
        source: ReadingSource,
        classId: String,
        page: Int,
        ext: String = "",
    ) = withContext(Dispatchers.IO) { DrpyReadingSite.category(source, classId, page, ext) }

    suspend fun search(
        source: ReadingSource,
        keyword: String,
        page: Int,
    ) = withContext(Dispatchers.IO) { DrpyReadingSite.search(source, keyword, page) }

    suspend fun detail(
        source: ReadingSource,
        id: String,
        forceRefresh: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val key = source.key + "|" + id
        if (!forceRefresh) {
            synchronized(detailCache) { detailCache[key] }?.let { return@withContext it }
        }
        val loaded = DrpyReadingSite.detail(source, id)
        if (loaded.chapters.isNotEmpty() || loaded.item.name.isNotBlank()) {
            synchronized(detailCache) { detailCache[key] = loaded }
        }
        loaded
    }

    /** 取一章的音频地址 */
    suspend fun track(
        source: ReadingSource,
        chapterId: String,
    ): AudioTrack = withContext(Dispatchers.IO) {
        parse(DrpyReadingSite.playRaw(source, chapterId))
    }

    private fun parse(raw: String): AudioTrack {
        val body = raw.trim()
        if (body.isEmpty()) throw IllegalStateException("接口没有返回播放地址")
        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) return fromJson(json)
        }
        if (body.startsWith("http://") || body.startsWith("https://")) return AudioTrack(body)
        throw IllegalStateException("接口返回的不是音频地址：${body.take(120)}")
    }

    private fun fromJson(json: JSONObject): AudioTrack {
        val header = HashMap<String, String>()
        json.optJSONObject("header")?.let { node ->
            node.keys().forEach { name ->
                val value = node.optString(name)
                if (name.isNotBlank() && value.isNotBlank()) header[name] = value
            }
        }
        val title = json.optString("title").trim()
        fun address(value: Any?): String? = when (value) {
            is String -> value.trim().takeIf { it.startsWith("https://") || it.startsWith("http://") }
            is JSONObject -> address(value.opt("url")) ?: address(value.opt("data"))
            is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { address(value.opt(it)) }
            else -> null
        }
        val url = address(json)
        if (url != null) return AudioTrack(url, title, header)

        val message = json.optString("msg").ifBlank { json.optString("error") }.trim()
        throw IllegalStateException(message.ifBlank { "接口没给出音频地址" })
    }
}

