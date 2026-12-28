package com.github.tvbox.osc.mobile.ext.audio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Toc
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.mobile.ext.audio.data.AudioRepository
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.ReadingCover
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingError
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingTocDrawer
import com.github.tvbox.osc.mobile.reading.ui.TocEntry
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer
import com.github.tvbox.osc.mobile.reading.ui.readableName

/** 听书详情：信息 + 目录（章节）+ 开始/继续收听 */
@Composable
internal fun AudioDetailScreen(
    source: ReadingSource?,
    item: ReadingItem,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlay: (ReadingDetail, Int, Long) -> Unit,
    onChanged: () -> Unit,
) {
    var detail by remember(item.id) { mutableStateOf<ReadingDetail?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var reload by remember(item.id) { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(false) }
    var onShelf by remember(item.id) { mutableStateOf(AudioStore.onShelf(item.sourceKey, item.id)) }
    var downloadOpen by remember(item.id) { mutableStateOf(false) }
    var tocOpen by remember(item.id) { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    LaunchedEffect(item.id, reload) {
        val src = source
        if (src == null) {
            error = "找不到这本书所属的源，可能已被删除"
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { AudioRepository.detail(src, item.id) }
            .onSuccess {
                detail = it.mergedWith(item)
                // 书名缺/是 URL 时，顺手记住一个好名字，后面播放页也用得上
                AudioStore.rememberName(src.key, item.id, it.item.name)
                AudioStore.rememberName(src.key, item.id, item.name)
            }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "详情加载失败" }
        loading = false
    }

    val bookName = detail?.item?.name?.takeIf { AudioStore.looksLikeTitle(it) } ?: item.name
    val chapters = detail?.chapters ?: emptyList()
    val progress = AudioStore.progress(item.sourceKey, item.id)
    val resumeIndex = (progress?.chapterIndex ?: 0).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 0.dp,
            bottom = readingBottomSpacer(bottomPadding),
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "返回") }
                Text(
                    text = readableName(bookName, "未知书名"),
                    modifier = Modifier.weight(1f),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { tocOpen = true }) {
                    Icon(
                        Icons.Outlined.Toc,
                        contentDescription = "目录",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { downloadOpen = true }) {
                    Icon(
                        Icons.Outlined.Download,
                        contentDescription = "下载",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = {
                    onShelf = AudioStore.toggleShelf(item)
                    onChanged()
                }) {
                    Icon(
                        imageVector = if (onShelf) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (onShelf) "移出书架" else "加入书架",
                        tint = if (onShelf) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth()) {
                ReadingCover(item.cover, Modifier.width(100.dp).height(134.dp), title = bookName)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        text = readableName(bookName, "未知书名"),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            item.author.takeIf(String::isNotBlank),
                            item.remarks.takeIf(String::isNotBlank),
                            if (chapters.isNotEmpty()) "${chapters.size} 章" else null,
                        ).joinToString(" · "),
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                    Text(
                        text = item.intro,
                        modifier = Modifier.padding(top = 8.dp),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Button(
                onClick = {
                    val current = detail ?: return@Button
                    if (current.chapters.isNotEmpty()) {
                        val sameChapter = progress != null && progress.chapterIndex == resumeIndex
                        onPlay(current, resumeIndex, if (sameChapter) progress.positionMs else 0L)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                enabled = chapters.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = when {
                        chapters.isEmpty() -> "暂无章节"
                        progress == null -> "开始收听"
                        else -> "继续收听 ${chapters.getOrNull(resumeIndex)?.name.orEmpty()}".trim()
                    },
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("目录", modifier = Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { descending = !descending }) {
                    Text(if (descending) "倒序" else "正序", fontSize = 12.sp)
                }
            }
        }

        val message = error
        when {
            loading -> item(span = { GridItemSpan(maxLineSpan) }) { ReadingLoading() }
            message != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                ReadingError(message) { reload += 1 }
            }
            chapters.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                ReadingEmpty("这个源没有返回章节。检查 ac=detail 里的 vod_play_url。")
            }
        }

        val shown = if (descending) chapters.reversed() else chapters
        itemsIndexed(shown, key = { index, chapter -> chapter.id + "#" + index }) { index, chapter ->
            val original = if (descending) chapters.size - 1 - index else index
            val active = progress != null && progress.chapterName == chapter.name
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    )
                    .clickable {
                        val current = detail ?: return@clickable
                        onPlay(current, original.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)), 0L)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = chapter.name,
                    fontSize = 12.sp,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (tocOpen) {
        val ordered = if (descending) chapters.reversed() else chapters
        ReadingTocDrawer(
            title = bookName.ifBlank { "目录" },
            entries = ordered.mapIndexed { index, chapter ->
                TocEntry(chapter.name, (if (descending) chapters.size - 1 - index else index).toString())
            },
            activeIndex = run {
                val current = progress?.chapterIndex ?: resumeIndex
                if (descending) (chapters.size - 1 - current) else current
            },
            bottomPadding = bottomPadding + 72.dp,
            onDismiss = { tocOpen = false },
            onPick = { index ->
                tocOpen = false
                val current = detail ?: return@ReadingTocDrawer
                val original = if (descending) chapters.size - 1 - index else index
                onPlay(current, original.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)), 0L)
            },
            descending = descending,
            onToggleDescending = { descending = !descending },
        )
    }

    if (downloadOpen) {
        AlbumDownloadDialog(
            chapterName = chapters.getOrNull(resumeIndex)?.name.orEmpty(),
            canBatch = chapters.size - resumeIndex > 20,
            onDismiss = { downloadOpen = false },
            onPick = { range ->
                downloadOpen = false
                val src = source ?: return@AlbumDownloadDialog
                val from = resumeIndex
                val to = when (range) {
                    0 -> resumeIndex
                    1 -> (resumeIndex + 19).coerceAtMost(chapters.size - 1)
                    else -> chapters.size - 1
                }
                if (from > to) return@AlbumDownloadDialog
                val picked = (from..to).map { index -> chapters[index].name to chapters[index].id }
                DownloadCenter.enqueue(DownloadKind.Audio, src.key, bookName, picked)
                Toast.makeText(
                    context,
                    "已加入下载队列（${picked.size} 章），在「下载管理」里看进度",
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }
}

/** 听书下载范围：当前章 / 后续 20 章 / 整本 */
@Composable
private fun AlbumDownloadDialog(
    chapterName: String,
    canBatch: Boolean,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.9f),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("下载到本地", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "存到 文件管理/Android/data/<包名>/files/audio/，有本地文件时优先播本地",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                )
                AlbumDownloadRow("当前章节", chapterName.ifBlank { "本章" }) { onPick(0) }
                AlbumDownloadRow("后续 20 章", "接着当前章往后下 20 章", enabled = canBatch) { onPick(1) }
                AlbumDownloadRow("整本下载", "章节多会慢，后台会排队继续下") { onPick(2) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        }
    }
}

@Composable
private fun AlbumDownloadRow(title: String, subtitle: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Download,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
