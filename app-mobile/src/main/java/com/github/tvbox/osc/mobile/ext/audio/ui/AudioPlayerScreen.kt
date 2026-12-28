package com.github.tvbox.osc.mobile.ext.audio.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.audio.AudioFullscreen
import com.github.tvbox.osc.mobile.ext.audio.data.AudioPlayback
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.ui.AudioWaveBars
import com.github.tvbox.osc.mobile.reading.ui.ReaderChoice
import com.github.tvbox.osc.mobile.reading.ui.ReaderSheet
import com.github.tvbox.osc.mobile.reading.ui.ReaderTheme
import com.github.tvbox.osc.mobile.reading.ui.ReadingCoverPlaceholder
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingTocDrawer
import com.github.tvbox.osc.mobile.reading.ui.TocEntry
import com.github.tvbox.osc.mobile.reading.ui.readableName
import com.github.tvbox.osc.mobile.reading.ui.rememberCoverColors
import com.github.tvbox.osc.mobile.ui.player.MediaScrubber
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim

/**
 * QQ 音乐 × 网易云音乐旗舰级沉浸播放页：
 * - 流光毛玻璃极光背景（零圆形硬边裁切、亮图下亦具高对比可读性）
 * - 支持「黑胶唱机（3D 匀速黑胶 + 机械银色落针唱臂）」与「臻品封面」双视觉模式一键切换
 * - 心动红心收藏弹性动画、通透无边框浮动底部工具栏、横竖屏双态 Hi-Fi 唱机台布局
 */
@Composable
internal fun AudioPlayerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val book = AudioPlayback.item
    val chapter = AudioPlayback.chapter
    val chapters = AudioPlayback.chapters
    val index = AudioPlayback.chapterIndex
    var vinylMode by rememberSaveable { mutableStateOf(true) }
    var tocOpen by remember { mutableStateOf(false) }
    var speedOpen by remember { mutableStateOf(false) }
    var sleepOpen by remember { mutableStateOf(false) }
    var downloadOpen by remember { mutableStateOf(false) }
    var onShelf by remember(book?.sourceKey, book?.id) {
        mutableStateOf(book?.let { AudioStore.onShelf(it.sourceKey, it.id) } == true)
    }

    LaunchedEffect(Unit) { DownloadCenter.bind(context) }

    DisposableEffect(Unit) {
        AudioFullscreen.active = true
        onDispose {
            AudioFullscreen.active = false
            AudioPlayback.saveProgress()
        }
    }

    val cover = book?.cover.orEmpty().takeUnless { ReadingCoverPlaceholder.isPlaceholder(it) }.orEmpty()
    val colors = rememberCoverColors(cover, ReadingDomain.Audio)
    val playing = AudioPlayback.playing

    SystemBarIconClaim(lightIcons = true)

    AudioAuroraBackdrop(cover = cover, colors = colors, playing = playing) {
        if (book == null || chapter == null) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                IconButton(onBack, Modifier.padding(8.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有正在播放的音频节目", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
                }
            }
            return@AudioAuroraBackdrop
        }

        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                AudioFlagshipTopBar(
                    vinylMode = vinylMode,
                    onPickMode = { vinylMode = it },
                    onCollapse = onBack,
                    onClose = { AudioPlayback.stop(); onBack() },
                )

                AudioFlagshipBody(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    cover = cover,
                    vinylMode = vinylMode,
                    playing = playing,
                    book = book,
                    chapter = chapter,
                    index = index,
                    total = chapters.size,
                    accent = colors.accent,
                    onShelf = onShelf,
                    onToggleShelf = {
                        onShelf = AudioStore.toggleShelf(book)
                        Toast.makeText(context, if (onShelf) "已加入喜欢收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                    },
                    onOpenSpeed = { speedOpen = true },
                    onOpenSleep = { sleepOpen = true },
                    onOpenDownload = { downloadOpen = true },
                    onOpenToc = { tocOpen = true },
                )
            }
        }
    }

    AudioPlayerSheets(
        book = book,
        chapters = chapters,
        index = index,
        accent = colors.accent,
        tocOpen = tocOpen,
        speedOpen = speedOpen,
        sleepOpen = sleepOpen,
        downloadOpen = downloadOpen,
        onDismissToc = { tocOpen = false },
        onDismissSpeed = { speedOpen = false },
        onDismissSleep = { sleepOpen = false },
        onDismissDownload = { downloadOpen = false },
    )
}

