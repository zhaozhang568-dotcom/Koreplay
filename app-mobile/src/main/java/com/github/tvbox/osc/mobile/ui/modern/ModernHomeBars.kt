package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.data.CategoryItem
import com.github.tvbox.osc.mobile.data.ListDisplayStyle
import com.github.tvbox.osc.mobile.ui.home.centerLazyItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.player.CinemaIcons
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import kotlinx.coroutines.flow.first

/** 首页头部：接口 logo（点按切接口、长按刷新）+ 站源名（点按换源）+ 推送/搜索/历史/收藏 */
@Composable
internal fun ModernHomeHeader(
    sourceName: String,
    logoUrl: String,
    onLogoClick: () -> Unit,
    onLogoLongClick: () -> Unit,
    onTitleClick: () -> Unit,
    onSearch: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit,
    onFavorite: () -> Unit,
    height: Dp,
) {
    val palette = modernPalette()
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val haptic = LocalHapticFeedback.current
    val floatingPush by com.github.tvbox.osc.mobile.ui.home.HomePushPreferences.floating.collectAsStateWithLifecycle()
    // 单行：logo · 站源名 ⌄ ……… 推送 搜索 历史 收藏。右侧按钮无底色，34 点按区里 20 的图标，
    // 外层右边距 9 → 最后一个图标右缘落在 16 的页面边距上，和下面分类栏工具钮同一条竖线
    Row(
        Modifier.fillMaxWidth().height(height).padding(start = if (tvMode) 0.dp else ModernTokens.PagePadding, end = if (tvMode) 0.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasLogo = logoUrl.isNotBlank()
        Box(
            Modifier
                .size(if (tvMode) 28.dp else 30.dp)
                .modernClick(
                    pressed = 0.88f,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLogoLongClick()
                    },
                    onClick = onLogoClick,
                )
                .clip(RoundedCornerShape(9.dp))
                .then(if (hasLogo) Modifier else Modifier.background(palette.accentSoft)),
            contentAlignment = Alignment.Center,
        ) {
            val fallback: @Composable () -> Unit = {
                Icon(ModernIcons.Tv, contentDescription = "接口配置", tint = palette.accent, modifier = Modifier.size(17.dp))
            }
            if (hasLogo) {
                SubcomposeAsyncImage(
                    // 30dp 的容器很小，动图 logo 按 120px 解码，避免被降采样成静态单帧
                    model = rememberPicModel(logoUrl, sizePx = 120),
                    contentDescription = "接口配置",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    loading = { },
                    error = { fallback() },
                )
            } else {
                fallback()
            }
        }
        Spacer(Modifier.width(10.dp))
        // 外层吃掉全部剩余宽度；里面的「站源名 ⌄」只按内容宽，过长时省略，右边空白不误触换源
        Box(Modifier.weight(1f).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) {
            Row(
                Modifier.modernClick(
                        pressed = 0.97f,
                        // 站名长按强制刷新接口：不依赖主题图标，换主题也在；点按仍是换源
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLogoLongClick()
                        },
                        onClick = onTitleClick,
                    ).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    sourceName.ifBlank { "T4" },
                    color = palette.label,
                    // 20 太抢眼，压过了下面的分类和内容；17 和右侧 20 的图标视觉重量相当
                    fontSize = if (tvMode) 15.sp else 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(3.dp))
                Icon(ModernIcons.ChevronDown, contentDescription = "切换站源", tint = palette.secondary, modifier = Modifier.size(16.dp))
            }
        }
        if (!floatingPush) ModernIconButton(ModernIcons.Push, "推送", onClick = onPush, size = if (tvMode) 32.dp else 34.dp, iconSize = if (tvMode) 18.dp else 20.dp, filled = false)
        ModernIconButton(ModernIcons.Search, "搜索", onClick = onSearch, size = if (tvMode) 32.dp else 34.dp, iconSize = if (tvMode) 18.dp else 20.dp, filled = false)
        ModernIconButton(ModernIcons.History, "播放历史", onClick = onHistory, size = if (tvMode) 32.dp else 34.dp, iconSize = if (tvMode) 18.dp else 20.dp, filled = false)
        ModernIconButton(ModernIcons.Heart, "我的收藏", onClick = onFavorite, size = if (tvMode) 32.dp else 34.dp, iconSize = if (tvMode) 18.dp else 20.dp, filled = false)
    }
}

