package com.github.tvbox.osc.mobile.ui.ai

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/** AI 吉祥物：圆头小机器人，纯 Canvas 画，浮动+眨眼+偶尔挥手。 */
@Composable
fun AiMascot(modifier: Modifier = Modifier, waving: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "mascot")
    val bob by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "bob",
    )
    val blinkPhase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3200), RepeatMode.Restart), label = "blink",
    )
    val wavePhase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "wave",
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val lift = (bob - 0.5f) * h * 0.06f
        val headR = w * 0.34f
        val headCy = h * 0.46f + lift
        // 天线
        drawLine(Color(0xFF9AA0A6), Offset(cx, headCy - headR), Offset(cx, headCy - headR - h * 0.14f), strokeWidth = w * 0.045f, cap = StrokeCap.Round)
        drawCircle(Color(0xFFE53935), radius = w * 0.07f, center = Offset(cx, headCy - headR - h * 0.16f))
        // 耳朵
        drawCircle(Color(0xFFCFD8DC), radius = w * 0.09f, center = Offset(cx - headR, headCy))
        drawCircle(Color(0xFFCFD8DC), radius = w * 0.09f, center = Offset(cx + headR, headCy))
        // 头
        drawCircle(Color.White, radius = headR, center = Offset(cx, headCy))
        drawCircle(Color(0xFFE0E0E0), radius = headR, center = Offset(cx, headCy), style = Stroke(width = w * 0.02f))
        // 眼睛（眨眼时压扁）
        val blinking = blinkPhase > 0.94f
        val eyeRy = if (blinking) headR * 0.05f else headR * 0.20f
        val eyeY = headCy - headR * 0.08f
        listOf(cx - headR * 0.38f, cx + headR * 0.38f).forEach { ex ->
            drawOval(Color(0xFF212121), topLeft = Offset(ex - headR * 0.13f, eyeY - eyeRy), size = Size(headR * 0.26f, eyeRy * 2f))
            if (!blinking) drawCircle(Color.White, radius = headR * 0.05f, center = Offset(ex + headR * 0.05f, eyeY - eyeRy * 0.4f))
        }
        // 腮红 + 嘴
        drawCircle(Color(0xFFFFCDD2), radius = headR * 0.16f, center = Offset(cx - headR * 0.62f, headCy + headR * 0.32f))
        drawCircle(Color(0xFFFFCDD2), radius = headR * 0.16f, center = Offset(cx + headR * 0.62f, headCy + headR * 0.32f))
        drawArc(
            color = Color(0xFF424242), startAngle = 20f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(cx - headR * 0.28f, headCy + headR * 0.05f),
            size = Size(headR * 0.56f, headR * 0.56f),
            style = Stroke(width = w * 0.035f, cap = StrokeCap.Round),
        )
        // 红围巾
        drawArc(
            color = Color(0xFFE53935), startAngle = 15f, sweepAngle = 150f, useCenter = false,
            topLeft = Offset(cx - headR * 0.95f, headCy + headR * 0.35f),
            size = Size(headR * 1.9f, headR * 1.1f),
            style = Stroke(width = h * 0.09f, cap = StrokeCap.Round),
        )
        drawLine(
            Color(0xFFC62828), Offset(cx + headR * 0.55f, headCy + headR * 0.95f),
            Offset(cx + headR * 0.75f, headCy + headR * 1.45f), strokeWidth = h * 0.08f, cap = StrokeCap.Round,
        )
        // 手：挥手时右手抬起摆动，平时垂下
        val waveSwing = if (waving) sin(wavePhase * Math.PI.toFloat()) * headR * 0.5f else 0f
        val rightHand = if (waving) {
            Offset(cx + headR * 1.25f + waveSwing * 0.4f, headCy - headR * 0.55f - waveSwing * 0.3f)
        } else {
            Offset(cx + headR * 1.15f, headCy + headR * 0.85f)
        }
        drawLine(Color(0xFFB0BEC5), Offset(cx + headR * 0.85f, headCy + headR * 0.45f), rightHand, strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        drawCircle(Color.White, radius = w * 0.075f, center = rightHand)
        val leftHand = Offset(cx - headR * 1.15f, headCy + headR * 0.85f)
        drawLine(Color(0xFFB0BEC5), Offset(cx - headR * 0.85f, headCy + headR * 0.45f), leftHand, strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        drawCircle(Color.White, radius = w * 0.075f, center = leftHand)
    }
}

private const val KEY_COMPANION = "ai_companion_on"

fun companionEnabled(): Boolean = Hawk.get<Boolean>(KEY_COMPANION, false) ?: false

/**
 * AI 陪看浮层：开关入口在右下；开启先大个儿打招呼约1.5秒，缩成可拖小球；
 * 点小球弹底部半屏聊天（浮层，关掉详情原样）。上下文只给片名/集/已播分钟。
 */
@Composable
fun AiCompanionOverlay(
    title: String,
    episodeName: String,
    positionMinutes: () -> Int,
    modifier: Modifier = Modifier,
) {
    var enabled by remember { mutableStateOf(companionEnabled()) }
    var greeting by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(greeting) {
        if (greeting) {
            delay(1500)
            greeting = false
        }
    }

    Box(modifier.fillMaxSize()) {
        if (!enabled) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp)
                    .clickable {
                        enabled = true
                        Hawk.put(KEY_COMPANION, true)
                        greeting = true
                    },
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AiMascot(Modifier.size(28.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("AI 陪看", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        } else if (greeting) {
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AiMascot(Modifier.size(150.dp), waving = true)
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
                    Text(
                        "我来陪你看《$title》啦，不剧透哦",
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        fontSize = 14.sp,
                    )
                }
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
                    .clickable { panelOpen = true },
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
                modifier = Modifier.align(Alignment.BottomCenter),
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
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val messages = remember(title) {
        mutableStateListOf(
            CompanionMsg("assistant", "陪你看《$title》${if (episodeName.isNotBlank()) " $episodeName" else ""}，想问剧情直接问，我只讲你看到的地方，不剧透。"),
        )
    }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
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

    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = scheme.surface,
        shadowElevation = 12.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AiMascot(Modifier.size(36.dp), waving = busy)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI 陪看", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "$title ${episodeName} · 已看约 ${positionMinutes()} 分钟",
                        fontSize = 12.sp, color = scheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onTurnOff) { Text("关闭陪看", fontSize = 13.sp) }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "收起")
                }
            }
            Row(Modifier.padding(vertical = 6.dp)) {
                listOf("这集讲了啥", "前面剧情回顾", "这人是谁").forEach { q ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceVariant,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clickable { ask(q) },
                    ) {
                        Text(q, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp)
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 280.dp),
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
                                .background(if (isUser) scheme.primary else scheme.surfaceVariant)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                msg.text,
                                color = if (isUser) scheme.onPrimary else scheme.onSurfaceVariant,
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
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("想想你看到哪了…", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("问剧情，不剧透") },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                )
                IconButton(onClick = { ask(input) }, enabled = !busy && input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
