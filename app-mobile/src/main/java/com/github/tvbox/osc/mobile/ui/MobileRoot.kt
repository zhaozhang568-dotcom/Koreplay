@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui

import com.github.tvbox.osc.mobile.reading.data.site.SpecialKind
import com.github.tvbox.osc.mobile.reading.data.site.SpecialSources
import com.github.tvbox.osc.mobile.extension.ReadingPushes

import com.github.tvbox.osc.mobile.ui.player.rememberFullscreenRotation
import com.github.tvbox.osc.mobile.ui.adaptive.*
import com.github.tvbox.osc.mobile.ui.navigation.NavigationItem
import com.github.tvbox.osc.mobile.ui.navigation.SharedNavigationBar
import com.github.tvbox.osc.mobile.ui.player.GlobalPlayerRuntime
import com.github.tvbox.osc.mobile.ui.player.GlobalPlayerSession
import com.github.tvbox.osc.mobile.ui.player.GlobalTmdbInline
import com.github.tvbox.osc.mobile.ui.player.GlobalTmdbInlineRuntime
import com.github.tvbox.osc.mobile.ui.player.LocalGlobalTmdbInline
import com.github.tvbox.osc.mobile.ui.player.MiniPlayerBounds
import com.github.tvbox.osc.mobile.ui.player.MiniPlayerDefaultLongSide
import com.github.tvbox.osc.mobile.ui.player.MiniPlayerHost
import com.github.tvbox.osc.mobile.ui.player.MiniPlayerMaxLongSide
import com.github.tvbox.osc.mobile.ui.player.MiniPlayerMinLongSide
import com.github.tvbox.osc.mobile.ui.player.PipController
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.navigation.navigationBarHeight
import com.github.tvbox.osc.mobile.ui.theme.NavPosition
import com.github.tvbox.osc.mobile.ui.theme.NavLayout
import com.github.tvbox.osc.mobile.ui.theme.NavQuickAction
import com.github.tvbox.osc.mobile.ui.theme.NavMotion
import com.github.tvbox.osc.mobile.ui.theme.MotionSpeed
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.mobile.ui.theme.WithUiStyle
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbNavigationOverlay
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import com.github.tvbox.osc.mobile.ui.anim.AppMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Settings
import com.github.tvbox.osc.mobile.ui.detail.VideoDownloads
import com.github.tvbox.osc.mobile.ui.detail.downloadableEpisode
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.ui.tmdb.PortraitSheetArtwork
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbStyle2Sheet
import com.github.tvbox.osc.mobile.ui.tmdb.HistoryResume
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.EpisodeMeta
import com.github.tvbox.osc.mobile.data.DetailViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.HomeViewModel
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.isRecommendOnlySource
import com.github.tvbox.osc.mobile.data.isDoubanRecommendItem
import com.github.tvbox.osc.mobile.ui.detail.DetailScreen
import com.github.tvbox.osc.mobile.ui.glass.GlassSurface
import com.github.tvbox.osc.mobile.ui.home.HomeScreen
import com.github.tvbox.osc.mobile.ui.home.OpenSourceEnvelopeDialog
import com.github.tvbox.osc.mobile.ui.home.YingshicheFirstLetterPrefs
import com.github.tvbox.osc.mobile.ui.settings.ApiConfigScreen
import com.github.tvbox.osc.mobile.ui.settings.ApiPickerDialog
import com.github.tvbox.osc.mobile.ui.settings.AboutDialog
import com.github.tvbox.osc.mobile.ui.settings.LocalSettingsSearchLocation
import com.github.tvbox.osc.mobile.ui.settings.SettingsScreen
import com.github.tvbox.osc.mobile.ui.settings.SettingsSearchLocation
import com.github.tvbox.osc.mobile.ui.live.LiveConfigScreen
import com.github.tvbox.osc.mobile.ui.live.LiveScreen
import com.github.tvbox.osc.mobile.ui.theme.GlassBase
import androidx.compose.ui.platform.LocalConfiguration
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperBackground
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.theme.NavInactive
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbAutoScraper
import com.github.tvbox.osc.mobile.tmdb.TmdbNavAction
import com.github.tvbox.osc.mobile.tmdb.TmdbNavigator
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbConfigScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailViewModel
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbEditMatchSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbMatchFailedSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPersonScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPersonSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPreviewPlayback
import com.github.tvbox.osc.mobile.ui.tmdb.rememberPlayerPanelMetadata
import com.github.tvbox.osc.mobile.ui.tmdb.rememberPreviewIndices
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlaybackBinding
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbSeasonScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbSourceMatchScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbVodRef
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.ui.text.style.TextOverflow
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.plugins.vpm.VpmEvents
import com.github.tvbox.osc.mobile.plugins.vpm.VpmMenu
import com.github.tvbox.osc.mobile.plugins.vpm.VpmRuntime
import com.github.tvbox.osc.mobile.plugins.vpm.VpmUiBridge
import com.github.tvbox.osc.mobile.ui.detail.vpmActivity
import com.github.tvbox.osc.mobile.ui.detail.vpmLog
import org.json.JSONObject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * 底部/侧边导航的一项。本体自带的用伴生常量，扩展插件登记的 [NavTab] 包成 [extension]；
 * 按 [key] 比较，状态保存（rememberSaveable）也按 key。
 */
private class Tab private constructor(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
    val order: Int,
    val extension: com.github.tvbox.osc.mobile.extension.NavTab? = null,
) {
    override fun equals(other: Any?) = other is Tab && other.key == key
    override fun hashCode() = key.hashCode()

    companion object {
        val Home = Tab("home", "首页", Icons.Outlined.Home, Icons.Rounded.Home, 0)
        val Ai = Tab("ai", "AI", Icons.Outlined.SmartToy, Icons.Rounded.SmartToy, 20)
        val Emby = Tab("emby", "Emby", Icons.Outlined.PlayCircleOutline, Icons.Outlined.PlayCircleOutline, 25)
        val Music = Tab("music", "音乐", Icons.Outlined.MusicNote, Icons.Rounded.MusicNote, 27)
        val Channel = Tab("channel", "频道", Icons.Outlined.LiveTv, Icons.Rounded.LiveTv, 30)
        val ShortDrama = Tab("shortDrama", "短剧", Icons.Outlined.Movie, Icons.Rounded.Movie, 40)
        val BlindBox = Tab("blindBox", "盲盒", Icons.Outlined.CardGiftcard, Icons.Rounded.CardGiftcard, 45)
        /** 经典底栏「更多」伪入口：盲盒默认收在这里，不进 Tab.all */
        val More = Tab("__more", "更多", Icons.Rounded.MoreHoriz, Icons.Rounded.MoreHoriz, 99)
        val Settings = Tab("settings", "设置", Icons.Outlined.Settings, Icons.Rounded.Settings, 100)
        /** VPM「扩展」页标识：不进底栏、设置页也不单列入口，VPM 只从插件管理顶部「VPM 模块」进。 */
        val Extensions = Tab("vpmExtensions", "扩展", Icons.Rounded.Extension, Icons.Rounded.Extension, 50)
        private val builtins = listOf(Home, Emby, Music, Channel, ShortDrama, BlindBox, Settings) // AI 不进底栏，从设置/AI助手进；VPM 扩展也不进底栏，只从插件管理顶部进

        fun of(tab: com.github.tvbox.osc.mobile.extension.NavTab) =
            Tab("ext:" + tab.id, tab.label, tab.icon, tab.activeIcon, tab.order, tab)

        /** 本体自带 + 已装扩展的全部 tab，按 order 排 */
        val all: List<Tab> by lazy {
            (builtins + com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.navTabs.map(::of)).sortedBy { it.order }
        }
    }
}

internal enum class Page { Tabs, Detail, ApiList, LiveConfig, TmdbConfig, TmdbSourceMatch, Extension, SpecialSources, ThemeSetting, RfwTheme, NavigationSetting, DanmakuStyleSetting, PlaybackSetting, AiSubtitle, EpisodeRuleSetting, WallpaperSetting, Changelog, Sponsors, CacheManage, Downloads, LogSettings, BackupSync, WallpaperLibrary, NodeWebview, Search, Favorite, History, SourceFolder }

private data class SettingsSearchNavigation(
    val page: Page,
    val location: SettingsSearchLocation,
    val extensionId: String? = null,
)

/** TMDB 页面栈：Detail 可叠加 Person/Season/新 Detail */
internal sealed interface TmdbRoute {
    data class Detail(
        val tmdbId: Int,
        val isMovie: Boolean,
        val vodRef: TmdbVodRef?,
        val historyResume: HistoryResume? = null,
    ) : TmdbRoute

    data class Person(val personId: Int) : TmdbRoute
    data class Season(val tvId: Int, val seasonNumber: Int, val tvName: String?) : TmdbRoute
}

internal enum class FavoriteTmdbRoute {
    /** 直接进入普通 VOD 详情页 */
    OpenVod,
    /** 走 TmdbNavigator.resolve（已保存匹配秒开，未保存则按片名自动匹配） */
    Resolve,
    /** 推送视频尚未匹配且仍是默认占位标题：直接弹手动搜索 TMDB / 直接播放 */
    PromptPushSearch,
}

internal fun favoriteTmdbRoute(
    item: VodItem,
    tmdbConfigured: Boolean,
    integrationEnabled: Boolean,
    sourceMatchEnabled: Boolean,
    isPushSource: Boolean,
    hasSavedMatch: Boolean = false,
    allowMatchPrompt: Boolean = true,
): FavoriteTmdbRoute {
    if (!tmdbConfigured || !integrationEnabled || !sourceMatchEnabled) return FavoriteTmdbRoute.OpenVod
    if (item.id.isBlank() || item.id.contains("msearch:")) return FavoriteTmdbRoute.OpenVod
    if (!isPushSource) return FavoriteTmdbRoute.Resolve
    if (hasSavedMatch) return FavoriteTmdbRoute.Resolve
    if (!com.github.tvbox.osc.mobile.data.isGenericPushTitle(item.name)) return FavoriteTmdbRoute.Resolve
    return if (allowMatchPrompt) FavoriteTmdbRoute.PromptPushSearch else FavoriteTmdbRoute.OpenVod
}

internal fun shouldResolveFavoriteTmdb(
    item: VodItem,
    tmdbConfigured: Boolean,
    integrationEnabled: Boolean,
    sourceMatchEnabled: Boolean,
    isPushSource: Boolean,
): Boolean = favoriteTmdbRoute(
    item = item,
    tmdbConfigured = tmdbConfigured,
    integrationEnabled = integrationEnabled,
    sourceMatchEnabled = sourceMatchEnabled,
    isPushSource = isPushSource,
    hasSavedMatch = false,
    allowMatchPrompt = false,
) == FavoriteTmdbRoute.Resolve

internal suspend fun HistoryItem.inlineResumeRoute(item: VodItem): TmdbRoute.Detail? {
    if (!TmdbStore.inlinePlaybackActive || item.id.isBlank() || item.id.contains("msearch:")) return null
    if (historyApi != RoomDataManger.currentHistoryApi()) return null
    val source = com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey) ?: return null
    val isPushSource = source.isPush || source.key == "push_fallback"
    if (isPushSource && TmdbStore.getSavedMatch(item.sourceKey, item.id) == null) return null
    val match = TmdbNavigator.resolve(item.name, item.sourceKey, item.id) as? TmdbNavAction.OpenTmdb ?: return null
    return TmdbRoute.Detail(
        match.tmdbId, match.isMovie, TmdbVodRef(item.sourceKey, item.id, item.name, item.pic),
        historyResume = HistoryResume(historyApi,
            com.github.tvbox.osc.mobile.data.PlaybackHistory.read(historyApi, item.sourceKey, item.id) ?: vodInfo
        ),
    )
}

