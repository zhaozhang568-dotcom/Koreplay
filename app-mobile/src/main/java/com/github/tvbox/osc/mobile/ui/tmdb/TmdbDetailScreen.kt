package com.github.tvbox.osc.mobile.ui.tmdb

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailers
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbCastMember
import com.github.tvbox.osc.mobile.tmdb.TmdbCrewMember
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonSummary
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.trailer.ImdbTrailerPlayer

/**
 * TMDB 详情页（手机布局）：样式一（沉浸海报）/ 样式二（居中沉浸）。
 * 状态栏白字，背景为海报底色接缝 + 压暗渐变。
 */
@Composable
internal fun TmdbDetailScreen(
    tmdbId: Int,
    isMovie: Boolean,
    vodRef: TmdbVodRef?,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onOpenEditMatch: () -> Unit,
    onSkipTmdb: (() -> Unit)? = null,
    portraitArtwork: MutableState<PortraitSheetArtwork>,
    inlineCanShowEpisodes: Boolean = false,
    onInlineEpisodeClick: () -> Unit = {},
    hazeState: dev.chrisbanes.haze.HazeState? = null,
    previewPlayback: TmdbPreviewPlayback? = null,
    onSourcePicked: (SourceSearchItem) -> Unit = {},
) {
    val binding = TmdbPlaybackBinding.from(tmdbId, isMovie, vodRef)
    val vm: TmdbDetailViewModel = viewModel(key = binding.viewModelKey)
    // 沉浸海报整页深色底（样式一/二同语言），系统栏图标固定浅色
    SystemBarIconClaim(lightIcons = true)
    LaunchedEffect(vm, binding, vodRef) { vm.start(tmdbId, isMovie, vodRef) }

    val state by vm.state.collectAsStateWithLifecycle()
    var searching by remember(binding) { mutableStateOf(false) }
    val searchSources: () -> Unit = { searching = true }
    if (searching) {
        TmdbSourceSearchSheet(state.title.ifBlank { vodRef?.vodName.orEmpty() }, { searching = false }) {
            searching = false
            onSourcePicked(it)
        }
    }
    val context = LocalContext.current
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val style2 = TmdbStore.style2Enabled
    val style2Landscape = screenW > screenH

    // 扩展插件的玻璃面板，例如追更/剧评
    val tmdbActions = remember { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.tmdbActions }
    var openAction by remember(binding) { mutableStateOf<com.github.tvbox.osc.mobile.extension.TmdbAction?>(null) }
    var panelOverlay by remember(binding) { mutableStateOf<(@Composable (() -> Unit) -> Unit)?>(null) }

    @Composable
    fun DetailPanels() {
        val portraitSheet = style2 && !style2Landscape && vodRef != null && TmdbStore.inlinePlaybackActive && openAction?.supportsSheetHeader == true
        val landscapeSheet = style2 && style2Landscape && openAction?.supportsSheetHeader == true
        val sharedSheet = portraitSheet || landscapeSheet
        openAction?.let { action ->
            val ctx = com.github.tvbox.osc.mobile.extension.TmdbPanelContext(
                title = state.title, vodId = vodRef?.vodId, sourceKey = vodRef?.sourceKey,
                tmdbId = tmdbId.coerceAtLeast(0), year = state.date?.take(4).orEmpty(), isMovie = isMovie,
                dismiss = { openAction = null }, showOverlay = { content -> panelOverlay = content },
            ).apply { hasSheetHeader = sharedSheet }
            if (portraitSheet) {
                PortraitTmdbSheet(action.label, portraitArtwork.value, ctx.dismiss) { action.panel(ctx) }
            } else if (landscapeSheet) {
                TmdbStyle2Sheet(action.label, portraitArtwork.value, ctx.dismiss) { action.panel(ctx) }
            } else {
                TmdbGlassPanelSheet(onDismiss = ctx.dismiss) { action.panel(ctx) }
            }
        }
        panelOverlay?.let { overlay ->
            val close = { panelOverlay = null }
            if (sharedSheet) {
                Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    Box(Modifier.fillMaxSize()) { overlay(close) }
                }
            } else {
                androidx.activity.compose.BackHandler(onBack = close)
                Box(Modifier.fillMaxSize().zIndex(3f)) { overlay(close) }
            }
        }
    }

    var trailers by remember(tmdbId, isMovie, style2) { mutableStateOf(emptyList<ImdbTrailer>()) }
    var selectedTrailer by remember(tmdbId, isMovie, style2) { mutableStateOf<ImdbTrailer?>(null) }
    LaunchedEffect(tmdbId, isMovie, style2) {
        if (style2 && tmdbId != 0) ImdbTrailers.list(tmdbId, isMovie).collect { trailers = it }
    }
    val tints by vm.tints.collectAsStateWithLifecycle()
    selectedTrailer?.let { trailer ->
        val backdrop = TmdbApi.getImageUrl(state.backdropPath, "w1280").ifEmpty { TmdbApi.getImageUrl(state.posterPath, "w780") }
        val portrait = portraitArtwork.value
        val art = if (screenH >= screenW && portrait.url.isNotBlank()) portrait
            else PortraitSheetArtwork(backdrop, tints[backdrop]?.firstOrNull() ?: PortraitSheetArtwork().tint)
        ImdbTrailerPlayer(
            trailers, trailer, state.title, art,
            onSelect = { selectedTrailer = it }, onDismiss = { selectedTrailer = null },
        )
    }
    val previewEnabled = style2 && TmdbStore.trailerAutoplayEnabled && selectedTrailer == null && openAction == null && panelOverlay == null &&
        LocalWindowInfo.current.isWindowFocused
    if (style2) {
        Style2Typography {
            Box(Modifier.fillMaxSize()) {
                androidx.compose.runtime.key(binding.viewModelKey, style2Landscape) {
                    TmdbStyle2Page(
                        tmdbId, isMovie, vm, vodRef, inlineCanShowEpisodes, previewPlayback,
                        tmdbActions, onPlay, onBack, onOpenItem, onOpenEditMatch, onInlineEpisodeClick,
                        onSearchSource = searchSources,
                        trailers = trailers, onTrailer = { selectedTrailer = it }, previewEnabled = previewEnabled,
                        onOpenPerson = onOpenPerson,
                        onSkip = onSkipTmdb?.takeIf { vodRef != null }, onAction = { openAction = it }, onArtwork = { portraitArtwork.value = it },
                        landscape = style2Landscape,
                    )
                }
                DetailPanels()
            }
        }
        return
    }

    val bottomColors by vm.bottomColors.collectAsStateWithLifecycle()
    val posterUrl = TmdbApi.getImageUrl(state.posterPath, "w780")
    val bgUrl = TmdbApi.getImageUrl(state.backdropPath ?: state.posterPath, "w1280")
    // 接缝色：海报底部取色，未就绪时用色板兜底
    val isPortraitScreen = screenH >= screenW
    // 横屏（平板/折叠屏横放、手机横放）英雄图换横版剧照，竖版海报横着铺会只剩一截脸
    val heroUrl = if (isPortraitScreen) posterUrl.ifEmpty { bgUrl } else bgUrl.ifEmpty { posterUrl }
    val heroAspect = if (isPortraitScreen || bgUrl.isEmpty()) 1.5f else 9f / 16f
    val backgroundImage = heroUrl.ifEmpty { bgUrl }
    val expandedHeight = when {
        // 横屏：英雄图占屏高的 78%，标题和播放按钮在首屏内
        !isPortraitScreen -> screenH * 0.78f
        else -> minOf(maxOf(screenH * 0.72f, screenW / (2f / 3f)), screenH * 0.88f)
    }
    LaunchedEffect(backgroundImage, expandedHeight) {
        if (backgroundImage.isNotEmpty()) {
            vm.artworkTint(backgroundImage, context)
            vm.artworkBottomColor(
                backgroundImage,
                heroVisibleFraction(screenW, expandedHeight, heroAspect),
                context,
            )
        }
    }
    val fallback = tints[backgroundImage]?.firstOrNull()
    val seamColor = bottomColors["$backgroundImage|${seamBucket(screenW, expandedHeight, heroAspect)}"]
        ?: fallbackSeam(fallback)

    if (state.loading) {
        TmdbDetailSkeleton(style2 = style2, screenWidth = screenW, screenHeight = screenH)
        return
    }
    if (state.error.isNotEmpty()) {
        TmdbErrorView(
            error = state.error,
            onRetry = vm::load,
            onBack = onBack,
            onSkip = onSkipTmdb.takeIf { vodRef != null },
        )
        return
    }

    val scroll = rememberScrollState()
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) {
        (expandedHeight - 56.dp - 0.dp).toPx()
    }
    val isPinned = scroll.value >= threshold

    Box(Modifier.fillMaxSize().background(seamColor)) {
        // 横屏：横版剧照铺满的影片页（TmdbLandscapeLayout），竖屏保持样式一/二原样
        if (!isPortraitScreen) {
            TmdbLandscapeLayout(
                state = state,
                vm = vm,
                isMovie = isMovie,
                hasVod = vodRef != null,
                canShowEpisodes = inlineCanShowEpisodes,
                previewPlayback = previewPlayback,
                trailers = trailers, onTrailer = { selectedTrailer = it }, previewEnabled = previewEnabled,
                screenHeight = screenH,
                onBack = onBack,
                onPlay = onPlay,
                onSearchSource = searchSources,
                onEditMatch = onOpenEditMatch,
                onEpisodes = onInlineEpisodeClick,
                actions = tmdbActions,
                onAction = { openAction = it },
                onRefreshArtwork = {
                    val msg = vm.refreshArtwork(false, false)
                    Toast.makeText(context, msg ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
                },
                onOpenPerson = onOpenPerson,
                onOpenSeason = onOpenSeason,
                onOpenItem = onOpenItem,
            )
        } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            // ---------- 英雄图 ----------
            Box(Modifier.fillMaxWidth().height(expandedHeight)) {
                if (heroUrl.isNotEmpty()) {
                    Crossfade(targetState = heroUrl, animationSpec = tween(420), label = "hero") { url ->
                        AsyncImage(
                            model = rememberPicModel(url),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                // 渐隐蒙版：末端就是页面底色
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.15f),
                                0.5f to seamColor.copy(alpha = 0f),
                                0.68f to seamColor.copy(alpha = 0.25f),
                                0.85f to seamColor.copy(alpha = 0.7f),
                                0.94f to seamColor.copy(alpha = 0.95f),
                                1.0f to seamColor,
                            ),
                        ),
                    ),
                )
                // 底部标题区
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .graphicsLayer { alpha = if (isPinned) 0f else 1f },
                    horizontalAlignment = Alignment.Start,
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Box(Modifier.weight(1f)) {
                            TitleVisual(
                                title = state.title,
                                logoUrl = TmdbApi.getImageUrl(state.displayLogoPath, "original"),
                                fontSize = 28,
                                logoHeight = 64,
                                center = false,
                            )
                        }
                        state.vote?.takeIf { it > 0 }?.let {
                            Spacer(Modifier.width(12.dp))
                            InlineRating(it)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    MetaRow(state = state, center = false)
                }
            }

            // ---------- 内容 ----------
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(16.dp))
                // 播放按钮行：内联模式右侧带「选集」和扩展插件的玻璃按钮
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        FrostedPlayButton(
                            text = "播放",
                            onClick = onPlay,
                        )
                    }
                    if (inlineCanShowEpisodes) {
                        Spacer(Modifier.width(8.dp))
                        // 放不下时整组等比缩小，不溢出不挤播放键
                        BoxWithConstraints {
                            var fitScale by androidx.compose.runtime.mutableFloatStateOf(1f)
                            Row(
                                Modifier.graphicsLayer {
                                    scaleX = fitScale
                                    scaleY = fitScale
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                                }.onSizeChanged { fitScale = minOf(1f, constraints.maxWidth.toFloat() / it.width.coerceAtLeast(1)) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                InlineEpisodeButton(onClick = onInlineEpisodeClick)
                                tmdbActions.forEach { action ->
                                    Spacer(Modifier.width(8.dp))
                                    InlineGlassButton(action.icon, action.label) { openAction = action }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                state.tagline?.takeIf { it.isNotEmpty() }?.let {
                    Text(
                        it,
                        fontSize = 15.sp,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        fontWeight = FontWeight.Light,
                        lineHeight = 22.sp,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(16.dp))
                }
                state.overview?.takeIf { it.isNotEmpty() }?.let {
                    Text(
                        it,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(24.dp))
                if (!isMovie && previewPlayback != null) {
                    EpisodePreviewSection(state, vm, previewPlayback)
                    Spacer(Modifier.height(24.dp))
                }
                ContentSections(
                    state = state,
                    vm = vm,
                    isMovie = isMovie,
                    hasVod = vodRef != null,
                    onOpenPerson = onOpenPerson,
                    onOpenSeason = onOpenSeason,
                    onOpenItem = onOpenItem,
                )
                Spacer(Modifier.height(40.dp))
            }
        }

        // 页面压暗（只压下段）
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.85f to Color.Transparent,
                        0.94f to Color.Black.copy(alpha = 0.3f),
                        1f to Color.Black.copy(alpha = 0.55f),
                    ),
                ),
            ),
        )

        TopBar(
            isPinned = isPinned,
            hasVod = vodRef != null,
            hasRefreshable = vm.hasRefreshableArtwork,
            onBack = onBack,
            onSearchSource = searchSources,
            onEditMatch = onOpenEditMatch,
            onRefresh = {
                val msg = vm.refreshArtwork(isPortraitScreen, isPortraitScreen)
                Toast.makeText(context, msg ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
            },
        )
        } // 竖屏版式

        DetailPanels()
    }
}

