package com.github.tvbox.osc.mobile.ui

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.ai.AiMascot
import com.orhanobut.hawk.Hawk
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 节日启动页：本地日历引擎（公历 + 农历 + 节气窗口），不联网、不改原 Logo/图标。 */
enum class FestivalKind { NEW_YEAR, XIAONIAN, CHUXI, SPRING, LANTERN, QINGMING, MAY_DAY, DRAGON_BOAT, QIXI, MID_AUTUMN, NATIONAL, CHONGYANG, WINTER, CHRISTMAS }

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
    private const val KEY_DAILY_ENABLED = "daily_splash_enabled"
    private const val KEY_LAST_FULL = "festival_splash_last_full_date"
    fun enabled(): Boolean = runCatching { Hawk.get<Boolean>(KEY_ENABLED, true) ?: true }.getOrDefault(true)
    fun setEnabled(on: Boolean) { runCatching { Hawk.put(KEY_ENABLED, on) } }
    /** 平时（非节日）新启动图开关，默认开；关掉回到原静态启动图。节日开关关闭时也显示平时版。 */
    fun dailyEnabled(): Boolean = runCatching { Hawk.get<Boolean>(KEY_DAILY_ENABLED, true) ?: true }.getOrDefault(true)
    fun setDailyEnabled(on: Boolean) { runCatching { Hawk.put(KEY_DAILY_ENABLED, on) } }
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
        FestivalKind.XIAONIAN -> FestivalTheme(kind, "小年", "小年快乐", "糖瓜粘甜，年味渐浓", Color(0xFFD84315), Color(0xFFFFB300), Color(0xFFFFE082), "糖")
        FestivalKind.CHUXI -> FestivalTheme(kind, "除夕", "除夕团圆", "守岁迎春，好片相伴", Color(0xFFB71C1C), Color(0xFFFFC107), Color(0xFFFFD54F), "守")
        FestivalKind.MAY_DAY -> FestivalTheme(kind, "五一", "五一快乐", "致敬劳动，乐享假期", Color(0xFFEF6C00), Color(0xFFFFCA28), Color(0xFFFFE082), "劳")
        FestivalKind.CHONGYANG -> FestivalTheme(kind, "重阳", "重阳安康", "登高望远，菊香满庭", Color(0xFF6A1B9A), Color(0xFFFFB300), Color(0xFFFFF59D), "菊")
    }

    fun preview(kind: FestivalKind): FestivalTheme = theme(kind)

    /** 全部 14 个节日主题预览（设置页逐个预览用，顺序按一年里出现先后）。 */
    val previewKinds: List<FestivalKind> = FestivalKind.entries

    /** 机器人节日配饰名（预览副字与配饰绘制共用口径）。 */
    fun accessoryName(kind: FestivalKind): String = when (kind) {
        FestivalKind.SPRING -> "提福灯笼"
        FestivalKind.LANTERN -> "提花灯"
        FestivalKind.QINGMING -> "戴柳芽"
        FestivalKind.DRAGON_BOAT -> "戴粽子帽"
        FestivalKind.QIXI -> "戴星星发夹"
        FestivalKind.MID_AUTUMN -> "抱月牌"
        FestivalKind.NATIONAL -> "举小红旗"
        FestivalKind.WINTER -> "围暖围巾"
        FestivalKind.NEW_YEAR -> "戴新年尖帽"
        FestivalKind.CHRISTMAS -> "戴圣诞帽"
        FestivalKind.XIAONIAN -> "提糖葫芦"
        FestivalKind.CHUXI -> "提守岁灯"
        FestivalKind.MAY_DAY -> "戴劳动帽"
        FestivalKind.CHONGYANG -> "戴菊花"
    }

    /** 窗口优先级：春节 > 中秋 > 元宵/端午/七夕 > 国庆 > 元旦/圣诞 > 节气。 */
    fun today(now: Calendar = Calendar.getInstance()): FestivalTheme? {
        val y = now.get(Calendar.YEAR); val m = now.get(Calendar.MONTH) + 1; val d = now.get(Calendar.DAY_OF_MONTH)
        val lunar = lunarMonthDay(now)
        if (lunar != null) {
            val (lm, ld, leap) = lunar
            // 除夕：明天是正月初一的今天（农历十二月廿九或三十，自动适配大小月）
            val tomorrow = Calendar.getInstance().apply { timeInMillis = now.timeInMillis; add(Calendar.DAY_OF_MONTH, 1) }
            val tm = lunarMonthDay(tomorrow)
            if (!leap && lm == 12 && tm != null && tm.first == 1 && tm.second == 1) return theme(FestivalKind.CHUXI)
            if (!leap && lm == 12 && ld == 23) return theme(FestivalKind.XIAONIAN)
            if (!leap && lm == 1 && ld <= 7) return theme(FestivalKind.SPRING)
            if (!leap && lm == 8 && ld in 13..17) return theme(FestivalKind.MID_AUTUMN)
            if (!leap && lm == 1 && ld in 14..16) return theme(FestivalKind.LANTERN)
            if (!leap && lm == 5 && ld in 4..6) return theme(FestivalKind.DRAGON_BOAT)
            if (!leap && lm == 7 && ld in 6..8) return theme(FestivalKind.QIXI)
            if (!leap && lm == 9 && ld in 8..10) return theme(FestivalKind.CHONGYANG)
        }
        if (m == 10 && d in 1..7) return theme(FestivalKind.NATIONAL)
        if ((m == 12 && d == 31) || (m == 1 && d <= 2)) return theme(FestivalKind.NEW_YEAR)
        if (m == 12 && d in 24..26) return theme(FestivalKind.CHRISTMAS)
        if (m == 4 && d in 4..6) return theme(FestivalKind.QINGMING)
        if (m == 12 && d in 21..23) return theme(FestivalKind.WINTER)
        if (m == 5 && d in 1..3) return theme(FestivalKind.MAY_DAY)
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


/** 平时与 14 个节日共用的自适应布局：手机保持定版位置，平板放大、横屏收紧，
 *  文案/机器人始终与中央原 Logo 留间距、不重叠。 */
private data class SplashLayout(
    val scale: Float, val titleSp: Float, val subtitleSp: Float,
    val textBottom: Dp, val robotSize: Dp, val robotBottom: Dp, val robotEnd: Dp,
    val progressBottom: Dp, val progressPadding: Dp, val badgeSize: Dp, val badgeSp: Float,
)

private fun splashLayout(maxWidth: Dp, maxHeight: Dp, festival: Boolean): SplashLayout {
    val title = if (festival) 34f else 30f
    return when {
        // 横屏/矮屏：按高度比例收紧，避免文案机器人压上 Logo
        maxHeight < 600.dp -> {
            val scale = (maxHeight.value / 520f).coerceIn(0.72f, 1f)
            SplashLayout(scale, title * scale, 15f * scale, maxHeight * 0.18f,
                104.dp * scale, maxHeight * 0.12f, 18.dp * scale,
                28.dp, 24.dp, 34.dp * scale, 18f * scale)
        }
        // 平板横屏：缩放按高度封顶，文案机器人收低与 Logo 留间距
        maxWidth > maxHeight -> {
            val scale = (maxHeight.value / 700f).coerceIn(0.95f, 1.2f)
            SplashLayout(scale, title * scale, 15f * scale, maxHeight * 0.14f,
                104.dp * scale, maxHeight * 0.13f, 24.dp * scale,
                maxHeight * 0.07f, 36.dp, 34.dp * scale, 18f * scale)
        }
        // 平板：整体放大并按高度比例锚定，不再是手机小尺寸贴底
        maxWidth >= 600.dp -> {
            val scale = (minOf(maxWidth, maxHeight).value / 430f).coerceIn(1.15f, 1.55f)
            SplashLayout(scale, title * scale, 15f * scale, maxHeight * 0.185f,
                104.dp * scale, maxHeight * 0.145f, 28.dp * scale,
                maxHeight * 0.082f, 40.dp, 34.dp * scale, 18f * scale)
        }
        // 手机竖屏：定版位置（整体上移 + 文案机器人再上提）原样保留
        else -> SplashLayout(1f, title, 15f, 176.dp, 104.dp, 138.dp, 18.dp, 78.dp, 28.dp, 34.dp, 18f)
    }
}


/** 精致化共用：径向渐变光晕 + 双环刻度 + 轨道光点拖尾，平时与 14 节日同标准。 */
private fun DrawScope.drawRefinedHalo(
    cx: Float, cy: Float, ringA: Color, ringB: Color, glow: Color,
    phase: Float, enter: Float, u: Float,
) {
    val breathe = 0.5f + 0.5f * sin(phase * 2f * PI.toFloat())
    val baseR = size.minDimension * 0.46f
    drawCircle(
        brush = Brush.radialGradient(
            listOf(glow.copy(alpha = (0.30f + 0.08f * breathe) * enter), glow.copy(alpha = 0.10f * enter), Color.Transparent),
            center = Offset(cx, cy), radius = baseR,
        ),
        radius = baseR, center = Offset(cx, cy),
    )
    // 双环：渐变描边
    drawCircle(
        brush = Brush.sweepGradient(listOf(ringA, ringB, ringA), center = Offset(cx, cy)),
        radius = size.minDimension * 0.365f, center = Offset(cx, cy),
        style = Stroke(2.6f * u), alpha = 0.55f * enter,
    )
    drawCircle(
        brush = Brush.sweepGradient(listOf(ringB, ringA, ringB), center = Offset(cx, cy)),
        radius = size.minDimension * 0.425f, center = Offset(cx, cy),
        style = Stroke(1.8f * u), alpha = 0.42f * enter,
    )
    // 外环刻度（胶片表盘感）
    repeat(60) { i ->
        val a = i * PI.toFloat() / 30f
        val long = i % 5 == 0
        val r1 = size.minDimension * 0.438f
        val r2 = r1 + (if (long) 10f else 5f) * u
        drawLine(
            ringB.copy(alpha = (if (long) 0.55f else 0.30f) * enter),
            Offset(cx + cos(a) * r1, cy + sin(a) * r1 * 0.98f),
            Offset(cx + cos(a) * r2, cy + sin(a) * r2 * 0.98f),
            strokeWidth = (if (long) 2.2f else 1.4f) * u, cap = StrokeCap.Round,
        )
    }
    // 轨道光点 + 拖尾
    repeat(12) { i ->
        val a = phase * 2f * PI.toFloat() + i * PI.toFloat() / 6f
        val r = size.minDimension * 0.395f
        val c = if (i % 3 == 0) ringA else ringB
        repeat(4) { t ->
            val ta = a - t * 0.055f
            drawCircle(
                c, radius = (3.4f - t * 0.7f) * u,
                center = Offset(cx + cos(ta) * r, cy + sin(ta) * r * 0.92f),
                alpha = (0.85f - t * 0.20f) * (0.55f + 0.45f * breathe) * enter,
            )
        }
    }
}

/** 四角星芒（闪烁），替代部分圆点粒子。 */
private fun DrawScope.drawSparkle(center: Offset, r: Float, color: Color, alpha: Float, u: Float) {
    val path = Path().apply {
        moveTo(center.x, center.y - r)
        quadraticBezierTo(center.x, center.y, center.x + r, center.y)
        quadraticBezierTo(center.x, center.y, center.x, center.y + r)
        quadraticBezierTo(center.x, center.y, center.x - r, center.y)
        quadraticBezierTo(center.x, center.y, center.x, center.y - r)
        close()
    }
    drawPath(path, color.copy(alpha = alpha))
    drawCircle(Color.White.copy(alpha = alpha * 0.9f), radius = 1.6f * u, center = center)
}

/** 暗角：四周压暗衬中央。 */
private fun DrawScope.drawVignette(enter: Float) {
    drawRect(
        brush = Brush.radialGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = 0.34f * enter)),
            center = Offset(size.width / 2f, size.height * 0.42f),
            radius = size.maxDimension * 0.72f,
        ),
    )
}

