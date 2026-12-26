package com.github.tvbox.osc.mobile.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val SITE_URL = "https://yingshiche.pages.dev/"

// 现代艺廊 · 珍珠白 × 极光霞彩 配色体系
private val PearlWhite = Color(0xFFFFFFFF)
private val PearlSoft = Color(0xFFF6F7FB)
private val PearlPocket = Color(0xFFEEF1F8)
private val PearlEdge = Color(0xFFDDE2F0)

private val AuroraBlue = Color(0xFF4F7CFF)
private val AuroraViolet = Color(0xFF8B5CF6)
private val AuroraRose = Color(0xFFFF6B9D)
private val AuroraPeach = Color(0xFFFF9A62)
private val AuroraAmber = Color(0xFFFFC145)

private val TextPrimary = Color(0xFF161926)
private val TextBody = Color(0xFF3A4054)
private val TextMuted = Color(0xFF7B8299)
private val CodeBg = Color(0xFFEEF2FF)
private val CodeFg = Color(0xFF4355D6)

private val FlameCore = Color(0xFFFFFDE0)
private val FlameAmber = Color(0xFFFFAB2E)
private val FlameOrange = Color(0xFFFF5722)
private val FlameRed = Color(0xFFE53935)

/**
 * 影视车首次使用欢迎信：只在首次安装使用时自动弹一次。
 * 弹出即记为已看——无论拆开后点「阅后即焚」、「看完了」、右上角关闭还是返回键关掉，
 * 以后进入软件都不再自动弹出；阅后即焚就是真的没了，不留重温入口。
 */
object YingshicheFirstLetterPrefs {
    private const val KEY_SEEN = "yingshiche_first_letter_seen_v1"

    /** 本次进程内是否已自动弹出过，避免同一会话切换底部标签重复打扰 */
    @Volatile
    private var autoShownThisSession = false

    fun isSeen(): Boolean = runCatching { Hawk.get(KEY_SEEN, false) }.getOrDefault(false)

    fun shouldAutoShow(): Boolean = !autoShownThisSession && !isSeen()

    /** 弹出这一刻就落盘记为已看，保证只弹一次（中途杀进程也不会再弹） */
    fun markShown() {
        autoShownThisSession = true
        runCatching { Hawk.put(KEY_SEEN, true) }
    }
}

private enum class EnvelopeStage { Sealed, Opening, Opened, Burning }

private data class ConfettiPiece(
    val angle: Float,
    val speed: Float,
    val width: Float,
    val height: Float,
    val spin: Float,
    val kind: Int, // 0=彩色彩带纸屑, 1=四芒星, 2=光点
    val color: Color,
)

private data class EmberParticle(
    val xFrac: Float,
    val birthAt: Float,
    val life: Float,
    val rise: Float,
    val swayAmp: Float,
    val swayFreq: Float,
    val size: Float,
    val spin: Float,
    val kind: Int, // 0=炽热火星, 1=纸灰碎屑, 2=星尘光点
)

/**
 * 影视车首次使用欢迎信弹窗（参考原版 Koreplay 千星信封：现代艺廊 · 珍珠白 × 极光霞彩风格）：
 * 1. 清透柔光极光幕布 + 珍珠白棉纸信封 + 极光渐变圆章「拆」
 * 2. 点击「拆」：彩光礼花绽放 → 3D 翻盖露出梦幻极光内衬 → 纯白杂志排版信笺丝滑抽出展开
 * 3. 底部提供「去官网看看」、「阅后即焚（雪白信纸真实火焰燃烧消散）」与「看完了」；
 *    只在首次安装使用时弹一次，看完关掉或阅后即焚后都不再弹出
 */
