package com.github.tvbox.osc.mobile.ui.home.rfw

import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.layout.layoutId
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerDefaults
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.compose.rememberConstraintsSizeResolver
import coil3.ImageLoader
import coil3.SingletonImageLoader
import androidx.compose.ui.graphics.painter.Painter
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * peek.home 宿主组件，逐个对照 PeekPro 的 peek_custom_home.dart：
 * T4Image / PeekCarousel / PeekGlass / PeekImmersiveScaffold / PeekImmersiveHero /
 * PeekImmersiveBackdrop（PeekStickyGrid 在 RfwScroll.kt）。
 */

/** 宿主动作：轮播点开、轮播翻页同步取色、主题色占位 */
data class RfwPeekHost(
    val onOpenRecommend: (Int) -> Unit = {},
    val onImmersivePage: (Int) -> Unit = {},
    /** surfaceContainerHigh，T4Image 的加载占位色 */
    val placeholderColor: Color = Color(0xFFECE6F0),
    val onSurfaceVariant: Color = Color(0xFF49454F),
    /** PeekGlass 的背景模糊来源；为空时只画着色和描边 */
    val hazeState: HazeState? = null,
    /** 画布底色：Haze 采样边缘或透明区时的兜底底色 */
    val canvasColor: Color = Color.Unspecified,
    val homeVisible: Boolean = true,
    val allowTrailerPreview: Boolean = false,
)

val LocalRfwPeekHost = compositionLocalOf { RfwPeekHost() }

private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1.0f)

// ============================================================ T4Image

internal fun boxFitOf(name: String?): ContentScale? = when (name?.trim()?.lowercase()) {
    "contain" -> ContentScale.Fit
    "cover" -> ContentScale.Crop
    "fill" -> ContentScale.FillBounds
    "fitwidth", "fit_width" -> ContentScale.FillWidth
    "fitheight", "fit_height" -> ContentScale.FillHeight
    "none" -> ContentScale.None
    "scaledown", "scale_down" -> ContentScale.Inside
    else -> null
}

/** _peekAlignmentFromSource：只认这五个名字 */
internal fun peekAlignmentOf(name: String?): RAlign? = when (name?.trim()?.lowercase()) {
    "topcenter", "top_center" -> RAlign.TopCenter
    "center" -> RAlign.Center
    "bottomcenter", "bottom_center" -> RAlign.BottomCenter
    "centerleft", "center_left" -> RAlign.CenterLeft
    "centerright", "center_right" -> RAlign.CenterRight
    else -> null
}

@Composable
internal fun T4Image(e: RfwElement, modifier: Modifier, imageLoader: ImageLoader? = null) {
    // 扩展参数（壳子独有，PeekPro 没有）：
    //   fadeBottom  底部多高比例渐隐成透明（0~1），大图融进下面的沉浸背景色
    //   fadeLeft    左侧多宽比例渐隐（0~1），fadeLeftMin 是最左边保留的不透明度
    //   drift       缓慢推拉（Ken Burns），缩略图/静态渲染时不动
    //   blur        高斯模糊（sigma，逻辑像素），做氛围底图用；按小尺寸解码，Android 12 以下靠低分辨率放大的柔化效果
    //   parallax    轮播深景视差比例（0~0.9，如 0.5）：海报在裁剪窗内反向抵消一半位移，与前景 1:1 标题 logo 拉开镜面纵深
    //   dropShadow  透明 PNG 标题 logo 轮廓柔阴影，无需压暗海报即可在亮画面上保持镜面贴字般的锐利可读性
    val fadeBottom = (e.double("fadeBottom") ?: 0.0).toFloat().coerceIn(0f, 1f)
    val fadeLeft = (e.double("fadeLeft") ?: 0.0).toFloat().coerceIn(0f, 1f)
    val fadeLeftMin = (e.double("fadeLeftMin") ?: 0.0).toFloat().coerceIn(0f, 1f)
    val smoothBottom = e.string("fadeBottomCurve") == "smooth"
    val driftRequested = e.bool("drift") == true
    // 慢推拉只在停稳的当前页上跑：相邻页（已组合但在屏外）不再每帧离屏重绘
    val drift = driftRequested && !LocalRfwStatic.current && LocalRfwPageActive.current
    val blur = (e.double("blur") ?: 0.0).toFloat().coerceIn(0f, 80f)
    val parallax = (e.double("parallax") ?: 0.0).toFloat().coerceIn(0f, 0.9f)
    val dropShadow = e.bool("dropShadow") == true
    val pageOffset = if (parallax > 0f && !LocalRfwStatic.current) LocalRfwCarouselPageOffset.current else null
    val parallaxMod = if (pageOffset != null) {
        Modifier.graphicsLayer {
            translationX = -pageOffset() * size.width * parallax
        }
    } else Modifier
    // 外层修饰链按静态参数决定，避免 LocalRfwPageActive 翻转时整棵节点卸载重建。
    val outer = if (fadeBottom > 0f || fadeLeft > 0f || driftRequested || parallax > 0f) {
        modifier.clipToBounds().edgeFade(fadeBottom, fadeLeft, fadeLeftMin, smoothBottom)
    } else modifier
    if (e.bool("trailerPreview") == true) {
        Box(outer.clipToBounds(), propagateMinConstraints = true) {
            Box(Modifier.matchParentSize().then(parallaxMod), propagateMinConstraints = true) {
                T4PosterImage(e, Modifier, blur, drift, dropShadow, imageLoader)
                RfwPosterPreview(Modifier.matchParentSize())
            }
        }
    } else if (pageOffset != null) {
        Box(outer, propagateMinConstraints = true) {
            T4PosterImage(e, Modifier.matchParentSize().then(parallaxMod), blur, drift, dropShadow, imageLoader)
        }
    } else {
        T4PosterImage(e, outer, blur, drift, dropShadow, imageLoader)
    }
}

