package com.github.tvbox.osc.mobile.data.search

import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.history.normalizeTitle
import com.github.tvbox.osc.mobile.data.history.seasonOf

/**
 * 聚合搜索去重与质量排序（功能 2）。
 *
 * 现状：搜索页「全部」聚合是各站源结果按返回顺序平铺，
 * 同一部剧在 10 个源出现 10 次，用户要自己挑。
 *
 * 这里把同一作品（规范化标题 + 年份 + 季号，复用跨源续播的弱身份）
 * 合并成一组，只展示一个代表条目，标注「N 个源 · 最高画质 · 更新至 X 集」，
 * 组内全部条目保留，点开可选源（默认进代表源）。
 *
 * 保守原则：
 *  - 年份明确不同绝不合并（同名翻拍不串）；
 *  - 年份缺失的条目只在候选组唯一时才并入，否则自成一组；
 *  - 季号不同不合并（第一季/第二季分开）；
 *  - 标题规范化后为空（纯符号名）不合并。
 */
data class AggregatedGroup(
    val key: String,
    /** 代表条目：组内健康分/画质/集数/海报综合最优，点击默认进它 */
    val representative: VodItem,
    /** 组内全部条目，按代表分降序，供选源弹窗用 */
    val items: List<VodItem>,
    val sourceCount: Int,
    /** 组内最高画质标签，如 4K / 1080P / 蓝光，无则为空 */
    val bestQuality: String,
    /** 组内最大更新集数，0 表示未知 */
    val maxEpisode: Int,
    val finished: Boolean,
    /** 排序分，越大越靠前 */
    val score: Double,
) {
    /** 海报卡片副标题，如「5 个源 · 4K · 更新至 24 集」 */
    val summary: String
        get() = buildList {
            if (sourceCount > 1) add("$sourceCount 个源")
            if (bestQuality.isNotEmpty()) add(bestQuality)
            when {
                finished && maxEpisode > 0 -> add("全 $maxEpisode 集")
                finished -> add("已完结")
                maxEpisode > 0 -> add("更新至 $maxEpisode 集")
            }
        }.joinToString(" · ")
}

object AggregatedSearch {

    /**
     * @param items 全部站源的搜索结果（任意顺序）
     * @param keyword 用户搜索词，用于相关性排序
     * @param healthScore 站源健康分查询（功能 1），默认中性 50
     */
    fun group(
        items: List<VodItem>,
        keyword: String,
        actionSources: Set<String> = emptySet(),
        healthScore: (String) -> Int = { 50 },
    ): List<AggregatedGroup> {
        if (items.isEmpty()) return emptyList()
        val kw = normalizeTitle(keyword)
        // 健康分按站源记忆，同一源多条结果只查一次
        val healthCache = HashMap<String, Int>()
        val health: (String) -> Int = { key -> healthCache.getOrPut(key) { healthScore(key) } }
        // 每条结果的画质/集数只算一次，代表挑选与组排序共用
        val metrics = HashMap<VodItem, Pair<Int, Int>>()
        fun metric(item: VodItem): Pair<Int, Int> =
            metrics.getOrPut(item) { qualityRank(item) to episodeOf(item) }

        // 第一遍：年份明确的按弱身份分组；年份缺失的先挂起
        val groups = LinkedHashMap<String, MutableList<VodItem>>()
        val pendingNoYear = ArrayList<Pair<String, VodItem>>()
        // 每个标题和季号只记录一个明确年份，空串表示多个年份有歧义。
        val uniqueYear = HashMap<String, String>()
        for (item in items) {
            val title = normalizeTitle(item.name)
            if (title.isEmpty() || item.isCategoryEntry || item.tag == "action" ||
                !item.action.isNullOrBlank() || item.sourceKey in actionSources) {
                // 纯符号名与文件夹/分类入口不参与合并
                groups.getOrPut("solo:${item.sourceKey}:${item.id}") { mutableListOf() } += item
                continue
            }
            val identity = "title:$title:s${seasonOf(item.name)}"
            if (item.year <= 0) {
                pendingNoYear += identity to item
                continue
            }
            val key = "$identity:${item.year}"
            val previous = uniqueYear[identity]
            uniqueYear[identity] = if (previous == null || previous == key) key else ""
            groups.getOrPut(key) { mutableListOf() } += item
        }
        for ((identity, item) in pendingNoYear) {
            val key = uniqueYear[identity].orEmpty().ifEmpty { "$identity:0" }
            groups.getOrPut(key) { mutableListOf() } += item
        }

        return groups.map { (key, list) ->
            // 同源同 id 去重（同一源重复返回）
            val deduped = list.distinctBy { it.sourceKey to it.id }
            val ranked = deduped.sortedByDescending { itemScore(it, health, metric(it)) }
            val rep = ranked.first()
            val bestQuality = deduped.maxByOrNull { metric(it).first }
                ?.let { qualityLabel(it) }.orEmpty()
            val maxEpisode = deduped.maxOf { metric(it).second }
            val finished = deduped.any { isFinished(it) }
            val sourceCount = deduped.map { it.sourceKey }.distinct().size
            AggregatedGroup(
                key = key,
                representative = rep,
                items = ranked,
                sourceCount = sourceCount,
                bestQuality = bestQuality,
                maxEpisode = maxEpisode,
                finished = finished,
                score = groupScore(rep, sourceCount, kw, health, metric(rep)),
            )
        }.sortedByDescending { it.score }
    }

