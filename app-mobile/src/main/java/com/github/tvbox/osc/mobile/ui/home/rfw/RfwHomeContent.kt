@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import android.os.Build
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import android.content.res.Resources
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.ui.home.rememberRefreshFeedback
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconPriority
import com.github.tvbox.osc.mobile.data.VodItem
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

/** 主题能触发的动作，宿主实现（与 PeekCustomHomeHost 的回调一一对应） */
data class RfwHomeCallbacks(
    val onOpenApi: () -> Unit = {},
    val onOpenSitePicker: () -> Unit = {},
    val onOpenCategoryPicker: () -> Unit = {},
    val onOpenFilterPicker: (String) -> Unit = {},
    val onSelectCategory: (String) -> Unit = {},
    val onSelectFilter: (String, String) -> Unit = { _, _ -> },
    val onToggleFilters: () -> Unit = {},
    val onCycleStyle: () -> Unit = {},
    val onShowStylePicker: () -> Unit = {},
    val onShowNativeAppBar: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onOpenItem: (VodItem) -> Unit = {},
    val onLongPressItem: (VodItem) -> Unit = {},
    val onFolderBack: () -> Unit = {},
    val onSearch: () -> Unit = {},
    val onPush: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onFavorite: () -> Unit = {},
    /** 主题用到 data.home.sections 时请求宿主拉分区预览 */
    val onEnsureSections: () -> Unit = {},
    /** 二级分类页开 / 关：宿主据此隐藏底部导航 */
    val onSubPage: (Boolean) -> Unit = {},
    /** 长按接口按钮：强制重新拉取接口配置和首页（和原生首页长按 logo 一样） */
    val onRefreshApi: () -> Unit = {},
)

/** 主题里声明了这个组件，就作为二级分类页（openCategory 打开） */
const val CATEGORY_PAGE = "categoryPage"

