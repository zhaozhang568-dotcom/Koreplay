package com.github.tvbox.osc.mobile.ui.live

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.data.live.LiveEpgProgram
import com.github.tvbox.osc.mobile.data.live.LiveNotice
import com.github.tvbox.osc.mobile.data.live.LiveUiState
import com.github.tvbox.osc.mobile.ui.player.rememberPlayerBrightness
import com.github.tvbox.osc.mobile.ui.tv.TvFocusIndication
import com.github.tvbox.osc.mobile.ui.tv.rememberIsTv
import kotlinx.coroutines.delay
import xyz.doikki.videoplayer.player.VideoView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** 页面层能力，播放器和各面板都通过它回调 */
class LiveActions(
    val toggleFullscreen: () -> Unit,
    val browseGroup: (Int) -> Unit,
    val selectChannel: (Int, Int) -> Unit,
    val toggleFavorite: (Int, Int) -> Unit,
    val selectLine: (Int) -> Unit,
    val previous: () -> Unit,
    val next: () -> Unit,
    val canPrevious: () -> Boolean,
    val canNext: () -> Boolean,
    val replay: (LiveEpgProgram) -> Unit,
    val replayReason: (LiveEpgProgram) -> String,
    val selectEpgDay: (String) -> Unit,
    val resumeLive: () -> Unit,
    val retry: () -> Unit,
    val toggleDarkLogo: () -> Unit,
    val openLines: () -> Unit,
    val rotate: () -> Unit,
    val settings: @Composable (LivePalette) -> Unit,
)

enum class FullPanel { None, Channels, Lines, Programs, Settings }

private data class Hud(val icon: ImageVector, val label: String, val progress: Float?)

/**
 * 直播播放器宿主：内嵌和全屏共用同一个 [LivePlayer]，只换外层尺寸和控件层。
 * 控件采用紧凑的手机布局。
 */
