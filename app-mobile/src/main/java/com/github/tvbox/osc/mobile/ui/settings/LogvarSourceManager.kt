package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** 同一份管理界面用于设置页和搜索面板，保存后立即生效。 */
@Composable
internal fun LogvarSourceManager(onChanged: () -> Unit = {}, refreshKey: Int = 0) {
    // refreshKey 变化（扫码推送 LogVar 后）重新读列表回填
    var sources by remember(refreshKey) { mutableStateOf(LogvarSources.load()) }
    var editing by remember { mutableStateOf<LogvarSource?>(null) }
    var editorOpen by remember { mutableStateOf(false) }

    fun save(updated: List<LogvarSource>) {
        LogvarSources.save(updated)
        sources = updated
        onChanged()
    }

    SettingsGroup(
        title = "LogVar 弹幕地址",
        footer = "填写 LogVar 服务的根地址，可添加多个，不限数量。弹幕优先级：① 上方影视车弹幕框填的 → ② 接口自带 → ③ 本列表第一个；前两处都没有时自动匹配才用本列表第一个。保存后也可在弹幕搜索的「自定义」中勾选接口。",
        action = "添加地址",
        onAction = { editing = null; editorOpen = true },
    ) {
        if (sources.isEmpty()) {
            SettingsBlock(divider = false) { Text("尚未添加 LogVar 地址，弹幕搜索的「自定义」里没有可选的源。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        sources.forEachIndexed { index, source ->
            SettingsRow(
                title = source.name,
                subtitle = source.url,
                divider = index > 0,
                onClick = { editing = source; editorOpen = true },
                trailing = {
                    IconButton(onClick = { save(sources.filterNot { it.id == source.id }) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "删除 ${source.name}")
                    }
                },
            )
        }
    }

    if (editorOpen) {
        val original = editing
        var name by remember(original) { mutableStateOf(original?.name.orEmpty()) }
        var url by remember(original) { mutableStateOf(original?.url.orEmpty()) }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editorOpen = false },
            title = { Text(if (original == null) "添加 LogVar 地址" else "编辑 LogVar 地址") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsTextField(name, { name = it }, placeholder = "名称（选填）")
                    Spacer(Modifier.height(12.dp))
                    SettingsTextField(
                        url, { url = it; error = null }, placeholder = "https://example.com",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Text("填写服务根地址，保留密钥等路径，不要填写搜索或弹幕请求的完整链接。", modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = { editorOpen = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    val normalized = LogvarSources.normalizeUrl(url)
                    when {
                        normalized == null -> error = "请填写有效的 http:// 或 https:// 服务根地址"
                        sources.any { it.id != original?.id && it.url == normalized } -> error = "该地址已存在"
                        else -> {
                            val label = name.trim().ifBlank { "LogVar 接口" }
                            val entry = original?.copy(name = label, url = normalized) ?: LogvarSources.create(label, normalized)
                            save(if (original == null) sources + entry else sources.map { if (it.id == entry.id) entry else it })
                            editorOpen = false
                        }
                    }
                }) { Text("保存") }
            },
        )
    }
}

@Composable
internal fun LogvarSourceManageDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("LogVar 弹幕接口管理") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                LogvarSourceManager(onChanged)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}
