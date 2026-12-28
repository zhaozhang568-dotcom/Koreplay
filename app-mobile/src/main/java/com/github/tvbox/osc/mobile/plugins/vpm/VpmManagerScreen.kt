@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.plugins.vpm

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.plugins.PluginButton
import com.github.tvbox.osc.mobile.plugins.PluginButtonStyle
import com.github.tvbox.osc.mobile.plugins.PluginCard
import com.github.tvbox.osc.mobile.plugins.PluginChip
import com.github.tvbox.osc.mobile.plugins.PluginDialog
import com.github.tvbox.osc.mobile.plugins.PluginEmptyState
import com.github.tvbox.osc.mobile.plugins.PluginPageHeader
import com.github.tvbox.osc.mobile.plugins.PluginTone
import com.github.tvbox.osc.mobile.plugins.pluginUiDark
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * VPM 模块管理界面（宿主层，与 koreplugin 插件管理器并列）。
 * 安装走系统文件选择器，首次安装/发布者迁移必须经信任确认弹窗。
 * 视觉复用插件管理器的 PluginUiKit（顶栏/卡片/按钮/弹窗），与原生界面保持一致。
 */
@Composable
internal fun VpmManagerScreen(onBack: () -> Unit, initialUri: android.net.Uri? = null) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val modules by VpmRuntime.modules.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<VpmPendingInstall?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var uninstalling by remember { mutableStateOf<VpmModuleInfo?>(null) }
    var switchConfirm by remember { mutableStateOf<VpmModuleInfo?>(null) }
    var defaultConfirm by remember { mutableStateOf<VpmModuleInfo?>(null) }
    val enabledSkin = modules.firstOrNull { it.isSkin && it.enabled }
    val defaultHome = modules.firstOrNull { it.isDefaultHome }

    DisposableEffect(initialUri) {
        onDispose {
            pending?.let(VpmRuntime::discardInstall)
            pending = null
        }
    }

    fun install(pendingInstall: VpmPendingInstall) {
        pending = null
        busy = true
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val error = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                runCatching { VpmRuntime.commitInstall(pendingInstall) }.exceptionOrNull()
            }
            busy = false
            pending = null
            message = if (error == null) {
                "已安装 ${pendingInstall.info.name} ${pendingInstall.info.version}"
            } else {
                "安装失败：${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    suspend fun prepare(uri: android.net.Uri) {
        busy = true
        var staged: VpmPendingInstall? = null
        try {
            val prepared = withContext(Dispatchers.IO) {
                VpmRuntime.prepareInstall(uri).also { staged = it }
            }
            if (prepared.firstInstall || prepared.signerChanged) {
                pending = prepared
                busy = false
            } else {
                install(prepared)
            }
            staged = null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            busy = false
            message = "无法安装：${error.message ?: error.javaClass.simpleName}"
        } finally {
            staged?.let(VpmRuntime::discardInstall)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { prepare(uri) }
    }

    LaunchedEffect(initialUri) {
        initialUri?.let { prepare(it) }
    }

    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            PluginPageHeader(
                title = "VPM 模块",
                subtitle = "VodPlus 签名模块包（.vpm），与插件并行运行",
                onBack = onBack,
            ) {
                TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy) {
                    if (busy) {
                        CircularProgressIndicator(
                            Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = colors.primary,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        if (busy) "处理中" else "安装模块",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary,
                    )
                }
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (modules.isEmpty()) {
                    item {
                        PluginCard(Modifier.fillMaxWidth(), radius = 18.dp) {
                            PluginEmptyState(
                                icon = Icons.Rounded.Extension,
                                title = "还没有安装模块",
                                message = "点「安装模块」选择 .vpm 文件，或在文件管理器里直接打开 .vpm，验签通过后会展示发布者指纹供确认。",
                                action = {
                                    PluginButton(
                                        text = if (busy) "处理中" else "安装模块",
                                        onClick = { picker.launch(arrayOf("*/*")) },
                                        style = PluginButtonStyle.Primary,
                                        icon = Icons.Rounded.FolderOpen,
                                        enabled = !busy,
                                        height = 40.dp,
                                    )
                                },
                            )
                        }
                    }
                } else {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "已安装模块",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                "${modules.size} 项",
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    items(modules, key = { it.id }) { module ->
                        VpmModuleCard(
                            module = module,
                            onToggle = { checked ->
                                if (checked && module.isSkin && enabledSkin != null &&
                                    enabledSkin.id != module.id
                                ) {
                                    switchConfirm = module
                                } else {
                                    VpmRuntime.setEnabled(module.id, checked)
                                        ?.let { message = it }
                                }
                            },
                            onOpen = {
                                if (!VpmRuntime.openModuleSettings(context, module.id)) {
                                    message = "该模块没有独立设置页"
                                }
                            },
                            onDesktopShortcut = {
                                message = if (
                                    VpmRuntime.requestDesktopShortcut(context, module.id)
                                ) {
                                    "已请求添加桌面入口，请在启动器确认"
                                } else {
                                    "当前启动器不支持桌面入口"
                                }
                            },
                            onToggleDefaultHome = {
                                if (module.isDefaultHome) {
                                    VpmRuntime.setDefaultHome(module.id, false)
                                } else if (defaultHome != null) {
                                    defaultConfirm = module
                                } else {
                                    VpmRuntime.setDefaultHome(module.id, true)
                                }
                            },
                            onUninstall = { uninstalling = module },
                        )
                    }
                }
            }
        }
    }

    pending?.let { prepared ->
        val info = prepared.info
        PluginDialog(
            onDismiss = {
                VpmRuntime.discardInstall(prepared)
                pending = null
            },
            title = if (prepared.firstInstall) "信任并安装模块？" else "发布者已变更",
            icon = Icons.Rounded.VerifiedUser,
            tone = PluginTone.Accent,
            message = "模块代码将在本应用进程内运行，拥有与本软件相同的权限。仅安装你信任来源的模块。",
            confirmText = "信任并安装",
            onConfirm = { install(prepared) },
            dismissText = "取消",
        ) {
            Surface(
                Modifier.fillMaxWidth(),
                shape = themedShape(14.dp),
                color = colors.onSurface.copy(alpha = if (pluginUiDark()) 0.08f else 0.045f),
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            info.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        PluginChip("v${info.version}", tone = PluginTone.Neutral)
                    }
                    Text(
                        "类型：${info.kind}",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant,
                    )
                    if (info.developer.isNotBlank()) {
                        Text(
                            "开发者：${info.developer}",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    if (info.description.isNotBlank()) {
                        Text(
                            info.description,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "发布者指纹",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        info.signer.chunked(8).joinToString(" "),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }

    uninstalling?.let { module ->
        PluginDialog(
            onDismiss = { uninstalling = null },
            title = "卸载 ${module.name}？",
            icon = Icons.Rounded.DeleteOutline,
            tone = PluginTone.Danger,
            message = "模块包将被移除，模块数据保留，重新安装后可继续使用。",
            confirmText = "卸载",
            onConfirm = {
                VpmRuntime.uninstall(module.id)
                uninstalling = null
            },
            confirmStyle = PluginButtonStyle.Danger,
            dismissText = "取消",
        )
    }

    switchConfirm?.let { module ->
        PluginDialog(
            onDismiss = { switchConfirm = null },
            title = "切换完整皮肤？",
            icon = Icons.Rounded.Palette,
            tone = PluginTone.Accent,
            message = "完整皮肤只能启用一个。启用「${module.name}」将停用" +
                "「${enabledSkin?.name ?: "当前皮肤"}」" +
                if (defaultHome != null && defaultHome.id != module.id) {
                    "，默认首页将转移到新皮肤。"
                } else {
                    "。"
                },
            confirmText = "切换皮肤",
            onConfirm = {
                switchConfirm = null
                VpmRuntime.switchSkin(module.id)?.let { message = it }
            },
            dismissText = "取消",
        )
    }

    defaultConfirm?.let { module ->
        PluginDialog(
            onDismiss = { defaultConfirm = null },
            title = "设为默认首页？",
            icon = Icons.Rounded.Home,
            tone = PluginTone.Accent,
            message = "默认首页将从「${defaultHome?.name ?: "官方首页"}」切换为「${module.name}」。",
            confirmText = "设为默认首页",
            onConfirm = {
                defaultConfirm = null
                VpmRuntime.setDefaultHome(module.id, true)
            },
            dismissText = "取消",
        )
    }

    message?.let { text ->
        PluginDialog(
            onDismiss = { message = null },
            title = "VPM 模块",
            icon = Icons.Rounded.Info,
            tone = PluginTone.Accent,
            message = text,
            confirmText = "知道了",
            onConfirm = { message = null },
            dismissText = null,
        )
    }
}

@Composable
private fun VpmModuleCard(
    module: VpmModuleInfo,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onDesktopShortcut: () -> Unit,
    onToggleDefaultHome: () -> Unit,
    onUninstall: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    PluginCard(Modifier.fillMaxWidth(), radius = 18.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VpmModuleIcon(module)
                Column(
                    Modifier.weight(1f).padding(start = 14.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            module.name,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        PluginChip("v${module.version}", tone = PluginTone.Neutral)
                    }
                    Text(
                        "${module.kind} · ${module.id}",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = module.enabled, onCheckedChange = onToggle)
            }

            val badges = buildList {
                if (module.isSkin) add("完整皮肤" to PluginTone.Accent)
                if (module.isDefaultHome) add("默认首页" to PluginTone.Success)
                if (module.handlerTypes.isNotEmpty()) {
                    add("占用类型：" + module.handlerTypes.joinToString("、") to PluginTone.Neutral)
                }
            }
            if (badges.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    badges.forEach { (label, tone) -> PluginChip(label, tone = tone) }
                }
            }

            if (module.description.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    module.description,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = colors.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "发布者 ${module.developer.ifBlank { "未知" }} · 指纹 ${module.signer.take(16)}…",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.outlineVariant.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (module.hasEntry && module.enabled) {
                        PluginButton(
                            text = "打开",
                            onClick = onOpen,
                            style = PluginButtonStyle.Tonal,
                            icon = Icons.Rounded.OpenInNew,
                            height = 36.dp,
                        )
                    }
                    if (module.desktopRoute.isNotBlank() && module.enabled) {
                        PluginButton(
                            text = "桌面入口",
                            onClick = onDesktopShortcut,
                            style = PluginButtonStyle.Soft,
                            height = 36.dp,
                        )
                    }
                    if (module.isSkin && module.enabled) {
                        PluginButton(
                            text = if (module.isDefaultHome) "取消默认首页" else "设为默认首页",
                            onClick = onToggleDefaultHome,
                            style = PluginButtonStyle.Soft,
                            height = 36.dp,
                        )
                    }
                }
                IconButton(onClick = onUninstall, modifier = Modifier.size(38.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "卸载${module.name}",
                        modifier = Modifier.size(20.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
