package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.github.tvbox.osc.mobile.ext.comic.data.ComicProgress
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.isReadingDark
import com.github.tvbox.osc.mobile.reading.ui.readableName
import com.github.tvbox.osc.mobile.reading.ui.readingAccent
import com.github.tvbox.osc.mobile.reading.ui.readingCardBorder
import com.github.tvbox.osc.mobile.reading.ui.readingCardContainer
import com.github.tvbox.osc.mobile.reading.ui.readingListColumns
import com.github.tvbox.osc.mobile.reading.ui.readingTimeText

/** 漫画阅读历史：响应式单/双列海报卡片 + 一键续看 + 清空确认 */
@Composable
internal fun ComicHistoryScreen(
    bottomPadding: Dp,
    onBack: () -> Unit,
    onResume: (ComicProgress) -> Unit,
) {
    var revision by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val list = remember(revision) { ComicStore.progressList() }
    val sourceNames = remember { ComicStore.sources().associate { it.key to it.name } }
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(ReadingDomain.Comic)
    val dark = isReadingDark()

    Column(Modifier.fillMaxSize()) {
        ComicTopBar(
            title = "阅读历史",
            onBack = onBack,
            subtitle = if (list.isEmpty()) "暂无记录" else "共 ${list.size} 条追漫足迹",
        ) {
            if (list.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text("清空", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                }
            }
        }

        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReadingEmpty(
                    text = "还没有漫画阅读记录。\n点开任意漫画看几页，这里就会出现一键续看入口。",
                    icon = Icons.Outlined.History,
                )
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cols = readingListColumns(maxWidth)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = bottomSpacer(bottomPadding),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.sourceKey + "#" + it.item.id }) { progress ->
                        val shape = RoundedCornerShape(16.dp)
                        val title = readableName(progress.item.name, "未命名")
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .shadow(if (dark) 0.dp else 2.dp, shape, ambientColor = Color.Black.copy(0.05f))
                                .clip(shape)
                                .background(readingCardContainer())
                                .border(0.6.dp, readingCardBorder(), shape)
                                .clickable { onResume(progress) }
                                .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ComicCover(
                                url = progress.item.cover,
                                modifier = Modifier.size(56.dp, 76.dp),
                                radius = 9.dp,
                                title = title,
                            )
                            Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                                Text(
                                    text = title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = progress.percentHint,
                                    modifier = Modifier.padding(top = 5.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        sourceNames[progress.sourceKey],
                                        readingTimeText(progress.updatedAt).takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                    modifier = Modifier.padding(top = 4.dp),
                                    fontSize = 11.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = {
                                ComicStore.removeProgress(progress.sourceKey, progress.item.id)
                                revision += 1
                            }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除记录",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        Dialog(onDismissRequest = { confirmClear = false }) {
            Surface(
                color = scheme.surface,
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 14.dp,
                modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(22.dp)) {
                    Text("清空全部漫画历史？", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "清空后不会影响已追漫的书架收藏。",
                        modifier = Modifier.padding(top = 8.dp),
                        fontSize = 13.5.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { confirmClear = false }) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(scheme.error)
                                .clickable {
                                    list.forEach { ComicStore.removeProgress(it.sourceKey, it.item.id) }
                                    revision += 1
                                    confirmClear = false
                                }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) {
                            Text("清空", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onError)
                        }
                    }
                }
            }
        }
    }
}
