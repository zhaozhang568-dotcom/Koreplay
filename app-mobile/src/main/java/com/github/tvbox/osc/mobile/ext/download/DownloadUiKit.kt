package com.github.tvbox.osc.mobile.ext.download

import android.content.Context
import android.os.Environment
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.settings.formatBytes
import kotlin.math.abs
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Immutable
internal data class DownloadPalette(
    val dark: Boolean,
    val canvas: Color,
    val card: Color,
    val cardAlt: Color,
    val cardBorder: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val emerald: Color,
    val emeraldSoft: Color,
    val onEmerald: Color,
    val amber: Color,
    val amberSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val track: Color,
)

@Composable
internal fun rememberDownloadPalette(): DownloadPalette {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    return remember(scheme, dark) {
        val canvas = if (dark) {
            if (scheme.background == scheme.surface) Color(0xFF0D0D12) else scheme.background
        } else {
            if (scheme.background == scheme.surface) Color(0xFFF3F5F9) else scheme.background
        }
        val card = if (dark) {
            if (scheme.surface == Color.Black) Color(0xFF121217) else scheme.surface
        } else {
            Color.White
        }
        val cardAlt = if (dark) Color.White.copy(alpha = 0.06f) else Color(0xFF0F172A).copy(alpha = 0.045f)
        val border = if (dark) Color.White.copy(alpha = 0.08f) else Color(0xFF0F172A).copy(alpha = 0.07f)
        val emerald = if (dark) Color(0xFF34D399) else Color(0xFF059669)
        val amber = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
        val danger = if (dark) Color(0xFFF87171) else Color(0xFFDC2626)
        DownloadPalette(
            dark = dark,
            canvas = canvas,
            card = card,
            cardAlt = cardAlt,
            cardBorder = border,
            accent = scheme.primary,
            onAccent = scheme.onPrimary,
            accentSoft = scheme.primary.copy(alpha = if (dark) 0.17f else 0.11f),
            emerald = emerald,
            emeraldSoft = emerald.copy(alpha = if (dark) 0.16f else 0.11f),
            onEmerald = if (dark) Color(0xFF042F2E) else Color.White,
            amber = amber,
            amberSoft = amber.copy(alpha = if (dark) 0.16f else 0.12f),
            danger = danger,
            dangerSoft = danger.copy(alpha = if (dark) 0.16f else 0.10f),
            textPrimary = scheme.onSurface,
            textSecondary = scheme.onSurfaceVariant,
            textMuted = scheme.onSurfaceVariant.copy(alpha = 0.72f),
            track = scheme.onSurface.copy(alpha = if (dark) 0.11f else 0.08f),
        )
    }
}

internal fun isSplitLandscape(maxWidth: Dp, maxHeight: Dp): Boolean =
    maxWidth >= 540.dp && maxWidth > maxHeight

internal fun splitBytesText(bytes: Long): Pair<String, String> {
    if (bytes <= 0L) return "0" to "B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    val number = when {
        unitIndex == 0 -> value.toLong().toString()
        value >= 100.0 -> String.format(Locale.US, "%.0f", value)
        value >= 10.0 -> String.format(Locale.US, "%.1f", value)
        else -> String.format(Locale.US, "%.2f", value)
    }
    return number to units[unitIndex]
}

@Composable
internal fun rememberDiskSpace(
    context: Context,
    storage: DownloadStorage,
    refreshKey: Int,
    pollWhileActive: Boolean,
): State<Pair<Long, Long>> = produceState(0L to 0L, storage, refreshKey, pollWhileActive) {
    do {
        value = withContext(Dispatchers.IO) {
            val directory = if (storage == DownloadStorage.PRIVATE) {
                context.filesDir
            } else {
                Environment.getExternalStorageDirectory()
            }
            directory.usableSpace to directory.totalSpace
        }
        if (!pollWhileActive) break
        delay(5000)
    } while (isActive)
}

