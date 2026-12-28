package com.github.tvbox.osc.mobile.ext.audio.ui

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
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Headphones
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.audio.data.AudioPlayback
import com.github.tvbox.osc.mobile.ext.audio.data.AudioProgress
import com.github.tvbox.osc.mobile.ext.audio.data.AudioRepository
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.AudioWaveBars
import com.github.tvbox.osc.mobile.reading.ui.ChapterRangeBar
import com.github.tvbox.osc.mobile.reading.ui.ReaderSheet
import com.github.tvbox.osc.mobile.reading.ui.ReadingCover
import com.github.tvbox.osc.mobile.reading.ui.ReadingDetailBackdrop
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingError
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingMetaPill
import com.github.tvbox.osc.mobile.reading.ui.ReadingTocDrawer
import com.github.tvbox.osc.mobile.reading.ui.TocEntry
import com.github.tvbox.osc.mobile.reading.ui.isReadingDark
import com.github.tvbox.osc.mobile.reading.ui.readableName
import com.github.tvbox.osc.mobile.reading.ui.readingAccent
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer
import com.github.tvbox.osc.mobile.reading.ui.readingCardBorder
import com.github.tvbox.osc.mobile.reading.ui.readingCardContainer
import com.github.tvbox.osc.mobile.reading.ui.rememberCoverColors
import kotlinx.coroutines.launch

/**
 * 喜马拉雅 × 微信听书 × Apple Podcasts 级专辑详情页：竖屏唱片流 + 横屏左右分栏。
 */
