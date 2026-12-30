package com.github.tvbox.osc.mobile.ui.danmaku

import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.github.tvbox.osc.mobile.ui.settings.settingsSearchAnchor
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.component.ColorPickerDialog
import com.github.tvbox.osc.player.danmu.DanmuStyle
import com.github.tvbox.osc.util.DanmuHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 一套可一键替换的随机色池 */
private data class PoolPreset(val name: String, val colors: IntArray)

private val PoolPresets = listOf(
    PoolPreset("柔和", DanmuStyle.DEFAULT_COLORS),
    PoolPreset("霓虹", intArrayOf(0xFFFF4D9D.toInt(), 0xFFFF8A3D.toInt(), 0xFFFFE14D.toInt(), 0xFF5CFF8F.toInt(), 0xFF3DE0FF.toInt(), 0xFF8C7BFF.toInt(), 0xFFFF5CF0.toInt())),
    PoolPreset("经典", intArrayOf(0xFFFFFFFF.toInt(), 0xFF70F3FF.toInt(), 0xFF44CEF6.toInt(), 0xFF00E079.toInt(), 0xFFBCE672.toInt(), 0xFFFFF143.toInt(), 0xFFFFA631.toInt(), 0xFFFF4E20.toInt(), 0xFFFF2D51.toInt(), 0xFFFF0097.toInt(), 0xFFB0A4E3.toInt())),
    PoolPreset("莫兰迪", intArrayOf(0xFFE3D5CA.toInt(), 0xFFD5BDAF.toInt(), 0xFFC9ADA7.toInt(), 0xFFB5C99A.toInt(), 0xFFA3C4BC.toInt(), 0xFF9FB4C7.toInt(), 0xFFB8B8D1.toInt())),
)

private const val MAX_POOL = 16
private const val MAX_GRADIENTS = 12
private const val MAX_STOPS = 4

/**
 * 弹幕外观的界面状态：读写 DanmuHelper，每次写完调用 [onChanged]（播放器里用来即时重画弹幕）。
 */
@Stable
class DanmakuStyleState(private val onChanged: () -> Unit) {
    var colorMode by mutableStateOf(DanmuStyle.current().colorMode)
        private set
    var keepCustomColor by mutableStateOf(DanmuHelper.keepCustomColor())
        private set
    var colors by mutableStateOf(DanmuHelper.getColorPool().toList())
        private set
    var gradients by mutableStateOf(DanmuHelper.getGradientPool().map { it.toList() })
        private set
    var gradientDirection by mutableStateOf(DanmuHelper.getGradientDirection())
        private set
    var font by mutableStateOf(DanmuHelper.getFont())
        private set
    var bold by mutableStateOf(DanmuHelper.isBold())
        private set
    var showBottom by mutableStateOf(DanmuHelper.isShowBottom())
        private set
    var showTop by mutableStateOf(DanmuHelper.isShowTop())
        private set
    var showScroll by mutableStateOf(DanmuHelper.isShowScroll())
        private set
    var showReverse by mutableStateOf(DanmuHelper.isShowReverse())
        private set
    var strokeStyle by mutableStateOf(DanmuHelper.getStrokeStyle())
        private set

    fun selectMode(mode: Int) {
        DanmuHelper.setRandomColor(mode == DanmuStyle.COLOR_RANDOM)
        DanmuHelper.setGradientColor(mode == DanmuStyle.COLOR_GRADIENT)
        colorMode = mode
        onChanged()
    }

    fun updateKeepCustom(value: Boolean) {
        DanmuHelper.setKeepCustomColor(value)
        keepCustomColor = value
        onChanged()
    }

    fun updateColors(next: List<Int>) {
        DanmuHelper.setColorPool(next.toIntArray())
        colors = DanmuHelper.getColorPool().toList()
        onChanged()
    }

    fun updateGradients(next: List<List<Int>>) {
        DanmuHelper.setGradientPool(next.map { it.toIntArray() }.toTypedArray())
        gradients = DanmuHelper.getGradientPool().map { it.toList() }
        onChanged()
    }

    fun updateDirection(value: Int) {
        DanmuHelper.setGradientDirection(value)
        gradientDirection = value
        onChanged()
    }

    fun updateFont(key: String) {
        DanmuHelper.setFont(key)
        font = key
        onChanged()
    }