/** 标题下菱形分隔线。 */
@Composable
private fun SplashDivider(color: Color, alpha: Float) {
    Canvas(Modifier.width(190.dp).height(14.dp)) {
        val cy = size.height / 2f; val cx = size.width / 2f
        drawLine(
            brush = Brush.horizontalGradient(listOf(Color.Transparent, color.copy(alpha = 0.85f * alpha))),
            start = Offset(0f, cy), end = Offset(cx - 16f, cy), strokeWidth = 2f,
        )
        drawLine(
            brush = Brush.horizontalGradient(listOf(color.copy(alpha = 0.85f * alpha), Color.Transparent)),
            start = Offset(cx + 16f, cy), end = Offset(size.width, cy), strokeWidth = 2f,
        )
        val d = 7f
        drawPath(Path().apply {
            moveTo(cx, cy - d); lineTo(cx + d, cy); lineTo(cx, cy + d); lineTo(cx - d, cy); close()
        }, color.copy(alpha = alpha))
        drawCircle(color.copy(alpha = 0.8f * alpha), radius = 2.6f, center = Offset(cx - 24f, cy))
        drawCircle(color.copy(alpha = 0.8f * alpha), radius = 2.6f, center = Offset(cx + 24f, cy))
    }
}

/** 精致标题：渐变字 + 字距 + 柔影。 */
@Composable
private fun SplashTitle(text: String, sizeSp: Float, glow: Color, alpha: Float) {
    Text(
        text,
        style = TextStyle(
            brush = Brush.horizontalGradient(listOf(Color.White, glow, Color.White)),
            fontSize = sizeSp.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
            shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 3f), 10f),
        ),
        modifier = Modifier.alpha(alpha),
    )
}

/** 渐变进度条 + 尖端光点。 */
@Composable
private fun SplashProgress(progress: Float, from: Color, to: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(9.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.20f)))
        val p = progress.coerceIn(0f, 1f)
        if (p > 0f) {
            Box(
                Modifier.fillMaxWidth(p).height(5.dp).clip(RoundedCornerShape(3.dp))
                    .background(Brush.horizontalGradient(listOf(from, to, Color.White))),
            )
            Box(
                Modifier.offset(x = maxWidth * p - 5.dp).size(9.dp).clip(RoundedCornerShape(5.dp))
                    .background(Brush.radialGradient(listOf(Color.White, to.copy(alpha = 0.35f)))),
            )
        }
    }
}

/** 机器人底影 + 光圈（原形象不动，只衬托）。 */
@Composable
private fun RobotHalo(color: Color, alpha: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val cx = size.width * 0.52f; val cy = size.height * 0.94f
        drawOval(
            brush = Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.38f * alpha), Color.Transparent), center = Offset(cx, cy), radius = size.width * 0.42f),
            topLeft = Offset(cx - size.width * 0.42f, cy - size.height * 0.07f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height * 0.14f),
        )
        drawCircle(
            brush = Brush.radialGradient(listOf(color.copy(alpha = 0.20f * alpha), Color.Transparent), center = Offset(cx, size.height * 0.48f), radius = size.width * 0.58f),
            radius = size.width * 0.58f, center = Offset(cx, size.height * 0.48f),
        )
    }
}


