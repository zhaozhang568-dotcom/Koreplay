package com.github.tvbox.osc.mobile.reading.data

/** 阅读类扩展（小说 / 听书 / 漫画）共用的数据结构：来源就是 drpy 的五接口 JSON。 */
data class ReadingSource(
    val key: String,
    val name: String,
    val api: String,
    val header: Map<String, String> = emptyMap(),
    val ext: String = "tvbox",
    @Transient val episodeBook: com.github.tvbox.osc.mobile.data.EpisodeReading? = null,
)

data class ReadingClass(val id: String, val name: String)

data class ReadingItem(
    val id: String,
    val name: String,
    val cover: String = "",
    val remarks: String = "",
    val author: String = "",
    val intro: String = "",
    val sourceKey: String = "",
)

data class ReadingChapter(val id: String, val name: String)

data class ReadingDetail(val item: ReadingItem, val chapters: List<ReadingChapter>) {
    /**
     * 用列表页那条数据补齐详情里缺的字段。
     *
     * 不少源的详情接口只回播放列表：`vod_name` 是空、甚至是一条抓取 URL。
     * 直接拿去当书名就会显示「未知书名」，所以拿列表页那条兜底。
     */
    fun mergedWith(fallback: ReadingItem?): ReadingDetail {
        if (fallback == null) return this
        val name = when {
            item.name.isBlank() -> fallback.name
            item.name.startsWith("http", true) && !fallback.name.startsWith("http", true) -> fallback.name
            else -> item.name
        }
        return copy(
            item = item.copy(
                name = name,
                cover = item.cover.ifBlank { fallback.cover },
                author = item.author.ifBlank { fallback.author },
                intro = item.intro.ifBlank { fallback.intro },
                remarks = item.remarks.ifBlank { fallback.remarks },
                sourceKey = item.sourceKey.ifBlank { fallback.sourceKey },
            ),
        )
    }
}

data class ReadingHome(
    val classes: List<ReadingClass>,
    val items: List<ReadingItem>,
    /** 分类 id → 该分类的筛选项（源不提供时为空） */
    val filters: Map<String, List<FilterGroup>> = emptyMap(),
)

/** 一页列表结果；pageCount 为 0 表示未知，按「不满一页即到底」收敛 */
data class ReadingPageResult(val items: List<ReadingItem>, val page: Int, val pageCount: Int)