@Composable
fun MobileRoot() {
    val hazeState = rememberHazeState()
    val context = LocalContext.current
    // TV 版去掉跨区域小屏播放：电视上离开详情页直接结束播放，不再缩成小窗；手机端保持原开关。
    val crossAreaMiniEnabled = PlaybackPrefs.crossAreaMini &&
        !com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val activity = remember(context) { context.findActivity() }
    // 保活首次播放弹通知权限请求需要当前 Activity（调用方只有 applicationContext）
    DisposableEffect(activity) {
        com.github.tvbox.osc.mobile.data.keepalive.KeepAlive.bindActivity(activity)
        onDispose {
            com.github.tvbox.osc.mobile.data.keepalive.KeepAlive.unbindActivity(activity)
        }
    }
    val globalPlayer = remember { GlobalPlayerSession(context) }
    val tmdbInline = remember { GlobalTmdbInline(context) }
    // null = still at the default bottom-right rest position; once the user
    // drags the mini player this stores its absolute top-left position in px.
    var miniPosition by remember { mutableStateOf<Offset?>(null) }
    var miniPortrait by remember { mutableStateOf(false) }
    // null = 208dp default; a drag on the corner stores the long side in px.
    var miniLongSidePx by remember { mutableStateOf<Float?>(null) }
    val marketState = (activity as? MainActivity)?.pluginMarketState?.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val backupActions = com.github.tvbox.osc.mobile.ui.settings.rememberBackupActions()
    val navigationConfig = LocalThemeConfig.current.navigation

    // ---- VPM（无模块时全部为空/关闭，界面与原来一致）----
    var vpmModuleRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val listener = runCatching {
            VpmRuntime.addModuleListener { vpmModuleRevision++ }
        }.onFailure { vpmLog("addModuleListener failed", it) }.getOrNull()
        onDispose { runCatching { listener?.close() } }
    }
    val vpmDefaultHomeId by VpmRuntime.defaultHomeId.collectAsStateWithLifecycle()
    // 桌面「原始首页」一次性跳过皮肤：每个默认首页只消费一次。
    var vpmOriginalHomeOnce by remember(vpmDefaultHomeId) {
        mutableStateOf(
            runCatching { VpmRuntime.consumeOriginalHomeOnce() }
                .onFailure { vpmLog("consumeOriginalHomeOnce failed", it) }
                .getOrDefault(false),
        )
    }
    var vpmSkinFailed by remember(vpmDefaultHomeId, vpmModuleRevision) { mutableStateOf(false) }
    val vpmModuleTabs = remember(vpmModuleRevision) {
        runCatching { VpmRuntime.moduleTabs() }
            .onFailure { vpmLog("moduleTabs failed", it) }
            .getOrDefault(emptyList())
    }
    // VPM 不占底栏、设置页也不单列入口；只从插件管理顶部「VPM 模块」进（MainActivity.openVpmModules）。
    val vpmTabEntries: List<Tab> = emptyList()
    var showVpmEntries by remember { mutableStateOf(false) }
    var vpmLongPressTarget by remember {
        mutableStateOf<Pair<VodItem, List<VpmMenu>>?>(null)
    }

    var page by remember { mutableStateOf(Page.Tabs) }
    var settingsSearchNavigation by remember { mutableStateOf<SettingsSearchNavigation?>(null) }
    // 每页的 rememberSaveable 状态（列表滚动位置等）：切换 page 后是否保留记忆。
    // 页面用 when(page) 手写栈，返回上一级时 composable 会离开组合再重建，
    // 没有这个 holder 的话上一页的 rememberLazyListState / rememberScrollState 全部丢失、回到顶部。
    val pageStateHolder = rememberSaveableStateHolder()
    // Tab 切换（首页/推荐/设置…）同理：切走再切回要保留该 tab 的滚动位置
    val tabStateHolder = rememberSaveableStateHolder()
    // 扩展 tab 可以要求启动时直接进入
    val startupNavigationKey = remember {
        val requested = if (navigationConfig.enabled) navigationConfig.startupKey else ""
        if (requested == "last") Hawk.get<String>("navigationLastTab", "home") else requested
    }
    var startupNavigationResolved by remember { mutableStateOf(startupNavigationKey.isEmpty()) }
    var tab by remember {
        // 特殊源需等待当前接口加载完成，再由下方的启动导航逻辑决定是否进入。
        val preferred = Tab.all.firstOrNull { entry ->
            entry.key == startupNavigationKey && entry.key !in navigationConfig.hidden &&
                SpecialKind.entries.none { it.tabKey == entry.key } &&
                runCatching { entry.extension?.visible() ?: true }.getOrDefault(false)
        }
        mutableStateOf(
            preferred ?: Tab.all.firstOrNull { t ->
                (!navigationConfig.enabled || t.key !in navigationConfig.hidden) &&
                    runCatching { t.extension?.let { it.visible() && it.openAtStartup() } == true }.getOrDefault(false)
            } ?: Tab.Home,
        )
    }
    LaunchedEffect(tab.key) { Hawk.put("navigationLastTab", tab.key) }
    // 扩展登记的整页（设置项打开的配置页等）
    var extensionPage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(page, extensionPage) {
        val target = settingsSearchNavigation
        if (target != null && (target.page != page || target.extensionId != null && target.extensionId != extensionPage)) {
            settingsSearchNavigation = null
        }
    }
    fun settingsParent(parent: Page): Page =
        if (settingsSearchNavigation?.page == page) Page.Tabs else parent
    var liveFullscreen by remember { mutableStateOf(false) }
    /** 首页主题打开了二级分类页：这时不显示底部导航 */
    var homeSubPage by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    // 影视车首次使用欢迎信：首次安装使用时在首页弹一次，弹出即记为已看，
    // 看完关掉或阅后即焚后都不再弹出（不是每次进入都弹）
    var showFirstLetter by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab == Tab.Home && YingshicheFirstLetterPrefs.shouldAutoShow()) {
            kotlinx.coroutines.delay(450)
            if (tab == Tab.Home && YingshicheFirstLetterPrefs.shouldAutoShow()) {
                YingshicheFirstLetterPrefs.markShown()
                showFirstLetter = true
            }
        }
    }
    var showApiPicker by remember { mutableStateOf(false) }
    var showPush by rememberSaveable { mutableStateOf(false) }
    var pendingLocalVideo by rememberSaveable { mutableStateOf<String?>(null) }
    // NodeJS：配置页 + 内置 WebView（配置中心）
    var nodeWebviewUrl by remember { mutableStateOf<String?>(null) }
    var nodeWebviewTitle by remember { mutableStateOf<String?>(null) }
    var detailItem by remember { mutableStateOf<VodItem?>(null) }
    // 详情页的来路：从搜索结果/收藏/历史点进去的，返回时回那一页
    var detailOrigin by remember { mutableStateOf(Page.Tabs) }
    // 配置中心 WebView 的来路
    var webviewOrigin by remember { mutableStateOf(Page.Tabs) }
    // 页面切换方向：TMDB↔详情等跳转的进/退场与 Page 序号无关，显式记录
    var navForward by remember { mutableStateOf(true) }

    // TMDB 导航栈与弹窗：栈非空时作为全屏覆盖层盖在当前页上面，
    // 不切换 page —— 播放详情页的 PlayerSession 不会被销毁，返回继续播
    var tmdbStack by remember { mutableStateOf<List<TmdbRoute>>(emptyList()) }
    LaunchedEffect(tmdbInline.started, tmdbInline.session, tmdbInline.owner?.binding) {
        if (tmdbInline.started && tmdbInline.owner != null) {
            tmdbInline.returnStack = tmdbStack
        }
    }
    // 如果站源详情随后重新起播，同样保持全局只有一个视频：替换 TMDB 内联会话。
    LaunchedEffect(
        globalPlayer.session,
        globalPlayer.session?.userStartedPlayback,
        globalPlayer.session?.playState,
        globalPlayer.session?.title,
        tmdbInline.started,
    ) {
        if (globalPlayer.isActiveForMini() && tmdbInline.started) {
            tmdbInline.close()
        }
    }
    // 关闭「跨区域小窗」时：内联页还在前台就恢复完整内联播放器；
    // 已离开 TMDB 页则按原行为结束这个会话并释放。
    LaunchedEffect(
        crossAreaMiniEnabled,
        tmdbInline.session,
        tmdbInline.owner?.binding,
        tmdbInline.showInline,
        tmdbStack,
    ) {
        if (!crossAreaMiniEnabled && tmdbInline.session != null) {
            val top = tmdbStack.lastOrNull() as? TmdbRoute.Detail
            val ownerBinding = tmdbInline.owner?.binding
            val ownerOnTop = top != null && ownerBinding != null &&
                TmdbPlaybackBinding.from(top.tmdbId, top.isMovie, top.vodRef) == ownerBinding
            if (ownerOnTop) {
                tmdbInline.showInline = true
            } else {
                tmdbInline.close()
            }
        }
    }
    // 播放器「剧情」侧边面板（tmdbId, isMovie, title）+ 两段式关闭动画
    var tmdbPlotPanel by remember { mutableStateOf<Triple<Int, Boolean, String>?>(null) }
    var tmdbPlotVisible by remember { mutableStateOf(false) }
    var tmdbMatchLoading by remember { mutableStateOf<String?>(null) }
    var tmdbMatchFailed by remember { mutableStateOf<TmdbNavAction.MatchFailed?>(null) }
    var tmdbMatchFailedIsPushPrompt by remember { mutableStateOf(false) }
    var tmdbPendingItem by remember { mutableStateOf<VodItem?>(null) }
    var tmdbNetworkError by remember { mutableStateOf<TmdbNavAction.NetworkError?>(null) }
    var tmdbEditMatchFor by remember { mutableStateOf<TmdbRoute.Detail?>(null) }
    var favoriteTmdbTarget by remember { mutableStateOf<com.github.tvbox.osc.mobile.data.FavoriteItem?>(null) }
    var personSheet by remember { mutableStateOf<Pair<Int, String?>?>(null) }
    // 简介超链接的分类页：站源 + 链接
    var vodLinkCategory by remember { mutableStateOf<Pair<String, com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan>?>(null) }
    // 从链接列表点进详情：详情盖在列表上，返回先回列表，不退到首页
    var vodLinkUnderDetail by remember { mutableStateOf(false) }
    // 文件夹浏览页（搜索结果里的文件夹等）：返回时回到来的那页
    var browseOrigin by remember { mutableStateOf(Page.Search) }

    val enterDetail: () -> Unit = {
        if (page != Page.Detail) detailOrigin = page
        // 进入站源详情播放时，替换掉可能仍在播放的 TMDB 内联小窗。
        if (tmdbInline.session != null) tmdbInline.close()
        globalPlayer.prepareOwner(detailItem)
        navForward = true
        page = Page.Detail
    }

    val enterWebview: (String, String?) -> Unit = { url, title ->
        if (page != Page.NodeWebview) webviewOrigin = page
        nodeWebviewUrl = url
        nodeWebviewTitle = title
        navForward = true
        page = Page.NodeWebview
    }

    val homeVm: HomeViewModel = viewModel()
    val homeState by homeVm.state.collectAsStateWithLifecycle()
    // 首页的提示（刷新失败、站源扩展动作的 msg 等）：之前没人接，提示一直发不出来
    val homeActionMessage by homeVm.actionMessage.collectAsStateWithLifecycle()
    LaunchedEffect(homeActionMessage) {
        homeActionMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            homeVm.clearActionMessage()
        }
    }
    val configurationReady by homeVm.configurationReady.collectAsStateWithLifecycle()
    // VPM：目录加载态与 site/config 事件（跳过首帧，只报变化）。
    LaunchedEffect(configurationReady) {
        VpmUiBridge.setCatalogLoading(!configurationReady)
    }
    var vpmLastSite by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(homeState.sourceKey) {
        val last = vpmLastSite
        vpmLastSite = homeState.sourceKey
        if (last != null && last != homeState.sourceKey) VpmEvents.emit("site")
    }
    var vpmLastConfigReady by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(configurationReady) {
        val last = vpmLastConfigReady
        vpmLastConfigReady = configurationReady
        if (last == false && configurationReady) VpmEvents.emit("config")
    }
    // 缓存：内存吃紧时放掉内存层、轮播素材预读；首页起来后再做每天一次的维护
    LaunchedEffect(Unit) {
        com.github.tvbox.osc.mobile.cache.CacheCenter.install(context)
        kotlinx.coroutines.delay(20_000)
        runCatching { com.github.tvbox.osc.mobile.cache.CacheCenter.maintainIfDue(context) }
    }
    val detailVm: DetailViewModel = viewModel()
    val detailState by detailVm.state.collectAsStateWithLifecycle()
    val openingItem by detailVm.openingItem.collectAsStateWithLifecycle()
    val leaveDetail: () -> Unit = {
        val keepMini = crossAreaMiniEnabled && globalPlayer.isActiveForMini()
        navForward = false
        detailVm.close(keepPlayback = keepMini)
        if (!keepMini) globalPlayer.close()
        vodLinkUnderDetail = false
        page = detailOrigin
        detailOrigin = Page.Tabs
    }
    DisposableEffect(globalPlayer, tmdbInline, detailVm) {
        tmdbInline.onStarted = {
            globalPlayer.close()
            detailVm.clearInlinePlay()
        }
        onDispose {
            tmdbInline.onStarted = null
            globalPlayer.close()
            tmdbInline.close()
        }
    }
    LaunchedEffect(crossAreaMiniEnabled, page, globalPlayer.session) {
        if (!crossAreaMiniEnabled && page != Page.Detail && globalPlayer.session != null) {
            globalPlayer.close()
            detailVm.close(keepPlayback = false)
        }
    }
    globalPlayer.session?.let { playbackSession ->
        GlobalPlayerRuntime(
            session = playbackSession,
            detailVm = detailVm,
            context = context,
            ownerKey = globalPlayer.ownerKey,
            holder = globalPlayer,
        )
    }
    tmdbInline.session?.let { tmdbSession ->
        GlobalTmdbInlineRuntime(
            session = tmdbSession,
            context = context,
            holder = tmdbInline,
        )
    }
    val apiVm: ApiConfigViewModel = viewModel()
    val apiLines by apiVm.lines.collectAsStateWithLifecycle()
    val activeApiUrl by apiVm.activeUrl.collectAsStateWithLifecycle()
    val nodeState by com.github.tvbox.osc.mobile.node.NodeJsSpiderService.state.collectAsStateWithLifecycle()
    val dramaSourceRevision by com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository.sourceRevision.collectAsStateWithLifecycle()
    var sourceCatalogRevision by remember { mutableIntStateOf(0) }
    // 分类标记来自接口，也可由用户手动归类；无合格站源时不占主导航位置。
    val specialRevision by SpecialSources.revision.collectAsStateWithLifecycle()
    val readingPushRevision by ReadingPushes.revision.collectAsStateWithLifecycle()
    val readingRevision = specialRevision + readingPushRevision
    val (specialSites, specialCatalog) = remember(
        homeState.sites, homeState.phase, configurationReady, activeApiUrl, nodeState,
        dramaSourceRevision, readingRevision, sourceCatalogRevision,
    ) {
        val sites = com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository.allSources()
        sites to SpecialSources.catalog(sites)
    }
    val searchVm: com.github.tvbox.osc.mobile.data.SearchViewModel = viewModel()
    val libraryVm: com.github.tvbox.osc.mobile.data.LibraryViewModel = viewModel()
    LaunchedEffect(activeApiUrl) { libraryVm.loadHistory(activeApiUrl.trim()) }
    val vodLinkVm: com.github.tvbox.osc.mobile.data.VodLinkCategoryViewModel = viewModel()
    val vodLinkState by vodLinkVm.state.collectAsStateWithLifecycle()
    val browseVm: com.github.tvbox.osc.mobile.data.FolderBrowseViewModel = viewModel()
    val browseState by browseVm.state.collectAsStateWithLifecycle()

    val navigationItems = (Tab.all + vpmTabEntries).map { entry ->
        val missing = !SpecialSources.hasSource(entry.key, specialCatalog)
        val available = !missing && runCatching { entry.extension?.visible() ?: true }.getOrDefault(false)
        NavigationItem(entry.key, entry.label, entry.icon, entry.activeIcon, available, when {
            available -> null
            missing -> "请在「特殊源归类」中添加${entry.label}源"
            else -> "请先启用对应插件功能"
        })
    } + com.github.tvbox.osc.mobile.ui.navigation.libraryNavigationItems()
    val availableTabs = (Tab.all + vpmTabEntries).filter { tabEntry ->
        navigationItems.any { it.key == tabEntry.key && it.available } &&
            (!navigationConfig.enabled || tabEntry.key !in navigationConfig.hidden)
    }
    LaunchedEffect(configurationReady, navigationItems.map { it.key to it.available }) {
        if (configurationReady && !startupNavigationResolved) {
            startupNavigationResolved = true
            navigationItems.firstOrNull { it.action == null && it.key == startupNavigationKey && it.available && it.key !in navigationConfig.hidden }
                ?.let { item -> availableTabs.firstOrNull { it.key == item.key }?.let { tab = it } }
        }
    }
    LaunchedEffect(navigationItems.map { it.key to it.available }, navigationConfig.hidden, navigationConfig.enabled, tab.key) {
        val tvWhitelist = com.github.tvbox.osc.mobile.ui.tv.TvMode.isTv(context) &&
            tab.key in setOf("home", "channel", "shortDrama", "settings", "ext:audio.main")
        if (!tvWhitelist && tab != Tab.Ai && (navigationItems.none { it.key == tab.key && it.available } ||
            navigationConfig.enabled && tab.key in navigationConfig.hidden)) tab = Tab.Home
    }

    LaunchedEffect(Unit) {
        if (activity != null) homeVm.load(activity)
    }

    // 扩展插件的开机回调（比如 Node.js 项目的「开软件自启」）
    LaunchedEffect(Unit) {
        runCatching { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.runAppStart(context) }
    }

    // 其它应用通过“打开方式”把 .py/.js 交给 Koreplay 时，直接进入
    // 自定义站源聚合导入流程，不要求用户先手动打开接口配置页。
    LaunchedEffect(activity) {
        val host = activity ?: return@LaunchedEffect
        MainActivity.externalScriptUris.collect { uris ->
            page = Page.ApiList
            apiVm.importLocalScripts(host, uris) { count ->
                if (count > 0) homeVm.load(host)
                Toast.makeText(
                    context,
                    if (count > 0) "已快速添加 $count 个自定义站源" else "未找到可导入的 .py/.js 文件",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    // node 源推来的 openInternalWebview：配置中心里的「通用配置/弹幕服务」会再推一次，
    // 已经在 WebView 页时原地跳转，不能吞掉。
    LaunchedEffect(Unit) {
        com.github.tvbox.osc.mobile.node.NodeUiEvents.webviewRequests.collect { url ->
            if (page == Page.NodeWebview) {
                if (nodeWebviewUrl != url) {
                    nodeWebviewUrl = url
                    nodeWebviewTitle = null
                }
            } else {
                enterWebview(url, null)
            }
        }
    }

    // node 站点合并完成：刷新首页源列表并切到第一个 node 源
    LaunchedEffect(Unit) {
        com.github.tvbox.osc.mobile.node.NodeUiEvents.sitesMerged.collect {
            homeVm.onNodeSitesMerged()
            sourceCatalogRevision++
        }
    }

    DisposableEffect(activity, detailVm) {
        val host = activity as? MainActivity
        val handler: () -> Boolean = {
            when {
                detailVm.cancelOpening() -> true
                page == Page.Detail -> {
                    leaveDetail()
                    true
                }
                else -> false
            }
        }
        host?.onSpiderFinish = handler
        onDispose {
            host?.let { if (it.onSpiderFinish === handler) it.onSpiderFinish = null }
            detailVm.cancelOpening()
        }
    }

    // 用户离开详情页/换 tab/换源时，取消进行中的详情请求（防止迟到回包自动起播）。
    // 秒进流程下「进详情页」也改 page，不能跟着取消，只在不在详情页时取消。
    LaunchedEffect(page, tab, homeState.sourceKey, homeState.selectedTypeId) {
        if (page != Page.Detail) detailVm.cancelOpening()
    }

    // 搜索只在搜索页跑：进详情/离开就暂停，回来续跑
    LaunchedEffect(page) {
        if (page == Page.Search) searchVm.resumeSearch() else searchVm.pauseSearch()
    }

    // 自动刮削：列表数据到齐后后台匹配（并发 2、间隔 300ms，见 TmdbAutoScraper）
    LaunchedEffect(
        homeState.sourceKey, homeState.selectedTypeId, homeState.selectedFilters,
        homeState.page, homeState.items,
    ) {
        if (homeState.items.isEmpty()) return@LaunchedEffect
        val searchOnlySource = com.github.tvbox.osc.api.ApiConfig.get()
            .getSource(homeState.sourceKey)?.indexs == 1
        TmdbAutoScraper.scrapeList(
            sourceKey = homeState.sourceKey.ifEmpty { null },
            sessionKey = "${homeState.sourceKey}|${homeState.selectedTypeId}|${homeState.selectedFilters}|${homeState.page}",
            items = homeState.items.map {
                Triple(
                    it.id,
                    it.name,
                    it.action == null && !it.isFolder && !it.id.contains("msearch:") && !searchOnlySource,
                )
            },
        )
    }

    val openVodDetail: (VodItem) -> Unit = { item ->
        // 进详情先让搜索让路，详情才有车道
        searchVm.pauseSearch()
        // 秒进：立刻进详情页（页面自身显示加载态），数据到了再填
        detailItem = item
        enterDetail()
        detailVm.open(
            item,
            detailVm.sourceNameOf(item.sourceKey),
            onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
        )
    }

    fun openPlaybackItem(item: VodItem) {
        tmdbStack = emptyList()
        tmdbPlotPanel = null
        vodLinkCategory = null
        showApiPicker = false
        searchVm.pauseSearch()
        detailItem = item
        enterDetail()
        detailVm.open(
            item, detailVm.sourceNameOf(item.sourceKey), onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
            requestedAutoplay = true,
        )
    }

    // 输入链接后自动交给当前接口的推送解析器，没有解析器时使用内置播放。
    fun playPush(content: String, customName: String = "") {
        val value = content.trim()
        if (value.isEmpty()) {
            Toast.makeText(context, "请输入播放链接或分享内容", Toast.LENGTH_SHORT).show()
            return
        }
        if (!configurationReady) {
            MainActivity.enqueuePush(value)
            Toast.makeText(context, "正在加载线路，完成后继续推送", Toast.LENGTH_SHORT).show()
            return
        }
        openPlaybackItem(VodItem(
            id = value,
            name = customName.trim().ifBlank { com.github.tvbox.osc.mobile.data.DEFAULT_PUSH_TITLE },
            pic = "", note = "", year = 0,
            type = "", area = "", sourceKey = com.github.tvbox.osc.api.ApiConfig.get().pushSourceBean.key, tag = "",
        ))
    }

    // 注册在弹窗之外，系统文件选择器返回/Activity 重建后仍能收到结果。
    val localVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingLocalVideo = uri.toString()
    }
    // 关闭弹窗即取消读取；保存 URI 让系统重建 Activity 后能继续打开文件。
    LaunchedEffect(pendingLocalVideo) {
        val uri = pendingLocalVideo ?: return@LaunchedEffect
        val item = try {
            withContext(Dispatchers.IO) {
                com.github.tvbox.osc.mobile.data.push.localVideoItem(context, android.net.Uri.parse(uri))
            }
        } catch (error: java.io.IOException) {
            if (pendingLocalVideo != uri) return@LaunchedEffect
            pendingLocalVideo = null
            Toast.makeText(context, error.message ?: "无法打开视频，请重新选择文件", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        if (pendingLocalVideo != uri) return@LaunchedEffect
        pendingLocalVideo = null
        showPush = false
        // 本地文件始终直接播放，不依赖接口加载或远端推送解析器。
        openPlaybackItem(item)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestPlayPush by rememberUpdatedState<(String) -> Unit>({ playPush(it) })
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            MainActivity.pendingPush.filterNotNull().collectLatest { request ->
                // 冷启动先加载线路，避免先用内置源吃掉应由网盘推送源解析的分享。
                snapshotFlow { configurationReady }.first { it }
                latestPlayPush(request.content)
                MainActivity.consumePush(request)
            }
        }
    }

    // TV 扫码推送：手机扫电视推送码发来的接口/直播/视频/壳子弹幕/LogVar，在这里落到现有流程
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            com.github.tvbox.osc.mobile.ui.tv.TvPushBus.pending.filterNotNull().collectLatest { request ->
                when (request.type) {
                    "api" -> {
                        val act = activity
                        if (act != null) {
                            apiVm.save(
                                null,
                                request.name.ifBlank { "扫码推送接口" },
                                request.content,
                                act,
                            ) {
                                homeVm.load(act, force = true)
                                Toast.makeText(context, "已切换到推送的接口，正在刷新首页", Toast.LENGTH_SHORT).show()
                            }
                            page = Page.Tabs
                            tab = Tab.Home
                        }
                    }
                    "live" -> {
                        val store = com.github.tvbox.osc.mobile.data.live.LiveConfigStore
                        val existing = store.configs.value.firstOrNull { it.url == request.content }
                        val entry = existing ?: com.github.tvbox.osc.mobile.data.live.LiveConfigEntry(
                            id = "push:" + request.content,
                            name = request.name.ifBlank { store.defaultName(request.content) },
                            url = request.content,
                        )
                        if (existing == null) store.upsert(entry)
                        store.setCurrent(entry.id)
                        page = Page.Tabs
                        tab = Tab.Channel
                        Toast.makeText(context, "已登记推送的直播源", Toast.LENGTH_SHORT).show()
                    }
                    "danmaku", "danmaku_shell" -> {
                        com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig
                            .danmakuShellBaseFilled = request.content
                        Toast.makeText(context, "已保存推送的壳子弹幕地址", Toast.LENGTH_SHORT).show()
                    }
                    "danmaku_logvar" -> {
                        val ok = com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig
                            .savePushedLogvar(request.name, request.content)
                        Toast.makeText(
                            context,
                            if (ok) "已保存推送的 LogVar 地址" else "推送的 LogVar 地址无效，未保存",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    else -> {
                        page = Page.Tabs
                        latestPlayPush(request.content)
                    }
                }
                com.github.tvbox.osc.mobile.ui.tv.TvPushBus.consume(request)
            }
        }
    }

    fun openLibraryDetail(item: VodItem, resume: HistoryResume?) {
        detailItem = item
        enterDetail()
        detailVm.open(
            item, detailVm.sourceNameOf(item.sourceKey), onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
            resumeFlag = resume?.flag,
            resumeIndex = resume?.index ?: -1,
            requestedAutoplay = if (resume != null) true else null,
        )
    }

    // Opening is owned by the library page; a second tap replaces an outstanding lookup.
    var libraryRequest by remember { mutableStateOf<Pair<VodItem, HistoryItem?>?>(null) }
    fun openLibraryItem(item: VodItem, history: HistoryItem? = null) {
        if (history != null && history.historyApi != RoomDataManger.currentHistoryApi()) return
        val source = com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey)
        if (item.sourceKey.isNotEmpty() && source == null) {
            libraryRequest = null
            navForward = true
            searchVm.onInput(item.name)
            searchVm.search(item.name)
            page = Page.Search
            return
        }
        libraryRequest = item to history
    }

    LaunchedEffect(libraryRequest, page, activeApiUrl) {
        val (item, history) = libraryRequest ?: return@LaunchedEffect
        val origin = if (history == null) Page.Favorite else Page.History
        fun stillOnEntry() = page == origin && (history == null || history.historyApi == RoomDataManger.currentHistoryApi())
        if (stillOnEntry()) {
            val fixed = if (item.id.isBlank() && item.name.isNotBlank()) {
                val id = kotlinx.coroutines.withTimeoutOrNull(15_000) {
                    searchVm.quickSearch(item.name, item.sourceKey).firstOrNull()?.id
                }
                if (id.isNullOrBlank()) item else item.copy(id = id)
            } else item
            if (history != null) {
                val route = if (stillOnEntry()) history.inlineResumeRoute(fixed) else null
                ensureActive()
                if (stillOnEntry()) {
                    if (route == null) {
                        openLibraryDetail(fixed, HistoryResume(history.historyApi, history.vodInfo))
                    } else {
                        navForward = true
                        tmdbStack = tmdbStack + route
                    }
                }
            } else if (stillOnEntry()) {
                val source = com.github.tvbox.osc.api.ApiConfig.get().getSource(fixed.sourceKey)
                val isPushSource = source == null || source.isPush || source.key == "push_fallback"
                val hasSavedMatch = TmdbStore.getSavedMatch(fixed.sourceKey, fixed.id) != null
                val allowMatchPrompt = !TmdbStore.silentSkipEnabled && TmdbStore.isSourceMatchPromptEnabled(fixed.sourceKey)
                when (
                    favoriteTmdbRoute(
                        item = fixed,
                        tmdbConfigured = TmdbApi.isConfigured,
                        integrationEnabled = TmdbStore.integrationEnabled,
                        sourceMatchEnabled = TmdbStore.isSourceMatchEnabled(fixed.sourceKey),
                        isPushSource = isPushSource,
                        hasSavedMatch = hasSavedMatch,
                        allowMatchPrompt = allowMatchPrompt,
                    )
                ) {
                    FavoriteTmdbRoute.OpenVod -> openLibraryDetail(fixed, null)
                    FavoriteTmdbRoute.PromptPushSearch -> {
                        tmdbPendingItem = fixed
                        tmdbMatchFailedIsPushPrompt = true
                        tmdbMatchFailed = TmdbNavAction.MatchFailed(fixed.name, fixed.sourceKey)
                    }
                    FavoriteTmdbRoute.Resolve -> {
                        tmdbPendingItem = fixed
                        val action = try {
                            tmdbMatchLoading = fixed.name
                            TmdbNavigator.resolve(fixed.name, fixed.sourceKey, fixed.id)
                        } finally {
                            tmdbMatchLoading = null
                        }
                        ensureActive()
                        if (stillOnEntry()) {
                            when (action) {
                                is TmdbNavAction.OpenVod -> openLibraryDetail(fixed, null)
                                is TmdbNavAction.OpenTmdb -> {
                                    val saved = TmdbStore.getSavedMatch(fixed.sourceKey, fixed.id)
                                    if (saved != null) {
                                        libraryVm.syncFavoriteFromTmdbMatch(fixed.sourceKey, fixed.id, saved)
                                    }
                                    val (mergedName, mergedPic) = if (saved != null) {
                                        com.github.tvbox.osc.mobile.data.mergeFavoriteTmdbMetadata(
                                            currentName = fixed.name,
                                            currentPic = fixed.pic,
                                            tmdbTitle = saved.title,
                                            tmdbPosterUrl = TmdbApi.getImageUrl(saved.posterPath, "w500"),
                                        )
                                    } else {
                                        fixed.name to fixed.pic
                                    }
                                    val vodRef = TmdbVodRef(fixed.sourceKey, fixed.id, mergedName, mergedPic)
                                    navForward = true
                                    tmdbStack = tmdbStack + TmdbRoute.Detail(action.tmdbId, action.isMovie, vodRef)
                                }
                                is TmdbNavAction.MatchFailed -> {
                                    tmdbMatchFailedIsPushPrompt = false
                                    tmdbMatchFailed = action
                                }
                                is TmdbNavAction.NetworkError -> tmdbNetworkError = action
                            }
                        }
                    }
                }
            }
        }
        libraryRequest = null
    }

    val openTmdbDetail: (Int, Boolean, TmdbVodRef?) -> Unit = { tmdbId, isMovie, vodRef ->
        navForward = true
        tmdbStack = tmdbStack + TmdbRoute.Detail(tmdbId, isMovie, vodRef)
    }

    // 绑定站源快搜多结果选择弹窗
    var boundSearchResults by remember { mutableStateOf<List<VodItem>?>(null) }
    var boundSearchTitle by remember { mutableStateOf("") }
    var boundSearchSourceName by remember { mutableStateOf("") }
    var boundSearchMeta by remember { mutableStateOf<TmdbPlayMeta?>(null) }

    /** 播放选中的绑定源结果：跳该源 VOD 详情页 */
    val playBoundResult: (VodItem, TmdbPlayMeta) -> Unit = { item, meta ->
        detailItem = item
        tmdbStack = emptyList()
        enterDetail()
        detailVm.openWithTmdb(
            item,
            detailVm.sourceNameOf(item.sourceKey),
            meta,
            onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
        )
    }

    /** 退一级 TMDB 栈；栈退空后覆盖层整体滑出，露出原页面（播放状态保持） */
    val popTmdb: () -> Unit = {
        navForward = false
        tmdbStack = tmdbStack.dropLast(1)
    }

    /** 长按卡片快搜：带片名直接进搜索页开搜 */
    val openQuickSearch: (VodItem) -> Unit = { item ->
        if (item.name.isNotBlank()) {
            searchVm.onInput(item.name)
            searchVm.search(item.name)
            navForward = true
            page = Page.Search
        }
    }

    /**
     * 长按菜单：有 VPM menus("vod") 时弹窗（快搜 + 各模块菜单），
     * 无模块菜单时保持原快搜行为。
     */
    val onItemLongPress: (VodItem) -> Unit = { item ->
        val menus = runCatching { VpmRuntime.menus("vod") }
            .onFailure { vpmLog("menus(vod) failed", it) }
            .getOrDefault(emptyList())
        if (menus.isEmpty()) {
            openQuickSearch(item)
        } else {
            vpmLongPressTarget = item to menus
        }
    }

    /** 点站内小窗：回到同一个详情页，不重新解析、不重新起播。 */
    val expandGlobalMini: () -> Unit = {
        val tmdbOwner = tmdbInline.owner
        if (tmdbInline.isActiveForMini() && tmdbOwner != null) {
            val saved = tmdbInline.returnStack
            val savedTop = saved.lastOrNull() as? TmdbRoute.Detail
            val savedTopIsOwner = savedTop != null &&
                TmdbPlaybackBinding.from(savedTop.tmdbId, savedTop.isMovie, savedTop.vodRef) == tmdbOwner.binding
            tmdbStack = if (savedTopIsOwner) saved else listOf(tmdbOwner.route)
            tmdbPlotPanel = null
            personSheet = null
            boundSearchResults = null
            vodLinkCategory = null
            vodLinkUnderDetail = false
            showApiPicker = false
            navForward = true
            tmdbInline.showInline = true
        } else {
            val item = globalPlayer.ownerItem
            if (item != null) {
                searchVm.pauseSearch()
                detailItem = item
                tmdbStack = emptyList()
                tmdbPlotPanel = null
                personSheet = null
                boundSearchResults = null
                vodLinkCategory = null
                vodLinkUnderDetail = false
                showApiPicker = false
                enterDetail()
                if (detailVm.state.value.info == null) {
                    detailVm.open(
                        item,
                        detailVm.sourceNameOf(item.sourceKey),
                        onReady = {},
                        onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                    )
                }
            }
        }
    }

    // 扩展插件拿到的跳转能力：只暴露这几个动作，界面插件内部结构不对扩展公开
    val extensionNavigator = remember {
        object : com.github.tvbox.osc.mobile.extension.ExtensionNavigator {
            override fun openPage(id: String) {
                if (com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.page(id) == null) return
                extensionPage = id
                navForward = true
                page = Page.Extension
            }

            override fun back() {
                if (page == Page.Extension) {
                    navForward = false
                    page = Page.Tabs
                }
            }

            override fun openSearch(keyword: String) {
                searchVm.onInput(keyword)
                searchVm.search(keyword)
                navForward = true
                tmdbStack = emptyList()
                page = Page.Search
            }

            override fun openTmdbDetail(tmdbId: Int, isMovie: Boolean) {
                navForward = true
                tmdbStack = tmdbStack + TmdbRoute.Detail(tmdbId, isMovie, null)
            }

            override fun openVod(sourceKey: String, vodId: String, name: String, pic: String) {
                val item = VodItem(
                    id = vodId,
                    name = name,
                    pic = pic,
                    note = "",
                    year = 0,
                    type = "",
                    area = "",
                    sourceKey = sourceKey,
                    tag = "",
                    action = null,
                )
                searchVm.pauseSearch()
                detailItem = item
                tmdbStack = emptyList()
                enterDetail()
                detailVm.open(
                    item,
                    detailVm.sourceNameOf(item.sourceKey),
                    onReady = {},
                    onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                )
            }
        }
    }

    /** 文件夹浏览页：按条目自己的站源拉分类，返回回到来的那页 */
    val openFolderPage: (VodItem) -> Unit = { item ->
        if (item.id.isNotBlank()) {
            browseOrigin = page
            browseVm.open(
                com.github.tvbox.osc.mobile.data.FolderLevel(
                    sourceKey = item.sourceKey.ifEmpty { homeState.sourceKey },
                    categoryId = item.id,
                    title = item.name,
                ),
            )
            navForward = true
            page = Page.SourceFolder
        }
    }

    /**
     * VPM 内容处理器条目 JSON。宿主 VodItem 不携带 vod_player/vod_mime/vod_extra，
     * 这里只能给空值，匹配主要靠 siteTag 里的站源类型标签（如 [听]/[书]）
     * 与标题后缀；selection 不含播放地址与凭据。
     */
    fun vpmItemJson(item: VodItem): JSONObject {
        val sourceKey = item.sourceKey.ifEmpty { homeState.sourceKey }
        val sourceName = com.github.tvbox.osc.api.ApiConfig.get()
            .getSource(sourceKey)?.name ?: homeState.sourceName
        return JSONObject()
            .put("site", sourceKey)
            .put("id", item.id)
            .put("title", item.name)
            .put("name", item.name)
            .put("poster", item.pic)
            .put("pic", item.pic)
            .put("year", if (item.year > 0) item.year.toString() else item.yearText)
            .put("type", item.type)
            .put("tag", item.tag)
            .put("vod_player", "")
            .put("vod_mime", "")
            .put("siteTag", listOf(sourceName, item.tag).filter { it.isNotBlank() }.joinToString(" "))
    }

    /** 命中内容处理器并成功打开时返回 true；无模块/未命中/打开失败都走原分发。 */
    fun tryOpenVpmContent(item: VodItem): Boolean {
        return runCatching {
            val json = vpmItemJson(item)
            if (VpmRuntime.matchContent(json) == null) return false
            // 队列只在条目来自当前首页列表时附带（音乐选曲等），上限 100 条。
            val queue = homeState.items
                .takeIf { list -> list.any { it.id == item.id && it.sourceKey == item.sourceKey } }
                ?.take(100)
                ?.map { vpmItemJson(it) }
                ?: emptyList()
            VpmRuntime.openContent(context, json, queue)
        }.onFailure { vpmLog("content handler dispatch failed", it) }
            .getOrDefault(false)
    }

    /** onFolder 决定文件夹条目在哪下钻：首页分类列表里原地进，其它列表新开一层 */
    fun openVodItem(
        item: VodItem,
        onFolder: (VodItem) -> Unit = openFolderPage,
    ) {
        android.util.Log.i(
            "MobileVodClick",
            "tap source=${item.sourceKey} id=${item.id} name=${item.name} tag=${item.tag} action=${item.action}",
        )
        val configPage = com.github.tvbox.osc.mobile.node.NodeConfigNavigation.itemUrl(
            item.sourceKey.ifEmpty { homeState.sourceKey }, item.pic, item.id,
        )
        when {
            // Resolve baseset QR/proxy pictures before action, folder, or search handling.
            configPage != null -> {
                detailVm.cancelOpening()
                enterWebview(configPage, item.name)
            }
            com.github.tvbox.osc.mobile.data.action.MobileActionHandler.isActionItem(
                item,
                com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey.ifEmpty { homeState.sourceKey }),
            ) -> {
                detailVm.cancelOpening()
                val actionSource = com.github.tvbox.osc.api.ApiConfig.get()
                    .getSource(item.sourceKey.ifEmpty { homeState.sourceKey })
                if (actionSource != null) {
                    com.github.tvbox.osc.mobile.data.action.MobileActionHandler.handle(
                        item = item,
                        source = actionSource,
                        onRefresh = { homeVm.refreshAfterAction() },
                        onOpenWebview = { url, title ->
                            enterWebview(url, title)
                        },
                        onNavigateDetail = { ids, skey ->
                            val key = skey?.takeIf { it.isNotBlank() } ?: item.sourceKey
                            openVodDetail(item.copy(id = ids, name = ids, sourceKey = key, action = null, tag = ""))
                        },
                        onNavigateSearch = { keyword, _ ->
                            searchVm.onInput(keyword)
                            searchVm.search(keyword)
                            navForward = true
                            page = Page.Search
                        },
                    )
                }
            }
            // 豆瓣荐片点片不进详情/不下钻，直接全站搜索全部可播放站源（照电视端）
            item.isDoubanRecommendItem(
                com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey.ifEmpty { homeState.sourceKey }),
            ) -> {
                detailVm.cancelOpening()
                val title = item.name.replace(Regex("<[^>]*>"), "").trim()
                if (title.isNotBlank()) {
                    searchVm.onInput(title)
                    searchVm.search(title, allSources = true)
                    navForward = true
                    page = Page.Search
                }
            }
            item.isCategoryEntry -> {
                detailVm.cancelOpening()
                onFolder(item)
            }
            // indexs=1 的源专门用来搜索，msearch: 项同理，点一下直接跳搜索
            item.id.contains("msearch:") ||
                com.github.tvbox.osc.api.ApiConfig.get()
                    .getSource(item.sourceKey)?.indexs == 1 -> openQuickSearch(item)
            // VPM 内容处理器：folder/action/msearch 已在上方优先处理，
            // 命中处理器时不再进详情/TMDB 分发。
            tryOpenVpmContent(item) -> Unit
            else -> {
                android.util.Log.i("MobileVodClick", "dispatch=detail-request id=${item.id} name=${item.name}")
                // TMDB 匹配链：未配置/关闭时直接 VOD 详情
                val tmdbActive = TmdbApi.isConfigured &&
                    TmdbStore.integrationEnabled &&
                    TmdbStore.isSourceMatchEnabled(item.sourceKey) &&
                    !item.id.contains("msearch:")
                if (!tmdbActive) {
                    openVodDetail(item)
                } else {
                    tmdbPendingItem = item
                    scope.launch {
                        tmdbMatchLoading = item.name
                        val vodRef = TmdbVodRef(item.sourceKey, item.id, item.name, item.pic)
                        when (val action = TmdbNavigator.resolve(item.name, item.sourceKey, item.id)) {
                            is TmdbNavAction.OpenVod -> openVodDetail(item)
                            is TmdbNavAction.OpenTmdb -> {
                                navForward = true
                                tmdbStack = tmdbStack + TmdbRoute.Detail(action.tmdbId, action.isMovie, vodRef)
                            }
                            is TmdbNavAction.MatchFailed -> {
                                tmdbMatchFailedIsPushPrompt = false
                                tmdbMatchFailed = action
                            }
                            is TmdbNavAction.NetworkError -> tmdbNetworkError = action
                        }
                        tmdbMatchLoading = null
                    }
                }
            }
        }
    }

    val openItem: (VodItem) -> Unit = { openVodItem(it) }

    // ---- VPM 皮肤首页状态 ----
    val vpmSkinNavMode = remember(vpmDefaultHomeId, vpmModuleRevision) {
        val id = vpmDefaultHomeId ?: return@remember "default"
        runCatching { VpmRuntime.homeNavigationMode(id) }
            .onFailure { vpmLog("homeNavigationMode failed", it) }
            .getOrDefault("default")
    }
    val vpmSkinActive = vpmDefaultHomeId != null && !vpmOriginalHomeOnce &&
        !vpmSkinFailed && page == Page.Tabs && tab == Tab.Home
    val vpmHideNavForSkin = vpmSkinActive &&
        (vpmSkinNavMode == "custom" || vpmSkinNavMode == "immersive")

    // ---- VPM bridge Host：模块导航/弹窗请求落到宿主页面 ----
    fun vpmGoTab(target: Tab) {
        tmdbStack = emptyList()
        tab = target
        navForward = true
        page = Page.Tabs
    }
    fun vpmGoPage(target: Page) {
        tmdbStack = emptyList()
        navForward = true
        page = target
    }
    val vpmHostImpl = object : VpmUiBridge.Host {
        override fun openDetail(sourceKey: String, id: String, title: String, poster: String) {
            if (id.isBlank()) {
                openSearch(title)
                return
            }
            tmdbStack = emptyList()
            openVodDetail(
                VodItem(
                    id = id,
                    name = title,
                    pic = poster,
                    note = "",
                    year = 0,
                    type = "",
                    area = "",
                    sourceKey = sourceKey.ifEmpty { homeState.sourceKey },
                    tag = "",
                ),
            )
        }

        override fun playUrl(url: String, title: String) {
            if (url.isBlank()) return
            openPlaybackItem(
                VodItem(
                    id = url,
                    name = title.ifBlank { "推送播放" },
                    pic = "",
                    note = "",
                    year = 0,
                    type = "",
                    area = "",
                    sourceKey = com.github.tvbox.osc.api.ApiConfig.get().pushSourceBean.key,
                    tag = "",
                ),
            )
        }

        override fun openEntry(id: String): Boolean {
            return when {
                id == "host.home" || id == "host.vod" -> {
                    vpmGoTab(Tab.Home)
                    true
                }
                id == "host.live" -> {
                    vpmGoTab(Tab.Channel)
                    true
                }
                id == "host.settings" -> {
                    vpmGoTab(Tab.Settings)
                    true
                }
                id == "host.search" -> {
                    vpmGoPage(Page.Search)
                    true
                }
                id == "host.history" -> {
                    libraryVm.loadHistory()
                    vpmGoPage(Page.History)
                    true
                }
                id == "host.favorites" -> {
                    libraryVm.loadFavorites()
                    vpmGoPage(Page.Favorite)
                    true
                }
                id == "host.modules" -> {
                    val host = activity as? MainActivity ?: return false
                    host.openVpmModules()
                    true
                }
                // 本地文件入口即推送弹窗里的本地视频选择。
                id == "host.files" -> {
                    showPush = true
                    true
                }
                id == "host.custom" || id == "host.lab" -> false
                id == "host.reset" -> {
                    runCatching { VpmRuntime.setDefaultHome(null, false) }
                        .onFailure { vpmLog("setDefaultHome(null) failed", it) }
                    vpmOriginalHomeOnce = false
                    vpmGoTab(Tab.Home)
                    true
                }
                id == "host.exit" -> {
                    val host = activity ?: return false
                    // MainActivity.finish() 被虚拟详情语义拦截，退出走 finishFromUserBack。
                    if (host is MainActivity) host.finishFromUserBack() else host.finish()
                    true
                }
                id.startsWith("module:") -> {
                    val rest = id.removePrefix("module:")
                    val moduleId = rest.substringBeforeLast(':')
                    val tabId = rest.substringAfterLast(':')
                    val tabs = runCatching { VpmRuntime.moduleTabs() }
                        .getOrDefault(vpmModuleTabs)
                    val found = tabs.firstOrNull { it.first == moduleId && it.second.id == tabId }
                        ?: return false
                    runCatching {
                        VpmRuntime.openModulePage(context, moduleId, found.second.route)
                    }.onFailure { vpmLog("openModulePage entry failed", it) }
                        .isSuccess
                }
                else -> false
            }
        }

        override fun showAll() {
            showVpmEntries = true
        }

        override fun showDialog(name: String): Boolean {
            return when {
                name == "vod.config" || name == "vod.edit" || name == "vod.history" -> {
                    apiVm.refresh()
                    vpmGoPage(Page.ApiList)
                    true
                }
                name == "live.config" || name == "live.edit" ||
                    name == "live.history" || name == "live.sources" -> {
                    vpmGoPage(Page.LiveConfig)
                    true
                }
                name.startsWith("theme.") -> {
                    vpmGoPage(Page.ThemeSetting)
                    true
                }
                name == "settings.player" || name == "settings.speed" -> {
                    vpmGoPage(Page.PlaybackSetting)
                    true
                }
                name == "navigation.bottom" -> {
                    vpmGoPage(Page.NavigationSetting)
                    true
                }
                name == "play.link" -> {
                    showPush = true
                    true
                }
                // 站源选择弹窗在 HomeScreen 内部，无外部开关：切回首页并返回已接手。
                name == "vod.sites" || name == "vod.siteSettings" -> {
                    vpmGoTab(Tab.Home)
                    true
                }
                name.startsWith("wall.") -> {
                    vpmGoPage(Page.WallpaperSetting)
                    true
                }
                name == "remote" || name == "remote.settings" -> false
                // 点播配置多线路无独立面板。
                name == "vod.routes" -> false
                name.startsWith("detail.") ->
                    VpmUiBridge.detailDialogHandler?.invoke(name) ?: false
                else -> false
            }
        }

        override fun openLive(group: String, channel: String): Boolean {
            // LiveScreen 无外部选频道入口：切到频道页，频道名暂不定位。
            vpmGoTab(Tab.Channel)
            return true
        }

        override fun openSearch(keyword: String) {
            searchVm.onInput(keyword)
            if (keyword.isNotBlank()) searchVm.search(keyword)
            vpmGoPage(Page.Search)
        }

        override fun currentEntry(): String = when (page) {
            Page.Search -> "host.search"
            Page.History -> "host.history"
            Page.Favorite -> "host.favorites"
            Page.Tabs -> when (tab) {
                Tab.Home -> "host.home"
                Tab.Channel -> "host.live"
                Tab.Settings -> "host.settings"
                else -> "host.vod"
            }
            Page.ApiList, Page.LiveConfig, Page.ThemeSetting, Page.RfwTheme,
            Page.NavigationSetting, Page.PlaybackSetting, Page.WallpaperSetting,
            Page.WallpaperLibrary, Page.DanmakuStyleSetting, Page.AiSubtitle,
            Page.EpisodeRuleSetting, Page.TmdbConfig, Page.TmdbSourceMatch,
            Page.SpecialSources, Page.Changelog,
            Page.CacheManage, Page.LogSettings, Page.BackupSync -> "host.settings"
            else -> "host.vod"
        }
    }
    val latestVpmHost by rememberUpdatedState(vpmHostImpl)
    DisposableEffect(Unit) {
        val host = object : VpmUiBridge.Host {
            override fun openDetail(sourceKey: String, id: String, title: String, poster: String) =
                latestVpmHost.openDetail(sourceKey, id, title, poster)
            override fun playUrl(url: String, title: String) =
                latestVpmHost.playUrl(url, title)
            override fun openEntry(id: String): Boolean = latestVpmHost.openEntry(id)
            override fun showAll() = latestVpmHost.showAll()
            override fun showDialog(name: String): Boolean = latestVpmHost.showDialog(name)
            override fun openLive(group: String, channel: String): Boolean =
                latestVpmHost.openLive(group, channel)
            override fun openSearch(keyword: String) = latestVpmHost.openSearch(keyword)
            override fun currentEntry(): String = latestVpmHost.currentEntry()
        }
        VpmUiBridge.register(host)
        onDispose { VpmUiBridge.unregister(host) }
    }

    // ---- VPM 音乐状态/控制：audioOnly 会话上报，控制映射回全局会话 ----
    val vpmMusicSession = globalPlayer.session
    LaunchedEffect(
        vpmMusicSession,
        vpmMusicSession?.audioOnly,
        vpmMusicSession?.playing,
        vpmMusicSession?.title,
        vpmMusicSession?.singer,
        vpmMusicSession?.mediaPoster,
        detailState.episodeIndex,
        detailState.currentSource?.episodes?.size,
    ) {
        val session = vpmMusicSession
        if (session == null || !session.audioOnly) {
            VpmUiBridge.updateMusicState(
                VpmUiBridge.MusicState(
                    active = false, playing = false, title = "", artist = "",
                    artwork = "", index = -1, position = 0L, duration = 0L, queueSize = 0,
                ),
            )
        } else {
            VpmUiBridge.updateMusicState(
                VpmUiBridge.MusicState(
                    active = true,
                    playing = session.playing,
                    title = session.title,
                    artist = session.singer,
                    artwork = session.mediaPoster,
                    index = detailState.episodeIndex,
                    position = session.position,
                    duration = session.duration,
                    queueSize = detailState.currentSource?.episodes?.size ?: 0,
                ),
            )
        }
    }
    // 播放进度单独跟随，避免位置变化触发整组状态重算。
    LaunchedEffect(vpmMusicSession, vpmMusicSession?.audioOnly) {
        val session = vpmMusicSession ?: return@LaunchedEffect
        if (!session.audioOnly) return@LaunchedEffect
        snapshotFlow { session.position to session.duration }.collect { (position, duration) ->
            val current = VpmUiBridge.musicState.value
            if (current.active) {
                VpmUiBridge.updateMusicState(
                    current.copy(position = position, duration = duration),
                )
            }
        }
    }
    val vpmMusicControls = object : VpmUiBridge.MusicControls {
        override fun toggle() {
            globalPlayer.session?.togglePlay()
        }

        override fun previous() {
            val index = detailVm.state.value.episodeIndex
            if (index > 0) detailVm.play(index - 1)
        }

        override fun next() {
            val state = detailVm.state.value
            val count = state.currentSource?.episodes?.size ?: 0
            if (state.episodeIndex in 0 until count - 1) {
                detailVm.play(state.episodeIndex + 1)
            }
        }

        override fun seek(ms: Long) {
            globalPlayer.session?.seekTo(ms)
        }

        override fun select(index: Int) {
            val count = detailVm.state.value.currentSource?.episodes?.size ?: 0
            if (index in 0 until count) detailVm.play(index)
        }

        override fun stop() {
            globalPlayer.session?.pause()
            if (page != Page.Detail) {
                globalPlayer.close()
                detailVm.close(keepPlayback = false)
            }
        }
    }
    val latestVpmMusicControls by rememberUpdatedState(vpmMusicControls)
    DisposableEffect(Unit) {
        val controls = object : VpmUiBridge.MusicControls {
            override fun toggle() = latestVpmMusicControls.toggle()
            override fun previous() = latestVpmMusicControls.previous()
            override fun next() = latestVpmMusicControls.next()
            override fun seek(ms: Long) = latestVpmMusicControls.seek(ms)
            override fun select(index: Int) = latestVpmMusicControls.select(index)
            override fun stop() = latestVpmMusicControls.stop()
        }
        VpmUiBridge.musicControls = controls
        onDispose {
            if (VpmUiBridge.musicControls === controls) {
                VpmUiBridge.musicControls = null
            }
        }
    }
    // VPM 音乐胶囊/小窗布局（player.music）：应用到站内小窗。
    val vpmMiniLayout by VpmUiBridge.miniLayout.collectAsStateWithLifecycle()

    /** 关配置中心时重新拉 /config：页面里改了站点开关/排序要立刻反映到源列表 */
    val closeNodeWebview: () -> Unit = {
        navForward = false
        page = webviewOrigin
        webviewOrigin = Page.Tabs
        scope.launch {
            runCatching {
                com.github.tvbox.osc.mobile.node.NodeJsSpiderService.refreshConfig(context)
            }
        }
    }

    // 简介超链接：有分类 id 走该站源的分类列表（带 extend 筛选），只有名字才退回关键词搜索
    fun openVodLink(span: com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan) {
        // 简介面板是独立弹窗窗口，点链接先收起来，不然列表页被压在它下面
        if (detailVm.state.value.summaryExpanded) detailVm.toggleSummary()
        if (span.categoryId.isBlank()) {
            searchVm.onInput(span.categoryName)
            searchVm.search(span.categoryName)
            navForward = true
            tmdbStack = emptyList()
            page = Page.Search
            return
        }
        val sourceKey = detailVm.state.value.info?.sourceKey.orEmpty()
        if (sourceKey.isBlank()) {
            Toast.makeText(context, "当前影片没有关联站源", Toast.LENGTH_SHORT).show()
            return
        }
        vodLinkVm.open(sourceKey, span)
        vodLinkCategory = sourceKey to span
        vodLinkUnderDetail = false
    }

    // 系统返回：先关剧情面板 → 退 TMDB 栈 → 取消加载 → 退详情页、文件夹，最后回首页 tab
    LaunchedEffect(page) { if (page != Page.Detail) vodLinkUnderDetail = false }
    val homeLoadInProgress = page == Page.Tabs && tab == Tab.Home &&
        (homeState.phase == LoadPhase.Loading ||
            homeState.phase == LoadPhase.Ready && homeState.listPhase == LoadPhase.Loading)
    BackHandler(
        enabled = vodLinkCategory != null || tmdbPlotPanel != null || tmdbStack.isNotEmpty() || openingItem != null ||
            page != Page.Tabs || homeState.canGoBack || tab != Tab.Home || homeLoadInProgress,
    ) {
        when {
            vodLinkCategory != null && !vodLinkUnderDetail -> vodLinkCategory = null
            tmdbPlotVisible -> tmdbPlotVisible = false
            tmdbStack.isNotEmpty() -> popTmdb()
            detailVm.cancelOpening() -> Unit
            homeLoadInProgress -> homeVm.cancelHomeLoading()
            page == Page.WallpaperLibrary -> {
                navForward = false
                page = settingsParent(Page.WallpaperSetting)
            }
            page == Page.EpisodeRuleSetting -> {
                navForward = false
                page = settingsParent(Page.PlaybackSetting)
            }
            page == Page.TmdbSourceMatch -> {
                navForward = false
                page = settingsParent(Page.TmdbConfig)
            }
            page == Page.NavigationSetting -> {
                navForward = false
                page = Page.Tabs
            }
            page == Page.NodeWebview -> closeNodeWebview()
            page == Page.TmdbConfig || page == Page.ApiList ||
                page == Page.LiveConfig ||
                page == Page.Extension ||
                page == Page.WallpaperSetting || page == Page.SpecialSources || page == Page.ThemeSetting || page == Page.RfwTheme || page == Page.DanmakuStyleSetting || page == Page.PlaybackSetting || page == Page.AiSubtitle ||
                page == Page.Changelog || page == Page.Sponsors || page == Page.CacheManage || page == Page.Downloads || page == Page.LogSettings || page == Page.BackupSync ||
                page == Page.Search || page == Page.Favorite || page == Page.History -> {
                navForward = false
                page = Page.Tabs
            }
            page == Page.Detail -> {
                leaveDetail()
            }
            page == Page.SourceFolder -> {
                // 先在文件夹里退一层，退完了才关页面
                if (!browseVm.back()) {
                    navForward = false
                    page = browseOrigin
                }
            }
            homeState.canGoBack -> homeVm.closeFolder()
            tab == Tab.Ai -> tab = Tab.Settings
            else -> tab = Tab.Home
        }
    }

    // VPM 皮肤首页根页返回：显示全部入口弹窗，而不是退出应用。
    BackHandler(enabled = vpmSkinActive && tmdbStack.isEmpty() && !showVpmEntries) {
        showVpmEntries = true
    }

    // 主页根页防误退：连续按两次返回才退出，中间提示「再按一次退出软件」。
    // 只在首页 tab 根页生效（TV 遥控返回、手机系统返回都走这里）；
    // 详情/文件夹/其他 tab 等返回仍走上面的分层处理，首页内部弹窗的返回由其自身先接。
    var lastHomeBackAt by remember { mutableStateOf(0L) }
    LaunchedEffect(tab.key, page) { lastHomeBackAt = 0L }
    BackHandler(
        enabled = page == Page.Tabs && tab == Tab.Home && !homeState.canGoBack &&
            !homeLoadInProgress && tmdbStack.isEmpty() && vodLinkCategory == null &&
            tmdbPlotPanel == null && openingItem == null && !vpmSkinActive &&
            !showVpmEntries && !showAbout && !showFirstLetter && !showApiPicker &&
            !showPush && !homeSubPage,
    ) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHomeBackAt in 1..2000L) {
            lastHomeBackAt = 0L
            val host = activity as? MainActivity
            if (host != null) host.finishFromUserBack() else activity?.finish()
        } else {
            lastHomeBackAt = now
            Toast.makeText(context, "再按一次退出软件", Toast.LENGTH_SHORT).show()
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.github.tvbox.osc.mobile.ui.detail.LocalOfflinePlayback provides ::openPlaybackItem,
        com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator provides extensionNavigator,
    ) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                // WebView 在滑动/淡入动画里会白屏、错位或纹理不刷新，浏览器页直接切
                if (targetState == Page.NodeWebview || initialState == Page.NodeWebview) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else if (navForward) {
                    AppMotion.pageForward()
                } else {
                    AppMotion.pageBackward()
                }
            },
            label = "page",
        ) { current ->
            // 用 SaveableStateProvider 按 page 归档每页状态，返回上一级时滚动位置等自动恢复
            val location = settingsSearchNavigation?.takeIf {
                it.page == current && current == page && (it.extensionId == null || it.extensionId == extensionPage)
            }?.location
            CompositionLocalProvider(LocalSettingsSearchLocation provides location) {
            pageStateHolder.SaveableStateProvider(current) {
            when (current) {
                // 主壳子包壁纸层
            Page.Tabs -> WallpaperBackground(
                Modifier.fillMaxSize(),
                hazeState = hazeState,
            ) {
                // 横屏：底栏换成左侧竖向导航，Tab 页内容整体右移让出导航栏（背景仍铺满）
                val shellWindow = windowLayout()
                val customNav = navigationConfig.enabled
                // TV 版：顶部胶囊导航替代底栏/侧栏/自定义导航，壳恒按横屏排版
                val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
                // TV 版去掉 Emby 和音乐（电视上没用）：上次停在这两页或启动指定时自动回首页
                LaunchedEffect(tvMode, tab.key) {
                    // TV 极简：顶栏只留首页/频道/短剧/听书/设置，小说漫画周历推荐扩展等电视用不到的页签不进
                    if (tvMode && tab.key !in setOf("home", "channel", "shortDrama", "settings", "ext:audio.main")) {
                        tab = if (tab == Tab.Ai) Tab.Settings else Tab.Home
                    }
                }
                val shellLandscape = tvMode || if (!customNav) shellWindow.landscape else when (navigationConfig.position) {
                    NavPosition.AUTO -> shellWindow.landscape || shellWindow.wide
                    NavPosition.BOTTOM -> false
                    NavPosition.SIDE -> true
                }
                var hideAppNavigation by remember(tab.key) { mutableStateOf(false) }
                val setAppNavigationHidden: (Boolean) -> Unit = remember(tab.key) {
                    { hidden -> hideAppNavigation = hidden }
                }
                val density = LocalDensity.current
                val imeVisible = WindowInsets.ime.getBottom(density) > 0
                // 音乐页像独立软件：进音乐取消壳导航栏（底栏/侧栏都不显示），靠音乐页「返回主页」回软件首页
                val showNav = !liveFullscreen && tab != Tab.ShortDrama && tab != Tab.Music && !imeVisible &&
                    !(homeSubPage && tab == Tab.Home) && !hideAppNavigation &&
                    !vpmHideNavForSkin && tab.extension?.hideNavigation?.invoke() != true
                val endRail = !tvMode && customNav && navigationConfig.railOnRight
                val railEdgeGap = if (customNav && navigationConfig.layout != NavLayout.DOCKED) 8.dp else 0.dp
                val railSize = if (customNav) navigationConfig.railWidthDp.dp + railEdgeGap else NavRailWidth
                // TV 用顶部导航占位（在内容列内），不留侧栏让位
                val railInset = if (!tvMode && shellLandscape && showNav && !endRail) railSize + safeStartInset(ignoreVisibility = true) else 0.dp
                val railEndInset = if (!tvMode && shellLandscape && showNav && endRail) railSize + safeEndInset(ignoreVisibility = true) else 0.dp
                // 首页一直保留在详情下方，安全区不随覆盖层隐藏/显示系统栏而跳变。
                val systemBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
                val actualBarHeight = navigationBarHeight(navigationConfig)
                val navigationBottomGap = if (navigationConfig.layout == NavLayout.DOCKED) 0.dp else navigationConfig.bottomGapDp.dp
                val bottomInset = if (!customNav && !tvMode) null else if (!showNav || shellLandscape || tvMode) {
                    systemBottom + 16.dp
                } else actualBarHeight + navigationBottomGap + systemBottom + 16.dp
                var navScrolledAway by remember(tab.key, showNav, shellLandscape, navigationConfig.hideOnScroll) { mutableStateOf(false) }
                val touchExploration = (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)
                    ?.isTouchExplorationEnabled == true
                val hideOnScroll = !tvMode && customNav && navigationConfig.hideOnScroll && !shellLandscape && !touchExploration
                val scrollThreshold = with(density) { 32.dp.toPx() }
                val navScrollConnection = remember(hideOnScroll, scrollThreshold, tab.key, showNav, shellLandscape) {
                    object : NestedScrollConnection {
                        var distance = 0f
                        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                            if (!hideOnScroll || source != NestedScrollSource.UserInput) return Offset.Zero
                            if (available.y != 0f && consumed.y == 0f) {
                                navScrolledAway = false
                                distance = 0f
                            } else if (consumed.y != 0f) {
                                if (distance * consumed.y < 0f) distance = 0f
                                distance += consumed.y
                                if (kotlin.math.abs(distance) > scrollThreshold) {
                                    navScrolledAway = distance < 0f
                                    distance = 0f
                                }
                            }
                            return Offset.Zero
                        }
                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                            if (available.y != 0f) navScrolledAway = false
                            return Velocity.Zero
                        }
                    }
                }
                val selectNavigation: (String) -> Unit = { key ->
                    startupNavigationResolved = true
                    availableTabs.firstOrNull { it.key == key }?.let { target ->
                        if (target == tab && customNav && navigationConfig.reselectScrollTop) {
                            NavigationScrollRequests.request(key)
                        } else tab = target
                        navScrolledAway = false
                    }
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset provides railInset,
                    com.github.tvbox.osc.mobile.ui.home.rfw.LocalRfwHomeVisible provides (page == Page.Tabs && tab == Tab.Home && tmdbStack.isEmpty()),
                    LocalNavRailEndInset provides railEndInset,
                    LocalBottomNavigationInset provides bottomInset,
                    LocalSetAppNavigationHidden provides setAppNavigationHidden,
                ) {
                Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .nestedScroll(navScrollConnection)
                        .hazeSource(hazeState),
                ) {
                    // TV 版单行顶栏：Logo + 胶囊导航 + 时钟，占位排版不遮内容；
                    // 只留首页/频道/短剧/设置等必要入口，Emby 和音乐电视上没用不显示。
                    if (tvMode && showNav) {
                        // FeiPlay-TV 式顶栏胶囊：首页/频道/短剧/搜索/收藏/历史/听书/设置。
                        // 搜索/收藏/历史是独立 Page，借顶栏直达；听书保留（扩展 tab 直出不走过滤）。
                        com.github.tvbox.osc.mobile.ui.tv.TvTopNav(
                            entries = buildList {
                                Tab.all.filter { it.key in setOf("home", "channel", "shortDrama") }
                                    .sortedBy { listOf("home", "channel", "shortDrama").indexOf(it.key) }
                                    .forEach { entry ->
                                        add(com.github.tvbox.osc.mobile.ui.tv.TvNavEntry(entry.key, entry.label, entry.icon, entry.activeIcon))
                                    }
                                add(com.github.tvbox.osc.mobile.ui.tv.TvNavEntry("page:search", "搜索", Icons.Rounded.Search, Icons.Rounded.Search))
                                add(com.github.tvbox.osc.mobile.ui.tv.TvNavEntry("page:favorite", "收藏", Icons.Rounded.Favorite, Icons.Rounded.Favorite))
                                add(com.github.tvbox.osc.mobile.ui.tv.TvNavEntry("page:history", "历史", Icons.Rounded.History, Icons.Rounded.History))
                                Tab.all.filter { it.key in setOf("ext:audio.main", "settings") }
                                    .sortedBy { listOf("ext:audio.main", "settings").indexOf(it.key) }
                                    .forEach { entry ->
                                        add(com.github.tvbox.osc.mobile.ui.tv.TvNavEntry(entry.key, entry.label, entry.icon, entry.activeIcon))
                                    }
                            },
                            selectedKey = tab.key,
                            onSelect = { key ->
                                when (key) {
                                    "page:search" -> { searchVm.clearInput(); navForward = true; page = Page.Search }
                                    "page:favorite" -> { libraryVm.loadFavorites(); navForward = true; page = Page.Favorite }
                                    "page:history" -> { libraryVm.loadHistory(); navForward = true; page = Page.History }
                                    else -> Tab.all.firstOrNull { it.key == key }?.let { target ->
                                        startupNavigationResolved = true
                                        tab = target
                                    }
                                }
                            },
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = { AppMotion.tabSwitch() },
                            label = "tab",
                        ) { current ->
                        tabStateHolder.SaveableStateProvider(current.key) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalNavigationKey provides current.key) {
                        when (current) {
                            // VPM 默认皮肤首页：挂载失败回退原生 HomeScreen。
                            Tab.Home -> if (vpmSkinActive) {
                                val skinId = vpmDefaultHomeId.orEmpty()
                                Box(Modifier.fillMaxSize()) {
                                    AndroidView(
                                        modifier = Modifier.fillMaxSize(),
                                        factory = { ctx ->
                                            val host = ctx.vpmActivity() ?: activity
                                            val view = if (host == null || skinId.isBlank()) {
                                                null
                                            } else {
                                                runCatching {
                                                    VpmRuntime.createHomeView(skinId, host)
                                                }.onFailure {
                                                    vpmLog("createHomeView failed", it)
                                                }.getOrNull()
                                            }
                                            if (view == null) {
                                                android.os.Handler(
                                                    android.os.Looper.getMainLooper(),
                                                ).post { vpmSkinFailed = true }
                                                android.widget.FrameLayout(ctx)
                                            } else {
                                                view
                                            }
                                        },
                                    )
                                }
                            } else HomeScreen(
                                state = homeState,
                                onRetry = { activity?.let { homeVm.load(it, force = true) } },
                                onGoSettings = { tab = Tab.Settings },
                                onOpenApi = { showApiPicker = true },
                                onRefreshApi = {
                                    Toast.makeText(context, "正在刷新接口...", Toast.LENGTH_SHORT).show()
                                    activity?.let { homeVm.load(it, force = true) }
                                },
                                onOpenFolder = { homeVm.openFolder(it) },
                                onOpenDetail = { tapped ->
                                    if (configurationReady) {
                                        openVodItem(tapped) { item -> homeVm.openFolder(item) }
                                    } else {
                                        // 冷启动显示的是上次的首页快照：接口就绪后立刻打开
                                        Toast.makeText(context, "正在连接接口，马上打开", Toast.LENGTH_SHORT).show()
                                        scope.launch {
                                            snapshotFlow { configurationReady }.first { it }
                                            openVodItem(tapped) { item -> homeVm.openFolder(item) }
                                        }
                                    }
                                },
                                onItemLongPress = onItemLongPress,
                                onFolderBack = homeVm::closeFolder,
                                onSelectCategory = homeVm::selectCategory,
                                onSelectFilter = homeVm::selectFilter,
                                onToggleFilters = homeVm::toggleFilters,
                                onCycleStyle = {
                                    homeVm.cycleDisplayStyle()
                                    Toast.makeText(
                                        context,
                                        "切换显示样式: ${homeVm.state.value.displayStyle.toastLabel}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onLoadMore = homeVm::loadMore,
                                onRefresh = homeVm::refresh,
                                onSwitchSite = { key ->
                                    if (com.github.tvbox.osc.api.ApiConfig.get().getSource(key)?.isPush == true) showPush = true
                                    else homeVm.switchSiteByKey(key)
                                },
                                onReorderSites = homeVm::reorderCustomSites,
                                onPinSite = homeVm::pinCustomSite,
                                onDeleteSite = { key, onEmptied ->
                                    activity?.let { act ->
                                        homeVm.deleteCustomSite(act, key) {
                                            apiVm.refresh()
                                            onEmptied()
                                        }
                                    }
                                },
                                onPush = { showPush = true },
                                onSearch = {
                                    // 每次进入搜索页时，清掉上一次的关键词，回到热搜视图
                                    searchVm.clearInput()
                                    navForward = true
                                    page = Page.Search
                                },
                                onHistory = {
                                    navForward = true
                                    page = Page.History
                                },
                                onFavorite = {
                                    navForward = true
                                    page = Page.Favorite
                                },
                                onEnsureSections = homeVm::ensureSections,
                                onSubPageChanged = { homeSubPage = it },
                            )

                            Tab.Ai -> com.github.tvbox.osc.mobile.ui.ai.AiChatScreen(
                                onOpenDetail = { item -> openVodItem(item) },
                                onGoSettings = { tab = Tab.Settings },
                                onOpenAiSubtitleSettings = {
                                    navForward = true
                                    page = Page.AiSubtitle
                                },
                            )

                            Tab.Emby -> com.github.tvbox.osc.mobile.ui.emby.EmbyScreen(
                                onPlay = { title, url, pic ->
                                    openPlaybackItem(VodItem(
                                        id = url, name = title, pic = pic, note = "", year = 0,
                                        type = "Emby", area = "",
                                        sourceKey = com.github.tvbox.osc.api.ApiConfig.get().pushSourceBean.key,
                                        tag = "",
                                    ))
                                },
                            )

                            Tab.Music -> com.github.tvbox.osc.mobile.ui.music.MusicScreen(
                                // 壳导航栏在音乐页已取消，音乐自带底栏贴系统导航条上方即可
                                bottomPadding = systemBottom + 8.dp,
                                onBackHome = { startupNavigationResolved = true; tab = Tab.Home },
                            )

                            Tab.Channel -> LiveScreen(
                                onFullscreenChanged = { liveFullscreen = it },
                                onOpenConfig = {
                                    navForward = true
                                    page = Page.LiveConfig
                                },
                            )

                            Tab.ShortDrama -> com.github.tvbox.osc.mobile.ui.shortdrama.ShortDramaScreen(
                                active = tab == Tab.ShortDrama && page == Page.Tabs && !showApiPicker && tmdbStack.isEmpty(),
                                onExit = { tab = Tab.Home },
                                onOpenApi = { showApiPicker = true },
                            )

                            Tab.BlindBox -> com.github.tvbox.osc.mobile.ui.blindbox.BlindBoxScreen(
                                homeState = homeState,
                                bottomPadding = (bottomInset ?: (systemBottom + 76.dp)) + 8.dp,
                                onOpenDetail = { item -> openVodItem(item) },
                                onEnsureSections = homeVm::ensureSections,
                                onSearchTitle = { title ->
                                    searchVm.onInput(title)
                                    searchVm.search(title, allSources = true)
                                    navForward = true
                                    page = Page.Search
                                },
                            )

                            Tab.Settings -> SettingsScreen(
                                onAi = { tab = Tab.Ai },
                                onAiSubtitle = { navForward = true; page = Page.AiSubtitle },
                                onBackupSync = { navForward = true; page = Page.BackupSync },
                                onCacheCleared = {
                                    // 爬虫包清掉后按新接口重新拉一遍，不然首页还是旧数据
                                    activity?.let { homeVm.load(it, force = true) }
                                },
                                onLiveConfig = { navForward = true; page = Page.LiveConfig },
                                onOpenPage = { destination, location ->
                                    if (destination == Page.ApiList) apiVm.refresh()
                                    settingsSearchNavigation = location?.let { SettingsSearchNavigation(destination, it) }
                                    navForward = true
                                    page = destination
                                },
                                onExtensionEntry = { entry, location ->
                                    entry.onClick(extensionNavigator)
                                    settingsSearchNavigation = if (page == Page.Extension && location != null) {
                                        SettingsSearchNavigation(Page.Extension, location, extensionPage)
                                    } else null
                                },
                                onAbout = { showAbout = true },
                                onTmdbConfig = {
                                    navForward = true
                                    page = Page.TmdbConfig
                                },
                                onWallpaperSetting = {
                                    navForward = true
                                    page = Page.WallpaperSetting
                                },
                                onSpecialSources = {
                                    navForward = true
                                    page = Page.SpecialSources
                                },
                                onThemeSetting = {
                                    navForward = true
                                    page = Page.ThemeSetting
                                },
                                onRfwTheme = {
                                    navForward = true
                                    page = Page.RfwTheme
                                },
                                onNavigationSetting = {
                                    navForward = true
                                    page = Page.NavigationSetting
                                },
                                onDanmakuStyleSetting = {
                                    navForward = true
                                    page = Page.DanmakuStyleSetting
                                },
                                onPlaybackSetting = {
                                    navForward = true
                                    page = Page.PlaybackSetting
                                },
                                onChangelog = {
                                    navForward = true
                                    page = Page.Changelog
                                },
                                onSponsors = {
                                    navForward = true
                                    page = Page.Sponsors
                                },
                                onCacheManage = {
                                    navForward = true
                                    page = Page.CacheManage
                                },
                                onDownloads = {
                                    navForward = true
                                    page = Page.Downloads
                                },
                                onLogSettings = {
                                    navForward = true
                                    page = Page.LogSettings
                                },
                                onPluginManager = { (activity as? com.github.tvbox.osc.mobile.MainActivity)?.openPluginManager() },
                            )

                            // VPM 固定扩展 tab：模块列表页
                            Tab.Extensions -> {
                                Box(Modifier.fillMaxSize().tabContentPadding().padding(
                                    bottom = if (shellLandscape) 0.dp else bottomInset ?: 76.dp,
                                )) {
                                    com.github.tvbox.osc.mobile.plugins.vpm.VpmExtensionsScreen()
                                }
                            }
                            // 扩展插件登记的 tab
                            else -> {
                                // 追更扩展原生适配壁纸；外部 SDK 扩展（如网页 tab、计算器）无权访问宿主 BaseThemeOverlay，
                                // 由宿主恢复实底主题与匹配的系统栏图标色，避免在壁纸模式下整页/菜单/弹窗变透明看不清。
                                val extId = current.extension?.id.orEmpty()
                                val wallpaperAwareExtension = extId.startsWith("zhuiju.")
                                val tabBody: @Composable () -> Unit = {
                                    val extScheme = MaterialTheme.colorScheme
                                    if (!wallpaperAwareExtension) {
                                        com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim(
                                            lightIcons = extScheme.background.isDarkTone(),
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .then(if (!wallpaperAwareExtension) Modifier.background(extScheme.background) else Modifier)
                                            .tabContentPadding(),
                                    ) {
                                        androidx.compose.runtime.CompositionLocalProvider(LocalTabPaddingApplied provides true) {
                                            // 扩展 tab 隔离在独立 ComposeView + 独立 Recomposer 里组合：
                                            // Compose 不许 try/catch 包 Composable 调用，首帧异常改在
                                            // 非 Composable 上下文（post 的 setContent）捕获，后续重组
                                            // 异常由 Recomposer 循环的 catch 兜底，只显示错误不闪退。
                                            val extError = remember(current.key) { mutableStateOf<String?>(null) }
                                            val extContent = current.extension?.content
                                            val extBottomPadding =
                                                com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(48.dp)
                                            val extTypography = MaterialTheme.typography
                                            val extShapes = MaterialTheme.shapes
                                            val extRecomposer = remember(current.key) {
                                                androidx.compose.runtime.Recomposer(Dispatchers.Main)
                                            }
                                            LaunchedEffect(current.key) {
                                                try {
                                                    extRecomposer.runRecomposeAndApplyChanges()
                                                } catch (error: Throwable) {
                                                    if (error is kotlinx.coroutines.CancellationException) throw error
                                                    android.util.Log.e("MobileRoot", "Extension tab recompose failed", error)
                                                    if (extError.value == null) {
                                                        extError.value = error.message ?: error.javaClass.simpleName
                                                    }
                                                }
                                            }
                                            DisposableEffect(current.key) {
                                                onDispose { extRecomposer.cancel() }
                                            }
                                            if (extError.value == null && extContent != null) {
                                                androidx.compose.runtime.key(current.key) {
                                                    androidx.compose.ui.viewinterop.AndroidView(
                                                        modifier = Modifier.fillMaxSize(),
                                                        factory = { ctx ->
                                                            androidx.compose.ui.platform.ComposeView(ctx).apply {
                                                                layoutParams = android.view.ViewGroup.LayoutParams(
                                                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                                )
                                                                setParentCompositionContext(extRecomposer)
                                                                // attach 后再 setContent，初始组合同步发生在 try/catch 内
                                                                post {
                                                                    try {
                                                                        setContent {
                                                                            MaterialTheme(
                                                                                colorScheme = extScheme,
                                                                                typography = extTypography,
                                                                                shapes = extShapes,
                                                                            ) {
                                                                                CompositionLocalProvider(
                                                                                    com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator provides extensionNavigator,
                                                                                    LocalTabPaddingApplied provides true,
                                                                                ) {
                                                                                    extContent(extBottomPadding)
                                                                                }
                                                                            }
                                                                        }
                                                                    } catch (error: Throwable) {
                                                                        android.util.Log.e("MobileRoot", "Extension tab failed", error)
                                                                        extError.value = error.message ?: error.javaClass.simpleName
                                                                    }
                                                                }
                                                            }
                                                        },
                                                    )
                                                }
                                            } else if (extError.value != null) {
                                                Text("插件页面打开失败：${extError.value}")
                                            }
                                        }
                                    }
                                }
                                if (wallpaperAwareExtension) {
                                    tabBody()
                                } else {
                                    com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
                                        tabBody()
                                    }
                                }
                            }
                        }
                        }
                        }
                        }
                    }
                    // 设置页与首页一致：内容延伸到屏底，靠列表自身底部留白让出导航栏，
                    // 玻璃胶囊后面才不会出现硬切线；频道页同样自己留白
                }

                if (!tvMode && customNav && showNav) {
                    val visibilityDuration = if (LocalThemeConfig.current.motion == MotionSpeed.OFF) 0 else when (navigationConfig.motion) {
                        NavMotion.OFF -> 0
                        NavMotion.SOFT -> 360
                        NavMotion.STANDARD -> 260
                        NavMotion.LIVELY -> 180
                        NavMotion.FOLLOW -> AppMotion.Duration
                    }
                    AnimatedVisibility(
                        visible = !navScrolledAway,
                        modifier = Modifier.align(if (shellLandscape) {
                            if (endRail) Alignment.CenterEnd else Alignment.CenterStart
                        } else Alignment.BottomCenter),
                        enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(visibilityDuration)) { it } +
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(visibilityDuration)),
                        exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(visibilityDuration)) { it } +
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(visibilityDuration)),
                    ) {
                    SharedNavigationBar(
                        items = navigationItems.filter { SpecialSources.hasSource(it.key, specialCatalog) },
                        selectedKey = tab.key,
                        config = navigationConfig,
                        hazeState = hazeState,
                        onSelect = selectNavigation,
                        vertical = shellLandscape,
                        onEdit = { navForward = true; page = Page.NavigationSetting },
                        onQuickAction = { action ->
                            navForward = true
                            when (action) {
                                NavQuickAction.SEARCH -> { searchVm.clearInput(); page = Page.Search }
                                NavQuickAction.HISTORY -> { libraryVm.loadHistory(); page = Page.History }
                                NavQuickAction.FAVORITES -> { libraryVm.loadFavorites(); page = Page.Favorite }
                                NavQuickAction.PUSH -> showPush = true
                            }
                        },
                        // 贴底：不让出系统导航条，底色铺到屏幕最底下，按钮在栏内自己让开（以前整条栏被抬起来，下面露一道缝）
                        dockedInset = if (!shellLandscape && navigationConfig.layout == NavLayout.DOCKED) systemBottom else 0.dp,
                        // 贴底外形的宽屏侧栏：从屏幕顶到底贴边一整条，底色铺进状态栏、导航条和挖孔那一侧
                        dockedRail = if (shellLandscape && navigationConfig.layout == NavLayout.DOCKED) androidx.compose.foundation.layout.PaddingValues(
                            start = if (!endRail) safeStartInset(ignoreVisibility = true) else 0.dp,
                            end = if (endRail) safeEndInset(ignoreVisibility = true) else 0.dp,
                            top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
                            bottom = systemBottom,
                        ) else androidx.compose.foundation.layout.PaddingValues(0.dp),
                        modifier = if (shellLandscape && navigationConfig.layout == NavLayout.DOCKED) Modifier.fillMaxHeight()
                        else if (shellLandscape) Modifier
                            .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.only(WindowInsetsSides.Vertical))
                            .padding(
                                start = if (!endRail) safeStartInset(ignoreVisibility = true) + railEdgeGap else 0.dp,
                                end = if (endRail) safeEndInset(ignoreVisibility = true) + railEdgeGap else 0.dp,
                            )
                            .padding(vertical = 8.dp)
                        else if (navigationConfig.layout == NavLayout.DOCKED) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility).padding(bottom = navigationBottomGap),
                    )
                    }
                } else if (!tvMode && !customNav && showNav && shellLandscape) SideNavRail(
                    hazeState = hazeState,
                    current = tab,
                    entries = availableTabs,
                    onSelect = { startupNavigationResolved = true; tab = it },
                    modifier = Modifier.align(Alignment.CenterStart),
                ) else if (!tvMode && !customNav && showNav) BottomNavBar(
                    hazeState = hazeState,
                    current = tab,
                    entries = availableTabs,
                    onSelect = { startupNavigationResolved = true; tab = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                // 扩展登记的根层常驻内容（听书悬浮播放条等）：挂在根布局上，切 tab 也不消失
                val overlayNavInset = if (showNav && !shellLandscape) {
                    actualBarHeight + navigationBottomGap + systemBottom
                } else {
                    systemBottom
                }
                com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.rootOverlays.forEach { overlay ->
                    overlay.content(
                        com.github.tvbox.osc.mobile.extension.RootOverlayContext(
                            navInset = overlayNavInset,
                            hidden = liveFullscreen,
                            openTab = { id -> selectNavigation("ext:$id") },
                        ),
                    )
                }
                if (tab == Tab.Home && tmdbStack.isEmpty() && !homeSubPage && !imeVisible &&
                    !vpmSkinActive &&
                    !showPush && !showApiPicker && openingItem == null && tmdbMatchLoading == null) {
                    val updates = marketState?.value?.homeUpdates.orEmpty()
                    val previewUpdateNames = if (com.github.tvbox.osc.mobile.BuildConfig.DEBUG &&
                        activity?.intent?.getBooleanExtra("debug_preview_update_notice", false) == true &&
                        updates.isEmpty()
                    ) listOf("影视车本体", "界面插件") else updates.map { it.name }
                    var updateNoticeHeight by remember { mutableStateOf(0.dp) }
                    if (previewUpdateNames.isNotEmpty()) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).padding(
                                start = maxOf(railInset, safeStartInset(ignoreVisibility = true)) + 16.dp,
                                end = maxOf(railEndInset, safeEndInset(ignoreVisibility = true)) + 16.dp,
                                bottom = if (shellLandscape) systemBottom + 16.dp else bottomInset ?: (systemBottom + 116.dp),
                            ).onSizeChanged { updateNoticeHeight = with(density) { it.height.toDp() } },
                        ) {
                            com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
                                com.github.tvbox.osc.mobile.plugins.manager.PluginUpdateNotice(
                                    names = previewUpdateNames,
                                    onOpenMarket = { (activity as? MainActivity)?.openPluginMarket() },
                                    onDismiss = { (activity as? MainActivity)?.dismissHomeUpdates() },
                                    onIgnoreVersions = { (activity as? MainActivity)?.ignoreHomeUpdates() },
                                    onDisableNotices = { (activity as? MainActivity)?.setHomeUpdateNoticesEnabled(false) },
                                )
                            }
                        }
                    }
                    com.github.tvbox.osc.mobile.ui.home.HomePushOverlay(
                        onPush = { showPush = true },
                        modifier = Modifier.padding(
                            start = maxOf(railInset, safeStartInset(ignoreVisibility = true)) + 6.dp,
                            end = maxOf(railEndInset, safeEndInset(ignoreVisibility = true)) + 6.dp,
                            top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding() +
                                if (tvMode) 96.dp else 64.dp,
                            bottom = (if (shellLandscape) systemBottom + 16.dp else bottomInset ?: (systemBottom + 116.dp)) +
                                (if (updates.isNotEmpty()) updateNoticeHeight + 12.dp else 0.dp),
                        ),
                    )
                }
                if (openingItem != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
                }
                } // LocalNavRailInset
            }

            Page.Detail -> WallpaperBackground(
                Modifier.fillMaxSize(),
                hazeState = hazeState,
            ) {
                val playbackSession = globalPlayer.session
                val detailActive = page == Page.Detail && tmdbStack.isEmpty()
                val book = detailState.reading
                if (book != null) {
                    LaunchedEffect(book) { playbackSession?.pause() }
                    val reader = com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.episodeReaders[book.kind]
                    reader?.invoke(book, detailVm::closeReading)
                } else if (playbackSession == null) {
                    // 仅当详情页真正处于前台（且无 TMDB 覆盖层占用）时按需准备会话，
                    // 防止底层详情页在 TMDB 起播后反复重建并抢占播放权。
                    LaunchedEffect(detailItem, detailActive) {
                        if (detailActive) globalPlayer.prepareOwner(detailItem)
                    }
                } else {
                DetailScreen(
                    state = detailState,
                    playbackState = detailVm.state,
                    showKey = detailItem?.let { "${it.sourceKey}#${it.id}" }.orEmpty(),
                    onBack = leaveDetail,
                    onRetry = detailVm::retry,
                    onSelectSource = detailVm::selectSource,
                    onSelectQuality = detailVm::selectQuality,
                    onSelectEpisode = detailVm::selectEpisode,
                    onPlay = detailVm::play,
                    onConfirmSharedResume = detailVm::confirmSharedResume,
                    onRejectSharedResume = detailVm::rejectSharedResume,
                    onCancelFallback = detailVm::cancelFallbackSearch,
                    onPlaybackError = detailVm::onPlaybackError,
                    onRefreshLive = detailVm::refreshLivePlayback,
                    onPreloadProgress = detailVm::onPreloadProgress,
                    onAttachSeamlessDriver = detailVm::attachSeamlessDriver,
                    onAdoptSeamless = detailVm::adoptSeamlessTransition,
                    onRecoverPreload = detailVm::recoverFailedPreload,
                    onAbortQueuedPreload = detailVm::abortQueuedPreload,
                    onEpisodePlaybackReady = detailVm::onEpisodePlaybackReady,
                    onPlaybackFailed = detailVm::autoSwitchSourceOnFailure,
                    preloadStatusProvider = detailVm::preloadStatusText,
                    onPrimeEpisode = { index -> detailVm.play(index, autoplay = false) },
                    onToggleReversed = detailVm::toggleReversed,
                    onToggleEpisodeLayout = detailVm::toggleEpisodeLayout,
                    onToggleSummary = detailVm::toggleSummary,
                    onLoadRecommend = detailVm::loadRecommend,
                    onQuickSearch = detailVm::quickSearchMulti,
                    onQuickSelectSource = detailVm::selectQuickSource,
                    onOpenItem = openItem,
                    onOpenTmdbDetail = openTmdbDetail,
                    onOpenPersonSheet = { personId, name -> personSheet = personId to name },
                    onOpenTmdbPlot = { tmdbId, isMovie, title ->
                        tmdbPlotPanel = Triple(tmdbId, isMovie, title)
                        tmdbPlotVisible = true
                    },
                    isFavorite = detailState.isFavorite,
                    onToggleFavorite = detailVm::toggleFavorite,
                    onOpenVodLink = ::openVodLink,
                    externalSession = playbackSession,
                    surfaceActive = page == Page.Detail,
                )
                if (openingItem != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
                }
            }

            Page.ApiList -> WallpaperBackground(Modifier.fillMaxSize()) {
                ApiConfigScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onApplied = {
                        activity?.let { homeVm.load(it) }
                    },
                )
            }

            Page.LiveConfig -> WallpaperBackground(Modifier.fillMaxSize()) {
                LiveConfigScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onSaved = {
                        tab = Tab.Channel
                        navForward = false
                        page = Page.Tabs
                    },
                )
            }

            Page.TmdbConfig -> WallpaperBackground(Modifier.fillMaxSize()) {
                TmdbConfigScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenSourceMatch = {
                        navForward = true
                        page = Page.TmdbSourceMatch
                    },
                )
            }

            Page.TmdbSourceMatch -> WallpaperBackground(Modifier.fillMaxSize()) {
                TmdbSourceMatchScreen(onBack = {
                    navForward = false
                    page = settingsParent(Page.TmdbConfig)
                })
            }

            Page.Extension -> {
                val extension = extensionPage?.let { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.page(it) }
                val close: () -> Unit = {
                    navForward = false
                    page = Page.Tabs
                }
                if (extension == null) LaunchedEffect(Unit) { close() }
                else ExtensionPageHost(extension, close)
            }

            Page.SpecialSources -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.SpecialSourceAssignments(specialSites, specialCatalog, onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            // 主题页不铺壁纸，底色直接展示当前主题
            Page.ThemeSetting -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.settings.ThemeSettingScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.RfwTheme -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.home.RfwThemeScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.NavigationSetting -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                com.github.tvbox.osc.mobile.ui.settings.NavigationSettingScreen(
                    items = navigationItems,
                    onBack = { navForward = false; page = Page.Tabs },
                )
            }

            Page.BackupSync -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.BackupSyncScreen(
                    onBack = { navForward = false; page = Page.Tabs },
                    onLocalBackup = backupActions.backup,
                    onLocalRestore = backupActions.restore,
                )
            }

            Page.PlaybackSetting -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.PlaybackSettingScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenEpisodeRules = {
                        navForward = true
                        page = Page.EpisodeRuleSetting
                    },
                )
            }

            Page.AiSubtitle -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.AiSubtitleSettingScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                )
            }

            Page.EpisodeRuleSetting -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.EpisodeRuleSettingScreen(onBack = {
                    navForward = false
                    page = settingsParent(Page.PlaybackSetting)
                })
            }

            Page.CacheManage -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.CacheManageScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    // 爬虫包清掉后按接口重新拉一遍，不然首页还是旧的 spider
                    onSpiderCleared = { activity?.let { homeVm.load(it, force = true) } },
                )
            }

            Page.Downloads -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.download.DownloadScreen(
                    onBack = { navForward = false; page = Page.Tabs },
                    onPlayOffline = { task ->
                        // 离线播放：本地文件走现有本地视频播放入口
                        val uri = android.net.Uri.fromFile(java.io.File(task.localPath))
                        runCatching {
                            openPlaybackItem(com.github.tvbox.osc.mobile.data.push.localVideoItem(context, uri))
                        }.onFailure {
                            Toast.makeText(context, "离线文件打不开：${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }

            Page.LogSettings -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.LogSettingScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.Changelog -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.ChangelogScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.Sponsors -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.SponsorsScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.DanmakuStyleSetting -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.DanmakuStyleSettingScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            // 壁纸设置/壁纸库页本体不铺壁纸，仅保持主题底色
            Page.WallpaperSetting -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.settings.WallpaperSettingScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenLibrary = {
                        navForward = true
                        page = Page.WallpaperLibrary
                    },
                )
            }

            Page.WallpaperLibrary -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperLibraryScreen(onBack = {
                    navForward = false
                    page = settingsParent(Page.WallpaperSetting)
                })
            }

            Page.NodeWebview -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )

            Page.Search -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.search.SearchScreen(
                    vm = searchVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenItem = openItem,
                )
            }

            Page.SourceFolder -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.search.FolderBrowseScreen(
                    state = browseState,
                    onBack = {
                        if (!browseVm.back()) {
                            navForward = false
                            page = browseOrigin
                        }
                    },
                    onRetry = browseVm::retry,
                    onLoadMore = browseVm::loadMore,
                    onOpenItem = { item ->
                        // 文件夹里的文件夹继续往下钻，别重开一层
                        openVodItem(item) { folderItem -> browseVm.openFolder(folderItem) }
                    },
                )
            }

            Page.Favorite -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.library.FavoriteScreen(
                    vm = libraryVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenItem = { openLibraryItem(it) },
                    tmdbMatchAvailable = TmdbApi.isConfigured && TmdbStore.integrationEnabled,
                    onMatchTmdb = { favoriteTmdbTarget = it },
                )
                if (libraryRequest != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
            }

            Page.History -> androidx.compose.runtime.key(activeApiUrl) {
                WallpaperBackground(Modifier.fillMaxSize()) {
                    com.github.tvbox.osc.mobile.ui.library.HistoryScreen(
                        vm = libraryVm,
                        historyApi = activeApiUrl.trim(),
                        onBack = {
                            navForward = false
                            page = Page.Tabs
                        },
                        onOpenHistory = { openLibraryItem(it.vodItem, it) },
                    )
                    if (libraryRequest != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                    }
                }
            }
        }
            }
            }
        }

        // TMDB 匹配进度条与 HUD 放在根层，首页、搜索、文件夹和收藏页共用
        if (tmdbMatchLoading != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
        }
        tmdbMatchLoading?.let { name ->
            if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
                com.github.tvbox.osc.mobile.ui.modern.ModernMatchingHud(name)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "正在匹配影视信息…\n$name",
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.7f))
                            .padding(horizontal = 22.dp, vertical = 16.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 14.sp,
                    )
                }
            }
        }

        // TMDB 全屏覆盖层：栈非空时盖在当前页上面（内层页面不 dispose，
        // 播放详情页进 TMDB 后返回，播放器原地继续播）
        CompositionLocalProvider(LocalGlobalTmdbInline provides tmdbInline) {
            TmdbNavigationOverlay(top = tmdbStack.lastOrNull(), forward = navForward, onBack = popTmdb) { top ->
                TmdbStackHost(
                    top = top,
                    isTop = top == tmdbStack.lastOrNull(),
                    hazeState = hazeState,
                    onBack = popTmdb,
                    onOpenPerson = { personId -> tmdbStack = tmdbStack + TmdbRoute.Person(personId) },
                    onOpenSeason = { tvId, seasonNumber ->
                        tmdbStack = tmdbStack + TmdbRoute.Season(tvId, seasonNumber, null)
                    },
                    onOpenItem = { id, isMovie ->
                        // 猜你喜欢/人物作品：不带站源关联
                        navForward = true
                        tmdbStack = tmdbStack + TmdbRoute.Detail(id, isMovie, null)
                    },
                    onPickSource = { route, item ->
                        if (tmdbStack.lastOrNull() == route) {
                            val ref = TmdbVodRef(item.sourceKey, item.vodId, item.vodName, item.pic)
                            tmdbStack = tmdbStack.dropLast(1) + TmdbRoute.Detail(route.tmdbId, route.isMovie, ref)
                        }
                    },
                    onOpenEditMatch = { route -> tmdbEditMatchFor = route },
                    onSkipTmdb = { ref ->
                        // 元数据加载失败也能直接拉取站源详情，不再经过 TMDB 导航或播放流程。
                        val item = VodItem(
                            id = ref.vodId,
                            name = ref.vodName.orEmpty(),
                            pic = ref.pic.orEmpty(),
                            note = "",
                            year = 0,
                            type = "",
                            area = "",
                            sourceKey = ref.sourceKey.orEmpty(),
                            tag = "",
                        )
                        if (tmdbStack.lastOrNull() == top) {
                            tmdbStack = emptyList()
                            val resume = (top as? TmdbRoute.Detail)?.historyResume
                            if (resume == null) openVodDetail(item) else openLibraryDetail(item, resume)
                        }
                    },
                    onPlayVod = { vodRef, meta ->
                        // 非内联模式：进 VOD 详情页
                        scope.launch {
                            val item = VodItem(
                                id = vodRef.vodId,
                                name = vodRef.vodName ?: meta.title,
                                pic = vodRef.pic ?: "",
                                note = "",
                                year = 0,
                                type = "",
                                area = "",
                                sourceKey = vodRef.sourceKey ?: "",
                                tag = "",
                                action = null,
                            )
                            detailVm.openWithTmdb(
                                item,
                                detailVm.sourceNameOf(item.sourceKey),
                                meta,
                                onReady = {},
                                onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                            )
                            detailItem = item
                            tmdbStack = emptyList()
                            enterDetail()
                        }
                    },
                    onOpenPersonSheet = { personId, name -> personSheet = personId to name },
                    onPlayWithoutSource = { meta ->
                        // 无关联站源：
                        // 有绑定站源→只在该源快搜，1 个结果直接进 VOD 详情播放、多个弹窗选、
                        // 0 个/失败跳多站源搜索自动搜；无绑定站源→直接跳搜索页自动搜。
                        // 绑定源本身是豆瓣荐片这类无播放资源推荐源时跳过绑定搜索，直接全局搜可播放站源
                        val preferred = com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.preferredPlaySource()
                        val boundKey = preferred?.sourceKey.orEmpty()
                        val boundName = preferred?.sourceName.orEmpty()
                        fun goSearch() {
                            searchVm.onInput(meta.title)
                            searchVm.search(meta.title, allSources = true)
                            navForward = true
                            tmdbStack = emptyList()
                            page = Page.Search
                        }
                        val boundBean = if (boundKey.isEmpty()) null else com.github.tvbox.osc.api.ApiConfig.get().getSource(boundKey)
                        if (boundBean != null && !boundBean.isRecommendOnlySource()) {
                            Toast.makeText(context, "在 $boundName 搜索中…", Toast.LENGTH_SHORT).show()
                            scope.launch {
                                val results = searchVm.quickSearch(meta.title, boundKey)
                                when {
                                    results.isEmpty() -> {
                                        Toast.makeText(context, "$boundName 未找到“${meta.title}”，跳转搜索", Toast.LENGTH_SHORT).show()
                                        goSearch()
                                    }
                                    results.size == 1 -> playBoundResult(results.first(), meta)
                                    else -> {
                                        boundSearchTitle = meta.title
                                        boundSearchSourceName = boundName
                                        boundSearchMeta = meta
                                        boundSearchResults = results
                                    }
                                }
                            }
                        } else {
                            goSearch()
                        }
                    },
                )
            }
        }

        val vodMiniSession = globalPlayer.session.takeIf { globalPlayer.isActiveForMini() }
        val tmdbMiniSession = tmdbInline.session.takeIf { tmdbInline.isActiveForMini() }
        val topTmdbDetail = tmdbStack.lastOrNull() as? TmdbRoute.Detail
        val tmdbOwnerBinding = tmdbInline.owner?.binding
        val tmdbOwnerOnTop = topTmdbDetail != null && tmdbOwnerBinding != null &&
            TmdbPlaybackBinding.from(topTmdbDetail.tmdbId, topTmdbDetail.isMovie, topTmdbDetail.vodRef) == tmdbOwnerBinding
        // 直播、短剧或系统画中画独占播放器时，暂停并暂时收起站内小窗，避免双音轨/SurfaceView 冲突。
        val exclusivePlayerActive = liveFullscreen ||
            PipController.inPip ||
            (page == Page.Tabs && tmdbStack.isEmpty() && (tab == Tab.Channel || tab == Tab.ShortDrama))
        // 完整内联播放器显示在 TMDB 页内时，小窗让位；离开页面或收起为小窗后恢复。
        val showTmdbMini = tmdbMiniSession != null &&
            !(tmdbInline.showInline && tmdbOwnerOnTop) &&
            !exclusivePlayerActive
        val showVodMini = vodMiniSession != null && page != Page.Detail && !exclusivePlayerActive
        val usingTmdbMini = showTmdbMini
        val miniSession = when {
            showTmdbMini -> tmdbMiniSession
            showVodMini -> vodMiniSession
            else -> null
        }
        val activeBackgroundMini = when {
            tmdbMiniSession != null && !(tmdbInline.showInline && tmdbOwnerOnTop) -> tmdbMiniSession
            vodMiniSession != null && page != Page.Detail -> vodMiniSession
            else -> null
        }
        LaunchedEffect(exclusivePlayerActive, activeBackgroundMini) {
            if (exclusivePlayerActive && activeBackgroundMini != null && activeBackgroundMini.playing) {
                activeBackgroundMini.pause()
            }
        }
        if (crossAreaMiniEnabled && miniSession != null &&
            vpmMiniLayout?.visible != false
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val shellWindow = windowLayout()
                val customNav = navigationConfig.enabled
                // TV 版：顶部胶囊导航替代底栏/侧栏/自定义导航，壳恒按横屏排版
                val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
                val shellLandscape = tvMode || if (!customNav) shellWindow.landscape else when (navigationConfig.position) {
                    NavPosition.AUTO -> shellWindow.landscape || shellWindow.wide
                    NavPosition.BOTTOM -> false
                    NavPosition.SIDE -> true
                }
                val tabsNavVisible = page == Page.Tabs && tmdbStack.isEmpty() && !homeSubPage && tab != Tab.ShortDrama
                val hasBottomNav = tabsNavVisible && !shellLandscape
                val endRail = !tvMode && customNav && navigationConfig.railOnRight
                val railEdgeGap = if (customNav && navigationConfig.layout != NavLayout.DOCKED) 8.dp else 0.dp
                val railSizeDp = if (customNav) navigationConfig.railWidthDp.dp + railEdgeGap else NavRailWidth
                val startRailDp = if (!tvMode && tabsNavVisible && shellLandscape && !endRail) railSizeDp else 0.dp
                val endRailDp = if (!tvMode && tabsNavVisible && shellLandscape && endRail) railSizeDp else 0.dp
                val imeBottomPx = WindowInsets.ime.getBottom(density).toFloat()
                val bottomNavClearanceDp = if (!hasBottomNav) {
                    12.dp
                } else if (customNav) {
                    val gap = if (navigationConfig.layout == NavLayout.DOCKED) 0.dp else navigationConfig.bottomGapDp.dp
                    navigationBarHeight(navigationConfig) + gap + 12.dp
                } else {
                    88.dp
                }
                val bounds = MiniPlayerBounds(
                    containerWidthPx = constraints.maxWidth.toFloat(),
                    containerHeightPx = constraints.maxHeight.toFloat(),
                    startInsetPx = with(density) { (safeStartInset() + startRailDp).toPx() },
                    endInsetPx = with(density) { (safeEndInset() + endRailDp).toPx() },
                    topInsetPx = with(density) {
                        // TV 顶部导航占位，小窗不压到顶栏上
                        (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
                            if (tvMode && tabsNavVisible) 84.dp else 0.dp).toPx()
                    },
                    bottomInsetPx = with(density) {
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx()
                    },
                    imeBottomPx = imeBottomPx,
                    bottomGapPx = with(density) { bottomNavClearanceDp.toPx() },
                    marginPx = with(density) { 12.dp.toPx() },
                    minLongBasePx = with(density) { MiniPlayerMinLongSide.toPx() },
                    maxLongCapPx = with(density) { MiniPlayerMaxLongSide.toPx() },
                    defaultLongPx = with(density) { MiniPlayerDefaultLongSide.toPx() },
                )
                val minHeightForImePx = with(density) { 80.dp.toPx() }
                if (!bounds.shouldHideForIme(minHeightForImePx)) {
                    val currentLong = bounds.clampLongPx(miniLongSidePx, miniPortrait)
                    var widthPx = bounds.widthFor(currentLong, miniPortrait)
                    var heightPx = bounds.heightFor(currentLong, miniPortrait)
                    // VPM player.music 布局：尺寸优先于小窗默认/拖拽尺寸；
                    // 位置只在用户未拖动时按锚点落位，拖动后以用户位置为准。
                    vpmMiniLayout?.let { layout ->
                        if (layout.width > 0) {
                            widthPx = with(density) { layout.width.dp.toPx() }
                                .coerceAtMost(bounds.usableWidth)
                            if (layout.height <= 0 && !miniPortrait) {
                                heightPx = widthPx * 9f / 16f
                            }
                        }
                        if (layout.height > 0) {
                            heightPx = with(density) { layout.height.dp.toPx() }
                                .coerceAtMost(bounds.usableHeight)
                        }
                    }
                    val layoutPosition = if (miniPosition == null &&
                        vpmMiniLayout?.mode ==
                        com.fongmi.vodplus.module.player.PlayerLayout.Mode.FLOATING
                    ) {
                        val layout = vpmMiniLayout!!
                        val offsetXPx = with(density) { layout.x.dp.toPx() }
                        val offsetYPx = with(density) { layout.y.dp.toPx() }
                        val x = when (layout.anchor) {
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.TOP_LEFT,
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.BOTTOM_LEFT ->
                                bounds.minX + offsetXPx
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.TOP_RIGHT,
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.BOTTOM_RIGHT ->
                                bounds.maxRight - widthPx - offsetXPx
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.CENTER ->
                                (bounds.containerWidthPx - widthPx) / 2f + offsetXPx
                        }
                        val y = when (layout.anchor) {
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.TOP_LEFT,
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.TOP_RIGHT ->
                                bounds.minY + offsetYPx
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.BOTTOM_LEFT,
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.BOTTOM_RIGHT ->
                                bounds.maxBottom - heightPx - offsetYPx
                            com.fongmi.vodplus.module.player.PlayerLayout.Anchor.CENTER ->
                                (bounds.containerHeightPx - heightPx) / 2f + offsetYPx
                        }
                        Offset(
                            x.coerceIn(bounds.minX, (bounds.maxRight - widthPx).coerceAtLeast(bounds.minX)),
                            y.coerceIn(bounds.minY, (bounds.maxBottom - heightPx).coerceAtLeast(bounds.minY)),
                        )
                    } else {
                        null
                    }
                    val visible = layoutPosition
                        ?: bounds.resolvePosition(miniPosition, widthPx, heightPx)
                    val visibleOffset = IntOffset(visible.x.roundToInt(), visible.y.roundToInt())
                    val widthDp = with(density) { widthPx.toDp() }
                    val heightDp = with(density) { heightPx.toDp() }
                    val onMiniDrag: (Offset) -> Unit = { delta ->
                        miniPosition = bounds.drag(miniPosition, delta, widthPx, heightPx)
                    }
                    val onMiniResize: (Offset) -> Unit = { delta ->
                        val (nextPos, nextLong) = bounds.resize(
                            storedPosition = miniPosition,
                            storedLongSidePx = miniLongSidePx,
                            delta = delta,
                            portrait = miniPortrait,
                        )
                        miniPosition = nextPos
                        miniLongSidePx = nextLong
                    }
                    val onToggleOrientation: () -> Unit = {
                        val (nextPos, nextLong, nextPortrait) = bounds.toggleOrientation(
                            storedPosition = miniPosition,
                            storedLongSidePx = miniLongSidePx,
                            currentPortrait = miniPortrait,
                        )
                        miniPosition = nextPos
                        miniLongSidePx = nextLong
                        miniPortrait = nextPortrait
                    }
                    MiniPlayerHost(
                        session = miniSession,
                        portrait = miniPortrait,
                        onExpand = expandGlobalMini,
                        onClose = {
                            if (usingTmdbMini) {
                                tmdbInline.close()
                            } else {
                                globalPlayer.close()
                                detailVm.close(keepPlayback = false)
                            }
                        },
                        onDrag = onMiniDrag,
                        onResize = onMiniResize,
                        onToggleOrientation = onToggleOrientation,
                        surfaceSyncKey = visibleOffset,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .absoluteOffset { visibleOffset }
                            .size(width = widthDp, height = heightDp)
                            // VPM player.music：圆角裁剪与纯色底（backdrop）。
                            .then(
                                if ((vpmMiniLayout?.radius ?: 0) > 0) {
                                    Modifier.clip(
                                        RoundedCornerShape(vpmMiniLayout!!.radius.dp),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .then(
                                vpmMiniLayout?.backdrop?.let { argb ->
                                    Modifier.background(Color(argb))
                                } ?: Modifier,
                            ),
                    )
                }
            }
        }

        // 悬浮实时日志球：挂在这个根 Box 的最后一个子项，保证盖在任意页面和 TMDB 全屏层之上；
        // 开关关着时函数内部直接 return，不占用任何测量/绘制开销。
        com.github.tvbox.osc.mobile.ui.settings.FloatingLogOverlayHost(
            onOpenFullLog = {
                navForward = true
                page = Page.LogSettings
            },
        )
    }

    // WebView 独立覆盖在页面层，不参与转场
    if (page == Page.NodeWebview) {
        nodeWebviewUrl?.let { url ->
            com.github.tvbox.osc.mobile.ui.node.NodeWebviewScreen(
                url = url,
                title = nodeWebviewTitle,
                onBack = closeNodeWebview,
            )
        }
    }

    // Show the loading overlay globally, including a fresh application launch.
    // ApiList presents the same dialog for its activation transaction.
    // 冷启动铺着上次的首页时不弹：页面照常可看可滑，点条目会等服务就绪后再打开。
    if (page != Page.ApiList && !homeState.fromSnapshot &&
        (nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Preparing ||
            nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Starting)) {
        com.github.tvbox.osc.mobile.ui.node.NodeLoadingDialog(
            nodeState.step.ifBlank { "正在启动 Node.js 服务..." },
        )
    }

    if (showApiPicker) {
        ApiPickerDialog(
            lines = apiLines,
            activeUrl = activeApiUrl,
            onDismiss = { showApiPicker = false },
            onManage = {
                showApiPicker = false
                apiVm.refresh()
                navForward = true
                page = Page.ApiList
            },
            onSwitch = { line ->
                showApiPicker = false
                activity?.let { act ->
                    apiVm.apply(line, act) {
                        homeVm.load(act)
                        Toast.makeText(context, "已切换到\"${line.name}\"", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (showAbout) {
        AboutDialog(
            version = versionName(context),
            onDismiss = { showAbout = false },
        )
    }

    if (showFirstLetter) {
        OpenSourceEnvelopeDialog(
            onClose = { showFirstLetter = false },
            onDestroyForever = { showFirstLetter = false },
        )
    }

    if (showPush) {
        com.github.tvbox.osc.mobile.ui.push.PushDialog(
            onDismiss = { pendingLocalVideo = null; showPush = false },
            openingLocalVideo = pendingLocalVideo != null,
            onLocalVideo = {
                try {
                    localVideoPicker.launch(arrayOf("video/*"))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "未找到系统文件选择器", Toast.LENGTH_SHORT).show()
                }
            },
            onConfirm = { content, customName ->
                pendingLocalVideo = null
                showPush = false
                playPush(content, customName)
            },
        )
    }

    // 匹配失败弹窗（手动搜索/跳过）及推送视频首次打开的关联提示
    tmdbMatchFailed?.let { failed ->
        TmdbMatchFailedSheet(
            title = failed.title,
            sourceKey = failed.sourceKey,
            vodId = tmdbPendingItem?.id.orEmpty(),
            pushManualPrompt = tmdbMatchFailedIsPushPrompt,
            onDismiss = {
                tmdbMatchFailed = null
                tmdbMatchFailedIsPushPrompt = false
            },
            onSkip = {
                // 跳过：直接进 VOD 详情页
                tmdbPendingItem?.let { openVodDetail(it) }
            },
            onMatched = { tmdbId, isMovie ->
                val item = tmdbPendingItem
                val saved = item?.let { TmdbStore.getSavedMatch(it.sourceKey, it.id) }
                if (item != null && saved != null) {
                    libraryVm.syncFavoriteFromTmdbMatch(item.sourceKey, item.id, saved)
                }
                val vodRef = item?.let {
                    val (mergedName, mergedPic) = if (saved != null) {
                        com.github.tvbox.osc.mobile.data.mergeFavoriteTmdbMetadata(
                            currentName = it.name,
                            currentPic = it.pic,
                            tmdbTitle = saved.title,
                            tmdbPosterUrl = TmdbApi.getImageUrl(saved.posterPath, "w500"),
                        )
                    } else {
                        it.name to it.pic
                    }
                    TmdbVodRef(it.sourceKey, it.id, mergedName, mergedPic)
                }
                openTmdbDetail(tmdbId, isMovie, vodRef)
            },
        )
    }

    // 网络错误弹窗（重试/进入详情页）
    tmdbNetworkError?.let { error ->
        AlertDialog(
            onDismissRequest = { tmdbNetworkError = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("网络连接失败") },
            text = { Text("TMDB 服务暂时无法访问") },
            confirmButton = {
                TextButton(onClick = {
                    tmdbNetworkError = null
                    // 重试：重新走一次匹配链
                    val item = tmdbPendingItem
                    if (item != null) {
                        if (page == Page.Favorite) openLibraryItem(item) else openItem(item)
                    }
                }) { Text("重试") }
            },
            dismissButton = {
                TextButton(onClick = {
                    tmdbNetworkError = null
                    tmdbPendingItem?.let { openVodDetail(it) }
                }) { Text("进入详情页") }
            },
        )
    }

    // 编辑匹配弹窗（TMDB 详情页）
    tmdbEditMatchFor?.let { route ->
        val previousMatch = remember(route.vodRef?.sourceKey, route.vodRef?.vodId) {
            route.vodRef?.let { TmdbStore.getSavedMatch(it.sourceKey, it.vodId) }
        }
        TmdbEditMatchSheet(
            defaultQuery = route.vodRef?.vodName ?: "",
            sourceKey = route.vodRef?.sourceKey,
            vodId = route.vodRef?.vodId ?: "",
            onDismiss = { tmdbEditMatchFor = null },
            onMatched = { tmdbId, isMovie ->
                val ref = route.vodRef
                val saved = ref?.let { TmdbStore.getSavedMatch(it.sourceKey, it.vodId) }
                if (ref != null && saved != null) {
                    libraryVm.syncFavoriteFromTmdbMatch(ref.sourceKey, ref.vodId, saved, previousMatch)
                }
                val updatedRef = if (ref != null && saved != null) {
                    val (mergedName, mergedPic) = com.github.tvbox.osc.mobile.data.mergeFavoriteTmdbMetadata(
                        currentName = ref.vodName,
                        currentPic = ref.pic,
                        tmdbTitle = saved.title,
                        tmdbPosterUrl = TmdbApi.getImageUrl(saved.posterPath, "w500"),
                        previousTmdbTitle = previousMatch?.title,
                        previousTmdbPosterUrl = previousMatch?.let { TmdbApi.getImageUrl(it.posterPath, "w500") },
                    )
                    ref.copy(vodName = mergedName, pic = mergedPic)
                } else {
                    ref
                }
                tmdbEditMatchFor = null
                // 编辑匹配后替换当前详情页
                tmdbStack = tmdbStack.dropLast(1) + TmdbRoute.Detail(tmdbId, isMovie, updatedRef)
            },
        )
    }

    // 收藏页直接发起的手动 TMDB 匹配
    favoriteTmdbTarget?.let { target ->
        val previousMatch = remember(target.sourceKey, target.vodId) {
            TmdbStore.getSavedMatch(target.sourceKey, target.vodId)
        }
        TmdbEditMatchSheet(
            defaultQuery = target.name,
            sourceKey = target.sourceKey,
            vodId = target.vodId,
            sheetTitle = if (target.hasTmdbMatch) "修改 TMDB 匹配" else "匹配 TMDB",
            onDismiss = { favoriteTmdbTarget = null },
            onMatched = { tmdbId, isMovie ->
                favoriteTmdbTarget = null
                val saved = TmdbStore.getSavedMatch(target.sourceKey, target.vodId)
                if (saved != null) {
                    libraryVm.syncFavoriteFromTmdbMatch(target.sourceKey, target.vodId, saved, previousMatch)
                }
                val (mergedName, mergedPic) = if (saved != null) {
                    com.github.tvbox.osc.mobile.data.mergeFavoriteTmdbMetadata(
                        currentName = target.name,
                        currentPic = target.pic,
                        tmdbTitle = saved.title,
                        tmdbPosterUrl = TmdbApi.getImageUrl(saved.posterPath, "w500"),
                        previousTmdbTitle = previousMatch?.title,
                        previousTmdbPosterUrl = previousMatch?.let { TmdbApi.getImageUrl(it.posterPath, "w500") },
                    )
                } else {
                    target.name to target.pic
                }
                openTmdbDetail(tmdbId, isMovie, TmdbVodRef(target.sourceKey, target.vodId, mergedName, mergedPic))
            },
        )
    }

    // 播放器「剧情」侧边面板：先收动画再卸载内容
    tmdbPlotPanel?.let { (plotId, plotIsMovie, plotTitle) ->
        BackHandler(enabled = tmdbPlotVisible) { tmdbPlotVisible = false }
        com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlotSidePanel(
            tmdbId = plotId,
            isMovie = plotIsMovie,
            title = plotTitle,
            visible = tmdbPlotVisible,
            onDismiss = { tmdbPlotVisible = false },
            onOpenPersonSheet = { personId, name -> personSheet = personId to name },
        )
    }
    LaunchedEffect(tmdbPlotVisible) {
        if (!tmdbPlotVisible) {
            kotlinx.coroutines.delay(AppMotion.Duration.toLong())
            tmdbPlotPanel = null
        }
    }

    // 人物弹窗（VOD 详情剧情 tab / TMDB 内联选集页点演员）
    personSheet?.let { (personId, name) ->
        TmdbPersonSheet(
            personId = personId,
            initialName = name,
            onDismiss = { personSheet = null },
            onOpenItem = { id, isMovie ->
                personSheet = null
                openTmdbDetail(id, isMovie, null)
            },
            // 只有竖屏详情页播放器整宽贴顶，人物面板才从播放器下缘开始；横屏分栏按普通底部弹层
            anchorTop = if (
                page == Page.Detail &&
                com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().portrait
            ) {
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
                    LocalConfiguration.current.screenWidthDp.dp * 9f / 16f
            } else {
                null
            },
        )
    }

    // 简介超链接的分类列表
    vodLinkCategory?.takeIf { !(vodLinkUnderDetail && page == Page.Detail) }?.let { (sourceKey, span) ->
        com.github.tvbox.osc.mobile.ui.detail.VodLinkCategoryScreen(
            state = vodLinkState,
            onBack = { vodLinkCategory = null; vodLinkUnderDetail = false },
            onRetry = vodLinkVm::retry,
            onLoadMore = vodLinkVm::loadMore,
            onOpenItem = { item ->
                // 列表留着，详情退出时回到这里
                vodLinkUnderDetail = true
                openVodItem(item.copy(sourceKey = item.sourceKey.ifEmpty { sourceKey }))
            },
        )
    }

    // 绑定站源快搜多结果选择弹窗
    boundSearchResults?.let { results ->
        BoundSourceResultSheet(
            results = results,
            sourceName = boundSearchSourceName,
            onDismiss = { boundSearchResults = null },
            onPlay = { item ->
                boundSearchResults = null
                boundSearchMeta?.let { playBoundResult(item, it) }
            },
            onMultiSearch = {
                boundSearchResults = null
                searchVm.onInput(boundSearchTitle)
                searchVm.search(boundSearchTitle)
                navForward = true
                tmdbStack = emptyList()
                page = Page.Search
            },
        )
    }

    // VPM 全部入口弹窗（showAll）：宿主入口 + 模块 tab 入口。
    if (showVpmEntries) {
        val entries = buildList {
            add("host.home" to "首页")
            add("host.live" to "直播")
            add("host.search" to "搜索")
            add("host.history" to "历史")
            add("host.favorites" to "收藏")
            add("host.settings" to "设置")
            add("host.modules" to "扩展模块")
            add("host.files" to "本地文件")
            vpmModuleTabs.forEach { (moduleId, tab) ->
                add("module:$moduleId:${tab.id}" to tab.title)
            }
            if (vpmDefaultHomeId != null) {
                add("vpm.original" to "原始首页（临时）")
                add("host.reset" to "恢复官方首页")
            }
            add("host.exit" to "退出")
        }
        AlertDialog(
            onDismissRequest = { showVpmEntries = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("全部功能") },
            text = {
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    items(entries, key = { it.first }) { (id, label) ->
                        TextButton(
                            onClick = {
                                showVpmEntries = false
                                if (id == "vpm.original") {
                                    runCatching { VpmRuntime.requestOriginalHomeOnce() }
                                        .onFailure {
                                            vpmLog("requestOriginalHomeOnce failed", it)
                                        }
                                    vpmOriginalHomeOnce = true
                                    tab = Tab.Home
                                    page = Page.Tabs
                                } else {
                                    latestVpmHost.openEntry(id)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                label,
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVpmEntries = false }) { Text("关闭") }
            },
        )
    }

    // VPM 长按菜单弹窗：快搜 + 各模块菜单，selection 不含播放地址/凭据。
    vpmLongPressTarget?.let { (item, menus) ->
        AlertDialog(
            onDismissRequest = { vpmLongPressTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    item.name.replace(Regex("<[^>]*>"), ""),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = {
                            vpmLongPressTarget = null
                            openQuickSearch(item)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "快搜",
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    menus.forEach { menu ->
                        TextButton(
                            onClick = {
                                vpmLongPressTarget = null
                                runCatching {
                                    VpmRuntime.openMenu(
                                        context,
                                        menu,
                                        JSONObject()
                                            .put(
                                                "site",
                                                item.sourceKey.ifEmpty { homeState.sourceKey },
                                            )
                                            .put("id", item.id)
                                            .put("title", item.name)
                                            .put("poster", item.pic)
                                            .put(
                                                "year",
                                                if (item.year > 0) {
                                                    item.year.toString()
                                                } else {
                                                    item.yearText
                                                },
                                            )
                                            .put("type", item.type)
                                            .put("doubanId", ""),
                                    )
                                }.onFailure { vpmLog("openMenu failed", it) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                menu.title.ifBlank { menu.moduleName },
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vpmLongPressTarget = null }) { Text("取消") }
            },
        )
    }

    com.github.tvbox.osc.mobile.ui.action.ActionDialogHost()
    } // LocalExtensionNavigator
}

@Composable
internal fun ExtensionPageHost(page: ExtensionPage, onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
        if (page.wallpaper) {
            WallpaperBackground(Modifier.fillMaxSize()) { page.content(onBack) }
        } else {
            Box(Modifier.fillMaxSize().background(scheme.background)) { page.content(onBack) }
        }
    }
}

/** TMDB 栈渲染：栈顶页面 + 内联播放覆盖层 */
@Composable
private fun TmdbStackHost(
    top: TmdbRoute,
    isTop: Boolean,
    hazeState: HazeState,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onPickSource: (TmdbRoute.Detail, com.github.tvbox.osc.mobile.ui.tmdb.SourceSearchItem) -> Unit = { _, _ -> },
    onOpenEditMatch: (TmdbRoute.Detail) -> Unit,
    onPlayVod: (TmdbVodRef, TmdbPlayMeta) -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
    onPlayWithoutSource: (TmdbPlayMeta) -> Unit,
    onSkipTmdb: (TmdbVodRef) -> Unit,
) {
    when (top) {
        is TmdbRoute.Person -> WithUiStyle(UiStyle.CLASSIC) {
            TmdbPersonScreen(
                personId = top.personId,
                onBack = onBack,
                onOpenItem = onOpenItem,
            )
        }
        is TmdbRoute.Season -> WithUiStyle(UiStyle.CLASSIC) {
            TmdbSeasonScreen(
                tvId = top.tvId,
                seasonNumber = top.seasonNumber,
                tvName = top.tvName,
                onBack = onBack,
                onOpenPerson = onOpenPerson,
            )
        }
        is TmdbRoute.Detail -> TmdbDetailWithPlay(
            route = top,
            isTop = isTop,
            hazeState = hazeState,
            onBack = onBack,
            onOpenPerson = onOpenPerson,
            onOpenSeason = onOpenSeason,
            onOpenItem = onOpenItem,
            onPickSource = onPickSource,
            onOpenEditMatch = onOpenEditMatch,
            onPlayVod = onPlayVod,
            onOpenPersonSheet = onOpenPersonSheet,
            onPlayWithoutSource = onPlayWithoutSource,
            onSkipTmdb = onSkipTmdb,
        )
    }
}

private class TmdbInlinePlaybackRequest(val binding: TmdbPlaybackBinding) {
    var job: kotlinx.coroutines.Job? = null
    var requestId = 0
    var target: Triple<Int, Int, String>? = null
    var active = true

    fun invalidate() {
        ++requestId
        job?.cancel()
        job = null
        target = null
    }
}

/** TMDB 详情页 + 内联播放（内联开关开启且有站源影片时） */
@Composable
internal fun TmdbDetailWithPlay(
    route: TmdbRoute.Detail,
    isTop: Boolean = true,
    hazeState: HazeState,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onPickSource: (TmdbRoute.Detail, com.github.tvbox.osc.mobile.ui.tmdb.SourceSearchItem) -> Unit = { _, _ -> },
    onOpenEditMatch: (TmdbRoute.Detail) -> Unit,
    onPlayVod: (TmdbVodRef, TmdbPlayMeta) -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
    onPlayWithoutSource: (TmdbPlayMeta) -> Unit,
    onSkipTmdb: (TmdbVodRef) -> Unit,
) {
    val binding = TmdbPlaybackBinding.from(route.tmdbId, route.isMovie, route.vodRef)
    // TV 版去掉跨区域小屏播放（与 MobileRoot 一致）：内联播放返回直接停，不收成小窗。
    val crossAreaMiniEnabled = PlaybackPrefs.crossAreaMini &&
        !com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val vm: TmdbDetailViewModel = viewModel(key = binding.viewModelKey)
    // Read both states during composition even before the inline binding is ready.
    // Conditional delegated reads otherwise miss the asynchronous source-list update.
    val state = vm.state.collectAsStateWithLifecycle().value
    val inline = vm.inline.collectAsStateWithLifecycle().value
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val inlineMode = TmdbStore.inlinePlaybackActive && route.vodRef != null
    var previewSourceIndex by remember(binding, inlineMode) { mutableIntStateOf(inline.sourceIndex) }
    var episodeSheetOpen by remember(binding, inlineMode) { mutableStateOf(false) }
    // 选集面板两段式关闭：先收动画（统一 320ms）再卸载
    var episodeSheetMounted by remember(binding, inlineMode) { mutableStateOf(false) }
    var episodeSheetVisible by remember(binding, inlineMode) { mutableStateOf(false) }
    LaunchedEffect(episodeSheetOpen) {
        if (episodeSheetOpen) {
            episodeSheetMounted = true
            episodeSheetVisible = true
        } else {
            episodeSheetVisible = false
            kotlinx.coroutines.delay(AppMotion.Duration.toLong())
            episodeSheetMounted = false
        }
    }
    // 内联播放器：默认半屏停靠页面顶部，
    // 全屏由播放器控制条切换；返回键先退全屏、再退详情
    var inlineFullscreen by remember(binding, inlineMode) { mutableStateOf(false) }
    var inlinePlayerSheet by remember(binding, inlineMode) {
        mutableStateOf(com.github.tvbox.osc.mobile.ui.player.PlayerSheet.None)
    }
    BackHandler(enabled = inlineFullscreen) { inlineFullscreen = false }

    // 内联模式：进入即预加载 VOD 详情（按需在真正起播时才接管根层会话，浏览其他 TMDB 页不会误杀当前小窗）
    val globalTmdbInline = LocalGlobalTmdbInline.current
    LaunchedEffect(vm, binding, inlineMode) {
        if (inlineMode) {
            // Bind before loading, including when inline mode is enabled on an existing page.
            vm.start(route.tmdbId, route.isMovie, route.vodRef)
            vm.loadInlineVod()
        }
    }

    val localSession = remember(context, binding, inlineMode, globalTmdbInline) {
        if (inlineMode && globalTmdbInline == null) com.github.tvbox.osc.mobile.ui.player.PlayerSession(context) else null
    }
    val session = if (globalTmdbInline != null) {
        if (inlineMode) globalTmdbInline.sessionFor(binding) else null
    } else {
        localSession
    }
    var playingEpisode by remember(binding, inlineMode) {
        mutableStateOf(
            if (session != null && inline.playingSourceIndex >= 0 && inline.playingEpisodeIndex >= 0) {
                inline.playingSourceIndex to inline.playingEpisodeIndex
            } else {
                null
            },
        )
    }
    LaunchedEffect(session, inline.playingSourceIndex, inline.playingEpisodeIndex) {
        if (session != null && inline.playingSourceIndex >= 0 && inline.playingEpisodeIndex >= 0) {
            playingEpisode = inline.playingSourceIndex to inline.playingEpisodeIndex
            previewSourceIndex = inline.playingSourceIndex
        }
    }
    val inlinePlayback = remember(binding, inlineMode) { TmdbInlinePlaybackRequest(binding) }
    DisposableEffect(session) {
        vm.attachSeamlessDriver(session)
        onDispose {
            vm.attachSeamlessDriver(null)
            vm.clearPreloadState()
        }
    }
    // 只有页面本身离开组合时才取消旧请求/释放不再保留的会话；会话从
    // null 变有值的第一帧不能再把刚发出的起播请求作废。
    DisposableEffect(globalTmdbInline, binding, inlineMode, localSession) {
        onDispose {
            inlinePlayback.active = false
            inlinePlayback.invalidate()
            if (globalTmdbInline == null) {
                localSession?.release()
            } else {
                val current = globalTmdbInline.sessionFor(binding)
                val keep = crossAreaMiniEnabled && globalTmdbInline.isActiveForMini()
                globalTmdbInline.releaseOnPageExit(current, keep)
            }
        }
    }

    fun hasCurrentInlineBinding(): Boolean = inlineMode && inlinePlayback.active &&
        inlinePlayback.binding == binding &&
        vm.isInlineBoundTo(route.tmdbId, route.isMovie, route.vodRef)

    fun currentInlinePlayer(): com.github.tvbox.osc.mobile.ui.player.PlayerSession? =
        if (globalTmdbInline != null) {
            globalTmdbInline.sessionFor(binding)
        } else {
            session
        }

    fun ensureInlinePlayer(): com.github.tvbox.osc.mobile.ui.player.PlayerSession? =
        if (globalTmdbInline != null) {
            if (inlineMode) globalTmdbInline.prepare(route, binding) else null
        } else {
            session
        }

    val resume = route.historyResume
    fun playInlineEpisode(
        index: Int,
        lineIndex: Int = vm.inline.value.sourceIndex,
        startPositionMs: Long = 0L,
        bypassPreload: Boolean = false,
    ) {
        if (!hasCurrentInlineBinding()) return
        // 通知与自动续播在后台仍运行，集数必须从 ViewModel 读取，不能使用页面快照。
        val current = vm.inline.value
        val source = current.sources.getOrNull(lineIndex) ?: return
        val episode = source.episodes.getOrNull(index) ?: return
        resume?.consumed = true
        // 手动点选紧邻下一集或点「下一集」时，若 L3 无缝队列已就绪直接同实例瞬切（零封面零转圈）
        val existingPlayer = currentInlinePlayer()
        if (existingPlayer != null &&
            startPositionMs <= 0L && !bypassPreload &&
            lineIndex == current.playingSourceIndex &&
            existingPlayer.trySeamlessNext(index)
        ) {
            return
        }
        val target = Triple(lineIndex, index, episode.url)
        if (!bypassPreload && inlinePlayback.target == target && inlinePlayback.job?.isActive == true) return
        val requestId = ++inlinePlayback.requestId
        inlinePlayback.job?.cancel()
        inlinePlayback.target = target
        previewSourceIndex = lineIndex
        inlinePlayback.job = scope.launch {
            val payload = vm.consumeOrResolveInlinePlay(context, lineIndex, index, bypassPreload = bypassPreload)
            if (requestId != inlinePlayback.requestId || !hasCurrentInlineBinding()) return@launch
            val latest = vm.inline.value
            if (latest.sourceIndex != current.sourceIndex || latest.sources.getOrNull(lineIndex) !== source) return@launch
            if (payload == null) {
                Toast.makeText(context, "解析播放地址失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val player = ensureInlinePlayer() ?: return@launch
            // Keep the playing line/episode intact until the requested stream is ready.
            if (lineIndex != latest.sourceIndex) vm.selectInlineSource(lineIndex)
            vm.selectInlineEpisode(index)
            vm.setInlineQualities(payload.qualities)
            if (payload.qualityIndex > 0 && payload.qualityIndex < payload.qualities.size) {
                vm.selectInlineQuality(payload.qualityIndex)
            }
            val meta = vm.state.value
            val title = meta.tv?.name ?: meta.movie?.title ?: route.vodRef?.vodName.orEmpty().ifBlank { current.info?.name.orEmpty() }
            val full = payload.request.copy(
                title = "$title · ${episode.name}",
                requestId = requestId,
                startPositionMs = startPositionMs,
            )
            vm.lastInlineRequest = full
            vm.markInlinePlaying(lineIndex, index)
            globalTmdbInline?.onPlaybackStarted(showInline = true)
            player.play(full)
            playingEpisode = lineIndex to index
        }
    }

    LaunchedEffect(resume, inlineMode, inline.sources, inline.loadFailed) {
        // 从小窗重新展开时已有全局会话，不能因为旧的历史续播信息再起播一次。
        if (globalTmdbInline != null && globalTmdbInline.isActiveForMini() && globalTmdbInline.owner?.binding == binding) {
            return@LaunchedEffect
        }
        if (resume == null || resume.consumed || !hasCurrentInlineBinding()) return@LaunchedEffect
        if (resume.historyApi != RoomDataManger.currentHistoryApi()) return@LaunchedEffect
        if (inline.sources.isEmpty()) {
            if (inline.loadFailed) {
                resume.consumed = true
                route.vodRef?.let(onSkipTmdb)
            }
            return@LaunchedEffect
        }
        resume.consumed = true
        val target = resume.target(inline.sources)
        if (target == null) {
            Toast.makeText(context, "上次播放的线路或剧集已变更，请重新选集", Toast.LENGTH_SHORT).show()
        } else {
            playInlineEpisode(target.second, target.first, resume.positionMs)
        }
    }

    fun playAdjacentInlineEpisode(offset: Int) {
        val current = vm.inline.value
        val lineIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
        val episodes = current.sources.getOrNull(lineIdx)?.episodes.orEmpty()
        if (episodes.isEmpty()) return
        val baseIdx = current.playingEpisodeIndex.takeIf { it >= 0 } ?: current.episodeIndex
        val nextIdx = baseIdx + offset
        val repeatMode = currentInlinePlayer()?.repeat
        when {
            nextIdx in episodes.indices -> playInlineEpisode(nextIdx, lineIdx)
            offset > 0 && repeatMode == com.github.tvbox.osc.mobile.ui.player.RepeatMode.Loop && episodes.size > 1 ->
                playInlineEpisode(0, lineIdx)
        }
    }

    fun selectInlineSource(index: Int) {
        if (!hasCurrentInlineBinding() || index !in vm.inline.value.sources.indices) return
        inlinePlayback.invalidate()
        previewSourceIndex = index
        vm.selectInlineSource(index)
    }

    fun selectInlineQuality(index: Int) {
        if (!hasCurrentInlineBinding()) return
        val quality = vm.inline.value.qualities.getOrNull(index) ?: return
        val base = vm.lastInlineRequest ?: return
        val player = currentInlinePlayer() ?: return
        vm.selectInlineQuality(index)
        val request = base.copy(url = quality.url, startPositionMs = 0L)
        vm.lastInlineRequest = request
        // 同集换地址，PlayerSession 保进度。
        player.play(request)
    }

    DisposableEffect(session, vm, binding, inlinePlayback) {
        session?.onPreloadTick = { snap -> vm.onPreloadProgress(context, snap) }
        session?.onSeamlessAdopted = { token ->
            vm.adoptSeamlessTransition(context, token)?.let { (srcIdx, epIdx) ->
                playingEpisode = srcIdx to epIdx
                previewSourceIndex = srcIdx
            }
        }
        session?.onRecoverPreload = { failed ->
            val current = vm.inline.value
            val lineIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
            val epIdx = failed.preloadEpisodeIndex.takeIf { it >= 0 }
                ?: current.playingEpisodeIndex.takeIf { it >= 0 }
                ?: current.episodeIndex
            val episodes = current.sources.getOrNull(lineIdx)?.episodes.orEmpty()
            if (epIdx in episodes.indices) {
                vm.recordInlinePreloadFailure(context, failed)
                playInlineEpisode(epIdx, lineIdx, startPositionMs = 0L, bypassPreload = true)
                true
            } else {
                false
            }
        }
        session?.onAbortQueuedPreload = { failed -> vm.recordInlinePreloadFailure(context, failed) }
        session?.onEpisodePlaybackReady = { vm.onEpisodePlaybackReady() }
        session?.preloadStatusProvider = { vm.preloadStatusText() }
        session?.onCompleted = {
            // 手动切集尚在解析时，旧流结束不能再跳过一集。
            if (inlinePlayback.job?.isActive != true) playAdjacentInlineEpisode(1)
        }
        if (globalTmdbInline != null && session != null) {
            globalTmdbInline.onPrev = { playAdjacentInlineEpisode(-1) }
            globalTmdbInline.onNext = { playAdjacentInlineEpisode(1) }
        }
        onDispose {
            if (globalTmdbInline != null && globalTmdbInline.session === session) {
                globalTmdbInline.onPrev = null
                globalTmdbInline.onNext = null
            }
            session?.onPreloadTick = null
            session?.onSeamlessAdopted = null
            session?.onRecoverPreload = null
            session?.onAbortQueuedPreload = null
            session?.onEpisodePlaybackReady = null
            session?.preloadStatusProvider = null
            session?.onCompleted = null
        }
    }

    val rotateFullscreen = rememberFullscreenRotation(inlineFullscreen, session?.videoAspect ?: 0f)

    val sourceIndex = previewSourceIndex
    val source = inline.sources.getOrNull(sourceIndex)
    val season = state.featuredSeason
    val preview = if (!route.isMovie && hasCurrentInlineBinding() && source != null) {
        val targets = season?.let {
            rememberPreviewIndices(state.tv?.seasons.orEmpty(), source, inline.info?.name.orEmpty(), it)
        }
        TmdbPreviewPlayback(inline.sources, sourceIndex, season?.seasonNumber, targets,
            playingIndex = playingEpisode?.takeIf { it.first == sourceIndex }?.second,
            selectSource = { index ->
                if (hasCurrentInlineBinding() && index in vm.inline.value.sources.indices && index != previewSourceIndex) {
                    inlinePlayback.invalidate()
                    previewSourceIndex = index
                }
            },
            play = play@{ number ->
                val index = targets?.get(number) ?: return@play
                if (!hasCurrentInlineBinding() || previewSourceIndex != sourceIndex || vm.state.value.featuredSeason !== season ||
                    vm.inline.value.sources.getOrNull(sourceIndex) !== source) return@play
                playInlineEpisode(index, sourceIndex)
            },
        )
    } else null

    fun doPlay() {
        val ref = route.vodRef
        val meta = TmdbPlayMeta(
            tmdbId = route.tmdbId,
            isMovie = route.isMovie,
            title = state.title,
            posterPath = state.posterPath,
            logoPath = state.logoPath,
            overview = state.overview,
            rating = state.vote,
            year = state.date?.take(4),
            genres = (state.movie?.genres ?: state.tv?.genres).orEmpty().take(3).joinToString(" / ") { it.name },
        )
        if (ref == null) {
            // 无关联站源时在根作用域搜索（实现在根作用域）
            onPlayWithoutSource(meta)
            return
        }
        // 保存匹配（含 logo），下次点开直接进 TMDB 详情
        TmdbStore.saveMatch(
            ref.sourceKey, ref.vodId,
            TmdbStore.SavedMatch(
                tmdbId = route.tmdbId,
                isMovie = route.isMovie,
                title = state.title,
                posterPath = state.posterPath,
                logoPath = state.logoPath,
            ),
        )
        // 根层小窗模式下会话可能刚被关闭，下一次点播放再按需创建；
        // 测试/预览没有根层持有器时仍保持原来的本地会话行为。
        if (!inlineMode || (session == null && globalTmdbInline == null)) {
            onPlayVod(ref, meta)
            return
        }
        // 若本页已处于小窗收起态，点「播放」直接展开完整内联播放器并继续播，不重新解析
        if (session != null && globalTmdbInline != null && globalTmdbInline.isActiveForMini() && !globalTmdbInline.showInline) {
            globalTmdbInline.showInline = true
            if (!session.playing) session.play()
            return
        }
        // 内联播放：解析当前集并直接在页面内起播
        if (!hasCurrentInlineBinding()) {
            Toast.makeText(context, "站源影片还没有加载好", Toast.LENGTH_SHORT).show()
            return
        }
        val current = vm.inline.value
        val lineIndex = preview?.sourceIndex ?: current.sourceIndex
        val episodeIndex = if (lineIndex == current.sourceIndex) current.episodeIndex else 0
        if (current.sources.getOrNull(lineIndex)?.episodes?.getOrNull(episodeIndex) == null) {
            Toast.makeText(context, "站源影片还没有加载好", Toast.LENGTH_SHORT).show()
            return
        }
        playInlineEpisode(episodeIndex, lineIndex)
    }

    val portraitArtwork = remember(binding) { mutableStateOf(PortraitSheetArtwork()) }
    val style2 = TmdbStore.style2Enabled
    // 样式二在页面内采样弹出菜单背景；选集面板使用当前主图与底色。
    val detailSurface = if (style2) Modifier else Modifier.hazeSource(hazeState)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(detailSurface)) {
            WithUiStyle(UiStyle.CLASSIC) {
                TmdbDetailScreen(
                    tmdbId = route.tmdbId,
                    isMovie = route.isMovie,
                    vodRef = route.vodRef,
                    onBack = onBack,
                    onPlay = ::doPlay,
                    onOpenPerson = onOpenPerson,
                    onOpenSeason = onOpenSeason,
                    onOpenItem = onOpenItem,
                    onSourcePicked = { onPickSource(route, it) },
                    onOpenEditMatch = { onOpenEditMatch(route) },
                    onSkipTmdb = route.vodRef?.let { ref -> { onSkipTmdb(ref) } },
                    portraitArtwork = portraitArtwork,
                    inlineCanShowEpisodes = hasCurrentInlineBinding() && inline.sources.isNotEmpty(),
                    previewPlayback = preview,
                    onInlineEpisodeClick = {
                        // 本片小窗显示时点页内「选集」，先展开完整内联播放器再开面板。
                        if (globalTmdbInline != null &&
                            crossAreaMiniEnabled &&
                            globalTmdbInline.isActiveForMini() &&
                            globalTmdbInline.owner?.binding == binding &&
                            !globalTmdbInline.showInline
                        ) {
                            globalTmdbInline.showInline = true
                        }
                        episodeSheetOpen = true
                    },
                    hazeState = hazeState,
                )
            }
        }

        val playerSource = inline.sources.getOrNull(inline.sourceIndex)
        val playerStarted = session != null && session.playState != xyz.doikki.videoplayer.player.VideoView.STATE_IDLE
        val inlinePlayerShown = globalTmdbInline == null ||
            !crossAreaMiniEnabled ||
            globalTmdbInline.showInline
        val panelMetadata = if (playerStarted && !route.isMovie && playerSource != null && hasCurrentInlineBinding()) {
            rememberPlayerPanelMetadata(
                route.tmdbId, state.tv?.seasons.orEmpty(), playerSource, inline.info?.name.orEmpty(), state.featuredSeason,
                panelOpen = episodeSheetOpen || inlinePlayerSheet == com.github.tvbox.osc.mobile.ui.player.PlayerSheet.Episodes,
            )
        } else null
        var downloadOpen by remember(binding, inlineMode, inline.sourceIndex) { mutableStateOf(false) }
        val downloads = com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.feature(VideoDownloads::class.java)
        val canDownload = downloads != null && (episodeSheetOpen || downloadOpen || episodeSheetMounted ||
                inlinePlayerSheet == com.github.tvbox.osc.mobile.ui.player.PlayerSheet.Episodes) &&
            hasCurrentInlineBinding() && !(inline.playingSourceIndex == inline.sourceIndex && vm.lastInlineRequest?.isLive == true) &&
            playerSource?.episodes?.any { downloadableEpisode(it.url) } == true
        val openDownloads: (() -> Unit)? = if (canDownload) ({
            episodeSheetOpen = false
            inlinePlayerSheet = com.github.tvbox.osc.mobile.ui.player.PlayerSheet.None
            downloadOpen = true
        }) else null
        // 内联播放器：非全屏时 16:9 停靠页面顶部，TMDB 详情内容在其下继续可见
        if (inlineMode && session != null) {
            if (playerStarted && inlinePlayerShown) {
                com.github.tvbox.osc.mobile.ui.player.PlayerHost(
                    session = session,
                    fullscreen = inlineFullscreen,
                    poster = TmdbApi.getImageUrl(state.posterPath, "w500"),
                    resolving = false,
                    canPlay = inline.sources.isNotEmpty(),
                    sources = inline.sources,
                    sourceIndex = inline.sourceIndex,
                    episodes = inline.sources.getOrNull(inline.sourceIndex)?.episodes
                        ?.mapIndexed { index, ep -> index to ep }.orEmpty(),
                    episodeIndex = inline.episodeIndex,
                    episodeMeta = panelMetadata.orEmpty(),
                    episodeName = inline.sources.getOrNull(inline.sourceIndex)
                        ?.episodes?.getOrNull(inline.episodeIndex)?.name.orEmpty(),
                    title = state.title,
                    meta = "",
                    hasPrev = inline.episodeIndex > 0,
                    hasNext = inline.episodeIndex < (inline.sources.getOrNull(inline.sourceIndex)?.episodes?.size ?: 0) - 1,
                    onPlay = { doPlay() },
                    onBack = {
                        if (inlineFullscreen) {
                            inlineFullscreen = false
                        } else if (globalTmdbInline != null && crossAreaMiniEnabled) {
                            globalTmdbInline.showInline = false
                        } else {
                            session.stopForSwitch()
                        }
                    },
                    onPrev = { playAdjacentInlineEpisode(-1) },
                    onNext = { playAdjacentInlineEpisode(1) },
                    onToggleFullscreen = {
                        android.util.Log.i("TmdbInline", "onToggleFullscreen -> ${!inlineFullscreen}")
                        inlineFullscreen = !inlineFullscreen
                    },
                    onToggleOrientation = rotateFullscreen,
                    onSelectSource = ::selectInlineSource,
                    onSelectEpisode = ::playInlineEpisode,
                    qualities = inline.qualities,
                    qualityIndex = inline.qualityIndex,
                    onSelectQuality = ::selectInlineQuality,
                    onDownload = openDownloads,
                    tmdbLogoUrl = TmdbApi.getImageUrl(state.displayLogoPath, "original"),
                    // 全屏播放左下角头像条：数据来自 TMDB 详情的 credits
                    tmdbCast = state.credits?.cast.orEmpty().take(12).map {
                        com.github.tvbox.osc.mobile.data.DetailTmdbCast(it.id, it.name, it.profilePath)
                    },
                    onOpenTmdbPerson = onOpenPersonSheet,
                    sheet = inlinePlayerSheet,
                    onOpenSheet = { inlinePlayerSheet = it },
                    manageBackgroundPlayback = globalTmdbInline == null,
                    manageLifecycle = globalTmdbInline == null,
                    surfaceActive = isTop && inlinePlayerShown,
                    modifier = if (inlineFullscreen) {
                        Modifier.fillMaxSize().zIndex(2f)
                    } else {
                        // 半屏停靠在状态栏下方（不遮系统栏）；横屏时改为右上角小窗（占屏宽 46%），
                        // 不再整宽 16:9 把整屏盖住，TMDB 详情在左侧继续可见
                        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
                        if (landscape) {
                            Modifier
                                .align(Alignment.TopEnd)
                                .windowInsetsPadding(
                                    WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.End),
                                )
                                .padding(top = statusTop + 8.dp, end = 12.dp)
                                .fillMaxWidth(0.46f)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(14.dp))
                        } else {
                            Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = statusTop)
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        }
                    },
                )
            }
        }

        if (downloadOpen && canDownload) {
            vm.inlineDownloadState()?.let { state ->
                downloads?.Sheet(state, {
                    if (hasCurrentInlineBinding() && vm.inline.value === inline)
                        currentInlinePlayer()?.downloadRequest(state.inlinePlay) else null
                }) { downloadOpen = false }
            }
        }

        // 内联选集面板
        if ((if (style2) episodeSheetOpen else episodeSheetMounted) && hasCurrentInlineBinding()) {
            WithUiStyle(UiStyle.CLASSIC) {
                InlineEpisodeSheet(
                    inline = inline,
                    playerEpisodeMeta = panelMetadata,
                    hazeState = hazeState,
                    portraitArtwork = if (style2) portraitArtwork.value else null,
                    visible = episodeSheetVisible,
                    onSelectSource = ::selectInlineSource,
                    onSelectEpisode = { index ->
                        episodeSheetOpen = false
                        playInlineEpisode(index)
                    },
                    onSelectQuality = ::selectInlineQuality,
                    onDownload = openDownloads,
                    onDismiss = { episodeSheetOpen = false },
                )
            }
        }
    }
}

/**
 * TMDB 页内选集面板：
 * 样式二共用取色磨砂面板；样式一保留可采样的玻璃效果与透明模式。
 */
@Composable
private fun InlineEpisodeSheet(
    onDownload: (() -> Unit)?,
    playerEpisodeMeta: List<EpisodeMeta?>?,
    inline: com.github.tvbox.osc.mobile.ui.tmdb.InlineVodState,
    hazeState: HazeState,
    portraitArtwork: PortraitSheetArtwork?,
    visible: Boolean,
    onSelectSource: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onSelectQuality: (Int) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val playerHeight = config.screenWidthDp.dp * 9f / 16f
    val panelHeight = (config.screenHeightDp.dp - playerHeight).coerceAtLeast(config.screenHeightDp.dp * 0.7f)
    // 横屏屏高矮，面板给到 86% 屏高、宽度限制在 640dp 居中，不会只剩一两行
    val sheetHeight = if (landscape) config.screenHeightDp.dp * 0.86f else minOf(panelHeight, config.screenHeightDp.dp * 0.5f)
    var frosted by remember { mutableStateOf(com.github.tvbox.osc.mobile.tmdb.TmdbStore.inlineEpisodePanelFrosted) }
    val episodeContent: @Composable () -> Unit = {
        com.github.tvbox.osc.mobile.ui.player.EpisodePanel(
            hasSheetHeader = portraitArtwork != null,
            sources = inline.sources,
            sourceIndex = inline.sourceIndex,
            episodeIndex = inline.episodeIndex,
            onSelectSource = onSelectSource,
            onPickEpisode = onSelectEpisode,
            onDismiss = onDismiss,
            episodeMeta = playerEpisodeMeta.orEmpty(),
            allowDisplayModeSwitch = playerEpisodeMeta != null,
            qualities = inline.qualities,
            qualityIndex = inline.qualityIndex,
            onSelectQuality = onSelectQuality,
            toolbarActions = {
                com.github.tvbox.osc.mobile.ui.player.EpisodeDownloadAction(onDownload)
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.24f))
                        .clickable {
                            frosted = !frosted
                            com.github.tvbox.osc.mobile.tmdb.TmdbStore.inlineEpisodePanelFrosted = frosted
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (frosted) Icons.Rounded.LayersClear else Icons.Rounded.BlurOn,
                        contentDescription = if (frosted) "切换为透明" else "切换为磨砂",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
    }
    if (portraitArtwork != null) {
        TmdbStyle2Sheet("选集", portraitArtwork, onDismiss, frosted, content = episodeContent)
        return
    }
    val panelShape = RoundedCornerShape(28.dp)

    Box(Modifier.fillMaxSize()) {
        // 遮罩：淡入淡出，点击关闭
        AnimatedVisibility(
            visible = visible,
            enter = AppMotion.scrimEnter(),
            exit = AppMotion.scrimExit(),
        ) {
            Box(Modifier.fillMaxSize().clickable(onClick = onDismiss))
        }
        // 面板：底部升起（统一规范）
        AnimatedVisibility(
            visible = visible,
            enter = AppMotion.sheetEnter(),
            exit = AppMotion.sheetExit(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
        Column(
            Modifier
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .navigationBarsPadding()
                .then(if (landscape) Modifier.widthIn(max = 640.dp).fillMaxWidth() else Modifier.fillMaxWidth())
                .height(sheetHeight)
                .shadow(
                    elevation = 20.dp,
                    shape = panelShape,
                    ambientColor = Color.Black.copy(alpha = if (frosted) 0.16f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (frosted) 0.16f else 0.08f),
                )
                .clip(panelShape)
                .then(
                    if (frosted) {
                        // 真毛玻璃：Haze 取 TMDB 页实时内容的背景模糊
                        Modifier
                            .hazeBlur(
                                HazeInput.Sources(hazeState),
                                HazeMaterials.regular(Color.White),
                            )
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.12f),
                                        Color.White.copy(alpha = 0.06f),
                                        Color.White.copy(alpha = 0.02f),
                                    ),
                                ),
                            )
                    } else {
                        Modifier.background(Color.Black.copy(alpha = 0.2f))
                    },
                )
                .border(
                    1.dp,
                    Color.White.copy(alpha = if (frosted) 0.28f else 0.16f),
                    panelShape,
                )
                // 面板空白处的点击不落到遮罩上（否则点面板空白会关闭）
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
        ) {
            // 壳内直接嵌选集面板，磨砂切换挂面板工具栏（toolbarActions）；
            // 配色随壳切换：磨砂=白玻璃配深字，透明=黑玻璃配白字
            androidx.compose.material3.MaterialTheme(
                colorScheme = if (frosted) {
                    androidx.compose.material3.lightColorScheme(
                        background = Color.Transparent,
                        surface = Color.Transparent,
                        surfaceContainer = Color.Black.copy(alpha = 0.05f),
                        surfaceContainerHighest = Color.Black.copy(alpha = 0.10f),
                        onSurface = Color(0xFF17181C),
                        onSurfaceVariant = Color(0xFF17181C).copy(alpha = 0.72f),
                        outline = Color(0xFF17181C).copy(alpha = 0.45f),
                        outlineVariant = Color(0xFF17181C).copy(alpha = 0.16f),
                        primary = Color(0xFF17181C).copy(alpha = 0.85f),
                        primaryContainer = Color(0xFF17181C).copy(alpha = 0.12f),
                        onPrimaryContainer = Color(0xFF17181C),
                        secondaryContainer = Color(0xFF17181C).copy(alpha = 0.12f),
                        onSecondaryContainer = Color(0xFF17181C),
                    )
                } else {
                    androidx.compose.material3.darkColorScheme(
                        background = Color.Transparent,
                        surface = Color.Transparent,
                        surfaceContainer = Color.Black.copy(alpha = 0.30f),
                        surfaceContainerHighest = Color.Black.copy(alpha = 0.36f),
                        onSurface = Color.White,
                        onSurfaceVariant = Color.White.copy(alpha = 0.72f),
                        outline = Color.White.copy(alpha = 0.45f),
                        outlineVariant = Color.White.copy(alpha = 0.16f),
                        primary = Color.White.copy(alpha = 0.92f),
                        primaryContainer = Color.White.copy(alpha = 0.12f),
                        onPrimaryContainer = Color.White,
                        secondaryContainer = Color.White.copy(alpha = 0.12f),
                        onSecondaryContainer = Color.White,
                    )
                },
            ) {
                episodeContent()
            }
        }
        }
    }
}

/** 传给 VOD 详情页的 TMDB 元数据 */
data class TmdbPlayMeta(
    val tmdbId: Int,
    val isMovie: Boolean,
    val title: String,
    val posterPath: String?,
    val logoPath: String?,
    val overview: String?,
    val rating: Double?,
    val year: String?,
    val genres: String,
)

@Composable
private fun Placeholder(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 底部导航：悬浮胶囊，图标 + 文字，选中主色 */
@Composable
private fun BottomNavBar(
    hazeState: HazeState,
    current: Tab,
    entries: List<Tab>,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    // 盲盒默认收进「更多」，经典底栏不直接摆
    val directEntries = entries.filter { it.key != "blindBox" }
    val moreEntries = entries.filter { it.key == "blindBox" }
    var moreOpen by remember { mutableStateOf(false) }
    val themeConfig = com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig.current
    if (themeConfig.uiStyle == com.github.tvbox.osc.mobile.ui.theme.UiStyle.MODERN) {
        ModernLiquidNavBar(hazeState, current, entries, themeConfig.navLabels, onSelect, modifier)
        return
    }
    val shape = com.github.tvbox.osc.mobile.ui.theme.themedShape(30.dp)
    // 壁纸模式下玻璃胶囊配色随文字模式反切
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    val wallpaperActive = wallpaperState.isActive
    val barTint = if (wallpaperActive) {
        if (wallpaperState.useLightText) Color.White.copy(alpha = 0.15f)
        else Color.Black.copy(alpha = 0.21f)
    } else {
        scheme.surface.copy(alpha = 0.70f)
    }
    val inactiveTint = if (wallpaperActive) {
        if (wallpaperState.useLightText) Color.Black.copy(alpha = 0.87f)
        else Color.White.copy(alpha = 0.7f)
    } else {
        scheme.onSurfaceVariant.copy(alpha = 0.6f)
    }

    GlassSurface(
        hazeState = hazeState,
        shape = shape,
        radius = 25.dp,
        tint = barTint,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(start = 32.dp, end = 32.dp, bottom = 10.dp)
            .height(52.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.2f),
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .border(1.dp, scheme.outlineVariant, shape),
        ) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 扩展 tab 按扩展自己的条件显示
                directEntries.forEach { entry ->
                    val selected = entry == current
                    val tint = if (selected) scheme.primary else inactiveTint
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                            ) { onSelect(entry) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) entry.activeIcon else entry.icon,
                            contentDescription = entry.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                        if (themeConfig.navLabels) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = entry.label,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = tint,
                            )
                        }
                    }
                }
                if (moreEntries.isNotEmpty()) {
                    val selected = current.key == "blindBox"
                    val tint = if (selected) scheme.primary else inactiveTint
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        Column(
                            Modifier.fillMaxSize().clickable(interactionSource = interaction, indication = null) { moreOpen = true },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多", tint = tint, modifier = Modifier.size(22.dp))
                            if (themeConfig.navLabels) {
                                Spacer(Modifier.height(5.dp))
                                Text("更多", fontSize = 10.sp, lineHeight = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = tint)
                            }
                        }
                        DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                            moreEntries.forEach { entry ->
                                DropdownMenuItem(
                                    text = { Text(entry.label) },
                                    leadingIcon = { Icon(entry.activeIcon, contentDescription = null) },
                                    onClick = { moreOpen = false; onSelect(entry) },
                                )
                            }
                        }
                    }
                }

            }
        }
    }
}

