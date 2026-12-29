package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import coil3.imageLoader
import coil3.request.ImageRequest
import com.github.tvbox.osc.mobile.ext.comic.ComicFullscreen
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicReaderMode
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.ext.comic.data.site.TvBoxApiSite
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

private val LocalChapterHeaders = compositionLocalOf<Map<String, String>> { emptyMap() }

/**
 * 哔哩哔哩漫画 × Mihon 级沉浸阅读器：
 * - 纯粹深黑画幅 + 珊瑚粉高定阅读主题
 * - 条漫（支持横屏居中舒适画幅 / 全宽切换）与页漫（支持横屏双页并排还原跨页分镜！）
 * - 双击缩放 / 双指捏合无级缩放与平移、预取加速、精致画页加载态与重试卡
 */
@Composable
internal fun ComicReaderScreen(
    source: ComicSource?,
    detail: ComicDetail,
    initialChapterIndex: Int,
    initialPage: Int,
    onBack: () -> Unit,
    onChapterChanged: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val chapterCount = detail.chapters.size
    var chapterIndex by rememberSaveable(detail.item.id) {
        mutableIntStateOf(initialChapterIndex.coerceIn(0, (chapterCount - 1).coerceAtLeast(0)))
    }
    LaunchedEffect(chapterIndex) { onChapterChanged(chapterIndex) }
    var jump by remember { mutableIntStateOf(0) }
    var pages by remember(detail.item.id, chapterIndex) { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember(detail.item.id, chapterIndex) { mutableStateOf(true) }
    var error by remember(detail.item.id) { mutableStateOf<String?>(null) }
    var reload by remember(detail.item.id) { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(ComicStore.readerMode()) }
    var preload by remember { mutableIntStateOf(ComicStore.preloadCount()) }
    var landscapeDual by remember { mutableStateOf(ComicStore.landscapeDualPage()) }
    var webtoonCentered by remember { mutableStateOf(ComicStore.webtoonCentered()) }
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
        val local = withContext(Dispatchers.IO) {
            runCatching {
                ReadingDownload.localPages(
                    context,
                    ReadingDownload.storageName(detail.item.name, src.key),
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

    // 预取视口后续几页
    val chapterHeaders = remember(source, chapter, pages) {
        LinkedHashMap<String, String>().apply {
            fun putAll(values: Map<String, String>?) {
                values?.forEach { (name, value) ->
                    if (name.isBlank() || value.isBlank()) return@forEach
                    keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let(::remove)
                    put(name, value)
                }
            }
            putAll(source?.header)
            if (source != null && chapter != null) putAll(ComicRepository.cachedHeaders(source, chapter.id))
            putAll(source?.episodeBook?.headers(chapter?.id.orEmpty()))
        }
    }
    LaunchedEffect(pages, preload, shownPage, chapterHeaders) {
        if (preload <= 0 || pages.isEmpty()) return@LaunchedEffect
        val widthPx = context.resources.displayMetrics.widthPixels
        val loader = context.imageLoader
        val first = (shownPage + 1).coerceAtMost(pages.size)
        pages.subList(first, (first + preload).coerceAtMost(pages.size)).forEach { url ->
            launch {
                val (cleanUrl, merged) = TvBoxApiSite.splitPageUrlAndHeaders(url, chapterHeaders)
                val headers = merged.takeIf { it.isNotEmpty() }?.let { values ->
                    NetworkHeaders.Builder().apply { values.forEach { (name, value) -> set(name, value) } }.build()
                }
                loader.execute(ImageRequest.Builder(context).data(cleanUrl).size(widthPx).apply { headers?.let { httpHeaders(it) } }.build())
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
            android.widget.Toast.makeText(context, "已经是最新一话了", android.widget.Toast.LENGTH_SHORT).show()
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
        android.widget.Toast.makeText(context, "本话已加入下载队列", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun changeMode(selected: ComicReaderMode) {
        mode = selected
        ComicStore.setReaderMode(selected)
        zoomed = false
    }

    val webtoon = mode == ComicReaderMode.Webtoon
    val accent = Color(0xFFFF859D)

    ReaderTheme(Color(0xFF0E1016), Color(0xFFF3F4F8), accent) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF07080B))
                .pointerInput(Unit) { detectTapGestures { chrome = !chrome } },
        ) {
            val useDualSpread = !webtoon && landscapeDual && maxWidth > maxHeight && maxWidth >= 560.dp
            val next = chapterIndex < chapterCount - 1
            val nextChapterTitle = if (next) detail.chapters[chapterIndex + 1].name else ""

            CompositionLocalProvider(LocalChapterHeaders provides chapterHeaders) {
                key(chapterIndex, mode, useDualSpread, jump) {
                    when {
                        loading -> Column(
                            Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 2.4.dp, color = accent)
                            Spacer(Modifier.height(12.dp))
                            Text("正在加载高清画页…", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                        }
                        error != null -> ComicError(error.orEmpty(), Modifier.align(Alignment.Center), onRetry = { reload++ })
                        pages.isEmpty() -> ComicEmpty("这一话没有图片", Modifier.align(Alignment.Center))
                        webtoon -> WebtoonReader(
                            pages = pages,
                            targetPage = shownPage,
                            centered = webtoonCentered,
                            accent = accent,
                            nextTitle = nextChapterTitle,
                            onPage = saveProgress,
                            hasNext = next,
                            onReachEnd = ::autoNext,
                            onUserScroll = { chrome = false },
                            onTap = { chrome = !chrome },
                        )
                        else -> PagedReader(
                            pages = pages,
                            targetPage = shownPage,
                            dualSpread = useDualSpread,
                            accent = accent,
                            nextTitle = nextChapterTitle,
                            onPage = saveProgress,
                            onZoom = { zoomed = it },
                            userScrollEnabled = !zoomed,
                            hasNext = next,
                            onReachEnd = ::autoNext,
                            onUserScroll = { chrome = false },
                            onTap = { chrome = !chrome },
                        )
                    }
                }
            }

            // 隐藏工具栏时的低干扰角标胶囊
            if (!chrome && !zoomed && pages.isNotEmpty()) {
                val chapterLabel = chapter?.name.orEmpty().take(12)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .safeDrawingPadding()
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xB80E1016))
                        .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (chapterLabel.isNotBlank()) {
                        Text(
                            text = chapterLabel,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${shownPage + 1} / ${pages.size}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            ReaderControls(
                visible = chrome && !manageOpen,
                title = detail.item.name,
                subtitle = chapter?.name.orEmpty(),
                chapterIndex = chapterIndex,
                chapterCount = chapterCount,
                unit = "话",
                onShelf = onShelf,
                onBack = onBack,
                onBookmark = {
                    onShelf = ComicStore.toggleShelf(detail.item)
                    android.widget.Toast.makeText(
                        context,
                        if (onShelf) "已加入追漫书架" else "已取消追漫",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
                onDownload = ::downloadChapter,
                onChapter = ::goChapter,
                progress = { shownPage.toFloat() / pages.lastIndex.coerceAtLeast(1) },
                canSeek = pages.size > 1,
                progressText = {
                    if (pages.isEmpty()) "—" else "${(it * pages.lastIndex).roundToInt() + 1} / ${pages.size}"
                },
                onSeek = {
                    shownPage = (it * pages.lastIndex).roundToInt()
                    zoomed = false
                    jump++
                },
            ) {
                ReaderAction(Icons.AutoMirrored.Outlined.Toc, "目录") { tocOpen = true }
                ReaderAction(
                    icon = if (webtoon) Icons.Outlined.ViewCarousel else Icons.Outlined.ViewDay,
                    label = if (webtoon) "页漫模式" else "条漫模式",
                ) {
                    changeMode(if (webtoon) ComicReaderMode.Paged else ComicReaderMode.Webtoon)
                }
                ReaderAction(Icons.Outlined.Tune, "阅读设置") { settingOpen = true }
                ReaderAction(Icons.Outlined.FolderOpen, "离线缓存") { manageOpen = true }
            }
        }

        if (tocOpen) {
            ReadingTocDrawer(
                title = detail.item.name.ifBlank { "目录" },
                entries = detail.chapters.mapIndexed { index, ch -> TocEntry(ch.name, index.toString()) },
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
            val scheme = MaterialTheme.colorScheme
            ReaderSheet("漫画阅读设置", { settingOpen = false }) {
                Text("浏览方式", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderChoice("条漫 · 上下滑", webtoon) { changeMode(ComicReaderMode.Webtoon) }
                    ReaderChoice("页漫 · 左右翻", !webtoon) { changeMode(ComicReaderMode.Paged) }
                }

                // 横屏体验专属开关
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceVariant)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (webtoon) "横屏居中舒适画幅" else "横屏双页并排",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = if (webtoon) "限制宽屏最大宽度，减少长条漫上下拉伸" else "宽屏/平板横放时左右并排展示双页分镜",
                            fontSize = 11.5.sp,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Switch(
                        checked = if (webtoon) webtoonCentered else landscapeDual,
                        onCheckedChange = { checked ->
                            if (webtoon) {
                                webtoonCentered = checked
                                ComicStore.setWebtoonCentered(checked)
                            } else {
                                landscapeDual = checked
                                ComicStore.setLandscapeDualPage(checked)
                                zoomed = false
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = accent),
                    )
                }

                Spacer(Modifier.height(16.dp))
                Text("图片预加载页数", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComicStore.PRELOAD_OPTIONS.forEach { value ->
                        ReaderChoice(if (value == 0) "关闭" else "$value 页", preload == value) {
                            preload = value
                            ComicStore.setPreloadCount(value)
                        }
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "手势提示：单击画面显隐菜单，双击快速放大/还原，双指捏合支持最高 5× 缩放并拖动细看画格。",
                        color = scheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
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

/** 条漫：一列高清长图，滑到底自动进入下一话 */
@Composable
private fun WebtoonReader(
    pages: List<String>,
    targetPage: Int,
    centered: Boolean,
    accent: Color,
    nextTitle: String,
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
        val listMod = if (centered) Modifier.widthIn(max = 820.dp).fillMaxSize() else Modifier.fillMaxSize()
        LazyColumn(state = listState, modifier = listMod) {
            itemsIndexed(pages, key = { index, url -> "$index-$url" }) { index, url ->
                ZoomableImage(
                    url = url,
                    pageNumber = index + 1,
                    accent = accent,
                    onTap = onTap,
                    modifier = Modifier.fillMaxWidth(),
                    imageModifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.FillWidth,
                )
            }
            item(key = "chapter_end") {
                ChapterEndFooter(hasNext = hasNext, nextTitle = nextTitle, accent = accent, onNext = onReachEnd)
            }
        }
    }
}

/** 本话末尾过渡卡片 */
@Composable
private fun ChapterEndFooter(hasNext: Boolean, nextTitle: String, accent: Color, onNext: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF14161F))
            .border(0.6.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .clickable(enabled = hasNext, onClick = onNext)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (hasNext) "本话已阅读完毕" else "已经是最新一话",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 12.sp,
        )
        if (hasNext) {
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = nextTitle.ifBlank { "进入下一话" },
                    color = accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** 页漫：竖屏单页 / 横屏支持双页并排，翻过最后一页自动进下一话 */
@Composable
private fun PagedReader(
    pages: List<String>,
    targetPage: Int,
    dualSpread: Boolean,
    accent: Color,
    nextTitle: String,
    onPage: (Int) -> Unit,
    onZoom: (Boolean) -> Unit,
    userScrollEnabled: Boolean,
    hasNext: Boolean,
    onReachEnd: () -> Unit,
    onUserScroll: () -> Unit,
    onTap: () -> Unit,
) {
    val spreads = remember(pages, dualSpread) {
        if (dualSpread) pages.indices.chunked(2) else pages.indices.map { listOf(it) }
    }
    val initialSpread = remember(targetPage, dualSpread) {
        val clamped = targetPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        if (dualSpread) clamped / 2 else clamped
    }
    val pageCount = spreads.size + if (hasNext) 1 else 0
    val pagerState = rememberPagerState(initialPage = initialSpread.coerceIn(0, (pageCount - 1).coerceAtLeast(0)), pageCount = { pageCount })

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.distinctUntilChanged().collect { moving ->
            if (moving) onUserScroll()
        }
    }
    LaunchedEffect(spreads) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { spreadIndex ->
            if (spreadIndex < spreads.size) {
                onPage(spreads[spreadIndex].first())
            } else {
                onReachEnd()
            }
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = userScrollEnabled,
        beyondViewportPageCount = 2,
    ) { index ->
        if (index < spreads.size) {
            val pair = spreads[index]
            if (pair.size == 1) {
                ZoomableImage(
                    url = pages[pair[0]],
                    pageNumber = pair[0] + 1,
                    accent = accent,
                    onTap = onTap,
                    modifier = Modifier.fillMaxSize(),
                    imageModifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    onZoomChanged = onZoom,
                )
            } else {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ZoomableImage(
                        url = pages[pair[0]],
                        pageNumber = pair[0] + 1,
                        accent = accent,
                        onTap = onTap,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        imageModifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        onZoomChanged = onZoom,
                    )
                    ZoomableImage(
                        url = pages[pair[1]],
                        pageNumber = pair[1] + 1,
                        accent = accent,
                        onTap = onTap,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        imageModifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        onZoomChanged = onZoom,
                    )
                }
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ChapterEndFooter(hasNext = hasNext, nextTitle = nextTitle, accent = accent, onNext = onReachEnd)
            }
        }
    }
}

/** 可缩放漫画画页，带精致暗色占位编号与点击重试 */
@Composable
private fun ZoomableImage(
    url: String,
    pageNumber: Int,
    accent: Color,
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
        val center = Offset(width * 0.5f, height * 0.5f)
        val position = (offset - focus + center) * (next / scale) + focus - center + pan
        val limit = center * (next - 1f)
        offset = Offset(position.x.coerceIn(-limit.x, limit.x), position.y.coerceIn(-limit.y, limit.y))
        scale = next
        onZoomChanged(next > 1.001f)
    }

    Box(
        modifier
            .clipToBounds()
            .pointerInput(url) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { focus ->
                        transform(focus, Offset.Zero, if (scale > 1.001f) 1f else 2.25f, size.width, size.height)
                    },
                )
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
                            if (focus.x.isFinite() && focus.y.isFinite()) {
                                transform(focus, pan, next, size.width, size.height)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        if (!loaded) {
            Column(
                imageModifier
                    .then(if (contentScale == ContentScale.FillWidth) Modifier.height(300.dp) else Modifier)
                    .background(Color(0xFF0E1016))
                    .clickable(enabled = failed) { attempt++ },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "P.%02d".format(pageNumber),
                    color = Color.White.copy(alpha = 0.22f),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                )
                Spacer(Modifier.height(10.dp))
                if (failed) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, null, tint = accent, modifier = Modifier.size(15.dp))
                        Text("加载失败，轻点重试", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = accent.copy(alpha = 0.72f))
                }
            }
        }
        key(url, attempt) {
            val chapterHeaders = LocalChapterHeaders.current
            val (cleanUrl, mergedHeaders) = remember(url, chapterHeaders) {
                TvBoxApiSite.splitPageUrlAndHeaders(url, chapterHeaders)
            }
            val headers = remember(mergedHeaders) {
                mergedHeaders.takeIf { it.isNotEmpty() }?.let { values ->
                    NetworkHeaders.Builder().apply { values.forEach { (name, value) -> set(name, value) } }.build()
                }
            }
            AsyncImage(
                model = ImageRequest.Builder(context).data(cleanUrl).size(widthPx).apply { headers?.let { httpHeaders(it) } }.build(),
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
