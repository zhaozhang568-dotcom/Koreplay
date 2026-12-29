package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.util.DefaultConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 小说 / 听书 / 漫画三个阅读扩展共用的核心视觉基础件。
 */
@Composable
fun ReadingCover(
    url: String,
    modifier: Modifier = Modifier,
    radius: Dp = 10.dp,
    title: String = "",
    domain: ReadingDomain = ReadingDomain.Novel,
) {
    val resolvedUrl = remember(url) {
        if (url.startsWith("proxy://")) runCatching { DefaultConfig.checkReplaceProxy(url) }.getOrDefault(url) else url
    }
    val palette = remember(title, domain) { coverPalette(title, domain) }
    var failed by remember(resolvedUrl) { mutableStateOf(false) }
    val showImage = resolvedUrl.isNotBlank() && !ReadingCoverPlaceholder.isPlaceholder(resolvedUrl) && !failed
    val dark = isReadingDark()
    val shape = RoundedCornerShape(radius)
    Box(
        modifier
            .shadow(
                elevation = if (dark) 4.dp else 5.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f),
            )
            .clip(shape)
            .border(
                width = 0.6.dp,
                color = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f),
                shape = shape,
            ),
    ) {
        EditorialFallbackCover(
            title = title,
            domain = domain,
            palette = palette,
            modifier = Modifier.fillMaxSize(),
        )
        if (showImage) {
            val imageModel = rememberPicModel(resolvedUrl)
            AsyncImage(
                model = imageModel ?: resolvedUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        if (domain == ReadingDomain.Novel) {
                            // 实体精装书脊折痕与左侧微高光
                            val spineW = (size.width * 0.075f).coerceIn(3.dp.toPx(), 8.dp.toPx())
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0f to Color.Black.copy(alpha = 0.24f),
                                    0.45f to Color.White.copy(alpha = 0.18f),
                                    0.72f to Color.Black.copy(alpha = 0.10f),
                                    1f to Color.Transparent,
                                    startX = 0f,
                                    endX = spineW,
                                ),
                            )
                        }
                    },
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error) failed = true
                },
            )
        }
    }
}

/** 各站「这本书没有封面」时返回的默认图，认出来就别当封面展示 */
internal object ReadingCoverPlaceholder {
    private val markers = listOf(
        "default-book-cover", "default_book_cover", "default-cover", "default_cover",
        "defaultcover", "default-book", "no-cover", "no_cover", "nocover",
        "no-pic", "no_pic", "nopic", "no-image", "no_image", "noimage",
        "placeholder", "defaultimg", "default_img", "img/default", "/default/",
        "cover_default", "empty_cover", "empty-cover",
    )

    fun isPlaceholder(url: String): Boolean {
        val lower = url.lowercase()
        return markers.any { lower.contains(it) }
    }
}

/** 按书名生成一组稳定的高级低饱和渐变色，不同领域微调色温 */
private fun coverPalette(title: String, domain: ReadingDomain): List<Color> {
    val palettes = when (domain) {
        ReadingDomain.Novel -> listOf(
            listOf(Color(0xFF4A3D34), Color(0xFF7D6351)),
            listOf(Color(0xFF2D4946), Color(0xFF537B73)),
            listOf(Color(0xFF39445E), Color(0xFF66789E)),
            listOf(Color(0xFF693B44), Color(0xFF9F636B)),
            listOf(Color(0xFF584467), Color(0xFF886F9C)),
            listOf(Color(0xFF6C5432), Color(0xFFA08052)),
            listOf(Color(0xFF2F455C), Color(0xFF597A96)),
            listOf(Color(0xFF3A4E3B), Color(0xFF668265)),
        )
        ReadingDomain.Comic -> listOf(
            listOf(Color(0xFF4E356B), Color(0xFF9B5A8E)),
            listOf(Color(0xFF9E3B52), Color(0xFFD96D6B)),
            listOf(Color(0xFF2B5278), Color(0xFF4F88B8)),
            listOf(Color(0xFF296662), Color(0xFF52A08D)),
            listOf(Color(0xFF8F4C2A), Color(0xFFD4814C)),
            listOf(Color(0xFF3F4588), Color(0xFF787DC4)),
        )
        ReadingDomain.Audio -> listOf(
            listOf(Color(0xFF24344D), Color(0xFF47638C)),
            listOf(Color(0xFF4B2E3F), Color(0xFF8A546C)),
            listOf(Color(0xFF254442), Color(0xFF4A7D75)),
            listOf(Color(0xFF523828), Color(0xFF946546)),
            listOf(Color(0xFF332D54), Color(0xFF645B96)),
            listOf(Color(0xFF3C444D), Color(0xFF6A7787)),
        )
    }
    if (title.isBlank()) return listOf(Color(0xFF3B3F4C), Color(0xFF545A6B))
    val index = (title.hashCode() and 0x7FFFFFFF) % palettes.size
    return palettes[index]
}

