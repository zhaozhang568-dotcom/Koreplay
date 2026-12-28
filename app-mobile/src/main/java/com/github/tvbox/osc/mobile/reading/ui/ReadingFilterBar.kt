package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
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
 */
@Composable
fun ReadingFilterBar(
    groups: List<FilterGroup>,
    selected: Map<String, String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (FilterGroup, String) -> Unit,
    onReset: () -> Unit,
    domain: ReadingDomain = ReadingDomain.Novel,
) {
    if (groups.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val active = ReadingFilters.activeCount(groups, selected)
    val summary = ReadingFilters.summary(groups, selected)
    val shape = RoundedCornerShape(14.dp)

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(readingCardContainer())
                .border(0.6.dp, readingCardBorder(), shape)
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Tune,
                contentDescription = null,
                tint = if (active > 0) accent else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "筛选",
                modifier = Modifier.padding(start = 6.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active > 0) accent else scheme.onSurface,
            )
            if (active > 0) {
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text("$active", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
            Text(
                text = if (summary.isBlank()) "按分类条件精确筛选" else summary,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                fontSize = 11.5.sp,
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
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "收起筛选" else "展开筛选",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(shape)
                    .background(readingCardContainer())
                    .border(0.6.dp, readingCardBorder(), shape)
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                groups.forEach { group ->
                    val current = selected[group.key].orEmpty()
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = group.name,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
                            fontSize = 11.5.sp,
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
                                ReadingPillChip(
                                    text = option.name,
                                    selected = option.value == current,
                                    onClick = { onSelect(group, option.value) },
                                    accent = accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
