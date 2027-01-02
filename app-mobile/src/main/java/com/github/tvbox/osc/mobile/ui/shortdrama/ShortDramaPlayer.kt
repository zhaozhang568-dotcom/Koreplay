package com.github.tvbox.osc.mobile.ui.shortdrama

import com.github.tvbox.osc.mobile.ui.adaptive.releaseOrientation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.BlindBoxQuota
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan
import com.github.tvbox.osc.mobile.ui.detail.VodLinkText
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import com.github.tvbox.osc.mobile.ui.player.PipController
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.mobile.ui.player.PlayerMiniProgress
import com.github.tvbox.osc.mobile.ui.player.showPlayerMiniProgress
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import xyz.doikki.videoplayer.player.VideoView
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** Dedicated portrait short-drama player; the feed supplies its outer vertical pager. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortDramaPlayer(
    detail: DramaDetail,
    initialEpisode: Int = 0,
    initialSource: Int = 0,
    active: Boolean = true,
    prepare: Boolean = active,
    preloadOnly: Boolean = false,
    bottomInset: Dp = 0.dp,
    feedMode: Boolean = false,
    onBack: () -> Unit,
    onDetails: (DramaDetail) -> Unit,
    onComments: (DramaDetail, DramaEpisode) -> Unit,
    onOpenPlayer: (DramaDetail, Int) -> Unit = { _, _ -> },
    onPlaybackError: () -> Unit = {},
    onPlaybackStarted: () -> Unit = {},
    onReadyForPreload: (Boolean) -> Unit = {},
    onOpenLink: (VodLinkSpan) -> Unit = {},
    tvPanelFocus: FocusRequester? = null,
    tvStageFocus: FocusRequester? = null,
    resolvePlay: suspend (String, String, String) -> DramaPlay = ShortDramaRepository::play,
) {
    val context = LocalContext.current
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    // 横屏（平板/折叠屏横放、手机横放未进全屏）：竖向空间小，侧边按钮更紧凑，面板改为右侧抽屉
    val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
    val haptics = LocalHapticFeedback.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val inheritedPool = LocalDramaPlaybackPool.current
    val ownPool = remember { DramaPlaybackPool() }
    val pool = inheritedPool ?: ownPool
    val owner = remember(detail) { Any() }
    val sourceKey = detail.item.sourceKey
    var sourceIndex by remember(detail) { mutableIntStateOf(initialSource.coerceIn(0, (detail.sources.size - 1).coerceAtLeast(0))) }
    val episodes = detail.sources.getOrNull(sourceIndex)?.episodes.orEmpty()
    val pager = rememberPagerState(initialPage = initialEpisode.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) { episodes.size }
    var currentIndex by remember(detail) { mutableIntStateOf(if (feedMode) 0 else pager.currentPage) }
    var controls by remember(detail) { mutableStateOf(true) }
    // TV 舞台焦点：控件隐藏后焦点交回舞台，上下键切集、确认键开关控件
    val isTvPlayer = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val tvStageRequester = remember { FocusRequester() }
    var tvStageFocused by remember { mutableStateOf(false) }
    var tvPlayerHasFocus by remember { mutableStateOf(false) }
    var normalSpeed by remember(detail) { mutableFloatStateOf(1f) }
    var boost by remember { mutableStateOf(false) }
    var longPressSpeed by remember { mutableFloatStateOf(Hawk.get<Number>("short_drama_long_press_speed", 2f).toFloat()) }
    var options by remember { mutableStateOf(loadDramaDanmakuOptions()) }
    var panel by remember { mutableStateOf("") }
    var infoTab by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var qualityGeneration by remember(detail) { mutableIntStateOf(0) }
    var error by remember(detail) { mutableStateOf<String?>(null) }
    var loading by remember(detail) { mutableStateOf(true) }
    var activeDecoder by remember(detail) { mutableStateOf<DramaDecoder?>(null) }
    // 切集时还没出画的那一小会儿，让上一集继续放，声音不断
    var handingOff by remember(detail) { mutableStateOf<DramaDecoder?>(null) }
    val decoders = remember(detail) { mutableStateMapOf<Int, DramaDecoder>() }
    val resumePositions = remember(detail) { mutableMapOf<Int, Long>() }
    var travelDirection by remember(detail) { mutableIntStateOf(1) }
    var danmaku by remember(detail) { mutableStateOf<List<DramaDanmakuItem>>(emptyList()) }
    var qualities by remember(detail) { mutableStateOf<List<DramaQuality>>(emptyList()) }
    var qualityName by remember(detail) { mutableStateOf("") }
    var favorite by remember(detail) { mutableStateOf(ShortDramaRepository.isFavorite(sourceKey, detail.item.id)) }
    // 右侧点赞：默认空心，点按变红色实心，本地持久化（与详情页共用 drama_like）
    val likePrefs = remember(context) { context.getSharedPreferences("drama_like", Context.MODE_PRIVATE) }
    val likeKey = sourceKey + ":" + detail.item.id
    var liked by remember(detail) { mutableStateOf(likePrefs.getBoolean(likeKey, false)) }
    val likeBase = remember(detail) { dramaLikeBase(detail) }
    fun toggleLike() {
        liked = !liked
        likePrefs.edit().putBoolean(likeKey, liked).apply()
    }
    var commentAvailable by remember(detail) { mutableStateOf(false) }
    var commentTotal by remember(detail) { mutableIntStateOf(0) }
    // Detail player only: landscape videos can rotate into a full-screen layout.
    var fullscreen by remember(detail) { mutableStateOf(false) }
    var locked by remember(detail) { mutableStateOf(false) }
    var lifecycleResumed by remember { mutableStateOf(lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    // 与主播放器共用后台/小窗开关：后台播放或自动小窗开着时，切后台/进小窗不暂停、不释放解码器；
    // 顶栏手动点进小窗也算——不然 lifecycleResumed 一落、prepareNow 变假，解码器当场被释放，小窗画面冻住
    val keepBackground = !feedMode && (PlaybackPrefs.backgroundPlay || PlaybackPrefs.autoPip || PipController.inPip)
    val prepareNow = prepare && (lifecycleResumed || keepBackground)
    val preparationIntent by rememberUpdatedState(prepareNow)
    val speculativeIntent by rememberUpdatedState(preloadOnly)
    val activeNow by rememberUpdatedState(active && prepareNow)
    val latestError by rememberUpdatedState(onPlaybackError)
    val latestStarted by rememberUpdatedState(onPlaybackStarted)
    val latestReadiness by rememberUpdatedState(onReadyForPreload)
    val latestComplete by rememberUpdatedState<() -> Unit> {
        if (!feedMode && currentIndex + 1 < episodes.size) {
            if (lifecycleResumed) scope.launch { pager.animateScrollToPage(currentIndex + 1) }
            else { activeDecoder?.let { ShortDramaRepository.saveProgress(detail, sourceIndex, currentIndex, it.position, it.duration) }; currentIndex += 1 } // 后台/小窗里没有帧动画，直接切集接着播
        }
        else if (!feedMode) Toast.makeText(context, "已经是最后一集了", Toast.LENGTH_SHORT).show()
    }

    fun saveProgress() {
        if (!feedMode && activeDecoder != null) ShortDramaRepository.saveProgress(detail, sourceIndex, currentIndex, activeDecoder!!.position, activeDecoder!!.duration)
    }
    fun releaseDecoder(index: Int) {
        decoders.remove(index)?.let { decoder ->
            decoder.activate(false)
            resumePositions[index] = decoder.position
            pool.release(decoder)
        }
    }
    /** 释放除 [keep] 之外预热的解码器；正在交接的上一集要等它放完最后一段 */
    fun releaseSpeculative(vararg keep: Int) {
        decoders.keys.filter { it !in keep && decoders[it] !== handingOff }.toList().forEach(::releaseDecoder)
    }
    fun stopHandoff() {
        handingOff?.let { it.activate(false); handingOff = null }
    }
    fun toggleFavorite() {
        favorite = ShortDramaRepository.toggleFavorite(detail, sourceIndex, currentIndex)
        Toast.makeText(context, if (favorite) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
    }
    fun selectEpisode(index: Int) {
        panel = ""
        if (feedMode) onOpenPlayer(detail, index)
        else if (!lifecycleResumed) { saveProgress(); currentIndex = index.coerceIn(0, (episodes.size - 1).coerceAtLeast(0)) }
        else scope.launch { pager.scrollToPage(index) }
    }
    fun changeSource(index: Int) {
        if (sourceIndex == index) return
        saveProgress()
        qualityGeneration++
        decoders.keys.toList().forEach(::releaseDecoder)
        handingOff = null
        resumePositions.clear()
        activeDecoder = null
        sourceIndex = index
        currentIndex = currentIndex.coerceAtMost((detail.sources[index].episodes.size - 1).coerceAtLeast(0))
        qualities = emptyList()
        qualityName = ""
        panel = ""
        scope.launch { pager.scrollToPage(currentIndex) }
    }

    if (active) SystemBarIconClaim(true)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) lifecycleResumed = true
            if (event == Lifecycle.Event.ON_PAUSE) {
                lifecycleResumed = false
                // 共用开关：后台播放/自动小窗开着就继续播（进小窗也会先走 ON_PAUSE）
                if (feedMode || !(PlaybackPrefs.backgroundPlay || PlaybackPrefs.autoPip || PipController.inPip)) {
                    activeDecoder?.activate(false)
                }
                saveProgress()
            }
            if (event == Lifecycle.Event.ON_STOP) {
                lifecycleResumed = false
                // 只开自动小窗却没进成小窗（关窗/被系统拦）就停；后台播放开着才继续听
                if (feedMode || !(PlaybackPrefs.backgroundPlay || PipController.inPip)) {
                    activeDecoder?.activate(false)
                }
                saveProgress()
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(detail) {
        onDispose {
            BackgroundPlaybackService.disable(context, owner)
            saveProgress()
            decoders.values.toSet().forEach(pool::release)
            activeDecoder?.let(pool::release)
            decoders.clear()
        }
    }
    DisposableEffect(ownPool) { onDispose { ownPool.clear() } }
    if (!feedMode) {
        val activity = remember(context) { context.findDramaActivity() }
        DisposableEffect(activity) {
            val orientation = activity?.requestedOrientation
            activity?.releaseOrientation()
            onDispose {
                if (orientation != null) activity.requestedOrientation = orientation
                activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
            }
        }
        LaunchedEffect(fullscreen) {
            // 非全屏跟随设备方向（平板/折叠屏横放时左右留黑边居中播放），全屏才锁横屏
            if (fullscreen) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else activity?.releaseOrientation()
            if (!fullscreen) locked = false
            // TV 退出全屏焦点直接回舞台，不落到别的区域；靶正重组时循环重试
            if (isTvPlayer && !fullscreen && active && panel.isEmpty()) {
                repeat(8) {
                    delay(200)
                    if (tvStageFocused) return@LaunchedEffect
                    runCatching { tvStageRequester.requestFocus() }
                }
            }
        }
        // A covered player (details page, another drama opening) always returns to portrait.
        LaunchedEffect(active) { if (!active) fullscreen = false }
        LaunchedEffect(controls, active, panel, fullscreen) {
            activity?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (!active) controller.show(WindowInsetsCompat.Type.systemBars())
                else if (fullscreen) controller.hide(WindowInsetsCompat.Type.systemBars())
                else if (controls || panel.isNotEmpty()) {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                    controller.hide(WindowInsetsCompat.Type.navigationBars())
                } else controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        BackHandler(enabled = active) {
            when {
                panel.isNotEmpty() -> panel = ""
                locked -> controls = true
                fullscreen -> fullscreen = false
                else -> onBack()
            }
        }
        LaunchedEffect(detail) { delay(3000); controls = false }
        // TV 焦点看门狗：控件按钮随自动隐藏消失后焦点会丢，交回舞台
        LaunchedEffect(active, panel, tvPlayerHasFocus) {
            if (isTvPlayer && active && !feedMode &&
                panel.isEmpty() && !tvPlayerHasFocus
            ) {
                delay(600)
                runCatching { tvStageRequester.requestFocus() }
            }
        }
        LaunchedEffect(fullscreen, controls, panel) { if (fullscreen && controls && panel.isEmpty()) { delay(4000); controls = false } }
    }
    // 手指还在拖的时候继续放当前这一集，翻到新一集再由它接手，声音不中断
    LaunchedEffect(active, lifecycleResumed, prepare, pager.isScrollInProgress, panel, handingOff) {
        activeDecoder?.activate(activeNow && (feedMode || pager.settledPage == currentIndex || !lifecycleResumed) &&
            activeDecoder === decoders[currentIndex] && (!feedMode || panel.isEmpty()), normalSpeed)
        if (!activeNow) saveProgress()
    }
    LaunchedEffect(pager.settledPage, pager.isScrollInProgress, sourceIndex) {
        if (!feedMode && !pager.isScrollInProgress && pager.settledPage != currentIndex) {
            saveProgress()
            travelDirection = if (pager.settledPage > currentIndex) 1 else -1
            currentIndex = pager.settledPage
        }
    }
    val foregroundEvicted = prepareNow && !preloadOnly && activeDecoder?.released == true
    LaunchedEffect(detail, sourceIndex, currentIndex, refresh, prepareNow, preloadOnly, foregroundEvicted) {
        val requestGeneration = ++qualityGeneration
        val requestSource = sourceIndex
        val requestEpisode = currentIndex
        val requestFlag = detail.sources.getOrNull(requestSource)?.flag.orEmpty()
        fun stillCurrent() = requestGeneration == qualityGeneration && requestSource == sourceIndex &&
            requestEpisode == currentIndex && preparationIntent && speculativeIntent == preloadOnly
        if (!prepareNow) {
            activeDecoder?.activate(false)
            saveProgress()
            decoders.keys.toList().forEach(::releaseDecoder)
            handingOff = null
            activeDecoder = null
            loading = false
            return@LaunchedEffect
        }
        val episode = episodes.getOrNull(requestEpisode)
        if (episode == null) { loading = false; error = "暂无可播放的剧集"; return@LaunchedEffect }
        val old = activeDecoder
        try {
            decoders[requestEpisode]?.takeIf { it.released }?.let { resumePositions[requestEpisode] = it.position }
            val reusable = decoders[requestEpisode]?.takeUnless { it.released }
            if (reusable != null) {
                // 预热命中：上一集立刻让位，这一集直接接着放
                if (old !== reusable) old?.activate(false)
                stopHandoff()
            } else {
                // 还没预热好：上一集先继续放，等这一集出画再停
                old?.let { previous -> if (previous.wanted) handingOff = previous else previous.activate(false) }
            }
            loading = reusable == null
            error = null
            danmaku = emptyList()
            commentTotal = 0
            val play = reusable?.play ?: resolvePlay(sourceKey, requestFlag, episode.url)
            coroutineContext.ensureActive()
            if (!stillCurrent()) return@LaunchedEffect
            if (play.url.isBlank()) throw IllegalStateException("无法获取播放地址")
            val decoder = pool.acquire(DramaDecoderKey(owner, requestSource, requestEpisode), foreground = !preloadOnly) {
                DramaDecoder(context, play, feedMode, resumePositions[requestEpisode] ?: if (refresh == 0 && requestEpisode == initialEpisode && !feedMode)
                    ShortDramaRepository.progress(sourceKey, detail.item.id)?.takeIf { it.sourceIndex == requestSource && it.episodeIndex == requestEpisode }?.positionMs ?: 0 else 0,
                    resolutionId = episode.url, useSurfaceView = !feedMode)
            } ?: return@LaunchedEffect
            decoders[requestEpisode] = decoder
            activeDecoder = decoder
            decoder.onComplete = { latestComplete() }
            val previous = handingOff
            if (previous != null && previous !== decoder) {
                decoder.beginHandoff()
                scope.launch {
                    withTimeoutOrNull(1500) { snapshotFlow { decoder.frameShown || decoder.error != null }.first { it } }
                    if (handingOff === previous) {
                        previous.activate(false)
                        decoder.endHandoff()
                        handingOff = null
                    }
                }
            } else decoder.endHandoff()
            decoder.activate(activeNow && !pager.isScrollInProgress && (feedMode || pager.settledPage == requestEpisode || !lifecycleResumed) &&
                (!feedMode || panel.isEmpty()), normalSpeed)
            qualities = play.qualities
            qualityName = play.quality.ifBlank { play.qualities.firstOrNull()?.name.orEmpty() }
            loading = false
            // 预热命中时上面那集画面已经在画布上，这里直接接着放，不经过黑屏
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            stopHandoff()
            if (!stillCurrent()) return@LaunchedEffect
            loading = false
            error = failure.message ?: "播放失败"
        }
    }
    LaunchedEffect(activeDecoder) {
        danmaku = emptyList()
        if (feedMode) return@LaunchedEffect
        val decoder = activeDecoder ?: return@LaunchedEffect
        val episode = episodes.getOrNull(currentIndex)
        val source = decoder.play.danmaku.ifBlank {
            if (episode == null) "" else ShortDramaRepository.danmaku(sourceKey, listOf(detail.item.id, episode.url))
        }
        if (source.isBlank()) return@LaunchedEffect
        try { danmaku = ShortDramaDanmakuCache.load(source) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { danmaku = emptyList() }
    }
    LaunchedEffect(error, activeDecoder?.error, active) {
        if (activeDecoder?.error != null) episodes.getOrNull(currentIndex)?.let {
            ShortDramaRepository.invalidatePlay(sourceKey, detail.sources[sourceIndex].flag, activeDecoder?.resolutionId?.ifBlank { it.url } ?: it.url)
        }
        if (feedMode && active && (error != null || activeDecoder?.error != null)) latestError()
    }
    val readyForPreload = prepareNow && !preloadOnly && activeDecoder?.released == false &&
        activeDecoder?.renderReady == true && activeDecoder?.error == null && error == null
    LaunchedEffect(activeDecoder, readyForPreload, active) {
        if (active && readyForPreload) latestStarted()
    }
    DisposableEffect(readyForPreload) {
        latestReadiness(readyForPreload)
        onDispose { latestReadiness(false) }
    }
    val predictedIndex = when {
        pager.targetPage != currentIndex -> pager.targetPage
        pager.isScrollInProgress && pager.currentPageOffsetFraction < -.05f -> currentIndex - 1
        pager.isScrollInProgress && pager.currentPageOffsetFraction > .05f -> currentIndex + 1
        else -> currentIndex + travelDirection
    }.takeIf { it in episodes.indices && it != currentIndex }
    val latestPredictedIndex by rememberUpdatedState(predictedIndex)
    LaunchedEffect(currentIndex, sourceIndex, activeDecoder, activeDecoder?.renderReady, predictedIndex, activeNow, handingOff) {
        if (feedMode) return@LaunchedEffect
        if (!activeNow) {
            releaseSpeculative(currentIndex)
            return@LaunchedEffect
        }
        // 交接期间池子只有两个位置，先等上一集让出来
        if (handingOff != null) return@LaunchedEffect
        if (activeDecoder?.renderReady != true) return@LaunchedEffect
        val next = predictedIndex ?: return@LaunchedEffect
        val requestSource = sourceIndex
        val requestCurrent = currentIndex
        val requestDecoder = activeDecoder
        val requestFlag = detail.sources[requestSource].flag
        val episode = episodes.getOrNull(next) ?: return@LaunchedEffect
        releaseSpeculative(currentIndex, next)
        try {
            if (decoders[next]?.released == false) return@LaunchedEffect
            decoders[next]?.takeIf { it.released }?.let { resumePositions[next] = it.position }
            // 地址解析失败时再试一次，别让下一集一直没预热
            var play: DramaPlay? = null
            var attempt = 0
            while (play == null && attempt < 2) {
                play = try { resolvePlay(sourceKey, requestFlag, episode.url) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
                attempt++
                if (play == null && attempt < 2) delay(600)
            }
            val resolved = play ?: return@LaunchedEffect
            coroutineContext.ensureActive()
            if (!activeNow || !preparationIntent || requestSource != sourceIndex || requestCurrent != currentIndex ||
                requestDecoder !== activeDecoder || requestDecoder?.released != false || latestPredictedIndex != next) return@LaunchedEffect
            pool.acquire(DramaDecoderKey(owner, requestSource, next), foreground = false) {
                DramaDecoder(context, resolved, false, resumePositions[next] ?: 0, resolutionId = episode.url, useSurfaceView = true)
            }?.let { decoders[next] = it }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Current episode remains usable if its successor cannot preload. */ }
    }
    LaunchedEffect(currentIndex, sourceIndex, active) {
        if (!active || feedMode) return@LaunchedEffect
        delay(500)
        episodes.getOrNull(currentIndex)?.let { episode ->
            ShortDramaRepository.commentPreview(detail, episode)?.let {
                commentAvailable = true
                commentTotal = it.optInt("total")
            }
        }
        delay(1000)
        if (commentAvailable) episodes.getOrNull(currentIndex + 1)?.let { ShortDramaRepository.commentPreview(detail, it) }
    }
    // 盲盒奖励：短剧实际播放满 30 秒（短集满一半）算看过一个视频，
    // 每满 3 个奖励 1 次永久盲盒次数；同集同日只算一次。
    LaunchedEffect(detail, currentIndex, sourceIndex, activeNow, activeDecoder) {
        val decoder = activeDecoder?.takeUnless { it.released } ?: return@LaunchedEffect
        if (!activeNow) return@LaunchedEffect
        var watchedMs = 0L
        while (true) {
            delay(1000)
            if (decoder.released) break
            if (!decoder.playing) continue
            watchedMs += 1000L
            val threshold = if (decoder.duration > 0) {
                minOf(30_000L, decoder.duration / 2).coerceAtLeast(1_000L)
            } else 30_000L
            if (watchedMs >= threshold) {
                val key = "short|" + BlindBoxQuota.normalizeTitle(detail.item.name) +
                    "|ep" + (currentIndex + 1)
                if (BlindBoxQuota.recordWatchedVideo(context, key)) {
                    Toast.makeText(context, "看满3个视频，盲盒+1次（永久有效）", Toast.LENGTH_SHORT).show()
                }
                break
            }
        }
    }
    // 把后面两集的播放地址先要到，切集时只剩本机 prepare
    LaunchedEffect(currentIndex, sourceIndex, active) {
        if (!active || feedMode) return@LaunchedEffect
        val flag = detail.sources.getOrNull(sourceIndex)?.flag.orEmpty()
        val urls = (currentIndex + 1..currentIndex + 2).mapNotNull { episodes.getOrNull(it)?.url?.takeIf(String::isNotBlank) }
        if (urls.isNotEmpty()) ShortDramaRepository.prefetchPlay(sourceKey, flag, urls)
    }

    val decoder = activeDecoder?.takeUnless { it.released }
    val displayedError = error ?: decoder?.error
    val connecting = loading || decoder == null || !decoder.renderReady || decoder.state == VideoView.STATE_PREPARING || decoder.state == VideoView.STATE_BUFFERING
    val gestures = Modifier.pointerInput(feedMode, decoder, normalSpeed, longPressSpeed, locked) {
        detectTapGestures(
            onTap = { if (feedMode) decoder?.toggle() else controls = !controls },
            onDoubleTap = { if (locked) controls = !controls else if (feedMode) toggleFavorite() else decoder?.toggle() },
            onLongPress = {
                if (!locked) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    boost = true
                    decoder?.changeSpeed(longPressSpeed)
                }
            },
            onPress = {
                try { tryAwaitRelease() } finally { if (boost) { boost = false; decoder?.changeSpeed(normalSpeed) } }
            },
        )
    }
    fun selectQuality(quality: DramaQuality) {
        val decoder = activeDecoder?.takeUnless { it.released } ?: return
        val requestSource = sourceIndex
        val requestEpisode = currentIndex
        val seek = decoder.position
        val base = decoder.play
        panel = ""
        qualityGeneration++
        pool.release(decoder)
        // 画质档位本身就是播放地址，直接换地址重开；再回源请求等于把地址当成集 id 传过去，源只会回一串解析不了的东西
        val next = pool.acquire(DramaDecoderKey(owner, requestSource, requestEpisode), foreground = true) {
            DramaDecoder(
                context,
                base.copy(url = quality.url, headers = base.headers + quality.headers, quality = quality.name),
                false, seek, resolutionId = quality.url, useSurfaceView = true,
            )
        } ?: return
        decoders[requestEpisode] = next
        activeDecoder = next
        next.onComplete = { latestComplete() }
        next.activate(activeNow && !pager.isScrollInProgress && pager.settledPage == requestEpisode, normalSpeed)
        qualityName = quality.name
        error = null
    }
    fun retryPlayback() {
        releaseDecoder(currentIndex)
        activeDecoder = null
        episodes.getOrNull(currentIndex)?.let {
            ShortDramaRepository.invalidatePlay(sourceKey, detail.sources[sourceIndex].flag, it.url)
        }
        refresh++
    }
    fun cycleSpeed() {
        val speeds = listOf(1f, 1.25f, 1.5f, 2f, .75f)
        normalSpeed = speeds[(speeds.indexOf(normalSpeed) + 1).coerceAtLeast(0) % speeds.size]
        activeDecoder?.takeUnless { it.released }?.changeSpeed(normalSpeed)
    }
    fun nextEpisode() {
        if (currentIndex + 1 < episodes.size) {
            if (lifecycleResumed) scope.launch { pager.animateScrollToPage(currentIndex + 1) }
            else selectEpisode(currentIndex + 1)
        }
        else Toast.makeText(context, "已经是最后一集了", Toast.LENGTH_SHORT).show()
    }
    fun toggleDanmaku() {
        options = options.copy(enabled = !options.enabled)
        saveDramaDanmakuOptions(options)
    }
    // 短剧小窗/后台播放与主播放器共用开关：自动小窗走 PipController，后台播放走同一前台服务
    val pipDecoder by rememberUpdatedState(activeDecoder)
    val pipIndex by rememberUpdatedState(currentIndex)
    val pipEpisodes by rememberUpdatedState(episodes)
    val pipActive by rememberUpdatedState(active && prepare && !feedMode)
    val pipTarget = remember(detail, sourceIndex) {
        PipController.Target(
            aspect = {
                val d = pipDecoder?.takeUnless { it.released }
                if (d != null && d.videoWidth > 0 && d.videoHeight > 0)
                    d.videoWidth.toFloat() / d.videoHeight else 9f / 16f
            },
            playing = { pipActive && pipDecoder?.takeUnless { it.released }?.let { it.wanted && !it.pausedByUser } == true },
            hasPrev = { pipIndex > 0 },
            hasNext = { pipIndex + 1 < pipEpisodes.size },
            onToggle = { pipDecoder?.takeUnless { it.released }?.toggle(); PipController.refresh() },
            onPrev = { if (pipIndex > 0) selectEpisode(pipIndex - 1) },
            onNext = { if (pipIndex + 1 < pipEpisodes.size) selectEpisode(pipIndex + 1) },
            onSeekBack = { pipDecoder?.takeUnless { it.released }?.let { it.seek((it.position - 10_000L).coerceAtLeast(0L)) } },
            onSeekForward = {
                pipDecoder?.takeUnless { it.released }?.let { d ->
                    val target = d.position + 10_000L
                    d.seek(if (d.duration > 0) target.coerceAtMost(d.duration) else target)
                }
            },
            sourceView = { pipDecoder?.takeUnless { it.released }?.view },
        )
    }
    DisposableEffect(active, prepare, feedMode, pipTarget) {
        if (active && prepare && !feedMode) PipController.register(pipTarget)
        onDispose { PipController.unregister(pipTarget) }
    }
    LaunchedEffect(activeDecoder, currentIndex, decoder?.playing, decoder?.pausedByUser, active, PlaybackPrefs.autoPip) {
        if (!feedMode && active) PipController.refresh()
    }
    LaunchedEffect(active, prepare, feedMode, PlaybackPrefs.backgroundPlay, detail, sourceIndex) {
        if (active && prepare && !feedMode && PlaybackPrefs.backgroundPlay) {
            BackgroundPlaybackService.enable(
                context = context,
                owner = owner,
                title = { detail.item.name + " · 第" + (pipIndex + 1) + "集" },
                isPlaying = { pipDecoder?.takeUnless { it.released }?.let { it.wanted && !it.pausedByUser } == true },
                duration = { pipDecoder?.takeUnless { it.released }?.duration ?: 0L },
                position = { pipDecoder?.takeUnless { it.released }?.position ?: 0L },
                play = { pipDecoder?.takeUnless { it.released }?.let { if (it.pausedByUser) it.toggle() } },
                pause = { pipDecoder?.takeUnless { it.released }?.let { if (!it.pausedByUser) it.toggle() } },
                seekTo = { pipDecoder?.takeUnless { it.released }?.seek(it) },
                previous = { if (pipIndex > 0) selectEpisode(pipIndex - 1) },
                next = { if (pipIndex + 1 < pipEpisodes.size) selectEpisode(pipIndex + 1) },
            )
        } else {
            BackgroundPlaybackService.disable(context, owner)
        }
    }
    val inPip = PipController.inPip
    // An episode that turns out portrait leaves full screen once its size is known.
    LaunchedEffect(decoder?.videoWidth, decoder?.videoHeight) {
        if (fullscreen && decoder != null && decoder.videoWidth > 0 && !decoder.landscape) fullscreen = false
    }

    val video = DramaVideoPalette
    // Short connects stay quiet; the spinner only appears when the wait is noticeable.
    val waiting = connecting && displayedError == null
    var spinner by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) { spinner = false; if (waiting) { delay(350); spinner = true } }
    val remarks = stripDramaHtml(detail.item.remarks)
    val description = stripDramaHtml(detail.item.content)
    val progress = if ((decoder?.duration ?: 0) > 0) (decoder!!.position.toFloat() / decoder.duration).coerceIn(0f, 1f) else 0f
    // 横屏推荐流：左边是播放舞台（视频按原比例 fit，四周留黑），右边固定一块信息面板
    // （封面、标题、标签、简介、操作、看全集），文字不再压在画面和字幕上
    val feedPanel = feedMode && landscape
    if (feedPanel) {
        DramaFeedLandscape(
            detail = detail,
            decoder = decoder,
            episodes = episodes.size,
            remarks = remarks,
            description = description,
            favorite = favorite,
            progress = progress,
            bottomInset = bottomInset,
            showPlay = !connecting && decoder?.pausedByUser == true && displayedError == null,
            spinner = spinner,
            error = displayedError,
            gestures = gestures,
            onToggle = { decoder?.toggle() },
            onRetry = ::retryPlayback,
            onFavorite = ::toggleFavorite,
            onEpisodes = { panel = "episodes" },
            onOpenPlayer = { onOpenPlayer(detail, 0) },
            onPlayEpisode = { onOpenPlayer(detail, it) },
            onOpenLink = onOpenLink,
            tvPanelFocus = tvPanelFocus, tvStageFocus = tvStageFocus,
        )
    } else
    Box(Modifier.fillMaxSize().background(Color.Black)
        .then(if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) Modifier else Modifier
            .onFocusChanged { tvPlayerHasFocus = it.hasFocus }
            .onPreviewKeyEvent { event ->
            if (feedMode || locked || panel.isNotEmpty() || event.type != KeyEventType.KeyDown) {
                return@onPreviewKeyEvent false
            }
            when (event.key) {
                // 舞台聚焦时：上下切集（含全屏）、左右快退快进、确认暂停并亮控件；
                // 焦点在按钮上时方向键归按钮区移动，不抢。
                Key.DirectionDown -> {
                    if (!tvStageFocused) false else {
                        if (currentIndex + 1 < episodes.size) scope.launch { pager.animateScrollToPage(currentIndex + 1) }
                        true
                    }
                }
                Key.DirectionUp -> {
                    if (!tvStageFocused) false else {
                        if (currentIndex > 0) scope.launch { pager.animateScrollToPage(currentIndex - 1) }
                        true
                    }
                }
                Key.DirectionLeft -> {
                    if (!tvStageFocused) false else {
                        decoder?.let { it.seek((it.position - 10_000L).coerceAtLeast(0L)) }
                        controls = true
                        true
                    }
                }
                Key.DirectionRight -> {
                    if (!tvStageFocused) false else {
                        decoder?.let { d ->
                            val target = d.position + 10_000L
                            d.seek(if (d.duration > 0) target.coerceAtMost(d.duration) else target)
                        }
                        controls = true
                        true
                    }
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                    if (tvStageFocused) { decoder?.toggle(); controls = true; true } else false
                }
                else -> false
            }
        })
        .then(gestures)) {
        if (feedMode) DramaVideoSurface(detail.item.pic, decoder, Modifier.fillMaxSize())
        else if (episodes.isNotEmpty()) VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            // Swiping changes episodes in both orientations; only the screen lock stops it.
            userScrollEnabled = !locked,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                snapAnimationSpec = androidx.compose.animation.core.spring(dampingRatio = 1.03f, stiffness = 375f),
            ),
        ) { index ->
            DramaVideoSurface(detail.item.pic, decoders[index], Modifier.fillMaxSize())
        }
        if (!feedMode && decoder != null && !(inPip && PlaybackPrefs.pipHideDanmaku)) ShortDramaDanmaku(
            items = danmaku, options = options,
            position = { decoder.position }, playing = { decoder.playing && activeNow },
            speed = { decoder.playbackSpeed }, seekGeneration = { decoder.seekGeneration },
            // Keep the first lane below the title even while the controls are hidden.
            modifier = Modifier.fillMaxSize()
                .windowInsetsPadding(if (fullscreen) WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Top) else WindowInsets.statusBars)
                .padding(top = if (fullscreen) 66.dp else 60.dp)
                .clipToBounds(),
        )
        // Top and bottom scrims keep overlay copy readable on bright frames.
        if (!fullscreen) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.42f)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .62f)))))
        if (!feedMode && !fullscreen) AnimatedVisibility(controls && !inPip, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .55f), Color.Transparent))))
        }
        if (spinner) CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp), color = Color.White.copy(.7f),
            strokeWidth = 2.5.dp, trackColor = Color.White.copy(alpha = .12f))
        // 只有用户自己按了暂停才亮大播放键；切集、起播都不该闪出来
        if (decoder?.pausedByUser == true && displayedError == null && (controls || feedMode) && !locked && !inPip) {
            Box(Modifier.align(Alignment.Center).size(76.dp).clip(CircleShape).clickable { decoder.toggle() }, contentAlignment = Alignment.Center) {
                DramaShadowIcon(Icons.Rounded.PlayArrow, "播放", 68.dp, Color.White.copy(alpha = .78f))
            }
        }
        displayedError?.let { message ->
            Column(Modifier.align(Alignment.Center).padding(32.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .55f))
                .padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(36.dp), tint = Color.White.copy(.8f))
                Text(message, color = Color.White.copy(.85f), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 16.dp))
                DramaPillButton("重新加载", ::retryPlayback, icon = Icons.Rounded.Refresh)
            }
        }
        if (!feedMode && !fullscreen) AnimatedVisibility(controls && !inPip, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { DramaShadowIcon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", 20.dp, Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(detail.item.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = DramaVideoText)
                    Text("第${currentIndex + 1}集 / 共${episodes.size}集", color = Color.White.copy(.72f), fontSize = 11.5.sp, style = DramaVideoText)
                }
                Row(Modifier.height(30.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f)).clickable(onClick = ::cycleSpeed)
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Speed, null, Modifier.size(15.dp), tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    Text(if (normalSpeed == 1f) "倍速" else dramaSpeedLabel(normalSpeed), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
                if (PipController.isSupported(context)) {
                    IconButton(onClick = { PipController.enter(context) }) {
                        DramaShadowIcon(Icons.Rounded.PictureInPictureAlt, "小窗播放", 22.dp, Color.White)
                    }
                }
                IconButton(onClick = { panel = "settings" }) { DramaShadowIcon(Icons.Rounded.MoreHoriz, "播放设置", 24.dp, Color.White) }
            }
        }
        if (!fullscreen) AnimatedVisibility((controls || feedMode) && !inPip, Modifier.align(Alignment.BottomEnd)
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.End))
            .padding(end = 8.dp, bottom = when {
                landscape -> bottomInset + if (feedMode) 72.dp else 96.dp
                feedMode -> bottomInset + 112.dp
                else -> bottomInset + 176.dp
            }), enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.then(if (landscape) Modifier.statusBarsPadding().verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(if (landscape) 10.dp else 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (feedMode) DramaCoverAction(detail.item.pic, "详情") { onOpenPlayer(detail, 0) }
                DramaLikeSideAction(liked, likeBase) { toggleLike() }
                DramaSideAction(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favorite) "已收藏" else "收藏",
                    if (favorite) DramaFavorite else Color.White) { toggleFavorite() }
                if (!feedMode && commentAvailable) DramaSideAction(Icons.Rounded.Sms, if (commentTotal > 0) dramaPlayerCount(commentTotal) else "评论") { episodes.getOrNull(currentIndex)?.let { onComments(detail, it) } }
                if (!feedMode || episodes.size > 1) DramaSideAction(Icons.Rounded.VideoLibrary, "选集") { panel = "episodes" }
                if (!feedMode && detail.info != null && detail.info.length() > 0) DramaSideAction(Icons.Rounded.Info, "详情") { onDetails(detail) }
                if (!feedMode && qualities.size > 1) DramaSideAction(Icons.Rounded.HighQuality, qualityName.ifBlank { "画质" }) { panel = "quality" }
                if (!feedMode && detail.sources.size > 1) DramaSideAction(Icons.Rounded.Layers, detail.sources[sourceIndex].name.take(5)) { panel = "sources" }
            }
        }
        if (feedMode && !inPip) {
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 80.dp, bottom = bottomInset + 62.dp)) {
                Text(detail.item.name, color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = DramaVideoText, modifier = Modifier.clickable { onOpenPlayer(detail, 0) })
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (detail.item.yearTag.isNotEmpty()) { DramaHotTag(detail.item.yearTag); Spacer(Modifier.width(6.dp)) }
                    Text(listOf("第1集", "共${episodes.size}集", remarks.takeUnless { it.contains("集") }.orEmpty(), detail.item.numericYear)
                        .filter { it.isNotEmpty() }.joinToString(" · "),
                        color = Color.White.copy(.82f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
                }
                if (description.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(description, color = Color.White.copy(.72f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = DramaVideoText)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = bottomInset + 12.dp).height(40.dp)
                .clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = .14f)).clickable { onOpenPlayer(detail, 0) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VideoLibrary, null, Modifier.size(17.dp), tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("看全集", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(" · " + dramaEpisodeSummary(remarks, episodes.size), Modifier.weight(1f), color = Color.White.copy(.72f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = Color.White.copy(.72f))
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset).fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = .16f))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(alpha = .9f)))
            }
        } else if (fullscreen) {
            DramaFullscreenControls(
                visible = controls && !inPip, locked = locked, title = detail.item.name,
                episodeLabel = episodes.getOrNull(currentIndex)?.name.orEmpty().ifBlank { "第${currentIndex + 1}集" },
                decoder = decoder, progress = progress, favorite = favorite, danmakuOn = options.enabled,
                commentTotal = commentTotal.takeIf { commentAvailable }, speed = normalSpeed,
                qualityName = qualityName.ifBlank { dramaResolutionLabel(decoder?.videoWidth ?: 0, decoder?.videoHeight ?: 0) },
                hasNext = currentIndex + 1 < episodes.size,
                onBack = { fullscreen = false }, onLock = { locked = !locked; controls = true }, onNext = ::nextEpisode,
                onFavorite = ::toggleFavorite, onComments = { episodes.getOrNull(currentIndex)?.let { onComments(detail, it) } },
                onDanmaku = ::toggleDanmaku, onSpeed = { panel = "speed" }, onQuality = {
                    if (qualities.size > 1) panel = "quality"
                    else Toast.makeText(context, "该视频仅提供当前清晰度", Toast.LENGTH_SHORT).show()
                }, onEpisodes = { panel = "episodes" },
                onSettings = { panel = "settings" }, onExitFullscreen = { fullscreen = false },
            )
        } else {
            // Landscape episodes are letterboxed in portrait; the pill sits just under the picture.
            if (decoder?.landscape == true && displayedError == null) {
                // 画面按 fit 铺在屏幕里：竖屏受宽度限制，横屏受高度限制
                val config = LocalConfiguration.current
                val pictureHeight = minOf(config.screenWidthDp.dp * decoder.videoHeight / decoder.videoWidth, config.screenHeightDp.dp)
                Row(Modifier.align(Alignment.Center).offset(y = minOf(pictureHeight / 2 + 36.dp, config.screenHeightDp.dp / 2 - 120.dp)).height(36.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = .14f)).clickable { fullscreen = true; controls = true }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ScreenRotation, null, Modifier.size(16.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("全屏观看", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                }
            }
            AnimatedVisibility(controls && !inPip, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 60.dp + bottomInset)) {
                    Column(Modifier.padding(end = 64.dp)) {
                        Text(detail.item.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = DramaVideoText, modifier = Modifier.clickable { panel = "episodes" })
                        Spacer(Modifier.height(4.dp))
                        Text(episodes.getOrNull(currentIndex)?.name.orEmpty().ifBlank { "第${currentIndex + 1}集" } + " · 共${episodes.size}集",
                            color = Color.White.copy(.78f), fontSize = 13.sp, style = DramaVideoText)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dramaTime(decoder?.position ?: 0), color = Color.White.copy(.85f), fontSize = 11.sp, style = DramaVideoText)
                        DramaThinSlider(value = progress, onValueChange = { decoder?.seek((it * decoder.duration).toLong()) },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                        Text(dramaTime(decoder?.duration ?: 0), color = Color.White.copy(.85f), fontSize = 11.sp, style = DramaVideoText)
                    }
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp + bottomInset)
                .height(42.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(.12f)).clickable { panel = "episodes" }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VideoLibrary, null, Modifier.size(17.dp), tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("选集", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(" · " + dramaEpisodeSummary(remarks, episodes.size), Modifier.weight(1f), color = Color.White.copy(.72f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Color.White.copy(.72f), modifier = Modifier.size(20.dp))
            }
        }
        if (!feedMode) {
            val bottomProgress = remember { Hawk.get<Int>("mobile_btm_progress", 0) }
            if (showPlayerMiniProgress(bottomProgress, fullscreen,
                    controlsVisible = controls && !locked && !inPip, pip = inPip, duration = decoder?.duration ?: 0L)) {
                val inlinePadding = if (fullscreen) Modifier else {
                    Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .padding(bottom = bottomInset)
                }
                PlayerMiniProgress(
                    progress = progress,
                    fullscreen = fullscreen,
                    modifier = Modifier.align(Alignment.BottomCenter).then(inlinePadding),
                )
            }
        }
        // TV 舞台常驻焦点靶：控件隐藏后焦点落在这里。全屏不画整屏描边
        // （画面干净，靠控件出现提示）；非全屏聚焦才描边提示选中画面。
        if (isTvPlayer && !feedMode && panel.isEmpty()) {
            if (tvStageFocused && !fullscreen) Box(Modifier.fillMaxSize().border(3.dp, DramaRed, RoundedCornerShape(12.dp)))
            Box(
                Modifier.align(Alignment.Center).size(width = 180.dp, height = 100.dp)
                    .focusRequester(tvStageRequester)
                    .onFocusChanged { tvStageFocused = it.isFocused }
                    .focusable(),
            )
        }
        if (boost) Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (fullscreen) 24.dp else 64.dp).clip(CircleShape)
            .background(Color.Black.copy(.55f)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text("${dramaSpeedLabel(longPressSpeed)} 快进中", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
        }
    }
    // Panel body shared by the portrait bottom sheet and the full-screen side drawer.
    val panelContent: @Composable () -> Unit = {
        when (panel) {
            "episodes" -> Column(Modifier.fillMaxWidth().then(if (fullscreen || landscape) Modifier.fillMaxHeight().padding(top = 16.dp) else Modifier.height(screenHeight * if (feedMode) .58f else .62f))) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(42.dp).height(58.dp).clip(RoundedCornerShape(6.dp)).background(video.fill)) {
                        if (detail.item.pic.isNotBlank()) AsyncImage(model = rememberPicModel(detail.item.pic), contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(detail.item.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(dramaEpisodeSummary(remarks, episodes.size), color = video.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!feedMode) Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    listOf("选集", "简介").forEachIndexed { index, label ->
                        DramaTab(label, infoTab == index, video, onClick = { infoTab = index })
                    }
                }
                HorizontalDivider(color = video.divider, thickness = .5.dp)
                if (infoTab == 0 || feedMode) DramaEpisodeGrid(episodes, if (feedMode) -1 else currentIndex, ::selectEpisode)
                else Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(8.dp))
                    // 标签和正文共用完整样式，避免分别继承弹层样式与默认样式后首行视觉错位。
                    val infoTextStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp)
                    // 各字段都可能带 [a=cr:…] 超链接（演员、导演、简介都有），统一按链接渲染
                    listOf("状态" to remarks.takeUnless { it.contains("集") }.orEmpty(), "集数" to "共${episodes.size}集",
                        "年份" to detail.item.numericYear, "标签" to detail.item.yearTag, "演员" to detail.item.actor,
                        "导演" to detail.item.director, "简介" to description).filter { it.second.isNotBlank() }.forEach { (name, value) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
                            Text(name, color = video.tertiary, style = infoTextStyle,
                                modifier = Modifier.width(44.dp))
                            VodLinkText(value, modifier = Modifier.weight(1f), fontSize = 14.sp, lineHeight = 21.sp,
                                style = infoTextStyle,
                                color = Color.White.copy(.9f), linkColor = video.accent, onOpenLink = { link -> panel = ""; onOpenLink(link) })
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            "speed" -> DramaPanelList("播放倍速", DRAMA_SPEEDS.map { (if (it == 1f) "1.0x 正常" else dramaSpeedLabel(it)) to (it == normalSpeed) }) {
                panel = ""
                normalSpeed = DRAMA_SPEEDS[it]
                activeDecoder?.takeUnless { d -> d.released }?.changeSpeed(normalSpeed)
            }
            "sources" -> DramaPanelList("播放线路", detail.sources.mapIndexed { index, source -> source.name to (index == sourceIndex) }) { changeSource(it) }
            "quality" -> DramaPanelList("清晰度", qualities.map { it.name to (it.name == qualityName) }) { selectQuality(qualities[it]) }
            "settings" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Text("播放设置", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                DramaSettingTitle("长按倍速", "长按画面时临时使用")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1.5f, 2f, 2.5f, 3f, 4f, 5f).forEach { value ->
                        val selected = value == longPressSpeed
                        Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (selected) video.accentSoft else video.fill)
                            .border(1.dp, if (selected) video.accent else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { longPressSpeed = value; Hawk.put("short_drama_long_press_speed", value) }, contentAlignment = Alignment.Center) {
                            Text(dramaSpeedLabel(value), color = if (selected) video.accent else Color.White, fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("弹幕", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("仅在源提供弹幕时显示", color = video.tertiary, fontSize = 12.sp)
                    }
                    Switch(checked = options.enabled, onCheckedChange = { options = options.copy(enabled = it); saveDramaDanmakuOptions(options) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = video.accent, checkedBorderColor = Color.Transparent,
                            uncheckedThumbColor = Color.White.copy(.8f), uncheckedTrackColor = video.fill, uncheckedBorderColor = Color.Transparent))
                }
                if (options.enabled) Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(video.card).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    DramaSettingSlider("透明度", "${(options.opacity * 100).toInt()}%", options.opacity, .2f..1f) { options = options.copy(opacity = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("字号", String.format(Locale.ROOT, "%.1fx", options.fontScale), options.fontScale, .7f..1.6f) { options = options.copy(fontScale = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("滚动时长", String.format(Locale.ROOT, "%.1fs", options.durationSeconds), options.durationSeconds, 4f..14f) { options = options.copy(durationSeconds = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("显示区域", "${(options.area * 100).toInt()}%", options.area, .25f..1f) { options = options.copy(area = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("描边", String.format(Locale.ROOT, "%.1f", options.stroke), options.stroke, 0f..3f) { options = options.copy(stroke = it); saveDramaDanmakuOptions(options) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    if (panel.isNotEmpty()) {
        if (fullscreen || landscape) DramaSideDrawer(onDismiss = { panel = "" }) { panelContent() }
        else ModalBottomSheet(
            onDismissRequest = { panel = "" },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DramaVideoSheet,
            contentColor = Color.White,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            dragHandle = { DramaSheetHandle(Color.White.copy(alpha = .18f)) },
        ) { panelContent() }
    }
}

/**
 * Landscape full-screen layout, modelled on the reference player: title bar on top, lock on the
 * right edge, then a progress row and an action row at the bottom. When locked only the lock stays.
 */
@Composable
private fun BoxScope.DramaFullscreenControls(
    visible: Boolean, locked: Boolean, title: String, episodeLabel: String, decoder: DramaDecoder?, progress: Float,
    favorite: Boolean, danmakuOn: Boolean, commentTotal: Int?, speed: Float, qualityName: String, hasNext: Boolean,
    onBack: () -> Unit, onLock: () -> Unit, onNext: () -> Unit, onFavorite: () -> Unit, onComments: () -> Unit,
    onDanmaku: () -> Unit, onSpeed: () -> Unit, onQuality: () -> Unit, onEpisodes: () -> Unit, onSettings: () -> Unit,
    onExitFullscreen: () -> Unit,
) {
    val safe = Modifier.windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars))
    AnimatedVisibility(visible && !locked, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .6f), Color.Transparent)))
            .then(safe).padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { DramaShadowIcon(Icons.AutoMirrored.Rounded.ArrowBackIos, "退出全屏", 20.dp, Color.White) }
            Text("$title  $episodeLabel", Modifier.weight(1f), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
            IconButton(onClick = onSettings) { DramaShadowIcon(Icons.Rounded.MoreHoriz, "播放设置", 24.dp, Color.White) }
        }
    }
    AnimatedVisibility(visible, Modifier.align(Alignment.CenterEnd).then(safe).padding(end = 20.dp), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .32f)).clickable(onClick = onLock),
            contentAlignment = Alignment.Center) {
            Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (locked) "解锁屏幕" else "锁定屏幕", Modifier.size(22.dp), tint = Color.White)
        }
    }
    AnimatedVisibility(visible && !locked, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f))))
            .then(safe).padding(start = 16.dp, end = 16.dp, top = 36.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { decoder?.toggle() }, modifier = Modifier.size(40.dp)) {
                    DramaShadowIcon(if (decoder?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (decoder?.playing == true) "暂停" else "播放", 28.dp, Color.White)
                }
                if (hasNext) IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                    DramaShadowIcon(Icons.Rounded.SkipNext, "下一集", 28.dp, Color.White)
                }
                Spacer(Modifier.width(8.dp))
                Text(dramaTime(decoder?.position ?: 0), color = Color.White.copy(.9f), fontSize = 12.sp, style = DramaVideoText)
                DramaThinSlider(value = progress, onValueChange = { decoder?.seek((it * decoder.duration).toLong()) },
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                Text(dramaTime(decoder?.duration ?: 0), color = Color.White.copy(.9f), fontSize = 12.sp, style = DramaVideoText)
            }
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                DramaFullscreenAction(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favorite) "已收藏" else "收藏",
                    if (favorite) DramaFavorite else Color.White, onFavorite)
                if (commentTotal != null) DramaFullscreenAction(Icons.Rounded.Sms, if (commentTotal > 0) dramaPlayerCount(commentTotal) else "评论", Color.White, onComments)
                DramaFullscreenAction(if (danmakuOn) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff, if (danmakuOn) "弹幕开" else "弹幕关",
                    if (danmakuOn) Color.White else Color.White.copy(.6f), onDanmaku)
                Spacer(Modifier.weight(1f))
                DramaFullscreenText(if (speed == 1f) "倍速" else dramaSpeedLabel(speed), onSpeed)
                DramaFullscreenText(qualityName.ifBlank { "清晰度" }, onQuality)
                DramaFullscreenText("选集", onEpisodes)
                IconButton(onClick = onExitFullscreen) { DramaShadowIcon(Icons.Rounded.FullscreenExit, "退出全屏", 26.dp, Color.White) }
            }
        }
    }
}

