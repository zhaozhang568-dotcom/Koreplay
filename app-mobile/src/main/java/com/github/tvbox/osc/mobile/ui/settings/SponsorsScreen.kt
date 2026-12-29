package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 设置 → 赞助荣誉墙：单独页面，照原版开源贡献者页样式（SettingsPage 顶栏 + 顶部荣誉卡 +
 * 分组名单行 + 金属徽章名次）。名单与官网 sponsors.json 同步；名单为空或前三名未满时虚位以待占位，有人上榜自动顶掉。
 */
private data class SponsorEntry(val name: String, val amount: String, val message: String)

private data class SponsorsData(
    val description: String = "",
    val note: String = "",
    val updatedAt: String = "",
    val entries: List<SponsorEntry> = emptyList(),
)

@Composable
fun SponsorsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "无法打开链接，请使用浏览器访问", Toast.LENGTH_SHORT).show()
        }
    }

    var data by remember { mutableStateOf<SponsorsData?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(reloadKey) {
        failed = false
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val conn = (java.net.URL("https://yingshiche.pages.dev/sponsors.json")
                    .openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = org.json.JSONObject(body)
                val arr = root.optJSONArray("entries")
                val entries = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val e = arr.optJSONObject(i) ?: continue
                            add(
                                SponsorEntry(
                                    name = e.optString("name").ifBlank { "热心朋友" },
                                    amount = e.optString("amount"),
                                    message = e.optString("message"),
                                ),
                            )
                        }
                    }
                }
                SponsorsData(
                    description = root.optString("description"),
                    note = root.optString("note"),
                    updatedAt = root.optString("updatedAt"),
                    entries = entries,
                )
            }
        }
        result.onSuccess { data = it }.onFailure { failed = true }
    }

    val entries = data?.entries.orEmpty()
    // 前三名没满时虚位以待占位（与官网一致），有人上榜自动顶掉
    val rows: List<SponsorEntry?> = entries + List((3 - entries.size).coerceAtLeast(0)) { null }
    val wide = settingsWide()

    SettingsPage(
        title = "赞助荣誉墙",
        onBack = onBack,
        actions = {
            SettingsTopAction("官网", onClick = { openUrl("https://yingshiche.pages.dev/") })
        },
        aside = {
            SponsorsHeaderCard(data = data, loading = data == null && !failed)
            if (wide) {
                SponsorsNoteGroup(data = data, failed = failed, onRetry = { reloadKey++ })
            }
        },
    ) {
        SettingsGroup("赞助者") {
            if (data == null && !failed) {
                SponsorMessageRow("正在同步赞助名单…")
            } else if (failed && data == null) {
                SponsorMessageRow("赞助名单同步失败，检查网络后点下方重试。")
            } else {
                rows.forEachIndexed { index, entry ->
                    SponsorRow(rank = index + 1, entry = entry)
                    if (index < rows.lastIndex) {
                        SettingsDivider(start = 68.dp)
                    }
                }
            }
        }
        if (!wide) {
            SponsorsNoteGroup(data = data, failed = failed, onRetry = { reloadKey++ })
        }
    }
}

@Composable
private fun sponsorsDark(): Boolean {
    val scheme = MaterialTheme.colorScheme
    return if (settingsOnWallpaper()) scheme.onSurface.luminance() > 0.5f else scheme.background.luminance() < 0.4f
}

