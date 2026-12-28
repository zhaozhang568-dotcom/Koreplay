package com.github.tvbox.osc.mobile.ext.novel.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.novel.data.NovelProgress
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.ChapterRangeBar
import com.github.tvbox.osc.mobile.reading.ui.ReaderSheet
import com.github.tvbox.osc.mobile.reading.ui.ReadingCover
import com.github.tvbox.osc.mobile.reading.ui.ReadingDetailBackdrop
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingError
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingMetaPill
import com.github.tvbox.osc.mobile.reading.ui.isReadingDark
import com.github.tvbox.osc.mobile.reading.ui.readableName
import com.github.tvbox.osc.mobile.reading.ui.readingAccent
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer
import com.github.tvbox.osc.mobile.reading.ui.readingCardBorder
import com.github.tvbox.osc.mobile.reading.ui.readingCardContainer
import com.github.tvbox.osc.mobile.reading.ui.rememberCoverColors
import kotlinx.coroutines.launch

/**
 * 微信读书 × 起点读书级小说详情页：竖屏流式 + 横屏/平板左右分栏。
 */
@Composable
internal fun NovelDetailScreen(
    source: ReadingSource?,
    item: ReadingItem,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRead: (ReadingDetail, Int, Int) -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val cached = remember(source?.key, item.id) {
        source?.let { NovelRepository.cachedDetail(it, item.id) }?.mergedWith(item)
    }
    var detail by remember(source?.key, item.id) { mutableStateOf(cached) }
    var loading by remember(source?.key, item.id) { mutableStateOf(cached == null) }
    var error by remember(source?.key, item.id) { mutableStateOf<String?>(null) }
    var reload by remember(source?.key, item.id) { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(false) }
    var introExpanded by remember(item.id) { mutableStateOf(false) }
    var onShelf by remember(item.id) { mutableStateOf(NovelStore.onShelf(item.sourceKey, item.id)) }
    var downloadOpen by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    LaunchedEffect(source?.key, item.id, reload) {
        val src = source
        if (src == null) {
            error = "找不到这本书所属的小说源，可能已被删除"
            loading = false
            return@LaunchedEffect
        }
        if (reload == 0 && detail != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { NovelRepository.detail(src, item.id, forceRefresh = reload > 0) }
            .onSuccess { detail = it.mergedWith(item) }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "详情加载失败" }
        loading = false
    }

    val mergedItem = detail?.item ?: item
    val bookName = readableName(mergedItem.name, "未知书名")
    val chapters = detail?.chapters ?: emptyList()
    val progress = remember(item.sourceKey, item.id, chapters.size) {
        NovelStore.progress(item.sourceKey, item.id)
    }
    val resumeIndex = (progress?.chapterIndex ?: 0).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
    val orderedChapters = remember(chapters, descending) {
        if (descending) chapters.indices.reversed().map { it to chapters[it] }
        else chapters.indices.map { it to chapters[it] }
    }

    val coverColors = rememberCoverColors(mergedItem.cover, ReadingDomain.Novel)
    val accent = readingAccent(ReadingDomain.Novel)
    val scheme = MaterialTheme.colorScheme

    fun toggleShelfAction() {
        onShelf = NovelStore.toggleShelf(mergedItem)
        onChanged()
        Toast.makeText(context, if (onShelf) "已加入书架" else "已移出书架", Toast.LENGTH_SHORT).show()
    }

    fun startRead() {
        val current = detail ?: return
        if (current.chapters.isNotEmpty()) onRead(current, resumeIndex, progress?.offset ?: 0)
    }

    fun openChapter(originalIdx: Int) {
        val current = detail ?: return
        onRead(current, originalIdx, 0)
    }

    fun enqueueDownload(mode: Int) {
        downloadOpen = false
        val src = source ?: return
        if (chapters.isEmpty()) return
        val from = if (mode == 2) 0 else resumeIndex
        val to = when (mode) {
            0 -> resumeIndex
            1 -> (resumeIndex + 19).coerceAtMost(chapters.lastIndex)
            else -> chapters.lastIndex
        }
        if (from > to) return
        val picked = (from..to).map { chapters[it].name to chapters[it].id }
        DownloadCenter.enqueue(DownloadKind.Novel, src.key, bookName, picked)
        Toast.makeText(context, "已加入离线缓存队列（${picked.size} 章）", Toast.LENGTH_SHORT).show()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.background)) {
        val split = maxWidth >= 580.dp && maxWidth > maxHeight
        ReadingDetailBackdrop(
            colors = coverColors,
            modifier = Modifier.fillMaxWidth().height(if (split) maxHeight else 340.dp),
        )
        if (split) {
            NovelDetailLandscape(
                mergedItem = mergedItem,
                bookName = bookName,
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
                onToggleOrder = { descending = !descending },
                onToggleShelf = ::toggleShelfAction,
                onStartRead = ::startRead,
                onOpenChapter = ::openChapter,
                onOpenDownload = { downloadOpen = true },
            )
        } else {
            NovelDetailPortrait(
                mergedItem = mergedItem,
                bookName = bookName,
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
                onToggleOrder = { descending = !descending },
                onToggleShelf = ::toggleShelfAction,
                onStartRead = ::startRead,
                onOpenChapter = ::openChapter,
                onOpenDownload = { downloadOpen = true },
            )
        }
    }

    if (downloadOpen) {
        val remain = chapters.size - resumeIndex
        ReaderSheet("离线缓存小说", onDismiss = { downloadOpen = false }) {
            NovelDownloadOption("缓存当前章", chapters.getOrNull(resumeIndex)?.name.orEmpty().ifBlank { "第 ${resumeIndex + 1} 章" }, accent) {
                enqueueDownload(0)
            }
            if (remain >= 20) {
                NovelDownloadOption("缓存后续 20 章", "从当前位置向后批量下载", accent) { enqueueDownload(1) }
            }
            NovelDownloadOption("整本离线缓存", "共 ${chapters.size} 章，保存为本地文本", accent) { enqueueDownload(2) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelDetailLandscape(
    mergedItem: ReadingItem,
    bookName: String,
    chapters: List<ReadingChapter>,
    orderedChapters: List<Pair<Int, ReadingChapter>>,
    progress: NovelProgress?,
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
    val listState = rememberLazyListState()
    var chunk by remember(chapters.size, descending) { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = scheme.onSurface) }
            Text(bookName, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (chapters.isNotEmpty()) {
                IconButton(onClick = onOpenDownload) { Icon(Icons.Outlined.Download, "离线缓存", tint = scheme.onSurface) }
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
                Modifier.weight(0.41f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = readingBottomSpacer(bottomPadding)),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    ReadingCover(mergedItem.cover, Modifier.width(104.dp).height(146.dp), radius = 11.dp, title = bookName, domain = ReadingDomain.Novel)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(bookName, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (mergedItem.author.isNotBlank()) ReadingMetaPill(text = mergedItem.author)
                            if (mergedItem.remarks.isNotBlank()) ReadingMetaPill(text = mergedItem.remarks, accent = accent)
                            if (chapters.isNotEmpty()) ReadingMetaPill(text = "共 ${chapters.size} 章")
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                NovelPrimaryButtons(chapters, progress != null, chapters.getOrNull(resumeIndex)?.name.orEmpty(), onShelf, accent, onStartRead, onToggleShelf)
                if (mergedItem.intro.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    NovelSynopsisCard(mergedItem.intro, introExpanded, accent, onToggleIntro)
                }
            }

            Surface(
                modifier = Modifier.weight(0.59f).fillMaxHeight().padding(bottom = 12.dp),
                shape = RoundedCornerShape(22.dp),
                color = readingCardContainer(),
                border = BorderStroke(0.6.dp, readingCardBorder()),
            ) {
                Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
                    NovelCatalogHeader(
                        chapterCount = chapters.size,
                        hasProgress = progress != null,
                        descending = descending,
                        accent = accent,
                        onLocate = {
                            val pos = orderedChapters.indexOfFirst { it.first == resumeIndex }
                            if (pos >= 0) {
                                chunk = pos / 50
                                scope.launch { listState.animateScrollToItem((pos - 2).coerceAtLeast(0)) }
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
                                scope.launch { listState.scrollToItem((idx * 50).coerceIn(0, (orderedChapters.size - 1).coerceAtLeast(0))) }
                            },
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    } else {
                        Spacer(Modifier.height(6.dp))
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = readingCardBorder())
                    when {
                        loading -> ReadingLoading("正在获取目录…")
                        error != null -> ReadingError(error) { onRetry() }
                        chapters.isEmpty() -> ReadingEmpty("这个源没有返回章节目录。")
                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = readingBottomSpacer(bottomPadding)),
                        ) {
                            itemsIndexed(orderedChapters, key = { _, pair -> pair.second.id + "#" + pair.first }) { pos, (originalIdx, ch) ->
                                val active = progress != null && (progress.chapterId == ch.id || progress.chapterIndex == originalIdx)
                                NovelChapterRow(originalIdx, ch, active, accent, pos < orderedChapters.lastIndex) { onOpenChapter(originalIdx) }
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
private fun NovelDetailPortrait(
    mergedItem: ReadingItem,
    bookName: String,
    chapters: List<ReadingChapter>,
    orderedChapters: List<Pair<Int, ReadingChapter>>,
    progress: NovelProgress?,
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
    val listState = rememberLazyListState()
    val showTopTitle by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    var chunk by remember(chapters.size, descending) { mutableIntStateOf(0) }
    val stickyBarHeight = 72.dp

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = readingBottomSpacer(bottomPadding) + stickyBarHeight),
        ) {
            item(key = "hero") {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 56.dp, start = 18.dp, end = 18.dp, bottom = 14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        ReadingCover(mergedItem.cover, Modifier.width(106.dp).height(148.dp), radius = 11.dp, title = bookName, domain = ReadingDomain.Novel)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(bookName, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (mergedItem.author.isNotBlank()) {
                                Text(mergedItem.author, Modifier.padding(top = 6.dp), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (mergedItem.remarks.isNotBlank()) ReadingMetaPill(text = mergedItem.remarks, accent = accent)
                                if (chapters.isNotEmpty()) ReadingMetaPill(text = "共 ${chapters.size} 章")
                                if (progress != null) ReadingMetaPill(text = "已读 ${progress.offset / 10}%", accent = accent)
                            }
                        }
                    }
                    if (mergedItem.intro.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        NovelSynopsisCard(mergedItem.intro, introExpanded, accent, onToggleIntro)
                    }
                }
            }

            item(key = "catalog_header") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    NovelCatalogHeader(
                        chapterCount = chapters.size,
                        hasProgress = progress != null,
                        descending = descending,
                        accent = accent,
                        onLocate = {
                            val pos = orderedChapters.indexOfFirst { it.first == resumeIndex }
                            if (pos >= 0) {
                                chunk = pos / 50
                                scope.launch { listState.animateScrollToItem((pos + 2).coerceAtLeast(2)) }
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
                                scope.launch { listState.scrollToItem((idx * 50 + 2).coerceIn(2, orderedChapters.size + 1)) }
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            when {
                loading -> item { ReadingLoading("正在加载章节目录…") }
                error != null -> item { ReadingError(error) { onRetry() } }
                chapters.isEmpty() -> item { ReadingEmpty("这个源没有返回章节目录。") }
                else -> itemsIndexed(orderedChapters, key = { _, pair -> pair.second.id + "#" + pair.first }) { pos, (originalIdx, ch) ->
                    val active = progress != null && (progress.chapterId == ch.id || progress.chapterIndex == originalIdx)
                    Box(Modifier.padding(horizontal = 12.dp)) {
                        NovelChapterRow(originalIdx, ch, active, accent, pos < orderedChapters.lastIndex) { onOpenChapter(originalIdx) }
                    }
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
            Text(if (showTopTitle) bookName else "", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (chapters.isNotEmpty()) {
                IconButton(onClick = onOpenDownload) { Icon(Icons.Outlined.Download, "离线缓存", tint = scheme.onSurface) }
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
                    NovelPrimaryButtons(chapters, progress != null, chapters.getOrNull(resumeIndex)?.name.orEmpty(), onShelf, accent, onStartRead, onToggleShelf)
                }
            }
        }
    }
}

@Composable
private fun NovelPrimaryButtons(
    chapters: List<ReadingChapter>,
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
            Text(if (onShelf) "已在书架" else "加入书架", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (onShelf) accent else scheme.onSurface, maxLines = 1)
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
            Icon(Icons.Rounded.AutoStories, null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = when {
                    !enabled -> "暂无章节"
                    !hasProgress -> "开始阅读"
                    resumeChapterName.isNotBlank() -> "继续 · $resumeChapterName"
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
private fun NovelSynopsisCard(intro: String, expanded: Boolean, accent: Color, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val clean = remember(intro) { intro.trim().replace(Regex("\\n{3,}"), "\n\n") }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(readingCardContainer()).border(0.6.dp, readingCardBorder(), shape).clickable(onClick = onToggle).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("内容简介", Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            if (clean.length > 90) Text(if (expanded) "收起" else "展开", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accent)
        }
        Text(clean, Modifier.padding(top = 8.dp), fontSize = 13.sp, lineHeight = 20.sp, color = scheme.onSurfaceVariant, maxLines = if (expanded) 40 else 4, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NovelCatalogHeader(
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
        Text("章节目录", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        if (chapterCount > 0) Text(" · $chapterCount 章", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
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
private fun NovelChapterRow(
    index: Int,
    chapter: ReadingChapter,
    active: Boolean,
    accent: Color,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (active) accent.copy(alpha = if (dark) 0.16f else 0.10f) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("%02d".format(index + 1), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) accent else scheme.onSurfaceVariant.copy(alpha = 0.65f), modifier = Modifier.width(36.dp))
            Text(chapter.name.ifBlank { "第 ${index + 1} 章" }, Modifier.weight(1f), fontSize = 14.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) accent else scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (active) {
                Box(Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(accent).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("上次读到", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White)
                }
            } else {
                Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.35f), modifier = Modifier.size(18.dp))
            }
        }
        if (showDivider && !active) {
            HorizontalDivider(Modifier.padding(start = 46.dp, end = 10.dp), thickness = 0.45.dp, color = readingCardBorder().copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun NovelDownloadOption(title: String, subtitle: String, accent: Color, onClick: () -> Unit) {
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
