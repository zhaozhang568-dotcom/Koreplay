package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 媒体徽章（播放设置 → 徽章包）：规格徽章在播放器左上、平台 Logo 在右上角。
 * 规格只认实际播放流：分辨率取视频真实尺寸，HDR/编码/音频取当前选中音视频轨的
 * 标签文字，识别不到就不显示，绝不按片名或站源名猜规格。
 * 平台从线路名、当前集地址和详情元信息里认官方平台，认不到不显示。
 * 内置徽章包两套：彩色（透明描边彩字）、白色（透明描边白字）；
 * 自定义徽章包（BadgePacks）有图标用图标绘制，缺图回退文字。
 */

internal data class SpecBadge(val text: String, val color: Color)

internal data class PlatformBadge(val name: String, val color: Color)

/** 当前流的规格徽章：分辨率 / HDR / 编码 / 音频，识别不到的项直接缺席 */
internal fun mediaSpecBadges(session: PlayerSession): List<SpecBadge> {
    val badges = mutableListOf<SpecBadge>()
    val size = session.videoSizeText.split("×", "x", "X")
        .mapNotNull { it.trim().toIntOrNull() }
    if (size.size >= 2 && size[0] > 0 && size[1] > 0) {
        val w = size[0]
        val h = size[1]
        val label = when {
            w >= 3800 || h >= 2100 -> "4K"
            w >= 2500 || h >= 1400 -> "2K"
            h >= 1000 -> "1080P"
            h >= 700 -> "720P"
            h >= 460 -> "480P"
            else -> "${h}P"
        }
        badges += SpecBadge(label, Color(0xFFFFC53D))
    }
    val videoLabel = runCatching {
        session.tracks(TrackKind.Video).firstOrNull { it.selected }?.label().orEmpty()
    }.getOrDefault("").uppercase()
    val audioLabel = runCatching {
        session.tracks(TrackKind.Audio).firstOrNull { it.selected }?.label().orEmpty()
    }.getOrDefault("").uppercase()
    when {
        "DOLBY VISION" in videoLabel || "DOVI" in videoLabel || Regex("""\bDV\b""").containsMatchIn(videoLabel) ->
            badges += SpecBadge("Dolby Vision", Color(0xFFB388FF))
        "HDR10+" in videoLabel -> badges += SpecBadge("HDR10+", Color(0xFFFF8A65))
        "HDR" in videoLabel -> badges += SpecBadge("HDR", Color(0xFFFF8A65))
        "HLG" in videoLabel -> badges += SpecBadge("HLG", Color(0xFFFF8A65))
    }
    when {
        "AV1" in videoLabel -> badges += SpecBadge("AV1", Color(0xFF4FC3F7))
        "HEVC" in videoLabel || "H265" in videoLabel || "H.265" in videoLabel || "265" in videoLabel ->
            badges += SpecBadge("HEVC", Color(0xFF4FC3F7))
        "AVC" in videoLabel || "H264" in videoLabel || "H.264" in videoLabel || "264" in videoLabel ->
            badges += SpecBadge("H.264", Color(0xFF4FC3F7))
    }
    Regex("""(\d{2,3})\s*(FPS|帧)""").find(videoLabel)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it >= 48 }?.let { badges += SpecBadge("${it}fps", Color(0xFF81C784)) }
    when {
        "ATMOS" in audioLabel -> badges += SpecBadge("Dolby Atmos", Color(0xFFBA68C8))
        "TRUEHD" in audioLabel -> badges += SpecBadge("TrueHD", Color(0xFFBA68C8))
        "DTS" in audioLabel -> badges += SpecBadge("DTS", Color(0xFFBA68C8))
        "EAC3" in audioLabel || "E-AC-3" in audioLabel || "DD+" in audioLabel ->
            badges += SpecBadge("DD+", Color(0xFFBA68C8))
        "AC3" in audioLabel || "AC-3" in audioLabel -> badges += SpecBadge("AC3", Color(0xFFBA68C8))
        "FLAC" in audioLabel -> badges += SpecBadge("FLAC", Color(0xFFBA68C8))
        "AAC" in audioLabel -> badges += SpecBadge("AAC", Color(0xFFBA68C8))
    }
    return badges
}

