@file:OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)

package com.github.tvbox.osc.mobile.ui.navigation

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.theme.NavGlass
import com.github.tvbox.osc.mobile.ui.theme.NavMaterial
import com.github.tvbox.osc.mobile.ui.theme.NavigationConfig
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.RefractionProfile
import dev.chrisbanes.haze.glass.hazeGlass
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 贴边外形时只有朝向内容的一侧暴露在外，描边与边缘亮线只画在那一道边上 */
internal enum class NavDockedEdge { NONE, TOP, START, END }

/** Background only: no alpha, blur or shading is ever applied to the foreground icons and text. */
@Composable
internal fun NavGlassSurface(
    config: NavigationConfig,
    glass: NavGlass,
    hazeState: HazeState,
    background: Color,
    gradientEnd: Color,
    border: Color,
    light: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
    segmented: Boolean = false,
    dockedEdge: NavDockedEdge = NavDockedEdge.NONE,
) {
    val tintAlpha = (1f - glass.transmission * (1f - glass.tintStrength)).coerceIn(0f, 1f)
    val tintColor = background.copy(alpha = tintAlpha)
    val radians = Math.toRadians(glass.lightAngle.toDouble())
    val lightX = cos(radians).toFloat()
    val lightY = sin(radians).toFloat()
    // Islands share one captured background. They use the lighter blur renderer, never one shader per item.
    val liquid = config.material == NavMaterial.LIQUID && Build.VERSION.SDK_INT >= 33 && !segmented
    val glassShape = shape as? RoundedCornerShape ?: RoundedCornerShape(0.dp)
    val glassStyle = remember(glass, glassShape, tintColor, light) {
        GlassStyle.regular.then {
            shape(glassShape)
            optics(
                refractionStrength = glass.refraction,
                refractionHeightFraction = 0.05f + glass.thickness * 0.7f,
                refractionDisplacement = (glass.thickness * 40f).dp,
                refractionProfile = RefractionProfile.Edge((1f + glass.edgeWidth * 28f).dp),
                depth = if (glass.frost > 0f) 1f else 0f,
                blurRadius = (glass.frost * 36f).dp,
                refractionDetailIntensity = glass.refraction * glass.edgeLight,
            )
            tint(tintColor)
            specularIntensity(glass.highlight)
            specularExponent(8f + glass.thickness * 32f)
            lightPosition(BiasAlignment(lightX, lightY))
            ambientResponse(glass.edgeLight * 0.5f)
            edgeSoftness((0.1f + glass.edgeWidth * 2f).dp)
            edgeShadow(Color.Black.copy(alpha = glass.innerShadow * 0.55f))
            chromaticAberrationStrength(glass.dispersion)
            contrast(if (light) 0.04f else 0.08f)
            whitePoint(if (light) 0.04f else -0.08f)
        }
    }
    val material = when (config.material) {
        NavMaterial.SOLID -> Modifier.background(background)
        NavMaterial.GRADIENT -> Modifier.drawWithCache {
            val gradient = directionalGradient(background, gradientEnd, config.gradientAngle, size.width, size.height)
            onDrawBehind { drawRect(gradient) }
        }
        NavMaterial.TRANSLUCENT -> Modifier.background(tintColor)
        NavMaterial.FROSTED, NavMaterial.LIQUID -> if (liquid) {
            Modifier.hazeGlass(
                input = HazeInput.Backdrop(hazeState),
                style = glassStyle,
                performanceMode = HazePerformanceMode.Default,
            )
        } else {
            Modifier.hazeBlur(
                input = HazeInput.Backdrop(hazeState),
                style = HazeBlurStyle {
                    // Explicitly enable the RenderScript fallback on Android 8–11.
                    blurEnabled(true)
                    blurRadius((glass.frost * 36f).dp)
                    noiseFactor(glass.grain * 0.18f)
                    colorEffects(listOf(HazeColorEffect.tint(tintColor)))
                    fallbackColorEffect(HazeColorEffect.tint(background.copy(alpha = maxOf(0.65f, tintAlpha))))
                },
                performanceMode = HazePerformanceMode.Default,
            )
        }
    }
    val shadowModifier = if (dockedEdge != NavDockedEdge.NONE || glass.shadow <= 0f) {
        Modifier
    } else {
        Modifier.shadow(
            elevation = (glass.shadow * 24f).dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = glass.shadow * 0.35f),
            spotColor = Color.Black.copy(alpha = glass.shadow * 0.55f),
        )
    }
    Box(
        modifier
            .then(shadowModifier)
            .clip(shape)
            .then(material)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                // 光源在 BiasAlignment(cos, sin) 方向，高光/亮边起于光源一侧、暗边落于背光一侧
                val edge = lightGradient(
                    Color.White.copy(alpha = glass.edgeLight * if (light) 0.8f else 0.45f),
                    Color.Black.copy(alpha = glass.innerShadow * 0.4f),
                    glass.lightAngle, size.width, size.height,
                )
                val shine = lightGradient(
                    Color.White.copy(alpha = glass.highlight * if (light) 0.22f else 0.12f),
                    Color.Transparent, glass.lightAngle, size.width, size.height,
                )
                val bottomShade = Brush.verticalGradient(listOf(Color.Transparent,
                    Color.Black.copy(alpha = glass.innerShadow * 0.22f)))
                // hazeBlur 已通过 noiseFactor 画颗粒；仅在 hazeGlass（liquid）路径补静态颗粒，避免磨砂双重叠加
                val random = Random(7319)
                val grains = if (liquid && glass.grain > 0f) List((size.width * size.height / 130f).toInt().coerceIn(24, 1000)) {
                    Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
                } else emptyList()
                val dimensional = config.material == NavMaterial.LIQUID || config.material == NavMaterial.FROSTED
                // 磨砂模式隐藏了「边缘折射范围」，不读取隐藏参数
                val edgeStrokePx = (if (config.material == NavMaterial.LIQUID) 0.4f + glass.edgeWidth * 2f else 1f).dp.toPx()
                val borderStrokePx = config.borderWidthDp.dp.toPx()
                val dockedTopPath = if (dockedEdge == NavDockedEdge.TOP) {
                    dockedTopBorderPath(size.width, size.height, config.cornerDp.dp.toPx(), maxOf(borderStrokePx, edgeStrokePx) / 2f)
                } else null
                onDrawWithContent {
                    drawContent()
                    if (dimensional) {
                        drawRect(shine)
                        drawRect(bottomShade)
                        if (glass.edgeLight > 0f || glass.innerShadow > 0f) {
                            drawExposedContour(dockedEdge, dockedTopPath, outline, edge, edgeStrokePx)
                        }
                        grains.forEachIndexed { index, point ->
                            drawCircle(if (index % 2 == 0) Color.White.copy(alpha = glass.grain * 0.16f)
                            else Color.Black.copy(alpha = glass.grain * 0.12f), 0.45.dp.toPx(), point)
                        }
                    }
                    if (config.borderWidthDp > 0f) {
                        drawExposedContour(dockedEdge, dockedTopPath, outline, border, borderStrokePx)
                    }
                }
            },
    )
}

