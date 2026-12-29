@file:OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)

package com.github.tvbox.osc.mobile.ui.home.rfw

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.ChromaticAberrationMode
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.RefractionProfile
import dev.chrisbanes.haze.glass.SurfaceProfile
import dev.chrisbanes.haze.glass.hazeGlass

/**
 * 防止在同一个 [HazeState] 下嵌套 [dev.chrisbanes.haze.hazeSource]：
 * 外层兄弟已经作为取样源时，内层节点不再重复挂源，避免多层离屏录屏和状态冲突。
 */
internal val LocalRfwInsideHazeSource = compositionLocalOf { false }

internal enum class RfwGlassMaterial {
    /** 经典毛玻璃：真实实时高斯模糊 + 细描边 */
    Blur,

    /** 液态玻璃面板：折射 + 边缘弯折 + 柔和高光 + 细腻磨砂（适合展开的控制面板、下拉筛选） */
    Liquid,

    /** 晶透液态玻璃：高透光学边缘折射 + 轻色散 + 双点焦散高光描边（适合悬浮在海报上的胶囊与圆钮） */
    Clear,

    /** 轻量焦散玻璃面：不采样背景 Haze，只画通透玻璃光泽与双点高光边（适合滚动列表内的轻量胶囊） */
    Surface,
}

internal fun rfwGlassMaterialOf(name: String?): RfwGlassMaterial = when (name?.trim()?.lowercase()) {
    "liquid" -> RfwGlassMaterial.Liquid
    "clear" -> RfwGlassMaterial.Clear
    "surface" -> RfwGlassMaterial.Surface
    else -> RfwGlassMaterial.Blur
}

/**
 * 判断元素子树里是否包含需要向同级背景取样的玻璃节点。
 * RfwStack 据此只给玻璃层之前的非玻璃兄弟挂 hazeSource，避免祖先 hazeSource 被 Haze 过滤掉导致完全无模糊。
 */
internal fun containsBackdropGlass(e: RfwElement): Boolean {
    when (e.type) {
        "PeekGlass" -> {
            val mat = rfwGlassMaterialOf(e.string("material"))
            val blur = e.double("blur") ?: 18.0
            if (mat != RfwGlassMaterial.Surface && (blur > 0.0 || mat == RfwGlassMaterial.Liquid || mat == RfwGlassMaterial.Clear)) {
                return true
            }
        }
        "PeekMorph" -> {
            val mat = rfwGlassMaterialOf(e.string("material"))
            val expandedMat = e.string("expandedMaterial")?.let(::rfwGlassMaterialOf) ?: mat
            val blur = e.double("blur") ?: 24.0
            val expandedBlur = e.double("expandedBlur") ?: blur
            val needsBackdrop = (mat != RfwGlassMaterial.Surface && (blur > 0.0 || mat == RfwGlassMaterial.Liquid || mat == RfwGlassMaterial.Clear)) ||
                (expandedMat != RfwGlassMaterial.Surface && (expandedBlur > 0.0 || expandedMat == RfwGlassMaterial.Liquid || expandedMat == RfwGlassMaterial.Clear))
            if (needsBackdrop) return true
        }
    }
    return e.args.values.any { value ->
        when (value) {
            is RfwElement -> containsBackdropGlass(value)
            is List<*> -> value.any { it is RfwElement && containsBackdropGlass(it) }
            else -> false
        }
    }
}

/**
 * RFW 统一玻璃质感渲染层（供 PeekGlass / PeekMorph 共用）：
 * - Android 13+（API 33）在 Clear / Liquid 模式下启用 Haze 2.0.1 的 AGSL 光学折射着色器，
 *   支持边缘折射弯折、色散、菲涅尔边缘增亮、环境亮度响应与明暗对比护眼；
 * - Android 8–12（API 26–32）自动回落到 hazeBlur（含 RenderEffect / RenderScript 真磨砂），
 *   并叠加凸面顶光与双点对角焦散高光描边，确保每个系统版本都有立体真实的玻璃厚度；
 * - 静态缩略图或无 HazeState 环境时绘制分层半透玻璃面与焦散高光边，零额外离屏开销。
 */
