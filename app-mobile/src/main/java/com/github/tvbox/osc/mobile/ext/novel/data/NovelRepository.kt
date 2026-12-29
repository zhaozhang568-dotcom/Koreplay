package com.github.tvbox.osc.mobile.ext.novel.data

import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.ReadingHome
import com.github.tvbox.osc.mobile.reading.data.ReadingHttp
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import java.net.URLDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

/** 一章的正文 */
data class NovelContent(val title: String, val text: String)

/**
 * 小说的唯一数据出口。
 *
 * 列表/详情/章节统一走 [DrpyReadingSite]（支持 T4 / py / js / jar / Node / T0 / T1 / VPM）；
 * 正文（`play`）兼容常见返回格式：
 * - `{"parse":0,"url":"novel://{\"title\":..,\"content\":..}"}` —— TVBox 小说约定
 * - `{"url":"http://…","header":{...}}` —— 正文页 / 代理接口（自动带请求头，兼容 JSON/纯文本/HTML）
 * - `{"title":..,"content":..}` / `{"data":{...}}` / `{"novel":{...}}` / `{"list":[...]}`
 * - 直接返回 `novel://...` / 纯文本 / HTML 片段
 */
object NovelRepository {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/142.0.0.0 Safari/537.36"

    suspend fun home(source: ReadingSource): ReadingHome = withContext(Dispatchers.IO) {
        DrpyReadingSite.home(source)
    }

    suspend fun category(source: ReadingSource, classId: String, page: Int, ext: String = ""): ReadingPageResult =
        withContext(Dispatchers.IO) { DrpyReadingSite.category(source, classId, page, ext) }

    suspend fun search(source: ReadingSource, keyword: String, page: Int): ReadingPageResult =
        withContext(Dispatchers.IO) { DrpyReadingSite.search(source, keyword, page) }

    private const val MAX_DETAIL_CACHE = 16

