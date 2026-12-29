@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.github.tvbox.osc.mobile.ui.navigation

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.theme.*
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import kotlin.math.abs
import kotlin.math.floor

data class NavigationItem(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector = icon,
    val available: Boolean = true,
    val unavailableReason: String? = null,
    /** 用户选的图片图标，非空时优先于矢量图标 */
    val imageModel: Any? = null,
    val optional: Boolean = false,
    /** Some destinations open an existing secondary page instead of switching a main tab. */
    val action: NavQuickAction? = null,
)

fun libraryNavigationItems(): List<NavigationItem> = listOf(
    NavigationItem("history", "历史", Icons.Outlined.History, Icons.Rounded.History,
        optional = true, action = NavQuickAction.HISTORY),
    NavigationItem("favorites", "收藏", Icons.Outlined.StarBorder, Icons.Rounded.Star,
        optional = true, action = NavQuickAction.FAVORITES),
)

internal fun NavigationItem.isVisibleIn(config: NavigationConfig): Boolean =
    key == "home" || key == "settings" ||
        ((!optional || key in config.optionalItems) && key !in config.hidden)

/** 应用自定义简称与图标：模块图标借条目矢量，图片图标走本地文件，其余按内置名字解析 */
internal fun NavigationItem.withOverride(override: NavItemOverride?, pool: List<NavigationItem>, context: Context): NavigationItem {
    if (override == null) return this
    val label = override.label.takeIf { it.isNotBlank() } ?: this.label
    val ref = override.icon
    if (ref.isEmpty()) return copy(label = label)
    NavigationIconImages.fileOf(context, ref)?.let { return copy(label = label, imageModel = it) }
    if (NavigationIconImages.isModule(ref)) {
        val target = pool.firstOrNull { it.key == ref.removePrefix(NavigationIconImages.MODULE_PREFIX) }
        if (target != null) return copy(label = label, icon = target.icon, activeIcon = target.activeIcon, imageModel = null)
    }
    val icons = navigationIcons(ref) ?: return copy(label = label)
    return copy(label = label, icon = icons.first, activeIcon = icons.second, imageModel = null)
}

/** Shared by the shell and preview so enlarged fonts reserve the same space as the actual bar. */
@Composable
fun navigationBarHeight(config: NavigationConfig): Dp {
    val labelHeight = with(LocalDensity.current) { (config.labelSizeSp + 3).sp.toDp() }
    val content = if (config.labels == NavLabels.NEVER) config.iconSizeDp.dp
        else if (config.horizontalLabels) maxOf(config.iconSizeDp.dp, labelHeight)
        else config.iconSizeDp.dp + config.labelGapDp.dp + labelHeight
    return maxOf(48.dp, config.heightDp.dp, content + 14.dp + navMarkerSpace(config))
}

private fun navMarkerSpace(config: NavigationConfig): Dp {
    val thickness = when (config.indicator) { NavIndicator.LINE -> 3f; NavIndicator.DOT -> 4f; else -> return 0.dp }
    return (config.indicatorInsetDp.coerceAtMost(10) + thickness + 2f).dp
}

/** 主栏摆法：[direct] 直接显示，[overflow] 收进「更多」（按原顺序） */
internal data class NavPlan(val direct: List<String>, val overflow: List<String>) {
    val hasMore: Boolean get() = overflow.isNotEmpty()
}

/**
 * 决定哪些入口直接显示、哪些收进「更多」。纯函数，主栏、侧栏、设置页预览共用。
 *
 * - [slots] 是这条栏能放的按钮数（含「更多」那一格）：按屏幕空间算出来，再和用户设的上限取小。
 * - [pinned] 是用户手动放进「更多」的入口，一定在菜单里。
 * - 其余入口全部放得下（[slots] 格以内）就全部直接显示，没有「更多」。
 * - 放不下才把最后一格让给「更多」；「更多」占的就是一格，所以它至少装两个，
 *   不会出现「更多」里只有一个、而那一个本来就放得下的情况。
 */
internal fun planNavigation(keys: List<String>, pinned: Set<String>, slots: Int): NavPlan {
    val main = keys.filter { it !in pinned }
    val forced = keys.filter { it in pinned }
    val room = slots.coerceAtLeast(1)
    if (forced.isEmpty() && main.size <= room) return NavPlan(main, emptyList())
    // 要放「更多」：它占一格，其余格子按顺序放
    val directCount = (room - 1).coerceIn(minOf(1, main.size), main.size)
    return NavPlan(main.take(directCount), main.drop(directCount) + forced)
}

/** 「更多」菜单：收进去的可用入口，后面附上不可用的（灰着、带原因）；没有「更多」时为空 */
private fun menuOf(plan: NavPlan, eligible: List<NavigationItem>, available: List<NavigationItem>): List<NavigationItem> {
    if (!plan.hasMore) return emptyList()
    val byKey = eligible.associateBy { it.key }
    return plan.overflow.mapNotNull(byKey::get) + available.filter { !it.available }
}

