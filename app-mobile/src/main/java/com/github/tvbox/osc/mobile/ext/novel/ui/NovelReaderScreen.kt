package com.github.tvbox.osc.mobile.ext.novel.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.novel.NovelFullscreen
import com.github.tvbox.osc.mobile.ext.novel.data.NovelBgFit
import com.github.tvbox.osc.mobile.ext.novel.data.NovelContent
import com.github.tvbox.osc.mobile.ext.novel.data.NovelCustomFont
import com.github.tvbox.osc.mobile.ext.novel.data.NovelFlipMode
import com.github.tvbox.osc.mobile.ext.novel.data.NovelFont
import com.github.tvbox.osc.mobile.ext.novel.data.NovelFontFamily
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.ext.novel.data.NovelTheme
import com.github.tvbox.osc.mobile.ext.novel.tts.NovelTts
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingDownload
import com.github.tvbox.osc.mobile.reading.data.ReadingHttp
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.AudioWaveBars
import com.github.tvbox.osc.mobile.reading.ui.DownloadCenterScreen
import com.github.tvbox.osc.mobile.reading.ui.ReaderAction
import com.github.tvbox.osc.mobile.reading.ui.ReaderChoice
import com.github.tvbox.osc.mobile.reading.ui.ReaderControls
import com.github.tvbox.osc.mobile.reading.ui.ReaderSheet
import com.github.tvbox.osc.mobile.reading.ui.ReaderTheme
import com.github.tvbox.osc.mobile.reading.ui.ReadingTocDrawer
import com.github.tvbox.osc.mobile.reading.ui.TocEntry
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 微信读书级小说阅读器：
 * - 6 套精调护眼/夜读纸张色板 + 自定义相册/网络背景图与透明度控制
 * - 优雅出版级段落排版（横屏自动约束 660dp 最佳阅读行宽）
 * - 三区轻点手势：左侧上翻、右侧下翻、中央显隐控制栏
 * - 沉浸微信息顶/底栏（隐藏控件时低干扰展示章名、章序与进度）
 * - 系统 TTS 听书面板 + 本地/网络字体导入 + 离线缓存 + 百章快速目录
 */
