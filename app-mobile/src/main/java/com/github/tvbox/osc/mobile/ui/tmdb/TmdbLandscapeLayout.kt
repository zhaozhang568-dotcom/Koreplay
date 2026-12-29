package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import com.github.tvbox.osc.mobile.tmdb.DoubanTmdbBridge
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.trailer.ImdbTrailerPreview
import com.github.tvbox.osc.mobile.ui.trailer.rememberPreviewTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode
import kotlinx.coroutines.delay

/*
 * TMDB 详情页横屏版式（平板横放、折叠屏展开、手机横放），流媒体客户端影片页的做法：
 *
 * - 沉浸：进页面隐藏状态栏/导航栏（边缘滑动临时呼出），首屏只有画面和信息，分区下滑才出现。
 * - 背景：评分最高的无字剧照（iso_639_1 为空，不带片名字样）原图铺满并固定，不随内容滚走；
 *   只在左下角做一团径向暗角托住文字，画面其余部分保持原亮度。往下滚时清晰层渐隐、柔化层渐显并压暗。
 * - 首屏：左下一列信息（字标/片名 → 类型标签·评分·年份·类型·时长 → 两行简介 → 操作），约占屏宽 38%。
 * - 操作：白色主按钮与磨砂玻璃胶囊等高一行排开，按下有缩放回弹。
 * - 分区：分集（季切换胶囊 + 16:9 剧照卡）、演员、全部季、剧照、相似推荐、关于（简介全文 + 资料表）。
 * 竖屏仍走原来的两套样式，不受影响。
 */

private val Gutter = 56.dp

/** Android 12 起 RenderEffect 模糊可用；更低版本柔化层用低分辨率剧照，再多压暗一些盖住放大后的块感 */
private val BlurSupported = android.os.Build.VERSION.SDK_INT >= 31
private val Canvas = Color(0xFF07080A)

