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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
 * 小说阅读器：整章正文上下滚动。
 *
 * 交互约定：
 * - 轻点正文收起顶/底栏，做沉浸阅读；再点一下回来
 * - 顶栏：返回 / 书名+章名 / 书架 / 下载
 * - 底栏：上一章 · 进度 · 下一章 + 目录 / 排版 / 听书
 * - 排版里可以挑字号、行距、字体、背景色，还能从相册选一张背景图
 * - 听书走系统 TTS，念完一章自动续下一章
 * 字号、行距、字体、背景、背景图全部落 [NovelStore]，退出重进保持。
 */
@Composable
internal fun NovelReaderScreen(
    source: ReadingSource?,
    detail: ReadingDetail,
    initialChapterIndex: Int,
    initialOffset: Int,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chapters = detail.chapters
    var chapterIndex by rememberSaveable(detail.item.id) {
        mutableIntStateOf(initialChapterIndex.coerceIn(0, chapters.lastIndex.coerceAtLeast(0)))
    }
    var offset by rememberSaveable(detail.item.id) { mutableIntStateOf(initialOffset.coerceIn(0, 1000)) }
    var content by remember(detail.item.id, chapterIndex) { mutableStateOf<NovelContent?>(null) }
    var loading by remember(detail.item.id, chapterIndex) { mutableStateOf(true) }
    var error by remember(detail.item.id) { mutableStateOf<String?>(null) }
    var reload by remember(detail.item.id) { mutableIntStateOf(0) }

    var fontSize by remember { mutableIntStateOf(NovelStore.fontSize()) }
    var lineHeight by remember { mutableFloatStateOf(NovelStore.lineHeight()) }
    var fontKey by remember { mutableStateOf(NovelStore.fontKey()) }
    var customFonts by remember { mutableStateOf(NovelStore.customFonts()) }
    var theme by remember { mutableStateOf(NovelStore.theme()) }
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
    var dayTheme by rememberSaveable { mutableStateOf(theme.takeUnless { it == NovelTheme.Night } ?: NovelTheme.Paper) }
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

    /** 把一张图存进应用私有目录（相册授权过期也不会变白），返回绝对路径 */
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

    // 相册选背景图
    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在读取图片…"
            val saved = saveBg {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            busy = null
            applyBg(saved)
        }
    }

    // 本地字体文件（.ttf/.otf）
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

    LaunchedEffect(chapterIndex, reload) {
        val current = chapters.getOrNull(chapterIndex)
        val src = source
        if (current == null || src == null) {
            error = "章节或源不可用"
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        content = null
        runCatching {
            val local = withContext(Dispatchers.IO) {
                val file = ReadingDownload.novelChapterFile(
                    context, ReadingDownload.storageName(detail.item.name, src.key),
                    ReadingDownload.storageName(current.name, current.id),
                )
                if (file.length() > 0) file.readText() else null
            }
            if (local == null) NovelRepository.chapter(src, current.id)
            else NovelContent(current.name, local.substringAfter("\n\n", local))
        }
            .onSuccess {
                content = it
                if (it.text.isBlank()) {
                    error = "这一章没有取到正文"
                } else {
                    ReadingPushes.bridge?.opened(src.key, detail.item.id, current.id, 0)
                }
            }
            .onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "正文加载失败" }
        loading = false
    }

    // 预取下一章正文：翻过去时直接出字，不用再等接口
    LaunchedEffect(chapterIndex) {
        val src = source ?: return@LaunchedEffect
        val next = chapters.getOrNull(chapterIndex + 1) ?: return@LaunchedEffect
        runCatching { NovelRepository.chapter(src, next.id) }
    }

    // 保存相对位置。切换横竖屏或字号后，等新的正文高度量出来再定位。
    LaunchedEffect(scroll, content) {
        if (content == null) return@LaunchedEffect
        var previousMax = -1
        snapshotFlow { scroll.maxValue to scroll.value }.collect { (max, value) ->
            if (max == Int.MAX_VALUE) return@collect
            if (max != previousMax) {
                previousMax = max
                if (max > 0) scroll.scrollTo((max * offset.toLong() / 1000).toInt())
            } else if (max > 0) offset = (value * 1000L / max).toInt()
        }
    }

    // 仅手势滚动可以自动接章，避免调字号、恢复进度、拖到 100% 时意外跳章。
    LaunchedEffect(scroll, content) {
        if (content == null) return@LaunchedEffect
        var manual = false
        snapshotFlow { Triple(dragged, scroll.isScrollInProgress, scroll.maxValue > 0 && !scroll.canScrollForward) }
            .collect { (drag, moving, end) ->
                if (drag) {
                    manual = true
                    if (!NovelTts.active) chrome = false
                }
                if (manual && end && !NovelTts.active) {
                    manual = false
                    chapter?.let {
                        ReadingPushes.bridge?.progress(source?.key ?: detail.item.sourceKey, detail.item.id, it.id, 1000, true)
                    }
                    if (chapterIndex < chapters.lastIndex) {
                        offset = 0
                        chapterIndex++
                    }
                }
                if (!moving && !drag) manual = false
            }
    }

    // 进度落库（滚动停下来 1.2 秒后写一次）
    LaunchedEffect(chapterIndex, content) {
        if (content == null) return@LaunchedEffect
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

    // 听书：整章念完 -> 自动翻下一章继续念
    var ttsAdvance by remember { mutableIntStateOf(0) }
    var ttsAuto by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        NovelTts.onChapterFinished = { ttsAdvance += 1 }
        onDispose {
            NovelTts.detach()
        }
    }
    LaunchedEffect(ttsAdvance) {
        if (ttsAdvance == 0) return@LaunchedEffect
        chapters.getOrNull(chapterIndex)?.let { done ->
            ReadingPushes.bridge?.progress(
                source?.key ?: detail.item.sourceKey,
                detail.item.id, done.id, 1000, true,
            )
        }
        if (chapterIndex < chapters.size - 1) {
            offset = 0
            chapterIndex += 1
            ttsAuto = true
        } else {
            Toast.makeText(context, "已经是最新一章了", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(chapterIndex, content) {
        if (!ttsAuto) return@LaunchedEffect
        val current = content ?: return@LaunchedEffect
        ttsAuto = false
        if (current.text.isNotBlank()) {
            NovelTts.speak(context, (chapter?.name ?: detail.item.name).trim(), current.text)
        }
    }
    // 听书时正文跟着语音走
    LaunchedEffect(NovelTts.chunkIndex, NovelTts.active) {
        if (!NovelTts.active || NovelTts.paused || NovelTts.chunkCount <= 0) return@LaunchedEffect
        val max = scroll.maxValue
        if (max in 1 until Int.MAX_VALUE) {
            val target = (max.toFloat() * NovelTts.chunkIndex / NovelTts.chunkCount).toInt()
            runCatching { scroll.animateScrollTo(target.coerceIn(0, max)) }
        }
    }

    fun goChapter(delta: Int) {
        val next = chapterIndex + delta
        if (next in chapters.indices) {
            offset = 0
            ttsAuto = false
            if (NovelTts.active) NovelTts.stop()
            chapterIndex = next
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
        Toast.makeText(
            context,
            "已加入下载队列（${picked.size} 章），可在下载管理中查看",
            Toast.LENGTH_SHORT,
        ).show()
    }

    fun chooseTheme(selected: NovelTheme) {
        if (selected != NovelTheme.Night) dayTheme = selected
        theme = selected
        NovelStore.setTheme(selected)
    }
    val accent = when (theme) {
        NovelTheme.Paper -> Color(0xFF965634)
        NovelTheme.Green -> Color(0xFF29634C)
        NovelTheme.White -> Color(0xFF345F83)
        NovelTheme.Night -> Color(0xFFE0B687)
    }
    val title = content?.title?.takeIf { it.isNotBlank() } ?: chapter?.name.orEmpty()
    ReaderTheme(theme.bg, theme.fg, accent) {
        BoxWithConstraints(Modifier.fillMaxSize().background(theme.bg)) {
            val wide = maxWidth > maxHeight
            if (bgImage.isNotBlank()) {
                AsyncImage(model = File(bgImage), contentDescription = null,
                    contentScale = bgFit.contentScale, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(theme.bg.copy(alpha = bgAlpha)))
            }
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { chrome = !chrome } }
                .safeDrawingPadding().padding(bottom = 26.dp), contentAlignment = Alignment.Center) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                    error != null -> Column(Modifier.padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error.orEmpty(), color = theme.fg, fontSize = 15.sp, textAlign = TextAlign.Center,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { reload++ }) { Text("重新加载") }
                    }
                    else -> Column(
                        Modifier.fillMaxSize().verticalScroll(scroll)
                            .padding(horizontal = if (wide) 42.dp else 24.dp,
                                vertical = if (wide) 62.dp else 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                            Box(Modifier.width(30.dp).height(3.dp).background(accent, CircleShape))
                            Text(title, color = theme.fg, fontSize = (fontSize + 6).sp,
                                lineHeight = (fontSize + 16).sp, fontWeight = FontWeight.SemiBold,
                                fontFamily = fontFamily, modifier = Modifier.padding(top = 14.dp, bottom = 24.dp))
                            Text(content?.text.orEmpty(), color = theme.fg, fontSize = fontSize.sp,
                                lineHeight = (fontSize * lineHeight).sp, fontFamily = fontFamily)
                            val hasNext = chapterIndex < chapters.lastIndex
                            Text(if (hasNext) "下一章  ·  ${chapters[chapterIndex + 1].name}" else "已读至最新章节",
                                color = accent, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(top = 24.dp)
                                    .clickable(enabled = hasNext) { goChapter(1) }.padding(vertical = 20.dp),
                                textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            val progress by remember(scroll) {
                derivedStateOf { if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.value.toFloat() / scroll.maxValue else 0f }
            }
            if (!chrome && content != null) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(theme.bg)
                    .navigationBarsPadding().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = 22.dp, vertical = 4.dp)) {
                    Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = theme.fg.copy(alpha = .64f), fontSize = 11.sp, lineHeight = 16.sp)
                    Text("${(progress * 100).roundToInt()}%", color = theme.fg.copy(alpha = .64f),
                        fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
            ReaderControls(
                visible = chrome && !manageOpen, title = detail.item.name,
                subtitle = "第 ${chapterIndex + 1} 章  /  共 ${chapters.size} 章",
                chapterIndex = chapterIndex, chapterCount = chapters.size, unit = "章", onShelf = onShelf,
                onBack = onBack, onBookmark = {
                    onShelf = NovelStore.toggleShelf(detail.item)
                    Toast.makeText(context, if (onShelf) "已加入书架" else "已移出书架", Toast.LENGTH_SHORT).show()
                },
                onDownload = { downloadOpen = true }, onChapter = ::goChapter,
                progress = { progress }, canSeek = content != null && scroll.maxValue in 1 until Int.MAX_VALUE,
                progressText = { "${(it * 100).roundToInt()}%" },
                onSeek = { scope.launch { scroll.scrollTo((scroll.maxValue * it).roundToInt()) } },
                extra = { if (NovelTts.active) TtsPanel(theme) { ttsTune = true } },
            ) {
                ReaderAction(Icons.AutoMirrored.Outlined.Toc, "目录") { tocOpen = true }
                ReaderAction(Icons.Outlined.FormatSize, "排版") { settingOpen = true }
                val night = theme == NovelTheme.Night
                ReaderAction(if (night) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    if (night) "日间" else "夜间") { chooseTheme(if (night) dayTheme else NovelTheme.Night) }
                ReaderAction(Icons.Outlined.Headphones,
                    if (NovelTts.active && !NovelTts.paused) "朗读中" else "听书", NovelTts.active) { startListening() }
            }
        }

        if (tocOpen) {
            ReadingTocDrawer(
                title = "目录",
                entries = chapters.mapIndexed { index, chapter -> TocEntry(chapter.name, index.toString()) },
                activeIndex = chapterIndex,
                bottomPadding = 12.dp,
                onDismiss = { tocOpen = false },
                onPick = { index ->
                    tocOpen = false
                    if (index != chapterIndex) {
                        goChapter(index - chapterIndex)
                    }
                },
            )
        }

        if (settingOpen) {
            NovelSettingDialog(
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontKey = fontKey,
                theme = theme,
                hasBgImage = bgImage.isNotBlank(),
                bgAlpha = bgAlpha,
                bgFit = bgFit,
                customFonts = customFonts,
                onFontSize = { fontSize = it; NovelStore.setFontSize(it) },
                onLineHeight = { lineHeight = it; NovelStore.setLineHeight(it) },
                onFontKey = { fontKey = it; NovelStore.setFontKey(it) },
                onTheme = ::chooseTheme,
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
                title = "用网络图片做背景",
                hint = "图片直链，例如 https://…/bg.jpg",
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
                hint = "ttf/otf 直链，例如 https://…/font.ttf",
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
                onChanged = {
                    NovelTts.useEngine(context, NovelStore.ttsEngine())
                },
                onDismiss = { ttsTune = false },
            )
        }

        if (downloadOpen) {
            val remain = chapters.size - chapterIndex
            DownloadDialog(
                chapterName = chapter?.name.orEmpty(),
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

/** 听书控制面板：上一段 / 播放暂停 / 下一段 / 倍速 / 关闭 */
@Composable
private fun TtsPanel(theme: NovelTheme, onTune: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (NovelTts.chunkCount > 0) "${NovelTts.chunkIndex + 1} / ${NovelTts.chunkCount}" else "准备中",
            color = theme.fg.copy(alpha = 0.75f),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = { NovelTts.previousChunk() }, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.SkipPrevious, contentDescription = "上一段", tint = theme.fg)
        }
        IconButton(
            onClick = { NovelTts.toggle() },
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).background(theme.fg.copy(alpha = 0.12f)),
        ) {
            Icon(
                imageVector = if (NovelTts.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                contentDescription = if (NovelTts.paused) "继续" else "暂停",
                tint = theme.fg,
            )
        }
        IconButton(onClick = { NovelTts.nextChunk() }, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.SkipNext, contentDescription = "下一段", tint = theme.fg)
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(theme.fg.copy(alpha = 0.1f))
                .clickable {
                    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                    val index = speeds.indexOfFirst { it >= NovelTts.speed - 0.01f }
                    NovelTts.changeSpeed(speeds[(index + 1) % speeds.size])
                }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = "${NovelTts.speed}×",
                color = theme.fg.copy(alpha = 0.8f),
                fontSize = 11.sp,
            )
        }
        IconButton(onClick = onTune, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.Settings, contentDescription = "听书设置", tint = theme.fg.copy(alpha = 0.8f))
        }
        IconButton(onClick = { NovelTts.stop() }, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭听书", tint = theme.fg.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun DownloadDialog(
    chapterName: String,
    canBatch: Boolean,
    onDismiss: () -> Unit,
    onCurrent: () -> Unit,
    onNext20: () -> Unit,
    onAll: () -> Unit,
    onManage: () -> Unit,
) {
    ReaderSheet("下载到本地", onDismiss) {
        DownloadRow("当前章节", chapterName.ifBlank { "本章" }, onCurrent)
        if (canBatch) DownloadRow("下载 20 章", "从当前章节开始", onNext20)
        DownloadRow("整本下载", "所有章节将保存为 TXT 文件", onAll)
        TextButton(onClick = onManage, modifier = Modifier.align(Alignment.End)) { Text("下载管理") }
    }
}

@Composable
private fun DownloadRow(title: String, subtitle: String, onClick: () -> Unit, enabled: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Download,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 排版设置：字号 / 行距 / 字体（含导入）/ 背景（纯色、自选图、网络图、可见度、铺放） */
@Composable
private fun NovelSettingDialog(
    fontSize: Int,
    lineHeight: Float,
    fontKey: String,
    theme: NovelTheme,
    hasBgImage: Boolean,
    bgAlpha: Float,
    bgFit: NovelBgFit,
    customFonts: List<NovelCustomFont>,
    onFontSize: (Int) -> Unit,
    onLineHeight: (Float) -> Unit,
    onFontKey: (String) -> Unit,
    onTheme: (NovelTheme) -> Unit,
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NovelTheme.entries.forEach { paper ->
                Box(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(14.dp))
                    .background(paper.bg).border(if (theme == paper) 2.dp else 1.dp,
                        if (theme == paper) scheme.primary else scheme.outlineVariant, RoundedCornerShape(14.dp))
                    .clickable { onTheme(paper) }, contentAlignment = Alignment.Center) {
                    Text(paper.label, color = paper.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        StepperRow("字号", "$fontSize", { onFontSize(fontSize - 1) }, { onFontSize(fontSize + 1) },
            fontSize > 13, fontSize < 34)
        StepperRow("行距", "%.1f".format(lineHeight), { onLineHeight((lineHeight - .1f).coerceAtLeast(1.2f)) },
            { onLineHeight((lineHeight + .1f).coerceAtMost(2.4f)) }, lineHeight > 1.21f, lineHeight < 2.39f)
        Text("字体", fontSize = 15.sp, modifier = Modifier.padding(vertical = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NovelFont.entries.forEach { item -> ReaderChoice(item.label, fontKey == item.key) { onFontKey(item.key) } }
        }
        customFonts.forEach { font ->
            val key = "custom:${font.path}"
            Row(Modifier.fillMaxWidth().clickable { onFontKey(key) }, verticalAlignment = Alignment.CenterVertically) {
                Text(font.name, Modifier.weight(1f), color = if (fontKey == key) scheme.primary else scheme.onSurface)
                if (fontKey == key) Icon(Icons.Outlined.Check, "已选", tint = scheme.primary)
                IconButton(onClick = { onRemoveFont(font) }) { Icon(Icons.Outlined.Close, "删除字体", Modifier.size(18.dp)) }
            }
        }
        ImportActions("本地字体", Icons.Outlined.TextFields, onPickFont, "网络字体", onFontUrl)
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("自定义背景", Modifier.weight(1f), fontSize = 15.sp)
            if (hasBgImage) TextButton(onClick = onClearBg) { Text("移除图片") }
        }
        ImportActions("相册选图", Icons.Outlined.Image, onPickBg, "网络图片", onBgUrl)
        if (hasBgImage) {
            Text("图片可见度  ${((1f - bgAlpha) * 100).roundToInt()}%", fontSize = 14.sp)
            Slider(value = (1f - bgAlpha).coerceIn(0f, .95f),
                onValueChange = { onBgAlpha(1f - it) }, valueRange = 0f..0.95f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NovelBgFit.entries.forEach { fit -> ReaderChoice(fit.label, fit == bgFit) { onBgFit(fit) } }
            }
        }
        if (busy != null) Text(busy, color = scheme.primary)
    }
}

@Composable
private fun ImportActions(label: String, icon: ImageVector, pick: () -> Unit, link: String, openUrl: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(pick, Modifier.weight(1f)) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, Modifier.padding(start = 6.dp))
        }
        TextButton(openUrl, Modifier.weight(1f)) {
            Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
            Text(link, Modifier.padding(start = 6.dp))
        }
    }
}

/** 输入一个图片 / 字体直链 */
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
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            placeholder = { Text(hint, fontSize = 14.sp) }, singleLine = true,
        )
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("取消") }
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.trim().startsWith("http"),
            ) { Text("确定") }
        }
    }
}