@Composable
fun OpenSourceEnvelopeDialog(
    onClose: () -> Unit,
    onDestroyForever: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableStateOf(EnvelopeStage.Sealed) }

    val backdropAlpha = remember { Animatable(0f) }
    val envEnterScale = remember { Animatable(0.86f) }
    val envEnterAlpha = remember { Animatable(0f) }
    val sealPress = remember { Animatable(0f) }
    val sealAlpha = remember { Animatable(1f) }
    val confettiProgress = remember { Animatable(0f) }
    val flapAngle = remember { Animatable(0f) }
    val paperSlide = remember { Animatable(0f) }
    val envExitAlpha = remember { Animatable(1f) }
    val envExitOffsetY = remember { Animatable(0f) }
    val letterProgress = remember { Animatable(0f) }
    val burnProgress = remember { Animatable(0f) }

    val openUrl: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "无法打开链接，已复制到剪贴板", Toast.LENGTH_SHORT).show()
            copyToClipboard(context, url)
        }
    }

    LaunchedEffect(Unit) {
        launch { backdropAlpha.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
        launch { envEnterAlpha.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
        launch {
            envEnterScale.animateTo(
                1f,
                spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    fun triggerUnseal() {
        if (stage != EnvelopeStage.Sealed) return
        stage = EnvelopeStage.Opening
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            // 1. 圆章轻压回弹 + 礼花彩纸绽放
            sealPress.animateTo(1f, tween(95, easing = FastOutSlowInEasing))
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            launch { sealAlpha.animateTo(0f, tween(150, easing = FastOutLinearInEasing)) }
            launch {
                confettiProgress.animateTo(1f, tween(1250, easing = CubicBezierEasing(0.14f, 0.88f, 0.25f, 1f)))
            }

            // 2. 3D 翻盖展开，露出极光丝绸内衬
            delay(85)
            launch {
                flapAngle.animateTo(180f, tween(480, easing = CubicBezierEasing(0.32f, 0.0f, 0.18f, 1f)))
            }

            // 3. 纯白信笺抽出升腾，信封优雅下沉退场
            delay(280)
            launch {
                paperSlide.animateTo(1f, tween(440, easing = CubicBezierEasing(0.18f, 0.92f, 0.24f, 1f)))
            }
            delay(210)
            launch { envExitAlpha.animateTo(0f, tween(300, easing = FastOutSlowInEasing)) }
            launch { envExitOffsetY.animateTo(110f, tween(340, easing = FastOutSlowInEasing)) }

            // 4. 完整现代信笺弹性落定
            stage = EnvelopeStage.Opened
            letterProgress.animateTo(
                1f,
                spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessLow),
            )
        }
    }

    fun triggerBurnAndDestroy() {
        if (stage != EnvelopeStage.Opened) return
        stage = EnvelopeStage.Burning
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            launch {
                delay(280)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                delay(360)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                delay(360)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            burnProgress.animateTo(
                targetValue = 1.42f,
                animationSpec = tween(1650, easing = CubicBezierEasing(0.28f, 0.04f, 0.36f, 1f)),
            )
            backdropAlpha.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
            onDestroyForever()
        }
    }

    Dialog(
        onDismissRequest = { if (stage != EnvelopeStage.Burning) onClose() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setDimAmount(0f)
                window.setBackgroundDrawableResource(android.R.color.transparent)
                window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
            }
        }

        BackHandler {
            if (stage != EnvelopeStage.Burning) onClose()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(backdropAlpha.value),
        ) {
            val fireGlow = if (stage == EnvelopeStage.Burning) {
                val rise = (burnProgress.value * 3.5f).coerceIn(0f, 1f)
                val fade = (1f - ((burnProgress.value - 0.65f).coerceAtLeast(0f) / 0.72f)).coerceIn(0f, 1f)
                rise * fade
            } else 0f

            // 1. 清透梦幻极光柔雾背景（非全黑，明亮轻盈高级）
            AuroraFrostedBackdrop(fireGlow = fireGlow)

            // 2. 珍珠白 3D 棉纸信封舞台
            if (envExitAlpha.value > 0.01f) {
                PearlEnvelopeStage(
                    stage = stage,
                    enterScale = envEnterScale.value,
                    enterAlpha = envEnterAlpha.value,
                    exitAlpha = envExitAlpha.value,
                    exitOffsetY = envExitOffsetY.value,
                    flapAngle = flapAngle.value,
                    paperSlide = paperSlide.value,
                    sealPress = sealPress.value,
                    sealAlpha = sealAlpha.value,
                    onUnseal = ::triggerUnseal,
                    onDismiss = onClose,
                )
            }

            // 3. 轻盈高级的彩光星屑礼花
            if (confettiProgress.value > 0f && confettiProgress.value < 1f) {
                AuroraConfettiLayer(progress = confettiProgress.value)
            }

            // 4. 纯净雪白现代信笺卡片（支持真实火焰自下而上烧毁）
            if (stage == EnvelopeStage.Opened || stage == EnvelopeStage.Burning) {
                ModernLetterCard(
                    progress = letterProgress.value,
                    burnProgress = burnProgress.value,
                    burning = stage == EnvelopeStage.Burning,
                    onOpenUrl = openUrl,
                    onCopyUrl = { url ->
                        copyToClipboard(context, url)
                        Toast.makeText(context, "链接已复制", Toast.LENGTH_SHORT).show()
                    },
                    onOpenSite = { openUrl(SITE_URL) },
                    onClose = onClose,
                    onBurnDestroy = ::triggerBurnAndDestroy,
                )
            }

            // 5. 焚毁时满屏飞扬的火星、纸灰与星尘
            if (stage == EnvelopeStage.Burning && burnProgress.value > 0f) {
                BurnEmberLayer(burnProgress = burnProgress.value)
            }
        }
    }
}

/** 柔和透气的流光极光幕布（透出底部微影 + 流动霞光色团） */
@Composable
private fun AuroraFrostedBackdrop(fireGlow: Float) {
    val infinite = rememberInfiniteTransition(label = "auroraBg")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(12000, easing = LinearEasing), RepeatMode.Restart),
        label = "auroraPhase",
    )

    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val minDim = size.minDimension.coerceAtLeast(1f)

        // 半透明浅雾靛白底罩：既柔和压住首页杂乱元素，又不压抑发黑
        drawRect(
            brush = Brush.verticalGradient(
                listOf(
                    Color(0xD8EEF2FF),
                    Color(0xDEFAF5FF),
                    Color(0xE2FFF4EE),
                ),
            ),
        )

        // 三团缓缓流动的柔和极光色晕
        val r1 = (minDim * 0.78f).coerceAtLeast(2f)
        val c1 = Offset(w * (0.22f + 0.12f * cos(phase)), h * (0.24f + 0.08f * sin(phase)))
        drawCircle(
            brush = Brush.radialGradient(listOf(AuroraBlue.copy(alpha = 0.24f), Color.Transparent), c1, r1),
            radius = r1,
            center = c1,
        )

        val r2 = (minDim * 0.72f).coerceAtLeast(2f)
        val c2 = Offset(w * (0.80f + 0.10f * sin(phase * 0.8f)), h * (0.34f + 0.10f * cos(phase * 0.8f)))
        drawCircle(
            brush = Brush.radialGradient(listOf(AuroraRose.copy(alpha = 0.22f), Color.Transparent), c2, r2),
            radius = r2,
            center = c2,
        )

        val r3 = (minDim * 0.75f).coerceAtLeast(2f)
        val c3 = Offset(w * (0.50f + 0.10f * cos(phase * 0.6f + 1.5f)), h * (0.76f + 0.06f * sin(phase * 0.6f)))
        drawCircle(
            brush = Brush.radialGradient(listOf(AuroraPeach.copy(alpha = 0.24f), Color.Transparent), c3, r3),
            radius = r3,
            center = c3,
        )

        // 焚毁时的暖橘红火光烘托
        if (fireGlow > 0.01f) {
            val fr = (minDim * 0.88f).coerceAtLeast(2f)
            val fc = Offset(w * 0.5f, h * 0.56f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(FlameOrange.copy(alpha = 0.24f * fireGlow), Color.Transparent),
                    fc,
                    fr,
                ),
                radius = fr,
                center = fc,
            )
        }
    }
}