@Composable
internal fun Modifier.rfwGlassSurface(
    material: RfwGlassMaterial,
    radiusDp: Float,
    blurSigma: Float,
    tint: Color,
    borderColor: Color,
    hazeState: HazeState?,
    canvasColor: Color,
    static: Boolean = false,
    refractionOverride: Float? = null,
    elevationDp: Float? = null,
): Modifier {
    val density = LocalDensity.current.density
    val shape = remember(radiusDp) { RoundedCornerShape(radiusDp.coerceAtLeast(0f).dp) }
    val light = tint.luminance() > 0.45f && (tint.alpha > 0.35f || (canvasColor != Color.Unspecified && canvasColor.luminance() > 0.45f))
    val optical = material == RfwGlassMaterial.Clear || material == RfwGlassMaterial.Liquid
    val dimensional = optical || material == RfwGlassMaterial.Surface
    val backdropSource = hazeState?.takeIf { !static && material != RfwGlassMaterial.Surface }
    val useRefraction = backdropSource != null && optical && Build.VERSION.SDK_INT >= 33
    val effectiveBlurDp = when (material) {
        RfwGlassMaterial.Clear -> (if (blurSigma > 0f) blurRadiusDpForSigma(blurSigma, density) else 14f).coerceIn(6f, 22f)
        RfwGlassMaterial.Liquid -> (if (blurSigma > 0f) blurRadiusDpForSigma(blurSigma, density) else 24f).coerceIn(14f, 36f)
        RfwGlassMaterial.Blur -> blurRadiusDpForSigma(blurSigma, density).coerceIn(0f, 44f)
        RfwGlassMaterial.Surface -> 0f
    }
    val refraction = (refractionOverride ?: if (material == RfwGlassMaterial.Clear) 0.68f else 0.62f).coerceIn(0f, 1f)
    val shadowDp = (elevationDp ?: when (material) {
        RfwGlassMaterial.Clear -> 6f
        RfwGlassMaterial.Liquid -> 18f
        RfwGlassMaterial.Surface -> 0f
        RfwGlassMaterial.Blur -> 0f
    }).coerceAtLeast(0f)
    // 晶透悬浮玻璃背后是满幅海报，使用恒定兜底底色避免每次轮播动态取色都重建 AGSL 着色器导致掉帧。
    val effectiveCanvas = if (material == RfwGlassMaterial.Clear && !light) Color(0xFF14181D) else canvasColor

    val glassStyle = if (useRefraction) {
        remember(material, shape, tint, effectiveCanvas, light, effectiveBlurDp, refraction) {
            val base = if (material == RfwGlassMaterial.Clear) GlassStyle.clear else GlassStyle.regular
            base.then {
                shape(shape)
                if (effectiveCanvas != Color.Unspecified) backgroundColor(effectiveCanvas)
                tint(tint)
                optics(
                    refractionStrength = refraction,
                    refractionHeightFraction = if (material == RfwGlassMaterial.Clear) 0.30f else 0.28f,
                    refractionDisplacement = if (material == RfwGlassMaterial.Clear) 14.dp else 20.dp,
                    refractionProfile = RefractionProfile.Edge(if (material == RfwGlassMaterial.Clear) 9.dp else 16.dp),
                    depth = if (material == RfwGlassMaterial.Clear) 0.78f else 1f,
                    blurRadius = effectiveBlurDp.dp,
                    refractionDetailIntensity = if (material == RfwGlassMaterial.Clear) 0.48f else 0.42f,
                )
                surfaceProfile(if (material == RfwGlassMaterial.Clear) SurfaceProfile.Lip else SurfaceProfile.Squircle)
                specularIntensity(if (material == RfwGlassMaterial.Clear) (if (light) 0.56f else 0.52f) else (if (light) 0.44f else 0.48f))
                specularExponent(if (material == RfwGlassMaterial.Clear) 22f else 18f)
                fresnelExponent(if (material == RfwGlassMaterial.Clear) 2.8f else 2.8f)
                lightPosition(BiasAlignment(-0.72f, -0.78f))
                ambientResponse(if (material == RfwGlassMaterial.Clear) 0.28f else 0.22f)
                edgeSoftness(if (material == RfwGlassMaterial.Clear) 0.8.dp else 1.dp)
                edgeShadow(Color.Black.copy(alpha = if (material == RfwGlassMaterial.Clear) 0.05f else if (light) 0.08f else 0.16f))
                chromaticAberrationStrength(if (material == RfwGlassMaterial.Clear) 0.10f else 0.11f)
                chromaticAberrationMode(ChromaticAberrationMode.Simple)
                contrast(if (light) 0.04f else if (material == RfwGlassMaterial.Clear) 0.04f else 0.08f)
                whitePoint(if (light) 0.03f else if (material == RfwGlassMaterial.Clear) 0.06f else -0.08f)
                chromaMultiplier(if (material == RfwGlassMaterial.Clear) 1.16f else 1.10f)
            }
        }
    } else null

    val backdropModifier = when {
        backdropSource != null && glassStyle != null -> Modifier.hazeGlass(
            input = HazeInput.Backdrop(backdropSource),
            style = glassStyle,
            performanceMode = HazePerformanceMode.Default,
        )
        backdropSource != null && effectiveBlurDp > 0f -> {
            // Android 8–12 没有 AGSL 折射，启用真磨砂并微调底色确保亮海报上依然清晰可读
            val fallbackTint = if (material == RfwGlassMaterial.Clear) {
                tint.copy(alpha = (tint.alpha + 0.04f).coerceAtMost(0.32f))
            } else if (optical) {
                tint.copy(alpha = (tint.alpha + 0.10f).coerceAtMost(0.88f))
            } else tint
            val blurStyle = remember(effectiveBlurDp, fallbackTint, effectiveCanvas, optical) {
                HazeBlurStyle {
                    blurEnabled(true)
                    blurRadius(effectiveBlurDp.dp)
                    if (optical) noiseFactor(0.025f)
                    if (effectiveCanvas != Color.Unspecified) backgroundColor(effectiveCanvas)
                    colorEffects(listOf(HazeColorEffect.tint(fallbackTint)))
                    fallbackColorEffect(HazeColorEffect.tint(fallbackTint.copy(alpha = maxOf(0.45f, fallbackTint.alpha))))
                }
            }
            Modifier.hazeBlur(
                input = HazeInput.Backdrop(backdropSource),
                style = blurStyle,
                performanceMode = HazePerformanceMode.Default,
            )
        }
        else -> Modifier.background(tint)
    }

    val shadowMod = if (shadowDp > 0f) {
        Modifier.shadow(
            elevation = shadowDp.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (material == RfwGlassMaterial.Clear) 0.14f else if (light) 0.16f else 0.34f),
            spotColor = Color.Black.copy(alpha = if (material == RfwGlassMaterial.Clear) 0.22f else if (light) 0.22f else 0.48f),
        )
    } else Modifier

    return this
        .then(shadowMod)
        .clip(shape)
        .then(backdropModifier)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            // clip(shape) 会裁掉描边外侧一半，因此用 1.4dp / 1.6dp / 2.0dp 居中描边换出内侧精准的晶锐细边线
            val strokePx = (when {
                material == RfwGlassMaterial.Clear || material == RfwGlassMaterial.Surface -> 1.4.dp
                dimensional -> 1.6.dp
                else -> 2.0.dp
            }).toPx()
            val innerContrastPx = 0.7.dp.toPx()

            // 凸面玻璃内部柔光：顶部迎光轻亮、底部柔和回光（Clear / Surface 模式不加黑底压暗，保持清透空气感）
            val surfaceSheen = if (dimensional) {
                val topGlow = when (material) {
                    RfwGlassMaterial.Clear -> if (light) 0.32f else 0.14f
                    RfwGlassMaterial.Liquid -> if (light) 0.26f else 0.11f
                    RfwGlassMaterial.Surface -> if (light) 0.22f else 0.10f
                    RfwGlassMaterial.Blur -> 0f
                }
                val bottomGlow = when (material) {
                    RfwGlassMaterial.Clear -> if (light) 0.10f else 0.06f
                    RfwGlassMaterial.Liquid -> if (light) 0.08f else 0.04f
                    RfwGlassMaterial.Surface -> if (light) 0.08f else 0.05f
                    RfwGlassMaterial.Blur -> 0f
                }
                val bottomShade = when (material) {
                    RfwGlassMaterial.Clear, RfwGlassMaterial.Surface -> 0f
                    else -> if (light) 0.04f else 0.12f
                }
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = topGlow),
                    0.34f to Color.Transparent,
                    0.76f to Color.Transparent,
                    0.94f to Color.White.copy(alpha = bottomGlow),
                    1f to Color.Black.copy(alpha = bottomShade),
                )
            } else null

            // 双点对角焦散高光描边：全周保持连续晶锐亮线，左上入射与右下出射略强
            val rimBrush = if (dimensional) {
                val topRim = when (material) {
                    RfwGlassMaterial.Clear -> if (light) 0.88f else 0.78f
                    RfwGlassMaterial.Liquid -> if (light) 0.72f else 0.46f
                    RfwGlassMaterial.Surface -> if (light) 0.68f else 0.56f
                    RfwGlassMaterial.Blur -> 0f
                }
                val midRim = when (material) {
                    RfwGlassMaterial.Clear -> if (light) 0.26f else 0.24f
                    RfwGlassMaterial.Liquid -> if (light) 0.14f else 0.08f
                    RfwGlassMaterial.Surface -> if (light) 0.18f else 0.20f
                    RfwGlassMaterial.Blur -> 0f
                }
                val bottomRim = when (material) {
                    RfwGlassMaterial.Clear -> if (light) 0.56f else 0.52f
                    RfwGlassMaterial.Liquid -> if (light) 0.42f else 0.26f
                    RfwGlassMaterial.Surface -> if (light) 0.36f else 0.36f
                    RfwGlassMaterial.Blur -> 0f
                }
                val sideTint = if (borderColor.alpha > 0f) {
                    borderColor.copy(
                        alpha = if (material == RfwGlassMaterial.Clear || material == RfwGlassMaterial.Surface) {
                            (borderColor.alpha * 0.65f).coerceIn(0.24f, 0.48f)
                        } else (borderColor.alpha * 0.45f).coerceIn(0.08f, 0.36f),
                    )
                } else Color.White.copy(alpha = 0.24f)
                Brush.linearGradient(
                    0.00f to Color.White.copy(alpha = topRim),
                    0.26f to sideTint,
                    0.50f to Color.White.copy(alpha = midRim),
                    0.76f to sideTint,
                    1.00f to Color.White.copy(alpha = bottomRim),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height),
                )
            } else null

            val contrastRim = if (material == RfwGlassMaterial.Liquid && !light) Color.Black.copy(alpha = 0.14f) else Color.Transparent

            onDrawWithContent {
                if (surfaceSheen != null) drawRect(surfaceSheen)
                drawContent()
                if (contrastRim.alpha > 0f) {
                    drawOutline(outline, contrastRim, style = Stroke(width = strokePx + innerContrastPx))
                }
                if (rimBrush != null) {
                    drawOutline(outline, rimBrush, style = Stroke(width = strokePx))
                } else if (borderColor.alpha > 0f) {
                    drawOutline(outline, borderColor, style = Stroke(width = strokePx))
                }
            }
        }
}
