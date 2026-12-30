package com.github.tvbox.osc.mobile.ui.home.diy

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.adaptiveColumns
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwRuleText
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwTheme
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeKind
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeRule
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopBar
import com.github.tvbox.osc.mobile.ui.settings.settingsSearchAnchor
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.settings.settingsBorder
import com.github.tvbox.osc.mobile.ui.settings.settingsIdleFill
import com.github.tvbox.osc.mobile.ui.settings.settingsSwitchColors

private enum class LibraryFilter(val label: String) { All("全部"), Active("已启用"), Builtin("内置"), User("我的"), External("外部") }

/**
 * 主题库（DIY 一级页）：
 *  - 顶部“当前首页”卡：真实渲染的缩略图 + 主题名 + 命中规则 + 当前环境，右上总开关
 *  - 紧凑搜索 + 筛选
 *  - 主题卡网格：每张都是主题真实渲染的静态缩略图（演示数据），手机两列、平板按宽度加列
 * 筛选、搜索词、滚动位置都会记住：从子页面返回或离开 DIY 再进来都停在原处。
 */
@Composable
fun DiyLibraryPage(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onPriority: () -> Unit,
    onEdit: (String) -> Unit,
) {
    val context = LocalContext.current
    remember { ThumbQueue.pause(380); 0 }
    val themes = rememberThemes()
    val revision by RfwThemeStore.revision.collectAsState()
    val rules = remember(revision) { RfwThemeStore.rules() }
    val enabled = remember(revision) { RfwThemeStore.enabled() }
    val env = rememberDiyEnv()
    val active = remember(revision, env) { RfwThemeStore.resolve(context, env) }
    var filter by rememberSaveable { mutableStateOf(runCatching { LibraryFilter.valueOf(DiyMemory.libraryFilter) }.getOrDefault(LibraryFilter.All)) }
    var query by rememberSaveable { mutableStateOf(DiyMemory.libraryQuery) }
    val gridState = rememberLazyGridState(DiyMemory.gridIndex, DiyMemory.gridOffset)
    SideEffect {
        DiyMemory.libraryFilter = filter.name
        DiyMemory.libraryQuery = query
    }
    DisposableEffect(gridState) {
        onDispose {
            DiyMemory.gridIndex = gridState.firstVisibleItemIndex
            DiyMemory.gridOffset = gridState.firstVisibleItemScrollOffset
        }
    }
    var menu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<RfwTheme?>(null) }
    var deleting by remember { mutableStateOf<RfwTheme?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            DiyActions.import(context, DiyActions.fileName(context, uri), DiyActions.readUri(context, uri))?.let { onOpen(it.id) }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val theme = exporting
        exporting = null
        if (uri != null && theme != null) {
            DiyActions.toast(context, if (DiyActions.writeUri(context, uri, theme.source)) "已导出「${theme.name}」" else "导出失败")
        }
    }

    val ruleOf = remember(rules) { rules.associateBy { it.themeId } }
    val counts = remember(themes, rules) {
        mapOf(
            LibraryFilter.All to themes.size,
            LibraryFilter.Active to themes.count { ruleOf[it.id]?.enabled == true },
            LibraryFilter.Builtin to themes.count { it.kind == RfwThemeKind.Builtin },
            LibraryFilter.User to themes.count { it.kind == RfwThemeKind.User },
            LibraryFilter.External to themes.count { it.kind == RfwThemeKind.External },
        )
    }
    val shown = themes.filter { t ->
        val passFilter = when (filter) {
            LibraryFilter.All -> true
            LibraryFilter.Active -> ruleOf[t.id]?.enabled == true
            LibraryFilter.Builtin -> t.kind == RfwThemeKind.Builtin
            LibraryFilter.User -> t.kind == RfwThemeKind.User
            LibraryFilter.External -> t.kind == RfwThemeKind.External
        }
        passFilter && (query.isBlank() || t.name.contains(query, true) || t.description.contains(query, true) || t.tags.any { it.contains(query) })
    }

    Column(Modifier.fillMaxSize().horizontalSafePadding()) {
        SettingsTopBar("首页DIY", onBack) {
            IconButton(onClick = onPriority) { Icon(Icons.Rounded.SwapVert, "规则与优先级", tint = MaterialTheme.colorScheme.onSurface) }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.settingsSearchAnchor("新建或导入")) {
                    Icon(Icons.Rounded.Add, "新建或导入", tint = MaterialTheme.colorScheme.onSurface)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuRow("新建主题", Icons.Rounded.NoteAdd) { menu = false; creating = true }
                    MenuRow("从文件导入", Icons.Rounded.FileOpen) { menu = false; importLauncher.launch(arrayOf("*/*")) }
                    MenuRow("从剪贴板导入", Icons.Rounded.ContentPaste) {
                        menu = false
                        DiyActions.import(context, null, DiyActions.clipboardText(context))?.let { onOpen(it.id) }
                    }
                    HorizontalDivider()
                    MenuRow("重新扫描外部目录", Icons.Rounded.Refresh) {
                        menu = false
                        RfwThemeStore.refresh()
                        val dropped = RfwThemeStore.pruneOrphanRules(context)
                        DiyActions.toast(context, if (dropped > 0) "已刷新，清掉 $dropped 条失效规则" else "已刷新")
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val columns = adaptiveColumns(maxWidth - 32.dp, 320.dp, 12.dp, min = 1, max = 3)
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                    HeroCard(
                        enabled = enabled,
                        activeRule = active?.first,
                        activeTheme = active?.second,
                        envLabels = diyEnvLabels(env),
                        ruleCount = rules.count { it.enabled },
                        onToggle = { RfwThemeStore.setEnabled(it) },
                        onOpen = { active?.second?.let { t -> onOpen(t.id) } },
                        onPriority = onPriority,
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "search") {
                    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompactSearch(query, { query = it }, "搜索主题或风格，如 沉浸、无轮播")
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LibraryFilter.entries.forEach { f ->
                                val n = counts[f] ?: 0
                                if (f == LibraryFilter.External && n == 0) return@forEach
                                FilterChip(f.label, n, filter == f) { filter = f }
                            }
                        }
                    }
                }
                items(shown, key = { it.id }) { theme ->
                    ThemeCard(
                        theme = theme,
                        rule = ruleOf[theme.id],
                        live = enabled && active?.second?.id == theme.id,
                        onClick = { onOpen(theme.id) },
                        onToggle = { on ->
                            val existing = ruleOf[theme.id]
                            RfwThemeStore.upsertRule((existing ?: RfwThemeRule(theme.id)).copy(enabled = on))
                            DiyActions.toast(context, if (on) "已启用「${theme.name}」" else "已停用「${theme.name}」")
                        },
                        onEdit = { onEdit(theme.id) },
                        onDuplicate = {
                            val copy = RfwThemeStore.createUserTheme(context, theme.name + " 副本", theme.source, theme.description)
                            DiyActions.toast(context, "已复制为「${copy.name}」")
                            onOpen(copy.id)
                        },
                        onExport = { exporting = theme; exportLauncher.launch("${theme.name}.rfwtxt") },
                        onShare = { DiyActions.share(context, theme) },
                        onDelete = { deleting = theme },
                    )
                }
                if (shown.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                        SettingsEmpty(
                            icon = Icons.Rounded.Widgets,
                            title = if (query.isNotBlank()) "没有匹配的主题" else "这里还没有主题",
                            detail = if (filter == LibraryFilter.User) "新建、导入或从内置主题复制一份，就能自由修改。" else "换个关键词或筛选条件试试。",
                            action = if (filter == LibraryFilter.User) "新建主题" else null,
                            onAction = { creating = true },
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "foot") {
                    Text(
                        "主题是单个 .rfwtxt 文本文件，与 PeekPro 通用。长按卡片可快速启用或停用；也可以把文件放进 Koreplay/home_themes 后点右上角“重新扫描”。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    if (creating) {
        DiyTextDialog(
            title = "新建主题",
            initial = "",
            placeholder = "主题名称，例如：极光影院",
            secondLabel = "一句话描述（可选）",
            confirm = "创建并编辑",
            onDismiss = { creating = false },
            onConfirm = { name, desc ->
                creating = false
                val theme = RfwThemeStore.createUserTheme(context, name, DiyActions.TEMPLATE, desc)
                onEdit(theme.id)
            },
        )
    }
    deleting?.let { theme ->
        DiyConfirmDialog(
            title = "删除「${theme.name}」？",
            text = "主题文件和它的启用规则都会删除，无法恢复。",
            confirm = "删除",
            danger = true,
            onDismiss = { deleting = null },
            onConfirm = {
                RfwThemeStore.delete(context, theme.id)
                deleting = null
            },
        )
    }
}

@Composable
private fun MenuRow(text: String, icon: ImageVector, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(text, color = color) },
        leadingIcon = { Icon(icon, null, tint = color) },
        onClick = onClick,
    )
}

