package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.cache.CacheCategory
import com.github.tvbox.osc.mobile.cache.CacheCenter
import com.github.tvbox.osc.mobile.cache.CacheKind
import com.github.tvbox.osc.mobile.cache.CachePrefs
import com.github.tvbox.osc.mobile.cache.CacheReport
import com.github.tvbox.osc.mobile.cache.CacheStats
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/*
 * 存储与缓存：一屏看清缓存占了多少、各自是什么、清了会怎样，以及缓存到底帮了多少忙。
 *
 * 两套布局，同一套组件：
 * - 竖屏（手机、竖放平板）：单列。概览卡（环形图 + 图例 + 设备存储 + 一键清理）→ 缓存效果 → 分类明细 → 缓存策略。
 * - 宽屏（平板横放、折叠屏展开、手机横放 ≥720dp）：左右分栏、各自滚动。
 *   左栏是固定的「存储概览」控制台，右栏是指标卡、两列分类卡片和并排的策略面板。
 */

private class KindLook(val title: String, val detail: String, val icon: ImageVector, val color: Color, val consequence: String)

private fun lookOf(kind: CacheKind): KindLook = when (kind) {
    CacheKind.Image -> KindLook("图片", "海报、剧照、头像和站源图标", Icons.Rounded.Image, Color(0xFF14B8A6),
        "图片会在下次显示时重新下载。")
    CacheKind.Tmdb -> KindLook("TMDB 资料", "匹配过的简介、横图、演员和分集", Icons.Rounded.Movie, Color(0xFF0EA5E9),
        "横图、简介和演员信息需要重新联网获取。")
    CacheKind.Home -> KindLook("首页快照", "冷启动先显示的分类和列表", Icons.Rounded.Bolt, Color(0xFF8B5CF6),
        "下次冷启动要等接口返回才显示首页。")
    CacheKind.Spider -> KindLook("爬虫包", "jar / py / js 源脚本", Icons.Rounded.Extension, Color(0xFFF59E0B),
        "源脚本会重新下载，首页随后重新加载。")
    CacheKind.Network -> KindLook("网络请求", "接口响应和内置网页缓存", Icons.Rounded.Public, Color(0xFF6366F1),
        "接口和网页需要重新请求，可能稍慢一次。")
    CacheKind.Temp -> KindLook("临时文件", "字幕、主题缩略图、下载与备份残留", Icons.Rounded.Folder, Color(0xFF94A3B8),
        "主题缩略图会重新生成，其余都是可以放心删的残留。")
    CacheKind.NodeData -> KindLook("Node 接口数据", "接口自己保存的配置，在接口配置里按接口清理", Icons.Rounded.Storage, Color(0xFF22C55E), "")
    CacheKind.Wallpaper -> KindLook("壁纸", "正在用和历史壁纸，在壁纸设置里管理", Icons.Rounded.Wallpaper, Color(0xFFEC4899), "")
}

/** 宽屏内容最大宽度：超宽屏（大平板、外接显示器）不再无限拉开，两栏居中 */
private val WideMaxWidth = 1320.dp

/** 页面要用到的一次扫描结果 */
private class CacheUi(
    val report: CacheReport?,
    val stats: CacheStats.Totals?,
    val matchCount: Int?,
    /** 正在跑的清理：smart / custom / 某个类别名 */
    val busy: String?,
)

