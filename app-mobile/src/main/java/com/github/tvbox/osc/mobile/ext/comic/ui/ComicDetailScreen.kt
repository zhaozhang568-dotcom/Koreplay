package com.github.tvbox.osc.mobile.ext.comic.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.comic.data.ComicChapter
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.ext.comic.data.ComicProgress
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.ui.ChapterRangeBar
import com.github.tvbox.osc.mobile.reading.ui.ReaderSheet
import com.github.tvbox.osc.mobile.reading.ui.ReadingDetailBackdrop
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingMetaPill
import com.github.tvbox.osc.mobile.reading.ui.isReadingDark
import com.github.tvbox.osc.mobile.reading.ui.readableName
import com.github.tvbox.osc.mobile.reading.ui.readingAccent
import com.github.tvbox.osc.mobile.reading.ui.readingCardBorder
import com.github.tvbox.osc.mobile.reading.ui.readingCardContainer
import com.github.tvbox.osc.mobile.reading.ui.readingEpisodeColumns
import com.github.tvbox.osc.mobile.reading.ui.rememberCoverColors
import kotlinx.coroutines.launch

/**
 * 哔哩哔哩漫画 × 快看漫画级详情页：竖屏沉浸流式 + 横屏/平板左右分栏。
 */
@Composable
internal fun ComicDetailScreen(
    source: ComicSource?,
    item: ComicItem,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRead: (ComicDetail, Int, Int) -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val cached = remember(source?.key, item.id) {
        source?.let { ComicRepository.cachedDetail(it, item.id) }
    }
    var detail by remember(source?.key, item.id) { mutableStateOf(cached) }
    var loading by remember(source?.key, item.id) { mutableStateOf(cached == null) }
    var error by remember(source?.key, item.id) { mutableStateOf<String?>(null) }
    var reload by remember(source?.key, item.id) { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(ComicStore.chapterDescending()) }
    var introExpanded by remember(item.id) { mutableStateOf(false) }
    var onShelf by remember(item.id) { mutableStateOf(ComicStore.onShelf(item.sourceKey, item.id)) }
    var downloadOpen by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    LaunchedEffect(source?.key, item.id, reload) {
        val src = source
        if (src == null) {
            error = "找不到这本漫画所属的源，可能已被删除"
            loading = false
            return@LaunchedEffect
        }
        if (reload == 0 && detail != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { ComicRepository.detail(src, item.id, forceRefresh = reload > 0) }
            .onSuccess { detail = it }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "详情加载失败" }
        loading = false
    }

    val mergedItem = remember(detail, item) {
        val d = detail?.item ?: return@remember item
        d.copy(
            name = d.name.ifBlank { item.name },
            cover = d.cover.ifBlank { item.cover },
            author = d.author.ifBlank { item.author },
            remarks = d.remarks.ifBlank { item.remarks },
            intro = d.intro.ifBlank { item.intro },
            sourceKey = d.sourceKey.ifBlank { item.sourceKey },
        )
    }
    val comicName = readableName(mergedItem.name, "未知漫画")
    val chapters = detail?.chapters ?: emptyList()
    val progress = remember(item.sourceKey, item.id, chapters.size) {
        ComicStore.progress(item.sourceKey, item.id)
    }
    val resumeIndex = (progress?.chapterIndex ?: 0).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
    val resumePage = progress?.page ?: 0
    val orderedChapters = remember(chapters, descending) {
        if (descending) chapters.indices.reversed().map { it to chapters[it] }
        else chapters.indices.map { it to chapters[it] }
    }

    val coverColors = rememberCoverColors(mergedItem.cover, ReadingDomain.Comic)
    val accent = readingAccent(ReadingDomain.Comic)
    val scheme = MaterialTheme.colorScheme

    fun toggleShelfAction() {
        onShelf = ComicStore.toggleShelf(mergedItem)
        onChanged()
        Toast.makeText(context, if (onShelf) "已加入追漫书架" else "已取消追漫", Toast.LENGTH_SHORT).show()
    }

    fun startRead() {
        val current = detail ?: return
        if (current.chapters.isNotEmpty()) onRead(current, resumeIndex, resumePage)
    }

    fun openChapter(originalIdx: Int) {
        val current = detail ?: return
        onRead(current, originalIdx, 0)
    }

    fun toggleOrder() {
        descending = !descending
        ComicStore.setChapterDescending(descending)
    }

    fun enqueueDownload(mode: Int) {
        downloadOpen = false
        val src = source ?: return
        if (chapters.isEmpty()) return
        val from = if (mode == 2) 0 else resumeIndex
        val to = when (mode) {
            0 -> resumeIndex
            1 -> (resumeIndex + 9).coerceAtMost(chapters.lastIndex)
            else -> chapters.lastIndex
        }
        if (from > to) return
        val picked = (from..to).map { chapters[it].name to chapters[it].id }
        DownloadCenter.enqueue(DownloadKind.Comic, src.key, comicName, picked)
        Toast.makeText(context, "已加入离线缓存队列（${picked.size} 话）", Toast.LENGTH_SHORT).show()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.background)) {
        val split = maxWidth >= 580.dp && maxWidth > maxHeight
        val availWidth = maxWidth
        ReadingDetailBackdrop(
            colors = coverColors,
            modifier = Modifier.fillMaxWidth().height(if (split) maxHeight else 350.dp),
        )
        if (split) {
            ComicDetailLandscape(
                mergedItem = mergedItem,
                comicName = comicName,
                chapters = chapters,
                orderedChapters = orderedChapters,
                progress = progress,
                resumeIndex = resumeIndex,
                loading = loading,
                error = error,
                descending = descending,
                introExpanded = introExpanded,
                onShelf = onShelf,
                accent = accent,
                bottomPadding = bottomPadding,
                onBack = onBack,
                onRetry = { reload += 1 },
                onToggleIntro = { introExpanded = !introExpanded },
                onToggleOrder = ::toggleOrder,
                onToggleShelf = ::toggleShelfAction,
                onStartRead = ::startRead,
                onOpenChapter = ::openChapter,
                onOpenDownload = { downloadOpen = true },
            )
        } else {
            ComicDetailPortrait(
                availableWidth = availWidth,
                mergedItem = mergedItem,
                comicName = comicName,
                chapters = chapters,
                orderedChapters = orderedChapters,
                progress = progress,
                resumeIndex = resumeIndex,
                loading = loading,
                error = error,
                descending = descending,
                introExpanded = introExpanded,
                onShelf = onShelf,
                accent = accent,
                bottomPadding = bottomPadding,
                onBack = onBack,
                onRetry = { reload += 1 },
                onToggleIntro = { introExpanded = !introExpanded },
                onToggleOrder = ::toggleOrder,
                onToggleShelf = ::toggleShelfAction,
                onStartRead = ::startRead,
                onOpenChapter = ::openChapter,
                onOpenDownload = { downloadOpen = true },
            )
        }
    }

    if (downloadOpen) {
        val remain = chapters.size - resumeIndex
        ReaderSheet("缓存漫画章节", onDismiss = { downloadOpen = false }) {
            ComicDownloadOption("缓存当前话", chapters.getOrNull(resumeIndex)?.name.orEmpty().ifBlank { "第 ${resumeIndex + 1} 话" }, accent) {
                enqueueDownload(0)
            }
            if (remain >= 10) {
                ComicDownloadOption("缓存后续 10 话", "从当前话往后批量离线缓存", accent) { enqueueDownload(1) }
            }
            ComicDownloadOption("全本缓存", "共 ${chapters.size} 话，后台分批下载图片", accent) { enqueueDownload(2) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComicDetailLandscape(
    mergedItem: ComicItem,
    comicName: String,
    chapters: List<ComicChapter>,
    orderedChapters: List<Pair<Int, ComicChapter>>,
    progress: ComicProgress?,
    resumeIndex: Int,
    loading: Boolean,
    error: String?,
    descending: Boolean,
    introExpanded: Boolean,
    onShelf: Boolean,
    accent: Color,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleIntro: () -> Unit,
    onToggleOrder: () -> Unit,
    onToggleShelf: () -> Unit,
    onStartRead: () -> Unit,
    onOpenChapter: (Int) -> Unit,
    onOpenDownload: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var chunk by remember(chapters.size, descending) { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = scheme.onSurface) }
            Text(comicName, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (chapters.isNotEmpty()) {
                IconButton(onClick = onOpenDownload) { Icon(Icons.Outlined.Download, "缓存章节", tint = scheme.onSurface) }
            }
            IconButton(onClick = onToggleShelf) {
                Icon(if (onShelf) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder, if (onShelf) "移出书架" else "加入书架", tint = if (onShelf) accent else scheme.onSurface)
            }
        }

        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(
                Modifier.weight(0.40f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottomSpacer(bottomPadding)),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    ComicCover(mergedItem.cover, Modifier.width(108.dp).height(150.dp), radius = 12.dp, title = comicName)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(comicName, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (mergedItem.author.isNotBlank()) ReadingMetaPill(text = mergedItem.author)
                            if (mergedItem.remarks.isNotBlank()) ReadingMetaPill(text = mergedItem.remarks, accent = accent)
                            if (chapters.isNotEmpty()) ReadingMetaPill(text = "共 ${chapters.size} 话")
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                ComicPrimaryButtons(chapters, progress != null, chapters.getOrNull(resumeIndex)?.name.orEmpty(), onShelf, accent, onStartRead, onToggleShelf)
                if (mergedItem.intro.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    ComicSynopsisCard(mergedItem.intro, introExpanded, accent, onToggleIntro)
                }
            }

            Surface(
                modifier = Modifier.weight(0.60f).fillMaxHeight().padding(bottom = 12.dp),
                shape = RoundedCornerShape(22.dp),
                color = readingCardContainer(),
                border = BorderStroke(0.6.dp, readingCardBorder()),
            ) {
                Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
                    ComicEpisodeHeader(
                        chapterCount = chapters.size,
                        hasProgress = progress != null,
                        descending = descending,
                        accent = accent,
                        onLocate = {
                            val pos = orderedChapters.indexOfFirst { it.first == resumeIndex }
                            if (pos >= 0) {
                                chunk = pos / 50
                                scope.launch { gridState.animateScrollToItem((pos - 4).coerceAtLeast(0)) }
                            }
                        },
                        onToggleOrder = onToggleOrder,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (chapters.size > 50) {
                        ChapterRangeBar(
                            totalCount = chapters.size,
                            chunkSize = 50,
                            selectedChunk = chunk,
                            accent = accent,
                            descending = descending,
                            onSelect = { idx ->
                                chunk = idx
                                scope.launch { gridState.scrollToItem((idx * 50).coerceIn(0, (orderedChapters.size - 1).coerceAtLeast(0))) }
                            },
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = readingCardBorder())
                    when {
                        loading -> ComicLoading("正在加载漫画话目…")
                        error != null -> ComicError(error) { onRetry() }
                        chapters.isEmpty() -> ComicEmpty("这个源没有返回章节话目。")
                        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                            val cols = readingEpisodeColumns(maxWidth)
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(cols),
                                state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = bottomSpacer(bottomPadding)),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(orderedChapters, key = { _, pair -> pair.second.id + "#" + pair.first }) { _, (originalIdx, ch) ->
                                    val active = progress != null && (progress.chapterId == ch.id || progress.chapterIndex == originalIdx)
                                    ComicEpisodeTile(ch, active, accent) { onOpenChapter(originalIdx) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComicDetailPortrait(
    availableWidth: Dp,
    mergedItem: ComicItem,
    comicName: String,
    chapters: List<ComicChapter>,
    orderedChapters: List<Pair<Int, ComicChapter>>,
    progress: ComicProgress?,
    resumeIndex: Int,
    loading: Boolean,
    error: String?,
    descending: Boolean,
    introExpanded: Boolean,
    onShelf: Boolean,
    accent: Color,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleIntro: () -> Unit,
    onToggleOrder: () -> Unit,
    onToggleShelf: () -> Unit,
    onStartRead: () -> Unit,
    onOpenChapter: (Int) -> Unit,
    onOpenDownload: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val showTopTitle by remember { derivedStateOf { gridState.firstVisibleItemIndex > 0 } }
    var chunk by remember(chapters.size, descending) { mutableIntStateOf(0) }
    val cols = readingEpisodeColumns(availableWidth)
    val stickyBarHeight = 72.dp

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomSpacer(bottomPadding) + stickyBarHeight),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 54.dp, bottom = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        ComicCover(mergedItem.cover, Modifier.width(110.dp).height(152.dp), radius = 12.dp, title = comicName)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(comicName, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (mergedItem.author.isNotBlank()) {
                                Text(mergedItem.author, Modifier.padding(top = 6.dp), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (mergedItem.remarks.isNotBlank()) ReadingMetaPill(text = mergedItem.remarks, accent = accent)
                                if (chapters.isNotEmpty()) ReadingMetaPill(text = "共 ${chapters.size} 话")
                                if (progress != null) ReadingMetaPill(text = progress.percentHint, accent = accent)
                            }
                        }
                    }
                    if (mergedItem.intro.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        ComicSynopsisCard(mergedItem.intro, introExpanded, accent, onToggleIntro)
                    }
                }
            }

            item(key = "episode_header", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                    ComicEpisodeHeader(
                        chapterCount = chapters.size,
                        hasProgress = progress != null,
                        descending = descending,
                        accent = accent,
                        onLocate = {
                            val pos = orderedChapters.indexOfFirst { it.first == resumeIndex }
                            if (pos >= 0) {
                                chunk = pos / 50
                                scope.launch { gridState.animateScrollToItem((pos + 2).coerceAtLeast(2)) }
                            }
                        },
                        onToggleOrder = onToggleOrder,
                    )
                    if (chapters.size > 50) {
                        Spacer(Modifier.height(8.dp))
                        ChapterRangeBar(
                            totalCount = chapters.size,
                            chunkSize = 50,
                            selectedChunk = chunk,
                            accent = accent,
                            descending = descending,
                            onSelect = { idx ->
                                chunk = idx
                                scope.launch { gridState.scrollToItem((idx * 50 + 2).coerceIn(2, orderedChapters.size + 1)) }
                            },
                        )
                    }
                }
            }

            when {
                loading -> item(span = { GridItemSpan(maxLineSpan) }) { ComicLoading("正在加载话目…") }
                error != null -> item(span = { GridItemSpan(maxLineSpan) }) { ComicError(error) { onRetry() } }
                chapters.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { ComicEmpty("这个源没有返回章节话目。") }
                else -> itemsIndexed(orderedChapters, key = { _, pair -> pair.second.id + "#" + pair.first }) { _, (originalIdx, ch) ->
                    val active = progress != null && (progress.chapterId == ch.id || progress.chapterIndex == originalIdx)
                    ComicEpisodeTile(ch, active, accent) { onOpenChapter(originalIdx) }
                }
            }
        }

        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(if (showTopTitle) scheme.background.copy(alpha = 0.96f) else Color.Transparent)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = scheme.onSurface) }
            Text(if (showTopTitle) comicName else "", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (chapters.isNotEmpty()) {
                IconButton(onClick = onOpenDownload) { Icon(Icons.Outlined.Download, "缓存章节", tint = scheme.onSurface) }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            color = scheme.surface.copy(alpha = if (dark) 0.96f else 0.98f),
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.padding(bottom = bottomPadding)) {
                HorizontalDivider(thickness = 0.5.dp, color = readingCardBorder())
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    ComicPrimaryButtons(chapters, progress != null, chapters.getOrNull(resumeIndex)?.name.orEmpty(), onShelf, accent, onStartRead, onToggleShelf)
                }
            }
        }
    }
}

