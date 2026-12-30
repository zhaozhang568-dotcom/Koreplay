package com.github.tvbox.osc.mobile.ext.zhuiju.recommend

import android.util.Log
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.tmdb.TmdbListResponse
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit

/** 一级页差异化影院版式（纯净画面，零角标贴纸） */
enum class ShelfStyle {
    LOGO_BACKDROP, // Emby 风格：16:9 无字高清剧照 + TMDB 官方透明 PNG Logo
    PURE_POSTER,   // 纯净无贴纸 2:3 电影海报 + 下方极简片名与年份评分
    STORY_STILL,   // 纯净 16:9 剧照 + 下方片名与单行剧情看点
    FAN_DECK,      // 3 海报扇形立体典藏片单 / 国产剧场卡
    STUDIO_PORTAL, // 流媒体厂牌 / 影业制片厂沉浸馆
}

/** 二级页三种专属视觉原型与差异化入场动效（零筛选、零贴纸、多列高密度画廊） */
enum class ShelfArchetype {
    DOUBAN_GALLERY,     // 豆瓣口碑 / 国产剧场画廊（横屏左编辑侧栏+右5~6列海报墙 / 竖屏3列）
    WIDESCREEN_GALLERY, // 宽幕剧照画廊（横屏左右分栏焦点卡+3~4列16:9 / 竖屏#1宽幕+2列）
    STUDIO_PORTAL,      // 厂牌/影业圣殿（横屏左全高沉浸立柱+右5~6列 / 电影动漫6列影院墙）
}

/** 数据源 */
sealed class ShelfSource {
    data class Douban(val collection: String, val isMovieChart: Boolean = false) : ShelfSource()
    data class DoubanDoulist(val doulistId: String, val prioritizeRated: Boolean = true) : ShelfSource()
    data class DoubanRecommend(
        val kind: String, // "tv" or "movie"
        val tags: String,
        val sort: String = "T",
    ) : ShelfSource()
    data class Trending(val isMovie: Boolean?, val window: String = "day") : ShelfSource()
    data class Discover(
        val isMovie: Boolean,
        val filters: Map<String, String>,
    ) : ShelfSource()
    /** 影音公司 / 制片厂 / 动画制作社（TMDB with_companies 双端合并电影+剧集；无 Key 时走豆瓣标签兜底） */
    data class Company(
        val companyIds: String,
        val includeTv: Boolean = true,
        val doubanFallbackTag: String? = null,
        val doubanFallbackKind: String = "movie",
    ) : ShelfSource()
    /** 国内流媒体平台（实时聚合该平台 2026 最新剧集 + 热门代表作 + 综艺/国漫） */
    data class DomesticPlatform(
        val platformTag: String,
        val tmdbNetworkId: Int,
        val primaryForm: String = "电视剧",
        val secondaryForm: String = "综艺",
    ) : ShelfSource()

    /** 豆瓣多榜合并（国外热播无 Key 兜底：欧美/日/韩榜 + 泰剧标签，轮询穿插） */
    data class DoubanMulti(
        val collections: List<String>,
        val recommendTags: String? = null,
    ) : ShelfSource()

    /** 即将上映混合源：国外走 TMDB Discover（未来日期），国产走豆瓣待映榜 */
    object UpcomingMixed : ShelfSource()

    /** 动漫播出表：Bangumi 每日放送，按星期分组，按日期分页 */
    object BangumiCalendar : ShelfSource()

    /** 剧集播出表：TMDB Discover 按播出日期筛（air_date），按日期分页 */
    object TvSchedule : ShelfSource()

    val needsTmdb: Boolean
        get() = when (this) {
            is Douban, is DoubanDoulist, is DoubanRecommend, is DomesticPlatform, is DoubanMulti, is BangumiCalendar -> false
            is Company -> doubanFallbackTag == null
            is Trending, is Discover, is UpcomingMixed, is TvSchedule -> true
        }
}

/** 推荐分区定义 */
data class ShelfDef(
    val key: String,
    val title: String,
    val subtitle: String,
    val accent: Long,
    val style: ShelfStyle,
    val archetype: ShelfArchetype,
    val source: ShelfSource,
    val tag: String = "",
)

/** 流媒体厂牌 / 影业制片厂入口定义 */
data class EntryDef(
    val key: String,
    val name: String,
    val subtitle: String,
    val nativeTag: String,
    val accent: Long,
    val surfaceTint: Long,
    val shelf: ShelfDef,
)

data class ShelfPage(val items: List<RecommendItem>, val hasMore: Boolean)

object RecommendCatalog {

    private const val TAG = "RecommendCatalog"
    // TMDB only exposes pages 1..500 even if total_pages reports a larger number.
    private const val TMDB_MAX_PAGE = 500
    private val companyPageTotals = ConcurrentHashMap<String, Int>()

    private suspend fun companySide(src: ShelfSource.Company, isMovie: Boolean, filters: Map<String, String>, page: Int): TmdbListResponse? {
        val key = "${src.companyIds}:$isMovie"
        if (page == 0) companyPageTotals.remove(key) // Refresh starts a new upstream snapshot.
        val knownTotal = companyPageTotals[key]
        if (page >= TMDB_MAX_PAGE || (knownTotal != null && page >= knownTotal)) return null
        return TmdbApi.discover(isMovie, filters, page + 1).also {
            companyPageTotals[key] = it.totalPages.coerceIn(0, TMDB_MAX_PAGE)
        }
    }

    val tmdbReady: Boolean get() = TmdbApi.isConfigured

    /**
     * 主视觉轮播：优先 TMDB 全球今日精选（高清无字 16:9 剧照 + 官方透明 PNG Logo）；
     * 未配置 TMDB Key 时自动回退本地豆瓣实时热播。
     */
    val hero: ShelfDef
        get() = if (tmdbReady) {
            ShelfDef(
                key = "hero_tmdb",
                title = "全球焦点",
                subtitle = "TMDB 今日热门",
                accent = 0xFF6BA6FF,
                style = ShelfStyle.LOGO_BACKDROP,
                archetype = ShelfArchetype.WIDESCREEN_GALLERY,
                source = ShelfSource.Trending(isMovie = null, window = "day"),
            )
        } else {
            ShelfDef(
                key = "hero_douban",
                title = "正在热播",
                subtitle = "豆瓣实时热度",
                accent = 0xFF6BA6FF,
                style = ShelfStyle.LOGO_BACKDROP,
                archetype = ShelfArchetype.DOUBAN_GALLERY,
                source = ShelfSource.Douban(DoubanHotApi.tvHot),
            )
        }

    // ─── 模块 1：今日剧集精选（16:9 无字原画 + 官方透明 Logo） ───