@Composable
internal fun AudioDetailScreen(
    source: ReadingSource?,
    item: ReadingItem,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlay: (ReadingDetail, Int, Long) -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val cached = remember(source?.key, item.id) {
        source?.let { AudioRepository.cachedDetail(it, item.id) }?.mergedWith(item)
    }
    var detail by remember(source?.key, item.id) { mutableStateOf(cached) }
    var loading by remember(source?.key, item.id) { mutableStateOf(cached == null) }
    var error by remember(source?.key, item.id) { mutableStateOf<String?>(null) }
    var reload by remember(source?.key, item.id) { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(false) }
    var introExpanded by remember(item.id) { mutableStateOf(false) }
    var onShelf by remember(item.id) { mutableStateOf(AudioStore.onShelf(item.sourceKey, item.id)) }
    var downloadOpen by remember(item.id) { mutableStateOf(false) }
    var tocOpen by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    LaunchedEffect(source?.key, item.id, reload) {
        val src = source
        if (src == null) {
            error = "找不到这本有声书所属的源，可能已被删除"
            loading = false
            return@LaunchedEffect
        }
        if (reload == 0 && detail != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { AudioRepository.detail(src, item.id, forceRefresh = reload > 0) }
            .onSuccess {
                detail = it.mergedWith(item)
                AudioStore.rememberName(src.key, item.id, it.item.name)
                AudioStore.rememberName(src.key, item.id, item.name)
            }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "详情加载失败" }
        loading = false
    }

    val mergedItem = detail?.item ?: item
    val bookName = readableName(
        mergedItem.name.takeIf { AudioStore.looksLikeTitle(it) } ?: item.name,
        "未知专辑",
    )
    val chapters = detail?.chapters ?: emptyList()
    val progress = remember(item.sourceKey, item.id, chapters.size) {
        AudioStore.progress(item.sourceKey, item.id)
    }
    val resumeIndex = (progress?.chapterIndex ?: 0).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
    val orderedChapters = remember(chapters, descending) {
        if (descending) chapters.indices.reversed().map { it to chapters[it] }
        else chapters.indices.map { it to chapters[it] }
    }
    val isCurrentBook = AudioPlayback.alive &&
        AudioPlayback.item?.id == item.id &&
        AudioPlayback.item?.sourceKey == item.sourceKey

    val coverColors = rememberCoverColors(mergedItem.cover, ReadingDomain.Audio)
    val accent = readingAccent(ReadingDomain.Audio)
    val scheme = MaterialTheme.colorScheme

    fun toggleShelfAction() {
        onShelf = AudioStore.toggleShelf(mergedItem)
        onChanged()
        Toast.makeText(context, if (onShelf) "已加入听书收藏" else "已移出收藏", Toast.LENGTH_SHORT).show()
    }

    fun startPlay() {
        val current = detail ?: return
        if (current.chapters.isNotEmpty()) {
            val sameChapter = progress != null && progress.chapterIndex == resumeIndex
            onPlay(current, resumeIndex, if (sameChapter) progress.positionMs else 0L)
        }
    }

    fun playChapter(originalIdx: Int, startPos: Long) {
        val current = detail ?: return
        onPlay(current, originalIdx, startPos)
    }

    fun enqueueDownload(range: Int) {
        downloadOpen = false
        val src = source ?: return
        if (chapters.isEmpty()) return
        val from = if (range == 2) 0 else resumeIndex
        val to = when (range) {
            0 -> resumeIndex
            1 -> (resumeIndex + 19).coerceAtMost(chapters.lastIndex)
            else -> chapters.lastIndex
        }
        if (from > to) return
        val picked = (from..to).map { chapters[it].name to chapters[it].id }
        DownloadCenter.enqueue(DownloadKind.Audio, src.key, bookName, picked)
        Toast.makeText(context, "已加入离线缓存队列（${picked.size} 集）", Toast.LENGTH_SHORT).show()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.background)) {
        val split = maxWidth >= 580.dp && maxWidth > maxHeight
        ReadingDetailBackdrop(
            colors = coverColors,
            modifier = Modifier.fillMaxWidth().height(if (split) maxHeight else 350.dp),
        )
        if (split) {
            AudioDetailLandscape(
                mergedItem = mergedItem,
                bookName = bookName,
                chapters = chapters,
                orderedChapters = orderedChapters,
                progress = progress,
                resumeIndex = resumeIndex,
                isCurrentBook = isCurrentBook,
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
                onStartPlay = ::startPlay,
                onPlayChapter = ::playChapter,
                onOpenToc = { tocOpen = true },
                onOpenDownload = { downloadOpen = true },
            )
        } else {
            AudioDetailPortrait(
                mergedItem = mergedItem,
                bookName = bookName,
                chapters = chapters,
                orderedChapters = orderedChapters,
                progress = progress,
                resumeIndex = resumeIndex,
                isCurrentBook = isCurrentBook,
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
                onStartPlay = ::startPlay,
                onPlayChapter = ::playChapter,
                onOpenToc = { tocOpen = true },
                onOpenDownload = { downloadOpen = true },
            )
        }
    }

    if (tocOpen) {
        ReadingTocDrawer(
            title = bookName.ifBlank { "节目单" },
            entries = chapters.mapIndexed { idx, ch -> TocEntry(ch.name, idx.toString()) },
            activeIndex = if (isCurrentBook) AudioPlayback.chapterIndex else resumeIndex,
            bottomPadding = bottomPadding + 16.dp,
            onDismiss = { tocOpen = false },
            onPick = { idx ->
                tocOpen = false
                playChapter(idx.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)), 0L)
            },
            descending = descending,
            onToggleDescending = { descending = !descending },
        )
    }

    if (downloadOpen) {
        val remain = chapters.size - resumeIndex
        ReaderSheet("缓存有声节目", onDismiss = { downloadOpen = false }) {
            Text("已缓存的音频将优先本地离线播放，更省流量也更稳定。", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp))
            AudioDownloadOption("缓存当前集", chapters.getOrNull(resumeIndex)?.name.orEmpty().ifBlank { "第 ${resumeIndex + 1} 集" }, accent) { enqueueDownload(0) }
            if (remain >= 20) {
                AudioDownloadOption("缓存后续 20 集", "从当前位置往后批量下载", accent) { enqueueDownload(1) }
            }
            AudioDownloadOption("整部专辑缓存", "共 ${chapters.size} 集，后台分批排队下载", accent) { enqueueDownload(2) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioDetailLandscape(
    mergedItem: ReadingItem,
    bookName: String,
    chapters: List<ReadingChapter>,
    orderedChapters: List<Pair<Int, ReadingChapter>>,
    progress: AudioProgress?,
    resumeIndex: Int,
    isCurrentBook: Boolean,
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
    onStartPlay: () -> Unit,
    onPlayChapter: (Int, Long) -> Unit,
    onOpenToc: () -> Unit,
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
                IconButton(onClick = onOpenToc) { Icon(Icons.AutoMirrored.Outlined.Toc, "快速选集", tint = scheme.onSurface) }
                IconButton(onClick = onOpenDownload) { Icon(Icons.Outlined.Download, "离线缓存", tint = scheme.onSurface) }
            }
            IconButton(onClick = onToggleShelf) {
                Icon(if (onShelf) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder, if (onShelf) "移出收藏" else "加入收藏", tint = if (onShelf) accent else scheme.onSurface)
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
                    AudioAlbumHeroCover(mergedItem.cover, bookName, 112.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(bookName, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (mergedItem.author.isNotBlank()) ReadingMetaPill(text = mergedItem.author)
                            if (mergedItem.remarks.isNotBlank()) ReadingMetaPill(text = mergedItem.remarks, accent = accent)
                            if (chapters.isNotEmpty()) ReadingMetaPill(text = "共 ${chapters.size} 集")
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                AudioPrimaryButtons(chapters, progress != null, chapters.getOrNull(resumeIndex)?.name.orEmpty(), onShelf, accent, onStartPlay, onToggleShelf)
                if (mergedItem.intro.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    AudioSynopsisCard(mergedItem.intro, introExpanded, accent, onToggleIntro)
                }
            }

            Surface(
                modifier = Modifier.weight(0.59f).fillMaxHeight().padding(bottom = 12.dp),
                shape = RoundedCornerShape(22.dp),
                color = readingCardContainer(),
                border = BorderStroke(0.6.dp, readingCardBorder()),
            ) {
                Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
                    AudioPlaylistHeader(
                        chapterCount = chapters.size,
                        hasProgress = progress != null || isCurrentBook,
                        descending = descending,
                        accent = accent,
                        onLocate = {
                            val targetIdx = if (isCurrentBook) AudioPlayback.chapterIndex else resumeIndex
                            val pos = orderedChapters.indexOfFirst { it.first == targetIdx }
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
                        loading -> ReadingLoading("正在加载节目单…")
                        error != null -> ReadingError(error) { onRetry() }
                        chapters.isEmpty() -> ReadingEmpty("这个源没有返回节目列表。")
                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = readingBottomSpacer(bottomPadding)),
                        ) {
                            itemsIndexed(orderedChapters, key = { _, pair -> pair.second.id + "#" + pair.first }) { pos, (originalIdx, ch) ->
                                val isPlayingNow = isCurrentBook && AudioPlayback.chapterIndex == originalIdx
                                val isLastHeard = progress != null && progress.chapterIndex == originalIdx
                                AudioEpisodeRow(
                                    index = originalIdx,
                                    chapter = ch,
                                    isPlayingNow = isPlayingNow,
                                    isActivelyPlaying = isPlayingNow && AudioPlayback.playing,
                                    isLastHeard = isLastHeard,
                                    lastHeardTime = if (isLastHeard) timeText(progress.positionMs) else null,
                                    accent = accent,
                                    showDivider = pos < orderedChapters.lastIndex,
                                    onClick = { onPlayChapter(originalIdx, if (isLastHeard) progress.positionMs else 0L) },
                                )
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
private fun AudioDetailPortrait(
    mergedItem: ReadingItem,
    bookName: String,
    chapters: List<ReadingChapter>,
    orderedChapters: List<Pair<Int, ReadingChapter>>,
    progress: AudioProgress?,
    resumeIndex: Int,
    isCurrentBook: Boolean,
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
    onStartPlay: () -> Unit,
    onPlayChapter: (Int, Long) -> Unit,
    onOpenToc: () -> Unit,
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
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AudioAlbumHeroCover(mergedItem.cover, bookName, 114.dp)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(bookName, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (mergedItem.author.isNotBlank()) {
                                Text("演播 / 作者 · ${mergedItem.author}", Modifier.padding(top = 6.dp), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (mergedItem.remarks.isNotBlank()) ReadingMetaPill(text = mergedItem.remarks, accent = accent)
                                if (chapters.isNotEmpty()) ReadingMetaPill(text = "共 ${chapters.size} 集")
                            }
                        }
                    }
                    if (mergedItem.intro.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        AudioSynopsisCard(mergedItem.intro, introExpanded, accent, onToggleIntro)
                    }
                }
            }

            item(key = "playlist_header") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    AudioPlaylistHeader(
                        chapterCount = chapters.size,
                        hasProgress = progress != null || isCurrentBook,
                        descending = descending,
                        accent = accent,
                        onLocate = {
                            val targetIdx = if (isCurrentBook) AudioPlayback.chapterIndex else resumeIndex
                            val pos = orderedChapters.indexOfFirst { it.first == targetIdx }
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
                loading -> item { ReadingLoading("正在获取节目单…") }
                error != null -> item { ReadingError(error) { onRetry() } }
                chapters.isEmpty() -> item { ReadingEmpty("这个源没有返回可播放的节目。") }
                else -> itemsIndexed(orderedChapters, key = { _, pair -> pair.second.id + "#" + pair.first }) { pos, (originalIdx, ch) ->
                    val isPlayingNow = isCurrentBook && AudioPlayback.chapterIndex == originalIdx
                    val isLastHeard = progress != null && progress.chapterIndex == originalIdx
                    Box(Modifier.padding(horizontal = 12.dp)) {
                        AudioEpisodeRow(
                            index = originalIdx,
                            chapter = ch,
                            isPlayingNow = isPlayingNow,
                            isActivelyPlaying = isPlayingNow && AudioPlayback.playing,
                            isLastHeard = isLastHeard,
                            lastHeardTime = if (isLastHeard) timeText(progress.positionMs) else null,
                            accent = accent,
                            showDivider = pos < orderedChapters.lastIndex,
                            onClick = { onPlayChapter(originalIdx, if (isLastHeard) progress.positionMs else 0L) },
                        )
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
                IconButton(onClick = onOpenToc) { Icon(Icons.AutoMirrored.Outlined.Toc, "快速选集", tint = scheme.onSurface) }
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
                    AudioPrimaryButtons(chapters, progress != null, chapters.getOrNull(resumeIndex)?.name.orEmpty(), onShelf, accent, onStartPlay, onToggleShelf)
                }
            }
        }
    }
}

@Composable
private fun AudioAlbumHeroCover(url: String, title: String, size: Dp) {
    val dark = isReadingDark()
    Box(Modifier.width(size + 12.dp).height(size)) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .size(size * 0.86f)
                .clip(CircleShape)
                .background(if (dark) Color(0xFF0E0F14) else Color(0xFF1F222B))
                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(size * 0.28f)
                    .clip(CircleShape)
                    .background(readingAccent(ReadingDomain.Audio).copy(alpha = 0.75f))
                    .border(2.dp, Color.Black.copy(alpha = 0.4f), CircleShape),
            )
        }
        ReadingCover(url, Modifier.align(Alignment.CenterStart).size(size), radius = 16.dp, title = title, domain = ReadingDomain.Audio)
    }
}

@Composable
private fun AudioPrimaryButtons(
    chapters: List<ReadingChapter>,
    hasProgress: Boolean,
    resumeName: String,
    onShelf: Boolean,
    accent: Color,
    onPlay: () -> Unit,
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
            Text(if (onShelf) "已收藏" else "收藏", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (onShelf) accent else scheme.onSurface)
        }

        val enabled = chapters.isNotEmpty()
        Row(
            Modifier
                .weight(1f)
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (enabled) accent else scheme.surfaceVariant)
                .clickable(enabled = enabled, onClick = onPlay)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (enabled) {
                if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White
            } else scheme.onSurfaceVariant
            Icon(Icons.Rounded.Headphones, null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = when {
                    !enabled -> "暂无节目"
                    !hasProgress -> "开始收听"
                    resumeName.isNotBlank() -> "续听 · $resumeName"
                    else -> "继续收听"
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
private fun AudioSynopsisCard(intro: String, expanded: Boolean, accent: Color, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val clean = remember(intro) { intro.trim().replace(Regex("\\n{3,}"), "\n\n") }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(readingCardContainer()).border(0.6.dp, readingCardBorder(), shape).clickable(onClick = onToggle).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("专辑简介", Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            if (clean.length > 85) Text(if (expanded) "收起" else "展开", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accent)
        }
        Text(clean, Modifier.padding(top = 8.dp), fontSize = 13.sp, lineHeight = 20.sp, color = scheme.onSurfaceVariant, maxLines = if (expanded) 40 else 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AudioPlaylistHeader(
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
        Text("节目单", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        if (chapterCount > 0) Text(" · $chapterCount 集", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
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
private fun AudioEpisodeRow(
    index: Int,
    chapter: ReadingChapter,
    isPlayingNow: Boolean,
    isActivelyPlaying: Boolean,
    isLastHeard: Boolean,
    lastHeardTime: String?,
    accent: Color,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val highlight = isPlayingNow || isLastHeard
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (highlight) accent.copy(alpha = if (dark) 0.16f else 0.10f) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(34.dp), contentAlignment = Alignment.CenterStart) {
                if (isPlayingNow) {
                    AudioWaveBars(playing = isActivelyPlaying, color = accent)
                } else {
                    Text("%02d".format(index + 1), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (highlight) accent else scheme.onSurfaceVariant.copy(alpha = 0.65f))
                }
            }
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = readableName(chapter.name, "第 ${index + 1} 集"),
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                    color = if (highlight) accent else scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isPlayingNow || !lastHeardTime.isNullOrBlank()) {
                    Text(
                        text = if (isPlayingNow) {
                            if (isActivelyPlaying) "正在播放" else "当前已暂停"
                        } else "上次听到 $lastHeardTime",
                        modifier = Modifier.padding(top = 3.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = accent.copy(alpha = 0.85f),
                    )
                }
            }
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(if (highlight) accent else scheme.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    "播放",
                    tint = if (highlight) {
                        if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White
                    } else scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (showDivider && !highlight) {
            HorizontalDivider(Modifier.padding(start = 44.dp, end = 10.dp), thickness = 0.45.dp, color = readingCardBorder().copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun AudioDownloadOption(title: String, subtitle: String, accent: Color, onClick: () -> Unit) {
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
