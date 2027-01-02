package com.github.tvbox.osc.mobile.extension

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp

/**
 * 扩展插件的接入点（本体接口，所有插件共用）。
 *
 * 扩展插件的代码放在 `com.github.tvbox.osc.mobile.ext.<插件 id>` 包下，打包时自动成为一个独立插件。
 * 入口类固定为 `com.github.tvbox.osc.mobile.ext.<插件 id>.PluginEntry`，无参构造，实现本接口。
 * 界面插件启动时调用 [register]，插件在这里登记自己的设置项、页面、底部 tab 等；
 * 没装这个插件，界面里就没有这些入口。
 *
 * 这些类型属于本体对外接口：只能新增，不能改名、删除或改签名，否则已发布的插件会失效。
 */
interface MobileExtension {
    fun register(registry: ExtensionRegistry)
}

/** 本体（界面插件）提供给扩展的跳转能力 */
interface ExtensionNavigator {
    /** 打开扩展自己登记的整页（[ExtensionPage.id]） */
    fun openPage(id: String)

    /** 关闭当前扩展页 */
    fun back()

    /** 进搜索页并立即搜索 */
    fun openSearch(keyword: String)

    /** 打开 TMDB 影片页（不带站源关联） */
    fun openTmdbDetail(tmdbId: Int, isMovie: Boolean)

    /** 打开某个站源里的影片详情 */
    fun openVod(sourceKey: String, vodId: String, name: String, pic: String)
}

/** 扩展的 Composable 里用它拿跳转能力 */
val LocalExtensionNavigator = staticCompositionLocalOf<ExtensionNavigator> {
    error("ExtensionNavigator is provided by the UI plugin")
}

/**
 * 设置页的一行。[group] 是设置页分组标题（内容源 / 播放 / 个性化 / 服务与存储 / 其他），
 * 写其它名字会单独成组。同组内按 [order] 排在本体自带的行后面。
 */
class SettingsEntry(
    val id: String,
    val group: String,
    val title: String,
    val icon: ImageVector,
    val iconColor: Color,
    val order: Int = 0,
    /** 右侧灰字，每次设置页重组时读取 */
    val value: () -> String? = { null },
    val onClick: (ExtensionNavigator) -> Unit,
) {
    /** Optional settings within this entry's page, indexed only when the extension is registered. */
    var searchLinks: List<ExtensionSettingsSearchLink> = emptyList()
}

/** [anchor] identifies a setting on the page and [section] identifies an optional nested panel. */
data class ExtensionSettingsSearchLink(
    val title: String,
    val keywords: String = "",
    val anchor: String? = title,
    val section: String? = null,
)

/** 扩展自己的整页，用 [ExtensionNavigator.openPage] 打开 */
class ExtensionPage(
    val id: String,
    /** true 时由本体铺上壁纸背景 */
    val wallpaper: Boolean = true,
    val content: @Composable (onBack: () -> Unit) -> Unit,
)

/** 底部（横屏为侧边）导航的一项。本体自带：首页 0、频道 30、短剧 40、设置 100 */
class NavTab(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
    val order: Int,
    val visible: () -> Boolean = { true },
    /** 打开软件时直接进这个 tab（要求同时可见） */
    val openAtStartup: () -> Boolean = { false },
    /** [bottomPadding] 是底栏需要让出的高度 */
    val content: @Composable (bottomPadding: Dp) -> Unit,
) {
    // 保留旧插件使用的构造签名（含 Kotlin 默认参数）。
    var hideNavigation: () -> Boolean = { false }
}

/** 弹出一层盖住整页的内容；回调参数是关闭它的方法 */
typealias OverlayHost = (content: @Composable (dismiss: () -> Unit) -> Unit) -> Unit

/**
 * 根层常驻内容的上下文。挂在导航和页面之上，切换 tab 也不会消失，适合播放条、悬浮按钮这类东西。
 */
class RootOverlayContext(
    /** 底部导航占掉的高度（含系统导航条）；横屏侧栏时只是系统导航条高度 */
    val navInset: Dp,
    /** 当前处于整屏页面（阅读器 / 播放页等），常驻内容一般要自己藏起来 */
    val hidden: Boolean,
    /** 切到某个已登记的 tab（[NavTab.id]） */
    val openTab: (String) -> Unit,
)

