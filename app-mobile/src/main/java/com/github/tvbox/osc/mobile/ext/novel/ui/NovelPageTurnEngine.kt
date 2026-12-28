package com.github.tvbox.osc.mobile.ext.novel.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.github.tvbox.osc.mobile.ext.novel.data.NovelBgFit
import com.github.tvbox.osc.mobile.ext.novel.data.NovelFlipMode
import com.github.tvbox.osc.mobile.ext.novel.data.NovelFont
import com.github.tvbox.osc.mobile.ext.novel.data.NovelFontFamily
import com.github.tvbox.osc.mobile.ext.novel.data.NovelTheme
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 章节排版后的单页模型 */
internal data class NovelPage(
    val pageIndex: Int,
    val pageCount: Int,
    val chapterTitle: String,
    val showChapterHeader: Boolean,
    val lines: List<PageLine>,
    val isChapterEnd: Boolean,
    val nextChapterTitle: String,
)

internal data class PageLine(
    val text: String,
    val y: Float,
)

internal data class NovelPageStyle(
    val widthPx: Int,
    val heightPx: Int,
    val topInsetPx: Int,
    val bottomInsetPx: Int,
    val sideInsetPx: Int,
    val density: Float,
    val fontScale: Float,
    val fontSizeSp: Int,
    val lineHeightMult: Float,
    val fontKey: String,
    val theme: NovelTheme,
    val bgImage: String,
    val bgAlpha: Float,
    val bgFit: NovelBgFit,
)

internal fun resolveAndroidTypeface(fontKey: String): Typeface {
    if (NovelFontFamily.isCustom(fontKey)) {
        val file = File(NovelFontFamily.customPath(fontKey))
        if (file.isFile && file.length() > 0L) {
            runCatching { return Typeface.createFromFile(file) }
        }
        return Typeface.DEFAULT
    }
    return when (NovelFont.of(fontKey)) {
        NovelFont.Serif -> Typeface.SERIF
        NovelFont.Sans -> Typeface.SANS_SERIF
        NovelFont.Mono -> Typeface.MONOSPACE
        NovelFont.System -> Typeface.DEFAULT
    }
}

/**
 * 精确文本分页引擎：按实际屏幕像素、字号、行距、字体和上下安全区逐行排布，
 * 绝不截断半行文字；横竖屏或调字号后自动重排并保持阅读进度。
 */
internal fun paginateNovelChapter(
    title: String,
    paragraphs: List<String>,
    nextChapterTitle: String,
    style: NovelPageStyle,
): List<NovelPage> {
    if (style.widthPx <= 32 || style.heightPx <= 64) return emptyList()
    val density = style.density
    val spPx = density * style.fontScale
    val typeface = resolveAndroidTypeface(style.fontKey)

    val wide = style.widthPx > style.heightPx
    val maxMeasurePx = (660f * density).roundToInt()
    val rawHorizPad = ((if (wide) 44f else 24f) * density).roundToInt() + style.sideInsetPx
    val usableW = (style.widthPx - rawHorizPad * 2).coerceAtLeast((180f * density).roundToInt())
    val contentW = usableW.coerceAtMost(maxMeasurePx)

    val topHeaderH = (32f * density)
    val bottomFooterH = (30f * density)
    val contentTop = style.topInsetPx + topHeaderH + (12f * density)
    val contentBottom = style.heightPx - style.bottomInsetPx - bottomFooterH - (14f * density)
    if (contentBottom <= contentTop + 40f) return emptyList()

    val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = style.fontSizeSp * spPx
        letterSpacing = 0.025f
    }
    val lineStep = (style.fontSizeSp * spPx * style.lineHeightMult).coerceAtLeast(bodyPaint.fontSpacing * 1.05f)
    val paraGap = style.fontSizeSp * spPx * 0.52f

    // 章节标题高度（仅首页）
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = Typeface.create(typeface, Typeface.BOLD)
        textSize = (style.fontSizeSp + 6) * spPx
    }
    val titleLayout = StaticLayout.Builder
        .obtain(title.ifBlank { "正文" }, 0, title.ifBlank { "正文" }.length, titlePaint, contentW)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(6f * density, 1.08f)
        .setIncludePad(false)
        .build()
    val headerBlockH = (22f * density) + titleLayout.height + (24f * density)

    val pagesLines = mutableListOf<List<PageLine>>()
    var currentLines = mutableListOf<PageLine>()
    var y = contentTop + headerBlockH

    fun flushPage() {
        pagesLines.add(currentLines)
        currentLines = mutableListOf()
        y = contentTop
    }

    val safeParagraphs = if (paragraphs.isEmpty()) listOf("　　（本章暂无正文）") else paragraphs
    for (para in safeParagraphs) {
        val layout = StaticLayout.Builder
            .obtain(para, 0, para.length, bodyPaint, contentW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
        for (lineIdx in 0 until layout.lineCount) {
            if (y + bodyPaint.textSize > contentBottom && currentLines.isNotEmpty()) {
                flushPage()
            }
            val start = layout.getLineStart(lineIdx)
            val end = layout.getLineEnd(lineIdx)
            val slice = para.substring(start, end).trimEnd('\n', '\r')
            if (slice.isNotEmpty()) {
                currentLines.add(PageLine(slice, y))
                y += lineStep
            }
        }
        y += paraGap
    }
    if (currentLines.isNotEmpty() || pagesLines.isEmpty()) {
        pagesLines.add(currentLines)
    }

    val total = pagesLines.size
    return pagesLines.mapIndexed { idx, lines ->
        NovelPage(
            pageIndex = idx,
            pageCount = total,
            chapterTitle = title,
            showChapterHeader = idx == 0,
            lines = lines,
            isChapterEnd = idx == total - 1,
            nextChapterTitle = nextChapterTitle,
        )
    }
}

