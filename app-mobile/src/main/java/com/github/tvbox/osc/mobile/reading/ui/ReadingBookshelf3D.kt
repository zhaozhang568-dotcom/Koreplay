package com.github.tvbox.osc.mobile.reading.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.ui.image.picSampleRequest
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 单本实体书的离线纹理（高清正面封面 + 纸质织布手工装帧书脊） */
private data class BookVolumeTextures(
    val coverBmp: Bitmap,
    val spineBmp: Bitmap,
)

/** 每帧记录书本命中区域（逆序命中检测，点击任何书脊或展卷封面 100% 精准） */
private data class BookHitRect(
    val index: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** 预分配绘制 Scratch，杜绝 120fps 滑动与展卷动画中的 GC 分配 */
private class Book3DScratch {
    val polyMatrix = Matrix()
    val srcPts = FloatArray(8)
    val dstPts = FloatArray(8)
    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val path = Path()
}

/**
 * 典藏级实体实木书架（纯出版装帧美学 + 统一连续数学运动引擎）：
 * - 默认全部以立式实体书脊自然排列于胡桃木层板上（绝不强行展开第一本），
 *   每卷书根据封面提取雅致低饱和装帧色，随机呈现 4 种经典出版装帧版式（宣纸题签 / 布面烫金 / 书腰双色 / 线装古卷）与细微纸纹肌理；
 * - 统一连续坐标与双状态平滑交接（`prevExpanded` 收拢与 `expanded` 展卷同步插值），
 *   切换任意书籍时书排丝滑让位、零抖动、零跳变；
 * - 极简克制的书阁排版：去掉厚重胶囊按钮与多余引导文案，保留纯粹的「书架 / 画廊」文字切页与底部铭牌。
 */
@Composable
internal fun ReadingWoodenBookshelf(
    title: String,
    items: List<ReadingItem>,
    allCount: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    editing: Boolean,
    onToggleEdit: () -> Unit,
    onSwitchToGallery: () -> Unit,
    bottomPadding: Dp,
    domain: ReadingDomain,
    progressHint: (ReadingItem) -> String?,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
    onRemove: (ReadingItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchOpen by rememberSaveable { mutableStateOf(false) }

    // 连续滚动游标（初始居中于书排偏中，所有书默认立式陈列，不默认展开第一本）
    var scrollIndex by remember {
        mutableFloatStateOf(
            when {
                items.size >= 5 -> 2f
                items.size >= 3 -> 1f
                else -> 0f
            },
        )
    }
    val scrollAnim = remember { Animatable(scrollIndex) }

    // 双状态平滑交接：切换展开书本时，旧书平滑合回书脊，新书平滑旋出封面，彻底告别抖动！
    var expandedIndex by rememberSaveable { mutableIntStateOf(-1) }
    var expandProgress by remember { mutableFloatStateOf(0f) }
    var prevExpandedIndex by remember { mutableIntStateOf(-1) }
    var prevExpandProgress by remember { mutableFloatStateOf(0f) }

    val transitionAnim = remember { Animatable(0f) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var expandJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(items.size) {
        if (items.isEmpty()) {
            scrollIndex = 0f
            expandedIndex = -1
            expandProgress = 0f
            prevExpandedIndex = -1
            prevExpandProgress = 0f
        } else {
            val maxIdx = items.lastIndex.toFloat()
            if (scrollIndex > maxIdx) {
                scrollIndex = maxIdx
                scrollAnim.snapTo(maxIdx)
            }
            if (expandedIndex >= items.size) {
                expandedIndex = -1
                expandProgress = 0f
            }
            if (prevExpandedIndex >= items.size) {
                prevExpandedIndex = -1
                prevExpandProgress = 0f
            }
        }
    }

    val textureMap = remember { mutableStateMapOf<String, BookVolumeTextures>() }
    val centerIdx = scrollIndex.roundToInt().coerceIn(0, (items.size - 1).coerceAtLeast(0))

    // 预加载当前可视区附近前后 8 卷封面与装帧书脊纹理
    LaunchedEffect(items, centerIdx) {
        if (items.isEmpty()) return@LaunchedEffect
        val from = (centerIdx - 8).coerceAtLeast(0)
        val to = (centerIdx + 8).coerceAtMost(items.lastIndex)
        for (i in from..to) {
            val item = items[i]
            val key = item.sourceKey + "/" + item.id
            if (textureMap.containsKey(key)) continue
            launch {
                textureMap[key] = buildBookVolumeTextures(context, item)
            }
        }
    }

    fun collapseBook() {
        if (expandedIndex < 0 && prevExpandedIndex < 0) return
        val closingIdx = expandedIndex
        val startP = expandProgress
        expandedIndex = -1
        expandProgress = 0f
        prevExpandedIndex = closingIdx
        prevExpandProgress = startP
        expandJob?.cancel()
        expandJob = scope.launch {
            transitionAnim.snapTo(startP)
            transitionAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
            ) {
                prevExpandProgress = value
            }
            prevExpandedIndex = -1
            prevExpandProgress = 0f
        }
    }

    fun selectAndExpand(targetIdx: Int) {
        if (targetIdx !in items.indices) return
        if (targetIdx == expandedIndex && expandProgress > 0.85f) {
            if (!editing) onOpen(items[targetIdx])
            return
        }
        val oldIdx = expandedIndex
        val oldStart = if (oldIdx in items.indices && oldIdx != targetIdx) expandProgress else 0f
        val newStart = if (oldIdx == targetIdx) expandProgress else 0f

        prevExpandedIndex = if (oldStart > 0.01f) oldIdx else -1
        prevExpandProgress = oldStart
        expandedIndex = targetIdx
        expandProgress = newStart

        val startScroll = scrollIndex
        val targetScroll = targetIdx.toFloat()

        scrollJob?.cancel()
        expandJob?.cancel()
        // 单一共享动画驱动 scrollIndex + 旧书合拢 + 新书展卷：三者严丝合缝同步，绝无撕扯与抖动！
        expandJob = scope.launch {
            transitionAnim.snapTo(0f)
            transitionAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
            ) {
                val t = value
                scrollIndex = startScroll + (targetScroll - startScroll) * t
                expandProgress = newStart + (1f - newStart) * t
                if (prevExpandedIndex >= 0) {
                    prevExpandProgress = oldStart * (1f - t)
                }
            }
            prevExpandedIndex = -1
            prevExpandProgress = 0f
        }
    }

    fun stepBook(delta: Int) {
        if (items.isEmpty()) return
        val base = if (expandedIndex in items.indices) expandedIndex else centerIdx
        val next = (base + delta).coerceIn(0, items.lastIndex)
        if (expandedIndex in items.indices) {
            selectAndExpand(next)
        } else {
            scrollJob?.cancel()
            scrollJob = scope.launch {
                scrollAnim.updateBounds(null, null)
                scrollAnim.snapTo(scrollIndex)
                scrollAnim.animateTo(
                    targetValue = next.toFloat(),
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                ) { scrollIndex = value }
            }
        }
    }

    SystemBarIconClaim(lightIcons = true)

    val wallTop = Color(0xFF563F30)
    val wallMid = Color(0xFF4A3527)
    val wallBottom = Color(0xFF3E2B1F)
    val sealAccent = when (domain) {
        ReadingDomain.Novel -> Color(0xFFC24B32)
        ReadingDomain.Comic -> Color(0xFFC94F68)
        ReadingDomain.Audio -> Color(0xFFC27934)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(wallTop, wallMid, wallBottom)))
            .drawBehind {
                // 极克制的暖灯展厅漫射，不喧宾夺主
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x28F6E0BE), Color(0x0CD4B086), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.34f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = bottomPadding),
        ) {
            MinimalShelfTopBar(
                title = title,
                count = allCount,
                editing = editing,
                searchOpen = searchOpen,
                hasEnoughForSearch = allCount >= 4,
                onBack = onBack,
                onSwitchToGallery = onSwitchToGallery,
                onToggleSearch = {
                    searchOpen = !searchOpen
                    if (!searchOpen) onQueryChange("")
                },
                onToggleEdit = onToggleEdit,
            )

            AnimatedVisibility(visible = searchOpen || query.isNotEmpty()) {
                MinimalShelfSearchBar(
                    query = query,
                    accent = sealAccent,
                    onQueryChange = onQueryChange,
                )
            }

            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Outlined.Bookmarks,
                            contentDescription = null,
                            tint = Color(0xFFD9C3A8).copy(alpha = 0.65f),
                            modifier = Modifier.size(34.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = if (allCount == 0) {
                                "书架尚空\n在${domain.label}详情或阅读页收藏的作品将陈列于此"
                            } else {
                                "未找到与「$query」匹配的藏书"
                            },
                            color = Color(0xFFDDC9B0),
                            fontSize = 13.5.sp,
                            lineHeight = 22.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                return@Column
            }

            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val stageW = maxWidth
                val stageH = maxHeight
                val wide = stageW >= 540.dp && stageW > stageH
                val footerHeight = if (wide) 96.dp else 148.dp
                val scratch = remember { Book3DScratch() }
                val latestHitRects = remember { ArrayList<BookHitRect>(20) }

                // 预先计算每卷书的确定性比例参数（高度参差 + 书脊厚薄变化）
                val heightFactors = remember(items) { FloatArray(items.size) { deterministicHeightFactor(items[it].id) } }
                val thicknessFactors = remember(items) { FloatArray(items.size) { deterministicThicknessFactor(items[it].id) } }

                Box(Modifier.fillMaxSize()) {
                    // ================= 统一连续坐标 3D 实体书架 Canvas =================
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = footerHeight)
                            .pointerInput(items.size, editing, wide) {
                                val touchSlop = viewConfiguration.touchSlop
                                val decay = exponentialDecay<Float>(frictionMultiplier = 1.85f)

                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    scrollJob?.cancel()
                                    val startPos = down.position
                                    var lastX = startPos.x
                                    var dragging = false
                                    val vt = VelocityTracker()
                                    vt.addPosition(down.uptimeMillis, startPos)

                                    val wPx = size.width.toFloat().coerceAtLeast(1f)
                                    val hPx = size.height.toFloat().coerceAtLeast(1f)
                                    val maxBookH = computeShelfBookHeightPx(wPx, hPx, wide)
                                    val avgStep = maxBookH * 0.22f

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        vt.addPosition(change.uptimeMillis, change.position)

                                        if (!change.pressed) {
                                            if (!dragging) {
                                                val hit = hitTestBook(startPos, latestHitRects)
                                                when {
                                                    hit < 0 -> collapseBook()
                                                    hit == expandedIndex && expandProgress > 0.78f -> {
                                                        if (!editing) onOpen(items[hit])
                                                    }
                                                    else -> selectAndExpand(hit)
                                                }
                                            } else if (items.size > 1) {
                                                val maxIdx = items.lastIndex.toFloat()
                                                val vxPx = vt.calculateVelocity().x
                                                val vIndex = -vxPx / avgStep.coerceAtLeast(1f)
                                                scrollJob = scope.launch {
                                                    scrollAnim.updateBounds(null, null)
                                                    scrollAnim.snapTo(scrollIndex)
                                                    if (scrollIndex < 0f || scrollIndex > maxIdx) {
                                                        scrollAnim.animateTo(
                                                            targetValue = scrollIndex.coerceIn(0f, maxIdx),
                                                            animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
                                                        ) { scrollIndex = value }
                                                    } else {
                                                        scrollAnim.updateBounds(0f, maxIdx)
                                                        scrollAnim.animateDecay(vIndex, decay) {
                                                            scrollIndex = value
                                                        }
                                                    }
                                                }
                                            }
                                            break
                                        }

                                        val cur = change.position
                                        val dx = cur.x - startPos.x
                                        val dy = cur.y - startPos.y
                                        if (!dragging && hypot(dx, dy) > touchSlop) {
                                            if (abs(dx) >= abs(dy) * 0.7f) {
                                                dragging = true
                                                if (expandedIndex >= 0) collapseBook()
                                            }
                                        }
                                        if (dragging) {
                                            change.consume()
                                            val stepDx = cur.x - lastX
                                            lastX = cur.x
                                            val maxIdx = items.lastIndex.toFloat().coerceAtLeast(0f)
                                            scrollIndex = (scrollIndex - stepDx / avgStep.coerceAtLeast(1f))
                                                .coerceIn(-0.45f, maxIdx + 0.45f)
                                        }
                                    }
                                }
                            },
                    ) {
                        val wf = size.width
                        val hf = size.height
                        val cx = wf * 0.5f

                        val maxBookH = computeShelfBookHeightPx(wf, hf, wide)
                        val baseSpineW = maxBookH * (if (wide) 0.205f else 0.198f)
                        val openCoverW = maxBookH * 0.695f
                        val gap = maxBookH * 0.016f
                        val openExtraPad = maxBookH * 0.11f
                        val shelfTopY = (hf * (if (wide) 0.84f else 0.82f)).coerceIn(maxBookH + 16f, hf - 24f)

                        val n = items.size
                        val slotWidths = FloatArray(n)
                        val centerPos = FloatArray(n)
                        val openFactors = FloatArray(n)

                        for (i in 0 until n) {
                            val of = when (i) {
                                expandedIndex -> expandProgress
                                prevExpandedIndex -> prevExpandProgress
                                else -> 0f
                            }.coerceIn(0f, 1f)
                            openFactors[i] = of
                            val sw = baseSpineW * thicknessFactors[i]
                            slotWidths[i] = sw + (openCoverW + openExtraPad - sw) * of
                        }

                        var cursor = 0f
                        for (i in 0 until n) {
                            centerPos[i] = cursor + slotWidths[i] * 0.5f
                            cursor += slotWidths[i] + gap
                        }

                        // 计算当前连续游标对应的相机中心 X（连续平滑、永不跳变）
                        val s = scrollIndex
                        val camX = when {
                            n == 1 -> centerPos[0]
                            s <= 0f -> centerPos[0] + s * (slotWidths[0] + gap)
                            s >= n - 1 -> centerPos[n - 1] + (s - (n - 1)) * (slotWidths[n - 1] + gap)
                            else -> {
                                val lo = floor(s).toInt().coerceIn(0, n - 2)
                                val frac = s - lo
                                centerPos[lo] + (centerPos[lo + 1] - centerPos[lo]) * frac
                            }
                        }

                        latestHitRects.clear()

                        drawIntoCanvas { canvas ->
                            val native = canvas.nativeCanvas

                            // 1. 先画后方实木层板顶面景深台（书本稳稳立在其上）
                            drawWoodenShelfPlank(native, scratch, wf, shelfTopY, density)

                            // 2. 分层绘制书本：先画全部立姿书脊，再画收合中的旧书，最后压轴绘制展开中的主角
                            val drawOrder = ArrayList<Int>(n)
                            for (i in 0 until n) {
                                if (i != expandedIndex && i != prevExpandedIndex) {
                                    val bx = cx + (centerPos[i] - camX)
                                    if (bx + slotWidths[i] >= -40f && bx - slotWidths[i] <= wf + 40f) {
                                        drawOrder.add(i)
                                    }
                                }
                            }
                            if (prevExpandedIndex in 0 until n && prevExpandedIndex != expandedIndex) {
                                drawOrder.add(prevExpandedIndex)
                            }
                            if (expandedIndex in 0 until n) {
                                drawOrder.add(expandedIndex)
                            }

                            for (i in drawOrder) {
                                val item = items[i]
                                val key = item.sourceKey + "/" + item.id
                                val tex = textureMap[key] ?: defaultBookTextures(item)
                                val bookH = maxBookH * heightFactors[i]
                                val spineW = baseSpineW * thicknessFactors[i]
                                val screenCenterX = cx + (centerPos[i] - camX)
                                val of = openFactors[i]

                                val bounds = draw3DBookVolume(
                                    canvas = native,
                                    scratch = scratch,
                                    coverBmp = tex.coverBmp,
                                    spineBmp = tex.spineBmp,
                                    centerX = screenCenterX,
                                    shelfY = shelfTopY,
                                    bookHeight = bookH,
                                    spineWidth = spineW,
                                    openCoverWidth = openCoverW,
                                    openFactor = of,
                                    density = density,
                                )
                                latestHitRects.add(BookHitRect(i, bounds.left, bounds.top, bounds.right, bounds.bottom))
                            }
                        }
                    }

                    // ================= 底部极简书阁铭牌（参考古典展陈铭牌） =================
                    val displayIdx = if (expandedIndex in items.indices) expandedIndex else centerIdx
                    val displayItem = items.getOrNull(displayIdx)
                    if (displayItem != null) {
                        val hint = remember(displayItem.sourceKey, displayItem.id) {
                            progressHint(displayItem)
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(footerHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            EditorialShelfFooter(
                                item = displayItem,
                                index = displayIdx,
                                total = items.size,
                                hint = hint,
                                domain = domain,
                                isExpanded = expandedIndex == displayIdx && expandProgress > 0.35f,
                                wide = wide,
                                editing = editing,
                                onPrev = { stepBook(-1) },
                                onNext = { stepBook(1) },
                                onOpen = { onOpen(displayItem) },
                                onRemove = {
                                    onRemove(displayItem)
                                    collapseBook()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun computeShelfBookHeightPx(wf: Float, hf: Float, wide: Boolean): Float {
    return if (wide) {
        minOf(hf * 0.72f, wf * 0.30f).coerceIn(150f, 520f)
    } else {
        minOf(hf * 0.62f, wf * 0.68f).coerceIn(220f, 680f)
    }
}

/** 绘制克制典雅的深胡桃木层板（顶面景深木台 + 细微高光棱 + 实木前板 + 柔落墙影） */
private fun drawWoodenShelfPlank(
    canvas: AndroidCanvas,
    scratch: Book3DScratch,
    width: Float,
    shelfTopY: Float,
    density: Float,
) {
    val backDepth = 10f * density
    val fasciaH = 11f * density
    val dropShadowH = 18f * density

    // 1. 书底承托木台顶面（往后略暗，营造真实木柜进深）
    scratch.fillPaint.shader = LinearGradient(
        0f, shelfTopY - backDepth, 0f, shelfTopY + 2f * density,
        intArrayOf(0xFF332116.toInt(), 0xFF5D412E.toInt(), 0xFF72513A.toInt()),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, shelfTopY - backDepth, width, shelfTopY + 2f * density, scratch.fillPaint)

    // 2. 层板前立面（沉稳胡桃木厚板）
    val lipY = shelfTopY + 2f * density
    scratch.fillPaint.shader = LinearGradient(
        0f, lipY, 0f, lipY + fasciaH,
        intArrayOf(0xFF664833.toInt(), 0xFF473122.toInt(), 0xFF2E1E14.toInt()),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, lipY, width, lipY + fasciaH, scratch.fillPaint)

    // 3. 极细台面棱边暖光
    scratch.strokePaint.shader = LinearGradient(
        0f, lipY, width, lipY,
        intArrayOf(0x14FFE9C8, 0x55FFE4BC, 0x14FFE9C8),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    scratch.strokePaint.strokeWidth = 1.2f * density
    canvas.drawLine(0f, lipY, width, lipY, scratch.strokePaint)
    scratch.strokePaint.shader = null

    // 4. 层板下方的建筑柔影
    scratch.fillPaint.shader = LinearGradient(
        0f, lipY + fasciaH, 0f, lipY + fasciaH + dropShadowH,
        intArrayOf(0x66120A05, 0x18120A05, 0x00000000),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, lipY + fasciaH, width, lipY + fasciaH + dropShadowH, scratch.fillPaint)
    scratch.fillPaint.shader = null
}

/**
 * 绘制单卷 3D 实体精装书：
 * - `openFactor == 0`：稳稳立于层板上的 3D 圆柱书脊 + 顶部浅色纸页切口 + 书间接触缝影；
 * - `openFactor ∈ (0..1]`：丝滑旋出精装封面（左脊收窄、封面展开、右沿细腻 4dp 象牙白纸页厚叠层 + 落影于相邻书脊）。
 */
private fun draw3DBookVolume(
    canvas: AndroidCanvas,
    scratch: Book3DScratch,
    coverBmp: Bitmap,
    spineBmp: Bitmap,
    centerX: Float,
    shelfY: Float,
    bookHeight: Float,
    spineWidth: Float,
    openCoverWidth: Float,
    openFactor: Float,
    density: Float,
): RectF {
    // 展开时整本书略微向前拉近并有 3% 精致透视放大，书底仍紧贴层板前缘
    val scale = 1f + 0.045f * openFactor
    val h = bookHeight * scale
    val bottomY = shelfY + 2f * density * openFactor
    val topY = bottomY - h

    // 展卷几何插值：书脊宽度随角度余弦平滑收窄，封面宽度随正弦平滑展开
    val angleRad = openFactor * (Math.PI * 0.475) // 0° -> 85.5°
    val cosA = cos(angleRad).toFloat().coerceAtLeast(0f)
    val sinA = sin(angleRad).toFloat().coerceAtLeast(0f)

    val visSpineW = spineWidth * scale * (0.14f + 0.86f * cosA)
    val visCoverW = openCoverWidth * scale * sinA
    val pageStackW = 3.5f * density * openFactor
    val totalW = visSpineW + visCoverW + pageStackW
    val leftX = centerX - totalW * 0.5f

    // 1. 书本底部与左右邻书的真实接触柔影
    val baseShadowH = (4.5f + 4f * openFactor) * density
    scratch.fillPaint.shader = LinearGradient(
        0f, bottomY - 1f, 0f, bottomY + baseShadowH,
        intArrayOf(if (openFactor > 0.2f) 0x85120904.toInt() else 0x62120904, 0x00000000),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(leftX - 3f * density, bottomY - 1f, leftX + totalW + 5f * density, bottomY + baseShadowH, scratch.fillPaint)

    // 展卷时在书本右侧与左侧投射在邻书上的柔和立体投影
    if (openFactor > 0.05f) {
        val sideShadowW = (18f * density) * openFactor
        val alphaPeak = (0x68 * openFactor).roundToInt().coerceIn(0, 255) shl 24
        scratch.fillPaint.shader = LinearGradient(
            leftX + totalW, 0f, leftX + totalW + sideShadowW, 0f,
            intArrayOf(alphaPeak, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(leftX + totalW, topY + 6f * density, leftX + totalW + sideShadowW, bottomY + 3f * density, scratch.fillPaint)

        val leftShadowW = (12f * density) * openFactor
        scratch.fillPaint.shader = LinearGradient(
            leftX, 0f, leftX - leftShadowW, 0f,
            intArrayOf((0x44 * openFactor).roundToInt() shl 24, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(leftX - leftShadowW, topY + 6f * density, leftX, bottomY + 3f * density, scratch.fillPaint)
    } else {
        // 立姿书本右侧极细缝隙暗影（增强书与书之间的实体贴合感）
        val seamW = 5f * density
        scratch.fillPaint.shader = LinearGradient(
            leftX + totalW, 0f, leftX + totalW + seamW, 0f,
            intArrayOf(0x46000000, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(leftX + totalW, topY + 2f, leftX + totalW + seamW, bottomY, scratch.fillPaint)
    }
    scratch.fillPaint.shader = null

    // 2. 立姿时书顶微微露出的象牙白纸页切口棱
    if (openFactor < 0.7f) {
        val topBevelH = (2.6f * density) * (1f - openFactor)
        scratch.fillPaint.color = 0x99E7DAC4.toInt()
        canvas.drawRect(leftX + 1.5f * density, topY - topBevelH, leftX + visSpineW - 1.5f * density, topY, scratch.fillPaint)
    }

    // 3. 绘制书脊面（支持从完整正面书脊丝滑侧收至精装左棱）
    if (visSpineW > 1f && !spineBmp.isRecycled) {
        val spineRight = leftX + visSpineW
        val taper = 2.5f * density * openFactor
        val src = scratch.srcPts
        val dst = scratch.dstPts
        src[0] = 0f; src[1] = 0f
        src[2] = spineBmp.width.toFloat(); src[3] = 0f
        src[4] = spineBmp.width.toFloat(); src[5] = spineBmp.height.toFloat()
        src[6] = 0f; src[7] = spineBmp.height.toFloat()

        dst[0] = leftX; dst[1] = topY + taper
        dst[2] = spineRight; dst[3] = topY
        dst[4] = spineRight; dst[5] = bottomY
        dst[6] = leftX; dst[7] = bottomY - taper

        if (scratch.polyMatrix.setPolyToPoly(src, 0, dst, 0, 4)) {
            canvas.drawBitmap(spineBmp, scratch.polyMatrix, scratch.bmpPaint)
        }
        // 侧转时书脊自然暗化，凸显立体转角
        if (openFactor > 0.05f) {
            val darkA = (0x55 * openFactor).roundToInt().coerceIn(0, 255) shl 24
            scratch.fillPaint.color = darkA
            canvas.drawRect(leftX, topY, spineRight, bottomY, scratch.fillPaint)
        }
    }

    // 4. 绘制展开的精装正面封面（带微透视景深、左装订压槽与右侧实体纸页书口）
    if (visCoverW > 1.5f && !coverBmp.isRecycled) {
        val coverLeft = leftX + visSpineW
        val coverRight = coverLeft + visCoverW
        val farTaper = (1f - openFactor) * 9f * density + openFactor * 2.5f * density

        val src = scratch.srcPts
        val dst = scratch.dstPts
        src[0] = 0f; src[1] = 0f
        src[2] = coverBmp.width.toFloat(); src[3] = 0f
        src[4] = coverBmp.width.toFloat(); src[5] = coverBmp.height.toFloat()
        src[6] = 0f; src[7] = coverBmp.height.toFloat()

        dst[0] = coverLeft; dst[1] = topY
        dst[2] = coverRight; dst[3] = topY + farTaper
        dst[4] = coverRight; dst[5] = bottomY - farTaper
        dst[6] = coverLeft; dst[7] = bottomY

        if (scratch.polyMatrix.setPolyToPoly(src, 0, dst, 0, 4)) {
            canvas.drawBitmap(coverBmp, scratch.polyMatrix, scratch.bmpPaint)
        }

        // 精装书封左沿真实装订压痕（凹槽明暗线）
        val grooveW = (visCoverW * 0.08f).coerceIn(4f, 16f * density)
        scratch.fillPaint.shader = LinearGradient(
            coverLeft, 0f, coverLeft + grooveW, 0f,
            intArrayOf(0x52000000, 0x1EFFFFFF, 0x26000000, 0x00000000),
            floatArrayOf(0f, 0.30f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(coverLeft, topY, coverLeft + grooveW, bottomY, scratch.fillPaint)
        scratch.fillPaint.shader = null

        // 右沿实体象牙白纸页书口叠层
        if (pageStackW > 0.8f) {
            val stackPath = scratch.path.apply {
                rewind()
                moveTo(coverRight, topY + farTaper)
                lineTo(coverRight + pageStackW, topY + farTaper + 1f * density)
                lineTo(coverRight + pageStackW, bottomY - farTaper - 1f * density)
                lineTo(coverRight, bottomY - farTaper)
                close()
            }
            scratch.fillPaint.shader = LinearGradient(
                coverRight, 0f, coverRight + pageStackW, 0f,
                intArrayOf(0xFFC2B29A.toInt(), 0xFFF3EAD9.toInt(), 0xFFD9CBB4.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(stackPath, scratch.fillPaint)
            scratch.fillPaint.shader = null
        }

        // 书封极克制轮廓微光
        val rimPath = scratch.path.apply {
            rewind()
            moveTo(dst[0], dst[1])
            lineTo(dst[2], dst[3])
            lineTo(dst[4], dst[5])
            lineTo(dst[6], dst[7])
            close()
        }
        scratch.strokePaint.color = 0x2EFFF5E2
        scratch.strokePaint.strokeWidth = 0.9f * density
        canvas.drawPath(rimPath, scratch.strokePaint)
    }

    return RectF(leftX, topY, leftX + totalW, bottomY)
}

private fun hitTestBook(point: Offset, rects: List<BookHitRect>): Int {
    for (i in rects.lastIndex downTo 0) {
        val r = rects[i]
        if (point.x in r.left..r.right && point.y in r.top..r.bottom) {
            return r.index
        }
    }
    return -1
}

/** 异步加载真实封面并按封面色调手工合成独一无二的出版装帧书脊 */
private suspend fun buildBookVolumeTextures(context: Context, item: ReadingItem): BookVolumeTextures =
    withContext(Dispatchers.IO) {
        val title = readableName(item.name, "无题")
        val rawUrl = item.cover.takeUnless { ReadingCoverPlaceholder.isPlaceholder(it) }.orEmpty()
        var loadedCover: Bitmap? = null
        if (rawUrl.isNotBlank()) {
            val req = picSampleRequest(context, rawUrl, 512)
            if (req != null) {
                val res = runCatching { SingletonImageLoader.get(context).execute(req) as? SuccessResult }.getOrNull()
                val bmp = runCatching { res?.image?.toBitmap() }.getOrNull()
                if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                    loadedCover = cropBookRatio(bmp, 360, 504)
                }
            }
        }
        val baseSwatch = extractEditorialBindingColor(loadedCover, item.id)
        val coverBmp = loadedCover ?: renderEditorialFallbackCover(title, item.author, baseSwatch)
        val spineBmp = renderEditorialSpineBitmap(title, item.author, baseSwatch, item.id)
        BookVolumeTextures(coverBmp = coverBmp, spineBmp = spineBmp)
    }

private fun cropBookRatio(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
    val targetRatio = dstW.toFloat() / dstH
    val srcRatio = src.width.toFloat() / src.height
    val rect = if (srcRatio > targetRatio) {
        val cropW = (src.height * targetRatio).roundToInt().coerceAtLeast(1)
        val x = (src.width - cropW) / 2
        Rect(x, 0, x + cropW, src.height)
    } else {
        val cropH = (src.width / targetRatio).roundToInt().coerceAtLeast(1)
        val y = (src.height - cropH) / 2
        Rect(0, y, src.width, y + cropH)
    }
    val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    canvas.drawBitmap(src, rect, Rect(0, 0, dstW, dstH), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return out
}

/** 从真实封面提取色调并调校至沉稳典雅的出版书布/宣纸色域（不刺眼、不廉价、彼此和谐） */
private fun extractEditorialBindingColor(cover: Bitmap?, key: String): Int {
    val fallback = curatedBindingSwatches[abs(key.hashCode()) % curatedBindingSwatches.size]
    if (cover == null) return fallback
    val palette = runCatching { Palette.from(cover).maximumColorCount(12).generate() }.getOrNull()
        ?: return fallback
    val raw = palette.mutedSwatch?.rgb
        ?: palette.darkMutedSwatch?.rgb
        ?: palette.lightMutedSwatch?.rgb
        ?: palette.dominantSwatch?.rgb
        ?: return fallback
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(raw, hsl)
    // 降低过饱和荧光感，保持真实纸布颜料的温润沉稳
    hsl[1] = hsl[1].coerceIn(0.10f, 0.36f)
    hsl[2] = hsl[2].coerceIn(0.22f, 0.68f)
    return ColorUtils.HSLToColor(hsl)
}

/**
 * 合成 4 种经典实体出版装帧书脊（告别千篇一律的 AI 贴纸风）：
 * - Style 0：宣纸双框题签（古典雅致）
 * - Style 1：布面直接烫金/素白竖印（精装典藏）
 * - Style 2：素纸书脊 + 撞色书腰（现代人文出版）
 * - Style 3：线装古籍装订筋 + 简洁题签（东方典籍）
 */
private fun renderEditorialSpineBitmap(title: String, author: String, bindingArgb: Int, key: String): Bitmap {
    val w = 104
    val h = 580
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val styleIdx = abs(key.hashCode() / 13) % 4

    // 1. 底色（Style 2 用温润素纸底 + 底部封面色腰封，其余用封面调校布色）
    val bodyColor = if (styleIdx == 2) 0xFFEAE0CE.toInt() else bindingArgb
    canvas.drawColor(bodyColor)

    // 2. 细腻纸张/织布微肌理（程序化微纤维纵纹，彻底去除平涂塑料感）
    val grainPaint = Paint().apply { strokeWidth = 1f }
    var seed = key.hashCode() * 31 + 17
    for (x in 0 until w step 2) {
        seed = seed * 1103515245 + 12345
        val bright = ((seed ushr 16) and 1) == 0
        val alpha = 5 + ((seed ushr 17) and 7)
        grainPaint.color = if (bright) (alpha shl 24) or 0x00FFFFFF else (alpha shl 24)
        canvas.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), grainPaint)
    }

    val isLightBody = isLightArgb(bodyColor)
    val directInk = if (isLightBody) 0xE6221A14.toInt() else 0xECF3E8D4.toInt()
    val softRule = if (isLightBody) 0x452A2018 else 0x4CECDAB8

    val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    val serifRegular = Typeface.create(Typeface.SERIF, Typeface.NORMAL)

    when (styleIdx) {
        0 -> {
            // 样式 0：古典宣纸双框题签
            val slipW = w * 0.64f
            val slipLeft = (w - slipW) * 0.5f
            val chars = verticalChars(title, 7)
            val slipH = (chars.size * 34f + 40f).coerceIn(136f, h * 0.56f)
            val slipTop = 44f
            drawPaperSlip(canvas, slipLeft, slipTop, slipW, slipH, chars, serifBold)
            drawVerticalAuthor(canvas, author, w * 0.5f, h - 102f, directInk and 0xAAFFFFFF.toInt(), serifRegular)
            drawBindingRules(canvas, w, 20f, softRule)
            drawBindingRules(canvas, w, h - 22f, softRule)
        }
        1 -> {
            // 样式 1：深布面直印烫金/素白竖排书名（无白框，极致高级精装感）
            drawBindingRules(canvas, w, 28f, softRule)
            drawBindingRules(canvas, w, 36f, softRule)
            drawBindingRules(canvas, w, h - 34f, softRule)
            val chars = verticalChars(title, 8)
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = serifBold
                textSize = 27f
                color = directInk
                textAlign = Paint.Align.CENTER
            }
            var y = 84f
            for (c in chars) {
                canvas.drawText(c, w * 0.5f, y, titlePaint)
                y += 34f
            }
            drawVerticalAuthor(canvas, author, w * 0.5f, h - 104f, withAlpha(directInk, 0.66f), serifRegular)
        }
        2 -> {
            // 样式 2：现代人文素纸脊 + 封面色书腰（Obi Band）
            val bandTop = h * 0.67f
            val bandH = h * 0.25f
            val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bindingArgb }
            canvas.drawRect(0f, bandTop, w.toFloat(), bandTop + bandH, bandPaint)
            val seamPaint = Paint().apply { color = 0x33000000; strokeWidth = 1.5f }
            canvas.drawLine(0f, bandTop, w.toFloat(), bandTop, seamPaint)

            val chars = verticalChars(title, 7)
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = serifBold
                textSize = 27f
                color = 0xEA221912.toInt()
                textAlign = Paint.Align.CENTER
            }
            var y = 76f
            for (c in chars) {
                canvas.drawText(c, w * 0.5f, y, titlePaint)
                y += 35f
            }
            val bandInk = if (isLightArgb(bindingArgb)) 0xD8201812.toInt() else 0xE6F4EAD8.toInt()
            drawVerticalAuthor(canvas, author, w * 0.5f, bandTop + 36f, bandInk, serifRegular)
        }
        else -> {
            // 样式 3：线装古卷（上下装订线格 + 细长题签）
            val stitchPaint = Paint().apply { color = softRule; strokeWidth = 2f }
            canvas.drawLine(0f, 34f, w.toFloat(), 34f, stitchPaint)
            canvas.drawLine(0f, h - 38f, w.toFloat(), h - 38f, stitchPaint)
            val slipW = w * 0.58f
            val slipLeft = (w - slipW) * 0.5f
            val chars = verticalChars(title, 7)
            val slipH = (chars.size * 33f + 36f).coerceIn(130f, h * 0.54f)
            drawPaperSlip(canvas, slipLeft, 64f, slipW, slipH, chars, serifBold)
            drawVerticalAuthor(canvas, author, w * 0.5f, h - 108f, withAlpha(directInk, 0.72f), serifRegular)
        }
    }

    // 3. 3D 圆柱弧面真实明暗光影（左暗缝 -> 圆脊高光 -> 柔过渡 -> 右深缝）
    val cylinderShade = Paint().apply {
        shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x74000000, 0x16000000, 0x28FFF7EA, 0x00000000, 0x2E000000, 0x7A000000),
            floatArrayOf(0f, 0.14f, 0.28f, 0.54f, 0.85f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), cylinderShade)

    // 4. 顶部受光微亮与书脚贴木台微暗
    val verticalLight = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x20FFF6E5, 0x00000000, 0x26000000),
            floatArrayOf(0f, 0.14f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), verticalLight)

    return bmp
}

private fun drawPaperSlip(
    canvas: AndroidCanvas,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    chars: List<String>,
    typeface: Typeface,
) {
    val rect = RectF(left, top, left + width, top + height)
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2C000000 }
    canvas.drawRect(left + 2f, top + 3f, left + width + 2f, top + height + 3f, shadow)

    val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF5F4ECE0.toInt() }
    canvas.drawRect(rect, paper)

    val outerFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f
        color = 0x999C876C.toInt()
    }
    canvas.drawRect(rect, outerFrame)
    val innerFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f
        color = 0x777E6A52
    }
    canvas.drawRect(left + 4f, top + 4f, left + width - 4f, top + height - 4f, innerFrame)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = 25f
        color = 0xEB231A13.toInt()
        textAlign = Paint.Align.CENTER
    }
    val step = 33f
    val totalTextH = chars.size * step
    var y = top + (height - totalTextH) * 0.5f + 24f
    for (c in chars) {
        canvas.drawText(c, left + width * 0.5f, y, textPaint)
        y += step
    }
}

private fun drawVerticalAuthor(
    canvas: AndroidCanvas,
    author: String,
    cx: Float,
    startY: Float,
    color: Int,
    typeface: Typeface,
) {
    val clean = author.trim().replace(Regex("\\s+"), "")
    if (clean.isEmpty()) return
    val chars = verticalChars(clean, 4)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = 15.5f
        this.color = color
        textAlign = Paint.Align.CENTER
    }
    var y = startY
    for (c in chars) {
        canvas.drawText(c, cx, y, paint)
        y += 20f
    }
}

private fun drawBindingRules(canvas: AndroidCanvas, w: Int, y: Float, color: Int) {
    val p = Paint().apply { this.color = color; strokeWidth = 1.6f }
    canvas.drawLine(0f, y, w.toFloat(), y, p)
}

private fun renderEditorialFallbackCover(title: String, author: String, baseArgb: Int): Bitmap {
    val w = 360
    val h = 504
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(baseArgb)

    val shade = Paint().apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0x16FFFFFF, 0x3A000000, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shade)

    val chars = verticalChars(title, 8)
    val slipW = 76f
    val slipH = (chars.size * 34f + 42f).coerceIn(160f, h * 0.66f)
    drawPaperSlip(canvas, 44f, 46f, slipW, slipH, chars, Typeface.create(Typeface.SERIF, Typeface.BOLD))

    if (author.isNotBlank()) {
        val ink = if (isLightArgb(baseArgb)) 0xC0201812.toInt() else 0xD8F2E6D2.toInt()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            textSize = 22f
            color = ink
        }
        canvas.drawText(author.take(12), 44f, h - 42f, p)
    }
    return bmp
}

private val bookFallbackCache = HashMap<String, BookVolumeTextures>()

private fun defaultBookTextures(item: ReadingItem): BookVolumeTextures {
    val key = item.sourceKey + "/" + item.id
    return synchronized(bookFallbackCache) {
        bookFallbackCache.getOrPut(key) {
            if (bookFallbackCache.size > 32) bookFallbackCache.clear()
            val color = curatedBindingSwatches[abs(item.id.hashCode()) % curatedBindingSwatches.size]
            val title = readableName(item.name, "无题")
            BookVolumeTextures(
                coverBmp = renderEditorialFallbackCover(title, item.author, color),
                spineBmp = renderEditorialSpineBitmap(title, item.author, color, item.id),
            )
        }
    }
}

/** 极简克制的书阁顶栏：纯排版文字切页（无多余气泡外框、无红印章杂音） */
@Composable
private fun MinimalShelfTopBar(
    title: String,
    count: Int,
    editing: Boolean,
    searchOpen: Boolean,
    hasEnoughForSearch: Boolean,
    onBack: () -> Unit,
    onSwitchToGallery: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleEdit: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = Color(0xFFF3E6D3),
                modifier = Modifier.size(21.dp),
            )
        }

        Spacer(Modifier.width(4.dp))

        // 纯出版文字页签：「书架  画廊」（致敬参考图极简高级质感）
        Column(
            modifier = Modifier.padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "书架",
                color = Color(0xFFFFF5E6),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.height(3.dp))
            Box(Modifier.width(16.dp).height(1.5.dp).background(Color(0xFFE5C496)))
        }

        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onSwitchToGallery)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = "画廊",
                color = Color(0xFFB39B82),
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
            )
        }

        Spacer(Modifier.weight(1f))

        if (count > 0) {
            Text(
                text = "$title · $count",
                color = Color(0xFFA68F76),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 6.dp),
            )
        }

        if (hasEnoughForSearch) {
            IconButton(onClick = onToggleSearch, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "查找藏书",
                    tint = Color(0xFFE8D5BC),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (count > 0) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleEdit)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (editing) "完成" else "管理",
                    color = if (editing) Color(0xFFF3C68F) else Color(0xFFE5D2BA),
                    fontSize = 13.sp,
                    fontWeight = if (editing) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun MinimalShelfSearchBar(
    query: String,
    accent: Color,
    onQueryChange: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x301A100A))
            .border(0.6.dp, Color(0x2EF5E4CC), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Color(0xFFBCA58B), modifier = Modifier.size(15.dp))
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text("检索书名或作者…", fontSize = 12.5.sp, color = Color(0xFFA79077))
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(accent),
                textStyle = TextStyle(color = Color(0xFFFFF5E6), fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = "清空",
                tint = Color(0xFFD5BE9E),
                modifier = Modifier.size(15.dp).clip(CircleShape).clickable { onQueryChange("") },
            )
        }
    }
}

