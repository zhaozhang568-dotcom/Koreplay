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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.ui.ReadingCover
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer
import com.github.tvbox.osc.mobile.reading.ui.readingTimeText

/** 阅读历史：点条目直接续读，右侧可删 */
@Composable
internal fun NovelHistoryScreen(
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
) {
    var revision by remember { mutableIntStateOf(0) }
    val list = remember(revision) { NovelStore.progressList() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "返回") }
            Text(
                text = "阅读历史",
                modifier = Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (list.isNotEmpty()) {
                Text(
                    text = "清空",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            list.forEach { NovelStore.removeProgress(it.sourceKey, it.item.id) }
                            revision += 1
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                ReadingEmpty("还没有阅读记录。\n打开一本书读几章，这里就会出现。")
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = readingBottomSpacer(bottomPadding),
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.sourceKey + "#" + it.item.id }) { record ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                            .clickable { onOpen(record.item) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ReadingCover(record.item.cover, Modifier.width(46.dp).height(62.dp), title = record.item.name)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                text = record.item.name,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = record.hint,
                                modifier = Modifier.padding(top = 4.dp),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = readingTimeText(record.updatedAt),
                                modifier = Modifier.padding(top = 2.dp),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            NovelStore.removeProgress(record.sourceKey, record.item.id)
                            revision += 1
                        }) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "删除记录",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
