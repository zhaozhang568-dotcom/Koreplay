package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlin.math.max

/** 主题事件出口 */
val LocalRfwEvents = staticCompositionLocalOf<(RfwEvent) -> Unit> { {} }

/** IgnorePointer：层叠轮播的可视层不能吃掉手势 */
val LocalRfwIgnorePointer = compositionLocalOf { false }

/** 静态缩略图：不自动轮播、不响应手势、不滚动 */
val LocalRfwStatic = compositionLocalOf { false }

/** 预览检查模式：点到的最深一层元素回调出去（定位源码行） */
val LocalRfwInspector = compositionLocalOf<((RfwElement) -> Unit)?> { null }

/** MediaQuery.padding（逻辑像素）：ListView 没给 padding 时会自动加上这部分 */
val LocalRfwMediaPadding = compositionLocalOf { REdges.Zero }

/** MediaQuery.viewPadding：PeekStickyGrid 用它避让状态栏和导航条 */
val LocalRfwViewPadding = compositionLocalOf { REdges.Zero }

internal typealias Slot = (@Composable () -> Unit)?

internal fun slot(e: RfwElement?): Slot = e?.let { { RfwNode(it) } }

internal fun mainAlignOf(name: String?) = when (name) {
    "end" -> MainAlign.End
    "center" -> MainAlign.Center
    "spaceBetween" -> MainAlign.SpaceBetween
    "spaceAround" -> MainAlign.SpaceAround
    "spaceEvenly" -> MainAlign.SpaceEvenly
    else -> MainAlign.Start
}

internal fun crossAlignOf(name: String?, default: CrossAlign = CrossAlign.Center) = when (name) {
    "start" -> CrossAlign.Start
    "end" -> CrossAlign.End
    "center" -> CrossAlign.Center
    "stretch" -> CrossAlign.Stretch
    "baseline" -> CrossAlign.Baseline
    else -> default
}

/**
 * 元素 → Compose。组件名必须和 PeekPro 的 core.widgets / peek.home 完全一致。
 * 每个分支都只产出一个布局节点，父布局按位置取子节点。
 */
@Composable
fun RfwNode(e: RfwElement?, modifier: Modifier = Modifier) {
    if (e == null) {
        FProxy(modifier, null)
        return
    }
    val inspector = LocalRfwInspector.current
    if (inspector != null && e.line > 0) {
        val current = rememberUpdatedState(inspector)
        RfwNodeContent(e, modifier.pointerInput(e.line, e.type) { detectTapGestures { current.value(e) } })
    } else {
        RfwNodeContent(e, modifier)
    }
}