// ------------------------------------------------------------ 顶部卡片

@Composable
private fun HeroCard(
    enabled: Boolean,
    activeRule: RfwThemeRule?,
    activeTheme: RfwTheme?,
    envLabels: List<String>,
    ruleCount: Int,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onPriority: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val live = enabled && activeTheme != null
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer)
            .border(1.dp, settingsBorder(), shape)
            .clickable(enabled = live, onClick = onOpen)
            .padding(12.dp)
            .animateContentSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 真实渲染的当前主题；没有主题时画一块默认首页占位
        Box(
            Modifier
                .width(78.dp)
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(14.dp))
                .background(settingsIdleFill()),
            contentAlignment = Alignment.Center,
        ) {
            if (live) {
                ThemeThumb(activeTheme!!, Modifier.fillMaxSize(), viewportHeight = 711f)
            } else {
                Icon(Icons.Rounded.Widgets, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background((if (live) SettingsTint.Green else scheme.onSurfaceVariant).copy(alpha = 0.14f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        if (!enabled) "已关闭" else if (live) "正在使用" else "未命中",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (live) SettingsTint.Green else scheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    colors = settingsSwitchColors(),
                    modifier = Modifier.scale(0.78f).height(32.dp),
                )
            }
            Text(
                if (live) activeTheme!!.name else "壳子默认首页",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                when {
                    !enabled -> "打开开关后按规则为每个接口、站源选择主题"
                    activeRule != null -> RfwRuleText.summary(activeRule, RfwThemeStore::apiName, RfwThemeStore::siteName)
                    ruleCount == 0 -> "还没有启用主题，从下方挑一套开始"
                    else -> "$ruleCount 条规则都没有命中当前环境"
                },
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = if (live) settingsAccent() else scheme.onSurfaceVariant,
                fontWeight = if (live) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                envLabels.joinToString("  ·  "),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallAction("规则 $ruleCount", onPriority)
                if (live) SmallAction("主题设置", onOpen, filled = false)
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit, filled: Boolean = true) {
    val accent = settingsAccent()
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (filled) accent.copy(alpha = 0.14f) else settingsIdleFill())
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (filled) accent else MaterialTheme.colorScheme.onSurface)
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = if (filled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

// ------------------------------------------------------------ 搜索与筛选

@Composable
private fun CompactSearch(value: String, onChange: (String) -> Unit, placeholder: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(settingsIdleFill())
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 14.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = scheme.onSurface),
                cursorBrush = SolidColor(settingsAccent()),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "清除", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) scheme.onSurface else settingsIdleFill())
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = if (selected) scheme.surface else scheme.onSurface)
        Spacer(Modifier.width(5.dp))
        Text("$count", fontSize = 12.sp, color = if (selected) scheme.surface.copy(alpha = 0.7f) else scheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------ 主题卡

/**
 * 主题卡：不放实时预览（列表里十几套主题同时渲染会掉帧），只用主题自己的配色做一个色块标识，
 * 点进去的主题设置页再显示真实预览。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThemeCard(
    theme: RfwTheme,
    rule: RfwThemeRule?,
    live: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val on = rule?.enabled == true
    val lint by rememberLint(theme.source, scenarios = false)
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer)
            .border(if (live) 1.5.dp else 1.dp, if (live) accent else settingsBorder(), shape)
            .combinedClickable(onClick = onClick, onLongClick = { onToggle(!on) })
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThemeTile(theme, Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    theme.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (theme.kind != RfwThemeKind.Builtin) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        theme.kind.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(settingsIdleFill()).padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                when {
                    live -> { Spacer(Modifier.width(6.dp)); StatusTag("使用中", SettingsTint.Green) }
                    on -> { Spacer(Modifier.width(6.dp)); StatusTag("已启用", accent) }
                }
                if (lint?.ok == false) { Spacer(Modifier.width(6.dp)); StatusTag("有错误", scheme.error) }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                theme.description.ifBlank { "没有描述" },
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                if (on) RfwRuleText.summary(rule!!, RfwThemeStore::apiName, RfwThemeStore::siteName)
                else theme.tags.joinToString(" · ").ifBlank { "未启用" },
                fontSize = 11.sp,
                fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                color = if (on) accent else scheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreHoriz, "更多", tint = scheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuRow(if (on) "停用" else "启用", if (on) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility) { menu = false; onToggle(!on) }
                MenuRow(if (theme.editable) "编辑源码" else "查看源码", Icons.Rounded.Edit) { menu = false; onEdit() }
                MenuRow("复制为我的主题", Icons.Rounded.ContentCopy) { menu = false; onDuplicate() }
                MenuRow("导出为文件", Icons.Rounded.FileDownload) { menu = false; onExport() }
                MenuRow("分享源码", Icons.Rounded.Share) { menu = false; onShare() }
                if (theme.editable) {
                    HorizontalDivider()
                    MenuRow("删除", Icons.Rounded.Delete, danger = true) { menu = false; onDelete() }
                }
            }
        }
    }
}

/** 主题色块：底色 + 两个强调色的渐变斜带 + 首字，纯绘制，几十个也没有成本 */
@Composable
fun ThemeTile(theme: RfwTheme, modifier: Modifier = Modifier) {
    val palette = remember(theme.source) { com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemePalette.of(theme.source) }
    val bg = Color(palette.background.toInt())
    val a = Color(palette.accent.toInt())
    val b = Color(palette.accent2.toInt())
    val fg = Color(palette.text.toInt())
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .drawBehind {
                drawCircle(
                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(a, b)),
                    radius = size.minDimension * 0.62f,
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.92f, size.height * 0.95f),
                )
            },
        contentAlignment = Alignment.TopStart,
    ) {
        Text(
            theme.name.take(1),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(start = 9.dp, top = 5.dp),
        )
    }
}

@Composable
private fun StatusTag(text: String, color: Color) {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.13f))
            .padding(start = 6.dp, end = 7.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DiyDot(color)
        Spacer(Modifier.width(4.dp))
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}
