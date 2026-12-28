package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ArrowDropUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.FilterGroup
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters

/**
 * 分类筛选条（小说 / 漫画 / 听书共用）。
 *
 * 版式按「一行组名 + 下面一整排胶囊」来排：组名单独一行、胶囊统一从左边距 14dp 起，
 * 不会因为组名长短不一而参差不齐。收起后只留一行摘要，展开后底部还有「收起」。
 */
@Composable
fun ReadingFilterBar(
    groups: List<FilterGroup>,
    selected: Map<String, String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (FilterGroup, String) -> Unit,
    onReset: () -> Unit,
) {
    if (groups.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val active = ReadingFilters.activeCount(groups, selected)
    val summary = ReadingFilters.summary(groups, selected)
    val shape = RoundedCornerShape(12.dp)

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(scheme.surfaceVariant.copy(alpha = 0.30f))
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Tune,
                contentDescription = null,
                tint = if (active > 0) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "筛选",
                modifier = Modifier.padding(start = 6.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (active > 0) scheme.primary else scheme.onSurface,
            )
            if (active > 0) {
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(scheme.primary.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text("$active", fontSize = 10.sp, color = scheme.primary)
                }
            }
            Text(
                text = if (summary.isBlank()) "点这里按条件筛选" else summary,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (active > 0) {
                Text(
                    text = "重置",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onReset)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    fontSize = 11.sp,
                    color = scheme.primary,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ArrowDropUp else Icons.Outlined.ArrowDropDown,
                contentDescription = if (expanded) "收起筛选" else "展开筛选",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(shape)
                    .background(scheme.surfaceVariant.copy(alpha = 0.20f))
                    .padding(vertical = 6.dp),
            ) {
                groups.forEach { group ->
                    val current = selected[group.key].orEmpty()
                    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        Text(
                            text = group.name,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 5.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                group.options,
                                key = { group.key + "#" + it.value + "#" + it.name },
                            ) { option ->
                                val chosen = option.value == current
                                Box(
                                    Modifier
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(if (chosen) scheme.primary else scheme.surface)
                                        .then(
                                            if (chosen) {
                                                Modifier
                                            } else {
                                                Modifier.border(
                                                    1.dp,
                                                    scheme.onSurface.copy(alpha = 0.10f),
                                                    RoundedCornerShape(50),
                                                )
                                            },
                                        )
                                        .clickable { onSelect(group, option.value) }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = option.name,
                                        fontSize = 12.sp,
                                        color = if (chosen) scheme.onPrimary else scheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggle)
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("收起", fontSize = 11.sp, color = scheme.primary)
                    Icon(
                        Icons.Outlined.ArrowDropUp,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