@Composable
private fun AudioFlagshipTopBar(
    vinylMode: Boolean,
    onPickMode: (Boolean) -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(horizontal = 8.dp),
    ) {
        IconButton(onCollapse, Modifier.align(Alignment.CenterStart)) {
            Icon(Icons.Rounded.KeyboardArrowDown, "收起播放页", Modifier.size(30.dp), tint = Color.White.copy(alpha = 0.92f))
        }

        // QQ音乐 / 网易云风居中毛玻璃模式切换胶囊：「黑胶 | 封面」
        Row(
            Modifier
                .align(Alignment.Center)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.10f))
                .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeTabPill("黑胶", selected = vinylMode) { onPickMode(true) }
            ModeTabPill("封面", selected = !vinylMode) { onPickMode(false) }
        }

        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Rounded.Close, "关闭播放", Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.82f))
        }
    }
}

@Composable
private fun ModeTabPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = Color.White.copy(alpha = if (selected) 0.98f else 0.62f),
        )
    }
}

@Composable
private fun AudioFlagshipBody(
    modifier: Modifier,
    cover: String,
    vinylMode: Boolean,
    playing: Boolean,
    book: ReadingItem,
    chapter: ReadingChapter,
    index: Int,
    total: Int,
    accent: Color,
    onShelf: Boolean,
    onToggleShelf: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenToc: () -> Unit,
) {
    // 持久化黑胶匀速转角：切换黑胶/封面或暂停恢复时角度连续不跳动
    var discAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = (now - lastNs) / 1_000_000_000f
                    discAngle = (discAngle + dt * 16.5f) % 360f
                }
                lastNs = now
            }
        }
    }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val stageW = maxWidth
        val stageH = maxHeight
        val wide = stageW >= 520.dp && stageW > stageH + 24.dp
        val compact = stageH < if (wide) 360.dp else 560.dp

        if (wide) {
            // 横屏 / 平板：左黑胶唱机台 + 右通透操控面板
            Row(
                Modifier
                    .widthIn(max = 1060.dp)
                    .fillMaxSize()
                    .padding(horizontal = if (stageW > 760.dp) 40.dp else 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                BoxWithConstraints(Modifier.weight(0.92f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val side = minOf(maxWidth, maxHeight - 8.dp, 360.dp).coerceAtLeast(160.dp)
                    AudioVisualSwitcher(
                        vinylMode = vinylMode,
                        cover = cover,
                        accent = accent,
                        playing = playing,
                        discAngle = discAngle,
                        side = side,
                    )
                }
                Column(
                    Modifier
                        .weight(1.08f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                ) {
                    AudioFlagshipControls(
                        book = book,
                        chapter = chapter,
                        index = index,
                        total = total,
                        playing = playing,
                        compact = compact,
                        accent = accent,
                        onShelf = onShelf,
                        onToggleShelf = onToggleShelf,
                        onOpenSpeed = onOpenSpeed,
                        onOpenSleep = onOpenSleep,
                        onOpenDownload = onOpenDownload,
                        onOpenToc = onOpenToc,
                    )
                }
            }
        } else {
            // 竖屏：网易云 × QQ 音乐黄金比例（上唱机/封面舞台 + 下轻盈控制区）
            val inset = if (stageW < 360.dp) 20.dp else 28.dp
            Column(
                Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .padding(horizontal = inset),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    val side = minOf(maxWidth, maxHeight - 8.dp, 352.dp).coerceAtLeast(160.dp)
                    AudioVisualSwitcher(
                        vinylMode = vinylMode,
                        cover = cover,
                        accent = accent,
                        playing = playing,
                        discAngle = discAngle,
                        side = side,
                    )
                }
                Column(
                    Modifier
                        .heightIn(max = stageH * 0.68f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = if (compact) 8.dp else 20.dp),
                ) {
                    AudioFlagshipControls(
                        book = book,
                        chapter = chapter,
                        index = index,
                        total = total,
                        playing = playing,
                        compact = compact,
                        accent = accent,
                        onShelf = onShelf,
                        onToggleShelf = onToggleShelf,
                        onOpenSpeed = onOpenSpeed,
                        onOpenSleep = onOpenSleep,
                        onOpenDownload = onOpenDownload,
                        onOpenToc = onOpenToc,
                    )
                }
            }
        }
    }
}

