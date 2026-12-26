package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * PeekMorph（壳子扩展）：原地变形的液态玻璃块，不弹窗、和主题界面同一层。
 * 收起时是 collapsed（比如一颗胶囊），open 变 true 时同一块玻璃带回弹地长成 expanded（比如控制面板），
 * 关上时再缩回去；尺寸、圆角都走弹簧，开合瞬间有一下果冻似的挤压回弹。
 *
 *   widget Chrome { menu: false } = Stack(fit: "expand", children: [
 *     ...,
 *     PeekMorph(
 *       open: state.menu,
 *       onDismiss: set state.menu = false,     // 点空白处、系统返回时触发
 *       alignment: "topLeft",                  // topLeft / topCenter / topRight / bottomLeft / bottomCenter / bottomRight
 *       padding: [ 16.0, 8.0, 16.0, 0.0 ],     // 离边距离；safeArea 默认 true，会再加上系统栏
 *       fillWidth: true,                       // 展开后撑满宽度（减去 padding）
 *       radius: 22.0, expandedRadius: 30.0,
 *       blur: 24.0, tintColor: 0xC7FBF7F1, borderColor: 0x8CFFFFFF,
 *       scrimColor: 0x26000000,                // 展开时背后的淡遮罩，0 就不压暗
 *       stiffness: 420.0, damping: 0.72,       // 弹簧：damping 越小越 Q 弹
 *       hideWhenCollapsed: false,              // true：收起时整块隐身（下拉面板）
 *       collapsed: Pill(),
 *       expanded: Panel(),
 *     ),
 *   ]);
 *
 * 自身铺满父级（放在 Stack(fit: "expand") 里），收起时不拦截任何触摸。缩略图 / 检查模式只画 collapsed。
 */
