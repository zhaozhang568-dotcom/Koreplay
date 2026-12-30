package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.github.tvbox.osc.mobile.ui.settings.settingsSearchAnchor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 播放器控件的小面板组件。
 * ProMenuPopover：贴着触发按钮的最小弹出菜单（倍速/画面/切换播放器这类单项选择），深色 0xF014171B、圆角 18，一行一项，宽度适应内容。
 * ProSettingRow/ProSettingSlider：弹幕设置面板的开关行和滑条行。
 */

/** 菜单选中蓝 */
internal val ProSelectedBlue = Color(0xFF8EC5FF)

/**
 * 最小弹出菜单：不占满屏、不带遮罩，点空白处关闭，采用深色、圆角 18。
 * 横屏全屏屏高只有 360dp：菜单限高可滚动，选项多且屏够宽时排两列，避免一列竖条顶出屏幕。
 */
@Composable
internal fun ProMenuPopover(
    alignment: Alignment,
    offsetY: Dp,
    items: List<ProOption>,
    onDismiss: () -> Unit,
    visible: Boolean = true,
) {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val screenH = configuration.screenHeightDp.dp
    val screenW = configuration.screenWidthDp.dp
    // 菜单底边留 offsetY 的空间，顶上再留 24dp，超出的部分内部滚动
    val maxMenuH = (screenH - 140.dp).coerceAtLeast(160.dp)
    val twoColumns = items.size > 5 && screenW >= 420.dp

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = MutableInteractionSource(),
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = com.github.tvbox.osc.mobile.ui.anim.AppMotion.scrimEnter(),
            exit = com.github.tvbox.osc.mobile.ui.anim.AppMotion.scrimExit(),
            modifier = Modifier.align(alignment),
        ) {
        val cinema = PlaybackPrefs.iosPanels()
        Column(
            Modifier
                .offset(y = offsetY)
                .padding(horizontal = 12.dp)
                .widthIn(min = if (cinema) 180.dp else 148.dp, max = 260.dp)
                .heightIn(max = maxMenuH)
                .clip(RoundedCornerShape(if (cinema) 14.dp else 18.dp))
                .background(if (cinema) Color(0xF21C1C1E) else Color(0xF014171B))
                .then(if (cinema) Modifier.border(0.5.dp, Color(0x26FFFFFF), RoundedCornerShape(14.dp)) else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (cinema) 0.dp else 6.dp),
        ) {
            if (twoColumns) {
                items.chunked(2).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth()) {
                        rowItems.forEach { item ->
                            ProMenuCell(item, modifier = Modifier.weight(1f))
                        }
                        repeat(2 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else {
                items.forEachIndexed { index, item ->
                    // 影院样式：iOS 菜单行间细分隔线
                    if (cinema && index > 0) {
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0x1FFFFFFF)))
                    }
                    ProMenuCell(item)
                }
            }
        }
        }
    }
}

