package com.github.tvbox.osc.mobile.ui.tmdb

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntRect
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.asFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.allowHardware
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.data.AppDataManager
import com.github.tvbox.osc.mobile.extension.TmdbAction
import com.github.tvbox.osc.mobile.tmdb.DoubanTmdbBridge
import com.github.tvbox.osc.mobile.tmdb.ImdbParentalGuide
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.tmdb.TmdbImage
import com.github.tvbox.osc.mobile.tmdb.TmdbImages
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.detail.PanLinkBadge
import com.github.tvbox.osc.mobile.ui.detail.PanLinkBadgeStyle
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import com.github.tvbox.osc.mobile.ui.trailer.ImdbTrailerPreview
import com.github.tvbox.osc.mobile.ui.trailer.rememberPreviewTrailer
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

private val Style2Bg = Color(0xFF10151A)
private val Style2White = Color(0xFFF5F7F8)
private val Style2Muted = Color(0xFFB1BAC2)
private data class Style2HeroSlide(val path: String, val poster: Boolean)
private data class Style2HeroAction(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val onClick: () -> Unit)
private data class Style2PickerEntry(val label: String, val secondary: String?, val selected: Boolean, val onSelect: () -> Unit)
private data class Style2PickerRequest(val kind: String, val anchor: IntRect, val entries: List<Style2PickerEntry>, val maxWidth: Dp = 256.dp)
private fun style2Glyph(name: String, path: String, width: Float = 1.7f, filled: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = PathParser().parsePathString(path).toNodes(), fill = if (filled) SolidColor(Color.White) else null,
        stroke = SolidColor(Color.White), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
private val Style2BackGlyph = style2Glyph("Style2Back", "M15 18l-6-6 6-6", 2.2f)
private val Style2PlayGlyph = style2Glyph("Style2Play", "M8 5v14l11-7z", filled = true)
private val Style2EditGlyph = style2Glyph("Style2Edit", "M4 16l12-12 4 4-12 12H4zM14 6l4 4")
private val Style2MatchGlyph = style2Glyph("Style2Match", "M21 21l-5-5 M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 1 1 15 0")
private val Style2EpisodesGlyph = style2Glyph("Style2Episodes", "M4 7h2m4 0h10M4 12h2m4 0h10M4 17h2m4 0h10")
private val Style2RefreshGlyph = style2Glyph("Style2Refresh", "M20 5v5h-5 M19.4 9a8 8 0 1 0 .2 6")
private val Style2ChevronGlyph = style2Glyph("Style2Chevron", "M6 9l6 6 6-6", 2f)
private val Style2FollowGlyph = style2Glyph("Style2Follow", "M4 6h16v15H4zM8 3v6m8-6v6M4 11h16m-12 5 2 2 5-5")
private val Style2ReviewGlyph = style2Glyph("Style2Review", "M3 4h18v13H8l-5 4zM7 8h10M7 12h7")
private val Style2BookmarkGlyph = style2Glyph("Style2Bookmark", "M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z", 1.9f)
private val Style2BookmarkFilledGlyph = style2Glyph("Style2BookmarkFilled", "M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z", 1.9f, true)
private val Style2TrailerGlyph = ImageVector.Builder("Style2Trailer", 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString("M6 5h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3z").toNodes(),
        fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    .addPath(PathParser().parsePathString("M10 9l5 3-5 3z").toNodes(), fill = SolidColor(Color.White)).build()

// TV：选集区上键直达播放键。页面下滑后播放键滚出可视区，默认二维焦点搜索找不到它，上键会失灵。
private fun Modifier.tvUpFocus(requester: FocusRequester?): Modifier =
    if (requester != null) focusProperties { up = requester } else this

// TV：播放键/次级图标下键直达下方内容首个焦点。回顶后下方内容在可视区外，默认搜索找不到，下键会失灵。
private fun Modifier.tvDownFocus(requester: FocusRequester?): Modifier =
    if (requester != null) focusProperties { down = requester } else this

/** Native Compose implementation of style two. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun TmdbStyle2Page(
    tmdbId: Int, isMovie: Boolean, vm: TmdbDetailViewModel, vodRef: TmdbVodRef?, canShowEpisodes: Boolean,
    preview: TmdbPreviewPlayback?, actions: List<TmdbAction>, onPlay: () -> Unit, onBack: () -> Unit,
    onOpenItem: (Int, Boolean) -> Unit, onOpenEditMatch: () -> Unit, onEpisodes: () -> Unit,
    onSearchSource: () -> Unit = {},
    onOpenPerson: (Int) -> Unit, trailers: List<ImdbTrailer>, onTrailer: (ImdbTrailer) -> Unit,
    previewEnabled: Boolean, onSkip: (() -> Unit)?, onAction: (TmdbAction) -> Unit,
    onArtwork: (PortraitSheetArtwork) -> Unit, landscape: Boolean,
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val screenWidth = config.screenWidthDp.dp
    val screenHeight = config.screenHeightDp.dp
    val isTv = LocalTvMode.current
    val playFocusRequester = remember { FocusRequester() }
    val bodyFocusRequester = remember { FocusRequester() }
    val backFocusRequester = remember { FocusRequester() }
    var tvPageHasFocus by remember { mutableStateOf(false) }
    val metrics = tmdbStyle2LayoutMetrics(screenWidth, screenHeight, landscape, isTv)
    val contentInsets = tmdbStyle2ContentInsets(landscape)
    val state by vm.state.collectAsStateWithLifecycle()
    val bottoms by vm.bottomColors.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val heroListState = rememberLazyListState()
    val scroll = rememberScrollState()
    val pickerHaze = rememberHazeState()
    var picker by remember(tmdbId, isMovie) { mutableStateOf<Style2PickerRequest?>(null) }
    var pageOrigin by remember { mutableStateOf(IntOffset.Zero) }
    var rawMedia by remember(tmdbId, isMovie) { mutableStateOf<JSONObject?>(null) }
    var ratings by remember(tmdbId, isMovie) { mutableStateOf(JSONArray()) }
    var parentalGuide by remember(tmdbId, isMovie) { mutableStateOf(JSONArray()) }
    var synopsisOpen by remember(tmdbId, isMovie) { mutableStateOf(false) }
    var personOpen by remember(tmdbId, isMovie) { mutableIntStateOf(0) }
    var logoPreviewRequest by remember(tmdbId, isMovie) { mutableStateOf<Pair<Int, String>?>(null) }
    var galleryOpen by remember(tmdbId, isMovie) { mutableStateOf(false) }
    var previewMuted by remember(tmdbId, isMovie) { mutableStateOf(true) }
    var previewHasFrame by remember(tmdbId, isMovie) { mutableStateOf(false) }
    var favoritePending by remember(tmdbId, isMovie) { mutableStateOf(false) }
    var galleryHero by remember(tmdbId, isMovie) { mutableStateOf<Style2HeroSlide?>(null) }
    var heroViewportHeightPx by remember(tmdbId, isMovie) { mutableIntStateOf(0) }
    var lockedLogo by remember(tmdbId, isMovie) { mutableStateOf(TmdbStore.lockedLogo(tmdbId, isMovie)) }
    var loadedHeroUrls by remember(tmdbId, isMovie) { mutableStateOf(emptySet<String>()) }
    var coloredArtworkUrl by remember(tmdbId, isMovie) { mutableStateOf("") }
    var targetPageColor by remember(tmdbId, isMovie) { mutableStateOf(Color(0xFF11161B)) }
    val pageColor by animateColorAsState(targetPageColor, tween(180), label = "style2ArtworkColor")
    val favoriteRef = vodRef?.takeIf { TmdbStore.inlinePlaybackActive && !it.sourceKey.isNullOrBlank() && it.vodId.isNotBlank() }
    var favoriteSaved by remember(tmdbId, isMovie, favoriteRef) { mutableStateOf(false) }
    val overlayOpen = galleryOpen || synopsisOpen || personOpen > 0 || picker != null
    val pinPx = with(density) { 260.dp.roundToPx() }
    val pinned by remember(scroll, pinPx) { derivedStateOf { scroll.value >= pinPx } }

    LaunchedEffect(tmdbId, isMovie) {
        rawMedia = null
        if (tmdbId <= 0) return@LaunchedEffect
        try {
            val endpoint = "/" + (if (isMovie) "movie" else "tv") + "/" + tmdbId
            val media = TmdbApi.detailSupplement(
                endpoint,
                mapOf("language" to "zh-CN", "include_image_language" to "zh,zh-CN,zh-HK,zh-TW,en,ja,ko,null",
                    "append_to_response" to if (isMovie) "credits,images,release_dates,recommendations,similar"
                    else "aggregate_credits,credits,images,content_ratings,recommendations,similar"),
            )
            if (style2JsonText(media, "overview") == null) {
                try {
                    val english = TmdbApi.detailSupplement(endpoint, mapOf("language" to "en-US"))
                    style2JsonText(english, "overview")?.let { media.put("overview", it) }
                } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            }
            rawMedia = media
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
    }
    LaunchedEffect(tmdbId, isMovie, TmdbStore.mdbListKey) {
        val mdbKey = TmdbStore.mdbListKey
        val cachedMdb = if (tmdbId > 0) MdbListRatings.cachedAll(tmdbId, isMovie, mdbKey)?.let {
            if (it.length() > 0) it else null
        } else null
        val cachedDb = DoubanTmdbBridge.cachedRatingItem(tmdbId, isMovie)
        if (cachedDb != null && cachedMdb == null) {
            ratings = DoubanTmdbBridge.mergeWithDouban(JSONArray(), cachedDb, state.vote.takeIf { tmdbId > 0 })
        }
        coroutineScope {
            val mdbJob = async { if (tmdbId > 0) MdbListRatings.load(tmdbId, isMovie, mdbKey) else JSONArray() }
            val dbJob = async { DoubanTmdbBridge.ratingItem(tmdbId, isMovie) }
            val mdb = mdbJob.await()
            val db = dbJob.await()
            ratings = DoubanTmdbBridge.mergeWithDouban(mdb, db, state.vote.takeIf { tmdbId > 0 })
        }
    }
    LaunchedEffect(tmdbId, isMovie, state.externalIds?.imdbId) {
        state.externalIds?.imdbId?.takeIf(String::isNotBlank)?.let { parentalGuide = ImdbParentalGuide.load(it) }
    }
    LaunchedEffect(favoriteRef) {
        favoriteSaved = false
        val ref = favoriteRef ?: return@LaunchedEffect
        AppDataManager.get().vodCollectDao.observeSaved(ref.sourceKey!!, ref.vodId).asFlow().collect { favoriteSaved = it }
    }
    LaunchedEffect(state.tv?.id, state.tv?.seasons, landscape) {
        val tv = state.tv ?: return@LaunchedEffect
        val available = tv.seasons.filter { it.seasonNumber > 0 }.ifEmpty { tv.seasons }
        val selected = if (landscape) TmdbStore.selectedSeasonFor(tv.id)?.takeIf { n -> available.any { it.seasonNumber == n } }
            ?: available.sortedByDescending { it.seasonNumber }.let { list -> list.firstOrNull { (it.episodeCount ?: 0) > 0 } ?: list.firstOrNull() }?.seasonNumber
            else available.firstOrNull()?.seasonNumber
        if (selected != null && state.featuredSeasonNumber != selected && state.featuredSeason?.seasonNumber != selected) vm.selectSeason(selected)
    }

    val pageImages = remember(rawMedia, state.images) {
        rawMedia?.optJSONObject("images")?.let { images ->
            fun entries(key: String): List<TmdbImage> {
                val array = images.optJSONArray(key) ?: return emptyList()
                return (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { TmdbImage.fromJson(it) } }
            }
            fun merged(key: String, complete: List<TmdbImage>): List<TmdbImage> =
                (entries(key) + complete).filter { !it.filePath.isNullOrBlank() }.distinctBy { it.filePath }
            TmdbImages(merged("backdrops", state.images?.backdrops.orEmpty()),
                merged("posters", state.images?.posters.orEmpty()),
                merged("logos", state.images?.logos.orEmpty()))
        } ?: state.images
    }
    val originalPoster = style2JsonText(rawMedia, "poster_path") ?: state.movie?.posterPath ?: state.tv?.posterPath ?: state.posterPath
    val originalBackdrop = style2JsonText(rawMedia, "backdrop_path") ?: state.movie?.backdropPath ?: state.tv?.backdropPath ?: state.backdropPath
    val sourceSlides = remember(pageImages, originalPoster, originalBackdrop, landscape) {
        val posters = pageImages?.posters.orEmpty()
        val backdrops = pageImages?.backdrops.orEmpty()
        buildList {
            if (landscape) {
                backdrops.filter { it.iso639_1.isNullOrBlank() }.sortedByDescending { (it.voteAverage ?: 0.0) * 100 + (it.width ?: 0) / 1000.0 }
                    .mapNotNull { it.filePath?.takeIf(String::isNotBlank) }.forEach { add(Style2HeroSlide(it, false)) }
                originalBackdrop?.takeIf(String::isNotBlank)?.let { add(Style2HeroSlide(it, false)) }
                backdrops.mapNotNull { it.filePath?.takeIf(String::isNotBlank) }.forEach { add(Style2HeroSlide(it, false)) }
                if (isEmpty()) originalPoster?.takeIf(String::isNotBlank)?.let { add(Style2HeroSlide(it, true)) }
            } else {
                (posters.firstOrNull { it.iso639_1 == null && !it.filePath.isNullOrBlank() }?.filePath ?: originalPoster)?.takeIf(String::isNotBlank)?.let { add(Style2HeroSlide(it, true)) }
                originalBackdrop?.takeIf(String::isNotBlank)?.let { add(Style2HeroSlide(it, false)) }
                backdrops.take(4).mapNotNull { it.filePath?.takeIf(String::isNotBlank) }.forEach { add(Style2HeroSlide(it, false)) }
                originalPoster?.takeIf(String::isNotBlank)?.let { add(Style2HeroSlide(it, true)) }
                posters.take(2).mapNotNull { it.filePath?.takeIf(String::isNotBlank) }.forEach { add(Style2HeroSlide(it, true)) }
            }
        }.distinctBy { it.path }.take(7)
    }
    val slides = remember(sourceSlides, galleryHero) { (listOfNotNull(galleryHero) + sourceSlides).distinctBy { it.path }.take(8) }
    val heroIndex by remember(heroListState, slides.size) { derivedStateOf {
        val info = heroListState.layoutInfo
        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
        (info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index ?: heroListState.firstVisibleItemIndex)
            .coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    } }
    val slide = slides.getOrNull(heroIndex)
    val heroUrl = slide?.let { TmdbApi.getImageUrl(it.path, if (it.poster) "w780" else "w1280") }.orEmpty()
    val heroHeight = if (landscape) (if (isTv) screenHeight * .68f else tmdbStyle2LandscapeHeroHeight(screenHeight)) else metrics.portraitHeroTopPadding
    val viewportWidth = metrics.contentLimit
    val measuredHeroHeight = with(density) { heroViewportHeightPx.toDp() }.takeIf { it > 0.dp } ?: (heroHeight + if (landscape) 0.dp else 280.dp)
    val backdropBleed = if (landscape) (screenHeight * .20f).coerceIn(96.dp, 144.dp) else 0.dp
    val backdropHeight = measuredHeroHeight + backdropBleed
    val heroImage = remember(pageImages, slide) { (pageImages?.posters.orEmpty() + pageImages?.backdrops.orEmpty()).firstOrNull { it.filePath == slide?.path } }
    val imageHeightRatio = heroImage?.let { image ->
        if ((image.width ?: 0) > 0 && (image.height ?: 0) > 0) image.height!!.toFloat() / image.width!!
        else image.aspectRatio?.takeIf { it > 0 }?.let { (1 / it).toFloat() }
    } ?: if (slide?.poster == true) 1.5f else 9f / 16f
    val visibleImageFraction = (backdropHeight / (viewportWidth * imageHeightRatio)).coerceAtMost(1f)
    val visibleFraction = (if (landscape || (slide?.poster == true && !metrics.widePortrait)) (1f + visibleImageFraction) / 2f else visibleImageFraction).coerceIn(.15f, .98f)
    val bucket = (visibleFraction * 20).toInt() / 20f
    val heroSeam = bottoms["$heroUrl|$bucket"]
    val heroLoaded = heroUrl in loadedHeroUrls
    val defaultLogoPath = remember(pageImages) {
        pageImages?.logos.orEmpty().filter { !it.filePath.isNullOrBlank() }.sortedWith(
            compareByDescending<TmdbImage> {
                when (it.iso639_1?.lowercase()) { "zh" -> 3; "en" -> 2; "ja" -> 1; else -> 0 }
            }.thenByDescending { it.voteAverage ?: 0.0 },
        ).firstOrNull()?.filePath
    }
    val logoPath = lockedLogo ?: defaultLogoPath ?: state.logoPath
    val logoUrl = TmdbApi.getImageUrl(logoPath, "w500")
    val contentLimit = metrics.contentLimit
    val previewTrailer = rememberPreviewTrailer(trailers, previewEnabled)
    val genres = state.movie?.genres ?: state.tv?.genres.orEmpty()
    val certification = rawMedia?.let { certificationText(it, isMovie) }.orEmpty()
    val overview = style2JsonText(rawMedia, "overview") ?: state.overview?.takeIf(String::isNotBlank) ?: "暂无简介。"

    LaunchedEffect(heroUrl, heroLoaded, heroSeam, heroListState.isScrollInProgress) {
        if (heroLoaded && heroSeam != null && !heroListState.isScrollInProgress) {
            coloredArtworkUrl = heroUrl
            targetPageColor = heroSeam
        }
    }
    LaunchedEffect(coloredArtworkUrl, pageColor) {
        onArtwork(PortraitSheetArtwork(coloredArtworkUrl, pageColor))
    }
    LaunchedEffect(slides, heroIndex, heroLoaded, heroSeam != null, heroListState.isScrollInProgress) {
        if (heroLoaded && heroSeam != null && !heroListState.isScrollInProgress && slides.size > 1) {
            val adjacent = listOf((heroIndex + 1) % slides.size, (heroIndex - 1 + slides.size) % slides.size)
                .distinct().map { index -> slides[index].let { TmdbApi.getImageUrl(it.path, if (it.poster) "w780" else "w1280") } }
            vm.prefetchArtworkColors(adjacent, context)
        }
    }
    LaunchedEffect(tmdbId, isMovie) { heroListState.scrollToItem(0); scroll.scrollTo(0) }
    // TV 遥控初始焦点直接落播放键，不让右上角预告/收藏先抢焦点。
    LaunchedEffect(isTv, state.loading, state.error, tmdbId, isMovie) {
        if (isTv && !state.loading && state.error.isEmpty()) { delay(120); runCatching { playFocusRequester.requestFocus() } }
    }
    // TV 焦点看门狗：上键滑到顶部后焦点丢了就交回播放键，下键能继续走
    LaunchedEffect(isTv, tvPageHasFocus, overlayOpen, state.loading, state.error) {
        if (isTv && !tvPageHasFocus && !overlayOpen && !state.loading && state.error.isEmpty()) {
            delay(700)
            runCatching { playFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(galleryHero) { if (galleryHero != null) heroListState.scrollToItem(0) }
    LaunchedEffect(heroUrl) { previewHasFrame = false }
    BackHandler(overlayOpen) { when { picker != null -> picker = null; galleryOpen -> galleryOpen = false; synopsisOpen -> synopsisOpen = false; personOpen > 0 -> personOpen = 0 } }

    AnimatedContent(
        targetState = state.loading, modifier = Modifier.fillMaxSize(),
        transitionSpec = { (fadeIn(tween(220)) togetherWith fadeOut(tween(140))).using(null) },
        label = "style2LoadingContent",
    ) { loading ->
        if (loading) {
            TmdbStyle2Skeleton(landscape, screenWidth, screenHeight, showEpisodes = !isMovie,
                secondaryActionCount = 1 + (if (vodRef != null) 1 else 0) + (if (canShowEpisodes) 1 else 0) +
                    (if (canShowEpisodes || landscape) actions.size else 0), onBack = onBack,
                title = state.title.takeUnless { it == "未知" } ?: vodRef?.vodName)
            return@AnimatedContent
        }
        if (state.error.isNotEmpty()) {
            Column(Modifier.fillMaxSize().background(Style2Bg).padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("无法加载影片详情", color = Style2White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp)); Text(state.error, color = Style2Muted, textAlign = TextAlign.Center, fontSize = 13.sp)
                Spacer(Modifier.height(20.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Style2Button("重试", Icons.Rounded.Refresh, vm::load); Style2Button("返回", Icons.AutoMirrored.Rounded.ArrowBack, onBack)
                    if (onSkip != null) Style2Button("跳过", Icons.Rounded.Close, onSkip)
                }
            }
            return@AnimatedContent
        }
        val cycleArtwork: () -> Unit = {
            val old = vm.state.value
            val result = vm.refreshArtwork(!landscape, !landscape)
            val updated = vm.state.value
            val poster = !landscape && updated.posterPath != old.posterPath
            val path = if (landscape) updated.landscapeBackdropPath ?: updated.backdropPath ?: updated.posterPath
                else if (poster) updated.posterPath else updated.backdropPath
            if (result != null && !path.isNullOrBlank()) {
                galleryHero = Style2HeroSlide(path, poster)
                scope.launch { heroListState.scrollToItem(0) }
            }
            Toast.makeText(context, result ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
        }
        val toggleFavorite: () -> Unit = {
            if (favoriteRef != null && !favoritePending) {
                favoritePending = true
                scope.launch {
                    val info = VodInfo().apply {
                        id = favoriteRef.vodId; sourceKey = favoriteRef.sourceKey
                        name = favoriteRef.vodName?.takeIf(String::isNotBlank) ?: state.title
                        pic = favoriteRef.pic?.takeIf(String::isNotBlank) ?: TmdbApi.getImageUrl(state.posterPath)
                    }
                    val ok = withContext(Dispatchers.IO) { runCatching { RoomDataManger.setVodCollect(favoriteRef.sourceKey, info, !favoriteSaved) }.isSuccess }
                    favoritePending = false
                    if (!ok) Toast.makeText(context, "收藏状态更新失败，请重试", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // One background continues beneath the body so images and previews share the same soft seam.
        val heroBackdrop: @Composable (Modifier, Dp) -> Unit = { modifier, width ->
            Box(modifier) {
                val videoVisible = previewHasFrame && !heroListState.isScrollInProgress
                val artworkAlpha by animateFloatAsState(
                    targetValue = if (videoVisible) 0f else 1f,
                    animationSpec = if (videoVisible) tween(280) else snap(),
                    label = "style2HeroArtworkAlpha",
                )
                if (previewTrailer != null) key(heroUrl) {
                    val viewportPx = with(density) { screenHeight.roundToPx() }
                    val visibleHeight = minOf(heroViewportHeightPx - scroll.value, viewportPx)
                    ImdbTrailerPreview(previewTrailer, active = previewEnabled,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (heroListState.isScrollInProgress) 0f else 1f },
                        muted = previewMuted, fadeIn = slides.isEmpty(),
                        paused = overlayOpen || heroListState.isScrollInProgress || scroll.isScrollInProgress ||
                            (heroViewportHeightPx > 0 && visibleHeight < minOf(heroViewportHeightPx, viewportPx) * .75f), onFrameVisible = { previewHasFrame = it })
                }
                // Keep Compose's carousel above the display-only Android video so it
                // owns dragging. Alpha hides only its artwork, without removing input.
                if (slides.isNotEmpty()) LazyRow(state = heroListState,
                    modifier = Modifier.fillMaxSize().testTag("tmdb-style2-hero-pager")
                        .then(if (isTv) Modifier.focusProperties { canFocus = false } else Modifier)
                        .graphicsLayer { alpha = artworkAlpha },
                    flingBehavior = rememberSnapFlingBehavior(heroListState)) {
                    itemsIndexed(slides, key = { _, item -> item.path }) { _, item ->
                        val imageUrl = TmdbApi.getImageUrl(item.path, if (item.poster) "w780" else "w1280")
                        val originalRequest = rememberPicModelFade(imageUrl, crossfadeMs = 220)
                        val imageRequest = remember(originalRequest) { originalRequest?.newBuilder()?.allowHardware(false)?.build() }
                        Box(Modifier.width(width).fillParentMaxHeight()) {
                            AsyncImage(model = imageRequest, contentDescription = null, contentScale = ContentScale.Crop,
                                alignment = if (landscape || (item.poster && !metrics.widePortrait)) Alignment.Center else Alignment.TopCenter, modifier = Modifier.fillMaxSize(),
                                onSuccess = { result ->
                                    loadedHeroUrls = loadedHeroUrls + imageUrl
                                    vm.artworkLoaded(imageUrl, result.result.image)
                                })
                        }
                    }
                }
                if (landscape) {
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(colorStops = arrayOf(
                        0f to pageColor.copy(alpha = .84f), .32f to pageColor.copy(alpha = .46f), .65f to pageColor.copy(alpha = .08f), 1f to Color.Transparent))))
                    val heroEnd = measuredHeroHeight / backdropHeight
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = arrayOf(
                        0f to Color.Black.copy(alpha = .16f), heroEnd * .24f to Color.Transparent,
                        heroEnd * .64f to pageColor.copy(alpha = .08f), heroEnd * .88f to pageColor.copy(alpha = .32f),
                        heroEnd to pageColor.copy(alpha = .64f),
                        (heroEnd + (1f - heroEnd) * .42f) to pageColor.copy(alpha = .90f), 1f to pageColor))))
                } else {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = arrayOf(
                        .39f to Color.Transparent, .52f to pageColor.copy(alpha = .10f), .70f to pageColor.copy(alpha = .53f), .88f to pageColor.copy(alpha = .87f), 1f to pageColor))))
                }
            }
        }

        val outerColor = pageColor
        Box(Modifier.fillMaxSize().background(outerColor)
            .then(if (isTv) Modifier.onFocusChanged { tvPageHasFocus = it.hasFocus } else Modifier)
            .onGloballyPositioned {
            val position = it.positionInWindow()
            pageOrigin = IntOffset(position.x.roundToInt(), position.y.roundToInt())
        }.then(if (synopsisOpen || personOpen > 0) Modifier.blur(12.dp) else Modifier)) {
            Box(Modifier.align(Alignment.TopCenter).widthIn(max = contentLimit).fillMaxSize().background(pageColor).hazeSource(pickerHaze).verticalScroll(scroll)) {
                if (landscape) heroBackdrop(Modifier.fillMaxWidth().height(backdropHeight), viewportWidth)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    BoxWithConstraints(Modifier.widthIn(max = contentLimit).fillMaxWidth().heightIn(min = if (landscape) heroHeight else 0.dp)
                        .onSizeChanged { heroViewportHeightPx = it.height }) {
                        val width = maxWidth
                        val gutter = (width * .04375f).coerceIn(24.dp, 56.dp)
                        val safeInsets = contentInsets
                        val safeTop = with(density) { safeInsets.getTop(density).toDp() }
                        val safeLeft = with(density) { safeInsets.getLeft(density, layoutDirection).toDp() }
                        val safeRight = with(density) { safeInsets.getRight(density, layoutDirection).toDp() }
                        val compact = landscape && screenHeight < 420.dp
                        val infoWidth = if (isTv) (width * .36f).coerceIn(320.dp, 430.dp) else (width * .4f).coerceIn(400.dp, 520.dp)
                        val infoAlignment = if (landscape) Alignment.Start else Alignment.CenterHorizontally
                        val infoTextAlignment = if (landscape) TextAlign.Start else TextAlign.Center
                        val secondary = buildList {
                            add(Style2HeroAction(Style2MatchGlyph, "搜索站源", onSearchSource))
                            if (vodRef != null) add(Style2HeroAction(Style2EditGlyph, "编辑匹配", onOpenEditMatch))
                            if (canShowEpisodes) add(Style2HeroAction(Style2EpisodesGlyph, "选集", onEpisodes))
                            if (canShowEpisodes || landscape) actions.forEach { action -> add(Style2HeroAction(when (action.id) {
                                "zhuiju.follow" -> Style2FollowGlyph; "zhuiju.review" -> Style2ReviewGlyph; else -> action.icon
                            }, action.label) { onAction(action) }) }
                            add(Style2HeroAction(Style2RefreshGlyph, if (landscape) "切换剧照" else "切换海报", cycleArtwork))
                        }
                        val heroActions: @Composable () -> Unit = {
                            Style2HeroActions(secondary, if (landscape && vodRef == null) "搜索播放" else "播放", onPlay, landscape, if (compact) 8.dp else 12.dp, if (isTv) playFocusRequester else null, isTv, if (isTv) bodyFocusRequester else null, if (isTv) backFocusRequester else null)
                        }
                        Box(Modifier.matchParentSize()) {
                            if (!landscape) heroBackdrop(Modifier.fillMaxSize(), width)
                            Column(Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.TopEnd)
                                .padding(end = if (landscape) gutter + safeRight else metrics.portraitIndicatorEndPadding, top = if (landscape) 0.dp else metrics.portraitIndicatorTopPadding),
                                verticalArrangement = Arrangement.spacedBy(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (slides.size > 1) Column(Modifier.width(22.dp).heightIn(min = 38.dp).clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = .14f)).border(1.dp, Color.White.copy(alpha = .32f), RoundedCornerShape(12.dp))
                                    .then(if (isTv) Modifier else Modifier.clickable { scope.launch { heroListState.animateScrollToItem((heroIndex + 1) % slides.size) } }).padding(vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                                    repeat(minOf(slides.size, 3)) { index -> Box(Modifier.size(if (heroIndex % minOf(slides.size, 3) == index) 8.dp else 4.dp).clip(CircleShape)
                                        .background(if (heroIndex % minOf(slides.size, 3) == index) Color.White else Color.White.copy(alpha = .55f))) }
                                }
                                if (previewEnabled && previewHasFrame) Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x8814181D))
                                    .border(1.dp, Color.White.copy(alpha = .33f), CircleShape).clickable { previewMuted = !previewMuted }, Alignment.Center) {
                                    Icon(if (previewMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                        if (previewMuted) "开启预告片声音" else "静音预告片", tint = Color.White, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                        val portraitInfoWidth = minOf(width, metrics.portraitHeroInfoMaxWidth)
                        val infoModifier = if (landscape) Modifier.align(Alignment.BottomStart)
                            .padding(start = gutter + safeLeft, end = gutter + safeRight, top = (if (compact) 64.dp else 76.dp) + safeTop + Style2LandscapeHeroOffset,
                                bottom = if (compact) 16.dp else (screenHeight * .025f).coerceIn(16.dp, 24.dp)).width(infoWidth)
                            else Modifier.align(Alignment.TopCenter).widthIn(max = metrics.portraitHeroInfoMaxWidth).fillMaxWidth()
                                .padding(top = metrics.portraitHeroTopPadding).padding(horizontal = if (metrics.widePortrait) metrics.bodySidePadding else 12.dp)
                        Column(infoModifier, horizontalAlignment = infoAlignment) {
                            val logoHeight = if (isTv) 56.dp else if (compact) 60.dp else 84.dp
                            Box(Modifier.fillMaxWidth().height(logoHeight), if (landscape) Alignment.BottomStart else Alignment.BottomCenter) {
                                if (logoUrl.isNotBlank()) AsyncImage(model = rememberPicModel(logoUrl), contentDescription = "查看" + state.title + "标题标志",
                                    contentScale = ContentScale.Fit, alignment = if (landscape) Alignment.BottomStart else Alignment.BottomCenter,
                                    modifier = Modifier.width(if (landscape) minOf(infoWidth * .78f, if (isTv) 220.dp else 300.dp) else metrics.portraitLogoMaxWidth(portraitInfoWidth)).height(logoHeight)
                                        .then(if (isTv) Modifier else Modifier.clickable { logoPath?.let { logoPreviewRequest = tmdbId to it } }))
                                else Text(state.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 34.5.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = infoTextAlignment, modifier = Modifier.fillMaxWidth().then(if (isTv) Modifier else Modifier.clickable { synopsisOpen = true }))
                            }
                            val countryCode = rawMedia?.optJSONArray("origin_country")?.optString(0)?.takeIf(String::isNotBlank)
                                ?: rawMedia?.optJSONArray("production_countries")?.optJSONObject(0)?.optString("iso_3166_1").orEmpty()
                            val country = style2CountryName(countryCode)
                            val meta = (listOf(country).filter(String::isNotBlank) + genres.take(2).map { it.name }).joinToString("　•　")
                            Row(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 10.dp).height(20.dp),
                                horizontalArrangement = if (landscape) Arrangement.Start else Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Text(meta, color = Color.White.copy(alpha = .87f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                if (certification.isNotBlank()) Text(certification, color = Color.White.copy(alpha = .87f), fontSize = 11.5.sp, lineHeight = 16.sp,
                                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(4.dp)).border(1.dp, Color.White.copy(alpha = .2f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp))
                            }
                            if (!landscape) heroActions()
                            val year = state.date?.take(4).orEmpty()
                            val runtime = if (isMovie) rawMedia?.optInt("runtime", 0)?.takeIf { it > 0 }
                                ?: state.movie?.runtime?.takeIf { it > 0 }
                            else rawMedia?.optJSONArray("episode_run_time")?.optInt(0)?.takeIf { it > 0 }
                                ?: state.tv?.episodeRunTime?.firstOrNull()?.takeIf { it > 0 }
                                ?: rawMedia?.optJSONObject("last_episode_to_air")?.optInt("runtime", 0)?.takeIf { it > 0 }
                            val runtimeText = if (isMovie) listOf(year, runtime?.let { "${it}分钟" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ") else runtime?.let { "${it}分钟" } ?: year
                            Text(runtimeText, color = Color.White.copy(alpha = .68f), fontSize = 11.5.sp, lineHeight = 16.sp,
                                modifier = Modifier.padding(top = if (compact) 5.dp else 7.dp).height(16.dp))
                            Text(overview, color = Color.White.copy(alpha = .92f), fontSize = 12.5.sp, lineHeight = 20.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth()
                                    .padding(top = if (compact) 6.dp else 10.dp).height(if (isTv) 34.dp else 40.dp).then(if (isTv) Modifier else Modifier.clickable { synopsisOpen = true }))
                            val heroRatings = remember(ratings, state.vote, tmdbId) {
                                if (ratings.length() == 1 && ratings.optJSONObject(0)?.optString("source") == "douban" &&
                                    tmdbId > 0 && (state.vote ?: 0.0) > 0.0
                                ) {
                                    DoubanTmdbBridge.mergeWithDouban(JSONArray(), ratings.optJSONObject(0), state.vote)
                                } else ratings
                            }
                            Style2HeroRatings(heroRatings, state.vote, landscape, compact)
                            if (landscape) heroActions()
                        }
                    }

                    Style2DetailBody(
                        state = state.copy(images = pageImages), media = rawMedia, isMovie = isMovie, landscape = landscape,
                        screenWidth = screenWidth, metrics = metrics, parentalGuide = parentalGuide,
                        trailers = trailers, preview = preview, tmdbId = tmdbId, lockedLogo = lockedLogo,
                        onSelectSeason = vm::selectSeason, onOpenPerson = { personOpen = it },
                        onOpenItem = onOpenItem, onTrailer = onTrailer,
                        onSetArtwork = { path, poster ->
                            galleryHero = Style2HeroSlide(path, poster)
                            scope.launch { heroListState.scrollToItem(0); scroll.animateScrollTo(0) }
                        },
                        onToggleLogoLock = { path, lock ->
                            if (TmdbStore.setLockedLogo(tmdbId, isMovie, path.takeIf { lock })) lockedLogo = path.takeIf { lock }
                            else Toast.makeText(context, "Logo 保存失败，请重试", Toast.LENGTH_SHORT).show()
                        },
                        onOverlayChange = { galleryOpen = it }, logoPreviewRequest = logoPreviewRequest,
                        onLogoPreviewConsumed = { logoPreviewRequest = null },
                        pickerKind = picker?.kind, onPickerChange = { picker = it }, tv = isTv,
                        playFocusRequester = if (isTv) playFocusRequester else null,
                        bodyFocusRequester = if (isTv) bodyFocusRequester else null,
                    )
                }
            }
            val navGutter = metrics.navGutter
            val navSafeInsets = contentInsets
            val navSafeWidth = with(density) { (navSafeInsets.getLeft(density, layoutDirection) + navSafeInsets.getRight(density, layoutDirection)).toDp() }
            val backMaxWidth = ((minOf(screenWidth, contentLimit) - navGutter * 2 - navSafeWidth) * .68f).coerceAtLeast(40.dp)
            Row(Modifier.align(Alignment.TopCenter).widthIn(max = contentLimit).fillMaxWidth()
                .background(Brush.verticalGradient(colorStops = arrayOf(0f to pageColor.copy(alpha = if (pinned) .95f else 0f), .65f to pageColor.copy(alpha = if (pinned) .82f else 0f), 1f to Color.Transparent)))
                .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 9.dp, start = navGutter, end = navGutter, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.widthIn(min = 40.dp, max = backMaxWidth).height(40.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = .14f)).border(1.dp, Color.White.copy(alpha = .32f), CircleShape)
                    .then(if (isTv) Modifier.focusRequester(backFocusRequester).tvDownFocus(playFocusRequester) else Modifier)
                    .clickable(onClick = onBack).padding(horizontal = if (pinned) 12.dp else 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Style2BackGlyph, "返回", tint = Color.White, modifier = Modifier.size(20.dp))
                    if (pinned && logoUrl.isNotBlank()) AsyncImage(model = rememberPicModel(TmdbApi.getImageUrl(logoPath, "w300")), contentDescription = state.title,
                        contentScale = ContentScale.Fit, modifier = Modifier.widthIn(max = 120.dp).height(22.dp))
                    else if (pinned) Text(state.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    trailers.firstOrNull()?.let { trailer -> Style2NavButton(Style2TrailerGlyph, "播放预告片", { onTrailer(trailer) }, if (isTv) playFocusRequester else null) }
                    if (favoriteRef != null) Style2NavButton(if (favoriteSaved) Style2BookmarkFilledGlyph else Style2BookmarkGlyph,
                        if (favoriteSaved) "取消收藏" else "收藏", toggleFavorite, if (isTv) playFocusRequester else null)
                }
            }
            picker?.let { request -> Style2PickerMenu(request, pickerHaze, pageOrigin, contentInsets) { picker = null } }
        }
        if (synopsisOpen) TmdbStyle2SynopsisDialog(state = state, isMovie = isMovie, isLandscape = landscape, onDismiss = { synopsisOpen = false }, mediaData = rawMedia)
        if (personOpen > 0) TmdbStyle2PersonDialog(personId = personOpen, isLandscape = landscape, onDismiss = { personOpen = 0 }, onOpenItem = onOpenItem)
    }
}

@Composable
private fun Style2HeroActions(actions: List<Style2HeroAction>, playLabel: String, onPlay: () -> Unit, landscape: Boolean, margin: Dp, playFocusRequester: FocusRequester? = null, tv: Boolean = false, downFocusRequester: FocusRequester? = null, upFocusRequester: FocusRequester? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = margin)) {
        val secondaryWidth = minOf((actions.size * 39).dp, (maxWidth - 100.dp).coerceAtLeast(40.dp))
        val playWidth = (maxWidth - secondaryWidth - 12.dp).coerceIn(88.dp, if (tv) 150.dp else 180.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (landscape) Arrangement.Start else Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(playWidth).height(if (tv) 40.dp else 44.dp).clip(CircleShape).background(Color.White.copy(alpha = .125f))
                .border(1.dp, Color.White.copy(alpha = .125f), CircleShape)
                .then(if (playFocusRequester != null) Modifier.focusRequester(playFocusRequester) else Modifier)
                .tvDownFocus(downFocusRequester).tvUpFocus(upFocusRequester).clickable(onClick = onPlay),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Icon(Style2PlayGlyph, null, tint = Color.White.copy(alpha = .95f), modifier = Modifier.size(18.dp))
                Text(playLabel, color = Color.White.copy(alpha = .95f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            if (actions.isNotEmpty()) {
                Spacer(Modifier.width(12.dp))
                Row(Modifier.width(secondaryWidth).height(if (tv) 40.dp else 44.dp).clip(CircleShape).background(Color.White.copy(alpha = .125f))
                    .border(1.dp, Color.White.copy(alpha = .125f), CircleShape).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    actions.forEachIndexed { index, action ->
                        Box(Modifier.width(39.dp).height(if (tv) 40.dp else 44.dp).tvDownFocus(downFocusRequester).tvUpFocus(upFocusRequester).clickable(onClick = action.onClick), Alignment.Center) {
                            if (index > 0) Box(Modifier.align(Alignment.CenterStart).width(1.dp).height(17.dp).background(Color.White.copy(alpha = .11f)))
                            Icon(action.icon, action.label, tint = Color.White.copy(alpha = .95f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Style2NavButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, downFocusRequester: FocusRequester? = null) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f))
        .border(1.dp, Color.White.copy(alpha = .32f), CircleShape).tvDownFocus(downFocusRequester).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

private fun style2CountryName(code: String): String = when (code) {
    "GB" -> "英国"; "US" -> "美国"; "CN" -> "中国大陆"; "HK" -> "中国香港"; "TW" -> "中国台湾"
    "JP" -> "日本"; "KR" -> "韩国"; "FR" -> "法国"; "DE" -> "德国"; "CA" -> "加拿大"
    "AU" -> "澳大利亚"; "ES" -> "西班牙"; "IT" -> "意大利"; "SE" -> "瑞典"; "DK" -> "丹麦"
    "NO" -> "挪威"; "NZ" -> "新西兰"; "IN" -> "印度"; "TH" -> "泰国"; "RU" -> "俄罗斯"
    "IE" -> "爱尔兰"; "BE" -> "比利时"; "NL" -> "荷兰"; "MX" -> "墨西哥"; "BR" -> "巴西"; else -> code
}

@Composable
private fun Style2Button(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(Color.White.copy(alpha = .12f)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(17.dp)); Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

private data class Style2BodyPerson(val id: Int, val name: String, val subtitle: String, val role: String, val profile: String?)
private data class Style2BodyStudio(val id: Int, val name: String, val logo: String?)
private val style2GuideCategories = linkedMapOf(
    "nudity" to "性与裸露", "violence" to "暴力与血腥", "profanity" to "粗俗语言",
    "alcohol" to "烟酒与药物", "frightening" to "惊悚与紧张",
)
private val style2GuideSeverities = mapOf(
    "none" to "无", "mild" to "轻度", "moderate" to "中度", "severe" to "严重",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Style2DetailBody(
    state: TmdbDetailUiState, media: JSONObject?, isMovie: Boolean, landscape: Boolean,
    screenWidth: Dp, metrics: Style2LayoutMetrics, parentalGuide: JSONArray, trailers: List<ImdbTrailer>, lockedLogo: String?,
    preview: TmdbPreviewPlayback?, tmdbId: Int, onSelectSeason: (Int) -> Unit,
    onOpenPerson: (Int) -> Unit, onOpenItem: (Int, Boolean) -> Unit, onTrailer: (ImdbTrailer) -> Unit,
    onSetArtwork: (String, Boolean) -> Unit, onToggleLogoLock: (String, Boolean) -> Unit,
    onOverlayChange: (Boolean) -> Unit, logoPreviewRequest: Pair<Int, String>?, onLogoPreviewConsumed: () -> Unit,
    pickerKind: String?, onPickerChange: (Style2PickerRequest?) -> Unit, tv: Boolean = false,
    playFocusRequester: FocusRequester? = null, bodyFocusRequester: FocusRequester? = null,
) {
    val contentLimit = metrics.contentLimit
    val side = metrics.bodySidePadding
    if (!isMovie) Style2SeasonEpisodes(state, preview, landscape, metrics, onSelectSeason, pickerKind, onPickerChange, playFocusRequester, bodyFocusRequester)
    val people = remember(media, state.credits, isMovie) { style2People(media, state, isMovie) }
    val guide = remember(parentalGuide) {
        val known = linkedMapOf<String, JSONObject>()
        for (i in 0 until parentalGuide.length()) {
            val item = parentalGuide.optJSONObject(i) ?: continue
            if (item.optString("category") in style2GuideCategories && item.optString("severity") in style2GuideSeverities)
                known[item.optString("category")] = item
        }
        style2GuideCategories.keys.mapNotNull(known::get)
    }
    val genres = state.movie?.genres ?: state.tv?.genres.orEmpty()
    val similar = remember(media, state.recommendations, state.similar, tmdbId) {
        val recommended = media?.optJSONObject("recommendations")?.optJSONArray("results")?.let(::style2Items)
            ?: state.recommendations?.results.orEmpty()
        val related = media?.optJSONObject("similar")?.optJSONArray("results")?.let(::style2Items)
            ?: state.similar?.results.orEmpty()
        (recommended + related).asSequence().filter { it.id != tmdbId && !it.posterPath.isNullOrBlank() }
            .distinctBy { it.id }.take(14).toList()
    }
    val studio = remember(media, state.movie, state.tv) { style2Studio(media, state) }
    Column(Modifier.widthIn(max = contentLimit).fillMaxWidth()) {
        if (people.isNotEmpty()) {
            Style2BodyHeading("团队", side, top = if (landscape) 28.dp else 20.dp)
            LazyRow(contentPadding = PaddingValues(start = side, end = side, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(people, key = { _, person -> person.id }) { index, person -> Style2BodyPersonCard(person, if (isMovie) playFocusRequester else null, if (isMovie && index == 0) bodyFocusRequester else null) { onOpenPerson(person.id) } }
            }
        }
        if (guide.isNotEmpty()) {
            Style2BodyHeading("家长指导", side)
            LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(guide, key = { it.optString("category") }) { Style2BodyGuideCard(it) }
            }
        }
        if (genres.isNotEmpty()) {
            Style2BodyHeading("类型", side, top = if (landscape) 28.dp else 24.dp)
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                genres.forEach { genre ->
                    Text(genre.name, color = Color.White.copy(alpha = .85f), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = .08f))
                            .border(1.dp, Color.White.copy(alpha = .06f), CircleShape).padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
        }
        if (trailers.isNotEmpty()) {
            Style2BodyHeading("预告片", side, count = trailers.size)
            val fallback = style2JsonText(media, "backdrop_path") ?: state.images?.backdrops?.firstOrNull()?.filePath
                ?: style2JsonText(media, "poster_path") ?: state.posterPath
            LazyRow(contentPadding = PaddingValues(start = side, end = side, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(trailers, key = { it.videoId }) { trailer ->
                    Style2BodyTrailerCard(trailer, fallback, if (tv) (screenWidth * .20f).coerceIn(180.dp, 230.dp) else if (landscape) (screenWidth * .26f).coerceIn(228.dp, 288.dp) else 254.dp) { onTrailer(trailer) }
                }
            }
        }
        TmdbStyle2Gallery(
            state = state, isLandscape = landscape, lockedLogo = lockedLogo,
            onSetArtwork = onSetArtwork, onToggleLogoLock = onToggleLogoLock, onOverlayChange = onOverlayChange,
            logoPreviewRequest = logoPreviewRequest, onLogoPreviewConsumed = onLogoPreviewConsumed,
        )
        studio?.let { Style2BodyStudioBrand(it, side) }
        if (similar.isNotEmpty()) {
            Style2BodyHeading("相似作品", side, top = if (studio == null) 28.dp else 8.dp)
            LazyRow(contentPadding = PaddingValues(start = side, end = side, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(if (landscape) 20.dp else 16.dp)) {
                items(similar, key = { it.id }) { item ->
                    Style2BodySimilarCard(item, landscape, if (tv) (screenWidth * .23f).coerceIn(210.dp, 280.dp) else if (landscape) (screenWidth * .30f).coerceIn(260.dp, 360.dp) else 292.dp) {
                        onOpenItem(item.id, item.mediaType?.let { it == "movie" } ?: isMovie)
                    }
                }
            }
        }
        Spacer(Modifier.windowInsetsPadding(tmdbStyle2ContentInsets(landscape).only(WindowInsetsSides.Bottom)).height(if (landscape) 64.dp else 96.dp))
    }
}

@Composable
private fun Style2BodyHeading(title: String, side: Dp, top: Dp = 28.dp, count: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(start = side, end = side, top = top, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (count != null) Text(count.toString(), color = Color.White.copy(alpha = .45f), fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp, bottom = 1.dp))
    }
}

@Composable
private fun Style2PickerMenu(request: Style2PickerRequest, hazeState: HazeState, pageOrigin: IntOffset, contentInsets: WindowInsets, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer()
    val textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
    val rowWidth = request.entries.maxOfOrNull { entry ->
        measurer.measure(entry.label, textStyle, maxLines = 1).size.width +
            (entry.secondary?.let { measurer.measure(it, textStyle.copy(fontSize = 11.5.sp), maxLines = 1).size.width } ?: 0)
    } ?: 0
    var menuHeight by remember(request) { mutableIntStateOf(with(density) { minOf(280.dp, (request.entries.size * 45).dp).roundToPx() }) }
    val safeTop = contentInsets.getTop(density)
    val safeBottom = contentInsets.getBottom(density)
    val safeLeft = contentInsets.getLeft(density, layoutDirection)
    val safeRight = contentInsets.getRight(density, layoutDirection)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val edge = with(density) { 12.dp.roundToPx() }
        val gap = with(density) { 8.dp.roundToPx() }
        val viewportWidth = with(density) { maxWidth.roundToPx() }
        val viewportHeight = with(density) { maxHeight.roundToPx() }
        val leftLimit = maxOf(edge, safeLeft - pageOrigin.x)
        val rightLimit = (viewportWidth - safeRight - edge).coerceAtLeast(leftLimit)
        val availableWidth = with(density) { (rightLimit - leftLimit).toDp() }
        val width = minOf(maxOf(180.dp, with(density) { rowWidth.toDp() } + 48.dp), request.maxWidth, maxWidth * .85f, availableWidth)
        val widthPx = with(density) { width.roundToPx() }
        val x = (request.anchor.left - pageOrigin.x).coerceIn(leftLimit, (rightLimit - widthPx).coerceAtLeast(leftLimit))
        val topLimit = maxOf(edge, safeTop - pageOrigin.y)
        val bottomLimit = (viewportHeight - safeBottom - edge).coerceAtLeast(topLimit)
        val below = request.anchor.bottom - pageOrigin.y + gap
        val above = request.anchor.top - pageOrigin.y - gap - menuHeight
        val y = (if (below + menuHeight <= bottomLimit) below else above).coerceIn(topLimit, (bottomLimit - menuHeight).coerceAtLeast(topLimit))
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss))
        val shape = RoundedCornerShape(20.dp)
        val nativeBlur = android.os.Build.VERSION.SDK_INT >= 31
        Column(Modifier.offset { IntOffset(x, y) }.width(width)
            .heightIn(max = minOf(280.dp, with(density) { (bottomLimit - topLimit).toDp() }))
            .onSizeChanged { menuHeight = it.height }.clip(shape)
            .hazeBlur(input = HazeInput.Backdrop(hazeState), style = HazeBlurStyle {
                blurRadius(24.dp)
                colorEffects(listOf(HazeColorEffect.tint(Color(0xFF1E262D).copy(alpha = .58f))))
            }, performanceMode = HazePerformanceMode.Default)
            .background(Color(0xFF1E262D).copy(alpha = if (nativeBlur) .18f else .9f))
            .border(1.dp, Color.White.copy(alpha = .15f), shape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .verticalScroll(rememberScrollState())) {
            request.entries.forEachIndexed { index, entry ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .08f)))
                Row(Modifier.fillMaxWidth().background(if (entry.selected) Color.White.copy(alpha = .08f) else Color.Transparent)
                    .clickable(onClick = entry.onSelect).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.label, color = Color.White.copy(alpha = if (entry.selected) 1f else .75f), fontSize = 14.sp,
                        fontWeight = if (entry.selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = if (request.kind == "source") 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    entry.secondary?.let { Text(it, color = Color.White.copy(alpha = if (request.kind == "source") 1f else .45f),
                        fontSize = if (request.kind == "source") 14.sp else 11.5.sp, modifier = Modifier.padding(start = 16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun Style2SeasonEpisodes(
    state: TmdbDetailUiState, preview: TmdbPreviewPlayback?, landscape: Boolean,
    metrics: Style2LayoutMetrics, onSelectSeason: (Int) -> Unit,
    pickerKind: String?, onPickerChange: (Style2PickerRequest?) -> Unit,
    upFocusRequester: FocusRequester? = null, downFocusRequester: FocusRequester? = null,
) {
    val contentLimit = metrics.contentLimit
    val seasons = state.tv?.seasons.orEmpty().filter { it.seasonNumber > 0 }.ifEmpty { state.tv?.seasons.orEmpty() }
    if (seasons.isEmpty()) return
    val season = state.featuredSeason
    val seasonNumber = state.featuredSeasonNumber ?: season?.seasonNumber ?: seasons.first().seasonNumber
    val episodes = season?.episodes.orEmpty()
    val playingIndex = if (preview?.seasonNumber == seasonNumber && preview?.playingIndex != null)
        episodes.indexOfFirst { ep -> ep.episodeNumber?.let { preview.targets?.get(it) } == preview.playingIndex }.takeIf { it >= 0 } else null
    var seasonAnchor by remember { mutableStateOf(IntRect(0, 0, 0, 0)) }
    var sourceAnchor by remember { mutableStateOf(IntRect(0, 0, 0, 0)) }
    var selectedIndex by remember(seasonNumber, episodes) { mutableIntStateOf(playingIndex ?: 0) }
    val list = rememberLazyListState()
    val ranges = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.widthIn(max = contentLimit).fillMaxWidth().padding(top = if (landscape) 12.dp else 21.dp)) {
        val side = metrics.episodeSidePadding
        val cardWidth = metrics.episodeCardWidth(maxWidth, landscape)
        val gap = metrics.episodeCardGap(maxWidth, landscape)
        val headingWidth = maxWidth - side * 2
        val centerOffset = with(density) { -((maxWidth - cardWidth) / 2).roundToPx() }
        LaunchedEffect(seasonNumber, episodes, playingIndex) {
            val target = (playingIndex ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0))
            selectedIndex = target
            if (episodes.isNotEmpty()) list.scrollToItem(target, centerOffset)
        }
        LaunchedEffect(list, seasonNumber, episodes.size) {
            snapshotFlow {
                val info = list.layoutInfo
                when {
                    !list.canScrollBackward -> 0
                    !list.canScrollForward && info.totalItemsCount > 0 -> info.totalItemsCount - 1
                    else -> info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - (info.viewportStartOffset + info.viewportEndOffset) / 2) }?.index ?: 0
                }
            }.distinctUntilChanged().collect { selectedIndex = it.coerceIn(0, (episodes.size - 1).coerceAtLeast(0)) }
        }
        LaunchedEffect(selectedIndex / 10, episodes.size) {
            if (episodes.size > 10) ranges.animateScrollToItem(selectedIndex / 10)
        }
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (landscape) 14.dp else 8.dp)) {
                Row(Modifier.widthIn(max = headingWidth * if (landscape) .6f else .55f)
                    .onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInWindow()
                        seasonAnchor = IntRect(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
                    }.then(if (downFocusRequester != null) Modifier.focusRequester(downFocusRequester) else Modifier).tvUpFocus(upFocusRequester).clickable(enabled = seasons.size > 1 || upFocusRequester != null) {
                        if (seasons.size <= 1) return@clickable
                        onPickerChange(if (pickerKind == "season") null else Style2PickerRequest("season", seasonAnchor, seasons.map { item ->
                            Style2PickerEntry(if (item.seasonNumber == 0) "特别篇" else "第 ${item.seasonNumber} 季",
                                item.episodeCount?.let { "$it 集" }, item.seasonNumber == seasonNumber) {
                                onPickerChange(null)
                                if (item.seasonNumber != seasonNumber) onSelectSeason(item.seasonNumber)
                            }
                        }, maxWidth = minOf(contentLimit - 24.dp, 360.dp)))
                    }.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (seasonNumber == 0) "特别篇" else "第${seasonNumber}季", color = Color.White, fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (seasons.size > 1) Icon(Style2ChevronGlyph, null, tint = Color.White,
                        modifier = Modifier.padding(start = 3.dp).size(16.dp).graphicsLayer { rotationZ = if (pickerKind == "season") 180f else 0f })
                }
                preview?.takeIf { it.sources.getOrNull(it.sourceIndex) != null }?.let { playback ->
                    val canSwitch = playback.sources.size > 1
                    Row(Modifier.widthIn(max = minOf(180.dp, headingWidth * if (landscape) .45f else .55f))
                        .height(28.dp).testTag("tmdbPreviewSource").onGloballyPositioned { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            sourceAnchor = IntRect(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
                        }.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .1f))
                        .clickable(enabled = canSwitch) {
                            onPickerChange(if (pickerKind == "source") null else Style2PickerRequest("source", sourceAnchor, playback.sources.mapIndexed { index, source ->
                                Style2PickerEntry(source.flag.ifBlank { "线路${index + 1}" }, if (index == playback.sourceIndex) "✓" else null, index == playback.sourceIndex) {
                                    onPickerChange(null)
                                    playback.selectSource(index)
                                }
                            }))
                        }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(playback.sources[playback.sourceIndex].flag.ifBlank { "线路${playback.sourceIndex + 1}" }, color = Color.White,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (canSwitch) Icon(Style2ChevronGlyph, null, tint = Color.White,
                            modifier = Modifier.padding(start = 4.dp).size(14.dp).graphicsLayer { rotationZ = if (pickerKind == "source") 180f else 0f })
                    }
                }
            }
            if (episodes.size > 10) LazyRow(state = ranges, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items((episodes.size + 9) / 10) { range ->
                    val start = range * 10
                    val end = minOf(start + 9, episodes.lastIndex)
                    val first = episodes[start].episodeNumber ?: start + 1
                    val last = episodes[end].episodeNumber ?: end + 1
                    Text(if (first == last) first.toString() else "$first-$last", color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.height(28.dp).clip(CircleShape)
                            .background(if (selectedIndex / 10 == range) Color.Black.copy(alpha = .32f) else Color.White.copy(alpha = .07f))
                            .tvUpFocus(upFocusRequester).clickable { scope.launch { list.animateScrollToItem(start, centerOffset) } }.padding(horizontal = 12.dp, vertical = 4.dp))
                }
            }
            when {
                state.featuredSeasonLoading -> LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 15.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    items(3) { Column(Modifier.width(cardWidth)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = .07f)))
                        Box(Modifier.padding(top = 7.dp).width(cardWidth * .45f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = .07f)))
                        Box(Modifier.padding(top = 7.dp).width(cardWidth * .8f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = .07f)))
                    } }
                }
                season == null -> Text("分集信息加载失败", color = Color.White.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = side, vertical = 20.dp))
                episodes.isEmpty() -> Text("暂无本季分集信息", color = Color.White.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = side, vertical = 20.dp))
                else -> LazyRow(state = list, flingBehavior = rememberSnapFlingBehavior(list), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    contentPadding = PaddingValues(start = side, end = side, top = 7.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    itemsIndexed(episodes, key = { i, ep -> "${ep.id}:${ep.episodeNumber}:$i" }) { index, ep ->
                        Style2BodyEpisodeCard(ep, seasonNumber, cardWidth, selectedIndex == index,
                            state.tv?.backdropPath ?: state.backdropPath,
                            when (index) { 0 -> 0f; episodes.lastIndex -> 1f; else -> .5f },
                            panUrl = preview?.episodeUrl(ep), upFocusRequester = upFocusRequester) {
                            selectedIndex = index
                            scope.launch { list.animateScrollToItem(index, centerOffset) }
                            if (preview?.canPlay(ep) == true) ep.episodeNumber?.let(preview.play)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Style2BodyEpisodeCard(
    ep: TmdbEpisodeDetail,
    season: Int,
    width: Dp,
    selected: Boolean,
    fallback: String?,
    transformOriginX: Float,
    panUrl: String? = null,
    upFocusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    Column(Modifier.width(width).tvUpFocus(upFocusRequester).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).graphicsLayer {
            scaleX = if (selected) 1.07f else 1f; scaleY = if (selected) 1.09f else 1f
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(transformOriginX, .5f)
        }
            .clip(RoundedCornerShape(if (selected) 11.dp else 10.dp)).background(Color.White.copy(alpha = .07f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else Color.White.copy(alpha = .15f), RoundedCornerShape(if (selected) 11.dp else 10.dp))) {
            var failed by remember(ep.stillPath) { mutableStateOf(false) }
            val path = if (failed) fallback else ep.stillPath?.takeIf(String::isNotBlank) ?: fallback
            if (!path.isNullOrBlank()) AsyncImage(model = rememberPicModel(TmdbApi.getImageUrl(path, "w500")),
                contentDescription = ep.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { failed = true })
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = arrayOf(0f to Color.Transparent, .42f to Color.Transparent, 1f to Color.Black.copy(alpha = .64f)))))
            if (!panUrl.isNullOrBlank()) {
                PanLinkBadge(
                    url = panUrl,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    style = PanLinkBadgeStyle.OnMedia,
                )
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
                Text("S${(ep.seasonNumber ?: season).toString().padStart(2, '0')}E${(ep.episodeNumber ?: 0).toString().padStart(2, '0')}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, lineHeight = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(ep.runtime?.takeIf { it > 0 }?.let { "${it}分钟" }.orEmpty(), color = Color.White, fontSize = 9.sp, lineHeight = 13.sp)
                    Text(ep.airDate.orEmpty(), color = Color.White, fontSize = 9.sp, lineHeight = 13.sp)
                }
            }
        }
        Text(ep.name?.takeIf(String::isNotBlank) ?: "第${ep.episodeNumber ?: 0}集", color = Color.White, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text(ep.overview.orEmpty(), color = Color.White.copy(alpha = .58f), fontSize = 10.5.sp, lineHeight = 13.sp,
            maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun Style2BodyPersonCard(person: Style2BodyPerson, upFocusRequester: FocusRequester? = null, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    Column(Modifier.width(86.dp).then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier).tvUpFocus(upFocusRequester).clickable(onClick = onClick)) {
        Box(Modifier.size(86.dp, 116.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .08f))
            .border(1.dp, Color.White.copy(alpha = .06f), RoundedCornerShape(12.dp)), Alignment.Center) {
            Text(person.name.take(2), color = Color(0xFF8A99A8), fontSize = 20.sp)
            if (!person.profile.isNullOrBlank()) AsyncImage(model = rememberPicModel(TmdbApi.getImageUrl(person.profile, "w185")),
                contentDescription = person.name, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        }
        Text(person.name, color = Color.White.copy(alpha = .95f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(person.subtitle.ifBlank { " " }, color = Color.White.copy(alpha = .55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        Text(person.role, color = Color.White.copy(alpha = .4f), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Style2BodyGuideCard(item: JSONObject) {
    val severity = item.optString("severity")
    val tone = when (severity) { "severe" -> Color(0xFFEF4148); "moderate" -> Color(0xFFE0A316); "mild" -> Color(0xFF43B85A); else -> Color(0xFF8E9BA7) }
    val votes = item.optLong("votes", -1)
    val total = item.optLong("totalVotes", -1)
    val summary = style2GuideSeverities[severity].orEmpty() + if (votes >= 0 && total > 0 && votes <= total) " · $votes/$total" else ""
    Box(Modifier.widthIn(min = 168.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .07f))
        .border(1.dp, Color.White.copy(alpha = .07f), RoundedCornerShape(12.dp))) {
        Box(Modifier.align(Alignment.CenterStart).padding(start = 14.dp).width(4.dp).height(34.dp).clip(RoundedCornerShape(3.dp)).background(tone))
        Column(Modifier.padding(start = 28.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) {
            Text(style2GuideCategories[item.optString("category")].orEmpty(), color = Color.White.copy(alpha = .95f), fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Text(summary, color = Color.White.copy(alpha = .58f), fontSize = 12.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun Style2BodyTrailerCard(trailer: ImdbTrailer, fallback: String?, width: Dp, onClick: () -> Unit) {
    val thumbnail = imdbThumbnailUrl(trailer.thumbnailUrl)
    var coverFailed by remember(thumbnail) { mutableStateOf(false) }
    var fallbackFailed by remember(fallback) { mutableStateOf(false) }
    val duration = trailer.durationSeconds?.takeIf { it > 0 }?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" } ?: "IMDb"
    Box(Modifier.width(width).aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .08f))
        .border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(16.dp)).clickable(onClick = onClick)) {
        if (!fallback.isNullOrBlank() && !fallbackFailed) AsyncImage(model = rememberPicModel(TmdbApi.getImageUrl(fallback, "w500")),
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { fallbackFailed = true })
        if (thumbnail != null && !coverFailed) AsyncImage(model = rememberPicModel(thumbnail), contentDescription = trailer.title,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { coverFailed = true })
        if ((fallback.isNullOrBlank() || fallbackFailed) && (thumbnail == null || coverFailed))
            Text("暂无封面", color = Color.White.copy(alpha = .6f), fontSize = 11.sp, modifier = Modifier.padding(start = 12.dp, top = 8.dp))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .2f)))
        Box(Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = .35f)).border(1.dp, Color.White.copy(alpha = .25f), CircleShape), Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .85f)))).padding(start = 12.dp, end = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text(trailer.title.ifBlank { "IMDb 预告片" }, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(duration, color = Color.White.copy(alpha = .8f), fontSize = 10.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = .45f)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun Style2BodyStudioBrand(studio: Style2BodyStudio, side: Dp) {
    Box(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 28.dp), Alignment.Center) {
        if (studio.id == 1024 || studio.name.contains("prime video", true) || studio.name.contains("amazon", true)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("prime video", color = Color(0xFF00A8E1), fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                androidx.compose.foundation.Canvas(Modifier.width(74.dp).height(14.dp)) {
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * .12f, size.height * .20f)
                        cubicTo(size.width * .34f, size.height * .85f, size.width * .66f, size.height * .85f, size.width * .86f, size.height * .25f)
                    }
                    drawPath(path, Color(0xFF00A8E1), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    val arrow = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * .80f, size.height * .15f); lineTo(size.width * .89f, size.height * .225f); lineTo(size.width * .84f, size.height * .60f)
                    }
                    drawPath(arrow, Color(0xFF00A8E1), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
        } else if (!studio.logo.isNullOrBlank()) {
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .06f)).border(1.dp, Color.White.copy(alpha = .06f), RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 10.dp)) {
                AsyncImage(model = rememberPicModel(TmdbApi.getImageUrl(studio.logo, "w300")), contentDescription = studio.name,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White.copy(alpha = .85f)), contentScale = ContentScale.Fit, modifier = Modifier.widthIn(max = 140.dp).height(28.dp))
            }
        } else Text(studio.name.uppercase(), color = Color.White.copy(alpha = .5f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
    }
}

@Composable
private fun Style2BodySimilarCard(item: TmdbItem, landscape: Boolean, width: Dp, onClick: () -> Unit) {
    val art: @Composable () -> Unit = {
        Box((if (landscape) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.size(104.dp, 156.dp))
            .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .08f)).border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(12.dp))) {
            AsyncImage(model = rememberPicModel(TmdbApi.getImageUrl(if (landscape) item.backdropPath ?: item.posterPath else item.posterPath, if (landscape) "w780" else "w342")),
                contentDescription = item.displayTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
    val info: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(item.displayTitle, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.date?.take(4).orEmpty(), color = Color.White.copy(alpha = .5f), fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
            val score = item.voteAverage ?: 0.0
            val filled = (score / 2).roundToInt()
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(5) { index -> Icon(Icons.Rounded.Star, null, tint = if (index < filled) Color(0xFFFACC15) else Color.White.copy(alpha = .25f), modifier = Modifier.size(12.dp)) }
                Text(if (score > 0) String.format(java.util.Locale.ROOT, "%.1f", score) else "N/A", color = Color(0xFFFACC15), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
            }
            Text(item.overview?.takeIf(String::isNotBlank) ?: "点击查看该作品的完整 TMDB 详情、剧集与预告片。", color = Color.White.copy(alpha = .55f), fontSize = 12.sp, lineHeight = 18.24.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (landscape) Column(Modifier.width(width).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(10.dp)) { art(); info(Modifier.fillMaxWidth()) }
    else Row(Modifier.width(width).clickable(onClick = onClick), horizontalArrangement = Arrangement.spacedBy(14.dp)) { art(); info(Modifier.weight(1f).padding(vertical = 2.dp)) }
}

private fun style2JsonText(item: JSONObject?, key: String): String? = item?.takeUnless { it.isNull(key) }?.optString(key)?.trim()?.takeIf { it.isNotBlank() }

private fun style2Items(array: JSONArray): List<TmdbItem> = buildList {
    for (i in 0 until array.length()) array.optJSONObject(i)?.let { add(TmdbItem.fromJson(it)) }
}

private fun style2People(media: JSONObject?, state: TmdbDetailUiState, isMovie: Boolean): List<Style2BodyPerson> {
    val result = ArrayList<Style2BodyPerson>()
    val seen = HashSet<Int>()
    fun add(id: Int, name: String, subtitle: String?, role: String, profile: String?) {
        if (id > 0 && seen.add(id)) result += Style2BodyPerson(id, name, subtitle.orEmpty(), role, profile)
    }
    val aggregate = if (!isMovie) media?.optJSONObject("aggregate_credits")?.optJSONArray("cast") else null
    val cast = aggregate?.takeIf { it.length() > 0 } ?: media?.optJSONObject("credits")?.optJSONArray("cast")
    if (cast != null) {
        for (i in 0 until minOf(18, cast.length())) {
            val p = cast.optJSONObject(i) ?: continue
            add(p.optInt("id"), p.optString("name"), if (cast === aggregate) style2JsonText(p.optJSONArray("roles")?.optJSONObject(0), "character") else style2JsonText(p, "character"), "演员", style2JsonText(p, "profile_path"))
        }
    } else state.credits?.cast.orEmpty().take(18).forEach { add(it.id, it.name, it.character, "演员", it.profilePath) }
    if (!isMovie) media?.optJSONArray("created_by")?.let { creators ->
        for (i in 0 until minOf(3, creators.length())) {
            val p = creators.optJSONObject(i) ?: continue
            add(p.optInt("id"), p.optString("name"), "Creator", "主创", style2JsonText(p, "profile_path"))
        }
    }
    val jobs = mapOf("Director" to "导演", "Writer" to "编剧", "Screenplay" to "编剧")
    val crew = media?.optJSONObject("credits")?.optJSONArray("crew")
    if (crew != null) {
        var added = 0
        for (i in 0 until crew.length()) {
            val p = crew.optJSONObject(i) ?: continue
            val job = p.optString("job")
            if (job !in jobs) continue
            if (added++ >= 4) break
            add(p.optInt("id"), p.optString("name"), job, jobs.getValue(job), style2JsonText(p, "profile_path"))
        }
    } else state.credits?.crew.orEmpty().filter { it.job in jobs }.take(4).forEach { add(it.id, it.name, it.job, jobs[it.job].orEmpty(), it.profilePath) }
    return result
}

private fun style2Studio(media: JSONObject?, state: TmdbDetailUiState): Style2BodyStudio? {
    val raw = media?.optJSONArray("networks")?.optJSONObject(0) ?: media?.optJSONArray("production_companies")?.optJSONObject(0)
    if (raw != null) return Style2BodyStudio(raw.optInt("id"), raw.optString("name"), style2JsonText(raw, "logo_path"))
    val fallback = (state.movie?.productionCompanies ?: state.tv?.productionCompanies)?.firstOrNull() ?: return null
    return Style2BodyStudio(fallback.id, fallback.name, fallback.logoPath)
}

private fun certificationText(media: JSONObject, isMovie: Boolean): String {
    val countries = if (isMovie) listOf("US") else listOf("US", "GB")
    if (isMovie) {
        val regions = media.optJSONObject("release_dates")?.optJSONArray("results") ?: return ""
        for (country in countries) for (i in 0 until regions.length()) {
            val region = regions.optJSONObject(i) ?: continue
            if (region.optString("iso_3166_1") != country) continue
            val dates = region.optJSONArray("release_dates") ?: continue
            for (j in 0 until dates.length()) { val value = dates.optJSONObject(j)?.optString("certification")?.trim().orEmpty(); if (value.isNotEmpty()) return value }
        }
    } else {
        val results = media.optJSONObject("content_ratings")?.optJSONArray("results") ?: return ""
        for (country in countries) for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (item.optString("iso_3166_1") == country && item.optString("rating").isNotBlank()) return item.optString("rating").trim()
        }
        for (i in 0 until results.length()) results.optJSONObject(i)?.optString("rating")?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    }
    return ""
}

internal fun imdbThumbnailUrl(raw: String?): String? {
    if (raw == null) return null
    val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return null
    val hosts = setOf("m.media-amazon.com", "images-na.ssl-images-amazon.com", "ia.media-imdb.com")
    return raw.takeIf { uri.scheme == "https" && uri.host in hosts && uri.rawFragment == null }
}
