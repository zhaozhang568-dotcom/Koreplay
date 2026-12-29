package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import kotlin.math.pow

/**
 * rfw 的核心组件大多是 Animated 版本（AnimatedContainer / AnimatedOpacity / AnimatedAlign …），
 * 参数变化时按 AnimationDefaults 给的时长和曲线补间，默认 200ms + fastOutSlowIn。
 * 选中分类时胶囊颜色的渐变就来自这里。
 */
data class RfwAnimation(val durationMs: Int, val easing: Easing)

val DefaultRfwAnimation = RfwAnimation(200, CubicBezierEasing(0.4f, 0f, 0.2f, 1f))

val LocalRfwAnimation = compositionLocalOf { DefaultRfwAnimation }

/** Flutter Curves 名称 → Compose Easing（三次贝塞尔与 Flutter 源码参数一致） */
fun rfwCurve(name: String?): Easing? = when (name) {
    null -> null
    "linear" -> LinearEasing
    "decelerate" -> Easing { t -> 1f - (1f - t).pow(2) }
    "fastLinearToSlowEaseIn" -> CubicBezierEasing(0.18f, 1.0f, 0.04f, 1.0f)
    "ease" -> CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f)
    "easeIn" -> CubicBezierEasing(0.42f, 0.0f, 1.0f, 1.0f)
    "easeInToLinear" -> CubicBezierEasing(0.67f, 0.03f, 0.65f, 0.09f)
    "easeInSine" -> CubicBezierEasing(0.47f, 0.0f, 0.745f, 0.715f)
    "easeInQuad" -> CubicBezierEasing(0.55f, 0.085f, 0.68f, 0.53f)
    "easeInCubic" -> CubicBezierEasing(0.55f, 0.055f, 0.675f, 0.19f)
    "easeInQuart" -> CubicBezierEasing(0.895f, 0.03f, 0.685f, 0.22f)
    "easeInQuint" -> CubicBezierEasing(0.755f, 0.05f, 0.855f, 0.06f)
    "easeInExpo" -> CubicBezierEasing(0.95f, 0.05f, 0.795f, 0.035f)
    "easeInCirc" -> CubicBezierEasing(0.6f, 0.04f, 0.98f, 0.335f)
    "easeInBack" -> CubicBezierEasing(0.6f, -0.28f, 0.735f, 0.045f)
    "easeOut" -> CubicBezierEasing(0.0f, 0.0f, 0.58f, 1.0f)
    "linearToEaseOut" -> CubicBezierEasing(0.35f, 0.91f, 0.33f, 0.97f)
    "easeOutSine" -> CubicBezierEasing(0.39f, 0.575f, 0.565f, 1.0f)
    "easeOutQuad" -> CubicBezierEasing(0.25f, 0.46f, 0.45f, 0.94f)
    "easeOutCubic" -> CubicBezierEasing(0.215f, 0.61f, 0.355f, 1.0f)
    "easeOutQuart" -> CubicBezierEasing(0.165f, 0.84f, 0.44f, 1.0f)
    "easeOutQuint" -> CubicBezierEasing(0.23f, 1.0f, 0.32f, 1.0f)
    "easeOutExpo" -> CubicBezierEasing(0.19f, 1.0f, 0.22f, 1.0f)
    "easeOutCirc" -> CubicBezierEasing(0.075f, 0.82f, 0.165f, 1.0f)
    "easeOutBack" -> CubicBezierEasing(0.175f, 0.885f, 0.32f, 1.275f)
    "easeInOut" -> CubicBezierEasing(0.42f, 0.0f, 0.58f, 1.0f)
    "easeInOutSine" -> CubicBezierEasing(0.445f, 0.05f, 0.55f, 0.95f)
    "easeInOutQuad" -> CubicBezierEasing(0.455f, 0.03f, 0.515f, 0.955f)
    "easeInOutCubic" -> CubicBezierEasing(0.645f, 0.045f, 0.355f, 1.0f)
    "easeInOutCubicEmphasized" -> CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    "easeInOutQuart" -> CubicBezierEasing(0.77f, 0.0f, 0.175f, 1.0f)
    "easeInOutQuint" -> CubicBezierEasing(0.86f, 0.0f, 0.07f, 1.0f)
    "easeInOutExpo" -> CubicBezierEasing(1.0f, 0.0f, 0.0f, 1.0f)
    "easeInOutCirc" -> CubicBezierEasing(0.785f, 0.135f, 0.15f, 0.86f)
    "easeInOutBack" -> CubicBezierEasing(0.68f, -0.55f, 0.265f, 1.55f)
    "fastOutSlowIn" -> CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f)
    "slowMiddle" -> CubicBezierEasing(0.15f, 0.85f, 0.85f, 0.15f)
    else -> null
}

private class Implicit<T>(initial: T) {
    var from: T = initial
    var to: T = initial
    /** 目标刚变、补间还没启动的那一帧：继续显示起点，避免闪到终值 */
    var pending = false
    val progress = Animatable(1f)
}

/**
 * ImplicitlyAnimatedWidget 的通用版：目标值变了就从“当前插值”补间到新值。
 * 和 Flutter 一样，null ↔ 非 null 的切换直接跳变，不做动画。
 */
@Composable
internal fun <T : Any> implicit(target: T?, durationMs: Int?, easingName: String?, lerp: (T, T, Float) -> T): T? {
    return implicitState(target, durationMs, easingName, lerp).invoke()
}

/**
 * 与 [implicit] 相同的补间状态，但返回一个 lambda，调用方可在绘制阶段（drawBehind / graphicsLayer）
 * 读取当前插值，避免每次颜色/渐变过渡在组合阶段以 120Hz 重组整棵子树。
 */
@Composable
internal fun <T : Any> implicitState(target: T?, durationMs: Int?, easingName: String?, lerp: (T, T, Float) -> T): () -> T? {
    val defaults = LocalRfwAnimation.current
    val duration = durationMs ?: defaults.durationMs
    val easing = rfwCurve(easingName) ?: defaults.easing
    val holder = remember { Implicit<T?>(target) }
    if (target == null || holder.to == null) {
        holder.from = target
        holder.to = target
        holder.pending = false
    } else if (holder.to != target) {
        val t = holder.progress.value
        val current = if (t >= 1f) holder.to!! else lerp(holder.from!!, holder.to!!, easing.transform(t))
        holder.from = current
        holder.to = target
        holder.pending = duration > 0
    }
    LaunchedEffect(target, duration) {
        if (holder.from != null && holder.to != null && holder.from != holder.to && duration > 0) {
            holder.progress.snapTo(0f)
            holder.pending = false
            holder.progress.animateTo(1f, tween(duration, easing = LinearEasing))
        } else {
            holder.pending = false
            holder.progress.snapTo(1f)
        }
    }
    return remember(holder, easing, lerp) {
        {
            val from = holder.from
            val to = holder.to
            when {
                to == null || from == null -> to
                holder.pending -> from
                from == to -> to
                else -> {
                    val t = holder.progress.value
                    if (t >= 1f) to else lerp(from, to, easing.transform(t))
                }
            }
        }
    }
}

internal val floatLerp: (Float, Float, Float) -> Float = { a, b, t -> lerpF(a, b, t) }
