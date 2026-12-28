package com.github.tvbox.osc.mobile.ext.audio.ui

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.reading.ui.AudioWaveBars
import com.github.tvbox.osc.mobile.reading.ui.ReadingCoverColors
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.player.ListeningCover
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * QQ 音乐 × 网易云音乐旗舰流光背景：
 * - API 31+ 叠加大幅柔焦封面底图，低版本以提取主题三色平滑过渡
 * - 双极光流体渐变全程使用 drawRect（彻底杜绝任何生硬裁切圆边）
 * - 丝绒对比度压暗幕布保证亮色封面下所有文字、图标与控件均具备极致可读性
 */
@Composable
internal fun AudioAuroraBackdrop(
    cover: String,
    colors: ReadingCoverColors,
    playing: Boolean,
    content: @Composable () -> Unit,
) {
    val flow = rememberInfiniteTransition(label = "auroraFlow")
    val drift by flow.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "auroraDrift",
    )
    val glowAlpha by flow.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.34f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "auroraPulse",
    )

    val activeGlow = if (playing) glowAlpha else 0.16f
    val orbX1 = 0.24f + 0.08f * cos(drift)
    val orbY1 = 0.22f + 0.06f * sin(drift)
    val orbX2 = 0.78f - 0.08f * sin(drift)
    val orbY2 = 0.72f + 0.06f * cos(drift)

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        colors.primary,
                        colors.secondary,
                        Color(0xFF0A0B10),
                    ),
                ),
            ),
    ) {
        if (cover.isNotBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(
                model = rememberPicModel(cover),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.28f
                        scaleY = 1.28f
                        alpha = 0.42f
                    }
                    .blur(62.dp),
            )
        }

        // 流光极光双光晕（全部使用 drawRect 覆盖全屏，零圆形硬边伪影）
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = activeGlow),
                                colors.accent.copy(alpha = activeGlow * 0.35f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * orbX1, size.height * orbY1),
                            radius = size.maxDimension * 0.78f,
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.primary.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * orbX2, size.height * orbY2),
                            radius = size.maxDimension * 0.72f,
                        ),
                    )
                },
        )

        // 丝绒渐变对比压暗层（无论封面多亮，前景白字均清晰锐利）
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x66090A10),
                        0.42f to Color(0x780B0C14),
                        0.76f to Color(0xB8090A10),
                        1.0f to Color(0xE007080D),
                    ),
                ),
        )

        content()
    }
}

/**
 * 网易云音乐旗舰级 3D 黑胶唱机舞台（与 GalleryCoverStage 保持完全一致的固定尺寸容器，切模式零位移）：
 * - 宽幅柔和棚拍各向异性黑胶反光 + 42 圈精雕微音轨 + 实体分轨暗带 + 凹陷中心唱片贴标与精工轴孔
 * - 精工弯曲拉丝钛银机械唱臂：播放时精准落针于黑胶音轨正中（0°），暂停时优雅抬臂完全离开盘面（-28°）
 * - 旋转角度由外部持久化传入，黑胶/封面来回切换时角度连续不断层
 */
