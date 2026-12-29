package com.github.tvbox.osc.mobile.ui.home.rfw

import android.graphics.BlurMaskFilter
import android.graphics.Paint as NativePaint
import android.graphics.Path as NativePath
import android.graphics.RectF
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/*
 * BoxDecoration 的绘制，对齐 Flutter `_BoxDecorationPainter.paint`：
 *   阴影 → 背景（gradient 优先于 color）→ 边框（strokeAlign inside）
 *
 * 阴影：Flutter 的 BoxShadow 是 MaskFilter.blur(normal, sigma)，sigma = blurRadius × 0.57735 + 0.5，
 * 而且是在逻辑像素坐标系里算、再整体乘 devicePixelRatio。Android 的 BlurMaskFilter 收的是“半径”，
 * 内部按同一个公式转 sigma，但是在物理像素上转。这里反解出等效半径，两边模糊程度完全一致。
 */

/** Flutter 逻辑像素的 blurRadius → Android BlurMaskFilter 物理像素半径 */
internal fun androidBlurRadius(blurRadius: Float, density: Float): Float {
    if (blurRadius <= 0f) return 0f
    val sigmaPx = (blurRadius * 0.57735f + 0.5f) * density
    return ((sigmaPx - 0.5f) / 0.57735f).coerceAtLeast(0.01f)
}

/** Flutter sigma（逻辑像素）→ RenderEffect/Modifier.blur 用的半径（dp） */
internal fun blurRadiusDpForSigma(sigma: Float, density: Float): Float {
    if (sigma <= 0f) return 0f
    val sigmaPx = sigma * density
    return ((sigmaPx - 0.5f) / 0.57735f).coerceAtLeast(0f) / density
}

internal fun RCorners.toRoundRect(rect: Rect, density: Float): RoundRect {
    fun cr(r: RRadius) = CornerRadius(r.x * density, r.y * density)
    // RRect 在半径和超过边长时按比例缩小（Flutter 和 Skia 一致）
    return RoundRect(rect, cr(topLeft), cr(topRight), cr(bottomRight), cr(bottomLeft)).scaledToFit()
}

private fun RoundRect.scaledToFit(): RoundRect {
    val w = width
    val h = height
    var scale = 1f
    fun check(sum: Float, limit: Float) {
        if (sum > 0f && sum > limit) scale = min(scale, limit / sum)
    }
    check(topLeftCornerRadius.x + topRightCornerRadius.x, w)
    check(bottomLeftCornerRadius.x + bottomRightCornerRadius.x, w)
    check(topLeftCornerRadius.y + bottomLeftCornerRadius.y, h)
    check(topRightCornerRadius.y + bottomRightCornerRadius.y, h)
    if (scale >= 1f) return this
    fun s(c: CornerRadius) = CornerRadius(c.x * scale, c.y * scale)
    return RoundRect(left, top, right, bottom, s(topLeftCornerRadius), s(topRightCornerRadius), s(bottomRightCornerRadius), s(bottomLeftCornerRadius))
}

private fun RoundRect.toNativePath(): NativePath = NativePath().apply {
    addRoundRect(
        RectF(left, top, right, bottom),
        floatArrayOf(
            topLeftCornerRadius.x, topLeftCornerRadius.y,
            topRightCornerRadius.x, topRightCornerRadius.y,
            bottomRightCornerRadius.x, bottomRightCornerRadius.y,
            bottomLeftCornerRadius.x, bottomLeftCornerRadius.y,
        ),
        NativePath.Direction.CW,
    )
}

private fun RoundRect.inflate(d: Float): RoundRect =
    RoundRect(left - d, top - d, right + d, bottom + d, topLeftCornerRadius, topRightCornerRadius, bottomRightCornerRadius, bottomLeftCornerRadius)

private fun RoundRect.shift(dx: Float, dy: Float): RoundRect =
    RoundRect(left + dx, top + dy, right + dx, bottom + dy, topLeftCornerRadius, topRightCornerRadius, bottomRightCornerRadius, bottomLeftCornerRadius)

