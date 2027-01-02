package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.EpisodeDisplayMode
import com.github.tvbox.osc.mobile.data.episodeLabel
import com.github.tvbox.osc.mobile.data.hasTmdbEpisodeText
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.modern.ModernIconButton
import com.github.tvbox.osc.mobile.ui.detail.PanLinkBadge
import com.github.tvbox.osc.mobile.ui.detail.icon
import com.orhanobut.hawk.Hawk
import com.github.tvbox.osc.mobile.data.PlaySource
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal data class EpisodePanelGridSpec(
    val columns: GridCells,
    val showPanBadge: Boolean,
)

/**
 * 最长那条集名大概占多宽：网盘那种长文件名据此把格子放宽，别让名字只剩半截。
 * 只量字符数最多的几十条，换线路才重算一次；单格宽度够宽（含横屏/列表模式）时同时展示网盘状态徽标。
 */
@Composable
internal fun episodePanelGridSpec(
    mode: EpisodeDisplayMode?, automaticCards: Boolean, episodes: List<Episode>, maxWidth: Dp, pageSize: Int,
    fontSize: TextUnit = 13.sp, extra: Dp = 22.dp,
): EpisodePanelGridSpec {
    if (mode == EpisodeDisplayMode.SHORT) return EpisodePanelGridSpec(GridCells.Adaptive(82.dp), showPanBadge = false)
    if (mode != null || automaticCards) return EpisodePanelGridSpec(GridCells.Fixed(1), showPanBadge = mode == EpisodeDisplayMode.SOURCE)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val samples = remember(episodes) {
        episodes.asSequence().map { it.name }.sortedByDescending { it.length }.take(24).toList()
    }
    val widest = remember(samples, fontSize, measurer) {
        val style = TextStyle(fontSize = fontSize)
        samples.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0
    }
    val cap = (maxWidth * 0.64f).coerceAtLeast(82.dp)
    val cellMin = (with(density) { widest.toDp() } + extra).coerceIn(82.dp, cap)
    val count = (maxWidth.value / cellMin.value).toInt().coerceIn(1, pageSize.coerceAtLeast(1))
    val cellWidth = (maxWidth - 8.dp * (count - 1)) / count
    return EpisodePanelGridSpec(GridCells.Fixed(count), showPanBadge = cellWidth >= 220.dp)
}

@Composable
internal fun episodePanelColumns(
    mode: EpisodeDisplayMode?, automaticCards: Boolean, episodes: List<Episode>, maxWidth: Dp, pageSize: Int,
    fontSize: TextUnit = 13.sp, extra: Dp = 22.dp,
): GridCells = episodePanelGridSpec(mode, automaticCards, episodes, maxWidth, pageSize, fontSize, extra).columns

/**
 * 选集面板：工具栏（合集 + 倒序/跳顶部/跳底部/跳当前/关闭）→ 播放源 chips → 分页 chips → 集数网格。
 * 网格列数按最长集名的目标宽度自适应（60/72/88/104dp），格子高 54、圆角 10。
 * 有 TMDB 或源自带集元数据时改用带剧照/标题/简介的富卡片列表。
 */
