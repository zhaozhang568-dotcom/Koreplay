package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.gradientStart
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperBackground
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText

/** Brand red-orange shared by every short-drama surface, including the dark video layers. */
private val DramaBrandRed = Color(0xFFFF4B33)
private val DramaBrandGradient = listOf(Color(0xFFFF7A45), Color(0xFFFF3B4E))

/** Brand red, or the theme accent when module brand colors are turned off in theme settings. */
internal val DramaRed: Color
    @Composable @ReadOnlyComposable
    get() = if (LocalThemeConfig.current.brandColors) DramaBrandRed else LocalAccentTones.current.light

internal val DramaGradient: List<Color>
    @Composable @ReadOnlyComposable
    get() = if (LocalThemeConfig.current.brandColors) {
        DramaBrandGradient
    } else {
        val accent = LocalAccentTones.current.light
        listOf(accent.gradientStart(), accent)
    }
internal val DramaFavorite = Color(0xFFFFC53D)
internal val DramaDanger = Color(0xFFF2463A)

/** Soft text shadow so white copy stays readable over bright video frames. */
internal val DramaVideoShadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 1.5f), 6f)
internal val DramaVideoText = TextStyle(shadow = DramaVideoShadow)

/**
 * Colors for one short-drama surface. Normal pages paint [background]; with a wallpaper the
 * background is transparent and cards turn into translucent glass that follows the wallpaper
 * text mode, so text contrast is decided by the wallpaper instead of the app theme.
 */
@Immutable
internal data class DramaPalette(
    val wallpaper: Boolean,
    val lightContent: Boolean,
    val background: Color,
    val text: Color,
    val secondary: Color,
    val tertiary: Color,
    val card: Color,
    val cardBorder: Color,
    val fill: Color,
    val divider: Color,
    val bar: Color,
    val accent: Color,
    val accentSoft: Color,
)

private val LightPalette = DramaPalette(
    wallpaper = false, lightContent = false, background = Color.White,
    text = Color(0xFF16171C), secondary = Color(0xFF6A6C75), tertiary = Color(0xFFA0A2AA),
    card = Color(0xFFF6F7F9), cardBorder = Color.Transparent, fill = Color(0xFFF2F3F5),
    divider = Color(0xFFEFF0F2), bar = Color.White, accent = DramaBrandRed, accentSoft = DramaBrandRed.copy(alpha = .08f),
)

private val DarkPalette = DramaPalette(
    wallpaper = false, lightContent = true, background = Color(0xFF0E0E11),
    text = Color(0xFFF3F3F6), secondary = Color(0xFFA6A7B0), tertiary = Color(0xFF6E6F79),
    card = Color(0xFF18181D), cardBorder = Color.Transparent, fill = Color(0xFF222228),
    divider = Color(0xFF24242A), bar = Color(0xFF121216), accent = Color(0xFFFF5A45), accentSoft = Color(0xFFFF5A45).copy(alpha = .14f),
)

/** Dark wallpaper (light text): smoked glass. */
private val WallpaperLightTextPalette = DramaPalette(
    wallpaper = true, lightContent = true, background = Color.Transparent,
    text = Color.White, secondary = Color.White.copy(alpha = .74f), tertiary = Color.White.copy(alpha = .52f),
    card = Color.White.copy(alpha = .10f), cardBorder = Color.White.copy(alpha = .14f), fill = Color.White.copy(alpha = .14f),
    divider = Color.White.copy(alpha = .10f), bar = Color.Black.copy(alpha = .32f), accent = Color(0xFFFF5A45), accentSoft = Color(0xFFFF5A45).copy(alpha = .22f),
)

/** Light wallpaper (dark text): frosted white glass. */
private val WallpaperDarkTextPalette = DramaPalette(
    wallpaper = true, lightContent = false, background = Color.Transparent,
    text = Color(0xFF111114), secondary = Color.Black.copy(alpha = .62f), tertiary = Color.Black.copy(alpha = .42f),
    card = Color.White.copy(alpha = .50f), cardBorder = Color.Black.copy(alpha = .06f), fill = Color.White.copy(alpha = .58f),
    divider = Color.Black.copy(alpha = .08f), bar = Color.White.copy(alpha = .66f), accent = Color(0xFFF23A2A), accentSoft = Color(0xFFF23A2A).copy(alpha = .14f),
)