@Composable
internal fun DownloadCard(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val shape = RoundedCornerShape(radius)
    val rimBorder = remember(palette.dark, palette.cardBorder) {
        if (palette.dark) {
            BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.05f)),
                ),
            )
        } else {
            BorderStroke(1.dp, palette.cardBorder)
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = palette.card,
            border = rimBorder,
            content = content,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = palette.card,
            border = rimBorder,
            content = content,
        )
    }
}

@Composable
internal fun DownloadIconTile(
    icon: ImageVector,
    tint: Color,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    radius: Dp = 11.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
internal fun DownloadPillBadge(
    text: String,
    tint: Color,
    background: Color = tint.copy(alpha = 0.12f),
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        }
        Text(
            text = text,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
internal fun TabularByteFigure(
    bytes: Long,
    numberSize: TextUnit = 30.sp,
    unitSize: TextUnit = 13.sp,
    color: Color = rememberDownloadPalette().textPrimary,
    unitColor: Color = rememberDownloadPalette().textSecondary,
) {
    val (number, unit) = remember(bytes) { splitBytesText(bytes) }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = number,
            fontSize = numberSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.8).sp,
            color = color,
            maxLines = 1,
            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = unit,
            fontSize = unitSize,
            fontWeight = FontWeight.SemiBold,
            color = unitColor,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

@Composable
internal fun DeviceStorageMeter(
    offlineBytes: Long,
    disk: Pair<Long, Long>,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    val free = disk.first.coerceAtLeast(0L)
    val total = disk.second.coerceAtLeast(0L)
    val used = (total - free).coerceAtLeast(0L)
    val offlineClamped = offlineBytes.coerceAtMost(used)
    val otherUsed = (used - offlineClamped).coerceAtLeast(0L)
    val denom = total.coerceAtLeast(1L).toFloat()
    val offlineFrac by animateFloatAsState(
        targetValue = if (total > 0L) (offlineClamped / denom).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "offlineDiskFrac",
    )
    val otherFrac by animateFloatAsState(
        targetValue = if (total > 0L) (otherUsed / denom).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "otherDiskFrac",
    )
    val usedPct = if (total > 0L) ((used.toDouble() / total) * 100.0).toInt().coerceIn(0, 100) else 0
    val otherColor = palette.textSecondary.copy(alpha = if (palette.dark) 0.30f else 0.22f)

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!compact) {
                Icon(
                    Icons.Rounded.SdStorage,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = if (total > 0L) "设备已用 $usedPct%" else "读取存储空间…",
                color = palette.textSecondary,
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (total > 0L) "可用 ${formatBytes(free)}" else "--",
                color = palette.textPrimary,
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
        }
        Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 6.dp else 7.dp)
                .clip(CircleShape),
        ) {
            val r = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(color = palette.track, cornerRadius = r)
            if (total > 0L) {
                val minVisible = 4.dp.toPx()
                val offW = if (offlineClamped > 0L) maxOf(size.width * offlineFrac, minVisible) else 0f
                val gap = if (offW > 0f && otherUsed > 0L) 2.dp.toPx() else 0f
                val otherStart = (offW + gap).coerceAtMost(size.width)
                val otherW = (size.width * otherFrac).coerceAtMost((size.width - otherStart).coerceAtLeast(0f))
                if (otherW > 0f) {
                    drawRect(
                        color = otherColor,
                        topLeft = Offset(otherStart, 0f),
                        size = Size(otherW, size.height),
                    )
                }
                if (offW > 0f) {
                    drawRect(
                        color = palette.accent,
                        topLeft = Offset.Zero,
                        size = Size(offW.coerceAtMost(size.width), size.height),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SegmentedTabPill(
    options: List<Pair<String, Int?>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    Row(
        modifier
            .clip(RoundedCornerShape(13.dp))
            .background(palette.cardAlt)
            .border(1.dp, palette.cardBorder, RoundedCornerShape(13.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, (label, count) ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(
                targetValue = if (selected) palette.card else Color.Transparent,
                animationSpec = tween(180),
                label = "segBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (selected) palette.textPrimary else palette.textSecondary,
                animationSpec = tween(180),
                label = "segFg",
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .then(
                        if (selected) Modifier.border(0.8.dp, palette.cardBorder, RoundedCornerShape(10.dp))
                        else Modifier,
                    )
                    .clickable { onSelect(index) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
                if (count != null) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (selected) palette.accentSoft else palette.track)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = count.toString(),
                            color = if (selected) palette.accent else palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
        }
    }
}

private val PosterFallbackPalettes = listOf(
    listOf(Color(0xFF1A2542), Color(0xFF2B4170), Color(0xFF151C31)),
    listOf(Color(0xFF142E2B), Color(0xFF1F544C), Color(0xFF0E201E)),
    listOf(Color(0xFF33202B), Color(0xFF5D344A), Color(0xFF21141C)),
    listOf(Color(0xFF2B2418), Color(0xFF574424), Color(0xFF1C170F)),
    listOf(Color(0xFF1E2438), Color(0xFF3B366B), Color(0xFF141826)),
    listOf(Color(0xFF1B2B38), Color(0xFF274E6B), Color(0xFF111C26)),
)

@Composable
internal fun DownloadPosterThumb(
    pic: String,
    title: String,
    width: Dp,
    height: Dp,
    radius: Dp = 10.dp,
    badge: String? = null,
    topLeftBadge: String? = null,
    showPlayOverlay: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(radius)
    val fallbackColors = remember(title) {
        PosterFallbackPalettes[abs(title.hashCode()) % PosterFallbackPalettes.size]
    }
    val model = rememberPicModel(pic.ifBlank { null })

    Box(
        modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(Brush.linearGradient(fallbackColors))
            .border(0.75.dp, Color.White.copy(alpha = 0.12f), shape),
    ) {
        // Fallback artwork visible whenever poster is missing or offline
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.14f),
                modifier = Modifier.size((minOf(width.value, height.value) * 0.56f).dp),
            )
            val mark = title.trim().take(2)
            if (mark.isNotEmpty() && !showPlayOverlay) {
                Text(
                    text = mark,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = if (height < 48.dp) 12.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                )
            }
        }

        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }

        // Subtle bottom scrim so corner badge is always razor-sharp
        if (!badge.isNullOrBlank()) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(height * 0.48f)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                        ),
                    ),
            )
        }

        if (!topLeftBadge.isNullOrBlank()) {
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(10.dp),
                )
                Text(
                    text = topLeftBadge,
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        if (showPlayOverlay) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(if (height < 50.dp) 24.dp else 28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.46f))
                    .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(if (height < 50.dp) 15.dp else 17.dp),
                )
            }
        }

        if (!badge.isNullOrBlank()) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
            ) {
                Text(
                    text = badge,
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/** Primary prominent file size label for a download item (e.g. "3.21 GB" or "1.00 GB"). */
internal fun primaryFileSizeLabel(item: DownloadItem): String? {
    val bytes = item.progress.bytes
    val total = item.progress.effectiveTotalBytes
    return when {
        item.status == DownloadStatus.DONE && bytes > 0L -> formatBytes(bytes)
        total > 0L -> formatBytes(total)
        bytes > 0L -> formatBytes(bytes)
        else -> null
    }
}

/** Secondary progress volume label (e.g. "642 MB / 1.00 GB" when total is known and still transferring). */
internal fun transferBytesRatioLabel(item: DownloadItem): String? {
    if (item.status == DownloadStatus.DONE) return null
    val bytes = item.progress.bytes
    val total = item.progress.effectiveTotalBytes
    return when {
        bytes > 0L && total > bytes -> "${formatBytes(bytes)} / ${formatBytes(total)}"
        bytes > 0L -> formatBytes(bytes)
        else -> null
    }
}

/** Remaining download time estimate (e.g. "剩余 2分38秒" / "剩余 42秒") when speed and total size are known. */
internal fun formatEtaLabel(item: DownloadItem): String? {
    if (item.status != DownloadStatus.DOWNLOADING || item.packing) return null
    val speed = item.progress.speed
    val total = item.progress.effectiveTotalBytes
    val remaining = total - item.progress.bytes
    if (speed <= 1024L || remaining <= 0L) return null
    val seconds = (remaining / speed).coerceAtLeast(1L)
    val hours = seconds / 3600L
    val mins = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return when {
        hours > 0L -> "剩 ${hours}时${mins}分"
        mins > 0L -> String.format(Locale.US, "剩 %d分%02d秒", mins, secs)
        else -> "剩 ${secs}秒"
    }
}

/** 3D layered stacked poster folder for multi-episode series headers. */
@Composable
internal fun StackedSeriesPosterThumb(
    pic: String,
    title: String,
    episodeCount: Int,
    width: Dp = 76.dp,
    height: Dp = 44.dp,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    val back1 = if (palette.dark) Color.White.copy(alpha = 0.11f) else Color(0xFF0F172A).copy(alpha = 0.085f)
    val back2 = if (palette.dark) Color.White.copy(alpha = 0.06f) else Color(0xFF0F172A).copy(alpha = 0.045f)
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier
            .padding(top = 4.dp, end = 4.dp)
            .size(width = width, height = height),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .offset(x = 4.dp, y = (-4).dp)
                .scale(0.92f)
                .clip(shape)
                .background(back2)
                .border(0.6.dp, palette.cardBorder, shape),
        )
        Box(
            Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = (-2).dp)
                .scale(0.96f)
                .clip(shape)
                .background(back1)
                .border(0.6.dp, palette.cardBorder, shape),
        )
        DownloadPosterThumb(
            pic = pic,
            title = title,
            width = width,
            height = height,
            radius = 9.dp,
            badge = "$episodeCount 集",
        )
    }
}