private fun seamBucket(screenW: androidx.compose.ui.unit.Dp, expandedHeight: androidx.compose.ui.unit.Dp, aspect: Float): Float =
    heroVisibleFraction(screenW, expandedHeight, aspect).let { (it.coerceIn(0.15f, 1f) * 20).toInt() / 20f }

/** cover 裁切后，主图底部落在海报的哪一行 */
private fun heroVisibleFraction(
    heroWidth: androidx.compose.ui.unit.Dp,
    heroHeight: androidx.compose.ui.unit.Dp,
    /** 图片高宽比：竖版海报 1.5，横版剧照 9/16 */
    posterAspect: Float = 1.5f,
): Float {
    val displayHeight = heroWidth * posterAspect
    if (displayHeight <= heroHeight) return 0.98f
    return (heroHeight / displayHeight).coerceIn(0.15f, 0.98f)
}

internal fun fallbackSeam(tint: Color?): Color {
    val base = tint ?: Color(0xFF6E2A22)
    return toneArtworkColor(base, 0.22f)
}

/** 按 HSL 把颜色压到目标明度、饱和度至少 0.45 */
private fun toneArtworkColor(color: Color, lightness: Float): Color {
    val hsl = rgbToHsl(color.red, color.green, color.blue)
    val saturation = if (hsl[1] < 0.45f) 0.45f else hsl[1]
    return hslToRgb(hsl[0], saturation.coerceIn(0f, 0.9f), lightness)
}

