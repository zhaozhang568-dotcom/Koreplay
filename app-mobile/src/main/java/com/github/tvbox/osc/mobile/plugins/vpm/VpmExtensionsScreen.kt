package com.github.tvbox.osc.mobile.plugins.vpm

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.plugins.PluginCard
import com.github.tvbox.osc.mobile.plugins.PluginChip
import com.github.tvbox.osc.mobile.plugins.PluginEmptyState
import com.github.tvbox.osc.mobile.plugins.PluginPageHeader
import com.github.tvbox.osc.mobile.plugins.PluginTone

/**
 * 底部导航固定「扩展」tab 的列表页：全部可用 VPM 模块集中在这里，
 * 不再每个模块在底栏占一个按钮。点击模块打开其页面（与原模块 tab
 * 相同的 openModulePage 路径），返回回到本列表；「管理模块」内嵌
 * 现有 VpmManagerScreen，可返回列表。
 */
@Composable
internal fun VpmExtensionsScreen() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val modules by VpmRuntime.modules.collectAsStateWithLifecycle()
    var showManager by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    if (showManager) {
        VpmManagerScreen(onBack = { showManager = false })
        return
    }

    val available = modules.filter { it.enabled && it.hasEntry }
    // 模块声明的 tab 路由（原底栏入口），按模块分组供列表打开。
    val tabsByModule = remember(available) {
        runCatching { VpmRuntime.moduleTabs() }.getOrDefault(emptyList())
            .groupBy({ it.first }, { it.second })
    }

    fun openModule(module: VpmModuleInfo) {
        val route = tabsByModule[module.id]?.firstOrNull()?.route
            ?: module.desktopRoute.ifBlank { module.homeRoute }
        when {
            route.isNotBlank() -> runCatching {
                VpmRuntime.openModulePage(context, module.id, route)
            }.onFailure { message = "打开失败：${it.message ?: it.javaClass.simpleName}" }
            !VpmRuntime.openModuleSettings(context, module.id) ->
                message = "该模块没有可打开的页面"
        }
    }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            PluginPageHeader(
                title = "扩展",
                subtitle = if (available.isEmpty()) "VPM 模块" else "VPM 模块 · ${available.size} 个可用",
                onBack = null,
            ) {
                TextButton(onClick = { showManager = true }) {
                    Text(
                        "管理模块",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary,
                    )
                }
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (available.isEmpty()) {
                    item {
                        PluginCard(Modifier.fillMaxWidth(), radius = 18.dp) {
                            PluginEmptyState(
                                icon = Icons.Rounded.Extension,
                                title = "暂无可用模块",
                                message = "安装并启用 VPM 模块后会显示在这里。",
                            )
                        }
                    }
                }
                items(available, key = { it.id }) { module ->
                    val tabs = tabsByModule[module.id].orEmpty()
                    PluginCard(
                        Modifier.fillMaxWidth(),
                        radius = 18.dp,
                        onClick = { openModule(module) },
                    ) {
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
                                        module.kind,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = "打开${module.name}",
                                    tint = colors.onSurfaceVariant,
                                )
                            }
                            if (module.description.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    module.description,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (tabs.size > 1) {
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    tabs.forEach { tab ->
                                        TextButton(
                                            onClick = {
                                                runCatching {
                                                    VpmRuntime.openModulePage(
                                                        context, module.id, tab.route,
                                                    )
                                                }.onFailure {
                                                    message = "打开失败：${it.message ?: it.javaClass.simpleName}"
                                                }
                                            },
                                        ) {
                                            Text(tab.title, fontSize = 13.sp, color = colors.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                message?.let { text ->
                    item {
                        Text(
                            text,
                            fontSize = 13.sp,
                            color = colors.error,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