/** 分类栏：反色胶囊页签（选中的滚到中间）+ 筛选/样式/全部分类三个圆钮 */
@Composable
internal fun ModernCategoryBar(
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
    val palette = modernPalette()
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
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
    // 右侧工具是 34 的点按区、19 的图标：外层留 8，图标右缘正好落在 16 的页面边距上，和头部的爱心钮对齐
    Row(
        Modifier.fillMaxWidth().height(if (tvMode) 40.dp else 46.dp).padding(start = if (canGoBack) 8.dp else 0.dp, end = if (tvMode) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canGoBack) {
            ModernIconButton(ModernIcons.Back, "返回上一级", onClick = onBack, size = 34.dp, iconSize = 17.dp, filled = false)
        }
        LazyRow(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxHeight().horizontalFadingEdges(start = if (canGoBack) 10.dp else 0.dp, end = 24.dp),
            contentPadding = PaddingValues(start = if (canGoBack) 4.dp else if (tvMode) 0.dp else ModernTokens.PagePadding, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(LocalThemeConfig.current.homeCategorySpacingDp.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 站源分类 id 可能重复，key 附索引防崩溃
            itemsIndexed(classes, key = { index, item -> "${item.id}#$index" }) { _, item ->
                val selected = item.id == selectedTypeId
                CategoryTab(item.name, selected) {
                    if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(item.id)
                }
            }
        }
        if (hasFilters) {
            BarTool(ModernIcons.Filter, if (showFilters) "隐藏筛选" else "显示筛选", active = showFilters, onClick = onToggleFilters)
        }
        BarTool(modernStyleIcon(displayStyle), displayStyle.label, active = false, onClick = onCycleStyle)
        if (classes.size > 5) {
            BarTool(ModernIcons.ChevronDown, "全部分类", active = false, onClick = onOpenPicker)
        }
    }
}

/** 分类栏右侧的无底色工具钮；开启状态用强调色 + 下方小圆点 */
@Composable
private fun BarTool(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val palette = modernPalette()
    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
        ModernIconButton(icon, label, onClick = onClick, size = 34.dp, iconSize = 19.dp, tint = if (active) palette.accent else palette.label, filled = false)
        if (active) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .size(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.accent),
            )
        }
    }
}

/** 分类页签：选中是强调色胶囊（跟主题走），未选中只有文字 */
@Composable
private fun CategoryTab(name: String, selected: Boolean, onClick: () -> Unit) {
    val palette = modernPalette()
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val bg by animateColorAsState(if (selected) palette.accent else palette.accent.copy(alpha = 0f), tween(220), label = "tabBg")
    val fg by animateColorAsState(if (selected) palette.onAccent else palette.secondary, tween(220), label = "tabFg")
    Box(
        Modifier
            .height(if (tvMode) 28.dp else 32.dp)
            .modernClick(pressed = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            // 未选中项没有背景，不能再叠加固定左右留白，否则设置为 0 时视觉间距仍很大。
            // 选中胶囊保留内边距，保证选中态的点击和视觉尺寸。
            .padding(horizontal = if (selected) (if (tvMode) 11.dp else 13.dp) else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            color = fg,
            fontSize = if (tvMode) 13.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
        )
    }
}

internal fun modernStyleIcon(style: ListDisplayStyle): ImageVector = when (style) {
    ListDisplayStyle.Grid, ListDisplayStyle.LargeGrid -> ModernIcons.Grid
    ListDisplayStyle.Banner, ListDisplayStyle.Card -> CinemaIcons.Aspect
    ListDisplayStyle.List, ListDisplayStyle.List2, ListDisplayStyle.TextList -> ModernIcons.ListRows
}