    private val detailCache = object : LinkedHashMap<String, ReadingDetail>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReadingDetail>?): Boolean =
            size > MAX_DETAIL_CACHE
    }

    fun cachedDetail(source: ReadingSource, id: String): ReadingDetail? =
        synchronized(detailCache) { detailCache[source.key + "|" + id] }

    suspend fun detail(source: ReadingSource, id: String, forceRefresh: Boolean = false): ReadingDetail =
        withContext(Dispatchers.IO) {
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

    fun cachedChapter(source: ReadingSource, chapterId: String): NovelContent? =
        synchronized(cache) { cache[(source.episodeBook?.sessionApi ?: source.key) + "|" + chapterId] }

    suspend fun chapter(source: ReadingSource, chapterId: String): NovelContent = withContext(Dispatchers.IO) {
        val key = (source.episodeBook?.sessionApi ?: source.key) + "|" + chapterId
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val episodeBook = source.episodeBook
        val raw = episodeBook?.load(chapterId) ?: DrpyReadingSite.playRaw(source, chapterId)
        val baseHeaders = mergeHeaders(source.header, episodeBook?.headers(chapterId).orEmpty())
        val loaded = resolve(raw, baseHeaders)
        if (loaded.text.isNotBlank()) {
            synchronized(cache) {
                if (cache.size >= 16) cache.clear()
                cache[key] = loaded
            }
        }
        loaded
    }

    /** 最近读过的章节正文（预加载下一章后翻过去就不用等接口了） */
    private val cache = HashMap<String, NovelContent>()

    // ---------------- 正文解析 ----------------

    internal fun resolve(
        raw: String,
        baseHeaders: Map<String, String> = emptyMap(),
        allowFetch: Boolean = true,
        fetchUrl: (String, Map<String, String>) -> String = { url, headers ->
            runCatching { ReadingHttp.get(url, headers, 20000) }.getOrNull().orEmpty()
        },
    ): NovelContent {
        val body = ReadingFilters.decodePayload(raw).trim()
        if (body.isEmpty()) return NovelContent("", "")

        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) {
                val headers = mergeHeaders(baseHeaders, extractHeaders(json))
                val title = json.optString("title").trim()

                json.optJSONObject("novel")?.let { novel ->
                    val innerContent = novel.optString("content")
                        .ifBlank { novel.optString("text") }
                        .ifBlank { novel.optString("body") }
                    if (innerContent.isNotBlank()) {
                        return NovelContent(novel.optString("title").trim().ifBlank { title }, clean(innerContent))
                    }
                }

                json.optJSONObject("data")?.let { data ->
                    val dataContent = data.optString("content")
                        .ifBlank { data.optString("text") }
                        .ifBlank { data.optString("body") }
                    if (dataContent.isNotBlank()) {
                        return NovelContent(data.optString("title").trim().ifBlank { title }, clean(dataContent))
                    }
                    val dataUrl = data.optString("url").trim()
                    if (dataUrl.isNotEmpty()) {
                        val inner = resolveValue(dataUrl, headers, allowFetch, fetchUrl)
                        if (inner.text.isNotBlank()) {
                            return NovelContent(inner.title.ifBlank { data.optString("title").trim().ifBlank { title } }, inner.text)
                        }
                    }
                }

                val url = json.optString("url").ifBlank {
                    if (json.opt("data") is String) json.optString("data") else ""
                }.trim()
                if (url.isNotEmpty()) {
                    val inner = resolveValue(url, headers, allowFetch, fetchUrl)
                    if (inner.text.isNotBlank()) {
                        return NovelContent(inner.title.ifBlank { title }, inner.text)
                    }
                }

                val content = json.optString("content")
                    .ifBlank { json.optString("text") }
                    .ifBlank { json.optString("body") }
                if (content.isNotBlank()) return NovelContent(title, clean(content))

                // 有些接口把正文放在 list[0] 里
                val listNode = json.optJSONArray("list")?.optJSONObject(0)
                val listContent = listNode?.optString("content")
                    .orEmpty()
                    .ifBlank { listNode?.optString("text").orEmpty() }
                if (listContent.isNotBlank()) {
                    return NovelContent(listNode?.optString("title").orEmpty().ifBlank { title }, clean(listContent))
                }
                return NovelContent(title, "")
            }
        }
        return resolveValue(body, baseHeaders, allowFetch, fetchUrl)
    }

    private fun resolveValue(
        value: String,
        headers: Map<String, String>,
        allowFetch: Boolean,
        fetchUrl: (String, Map<String, String>) -> String,
    ): NovelContent {
        val text = value.trim()
        if (text.isEmpty()) return NovelContent("", "")

        if (text.startsWith("novel://")) {
            val inner = text.removePrefix("novel://")
            val json = runCatching { JSONObject(inner) }.getOrNull()
            if (json != null) {
                val content = json.optString("content")
                    .ifBlank { json.optString("text") }
                    .ifBlank { json.optString("body") }
                return NovelContent(json.optString("title").trim(), clean(content))
            }
            return NovelContent("", clean(inner))
        }

        if (allowFetch && (text.startsWith("http://", true) || text.startsWith("https://", true))) {
            val (cleanUrl, inlineHeaders) = splitInlineHeaders(text)
            val reqHeaders = mergeHeaders(mapOf("User-Agent" to DESKTOP_UA), headers, inlineHeaders)
            val fetched = fetchUrl(cleanUrl, reqHeaders).trim()
            if (fetched.isBlank()) return NovelContent("", "")
            if (fetched.startsWith("novel://") || fetched.startsWith("{")) {
                val nested = resolve(fetched, reqHeaders, allowFetch = false, fetchUrl = fetchUrl)
                if (nested.text.isNotBlank()) return nested
            }
            return if (looksLikeHtml(fetched)) {
                NovelContent("", htmlToText(fetched))
            } else {
                NovelContent("", clean(fetched))
            }
        }

        return NovelContent("", clean(text))
    }

    private fun looksLikeHtml(raw: String): Boolean {
        val sample = raw.take(2048).lowercase()
        return sample.contains("<html") ||
            sample.contains("<body") ||
            sample.contains("<div") ||
            sample.contains("<article") ||
            sample.contains("<p>") ||
            sample.contains("<p ") ||
            sample.contains("<script")
    }

    private fun splitInlineHeaders(raw: String): Pair<String, Map<String, String>> {
        if (!raw.contains('@')) return raw to emptyMap()
        val cleanUrl = raw.substringBefore('@')
        val out = LinkedHashMap<String, String>()
        raw.substringAfter("@Headers=", "")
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
            raw.substringAfter("@$name=", "").takeIf { it.isNotEmpty() }?.substringBefore('@')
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

    /** 正文页抽文本：先找常见的正文容器，找不到退回 body */
    private fun htmlToText(html: String): String {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return clean(html)
        doc.select("script,style,noscript,iframe,nav,header,footer,form").remove()
        val container = doc.select(
            "#content, #chaptercontent, #chapterContent, #nr1, #nr, #booktxt, " +
                ".content, .showtxt, .read-content, .article-content, article",
        ).firstOrNull()
        val raw = (container ?: doc.body())?.wholeText().orEmpty()
        return normalize(raw.ifBlank { doc.body()?.text().orEmpty() })
    }

    /** 纯文本 / 带 <br> 的片段 */
    private fun clean(raw: String): String {
        if (raw.isBlank()) return ""
        val withBreaks = raw
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n")
        return normalize(withBreaks.replace(Regex("<[^>]+>"), ""))
    }

    private fun normalize(raw: String): String {
        val decoded = raw
            .replace("&nbsp;", " ")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.let { code -> String(Character.toChars(code)) } ?: m.value
            }
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u3000', ' ')

        val lines = decoded.split('\n').map { it.trim() }
        val out = StringBuilder()
        var blank = 0
        for (line in lines) {
            if (line.isEmpty()) {
                blank++
                if (blank <= 1 && out.isNotEmpty()) out.append('\n')
                continue
            }
            blank = 0
            if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
            out.append(line).append('\n')
        }
        return out.toString().trim()
    }
}