/** Fixed palette for layers that always sit on video. */
private val DramaVideoBase = DramaPalette(
    wallpaper = false, lightContent = true, background = Color.Black,
    text = Color.White, secondary = Color.White.copy(alpha = .64f), tertiary = Color.White.copy(alpha = .42f),
    card = Color.White.copy(alpha = .08f), cardBorder = Color.Transparent, fill = Color.White.copy(alpha = .10f),
    divider = Color.White.copy(alpha = .10f), bar = Color.Black, accent = Color(0xFFFF5A45), accentSoft = Color(0xFFFF5A45).copy(alpha = .18f),
)

internal val DramaVideoPalette: DramaPalette
    @Composable @ReadOnlyComposable
    get() = DramaVideoBase.themed()

/** Swaps the brand accent for the theme accent when module brand colors are turned off. */
@Composable
@ReadOnlyComposable
private fun DramaPalette.themed(): DramaPalette {
    if (LocalThemeConfig.current.brandColors) return this
    val tones = LocalAccentTones.current
    val themed = if (lightContent) tones.dark else tones.light
    return copy(accent = themed, accentSoft = themed.copy(alpha = accentSoft.alpha))
}

/** Sheet color for the video player panels. */
internal val DramaVideoSheet = Color(0xFF17171B)

@Composable
private fun baseIsDark(): Boolean = (LocalWallpaperBaseScheme.current ?: MaterialTheme.colorScheme).background.isDarkTone()

/** Palette for page content; follows the wallpaper when one is active. */
@Composable
internal fun dramaPalette(): DramaPalette {
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val dark = baseIsDark()
    return when {
        !wallpaper.isActive -> if (dark) DarkPalette else LightPalette
        wallpaper.useLightText -> WallpaperLightTextPalette
        else -> WallpaperDarkTextPalette
    }.themed()
}

/** Palette for solid sheets and dialogs, which never take wallpaper colors. */
@Composable
internal fun dramaSheetPalette(): DramaPalette =
    (if (baseIsDark()) DarkPalette.copy(background = Color(0xFF1C1C21), card = Color(0xFF26262C), fill = Color(0xFF2A2A31))
    else LightPalette.copy(card = Color(0xFFF5F6F8))).themed()

/** Lets the hit test stop at this layer so taps on empty areas never reach the page underneath. */
internal fun Modifier.dramaTouchBlocker(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}

/**
 * Opaque full-screen page stacked over the short-drama shell (search, folders, details).
 * With a wallpaper it redraws the wallpaper so the page is not see-through; without one it
 * paints the palette background.
 */
@Composable
internal fun DramaPageBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    BaseThemeOverlay {
        WallpaperBackground(modifier.fillMaxSize().dramaTouchBlocker()) {
            val palette = dramaPalette()
            Box(Modifier.fillMaxSize().background(palette.background)) {
                CompositionLocalProvider(LocalContentColor provides palette.text) { content() }
            }
        }
    }
}

/** Text tab with a short accent indicator, used by the theater categories and history. */
@Composable
internal fun DramaTab(
    text: String, selected: Boolean, palette: DramaPalette, onClick: () -> Unit,
    modifier: Modifier = Modifier, badge: String = "",
) {
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val tvIndication = LocalIndication.current
    val color by animateColorAsState(if (selected) palette.text else palette.secondary, label = "dramaTab")
    val indicator by animateColorAsState(if (selected) palette.accent else Color.Transparent, label = "dramaTabIndicator")
    Column(
        modifier.fillMaxHeight()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = if (isTv) tvIndication else null, onClick = onClick)
            .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = color, maxLines = 1)
            if (badge.isNotEmpty()) Text(badge, Modifier.padding(start = 3.dp, bottom = 1.dp), fontSize = 11.sp, lineHeight = 13.sp, color = palette.tertiary)
        }
        Spacer(Modifier.height(5.dp))
        Box(Modifier.width(16.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(indicator))
    }
}