@Composable
fun SharedNavigationBar(
    items: List<NavigationItem>,
    selectedKey: String,
    config: NavigationConfig,
    hazeState: HazeState,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    onQuickAction: (NavQuickAction) -> Unit = {},
    onEdit: () -> Unit = {},
    preview: Boolean = false,
    /**
     * 贴底外形时系统导航条的高度：底色一直铺到屏幕最底下（盖住手势条那一截），
     * 按钮仍然在上面那 [navigationBarHeight] 里，不会落进手势区。其它外形忽略。
     */
    dockedInset: Dp = 0.dp,
    /**
     * 贴底外形在宽屏变成侧栏时，底色要额外铺进的系统区域（状态栏、导航条、挖孔那一侧）：
     * 侧栏贴着屏幕边缘从顶到底一整条，和底部通栏同一个意思。其它外形忽略。
     */
    dockedRail: PaddingValues = PaddingValues(0.dp),
) {
    val height = navigationBarHeight(config)
    val palette = navigationPalette(config, preview)
    val theme = LocalThemeConfig.current
    val haptics = LocalHapticFeedback.current
    val systemMotion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val animate = theme.motion != MotionSpeed.OFF && config.motion != NavMotion.OFF && systemMotion > 0f
    val duration = when (config.motion) {
        NavMotion.OFF -> 0
        NavMotion.SOFT -> 360
        NavMotion.LIVELY -> 180
        NavMotion.STANDARD -> 260
        NavMotion.FOLLOW -> (260 * theme.motion.factor).toInt()
    }
    val context = LocalContext.current
    val available = remember(items, config.order, config.hidden, config.optionalItems, config.itemOverrides, context) {
        val positions = config.order.withIndex().associate { it.value to it.index }
        items.distinctBy { it.key }.filter { it.isVisibleIn(config) }
            .sortedBy { positions[it.key] ?: (config.order.size + items.indexOf(it)) }
            .map { item -> item.withOverride(config.itemOverrides[item.key], items, context) }
    }
    val choose: (String) -> Unit = { key ->
        if (!preview && config.haptics && theme.haptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val action = available.firstOrNull { it.key == key }?.action
        if (!preview && action != null) onQuickAction(action) else onSelect(key)
    }
    val quick: (NavQuickAction) -> Unit = { action ->
        if (!preview && config.haptics && theme.haptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onQuickAction(action)
    }
    var overflowOpen by remember { mutableStateOf(false) }
    val more = NavigationItem("__more", "更多", Icons.Rounded.MoreHoriz)
    val eligible = available.filter { it.available }
    val swipeItems = eligible.filter { it.action == null }
    val swipeThreshold = with(LocalDensity.current) { 40.dp.toPx() }
    val swipe: (Float) -> Unit = { distance ->
        val index = swipeItems.indexOfFirst { it.key == selectedKey }
        if (index >= 0 && abs(distance) > swipeThreshold) {
            val next = (index + if (distance < 0) 1 else -1).coerceIn(0, swipeItems.lastIndex)
            if (next != index) choose(swipeItems[next].key)
        }
    }
    val latestSwipe by rememberUpdatedState(swipe)
    val swipeModifier = if (config.swipeToSwitch) Modifier.pointerInput(selectedKey, swipeItems, vertical) {
        var dragged = 0f
        // Keep vertical drags available for scrolling a tall side rail on short landscape screens.
        detectHorizontalDragGestures(onDragStart = { dragged = 0f }, onDragEnd = { latestSwipe(dragged) }) { change, amount ->
            change.consume(); dragged += amount
        }
    } else Modifier
    val shape = navShape(config)

    if (vertical) {
        val railHeight = navigationBarHeight(config.copy(horizontalLabels = false))
        val railPadding = minOf(5.dp, ((config.railWidthDp.dp - 48.dp) / 2).coerceAtLeast(0.dp))
        // 侧栏可以滚动，不按空间收；只有用户设了上限或手动放进「更多」的才收
        val plan = planNavigation(eligible.map { it.key }, config.overflow, config.maxVisibleItems.takeIf { it > 0 } ?: Int.MAX_VALUE)
        val direct = plan.direct.mapNotNull { key -> eligible.firstOrNull { it.key == key } }
        val menu = menuOf(plan, eligible, available)
        val entries = if (plan.hasMore) direct + more else direct
        val selectedIndex = entries.indexOfFirst { it.key == selectedKey }.let { if (it < 0 && menu.any { e -> e.key == selectedKey }) entries.lastIndex else it }
        val lensY by androidx.compose.animation.core.animateDpAsState(
            4.dp + (railHeight + config.itemGapDp.dp) * selectedIndex.coerceAtLeast(0),
            if (animate) tween(duration) else snap(), label = "railLensY")
        val docked = config.layout == NavLayout.DOCKED
        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val extraWidth = if (docked) dockedRail.calculateStartPadding(layoutDirection) + dockedRail.calculateEndPadding(layoutDirection) else 0.dp
        val outer = if (docked) modifier.fillMaxHeight().width(config.railWidthDp.dp + extraWidth) else modifier.width(config.railWidthDp.dp)
        val railDockedEdge = if (!docked) NavDockedEdge.NONE else if (config.railOnRight) NavDockedEdge.START else NavDockedEdge.END
        Box(outer.then(swipeModifier)) {
            // 贴底 = 贴边：一整条直角侧栏，不再是悬在半空、上下都露底的一截
            NavGlassSurface(config, palette.glass, hazeState, palette.background, palette.gradientEnd,
                palette.border, palette.light, if (docked) RoundedCornerShape(0.dp) else shape, Modifier.matchParentSize(),
                dockedEdge = railDockedEdge)
            BoxWithConstraints(Modifier.fillMaxSize().then(if (docked) Modifier.padding(dockedRail) else Modifier)) {
            val railViewport = maxHeight
            Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            // 贴边侧栏比按钮高得多：按钮整组竖直居中；放不下时照常滚动
            Box(Modifier.fillMaxWidth().then(if (docked && railViewport != Dp.Infinity) Modifier.heightIn(min = railViewport) else Modifier),
                contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth()) {
            if (config.indicator == NavIndicator.LENS && selectedIndex >= 0) {
                val lensShape = indicatorShape(config, vertical = true)
                Box(Modifier.fillMaxWidth().offset(y = lensY).height(railHeight).padding(horizontal = railPadding)
                    .padding(config.indicatorInsetDp.dp).clip(lensShape)
                    .background(palette.indicator.copy(alpha = config.indicatorOpacity))
                    .optionalBorder(config.indicatorBorder, palette.indicator.copy(alpha = (config.indicatorOpacity + 0.12f).coerceAtMost(1f)), lensShape))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = railPadding, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(config.itemGapDp.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                entries.forEach { item ->
                    val isMore = item.key == more.key
                    Box {
                        NavButton(item, if (isMore) menu.any { it.key == selectedKey } else item.key == selectedKey,
                            config.copy(horizontalLabels = false, expandSelected = false), palette, animate, duration,
                            Modifier.fillMaxWidth().height(railHeight), vertical = true, sharedLens = config.indicator == NavIndicator.LENS,
                            onClick = { if (isMore) overflowOpen = true else choose(item.key) },
                            onLongClick = onEdit)
                        if (isMore) NavigationOverflow(overflowOpen, menu, selectedKey, onDismiss = { overflowOpen = false },
                            onSelect = { overflowOpen = false; choose(it) })
                    }
                }
                if (config.layout == NavLayout.SPLIT) NavButton(quickItem(config.quickAction), false,
                    config.copy(labels = NavLabels.NEVER, indicator = NavIndicator.NONE),
                    palette, animate, duration, Modifier.fillMaxWidth().height(railHeight), vertical = true,
                    onClick = { quick(config.quickAction) }, onLongClick = onEdit)
            }
            }
            }
            }
            }
        }
        return
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val minimum = if (config.layout == NavLayout.SPLIT) height + 64.dp else 56.dp
        val margin = if (config.layout == NavLayout.DOCKED) 0.dp else minOf(config.sideMarginDp.dp, ((maxWidth - minimum) / 2).coerceAtLeast(0.dp))
        val availableWidth = (maxWidth - margin * 2).coerceAtLeast(0.dp)
        val width = if (config.layout == NavLayout.DOCKED) availableWidth else
            (minOf(availableWidth, config.maxWidthDp.dp) * (config.widthPercent / 100f)).coerceIn(minOf(minimum, availableWidth), availableWidth)
        val showSplit = config.layout == NavLayout.SPLIT && width >= height + 64.dp
        val splitWidth = if (showSplit) height + 8.dp else 0.dp
        val mainWidth = (width - splitWidth).coerceAtLeast(48.dp)
        val canExpand = config.expandSelected && config.labels != NavLabels.NEVER
        val expansion = if (canExpand) 0.75f else 0f
        // 每项最低 40dp：和经典底栏一样能把 7 项塞进 360dp 的手机，再挤才收进“更多”
        val itemUnit = 40f
        val capacity = floor((mainWidth.value - 8f + config.itemGapDp - itemUnit * expansion) / (itemUnit + config.itemGapDp)).toInt().coerceAtLeast(1)
        // 一格放得下的就直接放：「更多」只在真能省出位置时出现（见 planNavigation）
        val slots = if (config.maxVisibleItems > 0) minOf(capacity, config.maxVisibleItems) else capacity
        val plan = planNavigation(eligible.map { it.key }, config.overflow, slots)
        val direct = plan.direct.mapNotNull { key -> eligible.firstOrNull { it.key == key } }
        val menu = menuOf(plan, eligible, available)
        val entries = if (plan.hasMore) direct + more else direct
        val expandedIndex = entries.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 }
        val animatedWeights = entries.indices.map { index ->
            val weight by animateFloatAsState(if (canExpand && index == expandedIndex) 1.75f else 1f,
                if (animate) tween(duration) else snap(), label = "navigationItemWidth")
            weight
        }
        // Rapid selections can overlap easing curves. Keep their total expansion within the capacity budget.
        val animatedExpansion = animatedWeights.sum() - animatedWeights.size
        val expansionScale = if (animatedExpansion > 0f) minOf(1f, expansion / animatedExpansion) else 0f
        val weights = animatedWeights.map { 1f + (it - 1f) * expansionScale }
        val alignment = when (config.alignment) { NavAlignment.START -> Alignment.CenterStart; NavAlignment.END -> Alignment.CenterEnd; NavAlignment.CENTER -> Alignment.Center }
        val extend = if (config.layout == NavLayout.DOCKED) dockedInset else 0.dp
        Row(Modifier.align(alignment).padding(horizontal = margin).width(width).height(height + extend).then(swipeModifier),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val surfaceShape: Shape = if (config.layout == NavLayout.ISLANDS) {
                    IslandsShape(weights, config.itemGapDp.dp, config.cornerDp.dp)
                } else shape
                val barDockedEdge = if (config.layout == NavLayout.DOCKED) NavDockedEdge.TOP else NavDockedEdge.NONE
                NavGlassSurface(config, palette.glass, hazeState, palette.background, palette.gradientEnd,
                    palette.border, palette.light, surfaceShape, Modifier.matchParentSize(),
                    segmented = config.layout == NavLayout.ISLANDS, dockedEdge = barDockedEdge)
                val selectedIndex = entries.indexOfFirst { it.key == selectedKey }.let { if (it < 0 && menu.any { e -> e.key == selectedKey }) entries.lastIndex else it }
                if (config.indicator == NavIndicator.LENS && selectedIndex >= 0 && config.layout != NavLayout.ISLANDS) {
                    SlidingLens(selectedIndex, weights, config, palette, animate, duration, Modifier.matchParentSize().padding(bottom = extend))
                }
                Row(Modifier.fillMaxSize().padding(bottom = extend),
                    horizontalArrangement = Arrangement.spacedBy(config.itemGapDp.dp)) {
                    entries.forEachIndexed { index, item ->
                        val isMore = item.key == more.key
                        Box(Modifier.weight(weights[index]).fillMaxHeight()) {
                            NavButton(item, index == selectedIndex, config, palette, animate, duration,
                                Modifier.fillMaxSize(), vertical = false,
                                sharedLens = config.indicator == NavIndicator.LENS && config.layout != NavLayout.ISLANDS,
                                onClick = { if (isMore) overflowOpen = true else choose(item.key) },
                                onLongClick = onEdit)
                            if (isMore) NavigationOverflow(overflowOpen, menu, selectedKey, onDismiss = { overflowOpen = false },
                                onSelect = { overflowOpen = false; choose(it) },
                                quickAction = config.quickAction.takeIf { config.layout == NavLayout.SPLIT && !showSplit },
                                onQuickAction = { overflowOpen = false; quick(it) })
                        }
                    }
                }
            }
            if (showSplit) {
                Box(Modifier.size(height)) {
                    NavGlassSurface(config, palette.glass, hazeState, palette.background, palette.gradientEnd, palette.border,
                        palette.light, RoundedCornerShape(50), Modifier.matchParentSize())
                    NavButton(quickItem(config.quickAction), false,
                        config.copy(labels = NavLabels.NEVER, indicator = NavIndicator.NONE), palette, animate, duration,
                        Modifier.fillMaxSize(), vertical = false, onClick = { quick(config.quickAction) }, onLongClick = onEdit)
                }
            }
        }
    }
}

