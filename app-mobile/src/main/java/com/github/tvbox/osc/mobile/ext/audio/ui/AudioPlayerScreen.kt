package com.github.tvbox.osc.mobile.ext.audio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.audio.AudioFullscreen
import com.github.tvbox.osc.mobile.ext.audio.data.AudioPlayback
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.reading.ui.*
import com.github.tvbox.osc.mobile.ui.player.ListeningAction
import com.github.tvbox.osc.mobile.ui.player.ListeningBackdrop
import com.github.tvbox.osc.mobile.ui.player.ListeningCover
import com.github.tvbox.osc.mobile.ui.player.ListeningStage
import com.github.tvbox.osc.mobile.ui.player.ListeningTimeline
import com.github.tvbox.osc.mobile.ui.player.ListeningTitle
import com.github.tvbox.osc.mobile.ui.player.Transport

@Composable
internal fun AudioPlayerScreen(onBack: () -> Unit) {
    val book = AudioPlayback.item
    val chapter = AudioPlayback.chapter
    val chapters = AudioPlayback.chapters
    val index = AudioPlayback.chapterIndex
    var tocOpen by remember { mutableStateOf(false) }
    var speedOpen by remember { mutableStateOf(false) }
    var sleepOpen by remember { mutableStateOf(false) }
    var onShelf by remember(book?.sourceKey, book?.id) {
        mutableStateOf(book?.let { AudioStore.onShelf(it.sourceKey, it.id) } == true)
    }
    DisposableEffect(Unit) {
        AudioFullscreen.active = true
        onDispose {
            AudioFullscreen.active = false
            AudioPlayback.saveProgress()
        }
    }
    val cover = book?.cover.orEmpty().takeUnless { ReadingCoverPlaceholder.isPlaceholder(it) }.orEmpty()
    Box(Modifier.fillMaxSize()) {
        ListeningBackdrop(cover)
        if (book == null || chapter == null) {
            IconButton(onBack, Modifier.safeDrawingPadding()) {
                Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White)
            }
            Text("没有正在播放的内容", Modifier.align(Alignment.Center), color = Color.White)
            return@Box
        }
        ListeningStage(
            heading = "听书  ·  ${index + 1} / ${chapters.size}",
            onCollapse = onBack,
            headerAction = {
                IconButton({ AudioPlayback.stop(); onBack() }) { Icon(Icons.Rounded.Close, "关闭播放") }
            },
            visual = { side -> ListeningCover(cover, Modifier.size(side)) },
        ) { compact ->
            ListeningTitle(readableName(chapter.name, "第 ${index + 1} 章"),
                readableName(book.name, book.author), compact) {
                IconButton({ onShelf = AudioStore.toggleShelf(book) }) {
                    Icon(if (onShelf) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        if (onShelf) "移出书架" else "加入书架", Modifier.size(27.dp))
                }
            }
            AudioPlayback.error?.let { message ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f), fontSize = 13.sp, color = Color(0xFFFFB7B1),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(AudioPlayback::retry) { Text("重试", color = Color.White) }
                }
            }
            if (!compact) Spacer(Modifier.height(12.dp))
            key(chapter.id) { ListeningTimeline(AudioPlayback.position, AudioPlayback.duration, AudioPlayback::seekTo) }
            Transport(
                playing = AudioPlayback.playing, waiting = AudioPlayback.buffering && !AudioPlayback.playing,
                compact = compact, hasPrev = index > 0, hasNext = index < chapters.lastIndex,
                onPrev = AudioPlayback::previous, onNext = AudioPlayback::next,
                onToggle = AudioPlayback::toggle, book = true,
                start = { SkipFifteen(false) }, end = { SkipFifteen(true) },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ListeningAction(Icons.Rounded.Speed, "${trimSpeed(AudioPlayback.speed)}×", AudioPlayback.speed != 1f) {
                    speedOpen = true
                }
                val timer = AudioPlayback.sleepMinutes
                ListeningAction(Icons.Rounded.Bedtime, if (timer > 0) "$timer 分钟" else "定时", timer > 0) { sleepOpen = true }
                ListeningAction(Icons.AutoMirrored.Rounded.QueueMusic, "目录") { tocOpen = true }
            }
        }
    }
    ReaderTheme(Color(0xFF14151C), Color.White, Color(0xFFB8C9FF)) {
        if (tocOpen) {
            ReadingTocDrawer("目录", chapters.map { TocEntry(it.name, it.id) }, index, 12.dp,
                onDismiss = { tocOpen = false }, onPick = { tocOpen = false; AudioPlayback.jumpTo(it) })
        }
        if (speedOpen) {
            ReaderSheet("播放倍速", { speedOpen = false }) {
                AudioStore.SPEEDS.chunked(3).forEach { group ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.forEach { speed ->
                            ReaderChoice("${trimSpeed(speed)}×", speed == AudioPlayback.speed) {
                                AudioPlayback.changeSpeed(speed)
                                speedOpen = false
                            }
                        }
                    }
                }
            }
        }
        if (sleepOpen) {
            ReaderSheet("定时关闭", { sleepOpen = false }) {
                listOf(0, 15, 30, 60).chunked(2).forEach { group ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.forEach { minutes ->
                            ReaderChoice(if (minutes == 0) "不定时" else "$minutes 分钟", AudioPlayback.sleepMinutes == minutes) {
                                AudioPlayback.setSleep(minutes)
                                sleepOpen = false
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkipFifteen(forward: Boolean) {
    IconButton({ AudioPlayback.skip(if (forward) 15_000L else -15_000L) }) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Replay,
                if (forward) "快进 15 秒" else "快退 15 秒", Modifier.size(30.dp).graphicsLayer { scaleX = if (forward) -1f else 1f })
            Text("15", Modifier.padding(top = 4.dp), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun trimSpeed(value: Float): String =
    if (kotlin.math.abs(value - value.toInt()) < 0.01f) value.toInt().toString()
    else String.format("%.2f", value).trimEnd('0').trimEnd('.')

internal fun timeText(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}
