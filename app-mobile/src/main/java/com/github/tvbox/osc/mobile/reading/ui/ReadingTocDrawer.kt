package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** 目录里的一行：显示名 + 标识（章节 id / 序号） */
data class TocEntry(val name: String, val tag: String)

/**
 * 旗舰级目录抽屉（微信读书 / 起点 / 喜马拉雅 水准）：
 * - 支持一键定位当前章、正序/倒序切换
 * - 章节较多时自动启用「快速搜索章节」+「每 50 章快速分段跳转」
 * - 右侧保留精细像素级高速滚动条
 */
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
    var query by remember { mutableStateOf("") }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val indexed = remember(entries, reversed, query) {
        val base = entries.indices.map { i ->
            val realIndex = if (reversed) entries.lastIndex - i else i
            realIndex to entries[realIndex]
        }
        val key = query.trim()
        if (key.isEmpty()) base
        else base.filter { (idx, entry) ->
            entry.name.contains(key, ignoreCase = true) || "${idx + 1}".contains(key)
        }
    }

    val activePos = remember(indexed, activeIndex) {
        indexed.indexOfFirst { it.first == activeIndex }
    }
    val initialScroll = (activePos - 2).coerceAtLeast(0)
    var selectedChunk by remember(entries.size, descending, reversed) {
        mutableIntStateOf(if (activePos >= 0) activePos / 50 else 0)
    }

    LaunchedEffect(activePos, entries.size, descending, reversed) {
        if (activePos in indexed.indices && query.isEmpty()) {
            state.scrollToItem(initialScroll)
        }
    }

    ReaderSheet(
        title = title,
        onDismiss = onDismiss,
        scrollable = false,
        header = {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(scheme.surfaceVariant)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "共 ${entries.size} 项",
                    color = scheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (activePos in indexed.indices) {
                IconButton(
                    onClick = {
                        query = ""
                        scope.launch { state.animateScrollToItem(initialScroll) }
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Outlined.MyLocation, "定位当前项", Modifier.size(19.dp), tint = scheme.onSurface)
                }
            }
            IconButton(
                onClick = onToggleDescending ?: { reversed = !reversed },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Outlined.SwapVert,
                    "切换正倒序",
                    Modifier.size(20.dp),
                    tint = if (descending || reversed) scheme.primary else scheme.onSurface,
                )
            }
        },
    ) {
        if (entries.size >= 30) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(50))
                    .background(scheme.surfaceVariant)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("搜索章节名或序号…", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        cursorBrush = SolidColor(scheme.primary),
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 13.5.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).clip(CircleShape).clickable { query = "" },
                    )
                }
            }
        }

        if (entries.size > 50 && query.isEmpty()) {
            ChapterRangeBar(
                totalCount = entries.size,
                chunkSize = 50,
                selectedChunk = selectedChunk,
                accent = scheme.primary,
                descending = descending || reversed,
                onSelect = { chunk ->
                    selectedChunk = chunk
                    val target = (chunk * 50).coerceIn(0, (indexed.size - 1).coerceAtLeast(0))
                    scope.launch { state.scrollToItem(target) }
                },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (indexed.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有找到匹配章节", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(start = 12.dp, end = 20.dp),
                    state = state,
                    contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding.coerceIn(12.dp, 28.dp)),
                ) {
                    items(indexed.size, key = { pos -> indexed[pos].first }) { pos ->
                        val (index, entry) = indexed[pos]
                        val active = index == activeIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (active) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .border(
                                    width = if (active) 0.75.dp else 0.dp,
                                    color = if (active) scheme.primary.copy(alpha = 0.35f) else Color.Transparent,
                                    shape = RoundedCornerShape(13.dp),
                                )
                                .semantics { selected = active }
                                .clickable { onPick(index) }
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "%02d".format(index + 1),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.width(34.dp),
                            )
                            Text(
                                text = entry.name.ifBlank { "第 ${index + 1} 项" },
                                modifier = Modifier.weight(1f),
                                fontSize = 14.5.sp,
                                lineHeight = 20.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) scheme.primary else scheme.onSurface,
                            )
                            if (active) {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(scheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "当前项",
                                        modifier = Modifier.size(14.dp),
                                        tint = scheme.onPrimary,
                                    )
                                }
                            }
                        }
                        if (!active && pos < indexed.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 46.dp, end = 10.dp),
                                thickness = 0.4.dp,
                                color = scheme.outlineVariant.copy(alpha = 0.55f),
                            )
                        }
                    }
                }
                TocScrollBar(state, indexed.size, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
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
        Box(
            Modifier
                .offset(y = (maxHeight - height) * progress)
                .width(4.dp)
                .height(height)
                .clip(RoundedCornerShape(50))
                .background(scheme.primary.copy(alpha = 0.45f)),
        )
        fun jump(y: Float) {
            val ratio = (y / constraints.maxHeight.coerceAtLeast(1)).coerceIn(0f, 1f)
            scope.launch { state.scrollToItem((ratio * (total - 1)).toInt().coerceAtLeast(0)) }
        }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(total, constraints) { detectTapGestures { jump(it.y) } }
                .pointerInput(total, constraints) {
                    detectDragGestures { change, _ -> change.consume(); jump(change.position.y) }
                },
        )
    }
}
