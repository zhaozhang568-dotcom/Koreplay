package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import xyz.doikki.videoplayer.player.VideoView

internal val MiniPlayerDefaultLongSide = 208.dp
internal val MiniPlayerMinLongSide = 180.dp
internal val MiniPlayerMaxLongSide = 360.dp
private val MiniPlayerCornerRadius = 12.dp
private val MiniPlayerResizeHitZone = 36.dp

/** Pure layout bounds and geometry calculations for the floating in-app mini player. */
internal data class MiniPlayerBounds(
    val containerWidthPx: Float,
    val containerHeightPx: Float,
    val startInsetPx: Float,
    val endInsetPx: Float,
    val topInsetPx: Float,
    val bottomInsetPx: Float,
    val imeBottomPx: Float,
    val bottomGapPx: Float,
    val marginPx: Float,
    val minLongBasePx: Float,
    val maxLongCapPx: Float,
    val defaultLongPx: Float,
) {
    val minX: Float get() = startInsetPx + marginPx
    val maxRight: Float get() = (containerWidthPx - endInsetPx - marginPx).coerceAtLeast(minX + 1f)
    val minY: Float get() = topInsetPx + marginPx
    val bottomClearancePx: Float get() = maxOf(bottomInsetPx + bottomGapPx, imeBottomPx + marginPx)
    val maxBottom: Float get() = (containerHeightPx - bottomClearancePx).coerceAtLeast(minY + 1f)
    val usableWidth: Float get() = (maxRight - minX).coerceAtLeast(1f)
    val usableHeight: Float get() = (maxBottom - minY).coerceAtLeast(1f)

    /** Hide only when IME leaves too little vertical room to fit a usable mini window. */
    fun shouldHideForIme(minVisibleHeightPx: Float): Boolean =
        imeBottomPx > 0f && (containerHeightPx - bottomClearancePx - minY) < minVisibleHeightPx

    fun maxLongPx(portrait: Boolean): Float {
        val fitMax = if (portrait) {
            minOf(usableHeight, usableWidth * 16f / 9f)
        } else {
            minOf(usableWidth, usableHeight * 16f / 9f)
        }
        val ratioCap = minOf(containerWidthPx, containerHeightPx) * 0.85f
        return minOf(maxLongCapPx, ratioCap, fitMax).coerceAtLeast(1f)
    }

    fun effectiveMinLongPx(portrait: Boolean): Float = minOf(minLongBasePx, maxLongPx(portrait))

    fun clampLongPx(storedLongSidePx: Float?, portrait: Boolean): Float {
        val maxLong = maxLongPx(portrait)
        val minLong = minOf(minLongBasePx, maxLong)
        return (storedLongSidePx ?: defaultLongPx).coerceIn(minLong, maxLong)
    }

    fun widthFor(longPx: Float, portrait: Boolean): Float = if (portrait) longPx * 9f / 16f else longPx
    fun heightFor(longPx: Float, portrait: Boolean): Float = if (portrait) longPx else longPx * 9f / 16f

    fun maxXFor(widthPx: Float): Float = (maxRight - widthPx).coerceAtLeast(minX)
    fun maxYFor(heightPx: Float): Float = (maxBottom - heightPx).coerceAtLeast(minY)

    fun resolvePosition(storedPosition: Offset?, widthPx: Float, heightPx: Float): Offset {
        val maxX = maxXFor(widthPx)
        val maxY = maxYFor(heightPx)
        val raw = storedPosition ?: Offset(maxX, maxY)
        return Offset(raw.x.coerceIn(minX, maxX), raw.y.coerceIn(minY, maxY))
    }

    fun drag(storedPosition: Offset?, delta: Offset, widthPx: Float, heightPx: Float): Offset {
        val base = resolvePosition(storedPosition, widthPx, heightPx)
        return Offset(
            (base.x + delta.x).coerceIn(minX, maxXFor(widthPx)),
            (base.y + delta.y).coerceIn(minY, maxYFor(heightPx)),
        )
    }

    fun resize(
        storedPosition: Offset?,
        storedLongSidePx: Float?,
        delta: Offset,
        portrait: Boolean,
    ): Pair<Offset, Float> {
        val baseLong = clampLongPx(storedLongSidePx, portrait)
        val basePos = resolvePosition(
            storedPosition,
            widthFor(baseLong, portrait),
            heightFor(baseLong, portrait),
        )
        val horizontal = abs(delta.x) >= abs(delta.y)
        val deltaLong = if (portrait) {
            if (horizontal) delta.x * 16f / 9f else delta.y
        } else {
            if (horizontal) delta.x else delta.y * 16f / 9f
        }
        val newLong = (baseLong + deltaLong).coerceIn(effectiveMinLongPx(portrait), maxLongPx(portrait))
        val newWidth = widthFor(newLong, portrait)
        val newHeight = heightFor(newLong, portrait)
        val newPos = Offset(
            basePos.x.coerceIn(minX, maxXFor(newWidth)),
            basePos.y.coerceIn(minY, maxYFor(newHeight)),
        )
        return newPos to newLong
    }

    fun toggleOrientation(
        storedPosition: Offset?,
        storedLongSidePx: Float?,
        currentPortrait: Boolean,
    ): Triple<Offset?, Float?, Boolean> {
        val currentLong = clampLongPx(storedLongSidePx, currentPortrait)
        val currentPos = resolvePosition(
            storedPosition,
            widthFor(currentLong, currentPortrait),
            heightFor(currentLong, currentPortrait),
        )
        val nextPortrait = !currentPortrait
        val nextLong = clampLongPx(storedLongSidePx ?: currentLong, nextPortrait)
        val nextWidth = widthFor(nextLong, nextPortrait)
        val nextHeight = heightFor(nextLong, nextPortrait)
        val nextPos = if (storedPosition != null) {
            Offset(
                currentPos.x.coerceIn(minX, maxXFor(nextWidth)),
                currentPos.y.coerceIn(minY, maxYFor(nextHeight)),
            )
        } else {
            null
        }
        val keptLong = if (storedLongSidePx != null) nextLong else null
        return Triple(nextPos, keptLong, nextPortrait)
    }
}

