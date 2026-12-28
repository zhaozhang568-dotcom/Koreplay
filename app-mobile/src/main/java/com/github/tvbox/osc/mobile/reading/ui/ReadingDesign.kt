package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwPalette

/**
 * 三大阅读领域的视觉人格：
 * - Novel：书卷温润感（微信读书 / 起点读书），3:4.2 书封比例 + 书脊微光
 * - Comic：鲜活画廊感（哔哩哔哩漫画 / 快看漫画），3:4.1 海报比例 + 状态角标
 * - Audio：声境黑胶感（喜马拉雅 / 微信听书 / Apple Podcasts），1:1 专辑封面 + 声波徽标
 */
enum class ReadingDomain(
    val label: String,
    val unit: String,
    val coverAspect: Float,
    val icon: ImageVector,
    val accentLight: Color,
    val accentDark: Color,
) {
    Novel(
        label = "小说",
        unit = "章",
        coverAspect = 0.71f,
        icon = Icons.Rounded.AutoStories,
        accentLight = Color(0xFFB55D2B),
        accentDark = Color(0xFFE7A977),
    ),
    Comic(
        label = "漫画",
        unit = "话",
        coverAspect = 0.72f,
        icon = Icons.Outlined.Palette,
        accentLight = Color(0xFFE04D6B),
        accentDark = Color(0xFFFF859D),
    ),
    Audio(
        label = "听书",
        unit = "集",
        coverAspect = 1.0f,
        icon = Icons.Rounded.Headphones,
        accentLight = Color(0xFFD96426),
        accentDark = Color(0xFFFFA566),
    ),
    ;

    fun accent(dark: Boolean): Color = if (dark) accentDark else accentLight
}

@Composable
fun isReadingDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.45f

@Composable
fun readingAccent(domain: ReadingDomain): Color = domain.accent(isReadingDark())

/** 从封面提取的沉浸色板，用于详情页头图、播放器与悬浮条 */
@Immutable
data class ReadingCoverColors(
    val primary: Color,
    val secondary: Color,
    val background: Color,
    val accent: Color,
)

@Composable
fun rememberCoverColors(coverUrl: String, domain: ReadingDomain): ReadingCoverColors {
    val context = LocalContext.current
    val validUrl = remember(coverUrl) {
        coverUrl.takeIf { it.isNotBlank() && !ReadingCoverPlaceholder.isPlaceholder(it) }.orEmpty()
    }
    val extracted by produceState<List<Long>?>(null, validUrl) {
        value = if (validUrl.isBlank()) null else RfwPalette.extract(context, validUrl)
    }
    val fallback = remember(domain) {
        when (domain) {
            ReadingDomain.Novel -> listOf(0xFF3E352CL, 0xFF28221DL, 0xFF13110FL, 0xFFE5B486L)
            ReadingDomain.Comic -> listOf(0xFF38293EL, 0xFF231B2BL, 0xFF100E16L, 0xFFFF8BA3L)
            ReadingDomain.Audio -> listOf(0xFF2D384EL, 0xFF1F2438L, 0xFF0E1019L, 0xFFFFAB6FL)
        }
    }
    val raw = extracted ?: fallback
    val primary by animateColorAsState(Color(raw[0]), tween(460), label = "rcPrimary")
    val secondary by animateColorAsState(Color(raw[1]), tween(460), label = "rcSecondary")
    val background by animateColorAsState(Color(raw[2]), tween(460), label = "rcBackground")
    val accent by animateColorAsState(Color(raw[3]), tween(460), label = "rcAccent")
    return ReadingCoverColors(primary, secondary, background, accent)
}

/** 响应式网格列数：兼顾竖屏手机、横屏手机、折叠屏与平板 */
fun readingGridColumns(availableWidth: Dp, style: ReadingStyle, domain: ReadingDomain = ReadingDomain.Novel): Int {
    val w = availableWidth.value
    return when (style) {
        ReadingStyle.Grid -> when {
            w >= 1120f -> 7
            w >= 900f -> 6
            w >= 680f -> 5
            w >= 500f -> 4
            else -> 3
        }
        ReadingStyle.LargeGrid -> when {
            w >= 1040f -> 5
            w >= 760f -> 4
            w >= 520f -> 3
            else -> 2
        }
        ReadingStyle.List, ReadingStyle.List2, ReadingStyle.TextList -> when {
            w >= 980f -> 3
            w >= 580f -> 2
            else -> 1
        }
    }
}

/** 封面墙（书架 / 搜索结果）响应式列数 */
fun readingPosterColumns(availableWidth: Dp, narrowRailPresent: Boolean = false): Int {
    val w = availableWidth.value
    return when {
        w >= 1080f -> 7
        w >= 860f -> 6
        w >= 640f -> 5
        w >= 460f -> 4
        w >= 310f -> 3
        else -> if (narrowRailPresent) 2 else 3
    }
}

/** 列表型页面（历史、下载管理、专辑目录）在宽屏上自动双列 */
fun readingListColumns(availableWidth: Dp): Int = when {
    availableWidth.value >= 1080f -> 3
    availableWidth.value >= 600f -> 2
    else -> 1
}