    val trendTvShowcase = ShelfDef(
        key = "top10_tv",
        title = "今日剧集精选",
        subtitle = "TMDB 24 小时全球热播",
        accent = 0xFFE58C5A,
        style = ShelfStyle.LOGO_BACKDROP,
        archetype = ShelfArchetype.WIDESCREEN_GALLERY,
        source = ShelfSource.Trending(isMovie = false, window = "day"),
        tag = "TV TRENDING",
    )

    // ─── 模块 2：热门电影（TMDB 全球热映 / 无 Key 自动回退豆瓣热门电影） ───

    val hotMovies: ShelfDef
        get() = if (tmdbReady) {
            ShelfDef(
                key = "top10_movie",
                title = "热门电影",
                subtitle = "全球院线与流媒体热映大片",
                accent = 0xFFF5B74F,
                style = ShelfStyle.PURE_POSTER,
                archetype = ShelfArchetype.STUDIO_PORTAL,
                source = ShelfSource.Trending(isMovie = true, window = "day"),
                tag = "MOVIES",
            )
        } else {
            ShelfDef(
                key = "db_movie_hot_gaia",
                title = "热门电影",
                subtitle = "豆瓣实时高热电影",
                accent = 0xFFF5B74F,
                style = ShelfStyle.PURE_POSTER,
                archetype = ShelfArchetype.DOUBAN_GALLERY,
                source = ShelfSource.Douban("movie_hot_gaia", isMovieChart = true),
                tag = "豆瓣电影",
            )
        }

    // ─── 模块 3：国产热播（TMDB 真 16:9 华语剧照；未配 TMDB 时回退豆瓣） ───

    val domesticSpotlight: ShelfDef
        get() = if (tmdbReady) {
            ShelfDef(
                key = "tmdb_domestic",
                title = "国产热播",
                subtitle = "热门华语剧集 · 宽幕剧照",
                accent = 0xFF42D185,
                style = ShelfStyle.STORY_STILL,
                archetype = ShelfArchetype.WIDESCREEN_GALLERY,
                source = ShelfSource.Discover(
                    isMovie = false,
                    filters = mapOf(
                        "with_original_language" to "zh",
                        "without_genres" to "16,10764,10767",
                        "sort_by" to "popularity.desc",
                    ),
                ),
                tag = "华语热剧",
            )
        } else {
            ShelfDef(
                key = "db_tv_domestic",
                title = "国产热播",
                subtitle = "豆瓣实时华语口碑",
                accent = 0xFF42D185,
                style = ShelfStyle.PURE_POSTER,
                archetype = ShelfArchetype.DOUBAN_GALLERY,
                source = ShelfSource.Douban(DoubanHotApi.domestic),
                tag = "豆瓣热剧",
            )
        }

    // ─── 模块 3.5：国外热播（与国产热播对称，排除中文原声；未配 TMDB 时回退豆瓣欧美榜） ───

    val foreignSpotlight: ShelfDef
        get() = if (tmdbReady) {
            ShelfDef(
                key = "tmdb_foreign",
                title = "国外热播",
                subtitle = "热门海外剧集 · 宽幕剧照",
                accent = 0xFF4FA3FF,
                style = ShelfStyle.STORY_STILL,
                archetype = ShelfArchetype.WIDESCREEN_GALLERY,
                source = ShelfSource.Discover(
                    isMovie = false,
                    filters = mapOf(
                        "without_original_language" to "zh",
                        "without_genres" to "16,10764,10767",
                        "sort_by" to "popularity.desc",
                    ),
                ),
                tag = "海外热剧",
            )
        } else {
            ShelfDef(
                key = "db_tv_foreign",
                title = "国外热播",
                subtitle = "豆瓣实时海外口碑",
                accent = 0xFF4FA3FF,
                style = ShelfStyle.PURE_POSTER,
                archetype = ShelfArchetype.DOUBAN_GALLERY,
                source = ShelfSource.DoubanMulti(
                    collections = listOf(DoubanHotApi.american, DoubanHotApi.japanese, DoubanHotApi.korean),
                    recommendTags = "电视剧,泰国",
                ),
                tag = "豆瓣海外",
            )
        }

    // ─── 模块 3.6：即将上映（豆瓣国内/全球电影待映榜 + 剧集待播榜合并） ───

    val upcoming: ShelfDef
        get() = ShelfDef(
            key = "upcoming_mixed",
            title = "即将上映",
            subtitle = if (tmdbReady) "国外 TMDB · 国产豆瓣待映" else "豆瓣待映电影与待播剧集",
            accent = 0xFFFF5A76,
            style = ShelfStyle.PURE_POSTER,
            archetype = ShelfArchetype.DOUBAN_GALLERY,
            source = ShelfSource.UpcomingMixed,
            tag = "敬请期待",
        )

    // ─── 每日播出表：剧集走 TMDB 日期筛选（没配 Key 不显示），动漫走 Bangumi 每日放送（独立显示） ───

    val tvSchedule = ShelfDef(
        key = "tv_schedule",
        title = "剧集播出表",
        subtitle = "TMDB 每日更新 · 点星期切换",
        accent = 0xFF35C4B5,
        style = ShelfStyle.PURE_POSTER,
        archetype = ShelfArchetype.DOUBAN_GALLERY,
        source = ShelfSource.TvSchedule,
        tag = "每日更新",
    )

    val animeSchedule = ShelfDef(
        key = "anime_schedule",
        title = "动漫播出表",
        subtitle = "Bangumi 每日放送 · 点星期切换",
        accent = 0xFFFF8FB3,
        style = ShelfStyle.PURE_POSTER,
        archetype = ShelfArchetype.DOUBAN_GALLERY,
        source = ShelfSource.BangumiCalendar,
        tag = "每日放送",
    )

    // ─── 模块 4：热播综艺（豆瓣实时热门真人秀与晚会，原生 2:3 完整海报） ───

    val hotVariety = ShelfDef(
        key = "db_tv_variety_show",
        title = "热播综艺",
        subtitle = "豆瓣热门真人秀与晚会",
        accent = 0xFFFFA84D,
        style = ShelfStyle.PURE_POSTER,
        archetype = ShelfArchetype.DOUBAN_GALLERY,
        source = ShelfSource.Douban("tv_variety_show"),
        tag = "豆瓣综艺",
    )

    // ─── 模块 5：人气动漫（全球高人气新番动画） ───