// Copy of the supplied copy.svg (24x24, stroke 2, round caps/joins).
private val MiniOrientationIcon: ImageVector = ImageVector.Builder(
    name = "MiniOrientation",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).addPath(
    pathData = PathParser().parsePathString(
        "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2z",
    ).toNodes(),
    fill = null,
    stroke = SolidColor(Color.White),
    strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).addPath(
    pathData = PathParser().parsePathString(
        "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2",
    ).toNodes(),
    fill = null,
    stroke = SolidColor(Color.White),
    strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).build()

/**
 * In-app mini player. It never enters Android PiP by itself; it only keeps the
 * global session visible above the page stack. The card is draggable,
 * resizable from its bottom-right grip, and can swap between 16:9 and 9:16.
 */
@Composable
internal fun MiniPlayerHost(
    session: PlayerSession,
    portrait: Boolean,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    onDrag: (Offset) -> Unit = {},
    onResize: (Offset) -> Unit = {},
    onToggleOrientation: () -> Unit = {},
    surfaceSyncKey: Any? = null,
    modifier: Modifier = Modifier,
) {
    // 小窗尺寸下弹幕易挡住画面，遵循「小窗隐藏弹幕」偏好，退出小窗立即恢复。
    DisposableEffect(session, PlaybackPrefs.pipHideDanmaku) {
        session.onMiniModeChanged(true)
        onDispose { session.onMiniModeChanged(false) }
    }
    val playing = session.playing
    val playState = session.playState
    val buffering = playState == VideoView.STATE_PREPARING || playState == VideoView.STATE_BUFFERING
    val errored = playState == VideoView.STATE_ERROR
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnResize by rememberUpdatedState(onResize)
    Box(
        modifier = modifier
            .shadow(12.dp, RoundedCornerShape(MiniPlayerCornerRadius))
            .clip(RoundedCornerShape(MiniPlayerCornerRadius))
            .background(Color.Black)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(MiniPlayerCornerRadius))
            .pointerInput(Unit) {
                var resizing = false
                detectDragGestures(
                    onDragStart = { start ->
                        val zone = MiniPlayerResizeHitZone.toPx()
                        resizing = start.x >= size.width - zone && start.y >= size.height - zone
                    },
                    onDragEnd = {
                        resizing = false
                        session.host.post {
                            session.host.requestLayout()
                            session.videoView.surfaceView?.requestLayout()
                        }
                    },
                    onDragCancel = {
                        resizing = false
                        session.host.post {
                            session.host.requestLayout()
                            session.videoView.surfaceView?.requestLayout()
                        }
                    },
                ) { change, dragAmount ->
                    change.consume()
                    if (resizing) currentOnResize(dragAmount) else currentOnDrag(dragAmount)
                }
            }
            .clickable(role = Role.Button, onClick = onExpand),
    ) {
        if (session.audioOnly) ListeningBackdrop(session.mediaPoster)
        PlayerSurface(
            session = session,
            modifier = Modifier.fillMaxSize(),
            active = true,
            clipCornerRadius = MiniPlayerCornerRadius,
            surfaceSyncKey = surfaceSyncKey,
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.38f),
                        0.26f to Color.Transparent,
                        0.68f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.58f),
                    ),
                ),
        )
        if (session.audioOnly && !buffering && !errored) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight - 84.dp, 96.dp)
                if (portrait && side >= 48.dp) {
                    ListeningCover(session.mediaPoster, Modifier.size(side), 9.dp)
                } else if (!portrait) {
                    val artSize = minOf(52.dp, maxHeight - 66.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (artSize > 28.dp) ListeningCover(session.mediaPoster, Modifier.size(artSize), 8.dp)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(session.title.substringAfter(" · "), color = Color.White, fontSize = 14.sp,
                                lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (artSize >= 36.dp && session.singer.isNotBlank()) Text(session.singer,
                                color = Color.White.copy(.7f), fontSize = 11.sp, lineHeight = 15.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (session.duration > 0) {
                Box(Modifier.align(Alignment.BottomStart).height(2.dp)
                    .fillMaxWidth((session.position.toFloat() / session.duration).coerceIn(0f, 1f)).background(Color.White))
            }
        }
        if (buffering) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(22.dp),
            )
        } else if (errored) {
            Text(
                text = "播放出错，点此展开",
                color = Color.White,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        // Drag affordance. The whole card is draggable; this only hints it.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .size(width = 28.dp, height = 3.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.55f)),
        )
        // Bottom-right resize grip. The whole corner is a 36dp hit zone in the
        // gesture detector above; this is only the visual affordance.
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(16.dp),
        ) {
            val stroke = 1.4.dp.toPx()
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = Offset(size.width - stroke, size.height * 0.35f),
                end = Offset(size.width * 0.35f, size.height - stroke),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White.copy(alpha = 0.32f),
                start = Offset(size.width - stroke, size.height * 0.65f),
                end = Offset(size.width * 0.65f, size.height - stroke),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        MiniIconButton(
            icon = MiniOrientationIcon,
            description = if (portrait) "切换为横屏" else "切换为竖屏",
            onClick = onToggleOrientation,
            iconSize = 15.dp,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
        )
        MiniIconButton(
            icon = Icons.Rounded.Close,
            description = "关闭小窗",
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
        )
        MiniIconButton(
            icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            description = if (playing) "暂停" else "播放",
            onClick = { session.togglePlay() },
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
        )
        Text(
            text = if (session.audioOnly && !portrait) session.currentLyric.ifBlank { formatTime(session.position) } else session.title,
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 40.dp, end = 22.dp, bottom = 9.dp),
        )
    }
}

@Composable
private fun MiniIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.42f)),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.fillMaxSize(),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = Color.White,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
