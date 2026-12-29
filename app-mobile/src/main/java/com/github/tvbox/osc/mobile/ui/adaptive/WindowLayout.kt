@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.adaptive

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * 横竖屏自适应：所有页面从这里读当前窗口形状，不再各自判断。
 * 横竖按窗口宽高比判定（不看传感器方向），平板、折叠屏展开、分屏小窗都按实际窗口走；
 * MainActivity 自己处理 configChanges，转屏/展开时只触发重组，不重建页面。
 */

/** 当前窗口的形状（dp） */
@Immutable
data class WindowLayout(val widthDp: Int, val heightDp: Int) {
    /** 宽大于高即横屏（含平板横放、折叠屏展开后的横向窗口） */
    val landscape: Boolean get() = widthDp > heightDp
    val portrait: Boolean get() = !landscape

    /** 宽屏：平板、折叠屏内屏，可以并排两栏 */
    val wide: Boolean get() = widthDp >= 600

    /** 横屏且高度不足（手机横放），竖向空间要省着用 */
    val shortHeight: Boolean get() = heightDp < 480

    /** 横屏或宽屏时用左右分栏 */
    val split: Boolean get() = landscape && widthDp >= 560
}

@Composable
@ReadOnlyComposable
fun windowLayout(): WindowLayout {
    val config = LocalConfiguration.current
    return WindowLayout(config.screenWidthDp, config.screenHeightDp)
}

/** 横屏时系统导航栏和挖孔会落在左右两侧，页面内容要让开 */
@Composable
private fun horizontalSafeInsets(ignoreVisibility: Boolean = false): WindowInsets =
    WindowInsets.displayCutout.union(if (ignoreVisibility) WindowInsets.navigationBarsIgnoringVisibility else WindowInsets.navigationBars)
        .only(WindowInsetsSides.Horizontal)

/** 让开左右两侧的挖孔和导航栏（竖屏时这两边为 0，不影响原布局） */
@Composable
fun Modifier.horizontalSafePadding(): Modifier = windowInsetsPadding(horizontalSafeInsets())

@Composable
fun safeStartInset(ignoreVisibility: Boolean = false): Dp =
    horizontalSafeInsets(ignoreVisibility).asPaddingValues().calculateStartPadding(LocalLayoutDirection.current)

@Composable
fun safeEndInset(ignoreVisibility: Boolean = false): Dp =
    horizontalSafeInsets(ignoreVisibility).asPaddingValues().calculateEndPadding(LocalLayoutDirection.current)

/** 正文最大阅读宽度：横屏/平板上设置、表单、长文不再拉满整屏，居中显示 */
val ReadableWidth = 720.dp

/** 居中并限制最大宽度（窄屏时等同 fillMaxWidth） */
fun Modifier.readableWidth(max: Dp = ReadableWidth): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max).fillMaxWidth()

/**
 * 二级页根节点：让开横屏两侧的挖孔/导航栏，整页内容（含顶栏）居中限宽。
 * 竖屏手机上两者都不生效，布局与原来一致。
 */
@Composable
fun Modifier.adaptivePage(max: Dp = ReadableWidth): Modifier =
    if (com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
        // TV：左右留安全边距再居中限宽，老电视过扫描不切内容
        padding(horizontal = com.github.tvbox.osc.mobile.ui.tv.TvSafe.contentHorizontal)
            .readableWidth(max)
    } else {
        horizontalSafePadding().readableWidth(max)
    }

/** 按可用宽度算网格列数：单元格不小于 [minCell]，并限制在 [min]..[max] */
fun adaptiveColumns(available: Dp, minCell: Dp, spacing: Dp, min: Int = 1, max: Int = 12): Int {
    val count = ((available + spacing) / (minCell + spacing)).toInt()
    return count.coerceIn(min, max)
}

/**
 * 海报网格列数：竖屏手机保持原来的 [portrait] 列，横屏/平板按宽度加列（海报约 [cell] 宽）。
 * [available] 是网格的实际可用宽度（BoxWithConstraints.maxWidth）。
 */