@Composable
fun ReadingChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) accent
                else scheme.surfaceVariant.copy(alpha = if (dark) 0.45f else 0.65f),
            )
            .border(
                width = if (selected) 0.dp else 0.6.dp,
                color = if (selected) Color.Transparent else readingCardBorder(),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            color = if (selected) {
                if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White
            } else {
                scheme.onSurface.copy(alpha = 0.82f)
            },
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ReadingSectionTitle(
    text: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Text(
                trailing,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ReadingLoading(text: String = "加载中…") {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            Modifier.size(28.dp),
            strokeWidth = 2.4.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ReadingEmpty(
    text: String,
    icon: ImageVector = Icons.Outlined.Inbox,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.5f else 0.75f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = text,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(scheme.primary)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                Text(
                    text = actionLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onPrimary,
                )
            }
        }
    }
}

@Composable
fun ReadingError(message: String, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 28.dp)
            .clip(shape)
            .background(readingCardContainer())
            .border(0.75.dp, readingCardBorder(), shape)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(scheme.error.copy(alpha = if (dark) 0.16f else 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.CloudOff,
                contentDescription = null,
                tint = scheme.error,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = message,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(scheme.primary)
                .clickable(onClick = onRetry)
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                tint = scheme.onPrimary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "重新加载",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onPrimary,
            )
        }
    }
}

@Composable
fun ReadingTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    content: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = if (onBack != null) 6.dp else 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = scheme.onSurface,
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = if (onBack != null) 2.dp else 0.dp)) {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            content()
        }
        HorizontalDivider(thickness = 0.5.dp, color = readingCardBorder().copy(alpha = 0.55f))
    }
}