/** 望舒素材包整图：本地 assets 打包，不联网；文件名与节日一一对应。 */
private fun festivalSplashAsset(kind: FestivalKind): String = when (kind) {
    FestivalKind.NEW_YEAR -> "festival_splash/01-yuandan.jpg"
    FestivalKind.XIAONIAN -> "festival_splash/02-xiaonian.jpg"
    FestivalKind.CHUXI -> "festival_splash/03-chuxi.jpg"
    FestivalKind.SPRING -> "festival_splash/04-chunjie.jpg"
    FestivalKind.LANTERN -> "festival_splash/05-yuanxiao.jpg"
    FestivalKind.QINGMING -> "festival_splash/06-qingming.jpg"
    FestivalKind.MAY_DAY -> "festival_splash/07-wuyi.jpg"
    FestivalKind.DRAGON_BOAT -> "festival_splash/08-duanwu.jpg"
    FestivalKind.QIXI -> "festival_splash/09-qixi.jpg"
    FestivalKind.MID_AUTUMN -> "festival_splash/10-zhongqiu.jpg"
    FestivalKind.NATIONAL -> "festival_splash/11-guoqing.jpg"
    FestivalKind.CHONGYANG -> "festival_splash/12-chongyang.jpg"
    FestivalKind.WINTER -> "festival_splash/13-dongzhi.jpg"
    FestivalKind.CHRISTMAS -> "festival_splash/14-shengdan.jpg"
}

/** 平时纯背景（无字无 Logo、已压暗）：非节日且未启用自选壁纸时铺满全软件。 */
const val DAILY_BG_ASSET = "festival_bg/00-default.jpg"

/** 节日纯背景：与节日启动图同节日、同窗口、同开关，文件名一一对应。 */
fun festivalBgAsset(kind: FestivalKind): String = when (kind) {
    FestivalKind.NEW_YEAR -> "festival_bg/01-yuandan.jpg"
    FestivalKind.XIAONIAN -> "festival_bg/02-xiaonian.jpg"
    FestivalKind.CHUXI -> "festival_bg/03-chuxi.jpg"
    FestivalKind.SPRING -> "festival_bg/04-chunjie.jpg"
    FestivalKind.LANTERN -> "festival_bg/05-yuanxiao.jpg"
    FestivalKind.QINGMING -> "festival_bg/06-qingming.jpg"
    FestivalKind.MAY_DAY -> "festival_bg/07-wuyi.jpg"
    FestivalKind.DRAGON_BOAT -> "festival_bg/08-duanwu.jpg"
    FestivalKind.QIXI -> "festival_bg/09-qixi.jpg"
    FestivalKind.MID_AUTUMN -> "festival_bg/10-zhongqiu.jpg"
    FestivalKind.NATIONAL -> "festival_bg/11-guoqing.jpg"
    FestivalKind.CHONGYANG -> "festival_bg/12-chongyang.jpg"
    FestivalKind.WINTER -> "festival_bg/13-dongzhi.jpg"
    FestivalKind.CHRISTMAS -> "festival_bg/14-shengdan.jpg"
}

/**
 * 素材包整图叠轻动画：整图已含原 Logo、「影视车」大字、打造一站式观影体验、
 * 祥云、节日专属元素、机器人与节日徽章；这里只叠粒子/烟花/雨雪星点、
 * 真实跳过与真实进度。裁掉整图底部约 6.5% 的示意进度区，避免双进度条；
 * centerCrop 等比填充不拉伸，平板/横屏同样。素材缺失时回退旧 Canvas 版。
 */
@Composable
private fun AssetSplashOverlay(
    assetName: String,
    kind: FestivalKind?,
    progress: Float,
    onSkip: () -> Unit,
    fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val bitmap = remember(assetName) {
        runCatching {
            context.assets.open(assetName).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    if (bitmap == null) {
        fallback()
        return
    }
    val transition = rememberInfiniteTransition(label = "assetSplash")
    val phase by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "assetPhase",
    )
    val enter = (progress / 0.30f).coerceIn(0f, 1f)
    val particles = remember {
        List(44) { i ->
            val sx = ((i * 2654435761L) % 10000L) / 10000f
            val sy = ((i * 40503L + 7919L) % 10000L) / 10000f
            sx to sy
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF060A18))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSkip() },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val srcW = bitmap.width
            val srcH = (bitmap.height * 0.935f).toInt().coerceAtLeast(1)
            val zoom = 1f + 0.03f * enter
            val scale = maxOf(size.width / srcW, size.height / srcH) * zoom
            val dstW = (srcW * scale).toInt()
            val dstH = (srcH * scale).toInt()
            drawImage(
                image = bitmap.asImageBitmap(),
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(srcW, srcH),
                dstOffset = IntOffset(((size.width - dstW) / 2f).toInt(), ((size.height - dstH) / 2f).toInt()),
                dstSize = IntSize(dstW, dstH),
                alpha = enter,
            )
            val u = (size.minDimension / 1080f).coerceIn(0.7f, 2.2f)
            when (kind) {
                FestivalKind.QINGMING -> particles.forEachIndexed { i, (sx, sy) ->
                    val y = ((sy + phase * 1.4f) % 1f) * size.height
                    val x = sx * size.width
                    drawLine(
                        Color(0xFFDCEFE2).copy(alpha = 0.38f * enter),
                        Offset(x, y), Offset(x - 7f * u, y + 30f * u),
                        strokeWidth = 2f * u, cap = StrokeCap.Round,
                    )
                }
                FestivalKind.WINTER, FestivalKind.CHRISTMAS -> particles.forEachIndexed { i, (sx, sy) ->
                    val y = ((sy + phase * 0.55f) % 1f) * size.height
                    val x = sx * size.width + sin((phase * 2f + i) * PI.toFloat()) * 16f * u
                    drawCircle(Color.White.copy(alpha = 0.72f * enter), radius = (2.2f + i % 4) * u, center = Offset(x, y))
                }
                FestivalKind.QIXI -> particles.forEachIndexed { i, (sx, sy) ->
                    val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin((phase * 3f + i) * PI.toFloat()))
                    drawSparkle(
                        Offset(sx * size.width, sy * size.height * 0.72f),
                        (6f + i % 3 * 2f) * u, Color(0xFFFFD7EC), 0.75f * tw * enter, u,
                    )
                }
                FestivalKind.NEW_YEAR, FestivalKind.CHUXI, FestivalKind.SPRING, FestivalKind.NATIONAL -> {
                    val centers = listOf(0.18f to 0.16f, 0.82f to 0.13f, 0.68f to 0.30f)
                    centers.forEachIndexed { ci, (fx, fy) ->
                        val local = (phase * 2f + ci * 0.37f) % 1f
                        val radius = size.minDimension * (0.035f + local * 0.13f)
                        repeat(18) { i ->
                            val a = i / 18f * 2f * PI.toFloat()
                            drawCircle(
                                if (i % 3 == 0) Color(0xFFFFD54F) else Color(0xFFFFF3C4),
                                radius = 2.6f * u,
                                center = Offset(
                                    size.width * fx + cos(a) * radius,
                                    size.height * fy + sin(a) * radius,
                                ),
                                alpha = (1f - local) * 0.85f * enter,
                            )
                        }
                    }
                    particles.take(24).forEachIndexed { i, (sx, sy) ->
                        val y = size.height * (1f - ((sy + phase * 0.45f) % 1f))
                        drawCircle(Color(0xFFFFD54F), radius = (2f + i % 3) * u, center = Offset(sx * size.width, y), alpha = 0.55f * enter)
                    }
                }
                else -> particles.forEachIndexed { i, (sx, sy) ->
                    val drift = (sy + phase * 0.45f) % 1f
                    val y = size.height * (1f - drift)
                    val x = sx * size.width + sin((phase * 2f + i) * PI.toFloat()) * 10f * u
                    val a = (0.25f + 0.55f * (1f - kotlin.math.abs(drift - 0.5f) * 2f)) * enter
                    if (i % 6 == 0) drawSparkle(Offset(x, y), 7f * u, Color(0xFFFFE9A8), a, u)
                    else drawCircle(Color(0xFFFFD54F), radius = (2f + i % 3) * u, center = Offset(x, y), alpha = a)
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 18.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.42f * enter))
                .border(1.dp, Color.White.copy(alpha = 0.45f * enter), RoundedCornerShape(999.dp))
                .padding(horizontal = 13.dp, vertical = 6.dp),
        ) {
            Text("跳过 ›", color = Color.White.copy(alpha = enter), fontSize = 13.sp)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp, vertical = 26.dp)) {
            SplashProgress(progress, Color(0xFFFFB300), Color(0xFFFFD54F))
        }
    }
}

