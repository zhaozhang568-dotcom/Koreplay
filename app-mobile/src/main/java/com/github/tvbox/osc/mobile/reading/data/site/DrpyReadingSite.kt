package com.github.tvbox.osc.mobile.reading.data.site

import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingClass
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingHome
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.ReadingHttp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import java.net.URLEncoder
import org.json.JSONObject

/**
 * drpy / TVBox 的五个接口，小说与听书共用：
 *
 * - 分类  `<api>&filter=true`
 * - 列表  `<api>&ac=list&t=<tid>&pg=<n>`
 * - 搜索  `<api>&wd=<关键词>&pg=<n>`
 * - 详情  `<api>&ac=detail&ids=<id>`（`vod_play_url` = 章节表）
 * - 播放  `<api>&play=<章节地址>&flag=<播放源>` → 小说是正文（`novel://{json}` 或纯文本），听书是 `{url:"音频地址"}`
 *
 * 章节 id 在客户端内部编码成 `<flag>|||<地址>`，不假设站点格式。
 */
object DrpyReadingSite {

    const val EXT = "tvbox"

    private const val CHAPTER_SEP = "|||"

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/142.0.0.0 Safari/537.36"

    fun handles(source: ReadingSource): Boolean = source.ext.trim().equals(EXT, ignoreCase = true)

    // ---------------- 五个接口 ----------------

    fun home(source: ReadingSource): ReadingHome {
        val root = runCatching { request(source, "filter=true") }.getOrNull()
        val classes = runCatching { root?.let(::classesOf) ?: emptyList() }.getOrDefault(emptyList())
        val filters = runCatching { root?.let(ReadingFilters::parse) ?: emptyMap() }.getOrDefault(emptyMap())
        val first = classes.firstOrNull()?.id.orEmpty()
        val items = runCatching { listPage(source, first, 1).items }.getOrDefault(emptyList())
        val initial = items.ifEmpty { parseItems(source, root) }
        if (initial.isNotEmpty() || classes.isNotEmpty()) {
            return ReadingHome(classes = classes, items = initial, filters = filters)
        }
        val fallback = runCatching { request(source, "ac=list&t=&pg=1") }.getOrNull()
        return ReadingHome(classes = emptyList(), items = parseItems(source, fallback), filters = filters)
    }

    /** [ext] = Base64(JSON) 的筛选参数，空串表示不筛 */
    fun category(source: ReadingSource, classId: String, page: Int, ext: String = ""): ReadingPageResult {
        val result = listPage(source, classId, page, ext)
        if (result.items.isEmpty() && page == 1 && ext.isBlank()) {
            val retry = runCatching { listPage(source, "", 1) }.getOrNull()
            if (retry != null && retry.items.isNotEmpty()) return retry
        }
        return result
    }

    fun search(source: ReadingSource, keyword: String, page: Int): ReadingPageResult {
        val json = request(source, "wd=${encode(keyword)}&pg=${page.coerceAtLeast(1)}")
        return pageResult(source, json, page)
    }

    fun detail(source: ReadingSource, id: String): ReadingDetail {
        val json = request(source, "ac=detail&ids=${encode(id)}")
        val node = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val playFrom = node.optString("vod_play_from").ifBlank { node.optString("vod_play_from_s") }
        val playUrl = node.optString("vod_play_url").ifBlank { node.optString("vod_play_url_s") }
        val flag = playFrom.split("$$$").firstOrNull()?.trim().orEmpty()
        val item = ReadingItem(
            id = id,
            // 有的源详情接口不回 vod_name（酷我听书直接空），别拿 id 当书名，交给上层用列表/缓存里的书名兜底
            name = node.optString("vod_name").trim(),
            cover = node.optString("vod_pic").trim(),
            remarks = node.optString("vod_remarks").trim(),
            author = node.optString("vod_director").trim().ifBlank { node.optString("vod_actor").trim() },
            intro = node.optString("vod_content").trim(),
            sourceKey = source.key,
        )
        return ReadingDetail(item = item, chapters = chaptersOf(playUrl, flag))
    }

    /** 播放接口的原始返回（小说是正文，听书是 JSON） */
    fun playRaw(source: ReadingSource, chapterId: String): String {
        val flag = chapterId.substringBefore(CHAPTER_SEP, "")
        val url = if (chapterId.contains(CHAPTER_SEP)) chapterId.substringAfter(CHAPTER_SEP) else chapterId
        if (url.isBlank()) return ""
        return requestRaw(source, "play=${encode(url)}&flag=${encode(flag)}")
    }