@Composable
fun CacheManageScreen(onBack: () -> Unit, onSpiderCleared: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<CacheReport?>(null) }
    var stats by remember { mutableStateOf<CacheStats.Totals?>(null) }
    var matchCount by remember { mutableStateOf<Int?>(null) }
    /** 正在跑的清理：smart / custom / 某个类别名 */
    var busy by remember { mutableStateOf<String?>(null) }
    var confirmKind by remember { mutableStateOf<CacheKind?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }

    suspend fun rescan() {
        report = CacheCenter.scan(context)
        stats = withContext(Dispatchers.IO) { CacheStats.snapshot() }
        matchCount = withContext(Dispatchers.IO) { runCatching { TmdbStore.allSavedMatches().size }.getOrNull() }
    }
    LaunchedEffect(Unit) { rescan() }

    fun runClean(label: String, block: suspend () -> Pair<Long, Boolean>) {
        if (busy != null) return
        busy = label
        scope.launch {
            val (freed, reload) = runCatching { block() }.getOrDefault(0L to false)
            withContext(Dispatchers.IO) {
                CachePrefs.lastCleanAt = System.currentTimeMillis()
                CachePrefs.lastCleanBytes = freed
            }
            rescan()
            busy = null
            Toast.makeText(
                context,
                if (freed > 0) "已释放 ${formatBytes(freed)}" else "已经很干净了",
                Toast.LENGTH_SHORT,
            ).show()
            if (reload) onSpiderCleared()
        }
    }

    val ui = CacheUi(report, stats, matchCount, busy)
    val onSmart: () -> Unit = { runClean("smart") { CacheCenter.smartClean(context) to false } }
    val onCustom: () -> Unit = { pickerOpen = true }
    val onClear: (CacheKind) -> Unit = { confirmKind = it }

    val layout = windowLayout()
    // 横屏且够宽（平板横放、折叠屏展开、手机横放）或者本身就很宽（大平板竖放）时走左右分栏
    val wide = layout.widthDp >= 720 && (layout.landscape || layout.widthDp >= 840)

    Column(Modifier.fillMaxSize().horizontalSafePadding()) {
        Box(Modifier.readableWidth(if (wide) WideMaxWidth else 4000.dp)) {
            SettingsTopBar(
                title = "存储与缓存",
                onBack = onBack,
                actions = {
                    SettingsTopIcon(Icons.Rounded.Refresh, "重新扫描") {
                        if (busy == null) scope.launch { report = null; rescan() }
                    }
                },
            )
        }
        if (wide) {
            WideBody(ui, shortHeight = layout.shortHeight, onSmart = onSmart, onCustom = onCustom, onClear = onClear)
        } else {
            CompactBody(ui, onSmart = onSmart, onCustom = onCustom, onClear = onClear)
        }
    }

    confirmKind?.let { kind ->
        val look = lookOf(kind)
        val size = report?.of(kind)?.bytes ?: 0L
        var withMatches by remember(kind) { mutableStateOf(false) }
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { confirmKind = null },
                containerColor = scheme.surface,
                icon = { SettingsIconTile(look.icon, look.color, 40.dp) },
                title = { Text("清理${look.title}？", color = scheme.onSurface) },
                text = {
                    Column {
                        Text("将释放 ${formatBytes(size)}。${look.consequence}", color = scheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 20.sp)
                        if (kind == CacheKind.Tmdb && (matchCount ?: 0) > 0) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(scheme.onSurface.copy(alpha = 0.05f))
                                    .clickable { withMatches = !withMatches }
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = withMatches, onCheckedChange = { withMatches = it })
                                Column(Modifier.weight(1f)) {
                                    Text("同时清除匹配记录", fontSize = 14.sp, color = scheme.onSurface)
                                    Text("${matchCount} 部影片要重新刮削", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmKind = null
                        val matches = withMatches
                        runClean(kind.name) {
                            CacheCenter.clear(context, setOf(kind), includeMatches = matches).let { it.freed to it.reloadHome }
                        }
                    }) { Text("清理", color = scheme.error) }
                },
                dismissButton = { TextButton(onClick = { confirmKind = null }) { Text("取消") } },
            )
        }
    }

    if (pickerOpen) {
        val candidates = report?.categories.orEmpty().filter { !it.kind.protected && it.bytes > 0 }
        // 默认勾选不需要重新下载就能恢复的；爬虫包清了首页要重载，让用户自己决定
        var picked by remember { mutableStateOf(candidates.map { it.kind }.filter { it != CacheKind.Spider && it != CacheKind.Home }.toSet()) }
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            val total = candidates.filter { it.kind in picked }.sumOf { it.bytes }
            AlertDialog(
                onDismissRequest = { pickerOpen = false },
                containerColor = scheme.surface,
                title = { Text("自选清理", color = scheme.onSurface) },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        if (candidates.isEmpty()) {
                            Text("没有可以清理的缓存。", color = scheme.onSurfaceVariant)
                        }
                        candidates.forEach { category ->
                            val look = lookOf(category.kind)
                            val checked = category.kind in picked
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { picked = if (checked) picked - category.kind else picked + category.kind }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { picked = if (it) picked + category.kind else picked - category.kind },
                                    colors = CheckboxDefaults.colors(checkedColor = look.color),
                                )
                                Box(Modifier.size(8.dp).clip(CircleShape).background(look.color))
                                Spacer(Modifier.width(10.dp))
                                Text(look.title, fontSize = 15.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
                                Text(formatBytes(category.bytes), fontSize = 13.sp, color = scheme.onSurfaceVariant)
                            }
                        }
                        AnimatedVisibility(CacheKind.Spider in picked, enter = fadeIn(), exit = fadeOut()) {
                            Text(
                                "爬虫包清理后会重新下载，首页随后重新加载。",
                                fontSize = 12.sp,
                                color = scheme.error,
                                modifier = Modifier.padding(start = 12.dp, top = 8.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = picked.isNotEmpty(),
                        onClick = {
                            pickerOpen = false
                            val kinds = picked
                            runClean("custom") { CacheCenter.clear(context, kinds).let { it.freed to it.reloadHome } }
                        },
                    ) { Text(if (picked.isEmpty()) "清理" else "清理 ${formatBytes(total)}", color = scheme.error) }
                },
                dismissButton = { TextButton(onClick = { pickerOpen = false }) { Text("取消") } },
            )
        }
    }
}

