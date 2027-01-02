package com.github.tvbox.osc.mobile.ui

import android.icu.util.ChineseCalendar
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.ai.AiMascot
import com.orhanobut.hawk.Hawk
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 节日启动页：本地日历引擎（公历 + 农历 + 节气窗口），不联网、不改原 Logo/图标。 */
enum class FestivalKind { SPRING, LANTERN, QINGMING, DRAGON_BOAT, QIXI, MID_AUTUMN, NATIONAL, WINTER, NEW_YEAR, CHRISTMAS, GENERIC }

data class FestivalTheme(
    val kind: FestivalKind,
    val name: String,
    val greeting: String,
    val subtitle: String,
    val primary: Color,
    val secondary: Color,
    val glow: Color,
    val accessory: String,
)

object FestivalSplashPrefs {
    private const val KEY_ENABLED = "festival_splash_enabled"
    private const val KEY_LAST_FULL = "festival_splash_last_full_date"
    fun enabled(): Boolean = runCatching { Hawk.get<Boolean>(KEY_ENABLED, true) ?: true }.getOrDefault(true)
    fun setEnabled(on: Boolean) { runCatching { Hawk.put(KEY_ENABLED, on) } }
    /** 同日只完整播放一次；之后仍显示节日页但缩短。返回是否完整播放。 */
    fun claimFullToday(todayKey: String): Boolean {
        val last = runCatching { Hawk.get<String>(KEY_LAST_FULL, "") ?: "" }.getOrDefault("")
        if (last == todayKey) return false
        runCatching { Hawk.put(KEY_LAST_FULL, todayKey) }
        return true
    }
}

object FestivalCalendar {
    private fun theme(kind: FestivalKind) = when (kind) {
        FestivalKind.SPRING -> FestivalTheme(kind, "春节", "新春快乐", "福灯高挂，好片开场", Color(0xFFE53935), Color(0xFFFFC107), Color(0xFFFFD54F), "福")
        FestivalKind.MID_AUTUMN -> FestivalTheme(kind, "中秋", "中秋团圆", "月圆人圆，好片相伴", Color(0xFF3949AB), Color(0xFFFFD54F), Color(0xFFFFECB3), "月")
        FestivalKind.LANTERN -> FestivalTheme(kind, "元宵", "元宵喜乐", "花灯如昼，团圆开场", Color(0xFFD81B60), Color(0xFFFFB300), Color(0xFFFFF59D), "灯")
        FestivalKind.DRAGON_BOAT -> FestivalTheme(kind, "端午", "端午安康", "粽香传情，好片相伴", Color(0xFF00897B), Color(0xFFAED581), Color(0xFFE6EE9C), "粽")
        FestivalKind.QIXI -> FestivalTheme(kind, "七夕", "七夕快乐", "星河有约，好片相逢", Color(0xFF7B1FA2), Color(0xFFF48FB1), Color(0xFFF8BBD0), "星")
        FestivalKind.NATIONAL -> FestivalTheme(kind, "国庆", "国庆快乐", "山河锦绣，好片开场", Color(0xFFC62828), Color(0xFFFFCA28), Color(0xFFFFE082), "庆")
        FestivalKind.NEW_YEAR -> FestivalTheme(kind, "元旦", "新年快乐", "新岁启程，好片开场", Color(0xFF1565C0), Color(0xFF80DEEA), Color(0xFFB3E5FC), "新")
        FestivalKind.CHRISTMAS -> FestivalTheme(kind, "圣诞", "圣诞快乐", "暖灯初上，好片相伴", Color(0xFF2E7D32), Color(0xFFE53935), Color(0xFFFFF9C4), "铃")
        FestivalKind.QINGMING -> FestivalTheme(kind, "清明", "清明时节", "春和景明，静享好片", Color(0xFF558B2F), Color(0xFFAED581), Color(0xFFDCEDC8), "春")
        FestivalKind.WINTER -> FestivalTheme(kind, "冬至", "冬至安康", "暖意渐长，好片相伴", Color(0xFF455A64), Color(0xFFFFAB91), Color(0xFFFFE0B2), "暖")
        FestivalKind.GENERIC -> FestivalTheme(kind, "节日", "节日快乐", "好片开场", Color(0xFF6A1B9A), Color(0xFFFFB300), Color(0xFFFFF59D), "喜")
    }

    fun preview(kind: FestivalKind): FestivalTheme = theme(kind)

    /** 窗口优先级：春节 > 中秋 > 元宵/端午/七夕 > 国庆 > 元旦/圣诞 > 节气。 */
    fun today(now: Calendar = Calendar.getInstance()): FestivalTheme? {
        val y = now.get(Calendar.YEAR); val m = now.get(Calendar.MONTH) + 1; val d = now.get(Calendar.DAY_OF_MONTH)
        val lunar = lunarMonthDay(now)
        // 春节窗口：除夕至正月初七（农历十二月廿九/三十近似含廿八起，正月初一至初七）
        if (lunar != null) {
            val (lm, ld, leap) = lunar
            if (!leap && ((lm == 12 && ld >= 28) || (lm == 1 && ld <= 7))) return theme(FestivalKind.SPRING)
            if (!leap && lm == 8 && ld in 13..17) return theme(FestivalKind.MID_AUTUMN)
            if (!leap && lm == 1 && ld in 14..16) return theme(FestivalKind.LANTERN)
            if (!leap && lm == 5 && ld in 4..6) return theme(FestivalKind.DRAGON_BOAT)
            if (!leap && lm == 7 && ld in 6..8) return theme(FestivalKind.QIXI)
            if (!leap && lm == 9 && ld == 9) return theme(FestivalKind.GENERIC)
        }
        if (m == 10 && d in 1..7) return theme(FestivalKind.NATIONAL)
        if ((m == 12 && d == 31) || (m == 1 && d <= 2)) return theme(FestivalKind.NEW_YEAR)
        if (m == 12 && d in 24..26) return theme(FestivalKind.CHRISTMAS)
        if (m == 4 && d in 4..6) return theme(FestivalKind.QINGMING)
        if (m == 12 && d in 21..23) return theme(FestivalKind.WINTER)
        if (m == 5 && d == 1) return theme(FestivalKind.GENERIC)
        return null
    }