@Composable
private fun T4PosterImage(
    e: RfwElement,
    modifier: Modifier,
    blur: Float,
    drift: Boolean,
    dropShadow: Boolean,
    imageLoader: ImageLoader?,
) {
    T4ImageView(
        rawUrl = e.string("url") ?: "",
        fit = boxFitOf(e.string("fit")) ?: ContentScale.Crop,
        fitIsContain = e.string("fit")?.trim()?.lowercase() == "contain",
        alignment = peekAlignmentOf(e.string("alignment")) ?: RAlign.Center,
        placeholderColor = RfwArgs.color(e.args["placeholderColor"]),
        modifier = modifier,
        blurSigma = blur,
        // 模糊底图不需要细节：小尺寸解码省内存，低版本系统放大后自然就是柔的
        sampleSizePx = if (blur > 0f) 96 else null,
        contentModifier = if (drift) driftModifier() else Modifier,
        useOldImageOnUrlChange = e.bool("useOldImageOnUrlChange") == true,
        dropShadow = dropShadow,
        imageLoader = imageLoader,
    )
}

/** 用 DstIn 蒙版把边缘擦成透明：缓入曲线，过渡比线性渐变柔和，看不出分界 */
private fun Modifier.edgeFade(bottom: Float, left: Float, leftMin: Float, smoothBottom: Boolean = false): Modifier {
    if (bottom <= 0f && left <= 0f) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (bottom > 0f) {
                val s = 1f - bottom
                drawRect(
                    if (smoothBottom) Brush.verticalGradient(
                        // 平滑曲线在起止处斜率为零，短距离融合也不会留下突然发亮的横带。
                        *Array(18) { index ->
                            if (index == 0) 0f to Color.Black else {
                                val t = (index - 1) / 16f
                                (s + bottom * t) to Color.Black.copy(alpha = 1f - t * t * (3f - 2f * t))
                            }
                        },
                    ) else Brush.verticalGradient(
                        0f to Color.Black,
                        s to Color.Black,
                        (s + bottom * 0.35f) to Color.Black.copy(alpha = 0.78f),
                        (s + bottom * 0.70f) to Color.Black.copy(alpha = 0.32f),
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (left > 0f) {
                val floor = leftMin
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = floor),
                        (left * 0.45f) to Color.Black.copy(alpha = floor + (1f - floor) * 0.30f),
                        (left * 0.80f) to Color.Black.copy(alpha = floor + (1f - floor) * 0.78f),
                        left to Color.Black,
                        1f to Color.Black,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}

/** 16 秒一个来回、放大 6% 的慢推拉；只在绘制阶段读值，不触发重组 */
@Composable
private fun driftModifier(): Modifier {
    val transition = rememberInfiniteTransition(label = "drift")
    val scale = transition.animateFloat(
        1f, 1.06f,
        infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
        label = "driftScale",
    )
    return Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/**
 * _PeekT4Image：SizedBox.expand + CachedNetworkImage。
 * 占位色默认 surfaceContainerHigh；placeholderColor 为全透明、或 contain 且没给占位色时不画底色。
 * 加载完 140ms 淡入，失败显示 broken_image 图标，地址为空显示 movie 图标。
 */
@Composable
internal fun T4ImageView(
    rawUrl: String,
    fit: ContentScale,
    fitIsContain: Boolean,
    alignment: RAlign,
    placeholderColor: Color?,
    modifier: Modifier = Modifier,
    blurSigma: Float = 0f,
    sampleSizePx: Int? = null,
    contentModifier: Modifier = Modifier,
    useOldImageOnUrlChange: Boolean = false,
    dropShadow: Boolean = false,
    imageLoader: ImageLoader? = null,
) {
    val host = LocalRfwPeekHost.current
    val transparent = placeholderColor == Color.Transparent || (placeholderColor == null && fitIsContain)
    val bg = if (transparent) null else (placeholderColor ?: host.placeholderColor)
    val url = rawUrl.trim()
    FConstrained(RBoxConstraints.tightFor(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY), modifier) {
        if (url.startsWith("rfwdemo:")) {
            DemoPoster(url.removePrefix("rfwdemo:").toIntOrNull() ?: 0)
            return@FConstrained
        }
        if (RfwSkeleton.isPlaceholderPic(url)) {
            // 骨架：主题自己的占位色，呼吸明暗；不画图标。透明占位（logo 一类）什么都不画
            val pulse = RfwSkeleton.LocalPulse.current
            Box(
                Modifier.then(
                    if (bg == null) Modifier else Modifier
                        .graphicsLayer {
                            val p = pulse?.value ?: 1f
                            alpha = 0.55f + 0.45f * p
                        }
                        .background(bg),
                ),
            )
            return@FConstrained
        }
        if (url.isEmpty() || url.startsWith("assets/")) {
            Box(Modifier.then(if (bg != null) Modifier.background(bg) else Modifier), contentAlignment = Alignment.Center) {
                if (bg != null) {
                    RfwIconGlyph(if (url.isEmpty()) 0xf1f5 else 0xeeff, "MaterialIcons", 24f, host.onSurfaceVariant)
                }
            }
            return@FConstrained
        }
        // 高清源按真实显示像素解码；模糊氛围图仍保留显式的小尺寸取样。
        val sizeResolver = rememberConstraintsSizeResolver()
        val baseRequest = rememberPicModelFade(url, sampleSizePx, crossfadeMs = 140)
        val request = remember(baseRequest, sizeResolver, sampleSizePx) {
            if (sampleSizePx == null) baseRequest?.newBuilder()?.size(sizeResolver)?.build() else baseRequest
        }
        // Keep only the latest successful image, never the AsyncImagePainter whose state changes
        // to Loading/Error when a replacement URL is requested.
        var lastSuccessfulPainter by remember(useOldImageOnUrlChange) { mutableStateOf<Painter?>(null) }
        val painter = rememberAsyncImagePainter(
            model = request,
            imageLoader = imageLoader ?: SingletonImageLoader.get(LocalContext.current),
            transform = { next ->
                val previous = lastSuccessfulPainter.takeIf { useOldImageOnUrlChange }
                when {
                    previous != null && next is AsyncImagePainter.State.Loading -> next.copy(painter = previous)
                    previous != null && next is AsyncImagePainter.State.Error -> next.copy(painter = previous)
                    else -> next
                }
            },
            onState = { next ->
                if (useOldImageOnUrlChange && next is AsyncImagePainter.State.Success) {
                    lastSuccessfulPainter = next.painter
                }
            },
            contentScale = fit,
        )
        val state by painter.state.collectAsState()
        val align = BiasAlignment(alignment.x, alignment.y)
        val blurMod = if (blurSigma > 0f && Build.VERSION.SDK_INT >= 31) {
            Modifier.blur(blurRadiusDpForSigma(blurSigma, LocalDensity.current.density).dp)
        } else Modifier
        Box(Modifier.then(if (bg != null) Modifier.background(bg) else Modifier)) {
            if (dropShadow) {
                if (Build.VERSION.SDK_INT >= 31) {
                    val shadowTint = remember { ColorFilter.tint(Color.Black.copy(alpha = 0.54f), BlendMode.SrcIn) }
                    androidx.compose.foundation.Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = fit,
                        alignment = align,
                        colorFilter = shadowTint,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationY = 2.dp.toPx() }
                            .blur(4.5.dp, BlurredEdgeTreatment.Unbounded)
                            .then(contentModifier),
                    )
                } else {
                    val softTint = remember { ColorFilter.tint(Color.Black.copy(alpha = 0.24f), BlendMode.SrcIn) }
                    androidx.compose.foundation.Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = fit,
                        alignment = align,
                        colorFilter = softTint,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationY = 1.5.dp.toPx() }
                            .then(contentModifier),
                    )
                    androidx.compose.foundation.Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = fit,
                        alignment = align,
                        colorFilter = softTint,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationY = 3.dp.toPx() }
                            .then(contentModifier),
                    )
                }
            }
            androidx.compose.foundation.Image(
                painter = painter,
                contentDescription = null,
                contentScale = fit,
                alignment = align,
                modifier = Modifier.fillMaxSize().then(sizeResolver).then(contentModifier).then(blurMod),
            )
            if (state is AsyncImagePainter.State.Error && bg != null && lastSuccessfulPainter == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    RfwIconGlyph(0xeeff, "MaterialIcons", 24f, host.onSurfaceVariant)
                }
            }
        }
    }
}