private fun DrawScope.drawExposedContour(
    dockedEdge: NavDockedEdge,
    dockedTopPath: Path?,
    outline: androidx.compose.ui.graphics.Outline,
    brush: Brush,
    strokePx: Float,
) {
    when (dockedEdge) {
        NavDockedEdge.NONE -> drawOutline(outline, brush, style = Stroke(strokePx))
        NavDockedEdge.TOP -> dockedTopPath?.let { drawPath(it, brush, style = Stroke(strokePx)) }
        NavDockedEdge.START -> drawLine(brush, Offset(strokePx / 2f, 0f), Offset(strokePx / 2f, size.height), strokeWidth = strokePx)
        NavDockedEdge.END -> drawLine(brush, Offset(size.width - strokePx / 2f, 0f), Offset(size.width - strokePx / 2f, size.height), strokeWidth = strokePx)
    }
}

private fun DrawScope.drawExposedContour(
    dockedEdge: NavDockedEdge,
    dockedTopPath: Path?,
    outline: androidx.compose.ui.graphics.Outline,
    color: Color,
    strokePx: Float,
) {
    when (dockedEdge) {
        NavDockedEdge.NONE -> drawOutline(outline, color, style = Stroke(strokePx))
        NavDockedEdge.TOP -> dockedTopPath?.let { drawPath(it, color, style = Stroke(strokePx)) }
        NavDockedEdge.START -> drawLine(color, Offset(strokePx / 2f, 0f), Offset(strokePx / 2f, size.height), strokeWidth = strokePx)
        NavDockedEdge.END -> drawLine(color, Offset(size.width - strokePx / 2f, 0f), Offset(size.width - strokePx / 2f, size.height), strokeWidth = strokePx)
    }
}

private fun dockedTopBorderPath(width: Float, height: Float, cornerPx: Float, inset: Float): Path = Path().apply {
    val r = cornerPx.coerceIn(0f, minOf(width / 2f, height))
    val top = inset.coerceIn(0f, height / 2f)
    if (r <= 0.5f) {
        moveTo(0f, top)
        lineTo(width, top)
    } else {
        val left = inset.coerceIn(0f, r)
        val right = (width - inset).coerceAtLeast(width - r)
        moveTo(left, r)
        arcTo(Rect(left, top, r * 2f - left, r * 2f - top), 180f, 90f, false)
        lineTo(width - r, top)
        arcTo(Rect(width - r * 2f + left, top, right, r * 2f - top), 270f, 90f, false)
    }
}

private fun directionalGradient(start: Color, end: Color, angle: Int, width: Float, height: Float): Brush {
    val radians = Math.toRadians(angle.toDouble())
    val center = Offset(width / 2f, height / 2f)
    val direction = Offset(cos(radians).toFloat() * width / 2f, sin(radians).toFloat() * height / 2f)
    return Brush.linearGradient(listOf(start, end), center - direction, center + direction)
}

/** 与 hazeGlass 的 BiasAlignment(cos, sin) 保持同向：起点在光源一侧，终点在背光一侧 */
private fun lightGradient(fromLight: Color, toShadow: Color, angle: Int, width: Float, height: Float): Brush {
    val radians = Math.toRadians(angle.toDouble())
    val center = Offset(width / 2f, height / 2f)
    val direction = Offset(cos(radians).toFloat() * width / 2f, sin(radians).toFloat() * height / 2f)
    return Brush.linearGradient(listOf(fromLight, toShadow), center + direction, center - direction)
}
