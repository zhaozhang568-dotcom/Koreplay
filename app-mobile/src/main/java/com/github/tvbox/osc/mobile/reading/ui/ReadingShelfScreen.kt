package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem

/**
 * 独立的「书架」页：小说 / 漫画两个扩展共用。
 * 顶栏返回，3 列封面墙，每个封面右上角一个小 × 直接移出书架。
 */
@Composable
fun ReadingShelfScreen(
    title: String,
    items: List<ReadingItem>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
    onRemove: (ReadingItem) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ReadingTopBar(title = title, subtitle = "${items.size} 本", onBack = onBack)
        if (items.isEmpty()) {
            ReadingEmpty("书架还是空的。在书的详情页或阅读页点右上角星标，就能收进来。")
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 4.dp,
                bottom = readingBottomSpacer(bottomPadding),
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.sourceKey + "/" + it.id }) { item ->
                Box {
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { onOpen(item) }) {
                        ReadingCover(item.cover, Modifier.fillMaxWidth().aspectRatio(0.72f), title = item.name)
                        Text(
                            text = item.name,
                            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.remarks.ifBlank { item.author },
                            modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(22.dp)
                            .clip(RoundedCornerShape(50))
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f))
                            .clickable { onRemove(item) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "移出书架",
                            tint = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}