// ============================================================ PeekGlass

/**
 * _PeekGlass：真实玻璃容器。
 * - 默认 material: "blur"（经典实时磨砂 + 1px 描边）；
 * - material: "clear" / "liquid"（Android 13+ 走 Haze AGSL 光学折射 + 色散 + 菲涅尔高光 + 双点焦散描边，
 *   低版本自动退化为真磨砂 + 凸面顶光与双点焦散描边）；
 * - material: "surface"（不采样 Haze，仅绘制通透玻璃质感面与双点焦散描边，适合列表行内胶囊）。
 */
@Composable
internal fun PeekGlass(e: RfwElement, modifier: Modifier) {
    val blur = (e.double("blur") ?: 18.0).toFloat()
    val radius = (e.double("radius") ?: 18.0).toFloat()
    val tint = RfwArgs.color(e.args["tintColor"]) ?: Color(0x55FFFFFF)
    val borderColor = RfwArgs.color(e.args["borderColor"]) ?: Color(0x66FFFFFF)
    val material = rfwGlassMaterialOf(e.string("material"))
    val refraction = e.double("refraction")?.toFloat()
    val elevation = e.double("elevation")?.toFloat()
    val host = LocalRfwPeekHost.current
    val glassModifier = modifier.rfwGlassSurface(
        material = material,
        radiusDp = radius,
        blurSigma = blur,
        tint = tint,
        borderColor = borderColor,
        hazeState = host.hazeState,
        canvasColor = host.canvasColor,
        static = LocalRfwStatic.current,
        refractionOverride = refraction,
        elevationDp = elevation,
    )
    // DecoratedBox 不加 padding（和 Container 不同），子节点贴边
    FProxy(glassModifier, slot(e.child()))
}

