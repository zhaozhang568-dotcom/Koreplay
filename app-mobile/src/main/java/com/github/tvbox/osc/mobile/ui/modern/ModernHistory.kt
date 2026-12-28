package com.github.tvbox.osc.mobile.ui.modern

import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.data.LibraryViewModel
import com.github.tvbox.osc.mobile.ui.library.formatDuration
import com.github.tvbox.osc.mobile.ui.library.formatRelativeTime
import java.util.Calendar

/** 播放历史：大标题 + 按「今天/昨天/本周…」分组的列表，海报底边带进度条 */
@Composable
fun ModernHistoryScreen(vm: LibraryViewModel, onBack: () -> Unit, onOpenHistory: (HistoryItem) -> Unit) {
    val state by vm.state.collectAsState()
    val palette = modernPalette()
    var confirmClear by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<HistoryItem?>(null) }
    LaunchedEffect(Unit) { vm.loadHistory() }
    val listState = rememberLazyListState()
    val collapsed by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 60 } }
    val sections = remember(state.history) { groupByDay(state.history) }
    // 横屏/平板把列表收在中间，行不会拉得过长
    val width = LocalConfiguration.current.screenWidthDp
    val side = if (width > 720) ((width - 680) / 2).dp else ModernTokens.PagePadding

    Column(Modifier.fillMaxSize().horizontalSafePadding()) {
        ModernNavBar("播放历史", onBack = onBack, collapsed = collapsed) {
            if (state.history.isNotEmpty()) {
                Text("清空", color = palette.accent, fontSize = 16.sp, modifier = Modifier.modernClick { confirmClear = true }.padding(8.dp))
            }
        }
        if (state.history.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ModernEmpty(icon = ModernIcons.History, title = "暂无播放记录", message = "看过的影片会按时间排在这里，方便接着看")
            }
            return@Column
        }
        LazyColumn(state = listState, contentPadding = PaddingValues(start = side, end = side, bottom = 108.dp)) {
            item { ModernLargeTitle("播放历史", subtitle = "${state.history.size} 条记录") }
            sections.forEach { (label, rows) ->
                // 分组标题与卡片里的海报左缘对齐（卡片内边距 12）
                item { Text(label, color = palette.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 7.dp)) }
                itemsIndexed(rows) { index, item ->
                    HistoryRow(
                        item = item,
                        first = index == 0,
                        last = index == rows.lastIndex,
                        onOpen = { onOpenHistory(item) },
                        onDelete = { deleteTarget = item },
                    )
                }
            }
        }
    }

    if (confirmClear) {
        ModernAlert(
            title = "清空所有播放历史？",
            message = "此操作不能撤销",
            confirmLabel = "清空",
            destructive = true,
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                vm.clearHistory()
            },
        )
    }
    deleteTarget?.let { target ->
        ModernAlert(
            title = "删除这条播放历史？",
            message = target.vodInfo.name,
            confirmLabel = "删除",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                vm.deleteHistory(target)
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun HistoryRow(item: HistoryItem, first: Boolean, last: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val palette = modernPalette()
    val top = if (first) 14.dp else 0.dp
    val bottom = if (last) 14.dp else 0.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(palette.card)) {
        Row(Modifier.fillMaxWidth().rowClick(onClick = onOpen).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 60.dp, height = 80.dp).clip(RoundedCornerShape(8.dp))) {
                ModernPoster(item.coverPic, item.vodInfo.name, Modifier.fillMaxSize(), iconSize = 18.dp)
                if (item.hasProgress) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(item.progressRatio).background(palette.accent))
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stripTags(item.vodInfo.name.orEmpty()), color = palette.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val watched = item.watchedText?.let { "看到 ${stripTags(it)}" }
                if (watched != null) {
                    Text(watched, color = palette.accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
                val progress = if (item.hasProgress) {
                    "${formatDuration(item.vodInfo.playPosition / 1000)} / ${formatDuration(item.vodInfo.totalDuration / 1000)}"
                } else null
                val meta = listOfNotNull(item.sourceName?.takeIf { it.isNotEmpty() }, progress, formatRelativeTime(item.updateTime)).joinToString(" · ")
                Text(meta, color = palette.tertiary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
            ModernIconButton(ModernIcons.Trash, "删除", onClick = onDelete, size = 34.dp, iconSize = 17.dp, tint = palette.tertiary, filled = false)
        }
        // 分隔线从片名起（12 内边距 + 60 海报 + 12 间距）
        if (!last) Hairline(start = 84.dp)
    }
}

private fun groupByDay(items: List<HistoryItem>): List<Pair<String, List<HistoryItem>>> {
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val day = 86_400_000L
    return items.groupBy {
        when {
            it.updateTime >= start -> "今天"
            it.updateTime >= start - day -> "昨天"
            it.updateTime >= start - 6 * day -> "本周"
            it.updateTime >= start - 29 * day -> "近一个月"
            else -> "更早"
        }
    }.toList()
}