/** 底部古典展陈铭牌：细线方框左右箭头 + 纯净宋体书名/进度 + 展卷后浮现克制文字入口 */
@Composable
private fun EditorialShelfFooter(
    item: ReadingItem,
    index: Int,
    total: Int,
    hint: String?,
    domain: ReadingDomain,
    isExpanded: Boolean,
    wide: Boolean,
    editing: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val title = readableName(item.name, "无题")
    val metaLine = listOfNotNull(
        item.author.takeIf { it.isNotBlank() },
        hint?.takeIf { it.isNotBlank() } ?: item.remarks.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")
    val openLabel = when (domain) {
        ReadingDomain.Novel -> "开始阅读"
        ReadingDomain.Comic -> "继续追漫"
        ReadingDomain.Audio -> "开始收听"
    }

    Column(
        Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            HairlineArrowButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                description = "上一卷",
                enabled = index > 0,
                onClick = onPrev,
            )

            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = isExpanded && !editing, onClick = onOpen)
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    color = Color(0xFFF9EFE0),
                    fontSize = if (wide) 18.sp else 20.sp,
                    lineHeight = if (wide) 23.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        modifier = Modifier.padding(top = 4.dp),
                        color = Color(0xFFCBB599),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            HairlineArrowButton(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                description = "下一卷",
                enabled = index < total - 1,
                onClick = onNext,
            )
        }

        Spacer(Modifier.height(if (wide) 6.dp else 12.dp))

        // 仅展开书本或管理模式时浮现克制的细框文字操作，绝不使用突兀大色块胶囊
        Row(
            Modifier.height(if (wide) 30.dp else 34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedVisibility(visible = isExpanded && !editing, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(0.7.dp, Color(0x66EAD4B4), RoundedCornerShape(4.dp))
                        .background(Color(0x18F6E3C6))
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = openLabel,
                        color = Color(0xFFF8EDE0),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.2.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = Color(0xFFE5C8A0),
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            AnimatedVisibility(visible = editing, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(0.7.dp, Color(0x88E57373), RoundedCornerShape(4.dp))
                        .background(Color(0x28D32F2F))
                        .clickable(onClick = onRemove)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = Color(0xFFFFCDD2), modifier = Modifier.size(14.dp))
                    Text(
                        text = "移出书架",
                        color = Color(0xFFFFEBEE),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (!isExpanded && !editing) {
                Text(
                    text = "${index + 1} / $total",
                    color = Color(0xFF9F876D),
                    fontSize = 11.5.sp,
                    letterSpacing = 1.sp,
                )
            }
        }
    }
}

@Composable
private fun HairlineArrowButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(4.dp))
            .border(0.7.dp, Color(if (enabled) 0x38F3DCBF else 0x14F3DCBF), RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color(0xFFF3E2CA).copy(alpha = if (enabled) 0.86f else 0.24f),
            modifier = Modifier.size(16.dp),
        )
    }
}