    /** 章节里真正的地址（不含 flag 前缀） */
    fun chapterAddress(chapterId: String): String =
        if (chapterId.contains(CHAPTER_SEP)) chapterId.substringAfter(CHAPTER_SEP) else chapterId

    fun chapterFlag(chapterId: String): String = chapterId.substringBefore(CHAPTER_SEP, "")

    // ---------------- 内部实现 ----------------

    private fun listPage(
        source: ReadingSource,
        classId: String,
        page: Int,
        ext: String = "",
    ): ReadingPageResult {
        val pg = page.coerceAtLeast(1)
        val query = buildString {
            append("ac=list&t=").append(encode(classId)).append("&pg=").append(pg)
            // 有筛选就把 Base64(JSON) 一起带上，源不给筛选时这段不拼
            if (ext.isNotBlank()) append("&filter=1&ext=").append(encode(ext))
        }
        val json = request(source, query)
        return pageResult(source, json, pg)
    }

    private fun request(source: ReadingSource, query: String): JSONObject =
        JSONObject(ReadingFilters.decodePayload(requestRaw(source, query)))

    private fun requestRaw(source: ReadingSource, query: String): String {
        val bridge = ReadingPushes.bridge
        if (bridge != null && bridge.handles(source.api)) {
            return bridge.request(source.api, query)
        }
        if (LocalPyReadingSite.handles(source.api)) {
            return LocalPyReadingSite.request(source.key, source.api, query)
        }
        return ReadingHttp.get(apiUrl(source.api, query), header(source), 25000)
    }

    private fun header(source: ReadingSource): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = DESKTOP_UA
        source.header.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank() && !name.equals("User-Agent", ignoreCase = true)) {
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

    private fun classesOf(json: JSONObject): List<ReadingClass> {
        val array = json.optJSONArray("class") ?: json.optJSONArray("classes") ?: return emptyList()
        val out = ArrayList<ReadingClass>()
        for (index in 0 until array.length()) {
            val o = array.optJSONObject(index) ?: continue
            val id = o.optString("type_id").ifBlank { o.optString("id") }.trim()
            val name = o.optString("type_name").ifBlank { o.optString("name") }.trim()
            if (id.isBlank() && name.isBlank()) continue
            out.add(ReadingClass(id = id, name = name.ifBlank { id }))
        }
        return out
    }

    private fun pageResult(source: ReadingSource, json: JSONObject?, page: Int): ReadingPageResult {
        val items = parseItems(source, json)
        var pageCount = json?.optInt("pagecount") ?: 0
        if (pageCount <= 0) pageCount = json?.optInt("page_count") ?: 0
        if (pageCount > 500) pageCount = if (items.size >= 10) 500 else page
        if (pageCount <= 0 && items.size >= 10) pageCount = page + 1
        if (pageCount < page) pageCount = page
        return ReadingPageResult(items = items, page = page, pageCount = pageCount)
    }

    private fun parseItems(source: ReadingSource, json: JSONObject?): List<ReadingItem> {
        if (json == null) return emptyList()
        val array = json.optJSONArray("list") ?: json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<ReadingItem>()
        for (index in 0 until array.length()) {
            val o = array.optJSONObject(index) ?: continue
            val id = o.optString("vod_id").ifBlank { o.optString("id") }.trim()
            val name = o.optString("vod_name").ifBlank { o.optString("name") }.trim()
            if (id.isBlank() || name.isBlank()) continue
            if (id == "no_data" || name.startsWith("无数据")) continue
            out.add(
                ReadingItem(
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

    private fun chaptersOf(playUrl: String, flag: String): List<ReadingChapter> {
        if (playUrl.isBlank()) return emptyList()
        val group = playUrl.split("$$$").firstOrNull().orEmpty()
        val out = ArrayList<ReadingChapter>()
        val seen = HashSet<String>()
        for ((index, entry) in group.split('#').withIndex()) {
            val line = entry.trim()
            if (line.isEmpty()) continue
            val cut = line.indexOf('$')
            val name = if (cut >= 0) line.substring(0, cut).trim() else ""
            val url = if (cut >= 0) line.substring(cut + 1).trim() else line
            if (url.isBlank() || !seen.add(url)) continue
            out.add(ReadingChapter(id = flag + CHAPTER_SEP + url, name = name.ifBlank { "第 ${index + 1} 章" }))
        }
        return out
    }
}

