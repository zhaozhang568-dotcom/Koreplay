package com.github.tvbox.osc.mobile.ext.comic.data.site

import com.github.tvbox.osc.mobile.ext.comic.data.ComicChapter
import com.github.tvbox.osc.mobile.ext.comic.data.ComicClass
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicHome
import com.github.tvbox.osc.mobile.ext.comic.data.ComicHttp
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.ext.comic.data.ComicPageResult
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import java.net.URI
import java.net.URLDecoder
import org.json.JSONArray
import org.json.JSONObject

/** 一话解析后的图片列表与对应请求头 */
internal data class ComicChapterPayload(
    val pages: List<String>,
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 漫画接口适配：复用 [DrpyReadingSite] 的全类型站源通道（T4 / py / js / jar / Node / T0 / T1 / VPM）。
 */
object TvBoxApiSite {

    const val EXT = "tvbox"

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/142.0.0.0 Safari/537.36"

    private val IMAGE_TAIL = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".bmp")

    fun handles(source: ComicSource): Boolean = source.ext.trim().equals(EXT, ignoreCase = true)

    // ---------------- 五个接口 ----------------

    fun home(source: ComicSource): ComicHome {
        val loaded = DrpyReadingSite.home(toReadingSource(source))
        return ComicHome(
            classes = loaded.classes.map { ComicClass(it.id, it.name) },
            items = loaded.items.map(::toComicItem),
            filters = loaded.filters,
        )
    }

    /** [ext] = Base64(JSON) 的筛选参数，空串表示不筛 */
    fun category(source: ComicSource, classId: String, page: Int, ext: String = ""): ComicPageResult {
        val loaded = DrpyReadingSite.category(toReadingSource(source), classId, page, ext)
        return ComicPageResult(
            items = loaded.items.map(::toComicItem),
            page = loaded.page,
            pageCount = loaded.pageCount,
        )
    }

    fun search(source: ComicSource, keyword: String, page: Int): ComicPageResult {
        val loaded = DrpyReadingSite.search(toReadingSource(source), keyword, page)
        return ComicPageResult(
            items = loaded.items.map(::toComicItem),
            page = loaded.page,
            pageCount = loaded.pageCount,
        )
    }

    fun detail(source: ComicSource, id: String): ComicDetail {
        val loaded = DrpyReadingSite.detail(toReadingSource(source), id)
        return ComicDetail(
            item = toComicItem(loaded.item),
            chapters = loaded.chapters.map { ComicChapter(it.id, it.name) },
        )
    }

    fun chapterPages(source: ComicSource, chapterId: String): List<String> =
        chapterPayload(source, chapterId).pages

    internal fun chapterPayload(source: ComicSource, chapterId: String): ComicChapterPayload {
        val raw = DrpyReadingSite.playRaw(toReadingSource(source), chapterId)
        return parseChapterPayload(raw, source.header) { pageUrl, reqHeaders ->
            runCatching { ComicHttp.get(pageUrl, reqHeaders) }.getOrNull().orEmpty()
        }
    }

    internal fun parseChapterPayload(
        raw: String,
        sourceHeaders: Map<String, String> = emptyMap(),
        fetchHtml: (String, Map<String, String>) -> String = { _, _ -> "" },
    ): ComicChapterPayload {
        val body = ReadingFilters.decodePayload(raw).trim()
        if (body.isEmpty()) return ComicChapterPayload(emptyList(), sourceHeaders)

        var responseHeaders = sourceHeaders
        var candidateUrl = body
        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) {
                responseHeaders = mergeHeaders(sourceHeaders, extractHeaders(json))
                val fromArrays = extractArrayField(json, "images", "pages", "pics", "url", "data")
                if (fromArrays.isNotEmpty()) {
                    return ComicChapterPayload(fromArrays, responseHeaders)
                }
                candidateUrl = json.optString("url")
                    .ifBlank { json.optString("data") }
                    .ifBlank { json.optString("image") }
                    .trim()
            }
        }

        val images = parsePlayUrl(candidateUrl)
        if (images.isNotEmpty()) {
            return ComicChapterPayload(images, responseHeaders)
        }

        val page = candidateUrl.trim()
        if (page.startsWith("http://", true) || page.startsWith("https://", true)) {
            val (cleanPage, pageHeaders) = splitPageUrlAndHeaders(page, responseHeaders, addAutoReferer = false)
            val reqHeaders = mergeHeaders(mapOf("User-Agent" to DESKTOP_UA), pageHeaders)
            val html = fetchHtml(cleanPage, reqHeaders)
            val extracted = imagesOfHtml(html, cleanPage)
            if (extracted.isNotEmpty()) return ComicChapterPayload(extracted, pageHeaders)
        }
        return ComicChapterPayload(emptyList(), responseHeaders)
    }

    /** play 返回的 url 可能是 pics:// 列表、JSON 数组、单图 */
    internal fun parsePlayUrl(value: String): List<String> {
        val raw = value.trim()
        if (raw.isBlank()) return emptyList()
        if (raw.startsWith("pics://")) {
            return raw.removePrefix("pics://").split("&&")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
        if (raw.startsWith("[")) {
            val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            return parseImageArray(array)
        }
        if (isImage(raw)) return listOf(raw)
        return emptyList()
    }

    /** 解析 TVBox 图片链接上的 `@Headers=` / `@Referer=` / `@User-Agent=` / `@Cookie=` 并合并章节请求头 */
    internal fun splitPageUrlAndHeaders(
        rawUrl: String,
        chapterHeaders: Map<String, String>,
        addAutoReferer: Boolean = true,
    ): Pair<String, Map<String, String>> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("file:", true) || trimmed.startsWith("data:", true)) {
            return trimmed to emptyMap()
        }
        val cleanUrl = trimmed.substringBefore('@')
        val inline = LinkedHashMap<String, String>()
        if (trimmed.contains('@')) {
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
                            if (k.isNotBlank() && v.isNotBlank()) inline[k] = v
                        }
                    }
                }
            fun attrValue(name: String): String? =
                trimmed.substringAfter("@$name=", "").takeIf { it.isNotEmpty() }?.substringBefore('@')
            attrValue("Cookie")?.let { inline["Cookie"] = it }
            attrValue("User-Agent")?.let { inline["User-Agent"] = it }
            attrValue("Referer")?.let { inline["Referer"] = it }
        }
        val merged = mergeHeaders(chapterHeaders, inline)
        if (addAutoReferer && merged.keys.none { it.equals("Referer", ignoreCase = true) }) {
            autoReferer(cleanUrl)?.let { merged["Referer"] = it }
        }
        return cleanUrl to merged
    }

    // ---------------- 内部实现 ----------------

    private fun toReadingSource(source: ComicSource): ReadingSource = ReadingSource(
        key = source.key,
        name = source.name,
        api = source.api,
        header = source.header,
        ext = source.ext,
        episodeBook = source.episodeBook,
    )

    private fun toComicItem(item: ReadingItem): ComicItem = ComicItem(
        id = item.id,
        name = item.name,
        cover = item.cover,
        remarks = item.remarks,
        author = item.author,
        intro = item.intro,
        sourceKey = item.sourceKey,
    )

    private fun extractArrayField(json: JSONObject, vararg names: String): List<String> {
        for (name in names) {
            val array = json.optJSONArray(name) ?: continue
            val parsed = parseImageArray(array)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun parseImageArray(array: JSONArray): List<String> {
        val out = ArrayList<String>()
        for (index in 0 until array.length()) {
            val o = array.opt(index)
            val url = when (o) {
                is String -> o
                is JSONObject -> o.optString("url").ifBlank { o.optString("src") }
                else -> ""
            }.trim()
            if (url.isNotEmpty()) out.add(url)
        }
        return out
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

    private fun autoReferer(url: String): String? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (host == "127.0.0.1" || host.equals("localhost", true) || host == "::1") return null
        return "${uri.scheme ?: "https"}://$host/"
    }

    private fun isImage(url: String): Boolean {
        val clean = url.substringBefore('@').substringBefore('?').substringBefore('#').lowercase()
        return IMAGE_TAIL.any { clean.endsWith(it) }
    }

    /** 图片页兜底：从 HTML 里挖 img 地址（兼容懒加载属性和相对路径） */
    private fun imagesOfHtml(html: String, baseUrl: String): List<String> {
        if (html.isBlank()) return emptyList()
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val out = ArrayList<String>()
        val regex = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
        for (match in regex.findAll(html)) {
            val tag = match.value
            val raw = attr(tag, "data-src") ?: attr(tag, "data-original") ?: attr(tag, "src") ?: continue
            val resolved = resolveUrl(raw.trim(), baseUri)
            if (!isImage(resolved)) continue
            if (out.none { it == resolved }) out.add(resolved)
        }
        return out
    }

    private fun resolveUrl(raw: String, baseUri: URI?): String {
        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) return raw
        if (raw.startsWith("//")) return "https:$raw"
        if (baseUri != null) {
            runCatching { return baseUri.resolve(raw).toString() }
        }
        return raw
    }

    private fun attr(tag: String, name: String): String? {
        val match = Regex("$name\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag) ?: return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
    }
}
