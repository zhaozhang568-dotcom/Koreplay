package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** 竖屏从底部操作，横屏靠右，不盖住整页。标题和关闭按钮始终可见。 */
@Composable
internal fun ReaderSheet(
    title: String,
    onDismiss: () -> Unit,
    scrollable: Boolean = true,
    header: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= 540.dp
            val shape = if (wide) RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
                else RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = onDismiss))
            val panel = if (wide) Modifier.align(Alignment.CenterEnd).statusBarsPadding().width(minOf(440.dp, maxWidth * .61f)).fillMaxHeight()
                else Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp).fillMaxWidth().heightIn(max = maxHeight * .82f)
            Surface(modifier = panel, shape = shape, color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                ))) {
                    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        header()
                        IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭", Modifier.size(21.dp)) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f))
                    if (scrollable) {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 22.dp), content = content)
                    } else content()
                }
            }
        }
    }
}

@Composable
internal fun RowScope.ReaderChoice(label: String, active: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
        .background(if (active) scheme.primary else scheme.onSurface.copy(alpha = .065f))
        .semantics { selected = active }.clickable(onClick = onClick).heightIn(min = 48.dp),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            color = if (active) scheme.onPrimary else scheme.onSurface)
    }
}
