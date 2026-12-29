@file:JvmName("PluginManagerScreenContentKt")

package com.github.tvbox.osc.mobile.plugins.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.plugins.*
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.util.Locale
import kotlinx.coroutines.launch

private data class ManagedPluginItem(
    val id: String,
    val group: String,
    val title: String,
    val description: String,
    val installed: PluginPackageInstaller.InstalledPlugin?,
    val failure: String?,
    val availableVersion: String?,
)

private val defaultPluginDescriptions = mapOf(
    "ui" to "首页、设置与播放界面",
    "java" to "运行 Jar 爬虫与 Java 扩展",
    "python" to "运行 Python 脚本",
    "node" to "运行 Node.js 扩展与服务",
    "quickjs" to "运行 JavaScript 爬虫",
    "media3" to "Exo / Media3 播放引擎",
    "ijk" to "IJK 播放引擎",
)

private val groupOrder = listOf("界面", "运行环境", "播放引擎", "扩展功能")

private fun pluginGroupOf(id: String): String = when (id) {
    "ui" -> "界面"
    "java", "python", "node", "quickjs" -> "运行环境"
    "media3", "ijk" -> "播放引擎"
    else -> "扩展功能"
}

/** Implementation behind the published nine-argument entry point. */
@Composable
internal fun PluginManagerScreen(
    state: PluginManagerState,
    canReturn: Boolean,
    onBack: () -> Unit,
    onChooseFile: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: () -> Unit,
    onRemove: (String) -> Unit,
    onDismissMessage: () -> Unit,
    onClose: () -> Unit,
) {
    val activity = LocalContext.current as? com.github.tvbox.osc.mobile.MainActivity
    if (activity != null) {
        activity.PluginToolsContent()
        return
    }
    PluginManagerScreen(
        state, canReturn, onBack, onChooseFile, onDownload, onCancel, onRemove, onDismissMessage, onClose,
        availableUpdates = emptyMap(), onOpenMarket = {}, onOpenVpmModules = null,
    )
}

/**
 * Host-owned plugin management surface, aligned with Koreplay's BackupSyncScreen / SettingsKit aesthetic.
 */