@Composable
private fun ComicPrimaryButtons(
    chapters: List<ComicChapter>,
    hasProgress: Boolean,
    resumeChapterName: String,
    onShelf: Boolean,
    accent: Color,
    onRead: () -> Unit,
    onToggleShelf: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (onShelf) accent.copy(alpha = if (dark) 0.18f else 0.12f) else scheme.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.72f))
                .border(0.8.dp, if (onShelf) accent.copy(alpha = 0.5f) else readingCardBorder(), RoundedCornerShape(14.dp))
                .clickable(onClick = onToggleShelf)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(if (onShelf) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder, null, tint = if (onShelf) accent else scheme.onSurface, modifier = Modifier.size(18.dp))
            Text(if (onShelf) "已追漫" else "追漫", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (onShelf) accent else scheme.onSurface)
        }

        val enabled = chapters.isNotEmpty()
        Row(
            Modifier
                .weight(1f)
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (enabled) accent else scheme.surfaceVariant)
                .clickable(enabled = enabled, onClick = onRead)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (enabled) {
                if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White
            } else scheme.onSurfaceVariant
            Icon(Icons.Rounded.PlayArrow, null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = when {
                    !enabled -> "暂无话目"
                    !hasProgress -> "开始阅读"
                    resumeChapterName.isNotBlank() -> "续看 · $resumeChapterName"
                    else -> "继续阅读"
                },
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ComicSynopsisCard(intro: String, expanded: Boolean, accent: Color, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val clean = remember(intro) { intro.trim().replace(Regex("\\n{3,}"), "\n\n") }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(readingCardContainer()).border(0.6.dp, readingCardBorder(), shape).clickable(onClick = onToggle).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("作品简介", Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            if (clean.length > 85) Text(if (expanded) "收起" else "展开", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accent)
        }
        Text(clean, Modifier.padding(top = 8.dp), fontSize = 13.sp, lineHeight = 20.sp, color = scheme.onSurfaceVariant, maxLines = if (expanded) 40 else 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ComicEpisodeHeader(
    chapterCount: Int,
    hasProgress: Boolean,
    descending: Boolean,
    accent: Color,
    onLocate: () -> Unit,
    onToggleOrder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("选话", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        if (chapterCount > 0) Text(" · 共 $chapterCount 话", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        if (hasProgress && chapterCount > 0) {
            Row(
                Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(accent.copy(alpha = if (dark) 0.16f else 0.10f)).clickable(onClick = onLocate).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Outlined.MyLocation, null, tint = accent, modifier = Modifier.size(13.dp))
                Text("定位", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = accent)
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(scheme.surfaceVariant.copy(alpha = if (dark) 0.5f else 0.68f)).clickable(onClick = onToggleOrder).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Outlined.SwapVert, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Text(if (descending) "倒序" else "正序", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
        }
    }
}

@Composable
private fun ComicEpisodeTile(chapter: ComicChapter, active: Boolean, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(if (active) accent.copy(alpha = if (dark) 0.20f else 0.12f) else readingCardContainer())
            .border(if (active) 1.dp else 0.6.dp, if (active) accent.copy(alpha = 0.65f) else readingCardBorder(), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp).size(6.dp).clip(CircleShape).background(accent))
        }
        Text(
            text = chapter.name,
            fontSize = 12.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) accent else scheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ComicDownloadOption(title: String, subtitle: String, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(scheme.surfaceVariant).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Download, null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            Text(subtitle, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