@Composable
private fun RfwNodeContent(e: RfwElement, modifier: Modifier) {
    when (e.type) {
        "Container" -> RfwContainer(e, modifier)
        "Padding" -> {
            val p = implicit(RfwArgs.edgeInsets(e.args["padding"]) ?: REdges.Zero, e.int("duration"), e.string("curve")) { a, b, t -> a.lerp(b, t) }!!
            FPadding(p, modifier, slot(e.child()))
        }
        "Align" -> {
            val a = implicit(RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center, e.int("duration"), e.string("curve")) { x, y, t -> x.lerp(y, t) }!!
            FAlign(a, e.double("widthFactor")?.toFloat(), e.double("heightFactor")?.toFloat(), modifier, slot(e.child()))
        }
        "Center" -> FAlign(RAlign.Center, e.double("widthFactor")?.toFloat(), e.double("heightFactor")?.toFloat(), modifier, slot(e.child()))
        "SizedBox" -> FConstrained(RBoxConstraints.tightFor(e.double("width")?.toFloat(), e.double("height")?.toFloat()), modifier, slot(e.child()))
        "SizedBoxExpand" -> FConstrained(RBoxConstraints.tightFor(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY), modifier, slot(e.child()))
        "SizedBoxShrink" -> FConstrained(RBoxConstraints.tightFor(0f, 0f), modifier, slot(e.child()))
        "Spacer" -> FConstrained(RBoxConstraints.tightFor(0f, 0f), modifier, null)
        "Expanded", "Flexible" -> FProxy(modifier, slot(e.child()))
        "Positioned" -> FProxy(modifier, slot(e.child()))
        "AspectRatio" -> FAspectRatio((e.double("aspectRatio") ?: 1.0).toFloat(), modifier, slot(e.child()))
        "FractionallySizedBox" -> FFractional(
            RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center,
            e.double("widthFactor")?.toFloat(),
            e.double("heightFactor")?.toFloat(),
            modifier,
            slot(e.child()),
        )
        "FittedBox" -> FFitted(e.string("fit") ?: "contain", RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center, modifier, slot(e.child()))
        "IntrinsicHeight", "IntrinsicWidth", "Directionality", "PeekThemeInspector" -> FProxy(modifier, slot(e.child()))
        "Row", "Column" -> RfwFlex(e, e.type == "Row", modifier)
        "Stack" -> RfwStack(e, modifier)
        "Wrap" -> FWrap(
            horizontal = e.string("direction") != "vertical",
            alignment = mainAlignOf(e.string("alignment")),
            spacing = (e.double("spacing") ?: 0.0).toFloat(),
            runAlignment = mainAlignOf(e.string("runAlignment")),
            runSpacing = (e.double("runSpacing") ?: 0.0).toFloat(),
            crossAlign = crossAlignOf(e.string("crossAxisAlignment"), CrossAlign.Start),
            modifier = modifier,
            children = e.children().map { c -> @Composable { RfwNode(c) } },
        )
        "ListBody" -> RfwListBody(e, modifier)
        "Text" -> RfwText(e, modifier)
        "Icon" -> RfwIconGlyph(
            codePoint = e.long("icon"),
            fontFamily = e.string("fontFamily"),
            size = e.double("size")?.toFloat(),
            color = RfwArgs.color(e.args["color"]),
            modifier = modifier,
        )
        "IconTheme" -> {
            val parent = LocalRfwIconTheme.current
            val theme = RfwIconTheme(
                color = RfwArgs.color(e.args["color"]) ?: parent.color,
                size = e.double("size")?.toFloat() ?: parent.size,
                opacity = e.double("opacity")?.toFloat() ?: parent.opacity,
            )
            CompositionLocalProvider(LocalRfwIconTheme provides theme) { FProxy(modifier, slot(e.child())) }
        }
        "DefaultTextStyle" -> {
            val defaults = RfwTextDefaults(
                style = RfwArgs.textStyle(e.args["style"]) ?: RTextStyle(),
                maxLines = e.int("maxLines"),
                overflow = e.string("overflow") ?: "clip",
                softWrap = e.bool("softWrap") ?: true,
                textAlign = e.string("textAlign"),
            )
            CompositionLocalProvider(LocalRfwText provides defaults) { FProxy(modifier, slot(e.child())) }
        }
        "AnimationDefaults" -> {
            val parent = LocalRfwAnimation.current
            val anim = RfwAnimation(e.int("duration") ?: parent.durationMs, rfwCurve(e.string("curve")) ?: parent.easing)
            CompositionLocalProvider(LocalRfwAnimation provides anim) { FProxy(modifier, slot(e.child())) }
        }
        "ColoredBox" -> FProxy(modifier.background(RfwArgs.color(e.args["color"]) ?: Color.Black), slot(e.child()))
        "ClipRRect" -> {
            val corners = RfwArgs.borderRadius(e.args["borderRadius"]) ?: RCorners.Zero
            val clip = e.string("clipBehavior") != "none"
            FProxy(if (clip) modifier.clip(RfwRRectShape(corners)) else modifier, slot(e.child()))
        }
        "Opacity" -> {
            val o = implicit((e.double("opacity") ?: 0.0).toFloat(), e.int("duration"), e.string("curve"), floatLerp)!!
            FProxy(modifier.graphicsLayer { alpha = o.coerceIn(0f, 1f) }, slot(e.child()))
        }
        "Rotation" -> {
            val turns = implicit((e.double("turns") ?: 0.0).toFloat(), e.int("duration"), e.string("curve"), floatLerp)!!
            val a = RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center
            FProxy(
                modifier.graphicsLayer {
                    rotationZ = turns * 360f
                    transformOrigin = TransformOrigin((a.x + 1f) / 2f, (a.y + 1f) / 2f)
                },
                slot(e.child()),
            )
        }
        "Scale" -> {
            val s = implicit((e.double("scale") ?: 1.0).toFloat(), e.int("duration"), e.string("curve"), floatLerp)!!
            val a = RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center
            FProxy(
                modifier.graphicsLayer {
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin((a.x + 1f) / 2f, (a.y + 1f) / 2f)
                },
                slot(e.child()),
            )
        }
        "GestureDetector" -> RfwGesture(e, modifier)
        "SafeArea" -> {
            val media = LocalRfwMediaPadding.current
            val min = RfwArgs.edgeInsets(e.args["minimum"]) ?: REdges.Zero
            val p = REdges(
                if (e.bool("left") != false) max(media.left, min.left) else min.left,
                if (e.bool("top") != false) max(media.top, min.top) else min.top,
                if (e.bool("right") != false) max(media.right, min.right) else min.right,
                if (e.bool("bottom") != false) max(media.bottom, min.bottom) else min.bottom,
            )
            CompositionLocalProvider(LocalRfwMediaPadding provides REdges.Zero) { FPadding(p, modifier, slot(e.child())) }
        }
        "Placeholder" -> RfwPlaceholder(e, modifier)
        "ListView" -> RfwListView(e, modifier)
        "GridView" -> RfwGridView(e, modifier)
        "SingleChildScrollView" -> RfwSingleChildScrollView(e, modifier)
        "Image" -> RfwCoreImage(e, modifier)
        // peek.home
        "T4Image" -> T4Image(e, modifier)
        "PeekMdbRatings" -> PeekMdbRatings(
            e.int("tmdbId") ?: 0, e.bool("isMovie") == true, RfwArgs.color(e.args["color"]) ?: Color.White, modifier,
            RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center,
        )
        "PeekTrailerSlide" -> PeekTrailerSlide(e, modifier)
        "PeekCarousel" -> PeekCarousel(e, modifier)
        "PeekCarouselScene" -> PeekCarouselScene(e, modifier)
        "PeekGlass" -> PeekGlass(e, modifier)
        "PeekImmersiveScaffold" -> PeekImmersiveScaffold(e, modifier)
        "PeekImmersiveHero" -> PeekImmersiveHero(e, modifier)
        "PeekImmersiveBackdrop" -> PeekImmersiveBackdrop(e, modifier)
        "PeekStickyGrid" -> PeekStickyGrid(e, modifier)
        "PeekDrawer" -> PeekDrawer(e, modifier)
        "PeekMorph" -> PeekMorph(e, modifier)
        else -> RfwUnknown(e, modifier)
    }
}

