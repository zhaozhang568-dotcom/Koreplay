package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.data.ApiLine

/** 新增 / 编辑接口弹窗，对应 T4ApiConfigPage 的 _showConfigDialog */
@Composable
fun ApiEditDialog(
    original: ApiLine?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var name by remember(original) { mutableStateOf(original?.name.orEmpty()) }
    var url by remember(original) { mutableStateOf(com.github.tvbox.osc.util.ApiLinkCrypto.maskForDisplay(original?.url.orEmpty())) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }
    val localConfig = com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigActions("选择点播配置文件") { api, fileName ->
        url = api
        urlError = null
        if (name.isBlank()) name = fileName
    }

    fun submit() {
        nameError = if (name.isBlank()) "给这条线路起个名字，方便在列表里认出来" else null
        urlError = if (url.isBlank()) "填写接口链接，或者选择一个本地配置文件" else null
        if (nameError == null && urlError == null) {
            val realUrl = if (url.trim() == com.github.tvbox.osc.util.ApiLinkCrypto.MASK) original?.url.orEmpty() else url.trim()
            onConfirm(name.trim(), realUrl)
            localConfig.onSaved(realUrl)
        }
    }

    SettingsFormDialog(
        icon = Icons.Rounded.Hub,
        iconColor = SettingsTint.Blue,
        title = if (original == null) "新增接口" else "编辑接口",
        subtitle = "支持 TVBox 配置链接、Node.js 接口和本地配置包",
        confirmText = if (original == null) "添加" else "保存",
        confirmEnabled = !localConfig.busy,
        onConfirm = ::submit,
        onDismiss = onDismiss,
    ) {
        SettingsFormField(
            label = "线路名称",
            value = name,
            onValueChange = { name = it; nameError = null },
            placeholder = "例如：家里用的",
            error = nameError,
            required = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        androidx.compose.foundation.layout.Column {
            SettingsFormField(
                label = "接口链接",
                value = url,
                onValueChange = { url = it; urlError = null },
                placeholder = "https://… 或本地路径",
                error = urlError,
                required = true,
                singleLine = false,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                trailing = if (url.isEmpty()) null else ({
                    IconButton(onClick = { url = "" }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Cancel, "清空", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                    }
                }),
            )
            LocalConfigReadMode(
                mode = localConfig.mode,
                onModeChange = localConfig.onModeChange,
                enabled = !localConfig.busy,
                modifier = Modifier.padding(top = 14.dp),
            )
            ConfigSourceActions(
                modifier = Modifier.padding(top = 10.dp),
                localEnabled = !localConfig.busy,
                onPaste = {
                    val text = clipboard.getText()?.text
                    if (text.isNullOrBlank()) {
                        Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                    } else {
                        url = text.trim()
                        urlError = null
                    }
                },
                onLocal = localConfig.choose,
            )
        }
        SettingsFormHint(
            "“本地配置”按上方方式读取所选文件。导入副本时如需 jar、py 等配套资源，会提示选择完整文件夹。" +
                "两种读取方式都支持长按首页左上角强制刷新。",
            tags = listOf("JSON", "Node.js", "clan://", "本地"),
        )
    }
}
