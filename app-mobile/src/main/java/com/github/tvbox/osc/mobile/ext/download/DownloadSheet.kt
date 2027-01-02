package com.github.tvbox.osc.mobile.ext.download

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.QualityItem
import com.github.tvbox.osc.mobile.ui.detail.downloadableEpisode
import com.github.tvbox.osc.mobile.ui.settings.formatBytes

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DownloadSheet(state: DetailUiState, current: () -> PlayRequest?, close: () -> Unit) {
    val info = state.info ?: return
    val source = state.currentSource ?: return
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineDownloads.load(context) }
    val downloads by OfflineDownloads.items.collectAsStateWithLifecycle()
    val storage by OfflineDownloadPrefs.storage.collectAsStateWithLifecycle()
    val disk by rememberDiskSpace(context, storage, downloads?.size ?: 0, pollWhileActive = false)
    var managing by remember { mutableStateOf(false) }
    val palette = rememberDownloadPalette()

    ModalBottomSheet(
        onDismissRequest = close,
        // 顶部 inset 会随拖动变化，不能让它反过来改变面板高度和展开锚点。
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
        sheetMaxWidth = 960.dp,
        containerColor = palette.canvas,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(palette.textMuted.copy(alpha = 0.35f)),
            )
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            val split = isSplitLandscape(maxWidth, maxHeight)
            if (managing) {
                DownloadLibrary({ managing = false }, embedded = true, beforePlay = close)
            } else if (downloads == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                }
            } else {
                val allDownloads = downloads.orEmpty()
                val activeCount = remember(allDownloads) { allDownloads.count { it.status.active } }
                val qualities = state.qualities.takeIf { state.playingSourceIndex == state.sourceIndex }.orEmpty()
                var qualityIndex by remember(qualities, source) { mutableIntStateOf(state.qualityIndex) }
                val quality = qualities.getOrNull(qualityIndex)?.name.orEmpty()
                val keys = remember(info.id, info.sourceKey, info.historyApi, source, quality) {
                    source.episodes.map { EpisodeKey(info.historyApi, info.sourceKey, info.id, source.flag, it.url, quality) }
                }
                val known = remember(allDownloads) { allDownloads.associate { it.key to it.status } }
                val available = remember(keys, known) {
                    keys.indices.filter { keys[it] !in known && downloadableEpisode(keys[it].episode) }.toSet()
                }
                val anchor = state.episodeIndex.coerceAtLeast(0)
                var selected by remember(source) { mutableStateOf(setOf(anchor)) }
                val chosen = selected.intersect(available)
                val next = remember(available, anchor) {
                    available.asSequence().filter { it >= anchor }.take(5).toSet()
                }
                val allSelected = available.isNotEmpty() && chosen.size == available.size
                val indices = remember(keys, state.reversed) {
                    keys.indices.toList().let { if (state.reversed) it.reversed() else it }
                }
                val grid = rememberLazyGridState(
                    initialFirstVisibleItemIndex = ((if (state.reversed) keys.lastIndex - anchor else anchor) - 3).coerceAtLeast(0),
                )

                fun startDownload() {
                    val playing = state.playingEpisodeIndex.takeIf {
                        state.playingSourceIndex == state.sourceIndex && it in chosen && qualityIndex == state.qualityIndex
                    }
                    val tasks = chosen.sortedBy { if (it == playing) -1 else it }.map { i ->
                        DownloadItem(
                            key = keys[i],
                            title = info.name,
                            episodeName = source.episodes[i].name.ifBlank { "第${i + 1}集" },
                            qualityIndex = if (quality.isBlank()) 0 else qualityIndex,
                            pic = info.pic,
                        )
                    }
                    OfflineDownloads.enqueue(tasks, if (playing != null) current() else null)
                    managing = true
                }

                val diskHint = buildString {
                    if (disk.second > 0L) append("可用 ${formatBytes(disk.first)}")
                    else append("读取空间中")
                    append(" · ")
                    append(if (storage == DownloadStorage.PRIVATE) "应用私有" else "公共目录")
                }

                if (split) {
                    val leftWidth = (maxWidth * 0.36f).coerceIn(216.dp, 290.dp)
                    Row(
                        Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // Left Controls & CTA Pane
                        Column(
                            Modifier
                                .width(leftWidth)
                                .fillMaxHeight()
                                .padding(bottom = 10.dp),
                        ) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    DownloadPosterThumb(
                                        pic = info.pic,
                                        title = info.name,
                                        width = 58.dp,
                                        height = 36.dp,
                                        radius = 8.dp,
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "选择下载剧集",
                                            color = palette.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.5.sp,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(1.dp))
                                        Text(
                                            text = "${info.name} · ${source.flag.ifBlank { "当前线路" }}",
                                            color = palette.textSecondary,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    QualityPickerChip(
                                        qualities = qualities,
                                        qualityIndex = qualityIndex,
                                        onSelect = { qualityIndex = it },
                                    )
                                    SheetActionChip(
                                        label = if (allSelected) "取消全选" else "全选",
                                        enabled = available.isNotEmpty(),
                                        highlighted = allSelected,
                                        onClick = { selected = if (allSelected) emptySet() else available },
                                    )
                                    if (available.size > 1) {
                                        SheetActionChip(
                                            label = if (next.isEmpty()) "无后续剧集" else "从当前集选 ${next.size} 集",
                                            enabled = next.isNotEmpty(),
                                            highlighted = next.isNotEmpty() && chosen == next,
                                            onClick = { selected = next },
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.SdStorage,
                                        contentDescription = null,
                                        tint = palette.textMuted,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = diskHint,
                                        color = palette.textSecondary,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ManageLibraryPill(
                                    badgeCount = activeCount.takeIf { it > 0 } ?: allDownloads.size.takeIf { it > 0 },
                                    isActiveBadge = activeCount > 0,
                                    onClick = { managing = true },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                PrimaryDownloadButton(
                                    selectedCount = chosen.size,
                                    onClick = ::startDownload,
                                    compact = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        // Right Episode Grid Pane
                        DownloadCard(
                            modifier = Modifier.weight(1f).fillMaxHeight().padding(bottom = 10.dp),
                            radius = 18.dp,
                        ) {
                            Column(Modifier.fillMaxSize().padding(12.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "剧集列表",
                                        color = palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "共 ${keys.size} 集",
                                        color = palette.textSecondary,
                                        fontSize = 12.sp,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (chosen.isNotEmpty()) {
                                        DownloadPillBadge(
                                            text = "已选 ${chosen.size} 集",
                                            tint = palette.accent,
                                            background = palette.accentSoft,
                                        )
                                    }
                                }
                                EpisodeGridContent(
                                    indices = indices,
                                    source = source,
                                    keys = keys,
                                    known = known,
                                    available = available,
                                    chosen = chosen,
                                    currentEpisodeIndex = state.episodeIndex,
                                    gridState = grid,
                                    compact = true,
                                    onToggle = { i, checked -> selected = if (checked) chosen + i else chosen - i },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    // Portrait Vertical Sheet Layout
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DownloadPosterThumb(
                                pic = info.pic,
                                title = info.name,
                                width = 62.dp,
                                height = 40.dp,
                                radius = 9.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "选择下载剧集",
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.5.sp,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${info.name} · ${source.flag.ifBlank { "当前线路" }} · 共 ${keys.size} 集",
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            ManageLibraryPill(
                                badgeCount = activeCount.takeIf { it > 0 } ?: allDownloads.size.takeIf { it > 0 },
                                isActiveBadge = activeCount > 0,
                                onClick = { managing = true },
                            )
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QualityPickerChip(
                                qualities = qualities,
                                qualityIndex = qualityIndex,
                                onSelect = { qualityIndex = it },
                            )
                            SheetActionChip(
                                label = if (allSelected) "取消全选" else "全选",
                                enabled = available.isNotEmpty(),
                                highlighted = allSelected,
                                onClick = { selected = if (allSelected) emptySet() else available },
                            )
                            if (available.size > 1) {
                                SheetActionChip(
                                    label = if (next.isEmpty()) "无后续剧集" else "从当前集选 ${next.size} 集",
                                    enabled = next.isNotEmpty(),
                                    highlighted = next.isNotEmpty() && chosen == next,
                                    onClick = { selected = next },
                                )
                            }
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "点击勾选剧集",
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "已选 ${chosen.size} / 可下 ${available.size}",
                                color = if (chosen.isNotEmpty()) palette.accent else palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            )
                        }

                        EpisodeGridContent(
                            indices = indices,
                            source = source,
                            keys = keys,
                            known = known,
                            available = available,
                            chosen = chosen,
                            currentEpisodeIndex = state.episodeIndex,
                            gridState = grid,
                            compact = false,
                            onToggle = { i, checked -> selected = if (checked) chosen + i else chosen - i },
                            modifier = Modifier.weight(1f).padding(horizontal = 20.dp),
                        )

                        // Sticky Bottom Action Dock
                        Surface(
                            color = palette.card,
                            border = BorderStroke(0.8.dp, palette.cardBorder),
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.SdStorage,
                                        contentDescription = null,
                                        tint = palette.textMuted,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = diskHint,
                                        color = palette.textSecondary,
                                        fontSize = 12.sp,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    )
                                }
                                PrimaryDownloadButton(
                                    selectedCount = chosen.size,
                                    onClick = ::startDownload,
                                    compact = false,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManageLibraryPill(
    badgeCount: Int?,
    isActiveBadge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.cardBorder),
    ) {
        Row(
            Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Rounded.DownloadForOffline,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "下载管理",
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            if (badgeCount != null) {
                Spacer(Modifier.width(5.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (isActiveBadge) palette.accent else palette.cardAlt)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = if (isActiveBadge) palette.onAccent else palette.textSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityPickerChip(
    qualities: List<QualityItem>,
    qualityIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val palette = rememberDownloadPalette()
    val quality = qualities.getOrNull(qualityIndex)?.name.orEmpty()
    var expanded by remember { mutableStateOf(false) }
    val selectable = qualities.size > 1
    Box {
        Surface(
            onClick = { if (selectable) expanded = true },
            shape = RoundedCornerShape(11.dp),
            color = if (quality.isNotBlank()) palette.accentSoft else palette.card,
            border = BorderStroke(1.dp, if (quality.isNotBlank()) palette.accent.copy(alpha = 0.35f) else palette.cardBorder),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Rounded.HighQuality,
                    contentDescription = null,
                    tint = if (quality.isNotBlank()) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = quality.ifBlank { "默认画质" },
                    color = if (quality.isNotBlank()) palette.accent else palette.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                if (selectable) {
                    Icon(
                        Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = if (quality.isNotBlank()) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = palette.card,
        ) {
            qualities.forEachIndexed { i, q ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = q.name,
                            color = if (i == qualityIndex) palette.accent else palette.textPrimary,
                            fontWeight = if (i == qualityIndex) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (i == qualityIndex) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                    } else null,
                    onClick = {
                        onSelect(i)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SheetActionChip(
    label: String,
    enabled: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val bg = when {
        !enabled -> palette.cardAlt
        highlighted -> palette.accentSoft
        else -> palette.card
    }
    val fg = when {
        !enabled -> palette.textMuted
        highlighted -> palette.accent
        else -> palette.textPrimary
    }
    val borderColor = if (enabled && highlighted) palette.accent.copy(alpha = 0.4f) else palette.cardBorder
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(11.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun EpisodeGridContent(
    indices: List<Int>,
    source: PlaySource,
    keys: List<EpisodeKey>,
    known: Map<EpisodeKey, DownloadStatus>,
    available: Set<Int>,
    chosen: Set<Int>,
    currentEpisodeIndex: Int,
    gridState: LazyGridState,
    compact: Boolean,
    onToggle: (Int, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (compact) 78.dp else 86.dp),
        modifier = modifier,
        state = gridState,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 9.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 9.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        items(indices, key = { it }) { i ->
            val status = known[keys[i]]
            val isAvailable = i in available
            val checked = i in chosen
            val isCurrent = i == currentEpisodeIndex

            val bg = when {
                checked -> palette.accentSoft
                status == DownloadStatus.DONE -> palette.emeraldSoft
                status?.active == true -> palette.accentSoft.copy(alpha = 0.55f)
                status == DownloadStatus.PAUSED -> palette.amberSoft
                status == DownloadStatus.FAILED -> palette.dangerSoft
                !isAvailable -> palette.cardAlt
                else -> palette.card
            }
            val border = when {
                checked -> BorderStroke(1.5.dp, palette.accent)
                status == DownloadStatus.DONE -> BorderStroke(1.dp, palette.emerald.copy(alpha = 0.35f))
                isCurrent && isAvailable -> BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f))
                else -> BorderStroke(1.dp, palette.cardBorder)
            }
            val titleColor = when {
                checked -> palette.accent
                status == DownloadStatus.DONE -> palette.emerald
                !isAvailable -> palette.textMuted
                else -> palette.textPrimary
            }
            val note = status?.label ?: if (!isAvailable) "不可下载" else if (isCurrent) "当前集" else null
            val noteColor = when {
                checked -> palette.accent.copy(alpha = 0.85f)
                status == DownloadStatus.DONE -> palette.emerald
                status == DownloadStatus.PAUSED -> palette.amber
                status == DownloadStatus.FAILED -> palette.danger
                status?.active == true -> palette.accent
                isCurrent -> palette.accent
                else -> palette.textMuted
            }

            Surface(
                checked = checked,
                enabled = isAvailable,
                onCheckedChange = { onToggle(i, it) },
                shape = RoundedCornerShape(14.dp),
                color = bg,
                border = border,
            ) {
                Box(Modifier.height(if (compact) 54.dp else 60.dp)) {
                    if (checked) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = palette.onAccent,
                                modifier = Modifier.size(9.dp),
                            )
                        }
                    } else if (status == DownloadStatus.DONE) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            tint = palette.emerald,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(12.dp),
                        )
                    }

                    Column(
                        Modifier
                            .align(Alignment.Center)
                            .padding(start = 6.dp, end = 6.dp, top = if (note != null && (checked || status == DownloadStatus.DONE)) 4.dp else 0.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = source.episodes[i].name.ifBlank { "第${i + 1}集" },
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = if (compact) 13.sp else 13.5.sp,
                            fontWeight = if (checked || isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        )
                        if (note != null) {
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = note,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = noteColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimaryDownloadButton(
    selectedCount: Int,
    onClick: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDownloadPalette()
    Button(
        onClick = onClick,
        enabled = selectedCount > 0,
        modifier = modifier.height(if (compact) 42.dp else 48.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.accent,
            contentColor = palette.onAccent,
            disabledContainerColor = palette.cardAlt,
            disabledContentColor = palette.textMuted,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (selectedCount == 0) "请选择剧集" else "下载 $selectedCount 集",
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 14.sp else 15.5.sp,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        )
    }
}