/** 珍珠白棉纸 3D 信封 + 梦幻极光内衬 + 极光圆章「拆」 */
@Composable
private fun PearlEnvelopeStage(
    stage: EnvelopeStage,
    enterScale: Float,
    enterAlpha: Float,
    exitAlpha: Float,
    exitOffsetY: Float,
    flapAngle: Float,
    paperSlide: Float,
    sealPress: Float,
    sealAlpha: Float,
    onUnseal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val infinite = rememberInfiniteTransition(label = "pearlEnv")
    val hoverY by infinite.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "hoverY",
    )
    val shimmer by infinite.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(3000, delayMillis = 800, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "shimmer",
    )
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1850, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "pulse",
    )

    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        val isCompactLandscape = maxWidth > maxHeight && maxHeight < 520.dp
        val envWidth: Dp = if (isCompactLandscape) {
            minOf(320.dp, maxWidth * 0.48f, (maxHeight * 0.72f) / 0.64f).coerceAtLeast(220.dp)
        } else {
            minOf(346.dp, maxWidth - 36.dp).coerceAtLeast(264.dp)
        }
        val envHeight: Dp = (envWidth * 0.64f).coerceAtMost(if (isCompactLandscape) maxHeight * 0.74f else maxHeight * 0.44f)

        // 右上角轻盈关闭胶囊
        if (stage == EnvelopeStage.Sealed) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 16.dp)
                    .clip(CircleShape)
                    .background(PearlWhite.copy(alpha = 0.78f))
                    .border(1.dp, PearlEdge, CircleShape)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "看完了",
                    color = TextBody,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "关闭",
                    tint = TextMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        val stageTransform = Modifier.graphicsLayer {
            scaleX = enterScale
            scaleY = enterScale
            alpha = enterAlpha * exitAlpha
            translationY = (if (stage == EnvelopeStage.Sealed) hoverY else 0f) + exitOffsetY
        }

        val headerBlock: @Composable (Alignment.Horizontal) -> Unit = { align ->
            Column(
                horizontalAlignment = align,
                modifier = Modifier.alpha((1f - paperSlide * 1.5f).coerceIn(0f, 1f)),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(PearlWhite.copy(alpha = 0.88f))
                        .border(
                            1.dp,
                            Brush.horizontalGradient(listOf(AuroraBlue.copy(0.4f), AuroraRose.copy(0.4f))),
                            CircleShape,
                        )
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                ) {
                    Text(
                        "欢迎来到影视车 🎉",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "收到一封影视车来信",
                    color = TextPrimary,
                    fontSize = if (isCompactLandscape) 20.sp else 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                )
                if (isCompactLandscape) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (stage == EnvelopeStage.Sealed) "点击右侧「拆」启封查看" else "正在拆开信封…",
                        color = TextBody.copy(alpha = if (stage == EnvelopeStage.Sealed) 0.85f else 0.55f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        val envelopeBox: @Composable () -> Unit = {
            // 3D 珍珠白棉纸信封主体
            Box(
                modifier = Modifier
                    .width(envWidth)
                    .height(envHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = stage == EnvelopeStage.Sealed,
                        onClick = onUnseal,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val shape = RoundedCornerShape(20.dp)

                // A. 信封内腔（梦幻极光丝绸渐变内衬，翻盖打开瞬间眼前一亮！）
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(1f)
                        .shadow(
                            elevation = 26.dp,
                            shape = shape,
                            ambientColor = AuroraBlue.copy(alpha = 0.25f),
                            spotColor = AuroraViolet.copy(alpha = 0.30f),
                        )
                        .clip(shape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF6386FF),
                                    Color(0xFF9B7BFF),
                                    Color(0xFFFF88B5),
                                    Color(0xFFFFB57A),
                                ),
                            ),
                        ),
                )

                // B. 3D 翻盖（过 90° 后退到信纸后方并展示极光丝绸内衬）
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (flapAngle < 90f) 4f else 1.5f)
                        .graphicsLayer {
                            rotationX = flapAngle
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            cameraDistance = 15f * density.density
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val tipY = h * 0.56f
                        val flapPath = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(w, 0f)
                            lineTo(w * 0.5f, tipY)
                            close()
                        }
                        if (flapAngle < 90f) {
                            // 轻盈柔影
                            drawPath(
                                path = Path().apply {
                                    moveTo(0f, 3.dp.toPx())
                                    lineTo(w, 3.dp.toPx())
                                    lineTo(w * 0.5f, tipY + 9.dp.toPx())
                                    close()
                                },
                                color = Color(0xFF3E4B7A).copy(alpha = 0.14f),
                            )
                            drawPath(
                                path = flapPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(PearlWhite, PearlSoft),
                                    startY = 0f,
                                    endY = tipY.coerceAtLeast(1f),
                                ),
                            )
                            // 柔和极光描边折线
                            val lineBrush = Brush.horizontalGradient(
                                listOf(AuroraBlue.copy(0.22f), AuroraRose.copy(0.32f), AuroraPeach.copy(0.22f)),
                            )
                            drawLine(lineBrush, Offset(2.dp.toPx(), 1.dp.toPx()), Offset(w * 0.5f, tipY), 1.dp.toPx())
                            drawLine(lineBrush, Offset(w - 2.dp.toPx(), 1.dp.toPx()), Offset(w * 0.5f, tipY), 1.dp.toPx())
                        } else {
                            // 翻开后的梦幻极光内衬
                            drawPath(
                                path = flapPath,
                                brush = Brush.linearGradient(
                                    listOf(Color(0xFF7B9BFF), Color(0xFFB388FF), Color(0xFFFF96BC)),
                                ),
                            )
                        }
                    }
                }

                // C. 夹在信封里的雪白信笺预览（向上抽出升腾）
                val slidePx = with(density) { (envHeight * 0.84f).toPx() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .fillMaxHeight(0.84f)
                        .zIndex(2.5f)
                        .graphicsLayer {
                            translationY = -paperSlide * slidePx
                            scaleX = 0.96f + paperSlide * 0.08f
                            scaleY = 0.96f + paperSlide * 0.08f
                        }
                        .shadow(12.dp, RoundedCornerShape(14.dp), spotColor = AuroraBlue.copy(0.22f))
                        .clip(RoundedCornerShape(14.dp))
                        .background(PearlWhite)
                        .border(1.dp, PearlEdge, RoundedCornerShape(14.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "欢迎使用影视车",
                            color = TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .width(48.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Brush.horizontalGradient(listOf(AuroraBlue, AuroraRose, AuroraPeach))),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "第一次打开影视车，送你一封小信……",
                            color = TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // D. 珍珠白信封前口袋（左右折翼 + 底翼 + 柔和流光）
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(3f)
                        .clip(shape),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val centerTip = Offset(w * 0.5f, h * 0.47f)

                        // 左翼
                        drawPath(
                            Path().apply {
                                moveTo(0f, 0f)
                                lineTo(centerTip.x, centerTip.y)
                                lineTo(0f, h)
                                close()
                            },
                            brush = Brush.linearGradient(listOf(PearlWhite, PearlPocket)),
                        )
                        // 右翼
                        drawPath(
                            Path().apply {
                                moveTo(w, 0f)
                                lineTo(centerTip.x, centerTip.y)
                                lineTo(w, h)
                                close()
                            },
                            brush = Brush.linearGradient(listOf(PearlWhite, PearlPocket)),
                        )
                        // 底翼
                        drawPath(
                            Path().apply {
                                moveTo(0f, h)
                                lineTo(w * 0.5f, h * 0.44f)
                                lineTo(w, h)
                                close()
                            },
                            brush = Brush.verticalGradient(
                                listOf(PearlSoft, PearlWhite),
                                startY = h * 0.44f,
                                endY = h.coerceAtLeast(h * 0.44f + 1f),
                            ),
                        )

                        // 细腻纸张折痕线
                        val foldColor = Color(0xFFD5DCEC)
                        drawLine(foldColor, Offset(0f, h), Offset(w * 0.5f, h * 0.44f), 0.9.dp.toPx())
                        drawLine(foldColor, Offset(w, h), Offset(w * 0.5f, h * 0.44f), 0.9.dp.toPx())

                        // 信封外缘细边
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.95f),
                            cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx()),
                            style = Stroke(width = 1.6.dp.toPx()),
                        )

                        // 柔和虹彩扫光
                        if (stage == EnvelopeStage.Sealed) {
                            val sweepX = shimmer * w
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        AuroraBlue.copy(alpha = 0.05f),
                                        Color.White.copy(alpha = 0.55f),
                                        AuroraRose.copy(alpha = 0.06f),
                                        Color.Transparent,
                                    ),
                                    start = Offset(sweepX - w * 0.28f, 0f),
                                    end = Offset(sweepX + w * 0.16f, h),
                                ),
                            )
                        }
                    }

                    // 左下角精致小标
                    Text(
                        "KOREPLAY · 1000★",
                        color = TextMuted.copy(alpha = 0.72f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 12.dp),
                    )
                    // 右下角极简 AGPL 标
                    Text(
                        "AGPL-3.0",
                        color = AuroraBlue.copy(alpha = 0.7f),
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 12.dp),
                    )
                }

                // E. 中央极光琉璃圆章「拆」（清透高级渐变 + 呼吸光波）
                if (sealAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(top = envHeight * 0.09f)
                            .zIndex(5f)
                            .graphicsLayer {
                                val s = 1f - sealPress * 0.14f + (1f - sealAlpha) * 0.35f
                                scaleX = s
                                scaleY = s
                                alpha = sealAlpha
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (stage == EnvelopeStage.Sealed) {
                            Canvas(Modifier.size(114.dp)) {
                                val minR = size.minDimension * 0.5f
                                drawCircle(
                                    color = AuroraRose.copy(alpha = (1f - pulse) * 0.42f),
                                    radius = minR * (0.60f + pulse * 0.38f),
                                    style = Stroke(width = 1.6.dp.toPx()),
                                )
                                val p2 = (pulse + 0.5f) % 1f
                                drawCircle(
                                    color = AuroraBlue.copy(alpha = (1f - p2) * 0.30f),
                                    radius = minR * (0.60f + p2 * 0.38f),
                                    style = Stroke(width = 1.1.dp.toPx()),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .shadow(
                                    elevation = 16.dp,
                                    shape = CircleShape,
                                    ambientColor = AuroraRose.copy(0.45f),
                                    spotColor = AuroraViolet.copy(0.50f),
                                )
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(AuroraBlue, AuroraViolet, AuroraRose, AuroraPeach),
                                    ),
                                )
                                .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "拆",
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        if (isCompactLandscape) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .then(stageTransform),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                headerBlock(Alignment.Start)
                envelopeBox()
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .then(stageTransform),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.padding(bottom = 26.dp)) { headerBlock(Alignment.CenterHorizontally) }
                envelopeBox()
                Spacer(Modifier.height(26.dp))
                Text(
                    text = if (stage == EnvelopeStage.Sealed) "点击「拆」启封查看" else "正在拆开信封…",
                    color = TextBody.copy(alpha = if (stage == EnvelopeStage.Sealed) 0.88f else 0.55f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.alpha((1f - paperSlide * 1.6f).coerceIn(0f, 1f)),
                )
            }
        }
    }
}

