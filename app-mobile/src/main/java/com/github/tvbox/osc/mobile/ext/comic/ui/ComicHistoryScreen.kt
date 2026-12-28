package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.github.tvbox.osc.mobile.ext.comic.data.ComicProgress
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 阅读历史：所有有进度的漫画，点一下就接着上次那话那页看。
 * 原来首页的「继续阅读」区块已删掉，入口在首页右上角的时钟图标。
 */
@Composable
internal fun ComicHistoryScreen(
    bottomPadding: Dp,
    onBack: () -> Unit,
    onResume: (ComicProgress) -> Unit,
) {
    var revision by remember { mutableIntStateOf(0) }
    val list = remember(revision) { ComicStore.progressList() }
    val sourceNames = remember { ComicStore.sources().associate { it.key to it.name } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ComicTopBar(title = "阅读历史", onBack = onBack, subtitle = "${list.size} 条记录")
        if (list.isEmpty()) {
            ComicEmpty("还没有阅读记录。\n任意漫画点开看几页，这里就会出现续读入口。")
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = bottomSpacer(bottomPadding),
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.sourceKey + "#" + it.item.id }) { progress ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                            .clickable { onResume(progress) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ComicCover(
                            progress.item.cover,
                            Modifier.width(58.dp).height(78.dp),
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                text = progress.item.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = progress.percentHint,
                                modifier = Modifier.padding(top = 4.dp),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    sourceNames[progress.sourceKey],
                                    timeText(progress.updatedAt),
                                ).joinToString(" · "),
                                modifier = Modifier.padding(top = 4.dp),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun timeText(at: Long): String =
    if (at <= 0L) {
        ""
    } else {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))
    }