@Composable
private fun ProMenuCell(item: ProOption, modifier: Modifier = Modifier) {
    val cinema = PlaybackPrefs.iosPanels()
    val selectedColor = if (cinema) Color.White else ProSelectedBlue
    Row(
        modifier
            .fillMaxWidth()
            .clickable { item.onClick() }
            .padding(
                start = 14.dp,
                end = 12.dp,
                top = if (cinema) 12.dp else 9.dp,
                bottom = if (cinema) 12.dp else 9.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item.icon?.let { icon ->
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (item.selected) selectedColor else Color(0xC2FFFFFF),
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = item.title,
            color = if (item.selected) selectedColor else Color.White,
            fontSize = if (cinema) 15.sp else 13.sp,
            fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (item.selected) {
            Spacer(Modifier.width(6.dp))
            Icon(
                if (cinema) Icons.Rounded.Check else Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = selectedColor,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 菜单项：icon 可空（倍速/画面这类纯文字选项不配图标） */
internal data class ProOption(
    val title: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
)

/** 设置面板里的开关行 */
@Composable
internal fun ProSwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
        val palette = com.github.tvbox.osc.mobile.ui.modern.modernPalette()
        Row(Modifier.fillMaxWidth().height(50.dp).settingsSearchAnchor(title), verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, color = palette.label, fontSize = 16.sp, modifier = Modifier.weight(1f))
            com.github.tvbox.osc.mobile.ui.modern.ModernSwitch(checked = checked, onCheckedChange = onChange)
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .settingsSearchAnchor(title)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

/**
 * 设置面板里的滑条行：标签（含当前值）+ 重置，下面是粗轨道滑条。
 * trackHeight 10、滑块半径 6。
 * 拖动全程连续无档位吸附，onChange 实时预览，onCommit 松手/点按才提交。
 */
@Composable
internal fun ProSettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onReset: () -> Unit,
    onChange: (Float) -> Unit,
    onCommit: (Float) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val modern = com.github.tvbox.osc.mobile.ui.theme.isModernUi()
    val palette = com.github.tvbox.osc.mobile.ui.modern.modernPalette()
    val modernTrack = palette.fillStrong
    val modernAccent = palette.accent
    Column(Modifier.fillMaxWidth().settingsSearchAnchor(label).padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (modern) {
                // 现代：标题在左、当前值在右（次要色），「重置」是小胶囊
                Text(label, color = palette.label, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text(valueLabel, color = palette.secondary, fontSize = 14.sp, modifier = Modifier.padding(end = 10.dp))
                Text(
                    "重置",
                    color = palette.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.accentSoft)
                        .clickable(onClick = onReset)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            } else {
                Text(
                    text = "$label $valueLabel",
                    color = scheme.onSurface,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onReset,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text("重置", color = scheme.primary, fontSize = 12.sp)
                }
            }
        }
        val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        Canvas(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 6.dp)
                .height(36.dp)
                .testTag("proSettingSliderTrack")
                .pointerInput(range) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var latest = value
                        var dragging = false
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            // 面板滚动已经接管这次手势，滑条让路
                            if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                            if (!change.pressed) {
                                val moved = (change.position - down.position).getDistance()
                                if (dragging) {
                                    onCommit(latest)
                                } else if (moved <= slop) {
                                    latest = fractionToValue(change.position.x / size.width, range)
                                    onChange(latest)
                                    onCommit(latest)
                                }
                                return@awaitEachGesture
                            }
                            if (!dragging) {
                                val dx = abs(change.position.x - down.position.x)
                                val dy = abs(change.position.y - down.position.y)
                                // 只有横向领先才归滑条，竖直方向留给滚动
                                if (dx <= slop || dx <= dy) continue
                                dragging = true
                            }
                            change.consume()
                            latest = fractionToValue(change.position.x / size.width, range)
                            onChange(latest)
                        }
                        if (dragging) onCommit(latest)
                    }
                },
        ) {
            val centerY = size.height / 2f
            if (modern) {
                // iOS 滑条：4 的细轨 + 带投影的白色圆钮
                val track = 4.dp.toPx()
                val knob = 12.dp.toPx()
                val x = (size.width * fraction).coerceIn(knob, size.width - knob)
                drawLine(modernTrack, Offset(0f, centerY), Offset(size.width, centerY), track, StrokeCap.Round)
                drawLine(modernAccent, Offset(0f, centerY), Offset(x, centerY), track, StrokeCap.Round)
                drawCircle(Color.Black.copy(alpha = 0.14f), knob + 1.dp.toPx(), Offset(x, centerY + 1.5.dp.toPx()))
                drawCircle(Color.White, knob, Offset(x, centerY))
                return@Canvas
            }
            val track = 10.dp.toPx()
            val radius = 6.dp.toPx()
            drawLine(
                color = scheme.inverseOnSurface,
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = track,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = scheme.primary,
                start = Offset(0f, centerY),
                end = Offset(size.width * fraction, centerY),
                strokeWidth = track,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = scheme.primary,
                radius = radius,
                center = Offset((size.width * fraction).coerceIn(radius, size.width - radius), centerY),
            )
        }
    }
}

private fun fractionToValue(fraction: Float, range: ClosedFloatingPointRange<Float>): Float {
    val f = fraction.coerceIn(0f, 1f)
    return range.start + f * (range.endInclusive - range.start)
}