/** 清爽绚丽的极光星屑礼花（Apple / Stripe 庆典质感） */
@Composable
private fun AuroraConfettiLayer(progress: Float) {
    val pieces = remember {
        val rng = Random(2026_5555)
        val palette = listOf(AuroraBlue, AuroraViolet, AuroraRose, AuroraPeach, AuroraAmber, Color(0xFF34D399))
        List(68) { i ->
            val kind = when {
                i < 34 -> 0 // 彩带纸屑
                i < 52 -> 1 // 闪亮星芒
                else -> 2   // 圆光点
            }
            ConfettiPiece(
                angle = rng.nextFloat() * (2f * PI.toFloat()),
                speed = 0.24f + rng.nextFloat() * 0.90f,
                width = 4.5f + rng.nextFloat() * 5.5f,
                height = 2.5f + rng.nextFloat() * 3.5f,
                spin = (rng.nextFloat() - 0.5f) * 520f,
                kind = kind,
                color = palette[rng.nextInt(palette.size)],
            )
        }
    }

    Canvas(Modifier.fillMaxSize().zIndex(10f)) {
        val origin = Offset(size.width * 0.5f, size.height * 0.50f)
        val maxDist = size.minDimension * 0.66f

        // 扩散柔光涟漪
        val ringAlpha = (1f - progress * 1.4f).coerceIn(0f, 1f)
        if (ringAlpha > 0f) {
            drawCircle(
                brush = Brush.linearGradient(listOf(AuroraBlue, AuroraRose, AuroraAmber)),
                radius = (maxDist * progress * 0.92f).coerceAtLeast(1f),
                center = origin,
                alpha = ringAlpha * 0.55f,
                style = Stroke(width = (3f * ringAlpha).dp.toPx()),
            )
        }

        val fade = (1f - progress * progress).coerceIn(0f, 1f)
        val gravity = progress * progress * 110.dp.toPx()

        pieces.forEach { p ->
            val dist = maxDist * p.speed * progress
            val x = origin.x + cos(p.angle) * dist
            val y = origin.y + sin(p.angle) * dist + gravity
            val pt = Offset(x, y)

            when (p.kind) {
                0 -> rotate(p.spin * progress, pivot = pt) {
                    drawRoundRect(
                        color = p.color.copy(alpha = fade * 0.92f),
                        topLeft = Offset(x - p.width.dp.toPx() * 0.5f, y - p.height.dp.toPx() * 0.5f),
                        size = Size(p.width.dp.toPx(), p.height.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    )
                }
                1 -> rotate(p.spin * progress * 0.5f, pivot = pt) {
                    drawFourPointStar(
                        center = pt,
                        radius = (p.width * 0.95f).dp.toPx() * (0.45f + 0.55f * fade),
                        color = p.color.copy(alpha = fade * 0.95f),
                    )
                }
                else -> drawCircle(
                    color = p.color.copy(alpha = fade * 0.85f),
                    radius = (p.height * 0.85f).dp.toPx(),
                    center = pt,
                )
            }
        }
    }
}

/** 纯净雪白现代信笺卡片（带零崩溃真实火焰焚烧特效） */
@Composable
private fun ModernLetterCard(
    progress: Float,
    burnProgress: Float,
    burning: Boolean,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onOpenSite: () -> Unit,
    onClose: () -> Unit,
    onBurnDestroy: () -> Unit,
) {
    val density = LocalDensity.current
    val scrollState = rememberScrollState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val compactLandscape = maxWidth >= 560.dp && maxHeight < 520.dp
        val cardMaxWidth = if (compactLandscape) minOf(680.dp, maxWidth) else minOf(560.dp, maxWidth)
        val cardMaxHeight = minOf(780.dp, maxHeight)
        val cardShape = RoundedCornerShape(if (compactLandscape) 20.dp else 26.dp)

        if (burnProgress < 1.18f) {
            Box(
                modifier = Modifier
                    .widthIn(max = cardMaxWidth)
                    .fillMaxWidth()
                    .heightIn(max = cardMaxHeight)
                    .graphicsLayer {
                        val clamped = progress.coerceIn(0f, 1.12f)
                        scaleX = 0.88f + 0.12f * clamped
                        scaleY = 0.88f + 0.12f * clamped
                        alpha = progress.coerceIn(0f, 1f)
                        rotationX = (1f - progress.coerceIn(0f, 1f)) * 9f
                        translationY = (1f - progress.coerceIn(0f, 1f)) * 34f -
                            if (burning) (burnProgress.coerceAtMost(1f) * 16f) else 0f
                        cameraDistance = 16f * density.density
                    }
                    .drawWithContent {
                        if (!burning || burnProgress <= 0f) {
                            drawContent()
                        } else {
                            drawPaperBurnClip(burnProgress) { drawContent() }
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (burning) 0.dp else 28.dp,
                            shape = cardShape,
                            ambientColor = AuroraBlue.copy(alpha = 0.18f),
                            spotColor = AuroraViolet.copy(alpha = 0.22f),
                        )
                        .clip(cardShape)
                        .background(PearlWhite)
                        .border(1.dp, Color.White, cardShape),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        // 顶部轻盈极光色带 + 标题区
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Color(0xFFF0F4FF),
                                            Color(0xFFFAF1FF),
                                            Color(0xFFFFF3EC),
                                        ),
                                    ),
                                )
                                .padding(start = 22.dp, end = 12.dp, top = 18.dp, bottom = 16.dp),
                        ) {
                            Column(modifier = Modifier.padding(end = 32.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(AuroraBlue.copy(0.14f), AuroraRose.copy(0.14f)),
                                            ),
                                        )
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        "影视车 · 首次使用",
                                        color = AuroraBlue,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "欢迎来到影视车 🎉",
                                    color = TextPrimary,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.2.sp,
                                )
                            }
                            IconButton(
                                onClick = { if (!burning) onClose() },
                                modifier = Modifier.align(Alignment.TopEnd).size(34.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "关闭",
                                    tint = TextMuted,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }

                        // 可滚动信件正文（清爽自然、适当点缀 Emoji）
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 22.dp, vertical = 18.dp),
                        ) {
                            LetterPara(
                                buildAnnotatedString {
                                    append("欢迎第一次打开 ")
                                    highlightText("影视车")
                                    append("。能在这里遇见你，说明咱们都是自己人——这封信只会在首次安装使用时出现一次，看完关掉、或者阅后即焚之后，就不会再弹出来打扰你了。所以别急着关，花一分钟把它看完，里面有几句重要的话。")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    append("影视车是基于 Koreplay 二次开发的原生媒体播放器，面向 Android 手机与平板。我们把观影这件事尽量做全：影视、短剧、直播、Emby、六平台音乐都装在一个壳子里，不用在几个软件之间来回跳。短剧有分类和弹幕，听歌有歌词和频谱，追剧、收藏、历史、下载缓存也都备齐了。")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    append("还有几个好玩的：AI 陪看会陪你聊正在看的这一集，只讲已播内容、不剧透未播；AI 字幕能自动识别源语言、翻成简体中文；弹幕支持 LogVar，按「影视车填的 → 接口自带 → 下方新建」的顺序加载；插件市场里 SSH、网页、代理等插件自己选择装不装；软件支持在线更新，有新版在设置里就能升级。")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    append("第一次用，先去添加你自己的接口，首页就会热闹起来；接口、站源、弹幕地址都填你自己的，填好之后播放页会自动匹配。不知道从哪下手的话，设置里每一项都写了说明，慢慢逛，不着急；播放卡顿先换线路、换站源或换播放器内核，多数问题这样就能解决。后台容易被杀的手机，记得在设置「防杀进程」里把通知权限、忽略电池优化和后台放行三步开好。")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    append("也提醒一句：本应用不提供影视内容或影视源，只是一个播放器壳子。请合法使用内容，谨慎添加第三方接口与扩展，不要把自己的账号、密码、Key 随便发给别人，保护好账号和隐私。")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    highlightText("郑重提示：")
                                    append("本软件仅供内部使用，禁止外传，不要泛滥传播；发现有人外传，直接踢群，没得商量。也不要玩弄 AI 机器人，禁止让 AI 陪看小黄片——机器人是陪你正经看剧聊天的，别拿它整活儿。内置免费 Key 且用且珍惜，大家共用、很稳定，正常用足够了，别频繁刷、别折腾坏了，折腾坏了大家都没得用。")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    append("最后，愿你在这里看得顺心、听得开心：好剧不卡顿，好歌有歌词，陪看不剧透。祝观影愉快 ✨")
                                },
                            )

                            LetterPara(
                                buildAnnotatedString {
                                    append("—— 尘醉流年 · 影视车")
                                },
                                bottomSpace = 16.dp,
                            )

                            // 清爽现代链接卡片
                            ModernLinkCard(
                                icon = Icons.Rounded.Public,
                                accent = AuroraRose,
                                title = "影视车官网",
                                url = SITE_URL,
                                highlight = true,
                                onOpen = { onOpenUrl(SITE_URL) },
                                onCopy = { onCopyUrl(SITE_URL) },
                            )
                            Spacer(Modifier.height(6.dp))
                        }

                        // 底部操作区：横屏单行三按钮省高度，竖屏双行清晰分组
                        Box(Modifier.fillMaxWidth().height(0.8.dp).background(PearlEdge))
                        if (compactLandscape) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PearlSoft)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(0.9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFFFF1EE))
                                        .border(1.dp, Color(0xFFFFC9BE), RoundedCornerShape(12.dp))
                                        .clickable(enabled = !burning, onClick = onBurnDestroy)
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.LocalFireDepartment, null, tint = FlameRed, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("阅后即焚", color = FlameRed, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(0.9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(PearlWhite)
                                        .border(1.dp, PearlEdge, RoundedCornerShape(12.dp))
                                        .clickable(enabled = !burning, onClick = onClose)
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Close, null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("看完了", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Brush.horizontalGradient(listOf(AuroraBlue, AuroraViolet, AuroraRose)))
                                        .clickable(enabled = !burning, onClick = onOpenSite)
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Public, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("去官网看看", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PearlSoft)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(AuroraBlue, AuroraViolet, AuroraRose),
                                            ),
                                        )
                                        .clickable(enabled = !burning, onClick = onOpenSite)
                                        .padding(vertical = 11.5.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Rounded.Public,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "去官网看看",
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFFFFF1EE))
                                            .border(1.dp, Color(0xFFFFC9BE), RoundedCornerShape(12.dp))
                                            .clickable(enabled = !burning, onClick = onBurnDestroy)
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Rounded.LocalFireDepartment,
                                                contentDescription = null,
                                                tint = FlameRed,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                "阅后即焚",
                                                color = FlameRed,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(PearlWhite)
                                            .border(1.dp, PearlEdge, RoundedCornerShape(12.dp))
                                            .clickable(enabled = !burning, onClick = onClose)
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = null,
                                                tint = TextPrimary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                "看完了",
                                                color = TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun burnFrontY(xFrac: Float, height: Float, burnProgress: Float): Float {
    val slant = (0.5f - xFrac) * height * 0.14f
    val base = height * (1.08f - burnProgress * 1.22f) + slant
    val wave = sin(xFrac * 9.5f + burnProgress * 12f) * 15f +
        cos(xFrac * 18.5f - burnProgress * 17f) * 8f +
        sin(xFrac * 31f + burnProgress * 23f) * 3.5f
    return base + wave
}

