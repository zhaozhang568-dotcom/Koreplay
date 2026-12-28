package com.github.tvbox.osc.mobile.reading.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ArrowDropUp
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.FilterGroup
import com.orhanobut.hawk.Hawk

/**
 * 首页展示样式，沿用本体影视模块那套（网格 / 大图 / 图文列表 / 紧凑列表 / 纯文字），
 * 点一次换下一种，跟影视首页的样式按钮同一个手感。
 */
enum class ReadingStyle(val key: String, val label: String, val columns: Int) {
    Grid("grid", "网格", 5),
    LargeGrid("largeGrid", "大图", 3),
    List("list", "图文列表", 1),
    List2("list2", "紧凑列表", 1),
    TextList("textList", "纯文字", 1),
    ;

    val isGrid: Boolean get() = this == Grid || this == LargeGrid

    fun next(): ReadingStyle = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(key: String?): ReadingStyle = entries.firstOrNull { it.key == key } ?: Grid
    }
}

/** 样式记忆：和影视模块一样跨页面、跨启动保留 */
object ReadingStylePrefs {
    private const val KEY = "reading_list_style_v1"

    fun load(): ReadingStyle = runCatching { ReadingStyle.of(Hawk.get<String>(KEY, "grid")) }.getOrDefault(ReadingStyle.Grid)

    fun save(style: ReadingStyle) {
        runCatching { Hawk.put(KEY, style.key) }
    }
}

fun readingStyleIcon(style: ReadingStyle): ImageVector = when (style) {
    ReadingStyle.Grid -> Icons.Outlined.GridView
    ReadingStyle.LargeGrid -> Icons.Outlined.ViewModule
    ReadingStyle.List -> Icons.AutoMirrored.Outlined.ViewList
    ReadingStyle.List2 -> Icons.Outlined.ViewAgenda
    ReadingStyle.TextList -> Icons.AutoMirrored.Outlined.FormatListBulleted
}

/** 胶囊：和影视筛选栏那颗 FilterChip 同一套做法（圆角 12、浅色底 + 细边，选中主色底 + 主色边） */
@Composable
fun ReadingPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val isLight = scheme.surface.luminance() > 0.5f
    Box(
        Modifier
            .clip(shape)
            .background(
                if (isLight) {
                    if (selected) scheme.primaryContainer else scheme.surface
                } else {
                    Color.White.copy(alpha = if (selected) 0.22f else 0.10f)
                },
            )
            .border(
                width = if (selected) 1.dp else 0.8.dp,
                color = if (isLight) {
                    if (selected) scheme.primary else scheme.outlineVariant
                } else {
                    Color.White.copy(alpha = if (selected) 0.55f else 0.30f)
                },
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected && isLight) {
                scheme.onPrimaryContainer
            } else if (selected) {
                scheme.primary
            } else {
                scheme.onSurface
            },
            maxLines = 1,
        )
    }
}

/**
 * 首页顶部的分类行：左边分类胶囊（源给什么显示什么，源没有「全部/推荐」就不额外造），
 * 右边两个按钮——筛选面板开关、展示样式切换。
 */
@Composable
fun ReadingClassRow(
    classes: List<Pair<String, String>>,
    currentId: String,
    onSelect: (String) -> Unit,
    filterAvailable: Boolean,
    filterVisible: Boolean,
    onToggleFilter: () -> Unit,
    style: ReadingStyle,
    onPickStyle: (ReadingStyle) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(classes, key = { it.first }) { entry ->
                ReadingPillChip(
                    text = entry.second,
                    selected = entry.first == currentId,
                    onClick = { onSelect(entry.first) },
                )
            }
        }
        if (filterAvailable) {
            IconButton(onClick = onToggleFilter, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Outlined.FilterAlt,
                    contentDescription = "筛选",
                    tint = if (filterVisible) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        // 右上角的四宫格：点开直接选「下方数据的展示形式」，跟七猫那颗按钮同一个位置、同一个样子
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Outlined.GridView,
                    contentDescription = "切换展示形式",
                    tint = if (style.isGrid) scheme.onSurfaceVariant else scheme.primary,
                    modifier = Modifier.size(19.dp),
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                ReadingStyle.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option.label,
                                fontSize = 13.sp,
                                color = if (option == style) scheme.primary else scheme.onSurface,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                readingStyleIcon(option),
                                contentDescription = null,
                                tint = if (option == style) scheme.primary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = {
                            if (option == style) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        onClick = {
                            menuOpen = false
                            onPickStyle(option)
                        },
                    )
                }
            }
        }
        Box(Modifier.width(6.dp))
    }
}


/** 非网格样式下的列表条目（图文列表 / 紧凑列表 / 纯文字） */
@Composable
fun ReadingListItem(
    name: String,
    cover: String,
    author: String,
    remarks: String,
    intro: String,
    style: ReadingStyle,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val radius = RoundedCornerShape(12.dp)
    val card = Modifier
        .fillMaxWidth()
        .clip(radius)
        .background(scheme.surfaceVariant.copy(alpha = 0.28f))
        .clickable(onClick = onClick)
        .padding(10.dp)

    val meta = listOfNotNull(
        author.takeIf { it.isNotBlank() },
        remarks.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val content = listOfNotNull(
        author.takeIf { it.isNotBlank() },
        remarks.takeIf { it.isNotBlank() },
        intro.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    when (style) {
        ReadingStyle.TextList -> Row(card, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (content.isNotBlank()) {
                    Text(
                        text = content,
                        modifier = Modifier.padding(top = 3.dp),
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        ReadingStyle.List2 -> Row(card, verticalAlignment = Alignment.CenterVertically) {
            ReadingCover(cover, Modifier.width(44.dp).height(58.dp), radius = 8.dp, title = name)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    text = name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        modifier = Modifier.padding(top = 3.dp),
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        else -> Row(card) {
            ReadingCover(cover, Modifier.width(72.dp).height(96.dp), radius = 8.dp, title = name)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        modifier = Modifier.padding(top = 4.dp),
                        fontSize = 11.5.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (intro.isNotBlank()) {
                    Text(
                        text = intro,
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 换样式时给一句提示，跟影视首页一样 */
fun toastStyle(context: android.content.Context, style: ReadingStyle) {
    runCatching { Toast.makeText(context, "显示样式：${style.label}", Toast.LENGTH_SHORT).show() }
}

/**
 * 筛选区：一组一行、组内横向滑，没有组名、没有行尾箭头、不弹任何面板；
 * 底色跟页面一致（不铺白底），左边缘和上面的分类行对齐。
 */
@Composable
fun ReadingFilterRows(
    groups: List<FilterGroup>,
    selected: Map<String, String>,
    onSelect: (FilterGroup, String) -> Unit,
) {
    if (groups.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp)) {
        groups.forEach { group ->
            val current = selected[group.key].orEmpty()
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                contentPadding = PaddingValues(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(group.options, key = { group.key + "#" + it.value + "#" + it.name }) { option ->
                    ReadingPillChip(
                        text = option.name,
                        selected = option.value == current,
                        onClick = { onSelect(group, option.value) },
                    )
                }
            }
        }
    }
}