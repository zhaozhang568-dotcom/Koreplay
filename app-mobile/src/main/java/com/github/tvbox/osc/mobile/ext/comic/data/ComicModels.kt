package com.github.tvbox.osc.mobile.ext.comic.data

import com.github.tvbox.osc.mobile.reading.data.FilterGroup

/** 一个漫画源。api 指向实现了 docs/source-protocol/漫画源协议.md 的接口地址。 */
data class ComicSource(
    val key: String,
    val name: String,
    val api: String,
    val header: Map<String, String> = emptyMap(),
    val ext: String = "",
    @Transient val episodeBook: com.github.tvbox.osc.mobile.data.EpisodeReading? = null,
)

/** 分类页签 */
data class ComicClass(val id: String, val name: String)

/** 列表/详情条目 */
data class ComicItem(
    val id: String,
    val name: String,
    val cover: String = "",
    val remarks: String = "",
    val author: String = "",
    val intro: String = "",
    val sourceKey: String = "",
)

/** 章节（一话） */
data class ComicChapter(val id: String, val name: String)

data class ComicDetail(val item: ComicItem, val chapters: List<ComicChapter>)

data class ComicHome(
    val classes: List<ComicClass>,
    val items: List<ComicItem>,
    /** 分类 id → 该分类的筛选项（源不提供时为空） */
    val filters: Map<String, List<FilterGroup>> = emptyMap(),
)

/** 一页列表结果；pageCount 为 0 表示"未知，还有下一页"，用于无限滚动 */
data class ComicPageResult(val items: List<ComicItem>, val page: Int, val pageCount: Int)

/** 阅读进度 */
data class ComicProgress(
    val sourceKey: String,
    val item: ComicItem,
    val chapterId: String,
    val chapterName: String,
    val chapterIndex: Int,
    val page: Int,
    val updatedAt: Long,
) {
    val percentHint: String get() = chapterName.ifBlank { "第 ${chapterIndex + 1} 话" } + " · 第 ${page + 1} 页"
}

/** 阅读器排版模式 */
enum class ComicReaderMode {
    /** 条漫：纵向连续滚动 */
    Webtoon,

    /** 页漫：左右翻页 */
    Paged,
}