@Composable
internal fun PluginManagerScreen(
    state: PluginManagerState,
    canReturn: Boolean,
    onBack: () -> Unit,
    onChooseFile: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: () -> Unit,
    onRemove: (String) -> Unit,
    onDismissMessage: () -> Unit,
    onClose: () -> Unit,
    availableUpdates: Map<String, String>,
    onOpenMarket: () -> Unit,
    onOpenVpmModules: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val processAbi = remember {
        (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).firstOrNull()
            ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
    }
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf("全部") }
    var showDirectLink by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var selfCheck by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    val installedById = remember(state.installed) { state.installed.associateBy { it.id } }
    val managedItems = remember(state.installed, state.failures, availableUpdates) {
        val ids = (installedById.keys + state.failures.keys).distinct()
        ids.map { id ->
            val plugin = installedById[id]
            ManagedPluginItem(
                id = id,
                group = pluginGroupOf(id),
                title = plugin?.title?.takeIf { it.isNotBlank() && it != id } ?: pluginTitle(id),
                description = plugin?.description?.ifBlank { null } ?: defaultPluginDescriptions[id] ?: "扩展插件",
                installed = plugin,
                failure = state.failures[id],
                availableVersion = availableUpdates[id],
            )
        }.sortedWith(compareBy<ManagedPluginItem>({ groupOrder.indexOf(it.group).takeIf { i -> i >= 0 } ?: 99 }, { it.title }))
    }

    val updatableCount = managedItems.count { it.availableVersion != null }
    val failureCount = managedItems.count { it.failure != null }
    val hasIssuesOrUpdates = updatableCount > 0 || failureCount > 0

    LaunchedEffect(updatableCount, failureCount) {
        if ((filter == "可更新" && updatableCount == 0) || (filter == "需修复" && failureCount == 0)) {
            filter = "全部"
        }
    }

    val visibleItems = remember(managedItems, filter) {
        when (filter) {
            "可更新" -> managedItems.filter { it.availableVersion != null }
            "需修复" -> managedItems.filter { it.failure != null }
            else -> managedItems
        }
    }
    val visibleGroups = remember(visibleItems) {
        groupOrder.mapNotNull { title ->
            val items = visibleItems.filter { it.group == title }
            if (items.isEmpty()) null else title to items
        }
    }

    val inspect: () -> Unit = {
        if (!checking) {
            checking = true
            scope.launch {
                selfCheck = runCatching { RuntimeSelfCheck.collect(context) }
                    .getOrElse { "自检失败：" + (it.message ?: it.javaClass.simpleName) }
                checking = false
            }
        }
    }
    BackHandler(onBack = onBack)

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
            val sidebarWidth = (maxWidth * 0.38f).coerceIn(276.dp, 356.dp)

            Column(Modifier.fillMaxSize()) {
                PluginPageHeader(
                    title = "插件管理",
                    subtitle = null,
                    onBack = if (canReturn) onBack else null,
                    compact = landscape,
                ) {
                    if (onOpenVpmModules != null && !com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
                        TextButton(onClick = onOpenVpmModules) {
                            Text(
                                "VPM 模块",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.primary,
                            )
                        }
                    }
                    TextButton(onClick = inspect, enabled = !checking) {
                        if (checking) {
                            CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = colors.primary)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (checking) "自检中" else "环境自检",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                        )
                    }
                }

                if (state.busy) {
                    ManagerOperation(state, onCancel, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                ManagerNotices(state, onDismissMessage, onClose)

                if (landscape) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Column(
                            Modifier.width(sidebarWidth).fillMaxHeight().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PluginCenterHeroCard(
                                state = state,
                                processAbi = processAbi,
                                updates = availableUpdates.size,
                                failures = failureCount,
                                onOpenMarket = onOpenMarket,
                                compact = true,
                            )
                            QuickInstallRow(
                                busy = state.busy,
                                onChooseFile = onChooseFile,
                                onOpenDirectLink = { showDirectLink = true },
                                vertical = true,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        Column(
                            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp),
                        ) {
                            InstalledSectionHeader(
                                installedCount = state.installed.size,
                                updatableCount = updatableCount,
                                failureCount = failureCount,
                                loading = state.loading,
                                topPadding = 4.dp,
                            )
                            if (hasIssuesOrUpdates) {
                                InstalledFilterRow(
                                    selected = filter,
                                    totalCount = managedItems.size,
                                    updatableCount = updatableCount,
                                    failureCount = failureCount,
                                    onSelect = { filter = it },
                                    horizontalPadding = 0.dp,
                                )
                            }
                            InstalledPluginList(
                                loading = state.loading,
                                groups = visibleGroups,
                                busy = state.busy,
                                onOpenMarket = onOpenMarket,
                                onChooseFile = onChooseFile,
                                onRemove = { removing = it },
                            )
                        }
                    }
                } else {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(bottom = 28.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PluginCenterHeroCard(
                                state = state,
                                processAbi = processAbi,
                                updates = availableUpdates.size,
                                failures = failureCount,
                                onOpenMarket = onOpenMarket,
                                compact = false,
                            )
                            QuickInstallRow(
                                busy = state.busy,
                                onChooseFile = onChooseFile,
                                onOpenDirectLink = { showDirectLink = true },
                                vertical = false,
                            )
                        }
                        InstalledSectionHeader(
                            installedCount = state.installed.size,
                            updatableCount = updatableCount,
                            failureCount = failureCount,
                            loading = state.loading,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        if (hasIssuesOrUpdates) {
                            InstalledFilterRow(
                                selected = filter,
                                totalCount = managedItems.size,
                                updatableCount = updatableCount,
                                failureCount = failureCount,
                                onSelect = { filter = it },
                                horizontalPadding = 16.dp,
                            )
                        }
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            InstalledPluginList(
                                loading = state.loading,
                                groups = visibleGroups,
                                busy = state.busy,
                                onOpenMarket = onOpenMarket,
                                onChooseFile = onChooseFile,
                                onRemove = { removing = it },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDirectLink) {
        DirectLinkInstallDialog(
            busy = state.busy,
            onDismiss = { showDirectLink = false },
            onDownload = { url ->
                showDirectLink = false
                onDownload(url)
            },
        )
    }

    selfCheck?.let { report ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        PluginDialog(
            onDismiss = { selfCheck = null },
            title = "运行环境自检",
            icon = Icons.Rounded.FactCheck,
            tone = PluginTone.Accent,
            confirmText = "复制报告",
            onConfirm = {
                clipboard.setPrimaryClip(ClipData.newPlainText("自检报告", report))
                selfCheck = null
            },
            dismissText = "关闭",
            maxWidth = 480.dp,
        ) {
            Surface(
                Modifier.fillMaxWidth(),
                shape = themedShape(14.dp),
                color = colors.onSurface.copy(alpha = if (pluginUiDark()) 0.08f else 0.045f),
            ) {
                Text(
                    report,
                    modifier = Modifier.padding(14.dp),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurface,
                )
            }
        }
    }

    removing?.let { id ->
        PluginDialog(
            onDismiss = { removing = null },
            title = "移除${pluginTitle(id)}？",
            icon = Icons.Rounded.DeleteOutline,
            tone = PluginTone.Danger,
            message = if (id == "ui") {
                "移除后将返回插件安装页，重新安装界面插件后即可恢复完整主界面。"
            } else {
                "移除后相关运行能力将不可用，重新打开应用后生效。"
            },
            confirmText = "确认移除",
            onConfirm = {
                removing = null
                onRemove(id)
            },
            confirmStyle = PluginButtonStyle.Danger,
            dismissText = "取消",
        )
    }

    if (state.busy) {
        PluginOperationProgressDialog(state = state, onCancel = onCancel)
    } else {
        state.result?.let { result ->
            PluginManagerResultDialog(
                result = result,
                onDismiss = onDismissMessage,
                onClose = onClose,
                onRetry = { url ->
                    onDismissMessage()
                    onDownload(url)
                },
            )
        }
    }
}

/** Atmospheric ambient-glow hero card mirroring BackupHeroCard. */
@Composable
private fun PluginCenterHeroCard(
    state: PluginManagerState,
    processAbi: String,
    updates: Int,
    failures: Int,
    onOpenMarket: () -> Unit,
    compact: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val glowAccent = if (failures > 0) colors.error else colors.primary
    val installedCount = state.installed.size

    PluginCard(Modifier.fillMaxWidth(), radius = 20.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .pluginAmbientGlow(glowAccent, strength = if (pluginUiDark()) 0.14f else 0.14f)
                .padding(horizontal = if (compact) 16.dp else 20.dp, vertical = if (compact) 16.dp else 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    PluginGlyph(Icons.Rounded.Storefront, colors.primary, size = 44.dp, radius = 13.dp)
                    if (updates > 0) PluginBadge(updates, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("插件中心", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                    Text(
                        "${state.hostVersionLabel} · $processAbi",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 14.dp else 18.dp))
            PluginStatusLine(
                icon = Icons.Rounded.Extension,
                label = "已装组件",
                value = when {
                    state.loading -> "正在扫描…"
                    installedCount > 0 -> "$installedCount 项运行中"
                    else -> "尚未安装"
                },
                dotColor = if (installedCount > 0) Color(0xFF22C55E) else colors.onSurfaceVariant.copy(alpha = 0.4f),
            )
            Spacer(Modifier.height(10.dp))
            PluginStatusLine(
                icon = Icons.Rounded.SystemUpdateAlt,
                label = "版本状态",
                value = when {
                    failures > 0 -> "$failures 项加载异常"
                    updates > 0 -> "$updates 项有新版本"
                    else -> "全部为最新"
                },
                dotColor = when {
                    failures > 0 -> colors.error
                    updates > 0 -> colors.primary
                    else -> Color(0xFF22C55E)
                },
            )
            Spacer(Modifier.height(if (compact) 16.dp else 20.dp))
            PluginButton(
                text = if (updates > 0) "前往插件市场 · $updates 项可更新" else "浏览插件市场",
                onClick = onOpenMarket,
                modifier = Modifier.fillMaxWidth(),
                style = PluginButtonStyle.Primary,
                icon = Icons.Rounded.Storefront,
                height = 44.dp,
            )
        }
    }
}

@Composable
private fun QuickInstallRow(
    busy: Boolean,
    onChooseFile: () -> Unit,
    onOpenDirectLink: () -> Unit,
    vertical: Boolean,
) {
    if (vertical) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PluginActionTile(
                title = "本地导入",
                subtitle = "选择本地影视车插件包（.koreplugin）",
                icon = Icons.Rounded.FolderOpen,
                accent = Color(0xFF22C55E),
                onClick = onChooseFile,
                enabled = !busy,
                vertical = false,
            )
            if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) PluginActionTile(
                title = "直链安装",
                subtitle = "粘贴插件包下载链接",
                icon = Icons.Rounded.AddLink,
                accent = Color(0xFFF97316),
                onClick = onOpenDirectLink,
                enabled = !busy,
                vertical = false,
            )
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PluginActionTile(
                title = "本地导入",
                subtitle = "选择本地包",
                icon = Icons.Rounded.FolderOpen,
                accent = Color(0xFF22C55E),
                onClick = onChooseFile,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                vertical = false,
                showChevron = false,
            )
            if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) PluginActionTile(
                title = "直链安装",
                subtitle = "粘贴插件包链接",
                icon = Icons.Rounded.AddLink,
                accent = Color(0xFFF97316),
                onClick = onOpenDirectLink,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                vertical = false,
                showChevron = false,
            )
        }
    }
}