internal data class NavResolvedColors(
    val background: Color,
    val gradientEnd: Color,
    val selected: Color,
    val inactive: Color,
    val selectedLabel: Color,
    val label: Color,
    val indicator: Color,
    val border: Color,
    val effectiveLight: Boolean,
    val effectiveBackground: Color,
    val tintAlpha: Float,
)

/** 与设置页色条共用同一套默认色和回落链，避免预览与实际渲染不一致 */
internal fun resolveNavRawColors(
    config: NavigationConfig,
    dark: Boolean,
    surface: Color,
    pageBackground: Color,
    primary: Color,
    primaryContainer: Color,
    outlineVariant: Color,
    accentLight: Color,
    accentDark: Color,
    wallpaperActive: Boolean,
    wallpaperLightText: Boolean,
): NavResolvedColors {
    val colors = if (dark) config.darkColors else config.lightColors
    val glass = if (dark) config.darkGlass ?: config.glass else config.glass
    val isGlass = config.material == NavMaterial.TRANSLUCENT ||
        config.material == NavMaterial.FROSTED || config.material == NavMaterial.LIQUID
    val tintAlpha = if (isGlass) (1f - glass.transmission * (1f - glass.tintStrength)).coerceIn(0f, 1f) else 1f
    val custom = config.colorMode == NavColorMode.CUSTOM
    fun pick(value: Int?, fallback: Color) = if (custom) value?.let(::Color) ?: fallback else fallback
    val base = when (config.colorMode) {
        NavColorMode.THEME -> surface
        NavColorMode.WALLPAPER -> if (wallpaperActive) {
            if (wallpaperLightText) Color(0xFFF0F1F4) else Color(0xFF1B1D23)
        } else surface
        NavColorMode.CUSTOM -> colors.background?.let(::Color) ?: surface
    }
    val gradientEnd = pick(colors.gradientEnd, primaryContainer)
    val backdrop = if (wallpaperActive) {
        if (wallpaperLightText) Color(0xFF1B1D23) else Color(0xFFECEEF4)
    } else pageBackground
    val effectiveBackground = when (config.material) {
        NavMaterial.SOLID -> base.compositeOver(pageBackground)
        NavMaterial.GRADIENT -> lerp(base, gradientEnd, 0.5f).compositeOver(pageBackground)
        else -> base.copy(alpha = tintAlpha).compositeOver(backdrop)
    }
    val effectiveLight = effectiveBackground.luminance() > 0.45f
    val readable = if (effectiveLight) Color(0xFF1B1D23) else Color(0xFFF6F7FA)
    // 底色明暗与当前主题一致时用主题主色（保留动态取色）；反相（如浅色界面配深色栏/壁纸反切）用对应明暗强调色
    val defaultAccent = if (effectiveLight == !dark) primary else if (effectiveLight) accentLight else accentDark
    val defaultInactiveAlpha = if (config.autoContrast && isGlass && tintAlpha < 0.35f) 0.78f else 0.68f
    val selected = pick(colors.selected, defaultAccent)
    val inactive = pick(colors.inactive, readable.copy(alpha = defaultInactiveAlpha))
    val selectedLabel = pick(colors.selectedLabel, selected)
    val label = pick(colors.label, inactive)
    val indicator = pick(colors.indicator, selected)
    val defaultBorder = if (isGlass) {
        if (effectiveLight) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f)
    } else outlineVariant
    val border = pick(colors.border, defaultBorder)
    return NavResolvedColors(
        background = base,
        gradientEnd = gradientEnd,
        selected = selected,
        inactive = inactive,
        selectedLabel = selectedLabel,
        label = label,
        indicator = indicator,
        border = border,
        effectiveLight = effectiveLight,
        effectiveBackground = effectiveBackground,
        tintAlpha = tintAlpha,
    )
}