@Composable
fun DailySplashOverlay(progress: Float, onSkip: () -> Unit) {
    AssetSplashOverlay("festival_splash/00-default.jpg", null, progress, onSkip) {
        LegacyDailySplashOverlay(progress, onSkip)
    }
}

@Composable
fun FestivalSplashOverlay(theme: FestivalTheme, progress: Float, onSkip: () -> Unit) {
    AssetSplashOverlay(festivalSplashAsset(theme.kind), theme.kind, progress, onSkip) {
        LegacyFestivalSplashOverlay(theme, progress, onSkip)
    }
}

/**
 * 平时启动图叠层：原启动图（含原 Logo/图标/机器人形象）在下层保留不动，
 * 这里只叠动态光效：中央粉蓝呼吸光晕与轨道光点衬 Logo、两侧胶片孔滚动、
 * 斜向光扫、上升微粒、底部光波，机器人原形象右下探头挥手。
 * 时长由调用方保持原平时约 1.2 秒，点按跳过、底部进度。
 */
@Composable
private fun LegacyDailySplashOverlay(progress: Float, onSkip: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "daily")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "dailyPhase")
    val particles = remember {
        List(36) { i ->
            val seed = (i * 2654435761L % 10000L) / 10000f
            val seed2 = ((i + 29) * 40503L % 10000L) / 10000f
            seed to seed2
        }
    }
    val enter = (progress / 0.35f).coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val layout = splashLayout(maxWidth, maxHeight, festival = false)
    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0B2A5B).copy(alpha = 0.42f * enter),
                        Color.Transparent,
                        Color(0xFF123B7A).copy(alpha = 0.38f * enter),
                    ),
                ),
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSkip() },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height * (if (size.width > size.height) 0.32f else 0.36f)
            val breathe = 0.5f + 0.5f * sin(phase * 2f * PI.toFloat())
            val u = (size.minDimension / 1080f).coerceIn(0.75f, 2.4f)
            // 粉蓝双色侧光 + 精致双环刻度光晕衬原 Logo
            drawCircle(Color(0xFFFF8FC7).copy(alpha = (0.10f + 0.05f * breathe) * enter), radius = size.minDimension * 0.30f, center = Offset(cx - size.minDimension * 0.09f, cy))
            drawCircle(Color(0xFF7EC8FF).copy(alpha = (0.11f + 0.05f * breathe) * enter), radius = size.minDimension * 0.30f, center = Offset(cx + size.minDimension * 0.09f, cy))
            drawRefinedHalo(cx, cy, Color(0xFFFF8FC7), Color(0xFF7EC8FF), Color(0xFFBFE3FF), phase, enter, u)
            // 两侧胶片孔：竖向滚动，呼应影视
            listOf(0.055f, 0.945f).forEach { fx ->
                repeat(12) { i ->
                    val y = (((i / 12f) + phase * 0.5f) % 1f) * size.height
                    val u = (size.minDimension / 1080f).coerceIn(0.75f, 2.4f)
                    drawRoundRect(
                        Color(0xFF9FD8FF).copy(alpha = 0.10f * enter),
                        topLeft = Offset(size.width * fx - 9f * u, y),
                        size = androidx.compose.ui.geometry.Size(18f * u, 26f * u),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f * u, 5f * u),
                    )
                    drawRoundRect(
                        Color.White.copy(alpha = 0.28f * enter),
                        topLeft = Offset(size.width * fx - 9f * u, y),
                        size = androidx.compose.ui.geometry.Size(18f * u, 26f * u),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f * u, 5f * u),
                        style = Stroke(2f * u),
                    )
                }
            }
            // 斜向光扫：随进度扫过画面
            val sweepX = size.width * (-0.25f + progress * 1.5f)
            drawLine(
                Color(0xFFBFE3FF).copy(alpha = 0.16f * enter),
                Offset(sweepX, size.height),
                Offset(sweepX + size.width * 0.35f, 0f),
                strokeWidth = size.minDimension * 0.10f,
            )
            // 上升微粒
            particles.forEachIndexed { i, (sx, sy) ->
                val drift = (phase + sy) % 1f
                val x = sx * size.width + sin((phase * 2f + i) * PI.toFloat()) * 10f
                val y = size.height * (1f - drift)
                val alpha = (0.20f + 0.50f * (1f - kotlin.math.abs(drift - 0.5f) * 2f)).coerceIn(0f, 0.75f) * enter
                if (i % 5 == 0) drawSparkle(Offset(x, y), (7f + (i % 3) * 2.5f) * u, Color(0xFFFFE9A8), alpha, u)
                else drawCircle(if (i % 4 == 0) Color(0xFFFFD54F) else Color(0xFF9FD8FF), radius = (2f + (i % 4)) * u, center = Offset(x, y), alpha = alpha)
            }
            // 底部光波
            repeat(3) { row ->
                val baseY = size.height * (0.79f + row * 0.04f)
                repeat(9) { i ->
                    val x = size.width * (i / 8f) + sin(phase * 2f * PI.toFloat() + i + row) * 8f * u
                    drawArc(
                        Color(0xFF7EC8FF),
                        180f, 180f, false,
                        topLeft = Offset(x - 36f * u, baseY - 16f * u),
                        size = androidx.compose.ui.geometry.Size(72f * u, 32f * u),
                        style = Stroke(3.5f * u),
                        alpha = (0.45f - row * 0.12f) * enter,
                    )
                }
            }
            // 流星：周期划过右上星空，带渐隐尾迹
            val meteor = (phase * 1.4f) % 1f
            if (meteor < 0.45f) {
                val mp = meteor / 0.45f
                val mx = size.width * (0.92f - mp * 0.42f); val my = size.height * (0.06f + mp * 0.16f)
                val tail = size.minDimension * 0.16f
                drawLine(
                    brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f * enter), Color.Transparent), start = Offset(mx, my), end = Offset(mx + tail, my - tail * 0.38f)),
                    start = Offset(mx, my), end = Offset(mx + tail, my - tail * 0.38f),
                    strokeWidth = 3f * u, cap = StrokeCap.Round,
                )
                drawSparkle(Offset(mx, my), 9f * u, Color.White, 0.9f * enter, u)
            }
            drawVignette(enter)
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = layout.textBottom), horizontalAlignment = Alignment.CenterHorizontally) {
            SplashTitle("好片开场", layout.titleSp, Color(0xFFBFE3FF), enter)
            SplashDivider(Color(0xFFFFD54F), enter)
            Text("即刻启程 · 精彩相伴", color = Color.White.copy(alpha = 0.88f * enter), fontSize = layout.subtitleSp.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 4.dp))
        }
        // 机器人默认原形象右下角探头（平时不加配饰、不改形象）
        Box(Modifier.align(Alignment.BottomEnd).padding(end = layout.robotEnd, bottom = layout.robotBottom).size(layout.robotSize).alpha(enter)) {
            RobotHalo(Color(0xFF7EC8FF), enter)
            AiMascot(Modifier.fillMaxSize(), waving = true)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = layout.progressPadding, end = layout.progressPadding, bottom = layout.progressBottom)) {
            SplashProgress(progress, Color(0xFFFF8FC7), Color(0xFFFFD54F))
            Text("点按跳过", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, modifier = Modifier.align(Alignment.End).padding(top = 6.dp))
        }
    }
    }
}