    fun updateShowBottom(value: Boolean) {
        DanmuHelper.setShowBottom(value)
        showBottom = value
        onChanged()
    }

    fun updateShowTop(value: Boolean) {
        DanmuHelper.setShowTop(value)
        showTop = value
        onChanged()
    }

    fun updateShowScroll(value: Boolean) {
        DanmuHelper.setShowScroll(value)
        showScroll = value
        onChanged()
    }

    fun updateShowReverse(value: Boolean) {
        DanmuHelper.setShowReverse(value)
        showReverse = value
        onChanged()
    }

    fun updateBold(value: Boolean) {
        DanmuHelper.setBold(value)
        bold = value
        onChanged()
    }

    fun updateStrokeStyle(value: Int) {
        DanmuHelper.setStrokeStyle(value)
        strokeStyle = value
        onChanged()
    }

    fun reset() {
        DanmuHelper.resetStyle()
        colorMode = DanmuStyle.COLOR_ORIGINAL
        keepCustomColor = false
        colors = DanmuHelper.getColorPool().toList()
        gradients = DanmuHelper.getGradientPool().map { it.toList() }
        gradientDirection = DanmuStyle.GRADIENT_HORIZONTAL
        font = DanmuStyle.FONT_DEFAULT
        bold = false
        showBottom = true
        showTop = true
        showScroll = true
        showReverse = true
        strokeStyle = DanmuStyle.STROKE_OUTLINE
        onChanged()
    }
}

@Composable
fun rememberDanmakuStyleState(onChanged: () -> Unit = {}): DanmakuStyleState =
    remember { DanmakuStyleState(onChanged) }

fun colorModeLabel(mode: Int): String = when (mode) {
    DanmuStyle.COLOR_RANDOM -> "随机色"
    DanmuStyle.COLOR_GRADIENT -> "渐变色"
    else -> "原色"
}

/** 原色 / 随机色 / 渐变色 三选一 */
@Composable
fun DanmakuColorModeRow(state: DanmakuStyleState, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(DanmuStyle.COLOR_ORIGINAL, DanmuStyle.COLOR_RANDOM, DanmuStyle.COLOR_GRADIENT).forEach { mode ->
            ModeCell(
                label = colorModeLabel(mode),
                selected = state.colorMode == mode,
                swatch = when (mode) {
                    DanmuStyle.COLOR_RANDOM -> Brush.sweepGradient(state.colors.take(6).map { Color(it) } + Color(state.colors.first()))
                    DanmuStyle.COLOR_GRADIENT -> Brush.linearGradient(state.gradients.first().map { Color(it) }.let { if (it.size < 2) it + it else it })
                    else -> Brush.linearGradient(listOf(Color.White, Color.White))
                },
                modifier = Modifier.weight(1f),
            ) {
                if (state.colorMode != mode) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                state.selectMode(mode)
            }
        }
    }
}

