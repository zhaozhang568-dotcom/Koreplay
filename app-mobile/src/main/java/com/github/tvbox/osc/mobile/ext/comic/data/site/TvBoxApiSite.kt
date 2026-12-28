package com.github.tvbox.osc.mobile.ext.comic.data.site

import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.ext.comic.data.ComicChapter
import com.github.tvbox.osc.mobile.ext.comic.data.ComicClass
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicHome
import com.github.tvbox.osc.mobile.ext.comic.data.ComicHttp
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.ext.comic.data.ComicPageResult
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.site.LocalPyReadingSite
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * 漫画接口源：直接吃「接口配置」里漫画站点（drpy / TVBox 的 `/api/<站点名>`）的 JSON。
 *
 * - 分类  `<api>&filter=true`              → `{class:[{type_id,type_name}]}`
 * - 列表  `<api>&ac=list&t=<tid>&pg=<n>`   → `{list:[{vod_id,vod_name,vod_pic,vod_remarks}],pagecount}`
 * - 搜索  `<api>&wd=<关键词>&pg=<n>`        → 同上
 * - 详情  `<api>&ac=detail&ids=<id>`        → `{list:[{...vod_play_url:"名称$地址#..."}]}`
 * - 章节  `<api>&play=<章节地址>&flag=<播放源>` → `{url:"pics://图1&&图2..."}`，也兼容 JSON 数组 / 单图 / 图片页
 *
 * 源由 [ApiComicSites] 从接口配置里挑出来，用 [EXT] 标记，[handles] 判断走这条链路。
 */
object TvBoxApiSite {

    const val EXT = "tvbox"

    private const val CHAPTER_SEP = "|||"

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/142.0.0.0 Safari/537.36"

