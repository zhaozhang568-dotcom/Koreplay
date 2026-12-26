package com.github.tvbox.osc.mobile.ui.settings

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 设置 → 开源贡献者：沿用 Koreplay 原生设置体系（SettingsPage / SettingsGroup / SettingsRow），
 * 顶部以金属月桂勋章 + 真实头像叠列呈现荣誉感，每行配一枚独立金属徽章，少字克制、横竖屏自适应。
 */
@Composable
fun ContributorsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "无法打开链接，请使用浏览器访问", Toast.LENGTH_SHORT).show()
        }
    }

    var contributors by remember { mutableStateOf(ContributorsRepository.cached()) }
    LaunchedEffect(Unit) {
        contributors = ContributorsRepository.refresh()
    }
    val totalPrs = remember(contributors) { contributors.sumOf { it.prs.size } }
    val wide = settingsWide()

    SettingsPage(
        title = "开源贡献者",
        onBack = onBack,
        actions = {
            SettingsTopAction("GitHub", onClick = { openUrl(KOREPLAY_REPO_URL) })
        },
        aside = {
            ContributorsHeaderCard(
                contributors = contributors,
                totalPrs = totalPrs,
                onOpenProfile = openUrl,
            )
            if (wide) {
                CoBuildGroup(openUrl = openUrl)
            }
        },
    ) {
        SettingsGroup("贡献者") {
            contributors.forEachIndexed { index, profile ->
                ContributorRow(
                    profile = profile,
                    onOpenUrl = openUrl,
                )
                if (index < contributors.lastIndex) {
                    SettingsDivider(start = 68.dp)
                }
            }
        }
        if (!wide) {
            CoBuildGroup(openUrl = openUrl)
        }
    }
}

@Composable
private fun isDarkVisual(): Boolean {
    val scheme = MaterialTheme.colorScheme
    return if (settingsOnWallpaper()) scheme.onSurface.luminance() > 0.5f else scheme.background.luminance() < 0.4f
}