// ============================================================ Container

private typealias Wrapper = @Composable (Modifier, Slot) -> Unit

/** AnimatedContainer → Container.build 的嵌套顺序逐层还原 */
@Composable
private fun RfwContainer(e: RfwElement, modifier: Modifier) {
    val duration = e.int("duration")
    val curve = e.string("curve")
    val alignment = implicit(RfwArgs.alignment(e.args["alignment"]), duration, curve) { a, b, t -> a.lerp(b, t) }
    val padding = implicit(RfwArgs.edgeInsets(e.args["padding"]), duration, curve) { a, b, t -> a.lerp(b, t) }
    // AnimatedContainer：decoration ?? (color != null ? BoxDecoration(color) : null)
    val rawDecoration = RfwArgs.decoration(e.args["decoration"]) ?: RfwArgs.color(e.args["color"])?.let { RDecoration(color = it) }
    val foreground = RfwArgs.decoration(e.args["foregroundDecoration"])
    val width = e.double("width")?.toFloat()
    val height = e.double("height")?.toFloat()
    var rawConstraints = RfwArgs.boxConstraints(e.args["constraints"])
    if (width != null || height != null) {
        rawConstraints = rawConstraints?.tighten(width, height) ?: RBoxConstraints.tightFor(width, height)
    }
    val constraints = implicit(rawConstraints, duration, curve) { a, b, t -> a.lerp(b, t) }
    val margin = implicit(RfwArgs.edgeInsets(e.args["margin"]), duration, curve) { a, b, t -> a.lerp(b, t) }
    val clip = e.string("clipBehavior")?.takeIf { it != "none" }
    // 纯背景色/渐变/描边颜色过渡时仅在绘制阶段读插值，避免每次切换主题色以 120Hz 重组整棵子树；
    // 只有需要依赖圆角裁剪或动态边框内边距时才走组合阶段插值。
    val decorationState = implicitState(rawDecoration, duration, curve) { a, b, t -> a.lerp(b, t) }
    val needsLayoutDecoration = clip != null || rawDecoration?.border != null
    val layoutDecoration = if (needsLayoutDecoration) decorationState() else rawDecoration
    val child = e.child()

    val layers = ArrayList<Wrapper>(6)
    // 1. 没子节点：LimitedBox(0,0) + ConstrainedBox(expand)；有 alignment：Align
    val innermost: Slot = when {
        child == null && (constraints == null || !constraints.isTight) -> {
            {
                FLimited(0f, 0f) {
                    FConstrained(RBoxConstraints.tightFor(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY), content = null)
                }
            }
        }
        else -> slot(child)
    }
    if (alignment != null && !(child == null && (constraints == null || !constraints.isTight))) {
        layers += { m, c -> FAlign(alignment, modifier = m, content = c) }
    }
    // 2. padding + decoration.padding（边框宽度）
    val decorationPadding = layoutDecoration?.padding?.takeUnless { it.isZero }
    val effectivePadding = when {
        padding != null && decorationPadding != null -> padding + decorationPadding
        else -> padding ?: decorationPadding
    }
    if (effectivePadding != null) layers += { m, c -> FPadding(effectivePadding, m, c) }
    // 3. clip / decoration / foregroundDecoration
    if (clip != null || rawDecoration != null || foreground != null) {
        layers += { m, c ->
            var mod = m
            if (rawDecoration != null) {
                mod = if (needsLayoutDecoration) mod.rfwDecoration(layoutDecoration) else mod.rfwDecoration(decorationState)
            }
            if (clip != null && layoutDecoration != null) {
                mod = mod.clip(if (layoutDecoration.circle) CircleShape else RfwRRectShape(layoutDecoration.corners ?: RCorners.Zero))
            }
            if (foreground != null) mod = mod.rfwDecoration(foreground, foreground = true)
            FProxy(mod, c)
        }
    }
    // 4. constraints（含 width/height）
    if (constraints != null) layers += { m, c -> FConstrained(constraints, m, c) }
    // 5. margin
    if (margin != null) layers += { m, c -> FPadding(margin, m, c) }

    Nest(layers, layers.size - 1, modifier, innermost)
}