private data class NavPalette(
    val background: Color,
    val gradientEnd: Color,
    val selected: Color,
    val inactive: Color,
    val selectedLabel: Color,
    val label: Color,
    val indicator: Color,
    val border: Color,
    val glass: NavGlass,
    val light: Boolean,
)

@Composable
private fun navigationPalette(config: NavigationConfig, preview: Boolean): NavPalette {
    // 壁纸模式下页面配色的 surface / background 是透明的（好透出壁纸）。导航栏盖在内容上面，
    // 拿透明色当底色，「纯色」也会变成全透明，下面滚过去的海报全透上来，所以这里用原主题配色
    val scheme = com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme.current ?: MaterialTheme.colorScheme
    val tones = LocalAccentTones.current
    val theme = LocalThemeConfig.current
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val dark = theme.isDark()
    val glass = if (dark) config.darkGlass ?: config.glass else config.glass
    val wallpaperActive = wallpaper.isActive && (!preview || config.colorMode == NavColorMode.WALLPAPER)
    return remember(config, scheme, tones, dark, glass, wallpaperActive, wallpaper.useLightText) {
        val raw = resolveNavRawColors(
            config = config,
            dark = dark,
            surface = scheme.surface,
            pageBackground = scheme.background,
            primary = scheme.primary,
            primaryContainer = scheme.primaryContainer,
            outlineVariant = scheme.outlineVariant,
            accentLight = tones.light,
            accentDark = tones.dark,
            wallpaperActive = wallpaperActive,
            wallpaperLightText = wallpaper.useLightText,
        )
        val backgrounds = when (config.material) {
            NavMaterial.SOLID -> listOf(raw.effectiveBackground)
            NavMaterial.GRADIENT -> (0..4).map { lerp(raw.background, raw.gradientEnd, it / 4f).compositeOver(scheme.background) }
            NavMaterial.TRANSLUCENT -> listOf(raw.effectiveBackground)
            NavMaterial.FROSTED, NavMaterial.LIQUID -> listOf(
                raw.effectiveBackground,
                Color.White.copy(alpha = glass.highlight * 0.22f).compositeOver(raw.effectiveBackground),
                Color.Black.copy(alpha = glass.innerShadow * 0.22f).compositeOver(raw.effectiveBackground),
            )
        }
        val areaIndicator = config.indicator == NavIndicator.LENS ||
            config.indicator == NavIndicator.PILL || config.indicator == NavIndicator.CIRCLE
        val selectedBackgrounds = if (areaIndicator) {
            backgrounds + backgrounds.map { raw.indicator.copy(alpha = config.indicatorOpacity).compositeOver(it) }
        } else backgrounds
        val active = resolveForeground(raw.selected, raw.selectedLabel, selectedBackgrounds, config.autoContrast, raw.effectiveLight)
        val idle = resolveForeground(raw.inactive, raw.label, backgrounds, config.autoContrast, raw.effectiveLight)
        NavPalette(
            background = raw.background,
            gradientEnd = raw.gradientEnd,
            selected = active.icon,
            inactive = idle.icon,
            selectedLabel = active.label,
            label = idle.label,
            indicator = raw.indicator,
            border = raw.border,
            glass = glass,
            light = raw.effectiveLight,
        )
    }
}

