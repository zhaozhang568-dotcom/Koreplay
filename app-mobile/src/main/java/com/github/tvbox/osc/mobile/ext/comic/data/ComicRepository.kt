package com.github.tvbox.osc.mobile.ext.comic.data

import com.github.tvbox.osc.mobile.ext.comic.data.site.TvBoxApiSite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 漫画数据的唯一出口：把请求转给 [TvBoxApiSite]。
 *
 * 漫画源就是「接口配置」里带 `[画]` 标记的站源（见 `site/ApiComicSites.kt`），
 * 数据全部来自接口本身，App 不内置任何站点抓取逻辑。
 *
 * 章节图片列表带一层内存缓存（最近 [MAX_CACHE] 话）：翻回去看、上一话下一话来回切都不会再请求接口，
 * 配合阅读器里的图片预取，避免「每翻一话都白屏等几秒」。
 */
object ComicRepository {

    private const val MAX_CACHE = 24
    private const val MAX_DETAIL_CACHE = 16

    private val pageCache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean =
            size > MAX_CACHE
    }

    private val headerCache = object : LinkedHashMap<String, Map<String, String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, String>>?): Boolean =
            size > MAX_CACHE
    }

    private val detailCache = object : LinkedHashMap<String, ComicDetail>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ComicDetail>?): Boolean =
            size > MAX_DETAIL_CACHE
    }

    fun cachedDetail(source: ComicSource, id: String): ComicDetail? =
        synchronized(detailCache) { detailCache[keyOf(source, id)] }

    suspend fun home(source: ComicSource): ComicHome = withContext(Dispatchers.IO) {
        TvBoxApiSite.home(source)
    }

    suspend fun category(
        source: ComicSource,
        classId: String,
        page: Int,
        ext: String = "",
    ): ComicPageResult = withContext(Dispatchers.IO) {
        TvBoxApiSite.category(source, classId, page, ext)
    }

    suspend fun search(source: ComicSource, keyword: String, page: Int): ComicPageResult =
        withContext(Dispatchers.IO) {
            TvBoxApiSite.search(source, keyword, page)
        }

    suspend fun detail(source: ComicSource, id: String, forceRefresh: Boolean = false): ComicDetail =
        withContext(Dispatchers.IO) {
            val key = keyOf(source, id)
            if (!forceRefresh) {
                synchronized(detailCache) { detailCache[key] }?.let { return@withContext it }
            }
            val loaded = TvBoxApiSite.detail(source, id)
            if (loaded.chapters.isNotEmpty() || loaded.item.name.isNotBlank()) {
                synchronized(detailCache) { detailCache[key] = loaded }
            }
            loaded
        }

    suspend fun chapterPages(source: ComicSource, chapterId: String): List<String> =
        withContext(Dispatchers.IO) {
            val key = keyOf(source, chapterId)
            cached(key)?.let { return@withContext it }
            val episodeBook = source.episodeBook
            val pages = if (episodeBook != null) {
                val loaded = TvBoxApiSite.parsePlayUrl(episodeBook.load(chapterId))
                rememberHeaders(key, episodeBook.headers(chapterId))
                loaded
            } else {
                val payload = TvBoxApiSite.chapterPayload(source, chapterId)
                rememberHeaders(key, payload.headers)
                payload.pages
            }
            if (pages.isNotEmpty()) remember(key, pages)
            pages
        }

    /** 后台预热：下一话的图片列表先进缓存，用户点「下一话」时直接出图 */
    suspend fun prefetch(source: ComicSource, chapterId: String) {
        withContext(Dispatchers.IO) {
            val key = keyOf(source, chapterId)
            if (cached(key) != null) return@withContext
            runCatching { chapterPages(source, chapterId) }
        }
    }

    fun cachedPages(source: ComicSource, chapterId: String): List<String>? = cached(keyOf(source, chapterId))

    fun cachedHeaders(source: ComicSource, chapterId: String): Map<String, String> =
        synchronized(headerCache) { headerCache[keyOf(source, chapterId)].orEmpty() }

    private fun keyOf(source: ComicSource, chapterId: String): String = (source.episodeBook?.sessionApi ?: source.key) + "|" + chapterId

    private fun cached(key: String): List<String>? = synchronized(pageCache) { pageCache[key] }

    private fun remember(key: String, pages: List<String>) {
        synchronized(pageCache) { pageCache[key] = pages }
    }

    private fun rememberHeaders(key: String, headers: Map<String, String>) {
        if (headers.isEmpty()) return
        synchronized(headerCache) { headerCache[key] = headers }
    }
}