private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val max = maxOf(r, g, b); val min = minOf(r, g, b)
    val hsl = FloatArray(3)
    hsl[2] = (max + min) / 2
    if (max == min) {
        hsl[0] = 0f; hsl[1] = 0f
    } else {
        val d = max - min
        hsl[1] = if (hsl[2] > 0.5f) d / (2f - max - min) else d / (max + min)
        hsl[0] = when (max) {
            r -> (g - b) / d + (if (g < b) 6f else 0f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        hsl[0] /= 6f
    }
    return hsl
}

private fun hslToRgb(h: Float, s: Float, l: Float): Color {
    fun hue2rgb(p: Float, q: Float, t: Float): Float {
        var t2 = t
        if (t2 < 0f) t2 += 1f
        if (t2 > 1f) t2 -= 1f
        return when {
            t2 < 1f / 6f -> p + (q - p) * 6f * t2
            t2 < 1f / 2f -> q
            t2 < 2f / 3f -> p + (q - p) * (2f / 3f - t2) * 6f
            else -> p
        }
    }
    return if (s == 0f) Color(l, l, l)
    else {
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        Color(hue2rgb(p, q, h + 1f / 3f), hue2rgb(p, q, h), hue2rgb(p, q, h - 1f / 3f))
    }
}

// ---------- 顶栏 ----------

@Composable
private fun TopBar(
    isPinned: Boolean,
    hasVod: Boolean,
    hasRefreshable: Boolean,
    onBack: () -> Unit,
    onSearchSource: () -> Unit,
    onEditMatch: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().horizontalSafePadding()) {
        // 收起后的模糊标题栏
        AnimatedVisibility(visible = isPinned, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .blur(18.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.24f),
                            0.68f to Color.Black.copy(alpha = 0.12f),
                            1f to Color.Transparent,
                        ),
                    ),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(icon = Icons.AutoMirrored.Rounded.ArrowBackIos, contentDescription = "返回", onClick = onBack)
            Spacer(Modifier.weight(1f))
            GlassIconButton(icon = Icons.Rounded.Search, contentDescription = "搜索站源", onClick = onSearchSource)
            if (hasVod) {
                GlassIconButton(icon = Icons.Rounded.Edit, contentDescription = "编辑匹配", onClick = onEditMatch)
            }
            if (hasRefreshable) {
                GlassIconButton(icon = Icons.Rounded.Refresh, contentDescription = "切换海报", onClick = onRefresh)
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

@Composable
fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .padding(4.dp)
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.32f))
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