/** 章节网格（漫画选话等）响应式列数 */
fun readingEpisodeColumns(availableWidth: Dp): Int = when {
    availableWidth.value >= 900f -> 6
    availableWidth.value >= 680f -> 5
    availableWidth.value >= 460f -> 4
    else -> 3
}

/** 统一卡片表层色与细描边，浅色干净通透、深色层次克制 */
@Composable
fun readingCardContainer(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (isReadingDark()) {
        scheme.surfaceVariant.copy(alpha = 0.56f)
    } else {
        scheme.surface
    }
}

@Composable
fun readingCardBorder(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (isReadingDark()) {
        Color.White.copy(alpha = 0.08f)
    } else {
        scheme.outlineVariant.copy(alpha = 0.55f)
    }
}

/** 详情页沉浸渐变顶底背景：浅色柔雾融入纸白底，深色沉入夜色底（使用全幅矩形柔光，避免圆形硬边） */
@Composable
fun ReadingDetailBackdrop(
    colors: ReadingCoverColors,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val base = scheme.background
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    0f to colors.primary.copy(alpha = if (dark) 0.68f else 0.24f),
                    0.50f to colors.secondary.copy(alpha = if (dark) 0.34f else 0.09f),
                    1f to base,
                ),
            )
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        0f to colors.accent.copy(alpha = if (dark) 0.16f else 0.14f),
                        0.55f to colors.accent.copy(alpha = if (dark) 0.05f else 0.04f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.78f, size.height * 0.16f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
            },
    )
}

/** 无封面 / 默认占位封面时的精品出版风格封面底图 */
@Composable
internal fun EditorialFallbackCover(
    title: String,
    domain: ReadingDomain,
    palette: List<Color>,
    modifier: Modifier = Modifier,
) {
    val clean = title.trim()
    Box(
        modifier
            .background(Brush.linearGradient(palette))
            .drawBehind {
                // 柔和光晕（使用 drawRect 覆盖全图，不裁切出圆形硬边）
                drawRect(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.8f, size.height * 0.18f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
                when (domain) {
                    ReadingDomain.Audio -> {
                        // 声纹同心圆
                        val c = Offset(size.width * 0.5f, size.height * 0.52f)
                        repeat(4) { i ->
                            drawCircle(
                                color = Color.White.copy(alpha = 0.08f + i * 0.02f),
                                radius = size.minDimension * (0.20f + i * 0.11f),
                                center = c,
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                    }
                    ReadingDomain.Novel -> {
                        // 精装书脊折痕与内框线
                        val spineX = size.width * 0.09f
                        drawLine(
                            color = Color.Black.copy(alpha = 0.18f),
                            start = Offset(spineX, 0f),
                            end = Offset(spineX, size.height),
                            strokeWidth = 1.2.dp.toPx(),
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.22f),
                            start = Offset(spineX + 1.4.dp.toPx(), 0f),
                            end = Offset(spineX + 1.4.dp.toPx(), size.height),
                            strokeWidth = 0.8.dp.toPx(),
                        )
                        val inset = size.minDimension * 0.08f
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.16f),
                            topLeft = Offset(spineX + inset * 0.7f, inset),
                            size = Size(size.width - spineX - inset * 1.7f, size.height - inset * 2f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = Stroke(width = 0.75.dp.toPx()),
                        )
                    }
                    ReadingDomain.Comic -> {
                        // 动感斜向高光带
                        drawLine(
                            color = Color.White.copy(alpha = 0.14f),
                            start = Offset(size.width * 0.12f, size.height * 0.86f),
                            end = Offset(size.width * 0.88f, size.height * 0.16f),
                            strokeWidth = size.minDimension * 0.16f,
                        )
                    }
                }
            },
    ) {
        if (clean.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = clean.take(8),
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = if (clean.length <= 4) 14.sp else 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = if (domain == ReadingDomain.Novel) FontFamily.Serif else FontFamily.Default,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .width(18.dp)
                        .height(1.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.45f)),
                )
            }
        }
    }
}

/** 轻盈的骨架屏脉冲卡片，加载首屏时替代干巴巴的转圈 */
@Composable
fun ReadingGridSkeleton(
    columns: Int,
    domain: ReadingDomain,
    modifier: Modifier = Modifier,
    count: Int = 9,
) {
    val transition = rememberInfiniteTransition(label = "readingSkeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.56f,
        animationSpec = infiniteRepeatable(
            animation = tween(880, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    val rows = (count + columns - 1) / columns
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(rows) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(columns) {
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(domain.coverAspect)
                                .clip(RoundedCornerShape(12.dp))
                                .background(base),
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .fillMaxWidth(0.86f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(base),
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            Modifier
                                .fillMaxWidth(0.55f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(base.copy(alpha = alpha * 0.72f)),
                        )
                    }
                }
            }
        }
    }
}

