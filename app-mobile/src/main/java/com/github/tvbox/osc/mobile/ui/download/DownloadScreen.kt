package com.github.tvbox.osc.mobile.ui.download

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.download.DownloadManager
import com.github.tvbox.osc.mobile.data.download.DownloadState
import com.github.tvbox.osc.mobile.data.download.DownloadTask

/**
 * 我的下载（截图式合并）：已下载/下载中分开，按剧一张卡
 * （海报+剧名+已下载X集·大小+管理），点卡片/管理进二级看每集。
 */
@Composable
fun DownloadScreen(onBack: () -> Unit, onPlayOffline: (DownloadTask) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DownloadManager.init(context) }
    val tasks by DownloadManager.tasks.collectAsStateWithLifecycle()
    var total by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tasks) { total = DownloadManager.totalSizeBytes() }
    // 0=已下载 1=下载中（含暂停/失败，方便继续）
    var tab by remember { mutableIntStateOf(0) }
    var selectedTitle by remember { mutableStateOf<String?>(null) }

    val doneTasks = tasks.filter { it.state == DownloadState.DONE }
    val activeTasks = tasks.filter { it.state != DownloadState.DONE }
    val tabTasks = if (tab == 0) doneTasks else activeTasks
    val groups = tabTasks.groupBy { it.title.ifBlank { "未命名" } }
    val selected = selectedTitle?.let { title -> groups[title]?.let { title to it } }
    LaunchedEffect(selectedTitle, groups.keys) {
        if (selectedTitle != null && selectedTitle !in groups) selectedTitle = null
    }
    BackHandler(enabled = selected != null) { selectedTitle = null }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (selected != null) selectedTitle = null else onBack() }) {
                Text("返回")
            }
            Column(Modifier.weight(1f)) {
                Text(if (selected != null) selected.first else "我的下载",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("共占用 ${DownloadManager.formatBytes(total)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected == null && doneTasks.isNotEmpty()) {
                TextButton(onClick = { DownloadManager.clearFinished() }) { Text("清空已完成") }
            }
        }

        if (selected != null) {
            EpisodeList(selected.second, onPlayOffline)
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("已下载" to doneTasks.size, "下载中" to activeTasks.size)
                    .forEachIndexed { index, (label, count) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { tab = index }
                                .padding(horizontal = 24.dp, vertical = 4.dp)) {
                            Text(if (count > 0) "$label $count" else label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal,
                                color = if (tab == index) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.size(width = 28.dp, height = 3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (tab == index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant))
                        }
                    }
            }
            if (groups.isEmpty()) {
                Text(if (tab == 0) "还没有已下载的。详情页选好集，点下载图标手动开启。"
                        else "没有下载中的任务。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(groups.entries.toList(), key = { it.key }) { (title, episodes) ->
                    ShowCard(title, episodes, done = tab == 0) { selectedTitle = title }
                }
            }
        }
    }
}

/** 按剧一张卡：海报 + 剧名 + 已下载X集·大小 + 管理按钮。 */
@Composable
private fun ShowCard(title: String, episodes: List<DownloadTask>, done: Boolean, onOpen: () -> Unit) {
    val poster = episodes.firstOrNull { it.poster.isNotBlank() }?.poster.orEmpty()
    val downloaded = episodes.sumOf { it.downloadedBytes }
    val totalSize = episodes.sumOf { maxOf(it.totalBytes, it.downloadedBytes) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 72.dp, height = 96.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            if (poster.isNotBlank()) {
                AsyncImage(model = poster, contentDescription = title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(title.take(1), style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(
                if (done) "已下载${episodes.size}集 · ${DownloadManager.formatBytes(downloaded)}"
                else "下载中${episodes.size}集 · ${DownloadManager.formatBytes(downloaded)} / ${DownloadManager.formatBytes(totalSize)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!done) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { if (totalSize > 0) (downloaded.toFloat() / totalSize).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = onOpen) { Text("管理") }
    }
}

/** 二级：每集离线播放/继续/暂停/删除，显示每集大小。 */
@Composable
private fun EpisodeList(episodes: List<DownloadTask>, onPlayOffline: (DownloadTask) -> Unit) {
    val sorted = episodes.sortedWith(compareBy(
        { Regex("\\d+").find(it.episodeName)?.value?.toIntOrNull() ?: Int.MAX_VALUE },
        { it.episodeName },
    ))
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("${episodes.size} 集 · ${DownloadManager.formatBytes(episodes.sumOf { it.downloadedBytes })}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f))
        TextButton(onClick = { episodes.forEach { DownloadManager.delete(it.id) } }) {
            Text("删除整剧")
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(sorted, key = { it.id }) { task ->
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
                Text("$status · ${DownloadManager.formatBytes(task.downloadedBytes)}" +
                    if (task.totalBytes > 0) " / ${DownloadManager.formatBytes(task.totalBytes)}" else "",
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