// ---------- 标题（文字或 TMDB logo 图） ----------

@Composable
private fun TitleVisual(
    title: String,
    logoUrl: String,
    fontSize: Int,
    logoHeight: Int,
    center: Boolean,
) {
    if (logoUrl.isNotEmpty()) {
        AsyncImage(
            model = rememberPicModel(logoUrl),
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = if (center) Alignment.Center else Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(logoHeight.dp)
                .padding(vertical = 4.dp),
        )
    } else {
        Text(
            text = title,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = (fontSize * 1.15f).sp,
            letterSpacing = (-0.5).sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 标题旁的毛玻璃评分胶囊 */
@Composable
private fun InlineRating(score: Double) {
    Surface(
        color = Color.White.copy(alpha = 0.18f),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                "%.1f".format(score),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

// ---------- 元数据行 + 评分徽标 ----------

@Composable
private fun MetaRow(state: TmdbDetailUiState, center: Boolean) {
    val genres = state.movie?.genres ?: state.tv?.genres.orEmpty()
    val items = buildList {
        state.date?.let { add(it) }
        if (genres.isNotEmpty()) add(genres.take(2).joinToString(", ") { it.name })
        state.runtimeText?.let { add(it) }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            items.joinToString("  ·  "),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.75f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // meta 文本占满剩余空间才省略，评分徽标不被挤出屏
            modifier = Modifier.weight(1f, fill = false),
        )
        state.vote?.takeIf { it > 0 }?.let {
            Spacer(Modifier.width(12.dp))
            ScoreBadge("%.1f".format(it))
        }
    }
}

/** 评分标识：官方 TMDB 渐变字标（assets/tmdb.svg 原文件，Coil SvgDecoder 渲染）+ 分数 */
@Composable
private fun ScoreBadge(score: String) {
    val appContext = LocalContext.current.applicationContext
    val logoRequest = remember(appContext) {
        // 正式包的 SVG 位于 UI 插件，只有 Application 的 AssetManager 挂载了插件资源。
        ImageRequest.Builder(appContext)
            .data("file:///android_asset/tmdb.svg")
            .build()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = logoRequest,
            contentDescription = "TMDB",
            modifier = Modifier.height(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(score, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
    }
}

// ---------- 播放按钮 ----------

@Composable
private fun FrostedPlayButton(text: String, onClick: () -> Unit) {
    Surface(
        color = Color.White.copy(alpha = 0.2f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                letterSpacing = 0.5.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------- 内联操作按钮 ----------

/** 内联播放的「选集」玻璃按钮：圆角16、白8%底、白12%描边、view_list 图标（对齐播放键等高） */
@Composable
private fun InlineEpisodeButton(onClick: () -> Unit) {
    InlineGlassButton(Icons.Rounded.ViewList, "选集", onClick)
}

/** 选集与扩展共用的玻璃按钮：event_available 18dp + 16sp 白 85% */
@Composable
private fun InlineGlassButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        color = Color.White.copy(alpha = 0.08f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        // 三个玻璃按钮并排后给左侧播放键留宽度：字号 14 / 图标 16 / 内边距 12
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

// ---------- 分集预览 ----------

@Composable
private fun EpisodePreviewSection(state: TmdbDetailUiState, vm: TmdbDetailViewModel, playback: TmdbPreviewPlayback?) {
    val seasons = (state.tv?.seasons ?: emptyList()).filter { it.seasonNumber > 0 }
    val season = state.featuredSeason
    val selected = state.featuredSeasonNumber ?: season?.seasonNumber ?: seasons.maxOfOrNull { it.seasonNumber } ?: return
    Column {
        EpisodePreviewHeader(seasons, selected, season?.name, playback, vm::selectSeason, Modifier.fillMaxWidth().padding(bottom = 12.dp))
        if (season == null && state.featuredSeasonLoading) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(3) {
                    Column {
                        Box(
                            Modifier
                                .width(240.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.06f)),
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.width(148.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.06f)))
                    }
                }
            }
        } else if (season == null || season.episodes.isEmpty()) {
            Text("暂无分集资料", color = Color.White.copy(alpha = .65f), fontSize = 13.sp)
        } else {
            LazyRow(Modifier.testTag("tmdbPreviewEpisodes"), state = rememberPreviewRowState(season, playback), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(season.episodes) { ep ->
                    EpisodeCard(ep, playback)
                }
            }
        }
    }
}

@Composable
internal fun EpisodePreviewHeader(
    seasons: List<TmdbSeasonSummary>, selected: Int, seasonName: String?, playback: TmdbPreviewPlayback?,
    onSeason: (Int) -> Unit, modifier: Modifier = Modifier,
) {
    val title = seasonName?.takeIf { it.isNotBlank() } ?: seasons.firstOrNull { it.seasonNumber == selected }?.name?.takeIf { it.isNotBlank() } ?: "第 $selected 季"
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f, fill = false), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (seasons.size > 1) {
            var pickerOpen by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { pickerOpen = true }) {
                    Icon(Icons.Rounded.ExpandMore, contentDescription = "选择季", tint = Color.White, modifier = Modifier.size(22.dp))
                }
                if (pickerOpen) SeasonPickerDropdown(seasons, selected, onDismiss = { pickerOpen = false }) {
                    pickerOpen = false
                    onSeason(it)
                }
            }
        }
        if (playback != null) {
            Spacer(Modifier.width(8.dp))
            PreviewSourcePicker(playback)
        }
    }
}

@Composable
internal fun SeasonPickerDropdown(
    seasons: List<TmdbSeasonSummary>,
    current: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    // 季选择器：深色 0xFF1C1C1E 底部小抽屉，白字 + 浅蓝对勾
    ModalBottomSheetDialog(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp, bottom = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.24f)),
            )
            Text(
                "选择季",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                seasons.sortedBy { it.seasonNumber }.forEachIndexed { index, s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(s.seasonNumber) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                s.name ?: "第 ${s.seasonNumber} 季",
                                color = Color.White,
                                fontWeight = if (s.seasonNumber == current) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 15.sp,
                            )
                            val sub = listOfNotNull(
                                s.airDate?.take(4)?.takeIf { it.isNotEmpty() },
                                s.episodeCount?.let { "$it 集" },
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                            }
                        }
                        if (s.seasonNumber == current) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFF4FC3F7))
                        }
                    }
                    if (index != seasons.lastIndex) {
                        Box(
                            Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.06f)),
                        )
                    }
                }
            }
        }
    }
}