/** 固定等大容器内平滑切换黑胶唱机与臻品封面，彻底杜绝切换抖动与布局跳变 */
@Composable
private fun AudioVisualSwitcher(
    vinylMode: Boolean,
    cover: String,
    accent: Color,
    playing: Boolean,
    discAngle: Float,
    side: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier.size(side),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = vinylMode,
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            transitionSpec = {
                (fadeIn(tween(240)) + scaleIn(initialScale = 0.94f, animationSpec = tween(240)))
                    .togetherWith(fadeOut(tween(200)) + scaleOut(targetScale = 0.94f, animationSpec = tween(200)))
            },
            label = "audioVisualMode",
        ) { isVinyl ->
            if (isVinyl) {
                VinylTurntableStage(
                    cover = cover,
                    accent = accent,
                    playing = playing,
                    discAngle = discAngle,
                    stageSize = side,
                )
            } else {
                GalleryCoverStage(
                    cover = cover,
                    accent = accent,
                    playing = playing,
                    stageSize = side,
                )
            }
        }
    }
}

@Composable
private fun AudioFlagshipControls(
    book: ReadingItem,
    chapter: ReadingChapter,
    index: Int,
    total: Int,
    playing: Boolean,
    compact: Boolean,
    accent: Color,
    onShelf: Boolean,
    onToggleShelf: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenToc: () -> Unit,
) {
    // 1. 曲目标题 + 专辑副标 + 动态红心喜欢按钮
    val heartScale by animateFloatAsState(
        targetValue = if (onShelf) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "heartPop",
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = readableName(chapter.name, "第 ${index + 1} 集"),
                fontSize = if (compact) 19.sp else 22.sp,
                lineHeight = if (compact) 25.sp else 29.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.padding(top = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val subtitle = listOfNotNull(
                    readableName(book.name, "").takeIf { it.isNotBlank() },
                    book.author.takeIf { it.isNotBlank() && it != book.name },
                ).joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = if (compact) 13.sp else 14.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AudioWaveBars(playing = playing, color = accent, modifier = Modifier.size(9.dp))
                    Text(
                        text = "${index + 1}/$total",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                }
            }
        }

        // 心动红心收藏（网易云/QQ音乐标志交互）
        IconButton(onClick = onToggleShelf, modifier = Modifier.size(44.dp)) {
            Icon(
                imageVector = if (onShelf) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (onShelf) "取消收藏" else "加入喜欢",
                tint = if (onShelf) Color(0xFFFF4D6A) else Color.White.copy(alpha = 0.86f),
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        scaleX = heartScale
                        scaleY = heartScale
                    },
            )
        }
    }

    // 错误提示条（如有）
    AudioPlayback.error?.let { message ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x38FF5E5E))
                .border(0.6.dp, Color(0x66FF8A80), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                fontSize = 12.5.sp,
                color = Color(0xFFFFD8D3),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.18f))
                    .clickable(onClick = AudioPlayback::retry)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text("重试", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }

    Spacer(Modifier.height(if (compact) 10.dp else 20.dp))

    // 2. 细腻进度条与时间戳（点击右侧时间可在总时长/剩余时长间切换）
    key(chapter.id) {
        AudioScrubTimeline(
            position = AudioPlayback.position,
            duration = AudioPlayback.duration,
            accent = Color.White,
            speed = AudioPlayback.speed,
            sleepMinutes = AudioPlayback.sleepMinutes,
            onSeek = AudioPlayback::seekTo,
        )
    }

    Spacer(Modifier.height(if (compact) 8.dp else 16.dp))

    // 3. 通透级主控区（-15s / 上一集 / 纯净发光播放圆钮 / 下一集 / +15s）
    AudioTransportRow(
        playing = playing,
        buffering = AudioPlayback.buffering && !playing,
        compact = compact,
        hasPrev = index > 0,
        hasNext = index + 1 < total,
    )

    Spacer(Modifier.height(if (compact) 10.dp else 20.dp))

    // 4. 极简通透底栏（去除笨重方框，图标轻盈悬浮于流光背景上）
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AiryPlayerAction(
            icon = Icons.Rounded.Speed,
            label = if (AudioPlayback.speed != 1f) "${trimSpeed(AudioPlayback.speed)}×" else "倍速",
            active = AudioPlayback.speed != 1f,
            accent = accent,
            onClick = onOpenSpeed,
        )
        val timer = AudioPlayback.sleepMinutes
        AiryPlayerAction(
            icon = Icons.Rounded.Bedtime,
            label = if (timer > 0) "${timer}分" else "定时",
            active = timer > 0,
            accent = accent,
            onClick = onOpenSleep,
        )
        AiryPlayerAction(
            icon = Icons.Outlined.Download,
            label = "缓存",
            active = false,
            accent = accent,
            onClick = onOpenDownload,
        )
        AiryPlayerAction(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            label = "节目单",
            active = false,
            accent = accent,
            onClick = onOpenToc,
        )
    }
}