@Composable
private fun Nest(layers: List<Wrapper>, index: Int, modifier: Modifier, innermost: Slot) {
    if (index < 0) {
        if (innermost == null) FProxy(modifier, null) else FProxy(modifier, innermost)
        return
    }
    val inner: Slot = if (index == 0) innermost else { { Nest(layers, index - 1, Modifier, innermost) } }
    layers[index](modifier, inner)
}

// ============================================================ Flex / Stack

@Composable
private fun RfwFlex(e: RfwElement, horizontal: Boolean, modifier: Modifier) {
    val children = e.children()
    val flexes = children.map { c ->
        when (c.type) {
            "Expanded" -> FlexInfo(c.int("flex") ?: 1, tight = true)
            "Spacer" -> FlexInfo(c.int("flex") ?: 1, tight = true)
            "Flexible" -> FlexInfo(c.int("flex") ?: 1, tight = c.string("fit") == "tight")
            else -> null
        }
    }
    val reverse = if (horizontal) e.string("textDirection") == "rtl" else e.string("verticalDirection") == "up"
    FFlex(
        horizontal = horizontal,
        mainAlign = mainAlignOf(e.string("mainAxisAlignment")),
        mainMax = e.string("mainAxisSize") != "min",
        crossAlign = crossAlignOf(e.string("crossAxisAlignment")),
        reverse = reverse,
        flexes = flexes,
        modifier = modifier,
        children = children.map { c -> @Composable { RfwNode(c) } },
    )
}

