package com.github.tvbox.osc.mobile.ext.download

import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.data.download.DownloadManager
import com.github.tvbox.osc.mobile.data.download.DownloadTask
import com.github.tvbox.osc.mobile.data.push.localVideoItem
import com.github.tvbox.osc.mobile.ui.detail.LocalOfflinePlayback
import com.github.tvbox.osc.mobile.ui.download.DownloadScreen
import com.github.tvbox.osc.mobile.ui.settings.formatBytes
import kotlinx.coroutines.CancellationException
import java.io.File
import kotlinx.coroutines.launch

@Composable
internal fun DownloadLibrary(back: () -> Unit, embedded: Boolean = false, beforePlay: () -> Unit = {}) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineDownloads.load(context) }
    val state by OfflineDownloads.items.collectAsStateWithLifecycle()
    val rows = state.orEmpty()
    val active = remember(rows) { rows.filter { it.status.active } }
    val waiting = remember(rows) { rows.filter { it.status != DownloadStatus.DONE } }
    val saved = remember(rows) { rows.filter { it.status == DownloadStatus.DONE } }
    val totalSpeed = remember(active) {
        active.filter { it.status == DownloadStatus.DOWNLOADING }.sumOf { it.progress.speed }
    }
    val totalBytes = remember(rows) { rows.sumOf { it.progress.bytes } }

    var selected by remember { mutableStateOf<Boolean?>(null) }
    val library = selected ?: (waiting.isEmpty() && saved.isNotEmpty())
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var batchMode by remember { mutableStateOf(false) }
    var batchSelected by remember { mutableStateOf(setOf<String>()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    val folded = remember { mutableStateMapOf<Triple<String, String, String>, Boolean>() }
    var settings by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DownloadItem?>(null) }
    // 旧下载任务（合并前「我的下载」那套）并入本页「旧任务」页签：可播、可继续、可删，不丢。
    var showLegacy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { DownloadManager.init(context) }
    val legacyTasks by DownloadManager.tasks.collectAsStateWithLifecycle()

    val palette = rememberDownloadPalette()
    val scope = rememberCoroutineScope()
    val play = LocalOfflinePlayback.current
    val storage by OfflineDownloadPrefs.storage.collectAsStateWithLifecycle()
    val wifi by OfflineDownloadPrefs.wifiOnly.collectAsStateWithLifecycle()
    val maxConcurrent by OfflineDownloadPrefs.maxConcurrent.collectAsStateWithLifecycle()
    val disk by rememberDiskSpace(context, storage, rows.size, active.isNotEmpty())

    val visible = remember(library, saved, waiting, query) {
        val list = if (library) saved else waiting
        val trimmed = query.trim()
        if (trimmed.isEmpty()) list else list.filter { it.label.contains(trimmed, ignoreCase = true) }
    }
    val visibleIds = remember(visible) { visible.map { it.id }.toSet() }
    val checkedIds = remember(batchSelected, visibleIds) { batchSelected.intersect(visibleIds) }
    val checkedBytes = remember(visible, checkedIds) {
        visible.filter { it.id in checkedIds }.sumOf { it.progress.bytes }
    }

    LaunchedEffect(library) {
        batchSelected = emptySet()
    }
    LaunchedEffect(rows.isEmpty()) {
        if (rows.isEmpty()) {
            batchMode = false
            batchSelected = emptySet()
        }
    }

    fun toggleBatchItem(id: String) {
        batchSelected = if (id in batchSelected) batchSelected - id else batchSelected + id
    }

    fun toggleBatchSeries(ids: List<String>) {
        val allChecked = ids.all { it in batchSelected }
        batchSelected = if (allChecked) batchSelected - ids.toSet() else batchSelected + ids
    }

    fun toggleBatchMode() {
        batchMode = !batchMode
        batchSelected = emptySet()
    }

    fun act(item: DownloadItem) {
        if (batchMode) {
            toggleBatchItem(item.id)
            return
        }
        when (item.status) {
            DownloadStatus.DONE -> scope.launch {
                try {
                    val video = OfflineDownloads.playbackItem(item)
                    beforePlay()
                    play(video)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Toast.makeText(context, "无法读取视频，请检查文件或存储权限", Toast.LENGTH_SHORT).show()
                }
            }
            DownloadStatus.PAUSED, DownloadStatus.FAILED -> OfflineDownloads.resume(item.id)
            else -> OfflineDownloads.pause(item.id)
        }
    }

    fun preview(item: DownloadItem) {
        if (batchMode) {
            toggleBatchItem(item.id)
            return
        }
        val video = runCatching { OfflineDownloads.preview(item) }.getOrNull()
        if (video == null) {
            Toast.makeText(context, "还没有可播放的数据，请稍后再试", Toast.LENGTH_SHORT).show()
        } else {
            beforePlay()
            play(video)
        }
    }

    fun playLegacy(task: DownloadTask) {
        // 旧任务离线播放走和原来「我的下载」一样的本地文件播放入口
        runCatching {
            val video = localVideoItem(context, Uri.fromFile(File(task.localPath)))
            beforePlay()
            play(video)
        }.onFailure {
            Toast.makeText(context, "离线文件打不开：${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleAllActive() {
        if (active.isNotEmpty()) active.forEach { OfflineDownloads.pause(it.id) }
        else OfflineDownloads.resumeAll()
    }

    Surface(Modifier.fillMaxSize(), color = palette.canvas) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val split = isSplitLandscape(maxWidth, maxHeight)
            if (split) {
                val sidebarWidth = (maxWidth * 0.34f).coerceIn(216.dp, 310.dp)
                val hPad = if (maxWidth >= 840.dp) 22.dp else 14.dp
                val gap = if (maxWidth >= 840.dp) 18.dp else 12.dp
                Row(
                    Modifier
                        .then(if (embedded) Modifier else Modifier.safeDrawingPadding())
                        .widthIn(max = 1240.dp)
                        .fillMaxSize()
                        .padding(horizontal = hPad, vertical = if (embedded) 4.dp else 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    // Left Control Sidebar
                    Column(
                        Modifier
                            .width(sidebarWidth)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().height(38.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HeaderIconButton(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                description = "返回",
                                onClick = back,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "离线下载",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            HeaderIconButton(
                                icon = Icons.Rounded.Tune,
                                description = "下载设置",
                                onClick = { settings = true },
                            )
                        }

                        StorageDashboardCard(
                            offlineBytes = totalBytes,
                            disk = disk,
                            storage = storage,
                            wifiOnly = wifi,
                            onOpenSettings = { settings = true },
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            SidebarTabItem(
                                title = "任务",
                                count = waiting.size,
                                icon = Icons.Rounded.Downloading,
                                selected = !library && !showLegacy,
                                activeDot = active.isNotEmpty(),
                                onClick = { showLegacy = false; selected = false },
                            )
                            SidebarTabItem(
                                title = "已完成",
                                count = saved.size,
                                icon = Icons.Rounded.VideoLibrary,
                                selected = library && !showLegacy,
                                activeDot = false,
                                onClick = { showLegacy = false; selected = true },
                            )
                            SidebarTabItem(
                                title = "旧任务",
                                count = legacyTasks.size,
                                icon = Icons.Rounded.Folder,
                                selected = showLegacy,
                                activeDot = false,
                                onClick = { batchMode = false; showLegacy = true },
                            )
                        }

                        if (!library && !showLegacy && waiting.isNotEmpty() && query.isBlank()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BatchControlButton(
                                    hasActive = active.isNotEmpty(),
                                    onClick = ::toggleAllActive,
                                    compact = true,
                                    modifier = Modifier.weight(1f),
                                )
                                ConcurrencyPickerPill(
                                    maxConcurrent = maxConcurrent,
                                    compact = true,
                                    onSelect = OfflineDownloadPrefs::setMaxConcurrent,
                                )
                            }
                        }
                    }

                    // Right Main Content Pane
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                      if (showLegacy) {
                        LegacyTasks(Modifier.fillMaxSize(), onBack = { showLegacy = false }, onPlayOffline = ::playLegacy)
                      } else {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                Modifier.fillMaxWidth().height(42.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (searching) {
                                    CompactSearchInput(
                                        value = query,
                                        onValueChange = { query = it },
                                        onClose = { searching = false; query = "" },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Text(
                                        text = if (library) "已完成" else "下载任务",
                                        color = palette.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    DownloadPillBadge(
                                        text = "${visible.size} 项",
                                        tint = palette.textSecondary,
                                        background = palette.cardAlt,
                                    )
                                    if (!library && totalSpeed > 0L) {
                                        DownloadPillBadge(
                                            text = "${formatBytes(totalSpeed)}/s",
                                            tint = palette.accent,
                                            background = palette.accentSoft,
                                            icon = Icons.Rounded.Bolt,
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (visible.isNotEmpty()) {
                                        ManageModePill(active = batchMode, onClick = ::toggleBatchMode)
                                    }
                                    if (rows.isNotEmpty() && !batchMode) {
                                        HeaderIconButton(
                                            icon = Icons.Rounded.Search,
                                            description = "搜索下载",
                                            onClick = { searching = true },
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            DownloadContentBody(
                                stateLoaded = state != null,
                                visible = visible,
                                library = library,
                                query = query,
                                embedded = embedded,
                                landscape = true,
                                batchMode = batchMode,
                                batchSelected = checkedIds,
                                folded = folded,
                                onBack = back,
                                onAction = ::act,
                                onPreview = ::preview,
                                onDelete = { deleting = it },
                                onToggleBatchSeries = ::toggleBatchSeries,
                                contentPadding = PaddingValues(top = 2.dp, bottom = if (batchMode) 70.dp else 16.dp),
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        }
                      }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = batchMode && !showLegacy,
                            enter = slideInVertically { it } + fadeIn(),
                            exit = slideOutVertically { it } + fadeOut(),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                        ) {
                            FloatingBatchDock(
                                allSelected = visibleIds.isNotEmpty() && checkedIds.size == visibleIds.size,
                                selectedCount = checkedIds.size,
                                freedBytes = checkedBytes,
                                onToggleSelectAll = {
                                    batchSelected = if (checkedIds.size == visibleIds.size) emptySet() else visibleIds
                                },
                                onDeleteSelected = { if (checkedIds.isNotEmpty()) confirmBatchDelete = true },
                            )
                        }
                    }
                }
            } else {
                // Portrait Layout: Top Bar + Tabs + Concurrency/Batch Controls + Poster List + Sticky Bottom Dock
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (embedded) Modifier else Modifier.statusBarsPadding()),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(Modifier.widthIn(max = 720.dp).weight(1f).fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 8.dp, end = 10.dp, top = if (embedded) 0.dp else 4.dp)
                                    .height(if (embedded) 46.dp else 54.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HeaderIconButton(
                                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                    description = "返回",
                                    onClick = back,
                                )
                                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                    Text(
                                        text = "离线下载",
                                        color = palette.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = if (embedded) 19.sp else 20.sp,
                                        maxLines = 1,
                                    )
                                    val subtitle = when {
                                        active.isNotEmpty() -> "${active.size} 个视频正在下载"
                                        rows.isNotEmpty() -> "共 ${rows.size} 个离线视频"
                                        else -> null
                                    }
                                    if (subtitle != null && !embedded) {
                                        Text(
                                            text = subtitle,
                                            color = palette.textSecondary,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (visible.isNotEmpty() && !searching && !showLegacy) {
                                    ManageModePill(active = batchMode, onClick = ::toggleBatchMode)
                                    Spacer(Modifier.width(2.dp))
                                }
                                if ((rows.isNotEmpty() || searching) && !batchMode && !showLegacy) {
                                    HeaderIconButton(
                                        icon = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                                        description = if (searching) "关闭搜索" else "搜索下载",
                                        onClick = {
                                            searching = !searching
                                            query = ""
                                        },
                                    )
                                }
                                if (!batchMode) {
                                    HeaderIconButton(
                                        icon = Icons.Rounded.Tune,
                                        description = "下载设置",
                                        onClick = { settings = true },
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = searching,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                CompactSearchInput(
                                    value = query,
                                    onValueChange = { query = it },
                                    onClose = { searching = false; query = "" },
                                    showCloseButton = false,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }

                            // Tabs + Quick Controls Strip
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SegmentedTabPill(
                                    options = listOf(
                                        "任务" to waiting.size,
                                        "已完成" to saved.size,
                                        "旧任务" to legacyTasks.size,
                                    ),
                                    selectedIndex = when {
                                        showLegacy -> 2
                                        library -> 1
                                        else -> 0
                                    },
                                    onSelect = {
                                        when (it) {
                                            2 -> { batchMode = false; showLegacy = true }
                                            1 -> { showLegacy = false; selected = true }
                                            else -> { showLegacy = false; selected = false }
                                        }
                                    },
                                )
                                Spacer(Modifier.weight(1f))
                                if (!library && !showLegacy && waiting.isNotEmpty() && query.isBlank()) {
                                    ConcurrencyPickerPill(
                                        maxConcurrent = maxConcurrent,
                                        compact = false,
                                        onSelect = OfflineDownloadPrefs::setMaxConcurrent,
                                    )
                                }
                            }

                            // Dual quick-action bar on Tasks tab (inspired by Tencent Video's 全部暂停 + 同时下载数)
                            if (!library && !showLegacy && waiting.isNotEmpty() && query.isBlank() && !batchMode) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    BatchControlButton(
                                        hasActive = active.isNotEmpty(),
                                        onClick = ::toggleAllActive,
                                        compact = false,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(
                                        onClick = { settings = true },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.card,
                                        border = BorderStroke(1.dp, palette.cardBorder),
                                    ) {
                                        val threads by OfflineDownloadPrefs.threads.collectAsStateWithLifecycle()
                                        Row(
                                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                        ) {
                                            Icon(
                                                Icons.Rounded.Bolt,
                                                contentDescription = null,
                                                tint = palette.accent,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (threads > 1) "单任务 $threads 路加速" else "单路下载 · 可加速",
                                                color = palette.textPrimary,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }

                            if (showLegacy) {
                                LegacyTasks(Modifier.weight(1f).fillMaxWidth(), onBack = { showLegacy = false }, onPlayOffline = ::playLegacy)
                            } else DownloadContentBody(
                                stateLoaded = state != null,
                                visible = visible,
                                library = library,
                                query = query,
                                embedded = embedded,
                                landscape = false,
                                batchMode = batchMode,
                                batchSelected = checkedIds,
                                folded = folded,
                                onBack = back,
                                onAction = ::act,
                                onPreview = ::preview,
                                onDelete = { deleting = it },
                                onToggleBatchSeries = ::toggleBatchSeries,
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = if (batchMode) 82.dp else 16.dp),
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        }

                        if (!batchMode && !showLegacy) {
                            PortraitStorageFooter(
                                totalSpeed = totalSpeed,
                                offlineBytes = totalBytes,
                                disk = disk,
                                storage = storage,
                                wifiOnly = wifi,
                                embedded = embedded,
                                onOpenSettings = { settings = true },
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = batchMode && !showLegacy,
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                            .then(if (embedded) Modifier else Modifier.navigationBarsPadding())
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        FloatingBatchDock(
                            allSelected = visibleIds.isNotEmpty() && checkedIds.size == visibleIds.size,
                            selectedCount = checkedIds.size,
                            freedBytes = checkedBytes,
                            onToggleSelectAll = {
                                batchSelected = if (checkedIds.size == visibleIds.size) emptySet() else visibleIds
                            },
                            onDeleteSelected = { if (checkedIds.isNotEmpty()) confirmBatchDelete = true },
                        )
                    }
                }
            }
        }
    }

    if (settings) DownloadStorageDialog { settings = false }

    deleting?.let { item ->
        DeleteDownloadDialog(
            title = "删除下载？",
            message = "将移除「${item.label}」的任务记录与本地视频文件。",
            freedBytes = item.progress.bytes,
            onDismiss = { deleting = null },
            onConfirm = {
                OfflineDownloads.remove(item.id)
                deleting = null
            },
        )
    }

    if (confirmBatchDelete) {
        val count = checkedIds.size
        val bytes = checkedBytes
        DeleteDownloadDialog(
            title = "批量删除 $count 项？",
            message = "将移除已选中的 $count 个任务与对应的本地视频文件，此操作无法撤销。",
            freedBytes = bytes,
            onDismiss = { confirmBatchDelete = false },
            onConfirm = {
                OfflineDownloads.removeAll(checkedIds)
                confirmBatchDelete = false
                batchMode = false
                batchSelected = emptySet()
            },
        )
    }
}

@Composable
private fun ManageModePill(active: Boolean, onClick: () -> Unit) {
    val palette = rememberDownloadPalette()
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) palette.textPrimary else palette.cardAlt,
        border = if (active) null else BorderStroke(0.8.dp, palette.cardBorder),
    ) {
        Text(
            text = if (active) "完成" else "管理",
            color = if (active) palette.canvas else palette.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ConcurrencyPickerPill(
    maxConcurrent: Int,
    compact: Boolean,
    onSelect: (Int) -> Unit,
) {
    val palette = rememberDownloadPalette()
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = palette.card,
            border = BorderStroke(1.dp, palette.cardBorder),
        ) {
            Row(
                Modifier.padding(horizontal = if (compact) 9.dp else 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = if (compact) "同时 $maxConcurrent" else "同时下载: $maxConcurrent",
                    color = palette.textPrimary,
                    fontSize = if (compact) 12.sp else 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                )
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = "设置同时下载数",
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = palette.card,
        ) {
            listOf(1, 2, 3).forEach { count ->
                val selected = count == maxConcurrent
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "同时下载 $count 个",
                            color = if (selected) palette.accent else palette.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (selected) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                    } else null,
                    onClick = {
                        onSelect(count)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun FloatingBatchDock(
    allSelected: Boolean,
    selectedCount: Int,
    freedBytes: Long,
    onToggleSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.cardBorder),
        shadowElevation = 10.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleSelectAll)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BatchSelectCircle(selected = allSelected)
                Text(
                    text = if (allSelected) "取消全选" else "全选",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onDeleteSelected,
                enabled = selectedCount > 0,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.danger,
                    contentColor = Color.White,
                    disabledContainerColor = palette.cardAlt,
                    disabledContentColor = palette.textMuted,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.height(38.dp),
            ) {
                val label = if (selectedCount > 0 && freedBytes > 0L) {
                    "删除 ($selectedCount) · 释放 ${formatBytes(freedBytes)}"
                } else {
                    "删除 ($selectedCount)"
                }
                Text(
                    text = label,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun PortraitStorageFooter(
    totalSpeed: Long,
    offlineBytes: Long,
    disk: Pair<Long, Long>,
    storage: DownloadStorage,
    wifiOnly: Boolean,
    embedded: Boolean,
    onOpenSettings: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val free = disk.first.coerceAtLeast(0L)
    val total = disk.second.coerceAtLeast(0L)
    val used = (total - free).coerceAtLeast(0L)
    val offlineClamped = offlineBytes.coerceAtMost(used)
    val otherUsed = (used - offlineClamped).coerceAtLeast(0L)
    val denom = total.coerceAtLeast(1L).toFloat()
    val offlineFrac by animateFloatAsState(
        targetValue = if (total > 0L) (offlineClamped / denom).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "footerOfflineFrac",
    )
    val otherFrac by animateFloatAsState(
        targetValue = if (total > 0L) (otherUsed / denom).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "footerOtherFrac",
    )
    val otherColor = palette.textSecondary.copy(alpha = if (palette.dark) 0.28f else 0.18f)

    Surface(
        onClick = onOpenSettings,
        color = palette.card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (embedded) Modifier else Modifier.navigationBarsPadding()),
        ) {
            Canvas(Modifier.fillMaxWidth().height(2.5.dp)) {
                drawRect(color = palette.track)
                if (total > 0L) {
                    val offW = if (offlineClamped > 0L) maxOf(size.width * offlineFrac, 4.dp.toPx()) else 0f
                    val otherStart = offW.coerceAtMost(size.width)
                    val otherW = (size.width * otherFrac).coerceAtMost((size.width - otherStart).coerceAtLeast(0f))
                    if (otherW > 0f) {
                        drawRect(otherColor, Offset(otherStart, 0f), Size(otherW, size.height))
                    }
                    if (offW > 0f) {
                        drawRect(palette.accent, Offset.Zero, Size(offW.coerceAtMost(size.width), size.height))
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val summary = buildAnnotatedString {
                    if (totalSpeed > 0L) {
                        withStyle(SpanStyle(color = palette.textSecondary)) { append("总速度 ") }
                        withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.Bold)) {
                            append("${formatBytes(totalSpeed)}/s")
                        }
                        withStyle(SpanStyle(color = palette.textMuted)) { append("  |  ") }
                    } else {
                        withStyle(SpanStyle(color = palette.textSecondary)) {
                            append(if (storage == DownloadStorage.PRIVATE) "应用私有" else "公共目录")
                            if (wifiOnly) append(" · 仅Wi-Fi")
                        }
                        withStyle(SpanStyle(color = palette.textMuted)) { append("  |  ") }
                    }
                    withStyle(SpanStyle(color = palette.textSecondary)) { append("已占 ") }
                    withStyle(SpanStyle(color = palette.amber, fontWeight = FontWeight.SemiBold)) {
                        append(formatBytes(offlineBytes))
                    }
                    if (total > 0L) {
                        withStyle(SpanStyle(color = palette.textMuted)) { append("  |  ") }
                        withStyle(SpanStyle(color = palette.textSecondary)) { append("剩余 ") }
                        withStyle(SpanStyle(color = palette.textPrimary, fontWeight = FontWeight.SemiBold)) {
                            append(formatBytes(free))
                        }
                    }
                }
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, tint = palette.textPrimary, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun CompactSearchInput(
    value: String,
    onValueChange: (String) -> Unit,
    onClose: () -> Unit,
    showCloseButton: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(palette.card)
            .border(1.dp, palette.cardBorder, RoundedCornerShape(13.dp))
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.weight(1f),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = "搜索片名或剧集",
                            color = palette.textMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotEmpty() && !showCloseButton) {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "清空搜索", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
            }
        }
        if (showCloseButton) {
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭搜索", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
            }
        }
    }
}

@Composable
private fun StorageDashboardCard(
    offlineBytes: Long,
    disk: Pair<Long, Long>,
    storage: DownloadStorage,
    wifiOnly: Boolean,
    onOpenSettings: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val glowAlpha = if (palette.dark) 0.16f else 0.09f
    DownloadCard(
        modifier = Modifier.fillMaxWidth(),
        radius = 16.dp,
        onClick = onOpenSettings,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(palette.accent.copy(alpha = glowAlpha), Color.Transparent),
                            center = Offset(size.width * 0.92f, size.height * 0.08f),
                            radius = size.width * 0.85f,
                        ),
                    )
                }
                .padding(horizontal = 13.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadPillBadge(
                    text = if (storage == DownloadStorage.PRIVATE) "应用私有" else "公共目录",
                    tint = palette.accent,
                    background = palette.accentSoft,
                    icon = Icons.Rounded.Folder,
                )
                Spacer(Modifier.width(6.dp))
                DownloadPillBadge(
                    text = if (wifiOnly) "仅 Wi-Fi" else "允许流量",
                    tint = if (wifiOnly) palette.textSecondary else palette.amber,
                    background = if (wifiOnly) palette.cardAlt else palette.amberSoft,
                    icon = if (wifiOnly) Icons.Rounded.Wifi else Icons.Rounded.SignalCellularAlt,
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = "离线已占用",
                color = palette.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(1.dp))
            TabularByteFigure(
                bytes = offlineBytes,
                numberSize = 21.sp,
                unitSize = 11.5.sp,
            )

            Spacer(Modifier.height(7.dp))
            DeviceStorageMeter(offlineBytes = offlineBytes, disk = disk, compact = true)
        }
    }
}

@Composable
private fun SidebarTabItem(
    title: String,
    count: Int,
    icon: ImageVector,
    selected: Boolean,
    activeDot: Boolean,
    onClick: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val bg by animateColorAsState(
        targetValue = if (selected) palette.card else Color.Transparent,
        animationSpec = tween(160),
        label = "sideTabBg",
    )
    val tint by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.textSecondary,
        animationSpec = tween(160),
        label = "sideTabTint",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .then(if (selected) Modifier.border(1.dp, palette.cardBorder, RoundedCornerShape(13.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            text = title,
            color = if (selected) palette.textPrimary else palette.textSecondary,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (activeDot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(palette.accent))
            Spacer(Modifier.width(6.dp))
        }
        Box(
            Modifier
                .clip(CircleShape)
                .background(if (selected) palette.accentSoft else palette.cardAlt)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text = count.toString(),
                color = if (selected) palette.accent else palette.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun BatchControlButton(
    hasActive: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    val tint = if (hasActive) palette.amber else palette.accent
    val bg = if (hasActive) palette.amberSoft else palette.accentSoft
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = bg,
    ) {
        Row(
            Modifier.padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = if (hasActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(if (compact) 15.dp else 16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (hasActive) "全部暂停" else "全部继续",
                color = tint,
                fontSize = if (compact) 12.sp else 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DownloadContentBody(
    stateLoaded: Boolean,
    visible: List<DownloadItem>,
    library: Boolean,
    query: String,
    embedded: Boolean,
    landscape: Boolean,
    batchMode: Boolean,
    batchSelected: Set<String>,
    folded: MutableMap<Triple<String, String, String>, Boolean>,
    onBack: () -> Unit,
    onAction: (DownloadItem) -> Unit,
    onPreview: (DownloadItem) -> Unit,
    onDelete: (DownloadItem) -> Unit,
    onToggleBatchSeries: (List<String>) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    if (!stateLoaded) {
        Box(modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
        }
        return
    }
    if (visible.isEmpty() && query.isNotBlank()) {
        Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                DownloadIconTile(Icons.Rounded.Search, palette.textSecondary, size = 52.dp, iconSize = 24.dp, radius = 16.dp)
                Spacer(Modifier.height(12.dp))
                Text("当前列表没有匹配的剧集", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("试试更短的片名或切换任务/已完成标签", color = palette.textSecondary, fontSize = 13.sp)
            }
        }
        return
    }
    if (visible.isEmpty()) {
        Column(
            modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (library) Icons.Rounded.VideoLibrary else Icons.Rounded.Downloading,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = if (library) "还没有离线视频" else "没有待下载的任务",
                color = palette.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (embedded) "返回选集面板，勾选想缓存的剧集即可开始" else "在影片详情页选集旁点击下载图标添加任务",
                color = palette.textSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
            )
            if (embedded) {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onBack,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text("返回选集", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        return
    }

    val groups = remember(visible) {
        visible.groupBy { Triple(it.key.api, it.key.source, it.key.vod) }.entries.toList()
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(groups, key = { _, entry -> "group-${entry.value.first().id}" }) { _, (key, series) ->
            if (series.size == 1) {
                val item = series.first()
                SinglePosterDownloadCard(
                    item = item,
                    landscape = landscape,
                    batchMode = batchMode,
                    batchChecked = item.id in batchSelected,
                    onAction = { onAction(item) },
                    onPreview = { onPreview(item) },
                    onRemove = { onDelete(item) },
                )
            } else {
                val collapsible = query.isBlank()
                val collapsed = !batchMode && collapsible && folded[key] == true
                val first = series.first()
                val seriesPic = series.firstNotNullOfOrNull { it.pic.ifBlank { null } }.orEmpty()
                val downloadedSum = series.sumOf { it.progress.bytes }
                val totalSum = series.sumOf { it.progress.effectiveTotalBytes }
                val displayTotal = maxOf(downloadedSum, totalSum)
                val seriesIds = series.map { it.id }
                val seriesAllChecked = seriesIds.all { it in batchSelected }

                DownloadCard(modifier = Modifier.fillMaxWidth(), radius = 16.dp) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = batchMode || collapsible) {
                                    if (batchMode) onToggleBatchSeries(seriesIds)
                                    else folded[key] = !collapsed
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnimatedVisibility(
                                visible = batchMode,
                                enter = expandHorizontally() + fadeIn(),
                                exit = shrinkHorizontally() + fadeOut(),
                            ) {
                                BatchSelectCircle(
                                    selected = seriesAllChecked,
                                    modifier = Modifier.padding(end = 10.dp),
                                )
                            }
                            StackedSeriesPosterThumb(
                                pic = seriesPic,
                                title = first.title,
                                episodeCount = series.size,
                                width = 74.dp,
                                height = 44.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = first.title,
                                        color = palette.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    DownloadPillBadge(
                                        text = "合集",
                                        tint = palette.accent,
                                        background = palette.accentSoft,
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                val summaryText = buildString {
                                    append("${series.size} 个剧集")
                                    if (displayTotal > 0L) {
                                        append(" · ")
                                        append(if (library) formatBytes(downloadedSum) else "共 ${formatBytes(displayTotal)}")
                                    }
                                }
                                Text(
                                    text = summaryText,
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                )
                            }
                            if (!batchMode && collapsible) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                                    contentDescription = if (collapsed) "展开" else "收起",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        if (!collapsed) {
                            HorizontalDivider(color = palette.cardBorder, thickness = 0.8.dp)
                            series.forEachIndexed { idx, item ->
                                SeriesEpisodeRow(
                                    item = item,
                                    batchMode = batchMode,
                                    batchChecked = item.id in batchSelected,
                                    onAction = { onAction(item) },
                                    onRemove = { onDelete(item) },
                                    onPreview = { onPreview(item) },
                                )
                                if (idx < series.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 60.dp, end = 12.dp),
                                        color = palette.cardBorder,
                                        thickness = 0.8.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Single-item movie or single-episode card: liquid progress wash + 16:9 poster + title & size + compact controls. */
@Composable
private fun SinglePosterDownloadCard(
    item: DownloadItem,
    landscape: Boolean,
    batchMode: Boolean,
    batchChecked: Boolean,
    onAction: () -> Unit,
    onPreview: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val done = item.status == DownloadStatus.DONE
    val failed = item.status == DownloadStatus.FAILED
    val paused = item.status == DownloadStatus.PAUSED
    val downloading = item.status == DownloadStatus.DOWNLOADING
    val canPreview = downloading && !item.packing && !batchMode
    val sizeText = primaryFileSizeLabel(item)
    val thumbBadge = when {
        done -> item.key.quality.ifBlank { item.entry.substringAfterLast('.').uppercase().ifBlank { null } }
        else -> item.key.quality.ifBlank { null }
    }

    DownloadCard(
        modifier = Modifier.fillMaxWidth(),
        radius = 16.dp,
        onClick = if (batchMode || done) onAction else null,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .liquidProgressWash(
                    fraction = item.progress.fraction,
                    downloading = downloading,
                    paused = paused,
                    palette = palette,
                )
                .padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = batchMode,
                enter = expandHorizontally() + fadeIn(),
                exit = shrinkHorizontally() + fadeOut(),
            ) {
                BatchSelectCircle(
                    selected = batchChecked,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }

            DownloadPosterThumb(
                pic = item.pic,
                title = item.title,
                width = if (landscape) 104.dp else 94.dp,
                height = if (landscape) 60.dp else 56.dp,
                radius = 10.dp,
                badge = thumbBadge,
                topLeftBadge = if (canPreview) "试看" else null,
                showPlayOverlay = false,
                modifier = Modifier.then(
                    if (batchMode || done) Modifier.clickable(onClick = onAction)
                    else if (canPreview) Modifier
                        .semantics { contentDescription = "边下边播" }
                        .clickable(onClick = onPreview)
                    else Modifier,
                ),
            )

            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 10.dp, end = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (sizeText != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = sizeText,
                            color = palette.textSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                }

                if (!done && !failed) {
                    Spacer(Modifier.height(7.dp))
                    DownloadProgressTrack(item = item)
                    Spacer(Modifier.height(6.dp))
                } else {
                    if (item.episodeName.isNotBlank() && item.episodeName != item.title && done) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.episodeName,
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                }

                DownloadStatusLine(item = item, showInlineSize = false)
            }

            if (!batchMode) {
                if (landscape) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CircularTaskActionButton(item = item, onClick = onAction, size = 34.dp)
                        IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "删除",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CircularTaskActionButton(item = item, onClick = onAction, size = 32.dp)
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onRemove),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "删除",
                                tint = palette.textMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Episode row nested inside a multi-episode series card, with liquid progress wash & prominent right-aligned size. */
@Composable
private fun SeriesEpisodeRow(
    item: DownloadItem,
    batchMode: Boolean,
    batchChecked: Boolean,
    onAction: () -> Unit,
    onRemove: () -> Unit,
    onPreview: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val done = item.status == DownloadStatus.DONE
    val failed = item.status == DownloadStatus.FAILED
    val paused = item.status == DownloadStatus.PAUSED
    val downloading = item.status == DownloadStatus.DOWNLOADING
    val sizeText = primaryFileSizeLabel(item)

    Row(
        Modifier
            .fillMaxWidth()
            .liquidProgressWash(
                fraction = item.progress.fraction,
                downloading = downloading,
                paused = paused,
                palette = palette,
            )
            .then(if (batchMode || done) Modifier.clickable(onClick = onAction) else Modifier)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (batchMode) {
            BatchSelectCircle(
                selected = batchChecked,
                modifier = Modifier.padding(end = 10.dp),
            )
        } else {
            CircularTaskActionButton(item = item, onClick = onAction)
        }

        Column(
            Modifier
                .weight(1f)
                .padding(start = if (batchMode) 0.dp else 10.dp, end = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.episodeName,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (sizeText != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = sizeText,
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }

            if (!done && !failed) {
                Spacer(Modifier.height(6.dp))
                DownloadProgressTrack(item = item)
            }

            Spacer(Modifier.height(5.dp))
            DownloadStatusLine(item = item, showInlineSize = false)
        }

        if (!batchMode) {
            if (downloading && !item.packing) {
                IconButton(onClick = onPreview, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Rounded.PlayCircle,
                        contentDescription = "边下边播",
                        tint = palette.accent,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "删除",
                    tint = palette.textMuted,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun CircularTaskActionButton(
    item: DownloadItem,
    onClick: () -> Unit,
    size: Dp = 36.dp,
) {
    val palette = rememberDownloadPalette()
    val (icon, label, bg, fg, border) = when (item.status) {
        DownloadStatus.DONE -> ButtonSpec(Icons.Rounded.PlayArrow, "播放", palette.emerald, palette.onEmerald, null)
        DownloadStatus.PAUSED -> ButtonSpec(Icons.Rounded.Download, "继续", palette.amberSoft, palette.amber, null)
        DownloadStatus.FAILED -> ButtonSpec(Icons.Rounded.Refresh, "重试", palette.dangerSoft, palette.danger, null)
        else -> ButtonSpec(Icons.Rounded.Pause, "暂停", palette.cardAlt, palette.textPrimary, palette.cardBorder)
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.size(size),
        shape = CircleShape,
        color = bg,
        contentColor = fg,
        border = border?.let { BorderStroke(0.9.dp, it) },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(if (size < 34.dp) 17.dp else 19.dp))
        }
    }
}

@Composable
private fun DownloadProgressTrack(item: DownloadItem) {
    val palette = rememberDownloadPalette()
    val paused = item.status == DownloadStatus.PAUSED
    val fraction = item.progress.fraction
    val barColor = if (paused) palette.amber else palette.accent
    val barModifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
    if ((fraction == null && item.status.active && item.status != DownloadStatus.QUEUED) || item.packing) {
        LinearProgressIndicator(
            modifier = barModifier,
            color = barColor,
            trackColor = palette.track,
        )
    } else {
        val animatedFrac by animateFloatAsState(
            targetValue = (fraction ?: 0f).coerceIn(0f, 1f),
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "dlRowProgress",
        )
        Box(barModifier.background(palette.track)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFrac)
                    .clip(CircleShape)
                    .background(barColor),
            )
        }
    }
}

@Composable
private fun DownloadStatusLine(item: DownloadItem, showInlineSize: Boolean) {
    val palette = rememberDownloadPalette()
    val done = item.status == DownloadStatus.DONE
    val failed = item.status == DownloadStatus.FAILED
    val paused = item.status == DownloadStatus.PAUSED
    val downloading = item.status == DownloadStatus.DOWNLOADING
    val progress = item.progress

    if (failed) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = palette.danger, modifier = Modifier.size(13.dp))
            Text(
                text = item.error.ifBlank { "下载失败，请点击重试" },
                color = palette.danger,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }

    if (done) {
        val ext = item.entry.substringAfterLast('.').uppercase().ifBlank { null }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (ext != null) {
                DownloadPillBadge(
                    text = ext,
                    tint = palette.emerald,
                    background = palette.emeraldSoft,
                )
            }
            val meta = listOfNotNull(
                item.key.quality.ifBlank { null },
                if (showInlineSize && progress.bytes > 0L) formatBytes(progress.bytes) else null,
                if (item.storage == DownloadStorage.PUBLIC) "公共目录" else null,
            ).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
        return
    }

    // Active / Paused / Queued status line: speed + lanes on left, ETA or percent on right
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            item.packing -> {
                Text(
                    text = "正在无损合并…",
                    color = palette.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
            downloading && progress.speed > 0L -> {
                val speedText = buildString {
                    append("${formatBytes(progress.speed)}/s")
                    if (progress.lanes > 1) append(" (${progress.lanes}路)")
                }
                Text(
                    text = speedText,
                    color = palette.amber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f),
                )
            }
            paused -> {
                val ratio = transferBytesRatioLabel(item)
                Text(
                    text = if (ratio != null) "已暂停 · $ratio" else "已暂停",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f),
                )
            }
            else -> {
                val label = listOfNotNull(
                    item.status.label,
                    item.key.quality.ifBlank { null },
                ).joinToString(" · ")
                Text(
                    text = label,
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val eta = formatEtaLabel(item)
        val pct = progress.fraction?.let { "${(it * 100).toInt()}%" }
        val rightLabel = eta ?: pct
        if (!rightLabel.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = rightLabel,
                color = if (paused) palette.amber else palette.textSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun DeleteDownloadDialog(
    title: String,
    message: String,
    freedBytes: Long,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        shape = RoundedCornerShape(22.dp),
        icon = {
            DownloadIconTile(
                icon = Icons.Rounded.DeleteOutline,
                tint = palette.danger,
                size = 44.dp,
                iconSize = 22.dp,
                radius = 14.dp,
            )
        },
        title = {
            Text(
                text = title,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = message,
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
                if (freedBytes > 0L) {
                    DownloadPillBadge(
                        text = "释放空间 ${formatBytes(freedBytes)}",
                        tint = palette.danger,
                        background = palette.dangerSoft,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.danger,
                    contentColor = Color.White,
                ),
            ) {
                Text("删除", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = palette.textSecondary, fontWeight = FontWeight.Medium)
            }
        },
    )
}

private data class ButtonSpec(
    val icon: ImageVector,
    val label: String,
    val bg: Color,
    val fg: Color,
    val border: Color?,
)

/** 旧下载任务（合并前「我的下载」）：整页旧任务管理嵌入「旧任务」页签，可播、可继续、可删。 */
@Composable
private fun LegacyTasks(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onPlayOffline: (DownloadTask) -> Unit,
) {
    Box(modifier) {
        DownloadScreen(onBack = onBack, onPlayOffline = onPlayOffline, embedded = true)
    }
}