/** RRect.deflate：半径也一起减 */
private fun RoundRect.deflateWithRadii(l: Float, t: Float, r: Float, b: Float): RoundRect {
    fun c(cr: CornerRadius, dx: Float, dy: Float) = CornerRadius((cr.x - dx).coerceAtLeast(0f), (cr.y - dy).coerceAtLeast(0f))
    return RoundRect(
        left + l, top + t, right - r, bottom - b,
        c(topLeftCornerRadius, l, t), c(topRightCornerRadius, r, t),
        c(bottomRightCornerRadius, r, b), c(bottomLeftCornerRadius, l, b),
    )
}

private fun RTile.toCompose(): TileMode = when (this) {
    RTile.Clamp -> TileMode.Clamp
    RTile.Repeated -> TileMode.Repeated
    RTile.Mirror -> TileMode.Mirror
    RTile.Decal -> TileMode.Decal
}

/** Gradient.createShader(rect) */
internal fun RGradient.toBrush(rect: Rect): Brush {
    val stops = stops?.takeIf { it.size == colors.size }
    val pairs: Array<Pair<Float, Color>> = if (stops != null) {
        Array(colors.size) { stops[it] to colors[it] }
    } else if (colors.size == 1) {
        arrayOf(0f to colors[0], 1f to colors[0])
    } else {
        Array(colors.size) { (it.toFloat() / (colors.size - 1)) to colors[it] }
    }
    fun within(a: RAlign) = Offset(
        rect.left + rect.width / 2f + a.x * rect.width / 2f,
        rect.top + rect.height / 2f + a.y * rect.height / 2f,
    )
    return when (this) {
        is RGradient.Linear -> Brush.linearGradient(*pairs, start = within(begin), end = within(end), tileMode = tile.toCompose())
        is RGradient.Radial -> Brush.radialGradient(
            *pairs,
            center = within(center),
            radius = (radius * min(rect.width, rect.height)).coerceAtLeast(0.01f),
            tileMode = tile.toCompose(),
        )
        is RGradient.Sweep -> {
            // SweepGradient 的 startAngle/endAngle：把 stops 映射到 [start, end] 区间
            val full = (2 * Math.PI).toFloat()
            val mapped = if (startAngle != 0f || endAngle != full) {
                pairs.map { (s, c) -> ((startAngle + s * (endAngle - startAngle)) / full).coerceIn(0f, 1f) to c }.toTypedArray()
            } else pairs
            Brush.sweepGradient(*mapped, center = within(center))
        }
    }
}

/** 按 BoxDecoration 画背景层（阴影 + 底色/渐变 + 边框） */
internal fun DrawScope.paintDecoration(dec: RDecoration) {
    val d = density
    val rect = Rect(Offset.Zero, size)
    val corners = dec.corners?.takeUnless { it.isZero }
    val rrect: RoundRect? = if (!dec.circle && corners != null) corners.toRoundRect(rect, d) else null

    // 阴影
    if (dec.shadows.isNotEmpty()) {
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            dec.shadows.forEach { s ->
                if (s.color.alpha == 0f) return@forEach
                val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                    color = s.color.toArgb()
                    val r = androidBlurRadius(s.blurRadius, d)
                    if (r > 0f) maskFilter = BlurMaskFilter(r, BlurMaskFilter.Blur.NORMAL)
                }
                val dx = s.dx * d
                val dy = s.dy * d
                val spread = s.spreadRadius * d
                when {
                    dec.circle -> {
                        val cx = rect.center.x + dx
                        val cy = rect.center.y + dy
                        native.drawCircle(cx, cy, rect.minDimension / 2f + spread, paint)
                    }
                    rrect != null -> native.drawPath(rrect.shift(dx, dy).inflate(spread).toNativePath(), paint)
                    else -> native.drawRect(rect.left + dx - spread, rect.top + dy - spread, rect.right + dx + spread, rect.bottom + dy + spread, paint)
                }
            }
        }
    }

    // 背景：gradient 存在时 color 不生效
    val gradient = dec.gradient
    val color = dec.color
    if (gradient != null || color != null) {
        val brush = gradient?.toBrush(rect)
        when {
            dec.circle -> {
                val r = rect.minDimension / 2f
                if (brush != null) drawCircle(brush, r, rect.center) else drawCircle(color!!, r, rect.center)
            }
            rrect != null -> {
                val path = Path().apply { addRoundRect(rrect) }
                if (brush != null) drawPath(path, brush) else drawPath(path, color!!)
            }
            else -> if (brush != null) drawRect(brush) else drawRect(color!!)
        }
    }

    // 边框
    val border = dec.border
    if (border != null) paintBorder(border, rect, rrect, dec.circle)
}

