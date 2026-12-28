package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** 目录里的一行：显示名 + 标识（章节 id / 序号） */
data class TocEntry(val name: String, val tag: String)

@Composable
fun ReadingTocDrawer(
    title: String,
    entries: List<TocEntry>,
    activeIndex: Int,
    bottomPadding: Dp,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
    descending: Boolean = false,
    onToggleDescending: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var reversed by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val current = if (reversed) entries.lastIndex - activeIndex else activeIndex
    val first = (current - 1).coerceAtLeast(0)
    LaunchedEffect(current, entries.size, descending, reversed) {
        if (activeIndex in entries.indices) state.scrollToItem(first)
    }
    ReaderSheet(
        title = title,
        onDismiss = onDismiss,
        scrollable = false,
        header = {
            Text("${entries.size} 项", color = scheme.onSurfaceVariant, fontSize = 13.sp)
            if (activeIndex in entries.indices) {
                IconButton(onClick = { scope.launch { state.scrollToItem(first) } }) {
                    Icon(Icons.Outlined.MyLocation, "定位当前项", Modifier.size(21.dp))
                }
            }
            IconButton(onClick = onToggleDescending ?: { reversed = !reversed }) {
                Icon(Icons.Outlined.SwapVert, "切换顺序", tint = if (descending || reversed) scheme.primary else scheme.onSurface)
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().padding(start = 12.dp, end = 18.dp), state = state,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = bottomPadding.coerceIn(8.dp, 24.dp))) {
                items(entries.size) { position ->
                    val index = if (reversed) entries.lastIndex - position else position
                    val entry = entries[index]
                    val active = index == activeIndex
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (active) scheme.primary.copy(alpha = .11f) else Color.Transparent)
                            .semantics { selected = active }.clickable { onPick(index) }
                            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(entry.name.ifBlank { "第 ${index + 1} 项" }, Modifier.weight(1f),
                            fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) scheme.primary else scheme.onSurface)
                        if (active) Icon(Icons.Outlined.Check, "当前项", Modifier.size(19.dp), tint = scheme.primary)
                    }
                }
            }
            TocScrollBar(state, entries.size, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

/** 指针坐标和轨道长度都按像素计算，避免高密度屏幕上滑到一半就跳到底。 */
@Composable
fun TocScrollBar(state: LazyListState, total: Int, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.width(20.dp), contentAlignment = Alignment.TopCenter) {
        val visible = state.layoutInfo.visibleItemsInfo.size
        if (visible == 0 || (!state.canScrollBackward && !state.canScrollForward)) return@BoxWithConstraints
        val height = (maxHeight * (visible.toFloat() / total.coerceAtLeast(1))).coerceAtLeast(36.dp).coerceAtMost(maxHeight)
        val travel = (total - visible).coerceAtLeast(1)
        val progress = (state.firstVisibleItemIndex.toFloat() / travel).coerceIn(0f, 1f)
        Box(Modifier.offset(y = (maxHeight - height) * progress).width(4.dp).height(height)
            .clip(RoundedCornerShape(50)).background(scheme.onSurface.copy(alpha = .34f)))
        fun jump(y: Float) {
            val ratio = (y / constraints.maxHeight.coerceAtLeast(1)).coerceIn(0f, 1f)
            scope.launch { state.scrollToItem((ratio * (total - 1)).toInt().coerceAtLeast(0)) }
        }
        Box(Modifier.fillMaxSize()
            .pointerInput(total, constraints) { detectTapGestures { jump(it.y) } }
            .pointerInput(total, constraints) {
                detectDragGestures { change, _ -> change.consume(); jump(change.position.y) }
            })
    }
}
