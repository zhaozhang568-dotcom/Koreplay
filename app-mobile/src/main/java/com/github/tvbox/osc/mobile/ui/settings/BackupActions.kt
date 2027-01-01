package com.github.tvbox.osc.mobile.ui.settings

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.data.backup.BackupSummary
import com.github.tvbox.osc.mobile.data.backup.LocalBackupManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BackupActions(val backup: () -> Unit, val restore: () -> Unit)

sealed interface BackupUiState {
    data object Idle : BackupUiState
    data class Busy(val message: String) : BackupUiState
    data class Preview(val uri: Uri, val name: String, val summary: BackupSummary) : BackupUiState
    data class Saved(val name: String, val summary: BackupSummary) : BackupUiState
    data object Restored : BackupUiState
    data class Failed(val title: String, val message: String) : BackupUiState
}

class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state = mutableState.asStateFlow()

    fun dismiss() {
        if (state.value !is BackupUiState.Busy && state.value != BackupUiState.Restored) {
            mutableState.value = BackupUiState.Idle
        }
    }

    fun pickerUnavailable() {
        mutableState.value = BackupUiState.Failed("无法选择文件", "未找到系统文件选择器")
    }

    fun backup(uri: Uri) = execute("正在备份…", "备份失败") { context ->
        val summary = LocalBackupManager.export(context, uri)
        BackupUiState.Saved(documentName(context, uri), summary).also {
            BackupSyncStatus.recordLocalBackup()
        }
    }

    fun inspect(uri: Uri) = execute("正在检查备份…", "备份文件不可用") { context ->
        val summary = LocalBackupManager.inspect(context, uri)
        BackupUiState.Preview(uri, documentName(context, uri), summary)
    }

    fun restore() {
        val preview = state.value as? BackupUiState.Preview ?: return
        execute("正在恢复，请稍候…", "恢复失败") { context ->
            LocalBackupManager.restore(context, preview.uri)
            BackupUiState.Restored.also {
                BackupSyncStatus.recordLocalRestore()
            }
        }
    }

    private fun execute(busy: String, failure: String, action: (Context) -> BackupUiState) {
        if (state.value is BackupUiState.Busy || state.value == BackupUiState.Restored) return
        mutableState.value = BackupUiState.Busy(busy)
        viewModelScope.launch {
            mutableState.value = try {
                withContext(Dispatchers.IO) { action(getApplication<Application>()) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("LocalBackup", failure, error)
                BackupUiState.Failed(failure, error.message?.takeIf { it.isNotBlank() } ?: "文件读写失败，请重试")
            }
            // 恢复结束立即退出旧进程，避免旧任务继续写回内存中的设置。
            if (state.value == BackupUiState.Restored) restartAfterRestore(getApplication())
        }
    }

    private fun documentName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "影视车备份"
}

@Composable
fun rememberBackupActions(): BackupActions {
    val context = LocalContext.current
    val model: BackupViewModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model, context) {
        val observer = LifecycleEventObserver { _, event ->
            // 后台启动被系统拦截时，回到前台后再次完成重启。
            if (event == Lifecycle.Event.ON_RESUME && model.state.value == BackupUiState.Restored) {
                restartAfterRestore(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.yingshiche.backup")) { uri ->
        uri?.let(model::backup)
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::inspect)
    }

    if (state != BackupUiState.Idle) {
        when (val current = state) {
            BackupUiState.Idle -> Unit
            is BackupUiState.Busy -> SettingsFormDialog(
                icon = Icons.Rounded.Backup,
                iconColor = SettingsTint.Blue,
                title = current.message,
                subtitle = "请不要离开此页面",
                confirmText = "处理中",
                confirmEnabled = false,
                loading = true,
                dismissText = null,
                onConfirm = {},
                onDismiss = {},
            ) {
                Text("完成后会在这里显示结果。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            is BackupUiState.Preview -> SettingsFormDialog(
                icon = Icons.Rounded.Restore,
                iconColor = SettingsTint.Green,
                title = "恢复这个备份？",
                subtitle = current.name,
                confirmText = "恢复并重启",
                onConfirm = model::restore,
                dismissText = "取消",
                onDismiss = model::dismiss,
            ) {
                BackupSummaryCard(current.summary)
                SettingsFormHint(
                    "将覆盖当前接口、收藏、历史和设置，且无法撤销。Trakt 追更和进度会保留，账号需重新连接，自定义中转需重新设置。恢复完成后会自动重启应用。",
                    icon = Icons.Rounded.ErrorOutline,
                    tags = listOf("即将覆盖"),
                )
            }
            is BackupUiState.Saved -> SettingsFormDialog(
                icon = Icons.Rounded.CloudDone,
                iconColor = SettingsTint.Green,
                title = "备份已保存",
                subtitle = current.name,
                confirmText = "完成",
                onConfirm = model::dismiss,
                dismissText = null,
                onDismiss = model::dismiss,
            ) {
                Text(
                    "已保存接口配置、收藏、播放历史和设置。以后可以在“本地恢复”里选择这份文件重新导入。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
            BackupUiState.Restored -> SettingsFormDialog(
                icon = Icons.Rounded.CloudDone,
                iconColor = SettingsTint.Green,
                title = "恢复完成",
                subtitle = "数据已恢复",
                confirmText = "重新启动",
                onConfirm = { restartAfterRestore(context) },
                dismissText = null,
                // 恢复完成后必须重启才能让新数据生效，背景点击/返回键在这里不应该关闭对话框
                onDismiss = {},
            ) {
                Text(
                    "点击“重新启动”完成本次恢复，应用会立即重启一次。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
            is BackupUiState.Failed -> SettingsFormDialog(
                icon = Icons.Rounded.ErrorOutline,
                iconColor = SettingsTint.Red,
                title = current.title,
                confirmText = "知道了",
                onConfirm = model::dismiss,
                dismissText = null,
                onDismiss = model::dismiss,
            ) {
                Text(current.message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
    }

    return remember(model, exportPicker, importPicker) {
        BackupActions(
            backup = {
                try {
                    val time = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    exportPicker.launch("Yingshiche_$time.yingshichebackup")
                } catch (_: ActivityNotFoundException) {
                    model.pickerUnavailable()
                }
            },
            restore = {
                try {
                    importPicker.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    model.pickerUnavailable()
                }
            },
        )
    }
}

private fun formatBackupTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))

/**
 * 备份内容摘要卡：时间 + 三个关键数字一行，恢复确认弹窗（本地和 WebDAV 共用）统一用这个展示，
 * 不再是几行平铺的纯文本。
 */
@Composable
internal fun BackupSummaryCard(summary: BackupSummary) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.onSurface.copy(alpha = 0.035f))
            .padding(14.dp),
    ) {
        Text(formatBackupTime(summary.createdAt), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            BackupSummaryStat("${summary.collections}", "收藏")
            BackupSummaryStat("${summary.records}", "播放历史")
            BackupSummaryStat("${summary.preferences}", "设置项")
        }
    }
}

@Composable
private fun BackupSummaryStat(value: String, label: String) {
    Column {
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = settingsAccent())
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