/**
 * 现代底栏：液态玻璃胶囊（折射 + 高光，Android 12 以下自动退成磨砂），
 * 选中项下面是一枚跟手滑动的强调色「镜片」（iOS 26 标签栏）。可见 tab 的筛选规则与经典底栏相同。
 */
@Composable
private fun ModernLiquidNavBar(
    hazeState: HazeState,
    current: Tab,
    entries: List<Tab>,
    showLabels: Boolean,
    onSelect: (Tab) -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val tones = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current
    val wallpaper by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state.collectAsStateWithLifecycle()
    // 玻璃深浅：壁纸下随文字模式反切（浅字 → 白玻璃深图标），否则跟页面底色
    val glassLight = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isLightTone()
    val accent = if (glassLight) tones.light else tones.dark
    val idle = if (glassLight) Color.Black.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.7f)
    val shape = RoundedCornerShape(50)
    val directEntries = entries.filter { it.key != "blindBox" }
    val moreEntries = entries.filter { it.key == "blindBox" }
    val displayEntries = if (moreEntries.isEmpty()) directEntries else directEntries + Tab.More
    var moreOpen by remember { mutableStateOf(false) }
    val selectedIndex = if (current.key == "blindBox") displayEntries.lastIndex
        else displayEntries.indexOf(current).coerceAtLeast(0)

    com.github.tvbox.osc.mobile.ui.glass.LiquidGlass(
        hazeState = hazeState,
        shape = shape,
        tint = if (glassLight) Color.White.copy(alpha = 0.5f) else Color(0xFF1C1C1E).copy(alpha = 0.42f),
        specularIntensity = if (glassLight) 0.34f else 0.16f,
        chromaticAberration = 0.12f,
        ambientResponse = if (glassLight) 0.22f else 0.12f,
        light = glassLight,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
            .height(if (showLabels) 60.dp else 52.dp)
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.22f)),
    ) {
        // 高光描边由 LiquidGlass 画；内部留 4 给镜片
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
            val itemWidth = maxWidth / displayEntries.size.coerceAtLeast(1)
            val lensX by androidx.compose.animation.core.animateDpAsState(
                itemWidth * selectedIndex,
                androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 380f),
                label = "navLens",
            )
            Box(
                Modifier
                    .offset(x = lensX)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(accent.copy(alpha = if (glassLight) 0.14f else 0.24f))
                    .border(0.6.dp, Color.White.copy(alpha = if (glassLight) 0.6f else 0.16f), shape),
            )
            Row(Modifier.fillMaxSize()) {
                displayEntries.forEach { entry ->
                    val isMore = entry.key == "__more"
                    val selected = if (isMore) current.key == "blindBox" else entry == current
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        LiquidNavItem(
                            entry = entry,
                            selected = selected,
                            tint = if (selected) accent else idle,
                            showLabel = showLabels,
                            onClick = { if (isMore) moreOpen = true else onSelect(entry) },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isMore) {
                            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                                moreEntries.forEach { moreEntry ->
                                    DropdownMenuItem(
                                        text = { Text(moreEntry.label) },
                                        leadingIcon = { Icon(moreEntry.activeIcon, contentDescription = null) },
                                        onClick = { moreOpen = false; onSelect(moreEntry) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Color.isLightTone(): Boolean = (red + green + blue) / 3f >= 0.5f

/** 横屏侧边导航宽度（不含左侧安全区） */
private val NavRailWidth = 76.dp

/**
 * 横屏导航：左侧竖向玻璃胶囊，项目和底栏一致。手机横放高度很矮，
 * 胶囊高度随内容、放不下时可滚动；配色规则沿用两套底栏（现代=液态玻璃，经典=磨砂玻璃）。
 */
@Composable
private fun SideNavRail(
    hazeState: HazeState,
    current: Tab,
    entries: List<Tab>,
    onSelect: (Tab) -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val themeConfig = com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig.current
    val modern = themeConfig.uiStyle == com.github.tvbox.osc.mobile.ui.theme.UiStyle.MODERN
    val tones = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current
    val wallpaper by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state.collectAsStateWithLifecycle()
    val shape = if (modern) RoundedCornerShape(50) else com.github.tvbox.osc.mobile.ui.theme.themedShape(30.dp)
    val showLabels = themeConfig.navLabels

    // 选中色/未选中色：现代按玻璃深浅取强调色，经典沿用底栏的壁纸反切规则
    val glassLight = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isLightTone()
    val accent = if (modern) (if (glassLight) tones.light else tones.dark) else scheme.primary
    val idle = when {
        modern -> if (glassLight) Color.Black.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.7f)
        wallpaper.isActive -> if (wallpaper.useLightText) Color.Black.copy(alpha = 0.87f) else Color.White.copy(alpha = 0.7f)
        else -> scheme.onSurfaceVariant.copy(alpha = 0.6f)
    }
    val railModifier = modifier
        .windowInsetsPadding(
            WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility).only(WindowInsetsSides.Start),
        )
        .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
        .padding(start = 10.dp, top = 8.dp, bottom = 8.dp)
        .width(NavRailWidth - 18.dp)
        .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.2f))

    val directEntries = entries.filter { it.key != "blindBox" }
    val moreEntries = entries.filter { it.key == "blindBox" }
    var moreOpen by remember { mutableStateOf(false) }
    val items: @Composable () -> Unit = {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp, horizontal = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            directEntries.forEach { entry ->
                val selected = entry == current
                val tint = if (selected) accent else idle
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (modern) 22.dp else 16.dp))
                        .background(if (selected) accent.copy(alpha = if (glassLight) 0.14f else 0.22f) else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(entry) }
                        .padding(vertical = if (showLabels) 8.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (selected) entry.activeIcon else entry.icon,
                        contentDescription = entry.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                    if (showLabels) {
                        Text(
                            text = entry.label,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
    }

    if (modern) {
        com.github.tvbox.osc.mobile.ui.glass.LiquidGlass(
            hazeState = hazeState,
            shape = shape,
            tint = if (glassLight) Color.White.copy(alpha = 0.5f) else Color(0xFF1C1C1E).copy(alpha = 0.42f),
            specularIntensity = if (glassLight) 0.34f else 0.16f,
            chromaticAberration = 0.12f,
            ambientResponse = if (glassLight) 0.22f else 0.12f,
            light = glassLight,
            modifier = railModifier,
        ) { items() }
    } else {
        val barTint = if (wallpaper.isActive) {
            if (wallpaper.useLightText) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.21f)
        } else {
            scheme.surface.copy(alpha = 0.70f)
        }
        GlassSurface(
            hazeState = hazeState,
            shape = shape,
            radius = 25.dp,
            tint = barTint,
            modifier = railModifier,
        ) {
            Box(Modifier.border(1.dp, scheme.outlineVariant, shape)) { items() }
            if (moreEntries.isNotEmpty()) {
                val selected = current.key == "blindBox"
                Box(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(if (modern) 22.dp else 16.dp))
                            .background(if (selected) accent.copy(alpha = if (glassLight) 0.14f else 0.22f) else Color.Transparent)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { moreOpen = true }
                            .padding(vertical = if (showLabels) 8.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多",
                            tint = if (selected) accent else idle, modifier = Modifier.size(22.dp))
                        if (showLabels) {
                            Text("更多", fontSize = 10.sp, lineHeight = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) accent else idle, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        moreEntries.forEach { entry ->
                            DropdownMenuItem(
                                text = { Text(entry.label) },
                                leadingIcon = { Icon(entry.activeIcon, contentDescription = null) },
                                onClick = { moreOpen = false; onSelect(entry) },
                            )
                        }
                    }
                }
            }

        }
    }
}

/** 底栏单项：图标 + 文字，点中时弹一下 */
@Composable
private fun LiquidNavItem(entry: Tab, selected: Boolean, tint: Color, showLabel: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (selected) 1f else 0.92f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 420f),
        label = "navScale",
    )
    Box(
        modifier
            .fillMaxHeight()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = if (selected) entry.activeIcon else entry.icon,
                contentDescription = entry.label,
                tint = tint,
                modifier = Modifier.size(21.dp),
            )
            if (showLabel) {
                Text(
                    text = entry.label,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = tint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * 绑定站源快搜多结果选择弹窗：
 * 海报 + 标题(去HTML) + 年份 + 备注 chip + 播放图标；头部带「多站源搜索」兜底。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BoundSourceResultSheet(
    results: List<VodItem>,
    sourceName: String,
    onDismiss: () -> Unit,
    onPlay: (VodItem) -> Unit,
    onMultiSearch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        // skipPartiallyExpanded：去掉 M3 两段式展开，列表到顶下滑直接收面板
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 关掉 M3 默认把手，用 40×4 指示条，避免顶部出现两根条
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 拖拽指示条
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 12.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(scheme.outlineVariant),
            )
            // 标题行
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("选择播放源", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text("在 $sourceName 找到 ${results.size} 个结果", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
                androidx.compose.material3.TextButton(onClick = onMultiSearch) {
                    androidx.compose.material3.Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("多站源搜索", fontSize = 13.sp)
                }
            }
            androidx.compose.material3.HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
            // 结果列表
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .height(com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.6f, 0.62f)),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            ) {
                items(results, key = { "${it.sourceKey}:${it.id}" }) { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPlay(item) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(80.dp)
                                .height(110.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item.pic.isNotEmpty()) {
                                coil3.compose.AsyncImage(
                                    model = com.github.tvbox.osc.mobile.ui.image.rememberPicModel(item.pic),
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.Movie, null, tint = scheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.name.replace(Regex("<[^>]*>"), ""),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.year > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text("${item.year}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                            }
                            if (item.note.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    item.note.replace(Regex("<[^>]*>"), ""),
                                    fontSize = 11.sp,
                                    color = scheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(scheme.primaryContainer)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Outlined.PlayCircleOutline,
                            null,
                            tint = scheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")