@Composable
fun LivePlayerView(
    player: LivePlayer,
    state: LiveUiState,
    fullscreen: Boolean,
    pip: Boolean,
    actions: LiveActions,
    onOpenCast: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(FullPanel.None) }
    var hud by remember { mutableStateOf<Hud?>(null) }
    var seekPreview by remember { mutableFloatStateOf(-1f) }
    var interact by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val isTv = rememberIsTv()
    // TV 全屏真全屏：控件自动隐藏后焦点落回根节点接遥控按键，唤出后焦点落播放键
    val rootFocus = remember { FocusRequester() }
    val chromeFocus = remember { FocusRequester() }
    val unlockFocus = remember { FocusRequester() }

    LaunchedEffect(isTv) { if (isTv) controls = true }
    LaunchedEffect(fullscreen) {
        controls = true
        if (!fullscreen) {
            locked = false
            panel = FullPanel.None
        }
    }
    // TV 内嵌保持控件常显方便遥控进全屏；TV 全屏和手机一样自动隐藏，只留画面，
    // 进度条和底部选项一起收起，按遥控任意方向/确认键再唤出（见根节点按键处理）。
    LaunchedEffect(controls, interact, panel, seekPreview, player.playing, fullscreen, isTv) {
        if (controls && panel == FullPanel.None && seekPreview < 0f && player.playing &&
            (!isTv || fullscreen)
        ) {
            delay(if (fullscreen) 3500 else 4500)
            controls = false
        }
    }
    // 控件隐藏后把焦点收回根节点，否则焦点随控件移除而丢失，遥控按键无处可达、唤不出控件
    LaunchedEffect(controls, panel, fullscreen, isTv, pip) {
        if (isTv && fullscreen && !pip && !controls && panel == FullPanel.None) {
            runCatching { rootFocus.requestFocus() }
        }
    }
    // 控件唤出/进全屏时焦点落播放键（锁定态落解锁按钮），方向键可直接选底部选项
    LaunchedEffect(controls, locked, fullscreen, isTv, pip) {
        if (isTv && fullscreen && !pip && controls) {
            delay(60)
            runCatching { (if (locked) unlockFocus else chromeFocus).requestFocus() }
        }
    }
    LaunchedEffect(hud) {
        if (hud != null) {
            delay(700)
            hud = null
        }
    }
    androidx.activity.compose.BackHandler(enabled = fullscreen && (panel != FullPanel.None || locked)) {
        if (panel != FullPanel.None) panel = FullPanel.None else locked = false
    }

    val connecting = state.playback != null && state.notice != LiveNotice.FATAL && (
        player.playState == VideoView.STATE_PREPARING ||
            player.playState == VideoView.STATE_BUFFERING ||
            player.playState == VideoView.STATE_IDLE
        )
    val hasTimeline = player.duration > 1000

    Box(
        modifier
            .background(Color.Black)
            .then(
                if (isTv && !fullscreen && !pip) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = TvFocusIndication(Color.White),
                ) { actions.toggleFullscreen() } else Modifier,
            )
            .then(
                if (isTv && fullscreen && !pip) Modifier
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            false
                        } else {
                            val wakeKey = event.key == Key.DirectionUp ||
                                event.key == Key.DirectionDown ||
                                event.key == Key.DirectionLeft ||
                                event.key == Key.DirectionRight ||
                                event.key == Key.DirectionCenter ||
                                event.key == Key.Enter ||
                                event.key == Key.NumPadEnter ||
                                event.key == Key.Menu ||
                                event.key == Key.MediaPlayPause
                            when {
                                // 控件已隐藏：第一下按键只唤出控件，不误触发播放/换台
                                !controls && panel == FullPanel.None && wakeKey -> {
                                    controls = true
                                    interact++
                                    true
                                }
                                // 控件显示中：按键顺延自动隐藏，不拦截原有焦点移动/确认
                                controls && wakeKey -> {
                                    interact++
                                    false
                                }
                                else -> false
                            }
                        }
                    }
                    .focusRequester(rootFocus)
                    .focusable()
                else Modifier,
            ),
    ) {
        AndroidView(
            factory = {
                (player.host.parent as? ViewGroup)?.removeView(player.host)
                player.host.keepScreenOn = true
                player.host
            },
            modifier = Modifier.fillMaxSize(),
        )

        GestureLayer(
            player = player,
            enabled = fullscreen && !locked && panel == FullPanel.None && !pip,
            hasTimeline = hasTimeline,
            onTap = { x, width ->
                interact++
                when {
                    pip -> Unit
                    !fullscreen -> controls = !controls
                    locked -> controls = !controls
                    panel != FullPanel.None -> panel = FullPanel.None
                    !controls && x <= width * 0.24f -> panel = FullPanel.Channels
                    else -> controls = !controls
                }
            },
            onHud = { hud = it },
            onSeekPreview = { seekPreview = it },
            onSeekCommit = {
                player.seekTo(it)
                seekPreview = -1f
                controls = true
                interact++
            },
        )

        if (connecting && !pip) ConnectingHint(state, player, Modifier.align(Alignment.Center))
        if (state.notice == LiveNotice.FATAL && !pip) {
            FatalHint(
                onRetry = actions.retry,
                onLines = if (state.lineCount > 1) ({ if (fullscreen) panel = FullPanel.Lines else actions.openLines() }) else null,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        hud?.let { HudView(it, Modifier.align(Alignment.Center)) }

        if (!pip) {
            if (fullscreen) {
                FullscreenChrome(
                    player = player,
                    state = state,
                    visible = controls && !locked && panel == FullPanel.None,
                    hasTimeline = hasTimeline,
                    seekPreview = seekPreview,
                    onSeekPreview = { seekPreview = it; interact++ },
                    onSeekCommit = {
                        player.seekTo(it.toLong())
                        seekPreview = -1f
                        interact++
                    },
                    actions = actions,
                    onPanel = {
                        panel = it
                        controls = false
                    },
                    onLock = {
                        locked = true
                        controls = true
                    },
                    onPip = { com.github.tvbox.osc.mobile.ui.player.PipController.enter(context) },
                    onCast = onOpenCast,
                    playFocusRequester = if (isTv) chromeFocus else null,
                )
                AnimatedVisibility(
                    visible = locked && controls,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    Row(
                        Modifier
                            .then(if (isTv) Modifier.focusRequester(unlockFocus) else Modifier)
                            .padding(start = sideInset() + 20.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x99101418))
                            .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                            .clickable {
                                locked = false
                                controls = true
                                interact++
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.LockOpen, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("解锁", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                FullscreenDrawers(
                    state = state,
                    panel = panel,
                    onPanel = { panel = it },
                    actions = actions,
                )
            } else {
                InlineChrome(player, state, controls, actions, onCast = onOpenCast)
            }
            NoticePill(state.notice, fullscreen, Modifier.align(Alignment.TopCenter))
        }
    }
}

// ---------------------------------------------------------------- 内嵌

/** 竖屏内嵌：频道信息已在播放器下方，这里只留播放器本身的控件 */
@Composable
private fun InlineChrome(player: LivePlayer, state: LiveUiState, visible: Boolean, actions: LiveActions, onCast: () -> Unit) {
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.4f), Color.Transparent))),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiveBadge(replay = state.replay != null)
                Spacer(Modifier.weight(1f))
                val meta = listOf(player.videoSize, formatNetSpeed(player.tcpSpeed)).filter { it.isNotEmpty() }.joinToString("  ")
                if (meta.isNotEmpty()) Text(meta, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(60.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChromeIcon(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "播放") { player.togglePlay() }
                ChromeIcon(Icons.Rounded.SkipNext, "下一台", enabled = actions.canNext(), onClick = actions.next)
                Spacer(Modifier.weight(1f))
                if (state.replay != null) {
                    GlassPill("返回直播", icon = Icons.Rounded.LiveTv, onClick = actions.resumeLive)
                    Spacer(Modifier.width(4.dp))
                }
                if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) ChromeIcon(Icons.Rounded.Cast, "投屏", onClick = onCast)
                ChromeIcon(Icons.Rounded.Fullscreen, "全屏", onClick = actions.toggleFullscreen)
            }
        }
    }
}