private fun deterministicHeightFactor(key: String): Float {
    val bucket = abs(key.hashCode()) % 6
    return when (bucket) {
        0 -> 1.00f
        1 -> 0.92f
        2 -> 0.96f
        3 -> 0.88f
        4 -> 0.98f
        else -> 0.94f
    }
}

private fun deterministicThicknessFactor(key: String): Float {
    val bucket = abs(key.hashCode() / 7) % 5
    return when (bucket) {
        0 -> 0.92f
        1 -> 1.06f
        2 -> 1.00f
        3 -> 1.14f
        else -> 0.96f
    }
}

private fun verticalChars(text: String, maxChars: Int): List<String> {
    val clean = text.trim().replace(Regex("\\s+"), "")
    if (clean.isEmpty()) return listOf("无", "题")
    val clipped = if (clean.length > maxChars) clean.take(maxChars - 1) + "…" else clean
    return clipped.map { it.toString() }
}

private fun isLightArgb(argb: Int): Boolean {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return (r * 0.299f + g * 0.587f + b * 0.114f) > 152f
}

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
    return (a shl 24) or (argb and 0x00FFFFFF)
}

/** 经过出版级低饱和调校的纸布装帧兜底色板 */
private val curatedBindingSwatches = intArrayOf(
    0xFF3E4B56.toInt(), // 靛青布
    0xFF6B4239.toInt(), // 枣泥绛
    0xFF4F5D4E.toInt(), // 青苔竹
    0xFF7D6B52.toInt(), // 熟宣褐
    0xFF2D3136.toInt(), // 松烟墨
    0xFF91836E.toInt(), // 素麻纸
    0xFF54495C.toInt(), // 藕荷紫
    0xFF3F5957.toInt(), // 苍碧玉
)
