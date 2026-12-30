package com.github.tvbox.osc.mobile.ui.library

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.data.isGenericPushTitle
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormField
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormHint
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint

private const val MAX_FAVORITE_NAME_LENGTH = 80

/** 收藏条目的「重命名」弹窗：支持任意收藏（含推送视频）自定义显示名称。 */
@Composable
internal fun FavoriteRenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onSave: (String, (Boolean) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val displayCurrent = remember(currentName) { libraryDisplayTitle(currentName).ifBlank { currentName.trim() } }
    val genericInitial = remember(currentName) { isGenericPushTitle(currentName) }
    var text by remember(currentName) { mutableStateOf(if (genericInitial) "" else displayCurrent) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val submit: () -> Unit = submit@{
        if (saving) return@submit
        val trimmed = text.trim()
        when {
            trimmed.isEmpty() -> error = "请输入名称"
            trimmed.length > MAX_FAVORITE_NAME_LENGTH -> error = "名称最多 $MAX_FAVORITE_NAME_LENGTH 个字符"
            else -> {
                saving = true
                error = null
                onSave(trimmed) { ok ->
                    saving = false
                    if (ok) {
                        Toast.makeText(context, "已重命名为「$trimmed」", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    } else {
                        error = "保存失败，请重试"
                    }
                }
            }
        }
    }

    SettingsFormDialog(
        icon = Icons.Rounded.Edit,
        iconColor = SettingsTint.Blue,
        title = "重命名",
        subtitle = if (displayCurrent.isNotBlank()) "当前名称：$displayCurrent" else "自定义这条收藏的显示名称",
        confirmText = "保存",
        confirmEnabled = text.trim().isNotEmpty() && !saving,
        loading = saving,
        loadingText = "保存中…",
        onDismiss = onDismiss,
        onConfirm = submit,
    ) {
        if (genericInitial) {
            SettingsFormHint("给推送视频起个真实片名后，不仅更好辨认，点击时也能直接用于 TMDB 匹配。")
        }
        SettingsFormField(
            label = "收藏名称",
            value = text,
            onValueChange = {
                text = it.take(MAX_FAVORITE_NAME_LENGTH)
                error = null
            },
            placeholder = "输入影片名称",
            supporting = "最多 $MAX_FAVORITE_NAME_LENGTH 字，会随本地备份一起保存",
            error = error,
            required = true,
            enabled = !saving,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.testTag("favorite-rename-input"),
            trailing = if (text.isNotEmpty()) {
                {
                    Icon(
                        Icons.Rounded.Clear,
                        contentDescription = "清空",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(enabled = !saving) { text = ""; error = null },
                    )
                }
            } else {
                null
            },
        )
    }
}
