package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Surface
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.DownloadTask

/**
 * 下载管理：三个模块共用一个页面。
 *
 * - 顶部可以「全部暂停 / 全部继续」「清空已结束」
 * - 每条任务显示 书 + 范围 + 进度 + 状态，能暂停 / 继续 / 删除
 * - 删除会连本地文件一起删（这本书的下载目录）
 */
@Composable
internal fun DownloadCenterScreen(
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { DownloadCenter.bind(context) }
    val tasks = DownloadCenter.allTasks
    var filter by remember { mutableStateOf<String>("") }
    var confirm by remember { mutableStateOf<DownloadTask?>(null) }

    val shown = remember(tasks, filter) {
        if (filter.isBlank()) tasks else tasks.filter { it.kind == filter }
    }
    val running = tasks.any { it.status == DownloadCenter.RUNNING || it.status == DownloadCenter.QUEUED }

    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        ReadingTopBar(
            title = "下载管理",
            onBack = onBack,
            subtitle = if (tasks.isEmpty()) "暂无任务" else "共 ${tasks.size} 项",
        ) {
            IconButton(onClick = { DownloadCenter.rescanDisk() }) {
                Icon(Icons.Outlined.Refresh, "刷新")
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreHoriz, "更多操作") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (running) "全部暂停" else "全部继续") },
                        onClick = {
                            menu = false
                            if (running) DownloadCenter.pauseAll() else DownloadCenter.resumeAll()
                        },
                    )
                    DropdownMenuItem(text = { Text("清空已结束") }, onClick = {
                        menu = false
                        DownloadCenter.clearFinished()
                    })
                }
            }
        }
        Row(
            Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReaderChoice("全部", filter.isBlank()) { filter = "" }
            DownloadKind.entries.forEach { kind ->
                ReaderChoice(kind.label, filter == kind.key) { filter = kind.key }
            }
        }

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (tasks.isEmpty()) {
                        "还没有下载任务。\n在小说 / 漫画 / 听书的阅读页点右上角下载，\n任务会出现在这里。"
                    } else {
                        "这个分类下没有任务"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = readingBottomSpacer(bottomPadding),
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown, key = { it.id }) { task ->
                    TaskRow(
                        task = task,
                        onPause = { DownloadCenter.pause(task.id) },
                        onResume = { DownloadCenter.resume(task.id) },
                        onDelete = { confirm = task },
                    )
                }
            }
        }
    }

    confirm?.let { task ->
        Dialog(onDismissRequest = { confirm = null }) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(0.9f),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("删除这本书的全部下载？", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "「${task.bookName}」已下到本机的 ${task.kindEnum.label} 文件和同源同名的下载任务会一起删掉，源站上的内容不受影响。",
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { confirm = null }) { Text("取消") }
                        TextButton(onClick = {
                            DownloadCenter.remove(task.id)
                            confirm = null
                        }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

// 仅在列表里隐藏自动生成的目录后缀，确认删除时保留完整名称。
private val StorageSuffix = Regex("-[0-9a-f]{8}-[0-9a-f]{3}$")

@Composable
private fun TaskRow(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val icon = when (task.kindEnum) {
        DownloadKind.Novel -> Icons.Outlined.MenuBook
        DownloadKind.Comic -> Icons.Outlined.PhotoLibrary
        DownloadKind.Audio -> Icons.Outlined.Headphones
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.28f))
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(scheme.primary.copy(alpha = .09f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    text = if (task.disk) task.bookName.replace(StorageSuffix, "") else task.bookName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(task.kindEnum.label)
                        append(" · ")
                        append(task.scopeLabel)
                        if (!task.disk && task.total > 1) append(" · ${task.done}/${task.total}")
                    },
                    modifier = Modifier.padding(top = 2.dp),
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (task.running || task.queued) {
                IconButton(onClick = onPause, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Filled.Pause, contentDescription = "暂停", tint = scheme.primary)
                }
            } else if (task.paused || task.failed || task.canceled) {
                IconButton(onClick = onResume, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "继续", tint = scheme.primary)
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(46.dp)) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "删除",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        if (!task.disk && (task.status == DownloadCenter.RUNNING || task.status == DownloadCenter.QUEUED || task.paused)) {
            LinearProgressIndicator(
                progress = { task.percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp, top = 6.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50)),
            )
        }

        if (!task.disk) Row(
            Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = task.statusLabel + if (task.total > 1) " · ${task.percent}%" else "",
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                color = when {
                    task.failed -> scheme.error
                    task.doneAll -> scheme.primary
                    else -> scheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 各模块首页右上角的小入口：下载条数角标 */
@Composable
fun DownloadEntryButton(onClick: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { DownloadCenter.bind(context) }
    val count = DownloadCenter.tasks.count { !it.doneAll && !it.canceled }
    Box {
        IconButton(onClick = onClick) {
            Icon(Icons.Outlined.Download, contentDescription = "下载管理")
        }
        if (count > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp)
                    .size(14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.error),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (count > 9) "9+" else "$count",
                    color = MaterialTheme.colorScheme.onError,
                    fontSize = 8.sp,
                )
            }
        }
    }
}
