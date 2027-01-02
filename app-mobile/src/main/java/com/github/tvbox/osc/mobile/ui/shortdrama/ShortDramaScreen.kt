package com.github.tvbox.osc.mobile.ui.shortdrama

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.action.MobileActionHandler
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.node.NodeUiEvents
import com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal val DramaAccent: Color
    @Composable get() = dramaPalette().accent

private data class DramaPlayerRoute(val detail: DramaDetail, val episode: Int, val source: Int)

/** The short-drama tab is an independent shell with its own five-item bottom bar. */
@Composable
fun ShortDramaScreen(active: Boolean, onExit: () -> Unit, onOpenApi: () -> Unit) {
    if (!com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap.hasCapability("media3")) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("短剧播放需要 Exo 插件，请到设置的插件管理中自行安装。", Modifier.padding(24.dp))
        }
        return
    }
    val vm: ShortDramaHomeViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val sourceRevision by ShortDramaRepository.sourceRevision.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // TV 短剧三区域焦点：左侧栏 / 中间舞台 / 右侧选集面板，显式互跳不靠猜
    val tvStageFocus = remember { FocusRequester() }
    val tvRailFocus = remember { FocusRequester() }
    val tvPanelFocus = remember { FocusRequester() }
    val isTv = LocalTvMode.current
    var tvHasFocus by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val playbackPool = remember { DramaPlaybackPool() }
    var sourcesOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchInitial by remember { mutableStateOf("") }
    var searchSource by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf<List<DramaItem>>(emptyList()) }
    var player by remember { mutableStateOf<DramaPlayerRoute?>(null) }
    var details by remember { mutableStateOf<DramaDetail?>(null) }
    var comments by remember { mutableStateOf<Pair<DramaDetail, DramaEpisode>?>(null) }
    var linkTarget by remember { mutableStateOf<Pair<String, VodLinkSpan>?>(null) }
    var opening by remember { mutableStateOf<DramaItem?>(null) }
    var openJob by remember { mutableStateOf<Job?>(null) }
    var openingGeneration by remember { mutableIntStateOf(0) }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = if (navInset < 8.dp) 20.dp else navInset
    // 横屏：底部五项栏换成左侧竖栏，页面不再给底栏留高度，改为左侧让出竖栏宽度
    val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
    val railInset = if (landscape) DramaRailWidth + com.github.tvbox.osc.mobile.ui.adaptive.safeStartInset() else 0.dp
    val bottomInset = if (landscape) navInset + 8.dp else bottomPadding + 52.dp
    val overlay = searchOpen || folders.isNotEmpty() || player != null || details != null || comments != null ||
        linkTarget != null || opening != null
    val immersive = state.tab == 0 || player != null
    val feedActive = active && resumed && state.tab == 0 && !overlay && !sourcesOpen

    val palette = dramaPalette()
    if (active) SystemBarIconClaim(immersive || palette.lightContent)
    LaunchedEffect(active, sourceRevision) { if (active) vm.syncSources() }
    LaunchedEffect(feedActive) { vm.setFeedActive(feedActive) }
    // TV 焦点看门狗：控件自动隐藏、翻页或列表刷新会把焦点节点移除，
    // 焦点一丢遥控器就选不中任何东西。整页无焦点时把焦点交回舞台/侧栏。
    LaunchedEffect(isTv, active, state.tab, overlay, sourcesOpen, tvHasFocus) {
        if (isTv && active && !overlay && !sourcesOpen && !tvHasFocus) {
            // 焦点节点可能正重组没挂上，一次请求失败不能就此罢工：循环重试到光标回来
            while (true) {
                delay(600)
                runCatching {
                    if (state.tab == 0) tvStageFocus.requestFocus() else tvRailFocus.requestFocus()
                }
            }
        }
    }
    // 站源合并事件只做签名比对：短剧源没变就不刷新，别把正在加载的推荐流
    // 反复取消重来（冷启动接口刷新时最容易把首次加载打断到未能加载）。
    LaunchedEffect(Unit) { NodeUiEvents.sitesMerged.collect { vm.syncSources() } }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) { onDispose { openJob?.cancel(); playbackPool.clear(); vm.setFeedActive(false) } }

    fun openPlayer(detail: DramaDetail, episode: Int = 0, source: Int = 0) {
        details = null
        comments = null
        player = DramaPlayerRoute(detail, episode, source)
    }

    fun openItem(item: DramaItem, resume: Boolean = false) {
        if (item.isFolder) {
            folders = folders + item
            return
        }
        val source = ApiConfig.get().getSource(item.sourceKey)
        if (item.action.isNotEmpty() || item.tag == "action") {
            if (source == null) return
            MobileActionHandler.handle(
                item = VodItem(item.id, item.name, item.pic, item.remarks, item.year.toIntOrNull() ?: 0,
                    item.type, "", item.sourceKey, item.tag, item.year, item.action.ifBlank { null }),
                source = source,
                onRefresh = { vm.loadCategory() },
                onOpenWebview = { url, _ -> NodeUiEvents.emitWebview(url) },
                onNavigateDetail = { id, name -> openItem(item.copy(id = id, name = name ?: item.name, action = "", tag = "")) },
                onNavigateSearch = { keyword, _ -> searchInitial = keyword; searchSource = item.sourceKey; searchOpen = true },
            )
            return
        }
        if (opening != null) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val request = ++openingGeneration
        opening = item
        openJob = scope.launch {
            try {
                val detail = ShortDramaRepository.detail(item)
                if (request != openingGeneration) return@launch
                if (detail.sources.none { it.episodes.isNotEmpty() }) error("暂无可播放的剧集")
                val progress = if (resume) ShortDramaRepository.progress(item.sourceKey, item.id) else null
                openPlayer(detail, progress?.episodeIndex ?: 0, progress?.sourceIndex ?: 0)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (request == openingGeneration) Toast.makeText(context, "加载失败：${error.message.orEmpty()}", Toast.LENGTH_SHORT).show()
            } finally {
                if (request == openingGeneration) opening = null
            }
        }
    }

    BackHandler(enabled = active && !overlay) {
        if (state.tab == 1 && vm.backFolder()) return@BackHandler
        onExit()
    }

    CompositionLocalProvider(
        LocalDramaPlaybackPool provides playbackPool,
        com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset provides railInset,
    ) {
    Box(Modifier.fillMaxSize().background(if (state.tab == 0) Color.Black else palette.background)
        .then(if (isTv) Modifier.onFocusChanged { tvHasFocus = it.hasFocus } else Modifier)) {
        // 覆盖层（播放器/详情/搜索）打开时底层页签和侧栏退出焦点树：
        // 否则全屏控件隐藏后焦点会逃到播放器底下的侧栏，退出全屏光标落在左栏回不来。
        Box(Modifier.fillMaxSize()
            .then(if (overlay || sourcesOpen) Modifier.focusProperties { canFocus = false } else Modifier)) {
        KeepAliveDramaTab(visible = state.tab == 0) {
            DramaFeed(
                state = state, active = feedActive, bottomInset = bottomInset,
                onIndex = vm::setFeedIndex, onRefresh = vm::refreshFeed,
                onRetryDetail = vm::retryFeedDetail, onFailure = vm::failFeed, onPlayed = vm::feedPlayed,
                onOpenPlayer = { detail, episode -> openPlayer(detail, episode) }, onOpenApi = onOpenApi,
                tvStageFocus = tvStageFocus, tvRailFocus = tvRailFocus, tvPanelFocus = tvPanelFocus,
            )
        }
        KeepAliveDramaTab(visible = state.tab == 1) {
            DramaTheater(
                state = state, bottomInset = bottomInset, onRetry = vm::loadTheater,
                onRefresh = { vm.loadCategory() }, onLoadMore = { vm.loadCategory(more = true) },
                onSelectCategory = vm::selectCategory, onMoveCategory = vm::moveCategory,
                onSelectFilter = vm::selectFilter, onBackFolder = { vm.backFolder() },
                onItem = { if (it.isFolder) vm.enterFolder(it) else openItem(it) },
                onSearch = { searchInitial = ""; searchSource = state.sourceKey; searchOpen = true },
                onOpenApi = onOpenApi,
            )
        }
        KeepAliveDramaTab(visible = state.tab == 2) {
            DramaHistory(bottomInset, onItem = { item, resume -> openItem(item, resume) })
        }
        if (landscape) DramaSideRail(state.tab, sourceName = state.sourceName, onSelect = vm::selectTab,
            onSources = { sourcesOpen = true }, onExit = onExit, modifier = Modifier.align(Alignment.CenterStart),
            tvStageFocus = tvStageFocus, tvRailFocus = tvRailFocus)
        else DramaBottomBar(state.tab, bottomPadding, sourceName = state.sourceName, onSelect = vm::selectTab,
            onSources = { sourcesOpen = true }, onExit = onExit, modifier = Modifier.align(Alignment.BottomCenter))
        }

        // 以下是整页覆盖层（搜索/文件夹/播放器/详情），盖住侧栏，不需要让位
        CompositionLocalProvider(com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset provides 0.dp) {
        if (searchOpen) DramaSearchScreen(
            sourceKey = searchSource, initial = searchInitial, onBack = { searchOpen = false }, onItem = { openItem(it) },
        )
        if (folders.isNotEmpty()) {
            val folder = folders.last()
            key(folder.key) {
                DramaFolderScreen(folder, onBack = { folders = folders.dropLast(1) }, onItem = { openItem(it) })
            }
        }
        player?.let { route ->
            key(route.detail.item.key, route.episode, route.source) {
                ShortDramaPlayer(
                    detail = route.detail, initialEpisode = route.episode, initialSource = route.source,
                    active = active && details == null && opening == null && linkTarget == null,
                    prepare = active,
                    onBack = { player = null },
                    onDetails = { details = it },
                    onComments = { detail, episode -> comments = detail to episode },
                    onOpenLink = { linkTarget = route.detail.item.sourceKey to it },
                )
            }
        }
        details?.let { detail ->
            ShortDramaDetailScreen(detail, onBack = { details = null }, onPlay = { item ->
                if (item.key == player?.detail?.item?.key) details = null else openItem(item)
            }, onOpenLink = { linkTarget = detail.item.sourceKey to it })
        }
        comments?.let { (detail, episode) ->
            ShortDramaCommentSheet(detail, episode, onDismiss = { comments = null })
        }
        linkTarget?.let { (sourceKey, span) ->
            DramaLinkScreen(sourceKey, span, onBack = { linkTarget = null }, onItem = { item ->
                linkTarget = null
                details = null
                openItem(item)
            })
        }
        opening?.let { item ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .42f)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
                DramaOpeningCard(item)
            }
        }
        }
    }
    }
    // Register after the underlying player/details so a pending navigation is cancelled first.
    BackHandler(enabled = active && opening != null) { ++openingGeneration; openJob?.cancel(); opening = null }
    if (sourcesOpen) DramaSourceSheet(state, onDismiss = { sourcesOpen = false }, onSelect = { key ->
        sourcesOpen = false
        vm.selectSource(key)
    }, onOpenApi = { sourcesOpen = false; onOpenApi() })
}