    val hotAnime: ShelfDef
        get() = if (tmdbReady) {
            ShelfDef(
                key = "hot_anime",
                title = "人气动漫",
                subtitle = "全球热门番剧与经典连载",
                accent = 0xFF7B8BFF,
                style = ShelfStyle.PURE_POSTER,
                archetype = ShelfArchetype.STUDIO_PORTAL,
                source = ShelfSource.Discover(
                    isMovie = false,
                    filters = mapOf(
                        "with_genres" to "16",
                        "sort_by" to "popularity.desc",
                    ),
                ),
                tag = "ANIME",
            )
        } else {
            ShelfDef(
                key = "db_tv_animation",
                title = "人气动漫",
                subtitle = "豆瓣高口碑动画番剧",
                accent = 0xFF7B8BFF,
                style = ShelfStyle.PURE_POSTER,
                archetype = ShelfArchetype.DOUBAN_GALLERY,
                source = ShelfSource.Douban(DoubanHotApi.animation),
                tag = "豆瓣动画",
            )
        }

    // ─── 模块 6：国漫新番（本地豆瓣实时抓取 B 站/国产年番热作） ───

    val hotDonghua = ShelfDef(
        key = "db_donghua_hot",
        title = "国漫热番",
        subtitle = "热门国产动画与年番更新",
        accent = 0xFF3FD6B8,
        style = ShelfStyle.PURE_POSTER,
        archetype = ShelfArchetype.DOUBAN_GALLERY,
        source = ShelfSource.DoubanRecommend(kind = "tv", tags = "动画,哔哩哔哩", sort = "R"),
        tag = "国创动漫",
    )

    // ─── 影业与动画宇宙（TMDB with_companies 电影+剧集双端覆盖，无 Key 走豆瓣标签兜底） ───

    private fun company(
        key: String,
        name: String,
        subtitle: String,
        nativeTag: String,
        companyIds: String,
        accent: Long,
        surfaceTint: Long,
        includeTv: Boolean = true,
        doubanFallbackTag: String? = null,
        doubanFallbackKind: String = "movie",
    ) = EntryDef(
        key = key,
        name = name,
        subtitle = subtitle,
        nativeTag = nativeTag,
        accent = accent,
        surfaceTint = surfaceTint,
        shelf = ShelfDef(
            key = "co_$key",
            title = name,
            subtitle = "$subtitle · 厂牌经典与热门全集",
            accent = accent,
            style = ShelfStyle.STUDIO_PORTAL,
            archetype = ShelfArchetype.STUDIO_PORTAL,
            source = ShelfSource.Company(
                companyIds = companyIds,
                includeTv = includeTv,
                doubanFallbackTag = doubanFallbackTag,
                doubanFallbackKind = doubanFallbackKind,
            ),
            tag = nativeTag,
        ),
    )

    val companies = listOf(
        company("marvel", "漫威影业", "MCU 电影与剧集宇宙", "MARVEL STUDIOS", "420", 0xFFE62429, 0xFF230A0C, includeTv = true, doubanFallbackTag = "漫威"),
        company("dc", "DC 影业", "超级英雄电影与剧集", "DC STUDIOS", "128064|9993|429", 0xFF2979FF, 0xFF0A162C, includeTv = true, doubanFallbackTag = "DC"),
        company("pixar", "皮克斯", "顶级动画电影殿堂", "PIXAR", "3", 0xFF38B6FF, 0xFF0D1E2E, includeTv = false, doubanFallbackTag = "皮克斯"),
        company("ghibli", "吉卜力", "宫崎骏与高畑勋动画", "STUDIO GHIBLI", "10342", 0xFF2EC997, 0xFF0B211C, includeTv = false, doubanFallbackTag = "宫崎骏"),
        company("disney", "迪士尼", "经典动画与真人奇幻", "WALT DISNEY", "2|6125", 0xFF4C8DFF, 0xFF0C1830, includeTv = true, doubanFallbackTag = "迪士尼"),
        company("a24", "A24", "独立口碑先锋影业", "A24 FILMS", "41077", 0xFFB8C1D1, 0xFF171920, includeTv = true, doubanFallbackTag = "A24"),
        company("dreamworks", "梦工厂", "奇幻喜剧动画大片", "DREAMWORKS", "521", 0xFF5A8BFF, 0xFF0E1730, includeTv = false, doubanFallbackTag = "梦工厂"),
        company("warner", "华纳兄弟", "好莱坞经典巨制", "WARNER BROS.", "174", 0xFFE8B042, 0xFF221A0B, includeTv = true, doubanFallbackTag = "华纳"),
        company("universal", "环球影业", "院线商业大片厂牌", "UNIVERSAL", "33", 0xFF3DA6F2, 0xFF0C1C29, includeTv = false),
        company("kyoani", "京都动画", "细腻治愈系动画名厂", "KYOTO ANIMATION", "5438", 0xFFFF75A6, 0xFF28111B, includeTv = true, doubanFallbackTag = "京都动画", doubanFallbackKind = "tv"),
        company("mappa", "MAPPA", "高燃现象级新番制作", "MAPPA STUDIO", "21444", 0xFFFF4D6D, 0xFF260D15, includeTv = true, doubanFallbackTag = "MAPPA", doubanFallbackKind = "tv"),
        company("ufotable", "飞碟社", "顶配经费光影作画", "UFOTABLE", "5887", 0xFF9C72FF, 0xFF1B112E, includeTv = true, doubanFallbackTag = "ufotable", doubanFallbackKind = "tv"),
    )

    // ─── 国产招牌剧场（本地豆瓣精选片单实时拉取，已播有评分剧优先） ───

    private fun theater(
        key: String,
        title: String,
        subtitle: String,
        doulistId: String,
        accent: Long,
        tag: String,
    ) = ShelfDef(
        key = "th_$key",
        title = title,
        subtitle = subtitle,
        accent = accent,
        style = ShelfStyle.FAN_DECK,
        archetype = ShelfArchetype.DOUBAN_GALLERY,
        source = ShelfSource.DoubanDoulist(doulistId = doulistId, prioritizeRated = true),
        tag = tag,
    )

    val theaterDecks = listOf(
        theater("mist", "迷雾剧场", "爱奇艺 · 悬疑口碑厂牌", "159144487", 0xFF2EE086, "爱奇艺"),
        theater("baiye", "白夜剧场", "优酷 · 硬核悬疑推理", "159189792", 0xFF4CA3FF, "优酷"),
        theater("x_theater", "X 剧场", "腾讯视频 · 品质精品短剧", "159189812", 0xFFF5B74F, "腾讯视频"),
        theater("sweeton", "恋恋剧场", "爱奇艺 · 热门甜宠古偶", "156646518", 0xFFFF6B9E, "爱奇艺"),
        theater("monsoon", "芒果季风", "芒果TV · 都市精品剧场", "160255879", 0xFFFF8C38, "芒果TV"),
        theater("shifen", "十分剧场", "腾讯视频 · 高能精品短剧", "160255864", 0xFF7B8BFF, "腾讯视频"),
        theater("xiaodou", "小逗剧场", "爱奇艺 · 下饭高分喜剧", "153875040", 0xFF3FD6B8, "爱奇艺"),
    )