@Composable
private fun RfwStack(e: RfwElement, modifier: Modifier) {
    val children = e.children()
    val positions = children.map { c ->
        if (c.type != "Positioned") null
        else PosInfo(
            left = (c.double("start") ?: c.double("left"))?.toFloat(),
            top = c.double("top")?.toFloat(),
            right = (c.double("end") ?: c.double("right"))?.toFloat(),
            bottom = c.double("bottom")?.toFloat(),
            width = c.double("width")?.toFloat(),
            height = c.double("height")?.toFloat(),
        )
    }
    val haze = LocalRfwPeekHost.current.hazeState
    val insideSource = LocalRfwInsideHazeSource.current
    val static = LocalRfwStatic.current
    val hasBackdropGlass = remember(children) { children.map(::containsBackdropGlass) }
    val lastGlassIndex = hasBackdropGlass.indexOfLast { it }
    FStack(
        alignment = RfwArgs.alignment(e.args["alignment"]) ?: RAlign.TopLeft,
        fit = e.string("fit") ?: "loose",
        clip = e.string("clipBehavior") != "none",
        positions = positions,
        modifier = modifier,
        children = children.mapIndexed { i, c ->
            // 仅对玻璃浮层之下的非玻璃同级节点挂 hazeSource，满足 Haze 2.0 禁止采样祖先源的约束
            val asHazeSource = !static && haze != null && !insideSource && i < lastGlassIndex && !hasBackdropGlass[i]
            @Composable {
                if (asHazeSource && haze != null) {
                    CompositionLocalProvider(LocalRfwInsideHazeSource provides true) {
                        RfwNode(c, Modifier.hazeSource(haze, zIndex = i.toFloat()))
                    }
                } else {
                    RfwNode(c)
                }
            }
        },
    )
}

/** RenderListBody：交叉轴撑满，主轴依次排开 */
@Composable
private fun RfwListBody(e: RfwElement, modifier: Modifier) {
    val vertical = e.string("mainAxis") != "horizontal"
    val reverse = e.bool("reverse") == true
    val children = e.children()
    Layout(contents = children.map { c -> @Composable { RfwNode(c) } }, modifier = modifier) { groups, c ->
        val ps = groups.mapNotNull { g ->
            g.firstOrNull()?.measure(if (vertical) fc(c.maxWidth.takeIf { it != INF } ?: 0, c.maxWidth, 0, INF) else fc(0, INF, c.maxHeight.takeIf { it != INF } ?: 0, c.maxHeight))
        }
        val main = ps.sumOf { if (vertical) it.height else it.width }
        val w = if (vertical) c.constrainW(INF) else c.constrainW(main)
        val h = if (vertical) c.constrainH(main) else c.constrainH(INF)
        layout(w, h) {
            var pos = 0
            val ordered = if (reverse) ps.reversed() else ps
            ordered.forEach { p ->
                if (vertical) p.place(0, pos) else p.place(pos, 0)
                pos += if (vertical) p.height else p.width
            }
        }
    }
}

// ============================================================ 手势

/** 这两个事件是「接口」入口：主题没给它写长按时，壳子补一个长按 = 强制刷新接口 */
private val API_ENTRY_EVENTS = setOf("showApiConfigPicker", "showNativeAppBar")

private fun apiLongPress(tap: RfwEvent?): RfwEvent? = when {
    tap == null -> null
    tap.name in API_ENTRY_EVENTS -> RfwEvent("refreshApi", emptyMap())
    tap.name == RfwRuntime.BATCH -> {
        val list = tap.arguments["events"] as? List<*>
        // 事件数组（比如先收起面板再换接口）：把换接口那一步换成刷新接口，其余照旧
        if (list != null && list.any { (it as? RfwEvent)?.name in API_ENTRY_EVENTS }) {
            RfwEvent(RfwRuntime.BATCH, mapOf("events" to list.map { ev ->
                if ((ev as? RfwEvent)?.name in API_ENTRY_EVENTS) RfwEvent("refreshApi", emptyMap()) else ev
            }))
        } else null
    }
    else -> null
}

/**
 * TV DIY 首页焦点注册表：主题卡片常被全屏 Stack 包裹，系统几何焦点搜索
 * 从源胶囊往下找不到横幅/卡片（边界互相重叠）。把每个可点元素按中心点
 * 登记，方向键显式找该方向最近的候选并请求焦点；没有候选时放行给系统
 * （回顶栏页签、懒列表滚动加载）。
 */
internal object RfwTvFocus {
    private val entries = mutableMapOf<FocusRequester, Rect>()

    fun register(requester: FocusRequester, rect: Rect) {
        if (rect.width > 0f && rect.height > 0f) entries[requester] = rect
    }

    fun unregister(requester: FocusRequester) {
        entries.remove(requester)
    }