/** 雪白纸面上的真实火焰燃烧裁剪：焦糖烘烤 → 炭黑灰边 → 炽亮橙红火线与跃动火舌（100% 零崩溃 clipPath） */
private fun DrawScope.drawPaperBurnClip(
    burnProgress: Float,
    drawCardContent: () -> Unit,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val steps = 48
    val edge = ArrayList<Offset>(steps + 1)
    for (i in 0..steps) {
        val xf = i.toFloat() / steps
        edge += Offset(xf * w, burnFrontY(xf, h, burnProgress))
    }

    val remainingPath = Path().apply {
        moveTo(-6f, -6f)
        lineTo(w + 6f, -6f)
        lineTo(w + 6f, edge[steps].y)
        for (i in steps downTo 0) lineTo(edge[i].x, edge[i].y)
        lineTo(-6f, edge[0].y)
        close()
    }

    clipPath(remainingPath) {
        drawCardContent()

        // 焦糖受热烘烤带（在雪白纸面上视觉冲击力极强）
        val scorchH = 38.dp.toPx()
        val scorchPath = Path().apply {
            moveTo(edge[0].x, edge[0].y - scorchH)
            for (i in 1..steps) lineTo(edge[i].x, edge[i].y - scorchH)
            for (i in steps downTo 0) lineTo(edge[i].x, edge[i].y + 2.dp.toPx())
            close()
        }
        val minY = edge.minOf { it.y } - scorchH
        val maxY = edge.maxOf { it.y }
        val safeEndY = if (maxY > minY + 1f) maxY else minY + 2f
        drawPath(
            path = scorchPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color(0x88C97A2B), Color(0xE83D1E0B)),
                startY = minY,
                endY = safeEndY,
            ),
        )

        // 炭黑焦边
        val charH = 10.dp.toPx()
        val charPath = Path().apply {
            moveTo(edge[0].x, edge[0].y - charH)
            for (i in 1..steps) lineTo(edge[i].x, edge[i].y - charH)
            for (i in steps downTo 0) lineTo(edge[i].x, edge[i].y + 1.dp.toPx())
            close()
        }
        drawPath(charPath, color = Color(0xF51E1410))
    }

    // 三层发光烈焰火线
    val emberPath = Path().apply {
        moveTo(edge[0].x, edge[0].y)
        for (i in 1..steps) lineTo(edge[i].x, edge[i].y)
    }
    drawPath(emberPath, color = FlameRed.copy(alpha = 0.50f), style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round))
    drawPath(emberPath, color = FlameOrange.copy(alpha = 0.92f), style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round))
    drawPath(emberPath, color = FlameCore, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

    // 摇曳火舌
    for (i in 2 until steps step 3) {
        val pt = edge[i]
        if (pt.y < -28f || pt.y > h + 28f) continue
        val flicker = 0.5f + 0.5f * sin(burnProgress * 42f + i * 1.9f)
        val flameH = (14f + 22f * flicker).dp.toPx().coerceAtLeast(2f)
        val flameW = (5.5f + 3.5f * flicker).dp.toPx()
        val sway = cos(burnProgress * 31f + i * 2.3f) * 5.dp.toPx()
        val flamePath = Path().apply {
            moveTo(pt.x - flameW, pt.y + 1.dp.toPx())
            quadraticTo(pt.x - flameW * 0.35f, pt.y - flameH * 0.55f, pt.x + sway, pt.y - flameH)
            quadraticTo(pt.x + flameW * 0.35f, pt.y - flameH * 0.55f, pt.x + flameW, pt.y + 1.dp.toPx())
            close()
        }
        drawPath(
            path = flamePath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, FlameAmber.copy(alpha = 0.85f), FlameOrange.copy(alpha = 0.95f)),
                startY = pt.y - flameH,
                endY = pt.y + 1.dp.toPx(),
            ),
        )
    }
}