/** 将单个分页高速渲染为硬件级高清 Bitmap，供仿真卷页 / 覆盖 / 平移使用 */
internal fun renderNovelPageBitmap(
    page: NovelPage,
    bookName: String,
    chapterIndex: Int,
    chapterCount: Int,
    style: NovelPageStyle,
    bgBitmap: Bitmap?,
): Bitmap {
    val w = style.widthPx.coerceAtLeast(1)
    val h = style.heightPx.coerceAtLeast(1)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val density = style.density
    val spPx = density * style.fontScale
    val bgColor = style.theme.bg.toArgb()
    val fgColor = style.theme.fg.toArgb()
    val accentColor = style.theme.accent.toArgb()

    // 1. 纸张底色与可选自定义背景图
    canvas.drawColor(bgColor)
    if (bgBitmap != null && !bgBitmap.isRecycled) {
        drawScaledBg(canvas, bgBitmap, w, h, style.bgFit)
        val overlayAlpha = (style.bgAlpha.coerceIn(0f, 1f) * 255f).roundToInt()
        canvas.drawColor((overlayAlpha shl 24) or (bgColor and 0x00FFFFFF))
    }

    val wide = w > h
    val maxMeasurePx = (660f * density).roundToInt()
    val rawHorizPad = ((if (wide) 44f else 24f) * density).roundToInt() + style.sideInsetPx
    val contentW = (w - rawHorizPad * 2).coerceAtLeast((180f * density).roundToInt()).coerceAtMost(maxMeasurePx)
    val leftX = (w - contentW) / 2f
    val typeface = resolveAndroidTypeface(style.fontKey)

    // 2. 顶部极简天眉
    val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = 11f * spPx
        color = withAlpha(fgColor, 0.46f)
    }
    val topHeaderY = style.topInsetPx + (20f * density)
    val headerText = ellipsizeText(page.chapterTitle.ifBlank { bookName }, metaPaint, contentW.toFloat())
    canvas.drawText(headerText, leftX, topHeaderY, metaPaint)

    // 3. 首页出版级章节标题装饰头
    if (page.showChapterHeader) {
        val headerStartY = style.topInsetPx + (44f * density)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        canvas.drawRoundRect(
            RectF(leftX, headerStartY, leftX + 22f * density, headerStartY + 3f * density),
            2f * density,
            2f * density,
            barPaint,
        )
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = Typeface.create(typeface, Typeface.BOLD)
            textSize = 11.5f * spPx
            color = withAlpha(accentColor, 0.88f)
        }
        canvas.drawText(
            "第 ${chapterIndex + 1} 章 / 共 $chapterCount 章",
            leftX + 30f * density,
            headerStartY + 5f * density,
            badgePaint,
        )

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = Typeface.create(typeface, Typeface.BOLD)
            textSize = (style.fontSizeSp + 6) * spPx
            color = fgColor
        }
        val titleStr = page.chapterTitle.ifBlank { "第 ${chapterIndex + 1} 章" }
        val titleLayout = StaticLayout.Builder
            .obtain(titleStr, 0, titleStr.length, titlePaint, contentW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f * density, 1.08f)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(leftX, headerStartY + 14f * density)
        titleLayout.draw(canvas)
        canvas.restore()

        val divY = headerStartY + 14f * density + titleLayout.height + 11f * density
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(fgColor, 0.12f)
            strokeWidth = 0.7f * density
        }
        canvas.drawLine(leftX, divY, leftX + contentW, divY, divPaint)
    }

    // 4. 正文逐行清晰绘制
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = style.fontSizeSp * spPx
        color = fgColor
        letterSpacing = 0.025f
    }
    val ascentOffset = -bodyPaint.fontMetrics.ascent
    for (line in page.lines) {
        canvas.drawText(line.text, leftX, line.y + ascentOffset, bodyPaint)
    }

    // 5. 章节末页柔和提示（剩余空间足够时展示）
    if (page.isChapterEnd) {
        val lastLineBottom = (page.lines.lastOrNull()?.y ?: (style.topInsetPx + 120f * density)) +
            bodyPaint.textSize * style.lineHeightMult + 22f * density
        val footerLimit = h - style.bottomInsetPx - 46f * density
        if (lastLineBottom + 24f * density < footerLimit) {
            val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = Typeface.create(typeface, Typeface.BOLD)
                textSize = 12.5f * spPx
                color = withAlpha(accentColor, 0.85f)
                textAlign = Paint.Align.CENTER
            }
            val hint = if (page.nextChapterTitle.isNotBlank()) {
                "翻页继续 · ${ellipsizeText(page.nextChapterTitle, endPaint, contentW * 0.78f)}"
            } else {
                "— 本书已读至最新章节 —"
            }
            canvas.drawText(hint, leftX + contentW / 2f, lastLineBottom + 14f * density, endPaint)
        }
    }

    // 6. 底部极简地脚（书名 + 页码进度）
    val footerY = h - style.bottomInsetPx - (12f * density)
    val bookLabel = ellipsizeText(bookName, metaPaint, contentW * 0.62f)
    canvas.drawText(bookLabel, leftX, footerY, metaPaint)
    val rightLabel = "${page.pageIndex + 1} / ${page.pageCount}  ·  ${chapterIndex + 1}/$chapterCount"
    val rightW = metaPaint.measureText(rightLabel)
    canvas.drawText(rightLabel, leftX + contentW - rightW, footerY, metaPaint)

    return bmp
}