    // ─── 口碑典藏片单（电影 + 剧集 + 动画电影 + 纪录片全维度覆盖） ───

    val collectorDecks: List<ShelfDef>
        get() = buildList {
            add(
                ShelfDef(
                    key = "db_tv_domestic_deck",
                    title = "豆瓣华语热剧",
                    subtitle = "豆瓣实时口碑国产剧",
                    accent = 0xFF42D185,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.Douban(DoubanHotApi.domestic),
                    tag = "豆瓣国产",
                ),
            )
            add(
                ShelfDef(
                    key = "db_movie_showing",
                    title = "院线热映新片",
                    subtitle = "豆瓣国内院线在映",
                    accent = 0xFFFF7A59,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.Douban("movie_showing", isMovieChart = true),
                    tag = "正在热映",
                ),
            )
            add(
                ShelfDef(
                    key = "db_movie_chinese_hot",
                    title = "华语口碑电影",
                    subtitle = "豆瓣高分华语大片精选",
                    accent = 0xFFE8A838,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.DoubanRecommend(kind = "movie", tags = "华语", sort = "T"),
                    tag = "华语电影",
                ),
            )
            add(
                ShelfDef(
                    key = "db_movie_anime_top",
                    title = "高分动画电影",
                    subtitle = "豆瓣动画电影人气精选",
                    accent = 0xFF56B4FF,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.DoubanRecommend(kind = "movie", tags = "动画", sort = "T"),
                    tag = "动画电影",
                ),
            )
            add(
                ShelfDef(
                    key = "db_tv_american",
                    title = "欧美口碑剧集",
                    subtitle = "豆瓣实时英美剧",
                    accent = 0xFF8C7BFF,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.Douban(DoubanHotApi.american),
                    tag = "豆瓣欧美",
                ),
            )
            add(
                ShelfDef(
                    key = "db_tv_korean",
                    title = "热门口碑韩剧",
                    subtitle = "豆瓣人气韩剧",
                    accent = 0xFFFF6B9E,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.Douban(DoubanHotApi.korean),
                    tag = "豆瓣韩剧",
                ),
            )
            if (tmdbReady) {
                add(
                    ShelfDef(
                        key = "acclaimed_tv",
                        title = "全球高分殿堂",
                        subtitle = "TMDB 8.0+ 甄选神剧",
                        accent = 0xFFF5C451,
                        style = ShelfStyle.FAN_DECK,
                        archetype = ShelfArchetype.DOUBAN_GALLERY,
                        source = ShelfSource.Discover(
                            isMovie = false,
                            filters = mapOf(
                                "sort_by" to "vote_average.desc",
                                "vote_average.gte" to "8.0",
                                "vote_count.gte" to "1200",
                            ),
                        ),
                        tag = "8.0+ 殿堂",
                    ),
                )
            }
            add(
                ShelfDef(
                    key = "db_tv_japanese",
                    title = "人气日剧典藏",
                    subtitle = "豆瓣近期热门日剧",
                    accent = 0xFF3FD6B8,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.Douban(DoubanHotApi.japanese),
                    tag = "豆瓣日剧",
                ),
            )
            add(
                ShelfDef(
                    key = "db_tv_documentary",
                    title = "高分纪录片单",
                    subtitle = "人文、自然与探索",
                    accent = 0xFF56C999,
                    style = ShelfStyle.FAN_DECK,
                    archetype = ShelfArchetype.DOUBAN_GALLERY,
                    source = ShelfSource.Douban(DoubanHotApi.documentary),
                    tag = "高分纪录",
                ),
            )
        }

    // ─── 十大全球 & 国内流媒体厂牌（国内五大平台实时汇聚热剧 + 综艺 / 国漫！） ───

    private fun network(
        key: String,
        name: String,
        subtitle: String,
        nativeTag: String,
        id: Int,
        accent: Long,
        surfaceTint: Long,
    ) = EntryDef(
        key = key,
        name = name,
        subtitle = subtitle,
        nativeTag = nativeTag,
        accent = accent,
        surfaceTint = surfaceTint,
        shelf = ShelfDef(
            key = "net_$key",
            title = name,
            subtitle = "$subtitle · 品牌精选剧库",
            accent = accent,
            style = ShelfStyle.STUDIO_PORTAL,
            archetype = ShelfArchetype.STUDIO_PORTAL,
            source = ShelfSource.Discover(
                isMovie = false,
                filters = mapOf(
                    "with_networks" to id.toString(),
                    "sort_by" to "popularity.desc",
                    "vote_count.gte" to "30",
                ),
            ),
            tag = nativeTag,
        ),
    )

    private fun domesticPlatform(
        key: String,
        name: String,
        subtitle: String,
        nativeTag: String,
        platformTag: String,
        tmdbNetworkId: Int,
        primaryForm: String,
        secondaryForm: String,
        accent: Long,
        surfaceTint: Long,
    ) = EntryDef(
        key = key,
        name = name,
        subtitle = subtitle,
        nativeTag = nativeTag,
        accent = accent,
        surfaceTint = surfaceTint,
        shelf = ShelfDef(
            key = "dom_$key",
            title = name,
            subtitle = "$subtitle · 最新热播与口碑全集",
            accent = accent,
            style = ShelfStyle.STUDIO_PORTAL,
            archetype = ShelfArchetype.STUDIO_PORTAL,
            source = ShelfSource.DomesticPlatform(
                platformTag = platformTag,
                tmdbNetworkId = tmdbNetworkId,
                primaryForm = primaryForm,
                secondaryForm = secondaryForm,
            ),
            tag = nativeTag,
        ),
    )