/** Keep the video session and scroll states alive without placing hidden tabs in the hit-test tree. */
@Composable
private fun KeepAliveDramaTab(visible: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()
        .then(if (visible) Modifier else Modifier.focusProperties { canFocus = false })
        .layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, child.height) { if (visible) child.place(0, 0) }
    }) { content() }
}

@Composable
private fun DramaFeed(
    state: DramaHomeState, active: Boolean, bottomInset: Dp,
    onIndex: (Int) -> Unit, onRefresh: () -> Unit, onRetryDetail: (DramaItem) -> Unit,
    onFailure: (DramaItem) -> Unit, onPlayed: () -> Unit, onOpenPlayer: (DramaDetail, Int) -> Unit, onOpenApi: () -> Unit,
    tvStageFocus: FocusRequester, tvRailFocus: FocusRequester, tvPanelFocus: FocusRequester,
) {
    when {
        state.feedLoading -> DramaLoading("正在加载推荐短剧...", dark = true)
        state.feedError.isNotEmpty() -> DramaEmpty(state.feedError, dark = true, button = if (state.sources.isEmpty()) "配置接口" else "重试",
            onClick = if (state.sources.isEmpty()) onOpenApi else onRefresh)
        state.feed.isEmpty() -> DramaEmpty("暂无推荐内容", dark = true, button = "刷新", onClick = onRefresh)
        else -> key(state.feedGeneration) {
            val pager = rememberPagerState(initialPage = state.feedIndex.coerceIn(0, state.feed.lastIndex), pageCount = { state.feed.size })
            var lastSettled by remember { mutableIntStateOf(pager.settledPage) }
            var direction by remember { mutableIntStateOf(1) }
            var readyItemKey by remember { mutableStateOf<String?>(null) }
            val currentItemKey = state.feed.getOrNull(pager.settledPage)?.key
            val isTv = LocalTvMode.current
            val feedFocus = tvStageFocus
            val feedLandscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
            val railInset = com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset.current
            var feedFocused by remember { mutableStateOf(false) }
            val feedScope = rememberCoroutineScope()
            LaunchedEffect(isTv, active) {
                // 进推荐流/全屏播放退出回推荐流：焦点直接交回舞台，
                // 不能落到左侧栏。舞台靶可能正重组，循环重试到聚焦为止。
                if (isTv && active) {
                    repeat(8) {
                        delay(200)
                        if (feedFocused) return@LaunchedEffect
                        runCatching { feedFocus.requestFocus() }
                    }
                }
            }
            LaunchedEffect(pager, active) {
                if (active) snapshotFlow { pager.settledPage }.distinctUntilChanged().collect {
                    if (it != lastSettled) direction = if (it > lastSettled) 1 else -1
                    lastSettled = it
                    onIndex(it)
                }
            }
            val nextIndex = when {
                pager.targetPage != pager.settledPage -> pager.targetPage
                pager.isScrollInProgress && pager.currentPageOffsetFraction < -.05f -> pager.settledPage - 1
                pager.isScrollInProgress && pager.currentPageOffsetFraction > .05f -> pager.settledPage + 1
                else -> pager.settledPage + direction
            }
            Box(Modifier.fillMaxSize()) {
            VerticalPager(
                state = pager,
                // TV 遥控切剧走舞台按键；翻页容器禁手势/带入滚动，避免右侧选集焦点
                // bringIntoView 把整页翻页和面板滚动互相触发、疯狂滑动
                userScrollEnabled = !isTv,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { index -> state.feed[index].key },
            ) { index ->
                val item = state.feed[index]
                val detail = state.feedDetails[item.key]
                val error = state.feedDetailErrors[item.key]
                val current = pager.settledPage == index
                Box(Modifier.fillMaxSize().background(Color.Black)
                    .then(if (isTv && !current) Modifier.focusProperties { canFocus = false } else Modifier)) {
                    when {
                        detail != null -> ShortDramaPlayer(
                            detail = detail, initialEpisode = 0, initialSource = 0,
                            active = active && current && !pager.isScrollInProgress, bottomInset = bottomInset, feedMode = true,
                            prepare = active && (current || (index == nextIndex && readyItemKey == currentItemKey)), preloadOnly = !current,
                            onBack = {}, onDetails = { onOpenPlayer(it, 0) }, onComments = { _, _ -> },
                            onOpenPlayer = onOpenPlayer,
                            tvPanelFocus = if (current) tvPanelFocus else null, tvStageFocus = tvStageFocus,
                            onPlaybackError = { if (current) { onIndex(index); onFailure(item) } }, onPlaybackStarted = onPlayed,
                            onReadyForPreload = { ready ->
                                if (ready) readyItemKey = item.key
                                else if (readyItemKey == item.key) readyItemKey = null
                            },
                        )
                        else -> {
                            if (item.pic.isNotBlank()) AsyncImage(
                                model = rememberPicModel(item.pic), contentDescription = item.name,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = .5f,
                            )
                            if (error == null) DramaLoading("加载中...", dark = true)
                            else {
                                DramaEmpty(error, dark = true, button = "重试", onClick = { onRetryDetail(item) })
                                LaunchedEffect(item.key, active, current, error, pager.isScrollInProgress) {
                                    if (active && current && !pager.isScrollInProgress) { delay(1000); onIndex(index); onFailure(item) }
                                }
                            }
                        }
                    }
                }
            }
            // TV 舞台独立焦点靶：焦点请求不能落到翻页容器上（会滑进右侧面板
            // 没描边的封面/标题点击区，光标看不见）。靶在舞台中央，聚焦时
            // 整个舞台粗描边+底色，上下切剧、确认进全集、左右三区互跳。
            if (isTv) {
                if (feedFocused) {
                    Box(Modifier.fillMaxSize()
                        .padding(start = railInset + 4.dp, end = if (feedLandscape) 384.dp else 4.dp, top = 4.dp, bottom = 4.dp)
                        .background(DramaAccent.copy(alpha = .08f), RoundedCornerShape(16.dp))
                        .border(4.dp, DramaAccent, RoundedCornerShape(16.dp)))
                }
                Box(Modifier.align(Alignment.Center).size(width = 200.dp, height = 120.dp)
                    .focusProperties {
                        left = tvRailFocus
                        if (feedLandscape) right = tvPanelFocus
                    }
                    .focusRequester(feedFocus)
                    .onFocusChanged { feedFocused = it.isFocused }
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (!feedFocused || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> {
                                val next = (pager.settledPage + 1).coerceAtMost(state.feed.lastIndex)
                                if (next != pager.settledPage) feedScope.launch { pager.animateScrollToPage(next) }
                                true
                            }
                            Key.DirectionUp -> {
                                val prev = (pager.settledPage - 1).coerceAtLeast(0)
                                if (prev != pager.settledPage) feedScope.launch { pager.animateScrollToPage(prev) }
                                true
                            }
                            Key.DirectionLeft -> { runCatching { tvRailFocus.requestFocus() }; true }
                            Key.DirectionRight -> {
                                if (feedLandscape) { runCatching { tvPanelFocus.requestFocus() }; true } else false
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                val item = state.feed.getOrNull(pager.settledPage)
                                val detail = item?.let { state.feedDetails[it.key] }
                                if (detail != null) { onOpenPlayer(detail, 0); true } else false
                            }
                            else -> false
                        }
                    })
            }
            }
        }
    }
}

