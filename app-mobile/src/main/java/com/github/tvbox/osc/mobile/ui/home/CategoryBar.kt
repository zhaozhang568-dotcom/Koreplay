package com.github.tvbox.osc.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CropLandscape
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.CategoryItem
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.wallpaper.textColor
import com.github.tvbox.osc.mobile.ui.wallpaper.iconColor
import com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperSurface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.data.ListDisplayStyle
import kotlinx.coroutines.flow.first

/** 分类栏：果冻质感页签 + 筛选/样式/分类弹窗三个入口 */
@Composable
fun CategoryBar(
    classes: List<CategoryItem>,
    selectedTypeId: String,
    displayStyle: ListDisplayStyle,
    showFilters: Boolean,
    hasFilters: Boolean,
    canGoBack: Boolean,
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
    onCycleStyle: () -> Unit,
    onToggleFilters: () -> Unit,
    onOpenPicker: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val barHeight = if (tvMode) 40.dp else 50.dp
    // 壁纸模式：行底透明、图标切壁纸色
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val hasWallpaper = wallpaper.isActive
    val listState = rememberLazyListState()
    // 切页回来组合重建时直接就位（无动画）；选分类时把选中 chip 滚到行中央
    var firstLayout by remember { mutableStateOf(true) }

    LaunchedEffect(selectedTypeId, classes.size) {
        val index = classes.indexOfFirst { it.id == selectedTypeId }
        if (index < 0) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        if (firstLayout) {
            firstLayout = false
            listState.scrollToItem(index)
        } else {
            centerLazyItem(listState, index, animate = true)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(wallpaperSurface(scheme.surface)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 从文件夹进来的，前面给一个返回上一层的箭头
        if (canGoBack) {
            BarIcon(
                icon = Icons.AutoMirrored.Rounded.ArrowBackIos,
                contentDescription = "返回上一级",
                tint = if (hasWallpaper) wallpaper.iconColor(isPrimary = false) else scheme.onSurfaceVariant,
                onClick = onBack,
                size = 18.dp,
            )
            Spacer(Modifier.width(4.dp))
        }
        Row(
            Modifier
                .weight(1f)
                .height(barHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                state = listState,
                modifier = Modifier.weight(1f).height(barHeight),
                contentPadding = PaddingValues(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(LocalThemeConfig.current.homeCategorySpacingDp.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 站源分类 id 可能重复（node 源多分类同名），key 附索引防崩溃
                itemsIndexed(classes, key = { index, item -> "${item.id}#$index" }) { _, item ->
                    CategoryChip(
                        name = item.name,
                        selected = item.id == selectedTypeId,
                        onClick = { onSelect(item.id) },
                    )
                }
            }
            Row(
                Modifier
                    .height(barHeight)
                    .padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasFilters) {
                    BarIcon(
                        icon = if (showFilters) Icons.Rounded.FilterAlt else Icons.Rounded.FilterAltOff,
                        contentDescription = if (showFilters) "隐藏筛选" else "显示筛选",
                        tint = if (hasWallpaper) {
                            if (showFilters) wallpaper.iconColor() else wallpaper.iconColor(isPrimary = false)
                        } else if (showFilters) scheme.primary else scheme.onSurfaceVariant,
                        onClick = onToggleFilters,
                    )
                }
                BarIcon(
                    icon = styleIcon(displayStyle),
                    contentDescription = displayStyle.label,
                    tint = if (hasWallpaper) wallpaper.iconColor(isPrimary = false) else scheme.onSurfaceVariant,
                    onClick = onCycleStyle,
                )
                if (classes.size > 5) {
                    BarIcon(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "全部分类",
                        tint = if (hasWallpaper) wallpaper.iconColor(isPrimary = false) else scheme.onSurfaceVariant,
                        onClick = onOpenPicker,
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(name: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    // 壁纸模式：分类 chip 使用半透明玻璃样式
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val hasWallpaper = wallpaper.isActive
    val shape = RoundedCornerShape(20.dp)
    val isLight = scheme.surface.luminance() > 0.5f
    val useLightText = wallpaper.useLightText
    // 壁纸下选中 chip 反色（浅字模式=白玻璃黑字，深字模式=黑玻璃白字），未选中随文字模式
    val jellyBg = when {
        hasWallpaper && selected ->
            if (useLightText) Color.White.copy(alpha = 0.38f) else Color.Black.copy(alpha = 0.35f)
        hasWallpaper ->
            if (useLightText) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.12f)
        selected -> scheme.primary.copy(alpha = 0.38f)
        else -> Color.White.copy(alpha = 0.12f)
    }
    val jellyBorder = when {
        hasWallpaper && selected ->
            if (useLightText) Color.White.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.45f)
        hasWallpaper ->
            if (useLightText) Color.White.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.35f)
        selected -> scheme.primary.copy(alpha = 0.75f)
        else -> Color.White.copy(alpha = 0.35f)
    }
    val topLight = Color.White.copy(alpha = if (selected) 0.28f else 0.22f)
    val textColor = when {
        hasWallpaper && selected -> if (useLightText) Color.Black.copy(alpha = 0.87f) else Color.White
        hasWallpaper -> wallpaper.textColor()
        selected -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }
    // 壁纸白字加轻阴影：浅色区域也清晰；仅白字时加
    val whiteTextShadow = hasWallpaper && (useLightText != selected)
    Box(
        Modifier
            .heightIn(min = if (tvMode) 28.dp else 32.dp)
            .clip(shape)
            .then(
                if (!hasWallpaper && isLight) {
                    Modifier.background(if (selected) scheme.primaryContainer else scheme.surface)
                } else {
                    Modifier.background(
                        Brush.linearGradient(
                            colorStops = arrayOf(0f to topLight, 0.7f to jellyBg),
                            start = Offset.Zero,
                            end = Offset.Infinite,
                        ),
                    )
                },
            )
            .border(
                width = if (selected) 1.2.dp else 0.8.dp,
                color = if (!hasWallpaper && isLight) {
                    if (selected) scheme.primary else scheme.outlineVariant
                } else {
                    jellyBorder
                },
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (tvMode) 10.dp else 12.dp, vertical = if (tvMode) 4.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name,
            fontSize = if (tvMode) 13.sp else 15.sp,
            // 裁掉 CJK 字体上下边距，使文字视觉大小与右侧 20dp 图标协调
            style = androidx.compose.ui.text.TextStyle(
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                shadow = if (whiteTextShadow) {
                    androidx.compose.ui.graphics.Shadow(
                        color = Color.Black.copy(alpha = 0.26f),
                        blurRadius = 1.5f,
                        offset = Offset(0f, 0.5f),
                    )
                } else null,
            ),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun styleIcon(style: ListDisplayStyle): ImageVector = when (style) {
    ListDisplayStyle.Grid -> Icons.Rounded.GridView
    ListDisplayStyle.LargeGrid -> Icons.Rounded.ViewModule
    ListDisplayStyle.Banner -> Icons.Rounded.Slideshow
    ListDisplayStyle.List -> Icons.AutoMirrored.Rounded.ViewList
    ListDisplayStyle.List2 -> Icons.Rounded.ViewAgenda
    ListDisplayStyle.TextList -> Icons.AutoMirrored.Rounded.FormatListBulleted
    ListDisplayStyle.Card -> Icons.Rounded.CropLandscape
}

/** 把 index 项滚到视口中央 */
internal suspend fun centerLazyItem(listState: androidx.compose.foundation.lazy.LazyListState, index: Int, animate: Boolean) {
    val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val viewport = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
    if (info != null && viewport > 0) {
        val delta = (info.offset + info.size / 2f) - viewport / 2f
        if (kotlin.math.abs(delta) < 1f) return
        if (animate) listState.animateScrollBy(delta) else listState.scrollBy(delta)
    } else {
        if (animate) listState.animateScrollToItem(index) else listState.scrollToItem(index)
    }
}