    val studios: List<EntryDef>
        get() = buildList {
            if (tmdbReady) {
                add(network("netflix", "Netflix", "网飞原创", "ORIGINAL", 213, 0xFFE50914, 0xFF220B0D))
                add(network("apple", "Apple TV+", "苹果出品", "ORIGINAL", 2552, 0xFFD8E0EE, 0xFF171B24))
                add(network("hbo", "HBO", "品质旗舰", "MAX", 49, 0xFF9D73FF, 0xFF1A122B))
                add(network("disney_plus", "Disney+", "迪士尼流媒体", "PLUS", 2739, 0xFF4788FF, 0xFF0E1B36))
                add(network("prime", "Prime Video", "亚马逊原创", "PRIME", 1024, 0xFF29B8ED, 0xFF0B202A))
            }
            add(domesticPlatform("tencent", "腾讯视频", "热剧与王牌综艺", "TENCENT", "腾讯视频", 2007, "电视剧", "综艺", 0xFF4CA3FF, 0xFF0E1D30))
            add(domesticPlatform("iqiyi", "爱奇艺", "口碑剧集与综艺", "IQIYI", "爱奇艺", 1330, "电视剧", "综艺", 0xFF2EE086, 0xFF0C2217))
            add(domesticPlatform("youku", "优酷", "古装悬疑与热综", "YOUKU", "优酷", 1419, "电视剧", "综艺", 0xFF35B4FF, 0xFF0B1C2B))
            add(domesticPlatform("mango", "芒果TV", "王牌综艺与热剧", "MANGO TV", "芒果TV", 1631, "综艺", "电视剧", 0xFFFF8C38, 0xFF29180B))
            add(domesticPlatform("bilibili", "哔哩哔哩", "国创年番与纪录片", "BILIBILI", "哔哩哔哩", 1605, "动画", "纪录片", 0xFFFF6B9E, 0xFF26111B))
        }

    fun visibleCompanies(): List<EntryDef> =
        if (tmdbReady) companies else companies.filter { (it.shelf.source as? ShelfSource.Company)?.doubanFallbackTag != null }

    fun mainModules(): List<ShelfDef> = buildList {
        if (tmdbReady) add(trendTvShowcase)
        add(hotMovies)
        add(domesticSpotlight)
        add(foreignSpotlight)
        add(upcoming)
        if (tmdbReady) add(tvSchedule)
        add(hotVariety)
        add(hotAnime)
        add(animeSchedule)
        add(hotDonghua)
    }

    suspend fun load(
        shelf: ShelfDef,
        page: Int = 0,
        pageSize: Int = 18,
        withLogo: Boolean = false,
        logoLimit: Int = 8,
        scheduleDay: Int? = null,
        preview: Boolean = false,
    ): ShelfPage? = try {
        when (val src = shelf.source) {
            is ShelfSource.Douban -> {
                val p = DoubanHotApi.fetch(src.collection, start = page * pageSize, count = pageSize) ?: return null
                val mapped = DoubanHotMapper.mapAll(p.items, withLogo = withLogo)
                ShelfPage(mapped, p.hasMore)
            }
            is ShelfSource.DoubanDoulist -> {
                val p = DoubanHotApi.fetchDoulist(
                    doulistId = src.doulistId,
                    start = page * pageSize,
                    count = pageSize,
                    prioritizeRated = src.prioritizeRated,
                ) ?: return null
                val mapped = DoubanHotMapper.mapAll(p.items, withLogo = withLogo)
                ShelfPage(mapped, p.hasMore)
            }
            is ShelfSource.DoubanRecommend -> {
                val p = DoubanHotApi.fetchRecommend(
                    kind = src.kind,
                    tags = src.tags,
                    sort = src.sort,
                    start = page * pageSize,
                    count = pageSize,
                ) ?: return null
                val mapped = DoubanHotMapper.mapAll(p.items, withLogo = withLogo)
                ShelfPage(mapped, p.hasMore)
            }
            is ShelfSource.Trending -> {
                val media = when (src.isMovie) {
                    true -> "movie"
                    false -> "tv"
                    null -> "all"
                }
                val r = TmdbApi.getTrending(media, src.window, page + 1)
                val requireBackdrop = shelf.style == ShelfStyle.STORY_STILL || shelf.style == ShelfStyle.LOGO_BACKDROP
                val filtered = if (requireBackdrop) {
                    r.results.filter { !it.backdropPath.isNullOrBlank() }
                        .ifEmpty { r.results.filter { !it.posterPath.isNullOrBlank() } }
                } else {
                    r.results.filter { !it.posterPath.isNullOrBlank() || !it.backdropPath.isNullOrBlank() }
                }
                val base = filtered.map { fromTmdb(it, src.isMovie) }
                val finalItems = if (withLogo) enrichTmdbArtwork(base, logoLimit) else base
                ShelfPage(finalItems, page + 1 < minOf(r.totalPages, TMDB_MAX_PAGE))
            }
            is ShelfSource.Discover -> {
                val r = TmdbApi.discover(src.isMovie, src.filters, page + 1)
                val requireBackdrop = shelf.style == ShelfStyle.STORY_STILL || shelf.style == ShelfStyle.LOGO_BACKDROP
                val filtered = if (requireBackdrop) {
                    r.results.filter { !it.backdropPath.isNullOrBlank() }.ifEmpty { r.results.filter { it.posterPath != null } }
                } else {
                    r.results.filter { it.posterPath != null || it.backdropPath != null }
                }
                val base = filtered.map { fromTmdb(it, src.isMovie) }
                val finalItems = if (withLogo) enrichTmdbArtwork(base, logoLimit) else base
                ShelfPage(finalItems, page + 1 < minOf(r.totalPages, TMDB_MAX_PAGE))
            }
            is ShelfSource.Company -> loadCompany(src, page, pageSize, withLogo, logoLimit)
            is ShelfSource.DomesticPlatform -> loadDomesticPlatform(src, page, pageSize, withLogo)
            is ShelfSource.DoubanMulti -> loadDoubanMulti(src, page, pageSize, withLogo, preview)
            is ShelfSource.UpcomingMixed -> loadUpcomingMixed(page, pageSize, withLogo, preview)
            is ShelfSource.BangumiCalendar -> loadBangumiCalendar(page, pageSize, scheduleDay ?: 0)
            is ShelfSource.TvSchedule -> loadTvSchedule(page, pageSize, withLogo, scheduleDay)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "${shelf.key} 加载失败: ${e.message}")
        null
    }

