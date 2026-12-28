package com.github.tvbox.osc.mobile.reading.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.FilterGroup
import com.orhanobut.hawk.Hawk

/**
 * 首页展示样式（网格 / 大图 / 图文列表 / 紧凑列表 / 纯文字），
 * 列数改为响应式按屏幕宽度动态计算，见 [readingGridColumns]。
 */
enum class ReadingStyle(val key: String, val label: String, val columns: Int) {
    Grid("grid", "精致网格", 3),
    LargeGrid("largeGrid", "大图陈列", 2),
    List("list", "图文杂志", 1),
    List2("list2", "紧凑列表", 1),
    TextList("textList", "纯文目录", 1),
    ;

    val isGrid: Boolean get() = this == Grid || this == LargeGrid

    fun next(): ReadingStyle = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(key: String?): ReadingStyle = entries.firstOrNull { it.key == key } ?: Grid
    }
}

/** 样式记忆：跨页面、跨启动保留 */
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

/**
 * 旗舰级首页顶栏（小说 / 漫画 / 听书共用，自动随领域变色、随横竖屏变形）：
 * - 竖屏：左侧精致换源胶囊（领域徽标 + 站点名 + 下拉箭头），右侧搜索、书架（带角标）、下载、历史微圆钮；
 * - 横屏宽屏（>= 580dp）：中间展开「搜索胶囊栏」，书架/历史以清爽胶囊按钮排布，大屏利用率极高。
 */
@Composable
fun ReadingHomeTopBar(
    domain: ReadingDomain,
    sourceName: String?,
    shelfCount: Int,
    onPickSource: () -> Unit,
    onSearch: () -> Unit,
    onShelf: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        val wide = maxWidth >= 560.dp
        val btnSize = if (wide) 38.dp else 34.dp
        val actionGap = if (wide) 8.dp else 6.dp
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(actionGap),
        ) {
            // 左侧换源胶囊：竖屏独享左侧全部剩余宽度，杜绝源名被挤压成省略号
            Box(
                modifier = if (wide) Modifier.widthIn(min = 124.dp, max = 240.dp) else Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier
                        .height(if (wide) 38.dp else 36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (dark) scheme.surfaceVariant.copy(alpha = 0.78f)
                            else scheme.surface,
                        )
                        .border(0.8.dp, readingCardBorder(), RoundedCornerShape(50))
                        .clickable(onClick = onPickSource)
                        .padding(start = 5.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(if (wide) 28.dp else 26.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = if (dark) 0.24f else 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = domain.icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(if (wide) 16.dp else 15.dp),
                        )
                    }
                    Text(
                        text = sourceName?.takeIf { it.isNotBlank() } ?: "选择${domain.label}源",
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(start = 7.dp, end = 2.dp),
                        fontSize = if (wide) 15.sp else 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "切换${domain.label}源",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            if (wide) {
                // 横屏/平板：嵌入优雅的搜索触发胶囊
                Row(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(50))
                        .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.56f else 0.72f))
                        .border(0.6.dp, readingCardBorder(), RoundedCornerShape(50))
                        .clickable(onClick = onSearch)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = "搜索",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = "搜索${domain.label}名称、作者…",
                        modifier = Modifier.padding(start = 8.dp),
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                TopCircleAction(
                    icon = Icons.Rounded.Search,
                    description = "搜索",
                    size = btnSize,
                    onClick = onSearch,
                )
            }

            // 书架入口（带微角标）
            Box {
                TopCircleAction(
                    icon = Icons.Outlined.Bookmarks,
                    description = "书架",
                    size = btnSize,
                    tint = if (shelfCount > 0) accent else scheme.onSurface,
                    label = if (wide) (if (shelfCount > 0) "书架 $shelfCount" else "书架") else null,
                    onClick = onShelf,
                )
                if (!wide && shelfCount > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 1.dp, end = 1.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .padding(horizontal = 4.dp, vertical = 0.5.dp),
                    ) {
                        Text(
                            text = if (shelfCount > 99) "99+" else "$shelfCount",
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White,
                        )
                    }
                }
            }

            DownloadEntryButton(size = btnSize, onClick = onDownloads)

            TopCircleAction(
                icon = Icons.Outlined.History,
                description = "历史",
                size = btnSize,
                label = if (wide) "历史" else null,
                onClick = onHistory,
            )
        }
    }
}

@Composable
private fun TopCircleAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 36.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    label: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val bg = if (dark) scheme.surfaceVariant.copy(alpha = 0.70f) else scheme.surface
    val shape = RoundedCornerShape(50)
    if (label != null) {
        Row(
            Modifier
                .height(size)
                .clip(shape)
                .background(bg)
                .border(0.6.dp, readingCardBorder(), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(17.dp))
            Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1)
        }
    } else {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(bg)
                .border(0.6.dp, readingCardBorder(), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

/** 胶囊筛选/分类标签 */
@Composable
fun ReadingPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) {
                    accent.copy(alpha = if (dark) 0.22f else 0.13f)
                } else {
                    if (dark) scheme.surfaceVariant.copy(alpha = 0.40f)
                    else scheme.surfaceVariant.copy(alpha = 0.52f)
                },
            )
            .border(
                width = if (selected) 1.dp else 0.5.dp,
                color = if (selected) accent.copy(alpha = 0.65f) else Color.Transparent,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.5.dp),
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else scheme.onSurface.copy(alpha = 0.82f),
            maxLines = 1,
        )
    }
}