/** 从线路名 / 当前集地址 / 元信息认官方平台，认不到返回 null 不显示 */
internal fun mediaPlatformBadge(vararg hints: String): PlatformBadge? {
    val text = hints.joinToString(" ").lowercase()
    if (text.isBlank()) return null
    return when {
        "腾讯" in text || "v.qq" in text || "qq.com" in text || "tencent" in text ->
            PlatformBadge("腾讯视频", Color(0xFF00C2FF))
        "爱奇艺" in text || "iqiyi" in text || "qiyi" in text ->
            PlatformBadge("爱奇艺", Color(0xFF00E676))
        "优酷" in text || "youku" in text ->
            PlatformBadge("优酷", Color(0xFF29B6F6))
        "芒果" in text || "mgtv" in text ->
            PlatformBadge("芒果TV", Color(0xFFFFCA28))
        "哔哩" in text || "bilibili" in text || "b23.tv" in text ->
            PlatformBadge("哔哩哔哩", Color(0xFFFB7299))
        "咪咕" in text || "migu" in text ->
            PlatformBadge("咪咕视频", Color(0xFFFF7043))
        "搜狐" in text || "sohu" in text ->
            PlatformBadge("搜狐视频", Color(0xFFE53935))
        "西瓜" in text || "ixigua" in text ->
            PlatformBadge("西瓜视频", Color(0xFFFF5252))
        "netflix" in text || "奈飞" in text ->
            PlatformBadge("Netflix", Color(0xFFE50914))
        "disney" in text || "迪士尼" in text ->
            PlatformBadge("Disney+", Color(0xFF4FC3F7))
        "hbo" in text || "max.com" in text ->
            PlatformBadge("Max", Color(0xFF7E57C2))
        "prime" in text || "amazon" in text ->
            PlatformBadge("Prime Video", Color(0xFF00A8E1))
        "apple" in text || "appletv" in text ->
            PlatformBadge("Apple TV+", Color(0xFFECEFF1))
        "hulu" in text ->
            PlatformBadge("Hulu", Color(0xFF1CE783))
        "youtube" in text ->
            PlatformBadge("YouTube", Color(0xFFFF3D00))
        else -> null
    }
}

@Composable
internal fun SpecBadgeRow(
    badges: List<SpecBadge>,
    whitePack: Boolean,
    modifier: Modifier = Modifier,
    pack: BadgePack? = null,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        badges.forEach { badge ->
            val entry = pack?.find(badge.text)
            val icon = entry?.iconFile ?: entry?.imageUrl
            if (icon != null) {
                AsyncImage(
                    model = icon,
                    contentDescription = badge.text,
                    contentScale = ContentScale.FillHeight,
                    modifier = Modifier.height(18.dp),
                )
            } else {
                val color = parseBadgeColor(entry?.textColorHex)
                    ?: parseBadgeColor(entry?.borderColorHex)
                    ?: parseBadgeColor(entry?.colorHex)
                    ?: if (whitePack) Color.White else badge.color
                val bg = parseBadgeColor(entry?.colorHex)?.takeIf { it.alpha > 0.05f }
                    ?: Color.Black.copy(alpha = 0.35f)
                Text(
                    badge.text,
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(bg)
                        .border(1.dp, color.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
internal fun PlatformBadgeView(
    badge: PlatformBadge,
    whitePack: Boolean,
    modifier: Modifier = Modifier,
    pack: BadgePack? = null,
) {
    val entry = pack?.find(badge.name)
    val icon = entry?.iconFile ?: entry?.imageUrl
    if (icon != null) {
        AsyncImage(
            model = icon,
            contentDescription = badge.name,
            contentScale = ContentScale.FillHeight,
            modifier = modifier.height(22.dp),
        )
        return
    }
    val color = parseBadgeColor(entry?.textColorHex)
        ?: parseBadgeColor(entry?.borderColorHex)
        ?: parseBadgeColor(entry?.colorHex)
        ?: if (whitePack) Color.White else badge.color
    val bg = parseBadgeColor(entry?.colorHex)?.takeIf { it.alpha > 0.05f }
        ?: Color.Black.copy(alpha = 0.35f)
    Text(
        badge.name,
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
