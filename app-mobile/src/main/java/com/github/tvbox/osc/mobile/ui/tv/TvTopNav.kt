package com.github.tvbox.osc.mobile.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** 顶部导航一项（与手机底栏同一批 tab，只是换 TV 排版）。 */
data class TvNavEntry(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
)

/**
 * TV 顶部导航：单行顶栏，左侧影视车 Logo，中间胶囊导航，右侧时钟。
 * 遥控左右移动焦点，聚焦项描边 + 放大 + 填充，确认键进入；进应用初始焦点落在当前 tab。
 */
@Composable
fun TvTopNav(
    entries: List<TvNavEntry>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val initialFocus = remember { FocusRequester() }
    var initialFocusDone by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(entries.isNotEmpty()) {
        if (!initialFocusDone && entries.isNotEmpty()) {
            // 等登录门/启动页退场、顶栏真正上屏后再抢焦点，只抢这一次。
            delay(300)
            if (runCatching { initialFocus.requestFocus() }.isSuccess) {
                initialFocusDone = true
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = TvSafe.contentHorizontal, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = "影视车",
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "影视车",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.width(20.dp))

        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(CircleShape)
                .background(scheme.surface.copy(alpha = 0.55f))
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), CircleShape)
                .horizontalScroll(rememberScrollState())
                .focusGroup()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            entries.forEach { entry ->
                val selected = entry.key == selectedKey
                val focused = entry.key == focusedKey
                val scale by animateFloatAsState(
                    targetValue = if (focused) 1.08f else 1f,
                    label = "tvNavScale",
                )
                val background = when {
                    focused -> scheme.primary
                    selected -> scheme.primary.copy(alpha = 0.18f)
                    else -> Color.Transparent
                }
                val tint = when {
                    focused -> scheme.onPrimary
                    selected -> scheme.primary
                    else -> scheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier
                        .then(if (selected) Modifier.focusRequester(initialFocus) else Modifier)
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                focusedKey = entry.key
                            } else if (focusedKey == entry.key) {
                                focusedKey = null
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(CircleShape)
                        .background(background)
                        .then(
                            if (focused) {
                                Modifier.border(2.dp, scheme.primary, CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(entry.key) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (selected || focused) entry.activeIcon else entry.icon,
                        contentDescription = entry.label,
                        tint = tint,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = entry.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint,
                    )
                }
            }
        }

        Spacer(Modifier.width(16.dp))
        TvClock()
    }
}

/** 顶栏右侧时钟（电视上常见，分钟级刷新即可）。 */
@Composable
private fun TvClock() {
    var text by remember { mutableStateOf(currentTimeText()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            text = currentTimeText()
        }
    }
    Box {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun currentTimeText(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