@Composable
private fun DramaFullscreenAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        DramaShadowIcon(icon, label, 24.dp, tint)
        Spacer(Modifier.width(4.dp))
        Text(label, color = Color.White.copy(.92f), fontSize = 13.sp, maxLines = 1, style = DramaVideoText)
    }
}

@Composable
private fun DramaFullscreenText(text: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, style = DramaVideoText)
    }
}

/** Right-hand drawer used for panels in full screen, where a bottom sheet would cover the picture. */
@Composable
private fun DramaSideDrawer(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .3f))
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)) {
        AnimatedVisibility(state, Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(220)) { it }, exit = slideOutHorizontally(tween(180)) { it }) {
            Box(Modifier.width(minOf(380.dp, LocalConfiguration.current.screenWidthDp.dp * .6f)).fillMaxHeight().background(DramaVideoSheet.copy(alpha = .97f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
                .padding(top = 12.dp)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
            }
        }
    }
}

private val DRAMA_SPEEDS = listOf(.75f, 1f, 1.25f, 1.5f, 2f, 3f)

/** Fallback quality label from the decoded picture when the source names none, e.g. 1920x1080 → "1080P". */
private fun dramaResolutionLabel(width: Int, height: Int): String {
    val short = minOf(width, height)
    return when {
        short <= 0 -> ""
        short >= 2000 -> "4K"
        short >= 1400 -> "2K"
        short >= 1000 -> "1080P"
        short >= 700 -> "720P"
        short >= 520 -> "540P"
        short >= 440 -> "480P"
        else -> "${short}P"
    }
}