// ---------------------------------------------------------------- 布局

/** 竖屏：单列，宽度上限沿用设置页的 720dp 阅读宽度 */
@Composable
private fun CompactBody(ui: CacheUi, onSmart: () -> Unit, onCustom: () -> Unit, onClear: (CacheKind) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .readableWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    ) {
        OverviewHero(ui, wide = false, shortHeight = false, onSmart = onSmart, onCustom = onCustom)

        SectionHeader("缓存效果", "缓存帮你省下的等待和流量")
        MetricTiles(ui, compact = true)

        SectionHeader("分类明细", categoryMeta(ui.report))
        CategoryList(ui, onClear)

        SectionHeader("缓存策略", "保留多久、最多占多大")
        StrategyPanel(ui.report, twoColumns = false)

        CacheFootnote()
    }
}

/**
 * 宽屏：左栏「存储概览」控制台，右栏明细；两栏各自滚动，左栏的清理按钮始终在手边。
 * 右栏够宽时分类排两列卡片、策略并排两块。
 */
@Composable
private fun WideBody(
    ui: CacheUi,
    shortHeight: Boolean,
    onSmart: () -> Unit,
    onCustom: () -> Unit,
    onClear: (CacheKind) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().readableWidth(WideMaxWidth)) {
        val hPad = if (maxWidth >= 960.dp) 28.dp else 16.dp
        val gap = if (maxWidth >= 960.dp) 24.dp else 16.dp
        val side = (maxWidth * 0.34f).coerceIn(320.dp, 420.dp)
        val main = maxWidth - side - gap - hPad * 2
        Row(
            Modifier.fillMaxSize().padding(horizontal = hPad),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            Column(
                Modifier
                    .width(side)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(top = 8.dp, bottom = 24.dp),
            ) {
                OverviewHero(ui, wide = true, shortHeight = shortHeight, onSmart = onSmart, onCustom = onCustom)
                CacheFootnote()
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
            ) {
                SectionHeader("缓存效果", "缓存帮你省下的等待和流量", first = true)
                MetricTiles(ui, compact = false)

                SectionHeader("分类明细", categoryMeta(ui.report))
                CategoryGrid(ui, columns = if (main >= 560.dp) 2 else 1, onClear = onClear)

                SectionHeader("缓存策略", "保留多久、最多占多大")
                StrategyPanel(ui.report, twoColumns = main >= 640.dp)
            }
        }
    }
}

/** 分区标题：比设置页的灰色小标题更醒目，右侧带一句说明 */
@Composable
private fun SectionHeader(title: String, meta: String? = null, first: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = if (first) 8.dp else 28.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
        )
        if (meta != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                meta,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(bottom = 2.dp),
            )
        }
    }
}

private fun categoryMeta(report: CacheReport?): String = when (report) {
    null -> "正在扫描…"
    else -> "${report.categories.count { it.bytes > 0 }} 类有内容 · 共 ${formatBytes(report.total)}"
}

@Composable
private fun CacheFootnote() {
    SettingsFootnote(
        "缓存只存在这台设备上。TMDB 资料按保鲜期自动更新，首页快照每次加载完都会刷新；" +
            "接口数据和壁纸属于你的内容，不会被一键清理带走。",
    )
}

// ---------------------------------------------------------------- 概览

@Composable
private fun OverviewHero(
    ui: CacheUi,
    wide: Boolean,
    shortHeight: Boolean,
    onSmart: () -> Unit,
    onCustom: () -> Unit,
) {
    val accent = settingsAccent()
    val report = ui.report
    // 壁纸上强调色就是文字色，光晕压淡一些，不然整块发灰
    val glow = if (settingsOnWallpaper()) 0.06f else 0.14f
    SettingsSurface {
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        Brush.verticalGradient(
                            listOf(accent.copy(alpha = glow), Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.55f,
                        ),
                    )
                    drawRect(
                        Brush.radialGradient(
                            listOf(accent.copy(alpha = glow), Color.Transparent),
                            center = Offset(size.width, 0f),
                            radius = size.width * 0.9f,
                        ),
                    )
                }
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            HeroHeader(report)
            Spacer(Modifier.height(if (wide) 20.dp else 16.dp))
            if (wide) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    StorageDonut(
                        report,
                        diameter = if (shortHeight) 156.dp else 204.dp,
                        stroke = if (shortHeight) 14.dp else 18.dp,
                        numberSize = if (shortHeight) 30.sp else 38.sp,
                    )
                }
                Spacer(Modifier.height(22.dp))
                Legend(report, columns = 2)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StorageDonut(report, diameter = 136.dp, stroke = 13.dp, numberSize = 28.sp)
                    Spacer(Modifier.width(18.dp))
                    Legend(report, columns = 1, limit = 5, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(20.dp))
            DeviceStorageBar(report)
            Spacer(Modifier.height(16.dp))
            ReclaimCallout(report)
            Spacer(Modifier.height(16.dp))
            HeroActions(report, ui.busy, onSmart, onCustom)
            Spacer(Modifier.height(12.dp))
            LastCleanLine(report)
        }
    }
}