/** 编译后的主题：解析一次，数据变化只重新求值 */
class RfwCompiledTheme(val theme: RfwTheme, val runtime: RfwRuntime, val topBackdrop: Long?) {
    companion object {
        fun compile(theme: RfwTheme): RfwCompiledTheme? = runCatching {
            val source = normalize(theme.source)
            val library = RfwParser(source).parseLibrary()
            if (library.root == null) return null
            RfwCompiledTheme(theme, RfwRuntime(listOf(library)), RfwHomeData.sourceTopBackdropColor(source))
        }.getOrNull()

        fun normalize(source: String) = source.replaceFirst("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
    }
}

/** 壳子扩展的导航动作：二级分类页开关、回到顶部 */
private class RfwNav(
    val openCategory: (String) -> Unit,
    val closeCategory: () -> Boolean,
    val scrollToTop: () -> Unit,
    val selectSkin: (String) -> Unit = {},
    val refresh: () -> Unit = {},
)

/** _handleEvent */
private fun dispatch(event: RfwEvent, state: HomeUiState, callbacks: RfwHomeCallbacks, nav: RfwNav, openRecommend: (Int) -> Unit) {
    val args = event.arguments
    fun index(): Int? = RfwValues.strictLong(args["index"])?.toInt()
    when (event.name) {
        // 壳子扩展
        "openCategory" -> (args["typeId"] as? String)?.let(nav.openCategory)
        "closeCategory" -> nav.closeCategory()
        "openSectionItem" -> {
            val typeId = args["typeId"] as? String
            index()?.let { i -> state.sections[typeId]?.items?.getOrNull(i) }?.let(callbacks.onOpenItem)
        }
        "scrollToTop" -> nav.scrollToTop()
        "selectSkin" -> (args["id"] as? String)?.let(nav.selectSkin)
        "refreshApi" -> callbacks.onRefreshApi()
        "showNativeAppBar" -> callbacks.onShowNativeAppBar()
        "selectType" -> (args["typeId"] as? String)?.let(callbacks.onSelectCategory)
        "selectFilter" -> {
            val key = args["key"] as? String
            val value = args["value"] as? String
            if (key != null && value != null) callbacks.onSelectFilter(key, value)
        }
        "toggleFilters" -> callbacks.onToggleFilters()
        "showCategoryPicker" -> callbacks.onOpenCategoryPicker()
        "showFilterPicker" -> (args["key"] as? String)?.let(callbacks.onOpenFilterPicker)
        "cycleDisplayStyle" -> callbacks.onCycleStyle()
        "showDisplayStylePicker" -> callbacks.onShowStylePicker()
        "openSearch" -> callbacks.onSearch()
        "openPush" -> callbacks.onPush()
        "openHistory" -> callbacks.onHistory()
        "openFavorite" -> callbacks.onFavorite()
        "showSourcePicker" -> callbacks.onOpenSitePicker()
        "showApiConfigPicker" -> callbacks.onOpenApi()
        "openItem" -> index()?.let { state.items.getOrNull(it) }?.let(callbacks.onOpenItem)
        "openRecommend" -> index()?.let(openRecommend)
        "longPressItem" -> index()?.let { state.items.getOrNull(it) }?.let(callbacks.onLongPressItem)
        "refresh" -> nav.refresh()
        "loadMore" -> callbacks.onLoadMore()
        // 文件夹里先退文件夹；不在文件夹时关掉二级分类页
        "navigateBack" -> if (state.canGoBack) callbacks.onFolderBack() else nav.closeCategory()
    }
}

private fun Color.argb(): Long = toArgb().toLong() and 0xFFFFFFFFL

/**
 * PeekCustomHomeSystemUiStyle：顶部/底部系统栏背后的颜色，决定状态栏和导航栏图标深浅
 * （亮度 > 0.46 用深色图标）。
 */
private data class SystemUiStyle(val top: Color, val bottom: Color) {
    val darkStatusIcons: Boolean get() = top.luminance() > 0.46f
    val darkNavIcons: Boolean get() = bottom.luminance() > 0.46f
}

private fun blendBackdrop(foreground: Color?, background: Color): Color =
    if (foreground == null || foreground.alpha == 0f) background else foreground.compositeOver(background)

/**
 * 用 .rfwtxt 主题渲染首页（PeekCustomHomeHost 的 Compose 版本）。
 * 主题根节点铺满整屏（含状态栏、导航条下方），由 PeekStickyGrid 自己避让系统栏。
 */
/** 宿主选项：首页正常使用时全默认；DIY 预览会关掉系统栏接管、模拟安全区、打开检查模式 */
data class RfwHostOptions(
    /** 规则里锁定的显示样式 */
    val lockedStyle: String? = null,
    val barIcons: RfwBarIcons = RfwBarIcons.Auto,
    /** 是否接管状态栏/导航栏图标深浅 */
    val controlSystemBars: Boolean = true,
    /** 预览时模拟的系统栏安全区（逻辑像素），空则用真实值 */
    val viewPadding: REdges? = null,
    /** 检查模式：点元素回调它，不再触发主题事件 */
    val inspector: ((RfwElement) -> Unit)? = null,
    /** 让开横屏侧边导航栏 */
    val avoidNavRail: Boolean = true,
    /** 缩略图用的小尺寸渲染：逻辑尺寸不变，按比例降低像素密度 */
    val renderScale: Float = 1f,
    /** 允许为轮播去 TMDB 查素材（预览、录缩略图时关掉，免得白跑网络） */
    val allowTmdb: Boolean = true,
    /**
     * 首页首次加载中：state 是 [RfwSkeleton] 生成的占位数据，占位海报和文字画成呼吸的骨架，
     * 不查 TMDB、不取色、不拉分区。
     */
    val booting: Boolean = false,
)

@Composable
fun RfwHomeContent(
    compiled: RfwCompiledTheme,
    state: HomeUiState,
    callbacks: RfwHomeCallbacks,
    modifier: Modifier = Modifier,
    options: RfwHostOptions = RfwHostOptions(),
) {
    val rail = if (options.avoidNavRail) com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset.current else 0.dp
    val endRail = if (options.avoidNavRail) com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailEndInset.current else 0.dp
    val hasRail = rail > 0.dp || endRail > 0.dp
    // 有侧栏时把主题裁在内容区里：轮播的层叠卡片、出血效果会画出自己的边界，钻到侧栏底下透上来。
    // 侧栏底下那一条由 RailExtension 用主题画面「延伸」出来，不会露出壁纸或页面底色
    val extensionLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val hosted = if (hasRail) {
        Modifier.fillMaxSize().padding(start = rail, end = endRail).clipToBounds().drawWithContent {
            extensionLayer.record { this@drawWithContent.drawContent() }
            drawLayer(extensionLayer)
        }
    } else modifier
    val effectiveState = options.lockedStyle
        ?.let { com.github.tvbox.osc.mobile.data.ListDisplayStyle.entries.firstOrNull { s -> s.key == it } }
        ?.let { state.copy(displayStyle = it) } ?: state
    // Flutter 的逻辑像素 = 系统 devicePixelRatio，且 PeekPro 把 textScaler 固定成 1.0。
    // 壳子的 KoreplayTheme 按短边 360dp 自适应改过密度（本机 3.33 vs 系统 3.0），
    // 不还原的话主题里所有写死的尺寸都会被放大约 11%。
    val systemDensity = remember(options.renderScale) {
        Density(Resources.getSystem().displayMetrics.density * options.renderScale, 1f)
    }
    val viewConfiguration = LocalViewConfiguration.current
    val flutterGestures = remember(viewConfiguration, systemDensity) { flutterViewConfiguration(viewConfiguration, systemDensity) }
    val content: @Composable () -> Unit = {
        CompositionLocalProvider(
            LocalDensity provides systemDensity,
            LocalViewConfiguration provides flutterGestures,
            LocalRfwInspector provides options.inspector,
        ) {
            RfwHomeContentInner(compiled, effectiveState, callbacks, hosted, options)
        }
    }
    val fallback = (com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme.current ?: MaterialTheme.colorScheme).surface
    // content() 只在这一处调用：hasRail 翻转（典型场景是横屏打开/关闭二级分类页时侧边栏跟着收起/展开）
    // 不能再靠 if/else 走两条分支各调一次 content()——Compose 会把两个分支里的调用当成不同的组合位置，
    // 分支切换时整棵 RfwHomeContentInner 子树被销毁重建，刚设置的 categoryOpen 之类的状态全部丢失，
    // 二级分类页刚打开就被这个状态丢失自己关掉。hasRail 现在只决定要不要叠加侧边延伸装饰，不影响 content() 的身份。
    // modifier 只套在最外层一次：hasRail 时同原逻辑套在 Box 上；不需要边栏时让 Box 用空 Modifier，
    // 真正的 modifier 经 hosted 直接落在 RfwHomeContentInner 上——和原来两条分支里各自的落点完全一致，不会被套两层。
    androidx.compose.foundation.layout.Box(if (hasRail) modifier else Modifier) {
        content()
        if (hasRail) {
            // 画在内容之后：用的是这一帧刚录下的画面
            if (rail > 0.dp) RailExtension(extensionLayer, fromStart = true, fallback = fallback,
                modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight().width(rail))
            if (endRail > 0.dp) RailExtension(extensionLayer, fromStart = false, fallback = fallback,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(endRail))
        }
    }
}

/**
 * 侧栏底下的「画面延伸」（iPadOS / visionOS 侧边栏的背景延伸效果）：把主题紧挨侧栏那一侧的画面镜像过来，
 * 再做大半径模糊、压一层很淡的底色。侧栏底下是主题自己颜色的柔光，和右边的画面连成一片，
 * 不会有一条壁纸色或页面底色的竖带；悬浮的侧栏浮在主题上面，而不是浮在另一种颜色上。
 * Android 12 以下没有实时模糊，退回主题配色的纯色。
 */
@Composable
private fun RailExtension(
    layer: androidx.compose.ui.graphics.layer.GraphicsLayer,
    fromStart: Boolean,
    fallback: Color,
    modifier: Modifier,
) {
    val canBlur = Build.VERSION.SDK_INT >= 31
    val veil = if (fallback.luminance() > 0.5f) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.22f)
    androidx.compose.foundation.layout.Box(
        modifier
            .clipToBounds()
            .then(if (canBlur) Modifier.blur(36.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Rectangle) else Modifier)
            .drawBehind {
                if (!canBlur) {
                    drawRect(fallback)
                    return@drawBehind
                }
                val contentWidth = layer.size.width.toFloat()
                if (contentWidth <= 0f) {
                    drawRect(fallback)
                    return@drawBehind
                }
                // 以接缝为轴镜像：紧挨接缝的画面贴着接缝，越往外越是画面更里面的部分。
                // 左侧条带的接缝在条带右缘（轴 = 条带宽 / 2）；右侧条带的接缝在条带左缘，画面坐标里轴 = 画面宽 / 2
                val pivotX = if (fromStart) size.width / 2f else contentWidth / 2f
                withTransform({
                    scale(-1f, 1f, pivot = androidx.compose.ui.geometry.Offset(pivotX, 0f))
                }) {
                    drawLayer(layer)
                }
                drawRect(veil)
            },
    )
}