// ---------------------------------------------------------------- 全屏

@Composable
private fun sideInset(): Dp {
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    return maxOf(cutout.calculateLeftPadding(LayoutDirection.Ltr), cutout.calculateRightPadding(LayoutDirection.Ltr))
}

@Composable
private fun FullscreenChrome(
    player: LivePlayer,
    state: LiveUiState,
    visible: Boolean,
    hasTimeline: Boolean,
    seekPreview: Float,
    onSeekPreview: (Float) -> Unit,
    onSeekCommit: (Float) -> Unit,
    actions: LiveActions,
    onPanel: (FullPanel) -> Unit,
    onLock: () -> Unit,
    onPip: () -> Unit,
    onCast: () -> Unit,
    playFocusRequester: FocusRequester? = null,
) {
    val side = sideInset()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize()) {
            // 顶部
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = side + 8.dp, end = side + 16.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChromeIcon(Icons.AutoMirrored.Rounded.ArrowBack, "退出全屏", onClick = actions.toggleFullscreen)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveBadge(replay = state.replay != null, compact = true)
                        Spacer(Modifier.width(8.dp))
                        val number = state.channel?.numberLabel.orEmpty()
                        if (number.isNotEmpty()) {
                            Text(number, color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            state.channel?.name.orEmpty(),
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        listOfNotNull(
                            state.playingGroup?.name,
                            state.lineTitle.takeIf { state.lineCount > 1 },
                            player.videoSize.takeIf { it.isNotEmpty() },
                        ).joinToString(" · "),
                        color = Color.White.copy(alpha = 0.66f),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
                StatusCluster(player)
            }

            // 中央换台 / 播放
            Row(
                Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportButton(Icons.Rounded.SkipPrevious, 48.dp, actions.canPrevious(), onClick = actions.previous)
                TransportButton(
                    if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    60.dp,
                    true,
                    modifier = if (playFocusRequester != null) Modifier.focusRequester(playFocusRequester) else Modifier,
                ) { player.togglePlay() }
                TransportButton(Icons.Rounded.SkipNext, 48.dp, actions.canNext(), onClick = actions.next)
            }

            // 右侧竖排
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = side + 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
                    RailButton(Icons.Rounded.Lock, "锁定", onLock)
                    RailButton(Icons.Rounded.PictureInPictureAlt, "小窗", onPip)
                    RailButton(Icons.Rounded.Cast, "投屏", onCast)
                    RailButton(Icons.Rounded.ScreenRotation, "旋转", actions.rotate)
                }
            }

            // 底部
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(if (hasTimeline) 150.dp else 120.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))),
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = side + 18.dp, end = side + 18.dp, bottom = navBottom + 10.dp),
            ) {
                if (hasTimeline) {
                    TimelineRow(player, state, seekPreview, onSeekPreview, onSeekCommit, actions.resumeLive)
                    Spacer(Modifier.height(4.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChannelLogo(state.logo, state.channel?.name.orEmpty(), 30.dp, state.darkLogo)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (state.replay != null) "正在回看" else state.currentProgram()?.let { "正在播 · ${it.timeRange()}" } ?: "正在播",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 10.sp,
                        )
                        Text(
                            (state.replay ?: state.currentProgram())?.title ?: state.headline,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.replay != null) ToolButton(Icons.Rounded.LiveTv, "直播", actions.resumeLive)
                    ToolButton(Icons.Rounded.LiveTv, "频道") { onPanel(FullPanel.Channels) }
                    ToolButton(Icons.AutoMirrored.Rounded.EventNote, "节目") { onPanel(FullPanel.Programs) }
                    ToolButton(Icons.AutoMirrored.Rounded.AltRoute, "线路") { onPanel(FullPanel.Lines) }
                    ToolButton(if (state.darkLogo) Icons.Rounded.DarkMode else Icons.Rounded.LightMode, if (state.darkLogo) "黑底" else "白底", actions.toggleDarkLogo)
                    ToolButton(Icons.Rounded.Tune, "设置") { onPanel(FullPanel.Settings) }
                    ToolButton(Icons.Rounded.FullscreenExit, "退出", actions.toggleFullscreen)
                }
            }
        }
    }
}

