package com.github.tvbox.osc.mobile.ext.novel.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.ReadingCover
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingError
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer

/**
 * 小说详情：封面信息 + 目录（章节列表）+ 继续阅读。
 * 章节列表就是阅读器的「目录」，这里点任意一章直接进阅读器。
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
    var detail by remember(item.id) { mutableStateOf<ReadingDetail?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var reload by remember(item.id) { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(false) }
    var onShelf by remember(item.id) { mutableStateOf(NovelStore.onShelf(item.sourceKey, item.id)) }

    LaunchedEffect(item.id, reload) {
        val src = source
        if (src == null) {
            error = "找不到这本书所属的源，可能已被删除"
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { NovelRepository.detail(src, item.id) }
            .onSuccess { detail = it }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "详情加载失败" }
        loading = false
    }

    val chapters = detail?.chapters ?: emptyList()
    val progress = NovelStore.progress(item.sourceKey, item.id)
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
                    text = item.name,
                    modifier = Modifier.weight(1f),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = {
                    onShelf = NovelStore.toggleShelf(item)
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
                ReadingCover(item.cover, Modifier.width(100.dp).height(134.dp), title = item.name)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        text = item.name,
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
                        onRead(current, resumeIndex, progress?.offset ?: 0)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                enabled = chapters.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = when {
                        chapters.isEmpty() -> "暂无章节"
                        progress == null -> "开始阅读"
                        else -> "继续阅读 ${chapters.getOrNull(resumeIndex)?.name.orEmpty()}".trim()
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
            val active = progress != null && progress.chapterId == chapter.id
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
                        onRead(current, original.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)), 0)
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
}