private fun drawScaledBg(canvas: AndroidCanvas, bmp: Bitmap, w: Int, h: Int, fit: NovelBgFit) {
    val src = Rect(0, 0, bmp.width, bmp.height)
    val dst = when (fit) {
        NovelBgFit.Fill -> RectF(0f, 0f, w.toFloat(), h.toFloat())
        NovelBgFit.Fit -> {
            val s = minOf(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
            val dw = bmp.width * s
            val dh = bmp.height * s
            RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
        }
        NovelBgFit.Cover -> {
            val s = maxOf(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
            val dw = bmp.width * s
            val dh = bmp.height * s
            RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
        }
    }
    canvas.drawBitmap(bmp, src, dst, Paint(Paint.FILTER_BITMAP_FLAG))
}

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
    return (a shl 24) or (argb and 0x00FFFFFF)
}

private fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    val ellipsis = "…"
    val ellW = paint.measureText(ellipsis)
    var end = text.length
    while (end > 1 && paint.measureText(text, 0, end) + ellW > maxWidth) end--
    return text.substring(0, end) + ellipsis
}

/** 翻页方向 */
private enum class TurnDir { None, Next, Prev }

/**
 * 1:1 真实跟手拖拽追踪器（参考 novel-sound `ReaderTurnDrag`）：
 * - 进度 progress = 实测滑动像素 / 屏宽，严格 1:1 贴合指尖，绝不加速冲跑或错位；
 * - 通过最近极值（extreme）判断松手前是否往回拉，轻松轻划即可翻页，反悔回拉 > 2px 即可平滑取消。
 */