/** 燃烧升腾的 100 颗火星、纸灰与极光星尘 */
@Composable
private fun BurnEmberLayer(burnProgress: Float) {
    val embers = remember {
        val rng = Random(2026_6666)
        List(100) { i ->
            val kind = when {
                i < 54 -> 0 // 炽热火星
                i < 82 -> 1 // 焦灰纸屑
                else -> 2   // 金彩星芒
            }
            EmberParticle(
                xFrac = 0.08f + rng.nextFloat() * 0.84f,
                birthAt = rng.nextFloat() * 0.96f,
                life = 0.24f + rng.nextFloat() * 0.36f,
                rise = 150f + rng.nextFloat() * 290f,
                swayAmp = 12f + rng.nextFloat() * 32f,
                swayFreq = 4f + rng.nextFloat() * 8f,
                size = when (kind) {
                    0 -> 1.8f + rng.nextFloat() * 3.0f
                    1 -> 3.0f + rng.nextFloat() * 5.2f
                    else -> 4.8f + rng.nextFloat() * 6.0f
                },
                spin = (rng.nextFloat() - 0.5f) * 420f,
                kind = kind,
            )
        }
    }

    Canvas(Modifier.fillMaxSize().zIndex(14f)) {
        val w = size.width
        val h = size.height
        val cardTop = h * 0.12f
        val cardHeight = h * 0.76f

        embers.forEach { e ->
            val age = (burnProgress - e.birthAt) / e.life
            if (age <= 0f || age >= 1f) return@forEach

            val fadeIn = (age * 6f).coerceIn(0f, 1f)
            val fadeOut = (1f - age * age).coerceIn(0f, 1f)
            val alpha = fadeIn * fadeOut

            val spawnY = cardTop + burnFrontY(e.xFrac, cardHeight, e.birthAt)
            val x = e.xFrac * w + sin(age * e.swayFreq) * e.swayAmp.dp.toPx()
            val y = spawnY - age * e.rise.dp.toPx()
            val center = Offset(x, y)
            val pxSize = e.size.dp.toPx() * (0.4f + 0.6f * fadeOut)

            when (e.kind) {
                0 -> {
                    val c = when {
                        age < 0.3f -> FlameCore
                        age < 0.65f -> FlameAmber
                        else -> FlameOrange
                    }
                    drawCircle(c.copy(alpha = alpha * 0.95f), (pxSize * 0.6f).coerceAtLeast(0.5f), center)
                    drawCircle(FlameOrange.copy(alpha = alpha * 0.28f), (pxSize * 1.4f).coerceAtLeast(1f), center)
                }
                1 -> rotate(e.spin * age, pivot = center) {
                    drawRoundRect(
                        color = Color(0xFF3E3430).copy(alpha = alpha * 0.80f),
                        topLeft = Offset(x - pxSize * 0.65f, y - pxSize * 0.35f),
                        size = Size(pxSize * 1.3f, pxSize * 0.7f),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    )
                }
                else -> rotate(e.spin * age * 0.4f, pivot = center) {
                    drawFourPointStar(center, pxSize, AuroraAmber.copy(alpha = alpha * 0.95f))
                }
            }
        }
    }
}

