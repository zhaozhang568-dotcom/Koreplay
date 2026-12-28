package com.github.tvbox.osc.mobile.ext.audio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.audio.data.AudioPlayback
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.reading.ui.AudioWaveBars
import com.github.tvbox.osc.mobile.reading.ui.ReadingCoverPlaceholder
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen
import com.github.tvbox.osc.mobile.reading.ui.readableName
import com.github.tvbox.osc.mobile.reading.ui.rememberCoverColors
import com.github.tvbox.osc.mobile.ui.player.ListeningCover
import kotlin.math.roundToInt

/**
 * 喜马拉雅 × Apple Music 级听书悬浮胶囊播放条：
 * - 随专辑封面提取沉浸底色 + 细腻玻璃亮边 + 动态播放声波角标
 * - 切 Tab 不中断、阅读全屏自动避让、全屏自由拖拽并记忆落点
 */
@Composable
internal fun AudioFloatBar(navInset: Dp = 0.dp, hidden: Boolean = false, onOpen: () -> Unit) {
    if (hidden) return
    if (!AudioPlayback.alive) return
    if (ReadingFullscreen.anyActive()) return

    val book = AudioPlayback.item ?: return
    val chapter = AudioPlayback.chapter
    val playing = AudioPlayback.playing
    val progress = if (AudioPlayback.duration > 0L) {
        (AudioPlayback.position.toFloat() / AudioPlayback.duration).coerceIn(0f, 1f)
    } else 0f
    val cover = book.cover.takeUnless { ReadingCoverPlaceholder.isPlaceholder(it) }.orEmpty()
    val colors = rememberCoverColors(cover, ReadingDomain.Audio)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val barWidth = minOf(304.dp, maxWidth - 20.dp)
        val barWidthPx = with(density) { barWidth.toPx() }
        val marginPx = with(density) { 10.dp.toPx() }
        val topLimit = with(density) { minOf(68.dp, (maxHeight - 72.dp).coerceAtLeast(0.dp)).toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val barHeightPx = with(density) { 64.dp.toPx() }
        val bottomLimit = (maxH - barHeightPx - with(density) { navInset.toPx() } - marginPx)
            .coerceAtLeast(topLimit)

        val minX = marginPx.coerceAtMost((maxW - barWidthPx).coerceAtLeast(0f))
        val maxX = (maxW - barWidthPx - marginPx).coerceAtLeast(minX)
        val spanX = (maxX - minX).coerceAtLeast(1f)
        val spanY = (bottomLimit - topLimit).coerceAtLeast(1f)

        var pos by remember(minX, maxX, spanY, topLimit) {
            mutableStateOf(
                Offset(
                    minX + AudioStore.floatX() * spanX,
                    topLimit + AudioStore.floatY() * spanY,
                ),
            )
        }
        var dragging by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(22.dp)

        Surface(
            modifier = Modifier
                .width(barWidth)
                .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .clip(shape)
                .pointerInput(minX, maxX, spanY, topLimit, bottomLimit) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            dragging = false
                            AudioStore.setFloatPos(
                                ((pos.x - minX) / spanX).coerceIn(0f, 1f),
                                ((pos.y - topLimit) / spanY).coerceIn(0f, 1f),
                            )
                        },
                        onDragCancel = {
                            dragging = false
                            AudioStore.setFloatPos(
                                ((pos.x - minX) / spanX).coerceIn(0f, 1f),
                                ((pos.y - topLimit) / spanY).coerceIn(0f, 1f),
                            )
                        },
                        onDrag = { change, delta ->
                            change.consume()
                            pos = Offset(
                                (pos.x + delta.x).coerceIn(minX, maxX),
                                (pos.y + delta.y).coerceIn(topLimit, bottomLimit),
                            )
                        },
                    )
                }
                .clickable(onClick = onOpen),
            shape = shape,
            color = Color.Transparent,
            shadowElevation = if (dragging) 16.dp else 10.dp,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colors.primary.copy(alpha = 0.96f),
                                colors.secondary.copy(alpha = 0.96f),
                            ),
                        ),
                    )
                    .border(0.8.dp, Color.White.copy(alpha = 0.16f), shape),
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp)) {
                        ListeningCover(cover, Modifier.fillMaxSize(), radius = 12.dp)
                        if (playing) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .padding(horizontal = 3.dp, vertical = 2.dp),
                            ) {
                                AudioWaveBars(playing = true, color = colors.accent, modifier = Modifier.size(10.dp))
                            }
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                        Text(
                            text = readableName(chapter?.name.orEmpty(), "第 ${AudioPlayback.chapterIndex + 1} 集"),
                            color = Color.White,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = readableName(book.name, book.author),
                            modifier = Modifier.padding(top = 2.dp),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = AudioPlayback::toggle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playing) "暂停" else "继续播放",
                            tint = Color(0xFF14161F),
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    IconButton(onClick = AudioPlayback::stop, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "关闭播放",
                            modifier = Modifier.size(18.dp),
                            tint = Color.White.copy(alpha = 0.72f),
                        )
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
            }
        }
    }
}
