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
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.ui.image.picSampleRequest
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 已加载的专辑封面 + 专属 3D 印刷侧脊贴图 */
private data class AlbumTextures(
    val coverBmp: Bitmap,
    val spineBmp: Bitmap,
    val spineArgb: Int,
)

/** 单个 3D 专辑在当前帧的投影命中热区（用于精准点击任何侧立专辑或展开封面） */
private data class AlbumHitQuad(
    val index: Int,
    val spineQuad: FloatArray?,
    val coverQuad: FloatArray?,
)

/** 预分配 3D 透视绘制缓存对象，保证 120fps 滑动零 GC 分配 */
private class Album3DScratch {
    val polyMatrix = Matrix()
    val srcPts = FloatArray(8)
    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }
    val quadPath = Path()
}

/**
 * 音乐 / 听书专属真 3D 一点透视实体专辑架（1:1 复刻立体 CD/LP 实体唱片柜）：
 * - 默认所有专辑一排排垂直立于展架中，共享屏幕中央唯一 3D 相机灭点：
 *   正中专辑垂直朝前展示精印侧脊（顶部微缩封面图 + 竖排专辑名），
 *   左侧专辑向右内收展示透视封面，右侧专辑向左内收展示透视封面；
 * - 点击任意一张立着的专辑：左右相邻专辑丝滑让位且**依然保持 3D 立姿**，
 *   选中专辑从展架中旋正 84° 完整展开高清 1:1 封面（无镜面倒影，纯净暗曜展厅）；
 * - 再点展开封面或底部播放三角键直达详情/播放，横向滑动则自然收合回归立体唱片排自由浏览。
 */