    /** 影音公司 / 动画制作社双端聚合（电影 + 剧集按人气穿插呈现，无 TMDB Key 时走豆瓣标签兜底） */
    private suspend fun loadCompany(
        src: ShelfSource.Company,
        page: Int,
        pageSize: Int,
        withLogo: Boolean,
        logoLimit: Int,
    ): ShelfPage? = coroutineScope {
        if (!tmdbReady) {
            val tag = src.doubanFallbackTag ?: return@coroutineScope null
            val p = DoubanHotApi.fetchRecommend(src.doubanFallbackKind, tag, "T", start = page * pageSize, count = pageSize)
                ?: return@coroutineScope null
            return@coroutineScope ShelfPage(DoubanHotMapper.mapAll(p.items, withLogo = withLogo), p.hasMore)
        }
        val filters = mapOf(
            "with_companies" to src.companyIds,
            "sort_by" to "popularity.desc",
        )
        // Both media sides are one atomic page: a failed side must be retried, never skipped.
        val movieJob = async { companySide(src, true, filters, page) }
        val tvJob = if (src.includeTv) {
            async { companySide(src, false, filters, page) }
        } else null

        val movies = movieJob.await()
        val tvs = tvJob?.await()
        val mList = movies?.results.orEmpty()
            .filter { !it.posterPath.isNullOrBlank() || !it.backdropPath.isNullOrBlank() }
            .map { fromTmdb(it, true) }
        val tList = tvs?.results.orEmpty()
            .filter { !it.posterPath.isNullOrBlank() || !it.backdropPath.isNullOrBlank() }
            .map { fromTmdb(it, false) }

        // 按 2 部电影 + 1 部剧集节奏自然穿插（若某一端为空则直接展示另一端），既完整覆盖电影也不漏掉剧集/番剧
        val merged = mutableListOf<RecommendItem>()
        val seen = HashSet<String>()
        var mi = 0
        var ti = 0
        while (mi < mList.size || ti < tList.size) {
            repeat(2) {
                if (mi < mList.size) {
                    val item = mList[mi++]
                    if (seen.add(item.id)) merged += item
                }
            }
            if (ti < tList.size) {
                val item = tList[ti++]
                if (seen.add(item.id)) merged += item
            }
        }
        val finalItems = if (withLogo) enrichTmdbArtwork(merged, logoLimit) else merged
        val hasMore = (movies != null && page + 1 < minOf(movies.totalPages, TMDB_MAX_PAGE)) ||
            (tvs != null && page + 1 < minOf(tvs.totalPages, TMDB_MAX_PAGE))
        ShelfPage(finalItems, hasMore)
    }

    private val weekdayNames = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

    private suspend fun loadTvSchedule(page: Int, pageSize: Int, withLogo: Boolean, scheduleDay: Int?): ShelfPage? {
        if (!tmdbReady || page !in 0 until TMDB_MAX_PAGE) return null
        val dayOffset = scheduleDay ?: 0
        val date = java.time.LocalDate.now().plusDays(dayOffset.toLong())
        val result = TmdbApi.discover(false, mapOf(
            "air_date.gte" to date.toString(),
            "air_date.lte" to date.toString(),
            "timezone" to java.time.ZoneId.systemDefault().id,
        ), page + 1)
        val allResults = result.results
        val hasMore = page + 1 < minOf(result.totalPages, TMDB_MAX_PAGE)
        val label = when (dayOffset) {
            0 -> "今天更新"
            1 -> "明天更新"
            else -> "${weekdayNames[java.time.LocalDate.now().plusDays(dayOffset.toLong()).dayOfWeek.value - 1]}更新"
        }
        val base = allResults.filter { it.posterPath != null }.distinctBy { it.id }
            .map { fromTmdb(it, false).copy(subTitle = label) }
        if (scheduleDay == null) return ShelfPage(base.take(pageSize), hasMore || base.size > pageSize)
        // 补最新一季年份 + 当天季集数（S/E），限并发，失败保留原条目
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        val enriched = coroutineScope {
            base.map { item ->
                async {
                    gate.withPermit {
                        val tid = item.tmdbId ?: return@withPermit item
                        val detail = runCatching { TmdbApi.detailSupplement("/tv/$tid", emptyMap()) }.getOrNull()
                            ?: return@withPermit item
                        val ep = listOfNotNull(
                            detail.optJSONObject("next_episode_to_air"),
                            detail.optJSONObject("last_episode_to_air"),
                        ).firstOrNull { it.optString("air_date") == date.toString() }
                            ?: return@withPermit item
                        val seasonNo = ep.optInt("season_number")?.takeIf { it > 0 }
                        val epNo = ep.optInt("episode_number")?.takeIf { it > 0 }
                        val seasons = detail.optJSONArray("seasons")
                        var seasonYear: String? = null
                        if (seasons != null) {
                            for (i in 0 until seasons.length()) {
                                val s = seasons.optJSONObject(i) ?: continue
                                if (seasonNo != null && s.optInt("season_number") == seasonNo) {
                                    seasonYear = s.optString("air_date").take(4).ifEmpty { null }
                                }
                            }
                        }
                        // 同一天多集显示范围，如 S24E1-E2
                        var epStart = epNo
                        var epEnd = epNo
                        if (seasonNo != null && epNo != null) {
                            val seasonDetail = runCatching {
                                TmdbApi.detailSupplement("/tv/$tid/season/$seasonNo", emptyMap())
                            }.getOrNull()
                            val eps = seasonDetail?.optJSONArray("episodes")
                            if (eps != null) {
                                val target = date.toString()
                                for (i in 0 until eps.length()) {
                                    val e = eps.optJSONObject(i) ?: continue
                                    if (e.optString("air_date") == target) {
                                        val n = e.optInt("episode_number")
                                        if (n > (epEnd ?: 0)) epEnd = n
                                        if (n in 1 until (epStart ?: Int.MAX_VALUE)) epStart = n
                                    }
                                }
                            }
                        }
                        val se = if (seasonNo != null && epNo != null) {
                            if (epEnd != null && epStart != null && epEnd > epStart) "S${seasonNo}E$epStart-E$epEnd" else "S${seasonNo}E$epNo"
                        } else null
                        item.copy(
                            year = seasonYear ?: ep.optString("air_date").take(4).ifEmpty { null } ?: item.year,
                            subTitle = label,
                            episodesInfo = se,
                        )
                    }
                }
            }.awaitAll()
        }
        val finalItems = if (withLogo) enrichTmdbArtwork(enriched, 8) else enriched
        return ShelfPage(finalItems, hasMore)
    }

