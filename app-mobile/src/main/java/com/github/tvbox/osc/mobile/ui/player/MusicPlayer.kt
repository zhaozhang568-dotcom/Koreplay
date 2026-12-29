package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.ui.ReaderTheme
import com.github.tvbox.osc.mobile.reading.ui.ReadingTocDrawer
import com.github.tvbox.osc.mobile.reading.ui.TocEntry
import xyz.doikki.videoplayer.player.VideoView

/** 仅替换纯音频会话的控制层。解码、原生字幕、画中画和源切换仍由 PlayerHost 管理。 */
@Composable
internal fun MusicPlayer(
    session: PlayerSession,
    cover: String,
    title: String,
    track: String,
    fullscreen: Boolean,
    showBack: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    queue: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onExpand: () -> Unit,
    onRotate: () -> Unit,
    onPip: () -> Unit,
    onLock: () -> Unit,
    onOpen: (PlayerSheet) -> Unit,
    onRetry: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val name = track.takeIf { queue.size > 1 && it.isNotBlank() }
        ?: title.ifBlank { track.ifBlank { session.title } }
    val subtitle = session.singer.ifBlank { if (name != title) title else "" }
    val waiting = session.playState == VideoView.STATE_PREPARING || session.playState == VideoView.STATE_BUFFERING
    val error = session.playState == VideoView.STATE_ERROR
    val lyrics = session.lyricLines
    val hasLyrics = lyrics.isNotEmpty() && !session.subtitleOn
    // 部分脚本把歌词放在外挂 SSA 字幕里，没有 lrc；在音乐页布局内显示当前行，避免被封面盖住
    val subtitleLyric = if (session.subtitleOn) session.externalSubtitleText.replace('\n', ' ').trim() else ""
    val showSubtitleLyric = session.subtitleOn &&
        (session.externalSubtitleUrl.isNotBlank() || subtitleLyric.isNotEmpty())
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val repeatMode = session.repeat
    val toggle = { if (error) onRetry() else session.togglePlay() }
    val queueButton: @Composable () -> Unit = {
        IconButton({ if (queue.isEmpty()) onOpen(PlayerSheet.Episodes) else showQueue = true }) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, "播放列表", Modifier.size(27.dp), tint = Color.White)
        }
    }
    val more: @Composable () -> Unit = {
        Box {
            IconButton({ menu = true }) { Icon(Icons.Rounded.MoreHoriz, "更多操作", tint = Color.White) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Color(0xFF24262D)) {
                @Composable fun option(text: String, run: () -> Unit) {
                    DropdownMenuItem(text = { Text(text, color = Color.White) }, onClick = { menu = false; run() })
                }
                option("播放设置") { onOpen(PlayerSheet.Settings) }
                option("线路与音质") { onOpen(PlayerSheet.Episodes) }
                option(if (session.backgroundPlayback) "关闭后台播放" else "开启后台播放") { session.toggleBackgroundPlayback() }
                if (!fullscreen) option("画中画", onPip)
                if (fullscreen) {
                    option("锁定屏幕", onLock)
                }
            }
        }
    }
    if (!fullscreen) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthDp = maxWidth
            val heightDp = maxHeight
            val tiny = heightDp < 166.dp || widthDp < 300.dp
            Row(Modifier.fillMaxSize().padding(horizontal = if (tiny) 6.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!tiny) {
                    val side = minOf(heightDp - 32.dp, widthDp * .31f, 220.dp)
                    ListeningCover(cover, Modifier.size(side).clickable(onClick = onExpand), 12.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tiny && showBack) IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White) }
                        Column(Modifier.weight(1f).clickable(onClick = onExpand)) {
                            Text(name, color = Color.White, fontSize = 17.sp, maxLines = 1,
                                fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis)
                            val caption = if (error) "播放失败，点播放键重试"
                                else if (hasLyrics) session.currentLyric.ifBlank { subtitle }
                                else subtitleLyric.ifEmpty { subtitle }
                            if (caption.isNotBlank() && !tiny) Text(caption, color = Color.White.copy(.72f),
                                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        more()
                    }
                    if (heightDp >= 144.dp) {
                        ListeningTimeline(session.position, session.duration, session::seekTo, inline = true)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        if (widthDp >= 354.dp) queueButton()
                        IconButton(onPrev, enabled = hasPrev) { Icon(Icons.Rounded.SkipPrevious, "上一首",
                            tint = Color.White.copy(if (hasPrev) 1f else .35f)) }
                        IconButton(toggle, Modifier.size(44.dp).background(Color.White, CircleShape)) {
                            if (waiting) CircularProgressIndicator(Modifier.size(20.dp), Color.Black, strokeWidth = 2.dp)
                            else Icon(if (session.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (session.playing) "暂停" else "播放", tint = Color.Black)
                        }
                        IconButton(onNext, enabled = hasNext) { Icon(Icons.Rounded.SkipNext, "下一首",
                            tint = Color.White.copy(if (hasNext) 1f else .35f)) }
                        IconButton(onExpand) { Icon(Icons.Rounded.Fullscreen, "全屏", tint = Color.White) }
                    }
                }
            }
            if (!tiny && showBack) IconButton(onBack, Modifier.padding(4.dp).size(40.dp)
                .background(Color.Black.copy(.5f), CircleShape)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
        }
    } else {
        ListeningStage("正在播放", onBack, more, visual = { side ->
            Crossfade(showLyrics && hasLyrics, label = "albumLyrics") { lyricMode ->
                if (lyricMode) TimedLyrics(lyrics, session.lyricIndex, session::seekTo)
                else ListeningCover(cover, Modifier.size(side).clickable(enabled = hasLyrics) { showLyrics = true })
            }
        }) { compact ->
            ListeningTitle(name, if (error) "播放失败，点播放键重试" else subtitle, compact) {
                if (hasLyrics) IconButton({ showLyrics = !showLyrics },
                    Modifier.background(if (showLyrics) Color.White.copy(.16f) else Color.Transparent, CircleShape)) {
                    Icon(if (showLyrics) Icons.Rounded.Album else Icons.Rounded.Lyrics, if (showLyrics) "封面" else "歌词")
                }
            }
            if (showSubtitleLyric) {
                Text(
                    text = subtitleLyric,
                    modifier = Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 8.dp),
                    color = Color.White.copy(.86f),
                    fontSize = if (compact) 14.sp else 16.sp,
                    lineHeight = if (compact) 20.sp else 22.sp,
                    fontWeight = FontWeight.Medium,
                    minLines = 1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!compact) Spacer(Modifier.height(12.dp))
            key(session.title) { ListeningTimeline(session.position, session.duration, session::seekTo) }
            Transport(session.playing, waiting, compact, hasPrev, hasNext, onPrev, onNext, toggle, start = {
                IconButton(onClick = {
                    val modes = RepeatMode.entries
                    val next = modes[(repeatMode.ordinal + 1) % modes.size]
                    session.updateRepeat(next)
                    android.widget.Toast.makeText(context, if (next == RepeatMode.One) "单曲循环" else next.label,
                        android.widget.Toast.LENGTH_SHORT).show()
                }) {
                    Icon(when (repeatMode) {
                        RepeatMode.Order -> Icons.Rounded.FormatListNumbered
                        RepeatMode.Loop -> Icons.Rounded.Repeat
                        RepeatMode.One -> Icons.Rounded.RepeatOne
                    }, if (repeatMode == RepeatMode.One) "单曲循环" else repeatMode.label)
                }
            }, end = queueButton)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ListeningAction(Icons.Rounded.Speed, formatSpeedLabel(session.speed), session.speed != 1f) { onOpen(PlayerSheet.Speed) }
                ListeningAction(Icons.Rounded.PictureInPicture, "小窗", onClick = onPip)
                ListeningAction(Icons.Rounded.ScreenRotation, "旋转", onClick = onRotate)
            }
        }
    }
    if (showQueue) {
        ReaderTheme(Color(0xFF121319), Color.White, Color(0xFFA5DBC9)) {
            ReadingTocDrawer("播放列表", queue.map { TocEntry(it.second, it.first.toString()) },
                queue.indexOfFirst { it.first == selected }, 12.dp, onDismiss = { showQueue = false },
                onPick = { index -> showQueue = false; onSelect(queue[index].first) })
        }
    }
}

@Composable
private fun TimedLyrics(lines: List<PlayerSession.LyricLine>, active: Int, onSeek: (Long) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(active, lines) {
        state.animateScrollToItem((active - 1).coerceAtLeast(0))
    }
    val edges = remember { Brush.verticalGradient(
        0f to Color.Transparent, .13f to Color.Black, .78f to Color.Black, 1f to Color.Transparent,
    ) }
    LazyColumn(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent { drawContent(); drawRect(edges, blendMode = BlendMode.DstIn) }, state = state,
        contentPadding = PaddingValues(top = 24.dp, bottom = 42.dp)) {
        itemsIndexed(lines) { index, line ->
            val selected = index == active
            Text(line.text, Modifier.fillMaxWidth().clickable { onSeek(line.at) }.padding(vertical = 10.dp),
                fontSize = 21.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(if (selected) 1f else .49f))
        }
    }
}