fun posterColumns(available: Dp, portrait: Int = 3, cell: Dp = 120.dp): Int =
    if (available < 520.dp) portrait else adaptiveColumns(available, cell, 10.dp, min = portrait, max = 10)

/**
 * 横屏时主框架左侧导航栏占去的宽度（含左侧安全区）。Tab 页把内容往右让这么多，
 * 背景仍铺满全屏；竖屏、全屏播放时为 0。
 */
val LocalNavRailInset = compositionLocalOf { 0.dp }

/** End-side rail and measured bottom clearance are provided by the root shell. */
val LocalNavRailEndInset = compositionLocalOf { 0.dp }
val LocalBottomNavigationInset = compositionLocalOf<Dp?> { null }
val LocalTabPaddingApplied = compositionLocalOf { false }

/** Lets a tab request an immersive detail state from the host navigation shell. */
val LocalSetAppNavigationHidden = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Tab 页内容区的左右让位：有侧边导航时左边让出导航栏、右边让出挖孔/三键导航，
 * 没有侧边导航时只让安全区。背景不要挂这个，挂在内容层上。
 */
@Composable
fun Modifier.tabContentPadding(ignoreVisibility: Boolean = false): Modifier {
    if (LocalTabPaddingApplied.current) return this
    val rail = LocalNavRailInset.current
    val endRail = LocalNavRailEndInset.current
    if (com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current && rail == 0.dp && endRail == 0.dp) {
        // TV 顶部导航下内容左右留安全边距，不贴屏边
        return padding(horizontal = com.github.tvbox.osc.mobile.ui.tv.TvSafe.contentHorizontal)
    }
    return if (rail > 0.dp || endRail > 0.dp) {
        padding(start = if (rail > 0.dp) rail else safeStartInset(ignoreVisibility), end = if (endRail > 0.dp) endRail else safeEndInset(ignoreVisibility))
    } else windowInsetsPadding(horizontalSafeInsets(ignoreVisibility))
}

// Preserve the Compose descriptors linked by zhuiju 1.0.6.
@Deprecated("Binary compatibility", level = DeprecationLevel.HIDDEN)
@Composable
fun Modifier.tabContentPadding(): Modifier = tabContentPadding(ignoreVisibility = false)

@Deprecated("Binary compatibility", level = DeprecationLevel.HIDDEN)
@Composable
fun bottomNavClearance(portrait: Dp): Dp = bottomNavClearance(portrait, ignoreVisibility = false)

/** 列表底部给悬浮底栏留的空：横屏导航在侧边，只留系统导航栏的高度 */
@Composable
fun bottomNavClearance(portrait: Dp, ignoreVisibility: Boolean = false): Dp =
    LocalBottomNavigationInset.current ?: if (LocalNavRailInset.current > 0.dp || LocalNavRailEndInset.current > 0.dp) {
        16.dp + (if (ignoreVisibility) WindowInsets.navigationBarsIgnoringVisibility else WindowInsets.navigationBars)
            .asPaddingValues().calculateBottomPadding()
    } else {
        portrait
    }

/**
 * 弹层/面板最大高度：竖屏按原比例，横屏屏高很矮，按更大的比例给，避免只剩一两行。
 */
@Composable
@ReadOnlyComposable
fun adaptiveSheetHeight(portraitFraction: Float, landscapeFraction: Float = 0.88f): Dp {
    val layout = windowLayout()
    val fraction = if (layout.landscape) maxOf(portraitFraction, landscapeFraction) else portraitFraction
    return (layout.heightDp * fraction).dp
}

/**
 * 非全屏时把方向交还给系统：跟随用户的自动旋转设置，竖着拿就竖屏、横着拿就横屏。
 * 全屏播放强制横/竖屏，退出全屏后都回到这里。
 */
fun Activity.releaseOrientation() {
    // TV 下退出全屏仍锁横屏，不能把方向交还给系统转成竖屏
    if (com.github.tvbox.osc.mobile.ui.tv.TvMode.isTv(this)) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