@Composable
private fun RfwHomeContentInner(
    compiled: RfwCompiledTheme,
    state: HomeUiState,
    callbacks: RfwHomeCallbacks,
    modifier: Modifier,
    options: RfwHostOptions,
) = BoxWithConstraints(modifier, propagateMinConstraints = true) {
    RfwHomeViewport(compiled, state, callbacks, options, maxWidth.value.toDouble(), maxHeight.value.toDouble())
}

@Composable
private fun RfwHomeViewport(
    compiled: RfwCompiledTheme,
    state: HomeUiState,
    callbacks: RfwHomeCallbacks,
    options: RfwHostOptions,
    width: Double,
    height: Double,
) {
    val context = LocalContext.current
    // 主题自己铺满整屏、画自己的底色，壁纸在它下面看不到：给主题的系统配色（data.home.theme、占位色、默认文字色）
    // 一律用原主题配色。壁纸模式下页面配色的 surface 系是透明的，直接传进去筛选面板、卡片底色就全透明了
    val scheme = com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme.current ?: MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentState by rememberUpdatedState(state)
    val currentCallbacks by rememberUpdatedState(callbacks)

    // 主题本地状态（state.xxx / set state.xxx），换主题清空
    val stateStore = remember(compiled) { RfwStateStore() }

    // 刷新反馈：指示器至少转 650ms；结束后网格按行淡入（LocalRfwRefreshPulse），
    // 页面里没有网格时整页轻闪一下。数据没变也能看出刷新过了。
    val refresh = rememberRefreshFeedback(state.refreshing)

    // 二级分类页：主题声明了 widget categoryPage 才有；跨页面（进详情再回来）保留开关
    val hasCategoryPage = remember(compiled) { compiled.runtime.has(CATEGORY_PAGE) }
    var categoryOpen by androidx.compose.runtime.saveable.rememberSaveable(compiled.theme.id) { mutableStateOf(false) }
    val showCategory = hasCategoryPage && (categoryOpen || state.canGoBack)
    val categoryGrid = rememberSaveable(
        key = "rfw-category-${compiled.theme.id}",
        saver = LazyListState.Saver,
    ) { LazyListState() }
    var categoryTypeId by androidx.compose.runtime.saveable.rememberSaveable(compiled.theme.id) { mutableStateOf("") }
    LaunchedEffect(state.selectedTypeId, showCategory) {
        // 换了分类才回到顶部；从详情页回来不动
        if (showCategory && state.selectedTypeId != categoryTypeId) {
            categoryTypeId = state.selectedTypeId
            categoryGrid.scrollToItem(0)
        }
    }
    var lastFilters by remember { mutableStateOf(state.selectedFilters) }
    LaunchedEffect(state.selectedFilters) {
        if (state.selectedFilters == lastFilters) return@LaunchedEffect
        lastFilters = state.selectedFilters
        if (showCategory && categoryGrid.firstVisibleItemIndex > 0) categoryGrid.scrollToItem(1)
    }
    LaunchedEffect(showCategory) { currentCallbacks.onSubPage(showCategory) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { currentCallbacks.onSubPage(false) } }
    // 只有首页本身在前台可见时才拦截返回键；进 TMDB 详情覆盖层或切到别的页面时放行，
    // 避免把压在下面的二级分类页静默关掉、退出详情后直接回到首页。
    val homeVisible = LocalRfwHomeVisible.current
    androidx.activity.compose.BackHandler(enabled = showCategory && homeVisible) {
        if (currentState.canGoBack) currentCallbacks.onFolderBack() else categoryOpen = false
    }
    val rfwNav = RfwNav(
        openCategory = { typeId ->
            if (hasCategoryPage) categoryOpen = true
            if (typeId.isNotEmpty() && (typeId != currentState.selectedTypeId || currentState.listPhase == com.github.tvbox.osc.mobile.data.LoadPhase.Error)) {
                currentCallbacks.onSelectCategory(typeId)
            }
        },
        closeCategory = {
            val was = categoryOpen
            categoryOpen = false
            was
        },
        scrollToTop = { },
    )

    // 分区首页：主题用到 data.home.sections 才去拉
    val usesSections = remember(compiled) { compiled.theme.source.contains("data.home.sections") }
    LaunchedEffect(usesSections, state.sourceKey, state.classes, options.booting) {
        if (usesSections && state.classes.isNotEmpty() && !options.booting) currentCallbacks.onEnsureSections()
    }

    // 沉浸取色
    var immersive by remember(compiled) { mutableStateOf(RfwImmersive()) }

    // 多风格：主题声明了 widget skins 才有；选择按主题记住
    val skinTable = remember(compiled) { RfwSkins.of(compiled.runtime) }
    var skinId by remember(compiled) { mutableStateOf(RfwThemeStore.skin(compiled.theme.id)) }
    val landscape = width > height
    val skin = remember(skinTable, skinId, immersive.colors, landscape) {
        RfwSkins.resolve(skinTable, skinId, immersive.colors, landscape)
    }
    var paletteRequest by remember { mutableStateOf(0) }

    // 轮播的 TMDB 素材：TMDB 集成和自动刮削都开着、而且主题里用到了 TMDB 字段才去查
    val tmdbFlags = RfwTmdbFlags.read()
    val themeUsesTmdb = remember(compiled) { RfwTmdbFlags.usedBy(compiled.theme.source) }
    val tmdbActive = tmdbFlags.enabled && options.allowTmdb && themeUsesTmdb && !options.booting
    // 本地已有的素材在第一次组合时就带上：冷启动第一帧就是 TMDB 横图，不会先出站源海报再换
    // （素材文件在界面挂载时已经预读进内存，这里只是查表）
    var tmdbArt by remember(compiled, state.sourceKey, tmdbActive) {
        val initial = if (tmdbActive && state.recommend.isNotEmpty()) {
            state.recommend.mapNotNull { vod -> RfwTmdbArtStore.cached(vod, state.sourceKey)?.let { vod.id to it } }.toMap()
        } else emptyMap()
        mutableStateOf(initial)
    }
    // 竖屏使用了 tmdbPoster 的主题（如百变Emby），竖屏取色直接取当前展示的竖版海报，让画布颜色与画面完全吻合
    val prefersPortraitPoster = remember(compiled) {
        val uncommented = compiled.theme.source.lineSequence().joinToString("\n") { it.substringBefore("//") }
        Regex("""\btmdbPoster\b""").containsMatchIn(uncommented)
    }
    fun heroImage(vod: com.github.tvbox.osc.mobile.data.VodItem): String {
        val art = tmdbArt[vod.id]
        return if (!landscape && prefersPortraitPoster) {
            art?.poster?.takeIf { it.isNotBlank() } ?: vod.pic.ifBlank { art?.backdrop.orEmpty() }
        } else {
            art?.hero?.takeIf { it.isNotBlank() } ?: vod.pic
        }
    }

    fun setImmersiveIndex(index: Int, force: Boolean = false) {
        val recommend = currentState.recommend
        if (recommend.isEmpty()) return
        val safe = index.coerceIn(0, recommend.size - 1)
        val url = heroImage(recommend[safe])
        val cachedColors = if (url.isBlank() || RfwSkeleton.isPlaceholderPic(url)) null else RfwPalette.cached(url)
        val nextColors = cachedColors ?: immersive.colors
        if (safe != immersive.index || url != immersive.imageUrl || nextColors != immersive.colors || force) {
            immersive = immersive.copy(index = safe, imageUrl = url, colors = nextColors)
        }
        // 骨架的占位图没有可取的颜色，沉浸色保持主题默认
        if (url.isBlank() || RfwSkeleton.isPlaceholderPic(url)) return
        val request = ++paletteRequest
        scope.launch {
            if (cachedColors == null) {
                val colors = RfwPalette.extract(context, url)
                if (request == paletteRequest && colors != immersive.colors) {
                    immersive = immersive.copy(colors = colors)
                }
            }
            val size = recommend.size
            listOf(-1, 1, 2, -2).forEach { delta ->
                if (size > 1) {
                    val n = ((safe + delta) % size + size) % size
                    recommend.getOrNull(n)?.let(::heroImage)?.takeIf { it.isNotBlank() && RfwPalette.cached(it) == null }?.let {
                        launch { RfwPalette.extract(context, it) }
                    }
                }
            }
        }
    }
    LaunchedEffect(compiled, state.recommend, landscape) {
        if (state.recommend.isEmpty()) {
            if (immersive.imageUrl.isNotEmpty()) {
                paletteRequest++
                immersive = immersive.copy(index = 0, imageUrl = "")
            }
        } else {
            setImmersiveIndex(immersive.index.coerceIn(0, state.recommend.size - 1), force = true)
        }
    }
    // 素材是异步到的：主视觉换成 TMDB 横图后重新取色
    LaunchedEffect(tmdbArt) {
        val vod = state.recommend.getOrNull(immersive.index) ?: return@LaunchedEffect
        val url = heroImage(vod)
        if (url.isNotBlank() && url != immersive.imageUrl) setImmersiveIndex(immersive.index, force = true)
    }
    LaunchedEffect(compiled, state.recommend, state.sourceKey, tmdbActive) {
        if (!tmdbActive || state.recommend.isEmpty()) {
            tmdbArt = emptyMap()
            return@LaunchedEffect
        }
        val sourceKey = state.sourceKey
        tmdbArt = state.recommend.mapNotNull { vod -> RfwTmdbArtStore.cached(vod, sourceKey)?.let { vod.id to it } }.toMap()
        RfwTmdbArtStore.load(sourceKey, state.recommend) { vod, art -> tmdbArt = tmdbArt + (vod.id to art) }
    }

    val schemeColors = RfwSchemeColors(
        primary = scheme.primary.argb(),
        onPrimary = scheme.onPrimary.argb(),
        primaryContainer = scheme.primaryContainer.argb(),
        onPrimaryContainer = scheme.onPrimaryContainer.argb(),
        surface = scheme.surface.argb(),
        surfaceContainer = scheme.surfaceContainer.argb(),
        surfaceContainerHigh = scheme.surfaceContainerHigh.argb(),
        onSurface = scheme.onSurface.argb(),
        onSurfaceVariant = scheme.onSurfaceVariant.argb(),
        outlineVariant = scheme.outlineVariant.argb(),
    )

    // 系统栏图标
    // 多风格主题按当前风格的 bg 定系统栏图标深浅
    val topBackdrop = ((skin.skin["bg"] as? Long) ?: compiled.topBackdrop)?.let { Color(it.toInt()) }
    val uiStyle = if (state.recommend.isEmpty()) {
        SystemUiStyle(
            top = blendBackdrop(topBackdrop, scheme.primary.copy(alpha = 0.18f).compositeOver(scheme.surface)),
            // 主题根节点写了实色背景（比如奶油色）时，导航条图标也跟着它定深浅
            bottom = blendBackdrop(topBackdrop, scheme.surfaceContainerHigh.copy(alpha = 0.56f).compositeOver(scheme.surface)),
        )
    } else {
        val primary = Color(immersive.colors[0].toInt())
        val secondary = Color(immersive.colors[1].toInt())
        val background = Color(immersive.colors[2].toInt())
        val topBase = secondary.copy(alpha = 0.24f).compositeOver(background)
        SystemUiStyle(
            top = blendBackdrop(topBackdrop, primary.copy(alpha = 0.22f).compositeOver(topBase)),
            bottom = blendBackdrop(topBackdrop, secondary.copy(alpha = 0.12f).compositeOver(background)),
        )
    }
    val darkStatus = when (options.barIcons) {
        RfwBarIcons.Auto -> uiStyle.darkStatusIcons
        RfwBarIcons.Dark -> true
        RfwBarIcons.Light -> false
    }
    val darkNav = when (options.barIcons) {
        RfwBarIcons.Auto -> uiStyle.darkNavIcons
        RfwBarIcons.Dark -> true
        RfwBarIcons.Light -> false
    }
    if (options.controlSystemBars) {
        SystemBarIconClaim(
            lightStatusIcons = !darkStatus,
            lightNavigationIcons = !darkNav,
            priority = SystemBarIconPriority.Home,
        )
    }

    // MediaQuery
    val layoutDirection = LocalLayoutDirection.current
    val status = WindowInsets.statusBarsIgnoringVisibility
    val nav = WindowInsets.navigationBarsIgnoringVisibility
    val sys = WindowInsets.systemBarsIgnoringVisibility
    val realPadding = with(density) {
        REdges(
            sys.getLeft(this, layoutDirection) / density.density,
            status.getTop(this) / density.density,
            sys.getRight(this, layoutDirection) / density.density,
            nav.getBottom(this) / density.density,
        )
    }
    val viewPadding = options.viewPadding ?: realPadding

    val gridState = rememberSaveable(
        key = "rfw-home-${compiled.theme.id}-${state.sourceKey}-${state.selectedTypeId}",
        saver = LazyListState.Saver,
    ) { LazyListState() }
    val hazeState = rememberHazeState()
    val categoryHazeState = rememberHazeState()
    val canvasTarget = topBackdrop ?: scheme.surface
    val textDefaults = remember(scheme.onSurface) { materialBodyMedium(scheme.onSurface) }
    val iconDefaults = remember(scheme.surface) {
        RfwIconTheme(if (scheme.surface.luminance() < 0.5f) Color.White else Color(0xDD000000))
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), propagateMinConstraints = true) {
        val displayArt = remember(tmdbArt, TmdbStore.logoLocks) {
            tmdbArt.mapValues { (_, art) ->
                val path = TmdbStore.lockedLogo(art.tmdbId, art.isMovie)
                if (path == null) art else art.copy(logo = com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(path, "w500"))
            }
        }
        val data = remember(state, refresh.holding, immersive, schemeColors, width, height, compiled, displayArt, tmdbFlags, showCategory, skin, options.booting) {
            mapOf("home" to RfwHomeData.build(refresh.shown(state), compiled.theme.name, width, height, immersive, schemeColors, displayArt, tmdbFlags, showCategory, skin, options.booting))
        }
        // 骨架的呼吸：一个共享的进度，占位色块和文字条在绘制阶段读它，不触发重组
        val skeletonPulse = if (options.booting) {
            androidx.compose.animation.core.rememberInfiniteTransition(label = "rfwSkeleton").animateFloat(
                0f, 1f,
                androidx.compose.animation.core.infiniteRepeatable(
                    androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                    androidx.compose.animation.core.RepeatMode.Reverse,
                ),
                label = "rfwSkeletonPulse",
            )
        } else null
        val revision = stateStore.revision
        val root = remember(compiled, data, revision) {
            runCatching { compiled.runtime.render(data = data, states = stateStore) }.getOrNull()
        }
        val categoryVisible = remember { androidx.compose.animation.core.MutableTransitionState(showCategory) }
        categoryVisible.targetState = showCategory
        val categoryActive = hasCategoryPage && (categoryVisible.currentState || categoryVisible.targetState)
        val categoryRoot = if (categoryActive) {
            remember(compiled, data, revision) {
                runCatching { compiled.runtime.render(CATEGORY_PAGE, data = data, states = stateStore) }.getOrNull()
            }
        } else null
        var loadMoreRequestedForPage by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(state.page, state.listPhase) { loadMoreRequestedForPage = null }

        val allowTrailer = tmdbActive && TmdbStore.trailerAutoplayEnabled && options.inspector == null
        val effectiveHomeVisible = LocalRfwHomeVisible.current && !categoryActive
        val currentImmersiveSetter by rememberUpdatedState<(Int) -> Unit>({ index -> setImmersiveIndex(index) })
        // 使用稳定的目标画布色而非逐帧 animateColorAsState，避免每次换页触发 550ms 全树重组与 Haze 着色器反复重建。
        val peekHost = remember(
            hazeState, canvasTarget, scheme.surfaceContainerHigh, scheme.onSurfaceVariant, effectiveHomeVisible, allowTrailer,
        ) {
            RfwPeekHost(
                onOpenRecommend = { index -> currentState.recommend.getOrNull(index)?.let(currentCallbacks.onOpenItem) },
                onImmersivePage = { index -> currentImmersiveSetter(index) },
                placeholderColor = scheme.surfaceContainerHigh,
                onSurfaceVariant = scheme.onSurfaceVariant,
                hazeState = hazeState,
                canvasColor = canvasTarget,
                homeVisible = effectiveHomeVisible,
                allowTrailerPreview = allowTrailer,
            )
        }
            CompositionLocalProvider(
            LocalRfwEvents provides { event ->
                stateStore.handle(event) { e ->
                    val navNow = RfwNav(
                        // 和壳子原生首页的下拉刷新是同一个动作：刷新当前分类（精选重拉首页推荐）
                        refresh = { currentCallbacks.onRefresh() },
                        selectSkin = { id ->
                            skinId = id
                            RfwThemeStore.setSkin(compiled.theme.id, id)
                        },
                        openCategory = rfwNav.openCategory,
                        closeCategory = rfwNav.closeCategory,
                        scrollToTop = {
                            scope.launch {
                                if (categoryVisible.targetState) categoryGrid.animateScrollToItem(0) else gridState.animateScrollToItem(0)
                            }
                        },
                    )
                    dispatch(e, currentState, currentCallbacks, navNow) { index ->
                        currentState.recommend.getOrNull(index)?.let(currentCallbacks.onOpenItem)
                    }
                }
            },
            LocalRfwText provides textDefaults,
            LocalRfwRefreshPulse provides refresh.pulse,
            RfwSkeleton.LocalPulse provides skeletonPulse,
            LocalRfwIconTheme provides iconDefaults,
            LocalRfwViewPadding provides viewPadding,
            LocalRfwMediaPadding provides viewPadding,
            LocalRfwPeekHost provides peekHost,
            LocalRfwScrollHost provides RfwScrollHost(
                gridState = gridState,
                onNearEnd = {
                    val s = currentState
                    if (!s.loadingMore && s.listPhase == com.github.tvbox.osc.mobile.data.LoadPhase.Ready &&
                        s.page < s.pageCount && loadMoreRequestedForPage != s.page
                    ) {
                        loadMoreRequestedForPage = s.page
                        currentCallbacks.onLoadMore()
                    }
                },
            ),
        ) {
            // 页面里没有 PeekStickyGrid 网格（比如分区首页）时，刷新结束整页轻闪一下
            val gridless = remember(root, categoryRoot, showCategory) {
                (if (showCategory) categoryRoot else root)?.let(::hasStickyGrid) != true
            }
            val pulse = refresh.pulse
            androidx.compose.foundation.layout.Box(
                Modifier.then(
                    if (!gridless) Modifier else Modifier.graphicsLayer {
                        val p = pulse.value
                        if (p < 1f) {
                            val t = (p * 1.6f).coerceIn(0f, 1f)
                            alpha = 0.5f + 0.5f * (1f - (1f - t) * (1f - t) * (1f - t))
                        }
                    },
                ),
                propagateMinConstraints = true,
            ) {
                if (root == null) {
                    FProxy(Modifier.background(scheme.surface), null)
                } else {
                    RfwNode(root)
                }
                // 刷新指示器：和原生首页下拉刷新同一个 M3 指示器。刷新时旧内容留着，没有它就看不出点了刷新。
                // 主题自己用 PeekStickyGrid(onRefresh) 做了下拉刷新的页面，由它画，这里不重复
                val selfPull = remember(root, categoryRoot, showCategory) {
                    (if (showCategory) categoryRoot else root)?.let(::hasPullToRefresh) == true
                }
                if (!selfPull && !com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) HostRefreshIndicator(state.refreshing || refresh.holding, viewPadding.top)
                // 二级分类页：盖在首页上，首页不销毁（返回时滚动位置、轮播都还在）
                if (hasCategoryPage) {
                    androidx.compose.animation.AnimatedVisibility(
                        visibleState = categoryVisible,
                        enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } +
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
                        exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } +
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(240)),
                    ) {
                        CompositionLocalProvider(
                            LocalRfwPeekHost provides peekHost.copy(hazeState = categoryHazeState),
                            LocalRfwInsideHazeSource provides false,
                            LocalRfwScrollHost provides RfwScrollHost(gridState = categoryGrid, onNearEnd = LocalRfwScrollHost.current.onNearEnd),
                        ) {
                            if (categoryRoot != null) RfwNode(categoryRoot)
                        }
                    }
                }
            }
        }
    }
}


/** 元素树里有没有自带下拉刷新的 PeekStickyGrid */
private fun hasPullToRefresh(e: RfwElement): Boolean {
    if (e.type == "PeekStickyGrid" && e.event("onRefresh") != null) return true
    return e.args.values.any { v ->
        when (v) {
            is RfwElement -> hasPullToRefresh(v)
            is List<*> -> v.any { it is RfwElement && hasPullToRefresh(it) }
            else -> false
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HostRefreshIndicator(refreshing: Boolean, top: Float) {
    val ptr = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    // 外层 Box 传下来的最小约束是整屏，这里自己再包一层，指示器才是原本的小圆
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize().padding(top = top.dp),
        contentAlignment = androidx.compose.ui.Alignment.TopCenter,
    ) {
        androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(state = ptr, isRefreshing = refreshing)
    }
}


private fun hasStickyGrid(e: RfwElement): Boolean {
    if (e.type == "PeekStickyGrid") return true
    return e.args.values.any { v ->
        when (v) {
            is RfwElement -> hasStickyGrid(v)
            is List<*> -> v.any { it is RfwElement && hasStickyGrid(it) }
            else -> false
        }
    }
}
