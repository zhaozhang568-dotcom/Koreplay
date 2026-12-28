package com.github.tvbox.osc.mobile.ext.comic.data

import com.github.tvbox.osc.mobile.ext.comic.data.site.ApiComicSites
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject

/**
 * 漫画扩展的本地存储：书架、阅读进度、阅读器偏好。
 *
 * 源列表不再落地：漫画源直接从「接口配置」现取（见 [ApiComicSites]）。
 * 其余数据用 Hawk 存 JSON 字符串，键名带 `comic_` 前缀，避免和本体/其它扩展撞键。
 * 每个入口都做异常兜底：Hawk 未初始化或旧数据损坏时返回空值，不让扩展崩掉宿主的启动流程。
 */
object ComicStore {

    private const val KEY_SHELF = "comic_shelf_v1"
    private const val KEY_PROGRESS = "comic_progress_v1"
    private const val KEY_SELECTED = "comic_selected_source"
    private const val KEY_MODE = "comic_reader_mode"
    private const val KEY_CHAPTER_DESC = "comic_chapter_descending"
    private const val KEY_PRELOAD = "comic_preload_count"
    private const val KEY_LANDSCAPE_DUAL = "comic_landscape_dual_page"
    private const val KEY_WEBTOON_CENTERED = "comic_webtoon_centered"

    // ---------------- 源 ----------------

    /** 当前接口下自动识别和手动归类的站源。 */
    fun sources(): List<ComicSource> = ApiComicSites.all()

    /** 当前选中的源；没有记录或已被删除时退回到第一个 */
    fun selectedSource(list: List<ComicSource> = sources()): ComicSource? {
        val key = selectedKey()
        return list.firstOrNull { it.key == key } ?: list.firstOrNull()
    }

    fun selectedKey(): String = read(KEY_SELECTED)

    fun selectSource(source: ComicSource) = write(KEY_SELECTED, source.key)

    // ---------------- 书架 ----------------