    private suspend fun loadBangumiCalendar(chunk: Int, pageSize: Int, dayOffset: Int): ShelfPage? {
        val date = java.time.LocalDate.now().plusDays(dayOffset.toLong())
        val weekdayId = date.dayOfWeek.value // 1=周一 … 7=周日，与 Bangumi 一致
        val calendar = BangumiWeek.load() ?: return null
        val days = calendar.days
        var items: JSONArray? = null
        for (i in 0 until days.length()) {
            val day = days.optJSONObject(i) ?: continue
            if (day.optJSONObject("weekday")?.optInt("id") == weekdayId) {
                items = day.optJSONArray("items")
                break
            }
        }
        val arr = items ?: return null
        val label = when (dayOffset) {
            0 -> "今天放送"
            1 -> "明天放送"
            else -> "${weekdayNames[weekdayId - 1]}放送"
        }
        val parsed = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optJSONObject("images") != null }
            .sortedByDescending { it.optJSONObject("collection")?.optInt("doing") ?: 0 }
            .map { obj ->
                val title = obj.optString("name_cn").ifEmpty { obj.optString("name") }
                val poster = calendar.poster(obj.optJSONObject("images")?.optString("large").orEmpty())
                RecommendItem(
                    id = "bangumi_${obj.optInt("id")}",
                    type = "tv",
                    mediaType = "bangumi",
                    title = title,
                    year = obj.optString("air_date").take(4).ifEmpty { null },
                    posterPath = poster,
                    backdropPath = poster,
                    rating = obj.optJSONObject("rating")?.optDouble("score")?.takeIf { it > 0 },
                    subTitle = label,
                    description = obj.optString("summary").ifEmpty { null },
                    originalName = obj.optString("name").ifEmpty { null },
                )
            }
        if (parsed.isEmpty()) return null
        val size = if (pageSize > 0) pageSize else 24
        val from = chunk * size
        if (from >= parsed.size) return null
        return ShelfPage(parsed.drop(from).take(size), from + size < parsed.size)
    }

    /** 点开动漫表条目时才匹配这一部：配 Key 走 TMDB，没配走豆瓣，失败返回原条目 */
    suspend fun matchBangumiItem(item: RecommendItem): RecommendItem {
        val matched = runCatching {
            com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanLocal
                .search(item.title, item.year, false, 1)
                .optJSONObject("matched")
        }.getOrNull()
        val doubanId = matched?.optString("id").orEmpty()
        if (doubanId.isEmpty() && !TmdbApi.isConfigured) return item
        if (TmdbApi.isConfigured) {
            val mapped = runCatching {
                DoubanHotMapper.map(
                    DoubanHotItem(
                        id = doubanId.ifEmpty { item.id },
                        type = matched?.optString("type").orEmpty().ifEmpty { "tv" },
                        title = item.title,
                        originalTitle = item.originalName.orEmpty(),
                        year = item.year.orEmpty(),
                        poster = item.fullPosterPath,
                        rating = item.rating ?: 0.0,
                    ),
                )
            }.getOrNull()
            if (mapped?.tmdbId != null) return mapped.copy(subTitle = item.subTitle)
        }
        return if (doubanId.isEmpty()) item else item.copy(doubanId = doubanId)
    }

    /** 即将上映：国外电影/剧集走 TMDB Discover 未来日期，国产走豆瓣待映榜，轮询穿插 */
    private suspend fun loadUpcomingMixed(
        page: Int,
        pageSize: Int,
        withLogo: Boolean,
        preview: Boolean,
    ): ShelfPage? = coroutineScope {
        val today = java.time.LocalDate.now()
        val until = today.plusMonths(12)
        val per = if (tmdbReady) (pageSize + 3) / 4 else (pageSize + 1) / 2
        val movieJob = async {
            if (!tmdbReady || page >= TMDB_MAX_PAGE) return@async null
            runCatching {
                val response = TmdbApi.discover(
                    isMovie = true,
                    filters = mapOf(
                        "without_original_language" to "zh",
                        "primary_release_date.gte" to today.toString(),
                        "primary_release_date.lte" to until.toString(),
                        "sort_by" to "popularity.desc",
                    ),
                    page = page + 1,
                )
                ShelfPage(response.results.filter { it.posterPath != null }.map { fromTmdb(it, true) },
                    page + 1 < minOf(response.totalPages, TMDB_MAX_PAGE))
            }.getOrNull()
        }
        val tvJob = async {
            if (!tmdbReady || page >= TMDB_MAX_PAGE) return@async null
            runCatching {
                val response = TmdbApi.discover(
                    isMovie = false,
                    filters = mapOf(
                        "without_original_language" to "zh",
                        "without_genres" to "10764,10767",
                        "first_air_date.gte" to today.toString(),
                        "first_air_date.lte" to until.toString(),
                        "sort_by" to "popularity.desc",
                    ),
                    page = page + 1,
                )
                ShelfPage(response.results.filter { it.posterPath != null }.map { fromTmdb(it, false) },
                    page + 1 < minOf(response.totalPages, TMDB_MAX_PAGE))
            }.getOrNull()
        }
        val domesticMovieJob = async {
            DoubanHotApi.fetchComingSoon("movie", start = page * per, count = per)
                ?.let { ShelfPage(DoubanHotMapper.mapAll(it.items, withLogo = withLogo), it.hasMore) }
        }
        val domesticTvJob = async {
            DoubanHotApi.fetchComingSoon("tv", start = page * per, count = per)
                ?.let { ShelfPage(DoubanHotMapper.mapAll(it.items, withLogo = withLogo), it.hasMore) }
        }
        val pages = listOf(movieJob.await(), tvJob.await(), domesticMovieJob.await(), domesticTvJob.await())
        if (pages.all { it == null }) return@coroutineScope null
        val lists = pages.map { it?.items.orEmpty() }
        val merged = mergeShelfRows(lists, if (preview) pageSize else Int.MAX_VALUE) {
            it.id
        }
        val finalItems = if (withLogo) enrichTmdbArtwork(merged, 8) else merged
        ShelfPage(finalItems, pages.any { it?.hasMore == true })
    }

    /** 豆瓣多榜合并：各榜并发拉取后轮询穿插去重，任一榜失败不拖垮整页 */
    private suspend fun loadDoubanMulti(
        src: ShelfSource.DoubanMulti,
        page: Int,
        pageSize: Int,
        withLogo: Boolean,
        preview: Boolean,
    ): ShelfPage? = coroutineScope {
        val sources = src.collections.size + if (src.recommendTags != null) 1 else 0
        if (sources == 0) return@coroutineScope null
        val per = (pageSize + sources - 1) / sources
        val jobs = src.collections.map { collection ->
            async { DoubanHotApi.fetch(collection, start = page * per, count = per) }
        } + listOfNotNull(src.recommendTags?.let { tags ->
            async { DoubanHotApi.fetchRecommend("tv", tags, "R", start = page * per, count = per) }
        })
        val pages = jobs.awaitAll()
        if (pages.all { it == null }) return@coroutineScope null
        val lists = pages.map { it?.items.orEmpty() }
        val merged = mergeShelfRows(lists, if (preview) pageSize else Int.MAX_VALUE) {
            it.id.takeIf { id -> id.isNotEmpty() && it.poster.isNotEmpty() }
        }
        val mapped = DoubanHotMapper.mapAll(merged, withLogo = withLogo)
        ShelfPage(mapped, pages.any { it?.hasMore == true })
    }

    /** 国内五大流媒体平台：实时汇聚「2026 最新上线 + 平台经典热播 + 综艺/国漫」 */
    private suspend fun loadDomesticPlatform(
        src: ShelfSource.DomesticPlatform,
        page: Int,
        pageSize: Int,
        withLogo: Boolean,
    ): ShelfPage? = coroutineScope {
        val half = (pageSize / 2).coerceAtLeast(8)
        val start = page * half
        val recentPrimaryJob = async {
            DoubanHotApi.fetchRecommend("tv", "${src.primaryForm},${src.platformTag}", "R", start = start, count = half)
        }
        val hotPrimaryJob = async {
            DoubanHotApi.fetchRecommend("tv", "${src.primaryForm},${src.platformTag}", "T", start = start, count = half)
        }
        val secondaryJob = async {
            val secCount = (half / 2).coerceAtLeast(6)
            DoubanHotApi.fetchRecommend("tv", "${src.secondaryForm},${src.platformTag}", "R", start = page * secCount, count = secCount)
        }
        val rPrimary = recentPrimaryJob.await() ?: return@coroutineScope null
        val hPrimary = hotPrimaryJob.await() ?: return@coroutineScope null
        val rSecondary = secondaryJob.await() ?: return@coroutineScope null

        val raw = mutableListOf<DoubanHotItem>()
        val seen = HashSet<String>()
        fun addUnique(list: List<DoubanHotItem>?) {
            list.orEmpty().forEach { item ->
                if (item.id.isNotEmpty() && item.poster.isNotEmpty() && seen.add(item.id)) raw += item
            }
        }
        // 先穿插呈现：口碑代表作 + 当年新热 + 平台综艺/国漫，兼顾新鲜感与知名度
        val pHot = hPrimary.items
        val pNew = rPrimary.items
        val pSec = rSecondary.items
        val maxLen = maxOf(pHot.size, pNew.size, pSec.size)
        for (i in 0 until maxLen) {
            if (i < pNew.size) addUnique(listOf(pNew[i]))
            if (i < pHot.size) addUnique(listOf(pHot[i]))
            if (i < pSec.size) addUnique(listOf(pSec[i]))
        }
        // Do not switch to a different paginated catalog on an empty/filtered page. Its cursor
        // cannot continue these three Douban ranges and would silently omit later Douban rows.
        val mapped = DoubanHotMapper.mapAll(raw, withLogo = withLogo)
        val hasMore = rPrimary.hasMore || hPrimary.hasMore || rSecondary.hasMore
        ShelfPage(mapped, hasMore)
    }

    /**
     * 为 TMDB 条目并发补齐官方透明 PNG Logo 与纯净无字 16:9 剧照（带本地响应缓存），
     * 打造真正 Emby / Apple TV+ 级别的原生影院观感！
     */
    private suspend fun enrichTmdbArtwork(items: List<RecommendItem>, limit: Int): List<RecommendItem> = coroutineScope {
        if (!tmdbReady || items.isEmpty()) return@coroutineScope items
        val head = items.take(limit).map { item ->
            async {
                val id = item.tmdbId ?: return@async item
                try {
                    val images = if (item.isMovie) {
                        TmdbApi.getMovieImages(id, allLanguages = true)
                    } else {
                        TmdbApi.getTvImages(id, allLanguages = true)
                    }
                    val bestLogo = images.logos
                        .filter { !it.filePath.isNullOrBlank() }
                        .sortedByDescending { img ->
                            val lang = img.iso639_1?.lowercase().orEmpty()
                            val aspectBonus = if ((img.aspectRatio ?: 1.0) in 1.2..6.5) 15.0 else 0.0
                            (img.voteAverage ?: 0.0) + aspectBonus + when {
                                lang == "zh" || lang == "zh-cn" -> 140.0
                                lang.startsWith("zh") -> 115.0
                                lang == "en" -> 60.0
                                lang.isEmpty() -> 20.0
                                else -> 0.0
                            }
                        }
                        .firstOrNull()
                        ?.filePath

                    val cleanBackdrop = images.backdrops
                        .filter { it.iso639_1.isNullOrBlank() && !it.filePath.isNullOrBlank() }
                        .maxByOrNull { it.voteAverage ?: 0.0 }
                        ?.filePath
                        ?: images.backdrops.firstOrNull { !it.filePath.isNullOrBlank() }?.filePath

                    item.copy(
                        logoPath = bestLogo ?: item.logoPath,
                        backdropPath = cleanBackdrop ?: item.backdropPath,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    item
                }
            }
        }.awaitAll()
        head + items.drop(limit)
    }

    private fun fromTmdb(it: TmdbItem, forcedMovie: Boolean?): RecommendItem {
        val isMovie = forcedMovie ?: (it.mediaType == "movie")
        return RecommendItem(
            id = "tmdb_${if (isMovie) "m" else "t"}_${it.id}",
            tmdbId = it.id,
            type = if (isMovie) "movie" else "tv",
            title = it.displayTitle,
            year = it.date?.take(4),
            posterPath = it.posterPath.orEmpty(),
            backdropPath = it.backdropPath.orEmpty(),
            rating = it.voteAverage?.takeIf { v -> v > 0 },
            genreTitle = TmdbGenres.format(it.genreIds),
            description = it.overview?.trim()?.takeIf { s -> s.isNotEmpty() },
        )
    }
}