@Composable
private fun SponsorsHeaderCard(data: SponsorsData?, loading: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val dark = sponsorsDark()
    val onWallpaper = settingsOnWallpaper()
    val gold = if (dark) Color(0xFFE6C27A) else Color(0xFFB8862D)
    val entries = data?.entries.orEmpty()
    val shown: List<SponsorEntry?> = (entries + List((3 - entries.size).coerceAtLeast(0)) { null }).take(6)
    val avatarSize = 38.dp
    val ring = 2.dp
    val step = 30.dp
    val totalWidth = avatarSize + step * (shown.size - 1)
    val ringBg = if (onWallpaper) scheme.background else scheme.surfaceContainer
    val cardShape = RoundedCornerShape(16.dp)
    val metallicBorder = Brush.verticalGradient(
        colors = listOf(
            gold.copy(alpha = if (dark) 0.34f else 0.28f),
            gold.copy(alpha = if (dark) 0.08f else 0.07f),
        ),
    )

    Spacer(Modifier.height(8.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(scheme.surfaceContainer)
            .border(
                width = if (onWallpaper) 1.dp else 0.75.dp,
                brush = if (onWallpaper) Brush.linearGradient(listOf(settingsBorder(), settingsBorder())) else metallicBorder,
                shape = cardShape,
            )
            .drawBehind {
                val center = Offset(size.width * 0.5f, 54.dp.toPx())
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            gold.copy(alpha = if (dark) 0.16f else 0.11f),
                            gold.copy(alpha = if (dark) 0.04f else 0.03f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = size.width * 0.55f,
                    ),
                    radius = size.width * 0.55f,
                    center = center,
                )
                val lineColor = gold.copy(alpha = if (dark) 0.08f else 0.09f)
                listOf(48.dp, 76.dp, 108.dp).forEach { r ->
                    drawCircle(
                        color = lineColor,
                        radius = r.toPx(),
                        center = center,
                        style = Stroke(width = 0.6.dp.toPx()),
                    )
                }
            },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 金属勋章：金环 + 爱心，和贡献者页月桂勋章同一套荣誉感
            Box(
                Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                if (dark) Color(0xFFFFF0C4) else Color(0xFFF5D88C),
                                if (dark) Color(0xFFE0B45A) else Color(0xFFC59332),
                                if (dark) Color(0xFF9C6D22) else Color(0xFF8A5D16),
                            ),
                        ),
                    )
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                if (dark) Color(0xFF262118) else Color(0xFFFFFAF0),
                                if (dark) Color(0xFF14120E) else Color(0xFFF3E7CE),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = gold,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "赞助荣誉墙",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    loading -> "正在同步赞助名单…"
                    entries.isEmpty() -> data?.note?.ifBlank { "虚位以待，等你来上榜。" } ?: "虚位以待，等你来上榜。"
                    else -> "${entries.size} 位赞助者 · 感谢每一位支持影视车的朋友"
                },
                fontSize = 12.5.sp,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .width(totalWidth)
                    .height(avatarSize),
            ) {
                shown.forEachIndexed { index, entry ->
                    Box(
                        Modifier
                            .offset(x = step * index)
                            .size(avatarSize)
                            .clip(CircleShape)
                            .background(ringBg)
                            .padding(ring)
                            .clip(CircleShape),
                    ) {
                        SponsorAvatar(entry = entry, size = avatarSize - ring * 2)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                data?.updatedAt?.takeIf { it.isNotBlank() }?.let { "名单更新于 $it" } ?: "虚位以待 · 等你来上榜",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = gold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(gold.copy(alpha = if (dark) 0.13f else 0.10f))
                    .border(0.5.dp, gold.copy(alpha = 0.28f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 2.5.dp),
            )
        }
    }
}

@Composable
private fun SponsorAvatar(entry: SponsorEntry?, size: androidx.compose.ui.unit.Dp) {
    val scheme = MaterialTheme.colorScheme
    val dark = sponsorsDark()
    val gold = if (dark) Color(0xFFE6C27A) else Color(0xFFB8862D)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (entry == null) scheme.surfaceContainerHighest
                else gold.copy(alpha = if (dark) 0.22f else 0.16f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (entry == null) {
            Text(
                "?",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
        } else {
            Text(
                entry.name.take(1),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = gold,
            )
        }
    }
}

@Composable
private fun SponsorRow(rank: Int, entry: SponsorEntry?) {
    val scheme = MaterialTheme.colorScheme
    val dark = sponsorsDark()
    val subtitle = when {
        entry == null -> "虚位以待 · 等你来上榜"
        entry.message.isNotBlank() && entry.amount.isNotBlank() -> "${entry.amount} · ${entry.message}"
        entry.message.isNotBlank() -> entry.message
        entry.amount.isNotBlank() -> entry.amount
        else -> "感谢支持影视车"
    }
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    var tvFocused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { tvFocused = it.isFocused }
            .then(if (tvMode && tvFocused) Modifier.border(2.5.dp, scheme.primary, RoundedCornerShape(12.dp)) else Modifier)
            .then(if (tvMode) Modifier.focusable() else Modifier)
            .heightIn(min = 64.dp)
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SponsorAvatar(entry = entry, size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry?.name ?: "虚位以待",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (entry == null) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        SponsorRankBadge(rank = rank, placeholder = entry == null, dark = dark)
        Spacer(Modifier.width(6.dp))
        Text(
            "#$rank",
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 26.dp),
        )
    }
}

