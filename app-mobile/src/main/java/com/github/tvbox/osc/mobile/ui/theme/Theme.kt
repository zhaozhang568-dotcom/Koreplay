package com.github.tvbox.osc.mobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.github.tvbox.osc.mobile.plugins.vpm.VpmEvents
import com.github.tvbox.osc.mobile.plugins.vpm.VpmUiBridge
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** 当前主题设置，供各模块读取圆角/品牌色/导航文字等开关 */
val LocalThemeConfig = staticCompositionLocalOf { ThemeConfig() }

/** 浅/深底色板：默认冷调白底与近黑底，OLED 换纯黑，染色时向强调色靠拢 */
private data class Neutrals(
    val canvas: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val line: Color,
    val text: Color,
    val textSub: Color,
    val textHint: Color,
)

private val LightNeutrals = Neutrals(Canvas, Surface, SurfaceAlt, Line, TextPrimary, TextSecondary, TextTertiary)
private val DarkNeutrals = Neutrals(NightCanvas, NightSurface, NightSurfaceAlt, NightLine, NightTextPrimary, NightTextSecondary, NightTextTertiary)
private val OledNeutrals = DarkNeutrals.copy(
    canvas = Color.Black,
    surface = Color(0xFF0B0B0E),
    surfaceAlt = Color(0xFF17171C),
    line = Color(0xFF24242C),
)

private fun Neutrals.tinted(toward: Color, amount: Float): Neutrals {
    if (amount <= 0f) return this
    return copy(
        canvas = lerp(canvas, toward, amount * 0.55f),
        surface = lerp(surface, toward, amount * 0.22f),
        surfaceAlt = lerp(surfaceAlt, toward, amount * 0.5f),
        line = lerp(line, toward, amount * 0.4f),
    )
}

private fun lightScheme(t: AccentTones, n: Neutrals): ColorScheme = lightColorScheme(
    primary = t.light,
    onPrimary = t.onLight,
    primaryContainer = t.lightContainer,
    onPrimaryContainer = t.onLightContainer,
    secondary = t.lightContainer,
    onSecondary = t.onLightContainer,
    secondaryContainer = t.lightContainer,
    onSecondaryContainer = t.onLightContainer,
    background = n.canvas,
    onBackground = n.text,
    surface = n.surface,
    onSurface = n.text,
    surfaceVariant = n.surfaceAlt,
    onSurfaceVariant = n.textSub,
    surfaceContainerLow = n.surface,
    surfaceContainer = n.surface,
    surfaceContainerHigh = n.surface,
    surfaceContainerHighest = n.surfaceAlt,
    outline = n.textHint,
    outlineVariant = n.line,
)

private fun darkScheme(t: AccentTones, n: Neutrals): ColorScheme = darkColorScheme(
    primary = t.dark,
    onPrimary = t.onDark,
    primaryContainer = t.darkContainer,
    onPrimaryContainer = t.onDarkContainer,
    secondary = t.darkContainer,
    onSecondary = t.onDarkContainer,
    secondaryContainer = t.darkContainer,
    onSecondaryContainer = t.onDarkContainer,
    background = n.canvas,
    onBackground = n.text,
    surface = n.surface,
    onSurface = n.text,
    surfaceVariant = n.surfaceAlt,
    onSurfaceVariant = n.textSub,
    surfaceContainerLow = n.surface,
    surfaceContainer = n.surface,
    surfaceContainerHigh = n.surfaceAlt,
    surfaceContainerHighest = n.surfaceAlt,
    outline = n.textHint,
    outlineVariant = n.line,
)

