package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerBoundsTest {

    private fun portraitPhoneBounds(
        imeBottomPx: Float = 0f,
        bottomGapPx: Float = 264f, // 88dp @ 3x
    ) = MiniPlayerBounds(
        containerWidthPx = 1080f,
        containerHeightPx = 2400f,
        startInsetPx = 0f,
        endInsetPx = 0f,
        topInsetPx = 96f,
        bottomInsetPx = 72f,
        imeBottomPx = imeBottomPx,
        bottomGapPx = bottomGapPx,
        marginPx = 36f,
        minLongBasePx = 540f,
        maxLongCapPx = 1080f,
        defaultLongPx = 624f,
    )

    private fun shortLandscapePhoneBounds(
        imeBottomPx: Float = 0f,
    ) = MiniPlayerBounds(
        containerWidthPx = 2400f,
        containerHeightPx = 1080f,
        startInsetPx = 96f,
        endInsetPx = 48f,
        topInsetPx = 72f,
        bottomInsetPx = 48f,
        imeBottomPx = imeBottomPx,
        bottomGapPx = 36f,
        marginPx = 36f,
        minLongBasePx = 540f,
        maxLongCapPx = 1080f,
        defaultLongPx = 624f,
    )

    @Test fun defaultPositionRestsInBottomRightAboveBottomNav() {
        val bounds = portraitPhoneBounds()
        val longPx = bounds.clampLongPx(null, portrait = false)
        val w = bounds.widthFor(longPx, portrait = false)
        val h = bounds.heightFor(longPx, portrait = false)
        val pos = bounds.resolvePosition(null, w, h)

        assertEquals(624f, longPx, 0.01f)
        assertEquals(1080f - 36f - w, pos.x, 0.01f)
        assertEquals(2400f - (72f + 264f) - h, pos.y, 0.01f)
        assertTrue(pos.x >= bounds.minX && pos.x + w <= bounds.maxRight + 0.01f)
        assertTrue(pos.y >= bounds.minY && pos.y + h <= bounds.maxBottom + 0.01f)
    }

    @Test fun landscapeRespectsCutoutInsetsAndNeverClipsBottomInPortrait9x16() {
        val bounds = shortLandscapePhoneBounds()
        val maxPortraitLong = bounds.maxLongPx(portrait = true)
        // Height in 9:16 equals long side; must never exceed usable height between status bar and bottom bar.
        assertTrue(maxPortraitLong <= bounds.usableHeight + 0.01f)
        val w = bounds.widthFor(maxPortraitLong, portrait = true)
        val h = bounds.heightFor(maxPortraitLong, portrait = true)
        val pos = bounds.resolvePosition(Offset(0f, 9999f), w, h)

        assertEquals(bounds.minX, pos.x, 0.01f)
        assertTrue(pos.y >= bounds.minY - 0.01f)
        assertTrue(pos.y + h <= bounds.maxBottom + 0.01f)
    }

    @Test fun togglingOrientationAtBottomEdgeKeepsWindowInsideBounds() {
        val bounds = shortLandscapePhoneBounds()
        val startLong = 800f
        val startPos = Offset(bounds.maxXFor(startLong), bounds.maxYFor(bounds.heightFor(startLong, false)))
        val (nextPos, nextLong, nextPortrait) = bounds.toggleOrientation(startPos, startLong, currentPortrait = false)

        assertTrue(nextPortrait)
        val resolvedLong = bounds.clampLongPx(nextLong, portrait = true)
        val w = bounds.widthFor(resolvedLong, portrait = true)
        val h = bounds.heightFor(resolvedLong, portrait = true)
        val pos = bounds.resolvePosition(nextPos, w, h)

        assertTrue(pos.x >= bounds.minX - 0.01f && pos.x + w <= bounds.maxRight + 0.01f)
        assertTrue(pos.y >= bounds.minY - 0.01f && pos.y + h <= bounds.maxBottom + 0.01f)
    }

    @Test fun dragAndResizeClampToAllEdges() {
        val bounds = portraitPhoneBounds()
        val longPx = bounds.clampLongPx(null, portrait = false)
        val w = bounds.widthFor(longPx, portrait = false)
        val h = bounds.heightFor(longPx, portrait = false)

        val draggedTopLeft = bounds.drag(Offset(100f, 200f), Offset(-5000f, -5000f), w, h)
        assertEquals(bounds.minX, draggedTopLeft.x, 0.01f)
        assertEquals(bounds.minY, draggedTopLeft.y, 0.01f)

        val (resizedPos, resizedLong) = bounds.resize(
            storedPosition = Offset(bounds.maxXFor(w), bounds.maxYFor(h)),
            storedLongSidePx = longPx,
            delta = Offset(400f, 0f),
            portrait = false,
        )
        val newW = bounds.widthFor(resizedLong, portrait = false)
        val newH = bounds.heightFor(resizedLong, portrait = false)
        assertTrue(resizedLong <= bounds.maxLongPx(portrait = false) + 0.01f)
        assertTrue(resizedPos.x + newW <= bounds.maxRight + 0.01f)
        assertTrue(resizedPos.y + newH <= bounds.maxBottom + 0.01f)
    }

    @Test fun imeShiftsMiniPlayerUpOnPortraitAndHidesOnCrampedLandscape() {
        val portraitIme = portraitPhoneBounds(imeBottomPx = 900f, bottomGapPx = 36f)
        assertFalse(portraitIme.shouldHideForIme(minVisibleHeightPx = 240f))
        val longPx = portraitIme.clampLongPx(null, portrait = false)
        val w = portraitIme.widthFor(longPx, portrait = false)
        val h = portraitIme.heightFor(longPx, portrait = false)
        val pos = portraitIme.resolvePosition(null, w, h)
        assertTrue(pos.y + h <= portraitIme.containerHeightPx - 900f - 36f + 0.01f)

        val crampedLandscapeIme = shortLandscapePhoneBounds(imeBottomPx = 820f)
        assertTrue(crampedLandscapeIme.shouldHideForIme(minVisibleHeightPx = 240f))
    }
}
