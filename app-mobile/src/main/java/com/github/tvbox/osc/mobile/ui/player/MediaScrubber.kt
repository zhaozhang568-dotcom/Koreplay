package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** 拖动时只显示预览，松手才跳转。播放时钟和滚动回调不会抢走滑块。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaScrubber(
    value: Float,
    label: String,
    color: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onPreview: (Float?) -> Unit,
    onCommit: (Float) -> Unit,
) {
    var pending by remember { mutableStateOf<Float?>(null) }
    val source = remember { MutableInteractionSource() }
    val dragging by source.collectIsDraggedAsState()
    val fraction = pending ?: value.coerceIn(0f, 1f)
    Slider(
        value = fraction,
        enabled = enabled,
        onValueChange = { pending = it; onPreview(it) },
        onValueChangeFinished = {
            pending?.let(onCommit)
            pending = null
            onPreview(null)
        },
        interactionSource = source,
        modifier = modifier.semantics { contentDescription = label },
        thumb = {
            Box(Modifier.size(18.dp).padding(if (dragging) 0.dp else 3.dp)
                .background(if (enabled) color else Color.Transparent, CircleShape))
        },
        track = {
            Box(Modifier.fillMaxWidth().height(if (dragging) 6.dp else 4.dp)
                .clip(CircleShape).background(color.copy(alpha = .2f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(color, CircleShape))
            }
        },
    )
}
