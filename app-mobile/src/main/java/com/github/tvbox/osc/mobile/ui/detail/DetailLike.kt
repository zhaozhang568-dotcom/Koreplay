package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import kotlin.math.roundToLong

/** 点赞红：点亮后的实心爱心与数量同色 */
private val LikeRed = Color(0xFFFF2E4D)

/**
 * 详情页点赞爱心（纯显示效果，不调源站接口）：
 * 默认空心，点一下变红色实心并弹一下、数量 +1，再点取消变回空心、数量 -1。
 * 数量从备注里解析（红果源把点赞数拼进 vod_remarks，形如 ❤️12.3万），
 * 点赞状态按 源+详情ID 本地持久化，重启不丢。
 */
@Composable
internal fun DetailLikeButton(info: DetailInfo?, idleTint: Color, compact: Boolean = false) {
    if (info == null) return
    val context = LocalContext.current
    val key = remember(info.sourceKey, info.id, info.name) {
        val id = info.id.ifBlank { info.name }
        "${info.sourceKey}|$id"
    }
    val prefs = remember(context) { context.getSharedPreferences("detail_likes", android.content.Context.MODE_PRIVATE) }
    var liked by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
    val baseCount = remember(info.remarks) { parseLikeCount(info.remarks) }

    val scale = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(liked) {
        if (first[0]) {
            first[0] = false
            return@LaunchedEffect
        }
        if (liked) {
            scale.snapTo(0.55f)
            scale.animateTo(1f, spring(dampingRatio = 0.36f, stiffness = Spring.StiffnessMedium))
        }
    }

    val tint = if (liked) LikeRed else idleTint
    Row(
        Modifier
            .height(if (compact) 30.dp else 36.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable {
                liked = !liked
                prefs.edit().putBoolean(key, liked).apply()
            }
            .padding(horizontal = if (compact) 5.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (liked) ModernIcons.HeartFill else ModernIcons.Heart,
            contentDescription = if (liked) "取消点赞" else "点赞",
            tint = tint,
            modifier = Modifier
                .size(if (compact) 17.dp else 20.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
        Text(
            text = if (baseCount != null) formatLikeCount(baseCount + if (liked) 1 else 0) else "点赞",
            color = tint,
            fontSize = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(start = 3.dp),
        )
    }
}

/** 从备注解析点赞数：优先 ❤️12.3万，其次「点赞 12.3万 / 点赞数:12345」 */
internal fun parseLikeCount(remarks: String): Long? {
    if (remarks.isBlank()) return null
    val patterns = listOf(
        Regex("""(?:❤️|❤|♥️|♥)\s*([0-9]+(?:\.[0-9]+)?)\s*(亿|万)?"""),
        Regex("""点赞(?:数)?\s*[:：]?\s*([0-9]+(?:\.[0-9]+)?)\s*(亿|万)?"""),
    )
    for (regex in patterns) {
        val match = regex.find(remarks) ?: continue
        val value = match.groupValues[1].toDoubleOrNull() ?: continue
        val multiplier = when (match.groupValues[2]) {
            "亿" -> 100_000_000.0
            "万" -> 10_000.0
            else -> 1.0
        }
        return (value * multiplier).roundToLong()
    }
    return null
}

/** 数量展示：12345 → 1.2万，123000 → 12.3万，1.2亿同理；不足一万原样 */
internal fun formatLikeCount(count: Long): String {
    fun trim(value: Double): String {
        val text = String.format(java.util.Locale.US, "%.1f", value)
        return if (text.endsWith(".0")) text.dropLast(2) else text
    }
    return when {
        count >= 100_000_000 -> trim(count / 100_000_000.0) + "亿"
        count >= 10_000 -> trim(count / 10_000.0) + "万"
        else -> count.toString()
    }
}