internal data class ReadableForeground(val icon: Color, val label: Color)

internal fun contrastRatio(foreground: Color, background: Color): Float {
    val visible = foreground.compositeOver(background).luminance()
    val backdrop = background.luminance()
    return (maxOf(visible, backdrop) + 0.05f) / (minOf(visible, backdrop) + 0.05f)
}

/** 仅调整前景色本身以保证对比度，保留原始色相，绝不在图标/文字下贴白底或黑底色块。 */
internal fun resolveForeground(
    icon: Color,
    label: Color,
    backgrounds: List<Color>,
    enabled: Boolean,
    light: Boolean,
): ReadableForeground {
    if (!enabled || backgrounds.isEmpty()) return ReadableForeground(icon, label)
    return ReadableForeground(
        icon = adjustNavColorForContrast(icon, 3f, backgrounds, preferDarkInk = light),
        label = adjustNavColorForContrast(label, 4.5f, backgrounds, preferDarkInk = light),
    )
}

private fun adjustNavColorForContrast(
    color: Color,
    threshold: Float,
    surfaces: List<Color>,
    preferDarkInk: Boolean,
): Color {
    if (surfaces.all { contrastRatio(color, it) >= threshold }) return color
    val targets = if (preferDarkInk) listOf(Color.Black, Color.White) else listOf(Color.White, Color.Black)
    for (step in 1..20) {
        val fraction = step / 20f
        for (target in targets) {
            val candidate = lerp(color, target, fraction)
            if (surfaces.all { contrastRatio(candidate, it) >= threshold }) return candidate
        }
    }
    var best = color
    var bestMin = surfaces.minOf { contrastRatio(color, it) }
    for (target in targets) {
        for (step in 1..20) {
            val candidate = lerp(color, target, step / 20f)
            val minContrast = surfaces.minOf { contrastRatio(candidate, it) }
            if (minContrast > bestMin + 0.001f) {
                bestMin = minContrast
                best = candidate
            }
        }
    }
    return best
}