/** 领域定制化的精品封面卡片：小说精装书封、漫画海报带更新角标、听书 1:1 专辑带耳机徽标 */
@Composable
fun ReadingItemCell(
    item: ReadingItem,
    domain: ReadingDomain = ReadingDomain.Novel,
    badgeOverride: String? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val title = readableName(item.name, "未命名")
    val badge = (badgeOverride ?: item.remarks).trim()
    val sub = when (domain) {
        ReadingDomain.Comic -> item.author.ifBlank { item.remarks }
        ReadingDomain.Audio -> item.author.ifBlank { item.remarks }
        ReadingDomain.Novel -> item.author.ifBlank { item.remarks }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 2.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(domain.coverAspect),
        ) {
            ReadingCover(
                url = item.cover,
                modifier = Modifier.fillMaxSize(),
                radius = if (domain == ReadingDomain.Audio) 14.dp else 10.dp,
                title = title,
                domain = domain,
            )
            // 漫画与有声书在封面底缘叠加清晰但不喧宾夺主的状态微角标
            if (domain == ReadingDomain.Comic && badge.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                            ),
                        )
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = badge,
                        color = Color.White.copy(alpha = 0.94f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (domain == ReadingDomain.Audio) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                            ),
                        )
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (badge.isNotBlank()) {
                            Text(
                                text = badge,
                                modifier = Modifier.weight(1f),
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(4.dp))
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        Box(
                            Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.52f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            } else if (domain == ReadingDomain.Novel && badge.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badge,
                        color = Color.White.copy(alpha = 0.94f),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            text = title,
            modifier = Modifier.padding(top = 7.dp, start = 2.dp, end = 2.dp),
            fontSize = 13.sp,
            lineHeight = 17.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub.isNotBlank() && sub != badge) {
            Text(
                text = sub,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (domain == ReadingDomain.Novel && sub.isNotBlank()) {
            Text(
                text = sub,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 列表底部留白，配合宿主给的底栏让位高度 */
fun readingBottomSpacer(padding: Dp): Dp = padding + 20.dp

/**
 * 有些源的 vod_name / 章节名直接塞了详情页地址（酷我听书就有），
 * 直接展示会把一整条 http://search.kuwo.cn/... 铺在标题上，这里兜底成可读文案。
 */
fun readableName(raw: String, fallback: String = ""): String {
    val text = raw.trim().replace(Regex("\\s+"), " ")
    if (text.isEmpty()) return fallback
    if (text.startsWith("http://", true) || text.startsWith("https://", true)) return fallback
    return text
}

fun readingTimeText(at: Long): String =
    if (at <= 0L) "" else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))

/**
 * 换源弹窗：竖屏采用现代底部抽屉，横屏采用居中精致卡片或右侧面板，
 * 顶部自带极简胶囊搜索框、源数量角标与当前源高亮状态。
 */
@Composable
fun ReadingSourcePicker(
    sources: List<ReadingSource>,
    currentKey: String,
    onDismiss: () -> Unit,
    onSelect: (ReadingSource) -> Unit,
    domain: ReadingDomain = ReadingDomain.Novel,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, sources) {
        val key = query.trim()
        if (key.isEmpty()) sources else sources.filter { it.name.contains(key, ignoreCase = true) }
    }
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .imePadding(),
        ) {
            val wide = maxWidth > maxHeight && maxWidth >= 520.dp
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = null, indication = null, onClick = onDismiss),
            )
            val panelModifier = if (wide) {
                Modifier
                    .align(Alignment.CenterEnd)
                    .statusBarsPadding()
                    .width(minOf(400.dp, maxWidth * 0.56f))
                    .fillMaxHeight()
            } else {
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * 0.78f)
            }
            val shape = if (wide) {
                RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            } else {
                RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            }
            Surface(
                color = scheme.surface,
                shape = shape,
                tonalElevation = 2.dp,
                shadowElevation = 16.dp,
                modifier = panelModifier,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                        )
                        .padding(top = if (wide) 14.dp else 10.dp, bottom = 12.dp),
                ) {
                    if (!wide) {
                        Box(
                            Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 10.dp)
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(scheme.onSurface.copy(alpha = 0.16f)),
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(accent.copy(alpha = if (dark) 0.18f else 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(domain.icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                text = "切换${domain.label}源",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "共 ${sources.size} 个可用站点",
                                fontSize = 11.5.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", modifier = Modifier.size(20.dp))
                        }
                    }

                    // 极简胶囊搜索框
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(42.dp)
                            .clip(RoundedCornerShape(50))
                            .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.72f))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text("搜索站点名称…", fontSize = 13.5.sp, color = scheme.onSurfaceVariant)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                cursorBrush = SolidColor(accent),
                                textStyle = TextStyle(color = scheme.onSurface, fontSize = 14.sp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "清空",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .clickable { query = "" },
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (shown.isEmpty()) {
                        Text(
                            text = if (sources.isEmpty()) "当前接口配置里没有${domain.label}站点" else "没有匹配的站点",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                            fontSize = 13.sp,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f, fill = false),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(shown, key = { it.key }) { source ->
                                val selected = source.key == currentKey
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) accent.copy(alpha = if (dark) 0.16f else 0.10f)
                                            else Color.Transparent,
                                        )
                                        .border(
                                            width = if (selected) 0.9.dp else 0.dp,
                                            color = if (selected) accent.copy(alpha = 0.45f) else Color.Transparent,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .clickable { onSelect(source) }
                                        .padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) accent else scheme.onSurfaceVariant.copy(alpha = 0.25f)),
                                    )
                                    Text(
                                        text = source.name,
                                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                                        fontSize = 15.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) accent else scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (selected) {
                                        Box(
                                            Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(accent),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = "当前源",
                                                tint = if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