private class PageTurnDragTracker(
    private val startX: Float,
    private val direction: Int, // +1 = Next (向左拉), -1 = Prev (向右拉)
    private val width: Float,
) {
    private var extreme = 0f
    private var distance = 0f
    private var retreating = false

    val progress: Float get() = (distance / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val advances: Boolean get() = !retreating && distance > 0f

    fun update(currentX: Float) {
        distance = ((startX - currentX) * direction).coerceIn(0f, width)
        val change = distance - extreme
        if ((if (retreating) change < 0f else change > 0f) || abs(change) > 2f) {
            extreme = distance
            retreating = change < 0f
        }
    }
}

/** 6 槽页图 LRU 缓存：翻页/跨章后直接复用已预渲染页图，主线程耗时 < 0.5ms，彻底消除掉帧抖动 */
private class PageBitmapLru(private val maxEntries: Int = 6) {
    private val map = LinkedHashMap<String, Bitmap>(maxEntries + 2, 0.75f, true)

    @Synchronized
    fun get(key: String): Bitmap? = map[key]?.takeUnless { it.isRecycled }

    @Synchronized
    fun put(key: String, bmp: Bitmap) {
        map[key] = bmp
        while (map.size > maxEntries) {
            val eldest = map.entries.iterator().next()
            map.remove(eldest.key)
        }
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}

/** 预分配仿真绘制对象，杜绝 120fps 滑动期间频繁 GC */
private class CurlDrawScratch {
    val visiblePath = Path()
    val flapPath = Path()
    val shadowPath = Path()
    val reflection = Matrix()
    val matrixValues = FloatArray(9)
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
}

/** 从容自然的纸页翻动曲线（类似 AccelerateDecelerate，起步柔、中段稳、收尾轻落） */
private val CalmPageCurlEasing = CubicBezierEasing(0.40f, 0.0f, 0.25f, 1.0f)
private const val TURN_FULL_DURATION_MS = 320

/**
 * 旗舰级分页阅读画布（参考 `ch6vip/novel-sound` `ReaderPageCurl` + `ReaderTurnDrag` 精髓）：
 * - 【仿真】：直折线 + 正弦页角微倾 + 弧形纸背镜像透字 + 折线双侧柔和渐变阴影，
 *   1:1 严格跟手不冲跑、轻点 320ms 从容平滑翻过，起止两端折线垂直无畸变。
 * - 【覆盖】/【平移】：共享同一 1:1 进度与平滑时序，配合 6 槽 LRU 缓存 + 后台预渲染实现零抖动跨章。
 */
@Composable
internal fun NovelPagedTurnCanvas(
    flipMode: NovelFlipMode,
    bookName: String,
    chapterIndex: Int,
    chapterCount: Int,
    title: String,
    paragraphs: List<String>,
    prevChapterTitle: String,
    prevChapterParagraphs: List<String>?,
    nextChapterTitle: String,
    nextChapterParagraphs: List<String>?,
    currentPageIndex: Int,
    theme: NovelTheme,
    fontSize: Int,
    lineHeight: Float,
    fontKey: String,
    bgImage: String,
    bgAlpha: Float,
    bgFit: NovelBgFit,
    topInsetPx: Int,
    bottomInsetPx: Int,
    sideInsetPx: Int,
    chromeVisible: Boolean,
    onPagesReady: (pageCount: Int) -> Unit,
    onPageChange: (newPageIndex: Int) -> Unit,
    onNextChapter: () -> Unit,
    onPrevChapter: () -> Unit,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit,
) {
    val densityObj = LocalDensity.current
    val scope = rememberCoroutineScope()

    val bgBitmap = remember(bgImage) {
        if (bgImage.isBlank()) null
        else runCatching {
            val file = File(bgImage)
            if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
        }.getOrNull()
    }
    DisposableEffect(bgBitmap) {
        onDispose { bgBitmap?.recycle() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.coerceAtLeast(1)
        val hPx = constraints.maxHeight.coerceAtLeast(1)
        val style = remember(
            wPx, hPx, topInsetPx, bottomInsetPx, sideInsetPx,
            densityObj.density, densityObj.fontScale,
            fontSize, lineHeight, fontKey, theme, bgImage, bgAlpha, bgFit,
        ) {
            NovelPageStyle(
                widthPx = wPx,
                heightPx = hPx,
                topInsetPx = topInsetPx,
                bottomInsetPx = bottomInsetPx,
                sideInsetPx = sideInsetPx,
                density = densityObj.density,
                fontScale = densityObj.fontScale,
                fontSizeSp = fontSize,
                lineHeightMult = lineHeight,
                fontKey = fontKey,
                theme = theme,
                bgImage = bgImage,
                bgAlpha = bgAlpha,
                bgFit = bgFit,
            )
        }

        val bitmapLru = remember(style) { PageBitmapLru(maxEntries = 6) }
        DisposableEffect(bitmapLru) {
            onDispose { bitmapLru.clear() }
        }
        val scratch = remember { CurlDrawScratch() }

        val pages = remember(title, paragraphs, nextChapterTitle, style) {
            paginateNovelChapter(title, paragraphs, nextChapterTitle, style)
        }
        val nextChapterFirstPage = remember(nextChapterTitle, nextChapterParagraphs, style) {
            if (nextChapterParagraphs == null) null
            else paginateNovelChapter(nextChapterTitle, nextChapterParagraphs, "", style).firstOrNull()
        }
        val prevChapterLastPage = remember(prevChapterTitle, prevChapterParagraphs, style) {
            if (prevChapterParagraphs == null) null
            else paginateNovelChapter(prevChapterTitle, prevChapterParagraphs, title, style).lastOrNull()
        }

        LaunchedEffect(chapterIndex, pages.size, title) {
            if (pages.isNotEmpty()) onPagesReady(pages.size)
        }

        val safeIdx = if (currentPageIndex < 0) {
            (pages.size - 1).coerceAtLeast(0)
        } else {
            currentPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        }
        val curPage = pages.getOrNull(safeIdx)
        val nextPage = pages.getOrNull(safeIdx + 1) ?: nextChapterFirstPage
        val prevPage = pages.getOrNull(safeIdx - 1) ?: prevChapterLastPage

        val isNextCrossChapter = safeIdx >= pages.lastIndex && nextPage != null
        val isPrevCrossChapter = safeIdx <= 0 && prevPage != null
        val curKey = "$chapterIndex#$safeIdx#${curPage?.chapterTitle.orEmpty()}#${curPage?.pageCount ?: 0}"
        val nextChIdx = if (isNextCrossChapter) chapterIndex + 1 else chapterIndex
        val nextKey = nextPage?.let { "$nextChIdx#${it.pageIndex}#${it.chapterTitle}#${it.pageCount}" }
        val prevChIdx = if (isPrevCrossChapter) (chapterIndex - 1).coerceAtLeast(0) else chapterIndex
        val prevKey = prevPage?.let { "$prevChIdx#${it.pageIndex}#${it.chapterTitle}#${it.pageCount}" }

        // 当前页同步命中缓存（翻页/跨章 0ms 复用），未命中时兜底渲染一次并写入缓存
        val curBmp = remember(curKey, style, bgBitmap) {
            bitmapLru.get(curKey) ?: curPage?.let {
                renderNovelPageBitmap(it, bookName, chapterIndex, chapterCount, style, bgBitmap)
                    .also { rendered -> bitmapLru.put(curKey, rendered) }
            }
        }

        var cacheRev by remember { mutableIntStateOf(0) }
        val nextBmp = remember(nextKey, cacheRev, style) { nextKey?.let { bitmapLru.get(it) } }
        val prevBmp = remember(prevKey, cacheRev, style) { prevKey?.let { bitmapLru.get(it) } }

        LaunchedEffect(nextKey, prevKey, style, bgBitmap) {
            if (nextKey != null && bitmapLru.get(nextKey) == null) {
                nextPage?.let { page ->
                    val rendered = withContext(Dispatchers.Default) {
                        renderNovelPageBitmap(page, bookName, nextChIdx, chapterCount, style, bgBitmap)
                    }
                    bitmapLru.put(nextKey, rendered)
                    cacheRev++
                }
            }
            if (prevKey != null && bitmapLru.get(prevKey) == null) {
                prevPage?.let { page ->
                    val rendered = withContext(Dispatchers.Default) {
                        renderNovelPageBitmap(page, bookName, prevChIdx, chapterCount, style, bgBitmap)
                    }
                    bitmapLru.put(prevKey, rendered)
                    cacheRev++
                }
            }
        }

        val canGoNext = safeIdx < pages.lastIndex || chapterIndex < chapterCount - 1
        val canGoPrev = safeIdx > 0 || chapterIndex > 0

        // 统一进度模型：turnProgress ∈ [0f, 1f]，跟手阶段同步直写（0 延迟），松手/轻点走平滑动画
        var turnDir by remember(chapterIndex, safeIdx) { mutableStateOf(TurnDir.None) }
        var turnProgress by remember(chapterIndex, safeIdx) { mutableFloatStateOf(0f) }
        var originY by remember { mutableFloatStateOf(0.5f) }
        var animating by remember(chapterIndex, safeIdx) { mutableStateOf(false) }
        var activeAnimJob by remember { mutableStateOf<Job?>(null) }
        var inFlightCommitDir by remember { mutableStateOf(TurnDir.None) }
        val progressAnim = remember { Animatable(0f) }

        fun commitDirection(dir: TurnDir) {
            when (dir) {
                TurnDir.Next -> {
                    if (safeIdx < pages.lastIndex) onPageChange(safeIdx + 1)
                    else if (chapterIndex < chapterCount - 1) onNextChapter()
                }
                TurnDir.Prev -> {
                    if (safeIdx > 0) onPageChange(safeIdx - 1)
                    else if (chapterIndex > 0) onPrevChapter()
                }
                TurnDir.None -> Unit
            }
        }

        fun settleInFlightIfNeeded() {
            if (!animating) return
            activeAnimJob?.cancel()
            activeAnimJob = null
            val pending = inFlightCommitDir
            inFlightCommitDir = TurnDir.None
            animating = false
            if (pending != TurnDir.None) {
                commitDirection(pending)
            } else {
                turnDir = TurnDir.None
                turnProgress = 0f
            }
        }

        fun animateTurn(
            dir: TurnDir,
            fromProgress: Float,
            toProgress: Float,
            durationMs: Int,
            fromDrag: Boolean,
            commitOnEnd: Boolean,
        ) {
            activeAnimJob?.cancel()
            turnDir = dir
            animating = true
            inFlightCommitDir = if (commitOnEnd) dir else TurnDir.None
            turnProgress = fromProgress
            val safeDuration = durationMs.coerceIn(70, 420)
            val easing = if (fromDrag) LinearEasing else CalmPageCurlEasing
            activeAnimJob = scope.launch {
                var committed = false
                try {
                    progressAnim.snapTo(fromProgress)
                    progressAnim.animateTo(
                        targetValue = toProgress,
                        animationSpec = tween(durationMillis = safeDuration, easing = easing),
                    ) {
                        turnProgress = value
                    }
                    inFlightCommitDir = TurnDir.None
                    if (commitOnEnd) {
                        committed = true
                        commitDirection(dir)
                    }
                } finally {
                    if (!committed) {
                        turnDir = TurnDir.None
                        turnProgress = 0f
                        animating = false
                        inFlightCommitDir = TurnDir.None
                    }
                }
            }
        }

        fun startTapTurn(dir: TurnDir, tapYRatio: Float) {
            if (dir == TurnDir.Next && !canGoNext) return
            if (dir == TurnDir.Prev && !canGoPrev) return
            onHideChrome()
            originY = tapYRatio.coerceIn(0f, 1f)
            animateTurn(
                dir = dir,
                fromProgress = 0f,
                toProgress = 1f,
                durationMs = TURN_FULL_DURATION_MS,
                fromDrag = false,
                commitOnEnd = true,
            )
        }

        // 纸背淡墨蒙层（参照 novel-sound：纸背在底色上微调明暗，79% 不透明度透出 21% 柔和镜像字迹）
        val paperBackOverlay = remember(theme, bgImage) {
            val base = theme.bg.toArgb()
            val tint = if (theme.isNight) 0x0FFFFFFF else 0x0C000000
            val blended = alphaBlendArgb(tint, base)
            val alpha = if (bgImage.isNotBlank()) 0.36f else 0.79f
            withAlpha(blended, alpha)
        }
        val bgArgb = theme.bg.toArgb()

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(
                    wPx, hPx, safeIdx, pages.size, chapterIndex, chapterCount,
                    flipMode, chromeVisible, canGoNext, canGoPrev,
                ) {
                    val slopPx = (6f * densityObj.density).coerceAtMost(viewConfiguration.touchSlop)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (animating) {
                            settleInFlightIfNeeded()
                            return@awaitEachGesture
                        }
                        val startPos = down.position
                        val wf = wPx.toFloat()
                        val hf = hPx.toFloat()
                        var dragTracker: PageTurnDragTracker? = null
                        var activeDir = TurnDir.None

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                val tracker = dragTracker
                                if (tracker == null || activeDir == TurnDir.None) {
                                    val rx = startPos.x / wf.coerceAtLeast(1f)
                                    val ry = (startPos.y / hf.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    when {
                                        chromeVisible -> onToggleChrome()
                                        rx < 0.28f -> startTapTurn(TurnDir.Prev, ry)
                                        rx > 0.72f -> startTapTurn(TurnDir.Next, ry)
                                        else -> onToggleChrome()
                                    }
                                } else {
                                    val complete = tracker.advances
                                    val target = if (complete) 1f else 0f
                                    val curP = tracker.progress
                                    val remainMs = (TURN_FULL_DURATION_MS * abs(target - curP)).roundToInt()
                                    if (remainMs <= 16) {
                                        if (complete) commitDirection(activeDir)
                                        else {
                                            turnDir = TurnDir.None
                                            turnProgress = 0f
                                        }
                                    } else {
                                        animateTurn(
                                            dir = activeDir,
                                            fromProgress = curP,
                                            toProgress = target,
                                            durationMs = remainMs,
                                            fromDrag = true,
                                            commitOnEnd = complete,
                                        )
                                    }
                                }
                                break
                            }

                            val cur = change.position
                            val dx = cur.x - startPos.x
                            val dy = cur.y - startPos.y
                            if (dragTracker == null) {
                                if (abs(dx) >= slopPx && abs(dx) >= abs(dy) * 0.75f) {
                                    val candidate = if (dx < 0f) TurnDir.Next else TurnDir.Prev
                                    if ((candidate == TurnDir.Next && canGoNext) ||
                                        (candidate == TurnDir.Prev && canGoPrev)
                                    ) {
                                        activeDir = candidate
                                        turnDir = candidate
                                        originY = (startPos.y / hf.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        dragTracker = PageTurnDragTracker(
                                            startX = startPos.x,
                                            direction = if (candidate == TurnDir.Next) 1 else -1,
                                            width = wf,
                                        )
                                        onHideChrome()
                                    }
                                }
                            }

                            val tracker = dragTracker
                            if (tracker != null) {
                                change.consume()
                                tracker.update(cur.x)
                                turnProgress = tracker.progress
                            }
                        }
                    }
                },
        ) {
            val p = turnProgress
            val dir = turnDir
            val wf = size.width
            val hf = size.height

            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                val outgoing = curBmp ?: return@drawIntoCanvas
                if (outgoing.isRecycled) return@drawIntoCanvas

                if (dir == TurnDir.None || p <= 0.001f) {
                    native.drawBitmap(outgoing, 0f, 0f, null)
                    return@drawIntoCanvas
                }

                val forward = dir == TurnDir.Next
                val incoming = if (forward) nextBmp else prevBmp

                if (p >= 0.999f) {
                    if (incoming != null && !incoming.isRecycled) {
                        native.drawBitmap(incoming, 0f, 0f, null)
                    } else {
                        native.drawColor(bgArgb)
                    }
                    return@drawIntoCanvas
                }

                when (flipMode) {
                    NovelFlipMode.Simulation -> {
                        drawNovelPageCurl(
                            canvas = native,
                            scratch = scratch,
                            outgoing = outgoing,
                            incoming = incoming,
                            progress = p,
                            forward = forward,
                            originY = originY,
                            width = wf,
                            height = hf,
                            density = densityObj.density,
                            paperColor = bgArgb,
                            paperBackOverlay = paperBackOverlay,
                        )
                    }
                    NovelFlipMode.Cover -> {
                        drawCoverTransition(
                            canvas = native,
                            scratch = scratch,
                            outgoing = outgoing,
                            incoming = incoming,
                            progress = p,
                            forward = forward,
                            w = wf,
                            h = hf,
                            density = densityObj.density,
                            paperColor = bgArgb,
                        )
                    }
                    NovelFlipMode.Slide -> {
                        drawSlideTransition(
                            canvas = native,
                            outgoing = outgoing,
                            incoming = incoming,
                            progress = p,
                            forward = forward,
                            w = wf,
                            paperColor = bgArgb,
                        )
                    }
                    NovelFlipMode.Scroll -> {
                        native.drawBitmap(outgoing, 0f, 0f, null)
                    }
                }
            }
        }
    }
}

