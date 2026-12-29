package com.github.tvbox.osc.mobile.ext.audio.data

import com.github.tvbox.osc.mobile.data.push.MobilePlayResolver
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import java.net.URLDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 一条可播放的音轨 */
data class AudioTrack(val url: String, val title: String = "", val headers: Map<String, String> = emptyMap())

/**
 * 听书的唯一数据出口。
 * 列表/详情/播放统一走 [DrpyReadingSite]（支持 T4 / py / js / jar / Node / T0 / T1 / VPM）；
 * 音频解析兼容直链、数组多清晰度、JSON 字符串请求头、URL 内联 `@Referer=`/`@Headers=` 以及 `parse=1`/`jx=1` 嗅探解析。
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

    // 旧版 UI 未导出 chapterFlag，听书独立升级时需自行解析「线路|||地址」。
    internal fun chapterFlag(chapterId: String): String = chapterId.substringBefore("|||", "")

    /** 取一章的音频地址 */
    suspend fun track(
        source: ReadingSource,
        chapterId: String,
    ): AudioTrack = withContext(Dispatchers.IO) {
        val flag = chapterFlag(chapterId)
        val raw = DrpyReadingSite.playRaw(source, chapterId)
        parseTrack(raw, source.key, flag, source.header) { json, sourceKey, playFlag, url, headers ->
            val resolved = MobilePlayResolver.resolve(json, sourceKey, playFlag, url, headers)
            resolved.url to resolved.headers
        }
    }

    internal suspend fun parseTrack(
        raw: String,
        sourceKey: String = "",
        flag: String = "",
        sourceHeaders: Map<String, String> = emptyMap(),
        resolveParsed: suspend (JSONObject, String, String, String, Map<String, String>) -> Pair<String, Map<String, String>> =
            { _, _, _, url, headers -> url to headers },
    ): AudioTrack {
        val body = ReadingFilters.decodePayload(raw).trim()
        if (body.isEmpty()) throw IllegalStateException("接口没有返回播放地址")
        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) return fromJson(json, sourceKey, flag, sourceHeaders, resolveParsed)
        }
        if (body.startsWith("http://", true) || body.startsWith("https://", true) || body.startsWith("//")) {
            val normalized = if (body.startsWith("//")) "https:$body" else body
            val (cleanUrl, inline) = splitInlineHeaders(normalized)
            return AudioTrack(cleanUrl, headers = mergeHeaders(sourceHeaders, inline))
        }
        throw IllegalStateException("接口返回的不是音频地址：${body.take(120)}")
    }

    private suspend fun fromJson(
        json: JSONObject,
        sourceKey: String,
        flag: String,
        sourceHeaders: Map<String, String>,
        resolveParsed: suspend (JSONObject, String, String, String, Map<String, String>) -> Pair<String, Map<String, String>>,
    ): AudioTrack {
        val headers = mergeHeaders(sourceHeaders, extractHeaders(json))
        val title = json.optString("title").trim()
        fun address(value: Any?): String? = when (value) {
            is String -> value.trim().takeIf {
                it.startsWith("https://", true) || it.startsWith("http://", true) ||
                    it.startsWith("//") || it.startsWith("video://", true)
            }?.let { if (it.startsWith("//")) "https:$it" else it }
            is JSONObject -> address(value.opt("url")) ?: address(value.opt("data"))
            is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { address(value.opt(it)) }
            else -> null
        }
        val rawUrl = address(json)
        if (rawUrl == null) {
            val message = json.optString("msg").ifBlank { json.optString("error") }.trim()
            throw IllegalStateException(message.ifBlank { "接口没给出音频地址" })
        }
        val (cleanUrl, inline) = splitInlineHeaders(rawUrl)
        val mergedHeaders = mergeHeaders(headers, inline)
        val playUrl = json.optString("playUrl").trim()
        val needsResolve = json.optInt("parse", 0) == 1 ||
            json.optInt("jx", 0) == 1 ||
            playUrl.isNotEmpty() ||
            cleanUrl.startsWith("video://", true)
        if (needsResolve) {
            val (resolvedUrl, resolvedHeaders) = resolveParsed(
                json,
                sourceKey,
                json.optString("flag").ifBlank { flag },
                cleanUrl,
                mergedHeaders,
            )
            val (finalUrl, finalInline) = splitInlineHeaders(resolvedUrl)
            val finalHeaders = mergeHeaders(mergedHeaders, resolvedHeaders, finalInline)
                .filterKeys { !it.equals("TVBox-Format", ignoreCase = true) }
            if (finalUrl.isBlank()) throw IllegalStateException("解析音频地址失败")
            return AudioTrack(finalUrl, title, finalHeaders)
        }
        return AudioTrack(cleanUrl, title, mergedHeaders)
    }

    private fun splitInlineHeaders(raw: String): Pair<String, Map<String, String>> {
        val trimmed = raw.trim()
        if (!trimmed.contains('@')) return trimmed to emptyMap()
        val cleanUrl = trimmed.substringBefore('@')
        val out = LinkedHashMap<String, String>()
        trimmed.substringAfter("@Headers=", "")
            .takeIf { it.isNotEmpty() }
            ?.substringBefore('@')
            ?.let { encoded ->
                val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded)
                runCatching { JSONObject(decoded) }.getOrNull()?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optString(k, "").trim()
                        if (k.isNotBlank() && v.isNotBlank()) out[k] = v
                    }
                }
            }
        fun attr(name: String): String? =
            trimmed.substringAfter("@$name=", "").takeIf { it.isNotEmpty() }?.substringBefore('@')
        attr("Cookie")?.let { out["Cookie"] = it }
        attr("User-Agent")?.let { out["User-Agent"] = it }
        attr("Referer")?.let { out["Referer"] = it }
        return cleanUrl to out
    }

    private fun extractHeaders(json: JSONObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun put(name: String, value: String) {
            if (name.isBlank() || value.isBlank()) return
            out.keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let(out::remove)
            out[name] = value.trim()
        }
        fun append(raw: Any?) {
            when (raw) {
                is JSONObject -> {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, raw.optString(k, ""))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until raw.length()) raw.optJSONObject(i)?.let(::append)
                }
                is String -> {
                    val text = raw.trim()
                    if (text.startsWith("{")) runCatching { JSONObject(text) }.getOrNull()?.let(::append)
                }
            }
        }
        append(json.opt("header"))
        append(json.opt("headers"))
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            when {
                k.equals("ua", true) || k.equals("user-agent", true) || k.equals("userAgent", true) ->
                    put("User-Agent", json.optString(k, ""))
                k.equals("referer", true) -> put("Referer", json.optString(k, ""))
                k.equals("cookie", true) -> put("Cookie", json.optString(k, ""))
            }
        }
        return out
    }

    private fun mergeHeaders(vararg maps: Map<String, String>): LinkedHashMap<String, String> =
        LinkedHashMap<String, String>().apply {
            maps.forEach { map ->
                map.forEach { (name, value) ->
                    if (name.isBlank() || value.isBlank()) return@forEach
                    keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let(::remove)
                    put(name, value)
                }
            }
        }
}
