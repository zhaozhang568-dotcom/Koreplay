package com.github.tvbox.osc.mobile.ui.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.data.download.DownloadManager
import com.github.tvbox.osc.mobile.data.download.DownloadState
import com.github.tvbox.osc.mobile.data.download.DownloadTask

/** 下载与缓存管理：手动下载列表、进度/暂停/续传、离线播放、占用清理。 */
@Composable
fun DownloadScreen(onBack: () -> Unit, onPlayOffline: (DownloadTask) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DownloadManager.init(context) }
    val tasks by DownloadManager.tasks.collectAsStateWithLifecycle()
    var total by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tasks) { total = DownloadManager.totalSizeBytes() }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回") }
            Column(Modifier.weight(1f)) {
                Text("下载与缓存", style = MaterialTheme.typography.titleLarge)
                Text("手动下载 · 共 ${formatBytes(total)} · 按剧分组存放",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (tasks.any { it.state == DownloadState.DONE }) {
                TextButton(onClick = { DownloadManager.clearFinished() }) { Text("清空已完成") }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (tasks.isEmpty()) {
            Text("还没有下载。详情页选好集，点「下载当前集」手动开启。",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // 按剧分组：同一部剧的各集放一组，组内按集号排序
        val groups = tasks.groupBy { it.title.ifBlank { "未命名" } }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(groups.entries.toList(), key = { it.key }) { (title, episodes) ->
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f))
                        Text("${episodes.size} 集 · ${formatBytes(episodes.sumOf { it.downloadedBytes })}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                    episodes.sortedWith(compareBy(
                        { Regex("\\d+").find(it.episodeName)?.value?.toIntOrNull() ?: Int.MAX_VALUE },
                        { it.episodeName },
                    )).forEach { task ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(task.episodeName.ifBlank { "正片" },
                                style = MaterialTheme.typography.titleMedium)
                            val status = when (task.state) {
                                DownloadState.QUEUED -> "排队中"
                                DownloadState.DOWNLOADING -> "下载中 ${(task.progress * 100).toInt()}%" +
                                    if (task.segmentsTotal > 0) "（${task.segmentsDone}/${task.segmentsTotal} 片）" else ""
                                DownloadState.PAUSED -> "已暂停 ${(task.progress * 100).toInt()}%"
                                DownloadState.DONE -> "已完成 · 可离线播放"
                                DownloadState.FAILED -> "失败：${task.error}"
                            }
                            Text("$status · ${formatBytes(task.downloadedBytes)}" +
                                if (task.totalBytes > 0) " / ${formatBytes(task.totalBytes)}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { task.progress },
                                modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                when (task.state) {
                                    DownloadState.DOWNLOADING, DownloadState.QUEUED ->
                                        OutlinedButton(onClick = { DownloadManager.pause(task.id) }) { Text("暂停") }
                                    DownloadState.PAUSED, DownloadState.FAILED ->
                                        Button(onClick = { DownloadManager.resume(task.id) }) { Text("继续下载") }
                                    DownloadState.DONE ->
                                        Button(onClick = { onPlayOffline(task) }) { Text("离线播放") }
                                }
                                OutlinedButton(onClick = { DownloadManager.delete(task.id) }) { Text("删除") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.2f GB".format(bytes / 1073741824.0)
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1048576.0)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