    /** 组排序：标题相关性第一，其次源数（越多人有越靠谱）、画质、集数、健康分 */
    private fun groupScore(
        rep: VodItem, sourceCount: Int, kw: String,
        healthScore: (String) -> Int, metric: Pair<Int, Int>,
    ): Double {
        val title = normalizeTitle(rep.name)
        var s = when {
            kw.isEmpty() -> 0.0
            title == kw -> 100.0
            title.startsWith(kw) -> 60.0
            title.contains(kw) -> 30.0
            else -> 0.0
        }
        s += minOf(sourceCount, 10) * 2.0
        s += metric.first * 1.5
        s += minOf(metric.second, 100) * 0.05
        s += healthScore(rep.sourceKey) * 0.1
        if (rep.pic.isNotBlank()) s += 2.0
        return s
    }

    /** 代表条目挑选：健康分优先，其次画质、集数、海报 */
    private fun itemScore(item: VodItem, healthScore: (String) -> Int, metric: Pair<Int, Int>): Double =
        healthScore(item.sourceKey) * 1.0 +
            metric.first * 4.0 +
            minOf(metric.second, 100) * 0.1 +
            if (item.pic.isNotBlank()) 3.0 else 0.0

    /** 画质档位：从标题+备注里识别，枪版/TS 明确降档 */
    internal fun qualityRank(item: VodItem): Int {
        val text = (item.name + " " + item.note).lowercase()
        return when {
            CAM_PATTERN.containsMatchIn(text) -> -2
            UHD_PATTERN.containsMatchIn(text) -> 5
            BLURAY_PATTERN.containsMatchIn(text) -> 4
            text.contains("1080") -> 3
            HD_PATTERN.containsMatchIn(text) -> 2
            SD_PATTERN.containsMatchIn(text) -> 1
            else -> 0
        }
    }

    internal fun qualityLabel(item: VodItem): String {
        val text = (item.name + " " + item.note).lowercase()
        return when {
            UHD_LABEL_PATTERN.containsMatchIn(text) -> "4K"
            text.contains("原盘") -> "原盘"
            BLURAY_LABEL_PATTERN.containsMatchIn(text) -> "蓝光"
            text.contains("1080") -> "1080P"
            text.contains("720") -> "720P"
            else -> ""
        }
    }

    /** 从备注解析更新集数：「更新至24集」「第24集」「全24集」；解析不出 0 */
    internal fun episodeOf(item: VodItem): Int {
        val text = item.note + " " + item.name
        for (p in EPISODE_PATTERNS) {
            val n = p.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (n in 1..2000) return n
        }
        return 0
    }

    internal fun isFinished(item: VodItem): Boolean =
        FINISHED_PATTERN.containsMatchIn(item.note + item.name)

    // 正则全部预编译：聚合在每个站源返回时重算，不能逐条编译
    private val CAM_PATTERN = Regex("枪版|\\bts\\b|tc版|抢先")
    private val UHD_PATTERN = Regex("4k|2160|原盘|杜比|dolby")
    private val BLURAY_PATTERN = Regex("蓝光|bluray|bdrip")
    private val HD_PATTERN = Regex("720|高清|\\bhd\\b")
    private val SD_PATTERN = Regex("480|标清|\\bsd\\b")
    private val UHD_LABEL_PATTERN = Regex("4k|2160")
    private val BLURAY_LABEL_PATTERN = Regex("蓝光|bluray")
    private val FINISHED_PATTERN = Regex("完结|全\\d+集|已完")

    private val EPISODE_PATTERNS = listOf(
        Regex("更新至\\s*(\\d+)"),
        Regex("全\\s*(\\d+)\\s*集"),
        Regex("第\\s*(\\d+)\\s*集"),
        Regex("(?i)\\bep\\s*(\\d+)\\b"),
    )
}