/** 根布局上的一层常驻内容，例如听书悬浮播放条 */
class RootOverlay(val order: Int = 0, val content: @Composable (RootOverlayContext) -> Unit)

/**
 * 下载中心要用的「一个模块的下载能力」，由各模块插件自己登记（[ExtensionRegistry.downloadWorker]）。
 * [kind] 与下载任务里的模块键一致（novel / comic / audio）。宿主下载中心按 [kind] 分派，
 * 没装对应插件就下不了这一类的书。
 * [download] 在后台线程调用，负责取一章内容并落盘；抛异常表示这一章失败。
 */
class DownloadWorker(
    val kind: String,
    val download: suspend (
        context: android.content.Context,
        sourceKey: String,
        bookName: String,
        chapterName: String,
        chapterId: String,
    ) -> Unit,
)

/** 站源影片详情页的上下文 */
class DetailTabContext(
    val title: String,
    val vodId: String,
    val year: String,
    val sourceKey: String?,
    val isMovieHint: Boolean?,
    val tmdbId: String?,
    /** 沉浸式深色背景 */
    val dark: Boolean,
    /** 换剧时变化，可用作状态 key */
    val showKey: String,
    val showOverlay: OverlayHost,
)

/** 站源影片详情页的页签，排在「简介/剧情」之后、「推荐/快搜」之前 */
class DetailTab(
    val id: String,
    val title: String,
    val order: Int,
    val content: @Composable (DetailTabContext) -> Unit,
)

/** TMDB 影片页玻璃面板的上下文 */
class TmdbPanelContext(
    val title: String,
    /** 有站源关联时的影片 id */
    val vodId: String?,
    val sourceKey: String?,
    val tmdbId: Int,
    val year: String,
    val isMovie: Boolean,
    val dismiss: () -> Unit,
    val showOverlay: OverlayHost,
) {
    var hasSheetHeader: Boolean = false
        internal set
}

/** TMDB 影片页「播放」旁的玻璃按钮，点开是一个浮动面板 */
class TmdbAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val order: Int,
    val panel: @Composable (TmdbPanelContext) -> Unit,
) {
    /** Opt in when the panel can render its body under a host-provided header. */
    var supportsSheetHeader: Boolean = false
}

/** 播放进度，详情页播放时周期性回调 */
class PlaybackProgress(
    val tmdbId: String?,
    val title: String,
    val sourceKey: String,
    val sourceName: String,
    val vodId: String,
    val pic: String,
    val episodeName: String?,
    val episodeIndex: Int?,
    val position: Long,
    val duration: Long,
) {
    /** 播放器确认播完或跳过片尾。position 始终保留实际播放位置。 */
    var completed: Boolean = false
        internal set
}

fun interface PlaybackListener {
    fun onProgress(progress: PlaybackProgress)
}

/** TMDB 影片没有关联站源时，优先在这个站源里搜索播放 */
class PlaySourcePreference(val sourceKey: String, val sourceName: String)

/**
 * 外部回调链接：`koreplay://<host>/...`（debug 包为 `koreplay-debug://`）。
 * 外部浏览器授权、网页唤起 App 等场景用；本体收到后按 [host] 分给登记它的扩展。
 * [handle] 在主线程调用，返回 true 表示已处理；耗时工作自己切线程。
 */
class DeepLinkHandler(
    val host: String,
    val handle: (android.net.Uri) -> Boolean,
)

/** 本体接收回调链接用的 scheme：正式包 koreplay，debug 包 koreplay-debug（两者可同时安装） */
fun deepLinkScheme(context: android.content.Context): String =
    if (context.packageName.endsWith(".debug")) "koreplay-debug" else "koreplay"

/** 扩展登记的全部内容；界面插件按需读取 */
class ExtensionRegistry {
    private val features = mutableMapOf<Class<*>, Any>()

    /** Optional UI contracts. The host never links the implementation class. */
    fun <T : Any> registerFeature(type: Class<T>, feature: T) { features[type] = feature }
    fun <T : Any> feature(type: Class<T>): T? = type.cast(features[type])