// ============================================================ Immersive

@Composable
private fun animatedColor(target: Color) = animateColorAsState(target, tween(700, easing = EaseOutCubic), label = "immersive").value

private fun Modifier.verticalGradient(colors: List<Color>, stops: List<Float>): Modifier = drawBehind {
    drawRect(Brush.verticalGradient(*Array(colors.size) { stops[it] to colors[it] }))
}

@Composable
internal fun PeekImmersiveScaffold(e: RfwElement, modifier: Modifier) {
    val imageUrl = e.string("imageUrl") ?: ""
    val primary = animatedColor(RfwArgs.color(e.args["primaryColor"]) ?: Color(0xFF263238))
    val secondary = animatedColor(RfwArgs.color(e.args["secondaryColor"]) ?: Color(0xFF182126))
    val background = animatedColor(RfwArgs.color(e.args["backgroundColor"]) ?: Color(0xFF080C0F))
    FStack(
        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null, null), modifier = modifier,
        children = listOf(
            {
                if (imageUrl.isBlank()) FProxy(Modifier.background(background), null)
                else T4ImageView(imageUrl, ContentScale.Crop, false, RAlign.Center, null)
            },
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.18f), secondary.copy(alpha = 0.26f), background.copy(alpha = 0.68f), background.copy(alpha = 0.96f)),
                        listOf(0f, 0.36f, 0.70f, 1f),
                    ),
                    null,
                )
            },
            { RfwNode(e.child()) },
        ),
    )
}

@Composable
internal fun PeekImmersiveHero(e: RfwElement, modifier: Modifier) {
    val imageUrl = e.string("imageUrl") ?: ""
    val primary = animatedColor(RfwArgs.color(e.args["primaryColor"]) ?: Color(0xFF263238))
    val secondary = animatedColor(RfwArgs.color(e.args["secondaryColor"]) ?: Color(0xFF182126))
    val background = animatedColor(RfwArgs.color(e.args["backgroundColor"]) ?: Color(0xFF080C0F))
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val baseFit = e.string("fit")
    val fitName = if (landscape) (e.string("landscapeFit")?.takeIf { boxFitOf(it) != null } ?: baseFit)
    else (e.string("portraitFit")?.takeIf { boxFitOf(it) != null } ?: baseFit)
    val fit = boxFitOf(fitName) ?: ContentScale.Fit
    val alignment = if (landscape) (peekAlignmentOf(e.string("landscapeAlignment")) ?: RAlign.Center)
    else (peekAlignmentOf(e.string("portraitAlignment")) ?: RAlign.TopCenter)
    val fitIsContain = (fitName ?: "contain").trim().lowercase() == "contain"
    FStack(
        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null, null, null), modifier = modifier,
        children = listOf(
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.14f), secondary.copy(alpha = 0.10f), background.copy(alpha = 0.04f)),
                        listOf(0f, 0.56f, 1f),
                    ),
                    null,
                )
            },
            {
                if (imageUrl.isBlank()) {
                    FProxy(Modifier.background(background), null)
                } else {
                    FStack(
                        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null),
                        children = listOf(
                            { T4ImageView(imageUrl, ContentScale.Crop, false, RAlign.Center, null, Modifier.alpha(0.98f)) },
                            { T4ImageView(imageUrl, fit, fitIsContain, alignment, null) },
                        ),
                    )
                }
            },
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(Color.Transparent, secondary.copy(alpha = 0.04f), background.copy(alpha = 0.20f), background.copy(alpha = 0.06f)),
                        listOf(0f, 0.50f, 0.84f, 1f),
                    ),
                    null,
                )
            },
            { RfwNode(e.child()) },
        ),
    )
}

@Composable
internal fun PeekImmersiveBackdrop(e: RfwElement, modifier: Modifier) {
    val imageUrl = e.string("imageUrl") ?: ""
    val primary = animatedColor(RfwArgs.color(e.args["primaryColor"]) ?: Color(0xFF263238))
    val secondary = animatedColor(RfwArgs.color(e.args["secondaryColor"]) ?: Color(0xFF182126))
    val background = animatedColor(RfwArgs.color(e.args["backgroundColor"]) ?: Color(0xFF080C0F))
    FStack(
        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null, null), modifier = modifier,
        children = listOf(
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.94f), secondary.copy(alpha = 0.88f), background),
                        listOf(0f, 0.36f, 1f),
                    ),
                    null,
                )
            },
            {
                if (imageUrl.isBlank()) {
                    FProxy(Modifier.background(background), null)
                } else {
                    // ClipRect + ImageFiltered(blur 34) + Opacity 0.18；低版本没有 RenderEffect，用小图放大当模糊
                    val lowRes = if (Build.VERSION.SDK_INT >= 31) null else 48
                    T4ImageView(
                        imageUrl, ContentScale.Crop, false, RAlign.Center, null,
                        Modifier.alpha(0.18f),
                        blurSigma = 34f,
                        sampleSizePx = lowRes,
                    )
                }
            },
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.12f), secondary.copy(alpha = 0.22f), background.copy(alpha = 0.55f), background.copy(alpha = 0.96f)),
                        listOf(0f, 0.30f, 0.64f, 1f),
                    ),
                    null,
                )
            },
        ),
    )
}

