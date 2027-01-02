package com.github.tvbox.osc.mobile.ui.download

import androidx.activity.compose.BackHandler
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.tvbox.osc.mobile.data.download.DownloadManager
import com.github.tvbox.osc.mobile.data.download.DownloadState
import com.github.tvbox.osc.mobile.data.download.DownloadTask

/**
 * 我的下载（照搬截图）：居中标题+编辑，已下载/下载中页签，分类横滑，
 * 按剧一张卡（海报带分类角标+剧名+已下载X集·大小+管理），
 * 底部已占用/可用空间。点卡片/管理进二级看每集；编辑可多选整剧删除。
 */
@Composable
fun DownloadScreen(onBack: () -> Unit, onPlayOffline: (DownloadTask) -> Unit, embedded: Boolean = false) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DownloadManager.init(context) }
    val tasks by DownloadManager.tasks.collectAsStateWithLifecycle()
    var total by remember { mutableLongStateOf(0L) }
    var available by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tasks) {
        // 扫下载目录算占用放后台：下载进度每更新一次都会触发，不能在主线程扫盘
        val (t, a) = withContext(Dispatchers.IO) {
            DownloadManager.totalSizeBytes() to runCatching {
                val dir = context.getExternalFilesDir(null) ?: context.filesDir
                StatFs(dir.absolutePath).availableBytes
            }.getOrDefault(0L)
        }
        total = t; available = a
    }
    // 0=已下载 1=下载中（含暂停/失败，方便继续）
    var tab by remember { mutableIntStateOf(0) }
    var category by remember { mutableStateOf("全部") }
    var selectedTitle by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }

    val doneTasks = tasks.filter { it.state == DownloadState.DONE }
    val activeTasks = tasks.filter { it.state != DownloadState.DONE }
    val tabTasks = if (tab == 0) doneTasks else activeTasks
    val allGroups = tabTasks.groupBy { it.title.ifBlank { "未命名" } }
    // 分类横滑：固定分类常驻，有漫剧/纪录片等额外分类时跟在后面
    val present = allGroups.values.map { categoryOf(it) }.filter { it.isNotBlank() }.toSet()
    val categories = listOf("全部", "短剧", "电影", "电视剧", "动漫", "综艺") +
        listOf("漫剧", "纪录片").filter { it in present }
    val groups = if (category == "全部") allGroups
        else allGroups.filterValues { categoryOf(it) == category }
    // 二级看全部集（不分已下载/下载中）：下载中那集下完不会被踢回列表，
    // 能直接在二级里离线播放
    val selected = selectedTitle?.let { title ->
        tasks.filter { it.title.ifBlank { "未命名" } == title }
            .takeIf { it.isNotEmpty() }?.let { title to it }
    }
    LaunchedEffect(selectedTitle, tasks) {
        if (selectedTitle != null && selected == null) selectedTitle = null
    }
    // 切页签后当前分类不存在（如漫剧只在已下载有）时回全部，别停在无入口的空列表
    LaunchedEffect(categories) {
        if (category !in categories) category = "全部"
    }
    // 编辑勾选只保留当前列表里还存在的剧，计数不含看不见的
    LaunchedEffect(groups.keys) {
        if (checked.isNotEmpty()) checked = checked.intersect(groups.keys)
    }
    BackHandler(enabled = selected != null || editing) {
        if (selected != null) selectedTitle = null
        else { editing = false; checked = emptySet() }
    }

    Column(Modifier.fillMaxSize()
        .then(if (embedded) Modifier else Modifier.statusBarsPadding())
        .padding(horizontal = 16.dp)) {
        // 顶栏：<  我的下载（居中）  编辑
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            // 嵌入离线下载页「旧任务」页签时不显示返回箭头（靠页签切回），二级/编辑照常
            if (!embedded || selected != null || editing) {
                Text("‹", fontSize = 30.sp,
                    modifier = Modifier.align(Alignment.CenterStart)
                        .clickable {
                            if (selected != null) selectedTitle = null
                            else if (editing) { editing = false; checked = emptySet() }
                            else onBack()
                        }
                        .padding(horizontal = 6.dp))
            }
            Text(if (selected != null) selected.first else "我的下载",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 64.dp))
            if (selected == null) {
                Text(if (editing) "完成" else "编辑",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.CenterEnd)
                        .clickable {
                            editing = !editing
                            if (!editing) checked = emptySet()
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp))
            }
        }

        if (selected != null) {
            Box(Modifier.weight(1f)) { EpisodeList(selected.second, onPlayOffline) }
        } else {
            // 页签：已下载 / 下载中，选中粗体+下划线
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("已下载", "下载中").forEachIndexed { index, label ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable {
                                tab = index; checked = emptySet()
                            }
                            .padding(horizontal = 28.dp, vertical = 4.dp)) {
                        Text(label, fontSize = 19.sp,
                            fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal,
                            color = if (tab == index) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.size(width = 30.dp, height = 3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (tab == index) MaterialTheme.colorScheme.onSurface
                                else Color.Transparent))
                    }
                }
            }
            // 分类横滑：选中浅橙底橙字，未选中浅灰
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                categories.forEach { name ->
                    val selectedChip = category == name
                    Box(Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (selectedChip) Color(0xFFFF7A1A).copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { category = name; checked = emptySet() }
                        .padding(horizontal = 20.dp, vertical = 9.dp)) {
                        Text(name, fontSize = 16.sp,
                            fontWeight = if (selectedChip) FontWeight.Bold else FontWeight.Normal,
                            color = if (selectedChip) Color(0xFFFF7A1A)
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (groups.isEmpty()) {
                Text(when {
                        allGroups.isNotEmpty() -> "这个分类下还没有下载。"
                        tab == 0 -> "还没有旧任务。新下载在详情页选集区点下载添加，任务在「任务 / 已完成」页签里。"
                        else -> "没有下载中的任务。"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp))
            }
            LazyColumn(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(groups.entries.toList(), key = { it.key }) { (title, episodes) ->
                    ShowCard(title, episodes, done = tab == 0,
                        editing = editing, checked = title in checked,
                        onToggleCheck = {
                            checked = if (title in checked) checked - title else checked + title
                        }) { selectedTitle = title }
                }
            }
            if (editing) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        checked = if (checked.size == groups.size) emptySet()
                            else groups.keys.toSet()
                    }) { Text(if (checked.size == groups.size && groups.isNotEmpty()) "取消全选" else "全选") }
                    if (tab == 0 && doneTasks.isNotEmpty()) {
                        TextButton(onClick = {
                            DownloadManager.clearFinished()
                            editing = false; checked = emptySet()
                        }) { Text("清空已完成") }
                    }
                    TextButton(enabled = checked.isNotEmpty(), onClick = {
                        checked.forEach { title ->
                            allGroups[title]?.forEach { DownloadManager.delete(it.id) }
                        }
                        checked = emptySet(); editing = false
                    }) {
                        Text("删除所选${if (checked.isNotEmpty()) "（${checked.size}）" else ""}",
                            color = if (checked.isNotEmpty()) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // 底部：已占用 / 可用空间
            Text("已占用 ${if (total > 0) DownloadManager.formatBytes(total) else "0 B"} / " +
                    "可用空间 ${DownloadManager.formatBytes(available)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .padding(top = 6.dp, bottom = 14.dp))
        }
    }
}

/** 一部剧的分类：任务存了分类用存的；旧任务没存时按集数/单集大小保守推断，认不出返回空（只进全部）。 */
private fun categoryOf(episodes: List<DownloadTask>): String {
    episodes.firstOrNull { it.category.isNotBlank() }?.let {
        // 存的是题材等认不出的分类时不带角标，只进全部（角标必须有对应分类入口）
        return DownloadManager.normalizeCategory(it.category)
    }
    val sizes = episodes.map { maxOf(it.totalBytes, it.downloadedBytes) }.filter { it > 0 }
    if (sizes.isEmpty()) return ""
    val avg = sizes.average()
    return when {
        episodes.size >= 2 && avg < 120L * 1024 * 1024 -> "短剧"
        episodes.size >= 2 -> "电视剧"
        avg > 300L * 1024 * 1024 -> "电影"
        else -> ""
    }
}

/** 按剧一张卡：海报（带分类角标）+ 剧名 + 已下载X集·大小 + 管理按钮。 */
@Composable
private fun ShowCard(title: String, episodes: List<DownloadTask>, done: Boolean,
    editing: Boolean = false, checked: Boolean = false,
    onToggleCheck: () -> Unit = {}, onOpen: () -> Unit) {
    val poster = episodes.firstOrNull { it.poster.isNotBlank() }?.poster.orEmpty()
    val downloaded = episodes.sumOf { it.downloadedBytes }
    val totalSize = episodes.sumOf { maxOf(it.totalBytes, it.downloadedBytes) }
    Row(Modifier.fillMaxWidth()
            .clickable { if (editing) onToggleCheck() else onOpen() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (editing) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(12.dp))
                .background(if (checked) Color(0xFFFF7A1A) else Color.Transparent)
                .border(1.5.dp,
                    if (checked) Color(0xFFFF7A1A) else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                if (checked) Text("✓", color = Color.White, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.size(width = 72.dp, height = 96.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            if (poster.isNotBlank()) {
                AsyncImage(model = rememberPicModel(poster), contentDescription = title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(title.take(1), style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val badge = categoryOf(episodes)
            if (badge.isNotBlank()) {
                Text(badge, color = Color.White, fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 5.dp, vertical = 2.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 19.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(
                if (done) "已下载${episodes.size}集 · ${DownloadManager.formatBytes(totalSize)}"
                else "下载中${episodes.size}集 · ${if (downloaded > 0) DownloadManager.formatBytes(downloaded) else "0 B"} / ${DownloadManager.formatBytes(totalSize)}",
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!done) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { if (totalSize > 0) (downloaded.toFloat() / totalSize).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth())
            }
        }
        if (!editing) {
            Spacer(Modifier.width(10.dp))
            Box(Modifier.clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onOpen)
                .padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("管理", fontSize = 16.sp)
            }
        }
    }
}

/** 二级：每集离线播放/继续/暂停/删除，显示每集大小。 */
@Composable
private fun EpisodeList(episodes: List<DownloadTask>, onPlayOffline: (DownloadTask) -> Unit) {
    val sorted = episodes.sortedWith(compareBy(
        { Regex("\\d+").find(it.episodeName)?.value?.toIntOrNull() ?: Int.MAX_VALUE },
        { it.episodeName },
    ))
    // 必须用 Column 纵向排：此前 Row 与 LazyColumn 是 Box 的两个子项，
    // 集数/删除整剧行与第一集叠在同一位置（截图重叠）
    Column(Modifier.fillMaxSize()) {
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
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                val shownBytes = maxOf(task.downloadedBytes, if (task.state == DownloadState.DONE) task.totalBytes else 0)
                Text("$status · ${if (shownBytes > 0) DownloadManager.formatBytes(shownBytes) else "0 B"}" +
                    if (task.totalBytes > 0 && task.state != DownloadState.DONE)
                        " / ${DownloadManager.formatBytes(task.totalBytes)}" else "",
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