@Composable
private fun LetterPara(
    text: AnnotatedString,
    bottomSpace: Dp = 13.dp,
) {
    Text(
        text = text,
        color = TextBody,
        fontSize = 14.sp,
        lineHeight = 23.5.sp,
        modifier = Modifier.padding(bottom = bottomSpace),
    )
}

@Composable
private fun ModernLinkCard(
    icon: ImageVector,
    accent: Color,
    title: String,
    url: String,
    highlight: Boolean,
    onOpen: () -> Unit,
    onCopy: () -> Unit,
) {
    val bg = if (highlight) Color(0xFFF3F6FF) else PearlSoft
    val border = if (highlight) accent.copy(alpha = 0.38f) else PearlEdge
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(13.dp))
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                url.removePrefix("https://"),
                color = TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "复制链接", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
        Icon(
            Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = "打开链接",
            tint = accent,
            modifier = Modifier.padding(end = 6.dp).size(15.dp),
        )
    }
}

private fun AnnotatedString.Builder.highlightText(text: String) {
    withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Bold)) {
        append(text)
    }
}

private fun AnnotatedString.Builder.codeChip(text: String) {
    withStyle(
        SpanStyle(
            color = CodeFg,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            background = CodeBg,
        ),
    ) {
        append(" $text ")
    }
}

private fun DrawScope.drawFourPointStar(center: Offset, radius: Float, color: Color) {
    val safeR = radius.coerceAtLeast(0.5f)
    val inner = safeR * 0.26f
    val path = Path().apply {
        moveTo(center.x, center.y - safeR)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + safeR, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + safeR)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - safeR, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path, color = color)
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("影视车", text))
}
