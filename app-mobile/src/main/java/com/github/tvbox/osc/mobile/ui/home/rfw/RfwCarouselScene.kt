package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlin.math.floor

internal class RfwCarouselScene(val pager: PagerState, val count: Int) {
    var preview by mutableStateOf<RfwTrailerPreview?>(null)
}

internal val LocalRfwCarouselScene = compositionLocalOf<RfwCarouselScene?> { null }

/** 背景与轮播共享 PagerState，拖动时只更新绘制层，不重算主题的数据树。 */
@Composable
internal fun PeekCarouselScene(e: RfwElement, modifier: Modifier) {
    val backgrounds = e.children("backgrounds")
    val count = backgrounds.size
    if (count == 0) {
        RfwNode(e.child(), modifier)
        return
    }
    val initial = if (count > 1) 1_000_000 - (1_000_000 % count) else 0
    val pager = rememberPagerState(initialPage = initial) { if (count > 1) Int.MAX_VALUE else 1 }
    val scene = remember(pager, count) { RfwCarouselScene(pager, count) }
    val height = (e.double("backgroundHeight") ?: 0.0).toFloat().coerceAtLeast(0f)
    CompositionLocalProvider(LocalRfwCarouselScene provides scene) {
        FStack(
            alignment = RAlign.TopLeft, fit = "loose", clip = true,
            positions = listOf(PosInfo(0f, 0f, 0f, null, null, height), null),
            modifier = modifier,
            children = listOf(
                { SceneBackgrounds(scene, backgrounds) },
                { RfwNode(e.child()) },
            ),
        )
    }
}

@Composable
private fun SceneBackgrounds(scene: RfwCarouselScene, backgrounds: List<RfwElement>) {
    val pager = scene.pager
    // 三张图保持组合：跟着 currentPage 维持窗口，连续快滑时相邻高清图也已提前就位。
    val center by remember(pager) { derivedStateOf { pager.currentPage } }
    val pages = if (scene.count == 1) listOf(center) else (center - 1..center + 1).filter { it >= 0 }
    val idle by remember(pager) {
        derivedStateOf { pager.settledPage.takeIf { !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) < 0.001f } }
    }
    Box(Modifier.fillMaxSize()) {
        pages.forEach { page ->
            key(page) {
                val index = ((page % scene.count) + scene.count) % scene.count
                CompositionLocalProvider(
                    LocalRfwPageActive provides (page == idle),
                    LocalRfwTrailerPreview provides scene.preview.takeIf { page == idle },
                ) {
                    RfwNode(backgrounds[index], Modifier.fillMaxSize().graphicsLayer {
                        val offset = pager.currentPageOffsetFraction
                        val lower = pager.currentPage + floor(offset).toInt()
                        val progress = offset - floor(offset)
                        // 下层保持实图，上一层按同一次拖动进度淡入，避免双重透明变暗。
                        alpha = when (page) {
                            lower -> 1f
                            lower + 1 -> progress
                            else -> 0f
                        }
                    })
                }
            }
        }
    }
}
