package com.github.tvbox.osc.mobile.ui.tv

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * TV 模式判定与手动开关。
 *
 * 优先级：设置里手动指定 > 系统电视特征（UiModeManager 电视模式 / leanback 特性）
 * > 屏幕尺寸兜底。不用横竖屏判断：手机横放、平板横放都不该被当成电视，
 * 电视盒子也可能在启动瞬间报竖屏尺寸。
 */
enum class TvSetting(val label: String) {
    AUTO("自动"),
    ON("开启"),
    OFF("关闭"),
}

object TvMode {
    private const val PREFS = "tv_mode"
    private const val KEY_SETTING = "setting"

    /** 设置变化计数：改完立刻重组，不用重启应用。 */
    val revision = MutableStateFlow(0)

    fun setting(context: Context): TvSetting {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SETTING, TvSetting.AUTO.name)
        return TvSetting.entries.firstOrNull { it.name == raw } ?: TvSetting.AUTO
    }

    fun setSetting(context: Context, setting: TvSetting) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SETTING, setting.name)
            .apply()
        revision.value += 1
    }

    /** 设置页点按循环：自动 -> 开启 -> 关闭 -> 自动。 */
    fun cycle(context: Context): TvSetting {
        val next = when (setting(context)) {
            TvSetting.AUTO -> TvSetting.ON
            TvSetting.ON -> TvSetting.OFF
            TvSetting.OFF -> TvSetting.AUTO
        }
        setSetting(context, next)
        return next
    }

    fun isTv(context: Context): Boolean = when (setting(context)) {
        TvSetting.ON -> true
        TvSetting.OFF -> false
        TvSetting.AUTO -> detect(context)
    }

    /** 自动识别：电视模式 / leanback 特性优先，最后才看屏幕尺寸。 */
    fun detect(context: Context): Boolean {
        // TV 单独包（包名 .tv 后缀）默认就是电视界面。
        if (context.packageName.endsWith(".tv")) return true
        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
            ?.currentModeType
        if (uiMode == Configuration.UI_MODE_TYPE_TELEVISION) return true
        val pm = context.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK_ONLY)
        ) {
            return true
        }
        // 尺寸兜底：1080p 电视/盒子常见 960x540dp；最小边和宽都够大才算，
        // 避免把普通手机横放误判成电视（平板误判可在设置里手动关闭）。
        val config = context.resources.configuration
        return config.smallestScreenWidthDp >= 540 && config.screenWidthDp >= 960
    }

    /** 设置页副标题：当前选择 + 自动识别结果。 */
    fun describe(context: Context): String = when (setting(context)) {
        TvSetting.ON -> "开启（顶部导航 · 遥控焦点）"
        TvSetting.OFF -> "关闭（手机界面）"
        TvSetting.AUTO -> if (detect(context)) {
            "自动（已识别为电视）"
        } else {
            "自动（未识别为电视）"
        }
    }

    /** TV 下锁横屏（允许传感器翻转 180 度）；非 TV 不动原有方向逻辑。 */
    fun applyOrientation(activity: Activity) {
        if (isTv(activity)) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}

/** 当前是否 TV 模式，由根部 KoreplayApp 提供，页面直接读。 */
val LocalTvMode = compositionLocalOf { false }

@Composable
fun rememberIsTv(): Boolean {
    val context = LocalContext.current
    val revision by TvMode.revision.collectAsState()
    return remember(revision, context) { TvMode.isTv(context) }
}

/** TV 安全边距：内容不贴屏幕边，老电视过扫描也不切内容。 */
object TvSafe {
    val horizontal: Dp = 48.dp
    val contentHorizontal: Dp = 32.dp
    val top: Dp = 20.dp
    val bottom: Dp = 24.dp
}

/**
 * 遥控焦点指示器：TV 下替换默认 indication，凡是走默认 clickable 的控件
 * （设置行、按钮、卡片等）聚焦时都有描边 + 轻微放大，遥控器看得清焦点在哪。
 * 显式写了 indication = null 的控件不受影响（顶部导航自带焦点样式）。
 */
class TvFocusIndication(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        TvFocusIndicationNode(interactionSource, color)

    override fun equals(other: Any?): Boolean =
        other is TvFocusIndication && other.color == color

    override fun hashCode(): Int = color.hashCode()
}

private class TvFocusIndicationNode(
    private val interactionSource: InteractionSource,
    private val color: Color,
) : Modifier.Node(), DrawModifierNode {
    private var focused by mutableStateOf(false)
    private var pressed by mutableStateOf(false)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is PressInteraction.Press -> pressed = true
                    is PressInteraction.Release -> pressed = false
                    is PressInteraction.Cancel -> pressed = false
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (focused) {
            // 聚焦放大一点点，描边画在控件内侧，避免被父级 clip 切掉。
            drawContext.canvas.save()
            drawContext.canvas.translate(center.x, center.y)
            drawContext.canvas.scale(1.03f, 1.03f)
            drawContext.canvas.translate(-center.x, -center.y)
            drawContent()
            drawContext.canvas.restore()
            val inset = 1.5.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                style = Stroke(width = 2.5.dp.toPx()),
            )
        } else {
            drawContent()
        }
        if (pressed) {
            drawRoundRect(
                color = color.copy(alpha = 0.16f),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
            )
        }
    }
}