    fun shelf(): List<ComicItem> {
        val raw = read(KEY_SHELF).ifBlank { return emptyList() }
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let(::itemOf) }
        }.getOrDefault(emptyList())
    }

    fun onShelf(sourceKey: String, id: String): Boolean =
        shelf().any { it.sourceKey == sourceKey && it.id == id }

    /** 收藏/取消收藏，返回操作后是否在书架里 */
    fun toggleShelf(item: ComicItem): Boolean {
        val list = shelf().toMutableList()
        val exists = list.any { it.sourceKey == item.sourceKey && it.id == item.id }
        if (exists) {
            list.removeAll { it.sourceKey == item.sourceKey && it.id == item.id }
        } else {
            list.add(0, item)
        }
        val array = JSONArray()
        list.take(200).forEach { array.put(itemJson(it)) }
        write(KEY_SHELF, array.toString())
        return !exists
    }

    // ---------------- 进度 ----------------

    fun progressList(): List<ComicProgress> {
        val raw = read(KEY_PROGRESS).ifBlank { return emptyList() }
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val o = array.optJSONObject(index) ?: return@mapNotNull null
                val item = o.optJSONObject("item")?.let(::itemOf) ?: return@mapNotNull null
                ComicProgress(
                    sourceKey = o.optString("sourceKey"),
                    item = item,
                    chapterId = o.optString("chapterId"),
                    chapterName = o.optString("chapterName"),
                    chapterIndex = o.optInt("chapterIndex"),
                    page = o.optInt("page"),
                    updatedAt = o.optLong("updatedAt"),
                )
            }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    fun progress(sourceKey: String, id: String): ComicProgress? =
        progressList().firstOrNull { it.sourceKey == sourceKey && it.item.id == id }

    fun saveProgress(
        item: ComicItem,
        chapterId: String,
        chapterName: String,
        chapterIndex: Int,
        page: Int,
    ) {
        val list = progressList().toMutableList()
        list.removeAll { it.item.id == item.id && it.sourceKey == item.sourceKey }
        list.add(
            0,
            ComicProgress(
                sourceKey = item.sourceKey,
                item = item,
                chapterId = chapterId,
                chapterName = chapterName,
                chapterIndex = chapterIndex,
                page = page,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        val array = JSONArray()
        list.take(200).forEach { progress ->
            array.put(
                JSONObject()
                    .put("sourceKey", progress.sourceKey)
                    .put("chapterId", progress.chapterId)
                    .put("chapterName", progress.chapterName)
                    .put("chapterIndex", progress.chapterIndex)
                    .put("page", progress.page)
                    .put("updatedAt", progress.updatedAt)
                    .put("item", itemJson(progress.item)),
            )
        }
        write(KEY_PROGRESS, array.toString())
    }

    fun removeProgress(sourceKey: String, id: String) {
        val rest = progressList().filterNot { it.sourceKey == sourceKey && it.item.id == id }
        val array = JSONArray()
        rest.forEach { progress ->
            array.put(
                JSONObject()
                    .put("sourceKey", progress.sourceKey)
                    .put("chapterId", progress.chapterId)
                    .put("chapterName", progress.chapterName)
                    .put("chapterIndex", progress.chapterIndex)
                    .put("page", progress.page)
                    .put("updatedAt", progress.updatedAt)
                    .put("item", itemJson(progress.item)),
            )
        }
        write(KEY_PROGRESS, array.toString())
    }

    // ---------------- 阅读器偏好 ----------------

    fun readerMode(): ComicReaderMode =
        if (read(KEY_MODE) == "paged") ComicReaderMode.Paged else ComicReaderMode.Webtoon

    fun setReaderMode(mode: ComicReaderMode) =
        write(KEY_MODE, if (mode == ComicReaderMode.Paged) "paged" else "webtoon")

    fun chapterDescending(): Boolean = read(KEY_CHAPTER_DESC) == "1"

    fun setChapterDescending(descending: Boolean) = write(KEY_CHAPTER_DESC, if (descending) "1" else "0")

    /** 图片预取并发数：0 = 关闭；默认 6，够快又不至于把手机流量和内存打满 */
    val PRELOAD_OPTIONS = listOf(0, 2, 4, 6, 8)

    fun preloadCount(): Int =
        read(KEY_PRELOAD).toIntOrNull()?.takeIf { it in PRELOAD_OPTIONS } ?: 6

    fun setPreloadCount(count: Int) = write(KEY_PRELOAD, count.coerceIn(0, 8).toString())

    /** 页漫模式下横屏是否启用双页并排（默认开启，更贴近实体单行本分镜） */
    fun landscapeDualPage(): Boolean = read(KEY_LANDSCAPE_DUAL) != "0"

    fun setLandscapeDualPage(enabled: Boolean) = write(KEY_LANDSCAPE_DUAL, if (enabled) "1" else "0")

    /** 条漫模式下横屏是否居中限制画幅宽度（默认开启，避免宽屏被拉得过大） */
    fun webtoonCentered(): Boolean = read(KEY_WEBTOON_CENTERED) != "0"

    fun setWebtoonCentered(enabled: Boolean) = write(KEY_WEBTOON_CENTERED, if (enabled) "1" else "0")

    // ---------------- JSON 工具 ----------------

    private fun itemJson(item: ComicItem): JSONObject = JSONObject()
        .put("id", item.id)
        .put("name", item.name)
        .put("cover", item.cover)
        .put("remarks", item.remarks)
        .put("author", item.author)
        .put("intro", item.intro)
        .put("sourceKey", item.sourceKey)

    private fun itemOf(o: JSONObject): ComicItem? {
        val id = o.optString("id")
        val name = o.optString("name")
        if (id.isBlank() || name.isBlank()) return null
        return ComicItem(
            id = id,
            name = name,
            cover = o.optString("cover"),
            remarks = o.optString("remarks"),
            author = o.optString("author"),
            intro = o.optString("intro"),
            sourceKey = o.optString("sourceKey"),
        )
    }

    private fun read(key: String): String = runCatching { Hawk.get<String>(key, "") ?: "" }.getOrDefault("")

    private fun write(key: String, value: String) {
        runCatching { Hawk.put(key, value) }
    }
}