/** 当前设置下是否深色（跟随系统时读系统） */
@Composable
fun ThemeConfig.isDark(): Boolean = when (mode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun KoreplayTheme(config: ThemeConfig = ThemeConfig(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = config.isDark()
    val dynamic = config.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val tones = remember(config.accent, dynamic, context) {
        if (dynamic) {
            val l = dynamicLightColorScheme(context)
            val d = dynamicDarkColorScheme(context)
            AccentTones(
                light = l.primary, onLight = l.onPrimary,
                lightContainer = l.primaryContainer, onLightContainer = l.onPrimaryContainer,
                dark = d.primary, onDark = d.onPrimary,
                darkContainer = d.primaryContainer, onDarkContainer = d.onPrimaryContainer,
            )
        } else {
            accentTones(config.accent)
        }
    }
    val scheme = remember(tones, dark, config.darkStyle, config.tint) {
        if (dark) {
            val base = if (config.darkStyle == DarkStyle.OLED) OledNeutrals else DarkNeutrals
            darkScheme(tones, base.tinted(tones.darkContainer, config.tint))
        } else {
            lightScheme(tones, LightNeutrals.tinted(tones.lightContainer, config.tint))
        }
    }

    // 字号：资源配置里已带 Activity 创建时的倍率（MainActivity.attachBaseContext），
    // 这里只补上之后的改动，主窗口即时生效
    val density = adaptiveDensity(LocalDensity.current)
    val fontRatio = config.fontScale.factor / ThemeState.appliedFontFactor
    val themedDensity = remember(density, fontRatio) {
        if (fontRatio == 1f) density else Density(density.density, density.fontScale * fontRatio)
    }
    val systemHaptics = LocalHapticFeedback.current
    val haptics = if (config.haptics) systemHaptics else NoHaptics

    // VPM 模块主题色板：scheme 真正变化时才上报并广播 theme 事件，
    // 普通二级页/面板/插槽与 inheritHostTheme 的皮肤页经宿主层读取。
    val vpmThemeColors = remember(scheme) {
        mapOf(
            "primary" to scheme.primary.toArgb(),
            "secondary" to scheme.secondary.toArgb(),
            "background" to scheme.background.toArgb(),
            "surface" to scheme.surface.toArgb(),
            "surfaceVariant" to scheme.surfaceVariant.toArgb(),
            "onPrimary" to scheme.onPrimary.toArgb(),
            "onSecondary" to scheme.onSecondary.toArgb(),
            "onBackground" to scheme.onBackground.toArgb(),
            "onSurface" to scheme.onSurface.toArgb(),
            "onSurfaceVariant" to scheme.onSurfaceVariant.toArgb(),
        )
    }
    LaunchedEffect(vpmThemeColors) {
        if (VpmUiBridge.themeColors.value != vpmThemeColors) {
            VpmUiBridge.updateThemeColors(vpmThemeColors)
            VpmEvents.emit("theme")
        }
    }

    val moduleFont by ModuleFontState.family.collectAsState()
    val typography = remember(moduleFont) { koreplayTypography(moduleFont) }
    MaterialTheme(colorScheme = scheme, typography = typography) {
        CompositionLocalProvider(
            LocalThemeConfig provides config,
            LocalAccentTones provides tones,
            LocalDensity provides themedDensity,
            LocalConfiguration provides adaptiveConfiguration(),
            LocalHapticFeedback provides haptics,
            content = content,
        )
    }
}

/**
 * 手机（短边 < 600dp）按短边 360dp 定密度：竖屏和原来 AutoSize 的观感一致，横屏宽度按比例放大到六百多 dp，
 * 不会再出现「横屏也只有 360dp 宽、控件放大三倍」。平板/折叠屏展开用系统原生密度。
 * 短边不随转屏变化，转屏前后控件大小一致。
 */
@Composable
private fun adaptiveDensity(base: Density): Density {
    val config = LocalConfiguration.current
    // TV 不走手机密度缩放：1080p 电视短边常见 540dp，按手机公式会放大 1.5 倍，
    // 有效画面只剩 640x360dp，登录框和首页都溢出成近黑满屏。电视用系统原生密度。
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.rememberIsTv()
    val scale = if (tvMode) 1f else phoneScale(config)
    return remember(base, scale) {
        if (scale == 1f) base else Density(base.density * scale, base.fontScale)
    }
}

/** 系统短边 dp 换算到 360dp 的缩放比；大屏为 1 */
private fun phoneScale(config: android.content.res.Configuration): Float {
    val shortDp = config.smallestScreenWidthDp
    if (shortDp <= 0 || shortDp >= 600) return 1f
    return shortDp / 360f
}

/**
 * 页面里大量直接读 LocalConfiguration.screenWidthDp/screenHeightDp 排版：密度换算后这里同步换算，
 * 读到的就是与 Compose dp 一致的窗口尺寸。
 */
@Composable
private fun adaptiveConfiguration(): android.content.res.Configuration {
    val config = LocalConfiguration.current
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.rememberIsTv()
    val scale = if (tvMode) 1f else phoneScale(config)
    return remember(config, scale) {
        if (scale == 1f) {
            config
        } else {
            android.content.res.Configuration(config).apply {
                screenWidthDp = (config.screenWidthDp / scale).toInt()
                screenHeightDp = (config.screenHeightDp / scale).toInt()
                smallestScreenWidthDp = 360
                densityDpi = (config.densityDpi * scale).toInt()
            }
        }
    }
}

private object NoHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/** 当前是否「现代」界面风格（主题与外观里切换） */
@Composable
@ReadOnlyComposable
fun isModernUi(): Boolean = LocalThemeConfig.current.uiStyle == UiStyle.MODERN

/** 只为当前区域选择界面风格，沿用用户的颜色、字号和动效设置。 */
@Composable
internal fun WithUiStyle(style: UiStyle, content: @Composable () -> Unit) {
    val config = LocalThemeConfig.current
    val scoped = remember(config, style) { if (config.uiStyle == style) config else config.copy(uiStyle = style) }
    CompositionLocalProvider(LocalThemeConfig provides scoped, content = content)
}

/** 未自定义时保留各个详情布局的原始片名字号。 */
@Composable
@ReadOnlyComposable
fun detailTitleFontSize(defaultSp: Int): TextUnit =
    (LocalThemeConfig.current.detailTitleSizeSp ?: defaultSp).sp

/** 大标题换行时同步放大行高，默认布局继续继承原来的行高。 */
@Composable
@ReadOnlyComposable
fun detailTitleLineHeight(): TextUnit =
    LocalThemeConfig.current.detailTitleSizeSp?.let { (it * 1.3f).sp }
        ?: LocalTextStyle.current.lineHeight

/** 按用户的圆角风格缩放的圆角形状，卡片/海报/底栏用 */
@Composable
@ReadOnlyComposable
fun themedShape(radius: Dp): RoundedCornerShape =
    RoundedCornerShape(radius * LocalThemeConfig.current.corner.factor)
