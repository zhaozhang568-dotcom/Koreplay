package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Cancel

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.github.tvbox.osc.mobile.data.backup.WebDavAutoBackup
import com.github.tvbox.osc.mobile.data.backup.WebDavBackupClient
import com.github.tvbox.osc.mobile.data.backup.WebDavBackupRunner
import com.orhanobut.hawk.Hawk
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WebDavStage { Edit, ConfirmUpload, Busy, Preview, Restored }
internal enum class BackupIntervalUnit(val label: String, val minutes: Long) {
    Minutes("分钟", 1), Hours("小时", 60), Days("天", 1440);

    companion object {
        fun forMinutes(minutes: Long): BackupIntervalUnit = when {
            minutes % Days.minutes == 0L -> Days
            minutes % Hours.minutes == 0L -> Hours
            else -> Minutes
        }
    }
}

internal data class WebDavUiState(
    val stage: WebDavStage = WebDavStage.Edit,
    val message: String = "",
    val messageIsError: Boolean = false,
    val summary: BackupSummary? = null,
    val restoring: Boolean = false,
)

class WebDavBackupViewModel(application: Application) : AndroidViewModel(application) {
    var address by mutableStateOf(Hawk.get("webdav_backup_directory", ""))
    var username by mutableStateOf(Hawk.get("webdav_backup_username", ""))
    // 和地址/用户名一样存在本机 Hawk 里——这个项目本来就用 Hawk 存 TMDB/Trakt 的 token，
    // 没有额外加密层，WebDAV 密码存在这里安全级别是一致的，没必要让用户每次都重新输一遍。
    var password by mutableStateOf(Hawk.get("webdav_backup_password", ""))
    var automaticBackup by mutableStateOf(WebDavAutoBackup.enabled)
    internal var intervalUnit by mutableStateOf(BackupIntervalUnit.forMinutes(WebDavAutoBackup.intervalMinutes))
    var intervalAmount by mutableStateOf((WebDavAutoBackup.intervalMinutes / intervalUnit.minutes).toString())
    internal var state by mutableStateOf(WebDavUiState())
        private set
    private val client = WebDavBackupClient()
    private var operation: Job? = null
    private var pendingArchive: File? = null

    fun dismiss(): Boolean {
        if (state.restoring || state.stage == WebDavStage.Restored) return false
        operation?.cancel()
        clearPreview()
        state = WebDavUiState()
        automaticBackup = WebDavAutoBackup.enabled
        intervalUnit = BackupIntervalUnit.forMinutes(WebDavAutoBackup.intervalMinutes)
        intervalAmount = (WebDavAutoBackup.intervalMinutes / intervalUnit.minutes).toString()
        return true
    }

    fun back() {
        clearPreview()
        state = WebDavUiState()
    }

    fun confirmUpload() {
        if (connection() != null) state = WebDavUiState(WebDavStage.ConfirmUpload)
    }

    fun test() {
        val connection = connection() ?: return
        execute("正在连接 WebDAV…") {
            client.test(connection)
            WebDavUiState(message = "目录连接成功。上传需要写入权限，下载需要已有云端备份。")
        }
    }

    fun upload() {
        if (state.stage != WebDavStage.ConfirmUpload) return
        val connection = connection() ?: return
        execute("正在生成并上传备份…") {
            WebDavBackupRunner.upload(getApplication(), connection)
            WebDavUiState(message = "已上传。其他设备填写同一目录后，选择“下载恢复”即可导入。")
        }
    }

    fun saveAutomaticBackup() {
        if (operation?.isActive == true) return
        val amount = intervalAmount.toLongOrNull()
        val minutes = amount?.takeIf { it > 0 && it <= WebDavAutoBackup.MAX_INTERVAL_MINUTES / intervalUnit.minutes }
            ?.times(intervalUnit.minutes)
        if (automaticBackup && (minutes == null || minutes < WebDavAutoBackup.MIN_INTERVAL_MINUTES)) {
            state = WebDavUiState(message = "请输入 15 分钟至 365 天之间的备份间隔", messageIsError = true)
            return
        }
        if (automaticBackup && connection() == null) return
        try {
            WebDavAutoBackup.configure(
                getApplication(), automaticBackup,
                if (automaticBackup) requireNotNull(minutes) else WebDavAutoBackup.intervalMinutes,
            )
            state = WebDavUiState(message = if (automaticBackup) {
                "已开启自动备份，每 $intervalAmount ${intervalUnit.label}上传一次。系统可能根据网络和省电状态延后执行。"
            } else "已关闭自动备份，仍可手动上传。")
        } catch (error: Exception) {
            state = WebDavUiState(message = error.message ?: "无法保存自动备份设置，请稍后重试", messageIsError = true)
        }
    }

    fun download() {
        val connection = connection() ?: return
        execute("正在下载并检查备份…") {
            val context = getApplication<Application>()
            val archive = client.download(connection, context.cacheDir)
            try {
                val summary = LocalBackupManager.inspect(context, Uri.fromFile(archive))
                pendingArchive = archive
                WebDavUiState(WebDavStage.Preview, summary = summary)
            } catch (error: Throwable) {
                archive.delete()
                throw error
            }
        }
    }