// ============================================================ PeekCarousel

private const val VIRTUAL_BASE = 1_000_000

/**
 * _PeekHomeCarousel：无限循环 PageView（虚拟页从 1,000,000 对齐起步），
 * standard 样式页间 AnimatedPadding(水平 5，非当前页上下各 8)，
 * stack 样式在不可见的 PageView 上叠一层按 page 偏移计算的缩放/旋转/透明卡片。
 */
/** 轮播里这一页是不是停稳的当前页：不是的话大图的慢推拉停下，省掉相邻页每帧的离屏重绘 */
val LocalRfwPageActive = compositionLocalOf { true }

/** 轮播当前页相对视口的偏移（0 = 正中，-1 = 完全向左滑出，+1 = 在右侧待命），仅在 graphicsLayer 绘制阶段读取，零重组 */
internal val LocalRfwCarouselPageOffset = compositionLocalOf<(() -> Float)?> { null }

@Composable
internal fun PeekCarousel(e: RfwElement, modifier: Modifier) {
    val children = e.children()
    val count = children.size
    val autoPlay = e.bool("autoPlay") ?: true
    val style = e.string("style") ?: "standard"
    val showIndicators = e.bool("showIndicators") ?: true
    val indicatorAlignment = e.string("indicatorAlignment") ?: "end"
    val interval = (e.int("interval") ?: 4500).toLong()
    val fraction = (e.double("viewportFraction") ?: 0.94).toFloat().coerceIn(0.05f, 1f)
    val activeColor = RfwArgs.color(e.args["activeColor"]) ?: Color.White
    val inactiveColor = RfwArgs.color(e.args["inactiveColor"]) ?: Color(0x66FFFFFF)
    val stackScale = (e.double("stackScale") ?: 0.84).toFloat()
    val stackOpacity = (e.double("stackOpacity") ?: 0.56).toFloat()
    val stackOffset = (e.double("stackOffset") ?: 0.18).toFloat()
    val stackRotation = (e.double("stackRotation") ?: 0.025).toFloat()
    val syncPalette = e.bool("syncImmersivePalette") == true
    // 扩展：指示器离边距离（start/end 对齐时生效）和离底距离，默认与 PeekPro 一致
    val indicatorInset = (e.double("indicatorInset") ?: 24.0).toFloat()
    val indicatorBottom = (e.double("indicatorBottom") ?: 14.0).toFloat()
    val bleed = style == "bleed"
    val plainSlide = style == "slide"
    val parallaxSlide = style == "parallax"
    val host = LocalRfwPeekHost.current
    val onImmersive = rememberUpdatedState(host.onImmersivePage)
    val onOpen = rememberUpdatedState(host.onOpenRecommend)

    if (count == 0) {
        FConstrained(RBoxConstraints.tightFor(0f, 0f), modifier, null)
        return
    }
    val virtual = count > 1
    val initial = if (virtual) VIRTUAL_BASE - (VIRTUAL_BASE % count) else 0
    val scene = LocalRfwCarouselScene.current?.takeIf { it.count == count }
    val ownPager = rememberPagerState(initialPage = initial) { if (virtual) Int.MAX_VALUE else 1 }
    val pager = scene?.pager ?: ownPager
    fun actual(page: Int): Int = ((page % count) + count) % count
    val static = LocalRfwStatic.current

    // 通栏：手指拖动时离开的那页几乎跟手（走 80%），自动翻页时保持镜头感（走 30% 并淡出）。
    // 停稳时它已经完全透明，切换系数不会有任何跳动。
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var userSwipe by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) userSwipe = true }
    LaunchedEffect(pager) {
        snapshotFlow { !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) < 0.001f }
            .collect { idle -> if (idle) userSwipe = false }
    }

    // 拖动过程中不重算主题树以保 120Hz 跟手；松手进入吸附或自动翻页时立刻同步动态取色，
    // 让底色与吸附动画并行过渡，比等停稳再变快一倍且绝不在手指下掉帧。
    var settled by remember { mutableIntStateOf(0) }
    var lastImmersive by remember { mutableIntStateOf(0) }
    val currentDragged = rememberUpdatedState(dragged)
    LaunchedEffect(pager, count, syncPalette) {
        snapshotFlow { Triple(currentDragged.value, pager.targetPage, pager.settledPage) }.collect { (isDragging, target, settledPage) ->
            val settledActual = actual(settledPage)
            if (settledActual != settled) settled = settledActual
            if (!syncPalette || isDragging) return@collect
            val next = actual(target)
            if (next != lastImmersive) {
                lastImmersive = next
                onImmersive.value(next)
            }
        }
    }

    // 用虚拟页号区分相邻的同一推荐项；拖动中没有任何一页拥有播放器。
    val idlePage by remember(pager) {
        derivedStateOf {
            pager.settledPage.takeIf { !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) < 0.001f }
        }
    }
    val slide = children[actual(pager.settledPage)]
    val trailerSlide = style != "stack" && slide.type == "PeekTrailerSlide"
    var inViewport by remember { mutableStateOf(false) }
    val viewportModifier = if (trailerSlide) {
        modifier.onVisibilityChanged(minFractionVisible = 0.5f) { inViewport = it }
    } else modifier
    val active = !static && e.bool("paused") != true &&
        (!trailerSlide || (host.homeVisible && inViewport && trailerWindowActive()))
    val preview = if (active && trailerSlide && host.allowTrailerPreview) {
        rememberTrailerPreview(idlePage, slide)
    } else null
    // 独立大背景与文案共用同一播放器、停留计时和轮播页。
    SideEffect { scene?.preview = preview }
    DisposableEffect(scene) { onDispose { scene?.preview = null } }

    val scope = rememberCoroutineScope()
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    var tvCarouselFocused by remember { mutableStateOf(false) }
    LaunchedEffect(pager, idlePage, autoPlay, active, interval, count, preview, tvCarouselFocused) {
        val page = idlePage ?: return@LaunchedEffect
        // TV 焦点落在轮播上时暂停自动翻页，看清了再左右切，焦点离开恢复
        if (!active || !autoPlay || count < 2 || tvCarouselFocused) return@LaunchedEffect
        delay(interval)
        preview?.awaitFinished()
        if (!pager.isScrollInProgress && pager.currentPage == page) {
            // 开始动画会让 idlePage 变空并取消计时器；翻页动画由轮播本身持有。
            scope.launch { pager.animateScrollToPage(page + 1, animationSpec = tween(if (parallaxSlide) 480 else 420, easing = EaseOutCubic)) }
        }
    }

    // 保险：手势被纵向列表抢走之类的极少数情况下停在两页之间，静止 200ms 后补一次吸附。
    // 正常拖动由下面的吸附逻辑直接停在整页上，不会走到这里。
    LaunchedEffect(pager) {
        snapshotFlow { !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) > 0.002f }
            .collectLatest { stuck ->
                if (stuck) {
                    delay(200)
                    if (!pager.isScrollInProgress) {
                        runCatching { pager.animateScrollToPage(pager.currentPage, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) }
                    }
                }
            }
    }

    // 吸附：系统 Pager 的吸附算法，按松手速度和位置决定去哪页，临界阻尼一次滑到位，不过冲、不回弹
    val fling = PagerDefaults.flingBehavior(
        state = pager,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapAnimationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = if (parallaxSlide) 340f else 420f,
        ),
        snapPositionalThreshold = 0.35f,
    )

    val density = LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(viewportModifier, propagateMinConstraints = true) {
        val w = constraints.maxWidth.takeIf { it != INF } ?: 0
        val h = constraints.maxHeight.takeIf { it != INF } ?: 0
        val wDp = with(density) { w.toDp() }
        val pageDp = wDp * fraction
        val sidePad = (wDp - pageDp) / 2f
        Box(Modifier.viewportFillBox(w, h)) {
            if (style == "stack") {
                // 与 PeekPro 一致：可见卡片层只负责画（IgnorePointer），拖动交给透明的 PageView，点击按左/中/右三段处理。
                // 卡片层画在下面、PageView 叠在最上面：Compose 只把触摸交给最上层命中的兄弟节点。
                StackVisuals(children, pager, count, w, h, stackScale, stackOpacity, stackOffset, stackRotation)
                HorizontalPager(
                    state = pager,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (static) Modifier else Modifier.pointerInput(count) {
                                // 不消费按下和移动：超过触摸阈值后 Pager 接管拖动，这里自动取消点击
                                detectTapGestures { pos ->
                                    val x = pos.x
                                    val current = pager.currentPage
                                    when {
                                        x < size.width * 0.18f -> scope.launch { pager.animateScrollToPage(current - 1, animationSpec = tween(420, easing = EaseOutCubic)) }
                                        x > size.width * 0.82f -> scope.launch { pager.animateScrollToPage(current + 1, animationSpec = tween(420, easing = EaseOutCubic)) }
                                        else -> onOpen.value(actual(current))
                                    }
                                }
                            },
                        ),
                    userScrollEnabled = !static,
                    pageSize = PageSize.Fixed(pageDp),
                    contentPadding = PaddingValues(horizontal = sidePad),
                    beyondViewportPageCount = 0,
                    flingBehavior = fling,
                ) { Box(Modifier.fillMaxSize()) }
            } else {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !static,
                    pageSize = PageSize.Fixed(pageDp),
                    contentPadding = PaddingValues(horizontal = sidePad),
                    beyondViewportPageCount = 1,
                    flingBehavior = fling,
                ) { page ->
                    val a = actual(page)
                    val pageOffset = if (parallaxSlide) {
                        remember(pager, page) {
                            { ((page - pager.currentPage) - pager.currentPageOffsetFraction).coerceIn(-1f, 1f) }
                        }
                    } else null
                    CompositionLocalProvider(
                        LocalRfwPageActive provides (a == settled),
                        LocalRfwTrailerPreview provides preview.takeIf { page == idlePage },
                        LocalRfwCarouselPageOffset provides pageOffset,
                    ) {
                        if (parallaxSlide || plainSlide) {
                            // 全幅窗口平推（parallax 模式下由页内 T4Image 按绘制期偏移做 0.5x 纵深视差，前景标题 1:1 跟手）
                            Layout(
                                content = { RfwNode(children[a]) },
                                modifier = if (parallaxSlide) Modifier.fillMaxSize().clipToBounds() else Modifier.fillMaxSize(),
                            ) { ms, c ->
                                val pw = c.maxWidth
                                val ph = c.maxHeight
                                val p = ms.firstOrNull()?.measure(Constraints.fixed(pw, ph))
                                layout(pw, ph) { p?.place(0, 0) }
                            }
                        } else if (bleed) {
                            // 通栏：页与页之间没有缝，离开的一页慢移 + 淡出、进来的一页正常滑入压在上面
                            Layout(
                                content = { RfwNode(children[a]) },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        // rel：这一页相对视口的位置，0 = 正中，-1 = 完全移到左边外，1 = 在右边外待命。
                                        // 只处理正在离开（rel < 0）的那页；rel 到 -1 时透明度归零，静止时绝不会露出相邻页。
                                        val rel = ((page - pager.currentPage) - pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                        if (rel < 0f) {
                                            val hold = if (userSwipe) 0.2f else 0.7f
                                            translationX = -rel * size.width * hold
                                            alpha = 1f + rel
                                        } else {
                                            translationX = 0f
                                            alpha = 1f
                                        }
                                    },
                            ) { ms, c ->
                                val pw = c.maxWidth
                                val ph = c.maxHeight
                                val p = ms.firstOrNull()?.measure(Constraints.fixed(pw, ph))
                                layout(pw, ph) { p?.place(0, 0) }
                            }
                        } else {
                            // 普通：非当前页按离中心的距离连续缩小（上下各约 8dp），只在绘制阶段读滚动位置。
                            // 之前是停稳后再做 260ms 的内缩动画，看起来像滑完又自己动了一下。
                            Layout(
                                content = { RfwNode(children[a]) },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val rel = abs((page - pager.currentPage) - pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                                        val s = 1f - (16.dp.toPx() / size.height.coerceAtLeast(1f)) * rel
                                        scaleX = s
                                        scaleY = s
                                    },
                            ) { ms, c ->
                                val pw = c.maxWidth
                                val ph = c.maxHeight
                                val hp = 5.dp.roundToPx()
                                val p = ms.firstOrNull()?.measure(Constraints.fixed((pw - 2 * hp).coerceAtLeast(0), ph))
                                layout(pw, ph) { p?.place(hp, 0) }
                            }
                        }
                    }
                }
            }
            // TV 大屏轮播：常驻焦点靶，左右切页、确认打开当前片，上下离开到导航/下方卡片
            if (isTv && !static) {
                if (tvCarouselFocused) {
                    Box(Modifier.fillMaxSize().padding(6.dp).border(3.dp, Color(0xFF4FA7FF), RoundedCornerShape(16.dp)))
                }
                val tvCarouselRequester = remember { FocusRequester() }
                DisposableEffect(tvCarouselRequester) {
                    onDispose { RfwTvFocus.unregister(tvCarouselRequester) }
                }
                Box(
                    Modifier.align(Alignment.Center).size(width = 220.dp, height = 120.dp)
                        .focusRequester(tvCarouselRequester)
                        .onGloballyPositioned { RfwTvFocus.register(tvCarouselRequester, it.boundsInRoot()) }
                        .onFocusChanged { tvCarouselFocused = it.isFocused }
                        .focusable()
                        .onPreviewKeyEvent { event ->
                            if (!tvCarouselFocused || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    scope.launch { pager.animateScrollToPage(pager.currentPage - 1, animationSpec = tween(420, easing = EaseOutCubic)) }
                                    true
                                }
                                Key.DirectionRight -> {
                                    scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(420, easing = EaseOutCubic)) }
                                    true
                                }
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    onOpen.value(actual(pager.currentPage)); true
                                }
                                Key.DirectionDown, Key.DirectionUp ->
                                    RfwTvFocus.move(tvCarouselRequester, event.key)
                                else -> false
                            }
                        },
                )
            }
            if (showIndicators && count > 1) {
                val bottom = indicatorBottom.dp
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = when (indicatorAlignment) {
                        "center" -> Alignment.BottomCenter
                        "start" -> Alignment.BottomStart
                        else -> Alignment.BottomEnd
                    },
                ) {
                    Box(
                        Modifier.padding(
                            start = if (indicatorAlignment == "start") indicatorInset.dp else 0.dp,
                            end = if (indicatorAlignment == "center" || indicatorAlignment == "start") 0.dp else indicatorInset.dp,
                            bottom = bottom,
                        ),
                    ) {
                        Indicators(count, pager, activeColor, inactiveColor, dragged)
                    }
                }
            }
        }
    }
}