/** 名次小徽章：前三金/银/铜金属色，其余钛银；虚位以待用空心环 */
@Composable
private fun SponsorRankBadge(rank: Int, placeholder: Boolean, dark: Boolean) {
    val (hi, mid, deep) = when (rank) {
        1 -> Triple(
            if (dark) Color(0xFFFFF0C2) else Color(0xFFF3D586),
            if (dark) Color(0xFFE0B45A) else Color(0xFFC59332),
            if (dark) Color(0xFF96681D) else Color(0xFF8C5F16),
        )
        2 -> Triple(
            if (dark) Color(0xFFF4F7FC) else Color(0xFFE2E8F2),
            if (dark) Color(0xFFBAC5D8) else Color(0xFF94A3B8),
            if (dark) Color(0xFF6B778C) else Color(0xFF64748B),
        )
        3 -> Triple(
            if (dark) Color(0xFFFFDFD2) else Color(0xFFF1C4B2),
            if (dark) Color(0xFFD99A82) else Color(0xFFC07A60),
            if (dark) Color(0xFF8F543F) else Color(0xFF8A4E38),
        )
        else -> Triple(
            if (dark) Color(0xFFDCEBFF) else Color(0xFFC8DDF8),
            if (dark) Color(0xFF93B3DB) else Color(0xFF6F93BF),
            if (dark) Color(0xFF526D91) else Color(0xFF49668A),
        )
    }
    Canvas(Modifier.size(24.dp)) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val r = size.minDimension * 0.5f
        val rim = Brush.linearGradient(listOf(hi, mid, deep), start = Offset.Zero, end = Offset(size.width, size.height))
        if (placeholder) {
            drawCircle(brush = rim, radius = r * 0.92f, center = center, style = Stroke(width = 1.6.dp.toPx()))
        } else {
            drawCircle(brush = rim, radius = r, center = center)
            drawCircle(
                brush = Brush.verticalGradient(
                    listOf(
                        if (dark) Color(0xFF282217) else Color(0xFFFFFAF0),
                        if (dark) Color(0xFF17130D) else Color(0xFFF3E6CA),
                    ),
                ),
                radius = r * 0.78f,
                center = center,
            )
            // 中央四芒星，和贡献者徽章同一徽纹
            val outer = r * 0.5f
            val inner = r * 0.15f
            val star = androidx.compose.ui.graphics.Path().apply {
                moveTo(center.x, center.y - outer)
                quadraticTo(center.x + inner * 0.55f, center.y - inner * 0.55f, center.x + outer, center.y)
                quadraticTo(center.x + inner * 0.55f, center.y + inner * 0.55f, center.x, center.y + outer)
                quadraticTo(center.x - inner * 0.55f, center.y + inner * 0.55f, center.x - outer, center.y)
                quadraticTo(center.x - inner * 0.55f, center.y - inner * 0.55f, center.x, center.y - outer)
                close()
            }
            drawPath(star, brush = rim)
        }
    }
}

@Composable
private fun SponsorMessageRow(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SponsorsNoteGroup(data: SponsorsData?, failed: Boolean, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    SettingsGroup(
        "说明",
        footer = "感谢支持，影视车会继续变得更好。",
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                data?.description?.ifBlank { null }
                    ?: "感谢每一位支持影视车的朋友。是你们的喜爱与鼓励，让影视车一步步变得更好；每一份支持，我们都记在心里。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurfaceVariant,
            )
            if (failed) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "重新同步",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}