@Composable
private fun ContributorsHeaderCard(
    contributors: List<ContributorProfile>,
    totalPrs: Int,
    onOpenProfile: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkVisual()
    val onWallpaper = settingsOnWallpaper()
    val gold = if (dark) Color(0xFFE6C27A) else Color(0xFFB8862D)
    val shown = remember(contributors) { contributors.take(6) }
    val avatarSize = 38.dp
    val ring = 2.dp
    val step = 30.dp
    val totalWidth = if (shown.isEmpty()) 0.dp else avatarSize + step * (shown.size - 1)
    val ringBg = if (onWallpaper) scheme.background else scheme.surfaceContainer
    val cardShape = RoundedCornerShape(16.dp)
    val metallicBorder = Brush.verticalGradient(
        colors = listOf(
            gold.copy(alpha = if (dark) 0.34f else 0.28f),
            gold.copy(alpha = if (dark) 0.08f else 0.07f),
        ),
    )

    Spacer(Modifier.height(8.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(scheme.surfaceContainer)
            .border(
                width = if (onWallpaper) 1.dp else 0.75.dp,
                brush = if (onWallpaper) Brush.linearGradient(listOf(settingsBorder(), settingsBorder())) else metallicBorder,
                shape = cardShape,
            )
            .drawBehind {
                // 钟表盘般的细微径向光晕与同心刻线，低调托起顶部勋章
                val center = Offset(size.width * 0.5f, 54.dp.toPx())
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            gold.copy(alpha = if (dark) 0.16f else 0.11f),
                            gold.copy(alpha = if (dark) 0.04f else 0.03f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = size.width * 0.55f,
                    ),
                    radius = size.width * 0.55f,
                    center = center,
                )
                val lineColor = gold.copy(alpha = if (dark) 0.08f else 0.09f)
                listOf(48.dp, 76.dp, 108.dp).forEach { r ->
                    drawCircle(
                        color = lineColor,
                        radius = r.toPx(),
                        center = center,
                        style = Stroke(width = 0.6.dp.toPx()),
                    )
                }
            },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HeroHonorMedallion(
                dark = dark,
                modifier = Modifier.size(68.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Koreplay 开源荣誉",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${contributors.size} 位贡献者 · $totalPrs 次合入",
                fontSize = 12.5.sp,
                color = scheme.onSurfaceVariant,
            )
            if (shown.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .width(totalWidth)
                        .height(avatarSize),
                ) {
                    shown.forEachIndexed { index, profile ->
                        Box(
                            Modifier
                                .offset(x = step * index)
                                .size(avatarSize)
                                .clip(CircleShape)
                                .background(ringBg)
                                .padding(ring)
                                .clip(CircleShape)
                                .clickable { onOpenProfile(profile.profileUrl) },
                        ) {
                            ContributorAvatar(
                                profile = profile,
                                size = avatarSize - ring * 2,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "AGPL-3.0",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = gold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(gold.copy(alpha = if (dark) 0.13f else 0.10f))
                    .border(0.5.dp, gold.copy(alpha = 0.28f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 2.5.dp),
            )
        }
    }
}

/**
 * 顶部荣誉主勋章：矢量精绘香槟金月桂花环 + 精工倒角金属币 + 四芒星刻纹。
 */
@Composable
private fun HeroHonorMedallion(
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.52f
        val r = size.minDimension * 0.5f

        val goldHi = if (dark) Color(0xFFFFF0C4) else Color(0xFFF5D88C)
        val goldMid = if (dark) Color(0xFFE0B45A) else Color(0xFFC59332)
        val goldDeep = if (dark) Color(0xFF9C6D22) else Color(0xFF8A5D16)
        val enamelTop = if (dark) Color(0xFF262118) else Color(0xFFFFFAF0)
        val enamelBottom = if (dark) Color(0xFF14120E) else Color(0xFFF3E7CE)

        val metallic = Brush.linearGradient(
            colors = listOf(goldHi, goldMid, goldDeep),
            start = Offset(cx - r * 0.7f, cy - r * 0.7f),
            end = Offset(cx + r * 0.7f, cy + r * 0.7f),
        )

        // 1. 对称月桂花环（左右各 5 对细叶 + 弧茎）
        val wreathR = r * 0.80f
        val stemStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            brush = metallic,
            startAngle = 118f,
            sweepAngle = 114f,
            useCenter = false,
            topLeft = Offset(cx - wreathR, cy - wreathR),
            size = Size(wreathR * 2f, wreathR * 2f),
            style = stemStroke,
        )
        drawArc(
            brush = metallic,
            startAngle = -52f,
            sweepAngle = 114f,
            useCenter = false,
            topLeft = Offset(cx - wreathR, cy - wreathR),
            size = Size(wreathR * 2f, wreathR * 2f),
            style = stemStroke,
        )
        val leafAnglesLeft = listOf(134f, 155f, 176f, 197f, 218f)
        val leafAnglesRight = listOf(46f, 25f, 4f, -17f, -38f)
        val leafLen = r * 0.19f
        val leafWid = r * 0.075f
        leafAnglesLeft.forEach { deg ->
            drawLaurelPair(cx, cy, wreathR, deg, leafLen, leafWid, metallic, mirror = false)
        }
        leafAnglesRight.forEach { deg ->
            drawLaurelPair(cx, cy, wreathR, deg, leafLen, leafWid, metallic, mirror = true)
        }

        // 顶部小星点装饰
        drawCircle(
            brush = metallic,
            radius = 1.8.dp.toPx(),
            center = Offset(cx, cy - wreathR * 0.94f),
        )

        // 2. 中央精工金属币外圈与阴影
        val coinR = r * 0.56f
        drawCircle(
            color = Color.Black.copy(alpha = if (dark) 0.42f else 0.12f),
            radius = coinR,
            center = Offset(cx, cy + 2.dp.toPx()),
        )
        drawCircle(
            brush = metallic,
            radius = coinR,
            center = Offset(cx, cy),
        )

        // 3. 凹陷内盘（深色黑金 / 浅色象牙缎面）
        val innerR = coinR * 0.84f
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(enamelTop, enamelBottom),
                startY = cy - innerR,
                endY = cy + innerR,
            ),
            radius = innerR,
            center = Offset(cx, cy),
        )
        // 内圈精刻细线
        drawCircle(
            color = goldHi.copy(alpha = if (dark) 0.42f else 0.55f),
            radius = innerR * 0.86f,
            center = Offset(cx, cy),
            style = Stroke(width = 0.6.dp.toPx()),
        )

        // 4. 中央四芒星徽纹
        val starOuter = innerR * 0.62f
        val starInner = innerR * 0.18f
        val star = Path().apply {
            moveTo(cx, cy - starOuter)
            quadraticTo(cx + starInner * 0.55f, cy - starInner * 0.55f, cx + starOuter, cy)
            quadraticTo(cx + starInner * 0.55f, cy + starInner * 0.55f, cx, cy + starOuter)
            quadraticTo(cx - starInner * 0.55f, cy + starInner * 0.55f, cx - starOuter, cy)
            quadraticTo(cx - starInner * 0.55f, cy - starInner * 0.55f, cx, cy - starOuter)
            close()
        }
        drawPath(star, brush = metallic)

        // 左上角高光倒角弧，强化金属质感
        drawArc(
            color = Color.White.copy(alpha = if (dark) 0.55f else 0.70f),
            startAngle = 205f,
            sweepAngle = 62f,
            useCenter = false,
            topLeft = Offset(cx - coinR + 0.8.dp.toPx(), cy - coinR + 0.8.dp.toPx()),
            size = Size((coinR - 0.8.dp.toPx()) * 2f, (coinR - 0.8.dp.toPx()) * 2f),
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawLaurelPair(
    cx: Float,
    cy: Float,
    radius: Float,
    angleDeg: Float,
    len: Float,
    wid: Float,
    brush: Brush,
    mirror: Boolean,
) {
    val rad = angleDeg * PI / 180.0
    val px = cx + (radius * cos(rad)).toFloat()
    val py = cy + (radius * sin(rad)).toFloat()
    val tangent = if (mirror) angleDeg - 90f else angleDeg + 90f
    // 外叶与内叶各向茎两侧展开 28°
    listOf(-30f, 30f).forEach { spread ->
        rotate(degrees = tangent + spread, pivot = Offset(px, py)) {
            val leaf = Path().apply {
                moveTo(px, py)
                quadraticTo(px + len * 0.45f, py - wid, px + len, py)
                quadraticTo(px + len * 0.45f, py + wid, px, py)
                close()
            }
            drawPath(leaf, brush = brush)
        }
    }
}

@Composable
private fun ContributorRow(
    profile: ContributorProfile,
    onOpenUrl: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkVisual()
    val latestPr = profile.prs.firstOrNull()
    val showHandle = !profile.displayName.equals(profile.login, ignoreCase = true)
    val subtitle = when {
        latestPr == null -> ""
        profile.prs.size > 1 -> "${latestPr.title} 等 ${profile.prs.size} 项"
        else -> latestPr.title
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpenUrl(latestPr?.url ?: profile.profileUrl) }
            .heightIn(min = 64.dp)
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContributorAvatar(
            profile = profile,
            size = 40.dp,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onOpenUrl(profile.profileUrl) },
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.displayName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showHandle) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "@${profile.login}",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        ContributorMedalBadge(
            kind = profile.medal,
            dark = dark,
            modifier = Modifier.size(24.dp),
        )
        if (latestPr != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                "#${latestPr.number}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 26.dp),
            )
        }
        Spacer(Modifier.width(2.dp))
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 贡献者专属小型金属勋章：香槟金 / 铂金银 / 玫瑰铜 / 钛银四款精密金属质感，
 * 矢量微雕中央几何徽纹与左上角高光倒角，克制耐看。
 */
@Composable
private fun ContributorMedalBadge(
    kind: MedalKind,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val r = size.minDimension * 0.5f

        val (hi, mid, deep, faceTop, faceBot) = when (kind) {
            // 香槟金
            MedalKind.LaurelStar -> MetalPalette(
                hi = if (dark) Color(0xFFFFF0C2) else Color(0xFFF3D586),
                mid = if (dark) Color(0xFFE0B45A) else Color(0xFFC59332),
                deep = if (dark) Color(0xFF96681D) else Color(0xFF8C5F16),
                faceTop = if (dark) Color(0xFF282217) else Color(0xFFFFFAF0),
                faceBot = if (dark) Color(0xFF17130D) else Color(0xFFF3E6CA),
            )
            // 铂金银
            MedalKind.FacetDiamond -> MetalPalette(
                hi = if (dark) Color(0xFFF4F7FC) else Color(0xFFE2E8F2),
                mid = if (dark) Color(0xFFBAC5D8) else Color(0xFF94A3B8),
                deep = if (dark) Color(0xFF6B778C) else Color(0xFF64748B),
                faceTop = if (dark) Color(0xFF1D222B) else Color(0xFFF8FAFC),
                faceBot = if (dark) Color(0xFF12151B) else Color(0xFFE9EEF5),
            )
            // 玫瑰铜
            MedalKind.CrownCrest -> MetalPalette(
                hi = if (dark) Color(0xFFFFDFD2) else Color(0xFFF1C4B2),
                mid = if (dark) Color(0xFFD99A82) else Color(0xFFC07A60),
                deep = if (dark) Color(0xFF8F543F) else Color(0xFF8A4E38),
                faceTop = if (dark) Color(0xFF271D1A) else Color(0xFFFFF7F4),
                faceBot = if (dark) Color(0xFF16110F) else Color(0xFFF5E3DC),
            )
            // 钛金蓝银
            MedalKind.ShieldSpark -> MetalPalette(
                hi = if (dark) Color(0xFFDCEBFF) else Color(0xFFC8DDF8),
                mid = if (dark) Color(0xFF93B3DB) else Color(0xFF6F93BF),
                deep = if (dark) Color(0xFF526D91) else Color(0xFF49668A),
                faceTop = if (dark) Color(0xFF18202B) else Color(0xFFF4F8FE),
                faceBot = if (dark) Color(0xFF10151C) else Color(0xFFE3ECF8),
            )
        }

        val rimBrush = Brush.linearGradient(
            colors = listOf(hi, mid, deep),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height),
        )

        // 外圈金属框 + 凹陷内盘
        drawCircle(brush = rimBrush, radius = r, center = Offset(cx, cy))
        val innerR = r * 0.80f
        drawCircle(
            brush = Brush.verticalGradient(listOf(faceTop, faceBot)),
            radius = innerR,
            center = Offset(cx, cy),
        )

        // 中心微雕徽纹
        val g = innerR * 0.58f
        when (kind) {
            MedalKind.LaurelStar -> {
                val p = Path().apply {
                    val s = g * 0.30f
                    moveTo(cx, cy - g)
                    quadraticTo(cx + s * 0.5f, cy - s * 0.5f, cx + g, cy)
                    quadraticTo(cx + s * 0.5f, cy + s * 0.5f, cx, cy + g)
                    quadraticTo(cx - s * 0.5f, cy + s * 0.5f, cx - g, cy)
                    quadraticTo(cx - s * 0.5f, cy - s * 0.5f, cx, cy - g)
                    close()
                }
                drawPath(p, brush = rimBrush)
            }
            MedalKind.FacetDiamond -> {
                val p = Path().apply {
                    moveTo(cx, cy - g)
                    lineTo(cx + g * 0.82f, cy)
                    lineTo(cx, cy + g)
                    lineTo(cx - g * 0.82f, cy)
                    close()
                }
                drawPath(p, brush = rimBrush)
            }
            MedalKind.CrownCrest -> {
                val p = Path().apply {
                    moveTo(cx - g * 0.85f, cy + g * 0.52f)
                    lineTo(cx - g * 0.92f, cy - g * 0.38f)
                    lineTo(cx - g * 0.34f, cy + g * 0.04f)
                    lineTo(cx, cy - g * 0.68f)
                    lineTo(cx + g * 0.34f, cy + g * 0.04f)
                    lineTo(cx + g * 0.92f, cy - g * 0.38f)
                    lineTo(cx + g * 0.85f, cy + g * 0.52f)
                    close()
                }
                drawPath(p, brush = rimBrush)
            }
            MedalKind.ShieldSpark -> {
                val p = Path().apply {
                    moveTo(cx, cy - g * 0.92f)
                    lineTo(cx + g * 0.78f, cy - g * 0.52f)
                    lineTo(cx + g * 0.66f, cy + g * 0.25f)
                    quadraticTo(cx, cy + g * 0.96f, cx, cy + g * 0.96f)
                    quadraticTo(cx, cy + g * 0.96f, cx - g * 0.66f, cy + g * 0.25f)
                    lineTo(cx - g * 0.78f, cy - g * 0.52f)
                    close()
                }
                drawPath(
                    p,
                    brush = rimBrush,
                    style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round),
                )
                drawCircle(brush = rimBrush, radius = g * 0.22f, center = Offset(cx, cy - g * 0.05f))
            }
        }

        // 左上角高光弧线
        drawArc(
            color = Color.White.copy(alpha = if (dark) 0.50f else 0.68f),
            startAngle = 205f,
            sweepAngle = 60f,
            useCenter = false,
            topLeft = Offset(0.6.dp.toPx(), 0.6.dp.toPx()),
            size = Size(size.width - 1.2.dp.toPx(), size.height - 1.2.dp.toPx()),
            style = Stroke(width = 0.8.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private data class MetalPalette(
    val hi: Color,
    val mid: Color,
    val deep: Color,
    val faceTop: Color,
    val faceBot: Color,
)

@Composable
private fun CoBuildGroup(openUrl: (String) -> Unit) {
    SettingsGroup(
        title = "参与共建",
        footer = "PR 合入后将自动同步至名单",
    ) {
        SettingsRow(
            icon = Icons.Rounded.Code,
            iconColor = SettingsTint.Indigo,
            title = "提交 Pull Request",
            value = "GitHub",
            onClick = { openUrl(KOREPLAY_PULLS_URL) },
        )
        SettingsRow(
            icon = Icons.Rounded.BugReport,
            iconColor = SettingsTint.Teal,
            title = "反馈问题与建议",
            value = "Issues",
            divider = false,
            onClick = { openUrl(KOREPLAY_NEW_ISSUE_URL) },
        )
    }
}

/**
 * 真实 GitHub 头像渲染：
 * - 内置贡献者直接秒开打包在 assets/contributors/ 中的真实 GitHub 头像；
 * - 叠放远端 AsyncImage，网络可达时同步最新头像并承载未来新合入的贡献者；
 * - 0.5dp 极细描边保证浅底头像在浅色模式下边界清晰。
 */
@Composable
private fun ContributorAvatar(
    profile: ContributorProfile,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val localBitmap: ImageBitmap? = remember(profile.localAssetPath) {
        val assetPath = profile.localAssetPath ?: return@remember null
        runCatching {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull()
    }
    val remoteModel = rememberPicModelFade(profile.avatarUrl.takeIf { it.isNotBlank() }, sizePx = 160)
    val initial = remember(profile.displayName) {
        profile.displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
    }

    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(scheme.onSurface.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center,
    ) {
        if (localBitmap != null) {
            Image(
                bitmap = localBitmap,
                contentDescription = profile.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                initial,
                fontSize = (size.value * 0.38f).sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
            )
        }
        if (remoteModel != null) {
            AsyncImage(
                model = remoteModel,
                contentDescription = profile.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.65f), CircleShape),
        )
    }
}