@Composable
private fun ModeCell(label: String, selected: Boolean, swatch: Brush, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = com.github.tvbox.osc.mobile.ui.settings.settingsAccent()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else com.github.tvbox.osc.mobile.ui.settings.settingsIdleFill())
            .border(1.dp, if (selected) accent.copy(alpha = 0.6f) else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(swatch)
                .border(0.8.dp, Color.Black.copy(alpha = 0.25f), CircleShape),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 实时预览：深色画面上按当前配色/字体/描边画几条示例弹幕，
 * 配色规则与播放器一致（同一套种子 → 同一条弹幕颜色不变）。
 */
@Composable
fun DanmakuStylePreview(state: DanmakuStyleState, stroke: Float = DanmuHelper.getStroke().toFloat(), modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val typeface = remember(state.font, state.bold) {
        DanmuStyle.loadTypeface(state.font, state.bold) ?: Typeface.DEFAULT
    }
    val samples = remember {
        listOf(
            Triple("前方高能预警！！！", 0xFFFFFFFF.toInt(), 0.04f),
            Triple("这段配乐太好听了", 0xFFFFFFFF.toInt(), 0.42f),
            Triple("UP 主更新辛苦了", 0xFFFE0302.toInt(), 0.16f),
            Triple("哈哈哈哈哈哈", 0xFFFFFFFF.toInt(), 0.56f),
            Triple("名场面打卡 ✓", 0xFFFFFFFF.toInt(), 0.1f),
            Triple("弹幕护体", 0xFF00CD00.toInt(), 0.62f),
        )
    }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(124.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B3A55), Color(0xFF1A1F2B), Color(0xFF3B2B3F)))),
    ) {
        val canvas = drawContext.canvas.nativeCanvas
        val textSize = with(density) { 16.sp.toPx() }
        val lineHeight = textSize * 1.55f
        paint.typeface = typeface
        paint.textSize = textSize
        samples.forEachIndexed { index, (text, original, xFraction) ->
            val x = size.width * xFraction
            val y = lineHeight * (index / 2 + 1) - (lineHeight - textSize) / 2 + 4f
            val width = paint.measureText(text)
            val seed = DanmuStyle.seedOf(index, text)
            val recolor = state.recolors(original)
            val fill: Int
            var gradient: IntArray? = null
            when {
                !recolor -> fill = original
                state.colorMode == DanmuStyle.COLOR_GRADIENT -> {
                    gradient = state.gradients[seed % state.gradients.size].toIntArray()
                    fill = gradient.mixColor()
                }
                else -> fill = state.colors[seed % state.colors.size]
            }
            val outline = if (DanmuStyle.isLight(fill)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            if (stroke > 0 && state.strokeStyle == DanmuStyle.STROKE_OUTLINE) {
                paint.shader = null
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = stroke * density.density * 0.75f
                paint.color = outline
                canvas.drawText(text, x, y, paint)
            }
            paint.style = Paint.Style.FILL
            if (stroke > 0 && state.strokeStyle == DanmuStyle.STROKE_SHADOW) {
                paint.setShadowLayer(stroke + 1.5f, 0f, 0f, outline)
            } else {
                paint.clearShadowLayer()
            }
            paint.color = if (gradient != null) android.graphics.Color.WHITE else fill
            paint.shader = gradient?.let {
                val stops = if (it.size >= 2) it else intArrayOf(it[0], it[0])
                if (state.gradientDirection == DanmuStyle.GRADIENT_VERTICAL) {
                    android.graphics.LinearGradient(x, y + paint.ascent(), x, y + paint.descent(), stops, null, android.graphics.Shader.TileMode.CLAMP)
                } else {
                    android.graphics.LinearGradient(x, y, x + width, y, stops, null, android.graphics.Shader.TileMode.CLAMP)
                }
            }
            canvas.drawText(text, x, y, paint)
            paint.shader = null
        }
        paint.clearShadowLayer()
    }
}

private fun DanmakuStyleState.recolors(original: Int): Boolean {
    if (colorMode == DanmuStyle.COLOR_ORIGINAL) return false
    return !keepCustomColor || (original and 0xFFFFFF) == 0xFFFFFF
}

private fun IntArray.mixColor(): Int {
    var r = 0; var g = 0; var b = 0
    forEach { r += android.graphics.Color.red(it); g += android.graphics.Color.green(it); b += android.graphics.Color.blue(it) }
    val n = size.coerceAtLeast(1)
    return android.graphics.Color.rgb(r / n, g / n, b / n)
}