/** 动态声波指示器（用于听书正在播放、小说 TTS 朗读中） */
@Composable
fun AudioWaveBars(
    playing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 3,
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val p0 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "w0",
    )
    val p1 by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.26f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "w1",
    )
    val p2 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(tween(370, easing = LinearEasing), RepeatMode.Reverse),
        label = "w2",
    )
    val heights = if (playing) listOf(p0, p1, p2) else listOf(0.4f, 0.7f, 0.5f)
    Canvas(modifier.size(width = 14.dp, height = 13.dp)) {
        val count = barCount.coerceIn(3, 3)
        val gap = size.width * 0.18f
        val barW = (size.width - gap * (count - 1)) / count
        repeat(count) { i ->
            val h = size.height * heights[i]
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

/** 首页「继续阅读 / 继续追漫 / 接着收听」精选续读横幅卡 */
@Composable
fun ReadingContinueCard(
    domain: ReadingDomain,
    title: String,
    subtitle: String,
    cover: String,
    badge: String,
    progressFraction: Float? = null,
    isLivePlaying: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()
    val shape = RoundedCornerShape(18.dp)
    val container = if (dark) {
        Brush.horizontalGradient(
            listOf(
                accent.copy(alpha = 0.16f),
                scheme.surfaceVariant.copy(alpha = 0.62f),
            ),
        )
    } else {
        Brush.horizontalGradient(
            listOf(
                accent.copy(alpha = 0.09f),
                scheme.surface,
            ),
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (dark) 0.dp else 4.dp, shape, ambientColor = Color.Black.copy(0.08f), spotColor = Color.Black.copy(0.08f))
            .clip(shape)
            .background(container)
            .border(0.8.dp, accent.copy(alpha = if (dark) 0.28f else 0.18f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val coverW = if (domain == ReadingDomain.Audio) 52.dp else 44.dp
        val coverH = if (domain == ReadingDomain.Audio) 52.dp else 60.dp
        ReadingCover(
            url = cover,
            modifier = Modifier.size(coverW, coverH),
            radius = if (domain == ReadingDomain.Audio) 12.dp else 8.dp,
            title = title,
            domain = domain,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isLivePlaying) {
                    AudioWaveBars(playing = true, color = accent, modifier = Modifier.size(12.dp))
                }
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                )
            }
            Text(
                text = readableName(title, "继续"),
                modifier = Modifier.padding(top = 2.dp),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                modifier = Modifier.padding(top = 2.dp),
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progressFraction != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurface.copy(alpha = 0.08f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction.coerceIn(0.03f, 1f))
                            .clip(CircleShape)
                            .background(accent),
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(accent)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = if (dark) Color(0xFF15141A) else Color.White,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = when (domain) {
                    ReadingDomain.Novel -> "续读"
                    ReadingDomain.Comic -> "续看"
                    ReadingDomain.Audio -> if (isLivePlaying) "播放页" else "续听"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (dark) Color(0xFF15141A) else Color.White,
            )
        }
    }
}

/** 章节分段快捷栏（例如 1-50、51-100），百章以上小说/漫画/有声书快速定位 */
@Composable
fun ChapterRangeBar(
    totalCount: Int,
    chunkSize: Int = 50,
    selectedChunk: Int,
    accent: Color,
    descending: Boolean = false,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (totalCount <= chunkSize) return
    val chunks = (totalCount + chunkSize - 1) / chunkSize
    val labels = remember(totalCount, chunkSize, descending) {
        (0 until chunks).map { index ->
            if (!descending) {
                val start = index * chunkSize + 1
                val end = ((index + 1) * chunkSize).coerceAtMost(totalCount)
                "$start-$end"
            } else {
                val high = totalCount - index * chunkSize
                val low = (high - chunkSize + 1).coerceAtLeast(1)
                "$high-$low"
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(labels) { idx, label ->
            val active = idx == selectedChunk
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (active) accent.copy(alpha = if (dark) 0.24f else 0.15f)
                        else scheme.surfaceVariant,
                    )
                    .border(
                        width = if (active) 1.dp else 0.6.dp,
                        color = if (active) accent.copy(alpha = 0.72f) else scheme.outlineVariant,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) accent else scheme.onSurface.copy(alpha = 0.80f),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 精致微标签（高对比清晰可读，浅色带白底半透描边，深色带柔和亮色底） */
@Composable
fun ReadingMetaPill(
    text: String,
    accent: Color? = null,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val bg = when {
        accent != null -> accent.copy(alpha = if (dark) 0.22f else 0.14f)
        dark -> Color.White.copy(alpha = 0.10f)
        else -> scheme.surface.copy(alpha = 0.86f)
    }
    val borderColor = when {
        accent != null -> accent.copy(alpha = if (dark) 0.36f else 0.24f)
        dark -> Color.White.copy(alpha = 0.12f)
        else -> scheme.outlineVariant.copy(alpha = 0.65f)
    }
    val fg = accent ?: scheme.onSurface.copy(alpha = 0.86f)
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(bg)
            .border(0.6.dp, borderColor, shape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