@Composable
internal fun TmdbLandscapeLayout(
    state: TmdbDetailUiState,
    vm: TmdbDetailViewModel,
    isMovie: Boolean,
    hasVod: Boolean,
    canShowEpisodes: Boolean,
    previewPlayback: TmdbPreviewPlayback?,
    trailers: List<ImdbTrailer>,
    onTrailer: (ImdbTrailer) -> Unit,
    previewEnabled: Boolean,
    screenHeight: Dp,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onSearchSource: () -> Unit = {},
    onEditMatch: () -> Unit,
    onEpisodes: () -> Unit,
    actions: List<com.github.tvbox.osc.mobile.extension.TmdbAction>,
    onAction: (com.github.tvbox.osc.mobile.extension.TmdbAction) -> Unit,
    onRefreshArtwork: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
) {

    // 英雄图优先用无字剧照：图里自带片名的海报和我们的字标会撞在一起
    val path = state.landscapeBackdropPath ?: state.backdropPath ?: state.posterPath
    val sharp = TmdbApi.getImageUrl(path, "original")
    val soft = TmdbApi.getImageUrl(path, "w300")
    val isTv = LocalTvMode.current
    val playFocusRequester = remember { FocusRequester() }
    val bodyFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTv) { if (isTv) { delay(120); runCatching { playFocusRequester.requestFocus() } } }
    var tvPageHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(isTv, tvPageHasFocus) {
        if (isTv && !tvPageHasFocus) {
            delay(700)
            runCatching { playFocusRequester.requestFocus() }
        }
    }
    val scroll = rememberScrollState()
    // 首屏就是整屏：只有画面和信息，下滑才出现分区；TV 缩小英雄区露出下方选集。
    val heroHeight = if (isTv) (screenHeight * .82f).coerceAtLeast(280.dp) else screenHeight.coerceAtLeast(300.dp)
    val heroPx = with(LocalDensity.current) { heroHeight.toPx() }
    val progress = (scroll.value / (heroPx * 0.75f)).coerceIn(0f, 1f)
    val cutout = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)

    var previewMuted by remember { mutableStateOf(true) }
    var previewHasFrame by remember(sharp) { mutableStateOf(false) }
    val previewActive = previewEnabled && scroll.value <= heroPx / 4 && !scroll.isScrollInProgress
    val previewTrailer = rememberPreviewTrailer(trailers, previewEnabled)
    Box(Modifier.fillMaxSize().background(Canvas)
        .then(if (isTv) Modifier.onFocusChanged { tvPageHasFocus = it.hasFocus } else Modifier)) {
        // ---------- 固定背景 ----------
        Crossfade(sharp, animationSpec = tween(500), label = "tmdbBackdrop") { url ->
            Box(Modifier.fillMaxSize()) {
                if (url.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(if (BlurSupported) url else soft),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { scaleX = 1.08f; scaleY = 1.08f }
                            .then(if (BlurSupported) Modifier.blur(36.dp) else Modifier),
                    )
                    AsyncImage(
                        model = rememberPicModel(url),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progress },
                    )
                }
            }
        }
        key(sharp) {
            ImdbTrailerPreview(previewTrailer, previewEnabled, paused = !previewActive,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = 1f - progress },
                muted = previewMuted, onFrameVisible = { previewHasFrame = it })
        }
        BackdropScrims(progress)

        // ---------- 滚动内容 ----------
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(heroHeight)) {
                HeroInfo(
                    state = state,
                    isMovie = isMovie,
                    hasVod = hasVod,
                    canShowEpisodes = canShowEpisodes,
                    onPlay = onPlay,
                    onEpisodes = onEpisodes,
                    actions = actions,
                    onAction = onAction,
                    playFocusRequester = if (isTv) playFocusRequester else null,
                    downFocusRequester = if (isTv) bodyFocusRequester else null,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .windowInsetsPadding(cutout)
                        .padding(start = if (isTv) 36.dp else Gutter, bottom = if (isTv) 24.dp else 40.dp)
                        .graphicsLayer { alpha = (1f - progress * 1.4f).coerceIn(0f, 1f) },
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(cutout)
                    .padding(bottom = 56.dp),
            ) {
                if (!isMovie) EpisodesShelf(state, vm, previewPlayback, if (isTv) playFocusRequester else null, if (isTv) bodyFocusRequester else null)
                CastShelf(state, onOpenPerson, if (isTv) playFocusRequester else null, if (isTv && isMovie) bodyFocusRequester else null)
                if (!isMovie && !hasVod) SeasonsShelf(state, onOpenSeason)
                if (trailers.isNotEmpty()) TrailersShelf(trailers, onTrailer)
                StillsShelf(state)
                RecsShelf(state, isMovie, onOpenItem)
                AboutSection(state, isMovie)
            }
        }

        if (previewHasFrame && previewActive) {
            Box(Modifier.align(Alignment.CenterEnd).windowInsetsPadding(cutout).padding(end = 32.dp)) {
                RoundIcon(if (previewMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    if (previewMuted) "开启预告声音" else "静音预告", { previewMuted = !previewMuted })
            }
        }

        // ---------- 浮动顶栏 ----------
        TopControls(
            progress = progress,
            title = state.title,
            hasVod = hasVod,
            hasRefreshable = vm.hasRefreshableArtwork,
            onOpenTrailer = trailers.firstOrNull()?.let { first -> { onTrailer(first) } },
            onBack = onBack,
            onSearchSource = onSearchSource,
            onEditMatch = onEditMatch,
            onRefresh = onRefreshArtwork,
            modifier = Modifier.windowInsetsPadding(cutout),
        )
    }
}

/**
 * 背景压暗只做两件事：左下角一团柔和暗角托住文字（径向，不是整条竖带），
 * 顶部一条很浅的渐变托住返回键；画面其余部分保持原图亮度。滚动越深整体越暗。
 */