@Composable
private fun InstalledSectionHeader(
    installedCount: Int,
    updatableCount: Int,
    failureCount: Int,
    loading: Boolean,
    modifier: Modifier = Modifier,
    topPadding: androidx.compose.ui.unit.Dp = 24.dp,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = topPadding, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "已安装插件",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Text(
            if (loading) "扫描中…" else "$installedCount 项",
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (failureCount > 0) PluginChip("$failureCount 异常", tone = PluginTone.Danger)
        if (updatableCount > 0) PluginChip("$updatableCount 可更新", tone = PluginTone.Accent)
    }
}

@Composable
private fun InstalledFilterRow(
    selected: String,
    totalCount: Int,
    updatableCount: Int,
    failureCount: Int,
    onSelect: (String) -> Unit,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    val tabs = buildList {
        add(Triple("全部", totalCount, false))
        if (updatableCount > 0) add(Triple("可更新", updatableCount, false))
        if (failureCount > 0) add(Triple("需修复", failureCount, true))
    }
    LazyRow(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(tabs) { (label, count, danger) ->
            PluginFilterPill(
                label = label,
                selected = selected == label,
                onClick = { onSelect(label) },
                count = count,
                highlight = danger,
            )
        }
    }
}

@Composable
private fun InstalledPluginList(
    loading: Boolean,
    groups: List<Pair<String, List<ManagedPluginItem>>>,
    busy: Boolean,
    onOpenMarket: () -> Unit,
    onChooseFile: () -> Unit,
    onRemove: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (loading && groups.isEmpty()) {
        PluginCard(Modifier.fillMaxWidth(), radius = 18.dp) {
            Box(Modifier.fillMaxWidth().padding(vertical = 44.dp), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.4.dp)
                    Text("正在读取已安装插件…", fontSize = 13.sp, color = colors.onSurfaceVariant)
                }
            }
        }
        return
    }
    if (groups.isEmpty()) {
        PluginCard(Modifier.fillMaxWidth(), radius = 18.dp) {
            PluginEmptyState(
                icon = Icons.Rounded.Extension,
                title = "还没有安装插件",
                message = "可从插件市场一键安装，也可本地导入影视车插件包，或粘贴下载链接直链安装。",
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PluginButton(
                            text = "前往市场",
                            onClick = onOpenMarket,
                            style = PluginButtonStyle.Primary,
                            icon = Icons.Rounded.Storefront,
                            height = 40.dp,
                        )
                        PluginButton(
                            text = "本地导入",
                            onClick = onChooseFile,
                            style = PluginButtonStyle.Soft,
                            enabled = !busy,
                            height = 40.dp,
                        )
                    }
                },
            )
        }
        return
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        groups.forEach { (groupTitle, items) ->
            Column(Modifier.fillMaxWidth()) {
                if (groups.size > 1) {
                    Text(
                        groupTitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
                    )
                }
                PluginCard(Modifier.fillMaxWidth(), radius = 18.dp) {
                    items.forEachIndexed { index, item ->
                        ManagedPluginRow(
                            item = item,
                            enabled = !busy,
                            onOpenMarket = onOpenMarket,
                            onRemove = { onRemove(item.id) },
                        )
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                Modifier.padding(start = 70.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = colors.outlineVariant.copy(alpha = 0.6f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManagedPluginRow(
    item: ManagedPluginItem,
    enabled: Boolean,
    onOpenMarket: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (item.failure != null) colors.error else pluginAccent(item.id)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PluginGlyph(pluginIcon(item.id), accent, size = 42.dp, radius = 12.dp)
        Column(
            Modifier.weight(1f).padding(start = 14.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.title,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.installed != null) {
                    PluginChip("v${item.installed.version}", tone = PluginTone.Neutral)
                }
                if (item.failure != null) {
                    PluginChip("加载异常", tone = PluginTone.Danger)
                }
            }
            Text(
                item.failure ?: item.description,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = if (item.failure != null) colors.error else colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.availableVersion != null) {
                Row(
                    Modifier.padding(top = 2.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = if (pluginUiDark()) 0.22f else 0.11f))
                        .clickable(enabled = enabled, onClick = onOpenMarket)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("升级至 v${item.availableVersion}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(14.dp), tint = colors.primary)
                }
            }
        }
        IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.size(38.dp)) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = "移除${item.title}",
                modifier = Modifier.size(20.dp),
                tint = if (item.failure != null) colors.error else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DirectLinkInstallDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onDownload: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var address by rememberSaveable { mutableStateOf("") }
    val submit: () -> Unit = {
        if (address.isNotBlank() && !busy) {
            keyboard?.hide()
            onDownload(address.trim())
        }
    }

    PluginDialog(
        onDismiss = onDismiss,
        title = "直链安装插件",
        icon = Icons.Rounded.AddLink,
        tone = PluginTone.Accent,
        message = "粘贴影视车插件包（.koreplugin）的 HTTP / HTTPS 下载链接，下载完成后将自动校验完整性与兼容性并安装。请只安装可信来源的插件包。",
        confirmText = "下载并安装",
        onConfirm = submit,
        confirmEnabled = address.isNotBlank() && !busy,
        dismissText = "取消",
        maxWidth = 460.dp,
    ) {
        PluginTextField(
            value = address,
            onValueChange = { address = it },
            label = "插件包下载链接",
            placeholder = "https://example.com/plugin.koreplugin",
            leading = Icons.Rounded.Link,
            enabled = !busy,
            singleLine = false,
            minHeight = 56.dp,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (address.isNotEmpty()) {
                        IconButton(onClick = { address = "" }, enabled = !busy, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Close, "清空链接", Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                                ?.coerceToText(context)?.toString()?.trim()?.let { address = it }
                        },
                        enabled = !busy,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.ContentPaste, "粘贴链接", Modifier.size(18.dp), tint = colors.primary)
                    }
                }
            },
        )
    }
}

@Composable
private fun ManagerNotices(state: PluginManagerState, onDismiss: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.message?.let { message ->
            PluginBanner(
                message = message,
                tone = if (state.error) PluginTone.Danger else PluginTone.Success,
                icon = if (state.error) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircleOutline,
                onDismiss = onDismiss,
            )
        }
        if (state.restartRequired) {
            PluginBanner(
                message = "插件变更将在重新打开应用后生效",
                tone = PluginTone.Accent,
                icon = Icons.Rounded.RestartAlt,
                actionText = "关闭应用",
                onAction = onClose,
            )
        }
        if (state.message != null || state.restartRequired) Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun ManagerOperation(state: PluginManagerState, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val progress = state.progress
    val fraction = progress?.total?.takeIf { it > 0 }?.let { (progress.received.toFloat() / it).coerceIn(0f, 1f) }
        ?.takeIf { state.operation == PluginOperation.DOWNLOADING || state.operation == PluginOperation.INSTALLING }
    val (icon, title) = when (state.operation) {
        PluginOperation.DOWNLOADING -> Icons.Rounded.CloudDownload to (if (progress == null) "正在连接下载…" else "正在下载插件")
        PluginOperation.INSTALLING -> Icons.Rounded.VerifiedUser to (progress?.total?.takeIf { it > 1 }?.let { "正在校验并安装 ${progress.received} / $it" } ?: "正在校验并安装…")
        else -> Icons.Rounded.DeleteOutline to "正在移除插件…"
    }
    val subtitle = if (progress != null && state.operation == PluginOperation.DOWNLOADING) {
        formatPluginBytes(progress.received) + (progress.total?.let { " / ${formatPluginBytes(it)}" } ?: "")
    } else null
    PluginTransferCard(
        title = title,
        subtitle = subtitle,
        fraction = fraction,
        modifier = modifier,
        icon = icon,
        onCancel = if (state.operation == PluginOperation.DOWNLOADING) onCancel else null,
    )
}

@Composable
private fun PluginOperationProgressDialog(
    state: PluginManagerState,
    onCancel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val progress = state.progress
    val fraction = progress?.total?.takeIf { it > 0 }?.let { (progress.received.toFloat() / it).coerceIn(0f, 1f) }
        ?.takeIf { state.operation == PluginOperation.DOWNLOADING || state.operation == PluginOperation.INSTALLING }
    val (icon, title, subtitle) = when (state.operation) {
        PluginOperation.DOWNLOADING -> Triple(
            Icons.Rounded.CloudDownload,
            if (progress == null) "正在连接下载…" else "正在下载插件",
            if (progress != null) {
                formatPluginBytes(progress.received) + (progress.total?.let { " / ${formatPluginBytes(it)}" } ?: "")
            } else "正在请求安装包，请稍候…",
        )
        PluginOperation.INSTALLING -> Triple(
            Icons.Rounded.VerifiedUser,
            progress?.total?.takeIf { it > 1 }?.let { "正在校验并安装 (${progress.received} / $it)" } ?: "正在校验并安装…",
            "正在核对插件包完整性与兼容性",
        )
        else -> Triple(
            Icons.Rounded.DeleteOutline,
            "正在移除插件…",
            "正在清理已安装组件",
        )
    }

    PluginDialog(
        onDismiss = {},
        title = title,
        icon = icon,
        tone = PluginTone.Accent,
        message = subtitle,
        confirmText = null,
        dismissText = if (state.operation == PluginOperation.DOWNLOADING) "取消下载" else null,
        onDismissButton = onCancel,
        dismissOnTouchOutside = false,
        maxWidth = 380.dp,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (fraction != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        "${(fraction * 100).toInt()}%",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    trackColor = colors.primary.copy(alpha = 0.14f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    trackColor = colors.primary.copy(alpha = 0.14f),
                    gapSize = 0.dp,
                )
            }
        }
    }
}

@Composable
private fun PluginManagerResultDialog(
    result: PluginManagerResult,
    onDismiss: () -> Unit,
    onClose: () -> Unit,
    onRetry: (String) -> Unit,
) {
    when (result.kind) {
        PluginResultKind.SUCCESS, PluginResultKind.REMOVED -> PluginDialog(
            onDismiss = onDismiss,
            title = result.title,
            icon = Icons.Rounded.CheckCircleOutline,
            tone = PluginTone.Success,
            message = result.message,
            confirmText = if (result.restartRequired) "关闭应用" else "确定",
            onConfirm = if (result.restartRequired) onClose else onDismiss,
            dismissText = if (result.restartRequired) "稍后重启" else null,
        )
        PluginResultKind.PARTIAL -> PluginDialog(
            onDismiss = onDismiss,
            title = result.title,
            icon = Icons.Rounded.WarningAmber,
            tone = PluginTone.Warning,
            message = result.message,
            confirmText = if (result.restartRequired) "关闭应用" else "知道了",
            onConfirm = if (result.restartRequired) onClose else onDismiss,
            dismissText = if (result.restartRequired) "稍后重启" else null,
        )
        PluginResultKind.ERROR -> PluginDialog(
            onDismiss = onDismiss,
            title = result.title,
            icon = Icons.Rounded.ErrorOutline,
            tone = PluginTone.Danger,
            message = result.message,
            confirmText = if (result.retryUrl != null) "重试下载" else "知道了",
            onConfirm = {
                if (result.retryUrl != null) onRetry(result.retryUrl) else onDismiss()
            },
            dismissText = if (result.retryUrl != null) "关闭" else null,
        )
    }
}

private fun formatPluginBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