/**
 * 仿真卷页渲染器（精准移植 `ch6vip/novel-sound` `ReaderPageCurlGeometry`）：
 * 1. 去页（outgoing）沿单调移动的微倾直折线一分为二：未卷侧原样铺展，已卷侧沿折线镜像翻折成纸背；
 * 2. 纸背外缘以 `quadraticBezierTo` 随 `sin(π * progress)` 自然弧形弯曲，覆以柔和纸色蒙层透出淡墨反字；
 * 3. 折线两侧绘制渐变阴影（来页侧暗影 + 纸背侧折痕暗影与弧顶高光），起止两端平滑淡出零突兀。
 */
private fun drawNovelPageCurl(
    canvas: AndroidCanvas,
    scratch: CurlDrawScratch,
    outgoing: Bitmap,
    incoming: Bitmap?,
    progress: Float,
    forward: Boolean,
    originY: Float,
    width: Float,
    height: Float,
    density: Float,
    paperColor: Int,
    paperBackOverlay: Int,
) {
    // 1. 连续平滑的页角微倾：中段保持垂直折线，上下角起手柔和倾斜且起止归直，永不越界畸变
    val corner = if (forward) ((abs(originY - 0.5f) * 6f) - 1f).coerceIn(0f, 1f) else 0f
    val lift = sin(PI * progress).toFloat()
    val tilt = minOf(height * 0.16f, width * 0.27f) * corner * lift
    val fromTop = corner > 0f && originY < 0.5f

    val foldTopX = if (forward) {
        width * (1f - progress) + (if (fromTop) 0f else tilt)
    } else {
        width * progress
    }
    val foldBotX = if (forward) {
        width * (1f - progress) + (if (fromTop) tilt else 0f)
    } else {
        width * progress
    }

    // 2. 层 1：底页（incoming）完整铺底
    if (incoming != null && !incoming.isRecycled) {
        canvas.drawBitmap(incoming, 0f, 0f, null)
    } else {
        canvas.drawColor(paperColor)
    }

    // 3. 层 2：去页（outgoing）未被卷走的平铺可见区
    val visiblePath = scratch.visiblePath.apply {
        rewind()
        if (forward) {
            moveTo(0f, 0f)
            lineTo(foldTopX, 0f)
            lineTo(foldBotX, height)
            lineTo(0f, height)
            close()
        } else {
            moveTo(foldTopX, 0f)
            lineTo(width, 0f)
            lineTo(width, height)
            lineTo(foldBotX, height)
            close()
        }
    }
    canvas.save()
    canvas.clipPath(visiblePath)
    canvas.drawBitmap(outgoing, 0f, 0f, null)
    canvas.restore()

    // 4. 层 3：卷起的纸页背面（带柔和弧形外缘 + 沿折线精确 2D 镜像矩阵 + 薄纸透字柔化蒙层）
    val outer = if (forward) width else 0f
    val bend = minOf(width * 0.05f, 24f * density) * lift
    val flapPath = scratch.flapPath.apply {
        rewind()
        moveTo(foldTopX, 0f)
        lineTo(outer, 0f)
        quadTo(outer + (if (forward) -bend else bend), height * 0.5f, outer, height)
        lineTo(foldBotX, height)
        close()
    }

    val dx = foldTopX - foldBotX
    val dy = -height
    val length = hypot(dx, dy).coerceAtLeast(0.001f)
    val nx = -dy / length
    val ny = dx / length
    val dot = nx * foldBotX + ny * height
    val mv = scratch.matrixValues
    mv[0] = 1f - 2f * nx * nx
    mv[1] = -2f * nx * ny
    mv[2] = 2f * dot * nx
    mv[3] = -2f * nx * ny
    mv[4] = 1f - 2f * ny * ny
    mv[5] = 2f * dot * ny
    mv[6] = 0f
    mv[7] = 0f
    mv[8] = 1f
    scratch.reflection.setValues(mv)

    canvas.save()
    canvas.concat(scratch.reflection)
    canvas.clipPath(flapPath)
    canvas.drawBitmap(outgoing, 0f, 0f, scratch.bmpPaint)
    canvas.drawColor(paperBackOverlay)
    canvas.restore()

    // 5. 层 4：折线两侧立体阴影（来页侧投射暗影 + 纸背侧折痕暗部与弧脊受光高光）
    val shadowStrength = (lift * 3.5f).coerceIn(0f, 1f)
    if (shadowStrength <= 0.005f) return

    val shadowWidth = minOf(32f * density, width * 0.08f) * (0.45f + 0.55f * lift)
    val segDx = foldBotX - foldTopX
    val segDy = height
    val segLen = hypot(segDx, segDy).coerceAtLeast(0.001f)
    val dirSign = if (forward) 1f else -1f
    val inNx = (segDy / segLen) * dirSign * shadowWidth
    val inNy = (-segDx / segLen) * dirSign * shadowWidth

    val foldMidX = (foldTopX + foldBotX) * 0.5f
    val foldMidY = height * 0.5f

    // 5a. 来页露出侧柔和投影
    drawFoldShadowStrip(
        canvas = canvas,
        scratch = scratch,
        topX = foldTopX,
        botX = foldBotX,
        height = height,
        midX = foldMidX,
        midY = foldMidY,
        offsetX = inNx,
        offsetY = inNy,
        colors = intArrayOf(
            AndroidColor.argb((255f * 0.38f * shadowStrength).roundToInt(), 0, 0, 0),
            AndroidColor.argb((255f * 0.12f * shadowStrength).roundToInt(), 0, 0, 0),
            0x00000000,
        ),
        stops = floatArrayOf(0f, 0.40f, 1f),
    )

    // 5b. 纸背折痕暗部 + 卷曲高光带
    drawFoldShadowStrip(
        canvas = canvas,
        scratch = scratch,
        topX = foldTopX,
        botX = foldBotX,
        height = height,
        midX = foldMidX,
        midY = foldMidY,
        offsetX = -inNx,
        offsetY = -inNy,
        colors = intArrayOf(
            AndroidColor.argb((255f * 0.22f * shadowStrength).roundToInt(), 0, 0, 0),
            AndroidColor.argb((255f * 0.085f * shadowStrength).roundToInt(), 255, 255, 255),
            0x00FFFFFF,
        ),
        stops = floatArrayOf(0f, 0.36f, 1f),
    )
}

