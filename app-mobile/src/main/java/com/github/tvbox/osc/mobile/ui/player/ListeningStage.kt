package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwPalette
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim

/** 沿用首页的封面取色缓存和对比度规则。无图和加载中的曲目也有独立的封面。 */
@Composable
internal fun ListeningBackdrop(cover: String) {
    val context = LocalContext.current
    val colors by produceState<List<Long>?>(null, cover) {
        value = if (cover.isBlank()) null else RfwPalette.extract(context, cover)
    }
    val top by animateColorAsState(Color(colors?.get(0) ?: 0xFF364769), tween(480), label = "coverTop")
    val shade by animateColorAsState(Color(colors?.get(1) ?: 0xFF422D42), tween(480), label = "coverShade")
    val bottom by animateColorAsState(Color(colors?.get(2) ?: 0xFF10121D), tween(480), label = "coverBottom")
    val glow by animateColorAsState(Color(colors?.get(3) ?: 0xFFBD90AC), tween(480), label = "coverLight")
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(top, shade, bottom)))
        .background(Brush.radialGradient(listOf(glow.copy(alpha = .18f), Color.Transparent)))
        .background(Brush.verticalGradient(listOf(Color.Transparent, bottom.copy(alpha = .86f)))))
}

@Composable
internal fun ListeningCover(cover: String, modifier: Modifier, radius: Dp = 18.dp) {
    val shape = RoundedCornerShape(radius)
    Box(modifier.shadow(18.dp, shape).clip(shape).border(1.dp, Color.White.copy(.13f), shape)) {
        Canvas(Modifier.fillMaxSize().background(Brush.linearGradient(
            listOf(Color(0xFF8F9DBD), Color(0xFF4D496A), Color(0xFF171932))))) {
            val side = size.minDimension
            val sun = Offset(size.width * .64f, size.height * .36f)
            drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFF3CF), Color(0xFFF08360)),
                side * .17f, side * .55f), side * .19f, sun)
            repeat(30) { index ->
                drawCircle(Color.White.copy(.24f), side * (.22f + index * .023f), sun, style = Stroke(side * .0016f))
            }
            repeat(4) { index ->
                val path = androidx.compose.ui.graphics.Path().apply {
                    val y = size.height * (.55f + index * .095f)
                    moveTo(0f, y)
                    cubicTo(size.width * .36f, y - side * .28f, size.width * .63f, y + side * .21f, size.width, y - side * .08f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(path, Color(0xFF14182F).copy(.32f + index * .18f))
            }
        }
        if (cover.isNotBlank()) AsyncImage(model = rememberPicModel(cover), contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** 只依赖播放器实际分到的区域，适用于分屏、旋转和折叠屏。 */
@Composable
internal fun ListeningStage(
    heading: String,
    onCollapse: () -> Unit,
    headerAction: @Composable () -> Unit,
    visual: @Composable (Dp) -> Unit,
    controls: @Composable (compact: Boolean) -> Unit,
) {
    SystemBarIconClaim(lightIcons = true)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 10.dp)) {
                IconButton(onCollapse, Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起播放页", Modifier.size(30.dp))
                }
                Text(heading, Modifier.align(Alignment.Center).padding(horizontal = 50.dp),
                    color = Color.White.copy(.84f), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.align(Alignment.CenterEnd)) { headerAction() }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val wide = maxWidth >= 490.dp && maxWidth > maxHeight + 40.dp
                val compact = maxHeight < if (wide) 340.dp else 540.dp
                if (wide) {
                    Row(Modifier.widthIn(max = 1120.dp).fillMaxSize()
                        .padding(horizontal = if (maxWidth > 800.dp) 42.dp else 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                        BoxWithConstraints(Modifier.weight(.92f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            visual(minOf(maxWidth, maxHeight - 8.dp, 420.dp).coerceAtLeast(0.dp))
                        }
                        Column(Modifier.weight(1.08f).verticalScroll(rememberScrollState())) { controls(compact) }
                    }
                } else {
                    val panelHeight = maxHeight * .8f
                    val inset = if (maxWidth < 360.dp) 16.dp else 28.dp
                    Column(Modifier.widthIn(max = 530.dp).fillMaxSize().padding(horizontal = inset),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            visual(minOf(maxWidth, maxHeight - 28.dp, 440.dp).coerceAtLeast(0.dp))
                        }
                        Column(Modifier.heightIn(max = panelHeight).verticalScroll(rememberScrollState())
                            .padding(bottom = if (compact) 6.dp else 28.dp)) { controls(compact) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ListeningTitle(title: String, subtitle: String, compact: Boolean, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = if (compact) 20.sp else 25.sp, lineHeight = if (compact) 26.sp else 32.sp,
                fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                color = Color.White)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = if (compact) 14.sp else 16.sp,
                modifier = Modifier.padding(top = 4.dp), color = Color.White.copy(.7f), lineHeight = 21.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action()
    }
}

@Composable
internal fun ListeningTimeline(position: Long, duration: Long, onSeek: (Long) -> Unit, inline: Boolean = false) {
    var preview by remember(duration) { mutableStateOf<Float?>(null) }
    val time = preview?.let { (duration * it).toLong() } ?: position
    val value = if (duration > 0) position.toFloat() / duration else 0f
    val end = if (duration > 0) formatTime(duration) else "--:--"
    val bar: @Composable (Modifier) -> Unit = {
        MediaScrubber(value, "播放进度", Color.White, duration > 0, it, { preview = it },
            { fraction -> onSeek((duration * fraction).toLong()) })
    }
    val tint = Color.White.copy(.74f)
    if (inline) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(time), color = tint, fontSize = 11.sp)
            bar(Modifier.weight(1f).padding(horizontal = 4.dp))
            Text(end, color = tint, fontSize = 11.sp)
        }
    } else {
        Box(Modifier.fillMaxWidth().height(58.dp)) {
            bar(Modifier.fillMaxWidth())
            Text(formatTime(time), Modifier.align(Alignment.BottomStart), color = tint, fontSize = 12.sp)
            Text(end, Modifier.align(Alignment.BottomEnd), color = tint, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun Transport(
    playing: Boolean,
    waiting: Boolean,
    compact: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggle: () -> Unit,
    book: Boolean = false,
    start: @Composable () -> Unit = {},
    end: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        start()
        IconButton(onPrev, enabled = hasPrev) {
            Icon(Icons.Rounded.SkipPrevious, if (book) "上一章" else "上一首", Modifier.size(34.dp),
                tint = Color.White.copy(if (hasPrev) 1f else .32f))
        }
        Box(Modifier.size(if (compact) 56.dp else 72.dp).clip(CircleShape).background(Color.White)
            .clickable(onClick = onToggle), contentAlignment = Alignment.Center) {
            val dark = Color(0xFF191923)
            if (waiting) CircularProgressIndicator(Modifier.size(24.dp), color = dark, strokeWidth = 2.dp)
            else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "暂停" else "播放",
                Modifier.size(if (compact) 34.dp else 42.dp), tint = dark)
        }
        IconButton(onNext, enabled = hasNext) {
            Icon(Icons.Rounded.SkipNext, if (book) "下一章" else "下一首", Modifier.size(34.dp),
                tint = Color.White.copy(if (hasNext) 1f else .32f))
        }
        end()
    }
}

@Composable
internal fun ListeningAction(icon: ImageVector, title: String, active: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.clip(CircleShape).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val tint = if (active) Color.White else Color.White.copy(.74f)
        Icon(icon, null, Modifier.size(21.dp), tint)
        Text(title, Modifier.padding(start = 5.dp), color = tint, fontSize = 13.sp, maxLines = 1)
    }
}