@Composable
internal fun ReadingAudioAlbumShelf(
    items: List<ReadingItem>,
    allCount: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    editing: Boolean,
    onToggleEdit: () -> Unit,
    onSwitchToGallery: () -> Unit,
    bottomPadding: Dp,
    progressHint: (ReadingItem) -> String?,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
    onRemove: (ReadingItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchOpen by rememberSaveable { mutableStateOf(false) }

    // 滚动游标（同步直写 120Hz 零延迟，松手走平滑惯性衰减与边界回弹）
    var scrollIndex by remember {
        mutableFloatStateOf(
            when {
                items.size >= 5 -> 2f
                items.size >= 3 -> 1f
                else -> 0f
            },
        )
    }
    val scrollIndexAnim = remember { Animatable(scrollIndex) }
    // 当前展开的专辑索引（-1 表示全部立着陈列，点击任意专辑后展开对应索引）
    var expandedIndex by rememberSaveable { mutableIntStateOf(if (items.size == 1) 0 else -1) }
    var expandSign by remember { mutableFloatStateOf(-1f) }
    val expandAnim = remember { Animatable(if (items.size == 1) 1f else 0f) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var expandJob by remember { mutableStateOf<Job?>(null) }

    // 列表变化时安全约束游标与展开态
    LaunchedEffect(items.size) {
        if (items.isEmpty()) {
            expandedIndex = -1
            expandAnim.snapTo(0f)
            scrollIndex = 0f
            scrollIndexAnim.snapTo(0f)
        } else {
            val maxIdx = items.lastIndex.toFloat()
            if (scrollIndex > maxIdx) {
                scrollIndex = maxIdx
                scrollIndexAnim.snapTo(maxIdx)
            }
            if (expandedIndex >= items.size) {
                expandedIndex = items.lastIndex
            }
            if (items.size == 1) {
                expandedIndex = 0
                expandAnim.snapTo(1f)
            }
        }
    }

    // 贴图异步加载缓存（封面 + 顶部微缩图印刷侧脊）
    val textureMap = remember { mutableStateMapOf<String, AlbumTextures>() }
    val currentCenterIdx = scrollIndex.roundToInt().coerceIn(0, (items.size - 1).coerceAtLeast(0))

    // 优先加载当前可视窗口附近的专辑（前后各 6 张），随滚动动态补齐
    LaunchedEffect(items, currentCenterIdx) {
        if (items.isEmpty()) return@LaunchedEffect
        val from = (currentCenterIdx - 6).coerceAtLeast(0)
        val to = (currentCenterIdx + 6).coerceAtMost(items.lastIndex)
        for (i in from..to) {
            val item = items[i]
            val key = item.sourceKey + "/" + item.id
            if (textureMap.containsKey(key)) continue
            launch {
                val tex = buildAlbumTextures(context, item)
                textureMap[key] = tex
            }
        }
    }

    val focusedItem = items.getOrNull(if (expandedIndex in items.indices) expandedIndex else currentCenterIdx)
    val ambientCover = focusedItem?.cover.orEmpty()
        .takeUnless { ReadingCoverPlaceholder.isPlaceholder(it) }
        .orEmpty()
    val ambientColors = rememberCoverColors(ambientCover, ReadingDomain.Audio)

    fun collapseExpanded() {
        if (expandedIndex < 0 && expandAnim.value <= 0.001f) return
        expandJob?.cancel()
        expandJob = scope.launch {
            expandAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
            )
            expandedIndex = -1
        }
    }

    fun expandAlbum(index: Int) {
        if (index !in items.indices) return
        val rel = index - scrollIndex
        expandSign = if (rel > 0.15f) 1f else -1f
        val switchingOther = expandedIndex != index
        expandedIndex = index
        scrollJob?.cancel()
        scrollJob = scope.launch {
            scrollIndexAnim.updateBounds(lowerBound = null, upperBound = null)
            scrollIndexAnim.snapTo(scrollIndex)
            scrollIndexAnim.animateTo(
                targetValue = index.toFloat(),
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
            ) {
                scrollIndex = value
            }
        }
        expandJob?.cancel()
        expandJob = scope.launch {
            if (switchingOther) expandAnim.snapTo(0.12f)
            expandAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    SystemBarIconClaim(lightIcons = true)

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF151720),
                        Color(0xFF0E1016),
                        Color(0xFF08090D),
                    ),
                ),
            )
            .drawBehind {
                // 柔和展厅环境光（仅在展开时微微映出专辑色调，无镜面倒影，纯净高级）
                val glowStrength = 0.16f + 0.24f * expandAnim.value
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ambientColors.primary.copy(alpha = glowStrength),
                            ambientColors.accent.copy(alpha = glowStrength * 0.28f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.46f),
                        radius = size.maxDimension * 0.68f,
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
            AlbumShelfTopBar(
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
                AlbumSearchBar(
                    query = query,
                    accent = ambientColors.accent,
                    onQueryChange = onQueryChange,
                )
            }

            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.Album,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = if (allCount == 0) {
                                "专辑收藏架还是空的。\n在听书详情或播放页点击红心收藏，心仪专辑会以 3D 实体唱片排立于此。"
                            } else {
                                "没有找到与「$query」匹配的收藏专辑。"
                            },
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 14.sp,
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
                val scratch = remember { Album3DScratch() }
                val latestHitQuads = remember { ArrayList<AlbumHitQuad>(16) }

                // 底部专辑名 + 播放键高度预留
                val footerReserve = if (wide) 84.dp else 128.dp

                Box(Modifier.fillMaxSize()) {
                    // ================= 真 3D 一点透视唱片架全画幅 Canvas =================
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = footerReserve)
                            .pointerInput(items.size, editing, wide) {
                                val touchSlop = viewConfiguration.touchSlop
                                val decay = exponentialDecay<Float>(frictionMultiplier = 1.65f)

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
                                    val boxSide = computeAlbumBoxSidePx(wPx, hPx, wide)
                                    val slotSpacing = boxSide * 0.44f

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        vt.addPosition(change.uptimeMillis, change.position)

                                        if (!change.pressed) {
                                            if (!dragging) {
                                                // 精准 3D 逆序命中检测（从最前景向后景依次判断点击落在哪张专辑）
                                                val hitIdx = hitTestAlbum(startPos, latestHitQuads)
                                                when {
                                                    hitIdx < 0 -> collapseExpanded()
                                                    hitIdx == expandedIndex && expandAnim.value > 0.7f -> {
                                                        if (!editing) onOpen(items[hitIdx])
                                                    }
                                                    else -> expandAlbum(hitIdx)
                                                }
                                            } else if (items.size > 1) {
                                                // 松手自然惯性滑行（越界自动弹性回弹，界内丝滑减速）
                                                val maxIdx = items.lastIndex.toFloat()
                                                val vxPx = vt.calculateVelocity().x
                                                val vIndex = -vxPx / slotSpacing.coerceAtLeast(1f)
                                                scrollJob = scope.launch {
                                                    scrollIndexAnim.updateBounds(lowerBound = null, upperBound = null)
                                                    scrollIndexAnim.snapTo(scrollIndex)
                                                    if (scrollIndex < 0f || scrollIndex > maxIdx) {
                                                        scrollIndexAnim.animateTo(
                                                            targetValue = scrollIndex.coerceIn(0f, maxIdx),
                                                            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                                        ) { scrollIndex = value }
                                                    } else {
                                                        scrollIndexAnim.updateBounds(lowerBound = 0f, upperBound = maxIdx)
                                                        scrollIndexAnim.animateDecay(vIndex, decay) {
                                                            scrollIndex = value
                                                        }
                                                    }
                                                }
                                            }
                                            break
                                        }

                                        val cur = change.position
                                        val totalDx = cur.x - startPos.x
                                        val totalDy = cur.y - startPos.y
                                        if (!dragging && hypot(totalDx, totalDy) > touchSlop) {
                                            if (abs(totalDx) >= abs(totalDy) * 0.7f) {
                                                dragging = true
                                                // 一旦横向拖览，展开的专辑自然收合回立姿队列
                                                if (expandedIndex >= 0) collapseExpanded()
                                            }
                                        }
                                        if (dragging) {
                                            change.consume()
                                            val stepDx = cur.x - lastX
                                            lastX = cur.x
                                            val maxIdx = items.lastIndex.toFloat().coerceAtLeast(0f)
                                            scrollIndex = (scrollIndex - stepDx / slotSpacing.coerceAtLeast(1f))
                                                .coerceIn(-0.30f, maxIdx + 0.30f)
                                        }
                                    }
                                }
                            },
                    ) {
                        val wf = size.width
                        val hf = size.height
                        val cx = wf * 0.5f
                        val cy = hf * 0.52f

                        val boxSide = computeAlbumBoxSidePx(wf, hf, wide)
                        val spineThick = boxSide * 0.088f
                        val slotSpacing = boxSide * 0.44f
                        val expandSplit = boxSide * 0.54f
                        val zCam = boxSide * 2.02f
                        val nearPlaneScaleRef = zCam - boxSide * 0.5f

                        val scrollVal = scrollIndex
                        val expVal = expandAnim.value
                        val expIdx = expandedIndex

                        // 仅渲染可视范围内的专辑，并按离画面中心距离由远到近排序（100% 精准 3D 遮挡！）
                        val visibleIndices = ArrayList<Int>(15)
                        val centerApprox = scrollVal.roundToInt()
                        val minI = (centerApprox - 6).coerceAtLeast(0)
                        val maxI = (centerApprox + 6).coerceAtMost(items.lastIndex)
                        for (i in minI..maxI) visibleIndices.add(i)

                        fun worldXOf(i: Int): Float {
                            val base = (i - scrollVal) * slotSpacing
                            return when {
                                expIdx !in items.indices || expVal <= 0.001f -> base
                                i == expIdx -> base * (1f - expVal)
                                i < expIdx -> base - expandSplit * expVal
                                else -> base + expandSplit * expVal
                            }
                        }

                        // 画家算法：越远离中心越先绘制，展开中的主角永远压轴绘制在最前
                        visibleIndices.sortWith(
                            compareByDescending<Int> { idx ->
                                if (idx == expIdx && expVal > 0.05f) -1f else abs(worldXOf(idx))
                            },
                        )

                        latestHitQuads.clear()

                        drawIntoCanvas { canvas ->
                            val native = canvas.nativeCanvas
                            for (i in visibleIndices) {
                                val item = items[i]
                                val key = item.sourceKey + "/" + item.id
                                val tex = textureMap[key] ?: defaultFallbackTextures(item)
                                val wx = worldXOf(i)
                                val isExpandedThis = (i == expIdx && expVal > 0.001f)
                                val wz = if (isExpandedThis) boxSide * 0.14f * expVal else 0f
                                // 展开时旋至约 83°：既正面清晰展示完整封面，又保留一点极具高级感的实体 3D 立体纵深！
                                val yawDeg = if (isExpandedThis) expandSign * 83.5f * expVal else 0f

                                val hit = draw3DAlbumCuboid(
                                    canvas = native,
                                    scratch = scratch,
                                    coverBmp = tex.coverBmp,
                                    spineBmp = tex.spineBmp,
                                    cx = cx,
                                    cy = cy,
                                    worldX = wx,
                                    worldZ = wz,
                                    boxSide = boxSide,
                                    spineThick = spineThick,
                                    yawDeg = yawDeg,
                                    zCam = zCam,
                                    nearRef = nearPlaneScaleRef,
                                    isFocused = isExpandedThis,
                                    expandProgress = if (isExpandedThis) expVal else 0f,
                                )
                                latestHitQuads.add(AlbumHitQuad(i, hit.first, hit.second))
                            }
                        }
                    }

                    // ================= 底部极简信息与播放三角键 =================
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(footerReserve),
                        contentAlignment = Alignment.Center,
                    ) {
                        val expandedItem = items.getOrNull(expandedIndex)
                        if (expandedItem != null && expandAnim.value > 0.25f) {
                            val hint = remember(expandedItem.sourceKey, expandedItem.id) {
                                progressHint(expandedItem)
                            }
                            ExpandedAlbumFooter(
                                item = expandedItem,
                                hint = hint,
                                wide = wide,
                                editing = editing,
                                onOpen = { onOpen(expandedItem) },
                                onRemove = {
                                    onRemove(expandedItem)
                                    collapseExpanded()
                                },
                            )
                        } else {
                            // 浏览立排时的极克制底部提示与当前中心专辑名
                            val centerItem = items.getOrNull(currentCenterIdx)
                            Column(
                                Modifier.padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (centerItem != null) {
                                    Text(
                                        text = readableName(centerItem.name, "未知专辑"),
                                        color = Color.White.copy(alpha = 0.82f),
                                        fontSize = if (wide) 14.5.sp else 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "${currentCenterIdx + 1} / ${items.size}  ·  左右滑动浏览唱片，轻点任意专辑展开",
                                    modifier = Modifier.padding(top = 6.dp),
                                    color = Color.White.copy(alpha = 0.42f),
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeAlbumBoxSidePx(wf: Float, hf: Float, wide: Boolean): Float {
    return if (wide) {
        minOf(hf * 0.78f, wf * 0.29f).coerceIn(140f, 560f)
    } else {
        minOf(wf * 0.58f, hf * 0.60f).coerceIn(180f, 680f)
    }
}

/**
 * 真 3D 长方体专辑投影渲染器：
 * - 严格按同一全球相机灭点 `(cx, cy)` 投影立式侧脊面 + 左/右封面面；
 * - 背面自动剔除（2D 叉积 > 0 才绘制），确保左右专辑均正面朝向读者且绝不镜像翻转；
 * - 附带自然纵深渐暗光影与前棱微高光线，还原实体 CD/LP 唱片盒的质感。
 */
private fun draw3DAlbumCuboid(
    canvas: AndroidCanvas,
    scratch: Album3DScratch,
    coverBmp: Bitmap,
    spineBmp: Bitmap,
    cx: Float,
    cy: Float,
    worldX: Float,
    worldZ: Float,
    boxSide: Float,
    spineThick: Float,
    yawDeg: Float,
    zCam: Float,
    nearRef: Float,
    isFocused: Boolean,
    expandProgress: Float,
): Pair<FloatArray?, FloatArray?> {
    val halfH = boxSide * 0.5f
    val halfW = boxSide * 0.5f
    val halfT = spineThick * 0.5f
    val rad = Math.toRadians(yawDeg.toDouble())
    val cosY = cos(rad).toFloat()
    val sinY = sin(rad).toFloat()

    fun projX(lx: Float, lz: Float): Float {
        val wx = worldX + (lx * cosY + lz * sinY)
        val wz = worldZ + (-lx * sinY + lz * cosY)
        val denom = (zCam - wz).coerceAtLeast(boxSide * 0.35f)
        return cx + wx * (nearRef / denom)
    }

    fun projY(lx: Float, ly: Float, lz: Float): Float {
        val wz = worldZ + (-lx * sinY + lz * cosY)
        val denom = (zCam - wz).coerceAtLeast(boxSide * 0.35f)
        return cy + ly * (nearRef / denom)
    }

    fun projectQuad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
    ): FloatArray = floatArrayOf(
        projX(x0, z0), projY(x0, y0, z0),
        projX(x1, z1), projY(x1, y1, z1),
        projX(x2, z2), projY(x2, y2, z2),
        projX(x3, z3), projY(x3, y3, z3),
    )

    fun isFrontFacing(q: FloatArray): Boolean {
        val e1x = q[2] - q[0]
        val e1y = q[3] - q[1]
        val e2x = q[6] - q[0]
        val e2y = q[7] - q[1]
        return (e1x * e2y - e1y * e2x) > 12f
    }

    fun drawTexturedQuad(bmp: Bitmap, q: FloatArray, depthDarkLeft: Int, depthDarkRight: Int, edgeHighlight: Boolean) {
        if (bmp.isRecycled) return
        val src = scratch.srcPts
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        src[0] = 0f; src[1] = 0f
        src[2] = bw; src[3] = 0f
        src[4] = bw; src[5] = bh
        src[6] = 0f; src[7] = bh
        if (!scratch.polyMatrix.setPolyToPoly(src, 0, q, 0, 4)) return

        canvas.save()
        canvas.drawBitmap(bmp, scratch.polyMatrix, scratch.bmpPaint)

        // 3D 纵深压暗渐变（贴近外侧亮，往内收进背景渐暗，立体纵深感极强）
        if (depthDarkLeft != 0 || depthDarkRight != 0) {
            val path = scratch.quadPath.apply {
                rewind()
                moveTo(q[0], q[1])
                lineTo(q[2], q[3])
                lineTo(q[4], q[5])
                lineTo(q[6], q[7])
                close()
            }
            scratch.shadePaint.shader = LinearGradient(
                q[0], (q[1] + q[7]) * 0.5f,
                q[2], (q[3] + q[5]) * 0.5f,
                depthDarkLeft,
                depthDarkRight,
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, scratch.shadePaint)
        }

        // 棱角极细高光描边，提升实体 CD 盒的锐度
        if (edgeHighlight) {
            val path = scratch.quadPath.apply {
                rewind()
                moveTo(q[0], q[1])
                lineTo(q[2], q[3])
                lineTo(q[4], q[5])
                lineTo(q[6], q[7])
                close()
            }
            scratch.edgePaint.color = if (isFocused) 0x3AFFFFFF else 0x22FFFFFF
            canvas.drawPath(path, scratch.edgePaint)
        }
        canvas.restore()
    }

    // 1. 封面侧面：右面 (x = +halfT) 用于左侧队列和展开态；左面 (x = -halfT) 用于右侧队列
    val rightCoverQuad = projectQuad(
        +halfT, -halfH, +halfW,
        +halfT, -halfH, -halfW,
        +halfT, +halfH, -halfW,
        +halfT, +halfH, +halfW,
    )
    val leftCoverQuad = projectQuad(
        -halfT, -halfH, -halfW,
        -halfT, -halfH, +halfW,
        -halfT, +halfH, +halfW,
        -halfT, +halfH, -halfW,
    )
    // 2. 前侧脊面 (z = +halfW)
    val spineQuad = projectQuad(
        -halfT, -halfH, +halfW,
        +halfT, -halfH, +halfW,
        +halfT, +halfH, +halfW,
        -halfT, +halfH, +halfW,
    )

    var visibleCoverQuad: FloatArray? = null
    var visibleSpineQuad: FloatArray? = null

    val farShadeAlpha = ((1f - expandProgress * 0.78f) * 0x62).roundToInt().coerceIn(0, 255) shl 24
    val nearShadeAlpha = ((1f - expandProgress) * 0x10).roundToInt().coerceIn(0, 255) shl 24

    // 先绘制封面侧面（位于侧脊之后）
    if (isFrontFacing(rightCoverQuad)) {
        drawTexturedQuad(coverBmp, rightCoverQuad, nearShadeAlpha, farShadeAlpha, edgeHighlight = true)
        visibleCoverQuad = rightCoverQuad
    } else if (isFrontFacing(leftCoverQuad)) {
        drawTexturedQuad(coverBmp, leftCoverQuad, farShadeAlpha, nearShadeAlpha, edgeHighlight = true)
        visibleCoverQuad = leftCoverQuad
    }

    // 再绘制前侧脊面（始终位于最前端棱角）
    if (isFrontFacing(spineQuad)) {
        val spineShade = if (isFocused) 0x22000000 else 0x0A000000
        drawTexturedQuad(spineBmp, spineQuad, spineShade, 0x26000000, edgeHighlight = true)
        visibleSpineQuad = spineQuad
    }

    return visibleSpineQuad to visibleCoverQuad
}

/** 逆序命中检测（从最前层往后层检查点击坐标是否落在该专辑的侧脊或封面四边形内） */
private fun hitTestAlbum(point: Offset, quads: List<AlbumHitQuad>): Int {
    for (i in quads.lastIndex downTo 0) {
        val entry = quads[i]
        if (entry.spineQuad != null && pointInConvexQuad(point.x, point.y, entry.spineQuad)) {
            return entry.index
        }
        if (entry.coverQuad != null && pointInConvexQuad(point.x, point.y, entry.coverQuad)) {
            return entry.index
        }
    }
    return -1
}

private fun pointInConvexQuad(px: Float, py: Float, q: FloatArray): Boolean {
    var pos = 0
    var neg = 0
    for (i in 0 until 4) {
        val ax = q[i * 2]
        val ay = q[i * 2 + 1]
        val bx = q[((i + 1) % 4) * 2]
        val by = q[((i + 1) % 4) * 2 + 1]
        val cross = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
        if (cross > 0f) pos++ else if (cross < 0f) neg++
    }
    return pos == 0 || neg == 0
}

/** 异步加载高清封面并实时提取和谐侧脊色调、合成顶部微缩图 + 竖排专辑名侧脊贴图 */
private suspend fun buildAlbumTextures(context: Context, item: ReadingItem): AlbumTextures =
    withContext(Dispatchers.IO) {
        val title = readableName(item.name, "未知专辑")
        val rawUrl = item.cover.takeUnless { ReadingCoverPlaceholder.isPlaceholder(it) }.orEmpty()
        var loadedCover: Bitmap? = null
        if (rawUrl.isNotBlank()) {
            val req = picSampleRequest(context, rawUrl, 512)
            if (req != null) {
                val res = runCatching { SingletonImageLoader.get(context).execute(req) as? SuccessResult }.getOrNull()
                val bmp = runCatching { res?.image?.toBitmap() }.getOrNull()
                if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                    loadedCover = centerCropSquare(bmp, 440)
                }
            }
        }
        val coverBmp = loadedCover ?: renderFallbackCoverBitmap(title, item.author, albumSpineColor(item.id).toArgb())
        val spineColor = extractSpineColor(coverBmp, albumSpineColor(item.id).toArgb())
        val spineBmp = renderSpineBitmap(coverBmp, title, item.author, spineColor)
        AlbumTextures(coverBmp = coverBmp, spineBmp = spineBmp, spineArgb = spineColor)
    }

private fun centerCropSquare(src: Bitmap, targetSize: Int): Bitmap {
    val side = minOf(src.width, src.height)
    val x = (src.width - side) / 2
    val y = (src.height - side) / 2
    val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    canvas.drawBitmap(
        src,
        Rect(x, y, x + side, y + side),
        Rect(0, 0, targetSize, targetSize),
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
    )
    return out
}

private fun extractSpineColor(cover: Bitmap, fallback: Int): Int {
    val palette = runCatching { Palette.from(cover).maximumColorCount(12).generate() }.getOrNull()
        ?: return fallback
    val picked = palette.mutedSwatch?.rgb
        ?: palette.darkMutedSwatch?.rgb
        ?: palette.lightMutedSwatch?.rgb
        ?: palette.dominantSwatch?.rgb
        ?: fallback
    return picked
}

/** 合成高度还原参考图的实体 CD/LP 侧脊贴图：顶部迷你专辑缩略图 + 90° 竖排专辑名与作者 */
private fun renderSpineBitmap(cover: Bitmap, title: String, author: String, spineArgb: Int): Bitmap {
    val w = 52
    val h = 560
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(spineArgb)

    // 立体微圆角脊背左右高光阴影
    val sheen = Paint().apply {
        shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x28FFFFFF, 0x00FFFFFF, 0x00000000, 0x36000000),
            floatArrayOf(0f, 0.25f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sheen)

    // 顶部经典迷你方形专辑封面缩略图（参考图每张唱片脊顶的灵魂细节！）
    val thumbPad = 7
    val thumbSize = w - thumbPad * 2
    val thumbDst = RectF(thumbPad.toFloat(), 14f, (thumbPad + thumbSize).toFloat(), 14f + thumbSize)
    canvas.drawBitmap(
        cover,
        Rect(0, 0, cover.width, cover.height),
        thumbDst,
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
    )
    val thumbFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
        color = 0x44FFFFFF
    }
    canvas.drawRect(thumbDst, thumbFrame)

    // 侧脊文字自适应明暗对比色
    val r = (spineArgb shr 16) and 0xFF
    val g = (spineArgb shr 8) and 0xFF
    val b = spineArgb and 0xFF
    val luma = r * 0.299f + g * 0.587f + b * 0.114f
    val primaryInk = if (luma < 148f) 0xF2F5F7FA.toInt() else 0xE8161820.toInt()
    val secondaryInk = if (luma < 148f) 0xA8E0E4EE.toInt() else 0xA02C303D.toInt()

    // 90° 顺时针旋转沿侧脊从上往下印刷专辑名 + 作者
    val textStartY = 14f + thumbSize + 22f
    val maxTextLen = h - textStartY - 26f
    canvas.save()
    canvas.translate(w * 0.5f, textStartY)
    canvas.rotate(90f)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = primaryInk
        textSize = 21f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val authorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = secondaryInk
        textSize = 18f
        typeface = Typeface.DEFAULT
    }
    val baselineY = -(titlePaint.ascent() + titlePaint.descent()) * 0.5f

    val cleanAuthor = author.takeIf { it.isNotBlank() && it != title }.orEmpty()
    val displayTitle = ellipsizeCanvasText(title, titlePaint, if (cleanAuthor.isEmpty()) maxTextLen else maxTextLen * 0.64f)
    canvas.drawText(displayTitle, 0f, baselineY, titlePaint)
    if (cleanAuthor.isNotEmpty()) {
        val xAfter = titlePaint.measureText(displayTitle) + 18f
        val remain = maxTextLen - xAfter
        if (remain > 32f) {
            val displayAuthor = ellipsizeCanvasText(cleanAuthor, authorPaint, remain)
            canvas.drawText(displayAuthor, xAfter, baselineY, authorPaint)
        }
    }
    canvas.restore()
    return bmp
}

private fun ellipsizeCanvasText(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    val ell = "…"
    val ew = paint.measureText(ell)
    var end = text.length
    while (end > 1 && paint.measureText(text, 0, end) + ew > maxWidth) end--
    return text.substring(0, end) + ell
}

private fun renderFallbackCoverBitmap(title: String, author: String, baseArgb: Int): Bitmap {
    val side = 320
    val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, side.toFloat(), side.toFloat(),
            baseArgb, 0xFF12141C.toInt(),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), bgPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x22FFFFFF
    }
    for (i in 1..3) {
        canvas.drawCircle(side * 0.5f, side * 0.44f, side * (0.14f + i * 0.09f), ringPaint)
    }

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF2FFFFFF.toInt()
        textSize = 28f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val clipped = ellipsizeCanvasText(title, titlePaint, side * 0.82f)
    canvas.drawText(clipped, side * 0.5f, side * 0.78f, titlePaint)
    if (author.isNotBlank()) {
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAAFFFFFF.toInt()
            textSize = 18f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(ellipsizeCanvasText(author, subPaint, side * 0.78f), side * 0.5f, side * 0.88f, subPaint)
    }
    return bmp
}