private object TmdbGenres {
    private val map = mapOf(
        28 to "动作", 12 to "冒险", 16 to "动画", 35 to "喜剧", 80 to "犯罪", 99 to "纪录",
        18 to "剧情", 10751 to "家庭", 14 to "奇幻", 36 to "历史", 27 to "恐怖", 10402 to "音乐",
        9648 to "悬疑", 10749 to "爱情", 878 to "科幻", 10770 to "电视电影", 53 to "惊悚", 10752 to "战争", 37 to "西部",
        10759 to "动作冒险", 10762 to "儿童", 10763 to "新闻", 10764 to "真人秀", 10765 to "科幻奇幻",
        10766 to "肥皂剧", 10767 to "脱口秀", 10768 to "战争政治",
    )

    fun format(ids: List<Int>?): String? {
        if (ids.isNullOrEmpty()) return null
        val names = ids.mapNotNull { map[it] }.distinct().take(3)
        return names.takeIf { it.isNotEmpty() }?.joinToString(" / ")
    }
}

// Only previews may truncate a batch. The gallery advances all upstream cursors together.
internal fun <T : Any> mergeShelfRows(rows: List<List<T>>, limit: Int, key: (T) -> String?): List<T> {
    val seen = HashSet<String>()
    return buildList {
        for (index in 0 until (rows.maxOfOrNull { it.size } ?: 0)) {
            for (row in rows) {
                if (size >= limit) return@buildList
                val item = row.getOrNull(index) ?: continue
                if (seen.add(key(item) ?: continue)) add(item)
            }
        }
    }
}