@Composable
private fun TimelineRow(
    player: LivePlayer,
    state: LiveUiState,
    seekPreview: Float,
    onSeekPreview: (Float) -> Unit,
    onSeekCommit: (Float) -> Unit,
    onResumeLive: () -> Unit,
) {
    val duration = player.duration.toFloat().coerceAtLeast(1f)
    val value = if (seekPreview >= 0f) seekPreview else player.position.toFloat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatClock(value.toLong()), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Slider(
            value = value.coerceIn(0f, duration),
            onValueChange = onSeekPreview,
            onValueChangeFinished = { onSeekCommit(if (seekPreview >= 0f) seekPreview else value) },
            valueRange = 0f..duration,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = LiveRed,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(28.dp),
        )
        Text(formatClock(player.duration), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
        if (state.replay != null) {
            Spacer(Modifier.width(10.dp))
            GlassPill("返回直播", icon = Icons.Rounded.LiveTv, onClick = onResumeLive)
        }
    }
}

@Composable
private fun StatusCluster(player: LivePlayer) {
    val clock = rememberClock()
    val battery = rememberBattery()
    Row(verticalAlignment = Alignment.CenterVertically) {
        val speed = formatNetSpeed(player.tcpSpeed)
        if (speed.isNotEmpty()) {
            Text(speed, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
            Spacer(Modifier.width(10.dp))
        }
        Text(clock, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (battery.first >= 0) {
            Spacer(Modifier.width(8.dp))
            BatteryGlyph(battery.first, battery.second)
        }
    }
}

@Composable
private fun BatteryGlyph(level: Int, charging: Boolean) {
    val color = if (!charging && level <= 20) Color(0xFFFF5A5F) else Color.White
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 22.dp, height = 11.dp)
                .border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(3.dp))
                .padding(1.5.dp),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(level / 100f)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (charging) Color(0xFF4CD964) else color),
            )
        }
        Box(Modifier.size(width = 1.5.dp, height = 4.dp).background(Color.White.copy(alpha = 0.8f)))
        Spacer(Modifier.width(4.dp))
        Text("$level", color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FullscreenDrawers(
    state: LiveUiState,
    panel: FullPanel,
    onPanel: (FullPanel) -> Unit,
    actions: LiveActions,
) {
    var lastLeft by remember { mutableStateOf(FullPanel.Channels) }
    if (panel == FullPanel.Channels || panel == FullPanel.Lines || panel == FullPanel.Programs) lastLeft = panel
    val leftOpen = panel == FullPanel.Channels || panel == FullPanel.Lines || panel == FullPanel.Programs
    val rightOpen = panel == FullPanel.Settings
    val side = sideInset()

    AnimatedVisibility(visible = leftOpen || rightOpen, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPanel(FullPanel.None) },
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = (maxWidth * 0.46f).coerceIn(320.dp, 440.dp)
        AnimatedVisibility(
            visible = leftOpen,
            enter = slideInHorizontally(tween(240)) { -it } + fadeIn(tween(240)),
            exit = slideOutHorizontally(tween(200)) { -it } + fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Column(
                Modifier
                    .width(width + side)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp))
                    .background(LiveDark.Panel)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(start = side + 10.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DrawerTab("频道", lastLeft == FullPanel.Channels) { onPanel(FullPanel.Channels) }
                    DrawerTab("线路", lastLeft == FullPanel.Lines) { onPanel(FullPanel.Lines) }
                    DrawerTab("节目单", lastLeft == FullPanel.Programs) { onPanel(FullPanel.Programs) }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Rounded.Close,
                        "关闭",
                        tint = LiveDark.TextSub,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onPanel(FullPanel.None) }
                            .padding(6.dp)
                            .size(20.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))) {
                    when (lastLeft) {
                        FullPanel.Lines -> LineList(state, DarkPalette, {
                            actions.selectLine(it)
                            onPanel(FullPanel.None)
                        }, Modifier.fillMaxSize())
                        FullPanel.Programs -> ProgramList(
                            state = state,
                            palette = DarkPalette,
                            replayReason = actions.replayReason,
                            onReplay = {
                                actions.replay(it)
                                onPanel(FullPanel.None)
                            },
                            onResumeLive = {
                                actions.resumeLive()
                                onPanel(FullPanel.None)
                            },
                            onSelectDay = actions.selectEpgDay,
                            modifier = Modifier.fillMaxSize(),
                        )
                        else -> ChannelBrowser(
                            state = state,
                            palette = DarkPalette,
                            onBrowseGroup = actions.browseGroup,
                            onToggleFavorite = actions.toggleFavorite,
                            onSelectChannel = { g, c ->
                                actions.selectChannel(g, c)
                                onPanel(FullPanel.None)
                            },
                            modifier = Modifier.fillMaxSize(),
                            railWidth = 96.dp,
                            dense = true,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = rightOpen,
            enter = slideInHorizontally(tween(240)) { it } + fadeIn(tween(240)),
            exit = slideOutHorizontally(tween(200)) { it } + fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Column(
                Modifier
                    .width(340.dp + side)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp))
                    .background(LiveDark.Panel)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(end = side, top = 14.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("播放设置", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
                actions.settings(DarkPalette)
            }
        }
    }
}