/**
 * 完整的弹幕外观编辑器：配色模式、色池、渐变池、渐变方向、字体（含导入）、粗体、描边样式。
 * 设置页和播放器弹幕面板共用。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DanmakuStyleEditor(state: DanmakuStyleState, modifier: Modifier = Modifier, showReset: Boolean = true, autoFocusSelectedFont: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val accent = com.github.tvbox.osc.mobile.ui.settings.settingsAccent()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importedFonts by DanmakuFontStore.imported.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { DanmakuFontStore.refresh(context) }

    // 编辑目标：色池第 n 个（-1 = 新增）
    var editColorIndex by remember { mutableStateOf<Int?>(null) }
    // 编辑目标：渐变第 n 组（-1 = 新增）
    var editGradientIndex by remember { mutableStateOf<Int?>(null) }
    var deleteFont by remember { mutableStateOf<DanmakuFont?>(null) }
    // TV 设置页打开时焦点稳定落在当前选中的字体项，不在字体与输入框之间跳
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val selectedFontFocus = remember { FocusRequester() }
    var selectedFontFocused by remember { mutableStateOf(false) }
    LaunchedEffect(isTv, autoFocusSelectedFont) {
        if (!isTv || !autoFocusSelectedFont) return@LaunchedEffect
        repeat(8) {
            if (selectedFontFocused) return@LaunchedEffect
            runCatching { selectedFontFocus.requestFocus() }
            delay(200)
        }
    }

    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                when (val result = DanmakuFontStore.importFont(context, uri)) {
                    is DanmakuFontStore.ImportResult.Ok -> {
                        state.updateFont(result.font.key)
                        Toast.makeText(context, "已导入并应用「${result.font.name}」", Toast.LENGTH_SHORT).show()
                    }
                    is DanmakuFontStore.ImportResult.Failed ->
                        Toast.makeText(context, result.reason, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(modifier.fillMaxWidth()) {
        DanmakuStylePreview(state)
        Spacer(Modifier.height(14.dp))

        EditorTitle("配色")
        DanmakuColorModeRow(state)
        Spacer(Modifier.height(4.dp))
        SwitchLine(
            title = "保留彩色弹幕",
            subtitle = "只给白色弹幕换色，发送者自己选的颜色保持不变",
            checked = state.keepCustomColor,
            enabled = state.colorMode != DanmuStyle.COLOR_ORIGINAL,
            onChange = state::updateKeepCustom,
        )

        EditorTitle("随机色池", hint = "点击修改，长按删除")
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.colors.forEachIndexed { index, argb ->
                PoolSwatch(
                    brush = Brush.linearGradient(listOf(Color(argb), Color(argb))),
                    onClick = { editColorIndex = index },
                    onLongClick = {
                        if (state.colors.size > 1) state.updateColors(state.colors.filterIndexed { i, _ -> i != index })
                        else Toast.makeText(context, "至少保留一个颜色", Toast.LENGTH_SHORT).show()
                    },
                )
            }
            if (state.colors.size < MAX_POOL) AddSwatch { editColorIndex = -1 }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("预设", fontSize = 12.sp, color = scheme.onSurfaceVariant)
            PoolPresets.forEach { preset ->
                SmallChip(preset.name, selected = state.colors == preset.colors.toList()) {
                    state.updateColors(preset.colors.toList())
                }
            }
        }

        EditorTitle("渐变色池", hint = "点击编辑，长按删除；每条弹幕从池中取一组")
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.gradients.forEachIndexed { index, stops ->
                GradientChip(
                    stops = stops,
                    onClick = { editGradientIndex = index },
                    onLongClick = {
                        if (state.gradients.size > 1) state.updateGradients(state.gradients.filterIndexed { i, _ -> i != index })
                        else Toast.makeText(context, "至少保留一组渐变", Toast.LENGTH_SHORT).show()
                    },
                )
            }
            if (state.gradients.size < MAX_GRADIENTS) {
                Box(
                    Modifier
                        .width(64.dp)
                        .height(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(8.dp))
                        .clickable { editGradientIndex = -1 },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, "添加渐变", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("方向", fontSize = 12.sp, color = scheme.onSurfaceVariant)
            SmallChip("左 → 右", state.gradientDirection == DanmuStyle.GRADIENT_HORIZONTAL) {
                state.updateDirection(DanmuStyle.GRADIENT_HORIZONTAL)
            }
            SmallChip("上 → 下", state.gradientDirection == DanmuStyle.GRADIENT_VERTICAL) {
                state.updateDirection(DanmuStyle.GRADIENT_VERTICAL)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { state.updateGradients(emptyList()) }) {
                Text("恢复默认", fontSize = 12.sp, color = accent)
            }
        }

        EditorTitle("字体")
        (DanmakuFontStore.builtIn + importedFonts).forEach { font ->
            FontRow(
                font = font,
                selected = state.font == font.key,
                onClick = { state.updateFont(font.key) },
                onDelete = if (font.imported) ({ deleteFont = font }) else null,
                focusRequester = if (autoFocusSelectedFont && state.font == font.key) selectedFontFocus else null,
                onFocusChanged = if (autoFocusSelectedFont && state.font == font.key) {
                    { focused: Boolean -> selectedFontFocused = focused }
                } else null,
            )
        }
        OutlinedButton(
            onClick = { pickFont.launch(arrayOf("font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/octet-stream", "*/*")) },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        ) {
            Icon(Icons.Rounded.FileUpload, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("导入字体文件（TTF / OTF）")
        }
        SwitchLine(title = "滚动弹幕", subtitle = "关掉后屏蔽滚动弹幕（重新加载弹幕后生效）", checked = state.showScroll, onChange = state::updateShowScroll)
        SwitchLine(title = "顶部弹幕", subtitle = "关掉后屏蔽顶部固定弹幕（重新加载弹幕后生效）", checked = state.showTop, onChange = state::updateShowTop)
        SwitchLine(title = "底部弹幕", subtitle = "关掉后屏蔽底部固定弹幕（重新加载弹幕后生效）", checked = state.showBottom, onChange = state::updateShowBottom)
        SwitchLine(title = "逆向弹幕", subtitle = "关掉后屏蔽逆向弹幕（重新加载弹幕后生效）", checked = state.showReverse, onChange = state::updateShowReverse)
        SwitchLine(title = "粗体", subtitle = "部分字体自带粗细，开启后再加粗一级", checked = state.bold, onChange = state::updateBold)

        EditorTitle("描边样式")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallChip("描边", state.strokeStyle == DanmuStyle.STROKE_OUTLINE) { state.updateStrokeStyle(DanmuStyle.STROKE_OUTLINE) }
            SmallChip("柔和阴影", state.strokeStyle == DanmuStyle.STROKE_SHADOW) { state.updateStrokeStyle(DanmuStyle.STROKE_SHADOW) }
        }
        Text(
            "描边粗细在弹幕设置的「弹幕描边」滑条里调；深色弹幕会自动换成白色描边",
            fontSize = 11.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(12.dp))
        // 设置页把「恢复默认」放在顶栏，这里只在播放器面板里显示
        if (showReset) {
            TextButton(onClick = { state.reset() }, modifier = Modifier.align(Alignment.End)) {
                Text("恢复默认外观", color = scheme.primary)
            }
        }
    }

    editColorIndex?.let { index ->
        ColorPickerDialog(
            initial = state.colors.getOrNull(index) ?: 0xFFFFFFFF.toInt(),
            title = if (index < 0) "添加颜色" else "修改颜色",
            onDismiss = { editColorIndex = null },
            onConfirm = { argb ->
                editColorIndex = null
                state.updateColors(
                    if (index < 0) state.colors + argb
                    else state.colors.mapIndexed { i, c -> if (i == index) argb else c },
                )
            },
            preview = { color -> DanmakuColorSample(color) },
        )
    }

    editGradientIndex?.let { index ->
        GradientEditorDialog(
            initial = state.gradients.getOrNull(index) ?: listOf(0xFFFFD3A5.toInt(), 0xFFFD6585.toInt()),
            isNew = index < 0,
            onDismiss = { editGradientIndex = null },
            onSave = { stops ->
                editGradientIndex = null
                state.updateGradients(
                    if (index < 0) state.gradients + listOf(stops)
                    else state.gradients.mapIndexed { i, g -> if (i == index) stops else g },
                )
            },
            onDelete = if (index >= 0 && state.gradients.size > 1) ({
                editGradientIndex = null
                state.updateGradients(state.gradients.filterIndexed { i, _ -> i != index })
            }) else null,
        )
    }

    deleteFont?.let { font ->
        com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { deleteFont = null },
            containerColor = scheme.surface,
            title = { Text("删除字体", color = scheme.onSurface) },
            text = { Text("删除「${font.name}」？正在使用时会改回系统默认字体。", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    DanmakuFontStore.delete(context, font)
                    if (state.font == font.key) state.updateFont(DanmuStyle.FONT_DEFAULT)
                    deleteFont = null
                }) { Text("删除", color = scheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteFont = null }) { Text("取消") } },
        )
        }
    }
}

