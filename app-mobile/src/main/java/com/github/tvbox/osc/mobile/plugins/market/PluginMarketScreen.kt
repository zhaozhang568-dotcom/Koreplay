package com.github.tvbox.osc.mobile.plugins.market

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.github.tvbox.osc.mobile.plugins.*
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode
import java.util.Locale
import kotlinx.coroutines.delay


private data class YingshicheCard(val title: String, val subtitle: String, val start: Color, val end: Color)

@Composable
private fun YingshicheMarketCarousel(modifier: Modifier = Modifier) {
    val cards = remember {
        listOf(
            YingshicheCard("影视车官网", "yingshiche.pages.dev · 下载与更新日志", Color(0xFF2563EB), Color(0xFF7C3AED)),
            YingshicheCard("六平台音乐", "酷我 / QQ / 网易云 / 酷狗 / 汽水 / 咪咕", Color(0xFFB45309), Color(0xFFDB2777)),
            YingshicheCard("AI 陪看", "机器人陪你看，不剧透未播剧情", Color(0xFF047857), Color(0xFF0EA5E9)),
            YingshicheCard("AI 字幕", "翻译与语音字幕，机器人里开关", Color(0xFF6D28D9), Color(0xFFEC4899)),
        )
    }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(3500); index = (index + 1) % cards.size }
    }
    val card = cards[index]
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(92.dp).clip(MaterialTheme.shapes.large)
                .background(Brush.horizontalGradient(listOf(card.start, card.end)))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Column {
                Text(card.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(card.subtitle, color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
            cards.indices.forEach { i ->
                Box(
                    Modifier.padding(horizontal = 3.dp).size(if (i == index) 8.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (i == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }
    }
}

private val marketCategories = listOf("全部", "可更新", "本体", "界面", "运行环境", "播放引擎", "扩展功能")

/** Host-owned so the market is available before the optional UI is installed. */
@Composable
internal fun PluginMarketScreen(
    state: PluginMarketState,
    onBack: () -> Unit,
    onSaveSource: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onInstall: (MarketEntry, MarketVersion) -> Unit,
    onCancel: () -> Unit,
    onDismissMessage: () -> Unit,
    onResumeApkInstall: () -> Unit,
    onClose: () -> Unit = {},
    onHomeUpdateNoticesChange: (Boolean) -> Unit = {},
    onDismissResult: () -> Unit = onDismissMessage,
    onRetryInstall: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("全部") }
    var architecture by rememberSaveable { mutableStateOf("全部架构") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSource by rememberSaveable { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<Pair<MarketEntry, MarketVersion>?>(null) }

    val entries = state.catalog?.entries.orEmpty()
    val selected = entries.firstOrNull { it.id == selectedId }
    val architectures = remember(entries) {
        listOf("全部架构") + entries.flatMap { it.versions.map { v -> v.abi } }.distinct()
    }
    val visible = remember(entries, query, category, architecture, state.updates) {
        entries.filter { entry ->
            (category == "全部" || (category == "可更新" && state.updateFor(entry) != null) || marketCategory(entry) == category) &&
                (query.isBlank() || listOf(entry.name, entry.id, entry.description).any { it.contains(query.trim(), true) }) &&
                (architecture == "全部架构" || entry.versions.any { it.abi == architecture })
        }
    }
    val install: (MarketEntry, MarketVersion) -> Unit = { entry, version ->
        val installed = state.installedVersion(entry)
        if (installed != null && compareMarketVersions(version.version, installed) < 0) {
            confirmation = entry to version
        } else {
            onInstall(entry, version)
        }
    }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
            val listWidth = (maxWidth * 0.41f).coerceIn(280.dp, 400.dp)
            val detailEntry = visible.firstOrNull { it.id == selectedId } ?: visible.firstOrNull()
            val detailHandlesProgress = state.busy && (
                (landscape && detailEntry != null && detailEntry.id == state.progress?.entryId) ||
                    (!landscape && selected != null && selected.id == state.progress?.entryId)
            )
            val detailHandlesResult = state.installResult != null && (
                (landscape && detailEntry != null && detailEntry.id == state.installResult.entryId) ||
                    (!landscape && selected != null && selected.id == state.installResult.entryId)
            )
            BackHandler {
                if (!landscape && selectedId != null) selectedId = null else onBack()
            }

            Column(Modifier.fillMaxSize()) {
                PluginPageHeader(
                    title = "插件市场",
                    subtitle = state.catalog?.name?.let { if (state.cached) "$it · 缓存" else it } ?: "未连接市场 · 点击配置",
                    onBack = onBack,
                    compact = landscape,
                    onSubtitleClick = { showSource = true },
                    middle = if (landscape && state.catalog != null) {
                        {
                            MarketSearchBar(
                                query = query,
                                onChange = { query = it },
                                modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                                compact = true,
                            )
                        }
                    } else null,
                ) {
                    PluginIconAction(
                        icon = Icons.Rounded.Refresh,
                        description = "刷新市场",
                        onClick = onRefresh,
                        enabled = state.sourceUrl.isNotBlank() && !state.loading,
                        loading = state.loading,
                    )
                    PluginIconAction(
                        icon = Icons.Rounded.Tune,
                        description = "市场源与下载线路",
                        onClick = { showSource = true },
                    )
                }

                YingshicheMarketCarousel(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 6.dp),
                )

                if (state.busy && !detailHandlesProgress) MarketTransfer(state, onCancel)
                state.message?.let { message ->
                    MarketNotice(message, state.error, onDismissMessage, state.restartRequired, onClose)
                }
                if (state.installResult?.status == MarketResultStatus.CANCELLED && !detailHandlesResult) {
                    PluginBanner(
                        message = state.installResult.message,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        tone = PluginTone.Neutral,
                        icon = Icons.Rounded.Info,
                        onDismiss = onDismissResult,
                    )
                }
                if (state.restartRequired && !state.busy && state.message == null && state.installResult?.status != MarketResultStatus.SUCCESS) {
                    PluginBanner(
                        message = "插件变更将在重新打开应用后生效",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        tone = PluginTone.Accent,
                        icon = Icons.Rounded.RestartAlt,
                        actionText = "关闭应用",
                        onAction = onClose,
                    )
                }
                if (state.pendingApk && !state.busy && !detailHandlesResult &&
                    state.installResult?.status != MarketResultStatus.APK_LAUNCHED &&
                    state.installResult?.status != MarketResultStatus.APK_PERMISSION) {
                    PluginBanner(
                        message = "本体安装包已下载完成，可继续系统安装",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        tone = PluginTone.Accent,
                        icon = Icons.Rounded.InstallMobile,
                        actionText = "安装",
                        onAction = onResumeApkInstall,
                    )
                }

                if (state.catalog == null) {
                    MarketEmpty(state, Modifier.weight(1f), onSource = { showSource = true }, onRefresh = onRefresh)
                } else {
                    if (!landscape) {
                        MarketSearchBar(
                            query = query,
                            onChange = { query = it },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        )
                    }
                    MarketCategoryStrip(
                        selected = category,
                        updateCount = state.updates.size,
                        onSelect = { category = it; selectedId = null },
                        compact = landscape,
                    )
                    if (landscape) {
                        Row(
                            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Column(Modifier.width(listWidth).fillMaxHeight()) {
                                MarketListMeta(visible.size, architecture, architectures, onArchitecture = { architecture = it; selectedId = null })
                                MarketEntries(
                                    entries = visible,
                                    state = state,
                                    modifier = Modifier.weight(1f),
                                    selectedId = detailEntry?.id,
                                    compact = true,
                                    onDetails = { selectedId = it.id },
                                    onInstall = install,
                                )
                            }
                            PluginCard(Modifier.weight(1f).fillMaxHeight(), radius = 20.dp) {
                                if (detailEntry != null) {
                                    MarketDetailPanel(
                                        entry = detailEntry,
                                        state = state,
                                        onInstall = install,
                                        onBack = {},
                                        embedded = true,
                                        onCancel = onCancel,
                                        onDismissResult = onDismissResult,
                                        onResumeApkInstall = onResumeApkInstall,
                                        onCloseApp = onClose,
                                    )
                                } else {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        PluginEmptyState(
                                            icon = Icons.Rounded.TouchApp,
                                            title = "选择一个组件",
                                            message = "在左侧列表中点选任意插件或本体，即可查看详情与历史版本",
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        MarketListMeta(
                            count = visible.size,
                            architecture = architecture,
                            architectures = architectures,
                            onArchitecture = { architecture = it; selectedId = null },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        MarketEntries(
                            entries = visible,
                            state = state,
                            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                            onDetails = { selectedId = it.id },
                            onInstall = install,
                        )
                        if (selected != null) {
                            Dialog(
                                onDismissRequest = { selectedId = null },
                                properties = DialogProperties(usePlatformDefaultWidth = false),
                            ) {
                                Box(
                                    Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                                        .padding(horizontal = 12.dp, vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        Modifier.widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(0.92f),
                                        shape = themedShape(26.dp),
                                        color = opaquePluginSurface(),
                                        shadowElevation = 16.dp,
                                    ) {
                                        MarketDetailPanel(
                                            entry = selected,
                                            state = state,
                                            onInstall = install,
                                            onBack = { selectedId = null },
                                            onCancel = onCancel,
                                            onDismissResult = onDismissResult,
                                            onResumeApkInstall = onResumeApkInstall,
                                            onCloseApp = onClose,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Prominent modal result feedback when install completes outside an open detail dialog
            val popupResult = state.installResult?.takeIf {
                !state.busy && !detailHandlesResult && it.status != MarketResultStatus.CANCELLED
            }
            if (popupResult != null) {
                MarketInstallResultDialog(
                    result = popupResult,
                    onDismiss = onDismissResult,
                    onCloseApp = onClose,
                    onResumeApkInstall = onResumeApkInstall,
                    onRetry = {
                        onDismissResult()
                        onRetryInstall()
                    },
                )
            }
        }
    }

    if (showSource) {
        MarketSourceDialog(
            state = state,
            onDismiss = { showSource = false },
            onSave = { address, prefix ->
                onSaveSource(address, prefix)
                showSource = false
            },
            onHomeUpdateNoticesChange = onHomeUpdateNoticesChange,
        )
    }

    confirmation?.let { (entry, version) ->
        val incompatibility = state.compatibility(version)
        PluginDialog(
            onDismiss = { confirmation = null },
            title = "安装历史版本？",
            icon = Icons.Rounded.History,
            tone = PluginTone.Warning,
            message = "将 ${entry.name} 从 v${state.installedVersion(entry)} 切换至 v${version.version}。" +
                when {
                    incompatibility != null -> " $incompatibility"
                    entry.kind == "host" -> " 下载完成后将调起 Android 系统安装器覆盖安装。"
                    else -> " 插件仍会经过官方签名与依赖校验，安装后重新打开应用生效。"
                },
            confirmText = if (incompatibility == null) "下载并安装" else "知道了",
            onConfirm = {
                confirmation = null
                if (incompatibility == null) onInstall(entry, version)
            },
            dismissText = if (incompatibility == null) "取消" else null,
        )
    }
}

@Composable
private fun MarketInstallResultDialog(
    result: MarketInstallResult,
    onDismiss: () -> Unit,
    onCloseApp: () -> Unit,
    onResumeApkInstall: () -> Unit,
    onRetry: () -> Unit,
) {
    when (result.status) {
        MarketResultStatus.SUCCESS -> PluginDialog(
            onDismiss = onDismiss,
            title = "安装成功",
            icon = Icons.Rounded.CheckCircleOutline,
            tone = PluginTone.Success,
            message = result.message,
            confirmText = if (result.restartRequired) "关闭应用" else "确定",
            onConfirm = if (result.restartRequired) onCloseApp else onDismiss,
            dismissText = if (result.restartRequired) "稍后重启" else null,
        )
        MarketResultStatus.ERROR -> PluginDialog(
            onDismiss = onDismiss,
            title = "${result.entryName} 安装失败",
            icon = Icons.Rounded.ErrorOutline,
            tone = PluginTone.Danger,
            message = result.message,
            confirmText = "重试",
            onConfirm = onRetry,
            dismissText = "关闭",
        )
        MarketResultStatus.APK_LAUNCHED, MarketResultStatus.APK_PERMISSION -> PluginDialog(
            onDismiss = onDismiss,
            title = if (result.status == MarketResultStatus.APK_PERMISSION) "需要允许安装权限" else "本体安装包已就绪",
            icon = Icons.Rounded.InstallMobile,
            tone = if (result.status == MarketResultStatus.APK_PERMISSION) PluginTone.Warning else PluginTone.Accent,
            message = result.message,
            confirmText = if (result.status == MarketResultStatus.APK_PERMISSION) "继续安装本体" else "重新调起安装器",
            onConfirm = onResumeApkInstall,
            dismissText = "关闭",
        )
        MarketResultStatus.CANCELLED -> Unit
    }
}

@Composable
private fun MarketSearchBar(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    PluginTextField(
        value = query,
        onValueChange = onChange,
        placeholder = "搜索插件名称、标识或功能",
        modifier = modifier,
        leading = Icons.Rounded.Search,
        minHeight = if (compact) 40.dp else 44.dp,
        surfaceFill = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        trailing = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onChange("") }, modifier = Modifier.size(34.dp).pluginTvFocus(CircleShape, scale = 1.08f)) {
                    Icon(Icons.Rounded.Close, "清除搜索", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else null,
    )
}

@Composable
private fun MarketCategoryStrip(selected: String, updateCount: Int, onSelect: (String) -> Unit, compact: Boolean = false) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 10.dp, bottom = 4.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(marketCategories) { category ->
            PluginFilterPill(
                label = category,
                selected = category == selected,
                onClick = { onSelect(category) },
                count = if (category == "可更新") updateCount else null,
                highlight = category == "可更新",
            )
        }
    }
}

@Composable
private fun MarketListMeta(
    count: Int,
    architecture: String,
    architectures: List<String>,
    onArchitecture: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "共 $count 个组件",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        ArchitecturePicker(architecture, architectures, onChange = onArchitecture)
    }
}

@Composable
private fun ArchitecturePicker(value: String, choices: List<String>, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = CircleShape,
            color = colors.surfaceContainer,
            modifier = Modifier.pluginTvFocus(CircleShape, scale = 1.05f),
        ) {
            Row(Modifier.padding(start = 11.dp, end = 7.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Memory, null, Modifier.size(14.dp), tint = colors.primary)
                Spacer(Modifier.width(5.dp))
                Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
                Icon(Icons.Rounded.ExpandMore, null, Modifier.padding(start = 2.dp).size(16.dp), tint = colors.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    modifier = Modifier.pluginTvFocus(themedShape(8.dp), scale = 1f),
                    text = { Text(choice, fontWeight = if (choice == value) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = { expanded = false; onChange(choice) },
                    trailingIcon = if (choice == value) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary) }) else null,
                )
            }
        }
    }
}

@Composable
private fun MarketEntries(
    entries: List<MarketEntry>,
    state: PluginMarketState,
    modifier: Modifier,
    selectedId: String? = null,
    compact: Boolean = false,
    onDetails: (MarketEntry) -> Unit,
    onInstall: (MarketEntry, MarketVersion) -> Unit,
) {
    // TV 打开市场焦点直接落第一张卡，遥控不用先盲按方向键找光标；只落一次，
    // 之后切分类/搜索不抢焦点。
    val tvMode = LocalTvMode.current
    val firstFocus = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(tvMode, entries.isNotEmpty()) {
        if (tvMode && entries.isNotEmpty() && !initialFocusDone) {
            // 首卡可能还没完成布局，请求不到就隔帧重试几次。
            repeat(10) {
                if (runCatching { firstFocus.requestFocus() }.getOrDefault(false)) {
                    initialFocusDone = true
                    return@LaunchedEffect
                }
                delay(50)
            }
        }
    }
    if (entries.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PluginCard(Modifier.fillMaxWidth().padding(vertical = 8.dp), radius = 18.dp) {
                PluginEmptyState(
                    icon = Icons.Rounded.ManageSearch,
                    title = "没有找到匹配的组件",
                    message = "试试切换其他分类、架构筛选或调整搜索关键词",
                )
            }
        }
    } else {
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
                MarketEntryCard(
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    entry = entry,
                    state = state,
                    selected = entry.id == selectedId,
                    compact = compact,
                    onDetails = { onDetails(entry) },
                    onInstall = onInstall,
                )
            }
        }
    }
}

@Composable
private fun MarketEntryCard(
    modifier: Modifier = Modifier,
    entry: MarketEntry,
    state: PluginMarketState,
    selected: Boolean,
    compact: Boolean = false,
    onDetails: () -> Unit,
    onInstall: (MarketEntry, MarketVersion) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val update = state.updateFor(entry)
    val installed = state.installedVersion(entry)
    val recommended = if (update != null) {
        entry.versions.firstOrNull { it.version == update.latestVersion && state.compatibility(it) == null }
    } else {
        entry.versions.firstOrNull { state.compatibility(it) == null }
    }
    val versionCount = remember(entry.versions) { entry.versions.map { it.version }.distinct().size }
    val latestVersion = entry.versions.firstOrNull()?.version.orEmpty()
    val containerColor = if (selected) colors.primary.copy(alpha = if (pluginUiDark()) 0.16f else 0.06f) else colors.surfaceContainer

    PluginCard(
        modifier = modifier.fillMaxWidth(),
        radius = 18.dp,
        color = containerColor,
        selected = selected,
        onClick = onDetails,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarketIcon(entry, Modifier.size(48.dp), state.proxyPrefix)
            Column(
                Modifier.weight(1f).padding(start = 13.dp, end = if (compact) 4.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        entry.name,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.kind == "host") PluginChip("本体", tone = PluginTone.Accent)
                }
                val description = entry.description.ifBlank { pluginDefaultDescription(entry.id) }
                if (description.isNotBlank()) {
                    Text(
                        description,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        update != null -> PluginChip("v$installed → v${update.latestVersion}", tone = PluginTone.Accent)
                        installed != null -> PluginChip("已安装 v$installed", tone = PluginTone.Success)
                        else -> PluginChip("v$latestVersion", tone = PluginTone.Neutral)
                    }
                    if (versionCount > 1) {
                        Text("$versionCount 个版本", fontSize = 11.sp, color = colors.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            if (!compact) {
                when {
                    recommended != null && update != null -> PluginButton(
                        text = "更新",
                        onClick = { onInstall(entry, recommended) },
                        style = PluginButtonStyle.Primary,
                        enabled = !state.busy,
                        height = 34.dp,
                    )
                    recommended != null && installed == null -> PluginButton(
                        text = "获取",
                        onClick = { onInstall(entry, recommended) },
                        style = PluginButtonStyle.Tonal,
                        enabled = !state.busy,
                        height = 34.dp,
                    )
                    update != null -> PluginButton(
                        text = "查看",
                        onClick = onDetails,
                        style = PluginButtonStyle.Soft,
                        height = 34.dp,
                    )
                    else -> PluginButton(
                        text = "详情",
                        onClick = onDetails,
                        style = PluginButtonStyle.Soft,
                        height = 34.dp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MarketIcon(entry: MarketEntry, modifier: Modifier = Modifier, proxyPrefix: String = "") {
    val context = LocalContext.current
    val address = remember(entry.icon, proxyPrefix) {
        entry.icon.takeIf { it.isNotBlank() }?.let { runCatching { marketDownloadAddress(it, proxyPrefix) }.getOrNull() }
    }
    var loaded by remember(address) { mutableStateOf(false) }
    val request = remember(context, address) {
        address?.let {
            ImageRequest.Builder(context).data(it).size(192).memoryCacheKey(it).diskCacheKey(it).build()
        }
    }
    val base = pluginAccent(entry.id, entry.kind)
    val top = lerp(base, Color.White, 0.14f)
    val bottom = lerp(base, Color.Black, 0.08f)
    Box(
        modifier
            .clip(themedShape(13.dp))
            .background(
                if (loaded) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                else Color.Transparent,
            )
            .then(
                if (!loaded) Modifier.background(Brush.linearGradient(listOf(top, bottom)))
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Icon(
                pluginIcon(entry.id, entry.kind),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(0.54f),
                tint = Color.White,
            )
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = "${entry.name}图标",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().alpha(if (loaded) 1f else 0f),
                onSuccess = { loaded = true },
                onError = { loaded = false },
            )
        }
    }
}

@Composable
internal fun MarketTag(label: String, accent: Boolean = false) {
    PluginChip(label, tone = if (accent) PluginTone.Accent else PluginTone.Neutral)
}

internal fun marketCategory(entry: MarketEntry): String = when {
    entry.kind == "host" -> "本体"
    entry.id == "ui" -> "界面"
    entry.id in setOf("java", "python", "node", "quickjs") -> "运行环境"
    entry.id in setOf("media3", "ijk") -> "播放引擎"
    else -> "扩展功能"
}

internal fun marketBytes(value: Long): String = when {
    value < 0 -> "大小未知"
    value < 1024 -> "$value B"
    value < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", value / 1024.0)
    else -> String.format(Locale.ROOT, "%.1f MB", value / (1024.0 * 1024.0))
}

@Composable
private fun MarketEmpty(state: PluginMarketState, modifier: Modifier, onSource: () -> Unit, onRefresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        PluginCard(Modifier.widthIn(max = 440.dp).fillMaxWidth(), radius = 24.dp) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .pluginAmbientGlow(colors.primary, strength = if (pluginUiDark()) 0.14f else 0.13f)
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.loading) {
                    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 3.dp)
                    }
                } else {
                    PluginGlyph(Icons.Rounded.Storefront, colors.primary, size = 64.dp, radius = 20.dp)
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    if (state.loading) "正在连接插件市场…" else "连接你的插件市场",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "添加 JSON 市场源后，即可浏览本体与全部插件，按需选择架构与历史版本并一键安装。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginChip("自建 JSON 源", tone = PluginTone.Neutral)
                    PluginChip("多版本切换", tone = PluginTone.Neutral)
                    PluginChip("加速线路", tone = PluginTone.Neutral)
                }
                Spacer(Modifier.height(24.dp))
                PluginButton(
                    text = if (state.sourceUrl.isBlank()) "添加 JSON 市场源" else "编辑市场源与线路",
                    onClick = onSource,
                    modifier = Modifier.fillMaxWidth(),
                    style = PluginButtonStyle.Primary,
                    icon = Icons.Rounded.AddLink,
                    height = 46.dp,
                )
                if (state.sourceUrl.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    PluginButton(
                        text = "重新连接",
                        onClick = onRefresh,
                        modifier = Modifier.fillMaxWidth(),
                        style = PluginButtonStyle.Soft,
                        icon = Icons.Rounded.Refresh,
                        enabled = !state.loading,
                        loading = state.loading,
                        height = 44.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketTransfer(state: PluginMarketState, onCancel: () -> Unit) {
    val progress = state.progress
    val name = state.catalog?.entries?.firstOrNull { it.id == progress?.entryId }?.name ?: "安装包"
    val phase = when (state.operation) {
        MarketOperation.DOWNLOADING -> "正在下载"
        MarketOperation.VERIFYING -> "正在校验"
        MarketOperation.INSTALLING -> "正在安装"
        else -> "准备中"
    }
    val total = progress?.total
    val fraction = if (total != null && total > 0 && state.operation == MarketOperation.DOWNLOADING) {
        (progress.received.toFloat() / total).coerceIn(0f, 1f)
    } else null
    val subtitle = if (progress != null && state.operation == MarketOperation.DOWNLOADING) {
        "${marketBytes(progress.received)}${total?.let { " / ${marketBytes(it)}" }.orEmpty()}"
    } else null

    PluginTransferCard(
        title = "$phase · $name ${progress?.version.orEmpty()}".trim(),
        subtitle = subtitle,
        fraction = fraction,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        icon = if (state.operation == MarketOperation.VERIFYING) Icons.Rounded.VerifiedUser else Icons.Rounded.Downloading,
        onCancel = if (state.operation == MarketOperation.DOWNLOADING || state.operation == MarketOperation.VERIFYING) onCancel else null,
    )
}

@Composable
private fun MarketNotice(message: String, error: Boolean, onDismiss: () -> Unit, restart: Boolean, onClose: () -> Unit) {
    PluginBanner(
        message = message,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        tone = if (error) PluginTone.Danger else PluginTone.Success,
        icon = if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircleOutline,
        actionText = if (restart && !error) "关闭应用" else null,
        onAction = onClose,
        onDismiss = onDismiss,
    )
}

@Composable
private fun MarketSourceDialog(
    state: PluginMarketState,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onHomeUpdateNoticesChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var address by rememberSaveable { mutableStateOf(state.sourceUrl) }
    var prefix by rememberSaveable { mutableStateOf(state.proxyPrefix) }

    fun readClipboard(): String? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    PluginDialog(
        onDismiss = onDismiss,
        title = "市场源与下载线路",
        icon = Icons.Rounded.Tune,
        tone = PluginTone.Accent,
        confirmText = "保存并连接",
        onConfirm = { onSave(address.trim(), prefix.trim()) },
        confirmEnabled = address.isNotBlank() && !state.busy,
        dismissText = "取消",
        maxWidth = 480.dp,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(
                Modifier.fillMaxWidth(),
                shape = themedShape(16.dp),
                color = colors.onSurface.copy(alpha = if (pluginUiDark()) 0.08f else 0.045f),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("首页更新提醒", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        Text("关闭后仍可在市场和插件管理中查看更新", fontSize = 11.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant)
                    }
                    Switch(checked = state.homeUpdateNoticesEnabled, onCheckedChange = onHomeUpdateNoticesChange, modifier = Modifier.pluginTvFocus(CircleShape, scale = 1f))
                }
            }

            PluginTextField(
                value = address,
                onValueChange = { address = it },
                label = "JSON 市场地址",
                placeholder = "粘贴 HTTP / HTTPS 市场 catalog.json 地址",
                leading = Icons.Rounded.Link,
                singleLine = false,
                minHeight = 56.dp,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (address.isNotEmpty()) {
                            IconButton(onClick = { address = "" }, modifier = Modifier.size(34.dp).pluginTvFocus(CircleShape, scale = 1.08f)) {
                                Icon(Icons.Rounded.Close, "清空地址", Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { readClipboard()?.let { address = it } }, modifier = Modifier.size(36.dp).pluginTvFocus(CircleShape, scale = 1.08f)) {
                            Icon(Icons.Rounded.ContentPaste, "粘贴市场地址", Modifier.size(18.dp), tint = colors.primary)
                        }
                    }
                },
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("下载线路", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, modifier = Modifier.padding(start = 2.dp))
                PluginOptionRow(
                    title = "直连（推荐）",
                    subtitle = "不使用加速前缀，直接连接源站",
                    icon = Icons.Rounded.Public,
                    selected = prefix.isBlank(),
                    onClick = { prefix = "" },
                )
                state.catalog?.mirrors.orEmpty().forEach { mirror ->
                    PluginOptionRow(
                        title = mirror.name,
                        subtitle = mirror.prefix,
                        icon = Icons.Rounded.Speed,
                        selected = prefix == mirror.prefix,
                        onClick = { prefix = mirror.prefix },
                    )
                }
            }

            PluginTextField(
                value = prefix,
                onValueChange = { prefix = it },
                label = "自定义加速前缀（可选）",
                placeholder = "留空使用直连，同时用于目录与安装包",
                leading = Icons.Rounded.Bolt,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (prefix.isNotEmpty()) {
                            IconButton(onClick = { prefix = "" }, modifier = Modifier.size(34.dp).pluginTvFocus(CircleShape, scale = 1.08f)) {
                                Icon(Icons.Rounded.Close, "清空前缀", Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { readClipboard()?.let { prefix = it } }, modifier = Modifier.size(36.dp).pluginTvFocus(CircleShape, scale = 1.08f)) {
                            Icon(Icons.Rounded.ContentPaste, "粘贴前缀", Modifier.size(18.dp), tint = colors.primary)
                        }
                    }
                },
            )
            Text(
                "连接成功后将自动加载该市场提供的更多加速线路。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = colors.onSurfaceVariant,
            )
        }
    }
}