/** 季选择抽屉容器：深色 0xFF1C1C1E、顶部圆角 16、内容自适应高度 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ModalBottomSheetDialog(
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        dragHandle = null,
        containerColor = Color(0xFF1C1C1E),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(content = content)
    }
}

@Composable
private fun EpisodeCard(ep: TmdbEpisodeDetail, playback: TmdbPreviewPlayback?) {
    val still = TmdbApi.getImageUrl(ep.stillPath, "w780")
    val header = if (!ep.name.isNullOrEmpty()) "E%02d · %s".format(ep.episodeNumber ?: 0, ep.name) else "E%02d".format(ep.episodeNumber ?: 0)
    val subtitle = when {
        !ep.overview.isNullOrEmpty() -> ep.overview
        else -> listOfNotNull(
            ep.airDate?.takeIf { it.isNotEmpty() },
            ep.runtime?.let { "$it 分钟" },
            ep.voteAverage?.takeIf { it > 0 }?.let { "TMDB %.1f".format(it) },
        ).joinToString(" · ")
    }
    Column(Modifier.width(240.dp).previewPlayAction(playback, ep)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            if (still.isNotEmpty()) {
                AsyncImage(model = rememberPicModel(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(30.dp))
            }
            PreviewPlayBadge(playback, ep)
        }
        Spacer(Modifier.height(10.dp))
        Text(header, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, fontSize = 11.5.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------- 内容区块 ----------

@Composable
private fun ContentSections(
    state: TmdbDetailUiState,
    vm: TmdbDetailViewModel,
    isMovie: Boolean,
    hasVod: Boolean,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
) {
    var index = 0
    Column {
        // 只有非电影且无关联影片时显示季度列表
        if (!isMovie && !hasVod) {
            TmdbStaggeredReveal(index = index++) {
                SeasonsList(state, onOpenSeason)
            }
        }
        TmdbStaggeredReveal(index = index++) {
            CastList(state, onOpenPerson)
        }
        TmdbStaggeredReveal(index = index++) {
            CrewList(state, onOpenPerson)
        }
        TmdbStaggeredReveal(index = index++) {
            ImagesList(state)
        }
        TmdbStaggeredReveal(index = index++) {
            RecsList(state, isMovie, onOpenItem)
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        color = Color.White,
        modifier = Modifier.padding(bottom = 12.dp),
    )
}

/** 演职人员：90dp 圆形头像 + 姓名 + 角色，横滑 */
@Composable
private fun CastList(state: TmdbDetailUiState, onOpenPerson: (Int) -> Unit) {
    val cast = state.credits?.cast.orEmpty()
    if (cast.isEmpty()) return
    Column {
        SectionTitle("演职人员")
        LazyRow(Modifier.height(160.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(cast) { actor ->
                Column(
                    Modifier
                        .width(100.dp)
                        .clickable(enabled = actor.id > 0) { onOpenPerson(actor.id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AvatarImage(
                        url = TmdbApi.getImageUrl(actor.profilePath, "w185"),
                        size = 90,
                        name = actor.name,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        actor.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        actor.character.orEmpty(),
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun AvatarImage(url: String, size: Int, name: String) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF455A64), Color(0xFF263238)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                name.take(1).uppercase(),
                fontSize = (size * 0.31f).sp,
                fontWeight = FontWeight.Light,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

/** 主创团队：Director/Writer/Producer，80dp 圆形头像 */
@Composable
private fun CrewList(state: TmdbDetailUiState, onOpenPerson: (Int) -> Unit) {
    val important = state.credits?.crew.orEmpty()
        .filter { it.job in listOf("Director", "Writer", "Producer") }
        .take(10)
    if (important.isEmpty()) return
    Column {
        SectionTitle("主创团队")
        LazyRow(Modifier.height(160.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(important) { member ->
                Column(
                    Modifier
                        .width(100.dp)
                        .clickable(enabled = member.id > 0) { onOpenPerson(member.id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AvatarImage(
                        url = TmdbApi.getImageUrl(member.profilePath, "w185"),
                        size = 80,
                        name = member.name,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(member.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Text(member.job.orEmpty(), fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** 季度列表（无关联影片时） */
@Composable
private fun SeasonsList(state: TmdbDetailUiState, onOpenSeason: (Int, Int) -> Unit) {
    val tv = state.tv ?: return
    val seasons = tv.seasons
    if (seasons.isEmpty()) return
    Column {
        SectionTitle("季度")
        LazyRow(Modifier.height(260.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(seasons) { season ->
                Column(
                    Modifier
                        .width(150.dp)
                        .clickable { onOpenSeason(tv.id, season.seasonNumber) },
                ) {
                    PosterImage(
                        url = TmdbApi.getImageUrl(season.posterPath, "w780"),
                        width = 150,
                        height = 225,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        season.name ?: "第 ${season.seasonNumber} 季",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun PosterImage(url: String, width: Int, height: Int) {
    Box(
        Modifier
            .size(width = width.dp, height = height.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF2A2A2E)),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Rounded.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.4f),
                modifier = Modifier.size(48.dp),
            )
        }
    }
}

/** 精彩剧照：320x180 */
@Composable
private fun ImagesList(state: TmdbDetailUiState) {
    val images = state.images?.backdrops.orEmpty().take(10)
    if (images.isEmpty()) return
    Column {
        SectionTitle("精彩剧照")
        LazyRow(Modifier.height(180.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(images) { img ->
                Box(
                    Modifier
                        .size(width = 320.dp, height = 180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2A2A2E)),
                ) {
                    AsyncImage(
                        model = rememberPicModel(TmdbApi.getImageUrl(img.filePath, "w780")),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** 猜你喜欢：140x210 海报 + 标题 */
@Composable
private fun RecsList(state: TmdbDetailUiState, isMovieType: Boolean, onOpenItem: (Int, Boolean) -> Unit) {
    val recs = state.recommendations?.results.orEmpty()
    if (recs.isEmpty()) return
    Column {
        SectionTitle("猜你喜欢")
        LazyRow(Modifier.height(240.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(recs) { item ->
                Column(
                    Modifier
                        .width(140.dp)
                        .clickable { onOpenItem(item.id, isMovieType) },
                ) {
                    PosterImage(
                        url = TmdbApi.getImageUrl(item.posterPath, "w780"),
                        width = 140,
                        height = 210,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        item.displayTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

// ---------- 错误页 ----------

@Composable
private fun TmdbErrorView(
    error: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onSkip: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Color(0xFF16181D)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
            Icon(
                Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = scheme.error,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text("TMDB 信息加载失败", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(12.dp))
            Text(error, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(20.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onRetry),
                ) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重试", color = Color.White)
                    }
                }
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack),
                ) {
                    Text("返回", color = Color.Black, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
            if (onSkip != null) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onSkip),
                ) {
                    Text(
                        "跳过，进入播放详情",
                        color = Color.Black,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