/** Ambient liquid progress fill sweeping subtly across active/paused download cards. */
internal fun Modifier.liquidProgressWash(
    fraction: Float?,
    downloading: Boolean,
    paused: Boolean,
    palette: DownloadPalette,
): Modifier {
    val f = fraction?.coerceIn(0f, 1f) ?: return this
    if (f <= 0.005f || (!downloading && !paused)) return this
    val startColor = when {
        paused -> palette.amber.copy(alpha = if (palette.dark) 0.11f else 0.075f)
        else -> palette.accent.copy(alpha = if (palette.dark) 0.13f else 0.075f)
    }
    val endColor = when {
        paused -> palette.amber.copy(alpha = if (palette.dark) 0.03f else 0.02f)
        else -> palette.accent.copy(alpha = if (palette.dark) 0.04f else 0.025f)
    }
    val edgeGlow = if (paused) Color.Transparent else palette.accent.copy(alpha = if (palette.dark) 0.18f else 0.10f)
    return drawBehind {
        val fillW = size.width * f
        if (fillW > 1f) {
            drawRect(
                brush = Brush.horizontalGradient(listOf(startColor, endColor), startX = 0f, endX = fillW),
                topLeft = Offset.Zero,
                size = Size(fillW, size.height),
            )
            if (downloading && fillW > 16.dp.toPx()) {
                val glowW = 28.dp.toPx().coerceAtMost(fillW)
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, edgeGlow), startX = fillW - glowW, endX = fillW),
                    topLeft = Offset(fillW - glowW, 0f),
                    size = Size(glowW, size.height),
                )
            }
        }
    }
}

@Composable
internal fun BatchSelectCircle(selected: Boolean, modifier: Modifier = Modifier) {
    val palette = rememberDownloadPalette()
    Box(
        modifier
            .size(21.dp)
            .clip(CircleShape)
            .background(if (selected) palette.accent else Color.Transparent)
            .border(
                width = if (selected) 0.dp else 1.5.dp,
                color = if (selected) Color.Transparent else palette.textMuted.copy(alpha = 0.55f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.onAccent,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}