@Composable
private fun RowScope.DrawerTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else LiveDark.TextSub,
        fontSize = 14.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) DarkPalette.accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

// ---------------------------------------------------------------- 手势

@Composable
private fun GestureLayer(
    player: LivePlayer,
    enabled: Boolean,
    hasTimeline: Boolean,
    onTap: (Float, Float) -> Unit,
    onHud: (Hud) -> Unit,
    onSeekPreview: (Float) -> Unit,
    onSeekCommit: (Long) -> Unit,
) {
    val context = LocalContext.current
    val brightness = rememberPlayerBrightness()
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val density = LocalDensity.current
    val edge = with(density) { 40.dp.toPx() }
    val slop = with(density) { 15.dp.toPx() }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentTimeline by rememberUpdatedState(hasTimeline)
    val currentTap by rememberUpdatedState(onTap)

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { currentTap(it.x, size.width.toFloat()) })
            }
            .pointerInput(brightness) {
                var mode = 0 // 0 未定 1 亮度 2 音量 3 进度 -1 忽略
                var total = Offset.Zero
                var startValue = 0f
                var startPos = 0L
                var target = 0L
                var lastAppliedValue = Float.NaN
                var lastAppliedVolume = -1
                var lastHudPercent = -1
                detectDragGestures(
                    onDragStart = { start ->
                        total = Offset.Zero
                        lastAppliedValue = Float.NaN
                        lastAppliedVolume = -1
                        lastHudPercent = -1
                        mode = if (!currentEnabled || start.x < edge || start.x > size.width - edge ||
                            start.y < edge || start.y > size.height - edge
                        ) -1 else 0
                        if (mode == 0) {
                            startPos = player.position
                            target = startPos
                            val left = start.x < size.width / 2f
                            startValue = if (left) {
                                brightness.gestureStart
                            } else {
                                val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1
                                (audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0) / max.toFloat()
                            }
                            mode = if (left) -11 else -12
                        }
                    },
                    onDragEnd = {
                        when (mode) {
                            1 -> {
                                val value = (startValue - total.y / size.height).coerceIn(0f, 1f)
                                brightness.set(value.coerceAtLeast(0.01f))
                            }
                            2 -> {
                                val value = (startValue - total.y / size.height).coerceIn(0f, 1f)
                                val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1
                                audio?.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max).toInt(), 0)
                            }
                            3 -> onSeekCommit(target)
                        }
                        mode = -1
                    },
                    onDragCancel = {
                        if (mode == 3) onSeekPreview(-1f)
                        lastAppliedValue = Float.NaN
                        lastAppliedVolume = -1
                        lastHudPercent = -1
                        mode = -1
                    },
                ) { change, drag ->
                    if (mode == -1) return@detectDragGestures
                    total += drag
                    if (mode == -11 || mode == -12) {
                        if (total.getDistance() < slop) return@detectDragGestures
                        mode = when {
                            abs(total.x) > abs(total.y) * 2 && currentTimeline -> 3
                            abs(total.y) > abs(total.x) * 2 -> if (mode == -11) 1 else 2
                            abs(total.x) > abs(total.y) * 2 -> -1
                            else -> return@detectDragGestures
                        }
                    }
                    change.consume()
                    when (mode) {
                        1, 2 -> {
                            val value = (startValue - total.y / size.height).coerceIn(0f, 1f)
                            val percent = (value * 100).toInt()
                            if (mode == 1) {
                                if (lastAppliedValue.isNaN() || kotlin.math.abs(value - lastAppliedValue) >= 0.005f) {
                                    brightness.set(value.coerceAtLeast(0.01f))
                                    lastAppliedValue = value
                                }
                                if (percent != lastHudPercent) {
                                    onHud(Hud(Icons.Rounded.Brightness6, "亮度 ${percent}%", value))
                                    lastHudPercent = percent
                                }
                            } else {
                                val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1
                                val volume = (value * max).toInt()
                                if (volume != lastAppliedVolume) {
                                    audio?.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                                    lastAppliedVolume = volume
                                }
                                if (percent != lastHudPercent) {
                                    onHud(Hud(if (value <= 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "音量 ${percent}%", value))
                                    lastHudPercent = percent
                                }
                            }
                        }
                        3 -> {
                            val duration = player.duration
                            val range = (duration / 4).coerceIn(90_000L, 900_000L)
                            target = (startPos + (total.x / size.width * range).toLong()).coerceIn(0L, duration)
                            onSeekPreview(target.toFloat())
                            val delta = (target - startPos) / 1000
                            onHud(
                                Hud(
                                    if (delta < 0) Icons.Rounded.FastRewind else Icons.Rounded.FastForward,
                                    "${formatClock(target)} / ${formatClock(duration)}  ${if (delta >= 0) "+" else "-"}${formatClock(abs(delta) * 1000)}",
                                    null,
                                ),
                            )
                        }
                    }
                }
            },
    )
}

