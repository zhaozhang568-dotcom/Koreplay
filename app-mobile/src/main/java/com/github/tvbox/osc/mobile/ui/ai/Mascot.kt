package com.github.tvbox.osc.mobile.ui.ai

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.AiAssistant
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

/** AI 吉祥物：生成图抠图，浮动+挥手摆动。 */
@Composable
fun AiMascot(modifier: Modifier = Modifier, waving: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "mascot")
    val bob by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "bob",
    )
    val sway by transition.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (waving) 420 else 1800), RepeatMode.Reverse), label = "sway",
    )
    androidx.compose.foundation.Image(
        bitmap = MascotImage.bitmap,
        contentDescription = "AI吉祥物",
        modifier = modifier
            .offset { IntOffset(0, ((bob - 0.5f) * 8).roundToInt()) }
            .rotate(sway * if (waving) 7f else 2.5f),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    )
}

@Composable
fun MascotSignImage(modifier: Modifier = Modifier) {
    // 代码画气泡举牌：机器人用干净抠图，气泡和字用代码，不带背景、不失真
    Box(modifier) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 10.dp,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 6.dp),
        ) {
            Text(
                "陪你看",
                color = Color(0xFF333333),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        AiMascot(
            Modifier.align(Alignment.BottomEnd).fillMaxSize(0.82f),
            waving = true,
        )
    }
}

private const val KEY_COMPANION = "ai_companion_on"

fun companionEnabled(): Boolean = Hawk.get<Boolean>(KEY_COMPANION, false) ?: false

fun setCompanionEnabled(on: Boolean) { Hawk.put(KEY_COMPANION, on) }

/**
 * AI 陪看浮层：开关入口在右下；开启先大个儿打招呼约1.5秒，缩成可拖小球；
 * 点小球弹底部半屏聊天（浮层，关掉详情原样）。上下文只给片名/集/已播分钟。
 */
private var greetedThisProcess = false

@Composable
fun AiCompanionOverlay(
    title: String,
    episodeName: String,
    positionMinutes: () -> Int,
    fullscreen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var enabled by remember { mutableStateOf(companionEnabled()) }
    var greeting by remember { mutableStateOf(false) }
    var openAfterGreeting by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var minimized by remember { mutableStateOf(false) }
    val companionMessages = remember(title) { mutableStateListOf(CompanionMsg("assistant", "陪你看《$title》${if (episodeName.isNotBlank()) " $episodeName" else ""}，想问剧情直接问，我只讲你看到的地方，不剧透。")) }

    LaunchedEffect(greeting) {
        if (greeting) {
            delay(1400)
            greeting = false
            if (openAfterGreeting) { panelOpen = true; openAfterGreeting = false }
        }
    }

    Box(modifier.fillMaxSize()) {
        if (!enabled) {
            // 默认关：播放页不放入口，开关在设置页
        } else if (greeting) {
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MascotSignImage(Modifier.size(220.dp))
            }
        } else if (!panelOpen) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp)
                    .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
                    .size(56.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            dragX += drag.x
                            dragY += drag.y
                        }
                    }
                    .clickable { if (!greetedThisProcess) { greetedThisProcess = true; greeting = true; openAfterGreeting = true } else panelOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                AiMascot(Modifier.size(48.dp))
            }
        }

        if (enabled && panelOpen) {
            CompanionPanel(
                title = title,
                episodeName = episodeName,
                positionMinutes = positionMinutes,
                onClose = { panelOpen = false },
                onTurnOff = {
                    panelOpen = false
                    enabled = false
                    Hawk.put(KEY_COMPANION, false)
                },
                fullscreen = fullscreen,
                minimized = minimized,
                messages = companionMessages,
                onMinimize = { panelOpen = false },
                modifier = if (fullscreen) Modifier.align(Alignment.CenterEnd) else Modifier.align(Alignment.BottomCenter).padding(bottom = if (minimized) 310.dp else 110.dp),
            )
        }
    }
}

private data class CompanionMsg(val role: String, val text: String)

