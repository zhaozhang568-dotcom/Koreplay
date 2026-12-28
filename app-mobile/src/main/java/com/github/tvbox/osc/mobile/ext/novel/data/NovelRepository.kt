package com.github.tvbox.osc.mobile.ext.novel.data

import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingHome
import com.github.tvbox.osc.mobile.reading.data.ReadingHttp
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jsoup.Jsoup

/** 一章的正文 */
data class NovelContent(val title: String, val text: String)

/**
 * 小说的唯一数据出口。
 *
 * 列表/详情照 drpy 五接口走；正文（`play`）兼容三种真实返回：
 * - `{"parse":0,"url":"novel://{\"title\":..,\"content\":..}"}` —— TVBox 的小说约定（七猫等）
 * - `{"url":"http://…"}` 指向正文页 —— 抓页面再抽正文
 * - 直接返回纯文本 / HTML 片段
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
        val loaded = resolve(source.episodeBook?.load(chapterId) ?: DrpyReadingSite.playRaw(source, chapterId))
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

    private fun resolve(raw: String): NovelContent {
        val body = raw.trim()
        if (body.isEmpty()) return NovelContent("", "")

        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) {
                val url = json.optString("url").ifBlank { json.optString("data") }.trim()
                val title = json.optString("title").trim()
                if (url.isNotEmpty()) {
                    val inner = resolveValue(url)
                    if (inner.text.isNotBlank()) {
                        return NovelContent(inner.title.ifBlank { title }, inner.text)
                    }
                }
                val content = json.optString("content")
                if (content.isNotBlank()) return NovelContent(title, clean(content))
                // 有些接口把正文放在 list[0] 里
                val listNode = json.optJSONArray("list")?.optJSONObject(0)
                val listContent = listNode?.optString("content").orEmpty()
                if (listContent.isNotBlank()) {
                    return NovelContent(listNode?.optString("title").orEmpty(), clean(listContent))
                }
                return NovelContent(title, "")
            }
        }
        return resolveValue(body)
    }

    private fun resolveValue(value: String): NovelContent {
        val text = value.trim()
        if (text.isEmpty()) return NovelContent("", "")

        if (text.startsWith("novel://")) {
            val inner = text.removePrefix("novel://")
            val json = runCatching { JSONObject(inner) }.getOrNull()
            if (json != null) {
                return NovelContent(json.optString("title").trim(), clean(json.optString("content")))
            }
            return NovelContent("", clean(inner))
        }

        if (text.startsWith("http://") || text.startsWith("https://")) {
            val html = runCatching {
                ReadingHttp.get(text, mapOf("User-Agent" to DESKTOP_UA), 20000)
            }.getOrNull().orEmpty()
            if (html.isBlank()) return NovelContent("", "")
            return NovelContent("", htmlToText(html))
        }

        return NovelContent("", clean(text))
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