@Composable
private fun HudView(hud: Hud, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(hud.icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(8.dp))
        Text(hud.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        hud.progress?.let {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { it },
                modifier = Modifier.width(110.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.24f),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

// ---------------------------------------------------------------- 状态

@Composable
private fun ConnectingHint(state: LiveUiState, player: LivePlayer, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(28.dp), color = Color.White.copy(alpha = 0.9f), strokeWidth = 2.4.dp)
        Spacer(Modifier.height(10.dp))
        val label = when {
            player.playState == VideoView.STATE_BUFFERING -> "缓冲中"
            state.lineCount > 1 -> "正在连接${state.lineTitle}"
            else -> "正在连接"
        }
        val speed = formatNetSpeed(player.tcpSpeed)
        Text(
            if (speed.isNotEmpty()) "$label · $speed" else label,
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun FatalHint(onRetry: () -> Unit, onLines: (() -> Unit)?, modifier: Modifier) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(LiveNotice.FATAL, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text("可能是源已失效或网络受限", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HintButton(Icons.Rounded.Refresh, "重试", onRetry)
            if (onLines != null) HintButton(Icons.AutoMirrored.Rounded.AltRoute, "换线路", onLines)
        }
    }
}

@Composable
private fun HintButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .border(0.5.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun NoticePill(notice: String, fullscreen: Boolean, modifier: Modifier) {
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(notice) {
        if (notice.isBlank() || notice == LiveNotice.FATAL) {
            shown = ""
            return@LaunchedEffect
        }
        shown = notice
        delay(3500)
        shown = ""
    }
    AnimatedVisibility(visible = shown.isNotEmpty(), enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Text(
            shown,
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier
                .padding(top = if (fullscreen) 72.dp else 44.dp)
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

// ---------------------------------------------------------------- 小控件

@Composable
private fun ChromeIcon(icon: ImageVector, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun TransportButton(
    icon: ImageVector,
    size: Dp,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.32f))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
private fun RailButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.32f))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = Color.White.copy(alpha = 0.75f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun rememberClock(): String {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(15_000)
        }
    }
    return remember(now) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(now) }
}

@Composable
private fun rememberBattery(): Pair<Int, Boolean> {
    val context = LocalContext.current
    var value by remember { mutableStateOf(-1 to false) }
    LaunchedEffect(Unit) {
        while (true) {
            val intent: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            value = (if (level < 0) -1 else level * 100 / scale) to
                (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
            delay(30_000)
        }
    }
    return value
}