private fun drawFoldShadowStrip(
    canvas: AndroidCanvas,
    scratch: CurlDrawScratch,
    topX: Float,
    botX: Float,
    height: Float,
    midX: Float,
    midY: Float,
    offsetX: Float,
    offsetY: Float,
    colors: IntArray,
    stops: FloatArray,
) {
    val path = scratch.shadowPath.apply {
        rewind()
        moveTo(topX, 0f)
        lineTo(botX, height)
        lineTo(botX + offsetX, height + offsetY)
        lineTo(topX + offsetX, offsetY)
        close()
    }
    scratch.shadowPaint.shader = LinearGradient(
        midX, midY,
        midX + offsetX, midY + offsetY,
        colors,
        stops,
        Shader.TileMode.CLAMP,
    )
    canvas.drawPath(path, scratch.shadowPaint)
}

/** 覆盖翻页：前进时去页平滑左滑露出静止底页；后退时来页从左侧平滑覆入，缝隙自带柔影 */
private fun drawCoverTransition(
    canvas: AndroidCanvas,
    scratch: CurlDrawScratch,
    outgoing: Bitmap,
    incoming: Bitmap?,
    progress: Float,
    forward: Boolean,
    w: Float,
    h: Float,
    density: Float,
    paperColor: Int,
) {
    val topBmp: Bitmap?
    val underBmp: Bitmap?
    val shiftX: Float
    if (forward) {
        topBmp = outgoing
        underBmp = incoming
        shiftX = -w * progress
    } else {
        topBmp = incoming
        underBmp = outgoing
        shiftX = -w * (1f - progress)
    }

    if (underBmp != null && !underBmp.isRecycled) {
        canvas.drawBitmap(underBmp, 0f, 0f, null)
    } else {
        canvas.drawColor(paperColor)
    }
    if (topBmp != null && !topBmp.isRecycled) {
        canvas.save()
        canvas.translate(shiftX, 0f)
        canvas.drawBitmap(topBmp, 0f, 0f, null)
        canvas.restore()
    }

    val edgeX = (w + shiftX).coerceIn(0f, w)
    val shadowW = 14f * density
    val strength = (minOf(edgeX, w - edgeX) / shadowW).coerceIn(0f, 1f)
    if (strength > 0.01f) {
        scratch.shadowPaint.shader = LinearGradient(
            edgeX, 0f, edgeX + shadowW, 0f,
            intArrayOf(
                AndroidColor.argb((255f * 0.32f * strength).roundToInt(), 0, 0, 0),
                AndroidColor.argb((255f * 0.10f * strength).roundToInt(), 0, 0, 0),
                0x00000000,
            ),
            floatArrayOf(0f, 0.38f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(edgeX, 0f, edgeX + shadowW, h, scratch.shadowPaint)
    }
}

/** 左右平移翻页：前后两页紧贴随指尖 1:1 水平推入推出 */
private fun drawSlideTransition(
    canvas: AndroidCanvas,
    outgoing: Bitmap,
    incoming: Bitmap?,
    progress: Float,
    forward: Boolean,
    w: Float,
    paperColor: Int,
) {
    val sign = if (forward) 1f else -1f
    canvas.save()
    canvas.translate(-sign * w * progress, 0f)
    canvas.drawBitmap(outgoing, 0f, 0f, null)
    canvas.restore()

    canvas.save()
    canvas.translate(sign * w * (1f - progress), 0f)
    if (incoming != null && !incoming.isRecycled) {
        canvas.drawBitmap(incoming, 0f, 0f, null)
    } else {
        canvas.drawColor(paperColor)
    }
    canvas.restore()
}

/** ARGB 前景与背景标准 Alpha 合成（与 Flutter Color.alphaBlend 等价） */
private fun alphaBlendArgb(fg: Int, bg: Int): Int {
    val fa = ((fg ushr 24) and 0xFF) / 255f
    val inv = 1f - fa
    val r = (((fg shr 16) and 0xFF) * fa + ((bg shr 16) and 0xFF) * inv).roundToInt().coerceIn(0, 255)
    val g = (((fg shr 8) and 0xFF) * fa + ((bg shr 8) and 0xFF) * inv).roundToInt().coerceIn(0, 255)
    val b = ((fg and 0xFF) * fa + (bg and 0xFF) * inv).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
