package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 小说 / 听书 / 漫画三个阅读扩展共用的小件。
 * 换源弹窗刻意与宿主站点弹窗一致：屏幕居中的圆角卡片、顶部搜索框、只有名字的列表、当前项打勾。
 */
@Composable
fun ReadingCover(url: String, modifier: Modifier = Modifier, radius: Dp = 10.dp, title: String = "") {
    val palette = remember(title) { coverPalette(title) }
    var failed by remember(url) { mutableStateOf(false) }
    val showImage = url.isNotBlank() && !ReadingCoverPlaceholder.isPlaceholder(url) && !failed
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(Brush.linearGradient(palette)),
    ) {
        // 没封面 / 源只给了「默认封面占位图」时，用书名做一个好看的色卡，比一片灰干净
        val initials = title.trim().let { if (it.isEmpty()) "" else it.take(2) }
        if (initials.isNotEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = initials,
                    color = Color.White.copy(alpha = 0.96f),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (showImage) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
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

/** 按书名生成一组稳定的渐变色，同一本书每次进都是同一个色 */
private fun coverPalette(title: String): List<Color> {
    val palettes = listOf(
        listOf(Color(0xFF5B6BB5), Color(0xFF8E79C9)),
        listOf(Color(0xFFB4626B), Color(0xFFD98B79)),
        listOf(Color(0xFF3F7F7A), Color(0xFF68A886)),
        listOf(Color(0xFF8A5A9E), Color(0xFFB87FBF)),
        listOf(Color(0xFF4C6E8C), Color(0xFF7FA0B8)),
        listOf(Color(0xFF9A6B3F), Color(0xFFC79A63)),
        listOf(Color(0xFF6A5A8E), Color(0xFF9A87BE)),
        listOf(Color(0xFF356E5E), Color(0xFF67A08C)),
    )
    if (title.isBlank()) return listOf(Color(0xFF4A4A55), Color(0xFF5F5F6D))
    val index = (title.hashCode() and 0x7FFFFFFF) % palettes.size
    return palettes[index]
}

@Composable
fun ReadingChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ReadingSectionTitle(text: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Text(trailing, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ReadingLoading(text: String = "加载中…") {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
        Text(text, Modifier.padding(top = 12.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ReadingEmpty(text: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ReadingError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, fontSize = 13.sp, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        TextButton(onClick = onRetry) { Text("重试", fontSize = 13.sp) }
    }
}

@Composable
fun ReadingTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    content: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 4.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
            }
        }
        Column(Modifier.weight(1f).padding(start = if (onBack == null) 12.dp else 0.dp)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        content()
    }
}

@Composable
fun ReadingItemCell(item: ReadingItem, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        ReadingCover(item.cover, Modifier.fillMaxWidth().aspectRatio(0.72f), title = item.name)
        Text(
            text = item.name,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.remarks.ifBlank { item.author },
            modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 列表底部留白，配合宿主给的底栏让位高度 */
fun readingBottomSpacer(padding: Dp): Dp = padding + 16.dp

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

/** 换源弹窗：所有阅读扩展共用一个，传进来的源列表已经是本类型的（[画]/[书]/[听]） */
@Composable
fun ReadingSourcePicker(
    sources: List<ReadingSource>,
    currentKey: String,
    onDismiss: () -> Unit,
    onSelect: (ReadingSource) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, sources) {
        val key = query.trim()
        if (key.isEmpty()) sources else sources.filter { it.name.contains(key, ignoreCase = true) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.94f),
        ) {
            Column(Modifier.padding(12.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索源…", fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    shape = RoundedCornerShape(14.dp),
                )
                if (shown.isEmpty()) {
                    Text(
                        text = if (sources.isEmpty()) "当前接口配置里没有这类站点" else "没有匹配的源",
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(top = 6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        items(shown, key = { it.key }) { source ->
                            val selected = source.key == currentKey
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                        else MaterialTheme.colorScheme.surface,
                                    )
                                    .clickable { onSelect(source) }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = source.name,
                                    modifier = Modifier.weight(1f),
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (selected) {
                                    Icon(
                                        Icons.Outlined.Check,
                                        contentDescription = "当前源",
                                        tint = MaterialTheme.colorScheme.primary,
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