/** 取色时预览这个颜色当弹幕的样子 */
@Composable
private fun DanmakuColorSample(color: Color) {
    val outline = if (color.luminance() > 0.45f) Color.Black else Color.White
    Spacer(Modifier.height(12.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1F2430))
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "这是一条弹幕",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(outline, blurRadius = 4f),
            ),
        )
    }
}

/** 编辑一组 2~4 个颜色的渐变 */
@Composable
private fun GradientEditorDialog(
    initial: List<Int>,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (List<Int>) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    var stops by remember { mutableStateOf(initial.take(MAX_STOPS).ifEmpty { listOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()) }) }
    var editing by remember { mutableStateOf<Int?>(null) }

    com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = scheme.surface,
            title = { Text(if (isNew) "添加渐变" else "编辑渐变", color = scheme.onSurface) },
            text = {
                Column {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1F2430)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "渐变弹幕预览",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            style = androidx.compose.ui.text.TextStyle(brush = Brush.horizontalGradient(stops.map { Color(it) })),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("颜色（点击修改）", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        stops.forEachIndexed { index, argb ->
                            Box {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(1.dp, scheme.outlineVariant, CircleShape)
                                        .clickable { editing = index },
                                )
                                if (stops.size > 2) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(scheme.surface)
                                            .border(1.dp, scheme.outlineVariant, CircleShape)
                                            .clickable { stops = stops.filterIndexed { i, _ -> i != index } },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Close, "移除", tint = scheme.onSurfaceVariant, modifier = Modifier.size(10.dp))
                                    }
                                }
                            }
                        }
                        if (stops.size < MAX_STOPS) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, scheme.outlineVariant, CircleShape)
                                    .clickable { stops = stops + stops.last() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Add, "添加颜色", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { stops = stops.reversed() }) {
                        Text("反转顺序", fontSize = 12.sp, color = scheme.primary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSave(stops) }) { Text("保存", color = scheme.primary) }
            },
            dismissButton = {
                Row {
                    if (onDelete != null) TextButton(onClick = onDelete) { Text("删除", color = scheme.error) }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            },
        )
    }

    editing?.let { index ->
        ColorPickerDialog(
            initial = stops[index],
            title = "渐变第 ${index + 1} 色",
            onDismiss = { editing = null },
            onConfirm = { argb ->
                stops = stops.mapIndexed { i, c -> if (i == index) argb else c }
                editing = null
            },
            preview = { color -> DanmakuColorSample(color) },
        )
    }
}