@Composable
private fun BoxScope.BackdropScrims(progress: Float) {
    Box(
        Modifier.matchParentSize().drawWithContent {
            drawContent()
            drawRect(
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Canvas.copy(alpha = 0.86f),
                        0.45f to Canvas.copy(alpha = 0.55f),
                        1f to Color.Transparent,
                    ),
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.12f, size.height * 0.92f),
                    radius = size.width * 0.62f,
                ),
            )
            drawRect(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Black.copy(alpha = 0.32f),
                        0.14f to Color.Transparent,
                        0.78f to Color.Transparent,
                        1f to Canvas.copy(alpha = 0.55f),
                    ),
                ),
            )
        },
    )
    Box(Modifier.matchParentSize().background(Canvas.copy(alpha = (if (BlurSupported) 0.62f else 0.82f) * progress)))
}

// ---------------------------------------------------------------- 首屏信息

@Composable
private fun HeroInfo(
    state: TmdbDetailUiState,
    isMovie: Boolean,
    hasVod: Boolean,
    canShowEpisodes: Boolean,
    onPlay: () -> Unit,
    onEpisodes: () -> Unit,
    actions: List<com.github.tvbox.osc.mobile.extension.TmdbAction>,
    onAction: (com.github.tvbox.osc.mobile.extension.TmdbAction) -> Unit,
    modifier: Modifier,
    playFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
) {
    val isTv = LocalTvMode.current
    val tmdbId = if (isMovie) state.movie?.id else state.tv?.id
    val apiKey = if (TmdbStore.style2Enabled) TmdbStore.mdbListKey else ""
    val ratings = remember(tmdbId, isMovie, apiKey) { mutableStateOf(JSONArray()) }
    LaunchedEffect(tmdbId, isMovie, apiKey) {
        val id = tmdbId ?: return@LaunchedEffect
        coroutineScope {
            val mdbJob = async { if (id > 0 && apiKey.isNotBlank()) MdbListRatings.load(id, isMovie, apiKey) else JSONArray() }
            val dbJob = async { DoubanTmdbBridge.ratingItem(id, isMovie) }
            ratings.value = DoubanTmdbBridge.mergeWithDouban(mdbJob.await(), dbJob.await(), state.vote.takeIf { id > 0 })
        }
    }
    val hasRatings = ratings.value.length() > 0
    BoxWithConstraints(modifier) {
        // 字标和简介按屏宽 38% 排版，右侧留给画面；操作行不吃这个宽度，按钮多了往右铺
        val textWidth = (if (isTv) (maxWidth * 0.34f).coerceIn(300.dp, 430.dp) else (maxWidth * 0.38f).coerceIn(340.dp, 520.dp)).coerceAtMost(maxWidth)
        Column {
            val logo = TmdbApi.getImageUrl(state.displayLogoPath, "w500")
            if (logo.isNotEmpty()) {
                AsyncImage(
                    model = rememberPicModel(logo),
                    contentDescription = state.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    // 字标横向铺开、高度受限：竖排书法字标也不会一柱擎天
                    modifier = Modifier.width(textWidth * 0.78f).height(if (isTv) 60.dp else 88.dp),
                )
            } else {
                Text(
                    state.title,
                    color = Color.White,
                    fontSize = if (isTv) 28.sp else 34.sp,
                    lineHeight = if (isTv) 32.sp else 38.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.6).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(textWidth),
                )
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.width(textWidth)) { MetaLine(state, isMovie, showTmdbScore = !hasRatings) }
            state.overview?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    it,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(textWidth),
                )
            }
            if (hasRatings) MdbRatingsRow(ratings.value, Color.White, Modifier.width(textWidth), Alignment.CenterStart, showVotes = true)
            Spacer(Modifier.height(20.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlayButton(title = if (hasVod) "播放" else "搜索播放", subtitle = playSubtitle(state, isMovie), onClick = onPlay, focusRequester = playFocusRequester, downFocusRequester = downFocusRequester)
                if (canShowEpisodes) GlassAction(Icons.Rounded.ViewList, "选集", onEpisodes, downFocusRequester)
                actions.forEach { action -> GlassAction(action.icon, action.label, { onAction(action) }, downFocusRequester) }
            }
        }
    }
}

private fun eyebrow(state: TmdbDetailUiState, isMovie: Boolean): String {
    if (isMovie) return "电影"
    val seasons = state.tv?.seasons?.count { it.seasonNumber > 0 } ?: 0
    return if (seasons > 1) "剧集 · 共 $seasons 季" else "剧集"
}