@Composable
internal fun PeekMorph(e: RfwElement, modifier: Modifier) {
    val static = LocalRfwStatic.current || LocalRfwInspector.current != null
    val open = e.bool("open") == true && !static
    val dispatch by rememberUpdatedState(LocalRfwEvents.current)
    val dismissEvent by rememberUpdatedState(e.event("onDismiss"))
    val dismiss: () -> Unit = { dismissEvent?.let(dispatch) }

    val alignName = (e.string("alignment") ?: "topLeft").trim().lowercase()
    val (align, origin) = when (alignName) {
        "topcenter" -> Alignment.TopCenter to TransformOrigin(0.5f, 0f)
        "topright", "topend" -> Alignment.TopEnd to TransformOrigin(1f, 0f)
        "bottomleft", "bottomstart" -> Alignment.BottomStart to TransformOrigin(0f, 1f)
        "bottomcenter" -> Alignment.BottomCenter to TransformOrigin(0.5f, 1f)
        "bottomright", "bottomend" -> Alignment.BottomEnd to TransformOrigin(1f, 1f)
        else -> Alignment.TopStart to TransformOrigin(0f, 0f)
    }
    val top = alignName.startsWith("top")
    val pad = RfwArgs.edgeInsets(e.args["padding"]) ?: REdges.Zero
    val view = if (e.bool("safeArea") != false) LocalRfwViewPadding.current else REdges.Zero
    val radius = (e.double("radius") ?: 22.0).toFloat()
    val expandedRadius = (e.double("expandedRadius") ?: 28.0).toFloat()
    val tint = RfwArgs.color(e.args["tintColor"]) ?: Color(0xC7FFFFFF)
    val expandedTint = RfwArgs.color(e.args["expandedTintColor"]) ?: tint
    val borderColor = RfwArgs.color(e.args["borderColor"]) ?: Color(0x80FFFFFF)
    val blur = (e.double("blur") ?: 24.0).toFloat()
    val expandedBlur = (e.double("expandedBlur") ?: maxOf(blur, 24.0f)).toFloat()
    val collapsedMaterial = rfwGlassMaterialOf(e.string("material"))
    val expandedMaterial = e.string("expandedMaterial")?.let(::rfwGlassMaterialOf) ?: collapsedMaterial
    val refraction = e.double("refraction")?.toFloat()
    val elevation = e.double("elevation")?.toFloat()
    val scrim = RfwArgs.color(e.args["scrimColor"]) ?: Color(0x1F000000)
    val stiffness = (e.double("stiffness") ?: 420.0).toFloat().coerceIn(50f, 3000f)
    val damping = (e.double("damping") ?: 0.72).toFloat().coerceIn(0.2f, 1.5f)
    val fillWidth = e.bool("fillWidth") == true
    // 收起时整块隐身：适合「平时看不见、点某处才长出来」的下拉面板
    val hideWhenCollapsed = e.bool("hideWhenCollapsed") == true
    val collapsed = e.child("collapsed")
    val expanded = e.child("expanded")

    BackHandler(enabled = open && LocalRfwHomeVisible.current) { dismiss() }

    val scrimAlpha by animateFloatAsState(if (open) 1f else 0f, tween(if (open) 240 else 200), label = "morphScrim")
    val corner by animateFloatAsState(
        if (open) expandedRadius else radius,
        spring(dampingRatio = damping, stiffness = stiffness),
        label = "morphCorner",
    )
    val activeTint by animateColorAsState(if (open) expandedTint else tint, tween(240), label = "morphTint")
    val activeBlur by animateFloatAsState(if (open) expandedBlur else blur, tween(240), label = "morphBlur")
    val activeMaterial = if (open) expandedMaterial else collapsedMaterial
    // 果冻：开合瞬间横向鼓一下、纵向压一下，再弹回
    val wobble = remember { Animatable(0f) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (!settled) {
            settled = true
            return@LaunchedEffect
        }
        wobble.snapTo(if (open) 1f else -0.6f)
        wobble.animateTo(0f, spring(dampingRatio = 0.38f, stiffness = Spring.StiffnessMediumLow))
    }

    val chromeAlpha by animateFloatAsState(
        if (open || !hideWhenCollapsed) 1f else 0f,
        tween(if (open) 90 else 260),
        label = "morphChrome",
    )
    val host = LocalRfwPeekHost.current
    val visible = open || !hideWhenCollapsed || chromeAlpha > 0.001f

    Box(modifier.fillMaxSize()) {
        if (scrimAlpha > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha }
                    .background(scrim)
                    .pointerInput(Unit) { detectTapGestures { dismiss() } },
            )
        }
        if (visible) {
            Box(
                Modifier
                    .align(align)
                    .padding(
                        start = (pad.left + view.left).dp,
                        top = (pad.top + if (top) view.top else 0f).dp,
                        end = (pad.right + view.right).dp,
                        bottom = (pad.bottom + if (!top) view.bottom else 0f).dp,
                    )
                    .graphicsLayer {
                        val w = wobble.value
                        scaleX = 1f + 0.035f * w
                        scaleY = 1f - 0.045f * w
                        transformOrigin = origin
                        alpha = chromeAlpha
                    }
                    .rfwGlassSurface(
                        material = activeMaterial,
                        radiusDp = corner,
                        blurSigma = activeBlur,
                        tint = activeTint,
                        borderColor = borderColor,
                        hazeState = host.hazeState,
                        canvasColor = host.canvasColor,
                        static = static,
                        refractionOverride = refraction,
                        elevationDp = elevation,
                    )
                    // 面板上的空白处吃掉点击，别穿到遮罩把自己关了
                    .pointerInput(open) { if (open) detectTapGestures { } },
            ) {
                AnimatedContent(
                    targetState = open,
                    contentAlignment = align,
                    transitionSpec = {
                        val sizeSpring = spring(dampingRatio = damping, stiffness = stiffness, visibilityThreshold = IntSize.VisibilityThreshold)
                        if (targetState) {
                            (fadeIn(tween(220, delayMillis = 70)) + scaleIn(tween(320, delayMillis = 40), initialScale = 0.92f, transformOrigin = origin))
                                .togetherWith(fadeOut(tween(90)))
                                .using(SizeTransform(clip = false) { _, _ -> sizeSpring })
                        } else {
                            fadeIn(tween(200, delayMillis = 90))
                                .togetherWith(fadeOut(tween(110)))
                                .using(SizeTransform(clip = false) { _, _ -> sizeSpring })
                        }
                    },
                    label = "morph",
                ) { expandedNow ->
                    if (expandedNow) {
                        Box(if (fillWidth) Modifier.fillMaxWidth() else Modifier) { RfwNode(expanded) }
                    } else {
                        RfwNode(collapsed)
                    }
                }
            }
        }
    }
}