@Composable
private fun EditorTitle(text: String, hint: String? = null) {
    val scheme = MaterialTheme.colorScheme
    Spacer(Modifier.height(14.dp))
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface,
        modifier = Modifier.settingsSearchAnchor(text))
    if (hint != null) Text(hint, fontSize = 11.sp, color = scheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun SwitchLine(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .settingsSearchAnchor(title)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.4f))
            Text(subtitle, fontSize = 11.sp, color = scheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f))
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = com.github.tvbox.osc.mobile.ui.settings.settingsSwitchColors(),
        )
    }
}

@Composable
private fun SmallChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = com.github.tvbox.osc.mobile.ui.settings.settingsAccent()
    Text(
        label,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        color = if (selected) accent else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent.copy(alpha = 0.12f) else Color.Transparent)
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.5f) else scheme.outlineVariant.copy(alpha = 0.6f),
                RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PoolSwatch(brush: Brush, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(brush)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    )
}

@Composable
private fun AddSwatch(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .border(1.dp, scheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Add, "添加颜色", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GradientChip(stops: List<Int>, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        Modifier
            .width(64.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Brush.horizontalGradient(stops.map { Color(it) }))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    )
}

@Composable
private fun FontRow(font: DanmakuFont, selected: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)?, focusRequester: FocusRequester? = null, onFocusChanged: ((Boolean) -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val accent = com.github.tvbox.osc.mobile.ui.settings.settingsAccent()
    val family = remember(font.key) {
        DanmakuFontStore.preview(font)?.let { FontFamily(it) } ?: FontFamily.Default
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.10f) else Color.Transparent)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (onFocusChanged != null) Modifier.onFocusChanged { onFocusChanged(it.isFocused) } else Modifier)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                font.name,
                fontSize = 12.sp,
                color = if (selected) accent else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "弹幕字体 Aa 123 前方高能",
                fontSize = 16.sp,
                fontFamily = family,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(18.dp))
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, "删除字体", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        } else {
            Spacer(Modifier.width(10.dp))
        }
    }
}

/** 设置页入口副标题 */
fun danmakuStyleSubtitle(): String {
    val style = DanmuStyle.current()
    return "${colorModeLabel(style.colorMode)} · ${DanmakuFontStore.nameOf(style.font)}"
}