private val fallbackCache = HashMap<String, AlbumTextures>()

private fun defaultFallbackTextures(item: ReadingItem): AlbumTextures {
    val key = item.sourceKey + "/" + item.id
    return synchronized(fallbackCache) {
        fallbackCache.getOrPut(key) {
            if (fallbackCache.size > 32) fallbackCache.clear()
            val color = albumSpineColor(item.id).toArgb()
            val title = readableName(item.name, "未知专辑")
            val cover = renderFallbackCoverBitmap(title, item.author, color)
            val spine = renderSpineBitmap(cover, title, item.author, color)
            AlbumTextures(cover, spine, color)
        }
    }
}

/** 极简暗曜顶栏：返回 +「专辑 | 画廊」+ 搜索 + 管理（严格单行不换行） */
@Composable
private fun AlbumShelfTopBar(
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = Color.White.copy(alpha = 0.90f),
                modifier = Modifier.size(22.dp),
            )
        }

        Spacer(Modifier.width(4.dp))

        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.08f))
                .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.18f))
                    .padding(horizontal = 13.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "专辑",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onSwitchToGallery)
                    .padding(horizontal = 13.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "画廊",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Spacer(Modifier.weight(1f))

        if (hasEnoughForSearch) {
            IconButton(onClick = onToggleSearch, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "查找专辑",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (count > 0) {
            Box(
                Modifier
                    .padding(start = 4.dp, end = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (editing) Color(0xFFFF4D6A) else Color.White.copy(alpha = 0.10f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                    .clickable(onClick = onToggleEdit)
                    .padding(horizontal = 13.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (editing) "完成" else "管理",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun AlbumSearchBar(
    query: String,
    accent: Color,
    onQueryChange: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(38.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text("在收藏专辑中查找…", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.45f))
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(accent),
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = "清空",
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp).clip(CircleShape).clickable { onQueryChange("") },
            )
        }
    }
}

/** 展开专辑底部的极简标题、作者/进度与纯净播放三角键（严格还原参考图风格） */
@Composable
private fun ExpandedAlbumFooter(
    item: ReadingItem,
    hint: String?,
    wide: Boolean,
    editing: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val title = readableName(item.name, "未知专辑")
    val meta = listOfNotNull(
        item.author.takeIf { it.isNotBlank() },
        hint?.takeIf { it.isNotBlank() } ?: item.remarks.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = if (wide) 16.5.sp else 19.sp,
            lineHeight = if (wide) 21.sp else 25.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                modifier = Modifier.padding(top = 3.dp),
                color = Color.White.copy(alpha = 0.58f),
                fontSize = if (wide) 11.5.sp else 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(if (wide) 4.dp else 8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconButton(onClick = onOpen, modifier = Modifier.size(if (wide) 36.dp else 44.dp)) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "进入播放",
                    tint = Color.White,
                    modifier = Modifier.size(if (wide) 28.dp else 34.dp),
                )
            }
            AnimatedVisibility(visible = editing, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x40FF4D6A))
                        .border(0.7.dp, Color(0x88FF7A8F), RoundedCornerShape(50))
                        .clickable(onClick = onRemove)
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, null, tint = Color(0xFFFFD0D8), modifier = Modifier.size(15.dp))
                        Text("移出", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

private fun albumSpineColor(key: String): Color {
    val swatches = listOf(
        Color(0xFF2B3042), // 午夜黑胶蓝
        Color(0xFF4A3642), // 复古绛紫
        Color(0xFF6B503B), // 焦糖牛皮棕
        Color(0xFFCBD1DC), // 哑光银灰 CD 脊
        Color(0xFF283A42), // 深海青黑
        Color(0xFF393B44), // 炭黑唱片套
        Color(0xFF7D6959), // 暖灰褐
        Color(0xFF33445B), // 靛青盒
    )
    return swatches[abs(key.hashCode()) % swatches.size]
}