private fun Modifier.viewportFillBox(w: Int, h: Int): Modifier = this.then(
    Modifier.layout { m, _ ->
        val p = m.measure(Constraints.fixed(w, h))
        layout(w, h) { p.place(0, 0) }
    },
)

/** 圆点跟着手势走：拖动过半即切胶囊并轻柔压暗，松手瞬间亮起；只有这一小块会重组 */
@Composable
private fun Indicators(
    count: Int,
    pager: androidx.compose.foundation.pager.PagerState,
    active: Color,
    inactive: Color,
    dragged: Boolean = false,
) {
    val currentDragged = rememberUpdatedState(dragged)
    val index by remember(pager, count) {
        derivedStateOf {
            val p = if (currentDragged.value) pager.currentPage else pager.targetPage
            ((p % count) + count) % count
        }
    }
    val visible = if (count <= 7) (0 until count).toList() else {
        var start = (index - 3).coerceIn(0, count - 7)
        if (start + 7 > count) start = count - 7
        (start until start + 7).toList()
    }
    val activeTint = if (dragged) active.copy(alpha = active.alpha * 0.62f) else active
    androidx.compose.foundation.layout.Row {
        visible.forEach { i ->
            val selected = i == index
            val width by animateDpAsState(if (selected) 20.dp else 6.dp, tween(200, easing = EaseOutCubic), label = "dotW")
            val color by animateColorAsState(if (selected) activeTint else inactive, tween(180, easing = EaseOutCubic), label = "dotC")
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(width, 6.dp)
                    .background(color, RoundedCornerShape(6.dp)),
            )
        }
    }
}