    fun move(from: FocusRequester, key: Key): Boolean {
        val cur = entries[from] ?: return false
        var best: FocusRequester? = null
        var bestScore = Float.MAX_VALUE
        for ((requester, rect) in entries) {
            if (requester === from) continue
            val dx = rect.center.x - cur.center.x
            val dy = rect.center.y - cur.center.y
            val score = when (key) {
                Key.DirectionDown -> if (dy > 8f) dy * 3f + kotlin.math.abs(dx) else continue
                Key.DirectionUp -> if (dy < -8f) -dy * 3f + kotlin.math.abs(dx) else continue
                Key.DirectionRight -> if (dx > 8f) dx * 3f + kotlin.math.abs(dy) else continue
                Key.DirectionLeft -> if (dx < -8f) -dx * 3f + kotlin.math.abs(dy) else continue
                else -> return false
            }
            if (score < bestScore) {
                bestScore = score
                best = requester
            }
        }
        val target = best ?: return false
        return runCatching { target.requestFocus() }.getOrDefault(false)
    }
}

@Composable
private fun RfwGesture(e: RfwElement, modifier: Modifier) {
    val ignore = LocalRfwIgnorePointer.current || LocalRfwInspector.current != null || LocalRfwStatic.current
    val dispatch = rememberUpdatedState(LocalRfwEvents.current)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val onTap = e.event("onTap")
    val explicitLong = e.event("onLongPress")
    val autoLong = if (explicitLong == null) apiLongPress(onTap) else null
    val onLong = explicitLong ?: autoLong
    val onDouble = e.event("onDoubleTap")
    val tap = rememberUpdatedState(onTap)
    val long = rememberUpdatedState(onLong)
    val dbl = rememberUpdatedState(onDouble)
    // TV 大屏作业：主题里每个可点元素都是遥控焦点，确认=点击，菜单键=长按，聚焦描边
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    var tvFocused by remember { mutableStateOf(false) }
    val tvFocusRequester = remember { FocusRequester() }
    DisposableEffect(tvFocusRequester) {
        onDispose { RfwTvFocus.unregister(tvFocusRequester) }
    }
    val tvModifier = if (!isTv || ignore || (onTap == null && onLong == null)) Modifier
    else Modifier
        .focusRequester(tvFocusRequester)
        .onGloballyPositioned { RfwTvFocus.register(tvFocusRequester, it.boundsInRoot()) }
        .onFocusChanged { tvFocused = it.isFocused }
        .then(if (tvFocused) Modifier.border(3.dp, Color(0xFF4FA7FF), RoundedCornerShape(12.dp)) else Modifier)
        .focusable()
        .onPreviewKeyEvent { event ->
            if (!tvFocused || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                    tap.value?.let(dispatch.value); true
                }
                Key.Menu -> {
                    long.value?.let(dispatch.value); true
                }
                Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight ->
                    RfwTvFocus.move(tvFocusRequester, event.key)
                else -> false
            }
        }
    val gestureModifier = if (ignore || (onTap == null && onLong == null && onDouble == null)) modifier
    else modifier.then(tvModifier).pointerInput(onTap != null, onLong != null, onDouble != null) {
        detectTapGestures(
            onTap = if (onTap != null) { _: Offset -> tap.value?.let(dispatch.value) } else null,
            onLongPress = if (onLong != null) { _: Offset ->
                if (autoLong != null) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                long.value?.let(dispatch.value)
            } else null,
            onDoubleTap = if (onDouble != null) { _: Offset -> dbl.value?.let(dispatch.value) } else null,
        )
    }
    FProxy(gestureModifier, slot(e.child()))
}

// ============================================================ 兜底

@Composable
private fun RfwPlaceholder(e: RfwElement, modifier: Modifier) {
    val color = RfwArgs.color(e.args["color"]) ?: Color(0xFF455A64)
    val stroke = (e.double("strokeWidth") ?: 2.0).toFloat()
    val fw = (e.double("placeholderWidth") ?: 400.0).toFloat()
    val fh = (e.double("placeholderHeight") ?: 400.0).toFloat()
    FLimited(
        fw, fh,
        modifier.drawBehind {
            val s = stroke * density
            drawRect(color, style = Stroke(s))
            drawLine(color, Offset.Zero, Offset(size.width, size.height), s)
            drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), s)
        },
    ) { FConstrained(RBoxConstraints.tightFor(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY), content = null) }
}

/** 主题用了宿主没有的组件：画一条红色提示，主题作者一眼能看出是组件名写错了 */
@Composable
private fun RfwUnknown(e: RfwElement, modifier: Modifier) {
    FProxy(modifier.background(Color(0xCCB00020))) {
        BasicText(
            text = "未知组件 ${e.type}",
            style = TextStyle(color = Color.White, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}