@Composable
internal fun VinylTurntableStage(
    cover: String,
    accent: Color,
    playing: Boolean,
    discAngle: Float,
    stageSize: Dp,
) {
    // 唱臂落针/抬臂阻尼弹簧动画：0° 精准落于音轨中段，-28° 完全旋出黑胶外缘悬停
    val armAngle by animateFloatAsState(
        targetValue = if (playing) 0f else -28f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessLow),
        label = "tonearmAngle",
    )

    // 播放时的极轻呼吸声波光环
    val waveTransition = rememberInfiniteTransition(label = "vinylWave")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

    // 精确几何比例（相对 stageSize）：
    // 唱片中心位于 (0.50, 0.55)，半径 0.37 * stageSize -> 顶边 0.18，底边 0.92
    // 唱臂轴承位于 (0.50, 0.075)，落在唱片正上方留出呼吸空间
    val discDiameter = stageSize * 0.74f
    val haloDiameter = discDiameter + 18.dp
    val artDiameter = discDiameter * 0.60f
    val discOffsetY = stageSize * 0.05f

    Box(
        modifier = Modifier.size(stageSize),
        contentAlignment = Alignment.Center,
    ) {
        // 1. 呼吸微声波外圈（仅播放时柔光扩散）
        if (playing) {
            Canvas(
                Modifier
                    .offset(y = discOffsetY)
                    .size(haloDiameter + 34.dp),
            ) {
                val baseR = haloDiameter.toPx() * 0.5f
                val maxExpand = 17.dp.toPx()
                for (ring in 0..1) {
                    val p = (wavePhase + ring * 0.5f) % 1f
                    val r = baseR + p * maxExpand
                    val a = ((1f - p) * 0.26f).coerceIn(0f, 0.26f)
                    drawCircle(
                        color = accent.copy(alpha = a),
                        radius = r,
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                }
            }
        }

        // 2. 磨砂亚克力托盘环 + 3D 实体黑胶盘 + 中心旋转专辑贴标
        Box(
            modifier = Modifier
                .offset(y = discOffsetY)
                .size(haloDiameter),
            contentAlignment = Alignment.Center,
        ) {
            // 外圈柔雾亚克力托环（顶光渐亮描边）
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.055f))
                    .border(
                        width = 0.9.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.22f),
                                Color.White.copy(alpha = 0.07f),
                                Color.White.copy(alpha = 0.14f),
                            ),
                        ),
                        shape = CircleShape,
                    ),
            )

            // 实体 3D 黑胶唱片盘
            Box(
                Modifier
                    .size(discDiameter)
                    .shadow(24.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                // 写实黑胶盘面：深邃黑胶基底 + 42 圈微音轨 + 分轨暗环 + 宽幅丝滑棚拍斜向反光
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension / 2f

                    // 深黑乙烯基底色（带外沿高光微倒角与内圈深沉收束）
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.00f to Color(0xFF15161C),
                            0.58f to Color(0xFF101116),
                            0.64f to Color(0xFF181920),
                            0.93f to Color(0xFF0B0C10),
                            0.97f to Color(0xFF1E2028),
                            1.00f to Color(0xFF0A0B0E),
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )

                    // 40 圈超细腻同心黑胶音轨 + 真实 LP 曲目分轨宽暗沟
                    val innerTrack = radius * 0.635f
                    val outerTrack = radius * 0.948f
                    val grooveCount = 40
                    val step = (outerTrack - innerTrack) / grooveCount
                    for (i in 0..grooveCount) {
                        val r = innerTrack + i * step
                        // 模拟真实 LP 唱片上的两道静音分轨暗圈
                        val isTrackGap = i == 14 || i == 28
                        val alpha = when {
                            isTrackGap -> 0.015f
                            i == 0 || i == grooveCount -> 0.13f
                            i % 4 == 0 -> 0.068f
                            else -> 0.032f
                        }
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = r,
                            center = center,
                            style = Stroke(width = if (isTrackGap) 1.8f else 0.75f),
                        )
                    }

                    // 宽幅丝滑棚拍对角高光（柔和羽化，杜绝尖锐切块感）
                    rotate(degrees = -34f, pivot = center) {
                        drawCircle(
                            brush = Brush.sweepGradient(
                                0.00f to Color.Transparent,
                                0.05f to Color.White.copy(alpha = 0.035f),
                                0.12f to Color.White.copy(alpha = 0.115f),
                                0.17f to Color.White.copy(alpha = 0.155f),
                                0.23f to Color.White.copy(alpha = 0.085f),
                                0.30f to Color.White.copy(alpha = 0.02f),
                                0.38f to Color.Transparent,
                                0.50f to Color.Transparent,
                                0.56f to Color.White.copy(alpha = 0.035f),
                                0.63f to Color.White.copy(alpha = 0.12f),
                                0.68f to Color.White.copy(alpha = 0.16f),
                                0.74f to Color.White.copy(alpha = 0.08f),
                                0.81f to Color.White.copy(alpha = 0.02f),
                                0.89f to Color.Transparent,
                                1.00f to Color.Transparent,
                                center = center,
                            ),
                            radius = radius * 0.96f,
                            center = center,
                        )
                    }

                    // 内圈收尾亮面环（Run-out groove）+ 外沿柔光边线
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.55f),
                        radius = radius * 0.625f,
                        center = center,
                        style = Stroke(width = 3.5f),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.14f),
                        radius = radius - 1f,
                        center = center,
                        style = Stroke(width = 1.2f),
                    )
                }

                // 中心旋转专辑贴标（深色凹陷卡口，告别生硬白圈）
                Box(
                    Modifier
                        .size(artDiameter)
                        .graphicsLayer { rotationZ = discAngle }
                        .clip(CircleShape)
                        .border(2.5.dp, Color(0xFF0E0F14), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    ListeningCover(
                        cover = cover,
                        modifier = Modifier.fillMaxSize(),
                        radius = artDiameter / 2,
                    )
                    // 极细暗影内圈让封面自然沉入黑胶贴标槽
                    Box(
                        Modifier
                            .fillMaxSize()
                            .border(1.2.dp, Color.Black.copy(alpha = 0.35f), CircleShape),
                    )
                }

                // 极克制的中心转轴金属微环（不遮挡封面主视觉，同时赋予真实实体唱片灵魂）
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA101218))
                        .border(0.8.dp, Color.White.copy(alpha = 0.30f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(3.5.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF090A0E)),
                    )
                }
            }
        }

        // 3. 精工拉丝钛银弯曲机械唱臂（覆盖整块 stageSize 坐标系，旋转永不裁切）
        SculptedTonearm(
            angleDegrees = armAngle,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * 网易云旗舰级精工弯曲机械唱臂：
 * - 使用与盘面同尺寸的全画幅坐标系（pivot 在 (0.50, 0.075)）
 * - 0° 时唱头精准落在 1:45 方向黑胶音轨正中（半径 0.305 * S）
 * - -28° 时整根唱臂优雅旋出黑胶外缘悬停于右侧留白区（半径 0.47 * S > 0.40 * S）
 */
@Composable
private fun SculptedTonearm(
    angleDegrees: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val pivot = Offset(size.width * 0.50f, size.height * 0.075f)
        val armStroke = (s * 0.020f).coerceIn(5.5f, 9.5f)

        // 先画旋转中的唱臂与唱头（围绕精密轴承圆心 pivot 旋转）
        rotate(degrees = angleDegrees, pivot = pivot) {
            // 顺滑弯曲管身路径（使用贝塞尔圆滑转弯，告别生硬折棍感）
            val bendControl = Offset(pivot.x + s * 0.175f, pivot.y + s * 0.155f)
            val armEnd = Offset(pivot.x + s * 0.215f, pivot.y + s * 0.245f)
            val armPath = Path().apply {
                moveTo(pivot.x, pivot.y)
                quadraticTo(bendControl.x, bendControl.y, armEnd.x, armEnd.y)
            }

            // 唱臂投射柔影
            val shadowPath = Path().apply {
                moveTo(pivot.x + 3.5f, pivot.y + 6f)
                quadraticTo(bendControl.x + 3.5f, bendControl.y + 6f, armEnd.x + 3.5f, armEnd.y + 6f)
            }
            drawPath(
                path = shadowPath,
                color = Color(0x52000000),
                style = Stroke(width = armStroke * 1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            // 钛银金属主臂管
            val metalBrush = Brush.linearGradient(
                listOf(Color(0xFFF4F6FB), Color(0xFFBFC5D4), Color(0xFFE7EBF5), Color(0xFF9AA1B2)),
                start = pivot,
                end = armEnd,
            )
            drawPath(
                path = armPath,
                brush = metalBrush,
                style = Stroke(width = armStroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            // 管身顶面纤细高光脊线
            val sheenPath = Path().apply {
                moveTo(pivot.x - 0.8f, pivot.y - 0.8f)
                quadraticTo(bendControl.x - 0.8f, bendControl.y - 0.8f, armEnd.x - 0.8f, armEnd.y - 0.8f)
            }
            drawPath(
                path = sheenPath,
                color = Color.White.copy(alpha = 0.72f),
                style = Stroke(width = armStroke * 0.24f, cap = StrokeCap.Round),
            )

            // 精工唱头总成（沿唱臂末端切向自然倾斜约 24°，贴合黑胶音轨切线！）
            val headPivot = armEnd
            rotate(degrees = 20f, pivot = headPivot) {
                val collarW = armStroke * 1.45f
                val collarH = armStroke * 1.35f
                val headW = armStroke * 2.55f
                val headH = armStroke * 4.4f

                // 唱头柔影
                drawRoundRect(
                    color = Color(0x5A000000),
                    topLeft = Offset(headPivot.x - headW * 0.5f + 3f, headPivot.y + 4f),
                    size = Size(headW, headH),
                    cornerRadius = CornerRadius(4.5f, 4.5f),
                )
                // 银色衔接套环
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF9EA4B4), Color(0xFFF5F7FC), Color(0xFF8C92A3)),
                        startX = headPivot.x - collarW * 0.5f,
                        endX = headPivot.x + collarW * 0.5f,
                    ),
                    topLeft = Offset(headPivot.x - collarW * 0.5f, headPivot.y - collarH * 0.4f),
                    size = Size(collarW, collarH),
                    cornerRadius = CornerRadius(3f, 3f),
                )
                // 炭黑磨砂唱头壳体
                val headTop = Offset(headPivot.x - headW * 0.5f, headPivot.y + collarH * 0.35f)
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFF474C5B), Color(0xFF242731), Color(0xFF14161D)),
                        start = headTop,
                        end = Offset(headTop.x + headW, headTop.y + headH),
                    ),
                    topLeft = headTop,
                    size = Size(headW, headH),
                    cornerRadius = CornerRadius(4.5f, 4.5f),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.28f),
                    topLeft = headTop,
                    size = Size(headW, headH),
                    cornerRadius = CornerRadius(4.5f, 4.5f),
                    style = Stroke(width = 1f),
                )
                // 唱头双条微银精雕刻度线
                val barStartX = headTop.x + headW * 0.24f
                val barEndX = headTop.x + headW * 0.76f
                drawLine(
                    color = Color(0xFFE6EAF5).copy(alpha = 0.80f),
                    start = Offset(barStartX, headTop.y + headH * 0.38f),
                    end = Offset(barEndX, headTop.y + headH * 0.38f),
                    strokeWidth = 1.6f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFFE6EAF5).copy(alpha = 0.50f),
                    start = Offset(barStartX, headTop.y + headH * 0.58f),
                    end = Offset(barEndX, headTop.y + headH * 0.58f),
                    strokeWidth = 1.4f,
                    cap = StrokeCap.Round,
                )
                // 底部微金唱针尖
                drawCircle(
                    color = Color(0xFFE5C896),
                    radius = armStroke * 0.24f,
                    center = Offset(headPivot.x, headTop.y + headH - 3f),
                )
            }
        }

        // 顶部固定精密轴承圆盘座（不随唱臂倾斜，始终居正上方居中）
        val haloR = (s * 0.062f).coerceIn(18f, 28f)
        val baseR = haloR * 0.68f
        drawCircle(color = Color.White.copy(alpha = 0.11f), radius = haloR, center = pivot)
        drawCircle(
            color = Color.White.copy(alpha = 0.18f),
            radius = haloR,
            center = pivot,
            style = Stroke(width = 1f),
        )
        drawCircle(color = Color(0x50000000), radius = baseR + 2f, center = pivot + Offset(0f, 2.5f))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFFFFFFF), Color(0xFFD5DAE5), Color(0xFF83899A)),
                center = pivot - Offset(baseR * 0.28f, baseR * 0.28f),
                radius = baseR * 1.35f,
            ),
            radius = baseR,
            center = pivot,
        )
        drawCircle(color = Color(0xFF242733), radius = baseR * 0.45f, center = pivot)
        drawCircle(color = Color(0xFFECEFF7), radius = baseR * 0.20f, center = pivot)
    }
}

/**
 * QQ 音乐美术馆大封面模式：
 * 外层严格占满与 VinylTurntableStage 相同的 `stageSize × stageSize`（彻底消除切换时的位移与抖动！）
 */
@Composable
internal fun GalleryCoverStage(
    cover: String,
    accent: Color,
    playing: Boolean,
    stageSize: Dp,
) {
    val scale by animateFloatAsState(
        targetValue = if (playing) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow),
        label = "galleryScale",
    )
    val coverSide = (stageSize * 0.84f).coerceIn(148.dp, 316.dp)
    Box(
        modifier = Modifier.size(stageSize),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(coverSide)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center,
        ) {
            ListeningCover(
                cover = cover,
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = if (playing) 28.dp else 14.dp,
                        shape = RoundedCornerShape(22.dp),
                        ambientColor = Color.Black,
                        spotColor = Color.Black,
                    ),
                radius = 22.dp,
            )
            if (playing) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x880B0C12))
                        .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    AudioWaveBars(playing = true, color = accent, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}
