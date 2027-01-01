package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.reading.data.site.SpecialKind
import com.github.tvbox.osc.mobile.reading.data.site.SpecialSources
import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText

@Composable
fun SpecialSourceAssignments(
    sites: List<SourceBean>,
    catalog: Map<SpecialKind, List<SourceBean>>,
    onBack: () -> Unit,
) {
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    // TV 只保留短剧、听书归类，小说、漫画分类去掉（手机保留四类）
    val kinds = if (tvMode) listOf(SpecialKind.Drama, SpecialKind.Audio) else SpecialKind.entries
    var kind by rememberSaveable { mutableStateOf(SpecialKind.Drama) }
    LaunchedEffect(kinds) { if (kind !in kinds) kind = SpecialKind.Drama }
    var showAutomatic by rememberSaveable(kind) { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchLocation = LocalSettingsSearchLocation.current
    LaunchedEffect(searchLocation) {
        SpecialKind.entries.find { it.label == searchLocation?.anchor }?.let {
            kind = it
            query = ""
        }
    }
    val all = remember(sites, kind) { sites.filter(kind::eligible) }
    val selected = remember(catalog, kind) { catalog[kind].orEmpty().map { it.key }.toSet() }
    val automatic = remember(all, kind) { all.filter(kind::automatic) }
    val manual = remember(all, kind) { all.filterNot(kind::automatic) }
    val manualCount = manual.count { it.key in selected }
    val guide = if (kind == SpecialKind.Drama) {
        "名称含“短剧”“短劇”“漫短”或独立的“短”标记（如 [短]）或声明为短剧的源会自动加入。手动归类仅对当前接口生效。"
    } else {
        "名称含 ${kind.marker} 或“${kind.label}”文字、或声明为${kind.label}的源会自动加入，本地注入源同样自动归类。支持 T4、爬虫（py/js/jar）及 Node 等站源，手动归类仅对当前配置生效。"
    }
    val keyword = query.trim()
    fun matches(site: SourceBean) = site.name.contains(keyword, ignoreCase = true) ||
        site.key.contains(keyword, ignoreCase = true)
    val visibleAutomatic = automatic.filter(::matches)
    val visibleManual = manual.filter(::matches)
    val emptyText = if (sites.isEmpty()) "当前接口暂无站源" else "当前接口没有可用的${kind.label}源"
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    // 浅色普通页明确声明深色图标；深色主题、壁纸文字模式使用各自对应的图标亮度
    SystemBarIconClaim(lightIcons = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isDarkTone())

    val searchField: @Composable (Modifier) -> Unit = { m ->
        SettingsTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索站源名称或标识",
            leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } }
            } else {
                null
            },
            modifier = m,
        )
    }
    val categories: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kinds.forEach { option ->
                val active = option == kind
                SettingsSurface(
                    modifier = Modifier.weight(1f).settingsSearchAnchor(option.label).semantics { this.selected = active },
                    selected = active,
                    onClick = {
                        if (!active) {
                            kind = option
                            query = ""
                        }
                    },
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(option.label, color = if (active) settingsAccent() else scheme.onSurface,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp)
                        Text("${catalog[option].orEmpty().size} 个源", color = scheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
        }
    }
    val config = LocalConfiguration.current
    if (settingsWide() || (config.screenWidthDp >= 640 && config.screenWidthDp > config.screenHeightDp)) {
        // 宽屏：左栏搜索、统计和自动归类，右栏手动归类排成卡片网格，一屏能看到几十个源
        Column(Modifier.fillMaxSize().horizontalSafePadding().imePadding()) {
            SettingsTopBar(title = "特殊源归类", onBack = onBack) {
                SettingsTopAction("重置${kind.label}", onClick = { SpecialSources.clear(kind) }, enabled = manualCount > 0)
            }
            Row(
                Modifier.weight(1f).readableWidth(SettingsWideWidth).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    Modifier.weight(0.42f).fillMaxHeight().navigationBarsPadding(),
                ) {
                    categories(Modifier.padding(top = 4.dp, bottom = 12.dp))
                    searchField(Modifier)
                    key(kind, keyword) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                            Spacer(Modifier.height(14.dp))
                            AssignmentStats(selected.size, automatic.size, manualCount)
                            SettingsFootnote(guide)
                            if (visibleAutomatic.isNotEmpty()) {
                                SettingsGroupTitle("自动归类 · ${visibleAutomatic.size}")
                                visibleAutomatic.forEachIndexed { index, source ->
                                    AssignmentRow(source, selected = true, automatic = true, first = index == 0, last = index == visibleAutomatic.lastIndex) {}
                                }
                                SettingsFootnote("由源自身识别，始终保留")
                            }
                        }
                    }
                }
                Column(Modifier.weight(0.58f).fillMaxHeight()) {
                    when {
                        visibleManual.isNotEmpty() -> {
                            SettingsGroupTitle("${kind.label} · 手动归类 ${visibleManual.count { it.key in selected }} / ${visibleManual.size}")
                            key(kind, keyword) {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(220.dp),
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(
                                        bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                                    ),
                                ) {
                                    items(visibleManual, key = { "manual:${it.key}" }) { source ->
                                        val on = source.key in selected
                                        ManualSourceCard(source, on) { SpecialSources.set(kind, source, !on) }
                                    }
                                }
                            }
                        }
                        all.isEmpty() -> SettingsEmpty(Icons.Rounded.VideoLibrary, emptyText)
                        visibleAutomatic.isEmpty() -> SettingsEmpty(Icons.Rounded.Search, "没有匹配的站源", action = "清空搜索", onAction = { query = "" })
                        else -> SettingsEmpty(Icons.Rounded.Search, "没有可以手动加入的站源")
                    }
                }
            }
        }
        return
    }

    // 竖屏：整页单列
    Column(Modifier.fillMaxSize().adaptivePage().imePadding()) {
        SettingsTopBar(title = "特殊源归类", onBack = onBack) {
            SettingsTopAction("重置${kind.label}", onClick = { SpecialSources.clear(kind) }, enabled = manualCount > 0)
        }
        categories(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        searchField(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        key(kind, keyword) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            ) {
                item(key = "summary") {
                    SettingsIntro(
                        "已归类 ${selected.size} 个源（自动 ${automatic.size} · 手动 $manualCount）。" +
                            guide,
                    )
                }
                if (visibleAutomatic.isNotEmpty()) {
                    val expanded = showAutomatic || keyword.isNotEmpty()
                    item(key = "automatic") {
                        SettingsRow(
                            title = "自动归类 · ${visibleAutomatic.size}",
                            value = if (keyword.isNotEmpty()) "自动保留" else if (expanded) "收起" else "展开",
                            modifier = Modifier.fillMaxWidth().settingsGroupItem(true, !expanded),
                            onClick = if (keyword.isNotEmpty()) null else ({ showAutomatic = !showAutomatic }),
                        )
                    }
                    if (expanded) {
                        itemsIndexed(visibleAutomatic, key = { _, it -> "automatic:${it.key}" }) { index, source ->
                            AssignmentRow(source, selected = true, automatic = true,
                                first = false, last = index == visibleAutomatic.lastIndex) {}
                        }
                    }
                }
                if (visibleManual.isNotEmpty()) {
                    item(key = "manual") { SettingsGroupTitle("手动归类 · ${visibleManual.size}") }
                    itemsIndexed(visibleManual, key = { _, it -> "manual:${it.key}" }) { index, source ->
                        AssignmentRow(
                            source = source,
                            selected = source.key in selected,
                            automatic = false,
                            first = index == 0,
                            last = index == visibleManual.lastIndex,
                        ) { SpecialSources.set(kind, source, it) }
                    }
                }
                if (visibleAutomatic.isEmpty() && visibleManual.isEmpty()) {
                    item(key = "empty") {
                        if (all.isEmpty()) {
                            SettingsEmpty(Icons.Rounded.VideoLibrary, emptyText)
                        } else {
                            SettingsEmpty(Icons.Rounded.Search, "没有匹配的站源", action = "清空搜索", onAction = { query = "" })
                        }
                    }
                }
            }
        }
    }
}