@Composable
private fun DramaVideoSurface(cover: String, decoder: DramaDecoder?, modifier: Modifier) {
    val prepared = decoder?.takeUnless { it.released }
    Box(modifier.background(Color.Black)) {
        if (prepared != null) key(prepared) {
            AndroidView(factory = { (prepared.view.parent as? ViewGroup)?.removeView(prepared.view); prepared.view }, modifier = Modifier.fillMaxSize())
        }
        // 这块画布还没出过画面时用封面垫着，避免切集瞬间黑一下
        if (prepared?.frameShown != true) AsyncImage(
            model = rememberPicModel(cover), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * 横屏推荐流（平板/折叠屏横放、手机横放）：
 * 左边播放舞台占满剩余宽度，视频按原比例 fit（竖版居中、横版铺开），背后垫同一张封面的模糊放大，
 * 黑边不再是死黑；右边 360dp 信息面板固定不动：封面 + 标题 + 标签行 + 简介 + 收藏/选集 + 看全集，
 * 面板底部是本集进度。上下滑动仍然切下一部（手势挂在舞台上，面板不吃滑动）。
 */
@Composable
private fun DramaFeedLandscape(
    detail: DramaDetail,
    decoder: DramaDecoder?,
    episodes: Int,
    remarks: String,
    description: String,
    favorite: Boolean,
    progress: Float,
    bottomInset: Dp,
    showPlay: Boolean,
    spinner: Boolean,
    error: String?,
    gestures: Modifier,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onFavorite: () -> Unit,
    onEpisodes: () -> Unit,
    onOpenPlayer: () -> Unit,
    onPlayEpisode: (Int) -> Unit,
    onOpenLink: (VodLinkSpan) -> Unit,
    tvPanelFocus: FocusRequester? = null,
    tvStageFocus: FocusRequester? = null,
) {
    val isTvPanel = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    var watchFocused by remember { mutableStateOf(false) }
    var allFocused by remember { mutableStateOf(false) }
    var coverFocused by remember { mutableStateOf(false) }
    var titleFocused by remember { mutableStateOf(false) }
    val railInset = com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset.current
    // 整块裁剪：推荐流是竖向翻页，相邻两部的内容不能画出自己的格子
    Row(Modifier.fillMaxSize().clipToBounds().background(Color.Black)) {
        // ---------- 舞台 ----------
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = railInset).clipToBounds().then(gestures)) {
            // 画面两侧的留白：Android 12+ 用封面模糊垫底，更低版本模糊无效，保持纯黑
            if (detail.item.pic.isNotBlank() && android.os.Build.VERSION.SDK_INT >= 31) {
                AsyncImage(
                    model = rememberPicModel(detail.item.pic), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(48.dp).graphicsLayer { alpha = .5f },
                )
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)))
            }
            DramaVideoSurface(detail.item.pic, decoder, Modifier.fillMaxSize())
            if (spinner) CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp), color = Color.White.copy(.7f),
                strokeWidth = 2.5.dp, trackColor = Color.White.copy(alpha = .12f))
            if (showPlay) Box(Modifier.align(Alignment.Center).size(76.dp).clip(CircleShape).clickable(onClick = onToggle), contentAlignment = Alignment.Center) {
                DramaShadowIcon(Icons.Rounded.PlayArrow, "播放", 68.dp, Color.White.copy(alpha = .78f))
            }
            error?.let { message ->
                Column(Modifier.align(Alignment.Center).padding(32.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .55f))
                    .padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(36.dp), tint = Color.White.copy(.8f))
                    Text(message, color = Color.White.copy(.85f), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 16.dp))
                    DramaPillButton("重新加载", onRetry, icon = Icons.Rounded.Refresh)
                }
            }
            // 本集进度：贴舞台底边
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = .14f))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(alpha = .9f)))
            }
        }
        // ---------- 信息面板 ----------
        Column(
            Modifier
                .width(380.dp)
                .fillMaxHeight()
                .background(Color(0xFF0E0F12))
                .then(if (tvStageFocus != null) Modifier.focusProperties { left = tvStageFocus } else Modifier)
                .dramaTouchBlocker()
                .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
                .statusBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 20.dp + bottomInset),
        ) {
            Column(Modifier.weight(1f).then(if (isTvPanel) Modifier else Modifier.verticalScroll(rememberScrollState()))) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.width(84.dp).aspectRatio(.72f)
                        .then(if (tvStageFocus != null) Modifier.focusProperties { left = tvStageFocus } else Modifier)
                        .onFocusChanged { coverFocused = it.isFocused }
                        .clip(RoundedCornerShape(10.dp)).background(Color.White.copy(.08f))
                        .border(4.dp, if (coverFocused) DramaRed else Color.Transparent, RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenPlayer)) {
                        if (detail.item.pic.isNotBlank()) AsyncImage(model = rememberPicModel(detail.item.pic), contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(detail.item.name, color = Color.White, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold,
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .then(if (tvStageFocus != null) Modifier.focusProperties { left = tvStageFocus } else Modifier)
                                .onFocusChanged { titleFocused = it.isFocused }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (titleFocused) DramaRed.copy(alpha = .25f) else Color.Transparent)
                                .border(3.5.dp, if (titleFocused) DramaRed else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenPlayer).padding(horizontal = 6.dp, vertical = 4.dp))
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (detail.item.yearTag.isNotEmpty()) { DramaHotTag(detail.item.yearTag); Spacer(Modifier.width(6.dp)) }
                            Text(listOf(dramaEpisodeSummary(remarks, episodes), detail.item.numericYear).filter { it.isNotEmpty() }.joinToString(" · "),
                                color = Color.White.copy(.6f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (description.isNotBlank()) {
                    Spacer(Modifier.height(18.dp))
                    VodLinkText(description, fontSize = 13.5.sp, lineHeight = 21.sp, color = Color.White.copy(.72f), maxLines = if (isTvPanel) 4 else 6,
                        overflow = TextOverflow.Ellipsis, linkColor = DramaRed, onOpenLink = onOpenLink)
                }
                val people = listOfNotNull(
                    detail.item.actor.takeIf { it.isNotBlank() }?.let { "主演  $it" },
                    detail.item.director.takeIf { it.isNotBlank() }?.let { "导演  $it" },
                )
                people.forEach {
                    Spacer(Modifier.height(8.dp))
                    VodLinkText(it, fontSize = 12.5.sp, lineHeight = 18.sp, color = Color.White.copy(.5f), maxLines = 2,
                        overflow = TextOverflow.Ellipsis, linkColor = DramaRed, onOpenLink = onOpenLink)
                }
                // 选集：前 18 集直接点进播放页，多了用「全部」打开选集面板
                val list = detail.sources.firstOrNull()?.episodes.orEmpty()
                if (list.size > 1) {
                    Spacer(Modifier.height(22.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("选集", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("全部 ${list.size} 集", color = if (allFocused) Color.White else Color.White.copy(.55f), fontSize = 12.5.sp,
                            modifier = Modifier
                                .then(if (tvStageFocus != null) Modifier.focusProperties { left = tvStageFocus } else Modifier)
                                .onFocusChanged { allFocused = it.isFocused }.clip(RoundedCornerShape(8.dp))
                                .background(if (allFocused) DramaRed.copy(alpha = .3f) else Color.Transparent)
                                .border(3.5.dp, if (allFocused) DramaRed else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable(onClick = onEpisodes).padding(horizontal = 6.dp, vertical = 4.dp))
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = Color.White.copy(.55f))
                    }
                    Spacer(Modifier.height(10.dp))
                    list.take(if (isTvPanel) 12 else 18).chunked(6).forEachIndexed { row, chunk ->
                        if (row > 0) Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chunk.forEachIndexed { col, _ ->
                                val index = row * 6 + col
                                DramaEpisodeChip(index, Modifier.weight(1f), if (col == 0) tvStageFocus else null) { onPlayEpisode(index) }
                            }
                            repeat(6 - chunk.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DramaPanelAction(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favorite) "已收藏" else "收藏",
                    if (favorite) DramaFavorite else Color.White, Modifier.weight(1f), tvStageFocus, onFavorite)
                if (episodes > 1) DramaPanelAction(Icons.Rounded.VideoLibrary, "选集", Color.White, Modifier.weight(1f), null, onEpisodes)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().height(48.dp)
                .then(if (tvPanelFocus != null) Modifier.focusRequester(tvPanelFocus) else Modifier)
                .then(if (tvStageFocus != null) Modifier
                    .focusProperties { left = tvStageFocus }
                    .onPreviewKeyEvent { event ->
                        if (watchFocused && event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                            runCatching { tvStageFocus.requestFocus() }; true
                        } else false
                    } else Modifier)
                .onFocusChanged { watchFocused = it.isFocused }
                .clip(RoundedCornerShape(12.dp)).background(Brush.horizontalGradient(DramaGradient))
                .border(4.dp, if (watchFocused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenPlayer).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("看全集", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(" · ${dramaEpisodeSummary(remarks, episodes)}", color = Color.White.copy(.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DramaEpisodeChip(index: Int, modifier: Modifier, tvStageFocus: FocusRequester? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(modifier.height(38.dp)
        .then(if (tvStageFocus != null) Modifier.focusProperties { left = tvStageFocus } else Modifier)
        .onFocusChanged { focused = it.isFocused }
        .clip(RoundedCornerShape(9.dp)).background(if (focused) DramaRed.copy(alpha = .35f) else Color.White.copy(.08f))
        .border(3.5.dp, if (focused) DramaRed else Color.Transparent, RoundedCornerShape(9.dp))
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text("${index + 1}", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DramaPanelAction(icon: ImageVector, label: String, tint: Color, modifier: Modifier, tvStageFocus: FocusRequester? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.height(44.dp)
        .then(if (tvStageFocus != null) Modifier.focusProperties { left = tvStageFocus } else Modifier)
        .onFocusChanged { focused = it.isFocused }
        .clip(RoundedCornerShape(12.dp)).background(if (focused) DramaRed.copy(alpha = .3f) else Color.White.copy(.08f))
        .border(3.5.dp, if (focused) DramaRed else Color.White.copy(.1f), RoundedCornerShape(12.dp))
        .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(19.dp), tint = tint)
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Episode grid with range shortcuts for long series; the current episode shows a playing badge. */
@Composable
private fun DramaEpisodeGrid(episodes: List<DramaEpisode>, current: Int, onSelect: (Int) -> Unit) {
    val video = DramaVideoPalette
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val rangeSize = 30
    val ranges = (episodes.size + rangeSize - 1) / rangeSize
    LaunchedEffect(Unit) { if (current > 0) grid.scrollToItem(current) }
    val visibleRange by remember { derivedStateOf { grid.firstVisibleItemIndex / rangeSize } }
    Column {
        if (ranges > 1) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ranges) { range ->
                val selected = range == visibleRange
                val label = "${range * rangeSize + 1}-${minOf((range + 1) * rangeSize, episodes.size)}"
                Text(label, Modifier.clip(CircleShape).background(if (selected) Color.White.copy(.16f) else Color.Transparent)
                    .clickable { scope.launch { grid.animateScrollToItem(range * rangeSize) } }.padding(horizontal = 12.dp, vertical = 5.dp),
                    color = if (selected) Color.White else video.secondary, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        LazyVerticalGrid(state = grid, columns = GridCells.Adaptive(52.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (ranges > 1) 2.dp else 14.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(episodes, key = { index, _ -> index }) { index, episode ->
                val selected = index == current
                var chipFocused by remember(index) { mutableStateOf(false) }
                Box(Modifier.aspectRatio(1f).onFocusChanged { chipFocused = it.isFocused }
                    .clip(RoundedCornerShape(10.dp)).background(if (chipFocused) video.accentSoft else if (selected) video.accentSoft else video.fill)
                    .border(2.5.dp, if (chipFocused) video.accent else if (selected) video.accent else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { onSelect(index) }, contentAlignment = Alignment.Center) {
                    Text("${index + 1}", color = if (selected) video.accent else Color.White, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp)
                    if (selected) Icon(Icons.Rounded.GraphicEq, episode.name, Modifier.align(Alignment.BottomEnd).padding(4.dp).size(11.dp), tint = video.accent)
                }
            }
        }
    }
}

@Composable
private fun DramaPanelList(title: String, rows: List<Pair<String, Boolean>>, onSelect: (Int) -> Unit) {
    val video = DramaVideoPalette
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        rows.forEachIndexed { index, (name, selected) ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) video.accentSoft else video.card)
                .clickable { onSelect(index) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), color = if (selected) video.accent else Color.White, fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected) Icon(Icons.Rounded.Check, "当前", Modifier.size(18.dp), tint = video.accent)
            }
        }
    }
}


/** 播放页右侧点赞：空心爱心点按变红色实心带弹跳，下方显示点赞数量。 */
@Composable
private fun DramaLikeSideAction(liked: Boolean, baseCount: Long, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (liked) 1.2f else 1f, spring(dampingRatio = .45f, stiffness = 420f), label = "dramaLikeScale")
    val label = if (baseCount > 0) dramaPlayerCount((baseCount + if (liked) 1 else 0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) else "点赞"
    Column(Modifier.widthIn(min = 48.dp, max = 64.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            DramaShadowIcon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "点赞", 31.dp,
                if (liked) Color(0xFFFF2E4D) else Color.White)
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = if (liked) Color(0xFFFF5C73) else Color.White.copy(.92f), fontSize = 11.5.sp, lineHeight = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
    }
}

/** 点赞基数：优先 vod_detail.stats 的原始 count，其次解析备注里的 ❤️241.8万。 */
private fun dramaLikeBase(detail: DramaDetail): Long {
    val stats = detail.info?.optJSONArray("stats")
    if (stats != null) {
        for (i in 0 until stats.length()) {
            val stat = stats.optJSONObject(i) ?: continue
            if (stat.optString("label") == "点赞") {
                val count = stat.optLong("count", 0L)
                if (count > 0) return count
            }
        }
    }
    val match = Regex("❤\\uFE0F?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(亿|万)?").find(detail.item.remarks) ?: return 0L
    val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
    val factor = when (match.groupValues[2]) { "亿" -> 100_000_000.0; "万" -> 10_000.0; else -> 1.0 }
    return (value * factor).toLong()
}

@Composable
private fun DramaSideAction(icon: ImageVector, label: String, color: Color = Color.White, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 48.dp, max = 64.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        DramaShadowIcon(icon, label, 31.dp, color)
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White.copy(.92f), fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
    }
}

@Composable
private fun DramaCoverAction(cover: String, label: String, onClick: () -> Unit) {
    Column(Modifier.width(56.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(40.dp).height(54.dp).clip(RoundedCornerShape(7.dp)).border(1.5.dp, Color.White.copy(.9f), RoundedCornerShape(7.dp))
            .background(Color.White.copy(.1f))) {
            if (cover.isNotBlank()) AsyncImage(model = rememberPicModel(cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White.copy(.92f), fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, style = DramaVideoText)
    }
}

@Composable
private fun DramaSettingTitle(title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(subtitle, color = DramaVideoPalette.tertiary, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun DramaSettingSlider(title: String, display: String, value: Float, range: ClosedFloatingPointRange<Float>, changed: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White.copy(.82f), fontSize = 13.5.sp, modifier = Modifier.width(68.dp))
        DramaThinSlider(value = value.coerceIn(range), onValueChange = changed, valueRange = range, modifier = Modifier.weight(1f))
        Text(display, color = DramaVideoPalette.secondary, fontSize = 12.5.sp, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
    }
}

/** "全80集" / "更新至20集 · 共20集" style summary built from the source remark. */
private fun dramaEpisodeSummary(remarks: String, count: Int): String = when {
    remarks.isBlank() -> "全${count}集"
    remarks.contains("集") -> remarks
    else -> "$remarks · 全${count}集"
}

private fun loadDramaDanmakuOptions() = DramaDanmakuOptions(
    enabled = Hawk.get("shortDramaDanmakuEnabled", true),
    opacity = Hawk.get<Number>("shortDramaDanmakuOpacity", 1f).toFloat(),
    fontScale = Hawk.get<Number>("shortDramaDanmakuFontScale", 1f).toFloat(),
    durationSeconds = Hawk.get<Number>("shortDramaDanmakuDuration", 8f).toFloat(),
    area = Hawk.get<Number>("shortDramaDanmakuArea", .5f).toFloat(),
    stroke = Hawk.get<Number>("shortDramaDanmakuStroke", 1.5f).toFloat(),
)

private fun saveDramaDanmakuOptions(options: DramaDanmakuOptions) {
    Hawk.put("shortDramaDanmakuEnabled", options.enabled)
    Hawk.put("shortDramaDanmakuOpacity", options.opacity)
    Hawk.put("shortDramaDanmakuFontScale", options.fontScale)
    Hawk.put("shortDramaDanmakuDuration", options.durationSeconds)
    Hawk.put("shortDramaDanmakuArea", options.area)
    Hawk.put("shortDramaDanmakuStroke", options.stroke)
}

private fun dramaTime(ms: Long) = String.format(Locale.ROOT, "%02d:%02d", ms / 60000, ms / 1000 % 60)
private fun dramaPlayerCount(value: Int): String = when {
    value >= 100000000 -> String.format(Locale.ROOT, "%.1f亿", value / 100000000f).replace(".0亿", "亿")
    value >= 10000 -> String.format(Locale.ROOT, "%.1f万", value / 10000f).replace(".0万", "万")
    else -> value.toString()
}
private tailrec fun Context.findDramaActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.findDramaActivity(); else -> null }