private fun minutesText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}分钟"
        m == 0 -> "${h}小时"
        else -> "${h}小时${m}分"
    }
}

private fun playSubtitle(state: TmdbDetailUiState, isMovie: Boolean): String? = if (isMovie) {
    state.movie?.runtime?.takeIf { it > 0 }?.let(::minutesText)
} else {
    state.featuredSeason?.takeIf { it.episodes.isNotEmpty() }?.let { "第 ${it.seasonNumber} 季 · ${it.episodes.size} 集" }
}

@Composable
private fun MetaLine(state: TmdbDetailUiState, isMovie: Boolean, showTmdbScore: Boolean) {
    val genres = (state.movie?.genres ?: state.tv?.genres).orEmpty().take(3).joinToString(" · ") { it.name }
    val length = if (isMovie) {
        state.movie?.runtime?.takeIf { it > 0 }?.let(::minutesText)
    } else {
        state.tv?.episodeRunTime?.firstOrNull()?.takeIf { it > 0 }?.let { "每集${minutesText(it)}" }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            eyebrow(state, isMovie),
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .border(0.75.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
        Spacer(Modifier.width(12.dp))
        state.vote?.takeIf { showTmdbScore && it > 0 }?.let { vote ->
            Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC94D), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("%.1f".format(vote), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(4.dp))
            Text("TMDB", color = Color.White.copy(alpha = 0.45f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            MetaDot()
        }
        val parts = listOfNotNull(state.date?.take(4)?.takeIf { it.isNotBlank() }, genres.takeIf { it.isNotEmpty() }, length)
        parts.forEachIndexed { index, part ->
            if (index > 0) MetaDot()
            Text(part, color = Color.White.copy(alpha = 0.78f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun MetaDot() {
    Box(Modifier.padding(horizontal = 10.dp).size(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.4f)))
}

/** 按下缩放回弹 */
private fun Modifier.pressable(shape: Shape, onClick: () -> Unit): Modifier = composed {
    val isTv = LocalTvMode.current
    val indication = LocalIndication.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.55f, stiffness = 520f), label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(shape)
        .clickable(interactionSource = source, indication = if (isTv) indication else null, onClick = onClick)
}

private val ActionHeight = 46.dp

@Composable
private fun PlayButton(title: String, subtitle: String?, onClick: () -> Unit, focusRequester: FocusRequester? = null, downFocusRequester: FocusRequester? = null) {
    val isTv = LocalTvMode.current
    val height = if (isTv) 40.dp else ActionHeight
    val shape = RoundedCornerShape(height / 2)
    Row(
        Modifier
            .height(height)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .tvDownFocus(downFocusRequester).pressable(shape, onClick)
            .background(Color.White)
            .padding(start = 16.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.PlayArrow, null, tint = Canvas, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, color = Canvas, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        subtitle?.let {
            Spacer(Modifier.width(8.dp))
            Text(it, color = Canvas.copy(alpha = 0.5f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** 次级操作：磨砂玻璃胶囊（图标 + 文字横排），和主按钮等高，一行排开 */
@Composable
private fun GlassAction(icon: ImageVector, label: String, onClick: () -> Unit, downFocusRequester: FocusRequester? = null) {
    val height = if (LocalTvMode.current) 40.dp else ActionHeight
    val shape = RoundedCornerShape(height / 2)
    Row(
        Modifier
            .height(height)
            .tvDownFocus(downFocusRequester).pressable(shape, onClick)
            .background(Color.White.copy(alpha = 0.16f))
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 0.6f to Color.Transparent))
            }
            .border(0.75.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.06f))), shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------------------------------------------------------------- 顶栏

@Composable
private fun TopControls(
    progress: Float,
    title: String,
    hasVod: Boolean,
    hasRefreshable: Boolean,
    onOpenTrailer: (() -> Unit)?,
    onBack: () -> Unit,
    onSearchSource: () -> Unit = {},
    onEditMatch: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier,
) {
    // 内容滚到顶栏下面时顶栏变成实底（带一道发丝线），标题淡入；首屏时完全透明只留图标
    val solid = ((progress - 0.25f) / 0.35f).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .background(Canvas.copy(alpha = 0.94f * solid))
            .drawWithContent {
                drawContent()
                if (solid > 0f) drawRect(Color.White.copy(alpha = 0.08f * solid), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1f))
            }
            .then(modifier)
            .padding(start = Gutter - 12.dp, end = 32.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", onBack, iconOffset = 3.dp)
            Text(
                title,
                color = Color.White.copy(alpha = solid),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 14.dp),
            )
            if (onOpenTrailer != null) {
                RoundIcon(Icons.Rounded.Slideshow, "播放预告片", onOpenTrailer)
                if (hasVod) Spacer(Modifier.width(10.dp))
            }
            RoundIcon(Icons.Rounded.Search, "搜索站源", onSearchSource)
            if (hasVod) RoundIcon(Icons.Rounded.Edit, "编辑匹配", onEditMatch)
            if (hasRefreshable) {
                Spacer(Modifier.width(10.dp))
                RoundIcon(Icons.Rounded.Refresh, "切换剧照", onRefresh)
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit, iconOffset: Dp = 0.dp) {
    Box(
        Modifier
            .size(38.dp)
            .pressable(CircleShape, onClick)
            .background(Color.Black.copy(alpha = 0.22f))
            .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.padding(start = iconOffset).size(17.dp))
    }
}

// ---------------------------------------------------------------- 分区

@Composable
private fun ShelfTitle(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = Gutter, end = 32.dp, top = 30.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

private val ShelfPadding = PaddingValues(start = Gutter, end = 32.dp)

/** 分集：多季时标题下一排季胶囊，点选直接切换；卡片是 16:9 剧照 + 集序角标 + 标题 + 两行简介 */
// TV：选集区上键直达播放键。页面下滑后播放键滚出可视区，默认二维焦点搜索找不到它，上键会失灵。
private fun Modifier.tvUpFocus(requester: FocusRequester?): Modifier =
    if (requester != null) focusProperties { up = requester } else this

// TV：播放键/次级操作下键直达下方内容首个焦点。回顶后下方内容在可视区外，默认搜索找不到，下键会失灵。
private fun Modifier.tvDownFocus(requester: FocusRequester?): Modifier =
    if (requester != null) focusProperties { down = requester } else this

@Composable
private fun EpisodesShelf(state: TmdbDetailUiState, vm: TmdbDetailViewModel, playback: TmdbPreviewPlayback?, upFocusRequester: FocusRequester? = null, downFocusRequester: FocusRequester? = null) {
    val season = state.featuredSeason
    if (season == null && state.featuredSeasonNumber == null && !state.featuredSeasonLoading) return
    val seasons = state.tv?.seasons.orEmpty().filter { it.seasonNumber > 0 }
    val selectedSeason = state.featuredSeasonNumber ?: season?.seasonNumber
    if (playback != null && selectedSeason != null) {
        EpisodePreviewHeader(seasons, selectedSeason, season?.name, playback, vm::selectSeason,
            Modifier.fillMaxWidth().padding(start = Gutter, end = 32.dp, top = 30.dp, bottom = 14.dp))
    } else ShelfTitle("分集")
    if (playback == null && seasons.size > 1) {
        LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
            itemsIndexed(seasons, key = { _, s -> s.seasonNumber }) { index, s ->
                val selected = s.seasonNumber == selectedSeason
                Text(
                    s.name?.takeIf { it.isNotBlank() } ?: "第 ${s.seasonNumber} 季",
                    color = if (selected) Canvas else Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .then(if (index == 0 && downFocusRequester != null) Modifier.focusRequester(downFocusRequester) else Modifier)
                        .tvUpFocus(upFocusRequester).pressable(RoundedCornerShape(18.dp)) { if (!selected) vm.selectSeason(s.seasonNumber) }
                        .background(if (selected) Color.White else Color.White.copy(alpha = 0.1f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
    val width = 288.dp
    if (season == null || season.episodes.isEmpty()) {
        if (!state.featuredSeasonLoading) {
            Text("暂无分集资料", Modifier.padding(start = Gutter), color = Color.White.copy(alpha = .65f), fontSize = 13.sp)
            return
        }
        LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(4) { Box(Modifier.width(width).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f))) }
        }
        return
    }
    LazyRow(Modifier.testTag("tmdbPreviewEpisodes"), state = rememberPreviewRowState(season, playback), contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(season.episodes, key = { _, ep -> ep.id }) { index, ep ->
            EpisodeCard(ep, width, playback, upFocusRequester, if (index == 0 && (playback != null || seasons.size <= 1)) downFocusRequester else null)
        }
    }
}

@Composable
private fun EpisodeCard(ep: TmdbEpisodeDetail, width: Dp, playback: TmdbPreviewPlayback?, upFocusRequester: FocusRequester? = null, focusRequester: FocusRequester? = null) {
    Column(Modifier.width(width).then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier).tvUpFocus(upFocusRequester).previewPlayAction(playback, ep)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f))) {
            val still = TmdbApi.getImageUrl(ep.stillPath, "w500")
            if (still.isNotEmpty()) {
                AsyncImage(model = rememberPicModel(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
            ep.episodeNumber?.let {
                Text(
                    "第 $it 集",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            ep.runtime?.takeIf { it > 0 }?.let {
                Text(minutesText(it), color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp))
            }
            PreviewPlayBadge(playback, ep)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            ep.name?.takeIf { it.isNotBlank() } ?: "第 ${ep.episodeNumber ?: "-"} 集",
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ep.overview?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CastShelf(state: TmdbDetailUiState, onOpenPerson: (Int) -> Unit, upFocusRequester: FocusRequester? = null, downFocusRequester: FocusRequester? = null) {
    val cast = state.credits?.cast.orEmpty()
    if (cast.isEmpty()) return
    ShelfTitle("演员")
    LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        // Fallback credits have no person ID; repeated IDs must still identify separate cards.
        itemsIndexed(cast, key = { index, actor -> "cast_${actor.id}_$index" }) { index, actor ->
            Column(
                Modifier.width(92.dp).then(if (index == 0 && downFocusRequester != null) Modifier.focusRequester(downFocusRequester) else Modifier)
                    .tvUpFocus(upFocusRequester).pressable(RoundedCornerShape(12.dp)) { if (actor.id > 0) onOpenPerson(actor.id) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AvatarImage(url = TmdbApi.getImageUrl(actor.profilePath, "w185"), size = 84, name = actor.name)
                Spacer(Modifier.height(9.dp))
                Text(actor.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(actor.character.orEmpty(), color = Color.White.copy(alpha = 0.5f), fontSize = 11.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SeasonsShelf(state: TmdbDetailUiState, onOpenSeason: (Int, Int) -> Unit) {
    val tv = state.tv ?: return
    val seasons = tv.seasons.filter { it.seasonNumber > 0 }
    if (seasons.isEmpty()) return
    ShelfTitle("全部季")
    LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(seasons, key = { it.seasonNumber }) { s ->
            Column(Modifier.width(128.dp).pressable(RoundedCornerShape(10.dp)) { onOpenSeason(tv.id, s.seasonNumber) }) {
                PosterImage(url = TmdbApi.getImageUrl(s.posterPath, "w342"), width = 128, height = 192)
                Spacer(Modifier.height(8.dp))
                Text(s.name?.takeIf { it.isNotBlank() } ?: "第 ${s.seasonNumber} 季", color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                s.episodeCount?.let { Text("$it 集", color = Color.White.copy(alpha = 0.5f), fontSize = 11.5.sp) }
            }
        }
    }
}

@Composable
private fun TrailersShelf(trailers: List<ImdbTrailer>, onTrailer: (ImdbTrailer) -> Unit) {
    ShelfTitle("预告片")
    LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(trailers, key = { it.videoId }) { trailer ->
            val title = trailer.title.ifBlank { "IMDb 预告片" }
            Column(Modifier.width(240.dp).pressable(RoundedCornerShape(12.dp)) { onTrailer(trailer) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = .08f))) {
                    // IMDb artwork paths contain literal '@' characters. Pass the URL intact to Coil.
                    AsyncImage(model = remember(trailer.thumbnailUrl) { imdbThumbnailUrl(trailer.thumbnailUrl) },
                        contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center)
                        .size(42.dp).background(Color.Black.copy(alpha = .48f), CircleShape).padding(8.dp))
                    trailer.durationSeconds?.takeIf { it > 0 }?.let { seconds ->
                        Text("%d:%02d".format(seconds / 60, seconds % 60), color = Color.White, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                .background(Color.Black.copy(alpha = .65f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun StillsShelf(state: TmdbDetailUiState) {
    val hero = state.landscapeBackdropPath ?: state.backdropPath
    val stills = state.images?.backdrops.orEmpty().mapNotNull { it.filePath }.distinct().filter { it != hero }.take(16)
    if (stills.isEmpty()) return
    ShelfTitle("剧照")
    LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(stills, key = { it }) { path ->
            AsyncImage(
                model = rememberPicModel(TmdbApi.getImageUrl(path, "w780")),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(320.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)),
            )
        }
    }
}

@Composable
private fun RecsShelf(state: TmdbDetailUiState, isMovie: Boolean, onOpenItem: (Int, Boolean) -> Unit) {
    val recs = state.recommendations?.results.orEmpty()
    if (recs.isEmpty()) return
    ShelfTitle("相似推荐")
    LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(recs, key = { it.id }) { item ->
            val itemIsMovie = item.mediaType?.let { it == "movie" } ?: isMovie
            Column(Modifier.width(136.dp).pressable(RoundedCornerShape(10.dp)) { onOpenItem(item.id, itemIsMovie) }) {
                PosterImage(url = TmdbApi.getImageUrl(item.posterPath, "w342"), width = 136, height = 204)
                Spacer(Modifier.height(8.dp))
                Text(item.displayTitle, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.date?.take(4)?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = 0.5f), fontSize = 11.5.sp) }
            }
        }
    }
}

/** 关于：左边简介全文，右边资料表（导演、编剧、类型、首播/上映、季集、出品） */
@Composable
private fun AboutSection(state: TmdbDetailUiState, isMovie: Boolean) {
    val crew = state.credits?.crew.orEmpty()
    val facts = listOfNotNull(
        crew.filter { it.job == "Director" }.take(3).joinToString(" / ") { it.name }.takeIf { it.isNotEmpty() }?.let { "导演" to it },
        crew.filter { it.department == "Writing" }.distinctBy { it.id }.take(3).joinToString(" / ") { it.name }.takeIf { it.isNotEmpty() }?.let { "编剧" to it },
        (state.movie?.genres ?: state.tv?.genres).orEmpty().joinToString(" / ") { it.name }.takeIf { it.isNotEmpty() }?.let { "类型" to it },
        state.date?.takeIf { it.isNotBlank() }?.let { (if (isMovie) "上映" else "首播") to it },
        state.tv?.let { tv ->
            listOfNotNull(tv.numberOfSeasons?.let { "$it 季" }, tv.numberOfEpisodes?.let { "$it 集" }).joinToString(" · ").takeIf { it.isNotEmpty() }
        }?.let { "规模" to it },
        (state.movie?.productionCompanies ?: state.tv?.productionCompanies).orEmpty().take(3).joinToString(" / ") { it.name }
            .takeIf { it.isNotEmpty() }?.let { "出品" to it },
    )
    val overview = state.overview?.trim().orEmpty()
    if (facts.isEmpty() && overview.isEmpty()) return
    ShelfTitle("关于")
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(Modifier.weight(1f)) {
            state.tagline?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
            }
            if (overview.isNotEmpty()) Text(overview, color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp, lineHeight = 23.sp)
        }
        if (facts.isNotEmpty()) {
            Column(Modifier.weight(0.8f)) {
                facts.forEach { (key, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        Text(key, color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp, modifier = Modifier.width(56.dp))
                        Text(value, color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