@Composable
private fun DramaOpeningCard(item: DramaItem) {
    Column(Modifier.width(168.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xE6161619)).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(92.dp).aspectRatio(.72f).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = .08f))) {
            if (item.pic.isNotBlank()) AsyncImage(model = rememberPicModel(item.pic), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.5.dp, trackColor = Color.White.copy(alpha = .2f))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stripDramaHtml(item.name), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text("正在打开…", color = Color.White.copy(alpha = .55f), fontSize = 12.sp)
    }
}

/** 横屏侧栏宽度（不含左侧安全区） */
private val DramaRailWidth = 72.dp

/** 横屏版五项栏：竖排在左侧，配色、项目与底栏一致 */
@Composable
private fun DramaSideRail(
    tab: Int, sourceName: String, onSelect: (Int) -> Unit, onSources: () -> Unit,
    onExit: () -> Unit, modifier: Modifier = Modifier,
    tvStageFocus: FocusRequester? = null, tvRailFocus: FocusRequester? = null,
) {
    val immersive = tab == 0
    val palette = dramaPalette()
    val isTv = LocalTvMode.current
    val tvIndication = LocalIndication.current
    val inactive = if (immersive) Color.White.copy(alpha = .62f) else palette.secondary
    val active = if (immersive) Color.White else palette.text
    val haptic = LocalHapticFeedback.current
    val background = if (immersive) Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .92f), Color.Black.copy(alpha = .6f)))
        else SolidColor(palette.bar)
    Row(modifier.fillMaxHeight().background(background).dramaTouchBlocker()
        .then(if (isTv && tab == 0 && tvStageFocus != null) Modifier.focusProperties { right = tvStageFocus } else Modifier)) {
        Column(
            Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Start))
                .statusBarsPadding()
                .navigationBarsPadding()
                .width(DramaRailWidth)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            @Composable
            fun railButton(name: String, icon: ImageVector, selectedIcon: ImageVector, selected: Boolean, onClick: () -> Unit) {
                var focused by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                    .then(if (selected && tvRailFocus != null) Modifier.focusRequester(tvRailFocus) else Modifier)
                    .then(if (isTv && tab == 0 && tvStageFocus != null) Modifier
                        .focusProperties { right = tvStageFocus }
                        .onPreviewKeyEvent { event ->
                            if (focused && event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                                runCatching { tvStageFocus.requestFocus() }; true
                            } else false
                        } else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (focused) DramaAccent.copy(alpha = .28f) else Color.Transparent)
                    .border(if (focused) 3.5.dp else 0.dp, if (focused) DramaAccent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = if (isTv) tvIndication else null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
                }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (selected) selectedIcon else icon, name, Modifier.size(23.dp), tint = if (selected) active else inactive)
                    Spacer(Modifier.height(2.dp))
                    Text(name, fontSize = 10.5.sp, lineHeight = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) active else inactive)
                }
            }
            railButton("推荐", Icons.Outlined.PlayCircle, Icons.Rounded.PlayCircle, tab == 0) { onSelect(0) }
            railButton("剧场", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary, tab == 1) { onSelect(1) }
            var sourceFocused by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                .then(if (isTv && tab == 0 && tvStageFocus != null) Modifier
                    .focusProperties { right = tvStageFocus }
                    .onPreviewKeyEvent { event ->
                        if (sourceFocused && event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                            runCatching { tvStageFocus.requestFocus() }; true
                        } else false
                    } else Modifier)
                .onFocusChanged { sourceFocused = it.isFocused }
                .clip(RoundedCornerShape(12.dp))
                .background(if (sourceFocused) DramaAccent.copy(alpha = .28f) else Color.Transparent)
                .border(if (sourceFocused) 3.5.dp else 0.dp, if (sourceFocused) DramaAccent else Color.Transparent, RoundedCornerShape(12.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = if (isTv) tvIndication else null, onClick = onSources)
                .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(42.dp).height(27.dp).clip(RoundedCornerShape(9.dp)).background(Brush.horizontalGradient(DramaGradient)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SwapHoriz, "选择短剧源", Modifier.size(19.dp), tint = Color.White)
                }
                Spacer(Modifier.height(3.dp))
                Text(sourceName.ifBlank { "换源" }, fontSize = 9.5.sp, lineHeight = 11.sp, color = inactive, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
            }
            railButton("历史", Icons.Outlined.History, Icons.Rounded.History, tab == 2) { onSelect(2) }
            railButton("首页", Icons.Outlined.Home, Icons.Rounded.Home, false) { onExit() }
        }
        VerticalDivider(thickness = .5.dp, color = if (immersive) Color.White.copy(alpha = .08f) else palette.divider)
    }
}

