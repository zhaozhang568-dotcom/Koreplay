package com.github.tvbox.osc.mobile.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 无图收藏 / 历史封面的兜底样式。
 *
 * 盘搜这类网盘源给不出海报，空 pic 不再只画一个小电视图标，而是按片名稳定地生成
 * 一张「文字封面」：渐变色 + 片名首字，至少能一眼区分、知道是哪部。
 */

internal data class LibraryPosterTone(val start: Color, val end: Color, val glow: Color)

private val LibraryPosterTones = listOf(
    LibraryPosterTone(Color(0xFF1D2A45), Color(0xFF3B5F91), Color(0xFF8CB8FF)),
    LibraryPosterTone(Color(0xFF163B3E), Color(0xFF2C6E63), Color(0xFF8EE3C3)),
    LibraryPosterTone(Color(0xFF39203F), Color(0xFF6D3565), Color(0xFFD8A5DE)),
    LibraryPosterTone(Color(0xFF442817), Color(0xFF8A4A23), Color(0xFFF1A66B)),
    LibraryPosterTone(Color(0xFF1D3024), Color(0xFF3B6145), Color(0xFFA6D4A4)),
    LibraryPosterTone(Color(0xFF252A33), Color(0xFF4D5A6C), Color(0xFFB7C5D8)),
    LibraryPosterTone(Color(0xFF3A1D24), Color(0xFF7B3343), Color(0xFFE7A1AE)),
    LibraryPosterTone(Color(0xFF2F2A1F), Color(0xFF6B5A2B), Color(0xFFE8D38D)),
)

/** 同一片名永远落到同一组配色，不随列表顺序变。 */
internal fun libraryPosterTone(seed: String): LibraryPosterTone =
    LibraryPosterTones[(seed.hashCode() and Int.MAX_VALUE) % LibraryPosterTones.size]

/** 文字封面中央的大字：中文取前两个字，英文取前两个单词首字母。 */
internal fun libraryPosterMonogram(title: String): String {
    val text = title.trim()
    if (text.isEmpty()) return "?"
    val cjk = text.filter { it in '\u4e00'..'\u9fff' }.take(2)
    if (cjk.isNotEmpty()) return cjk
    val words = text.split(Regex("""[\s\-_/·:：]+""")).filter { it.isNotBlank() }
    val initials = words.take(2).mapNotNull { word -> word.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() }
    return initials.joinToString("").ifEmpty { "?" }
}

private val HtmlTag = Regex("""<[^>]*>""")
private val SizePrefix = Regex("""^\s*[\[【(（]\s*\d+(?:\.\d+)?\s*(?:KB|MB|GB|TB)\s*[\]】)）]\s*""", RegexOption.IGNORE_CASE)
private val MediaExtension = Regex("""\.(?:mp4|mkv|avi|mov|m2ts|ts|wmv|flv|rmvb|webm|iso)\s*$""", RegexOption.IGNORE_CASE)
private val FileTechnical = Regex(
    """(?<![A-Za-z0-9])(?:4K|8K|1080P?|2160P?|720P?|480P?|HDR10?\+?|DV|DoVi|WEB[.\- ]?DL|WEBRip|Blu[.\- ]?Ray|BDRip|HDRip|HDTV|DVDRip|REMUX|H\.?264|H\.?265|x264|x265|HEVC|AVC|10\s?bit|AAC(?:2\.0)?|DTS(?:HD)?|DDP?(?:5\.1)?|Atmos)(?![A-Za-z0-9])""",
    RegexOption.IGNORE_CASE,
)
private val BracketGroup = Regex("""[\[【][^\]】]*[\]】]""")
private val Spaces = Regex("""\s+""")

/**
 * 展示用的片名清洗：和 [clean] 一样先还原 HTML，再处理网盘文件名。
 * 「[26.68GB] Spider-Man.No.Way.Home.2.2021.1080p.WEB-DL.mp4」→「Spider-Man No Way Home 2 2021」。
 * 普通片名保持原样。
 */
internal fun libraryDisplayTitle(raw: String?): String {
    val cleaned = raw.orEmpty()
        .replace(HtmlTag, "")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .trim()
    if (cleaned.isEmpty()) return ""

    var text = cleaned.replace(SizePrefix, "")
    val fileLike = MediaExtension.containsMatchIn(text) ||
        FileTechnical.containsMatchIn(text) ||
        text.count { it == '.' } >= 3 ||
        text.count { it == '_' } >= 2
    if (!fileLike) return cleaned

    text = text.replace(MediaExtension, "")
    FileTechnical.find(text)?.let { if (it.range.first >= 2) text = text.substring(0, it.range.first) }
    text = text.replace(BracketGroup, " ").replace('.', ' ').replace('_', ' ')
    text = text.replace(Spaces, " ").trim()
    text = text.trim(' ', '.', '…', '·', '-', '—', '_')
    return text.ifBlank { cleaned }
}

/** [PosterImage] 的兜底：不依赖网络、不依赖额外图片，按片名生成一张有辨识度的封面。 */
@Composable
internal fun LibraryFallbackPoster(name: String?, modifier: Modifier) {
    val title = remember(name) { libraryDisplayTitle(name).ifBlank { "暂无海报" } }
    val tone = remember(title) { libraryPosterTone(title) }
    val mark = remember(title) { libraryPosterMonogram(title) }

    BoxWithConstraints(
        modifier.background(Brush.linearGradient(listOf(tone.start, tone.end))),
    ) {
        val w = maxWidth.value
        val wide = w >= 110f
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(tone.glow.copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width * 0.86f, size.height * 0.12f),
                        radius = size.width * 0.95f,
                    ),
                    radius = size.width * 0.95f,
                    center = Offset(size.width * 0.86f, size.height * 0.12f),
                )
                drawCircle(tone.glow.copy(alpha = 0.10f), size.width * 0.42f, Offset(size.width * 0.04f, size.height * 0.96f))
                drawRect(
                    Brush.verticalGradient(0.58f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.30f)),
                )
            },
        )
        Column(
            Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                mark,
                color = Color.White.copy(alpha = 0.95f),
                fontSize = (w * 0.31f).coerceIn(22f, 112f).sp,
                fontWeight = FontWeight.Black,
                lineHeight = (w * 0.36f).coerceIn(24f, 118f).sp,
                maxLines = 1,
            )
            if (wide) {
                Spacer(Modifier.height(6.dp))
                Text(
                    title,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = (w * 0.105f).coerceIn(10f, 22f).sp,
                    lineHeight = (w * 0.13f).coerceIn(12f, 26f).sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (wide) {
            Text(
                "暂无海报",
                color = Color.White.copy(alpha = 0.56f),
                fontSize = (w * 0.07f).coerceIn(8f, 12f).sp,
                maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp),
            )
        }
    }
}