@Composable
internal fun EpisodePanel(
    sources: List<PlaySource>,
    sourceIndex: Int,
    episodeIndex: Int,
    onSelectSource: (Int) -> Unit,
    onPickEpisode: (Int) -> Unit,
    onDismiss: () -> Unit,
    episodeMeta: List<com.github.tvbox.osc.mobile.data.EpisodeMeta?> = emptyList(),
    toolbarActions: @Composable () -> Unit = {},
    /** 多画质：播放源条下面一行画质 chips，空则不显示 */
    qualities: List<com.github.tvbox.osc.mobile.data.QualityItem> = emptyList(),
    qualityIndex: Int = 0,
    onSelectQuality: (Int) -> Unit = {},
    allowDisplayModeSwitch: Boolean = false,
    hasSheetHeader: Boolean = false,
) {
    val modern = com.github.tvbox.osc.mobile.ui.theme.isModernUi()
    var preference by remember(allowDisplayModeSwitch) {
        mutableStateOf(if (allowDisplayModeSwitch) {
            val saved = Hawk.get<String?>(PANEL_DISPLAY_MODE_KEY, null)
            EpisodeDisplayMode.entries.firstOrNull { it.name == saved }
        } else null)
    }
    val hasTmdb = remember(episodeMeta) { episodeMeta.hasTmdbEpisodeText() }
    val defaultMode = if (hasTmdb) EpisodeDisplayMode.TMDB else EpisodeDisplayMode.SHORT
    val displayMode = if (allowDisplayModeSwitch) (preference ?: defaultMode).visible(hasTmdb) else null
    val modeButton: @Composable () -> Unit = {
        if (displayMode != null) {
            val next = displayMode.next(hasTmdb)
            val switch: () -> Unit = {
                preference = next
                Hawk.put(PANEL_DISPLAY_MODE_KEY, next.name)
            }
            val label = "切换为${next.label}"
            val icon = displayMode.icon(modern)
            if (modern) {
                ModernIconButton(icon, label, onClick = switch, size = 30.dp, iconSize = 15.dp)
            } else {
                ToolbarIcon(icon, label, onClick = switch)
            }
        }
    }
    if (modern) {
        ModernEpisodePanel(
            sources, sourceIndex, episodeIndex, onSelectSource, onPickEpisode, onDismiss,
            episodeMeta, toolbarActions, qualities, qualityIndex, onSelectQuality, displayMode, modeButton,
        )
        return
    }
    val scheme = MaterialTheme.colorScheme
    // 长按集数看完整集名
    var fullName by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reversed by remember { mutableStateOf(false) }
    val source = sources.getOrNull(sourceIndex)
    val episodes = source?.episodes.orEmpty()
    val paging = rememberEpisodePanelPaging(sourceIndex, source?.flag, episodes.size, episodeIndex, reversed, displayMode)
    val page = paging.page
    val pageCount = paging.pageCount
    val pageItems = paging.items
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Use the space left below the sheet header; dialog configuration can differ from the host.
    val compactControls = hasSheetHeader && maxHeight < 300.dp
    Column(Modifier.fillMaxSize().testTag("playerEpisodePanel")) {
        // 工具栏
        Row(
            modifier = if (hasSheetHeader) {
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainerLow).horizontalScroll(rememberScrollState()).height(36.dp)
            } else Modifier.fillMaxWidth().height(45.dp).padding(horizontal = 14.dp),
            horizontalArrangement = if (hasSheetHeader) Arrangement.SpaceEvenly else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!hasSheetHeader) {
                Text("合集", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                if (episodes.isNotEmpty()) {
                    Text(
                        "  共 ${episodes.size} 集",
                        modifier = Modifier.weight(1f),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else Spacer(Modifier.weight(1f))
            }
            modeButton()
            ToolbarIcon(
                icon = if (reversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                label = if (reversed) "切换为正序" else "切换为倒序",
            ) { reversed = !reversed }
            ToolbarIcon(Icons.Rounded.VerticalAlignTop, "跳至顶部") { paging.jumpTo(0) }
            ToolbarIcon(Icons.Rounded.VerticalAlignBottom, "跳至底部") { paging.jumpTo(episodes.lastIndex) }
            ToolbarIcon(Icons.Rounded.MyLocation, "跳至当前") { paging.jumpTo(paging.currentPosition) }
            toolbarActions()
            if (!hasSheetHeader) ToolbarIcon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant, onClick = onDismiss)
        }

        if (compactControls) {
            CompactEpisodeOptions(
                sources = sources, sourceIndex = sourceIndex, onSelectSource = onSelectSource,
                qualities = qualities, qualityIndex = qualityIndex, onSelectQuality = onSelectQuality,
                episodeCount = episodes.size, page = page, pageCount = pageCount, reversed = reversed,
                onSelectPage = { paging.jumpTo(it * EpisodesPerPage) },
            )
        }
        // 播放源 chips
        if (!compactControls && sources.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                sources.forEachIndexed { index, source ->
                    val selected = index == sourceIndex
                    Row(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .clickable { onSelectSource(index) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = source.flag.ifBlank { "线路${index + 1}" },
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                        if (source.episodes.isEmpty()) {
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = scheme.error.copy(alpha = 0.85f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        // 画质行：播放源条下面的条形 chips；单画质不显示
        if (!compactControls && qualities.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "画质",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                )
                qualities.forEachIndexed { index, quality ->
                    val selected = index == qualityIndex
                    Row(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .clickable { onSelectQuality(index) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = quality.name,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 分页 chips（超过 50 集才显示）
        if (!compactControls && episodes.size > EpisodesPerPage) {
            LazyRow(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("episodePanelRangeBar"),
                state = rememberSelectionRowState(page),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(pageCount) { index ->
                    val label = episodeRangeLabel(index, episodes.size, reversed)
                    val selected = index == page
                    Box(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .selectable(selected = selected, onClick = { paging.jumpTo(index * EpisodesPerPage) })
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 集数网格
        if (episodes.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("暂无集数", fontSize = 14.sp, color = scheme.onSurfaceVariant)
            }
            return@Column
        }

        // 紧凑网格：每格至少 82dp，集名太长（网盘文件名）时按最长那条放宽
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            // 有 TMDB 每集元数据 = 富卡片单列；否则自适应网格
            val automaticCards = displayMode == null && (episodeMeta.isNotEmpty() || episodes.any { it.hasVisualMetadata })
            val gridSpec = episodePanelGridSpec(displayMode, automaticCards, episodes, maxWidth, pageItems.size)
            LazyVerticalGrid(
                state = paging.grid,
                columns = gridSpec.columns,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 7.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(pageItems, key = { it }) { originalIndex ->
                    val episode = episodes[originalIndex]
                    val isCurrent = originalIndex == episodeIndex
                    val meta = episodeMeta.getOrNull(originalIndex)
                    if (automaticCards || (displayMode == EpisodeDisplayMode.TMDB && meta != null)) {
                        val tmdb = displayMode == EpisodeDisplayMode.TMDB
                        val sourceTitle = episode.name.ifBlank { meta?.name?.takeIf { it.isNotBlank() } ?: "第${originalIndex + 1}集" }
                        val title = if (tmdb) EpisodeDisplayMode.TMDB.episodeLabel(episode, originalIndex, meta)
                            else meta?.episodeNumber?.let { "第${it}集 $sourceTitle" } ?: sourceTitle
                        val still = TmdbApi.getImageUrl(meta?.stillPath, "w300")
                        RichEpisodeCell(
                            title = title,
                            description = if (tmdb) meta?.overview.orEmpty() else episode.displaySubtitle.ifBlank { meta?.overview.orEmpty() },
                            still = if (tmdb) still else episode.displayImage.ifBlank { still },
                            meta = meta,
                            isCurrent = isCurrent,
                            url = episode.url,
                            onClick = {
                                onPickEpisode(originalIndex)
                                onDismiss()
                            },
                        )
                        return@items
                    }
                    val alignStart = displayMode == EpisodeDisplayMode.SOURCE || gridSpec.showPanBadge
                    Row(
                        Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isCurrent) scheme.primary.copy(alpha = 0.10f)
                                else scheme.surfaceContainerHighest.copy(alpha = 0.35f),
                            )
                            .border(
                                width = if (isCurrent) 1.5.dp else 0.5.dp,
                                color = if (isCurrent) scheme.primary else scheme.outlineVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .combinedClickable(
                                onClick = {
                                    onPickEpisode(originalIndex)
                                    onDismiss()
                                },
                                onLongClick = {
                                    fullName = "第 ${originalIndex + 1} 集" to
                                        episode.name.ifBlank { "第${originalIndex + 1}集" }
                                },
                            )
                            .padding(horizontal = if (alignStart) 10.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (alignStart) Arrangement.Start else Arrangement.Center,
                    ) {
                        if (isCurrent) {
                            Icon(
                                Icons.Rounded.PlayCircle,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = displayMode?.episodeLabel(episode, originalIndex, meta)
                                ?: com.github.tvbox.osc.mobile.data.EpisodeNumber.label(episode.name, originalIndex),
                            fontSize = 13.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) scheme.primary else scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = if (isCurrent) TextOverflow.Clip else TextOverflow.Ellipsis,
                            textAlign = if (alignStart) TextAlign.Start else TextAlign.Center,
                            // 只有正在播的那集跑马灯，其余保持截断
                            modifier = (if (alignStart) Modifier.weight(1f) else Modifier)
                                .then(if (isCurrent) Modifier.basicMarquee() else Modifier),
                        )
                        if (gridSpec.showPanBadge) {
                            PanLinkBadge(episode.url, Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }
    }
    fullName?.let { (label, name) -> EpisodeNameCard(label, name) { fullName = null } }
    }
}

private data class CompactEpisodeOption(
    val key: String,
    val label: String,
    val selected: Boolean = false,
    val warning: Boolean = false,
    val onClick: (() -> Unit)? = null,
)

/** Keep the controls on one rail so short landscape sheets retain room for episodes. */
@Composable
private fun CompactEpisodeOptions(
    sources: List<PlaySource>,
    sourceIndex: Int,
    onSelectSource: (Int) -> Unit,
    qualities: List<com.github.tvbox.osc.mobile.data.QualityItem>,
    qualityIndex: Int,
    onSelectQuality: (Int) -> Unit,
    episodeCount: Int,
    page: Int,
    pageCount: Int,
    reversed: Boolean,
    onSelectPage: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val options = buildList {
        if (sources.isNotEmpty()) {
            add(CompactEpisodeOption("sources-label", "播放源"))
            sources.forEachIndexed { index, source ->
                add(CompactEpisodeOption("source-" + index, source.flag.ifBlank { "线路" + (index + 1) },
                    selected = index == sourceIndex, warning = source.episodes.isEmpty(),
                    onClick = { onSelectSource(index) }))
            }
        }
        if (qualities.size > 1) {
            add(CompactEpisodeOption("qualities-label", "画质"))
            qualities.forEachIndexed { index, quality ->
                add(CompactEpisodeOption("quality-" + index, quality.name, selected = index == qualityIndex,
                    onClick = { onSelectQuality(index) }))
            }
        }
        if (episodeCount > EpisodesPerPage) {
            add(CompactEpisodeOption("pages-label", "分集"))
            repeat(pageCount) { index ->
                val label = episodeRangeLabel(index, episodeCount, reversed)
                add(CompactEpisodeOption("page-" + index, label, selected = index == page,
                    onClick = { onSelectPage(index) }))
            }
        }
    }
    if (options.isEmpty()) return

    var focusKey by remember { mutableStateOf(if (page > 0) "page-" + page else "source-" + sourceIndex) }
    var previousSource by remember { mutableIntStateOf(sourceIndex) }
    var previousQuality by remember { mutableIntStateOf(qualityIndex) }
    var previousPage by remember { mutableIntStateOf(page) }
    var previousReversed by remember { mutableStateOf(reversed) }
    LaunchedEffect(sourceIndex, qualityIndex, page, reversed) {
        focusKey = when {
            sourceIndex != previousSource -> "source-" + sourceIndex
            qualityIndex != previousQuality -> "quality-" + qualityIndex
            page != previousPage || reversed != previousReversed -> "page-" + page
            else -> focusKey
        }
        previousSource = sourceIndex
        previousQuality = qualityIndex
        previousPage = page
        previousReversed = reversed
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerLow)
            .padding(4.dp).testTag("tmdbCompactEpisodeOptions"),
        state = rememberSelectionRowState(options.indexOfFirst { it.key == focusKey }),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(options.size, key = { options[it].key }) { index ->
            val option = options[index]
            val pick = option.onClick
            if (pick == null) {
                Text(option.label, Modifier.padding(start = 8.dp, end = 4.dp), fontSize = 11.sp,
                    color = scheme.onSurfaceVariant)
            } else {
                Row(
                    Modifier.heightIn(min = 30.dp).widthIn(max = 220.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (option.selected) scheme.primaryContainer else Color.Transparent)
                        .selectable(selected = option.selected, onClick = pick)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(option.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (option.selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (option.selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false))
                    if (option.warning) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.WarningAmber, null, Modifier.size(14.dp), tint = scheme.error.copy(alpha = .85f))
                    }
                }
            }
        }
    }
}

/** 长按集数：整条集名摊开看，网盘那种上百字也放得下，字可以选中复制。
 *  卡片自带实底配色，不吃当前主题——播放器面板里的主题是玻璃半透明的，跟着主题走会糊成一片。 */
@Composable
internal fun EpisodeNameCard(label: String, name: String, onDismiss: () -> Unit) {
    val cardBg = Color(0xFF23262C)
    val labelColor = Color(0xFF9AA0AB)
    val bodyColor = Color(0xFFF3F4F6)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(cardBg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text(label, fontSize = 12.sp, color = labelColor)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(name, fontSize = 15.sp, lineHeight = 22.sp, color = bodyColor)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("点空白处关闭", fontSize = 11.sp, color = labelColor.copy(alpha = 0.8f))
        }
    }
}

/** 面板之外的长按（详情页集卡）：卡片放进独立窗口 */
@Composable
internal fun EpisodeNameOverlay(label: String, name: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        EpisodeNameCard(label, name, onDismiss)
    }
}

@Composable
internal fun EpisodeDownloadAction(onDownload: (() -> Unit)?) {
    if (onDownload != null) ToolbarIcon(Icons.Rounded.Download, "下载", onClick = onDownload)
}

@Composable
private fun ToolbarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}


/** 带剧照/标题/简介的富集卡 */
@Composable
private fun RichEpisodeCell(
    title: String,
    description: String,
    still: String,
    meta: com.github.tvbox.osc.mobile.data.EpisodeMeta?,
    isCurrent: Boolean,
    url: String = "",
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isCurrent) scheme.primary.copy(alpha = 0.10f)
                else scheme.surfaceContainerHighest.copy(alpha = 0.35f),
            )
            .border(
                width = if (isCurrent) 1.5.dp else 0.5.dp,
                color = if (isCurrent) scheme.primary else scheme.outlineVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 100.dp, height = 75.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            if (still.isNotEmpty()) {
                coil3.compose.AsyncImage(
                    model = com.github.tvbox.osc.mobile.ui.image.rememberPicModel(still),
                    contentDescription = title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    androidx.compose.material.icons.Icons.Rounded.PlayCircle,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isCurrent) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val metaLine = listOfNotNull(
                meta?.airDate?.takeIf { it.isNotBlank() },
                meta?.runtime?.let { "${it}分钟" },
                meta?.voteAverage?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
            ).joinToString(" · ")
            if (metaLine.isNotEmpty()) {
                Text(metaLine, fontSize = 10.sp, color = scheme.outline, maxLines = 1)
            }
            if (url.isNotBlank()) PanLinkBadge(url, Modifier.padding(top = 4.dp))
        }
    }
}

private const val PANEL_DISPLAY_MODE_KEY = "playerEpisodePanelDisplayMode"
