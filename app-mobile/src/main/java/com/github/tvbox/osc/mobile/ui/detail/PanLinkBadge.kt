package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.pan.PanLinkCheck
import com.github.tvbox.osc.mobile.data.pan.PanLinkStatus
import com.github.tvbox.osc.mobile.ui.modern.modernPalette
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs

internal enum class PanLinkBadgeStyle {
    /** 普通卡片/列表底：语义淡底 + 语义色文字与圆点 */
    Default,
    /** 实心强调色选中底：跟随 `palette.onAccent` 的高对比磨砂胶囊 */
    OnAccent,
    /** 剧照/海报等影像底（TMDB 分集卡片）：深色半透明胶囊 + 白字 + 亮色状态圆点 */
    OnMedia,
}

/**
 * 网盘链接状态徽标：选集 URL 是网盘分享链接时异步检测并展示
 * 「夸克 · 有效 / 已失效 / 需提取码」；开关关闭、非网盘链接或检测无结论时不占位。
 */
@Composable
internal fun PanLinkBadge(
    url: String,
    modifier: Modifier = Modifier,
    onAccent: Boolean = false,
    style: PanLinkBadgeStyle = if (onAccent) PanLinkBadgeStyle.OnAccent else PanLinkBadgeStyle.Default,
) {
    if (!PlaybackPrefs.panLinkCheck) return
    val link = remember(url) { PanLinkCheck.parse(url) } ?: return
    var status by remember(url) { mutableStateOf<PanLinkStatus?>(null) }
    LaunchedEffect(url) { status = PanLinkCheck.check(url) }
    val (label, semanticColor) = when (status) {
        PanLinkStatus.Valid -> "有效" to Color(0xFF2E9E5B)
        PanLinkStatus.Invalid -> "已失效" to Color(0xFFD9534F)
        PanLinkStatus.NeedPassword -> "需提取码" to Color(0xFFE8A13A)
        else -> return
    }
    val palette = modernPalette()
    val lightOnAccent = palette.onAccent.luminance() > 0.5f
    val chipBg: Color
    val textColor: Color
    val dotColor: Color
    when (style) {
        PanLinkBadgeStyle.OnAccent -> {
            chipBg = palette.onAccent.copy(alpha = if (lightOnAccent) 0.22f else 0.14f)
            textColor = palette.onAccent
            dotColor = when (status) {
                PanLinkStatus.Valid -> if (lightOnAccent) Color(0xFF6BF198) else Color(0xFF147A3D)
                PanLinkStatus.Invalid -> if (lightOnAccent) Color(0xFFFF8580) else Color(0xFFB82925)
                PanLinkStatus.NeedPassword -> if (lightOnAccent) Color(0xFFFFD166) else Color(0xFFAD6800)
                else -> palette.onAccent
            }
        }
        PanLinkBadgeStyle.OnMedia -> {
            chipBg = Color.Black.copy(alpha = 0.62f)
            textColor = Color.White
            dotColor = when (status) {
                PanLinkStatus.Valid -> Color(0xFF5CE08A)
                PanLinkStatus.Invalid -> Color(0xFFFF7B77)
                PanLinkStatus.NeedPassword -> Color(0xFFFFCA58)
                else -> Color.White
            }
        }
        PanLinkBadgeStyle.Default -> {
            chipBg = semanticColor.copy(alpha = 0.14f)
            textColor = semanticColor
            dotColor = semanticColor
        }
    }
    Row(
        modifier
            .clip(RoundedCornerShape(5.dp))
            .background(chipBg)
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(4.dp))
        Text(
            "${link.provider.label} · $label",
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