private fun navShape(config: NavigationConfig): RoundedCornerShape = when (config.layout) {
    NavLayout.CAPSULE, NavLayout.SPLIT -> RoundedCornerShape(50)
    NavLayout.DOCKED -> RoundedCornerShape(topStart = config.cornerDp.dp, topEnd = config.cornerDp.dp)
    else -> RoundedCornerShape(config.cornerDp.dp)
}

private fun indicatorShape(config: NavigationConfig, vertical: Boolean): RoundedCornerShape = when {
    config.indicator == NavIndicator.PILL -> RoundedCornerShape(50)
    config.layout == NavLayout.CAPSULE || config.layout == NavLayout.SPLIT -> RoundedCornerShape(50)
    config.layout == NavLayout.ISLANDS -> RoundedCornerShape((config.cornerDp - config.indicatorInsetDp).coerceAtLeast(0).dp)
    config.layout == NavLayout.DOCKED && vertical -> RoundedCornerShape(14.dp)
    else -> RoundedCornerShape((config.cornerDp - config.indicatorInsetDp).coerceAtLeast(if (config.cornerDp == 0) 0 else 6).dp)
}

private fun buttonClipShape(config: NavigationConfig, vertical: Boolean): RoundedCornerShape = when {
    config.layout == NavLayout.CAPSULE || config.layout == NavLayout.SPLIT -> RoundedCornerShape(50)
    config.layout == NavLayout.ISLANDS -> RoundedCornerShape(config.cornerDp.dp)
    config.layout == NavLayout.DOCKED && vertical -> RoundedCornerShape(14.dp)
    else -> RoundedCornerShape(config.cornerDp.dp.coerceAtLeast(8.dp))
}