@Composable
private fun DramaBottomBar(
    tab: Int, bottomPadding: Dp, sourceName: String, onSelect: (Int) -> Unit, onSources: () -> Unit,
    onExit: () -> Unit, modifier: Modifier = Modifier,
) {
    val immersive = tab == 0
    val palette = dramaPalette()
    val isTv = LocalTvMode.current
    val tvIndication = LocalIndication.current
    val inactive = if (immersive) Color.White.copy(alpha = .62f) else palette.secondary
    val active = if (immersive) Color.White else palette.text
    val haptic = LocalHapticFeedback.current
    val background = if (immersive) Brush.verticalGradient(listOf(Color.Black.copy(alpha = .6f), Color.Black.copy(alpha = .92f)))
        else SolidColor(palette.bar)
    Column(modifier.fillMaxWidth().background(background).dramaTouchBlocker()) {
        HorizontalDivider(thickness = .5.dp, color = if (immersive) Color.White.copy(alpha = .08f) else palette.divider)
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun RowScope.tabButton(name: String, icon: ImageVector, selectedIcon: ImageVector, selected: Boolean, onClick: () -> Unit) {
                Column(Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = remember { MutableInteractionSource() }, indication = if (isTv) tvIndication else null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(if (selected) selectedIcon else icon, name, Modifier.size(23.dp), tint = if (selected) active else inactive)
                    Spacer(Modifier.height(2.dp))
                    Text(name, fontSize = 10.5.sp, lineHeight = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) active else inactive)
                }
            }
            tabButton("推荐", Icons.Outlined.PlayCircle, Icons.Rounded.PlayCircle, tab == 0) { onSelect(0) }
            tabButton("剧场", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary, tab == 1) { onSelect(1) }
            Column(Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = remember { MutableInteractionSource() }, indication = if (isTv) tvIndication else null, onClick = onSources),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.width(42.dp).height(27.dp).clip(RoundedCornerShape(9.dp)).background(Brush.horizontalGradient(DramaGradient)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SwapHoriz, "选择短剧源", Modifier.size(19.dp), tint = Color.White)
                }
                Spacer(Modifier.height(3.dp))
                Text(sourceName.ifBlank { "换源" }, fontSize = 9.5.sp, lineHeight = 11.sp, color = inactive, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
            }
            tabButton("历史", Icons.Outlined.History, Icons.Rounded.History, tab == 2) { onSelect(2) }
            tabButton("首页", Icons.Outlined.Home, Icons.Rounded.Home, false) { onExit() }
        }
        Spacer(Modifier.height(bottomPadding))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DramaSourceSheet(state: DramaHomeState, onDismiss: () -> Unit, onSelect: (String) -> Unit, onOpenApi: () -> Unit) {
    BaseThemeOverlay {
        val palette = dramaSheetPalette()
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.background, contentColor = palette.text, dragHandle = null,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
            Column(Modifier.fillMaxWidth().heightIn(max = com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(.62f))) {
                DramaSheetHandle(palette.divider)
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("切换短剧源", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text("共 ${state.sources.size} 个可用源", fontSize = 12.sp, color = palette.secondary)
                    }
                    TextButton(onClick = onOpenApi) { Text("接口管理", fontSize = 13.sp, color = palette.secondary) }
                }
                if (state.sources.isEmpty()) Box(Modifier.fillMaxWidth().height(280.dp)) {
                    DramaEmpty("没有找到短剧源", subtitle = "添加接口，或在设置里把站源归类为短剧", button = "配置接口", onClick = onOpenApi)
                }
                else LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.sources, key = { it.key }) { source ->
                        val selected = state.sourceKey == source.key
                        val shape = RoundedCornerShape(12.dp)
                        Row(Modifier.fillMaxWidth().clip(shape)
                            .background(if (selected) palette.accentSoft else palette.card)
                            .border(1.dp, if (selected) palette.accent.copy(alpha = .45f) else Color.Transparent, shape)
                            .clickable { onSelect(source.key) }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (selected) Brush.linearGradient(DramaGradient) else SolidColor(palette.fill)),
                                contentAlignment = Alignment.Center) {
                                Text(dramaSourceInitial(source.name), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else palette.secondary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(source.name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.accent else palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (selected) Icon(Icons.Rounded.CheckCircle, "当前源", Modifier.size(20.dp), tint = palette.accent)
                        }
                    }
                }
            }
        }
    }
}

/** First meaningful character of a source name, skipping decorations such as "[短]" or emoji. */
private fun dramaSourceInitial(name: String): String {
    val cleaned = name.replace(Regex("[\\[【(（].*?[]】)）]"), "").trim()
    val first = (cleaned.ifEmpty { name }).firstOrNull { it.isLetterOrDigit() } ?: return "源"
    return first.uppercaseChar().toString()
}
