package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import com.github.tvbox.osc.mobile.ext.comic.ComicFullscreen
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicReaderMode
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.ReadingDownload
import com.github.tvbox.osc.mobile.reading.ui.DownloadCenterScreen
import com.github.tvbox.osc.mobile.reading.ui.ReaderAction
import com.github.tvbox.osc.mobile.reading.ui.ReaderChoice
import com.github.tvbox.osc.mobile.reading.ui.ReaderControls
import com.github.tvbox.osc.mobile.reading.ui.ReaderSheet
import com.github.tvbox.osc.mobile.reading.ui.ReaderTheme
import com.github.tvbox.osc.mobile.reading.ui.ReadingTocDrawer
import com.github.tvbox.osc.mobile.reading.ui.TocEntry
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 阅读器：条漫纵向连续滚动 / 页漫左右翻页，双指缩放，点画面切换控件。
 *
 * 加载慢的处理：
 * 1. 章节图片列表带内存缓存（[ComicRepository]），退出去再进来不重复请求；
 * 2. 按设置预加载当前页之后的图片；
 * 3. 顺手预热下一话的图片列表，点「下一话」不用再等一次接口。
 *
 * 底部提供跳页、上下话、目录、模式切换、预加载设置与下载管理。
 */
@Composable
internal fun ComicReaderScreen(
    source: ComicSource?,
    detail: ComicDetail,
    initialChapterIndex: Int,
    initialPage: Int,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val chapterCount = detail.chapters.size
    var chapterIndex by rememberSaveable(detail.item.id) {
        mutableIntStateOf(initialChapterIndex.coerceIn(0, (chapterCount - 1).coerceAtLeast(0)))
    }
    var jump by remember { mutableIntStateOf(0) }
    var pages by remember(detail.item.id, chapterIndex) { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember(detail.item.id, chapterIndex) { mutableStateOf(true) }
    var error by remember(detail.item.id) { mutableStateOf<String?>(null) }
    var reload by remember(detail.item.id) { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(ComicStore.readerMode()) }
    var preload by remember { mutableIntStateOf(ComicStore.preloadCount()) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var tocOpen by remember { mutableStateOf(false) }
    var settingOpen by remember { mutableStateOf(false) }
    var shownPage by rememberSaveable(detail.item.id) { mutableIntStateOf(initialPage.coerceAtLeast(0)) }
    var onShelf by remember(detail.item.id) {
        mutableStateOf(ComicStore.onShelf(detail.item.sourceKey, detail.item.id))
    }
    var manageOpen by remember { mutableStateOf(false) }
    var autoAt by remember(detail.item.id) { mutableLongStateOf(0L) }

    val chapter = detail.chapters.getOrNull(chapterIndex)
    val playbackSource = source?.key ?: detail.item.sourceKey
    DisposableEffect(playbackSource, detail.item.id, chapter?.id) {
        onDispose {
            chapter?.let { ReadingPushes.bridge?.closed(playbackSource, detail.item.id, it.id) }
        }
    }

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    DisposableEffect(Unit) {
        ComicFullscreen.active = true
        onDispose { ComicFullscreen.active = false }
    }

    LaunchedEffect(chapterIndex, reload) {
        val current = detail.chapters.getOrNull(chapterIndex)
        val src = source
        if (current == null || src == null) {
            error = "章节或源不可用"
            loading = false
            return@LaunchedEffect
        }
        error = null
        // 命中缓存直接出图，不闪加载态
        val local = withContext(Dispatchers.IO) {
            runCatching {
                ReadingDownload.localPages(
                    context, ReadingDownload.storageName(detail.item.name, src.key),
                    ReadingDownload.storageName(current.name, current.id),
                )
            }.getOrNull()
        }
        if (local != null) {
            pages = local
            loading = false
            if (local.isNotEmpty()) ReadingPushes.bridge?.opened(src.key, detail.item.id, current.id, 0)
            return@LaunchedEffect
        }
        val cached = ComicRepository.cachedPages(src, current.id)
        if (cached != null && cached.isNotEmpty()) {
            pages = cached
            loading = false
        } else {
            pages = emptyList()
            loading = true
        }
        runCatching { ComicRepository.chapterPages(src, current.id) }
            .onSuccess { list ->
                pages = list
                if (list.isEmpty()) {
                    error = "这一话没有返回图片"
                } else {
                    ReadingPushes.bridge?.opened(src.key, detail.item.id, current.id, 0)
                }
            }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "图片列表加载失败" }
        loading = false
    }

    // 预热下一话的图片列表
    LaunchedEffect(chapterIndex, pages) {
        val src = source ?: return@LaunchedEffect
        val next = detail.chapters.getOrNull(chapterIndex + 1) ?: return@LaunchedEffect
        if (pages.isEmpty()) return@LaunchedEffect
        ComicRepository.prefetch(src, next.id)
    }

    // 只预取视口后面的几页，长章节不会一次性排队数百个请求。
    LaunchedEffect(pages, preload, shownPage) {
        if (preload <= 0 || pages.isEmpty()) return@LaunchedEffect
        val widthPx = context.resources.displayMetrics.widthPixels
        val loader = context.imageLoader
        val first = (shownPage + 1).coerceAtMost(pages.size)
        pages.subList(first, (first + preload).coerceAtMost(pages.size)).forEach { url ->
            launch {
                loader.execute(ImageRequest.Builder(context).data(url).size(widthPx).build())
            }
        }
    }

    LaunchedEffect(chapterIndex, pages) { zoomed = false }

    val saveProgress: (Int) -> Unit = { page ->
        shownPage = page
        val current = detail.chapters.getOrNull(chapterIndex)
        if (current != null) {
            ComicStore.saveProgress(detail.item, current.id, current.name, chapterIndex, page)
            val permille = if (pages.isEmpty()) 0 else ((page + 1) * 1000 / pages.size).coerceIn(0, 1000)
            ReadingPushes.bridge?.progress(
                source?.key ?: detail.item.sourceKey,
                detail.item.id, current.id, permille, false,
            )
        }
    }

    fun goChapter(delta: Int) {
        val next = chapterIndex + delta
        if (next in detail.chapters.indices) {
            chapterIndex = next
            shownPage = 0
            zoomed = false
        }
    }

    /** 滑到本话末尾：还有下一话就直接续上，没有了提示一句（1.2 秒内只触发一次，防连跳） */
    fun autoNext() {
        val now = System.currentTimeMillis()
        if (now - autoAt < 1200) return
        autoAt = now
        if (chapterIndex < chapterCount - 1) {
            val current = detail.chapters.getOrNull(chapterIndex)
            if (current != null) {
                ReadingPushes.bridge?.progress(
                    source?.key ?: detail.item.sourceKey,
                    detail.item.id, current.id, 1000, true,
                )
            }
            goChapter(1)
        } else {
            android.widget.Toast.makeText(context, "已经是最新一话，没有更新内容", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun downloadChapter() {
        val current = chapter ?: return
        if (pages.isEmpty()) {
            android.widget.Toast.makeText(context, "图片还没加载好", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val src = source
        if (src == null) {
            android.widget.Toast.makeText(context, "找不到这个漫画源", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        DownloadCenter.enqueue(
            kind = DownloadKind.Comic,
            sourceKey = src.key,
            bookName = detail.item.name,
            chapters = listOf(current.name to current.id),
        )
        android.widget.Toast.makeText(context, "本话已加入下载队列，在「下载」里看进度", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun changeMode(selected: ComicReaderMode) {
        mode = selected
        ComicStore.setReaderMode(selected)
        zoomed = false
    }
    val webtoon = mode == ComicReaderMode.Webtoon
    val accent = Color(0xFFFFBD81)
    ReaderTheme(Color(0xFF101115), Color(0xFFF4F4F6), accent) {
        Box(Modifier.fillMaxSize().background(Color(0xFF090A0D))
            .pointerInput(Unit) { detectTapGestures { chrome = !chrome } }) {
            val next = chapterIndex < chapterCount - 1
            key(chapterIndex, mode, jump) {
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                    }
                    error != null -> ComicError(error.orEmpty(), Modifier.align(Alignment.Center), onRetry = { reload++ })
                    pages.isEmpty() -> ComicEmpty("这一话没有图片", Modifier.align(Alignment.Center))
                    webtoon -> WebtoonReader(
                        pages, shownPage, saveProgress, next, ::autoNext,
                        onUserScroll = { chrome = false }, onTap = { chrome = !chrome },
                    )
                    else -> PagedReader(
                        pages, shownPage, saveProgress, onZoom = { zoomed = it },
                        userScrollEnabled = !zoomed, hasNext = next, onReachEnd = ::autoNext,
                        onUserScroll = { chrome = false }, onTap = { chrome = !chrome },
                    )
                }
            }
            if (!chrome && !zoomed && pages.isNotEmpty()) {
                Text("${shownPage + 1} / ${pages.size}", color = Color.White, fontSize = 11.sp, lineHeight = 16.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(12.dp)
                        .background(Color.Black.copy(alpha = .58f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp))
            }
            ReaderControls(
                visible = chrome && !manageOpen, title = detail.item.name, subtitle = chapter?.name.orEmpty(),
                chapterIndex = chapterIndex, chapterCount = chapterCount, unit = "话", onShelf = onShelf,
                onBack = onBack, onBookmark = {
                    onShelf = ComicStore.toggleShelf(detail.item)
                    android.widget.Toast.makeText(context, if (onShelf) "已加入书架" else "已移出书架",
                        android.widget.Toast.LENGTH_SHORT).show()
                },
                onDownload = ::downloadChapter, onChapter = ::goChapter,
                progress = { shownPage.toFloat() / pages.lastIndex.coerceAtLeast(1) }, canSeek = pages.size > 1,
                progressText = { if (pages.isEmpty()) "—" else "${(it * pages.lastIndex).roundToInt() + 1} / ${pages.size}" },
                onSeek = {
                    shownPage = (it * pages.lastIndex).roundToInt()
                    zoomed = false
                    jump++
                },
            ) {
                ReaderAction(Icons.AutoMirrored.Outlined.Toc, "目录") { tocOpen = true }
                ReaderAction(if (webtoon) Icons.Outlined.ViewCarousel else Icons.Outlined.ViewDay,
                    if (webtoon) "切换页漫" else "切换条漫") {
                    changeMode(if (webtoon) ComicReaderMode.Paged else ComicReaderMode.Webtoon)
                }
                ReaderAction(Icons.Outlined.Tune, "设置") { settingOpen = true }
                ReaderAction(Icons.Outlined.FolderOpen, "下载管理") { manageOpen = true }
            }
        }
        if (tocOpen) {
            ReadingTocDrawer(
                title = "目录",
                entries = detail.chapters.mapIndexed { index, chapter -> TocEntry(chapter.name, index.toString()) },
                activeIndex = chapterIndex,
                bottomPadding = 12.dp,
                onDismiss = { tocOpen = false },
                onPick = { index ->
                    tocOpen = false
                    if (index != chapterIndex) goChapter(index - chapterIndex)
                },
            )
        }
        if (settingOpen) {
            ReaderSheet("阅读设置", { settingOpen = false }) {
                Text("翻页方式", fontSize = 15.sp)
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderChoice("条漫 · 上下滑", webtoon) { changeMode(ComicReaderMode.Webtoon) }
                    ReaderChoice("页漫 · 左右翻", !webtoon) { changeMode(ComicReaderMode.Paged) }
                }
                Text("预加载页数", fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComicStore.PRELOAD_OPTIONS.forEach { value ->
                        ReaderChoice(if (value == 0) "关闭" else "$value", preload == value) {
                            preload = value
                            ComicStore.setPreloadCount(value)
                        }
                    }
                }
                Text("双击放大或还原，双指捏合调整大小。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
    }
    if (manageOpen) {
        BackHandler { manageOpen = false }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            DownloadCenterScreen(bottomPadding = 12.dp, onBack = { manageOpen = false })
        }
    }
}

/** 条漫：一列图片，滑到底自动进下一话（没有下一话就提示一句） */
@Composable
private fun WebtoonReader(
    pages: List<String>,
    targetPage: Int,
    onPage: (Int) -> Unit,
    hasNext: Boolean,
    onReachEnd: () -> Unit,
    onUserScroll: () -> Unit,
    onTap: () -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = targetPage.coerceIn(pages.indices))
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(pages) {
        snapshotFlow { listState.firstVisibleItemIndex.coerceAtMost(pages.lastIndex) }
            .distinctUntilChanged().collect { page -> onPage(page) }
    }
    LaunchedEffect(pages) {
        var manual = false
        snapshotFlow { Triple(dragged, listState.isScrollInProgress, listState.canScrollForward) }
            .collect { (drag, moving, canForward) ->
                if (drag) {
                    manual = true
                    onUserScroll()
                }
                if (manual && !canForward && listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index == pages.size) {
                    manual = false
                    onReachEnd()
                }
                if (!moving && !drag) manual = false
            }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LazyColumn(state = listState, modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            itemsIndexed(pages, key = { index, url -> "$index-$url" }) { _, url ->
                ZoomableImage(
                    url = url,
                    onTap = onTap,
                    modifier = Modifier.fillMaxWidth(),
                    imageModifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.FillWidth,
                )
            }
            item(key = "chapter_end") {
                ChapterEndFooter(hasNext = hasNext, onNext = onReachEnd)
            }
        }
    }
}

/** 本话末尾提示条（条漫用） */
@Composable
private fun ChapterEndFooter(hasNext: Boolean, onNext: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(enabled = hasNext, onClick = onNext).padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (hasNext) "继续阅读下一话" else "已经是最新一话，没有更新内容",
            color = Color(0x99FFFFFF),
            fontSize = 12.sp,
        )
    }
}

/** 页漫：一屏一页，放大后禁用翻页；翻过最后一页自动进下一话 */
@Composable
private fun PagedReader(
    pages: List<String>,
    targetPage: Int,
    onPage: (Int) -> Unit,
    onZoom: (Boolean) -> Unit,
    userScrollEnabled: Boolean,
    hasNext: Boolean,
    onReachEnd: () -> Unit,
    onUserScroll: () -> Unit,
    onTap: () -> Unit,
) {
    // 末尾多一页「本话结束」，翻过去就等于滑到底
    val pageCount = pages.size + if (hasNext) 1 else 0
    val pagerState = rememberPagerState(initialPage = targetPage.coerceIn(pages.indices), pageCount = { pageCount })
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.distinctUntilChanged().collect { moving ->
            if (moving) onUserScroll()
        }
    }
    LaunchedEffect(pages) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { page ->
            if (page < pages.size) onPage(page) else onReachEnd()
        }
    }
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = userScrollEnabled,
        beyondViewportPageCount = 2,
    ) { index ->
        if (index < pages.size) {
            ZoomableImage(
                url = pages[index],
                onTap = onTap,
                modifier = Modifier.fillMaxSize(),
                imageModifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                onZoomChanged = onZoom,
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (hasNext) "正在进入下一话…" else "已经是最新一话，没有更新内容",
                    color = Color(0x99FFFFFF),
                    fontSize = 13.sp,
                )
            }
        }
    }
}

/**
 * 可缩放图片：只吞双指手势（单指留给列表/翻页），放大后单指拖动改为平移。
 * 解码宽度按屏宽下发（和 ui/image/Pic.kt 一样的单参 size 用法），避免按原图全尺寸解码。
 */
@Composable
private fun ZoomableImage(
    url: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    imageModifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
    onZoomChanged: (Boolean) -> Unit = {},
) {
    var scale by remember(url) { mutableStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    val context = LocalContext.current
    val widthPx = context.resources.displayMetrics.widthPixels
    var attempt by remember(url) { mutableIntStateOf(0) }
    var loaded by remember(url, attempt) { mutableStateOf(false) }
    var failed by remember(url, attempt) { mutableStateOf(false) }

    fun transform(focus: Offset, pan: Offset, next: Float, width: Int, height: Int) {
        val center = Offset(width * .5f, height * .5f)
        val position = (offset - focus + center) * (next / scale) + focus - center + pan
        val limit = center * (next - 1f)
        offset = Offset(position.x.coerceIn(-limit.x, limit.x), position.y.coerceIn(-limit.y, limit.y))
        scale = next
        onZoomChanged(next > 1.001f)
    }
    Box(
        modifier.clipToBounds()
            .pointerInput(url) {
                detectTapGestures(onTap = { onTap() }, onDoubleTap = { focus ->
                    transform(focus, Offset.Zero, if (scale > 1.001f) 1f else 2.25f, size.width, size.height)
                })
            }
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val pan = event.calculatePan()
                        if (event.changes.size >= 2 || (scale > 1.001f && pan.getDistance() > 0f)) {
                            val focus = event.calculateCentroid(useCurrent = false)
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            if (focus.x.isFinite() && focus.y.isFinite()) transform(focus, pan, next, size.width, size.height)
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        // 未解码时保留占位高度，避免列表把未加载的整话测量成零高度。
        if (!loaded) {
            Box(
                imageModifier.then(if (contentScale == ContentScale.FillWidth) Modifier.height(280.dp) else Modifier)
                    .clickable(enabled = failed) { attempt++ },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (failed) "加载失败，轻点重试" else "正在加载画页…", color = Color.Gray)
            }
        }
        androidx.compose.runtime.key(url, attempt) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(url).size(widthPx).build(),
                contentDescription = null,
                modifier = imageModifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
                contentScale = contentScale,
                onSuccess = { loaded = true },
                onError = { failed = true },
            )
        }
    }
}
