package com.github.tvbox.osc.mobile.ui.library

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.PosterOverrideStore
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormChip
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormChips
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormField
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormHint
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import kotlinx.coroutines.launch

/** 收藏 / 历史的「换海报」弹窗：相册选图、贴图片链接，或恢复默认。 */
@Composable
internal fun PosterOverrideDialog(
    name: String,
    sourceKey: String,
    vodId: String,
    hasCustomPoster: Boolean,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val title = remember(name) { libraryDisplayTitle(name).ifBlank { name } }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            saving = true
            error = null
            scope.launch {
                val ok = PosterOverrideStore.saveLocal(context, sourceKey, vodId, uri)
                saving = false
                if (ok) {
                    Toast.makeText(context, "海报已更换", Toast.LENGTH_SHORT).show()
                    onChanged()
                    onDismiss()
                } else {
                    error = "图片读取失败，换一张试试"
                }
            }
        }
    }

    SettingsFormDialog(
        icon = Icons.Rounded.PhotoLibrary,
        iconColor = SettingsTint.Indigo,
        title = "换海报",
        subtitle = "给「$title」设置一张自定义封面",
        confirmText = "用链接保存",
        confirmEnabled = url.isNotBlank() && !saving,
        loading = saving,
        loadingText = "处理中…",
        onDismiss = onDismiss,
        onConfirm = {
            val value = url.trim()
            when {
                !PosterOverrideStore.isSupportedImageValue(value) -> error = "请填 http(s) 图片链接或 data:image 链接"
                PosterOverrideStore.setUrl(sourceKey, vodId, value) -> {
                    Toast.makeText(context, "海报已更换", Toast.LENGTH_SHORT).show()
                    onChanged()
                    onDismiss()
                }
                else -> error = "链接保存失败，请重试"
            }
        },
    ) {
        SettingsFormHint("从相册选的图会自动压到最长边 1440 像素，存在应用私有目录，不占相册；也可以贴图片链接。")
        SettingsFormChips {
            SettingsFormChip(
                icon = Icons.Rounded.PhotoLibrary,
                text = "从相册选一张",
                onClick = { pickImage.launch("image/*") },
                enabled = !saving,
            )
        }
        SettingsFormField(
            label = "图片链接",
            value = url,
            onValueChange = { url = it; error = null },
            placeholder = "https://… 或 data:image/…",
            error = error,
            supporting = "支持 http(s) 图片地址或 data:image 内联图",
            enabled = !saving,
        )
        if (hasCustomPoster) {
            Text(
                "恢复默认海报",
                color = MaterialTheme.colorScheme.error,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable(enabled = !saving) {
                        PosterOverrideStore.clear(sourceKey, vodId)
                        Toast.makeText(context, "已恢复默认海报", Toast.LENGTH_SHORT).show()
                        onChanged()
                        onDismiss()
                    }
                    .padding(vertical = 4.dp),
            )
        }
    }
}