/**
 * _buildStackVisuals：层叠卡片。
 * 哪几张卡在场只在跨过整页时才重算（重组）；拖动中的位置、缩放、透明度、旋转和前后顺序
 * 全部在摆放阶段按滚动位置计算，每帧只重新摆放，不重组 —— 之前每帧整组卡片重组，掉帧明显。
 */
@Composable
private fun StackVisuals(
    children: List<RfwElement>,
    pager: androidx.compose.foundation.pager.PagerState,
    count: Int,
    w: Int,
    h: Int,
    stackScale: Float,
    stackOpacity: Float,
    stackOffset: Float,
    stackRotation: Float,
) {
    val base by remember(pager) { derivedStateOf { floor(pager.currentPage + pager.currentPageOffsetFraction).toInt() } }
    // 同一张卡在窗口里出现多次（卡片很少时）只留离中心最近的那个虚拟页
    val window = remember(base, count) {
        val center = base + 0.5f
        val picked = LinkedHashMap<Int, Int>()
        (base - 2..base + 3).sortedBy { abs(it - center) }.forEach { v -> picked.putIfAbsent(((v % count) + count) % count, v) }
        picked.values.toList()
    }
    val sideScale = stackScale.coerceIn(0.65f, 0.98f)
    val sideOpacity = stackOpacity.coerceIn(0.15f, 1f)
    val offsetFraction = stackOffset.coerceIn(0.08f, 0.32f)
    val rotation = stackRotation.coerceIn(0f, 0.10f)
    val density = LocalDensity.current.density
    CompositionLocalProvider(LocalRfwIgnorePointer provides true) {
        Layout(
            content = {
                window.forEach { v ->
                    androidx.compose.runtime.key(v) {
                        Box(Modifier.layoutId(v), propagateMinConstraints = true) {
                            RfwNode(children[((v % count) + count) % count])
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, _ ->
            val placeables = measurables.map { (it.layoutId as Int) to it.measure(Constraints.fixed(w, h)) }
            layout(w, h) {
                val page = pager.currentPage + pager.currentPageOffsetFraction
                placeables.forEach { (v, p) ->
                    val relative = v - page
                    val far = abs(relative)
                    val distance = far.coerceIn(0f, 2f)
                    val scale = (1f - (1f - sideScale) * distance).coerceIn(0.62f, 1f)
                    val opacity = (1f - (1f - sideOpacity) * distance).coerceIn(0.12f, 1f)
                    p.placeWithLayer(0, 0, zIndex = -far) {
                        alpha = if (far > 2.2f) 0f else opacity
                        translationX = relative * w * offsetFraction
                        translationY = 14f * density * distance.coerceIn(0f, 1.5f)
                        rotationZ = (-relative * rotation) * (180f / Math.PI.toFloat())
                        scaleX = scale
                        scaleY = scale
                    }
                }
            }
        }
    }
}


// ============================================================ core Image

/** core.widgets 的 Image：source 是网络地址或资源名；没给 fit 时 Flutter 用 scaleDown */
@Composable
internal fun RfwCoreImage(e: RfwElement, modifier: Modifier) {
    val source = e.string("source") ?: ""
    val w = e.double("width")?.toFloat()
    val h = e.double("height")?.toFloat()
    val fit = boxFitOf(e.string("fit")) ?: ContentScale.Inside
    val align = RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center
    FConstrained(RBoxConstraints.tightFor(w ?: Float.POSITIVE_INFINITY, h ?: Float.POSITIVE_INFINITY), modifier) {
        val request = rememberPicModelFade(source.takeIf { it.isNotBlank() }, crossfadeMs = 0)
        androidx.compose.foundation.Image(
            painter = rememberAsyncImagePainter(request),
            contentDescription = null,
            contentScale = fit,
            alignment = BiasAlignment(align.x, align.y),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 演示海报：按序号取色的电影感渐变 + 光斑，离线预览也有层次 */
@Composable
private fun DemoPoster(seed: Int) {
    val hue = (seed * 47f + 200f) % 360f
    val a = Color.hsl(hue, 0.55f, 0.42f)
    val b = Color.hsl((hue + 38f) % 360f, 0.62f, 0.18f)
    val glow = Color.hsl((hue + 300f) % 360f, 0.9f, 0.7f)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Brush.linearGradient(listOf(a, b), start = Offset.Zero, end = Offset(size.width, size.height)))
                drawCircle(
                    Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.72f, size.height * 0.28f), radius = size.minDimension * 0.7f),
                    radius = size.minDimension * 0.7f,
                    center = Offset(size.width * 0.72f, size.height * 0.28f),
                )
                drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)))
            },
    )
}