@Composable
private fun CompanionPanel(
    title: String,
    episodeName: String,
    positionMinutes: () -> Int,
    onClose: () -> Unit,
    onTurnOff: () -> Unit,
    fullscreen: Boolean = false,
    minimized: Boolean = false,
    messages: androidx.compose.runtime.snapshots.SnapshotStateList<CompanionMsg>,
    onMinimize: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var liveMinutes by remember { mutableIntStateOf(positionMinutes()) }
    LaunchedEffect(Unit) {
        while (true) { liveMinutes = positionMinutes(); delay(1000) }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty() || busy) return
        input = ""
        messages.add(CompanionMsg("user", q))
        busy = true
        val history = messages.map { it.role to it.text }
        scope.launch {
            try {
                val reply = AiAssistant.companionChat(
                    title = title,
                    episodeName = episodeName,
                    watchedMinutes = positionMinutes(),
                    history = history,
                )
                messages.add(CompanionMsg("assistant", reply))
            } catch (e: Exception) {
                messages.add(CompanionMsg("assistant", e.message ?: "AI 出错了，稍后再试"))
            } finally {
                busy = false
            }
        }
    }

    var panelDragY by remember { mutableFloatStateOf(0f) }
    var panelScale by remember { mutableFloatStateOf(1f) }
    var panelPanX by remember { mutableFloatStateOf(0f) }
    var panelPanY by remember { mutableFloatStateOf(0f) }
    var panelWidthDp by remember { mutableFloatStateOf(0f) }
    var panelHeightDp by remember { mutableFloatStateOf(460f) }
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    if (minimized) {
        Box(modifier.then(if (fullscreen) Modifier.width(10.dp).height(160.dp) else Modifier.fillMaxWidth().height(6.dp).padding(horizontal = 8.dp))
            .clip(RoundedCornerShape(5.dp)).background(Color(0xFF1A73E8)).clickable { onMinimize() })
        return
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        shadowElevation = 12.dp,
        modifier = modifier
            .then(when { fullscreen -> Modifier.fillMaxWidth(0.34f).fillMaxHeight(); panelWidthDp > 0f -> Modifier.width(panelWidthDp.dp); else -> Modifier.fillMaxWidth() })
            .padding(horizontal = if (fullscreen) 0.dp else 8.dp)
            .offset { IntOffset(panelPanX.roundToInt(), (panelDragY + panelPanY).roundToInt()) }
            .then(if (fullscreen) Modifier else Modifier.graphicsLayer { scaleX = panelScale; scaleY = panelScale }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f) panelScale = (panelScale * zoom).coerceIn(0.55f, 1f)
                        if (panelScale != 1f) { panelPanX += pan.x; panelPanY += pan.y }
                    }
                }
                .heightIn(min=360.dp, max=420.dp)),
    ) {
        Box {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).clickable(indication=null, interactionSource=remember{androidx.compose.foundation.interaction.MutableInteractionSource()}){keyboard?.hide();focusManager.clearFocus()}) {
            Box(
                Modifier.fillMaxWidth().height(28.dp)
                    .clickable{keyboard?.hide();focusManager.clearFocus()},
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 44.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFCCCCCC)))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onMinimize) { Text("—", fontSize = 18.sp, color = Color(0xFF222222)) }
                AiMascot(Modifier.size(36.dp), waving = busy)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI 陪看", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF222222))
                    Text(
                        "$title ${episodeName} · 已看约 $liveMinutes 分钟",
                        fontSize = 12.sp, color = Color(0xFF666666),
                    )
                }
                TextButton(onClick = onTurnOff) { Text("关闭陪看", fontSize = 12.sp) }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.padding(vertical = 2.dp)) {
                listOf("这集讲了啥", "前面剧情回顾", "这人是谁").forEach { q ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFFF0F0F3),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clickable { ask(q) },
                    ) {
                        Text(q, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp, color = Color(0xFF333333))
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fullscreen) Modifier.weight(1f) else Modifier.heightIn(min = 80.dp, max = 220.dp)),
            ) {
                items(messages) { msg ->
                    val isUser = msg.role == "user"
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isUser) scheme.primary else Color(0xFFF0F0F3))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                msg.text,
                                color = if (isUser) scheme.onPrimary else Color(0xFF333333),
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
                if (busy) {
                    item {
                        Row(
                            Modifier.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF1A73E8))
                            Spacer(Modifier.width(8.dp))
                            Text("想想你看到哪了…", fontSize = 13.sp, color = Color(0xFF666666))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    placeholder = { Text("问剧情，不剧透", color = Color(0xFF999999)) },
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedTextColor = Color(0xFF222222), unfocusedTextColor = Color(0xFF222222), cursorColor = Color(0xFF222222)),
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                )
                IconButton(onClick = { ask(input) }, enabled = !busy && input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送", tint = Color(0xFF1A73E8))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // 四边拖拽伸缩：上下改高、左右改宽
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(14.dp).pointerInput(Unit){ detectDragGestures{ c,d-> c.consume(); panelHeightDp=(panelHeightDp-d.y/density.density).coerceIn(260f,460f) } })
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(14.dp).pointerInput(Unit){ detectDragGestures{ c,d-> c.consume(); panelHeightDp=(panelHeightDp+d.y/density.density).coerceIn(260f,460f) } })
        Box(Modifier.align(Alignment.CenterStart).width(14.dp).height(120.dp).pointerInput(Unit){ detectDragGestures{ c,d-> c.consume(); val cur=if(panelWidthDp>0f)panelWidthDp else 360f; panelWidthDp=(cur-d.x/density.density).coerceIn(240f,400f) } })
        Box(Modifier.align(Alignment.CenterEnd).width(14.dp).height(120.dp).pointerInput(Unit){ detectDragGestures{ c,d-> c.consume(); val cur=if(panelWidthDp>0f)panelWidthDp else 360f; panelWidthDp=(cur+d.x/density.density).coerceIn(240f,400f) } })
        }
    }
}