@Composable
private fun AudioTransportRow(
    playing: Boolean,
    buffering: Boolean,
    compact: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipFifteen(forward = false)
        IconButton(onClick = AudioPlayback::previous, enabled = hasPrev, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.SkipPrevious,
                "上一集",
                Modifier.size(34.dp),
                tint = Color.White.copy(alpha = if (hasPrev) 0.96f else 0.30f),
            )
        }
        val btnSize = if (compact) 56.dp else 68.dp
        Box(
            Modifier
                .size(btnSize)
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = Color.White.copy(alpha = 0.25f),
                    spotColor = Color.Black,
                )
                .clip(CircleShape)
                .background(Color.White)
                .clickable(onClick = AudioPlayback::toggle),
            contentAlignment = Alignment.Center,
        ) {
            val darkInk = Color(0xFF12141C)
            if (buffering) {
                CircularProgressIndicator(Modifier.size(24.dp), color = darkInk, strokeWidth = 2.4.dp)
            } else {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "暂停" else "播放",
                    modifier = Modifier.size(if (compact) 30.dp else 38.dp),
                    tint = darkInk,
                )
            }
        }
        IconButton(onClick = AudioPlayback::next, enabled = hasNext, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.SkipNext,
                "下一集",
                Modifier.size(34.dp),
                tint = Color.White.copy(alpha = if (hasNext) 0.96f else 0.30f),
            )
        }
        SkipFifteen(forward = true)
    }
}