    fun restore() {
        if (state.stage != WebDavStage.Preview) return
        val archive = pendingArchive ?: return
        execute("正在恢复，请稍候…", restoring = true) {
            try {
                LocalBackupManager.restore(getApplication(), Uri.fromFile(archive))
                BackupSyncStatus.recordWebDavSync()
                WebDavUiState(WebDavStage.Restored)
            } finally {
                clearPreview()
            }
        }
    }

    private fun connection(): WebDavBackupClient.Connection? = try {
        WebDavBackupClient.Connection(address, username, password).also {
            WebDavAutoBackup.saveConnection(getApplication(), it)
            BackupSyncStatus.setWebDavAddress(address.trim())
        }
    } catch (error: Exception) {
        state = WebDavUiState(message = error.message.orEmpty(), messageIsError = true)
        null
    }

    private fun execute(message: String, restoring: Boolean = false, action: suspend () -> WebDavUiState) {
        if (operation?.isCompleted == false) return
        state = WebDavUiState(WebDavStage.Busy, message, restoring = restoring)
        operation = viewModelScope.launch {
            try {
                state = withContext(Dispatchers.IO) { action() }
                if (state.stage == WebDavStage.Restored) restartAfterRestore(getApplication())
            } catch (error: CancellationException) {
                clearPreview()
                state = WebDavUiState()
                throw error
            } catch (error: Exception) {
                clearPreview()
                state = WebDavUiState(
                    message = error.message?.takeIf { it.isNotBlank() } ?: "操作失败，请检查网络和 WebDAV 设置",
                    messageIsError = true,
                )
            }
        }
    }

    private fun clearPreview() {
        pendingArchive?.delete()
        pendingArchive = null
    }

    override fun onCleared() {
        clearPreview()
        super.onCleared()
    }
}

/*
 * WebDAV 备份与恢复：原来是一个 AlertDialog 套五个 stage（Edit/ConfirmUpload/Busy/Preview/Restored），
 * 用的是系统默认的 OutlinedTextField + 一排 TextButton，跟设置页其余地方的高级感完全脱节——现在统一换成
 * SettingsFormDialog + SettingsFormField 这一套（和「新增接口」弹窗同源），配色、圆角、间距全部对齐。
 *
 * Edit 阶段的三个操作（测试/上传/下载）不再是弹窗默认底栏的两个按钮，底栏只留一个「关闭」；
 * 三个真正的操作挪进内容区，用「次要按钮 + 主按钮」的层级摆开，一眼能分出测试是轻量操作、
 * 上传下载才是有后果的操作。
 */