@Composable
internal fun DramaPillButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    compact: Boolean = false, icon: ImageVector? = null,
) {
    Row(
        modifier.height(if (compact) 30.dp else 42.dp).clip(CircleShape)
            .background(Brush.horizontalGradient(DramaGradient)).clickable(onClick = onClick)
            .padding(horizontal = if (compact) 14.dp else 28.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(if (compact) 15.dp else 19.dp), tint = Color.White)
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = Color.White, fontSize = if (compact) 12.5.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun DramaOutlineButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.height(28.dp).clip(CircleShape).border(1.dp, color.copy(alpha = .7f), CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

@Composable
internal fun DramaLoading(label: String = "", dark: Boolean = false) {
    val palette = if (dark) DramaVideoPalette else dramaPalette()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(26.dp), color = palette.accent, strokeWidth = 2.5.dp, trackColor = palette.fill)
            if (label.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(label, color = palette.secondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
internal fun DramaEmpty(
    message: String, subtitle: String = "", dark: Boolean = false, button: String = "",
    onClick: () -> Unit = {}, icon: ImageVector = Icons.Outlined.MovieFilter,
) {
    val palette = if (dark) DramaVideoPalette else dramaPalette()
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(80.dp).clip(CircleShape).background(palette.fill), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(36.dp), tint = palette.tertiary)
            }
            Spacer(Modifier.height(18.dp))
            Text(message, color = palette.text.copy(alpha = .88f), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, maxLines = 3, style = if (dark) DramaVideoText else TextStyle.Default)
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(subtitle, fontSize = 13.sp, color = palette.secondary, textAlign = TextAlign.Center)
            }
            if (button.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                DramaPillButton(button, onClick)
            }
        }
    }
}

@Composable
internal fun DramaMoreLoading(palette: DramaPalette) {
    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), color = palette.accent, strokeWidth = 2.dp, trackColor = palette.fill)
    }
}

/** Pulsing placeholder modifier; one layer per skeleton keeps it cheap. */
@Composable
internal fun Modifier.dramaPulse(): Modifier {
    val transition = rememberInfiniteTransition(label = "dramaSkeleton")
    val alpha = transition.animateFloat(.5f, 1f, infiniteRepeatable(tween(760), RepeatMode.Reverse), label = "dramaSkeletonAlpha")
    return graphicsLayer { this.alpha = alpha.value }
}

@Composable
internal fun DramaGridSkeleton(columns: Int, horizontal: Dp, palette: DramaPalette) {
    Column(Modifier.fillMaxSize().padding(start = horizontal, end = horizontal, top = 8.dp).dramaPulse(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(columns) {
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(8.dp)).background(palette.fill))
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth(.9f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth(.55f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                    }
                }
            }
        }
    }
}

@Composable
internal fun DramaListSkeleton(palette: DramaPalette, rows: Int = 6) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp).dramaPulse(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(72.dp).height(96.dp).clip(RoundedCornerShape(8.dp)).background(palette.fill))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(.7f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth(.4f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(.3f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                }
            }
        }
    }
}

@Composable
internal fun DramaSheetHandle(color: Color) {
    Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(color))
    }
}

/** Icon with a soft offset copy underneath, readable on any video frame. */
@Composable
internal fun DramaShadowIcon(icon: ImageVector, description: String?, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    Box(modifier) {
        Icon(icon, null, Modifier.size(size).offset(y = 1.dp), tint = Color.Black.copy(alpha = .28f))
        Icon(icon, description, Modifier.size(size), tint = tint)
    }
}

/** Thin progress slider with a small round thumb, styled for video controls and settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DramaThinSlider(
    value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, accent: Color = DramaVideoPalette.accent,
    inactive: Color = Color.White.copy(alpha = .22f),
) {
    val colors = SliderDefaults.colors(
        thumbColor = Color.White, activeTrackColor = accent, inactiveTrackColor = inactive,
        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
    )
    Slider(
        value = value, onValueChange = onValueChange, modifier = modifier, colors = colors, valueRange = valueRange,
        thumb = { Box(Modifier.size(13.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape)) },
        track = { state ->
            SliderDefaults.Track(sliderState = state, modifier = Modifier.height(3.dp), colors = colors,
                drawStopIndicator = null, thumbTrackGapSize = 0.dp)
        },
    )
}

internal fun dramaSpeedLabel(value: Float): String =
    if (value == value.toInt().toFloat()) "${value.toInt()}x" else "${value}x"