@Composable
private fun HeroHeader(report: CacheReport?) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "存储概览",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (report == null) "正在扫描本机缓存…" else "扫描于 ${relativeTime(report.scannedAt)}",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        StatusPill(report)
    }
}

/** 右上角状态：扫描中 / 可释放多少 / 状态良好 */
@Composable
private fun StatusPill(report: CacheReport?) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val label: String
    val color: Color
    when {
        report == null -> { label = "扫描中"; color = scheme.onSurfaceVariant }
        report.reclaimable > 0 -> { label = "可释放 ${formatBytes(report.reclaimable)}"; color = accent }
        else -> { label = "状态良好"; color = SettingsTint.Green }
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (report == null) {
            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = color)
        } else {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        }
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

/** 环形占用图：按类别分段、段间留缝，扫描完从 12 点方向顺时针展开；中间是总量 */
@Composable
private fun StorageDonut(report: CacheReport?, diameter: Dp, stroke: Dp, numberSize: TextUnit) {
    val scheme = MaterialTheme.colorScheme
    val track = scheme.onSurface.copy(alpha = 0.07f)
    val reveal by animateFloatAsState(
        targetValue = if (report == null) 0f else 1f,
        animationSpec = tween(1100, easing = FastOutSlowInEasing),
        label = "donutReveal",
    )
    val segments = remember(report) {
        report?.categories?.filter { it.bytes > 0 }?.sortedByDescending { it.bytes }.orEmpty()
    }
    val total = report?.total?.coerceAtLeast(1L) ?: 1L
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val topLeft = Offset(s / 2, s / 2)
            val arcSize = Size(size.width - s, size.height - s)
            drawArc(
                color = track,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(s),
            )
            val gap = if (segments.size > 1) 2.4f else 0f
            val usable = 360f - gap * segments.size
            val limit = -90f + 360f * reveal
            var start = -90f
            segments.forEach { category ->
                val sweep = (category.bytes.toFloat() / total * usable).coerceAtLeast(0.8f)
                val end = minOf(start + sweep, limit)
                if (end > start) {
                    val base = lookOf(category.kind).color
                    drawArc(
                        color = if (category.kind.protected) base.copy(alpha = 0.45f) else base,
                        startAngle = start,
                        sweepAngle = end - start,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(s, cap = StrokeCap.Butt),
                    )
                }
                start += sweep + gap
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("缓存占用", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            AnimatedBytes(report?.total, numberSize, scheme.onSurface, scheme.onSurfaceVariant)
            Text(
                if (report == null) " " else "${segments.size} 类",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** 大号数字：数值滚动过去，单位跟着换 */
@Composable
private fun AnimatedBytes(bytes: Long?, numberSize: TextUnit, color: Color, unitColor: Color) {
    val animated by animateFloatAsState(
        targetValue = (bytes ?: 0L).toFloat(),
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "cacheTotal",
    )
    val (number, unit) = splitBytes(animated.toLong())
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            if (bytes == null) "——" else number,
            fontSize = numberSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-1).sp,
            color = color,
            maxLines = 1,
            style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            unit,
            fontSize = numberSize * 0.42f,
            fontWeight = FontWeight.SemiBold,
            color = unitColor,
            maxLines = 1,
            modifier = Modifier.padding(bottom = (numberSize.value * 0.2f).dp),
        )
    }
}

private class LegendEntry(val title: String, val color: Color, val bytes: Long)

/** 图例：按占用从大到小；[limit] 超出的合并成「其他」 */
@Composable
private fun Legend(report: CacheReport?, columns: Int, modifier: Modifier = Modifier, limit: Int? = null) {
    val scheme = MaterialTheme.colorScheme
    if (report == null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(if (columns == 1) 4 else 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(columns) { PulseBox(Modifier.weight(1f).height(14.dp)) }
                }
            }
        }
        return
    }
    val sorted = report.categories.filter { it.bytes > 0 }.sortedByDescending { it.bytes }
    if (sorted.isEmpty()) {
        Text("一点缓存都没有", fontSize = 12.sp, color = scheme.onSurfaceVariant, modifier = modifier)
        return
    }
    val entries = sorted.map { c ->
        val look = lookOf(c.kind)
        LegendEntry(look.title, if (c.kind.protected) look.color.copy(alpha = 0.45f) else look.color, c.bytes)
    }.let { all ->
        if (limit != null && all.size > limit) {
            all.take(limit - 1) + LegendEntry("其他", scheme.onSurfaceVariant.copy(alpha = 0.5f), all.drop(limit - 1).sumOf { it.bytes })
        } else {
            all
        }
    }
    val total = report.total
    if (columns == 1) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            entries.forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(entry.color))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        entry.title,
                        fontSize = 12.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        formatBytes(entry.bytes),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { entry ->
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(width = 4.dp, height = 26.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(entry.color),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(entry.title, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatBytes(entry.bytes)} · ${percent(entry.bytes, total)}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** 设备存储：本应用缓存在整机里占多少，放在一条细条上，一眼看出是不是它把手机撑满了 */
@Composable
private fun DeviceStorageBar(report: CacheReport?) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val deviceTotal = report?.deviceTotal ?: 0L
    val used = if (report == null) 0L else (report.deviceTotal - report.deviceFree).coerceAtLeast(0L)
    val app = (report?.total ?: 0L).coerceAtMost(used)
    val other = used - app
    val denominator = deviceTotal.coerceAtLeast(1L).toFloat()
    val appFraction by animateFloatAsState(app / denominator, tween(1000, easing = FastOutSlowInEasing), label = "deviceApp")
    val otherFraction by animateFloatAsState(other / denominator, tween(1000, easing = FastOutSlowInEasing), label = "deviceOther")
    if (report == null || deviceTotal <= 0L) return

    val track = scheme.onSurface.copy(alpha = 0.07f)
    val otherColor = scheme.onSurface.copy(alpha = 0.22f)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SdStorage, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("设备存储", fontSize = 12.sp, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(
                "剩余 ${formatBytes(report.deviceFree)} / ${formatBytes(deviceTotal)}",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            drawRect(track)
            // 缓存通常只占整机的零点几，给个最小宽度，不然看不见
            val appWidth = if (app > 0) maxOf(size.width * appFraction, 3.dp.toPx()) else 0f
            drawRect(accent, size = Size(appWidth, size.height))
            drawRect(
                otherColor,
                topLeft = Offset(appWidth + 1.dp.toPx(), 0f),
                size = Size(size.width * otherFraction, size.height),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendDot(accent, "本应用缓存 ${percent(app, deviceTotal)}")
            LegendDot(otherColor, "其他占用 ${formatBytes(other)}")
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** 可释放空间提示：智能清理会删什么、不会动什么 */
@Composable
private fun ReclaimCallout(report: CacheReport?) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val hasReclaim = report != null && report.reclaimable > 0
    val tint = if (hasReclaim) accent else SettingsTint.Green
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.onSurface.copy(alpha = 0.04f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (hasReclaim) Icons.Rounded.AutoAwesome else Icons.Rounded.Shield,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    report == null -> "正在计算可释放空间…"
                    hasReclaim -> "可安全释放 ${formatBytes(report.reclaimable)}"
                    else -> "没有过期内容需要清理"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (report == null) {
                    "只统计过期资料和残留文件"
                } else {
                    "只删过期资料和残留文件 · ${formatBytes(report.protectedBytes)} 受保护内容不受影响"
                },
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroActions(report: CacheReport?, busy: String?, onSmart: () -> Unit, onCustom: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val enabled = report != null && busy == null
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onSmart,
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.weight(1.3f).height(50.dp).settingsSearchAnchor("智能清理"),
        ) {
            if (busy == "smart") {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
            } else {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("智能清理", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        OutlinedButton(
            onClick = onCustom,
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            border = BorderStroke(1.dp, scheme.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
            modifier = Modifier.weight(1f).height(50.dp).settingsSearchAnchor("自选清理"),
        ) {
            if (busy == "custom") {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = accent)
            } else {
                Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("自选清理", fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun LastCleanLine(report: CacheReport?) {
    val lastAt = remember(report) { CachePrefs.lastCleanAt }
    val lastBytes = remember(report) { CachePrefs.lastCleanBytes }
    val auto = remember(report) { CachePrefs.autoMaintain }
    Text(
        when {
            lastAt > 0 -> "上次清理 ${relativeTime(lastAt)} · 释放 ${formatBytes(lastBytes)}"
            auto -> "已开启自动维护，每天清一次过期内容"
            else -> "还没有清理过"
        },
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

// ---------------------------------------------------------------- 缓存效果

@Composable
private fun MetricTiles(ui: CacheUi, compact: Boolean) {
    val stats = ui.stats
    val served = stats?.tmdbServed ?: 0L
    val hitRate: Float? = if (stats == null || served + stats.tmdbNetwork == 0L) null else stats.tmdbHitRate
    val instant = stats?.homeInstantMs ?: -1L
    val live = stats?.homeLiveMs ?: -1L
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
    ) {
        MetricTile(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            compact = compact,
            icon = Icons.Rounded.Speed,
            color = SettingsTint.Teal,
            title = "TMDB 命中",
            value = hitRate?.let { "${(it * 100).roundToInt()}%" } ?: "—",
            caption = if (served > 0) "少发 ${compactCount(served)} 次请求" else "用得越多越省",
            progress = hitRate,
        )
        MetricTile(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            compact = compact,
            icon = Icons.Rounded.Bolt,
            color = SettingsTint.Purple,
            title = "首页出现",
            value = when {
                stats == null -> "—"
                instant > 0 -> formatDuration(instant)
                live > 0 -> formatDuration(live)
                else -> "—"
            },
            caption = when {
                stats == null -> " "
                instant > 0 && live > 0 -> "最新内容 ${formatDuration(live)}"
                live > 0 -> "上次没有快照"
                else -> "冷启动后统计"
            },
        )
        MetricTile(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            compact = compact,
            icon = Icons.Rounded.Movie,
            color = Color(0xFF0EA5E9),
            title = "已匹配影片",
            value = ui.matchCount?.let { compactCount(it.toLong()) } ?: "—",
            caption = "TMDB 匹配记录",
        )
    }
}

/** 指标卡：竖屏窄，图标、数值、标题纵向排；宽屏图标和标题同行，数值更大 */
@Composable
private fun MetricTile(
    modifier: Modifier,
    compact: Boolean,
    icon: ImageVector,
    color: Color,
    title: String,
    value: String,
    caption: String,
    progress: Float? = null,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsSurface(modifier) {
        Column(Modifier.fillMaxWidth().padding(if (compact) 12.dp else 16.dp)) {
            if (compact) {
                SettingsIconTile(icon, color, 24.dp)
                Spacer(Modifier.height(10.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsIconTile(icon, color, 26.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(16.dp))
            }
            Text(
                value,
                fontSize = if (compact) 22.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                color = scheme.onSurface,
                maxLines = 1,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            )
            if (compact) {
                Spacer(Modifier.height(2.dp))
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (progress != null) {
                Spacer(Modifier.height(8.dp))
                ShareBar(progress, color, height = 4.dp)
            }
            Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
            Text(
                caption,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 细进度条，宽度平滑过渡 */
@Composable
private fun ShareBar(fraction: Float, color: Color, height: Dp = 6.dp) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "shareBar",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
    ) {
        if (animated > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(height / 2))
                    .background(color),
            )
        }
    }
}

// ---------------------------------------------------------------- 分类

/** 竖屏：一整块列表 */
@Composable
private fun CategoryList(ui: CacheUi, onClear: (CacheKind) -> Unit) {
    SettingsSurface {
        val current = ui.report
        if (current == null) {
            repeat(6) { index -> SkeletonRow(divider = index < 5) }
        } else {
            val rows = current.categories
            val max = rows.maxOfOrNull { it.bytes }?.coerceAtLeast(1L) ?: 1L
            rows.forEachIndexed { index, category ->
                CategoryRow(
                    category = category,
                    fraction = category.bytes.toFloat() / max,
                    share = percent(category.bytes, current.total),
                    working = ui.busy == category.kind.name,
                    enabled = ui.busy == null,
                    divider = index < rows.lastIndex,
                    onClear = { onClear(category.kind) },
                )
            }
        }
    }
}

/** 宽屏：卡片网格，同一行的卡片等高 */
@Composable
private fun CategoryGrid(ui: CacheUi, columns: Int, onClear: (CacheKind) -> Unit) {
    val gap = 12.dp
    val current = ui.report
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        if (current == null) {
            repeat(3) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(columns) { SkeletonCard(Modifier.weight(1f)) }
                }
            }
        } else {
            val total = current.total.coerceAtLeast(1L)
            current.categories.chunked(columns).forEach { chunk ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    chunk.forEach { category ->
                        CategoryCard(
                            category = category,
                            share = category.bytes.toFloat() / total,
                            shareLabel = percent(category.bytes, current.total),
                            working = ui.busy == category.kind.name,
                            enabled = ui.busy == null,
                            onClear = { onClear(category.kind) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CategoryCard(
    category: CacheCategory,
    share: Float,
    shareLabel: String,
    working: Boolean,
    enabled: Boolean,
    onClear: () -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val look = lookOf(category.kind)
    val barColor = if (category.kind.protected) look.color.copy(alpha = 0.5f) else look.color
    SettingsSurface(modifier.settingsSearchAnchor(look.title)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.alpha(if (category.kind.protected) 0.7f else 1f)) { SettingsIconTile(look.icon, look.color, 38.dp) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            look.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        CategoryBadge(category, look.color)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        look.detail,
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ClearAction(category, look, working, enabled, onClear)
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.padding(end = 10.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        formatBytes(category.bytes),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (category.bytes > 0) scheme.onSurface else scheme.onSurfaceVariant,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        shareLabel,
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    if (category.items > 0) {
                        Text(
                            "${category.items} 项",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                ShareBar(if (category.bytes > 0) share.coerceAtLeast(0.015f) else 0f, barColor)
            }
        }
    }
}

@Composable
private fun CategoryBadge(category: CacheCategory, color: Color) {
    when {
        category.kind.protected -> {
            Spacer(Modifier.width(6.dp))
            SettingsBadge("受保护", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        category.reclaimable > 0 -> {
            Spacer(Modifier.width(6.dp))
            SettingsBadge("可释放 ${formatBytes(category.reclaimable)}", color = color)
        }
    }
}

/** 行尾操作：受保护显示锁，清理中转圈，其余是删除按钮 */
@Composable
private fun ClearAction(category: CacheCategory, look: KindLook, working: Boolean, enabled: Boolean, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        when {
            category.kind.protected -> Icon(
                Icons.Rounded.Lock,
                contentDescription = "受保护",
                tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(18.dp),
            )
            working -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = look.color)
            else -> IconButton(onClick = onClear, enabled = enabled && category.bytes > 0) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "清理${look.title}",
                    tint = if (enabled && category.bytes > 0) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = 0.3f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun CategoryRow(
    category: CacheCategory,
    fraction: Float,
    share: String,
    working: Boolean,
    enabled: Boolean,
    divider: Boolean,
    onClear: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val look = lookOf(category.kind)
    Column(Modifier.fillMaxWidth().settingsSearchAnchor(look.title)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.alpha(if (category.kind.protected) 0.7f else 1f)) { SettingsIconTile(look.icon, look.color, 34.dp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        look.title,
                        fontSize = 15.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    CategoryBadge(category, look.color)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    if (category.items > 0) "${look.detail} · ${category.items} 项" else look.detail,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                ShareBar(
                    if (category.bytes > 0) fraction.coerceIn(0.02f, 1f) else 0f,
                    if (category.kind.protected) look.color.copy(alpha = 0.5f) else look.color,
                    height = 4.dp,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatBytes(category.bytes),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (category.bytes > 0) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                )
                if (category.bytes > 0) {
                    Text(share, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
            ClearAction(category, look, working, enabled, onClear)
        }
        if (divider) SettingsDivider(start = 62.dp)
    }
}

/** 扫描中的呼吸灰块 */
@Composable
private fun PulseBox(modifier: Modifier, radius: Dp = 4.dp) {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.05f,
        targetValue = 0.11f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    Box(modifier.clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = pulse)))
}

@Composable
private fun SkeletonRow(divider: Boolean) {
    Column {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            PulseBox(Modifier.size(34.dp), radius = 9.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                PulseBox(Modifier.width(88.dp).height(14.dp))
                Spacer(Modifier.height(8.dp))
                PulseBox(Modifier.fillMaxWidth(0.7f).height(10.dp))
            }
            Spacer(Modifier.width(12.dp))
            PulseBox(Modifier.width(48.dp).height(14.dp))
        }
        if (divider) SettingsDivider(start = 62.dp)
    }
}

@Composable
private fun SkeletonCard(modifier: Modifier) {
    SettingsSurface(modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulseBox(Modifier.size(38.dp), radius = 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    PulseBox(Modifier.width(96.dp).height(14.dp))
                    Spacer(Modifier.height(8.dp))
                    PulseBox(Modifier.fillMaxWidth(0.75f).height(10.dp))
                }
            }
            Spacer(Modifier.height(18.dp))
            PulseBox(Modifier.width(80.dp).height(20.dp))
            Spacer(Modifier.height(12.dp))
            PulseBox(Modifier.fillMaxWidth().height(6.dp))
        }
    }
}

// ---------------------------------------------------------------- 策略

/** 竖屏一列两块；宽屏左「加载与维护」、右「保留与上限」并排 */
@Composable
private fun StrategyPanel(report: CacheReport?, twoColumns: Boolean) {
    var homeInstant by remember { mutableStateOf(CachePrefs.homeInstant) }
    var tmdbDays by remember { mutableStateOf(CachePrefs.tmdbFreshDays) }
    var imageMb by remember { mutableStateOf(CachePrefs.imageCacheMb) }
    var autoMaintain by remember { mutableStateOf(CachePrefs.autoMaintain) }
    // 这里不能用 BoxWithConstraints 量宽度：并排时外层 Row 用了 IntrinsicSize.Min，子布局不允许 SubcomposeLayout
    val narrowChoices = twoColumns || windowLayout().widthDp < 380
    val activeImageMb = report?.imageMaxBytes?.takeIf { it > 0 }?.let { (it / (1024 * 1024)).toInt() }

    val switches: @Composable (Modifier) -> Unit = { modifier ->
        SettingsSurface(modifier) {
            SettingsSwitchRow(
                title = "首页秒开",
                subtitle = "冷启动直接显示上次的首页，接口就绪后页面不跳不闪；最新内容下拉刷新即可，没网时也能看上次的",
                icon = Icons.Rounded.Bolt,
                iconColor = SettingsTint.Purple,
                checked = homeInstant,
                onCheckedChange = { homeInstant = it; CachePrefs.homeInstant = it },
            )
            SettingsSwitchRow(
                title = "自动维护",
                subtitle = "每天一次智能清理：只删过期资料和残留文件",
                icon = Icons.Rounded.TaskAlt,
                iconColor = SettingsTint.Green,
                checked = autoMaintain,
                onCheckedChange = { autoMaintain = it; CachePrefs.autoMaintain = it },
                divider = false,
            )
        }
    }
    val limits: @Composable (Modifier) -> Unit = { modifier ->
        SettingsSurface(modifier) {
            SettingsBlock(
                title = "TMDB 资料保鲜期",
                hint = "保鲜期内直接用本地资料；过期后先显示旧的、后台悄悄更新；没网时继续用旧的。热门榜单固定 3 小时更新。",
            ) {
                SettingsChoices(
                    options = CachePrefs.tmdbDayOptions.map { it to "$it 天" },
                    selected = tmdbDays,
                    onSelect = { tmdbDays = it; CachePrefs.tmdbFreshDays = it },
                )
            }
            SettingsBlock(
                title = "图片缓存上限",
                hint = buildString {
                    append("超出后先淘汰最久没看过的图片。")
                    if (activeImageMb != null && activeImageMb != imageMb) append("重启后生效，当前仍为 ${mbLabel(activeImageMb)}。")
                },
                divider = false,
            ) {
                SettingsChoices(
                    options = CachePrefs.imageMbOptions.map { it to mbLabel(it) },
                    selected = imageMb,
                    onSelect = { imageMb = it; CachePrefs.imageCacheMb = it },
                    // 「512 MB」比「7 天」宽：宽屏并排只有半宽、或者很窄的手机上改成两行两列，不再挤成「256 …」
                    columns = if (narrowChoices) 2 else CachePrefs.imageMbOptions.size,
                )
            }
        }
    }

    if (twoColumns) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            switches(Modifier.weight(1f).fillMaxHeight())
            limits(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            switches(Modifier)
            limits(Modifier)
        }
    }
}

// ---------------------------------------------------------------- 格式

internal fun formatBytes(bytes: Long): String {
    val (number, unit) = splitBytes(bytes)
    return "$number $unit"
}

private fun splitBytes(bytes: Long): Pair<String, String> {
    if (bytes < 1024) return bytes.coerceAtLeast(0).toString() to "B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    val text = when {
        value >= 100 -> String.format(Locale.US, "%.0f", value)
        value >= 10 -> String.format(Locale.US, "%.1f", value)
        else -> String.format(Locale.US, "%.2f", value)
    }
    return text to units[index]
}

private fun percent(part: Long, total: Long): String {
    if (total <= 0) return "0%"
    val p = part * 100.0 / total
    return when {
        p >= 10 -> String.format(Locale.US, "%.0f%%", p)
        p >= 0.1 -> String.format(Locale.US, "%.1f%%", p)
        else -> "<0.1%"
    }
}

private fun mbLabel(mb: Int): String = if (mb >= 1024 && mb % 1024 == 0) "${mb / 1024} GB" else "$mb MB"

private fun formatDuration(ms: Long): String =
    if (ms < 1000) "$ms ms" else String.format(Locale.US, "%.1f s", ms / 1000.0)

private fun compactCount(n: Long): String = when {
    n >= 10_000 -> String.format(Locale.US, "%.1f万", n / 10_000.0)
    else -> n.toString()
}

private fun relativeTime(at: Long): String {
    val diff = System.currentTimeMillis() - at
    val minute = 60_000L
    return when {
        diff < minute -> "刚刚"
        diff < 60 * minute -> "${diff / minute} 分钟前"
        diff < 24 * 60 * minute -> "${diff / (60 * minute)} 小时前"
        else -> "${diff / (24 * 60 * minute)} 天前"
    }
}