    fun todayKey(now: Calendar = Calendar.getInstance()): String =
        "%04d-%02d-%02d".format(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))

    private fun lunarMonthDay(now: Calendar): Triple<Int, Int, Boolean>? = runCatching {
        val c = ChineseCalendar()
        c.timeInMillis = now.timeInMillis
        val month = c.get(ChineseCalendar.MONTH) + 1
        val day = c.get(ChineseCalendar.DAY_OF_MONTH)
        val leap = c.get(ChineseCalendar.IS_LEAP_MONTH) == 1
        if (month in 1..12 && day in 1..30) Triple(month, day, leap) else null
    }.getOrNull()
}

/** 节日叠层：原启动图在下层保留，这里只加光晕、粒子、文案、机器人与配饰。 */
@Composable
fun FestivalSplashOverlay(theme: FestivalTheme, progress: Float, onSkip: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "festival")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "phase")
    val particles = remember(theme.kind) {
        List(42) { i ->
            val seed = (i * 2654435761L % 10000L) / 10000f
            val seed2 = ((i + 17) * 40503L % 10000L) / 10000f
            seed to seed2
        }
    }
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(theme.primary.copy(alpha = 0.38f), Color.Transparent, theme.primary.copy(alpha = 0.30f))))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSkip() },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // 中央光晕（衬原 Logo，不遮挡）
            drawCircle(theme.glow.copy(alpha = 0.20f + 0.05f * sin(phase * 2f * PI.toFloat())), radius = size.minDimension * 0.34f, center = Offset(size.width / 2f, size.height * 0.42f))
            drawCircle(theme.glow.copy(alpha = 0.10f), radius = size.minDimension * 0.46f, center = Offset(size.width / 2f, size.height * 0.42f))
            if (theme.kind == FestivalKind.MID_AUTUMN) {
                drawCircle(Color(0xFFFFF8E1), radius = size.minDimension * 0.11f, center = Offset(size.width * 0.78f, size.height * 0.16f))
                drawCircle(theme.glow.copy(alpha = 0.25f), radius = size.minDimension * 0.16f, center = Offset(size.width * 0.78f, size.height * 0.16f))
            }
            // 轻粒子：上浮闪烁
            particles.forEachIndexed { i, (sx, sy) ->
                val drift = (phase + sy) % 1f
                val x = sx * size.width + sin((phase * 2f + i) * PI.toFloat()) * 10f
                val y = size.height * (1f - drift)
                val alpha = (0.25f + 0.55f * (1f - kotlin.math.abs(drift - 0.5f) * 2f)).coerceIn(0f, 0.85f)
                drawCircle(if (i % 3 == 0) theme.secondary else theme.glow, radius = 2f + (i % 4), center = Offset(x, y), alpha = alpha)
            }
            // 春节/元宵：两侧灯笼
            if (theme.kind == FestivalKind.SPRING || theme.kind == FestivalKind.LANTERN) {
                listOf(0.14f, 0.86f).forEach { fx ->
                    val cx = size.width * fx; val cy = size.height * 0.18f + sin(phase * 2f * PI.toFloat()) * 6f
                    drawLine(theme.secondary, Offset(cx, 0f), Offset(cx, cy - 42f), strokeWidth = 3f)
                    drawOval(theme.primary, topLeft = Offset(cx - 34f, cy - 42f), size = androidx.compose.ui.geometry.Size(68f, 84f))
                    drawOval(theme.secondary, topLeft = Offset(cx - 34f, cy - 42f), size = androidx.compose.ui.geometry.Size(68f, 84f), style = Stroke(3f))
                    drawLine(theme.secondary, Offset(cx, cy + 42f), Offset(cx, cy + 72f), strokeWidth = 4f)
                }
            }
            // 烟花点缀（春节/元旦/国庆）
            if (theme.kind == FestivalKind.SPRING || theme.kind == FestivalKind.NEW_YEAR || theme.kind == FestivalKind.NATIONAL) {
                listOf(0.22f to 0.30f, 0.80f to 0.34f).forEachIndexed { bi, (fx, fy) ->
                    val cx = size.width * fx; val cy = size.height * fy
                    val r = size.minDimension * (0.05f + 0.05f * phase)
                    repeat(12) { i ->
                        val a = i * PI.toFloat() / 6f
                        drawLine(theme.glow, Offset(cx + cos(a) * r * 0.4f, cy + sin(a) * r * 0.4f), Offset(cx + cos(a) * r, cy + sin(a) * r), strokeWidth = 3f, alpha = 1f - phase * 0.7f)
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(theme.greeting, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(theme.subtitle, color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
        }
        // 机器人原形象右下角探头 + 节日配饰牌
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 54.dp).size(104.dp)) {
            AiMascot(Modifier.fillMaxSize(), waving = true)
            Box(
                Modifier.align(Alignment.TopStart).size(34.dp).clip(RoundedCornerShape(10.dp)).background(theme.primary),
                contentAlignment = Alignment.Center,
            ) { Text(theme.accessory, color = theme.secondary, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp, vertical = 22.dp)) {
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = theme.secondary, trackColor = Color.White.copy(alpha = 0.25f))
            Text("点按跳过", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, modifier = Modifier.align(Alignment.End).padding(top = 6.dp))
        }
    }
}
