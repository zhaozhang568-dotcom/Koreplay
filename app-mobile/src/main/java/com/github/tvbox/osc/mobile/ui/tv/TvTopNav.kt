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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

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

/** 顶栏右侧时钟 + 日期星期 + 天气（不抢焦点，天气拉不到就只显示日期星期）。 */
@Composable
private fun TvClock() {
    var text by remember { mutableStateOf(currentTimeText()) }
    var dateText by remember { mutableStateOf(currentDateText()) }
    var weatherText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            text = currentTimeText()
            dateText = currentDateText()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            fetchWeatherText()?.let { weatherText = it }
            delay(30 * 60_000L)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = dateText,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        weatherText?.let { weather ->
            Spacer(Modifier.width(10.dp))
            Text(
                text = weather,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun currentTimeText(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun currentDateText(): String {
    val calendar = Calendar.getInstance()
    val weekdays = listOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")
    val weekday = weekdays[(calendar.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
    return "${calendar.get(Calendar.MONTH) + 1}月${calendar.get(Calendar.DAY_OF_MONTH)}日 $weekday"
}

/** IP 定位城市 + 免费天气接口，无需定位权限；任何一步失败都返回 null 静默不显示。 */
private suspend fun fetchWeatherText(): String? = withContext(Dispatchers.IO) {
    runCatching {
        val locate = httpGetJson("https://ipapi.co/json/") ?: return@runCatching null
        val city = locate.optString("city").trim()
        val latitude = locate.optDouble("latitude", Double.NaN)
        val longitude = locate.optDouble("longitude", Double.NaN)
        if (latitude.isNaN() || longitude.isNaN()) return@runCatching null
        val forecast = httpGetJson(
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,weather_code",
        ) ?: return@runCatching null
        val current = forecast.optJSONObject("current") ?: return@runCatching null
        val temperature = current.optDouble("temperature_2m", Double.NaN)
        if (temperature.isNaN()) return@runCatching null
        val condition = weatherConditionText(current.optInt("weather_code", -1))
        val parts = listOf(city, condition, "${temperature.toInt()}°C").filter { it.isNotEmpty() }
        parts.joinToString(" ").ifEmpty { null }
    }.getOrNull()
}

private fun httpGetJson(url: String): JSONObject? {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 5_000
        readTimeout = 5_000
        setRequestProperty("User-Agent", "Mozilla/5.0")
    }
    return try {
        if (connection.responseCode !in 200..299) return null
        JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}

private fun weatherConditionText(code: Int): String = when (code) {
    0 -> "晴"
    1, 2 -> "多云"
    3 -> "阴"
    45, 48 -> "雾"
    51, 53, 55, 56, 57 -> "毛毛雨"
    61, 63, 65, 66, 67, 80, 81, 82 -> "雨"
    71, 73, 75, 77, 85, 86 -> "雪"
    95, 96, 99 -> "雷阵雨"
    else -> ""
}