    private val IMAGE_TAIL = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".bmp")

    fun handles(source: ComicSource): Boolean = source.ext.trim().equals(EXT, ignoreCase = true)

    // ---------------- 五个接口 ----------------

    fun home(source: ComicSource): ComicHome {
        val root = runCatching { request(source, "filter=true") }.getOrNull()
        val classes = runCatching { root?.let(::classesOf) ?: emptyList() }.getOrDefault(emptyList())
        val filters = runCatching { root?.let(ReadingFilters::parse) ?: emptyMap() }.getOrDefault(emptyMap())
        val firstClass = classes.firstOrNull()?.id.orEmpty()
        val items = runCatching { listOf(source, firstClass, 1).items }.getOrDefault(emptyList())
        val initial = items.ifEmpty { parseItems(source, root) }
        if (initial.isNotEmpty() || classes.isNotEmpty()) {
            return ComicHome(classes = classes, items = initial, filters = filters)
        }
        // 有些接口不支持 filter=true，退回成"首页列表"
        val fallback = runCatching { request(source, "ac=list&t=&pg=1") }.getOrNull()
        return ComicHome(classes = emptyList(), items = parseItems(source, fallback), filters = filters)
    }

    /** [ext] = Base64(JSON) 的筛选参数，空串表示不筛 */
    fun category(source: ComicSource, classId: String, page: Int, ext: String = ""): ComicPageResult {
        val result = listOf(source, classId, page, ext)
        if (result.items.isEmpty() && page == 1 && ext.isBlank()) {
            // 老接口给空列表时，试一次不带 t 的首页
            val retry = runCatching { listOf(source, "", 1) }.getOrNull()
            if (retry != null && retry.items.isNotEmpty()) return retry
        }
        return result
    }

    fun search(source: ComicSource, keyword: String, page: Int): ComicPageResult {
        val json = request(source, "wd=${encode(keyword)}&pg=${page.coerceAtLeast(1)}")
        return pageResult(source, json, page)
    }

    fun detail(source: ComicSource, id: String): ComicDetail {
        val json = request(source, "ac=detail&ids=${encode(id)}")
        // 版本差异：有的是 {list:[{...}]}，有的直接返回对象
        val node = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val playFrom = node.optString("vod_play_from").ifBlank { node.optString("vod_play_from_s") }
        val playUrl = node.optString("vod_play_url").ifBlank { node.optString("vod_play_url_s") }
        val flag = playFrom.split("$$$").firstOrNull()?.trim().orEmpty()
        val chapters = chaptersOf(playUrl, flag)
        val item = ComicItem(
            id = id,
            // 有的源详情接口不回 vod_name（酷我听书直接空），别拿 id 当书名，交给上层用列表/缓存里的书名兜底
            name = node.optString("vod_name").trim(),
            cover = node.optString("vod_pic").trim(),
            remarks = node.optString("vod_remarks").trim(),
            author = node.optString("vod_director").trim().ifBlank { node.optString("vod_actor").trim() },
            intro = node.optString("vod_content").trim(),
            sourceKey = source.key,
        )
        return ComicDetail(item = item, chapters = chapters)
    }

    fun chapterPages(source: ComicSource, chapterId: String): List<String> {
        val flag = chapterId.substringBefore(CHAPTER_SEP, "")
        val url = if (chapterId.contains(CHAPTER_SEP)) chapterId.substringAfter(CHAPTER_SEP) else chapterId
        if (url.isBlank()) return emptyList()
        val json = request(source, "play=${encode(url)}&flag=${encode(flag)}")
        val value = json.optString("url").ifBlank { json.optString("data") }
        val images = parsePlayUrl(value)
        if (images.isNotEmpty()) return images
        // 返回的是图片页 HTML 时，抓页面里的 img
        val page = value.trim()
        if (page.startsWith("http")) {
            val html = runCatching { ComicHttp.get(page, header(source)) }.getOrNull().orEmpty()
            return imagesOfHtml(html)
        }
        return emptyList()
    }

    // ---------------- 内部实现 ----------------

    private fun listOf(
        source: ComicSource,
        classId: String,
        page: Int,
        ext: String = "",
    ): ComicPageResult {
        val pg = page.coerceAtLeast(1)
        val query = buildString {
            append("ac=list&t=").append(encode(classId)).append("&pg=").append(pg)
            // 有筛选就带上 Base64(JSON)，源没筛选项时这段不拼
            if (ext.isNotBlank()) append("&filter=1&ext=").append(encode(ext))
        }
        val json = request(source, query)
        return pageResult(source, json, pg)
    }

    private fun request(source: ComicSource, query: String): JSONObject {
        val bridge = ReadingPushes.bridge
        if (bridge != null && bridge.handles(source.api)) {
            return JSONObject(bridge.request(source.api, query))
        }
        if (LocalPyReadingSite.handles(source.api)) {
            return JSONObject(LocalPyReadingSite.request(source.key, source.api, query))
        }
        val url = apiUrl(source.api, query)
        return JSONObject(ReadingFilters.decodePayload(ComicHttp.get(url, header(source), 25000)))
    }

    /** 站源自带的 header 优先，兜底给桌面 UA（部分 drpy 站点按 UA 分模板） */
    private fun header(source: ComicSource): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = DESKTOP_UA
        source.header.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank() &&
                !name.equals("User-Agent", ignoreCase = true)
            ) {
                headers[name] = value
            }
        }
        return headers
    }

    private fun apiUrl(api: String, query: String): String {
        val base = api.trim()
        val join = if (base.contains("?")) "&" else "?"
        return base + join + query
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun classesOf(json: JSONObject): List<ComicClass> {
        val array = json.optJSONArray("class") ?: json.optJSONArray("classes") ?: return emptyList()
        val out = ArrayList<ComicClass>()
        for (index in 0 until array.length()) {
            val o = array.optJSONObject(index) ?: continue
            val id = o.optString("type_id").ifBlank { o.optString("id") }.trim()
            val name = o.optString("type_name").ifBlank { o.optString("name") }.trim()
            if (id.isBlank() && name.isBlank()) continue
            out.add(ComicClass(id = id, name = name.ifBlank { id }))
        }
        return out
    }

    private fun pageResult(source: ComicSource, json: JSONObject?, page: Int): ComicPageResult {
        val items = parseItems(source, json)
        var pageCount = json?.optInt("pagecount") ?: 0
        if (pageCount <= 0) pageCount = json?.optInt("page_count") ?: 0
        // drpy 默认给 9999，别让它变成真的无限翻页
        if (pageCount > 500) pageCount = if (items.size >= 10) 500 else page
        if (pageCount <= 0 && items.size >= 10) pageCount = page + 1
        if (pageCount < page) pageCount = page
        return ComicPageResult(items = items, page = page, pageCount = pageCount)
    }

    private fun parseItems(source: ComicSource, json: JSONObject?): List<ComicItem> {
        if (json == null) return emptyList()
        val array = json.optJSONArray("list") ?: json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<ComicItem>()
        for (index in 0 until array.length()) {
            val o = array.optJSONObject(index) ?: continue
            val id = o.optString("vod_id").ifBlank { o.optString("id") }.trim()
            val name = o.optString("vod_name").ifBlank { o.optString("name") }.trim()
            if (id.isBlank() || name.isBlank()) continue
            // drpy 的防空占位条目
            if (id == "no_data" || name.startsWith("无数据")) continue
            out.add(
                ComicItem(
                    id = id,
                    name = name,
                    cover = o.optString("vod_pic").ifBlank { o.optString("pic") }.trim(),
                    remarks = o.optString("vod_remarks").ifBlank { o.optString("remarks") }.trim(),
                    intro = o.optString("vod_content").trim(),
                    sourceKey = source.key,
                ),
            )
        }
        return out
    }

    /** 把 `名称$地址#名称$地址` 拆成章节；地址里可能含 `$`，所以从最后一个 `$` 切 */
    private fun chaptersOf(playUrl: String, flag: String): List<ComicChapter> {
        if (playUrl.isBlank()) return emptyList()
        val group = playUrl.split("$$$").firstOrNull().orEmpty()
        val out = ArrayList<ComicChapter>()
        val seen = HashSet<String>()
        for ((index, entry) in group.split('#').withIndex()) {
            val line = entry.trim()
            if (line.isEmpty()) continue
            val cut = line.indexOf('$')
            val name = if (cut >= 0) line.substring(0, cut).trim() else ""
            val url = if (cut >= 0) line.substring(cut + 1).trim() else line
            if (url.isBlank() || !seen.add(url)) continue
            out.add(
                ComicChapter(
                    id = flag + CHAPTER_SEP + url,
                    name = name.ifBlank { "第 ${index + 1} 话" },
                ),
            )
        }
        return out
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
            val out = ArrayList<String>()
            for (index in 0 until array.length()) {
                val o = array.opt(index)
                val url = when (o) {
                    is String -> o
                    is JSONObject -> o.optString("url")
                    else -> ""
                }.trim()
                if (url.isNotEmpty()) out.add(url)
            }
            return out
        }
        if (isImage(raw)) return listOf(raw)
        return emptyList()
    }

    private fun isImage(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return IMAGE_TAIL.any { clean.endsWith(it) }
    }

    /** 图片页兜底：从 HTML 里挖 img 地址（兼容懒加载属性） */
    private fun imagesOfHtml(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<String>()
        val regex = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
        for (match in regex.findAll(html)) {
            val tag = match.value
            val url = attr(tag, "data-src") ?: attr(tag, "data-original") ?: attr(tag, "src") ?: continue
            if (!isImage(url)) continue
            if (out.none { it == url }) out.add(url)
        }
        return out
    }

    private fun attr(tag: String, name: String): String? {
        val match = Regex("$name=\"([^\"]+)\"").find(tag) ?: return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
    }
}