@Composable
private fun AudioScrubTimeline(
    position: Long,
    duration: Long,
    accent: Color,
    speed: Float,
    sleepMinutes: Int,
    onSeek: (Long) -> Unit,
) {
    var preview by remember(duration) { mutableStateOf<Float?>(null) }
    var showRemaining by rememberSaveable { mutableStateOf(false) }
    val time = preview?.let { (duration * it).toLong() } ?: position
    val value = if (duration > 0L) position.toFloat() / duration else 0f
    val rightText = when {
        duration <= 0L -> "--:--"
        showRemaining -> "-${timeText((duration - time).coerceAtLeast(0L))}"
        else -> timeText(duration)
    }
    Column(Modifier.fillMaxWidth()) {
        MediaScrubber(
            value = value,
            label = "收听进度",
            color = accent,
            enabled = duration > 0L,
            modifier = Modifier.fillMaxWidth(),
            onPreview = { preview = it },
            onCommit = { fraction -> onSeek((duration * fraction).toLong()) },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = timeText(time),
                color = Color.White.copy(alpha = 0.76f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
            val statusBadge = buildString {
                if (speed != 1f) append("${trimSpeed(speed)}×")
                if (sleepMinutes > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("${sleepMinutes}分后停")
                }
            }
            if (statusBadge.isNotEmpty()) {
                Text(
                    text = statusBadge,
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = rightText,
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { showRemaining = !showRemaining }
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun AiryPlayerAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val tint = if (active) accent else Color.White.copy(alpha = 0.78f)
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp), tint = tint)
        Text(
            text = label,
            modifier = Modifier.padding(top = 4.dp),
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SkipFifteen(forward: Boolean) {
    IconButton(
        onClick = { AudioPlayback.skip(if (forward) 15_000L else -15_000L) },
        modifier = Modifier.size(46.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Replay,
                contentDescription = if (forward) "快进 15 秒" else "快退 15 秒",
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer { scaleX = if (forward) -1f else 1f },
                tint = Color.White.copy(alpha = 0.85f),
            )
            Text(
                text = "15",
                modifier = Modifier.padding(top = 4.dp),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun AudioPlayerSheets(
    book: ReadingItem?,
    chapters: List<ReadingChapter>,
    index: Int,
    accent: Color,
    tocOpen: Boolean,
    speedOpen: Boolean,
    sleepOpen: Boolean,
    downloadOpen: Boolean,
    onDismissToc: () -> Unit,
    onDismissSpeed: () -> Unit,
    onDismissSleep: () -> Unit,
    onDismissDownload: () -> Unit,
) {
    val context = LocalContext.current
    ReaderTheme(Color(0xFF13151E), Color.White, accent) {
        if (tocOpen) {
            ReadingTocDrawer(
                title = readableName(book?.name.orEmpty(), "节目单"),
                entries = chapters.map { TocEntry(it.name, it.id) },
                activeIndex = index,
                bottomPadding = 12.dp,
                onDismiss = onDismissToc,
                onPick = { picked ->
                    onDismissToc()
                    AudioPlayback.jumpTo(picked)
                },
            )
        }
        if (speedOpen) {
            ReaderSheet("播放倍速", onDismissSpeed) {
                AudioStore.SPEEDS.chunked(3).forEach { group ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.forEach { speed ->
                            ReaderChoice("${trimSpeed(speed)}×", speed == AudioPlayback.speed) {
                                AudioPlayback.changeSpeed(speed)
                                onDismissSpeed()
                            }
                        }
                    }
                }
            }
        }
        if (sleepOpen) {
            ReaderSheet("定时关闭", onDismissSleep) {
                listOf(0, 15, 30, 60).chunked(2).forEach { group ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.forEach { minutes ->
                            ReaderChoice(
                                label = if (minutes == 0) "不定时" else "$minutes 分钟后暂停",
                                active = AudioPlayback.sleepMinutes == minutes,
                            ) {
                                AudioPlayback.setSleep(minutes)
                                onDismissSleep()
                            }
                        }
                    }
                }
            }
        }
        if (downloadOpen && book != null) {
            fun enqueue(mode: Int) {
                onDismissDownload()
                val from = if (mode == 2) 0 else index
                val to = when (mode) {
                    0 -> index
                    1 -> (index + 19).coerceAtMost(chapters.lastIndex)
                    else -> chapters.lastIndex
                }
                if (from > to) return
                val picked = (from..to).map { chapters[it].name to chapters[it].id }
                DownloadCenter.enqueue(DownloadKind.Audio, book.sourceKey, readableName(book.name, "有声书"), picked)
                Toast.makeText(context, "已加入离线缓存队列（${picked.size} 集）", Toast.LENGTH_SHORT).show()
            }
            ReaderSheet("缓存当前有声书", onDismissDownload) {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderChoice("缓存本集", false) { enqueue(0) }
                    if (chapters.size - index >= 20) {
                        ReaderChoice("后续 20 集", false) { enqueue(1) }
                    }
                    ReaderChoice("整部专辑", false) { enqueue(2) }
                }
            }
        }
    }
}

private fun trimSpeed(value: Float): String =
    if (kotlin.math.abs(value - value.toInt()) < 0.01f) value.toInt().toString()
    else String.format("%.2f", value).trimEnd('0').trimEnd('.')

internal fun timeText(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
