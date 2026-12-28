package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.github.tvbox.osc.mobile.reading.data.DownloadCenter
import com.github.tvbox.osc.mobile.reading.data.DownloadKind
import com.github.tvbox.osc.mobile.reading.data.DownloadTask

/**
 * 离线下载管理中心（小说 / 漫画 / 听书三模块共用）：
 * - 支持按领域筛选 + 各领域实时计数
 * - 横竖屏自适应 1~3 列卡片流
 * - 清晰的状态徽章、平滑进度条与一键暂停/续传/删除
 */
@Composable
internal fun DownloadCenterScreen(
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DownloadCenter.bind(context) }
    val tasks = DownloadCenter.allTasks
    var filter by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<DownloadTask?>(null) }

    val shown = remember(tasks, filter) {
        if (filter.isBlank()) tasks else tasks.filter { it.kind == filter }
    }
    val running = tasks.any { it.status == DownloadCenter.RUNNING || it.status == DownloadCenter.QUEUED }
    val activeCount = tasks.count { it.running || it.queued }
    var menu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        ReadingTopBar(
            title = "离线缓存",
            onBack = onBack,
            subtitle = when {
                tasks.isEmpty() -> "暂无本地任务"
                activeCount > 0 -> "$activeCount 项进行中 · 共 ${tasks.size} 项"
                else -> "共 ${tasks.size} 项已缓存"
            },
        ) {
            IconButton(onClick = { DownloadCenter.rescanDisk() }) {
                Icon(Icons.Outlined.Refresh, "重新扫描本地")
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreHoriz, "更多操作")
                }
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    shape = RoundedCornerShape(14.dp),
                ) {
                    DropdownMenuItem(
                        text = { Text(if (running) "全部暂停" else "全部继续") },
                        onClick = {
                            menu = false
                            if (running) DownloadCenter.pauseAll() else DownloadCenter.resumeAll()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("清空已结束记录") },
                        onClick = {
                            menu = false
                            DownloadCenter.clearFinished()
                        },
                    )
                }
            }
        }

        // 领域筛选胶囊栏
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                ReadingChip(
                    text = if (tasks.isEmpty()) "全部" else "全部 (${tasks.size})",
                    selected = filter.isBlank(),
                    onClick = { filter = "" },
                )
            }
            DownloadKind.entries.forEach { kind ->
                item {
                    val count = tasks.count { it.kind == kind.key }
                    val domain = kind.toDomain()
                    ReadingChip(
                        text = if (count > 0) "${kind.label} ($count)" else kind.label,
                        selected = filter == kind.key,
                        onClick = { filter = kind.key },
                        accent = readingAccent(domain),
                    )
                }
            }
        }

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReadingEmpty(
                    text = if (tasks.isEmpty()) {
                        "还没有离线缓存。\n在小说、漫画或听书的详情与阅读页点击下载，即可离线畅享。"
                    } else {
                        "当前分类下暂无下载任务。"
                    },
                    icon = Icons.Outlined.CloudDownload,
                )
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cols = readingListColumns(maxWidth)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 2.dp,
                        bottom = readingBottomSpacer(bottomPadding),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shown, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            onPause = { DownloadCenter.pause(task.id) },
                            onResume = { DownloadCenter.resume(task.id) },
                            onDelete = { confirm = task },
                        )
                    }
                }
            }
        }
    }

    confirm?.let { task ->
        val scheme = MaterialTheme.colorScheme
        Dialog(onDismissRequest = { confirm = null }) {
            Surface(
                color = scheme.surface,
                shape = RoundedCornerShape(22.dp),
                tonalElevation = 4.dp,
                shadowElevation = 14.dp,
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(22.dp)) {
                    Text(
                        text = "删除离线缓存？",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "「${task.bookName.replace(StorageSuffix, "")}」已保存到本机的 ${task.kindEnum.label} 文件及任务记录将一并清理，不影响线上原书。",
                        modifier = Modifier.padding(top = 10.dp),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 20.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { confirm = null }) {
                            Text("取消", fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(scheme.error)
                                .clickable {
                                    DownloadCenter.remove(task.id)
                                    confirm = null
                                }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) {
                            Text("确认删除", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onError)
                        }
                    }
                }
            }
        }
    }
}

private val StorageSuffix = Regex("-[0-9a-f]{8}-[0-9a-f]{3}$")

private fun DownloadKind.toDomain(): ReadingDomain = when (this) {
    DownloadKind.Novel -> ReadingDomain.Novel
    DownloadKind.Comic -> ReadingDomain.Comic
    DownloadKind.Audio -> ReadingDomain.Audio
}

@Composable
private fun TaskCard(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val domain = task.kindEnum.toDomain()
    val accent = readingAccent(domain)
    val dark = isReadingDark()
    val shape = RoundedCornerShape(16.dp)
    val displayName = if (task.disk) task.bookName.replace(StorageSuffix, "") else task.bookName

    Column(
        Modifier
            .fillMaxWidth()
            .shadow(if (dark) 0.dp else 2.dp, shape, ambientColor = Color.Black.copy(0.05f))
            .clip(shape)
            .background(readingCardContainer())
            .border(0.6.dp, readingCardBorder(), shape)
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(accent.copy(alpha = if (dark) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(domain.icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = displayName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ReadingMetaPill(text = task.kindEnum.label, accent = accent)
                    Text(
                        text = buildString {
                            append(task.scopeLabel)
                            if (!task.disk && task.total > 1) append(" · ${task.done}/${task.total}")
                        },
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (task.running || task.queued) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = if (dark) 0.18f else 0.12f))
                        .clickable(onClick = onPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Pause, contentDescription = "暂停", tint = accent, modifier = Modifier.size(19.dp))
                }
            } else if (task.paused || task.failed || task.canceled) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = if (dark) 0.18f else 0.12f))
                        .clickable(onClick = onResume),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "继续", tint = accent, modifier = Modifier.size(19.dp))
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "删除",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (!task.disk && (task.running || task.queued || task.paused)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp, top = 10.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(scheme.onSurface.copy(alpha = 0.08f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((task.percent / 100f).coerceIn(0.02f, 1f))
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
            }
        }

        if (!task.disk) {
            Row(
                Modifier.fillMaxWidth().padding(end = 6.dp, top = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (task.doneAll) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = accent, modifier = Modifier.size(14.dp))
                } else if (task.failed) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = scheme.error, modifier = Modifier.size(14.dp))
                }
                Text(
                    text = task.statusLabel + if (task.total > 1) " · ${task.percent}%" else "",
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    fontWeight = if (task.doneAll || task.failed) FontWeight.Medium else FontWeight.Normal,
                    color = when {
                        task.failed -> scheme.error
                        task.doneAll -> accent
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 各模块首页右上角的精致圆形下载按钮，带动态任务角标 */
@Composable
fun DownloadEntryButton(onClick: () -> Unit, size: Dp = 36.dp) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DownloadCenter.bind(context) }
    val count = DownloadCenter.tasks.count { !it.doneAll && !it.canceled }
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    Box {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(if (dark) scheme.surfaceVariant.copy(alpha = 0.70f) else scheme.surface)
                .border(0.6.dp, readingCardBorder(), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Download,
                contentDescription = "离线缓存",
                tint = if (count > 0) scheme.primary else scheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
        if (count > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 1.dp, end = 1.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(scheme.error),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (count > 9) "9+" else "$count",
                    color = scheme.onError,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