/** 节日叠层：原启动图在下层保留，这里只加光晕、粒子、文案、机器人与配饰。 */
@Composable
private fun LegacyFestivalSplashOverlay(theme: FestivalTheme, progress: Float, onSkip: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "festival")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "phase")
    val particles = remember(theme.kind) {
        List(42) { i ->
            val seed = (i * 2654435761L % 10000L) / 10000f
            val seed2 = ((i + 17) * 40503L % 10000L) / 10000f
            seed to seed2
        }
    }
    val enter = (progress / 0.35f).coerceIn(0f, 1f)
    val spring = theme.kind == FestivalKind.SPRING
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val layout = splashLayout(maxWidth, maxHeight, festival = true)
    val splashMaxWidth = maxWidth
    val splashMaxHeight = maxHeight
    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (spring) listOf(
                        Color(0xFF8E1414).copy(alpha = 0.52f * enter),
                        Color.Transparent,
                        Color(0xFF5E0B0B).copy(alpha = 0.48f * enter),
                    ) else listOf(
                        theme.primary.copy(alpha = 0.38f * enter),
                        Color.Transparent,
                        theme.primary.copy(alpha = 0.30f * enter),
                    ),
                ),
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSkip() },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val u = (size.minDimension / 1080f).coerceIn(0.75f, 2.4f)
            // 中央精致光晕：平时与 14 节日同标准（春节金红、其余主题色双环刻度）
            val logoCy = size.height * (if (size.width > size.height) 0.32f else 0.36f)
            if (spring) {
                drawRefinedHalo(size.width / 2f, logoCy, Color(0xFFFFD54F), Color(0xFFFF8A80), Color(0xFFFFC107), phase, enter, u)
            } else {
                drawRefinedHalo(size.width / 2f, logoCy, theme.secondary, theme.glow, theme.glow, phase, enter, u)
            }
            if (theme.kind == FestivalKind.MID_AUTUMN) {
                val moonC = Offset(size.width * 0.78f, size.height * 0.16f)
                drawCircle(brush = Brush.radialGradient(listOf(theme.glow.copy(alpha = 0.45f * enter), Color.Transparent), center = moonC, radius = size.minDimension * 0.20f), radius = size.minDimension * 0.20f, center = moonC)
                drawCircle(brush = Brush.radialGradient(listOf(Color(0xFFFFFEF5), Color(0xFFFFE9A8)), center = Offset(moonC.x - size.minDimension * 0.03f, moonC.y - size.minDimension * 0.03f), radius = size.minDimension * 0.13f), radius = size.minDimension * 0.11f, center = moonC)
                listOf(-0.035f to 0.01f, 0.03f to -0.04f, 0.045f to 0.045f).forEach { (dx, dy) ->
                    drawCircle(Color(0xFFE8D9A8).copy(alpha = 0.55f * enter), radius = size.minDimension * 0.018f, center = Offset(moonC.x + size.minDimension * dx, moonC.y + size.minDimension * dy))
                }
                repeat(3) { i ->
                    val cloudY = moonC.y + size.minDimension * (0.07f + i * 0.035f)
                    drawArc(Color.White, 180f, 180f, false, topLeft = Offset(moonC.x - size.minDimension * 0.13f + i * 14f * u, cloudY), size = androidx.compose.ui.geometry.Size(size.minDimension * 0.26f, size.minDimension * 0.07f), style = Stroke(3.5f * u), alpha = (0.55f - i * 0.13f) * enter)
                }
            }
            // 轻粒子：上浮闪烁
            particles.forEachIndexed { i, (sx, sy) ->
                val drift = (phase + sy) % 1f
                val x = sx * size.width + sin((phase * 2f + i) * PI.toFloat()) * 10f
                val y = size.height * (1f - drift)
                val alpha = (0.25f + 0.55f * (1f - kotlin.math.abs(drift - 0.5f) * 2f)).coerceIn(0f, 0.85f)
                if (i % 5 == 0) drawSparkle(Offset(x, y), (7f + (i % 3) * 2.5f) * u, theme.glow, alpha * enter, u)
                else drawCircle(if (i % 3 == 0) theme.secondary else theme.glow, radius = (2f + (i % 4)) * u, center = Offset(x, y), alpha = alpha * enter)
            }
            // 春节/元宵/除夕：两侧精细灯笼（灯骨、灯盖、流苏、光晕，尺寸随屏宽自适应）
            if (theme.kind == FestivalKind.SPRING || theme.kind == FestivalKind.LANTERN || theme.kind == FestivalKind.CHUXI) {
                val lanternW = size.minDimension * (if (spring) 0.15f else 0.13f)
                listOf(0.14f, 0.86f).forEachIndexed { idx, fx ->
                    val sway = sin(phase * 2f * PI.toFloat() + idx * PI.toFloat()) * size.minDimension * 0.006f
                    val center = Offset(size.width * fx + sway, size.height * 0.17f)
                    drawLine(theme.secondary.copy(alpha = 0.9f * enter), Offset(center.x, 0f), Offset(center.x, center.y - lanternW * 0.62f), strokeWidth = 2.5f * u)
                    drawDetailedLantern(center, lanternW, theme.primary, theme.secondary, theme.glow, enter, u)
                }
            }
            if (spring) drawSpringScene(phase, enter, u)

            // 其余节日专属装饰：每个主题都有自己的画面元素，不只是换色
            when (theme.kind) {
                FestivalKind.QINGMING -> {
                    // 细雨 + 柳枝 + 青山
                    repeat(26) { i ->
                        val x = (i * 37 % 100) / 100f * size.width
                        val y = ((i * 53 % 70) / 100f + phase * 0.08f) % 0.72f * size.height
                        drawLine(theme.secondary, Offset(x, y), Offset(x - 8f, y + 26f), strokeWidth = 2.5f, alpha = 0.55f)
                    }
                    drawOval(theme.primary.copy(alpha = 0.35f), topLeft = Offset(-size.width * 0.25f, size.height * 0.78f), size = androidx.compose.ui.geometry.Size(size.width * 0.9f, size.height * 0.30f))
                    drawOval(theme.secondary.copy(alpha = 0.30f), topLeft = Offset(size.width * 0.38f, size.height * 0.82f), size = androidx.compose.ui.geometry.Size(size.width * 0.9f, size.height * 0.28f))
                }
                FestivalKind.DRAGON_BOAT -> {
                    // 水波 + 粽子
                    repeat(4) { row ->
                        val y = size.height * (0.80f + row * 0.045f)
                        repeat(9) { i ->
                            val x = size.width * (i / 8f) + sin(phase * 2f * PI.toFloat() + i) * 8f
                            drawArc(theme.secondary, 180f, 180f, false, topLeft = Offset(x - 34f, y - 16f), size = androidx.compose.ui.geometry.Size(68f, 32f), style = Stroke(4f), alpha = 0.7f)
                        }
                    }
                    val cx = size.width * 0.80f; val cy = size.height * 0.20f
                    drawPath(Path().apply { moveTo(cx, cy - 52f); lineTo(cx - 44f, cy + 38f); lineTo(cx + 44f, cy + 38f); close() }, theme.primary)
                    drawLine(theme.glow, Offset(cx, cy - 52f), Offset(cx, cy + 38f), strokeWidth = 4f)
                }
                FestivalKind.QIXI -> {
                    // 星河 + 鹊桥弧 + 爱心星
                    repeat(34) { i ->
                        val x = (i * 29 % 100) / 100f * size.width
                        val y = (i * 41 % 55) / 100f * size.height
                        val r = 2f + (i % 3) * 1.6f
                        drawLine(theme.glow, Offset(x - r * 2, y), Offset(x + r * 2, y), strokeWidth = 2f, alpha = 0.8f)
                        drawLine(theme.glow, Offset(x, y - r * 2), Offset(x, y + r * 2), strokeWidth = 2f, alpha = 0.8f)
                    }
                    drawArc(theme.secondary, 200f, 140f, false, topLeft = Offset(size.width * 0.08f, size.height * 0.34f), size = androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height * 0.34f), style = Stroke(5f), alpha = 0.75f)
                }
                FestivalKind.NATIONAL -> {
                    // 五星点缀（烟花在下方统一绘制）
                    listOf(0.18f to 0.16f, 0.26f to 0.12f, 0.30f to 0.20f, 0.26f to 0.27f, 0.18f to 0.25f).forEachIndexed { i, (fx, fy) ->
                        drawCircle(theme.secondary, radius = if (i == 0) 13f else 7f, center = Offset(size.width * fx, size.height * fy))
                    }
                }
                FestivalKind.WINTER -> {
                    // 雪花 + 暖阳
                    repeat(30) { i ->
                        val x = (i * 31 % 100) / 100f * size.width
                        val y = ((i * 47 % 80) / 100f + phase * 0.05f) % 0.85f * size.height
                        val r = 5f + (i % 3) * 3f
                        drawLine(Color.White, Offset(x - r, y), Offset(x + r, y), strokeWidth = 2.5f, alpha = 0.85f)
                        drawLine(Color.White, Offset(x, y - r), Offset(x, y + r), strokeWidth = 2.5f, alpha = 0.85f)
                        drawLine(Color.White, Offset(x - r * 0.7f, y - r * 0.7f), Offset(x + r * 0.7f, y + r * 0.7f), strokeWidth = 2f, alpha = 0.7f)
                    }
                    drawCircle(theme.secondary.copy(alpha = 0.55f), radius = size.minDimension * 0.09f, center = Offset(size.width * 0.80f, size.height * 0.17f))
                }
                FestivalKind.CHRISTMAS -> {
                    // 圣诞树 + 彩球 + 雪点
                    val cx = size.width * 0.16f; val top = size.height * 0.12f
                    repeat(3) { layer ->
                        val w = size.minDimension * (0.10f + layer * 0.045f)
                        val y = top + layer * size.height * 0.075f
                        drawPath(Path().apply { moveTo(cx, y); lineTo(cx - w, y + size.height * 0.11f); lineTo(cx + w, y + size.height * 0.11f); close() }, theme.primary)
                    }
                    repeat(10) { i ->
                        drawCircle(if (i % 2 == 0) theme.secondary else theme.glow, radius = 6f, center = Offset(cx + ((i * 37 % 60) - 30) * 1.4f, top + size.height * (0.05f + (i % 5) * 0.045f)))
                    }
                    drawCircle(theme.glow, radius = 9f, center = Offset(cx, top - 8f))
                }
                FestivalKind.MAY_DAY -> {
                    // 五彩纸屑
                    repeat(36) { i ->
                        val x = (i * 23 % 100) / 100f * size.width
                        val y = ((i * 43 % 75) / 100f + phase * 0.06f) % 0.82f * size.height
                        val c = listOf(theme.primary, theme.secondary, theme.glow)[i % 3]
                        if (i % 2 == 0) drawCircle(c, radius = 5f, center = Offset(x, y), alpha = 0.85f)
                        else drawLine(c, Offset(x - 8f, y), Offset(x + 8f, y + 6f), strokeWidth = 5f, alpha = 0.85f)
                    }
                }
                FestivalKind.XIAONIAN -> {
                    // 糖葫芦串
                    val cx = size.width * 0.82f
                    drawLine(theme.secondary, Offset(cx, size.height * 0.10f), Offset(cx, size.height * 0.44f), strokeWidth = 5f)
                    repeat(5) { i -> drawCircle(theme.primary, radius = 26f, center = Offset(cx, size.height * (0.16f + i * 0.055f))) }
                }
                FestivalKind.CHUXI -> {
                    // 守岁烛光（灯笼烟花在下方统一绘制）
                    listOf(0.18f, 0.82f).forEach { fx ->
                        val cx = size.width * fx; val cy = size.height * 0.72f
                        drawOval(theme.glow.copy(alpha = 0.65f), topLeft = Offset(cx - 16f, cy - 44f), size = androidx.compose.ui.geometry.Size(32f, 52f))
                        drawLine(theme.secondary, Offset(cx, cy + 8f), Offset(cx, cy + 58f), strokeWidth = 10f)
                    }
                }
                FestivalKind.CHONGYANG -> {
                    // 菊花 + 登高山峦
                    repeat(12) { i ->
                        val cx = (i * 37 % 100) / 100f * size.width
                        val cy = size.height * (0.14f + (i % 4) * 0.07f)
                        repeat(8) { k ->
                            val a = k * PI.toFloat() / 4f
                            drawLine(theme.secondary, Offset(cx, cy), Offset(cx + cos(a) * 20f, cy + sin(a) * 20f), strokeWidth = 5f, alpha = 0.85f)
                        }
                        drawCircle(theme.glow, radius = 6f, center = Offset(cx, cy))
                    }
                    drawOval(theme.primary.copy(alpha = 0.32f), topLeft = Offset(-size.width * 0.2f, size.height * 0.80f), size = androidx.compose.ui.geometry.Size(size.width * 0.95f, size.height * 0.28f))
                    drawOval(theme.secondary.copy(alpha = 0.26f), topLeft = Offset(size.width * 0.42f, size.height * 0.84f), size = androidx.compose.ui.geometry.Size(size.width * 0.9f, size.height * 0.26f))
                }
                else -> Unit
            }

            // 烟花点缀（春节/元旦/国庆）
            if (theme.kind == FestivalKind.CHUXI || theme.kind == FestivalKind.NEW_YEAR || theme.kind == FestivalKind.NATIONAL) {
                listOf(0.22f to 0.30f, 0.80f to 0.34f).forEachIndexed { bi, (fx, fy) ->
                    val cx = size.width * fx; val cy = size.height * fy
                    val r = size.minDimension * (0.05f + 0.05f * phase)
                    repeat(12) { i ->
                        val a = i * PI.toFloat() / 6f
                        drawLine(theme.glow, Offset(cx + cos(a) * r * 0.4f, cy + sin(a) * r * 0.4f), Offset(cx + cos(a) * r, cy + sin(a) * r), strokeWidth = 3f, alpha = 1f - phase * 0.7f)
                    }
                }
            }
            drawVignette(enter)
        }
        // 灯笼上的字（春节「福」/元宵「灯」/除夕「守」），与灯笼同位置同比例
        if (theme.kind == FestivalKind.SPRING || theme.kind == FestivalKind.LANTERN || theme.kind == FestivalKind.CHUXI) {
            val lanternW = minOf(splashMaxWidth, splashMaxHeight) * (if (spring) 0.15f else 0.13f)
            listOf(0.14f, 0.86f).forEach { fx ->
                Box(
                    Modifier.offset(x = splashMaxWidth * fx - lanternW / 2, y = splashMaxHeight * 0.17f - lanternW / 2).size(lanternW),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(theme.accessory, color = theme.secondary.copy(alpha = enter), fontSize = (lanternW.value * 0.42f).sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = layout.textBottom), horizontalAlignment = Alignment.CenterHorizontally) {
            SplashTitle(theme.greeting, layout.titleSp, theme.glow, enter)
            SplashDivider(theme.secondary, enter)
            Text(theme.subtitle, color = Color.White.copy(alpha = 0.88f * enter), fontSize = layout.subtitleSp.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 4.dp))
        }
        // 机器人原形象右下角探头 + 节日配饰牌
        Box(Modifier.align(Alignment.BottomEnd).padding(end = layout.robotEnd, bottom = layout.robotBottom).size(layout.robotSize).alpha(enter)) {
            RobotHalo(theme.glow, enter)
            AiMascot(Modifier.fillMaxSize(), waving = true)
            FestivalRobotAccessory(theme)
            Box(
                Modifier.align(Alignment.TopStart).size(layout.badgeSize).clip(RoundedCornerShape(10.dp))
                    .background(Brush.verticalGradient(listOf(theme.primary, theme.primary.copy(alpha = 0.78f))))
                    .border(1.5.dp, theme.secondary.copy(alpha = 0.9f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(theme.accessory, color = theme.secondary, fontSize = layout.badgeSp.sp, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = layout.progressPadding, end = layout.progressPadding, bottom = layout.progressBottom)) {
            SplashProgress(progress, theme.primary, theme.secondary)
            Text("点按跳过", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, modifier = Modifier.align(Alignment.End).padding(top = 6.dp))
        }
    }
    }
}


/** 机器人节日配饰：原形象不动，按节日叠帽子/围巾/发夹/小旗等配饰。 */
@Composable
private fun FestivalRobotAccessory(theme: FestivalTheme) {
    Canvas(Modifier.fillMaxSize()) {
        val cx = size.width * 0.52f
        val top = size.height * 0.06f
        // 配饰随机器人尺寸等比缩放（手机定版 104dp≈312px 为基准），平板不显小
        val accScale = (size.minDimension / 312f).coerceIn(0.8f, 2.2f)
        withTransform({ scale(accScale, accScale, Offset(cx, size.height * 0.42f)) }) {
        when (theme.kind) {
            FestivalKind.SPRING, FestivalKind.LANTERN, FestivalKind.CHUXI -> {
                // 提福灯笼/花灯/守岁灯：精细灯笼（灯骨流苏光晕），随机器人尺寸缩放
                val lx = size.width * 0.86f; val ly = size.height * 0.36f
                val u = size.minDimension / 300f
                drawLine(theme.secondary, Offset(size.width * 0.70f, size.height * 0.50f), Offset(lx, ly - size.minDimension * 0.13f), strokeWidth = 4f * u, cap = StrokeCap.Round)
                drawDetailedLantern(Offset(lx, ly), size.minDimension * 0.24f, theme.primary, theme.secondary, theme.glow, 1f, u)
            }
            FestivalKind.QINGMING -> {
                // 柳芽：两片绿叶
                drawOval(theme.primary, topLeft = Offset(cx - 34f, top), size = androidx.compose.ui.geometry.Size(40f, 20f))
                drawOval(theme.secondary, topLeft = Offset(cx + 2f, top - 4f), size = androidx.compose.ui.geometry.Size(40f, 20f))
                drawLine(theme.primary, Offset(cx, top + 18f), Offset(cx, top + 34f), strokeWidth = 4f)
            }
            FestivalKind.DRAGON_BOAT -> {
                // 粽子帽
                drawPath(Path().apply { moveTo(cx, top - 6f); lineTo(cx - 38f, top + 42f); lineTo(cx + 38f, top + 42f); close() }, theme.primary)
                drawLine(theme.glow, Offset(cx, top - 6f), Offset(cx, top + 42f), strokeWidth = 4f)
            }
            FestivalKind.QIXI -> {
                // 星星发夹
                val sx = cx + 42f; val sy = top + 22f
                repeat(4) { i ->
                    val a = i * PI.toFloat() / 2f
                    drawLine(theme.secondary, Offset(sx, sy), Offset(sx + cos(a) * 22f, sy + sin(a) * 22f), strokeWidth = 6f)
                }
                drawCircle(theme.glow, radius = 8f, center = Offset(sx, sy))
            }
            FestivalKind.MID_AUTUMN -> {
                // 抱月：右上金月
                drawCircle(theme.secondary, radius = 24f, center = Offset(size.width * 0.86f, size.height * 0.24f))
                drawCircle(theme.glow.copy(alpha = 0.45f), radius = 34f, center = Offset(size.width * 0.86f, size.height * 0.24f))
            }
            FestivalKind.NATIONAL -> {
                // 小红旗
                val fx = size.width * 0.86f
                drawLine(Color.White, Offset(fx, size.height * 0.14f), Offset(fx, size.height * 0.52f), strokeWidth = 5f)
                drawPath(Path().apply { moveTo(fx, size.height * 0.14f); lineTo(fx + 52f, size.height * 0.20f); lineTo(fx, size.height * 0.28f); close() }, theme.primary)
                drawCircle(theme.secondary, radius = 6f, center = Offset(fx + 14f, size.height * 0.20f))
            }
            FestivalKind.WINTER -> {
                // 雪帽 + 围巾
                drawArc(Color.White, 180f, 180f, true, topLeft = Offset(cx - 42f, top - 8f), size = androidx.compose.ui.geometry.Size(84f, 56f))
                drawOval(theme.secondary, topLeft = Offset(cx - 46f, size.height * 0.52f), size = androidx.compose.ui.geometry.Size(92f, 26f))
                drawLine(theme.secondary, Offset(cx + 30f, size.height * 0.58f), Offset(cx + 42f, size.height * 0.78f), strokeWidth = 16f)
            }
            FestivalKind.NEW_YEAR -> {
                // 新年尖帽
                drawPath(Path().apply { moveTo(cx, top - 18f); lineTo(cx - 34f, top + 40f); lineTo(cx + 34f, top + 40f); close() }, theme.primary)
                drawCircle(theme.secondary, radius = 10f, center = Offset(cx, top - 20f))
                drawLine(theme.glow, Offset(cx - 22f, top + 26f), Offset(cx + 22f, top + 26f), strokeWidth = 5f)
            }
            FestivalKind.CHRISTMAS -> {
                // 圣诞帽：红帽身 + 白帽檐 + 白球
                drawPath(Path().apply { moveTo(cx - 40f, top + 34f); quadraticBezierTo(cx + 6f, top - 34f, cx + 52f, top + 6f); lineTo(cx + 40f, top + 34f); close() }, theme.secondary)
                drawOval(Color.White, topLeft = Offset(cx - 46f, top + 26f), size = androidx.compose.ui.geometry.Size(92f, 22f))
                drawCircle(Color.White, radius = 12f, center = Offset(cx + 54f, top + 10f))
            }
            FestivalKind.MAY_DAY -> {
                // 劳动帽：橙帽 + 帽檐
                drawArc(theme.primary, 180f, 180f, true, topLeft = Offset(cx - 44f, top - 6f), size = androidx.compose.ui.geometry.Size(88f, 60f))
                drawOval(theme.secondary, topLeft = Offset(cx - 52f, top + 22f), size = androidx.compose.ui.geometry.Size(104f, 20f))
            }
            FestivalKind.XIAONIAN -> {
                // 糖葫芦
                val lx = size.width * 0.88f
                drawLine(theme.secondary, Offset(lx, size.height * 0.18f), Offset(lx, size.height * 0.62f), strokeWidth = 4f)
                repeat(4) { i -> drawCircle(theme.primary, radius = 17f, center = Offset(lx, size.height * (0.24f + i * 0.09f))) }
            }
            FestivalKind.CHONGYANG -> {
                // 菊花发饰
                val sx = cx + 42f; val sy = top + 20f
                repeat(8) { k ->
                    val a = k * PI.toFloat() / 4f
                    drawLine(theme.secondary, Offset(sx, sy), Offset(sx + cos(a) * 20f, sy + sin(a) * 20f), strokeWidth = 6f)
                }
                drawCircle(theme.glow, radius = 7f, center = Offset(sx, sy))
            }
        }
        }
    }
}

/** 精细灯笼：光晕、灯盖、渐变灯身、竖向灯骨、高光、流苏。本地 Canvas 绘制，无网络素材。 */
private fun DrawScope.drawDetailedLantern(
    center: Offset, width: Float, primary: Color, secondary: Color, glow: Color, alpha: Float, u: Float,
) {
    val h = width * 1.18f
    drawCircle(glow.copy(alpha = 0.22f * alpha), radius = width * 0.92f, center = center)
    drawCircle(glow.copy(alpha = 0.12f * alpha), radius = width * 1.25f, center = center)
    // 灯身渐变
    drawOval(
        brush = Brush.verticalGradient(
            listOf(primary.copy(alpha = alpha), Color(0xFFFF7043).copy(alpha = alpha), primary.copy(alpha = alpha)),
            startY = center.y - h / 2, endY = center.y + h / 2,
        ),
        topLeft = Offset(center.x - width / 2, center.y - h / 2),
        size = androidx.compose.ui.geometry.Size(width, h),
    )
    // 灯骨：竖向椭圆线 + 横向弧
    listOf(0.34f, 0.64f, 0.94f).forEach { f ->
        drawOval(
            secondary.copy(alpha = 0.55f * alpha),
            topLeft = Offset(center.x - width * f / 2, center.y - h / 2),
            size = androidx.compose.ui.geometry.Size(width * f, h),
            style = Stroke(1.8f * u),
        )
    }
    listOf(-0.28f, 0f, 0.28f).forEach { f ->
        drawArc(
            secondary.copy(alpha = 0.35f * alpha), 0f, 180f, false,
            topLeft = Offset(center.x - width / 2, center.y + h * f - h * 0.12f),
            size = androidx.compose.ui.geometry.Size(width, h * 0.24f),
            style = Stroke(1.6f * u),
        )
    }
    // 高光
    drawOval(
        Color.White.copy(alpha = 0.20f * alpha),
        topLeft = Offset(center.x - width * 0.34f, center.y - h * 0.36f),
        size = androidx.compose.ui.geometry.Size(width * 0.26f, h * 0.34f),
    )
    // 上下灯盖
    listOf(center.y - h / 2, center.y + h / 2).forEach { capY ->
        drawRoundRect(
            secondary.copy(alpha = alpha),
            topLeft = Offset(center.x - width * 0.22f, capY - width * 0.055f),
            size = androidx.compose.ui.geometry.Size(width * 0.44f, width * 0.11f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(width * 0.04f, width * 0.04f),
        )
    }
    // 流苏：金珠 + 扇形穗线
    val tasselTop = center.y + h / 2 + width * 0.08f
    drawCircle(secondary.copy(alpha = alpha), radius = width * 0.055f, center = Offset(center.x, tasselTop))
    repeat(7) { i ->
        val spread = (i - 3) * width * 0.045f
        drawLine(
            if (i % 2 == 0) secondary.copy(alpha = 0.9f * alpha) else primary.copy(alpha = 0.9f * alpha),
            Offset(center.x, tasselTop),
            Offset(center.x + spread, tasselTop + width * 0.34f),
            strokeWidth = 2.2f * u, cap = StrokeCap.Round,
        )
    }
}

/** 春节场景：三组错峰烟花、梅枝、金币雨、底部金色祥云。全部本地绘制。 */
private fun DrawScope.drawSpringScene(phase: Float, enter: Float, u: Float) {
    val gold = Color(0xFFFFD54F); val pink = Color(0xFFFF8A80); val red = Color(0xFFFF5252)
    // 烟花：错峰绽放，射线带尾迹、末端火花、内圈光点
    listOf(
        Triple(0.20f, 0.30f, 0f), Triple(0.81f, 0.27f, 0.38f), Triple(0.50f, 0.13f, 0.68f),
    ).forEachIndexed { bi, (fx, fy, offset) ->
        val lp = (phase + offset) % 1f
        val cx = size.width * fx; val cy = size.height * fy
        val r = size.minDimension * (0.035f + 0.085f * lp)
        val a = (1f - lp) * enter
        repeat(16) { i ->
            val ang = i * PI.toFloat() / 8f + bi * 0.2f
            val c = listOf(gold, pink, red)[(i + bi) % 3].copy(alpha = a)
            drawLine(
                c,
                Offset(cx + cos(ang) * r * 0.38f, cy + sin(ang) * r * 0.38f),
                Offset(cx + cos(ang) * r, cy + sin(ang) * r),
                strokeWidth = 3f * u, cap = StrokeCap.Round,
            )
            drawCircle(c, radius = 3.4f * u, center = Offset(cx + cos(ang) * r * 1.06f, cy + sin(ang) * r * 1.06f))
        }
        repeat(8) { i ->
            val ang = i * PI.toFloat() / 4f + lp * 0.6f
            drawCircle(gold.copy(alpha = a * 0.9f), radius = 2.6f * u, center = Offset(cx + cos(ang) * r * 0.55f, cy + sin(ang) * r * 0.55f))
        }
        drawCircle(Color.White.copy(alpha = a * 0.85f), radius = 4f * u, center = Offset(cx, cy))
    }
    // 梅枝：左右上角枝干 + 五瓣梅花
    listOf(true, false).forEach { left ->
        val dir = if (left) 1f else -1f
        val baseX = if (left) -size.minDimension * 0.02f else size.width + size.minDimension * 0.02f
        val branch = Path().apply {
            moveTo(baseX, size.height * 0.05f)
            quadraticBezierTo(baseX + dir * size.minDimension * 0.16f, size.height * 0.09f, baseX + dir * size.minDimension * 0.27f, size.height * 0.17f)
        }
        drawPath(branch, Color(0xFF4E342E).copy(alpha = 0.85f * enter), style = Stroke(5f * u, cap = StrokeCap.Round))
        val twig = Path().apply {
            moveTo(baseX + dir * size.minDimension * 0.13f, size.height * 0.085f)
            quadraticBezierTo(baseX + dir * size.minDimension * 0.20f, size.height * 0.05f, baseX + dir * size.minDimension * 0.28f, size.height * 0.055f)
        }
        drawPath(twig, Color(0xFF4E342E).copy(alpha = 0.8f * enter), style = Stroke(3.5f * u, cap = StrokeCap.Round))
        listOf(0.07f to 0.065f, 0.15f to 0.095f, 0.23f to 0.145f, 0.27f to 0.06f, 0.19f to 0.05f).forEachIndexed { i, (fx, fy) ->
            val cx = baseX + dir * size.minDimension * fx; val cy = size.height * fy
            val pr = size.minDimension * (0.014f + (i % 3) * 0.003f)
            repeat(5) { k ->
                val ang = k * 2f * PI.toFloat() / 5f
                drawCircle(Color(0xFFF8BBD0).copy(alpha = 0.92f * enter), radius = pr, center = Offset(cx + cos(ang) * pr * 1.05f, cy + sin(ang) * pr * 1.05f))
            }
            drawCircle(gold.copy(alpha = enter), radius = pr * 0.55f, center = Offset(cx, cy))
        }
    }
    // 金币雨：缓降金币（圆 + 方孔），避开正中 Logo 主区靠两侧分布
    repeat(18) { i ->
        val seedX = ((i * 37) % 100) / 100f
        val fx = if (seedX < 0.5f) seedX * 0.62f else 0.38f + seedX * 0.62f
        val drift = ((i * 53 % 100) / 100f + phase * 0.30f) % 1f
        val cx = fx * size.width + sin((phase * 2f + i) * PI.toFloat()) * 8f * u
        val cy = size.height * (0.06f + drift * 0.80f)
        val r = size.minDimension * (0.011f + (i % 3) * 0.004f)
        val a = (0.35f + 0.55f * (1f - kotlin.math.abs(drift - 0.5f) * 2f)) * enter
        drawCircle(gold.copy(alpha = a), radius = r, center = Offset(cx, cy), style = Stroke(2.6f * u))
        drawRect(
            gold.copy(alpha = a),
            topLeft = Offset(cx - r * 0.34f, cy - r * 0.34f),
            size = androidx.compose.ui.geometry.Size(r * 0.68f, r * 0.68f),
            style = Stroke(2f * u),
        )
    }
    // 底部金色祥云波（与平时版底部光波同标准）
    repeat(3) { row ->
        val baseY = size.height * (0.80f + row * 0.04f)
        repeat(9) { i ->
            val x = size.width * (i / 8f) + sin(phase * 2f * PI.toFloat() + i + row) * 8f * u
            drawArc(
                gold, 180f, 180f, false,
                topLeft = Offset(x - 36f * u, baseY - 16f * u),
                size = androidx.compose.ui.geometry.Size(72f * u, 32f * u),
                style = Stroke(3.5f * u),
                alpha = (0.42f - row * 0.11f) * enter,
            )
        }
    }
}