private fun Modifier.optionalBorder(widthDp: Float, color: Color, shape: Shape): Modifier =
    if (widthDp > 0f) border(widthDp.dp, color, shape) else this

@Composable
private fun NavButton(item: NavigationItem, selected: Boolean, config: NavigationConfig, palette: NavPalette,
    animate: Boolean, duration: Int, modifier: Modifier, vertical: Boolean = false, sharedLens: Boolean = false,
    onClick: () -> Unit, onLongClick: () -> Unit) {
    val iconColor by animateColorAsState(if (selected) palette.selected else palette.inactive,
        animationSpec = if (animate) tween(duration) else snap(), label = "navIconColor")
    val labelColor by animateColorAsState(if (selected) palette.selectedLabel else palette.label,
        animationSpec = if (animate) tween(duration) else snap(), label = "navLabelColor")
    val scale by animateFloatAsState(if (!config.animateIcons || !animate || selected) 1f else 0.93f,
        animationSpec = if (animate) tween(duration) else snap(), label = "navIconScale")
    val showLabel = config.labels == NavLabels.ALWAYS || config.labels == NavLabels.SELECTED && selected
    val icon = when (config.iconStyle) { NavIconStyle.ADAPTIVE -> if (selected) item.activeIcon else item.icon; NavIconStyle.FILLED -> item.activeIcon; NavIconStyle.OUTLINED -> item.icon }
    val clipShape = buttonClipShape(config, vertical)
    val indShape = indicatorShape(config, vertical)
    Box(modifier.clip(clipShape).semantics { this.selected = selected; contentDescription = item.label }
        .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab,
            onClick = onClick, onLongClickLabel = "自定义导航栏", onLongClick = onLongClick), contentAlignment = Alignment.Center) {
        if (selected && !sharedLens && config.indicator != NavIndicator.NONE) {
            val indicatorFill = palette.indicator.copy(alpha = config.indicatorOpacity)
            val indicatorStroke = palette.indicator.copy(alpha = (config.indicatorOpacity + 0.12f).coerceAtMost(1f))
            val markerBottom = (2 + config.indicatorInsetDp.coerceAtMost(10)).dp
            when (config.indicator) {
                NavIndicator.LINE -> Box(Modifier.align(Alignment.BottomCenter).padding(bottom = markerBottom)
                    .width((config.iconSizeDp + 8).coerceAtLeast(16).dp).height(3.dp)
                    .clip(CircleShape).background(palette.indicator))
                NavIndicator.DOT -> Box(Modifier.align(Alignment.BottomCenter).padding(bottom = markerBottom)
                    .size(4.dp).clip(CircleShape).background(palette.indicator))
                NavIndicator.CIRCLE -> BoxWithConstraints(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                    val diameter = (minOf(maxWidth, maxHeight) - config.indicatorInsetDp.dp * 2).coerceAtLeast(4.dp)
                    Box(Modifier.size(diameter).clip(CircleShape).background(indicatorFill)
                        .optionalBorder(config.indicatorBorder, indicatorStroke, CircleShape))
                }
                else -> {
                    Box(Modifier.matchParentSize().padding(config.indicatorInsetDp.dp).clip(indShape)
                        .background(indicatorFill).optionalBorder(config.indicatorBorder, indicatorStroke, indShape))
                }
            }
        }
        val contentModifier = Modifier.padding(horizontal = 4.dp).padding(bottom = navMarkerSpace(config))
            .graphicsLayer { scaleX = scale; scaleY = scale }
        val iconContent: @Composable () -> Unit = {
            val model = item.imageModel
            if (model != null) {
                AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier.size(config.iconSizeDp.dp))
            } else {
                Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(config.iconSizeDp.dp))
            }
        }
        val textContent: @Composable () -> Unit = {
            if (showLabel) Text(item.label, color = labelColor, fontSize = config.labelSizeSp.sp, lineHeight = (config.labelSizeSp + 3).sp,
                fontWeight = if (selected && config.boldSelected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (config.horizontalLabels) Row(contentModifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            iconContent(); if (showLabel) Spacer(Modifier.width(config.labelGapDp.dp)); textContent()
        } else Column(contentModifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            iconContent(); if (showLabel) Spacer(Modifier.height(config.labelGapDp.dp)); textContent()
        }
    }
}

@Composable
private fun SlidingLens(selectedIndex: Int, weights: List<Float>, config: NavigationConfig, palette: NavPalette,
    animate: Boolean, duration: Int, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val gaps = config.itemGapDp.dp * (weights.size - 1)
        val unit = (maxWidth - gaps) / weights.sum()
        val targetX = unit * weights.take(selectedIndex).sum() + config.itemGapDp.dp * selectedIndex
        val targetWidth = unit * weights[selectedIndex]
        val x by androidx.compose.animation.core.animateDpAsState(targetX, if (animate) tween(duration) else snap(), label = "navLensX")
        val width by androidx.compose.animation.core.animateDpAsState(targetWidth, if (animate) tween(duration) else snap(), label = "navLensWidth")
        val shape = indicatorShape(config, vertical = false)
        Box(Modifier.offset(x = x).width(width).fillMaxHeight().padding(config.indicatorInsetDp.dp)
            .clip(shape).background(palette.indicator.copy(alpha = config.indicatorOpacity))
            .optionalBorder(config.indicatorBorder, palette.indicator.copy(alpha = (config.indicatorOpacity + 0.12f).coerceAtMost(1f)), shape))
    }
}