/**
 * 首页分类导航行：编辑风下划线页签（微信读书 / B漫 / 喜马拉雅） + 筛选按钮 + 视图排版切换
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
    domain: ReadingDomain = ReadingDomain.Novel,
    activeFilterCount: Int = 0,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(classes, key = { it.first }) { entry ->
                val selected = entry.first == currentId
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(entry.first) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = entry.second,
                        fontSize = if (selected) 15.5.sp else 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .width(if (selected) 18.dp else 0.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(if (selected) accent else Color.Transparent),
                    )
                }
            }
        }

        if (filterAvailable) {
            Row(
                Modifier
                    .padding(end = 6.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (filterVisible || activeFilterCount > 0) accent.copy(alpha = if (dark) 0.20f else 0.12f)
                        else scheme.surfaceVariant.copy(alpha = if (dark) 0.45f else 0.62f),
                    )
                    .clickable(onClick = onToggleFilter)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Outlined.Tune,
                    contentDescription = "筛选",
                    tint = if (filterVisible || activeFilterCount > 0) accent else scheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = if (activeFilterCount > 0) "筛选 $activeFilterCount" else "筛选",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (filterVisible || activeFilterCount > 0) accent else scheme.onSurfaceVariant,
                )
            }
        }

        Box {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.45f else 0.62f))
                    .clickable { menuOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    readingStyleIcon(style),
                    contentDescription = "切换展示形式",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(16.dp),
            ) {
                ReadingStyle.entries.forEach { option ->
                    val chosen = option == style
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option.label,
                                fontSize = 13.5.sp,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (chosen) accent else scheme.onSurface,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                readingStyleIcon(option),
                                contentDescription = null,
                                tint = if (chosen) accent else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = {
                            if (chosen) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = accent,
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
    }
}

/** 杂志风列表条目（图文杂志 / 紧凑列表 / 纯文目录），兼顾单列与横屏双列 */
@Composable
fun ReadingListItem(
    name: String,
    cover: String,
    author: String,
    remarks: String,
    intro: String,
    style: ReadingStyle,
    domain: ReadingDomain = ReadingDomain.Novel,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()
    val shape = RoundedCornerShape(16.dp)
    val title = readableName(name, "未命名")
    val cardModifier = Modifier
        .fillMaxWidth()
        .shadow(
            elevation = if (dark) 0.dp else 2.dp,
            shape = shape,
            ambientColor = Color.Black.copy(0.06f),
            spotColor = Color.Black.copy(0.06f),
        )
        .clip(shape)
        .background(readingCardContainer())
        .border(0.6.dp, readingCardBorder(), shape)
        .clickable(onClick = onClick)

    when (style) {
        ReadingStyle.TextList -> Row(
            cardModifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.72f)),
            )
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(
                    author.takeIf { it.isNotBlank() },
                    remarks.takeIf { it.isNotBlank() },
                    intro.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        modifier = Modifier.padding(top = 3.dp),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        ReadingStyle.List2 -> Row(
            cardModifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val w = if (domain == ReadingDomain.Audio) 50.dp else 46.dp
            val h = if (domain == ReadingDomain.Audio) 50.dp else 62.dp
            ReadingCover(
                url = cover,
                modifier = Modifier.size(w, h),
                radius = if (domain == ReadingDomain.Audio) 11.dp else 8.dp,
                title = title,
                domain = domain,
            )
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    author.takeIf { it.isNotBlank() },
                    remarks.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        modifier = Modifier.padding(top = 4.dp),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        else -> Row(
            cardModifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            val w = if (domain == ReadingDomain.Audio) 82.dp else 72.dp
            val h = if (domain == ReadingDomain.Audio) 82.dp else 98.dp
            ReadingCover(
                url = cover,
                modifier = Modifier.size(w, h),
                radius = if (domain == ReadingDomain.Audio) 13.dp else 9.dp,
                title = title,
                domain = domain,
            )
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (author.isNotBlank() || remarks.isNotBlank()) {
                    Row(
                        Modifier.padding(top = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (author.isNotBlank()) {
                            Text(
                                text = author,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (remarks.isNotBlank()) {
                            ReadingMetaPill(text = remarks, accent = accent)
                        }
                    }
                }
                if (intro.isNotBlank()) {
                    Text(
                        text = intro.trim().replace(Regex("\\s+"), " "),
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 换样式时给一句提示 */
fun toastStyle(context: android.content.Context, style: ReadingStyle) {
    runCatching { Toast.makeText(context, "视图切换为：${style.label}", Toast.LENGTH_SHORT).show() }
}

/**
 * 筛选区：支持丝滑展开收起、领域强调色胶囊，以及已选条件时的一键重置。
 */
@Composable
fun ReadingFilterRows(
    groups: List<FilterGroup>,
    selected: Map<String, String>,
    onSelect: (FilterGroup, String) -> Unit,
    domain: ReadingDomain = ReadingDomain.Novel,
    visible: Boolean = true,
) {
    if (groups.isEmpty()) return
    val accent = readingAccent(domain)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            groups.forEach { group ->
                val current = selected[group.key].orEmpty()
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(group.options, key = { group.key + "#" + it.value + "#" + it.name }) { option ->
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