@Composable
fun WebDavBackupDialog(onDismiss: () -> Unit) {
    val model: WebDavBackupViewModel = viewModel()
    val state = model.state
    val automaticStatus by WebDavAutoBackup.status.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && model.state.stage == WebDavStage.Restored) {
                restartAfterRestore(model.getApplication())
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val dismiss = { if (model.dismiss()) onDismiss() }

    when (state.stage) {
        WebDavStage.Edit -> SettingsFormDialog(
            icon = Icons.Rounded.CloudSync,
            iconColor = SettingsTint.Indigo,
            title = "WebDAV 备份与同步",
            subtitle = "一台设备上传，其它设备下载即可同步",
            confirmText = "关闭",
            onConfirm = dismiss,
            dismissText = null,
            onDismiss = dismiss,
        ) {
            SettingsFormField(
                label = "WebDAV 目录地址",
                value = model.address,
                onValueChange = { model.address = it },
                placeholder = "https://example.com/dav/koreplay",
                required = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                trailing = { Icon(Icons.Rounded.Public, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
            )
            SettingsFormField(
                label = "用户名",
                value = model.username,
                onValueChange = { model.username = it },
                placeholder = "可选",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                trailing = { Icon(Icons.Rounded.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
            )
            SettingsFormField(
                label = "密码 / 应用专用密码",
                value = model.password,
                onValueChange = { model.password = it },
                placeholder = "保存后下次自动填入",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                trailing = if (model.password.isEmpty()) {
                    { Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) }
                } else {
                    {
                        androidx.compose.material3.IconButton(onClick = { model.password = "" }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Cancel, "清空", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                        }
                    }
                },
            )

            if (state.message.isNotBlank()) {
                SettingsFormHint(
                    state.message,
                    icon = if (state.messageIsError) Icons.Rounded.ErrorOutline else Icons.Rounded.CloudDone,
                    tags = listOf(if (state.messageIsError) "操作失败" else "操作成功"),
                )
            }

            SettingsFormChips {
                SettingsFormChip(Icons.Rounded.CloudSync, "测试连接", onClick = model::test,
                    modifier = Modifier.settingsSearchAnchor("测试连接"))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSecondaryButton(
                    text = "下载恢复",
                    icon = Icons.Rounded.Restore,
                    modifier = Modifier.weight(1f),
                    onClick = model::download,
                )
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    SettingsPrimaryButton(text = "上传备份", onClick = model::confirmUpload)
                }
            }

            Text(
                "目录、用户名和密码保存在本机，用于手动上传及自动备份。",
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            SettingsSwitchRow(
                title = "自动备份",
                checked = model.automaticBackup,
                onCheckedChange = { model.automaticBackup = it },
                subtitle = "按间隔将本机数据上传到此目录",
                divider = false,
            )
            if (model.automaticBackup) {
                SettingsFormField(
                    label = "备份间隔",
                    value = model.intervalAmount,
                    onValueChange = { model.intervalAmount = it },
                    placeholder = "例如：1",
                    supporting = "最短 15 分钟，最长 365 天",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BackupIntervalUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = model.intervalUnit == unit,
                            onClick = { model.intervalUnit = unit },
                            label = { Text(unit.label) },
                        )
                    }
                }
                Text(
                    "保存并启用后会自动覆盖目录中的同名云端备份。建议只让一台设备自动上传，其它设备按需下载恢复。网络不可用时等待连接，实际执行时间由系统安排。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingsSecondaryButton(
                text = "保存自动备份设置",
                icon = Icons.Rounded.Schedule,
                onClick = model::saveAutomaticBackup,
            )
            val backupTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            Text(
                automaticStatus.lastSuccessAt?.let { at ->
                    "上次自动备份成功：${backupTimeFormat.format(Date(at))}"
                } ?: "尚未自动备份成功",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            automaticStatus.lastAttemptAt
                ?.takeIf { it != automaticStatus.lastSuccessAt }
                ?.let { at ->
                    Text(
                        "上次自动备份尝试：${backupTimeFormat.format(Date(at))}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            if (model.automaticBackup) {
                val intervalMillis = WebDavAutoBackup.intervalMinutes * 60_000L
                val lastSuccessAt = automaticStatus.lastSuccessAt
                if (lastSuccessAt == null || System.currentTimeMillis() - lastSuccessAt >= intervalMillis) {
                    SettingsFormHint(
                        "已超过备份间隔未成功：打开应用后会自动补备一次，失败也会自动重试；" +
                            "若仍不备份，请在系统设置里给本应用开后台/自启动放行并忽略电池优化。",
                        icon = Icons.Rounded.Schedule,
                    )
                }
            }
            automaticStatus.lastError?.let { error ->
                SettingsFormHint("上次自动备份失败：$error", icon = Icons.Rounded.ErrorOutline)
            }
        }

        WebDavStage.ConfirmUpload -> SettingsFormDialog(
            icon = Icons.Rounded.WarningAmber,
            iconColor = SettingsTint.Amber,
            title = "上传并覆盖云端备份？",
            confirmText = "覆盖并上传",
            onConfirm = model::upload,
            dismissText = "取消",
            onDismiss = model::back,
        ) {
            Text(
                "将把本机的接口配置、收藏、播放历史和设置打包上传到 ${WebDavBackupClient.FILE_NAME}，" +
                    "覆盖该目录下原有的同名备份，且无法撤销。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }

        WebDavStage.Busy -> SettingsFormDialog(
            icon = Icons.Rounded.CloudSync,
            iconColor = SettingsTint.Blue,
            title = state.message,
            subtitle = "请不要离开此页面",
            confirmText = "处理中",
            confirmEnabled = false,
            loading = true,
            dismissText = null,
            onConfirm = {},
            onDismiss = {},
        ) {
            Text(
                if (state.restoring) "完成后会自动重新启动应用。" else "完成后会在这里显示结果。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
        }

        WebDavStage.Preview -> {
            val summary = requireNotNull(state.summary)
            SettingsFormDialog(
                icon = Icons.Rounded.Restore,
                iconColor = SettingsTint.Green,
                title = "恢复这个云端备份？",
                confirmText = "恢复并重启",
                onConfirm = model::restore,
                dismissText = "取消",
                onDismiss = model::back,
            ) {
                BackupSummaryCard(summary)
                SettingsFormHint(
                    "将覆盖本机接口、收藏、历史与设置，且无法撤销。Trakt 追更和进度会保留，账号需重新连接，自定义中转需重新设置。恢复完成后会自动重启应用，自动备份需在本机重新开启。",
                    icon = Icons.Rounded.ErrorOutline,
                    tags = listOf("即将覆盖"),
                )
            }
        }

        WebDavStage.Restored -> SettingsFormDialog(
            icon = Icons.Rounded.CloudDone,
            iconColor = SettingsTint.Green,
            title = "恢复完成",
            subtitle = "数据已恢复",
            confirmText = "重新启动",
            onConfirm = { restartAfterRestore(model.getApplication()) },
            dismissText = null,
            // 必须重启才能让恢复的数据生效，背景点击/返回键在这里不应该关闭对话框
            onDismiss = {},
        ) {
            Text(
                "点击“重新启动”完成本次恢复，应用会立即重启一次。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }
    }
}