@Composable
private fun NavigationOverflow(expanded: Boolean, items: List<NavigationItem>, selectedKey: String,
    onDismiss: () -> Unit, onSelect: (String) -> Unit,
    quickAction: NavQuickAction? = null, onQuickAction: (NavQuickAction) -> Unit = {}) {
    // Wallpaper content deliberately has transparent surfaces; popup menus need the base theme.
    BaseThemeOverlay {
        DropdownMenu(expanded, onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.heightIn(max = 420.dp)) {
            items.forEach { item ->
                DropdownMenuItem(text = { Column { Text(item.label, fontWeight = if (item.key == selectedKey) FontWeight.Bold else FontWeight.Normal)
                    if (!item.available) Text(item.unavailableReason ?: "暂不可用", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                    leadingIcon = {
                        val model = item.imageModel
                        if (model != null) {
                            AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Fit,
                                modifier = Modifier.size(24.dp))
                        } else {
                            Icon(if (item.key == selectedKey) item.activeIcon else item.icon, contentDescription = null)
                        }
                    },
                    enabled = item.available, onClick = { onSelect(item.key) })
            }
            quickAction?.let { action ->
                DropdownMenuItem(text = { Text(action.label) }, leadingIcon = { Icon(quickItem(action).icon, null) }, onClick = { onQuickAction(action) })
            }
        }
    }
}

private class IslandsShape(private val weights: List<Float>, private val gap: Dp, private val corner: Dp) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val path = Path()
        val unit = (size.width - gap.toPx() * (weights.size - 1)).coerceAtLeast(0f) / weights.sum()
        var x = 0f
        weights.forEach { weight ->
            val width = unit * weight
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - x - width else x
            val radius = minOf(corner.toPx(), width / 2f, size.height / 2f)
            path.addRoundRect(RoundRect(Rect(left, 0f, left + width, size.height), CornerRadius(radius)))
            x += width + gap.toPx()
        }
        Outline.Generic(path)
    }
}

private fun quickItem(action: NavQuickAction): NavigationItem = NavigationItem("__quick", action.label, when (action) {
    NavQuickAction.SEARCH -> Icons.Rounded.Search; NavQuickAction.HISTORY -> Icons.Rounded.History
    NavQuickAction.FAVORITES -> Icons.Rounded.Favorite; NavQuickAction.PUSH -> Icons.Rounded.Send
})

private fun navigationIcons(key: String): Pair<ImageVector, ImageVector>? = when (key) {
    "home" -> Icons.Outlined.Home to Icons.Rounded.Home
    "tv" -> Icons.Outlined.LiveTv to Icons.Rounded.LiveTv
    "movie" -> Icons.Outlined.Movie to Icons.Rounded.Movie
    "star" -> Icons.Outlined.StarBorder to Icons.Rounded.Star
    "calendar" -> Icons.Outlined.CalendarMonth to Icons.Rounded.CalendarMonth
    "settings" -> Icons.Outlined.Settings to Icons.Rounded.Settings
    "search" -> Icons.Outlined.Search to Icons.Rounded.Search
    "history" -> Icons.Outlined.History to Icons.Rounded.History
    "favorite" -> Icons.Outlined.FavoriteBorder to Icons.Rounded.Favorite
    "play" -> Icons.Outlined.PlayCircleOutline to Icons.Rounded.PlayCircle
    else -> null
}
