@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val Style2LandscapeHeroOffset = 40.dp

internal fun tmdbStyle2LandscapeHeroHeight(screenHeight: Dp): Dp =
    (screenHeight * .76f).coerceAtLeast(300.dp) + Style2LandscapeHeroOffset

internal data class Style2LayoutMetrics(
    val widePortrait: Boolean,
    val contentLimit: Dp,
    val portraitHeroTopPadding: Dp,
    val portraitHeroInfoMaxWidth: Dp,
    val portraitIndicatorTopPadding: Dp,
    val portraitIndicatorEndPadding: Dp,
    val navGutter: Dp,
    val bodySidePadding: Dp,
    val episodeSidePadding: Dp,
    val dialogMaxWidth: Dp,
    val lightboxMaxWidth: Dp,
    val tv: Boolean = false,
) {
    fun episodeCardWidth(availableWidth: Dp, landscape: Boolean): Dp =
        if (tv) (availableWidth * .18f).coerceIn(160.dp, 220.dp)
        else if (landscape) (availableWidth * .24f).coerceIn(200.dp, 288.dp)
        else (availableWidth * .42f).coerceIn(148.dp, 240.dp)

    fun episodeCardGap(availableWidth: Dp, landscape: Boolean): Dp =
        if (tv) 12.dp
        else if (landscape) (availableWidth * .02f).coerceIn(16.dp, 24.dp)
        else (availableWidth * .065f).coerceIn(14.dp, 24.dp)

    fun portraitLogoMaxWidth(infoWidth: Dp): Dp =
        minOf(infoWidth * .59f, if (widePortrait) 320.dp else 246.dp)
}

internal fun tmdbStyle2LayoutMetrics(
    screenWidth: Dp,
    screenHeight: Dp,
    landscape: Boolean,
    tv: Boolean = false,
): Style2LayoutMetrics {
    val widePortrait = !landscape && screenWidth >= 560.dp
    val tabletPortraitMargin = (screenWidth * .04f).coerceIn(24.dp, 36.dp)
    val landscapeGutter = (screenWidth * .04375f).coerceIn(24.dp, 56.dp)
    val portraitHeroTop = minOf(screenWidth * .75f, screenHeight * .44f).coerceAtMost(520.dp)
    return Style2LayoutMetrics(
        widePortrait = widePortrait,
        contentLimit = screenWidth,
        portraitHeroTopPadding = portraitHeroTop,
        portraitHeroInfoMaxWidth = if (widePortrait) 560.dp else screenWidth,
        portraitIndicatorTopPadding = portraitHeroTop * .80f,
        portraitIndicatorEndPadding = if (widePortrait) tabletPortraitMargin else screenWidth * .0725f,
        navGutter = when {
            tv -> 32.dp
            landscape -> landscapeGutter
            screenWidth >= 520.dp -> tabletPortraitMargin
            else -> 20.dp
        },
        bodySidePadding = when {
            tv -> 32.dp
            landscape -> landscapeGutter
            screenWidth >= 520.dp -> tabletPortraitMargin
            else -> 16.dp
        },
        episodeSidePadding = when {
            tv -> 32.dp
            landscape -> landscapeGutter
            screenWidth >= 520.dp -> tabletPortraitMargin
            else -> 12.dp
        },
        dialogMaxWidth = when {
            landscape -> 720.dp
            screenWidth >= 600.dp -> 600.dp
            else -> 430.dp
        },
        lightboxMaxWidth = when {
            landscape -> 960.dp
            screenWidth >= 600.dp -> 720.dp
            else -> 430.dp
        },
        tv = tv,
    )
}

/**
 * 横屏海报绘制到透明状态栏下方，只有按钮、文字和弹出菜单避让系统栏与挖孔。
 * 使用稳定的系统栏尺寸，进出全屏播放器时不会因可见性变化推动详情内容。
 */
@Composable
internal fun tmdbStyle2ContentInsets(landscape: Boolean): WindowInsets =
    if (landscape) WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout) else WindowInsets.safeDrawing