/** 听书引擎与语速：默认系统 TTS，也可以换成手机上装的其他引擎 */
@Composable
private fun TtsSettingDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val engines = remember { NovelTts.engines(context) }
    var picked by remember { mutableStateOf(NovelStore.ttsEngine()) }
    var speed by remember { mutableFloatStateOf(NovelTts.speed) }
    ReaderSheet("听书设置", onDismiss) {
        Text("语速  %.2f×".format(speed), fontSize = 15.sp)
        Slider(value = speed, onValueChange = { speed = it }, onValueChangeFinished = { NovelTts.changeSpeed(speed) },
            colors = androidx.compose.material3.SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
            valueRange = 0.5f..2f)
        Text("语音引擎", modifier = Modifier.padding(vertical = 10.dp), fontSize = 15.sp)
        if (!NovelTts.available) {
            Text("当前没有可用的中文语音。请在系统设置中安装语音包，或切换到其他引擎。",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 22.sp)
        }
        TtsEngineRow("系统默认", "跟随系统语音设置", picked.isBlank()) {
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
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (active) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (active) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Text(label, fontSize = 13.sp)
            Text(
                caption,
                fontSize = 10.sp,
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
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onMinus, enabled = enabledMinus) { Icon(Icons.Outlined.Remove, "减小$label", Modifier.size(20.dp)) }
            Text(value, Modifier.width(66.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            IconButton(onPlus, enabled = enabledPlus) { Icon(Icons.Outlined.Add, "增大$label", Modifier.size(20.dp)) }
        }
    }
}