/** 宽屏左栏顶部的三格统计 */
@Composable
private fun AssignmentStats(total: Int, automatic: Int, manual: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("已归类" to total, "自动" to automatic, "手动" to manual).forEachIndexed { i, (label, value) ->
            SettingsSurface(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp)) {
                    Text(
                        "$value",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (i == 0) settingsAccent() else scheme.onSurface,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    )
                    Text(label, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 宽屏右栏的手动归类卡片：选中时描强调色边 */
@Composable
private fun ManualSourceCard(source: SourceBean, selected: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    SettingsSurface(selected = selected, onClick = onToggle) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(source.name.ifBlank { source.key }, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(if (selected) "已手动加入" else "点击加入", fontSize = 11.5.sp, color = if (selected) accent else scheme.onSurfaceVariant, maxLines = 1)
            }
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = accent,
                    checkmarkColor = when {
                        accent == scheme.primary -> scheme.onPrimary
                        accent.luminance() > 0.5f -> Color.Black
                        else -> Color.White
                    },
                    uncheckedColor = scheme.onSurfaceVariant,
                ),
                modifier = Modifier.padding(end = 4.dp),
            )
        }
    }
}

@Composable
private fun AssignmentRow(
    source: SourceBean,
    selected: Boolean,
    automatic: Boolean,
    first: Boolean,
    last: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    SettingsRow(
        title = source.name.ifBlank { source.key },
        subtitle = if (automatic) "自动归类" else if (selected) "已手动加入" else "点击加入",
        divider = !last,
        modifier = Modifier.fillMaxWidth().settingsGroupItem(first, last),
        onClick = if (automatic) null else ({ onCheckedChange(!selected) }),
        trailing = {
            if (automatic) {
                Icon(Icons.Rounded.CheckCircle, "已自动归类", tint = accent, modifier = Modifier.size(22.dp))
            } else {
                Checkbox(
                    checked = selected,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = accent,
                        // 壁纸上强调色就是壁纸文字色（纯白或纯黑），勾按亮度取反
                        checkmarkColor = when {
                            accent == scheme.primary -> scheme.onPrimary
                            accent.luminance() > 0.5f -> Color.Black
                            else -> Color.White
                        },
                        uncheckedColor = scheme.onSurfaceVariant,
                    ),
                )
            }
        },
    )
}