    private val settings = ArrayList<SettingsEntry>()
    private val pages = ArrayList<ExtensionPage>()
    private val tabs = ArrayList<NavTab>()
    private val detail = ArrayList<DetailTab>()
    private val tmdb = ArrayList<TmdbAction>()
    private val playback = ArrayList<PlaybackListener>()
    private val playSources = ArrayList<() -> PlaySourcePreference?>()
    private val deepLinks = ArrayList<DeepLinkHandler>()
    private val starts = ArrayList<(android.content.Context) -> Unit>()
    private val doubanSources = ArrayList<DoubanDataSource>()
    private val overlays = ArrayList<RootOverlay>()
    val readingPositions = mutableListOf<() -> List<com.github.tvbox.osc.mobile.data.ReadingPosition>>()
    val episodeReaders = mutableMapOf<String, @Composable (com.github.tvbox.osc.mobile.data.EpisodeReading, (Int) -> Unit) -> Unit>()
    private val readers = mutableMapOf<String, ReaderContent>()
    private val workers = ArrayList<DownloadWorker>()

    fun settingsEntry(entry: SettingsEntry) { settings += entry }
    fun page(page: ExtensionPage) { pages += page }
    fun navTab(tab: NavTab) { tabs += tab }
    fun detailTab(tab: DetailTab) { detail += tab }
    fun tmdbAction(action: TmdbAction) { tmdb += action }
    fun playbackListener(listener: PlaybackListener) { playback += listener }
    fun playSource(provider: () -> PlaySourcePreference?) { playSources += provider }
    fun doubanDataSource(source: DoubanDataSource) { doubanSources += source }
    val doubanDataSource: DoubanDataSource? get() = doubanSources.firstOrNull()
    /** 登记根层常驻内容（见 [RootOverlay]） */
    fun rootOverlay(overlay: RootOverlay) { overlays += overlay }
    /** 登记本模块的下载能力（见 [DownloadWorker]） */
    fun registerReader(kind: String, content: ReaderContent) { readers[kind] = content }
    fun reader(kind: String): ReaderContent? = readers[kind]

    fun downloadWorker(worker: DownloadWorker) { workers += worker }
    /** 登记外部回调链接的处理（见 [DeepLinkHandler]） */
    fun deepLink(handler: DeepLinkHandler) { deepLinks += handler }

    /** 应用启动后回调一次，插件可在这里做开机自启之类的准备 */
    fun onAppStart(hook: (android.content.Context) -> Unit) { starts += hook }

    internal fun runAppStart(context: android.content.Context) {
        starts.forEach { hook -> runCatching { hook(context) } }
    }

    val settingsEntries: List<SettingsEntry> get() = settings.sortedBy { it.order }
    val navTabs: List<NavTab> get() = tabs.sortedBy { it.order }
    val detailTabs: List<DetailTab> get() = detail.sortedBy { it.order }
    val tmdbActions: List<TmdbAction> get() = tmdb.sortedBy { it.order }
    val playbackListeners: List<PlaybackListener> get() = playback.toList()
    val rootOverlays: List<RootOverlay> get() = overlays.sortedBy { it.order }
    val downloadWorkers: List<DownloadWorker> get() = workers.toList()

    fun page(id: String): ExtensionPage? = pages.firstOrNull { it.id == id }

    fun preferredPlaySource(): PlaySourcePreference? =
        playSources.firstNotNullOfOrNull { runCatching { it() }.getOrNull() }

    /** 把回调链接交给登记了同名 host 的扩展；没人处理返回 false */
    fun dispatchDeepLink(uri: android.net.Uri): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return deepLinks.filter { it.host.equals(host, ignoreCase = true) }.any { handler ->
            runCatching { handler.handle(uri) }
                .onFailure { android.util.Log.e("ExtensionRegistry", "deep link $host failed", it) }
                .getOrDefault(false)
        }
    }

    internal fun addAll(other: ExtensionRegistry) {
        features.putAll(other.features)
        settings += other.settings
        pages += other.pages
        tabs += other.tabs
        detail += other.detail
        tmdb += other.tmdb
        playback += other.playback
        playSources += other.playSources
        deepLinks += other.deepLinks
        starts += other.starts
        doubanSources += other.doubanSources
        overlays += other.overlays
        readingPositions.addAll(other.readingPositions)
        episodeReaders.putAll(other.episodeReaders)
        readers.putAll(other.readers)
        workers += other.workers
    }
}