@Composable
internal fun NovelReaderScreen(
    source: ReadingSource?,
    detail: ReadingDetail,
    initialChapterIndex: Int,
    initialOffset: Int,
    onBack: () -> Unit,
    onChapterChanged: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chapters = detail.chapters
    var chapterIndex by rememberSaveable(detail.item.id) {
        mutableIntStateOf(initialChapterIndex.coerceIn(0, chapters.lastIndex.coerceAtLeast(0)))
    }
    var offset by rememberSaveable(detail.item.id) { mutableIntStateOf(initialOffset.coerceIn(0, 1000)) }
    LaunchedEffect(chapterIndex) { onChapterChanged(chapterIndex) }
    val initialCached = remember(detail.item.id, source?.key, chapterIndex) {
        val ch = chapters.getOrNull(chapterIndex) ?: return@remember null
        source?.let { NovelRepository.cachedChapter(it, ch.id) }
    }
    // 不再随 chapterIndex 重建状态，跨章时直接无缝切换已预取内容，彻底消除切章闪烁与抖动
    var content by remember(detail.item.id) { mutableStateOf(initialCached) }
    var contentChapterIdx by remember(detail.item.id) {
        mutableIntStateOf(if (initialCached != null) chapterIndex else -1)
    }
    var prevContent by remember(detail.item.id) { mutableStateOf<NovelContent?>(null) }
    var prevContentIdx by remember(detail.item.id) { mutableIntStateOf(-1) }
    var nextContent by remember(detail.item.id) { mutableStateOf<NovelContent?>(null) }
    var nextContentIdx by remember(detail.item.id) { mutableIntStateOf(-1) }
    var loading by remember(detail.item.id) { mutableStateOf(initialCached == null) }
    var error by remember(detail.item.id) { mutableStateOf<String?>(null) }
    var reload by remember(detail.item.id) { mutableIntStateOf(0) }

    var fontSize by remember { mutableIntStateOf(NovelStore.fontSize()) }
    var lineHeight by remember { mutableFloatStateOf(NovelStore.lineHeight()) }
    var fontKey by remember { mutableStateOf(NovelStore.fontKey()) }
    var customFonts by remember { mutableStateOf(NovelStore.customFonts()) }
    var theme by remember { mutableStateOf(NovelStore.theme()) }
    var flipMode by remember { mutableStateOf(NovelStore.flipMode()) }
    // pageIndex == -1 表示“自动落在该章末页”（从下一章翻回上一章时首帧即落末页，零跳页闪烁）
    var pageIndex by rememberSaveable(detail.item.id) { mutableIntStateOf(0) }
    var pageCount by remember(detail.item.id, chapterIndex) { mutableIntStateOf(1) }
    var syncPageFromOffset by remember(detail.item.id) { mutableStateOf(initialOffset > 0) }
    var bgImage by remember { mutableStateOf(NovelStore.bgImage()) }
    var bgAlpha by remember { mutableFloatStateOf(NovelStore.bgAlpha()) }
    var bgFit by remember { mutableStateOf(NovelStore.bgFit()) }
    var bgUrlOpen by remember { mutableStateOf(false) }
    var fontUrlOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var ttsRequested by remember { mutableStateOf(false) }
    var ttsTune by remember { mutableStateOf(false) }
    var manageOpen by remember { mutableStateOf(false) }
    var tocOpen by remember { mutableStateOf(false) }
    var settingOpen by remember { mutableStateOf(false) }
    var downloadOpen by remember { mutableStateOf(false) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var onShelf by remember(detail.item.id) { mutableStateOf(NovelStore.onShelf(detail.item.sourceKey, detail.item.id)) }

    val fontFamily = remember(fontKey) { NovelFontFamily.of(fontKey) }

    val scroll = remember(detail.item.id, chapterIndex) { androidx.compose.foundation.ScrollState(0) }
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    var dayTheme by rememberSaveable { mutableStateOf(theme.takeUnless { it.isNight } ?: NovelTheme.Paper) }
    val chapter = chapters.getOrNull(chapterIndex)
    val playbackSource = source?.key ?: detail.item.sourceKey

    DisposableEffect(playbackSource, detail.item.id, chapter?.id) {
        onDispose {
            chapter?.let { ReadingPushes.bridge?.closed(playbackSource, detail.item.id, it.id) }
        }
    }

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    DisposableEffect(Unit) {
        NovelFullscreen.active = true
        onDispose { NovelFullscreen.active = false }
    }

    suspend fun saveBg(loader: suspend () -> ByteArray?): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = loader() ?: return@runCatching null
            if (bytes.isEmpty()) return@runCatching null
            val dir = File(context.filesDir, "novel_bg").apply { mkdirs() }
            val target = File(dir, "custom_${System.currentTimeMillis()}.img")
            target.writeBytes(bytes)
            target.absolutePath
        }.getOrNull()
    }

    fun applyBg(path: String?) {
        if (path == null) {
            Toast.makeText(context, "这张图读不出来，换一张试试", Toast.LENGTH_SHORT).show()
            return
        }
        bgImage = path
        NovelStore.setBgImage(path)
    }

    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在读取图片…"
            val saved = saveBg { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
            busy = null
            applyBg(saved)
        }
    }

    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在导入字体…"
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                    }
                }.getOrNull()
            }
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.filesDir, "novel_fonts").apply { mkdirs() }
                    val target = File(dir, "font_${System.currentTimeMillis()}.ttf")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (target.length() > 0L) target.absolutePath else null
                }.getOrNull()
            }
            busy = null
            if (path == null) {
                Toast.makeText(context, "这个字体文件读不出来", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val label = (name ?: "自定义字体").substringBeforeLast('.').take(16)
            NovelStore.addCustomFont(label, path)
            customFonts = NovelStore.customFonts()
            fontKey = "custom:$path"
            NovelStore.setFontKey(fontKey)
            Toast.makeText(context, "已导入字体「$label」", Toast.LENGTH_SHORT).show()
        }
    }

    suspend fun loadChapterContent(src: ReadingSource, target: com.github.tvbox.osc.mobile.reading.data.ReadingChapter): NovelContent {
        val local = withContext(Dispatchers.IO) {
            val file = ReadingDownload.novelChapterFile(
                context,
                ReadingDownload.storageName(detail.item.name, src.key),
                ReadingDownload.storageName(target.name, target.id),
            )
            if (file.length() > 0) file.readText() else null
        }
        return if (local == null) NovelRepository.chapter(src, target.id)
        else NovelContent(target.name, local.substringAfter("\n\n", local))
    }

    LaunchedEffect(chapterIndex, reload) {
        val current = chapters.getOrNull(chapterIndex)
        val src = source
        if (current == null || src == null) {
            error = "章节或源不可用"
            loading = false
            return@LaunchedEffect
        }
        // 已通过无缝预取晋升或内存缓存命中时，零等待、零清屏、零抖动
        if (reload == 0 && content != null && contentChapterIdx == chapterIndex) {
            loading = false
            error = null
            ReadingPushes.bridge?.opened(src.key, detail.item.id, current.id, 0)
            return@LaunchedEffect
        }
        val cached = if (reload == 0) NovelRepository.cachedChapter(src, current.id) else null
        if (cached != null && cached.text.isNotBlank()) {
            content = cached
            contentChapterIdx = chapterIndex
            loading = false
            error = null
            ReadingPushes.bridge?.opened(src.key, detail.item.id, current.id, 0)
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { loadChapterContent(src, current) }
            .onSuccess {
                content = it
                contentChapterIdx = chapterIndex
                if (it.text.isBlank()) {
                    error = "这一章没有取到正文"
                } else {
                    ReadingPushes.bridge?.opened(src.key, detail.item.id, current.id, 0)
                }
            }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "正文加载失败" }
        loading = false
    }

    // 静默预取下一章与上一章正文（仅在尚未命中时拉取，避免重复覆盖触发无谓重组）
    LaunchedEffect(chapterIndex, source?.key) {
        val src = source ?: return@LaunchedEffect
        val nextIdx = chapterIndex + 1
        val prevIdx = chapterIndex - 1
        launch {
            val nextCh = chapters.getOrNull(nextIdx)
            if (nextCh == null) {
                nextContent = null
                nextContentIdx = -1
            } else if (nextContentIdx != nextIdx || nextContent == null) {
                val loaded = NovelRepository.cachedChapter(src, nextCh.id)
                    ?: runCatching { loadChapterContent(src, nextCh) }.getOrNull()
                if (chapterIndex + 1 == nextIdx) {
                    nextContent = loaded
                    nextContentIdx = if (loaded != null) nextIdx else -1
                }
            }
        }
        launch {
            val prevCh = chapters.getOrNull(prevIdx)
            if (prevCh == null) {
                prevContent = null
                prevContentIdx = -1
            } else if (prevContentIdx != prevIdx || prevContent == null) {
                val loaded = NovelRepository.cachedChapter(src, prevCh.id)
                    ?: runCatching { loadChapterContent(src, prevCh) }.getOrNull()
                if (chapterIndex - 1 == prevIdx) {
                    prevContent = loaded
                    prevContentIdx = if (loaded != null) prevIdx else -1
                }
            }
        }
    }

    var ttsAdvance by remember { mutableIntStateOf(0) }
    var ttsAuto by remember { mutableStateOf(false) }

    fun goChapter(delta: Int, toLastPage: Boolean = false, stopTts: Boolean = true) {
        val next = chapterIndex + delta
        if (next in chapters.indices) {
            if (delta > 0) {
                chapter?.let {
                    ReadingPushes.bridge?.progress(source?.key ?: detail.item.sourceKey, detail.item.id, it.id, 1000, true)
                }
            }
            val src = source
            val oldContent = content.takeIf { contentChapterIdx == chapterIndex }
            val oldIdx = chapterIndex

            // 同步晋升已预取的上下章内容，让跨章翻页 0ms 瞬切、绝不卸挂载画布或闪出转圈！
            val promoted: NovelContent? = when {
                delta == 1 && nextContentIdx == next && nextContent != null -> nextContent
                delta == -1 && prevContentIdx == next && prevContent != null -> prevContent
                src != null -> NovelRepository.cachedChapter(src, chapters[next].id)
                else -> null
            }

            if (delta == 1) {
                prevContent = oldContent
                prevContentIdx = if (oldContent != null) oldIdx else -1
                nextContent = null
                nextContentIdx = -1
            } else if (delta == -1) {
                nextContent = oldContent
                nextContentIdx = if (oldContent != null) oldIdx else -1
                prevContent = null
                prevContentIdx = -1
            } else {
                prevContent = null
                prevContentIdx = -1
                nextContent = null
                nextContentIdx = -1
            }

            if (promoted != null && promoted.text.isNotBlank()) {
                content = promoted
                contentChapterIdx = next
                loading = false
                error = null
            } else {
                loading = true
                error = null
            }

            syncPageFromOffset = false
            offset = if (toLastPage) 1000 else 0
            pageIndex = if (toLastPage) -1 else 0
            if (stopTts) {
                ttsAuto = false
                if (NovelTts.active) NovelTts.stop()
            }
            chapterIndex = next
        }
    }

    // 保存相对位置（滚动模式）；横竖屏或调字号后自动还原
    LaunchedEffect(scroll, content, flipMode) {
        if (content == null || flipMode.isPaged) return@LaunchedEffect
        var previousMax = -1
        snapshotFlow { scroll.maxValue to scroll.value }.collect { (max, value) ->
            if (max == Int.MAX_VALUE) return@collect
            if (max != previousMax) {
                previousMax = max
                if (max > 0) scroll.scrollTo((max * offset.toLong() / 1000).toInt())
            } else if (max > 0) offset = (value * 1000L / max).toInt()
        }
    }

    // 手势滑到底自动续下一章（仅滚动模式）
    LaunchedEffect(scroll, content, flipMode) {
        if (content == null || flipMode.isPaged) return@LaunchedEffect
        var manual = false
        snapshotFlow { Triple(dragged, scroll.isScrollInProgress, scroll.maxValue > 0 && !scroll.canScrollForward) }
            .collect { (drag, moving, end) ->
                if (drag) {
                    manual = true
                    if (!NovelTts.active) chrome = false
                }
                if (manual && end && !NovelTts.active) {
                    manual = false
                    if (chapterIndex < chapters.lastIndex) {
                        goChapter(1, toLastPage = false)
                    } else {
                        chapter?.let {
                            ReadingPushes.bridge?.progress(source?.key ?: detail.item.sourceKey, detail.item.id, it.id, 1000, true)
                        }
                    }
                }
                if (!moving && !drag) manual = false
            }
    }

    // 停滚/翻页后落盘阅读进度
    LaunchedEffect(chapterIndex, content, flipMode) {
        if (content == null || flipMode.isPaged) return@LaunchedEffect
        snapshotFlow { scroll.value to scroll.maxValue }
            .distinctUntilChanged()
            .collectLatest { (value, max) ->
                if (max == Int.MAX_VALUE) return@collectLatest
                delay(1200)
                val current = chapters.getOrNull(chapterIndex) ?: return@collectLatest
                val savedOffset = if (max > 0) (value * 1000L / max).toInt() else 0
                NovelStore.saveProgress(detail.item, current.id, current.name, chapterIndex, savedOffset)
                ReadingPushes.bridge?.progress(
                    source?.key ?: detail.item.sourceKey,
                    detail.item.id, current.id, savedOffset, false,
                )
            }
    }
    LaunchedEffect(chapterIndex, contentChapterIdx, flipMode, pageIndex, pageCount) {
        if (content == null || contentChapterIdx != chapterIndex || !flipMode.isPaged || pageIndex < 0) return@LaunchedEffect
        delay(800)
        val current = chapters.getOrNull(chapterIndex) ?: return@LaunchedEffect
        val savedOffset = if (pageCount > 1) (pageIndex * 1000 / (pageCount - 1)).coerceIn(0, 1000) else 0
        offset = savedOffset
        NovelStore.saveProgress(detail.item, current.id, current.name, chapterIndex, savedOffset)
        ReadingPushes.bridge?.progress(
            source?.key ?: detail.item.sourceKey,
            detail.item.id, current.id, savedOffset, false,
        )
    }

    // TTS 朗读自动续章
    DisposableEffect(Unit) {
        NovelTts.onChapterFinished = { ttsAdvance += 1 }
        onDispose { NovelTts.detach() }
    }
    LaunchedEffect(ttsAdvance) {
        if (ttsAdvance == 0) return@LaunchedEffect
        if (chapterIndex < chapters.size - 1) {
            goChapter(1, toLastPage = false, stopTts = false)
            ttsAuto = true
        } else {
            chapters.getOrNull(chapterIndex)?.let { done ->
                ReadingPushes.bridge?.progress(
                    source?.key ?: detail.item.sourceKey,
                    detail.item.id, done.id, 1000, true,
                )
            }
            Toast.makeText(context, "已经是最新一章了", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(chapterIndex, contentChapterIdx, content) {
        if (!ttsAuto || contentChapterIdx != chapterIndex) return@LaunchedEffect
        val current = content ?: return@LaunchedEffect
        ttsAuto = false
        if (current.text.isNotBlank()) {
            NovelTts.speak(context, (chapter?.name ?: detail.item.name).trim(), current.text)
        }
    }
    LaunchedEffect(NovelTts.chunkIndex, NovelTts.active, flipMode, pageCount) {
        if (!NovelTts.active || NovelTts.paused || NovelTts.chunkCount <= 0) return@LaunchedEffect
        if (flipMode.isPaged) {
            val target = ((NovelTts.chunkIndex.toFloat() / NovelTts.chunkCount) * (pageCount - 1))
                .roundToInt()
                .coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            pageIndex = target
        } else {
            val max = scroll.maxValue
            if (max in 1 until Int.MAX_VALUE) {
                val target = (max.toFloat() * NovelTts.chunkIndex / NovelTts.chunkCount).toInt()
                runCatching { scroll.animateScrollTo(target.coerceIn(0, max)) }
            }
        }
    }

    fun startListening() {
        if (NovelTts.active) {
            NovelTts.toggle()
            return
        }
        val current = content
        if (current == null || current.text.isBlank()) {
            Toast.makeText(context, "正文还没加载好，稍等一下", Toast.LENGTH_SHORT).show()
            return
        }
        ttsRequested = true
        NovelTts.speak(context, (chapter?.name ?: detail.item.name).trim(), current.text)
    }

    LaunchedEffect(ttsRequested, NovelTts.available) {
        if (ttsRequested && !NovelTts.available) {
            ttsRequested = false
            NovelTts.stop()
            ttsTune = true
        }
    }

    fun startDownload(scopeCount: Int) {
        downloadOpen = false
        val src = source ?: return
        val from = if (scopeCount == 2) 0 else chapterIndex
        val to = when (scopeCount) {
            0 -> chapterIndex
            1 -> (chapterIndex + 19).coerceAtMost(chapters.size - 1)
            else -> chapters.size - 1
        }
        if (from > to) return
        val picked = (from..to).map { index ->
            val chapterItem = chapters[index]
            chapterItem.name to chapterItem.id
        }
        DownloadCenter.enqueue(DownloadKind.Novel, src.key, detail.item.name, picked)
        Toast.makeText(context, "已加入下载队列（${picked.size} 章）", Toast.LENGTH_SHORT).show()
    }

    fun chooseTheme(selected: NovelTheme) {
        if (!selected.isNight) dayTheme = selected
        theme = selected
        NovelStore.setTheme(selected)
    }

    val accent = theme.accent
    val currentLoaded = content.takeIf { contentChapterIdx == chapterIndex }
    val title = currentLoaded?.title?.takeIf { it.isNotBlank() } ?: chapter?.name.orEmpty()
    val paragraphs = remember(currentLoaded?.text) { splitNovelParagraphs(currentLoaded?.text.orEmpty()) }
    // 使用稳定目录章名作为前后章标题，避免后台预取返回略有不同的标题时误触发当前章重排抖动！
    val prevTitle = chapters.getOrNull(chapterIndex - 1)?.name.orEmpty()
    val prevLoaded = prevContent.takeIf { prevContentIdx == chapterIndex - 1 }
    val prevParagraphs = remember(prevLoaded?.text) { prevLoaded?.text?.let(::splitNovelParagraphs) }
    val nextTitle = chapters.getOrNull(chapterIndex + 1)?.name.orEmpty()
    val nextLoaded = nextContent.takeIf { nextContentIdx == chapterIndex + 1 }
    val nextParagraphs = remember(nextLoaded?.text) { nextLoaded?.text?.let(::splitNovelParagraphs) }

    ReaderTheme(theme.bg, theme.fg, accent) {
        NovelReaderStage(
            bookName = detail.item.name,
            title = title,
            paragraphs = paragraphs,
            prevTitle = prevTitle,
            prevParagraphs = prevParagraphs,
            nextTitle = nextTitle,
            nextParagraphs = nextParagraphs,
            chapters = chapters,
            chapterIndex = chapterIndex,
            loading = loading,
            error = error,
            hasContent = currentLoaded != null,
            scroll = scroll,
            flipMode = flipMode,
            pageIndex = pageIndex,
            pageCount = pageCount,
            theme = theme,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontKey = fontKey,
            fontFamily = fontFamily,
            bgImage = bgImage,
            bgAlpha = bgAlpha,
            bgFit = bgFit,
            chrome = chrome,
            manageOpen = manageOpen,
            onShelf = onShelf,
            dayTheme = dayTheme,
            onPagesReady = { total ->
                val safeTotal = total.coerceAtLeast(1)
                pageCount = safeTotal
                when {
                    pageIndex < 0 -> {
                        pageIndex = safeTotal - 1
                        offset = if (safeTotal > 1) 1000 else 0
                    }
                    syncPageFromOffset -> {
                        syncPageFromOffset = false
                        pageIndex = if (safeTotal > 1) {
                            ((offset / 1000f) * (safeTotal - 1)).roundToInt().coerceIn(0, safeTotal - 1)
                        } else 0
                    }
                    pageIndex >= safeTotal -> {
                        pageIndex = safeTotal - 1
                    }
                }
            },
            onPageChange = { newPage ->
                val clamped = newPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                pageIndex = clamped
                offset = if (pageCount > 1) (clamped * 1000 / (pageCount - 1)).coerceIn(0, 1000) else 0
            },
            onToggleChrome = { chrome = !chrome },
            onHideChrome = { if (chrome) chrome = false },
            onReload = { reload++ },
            onBack = onBack,
            onBookmark = {
                onShelf = NovelStore.toggleShelf(detail.item)
                Toast.makeText(context, if (onShelf) "已加入书架" else "已移出书架", Toast.LENGTH_SHORT).show()
            },
            onOpenDownload = { downloadOpen = true },
            onChapter = { delta -> goChapter(delta, toLastPage = false) },
            onPrevChapterTurn = { goChapter(-1, toLastPage = true) },
            onNextChapterTurn = { goChapter(1, toLastPage = false) },
            onOpenToc = { tocOpen = true },
            onOpenSetting = { settingOpen = true },
            onChooseTheme = ::chooseTheme,
            onStartListening = ::startListening,
            onTuneTts = { ttsTune = true },
        )

        if (tocOpen) {
            ReadingTocDrawer(
                title = detail.item.name.ifBlank { "目录" },
                entries = chapters.mapIndexed { index, ch -> TocEntry(ch.name, index.toString()) },
                activeIndex = chapterIndex,
                bottomPadding = 12.dp,
                onDismiss = { tocOpen = false },
                onPick = { index ->
                    tocOpen = false
                    if (index != chapterIndex) goChapter(index - chapterIndex)
                },
            )
        }

        if (settingOpen) {
            NovelSettingDialog(
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontKey = fontKey,
                theme = theme,
                flipMode = flipMode,
                bgImage = bgImage,
                bgAlpha = bgAlpha,
                bgFit = bgFit,
                customFonts = customFonts,
                onFontSize = { syncPageFromOffset = true; fontSize = it; NovelStore.setFontSize(it) },
                onLineHeight = { syncPageFromOffset = true; lineHeight = it; NovelStore.setLineHeight(it) },
                onFontKey = { syncPageFromOffset = true; fontKey = it; NovelStore.setFontKey(it) },
                onTheme = ::chooseTheme,
                onFlipMode = { mode ->
                    if (mode.isPaged && !flipMode.isPaged) syncPageFromOffset = true
                    flipMode = mode
                    NovelStore.setFlipMode(mode)
                },
                onPickBg = { pickBg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onBgUrl = { bgUrlOpen = true },
                onClearBg = {
                    bgImage = ""
                    NovelStore.clearBgImage()
                },
                onBgAlpha = { bgAlpha = it; NovelStore.setBgAlpha(it) },
                onBgFit = { bgFit = it; NovelStore.setBgFit(it) },
                onPickFont = { pickFont.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*")) },
                onFontUrl = { fontUrlOpen = true },
                onRemoveFont = { font ->
                    NovelStore.removeCustomFont(font.path)
                    customFonts = NovelStore.customFonts()
                    fontKey = NovelStore.fontKey()
                },
                busy = busy,
                onDismiss = { settingOpen = false },
            )
        }

        if (bgUrlOpen) {
            UrlInputDialog(
                title = "网络背景图",
                hint = "输入图片直链，例如 https://…/bg.jpg",
                onDismiss = { bgUrlOpen = false },
                onConfirm = { url ->
                    bgUrlOpen = false
                    scope.launch {
                        busy = "正在下载背景图…"
                        val saved = saveBg { ReadingHttp.bytes(url, timeoutMs = 30000) }
                        busy = null
                        applyBg(saved)
                    }
                },
            )
        }

        if (fontUrlOpen) {
            UrlInputDialog(
                title = "从网址导入字体",
                hint = "输入 ttf / otf 直链，例如 https://…/font.ttf",
                onDismiss = { fontUrlOpen = false },
                onConfirm = { url ->
                    fontUrlOpen = false
                    scope.launch {
                        busy = "正在下载字体…"
                        val path = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = ReadingHttp.bytes(url, timeoutMs = 30000)
                                if (bytes.size < 1024) return@runCatching null
                                val dir = File(context.filesDir, "novel_fonts").apply { mkdirs() }
                                val target = File(dir, "font_${System.currentTimeMillis()}.ttf")
                                target.writeBytes(bytes)
                                target.absolutePath
                            }.getOrNull()
                        }
                        busy = null
                        if (path == null) {
                            Toast.makeText(context, "字体下载失败", Toast.LENGTH_SHORT).show()
                        } else {
                            val label = url.substringBefore('?').substringAfterLast('/').substringBeforeLast('.').take(16)
                            NovelStore.addCustomFont(label.ifBlank { "网络字体" }, path)
                            customFonts = NovelStore.customFonts()
                            fontKey = "custom:$path"
                            NovelStore.setFontKey(fontKey)
                            Toast.makeText(context, "字体已导入", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }

        if (ttsTune) {
            TtsSettingDialog(
                onChanged = { NovelTts.useEngine(context, NovelStore.ttsEngine()) },
                onDismiss = { ttsTune = false },
            )
        }

        if (downloadOpen) {
            val remain = chapters.size - chapterIndex
            DownloadDialog(
                chapterName = chapter?.name.orEmpty(),
                totalCount = chapters.size,
                canBatch = remain >= 20,
                onDismiss = { downloadOpen = false },
                onCurrent = { startDownload(0) },
                onNext20 = { startDownload(1) },
                onAll = { startDownload(2) },
                onManage = {
                    downloadOpen = false
                    manageOpen = true
                },
            )
        }
    }

    if (manageOpen) {
        BackHandler { manageOpen = false }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            DownloadCenterScreen(bottomPadding = 12.dp, onBack = { manageOpen = false })
        }
    }
}

/** 清洗并拆分为整齐自然段，同时保持原文内容完整 */
private fun splitNovelParagraphs(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    return raw.replace("\r\n", "\n")
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { line ->
            if (line.startsWith("\u3000\u3000")) line else "\u3000\u3000$line"
        }
}

@Composable
private fun NovelReaderStage(
    bookName: String,
    title: String,
    paragraphs: List<String>,
    prevTitle: String,
    prevParagraphs: List<String>?,
    nextTitle: String,
    nextParagraphs: List<String>?,
    chapters: List<com.github.tvbox.osc.mobile.reading.data.ReadingChapter>,
    chapterIndex: Int,
    loading: Boolean,
    error: String?,
    hasContent: Boolean,
    scroll: androidx.compose.foundation.ScrollState,
    flipMode: NovelFlipMode,
    pageIndex: Int,
    pageCount: Int,
    theme: NovelTheme,
    fontSize: Int,
    lineHeight: Float,
    fontKey: String,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    bgImage: String,
    bgAlpha: Float,
    bgFit: NovelBgFit,
    chrome: Boolean,
    manageOpen: Boolean,
    onShelf: Boolean,
    dayTheme: NovelTheme,
    onPagesReady: (Int) -> Unit,
    onPageChange: (Int) -> Unit,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onOpenDownload: () -> Unit,
    onChapter: (Int) -> Unit,
    onPrevChapterTurn: () -> Unit,
    onNextChapterTurn: () -> Unit,
    onOpenToc: () -> Unit,
    onOpenSetting: () -> Unit,
    onChooseTheme: (NovelTheme) -> Unit,
    onStartListening: () -> Unit,
    onTuneTts: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val layoutDir = LocalLayoutDirection.current
    val accent = theme.accent
    val sides = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
    val topInsetPx = WindowInsets.statusBars.getTop(density)
    val bottomInsetPx = WindowInsets.navigationBars.getBottom(density)
    val sideInsetPx = maxOf(
        WindowInsets.displayCutout.getLeft(density, layoutDir),
        WindowInsets.displayCutout.getRight(density, layoutDir),
    )

    BoxWithConstraints(Modifier.fillMaxSize().background(theme.bg)) {
        val wide = maxWidth > maxHeight
        val viewportHeightPx = constraints.maxHeight

        val pagedActive = flipMode.isPaged && !loading && error == null && hasContent

        if (!pagedActive && bgImage.isNotBlank()) {
            AsyncImage(
                model = File(bgImage),
                contentDescription = null,
                contentScale = bgFit.contentScale,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(theme.bg.copy(alpha = bgAlpha)))
        }

        if (pagedActive) {
            NovelPagedTurnCanvas(
                flipMode = flipMode,
                bookName = bookName,
                chapterIndex = chapterIndex,
                chapterCount = chapters.size,
                title = title,
                paragraphs = paragraphs,
                prevChapterTitle = prevTitle,
                prevChapterParagraphs = prevParagraphs,
                nextChapterTitle = nextTitle,
                nextChapterParagraphs = nextParagraphs,
                currentPageIndex = pageIndex,
                theme = theme,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontKey = fontKey,
                bgImage = bgImage,
                bgAlpha = bgAlpha,
                bgFit = bgFit,
                topInsetPx = topInsetPx,
                bottomInsetPx = bottomInsetPx,
                sideInsetPx = sideInsetPx,
                chromeVisible = chrome,
                onPagesReady = onPagesReady,
                onPageChange = onPageChange,
                onNextChapter = onNextChapterTurn,
                onPrevChapter = onPrevChapterTurn,
                onToggleChrome = onToggleChrome,
                onHideChrome = onHideChrome,
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(scroll, viewportHeightPx, chrome) {
                        detectTapGestures { tap ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val ratio = tap.x / w
                            when {
                                ratio < 0.24f && !chrome -> {
                                    val step = (viewportHeightPx * 0.78f).roundToInt()
                                    val target = (scroll.value - step).coerceAtLeast(0)
                                    scope.launch { scroll.animateScrollTo(target) }
                                }
                                ratio > 0.76f && !chrome -> {
                                    val max = scroll.maxValue
                                    if (max in 1 until Int.MAX_VALUE) {
                                        val step = (viewportHeightPx * 0.78f).roundToInt()
                                        val target = (scroll.value + step).coerceAtMost(max)
                                        scope.launch { scroll.animateScrollTo(target) }
                                    }
                                }
                                else -> onToggleChrome()
                            }
                        }
                    }
                    .safeDrawingPadding()
                    .padding(top = 22.dp, bottom = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.2.dp, color = accent)
                        Spacer(Modifier.height(12.dp))
                        Text("正在排版正文…", color = theme.fg.copy(alpha = 0.6f), fontSize = 13.sp)
                    }
                    error != null -> Column(
                        Modifier.padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = error,
                            color = theme.fg,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent)
                                .clickable(onClick = onReload)
                                .padding(horizontal = 20.dp, vertical = 9.dp),
                        ) {
                            Text(
                                "重新加载",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (accent.luminance() > 0.52f) Color(0xFF141619) else Color.White,
                            )
                        }
                    }
                    else -> NovelBodyScroll(
                        title = title,
                        paragraphs = paragraphs,
                        chapterIndex = chapterIndex,
                        chapterCount = chapters.size,
                        nextTitle = chapters.getOrNull(chapterIndex + 1)?.name.orEmpty(),
                        scroll = scroll,
                        wide = wide,
                        theme = theme,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontFamily = fontFamily,
                        onNextChapter = { onChapter(1) },
                    )
                }
            }
        }

        val scrollProgress by remember(scroll) {
            derivedStateOf {
                if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.value.toFloat() / scroll.maxValue else 0f
            }
        }
        val safePageIdx = if (pageIndex < 0) (pageCount - 1).coerceAtLeast(0) else pageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val activeProgress = if (flipMode.isPaged) {
            if (pageCount > 1) safePageIdx.toFloat() / (pageCount - 1) else 1f
        } else {
            scrollProgress
        }

        if (!chrome && hasContent && !flipMode.isPaged) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .windowInsetsPadding(sides)
                    .padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = theme.fg.copy(alpha = 0.45f),
                    fontSize = 11.sp,
                )
            }
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .windowInsetsPadding(sides)
                    .padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = bookName,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = theme.fg.copy(alpha = 0.45f),
                    fontSize = 11.sp,
                )
                Text(
                    text = "${chapterIndex + 1}/${chapters.size}  ·  ${(scrollProgress * 100).roundToInt()}%",
                    color = theme.fg.copy(alpha = 0.50f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        ReaderControls(
            visible = chrome && !manageOpen,
            title = bookName,
            subtitle = title.ifBlank { "第 ${chapterIndex + 1} 章 / 共 ${chapters.size} 章" },
            chapterIndex = chapterIndex,
            chapterCount = chapters.size,
            unit = "章",
            onShelf = onShelf,
            onBack = onBack,
            onBookmark = onBookmark,
            onDownload = onOpenDownload,
            onChapter = onChapter,
            progress = { activeProgress },
            canSeek = hasContent && (if (flipMode.isPaged) pageCount > 1 else scroll.maxValue in 1 until Int.MAX_VALUE),
            progressText = { frac ->
                if (flipMode.isPaged) {
                    val idx = (frac * (pageCount - 1)).roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                    "${idx + 1}/$pageCount 页"
                } else {
                    "${(frac * 100).roundToInt()}%"
                }
            },
            onSeek = { frac ->
                if (flipMode.isPaged) {
                    val idx = (frac * (pageCount - 1)).roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                    onPageChange(idx)
                } else {
                    scope.launch { scroll.scrollTo((scroll.maxValue * frac).roundToInt()) }
                }
            },
            extra = { if (NovelTts.active) TtsPanel(theme, onTuneTts) },
        ) {
            ReaderAction(Icons.AutoMirrored.Outlined.Toc, "目录", onClick = onOpenToc)
            ReaderAction(Icons.Outlined.FormatSize, "排版", onClick = onOpenSetting)
            val night = theme.isNight
            ReaderAction(
                icon = if (night) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                label = if (night) "日间" else "夜间",
            ) { onChooseTheme(if (night) dayTheme else NovelTheme.Night) }
            ReaderAction(
                icon = Icons.Outlined.Headphones,
                label = if (NovelTts.active && !NovelTts.paused) "朗读中" else "听书",
                active = NovelTts.active,
                onClick = onStartListening,
            )
        }
    }
}

@Composable
private fun NovelBodyScroll(
    title: String,
    paragraphs: List<String>,
    chapterIndex: Int,
    chapterCount: Int,
    nextTitle: String,
    scroll: androidx.compose.foundation.ScrollState,
    wide: Boolean,
    theme: NovelTheme,
    fontSize: Int,
    lineHeight: Float,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    onNextChapter: () -> Unit,
) {
    val accent = theme.accent
    val hasNext = chapterIndex < chapterCount - 1
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = if (wide) 48.dp else 24.dp, vertical = if (wide) 36.dp else 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 660.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(22.dp).height(3.dp).clip(CircleShape).background(accent))
                Text(
                    text = "第 ${chapterIndex + 1} 章 / 共 $chapterCount 章",
                    color = accent.copy(alpha = 0.88f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = title,
                color = theme.fg,
                fontSize = (fontSize + 7).sp,
                lineHeight = (fontSize + 17).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = fontFamily,
                modifier = Modifier.padding(top = 12.dp, bottom = 18.dp),
            )
            HorizontalDivider(
                modifier = Modifier.padding(bottom = 22.dp),
                thickness = 0.6.dp,
                color = theme.fg.copy(alpha = 0.12f),
            )
            val paragraphGap = (fontSize * 0.62f).dp
            paragraphs.forEachIndexed { idx, para ->
                Text(
                    text = para,
                    color = theme.fg,
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * lineHeight).sp,
                    fontFamily = fontFamily,
                    letterSpacing = 0.35.sp,
                    modifier = Modifier.padding(bottom = if (idx < paragraphs.lastIndex) paragraphGap else 0.dp),
                )
            }
            Spacer(Modifier.height(34.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(theme.fg.copy(alpha = 0.055f))
                    .border(0.6.dp, theme.fg.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                    .clickable(enabled = hasNext, onClick = onNextChapter)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (hasNext) "本章已读完" else "已读至最新章节",
                    fontSize = 11.5.sp,
                    color = theme.fg.copy(alpha = 0.55f),
                )
                if (hasNext) {
                    Row(
                        Modifier.padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = nextTitle.ifBlank { "下一章" },
                            color = accent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 精致悬浮 TTS 朗读控制舱 */
@Composable
private fun TtsPanel(theme: NovelTheme, onTune: () -> Unit) {
    val accent = theme.accent
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(theme.fg.copy(alpha = 0.07f))
            .border(0.6.dp, theme.fg.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AudioWaveBars(
            playing = !NovelTts.paused,
            color = accent,
            modifier = Modifier.padding(start = 4.dp, end = 8.dp),
        )
        Text(
            text = if (NovelTts.chunkCount > 0) "朗读 ${NovelTts.chunkIndex + 1}/${NovelTts.chunkCount}" else "准备语音…",
            color = theme.fg.copy(alpha = 0.85f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = { NovelTts.previousChunk() }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.SkipPrevious, "上一段", tint = theme.fg, modifier = Modifier.size(20.dp))
        }
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(accent)
                .clickable { NovelTts.toggle() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (NovelTts.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = if (NovelTts.paused) "继续" else "暂停",
                tint = if (accent.luminance() > 0.52f) Color(0xFF141619) else Color.White,
                modifier = Modifier.size(19.dp),
            )
        }
        IconButton(onClick = { NovelTts.nextChunk() }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.SkipNext, "下一段", tint = theme.fg, modifier = Modifier.size(20.dp))
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(theme.fg.copy(alpha = 0.10f))
                .clickable {
                    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                    val index = speeds.indexOfFirst { it >= NovelTts.speed - 0.01f }
                    NovelTts.changeSpeed(speeds[(index + 1) % speeds.size])
                }
                .padding(horizontal = 9.dp, vertical = 5.dp),
        ) {
            Text(text = "${NovelTts.speed}×", color = theme.fg, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
        IconButton(onClick = onTune, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Outlined.Settings, "听书设置", tint = theme.fg.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = { NovelTts.stop() }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Close, "关闭听书", tint = theme.fg.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun DownloadDialog(
    chapterName: String,
    totalCount: Int,
    canBatch: Boolean,
    onDismiss: () -> Unit,
    onCurrent: () -> Unit,
    onNext20: () -> Unit,
    onAll: () -> Unit,
    onManage: () -> Unit,
) {
    ReaderSheet("离线缓存", onDismiss) {
        DownloadRow("当前章节", chapterName.ifBlank { "本章" }, onCurrent)
        if (canBatch) DownloadRow("后续 20 章", "从当前位置起批量缓存", onNext20)
        DownloadRow("整本下载", "共 $totalCount 章，保存为本地 TXT", onAll)
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onManage, modifier = Modifier.align(Alignment.End)) {
            Text("打开下载管理", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DownloadRow(title: String, subtitle: String, onClick: () -> Unit, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Download,
                contentDescription = null,
                tint = if (enabled) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 微信读书级阅读排版面板：纸张主题、翻页方式、字号、行距、字体与背景图 */
@Composable
private fun NovelSettingDialog(
    fontSize: Int,
    lineHeight: Float,
    fontKey: String,
    theme: NovelTheme,
    flipMode: NovelFlipMode,
    bgImage: String,
    bgAlpha: Float,
    bgFit: NovelBgFit,
    customFonts: List<NovelCustomFont>,
    onFontSize: (Int) -> Unit,
    onLineHeight: (Float) -> Unit,
    onFontKey: (String) -> Unit,
    onTheme: (NovelTheme) -> Unit,
    onFlipMode: (NovelFlipMode) -> Unit,
    onPickBg: () -> Unit,
    onBgUrl: () -> Unit,
    onClearBg: () -> Unit,
    onBgAlpha: (Float) -> Unit,
    onBgFit: (NovelBgFit) -> Unit,
    onPickFont: () -> Unit,
    onFontUrl: () -> Unit,
    onRemoveFont: (NovelCustomFont) -> Unit,
    busy: String?,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ReaderSheet("阅读排版", onDismiss) {
        // 纸张色板（6 套，2 行 × 3 列）
        SettingSectionLabel("阅读主题")
        NovelTheme.entries.chunked(3).forEach { row ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { paper ->
                    val chosen = theme == paper
                    Row(
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(paper.bg)
                            .border(
                                width = if (chosen) 2.dp else 0.8.dp,
                                color = if (chosen) scheme.primary else scheme.outlineVariant,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable { onTheme(paper) }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (chosen) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = paper.accent,
                                modifier = Modifier.size(15.dp).padding(end = 2.dp),
                            )
                        }
                        Text(
                            text = paper.label,
                            color = paper.fg,
                            fontSize = 13.5.sp,
                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 翻页方式：真 3D 贝塞尔仿真 / 覆盖 / 平移 / 滚动
        Spacer(Modifier.height(6.dp))
        SettingSectionLabel("翻页方式")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NovelFlipMode.entries.forEach { mode ->
                ReaderChoice(mode.label, flipMode == mode) { onFlipMode(mode) }
            }
        }
        Text(
            text = when (flipMode) {
                NovelFlipMode.Simulation -> "真实 3D 贝塞尔卷页与纸背透字光影，支持手指跟手与左右轻点翻页"
                NovelFlipMode.Cover -> "流畅平滑覆盖滑页与立体边影，支持左右轻点翻页"
                NovelFlipMode.Slide -> "双页紧贴左右平滑推移，支持左右轻点翻页"
                NovelFlipMode.Scroll -> "上下无级长卷阅读，滑至章末自动续读下一章"
            },
            fontSize = 11.5.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
        )

        // 字号
        Spacer(Modifier.height(6.dp))
        StepperRow(
            label = "字号",
            value = "${fontSize}px",
            onMinus = { onFontSize(fontSize - 1) },
            onPlus = { onFontSize(fontSize + 1) },
            enabledMinus = fontSize > 13,
            enabledPlus = fontSize < 34,
        )

        // 行距快捷预设 + 精调
        Spacer(Modifier.height(8.dp))
        StepperRow(
            label = "行距",
            value = "%.1f×".format(lineHeight),
            onMinus = { onLineHeight((lineHeight - 0.1f).coerceAtLeast(1.2f)) },
            onPlus = { onLineHeight((lineHeight + 0.1f).coerceAtMost(2.4f)) },
            enabledMinus = lineHeight > 1.21f,
            enabledPlus = lineHeight < 2.39f,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("紧凑" to 1.4f, "舒适" to 1.7f, "宽松" to 2.0f).forEach { (lbl, value) ->
                ReaderChoice(lbl, kotlin.math.abs(lineHeight - value) < 0.06f) { onLineHeight(value) }
            }
        }

        // 字体（含各字形真预览）
        Spacer(Modifier.height(14.dp))
        SettingSectionLabel("正文字体")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NovelFont.entries.forEach { item ->
                val chosen = fontKey == item.key
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (chosen) scheme.primary else scheme.surfaceVariant)
                        .clickable { onFontKey(item.key) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "文",
                        fontFamily = item.family,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (chosen) scheme.onPrimary else scheme.onSurface,
                    )
                    Text(
                        text = item.label,
                        modifier = Modifier.padding(top = 2.dp),
                        fontSize = 11.5.sp,
                        color = if (chosen) scheme.onPrimary.copy(alpha = 0.9f) else scheme.onSurfaceVariant,
                    )
                }
            }
        }

        customFonts.forEach { font ->
            val key = "custom:${font.path}"
            val chosen = fontKey == key
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (chosen) scheme.primary.copy(alpha = 0.12f) else scheme.surfaceVariant)
                    .clickable { onFontKey(key) }
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = font.name,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.5.sp,
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (chosen) scheme.primary else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (chosen) Icon(Icons.Rounded.Check, "已选", tint = scheme.primary, modifier = Modifier.size(17.dp))
                IconButton(onClick = { onRemoveFont(font) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, "删除字体", Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                }
            }
        }
        ImportActions("本地字体", Icons.Outlined.TextFields, onPickFont, "网络字体", onFontUrl)

        // 自定义背景图
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("自定义纸张背景", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            if (bgImage.isNotBlank()) {
                TextButton(onClick = onClearBg) { Text("移除图片", fontSize = 12.5.sp) }
            }
        }
        ImportActions("相册选图", Icons.Outlined.Image, onPickBg, "网络图片", onBgUrl)
        if (bgImage.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceVariant)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = File(bgImage),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = "背景图可见度 ${((1f - bgAlpha) * 100).roundToInt()}%",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    Slider(
                        value = (1f - bgAlpha).coerceIn(0f, 0.95f),
                        onValueChange = { onBgAlpha(1f - it) },
                        valueRange = 0f..0.95f,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NovelBgFit.entries.forEach { fit -> ReaderChoice(fit.label, fit == bgFit) { onBgFit(fit) } }
            }
        }
        if (busy != null) {
            Text(
                text = busy,
                color = scheme.primary,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun SettingSectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun ImportActions(label: String, icon: ImageVector, pick: () -> Unit, link: String, openUrl: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceVariant)
                .clickable(onClick = pick),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = scheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
        }
        Row(
            Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceVariant)
                .clickable(onClick = openUrl),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Link, null, tint = scheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(link, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
        }
    }
}

@Composable
private fun UrlInputDialog(
    title: String,
    hint: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    ReaderSheet(title, onDismiss) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            placeholder = { Text(hint, fontSize = 13.5.sp) },
            singleLine = true,
        )
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("取消") }
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.trim().startsWith("http"),
            ) { Text("确定", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun TtsSettingDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val engines = remember { NovelTts.engines(context) }
    var picked by remember { mutableStateOf(NovelStore.ttsEngine()) }
    var speed by remember { mutableFloatStateOf(NovelTts.speed) }
    val scheme = MaterialTheme.colorScheme
    ReaderSheet("听书语音设置", onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("朗读语速", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("%.2f×".format(speed), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
        }
        Slider(
            value = speed,
            onValueChange = { speed = it },
            onValueChangeFinished = { NovelTts.changeSpeed(speed) },
            colors = SliderDefaults.colors(inactiveTrackColor = scheme.outlineVariant),
            valueRange = 0.5f..2f,
        )
        Spacer(Modifier.height(8.dp))
        SettingSectionLabel("语音引擎")
        if (!NovelTts.available) {
            Text(
                text = "当前没有可用的中文语音。请在系统设置中安装语音包，或切换到其他语音引擎。",
                color = scheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        TtsEngineRow("系统默认", "跟随系统文字转语音设置", picked.isBlank()) {
            picked = ""
            NovelStore.setTtsEngine(picked)
            onChanged()
        }
        engines.forEach { engine ->
            TtsEngineRow(engine.label, engine.pkg, picked == engine.pkg) {
                picked = engine.pkg
                NovelStore.setTtsEngine(picked)
                onChanged()
            }
        }
    }
}

@Composable
private fun TtsEngineRow(label: String, caption: String, active: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (active) scheme.primary.copy(alpha = 0.13f) else scheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (active) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (active) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(label, fontSize = 14.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            Text(
                caption,
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    enabledMinus: Boolean,
    enabledPlus: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceVariant)
                .border(0.6.dp, scheme.outlineVariant, RoundedCornerShape(14.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onMinus, enabled = enabledMinus, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.Remove, "减小$label", Modifier.size(18.dp))
            }
            Text(
                text = value,
                modifier = Modifier.width(62.dp),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            IconButton(onPlus, enabled = enabledPlus, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.Add, "增大$label", Modifier.size(18.dp))
            }
        }
    }
}