private fun DrawScope.paintBorder(border: RBorder, rect: Rect, rrect: RoundRect?, circle: Boolean) {
    val d = density
    if (border.isUniform) {
        val side = border.top
        if (!side.visible || side.width <= 0f || side.color.alpha == 0f) return
        val w = side.width * d
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply { color = side.color.toArgb() }
            when {
                circle -> {
                    paint.style = NativePaint.Style.STROKE
                    paint.strokeWidth = w
                    native.drawCircle(rect.center.x, rect.center.y, rect.minDimension / 2f - w / 2f, paint)
                }
                rrect != null -> {
                    // drawDRRect(outer, inner)
                    val outer = rrect.toNativePath()
                    val inner = rrect.deflateWithRadii(w, w, w, w).toNativePath()
                    outer.op(inner, NativePath.Op.DIFFERENCE)
                    native.drawPath(outer, paint)
                }
                else -> {
                    paint.style = NativePaint.Style.STROKE
                    paint.strokeWidth = w
                    native.drawRect(rect.left + w / 2f, rect.top + w / 2f, rect.right - w / 2f, rect.bottom - w / 2f, paint)
                }
            }
        }
        return
    }
    // 非统一边框：逐边画梯形（paintBorder 的做法）
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val l = border.left.effectiveWidth * d
        val t = border.top.effectiveWidth * d
        val r = border.right.effectiveWidth * d
        val b = border.bottom.effectiveWidth * d
        val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG)
        fun side(s: RSide, path: NativePath.() -> Unit) {
            if (!s.visible || s.width <= 0f || s.color.alpha == 0f) return
            paint.color = s.color.toArgb()
            native.drawPath(NativePath().apply(path).apply { close() }, paint)
        }
        side(border.top) {
            moveTo(rect.left, rect.top); lineTo(rect.right, rect.top)
            lineTo(rect.right - r, rect.top + t); lineTo(rect.left + l, rect.top + t)
        }
        side(border.right) {
            moveTo(rect.right, rect.top); lineTo(rect.right, rect.bottom)
            lineTo(rect.right - r, rect.bottom - b); lineTo(rect.right - r, rect.top + t)
        }
        side(border.bottom) {
            moveTo(rect.right, rect.bottom); lineTo(rect.left, rect.bottom)
            lineTo(rect.left + l, rect.bottom - b); lineTo(rect.right - r, rect.bottom - b)
        }
        side(border.left) {
            moveTo(rect.left, rect.bottom); lineTo(rect.left, rect.top)
            lineTo(rect.left + l, rect.top + t); lineTo(rect.left + l, rect.bottom - b)
        }
    }
}

internal fun Modifier.rfwDecoration(dec: RDecoration?, foreground: Boolean = false): Modifier {
    if (dec == null) return this
    return if (foreground) drawWithContent { drawContent(); paintDecoration(dec) }
    else drawBehind { paintDecoration(dec) }
}

/** 绘制阶段读取动画装饰，颜色/渐变过渡期间零重组 */
internal fun Modifier.rfwDecoration(provider: () -> RDecoration?, foreground: Boolean = false): Modifier {
    return if (foreground) drawWithContent {
        drawContent()
        provider()?.let { paintDecoration(it) }
    } else drawBehind {
        provider()?.let { paintDecoration(it) }
    }
}

/** ClipRRect 用的形状，支持椭圆角 */
internal class RfwRRectShape(private val corners: RCorners) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rr = corners.toRoundRect(Rect(Offset.Zero, size), density.density)
        return Outline.Rounded(rr)
    }

    override fun equals(other: Any?): Boolean = other is RfwRRectShape && other.corners == corners
    override fun hashCode(): Int = corners.hashCode()
}
