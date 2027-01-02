package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.EpisodeMeta
import com.github.tvbox.osc.mobile.data.EpisodeDisplayMode
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.QualityItem
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.modern.EqualizerBars
import com.github.tvbox.osc.mobile.ui.modern.ModernChip
import com.github.tvbox.osc.mobile.ui.modern.ModernIconButton
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import com.github.tvbox.osc.mobile.ui.modern.ModernPoster
import com.github.tvbox.osc.mobile.ui.modern.modernClick
import com.github.tvbox.osc.mobile.ui.modern.modernPalette
import com.github.tvbox.osc.mobile.ui.player.EpisodeNameOverlay
import com.github.tvbox.osc.mobile.ui.player.episodeRangeLabel
import com.github.tvbox.osc.mobile.ui.player.rememberSelectionRowState

/** 小标题 + 计数 + 一行横滑胶囊（线路、画质共用）；左右边距放进列表里，滑动贴边 */
@Composable
private fun ChipSection(title: String, count: String?, modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val palette = modernPalette()
    val shade = if (palette.glass && palette.dark) TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f)) else TextStyle.Default
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = palette.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, style = shade)
            if (count != null) Text("  $count", color = palette.tertiary, fontSize = 12.sp, style = shade)
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
internal fun ModernSourceSelector(sources: List<PlaySource>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    ChipSection("线路", "${sources.size} 条", modifier) {
        items(sources.size) { index ->
            val source = sources[index]
            ModernChip(
                label = source.flag.ifBlank { "线路${index + 1}" },
                selected = index == selected,
                onClick = { onSelect(index) },
                height = 34.dp,
                trailing = if (source.episodes.isEmpty()) ({
                    Icon(Icons.Rounded.WarningAmber, contentDescription = "无剧集", tint = Color(0xFFFF9F0A), modifier = Modifier.size(14.dp))
                }) else null,
            )
        }
    }
}

@Composable
internal fun ModernQualitySelector(qualities: List<QualityItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    ChipSection("画质", null, modifier) {
        items(qualities.size) { index ->
            ModernChip(qualities[index].name, index == selected, onClick = { onSelect(index) }, height = 34.dp)
        }
    }
}

/** 选集分段合集栏：超长剧集按每 50 集分组，正序 1-50…，倒序 1235-1186… */
@Composable
internal fun ModernEpisodeRangeBar(
    pageCount: Int,
    selectedPage: Int,
    totalCount: Int,
    reversed: Boolean,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier.fillMaxWidth().testTag("detailEpisodeRangeBar"),
        state = rememberSelectionRowState(selectedPage),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(pageCount) { index ->
            val label = episodeRangeLabel(index, totalCount, reversed)
            val isSelected = index == selectedPage
            ModernChip(
                label = label,
                selected = isSelected,
                onClick = { onSelectPage(index) },
                modifier = Modifier.semantics { selected = isSelected },
                height = 30.dp,
            )
        }
    }
}

internal fun EpisodeDisplayMode.icon(modern: Boolean) = when (this) {
    EpisodeDisplayMode.SHORT -> if (modern) ModernIcons.Grid else Icons.Rounded.GridView
    EpisodeDisplayMode.SOURCE -> if (modern) ModernIcons.ListRows else Icons.Rounded.Subject
    EpisodeDisplayMode.TMDB -> if (modern) ModernIcons.Tv else Icons.Rounded.ViewAgenda
}

/** 选集标题行：「选集」+ 正在播放（律动条）+ 布局/定位/排序三枚圆钮 */
@Composable
internal fun ModernEpisodeHeader(
    current: Episode?,
    reversed: Boolean,
    mode: EpisodeDisplayMode,
    nextMode: EpisodeDisplayMode,
    resolving: Boolean,
    playing: () -> Boolean,
    onToggleReversed: () -> Unit,
    onToggleLayout: () -> Unit,
    onLocate: () -> Unit,
    onDownload: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = modernPalette()
    val shade = if (palette.glass && palette.dark) TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f)) else TextStyle.Default
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("选集", color = palette.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, style = shade)
        Spacer(Modifier.width(10.dp))
        if (current != null) {
            EqualizerBars(palette.accent, playing = playing())
            Spacer(Modifier.width(6.dp))
        }
        Text(
            current?.name ?: "请选择集数",
            color = if (current != null) palette.accent else palette.tertiary,
            fontSize = 13.sp,
            fontWeight = if (current != null) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = shade,
            modifier = Modifier.weight(1f),
        )
        if (resolving) {
            CircularProgressIndicator(color = palette.secondary, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(8.dp))
        }
        if (onDownload != null) {
            ModernIconButton(Icons.Rounded.Download, "离线下载", onClick = onDownload, size = 30.dp, iconSize = 17.dp)
            Spacer(Modifier.width(6.dp))
        }
        ModernIconButton(mode.icon(modern = true), "切换为${nextMode.label}", onClick = onToggleLayout, size = 30.dp, iconSize = 15.dp)
        Spacer(Modifier.width(6.dp))
        ModernIconButton(ModernIcons.Locate, "定位当前集", onClick = onLocate, size = 30.dp, iconSize = 16.dp)
        Spacer(Modifier.width(6.dp))
        ModernIconButton(
            ModernIcons.Sort,
            if (reversed) "切换为正序" else "切换为倒序",
            onClick = onToggleReversed,
            size = 30.dp,
            iconSize = 16.dp,
            tint = if (reversed) palette.onAccent else palette.label,
            background = if (reversed) palette.accent else null,
        )
    }
}

/** 选集格：选中强调色实底 + 律动条；壁纸、沉浸背景下是半透明玻璃格 */
@Composable
internal fun ModernEpisodeCell(
    episode: Episode, index: Int, label: String, selected: Boolean, compact: Boolean,
    playing: () -> Boolean, onClick: () -> Unit,
) {
    val palette = modernPalette()
    val shape = RoundedCornerShape(10.dp)
    // 长按看完整集名
    var fullName by remember { mutableStateOf<String?>(null) }
    fullName?.let { EpisodeNameOverlay("第 ${index + 1} 集", it) { fullName = null } }
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (compact) 38.dp else 46.dp)
            .modernClick(
                pressed = 0.94f,
                onLongClick = { fullName = episode.name.ifBlank { "第${index + 1}集" } },
                onClick = onClick,
            )
            .clip(shape)
            .background(if (selected) palette.accent else palette.fill)
            .padding(horizontal = if (compact) 6.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compact) Arrangement.Center else Arrangement.Start,
    ) {
        if (selected && compact) {
            EqualizerBars(palette.onAccent, playing = playing())
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            color = if (selected) palette.onAccent else palette.label,
            fontSize = 13.5.sp,
            lineHeight = 16.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (compact) TextAlign.Center else TextAlign.Start,
            modifier = (if (compact) Modifier else Modifier.weight(1f))
                .then(if (selected && !compact) Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 30.dp) else Modifier),
        )
        if (!compact) PanLinkBadge(episode.url, Modifier.padding(start = 6.dp), onAccent = selected)
        if (selected && !compact) {
            Spacer(Modifier.width(6.dp))
            EqualizerBars(palette.onAccent, playing = playing())
        }
    }
}

/** 带剧照/简介的集卡（TMDB 或源自带每集信息时，列表模式下用） */
@Composable
internal fun ModernRichEpisodeCell(
    episode: Episode, fallbackName: String, meta: EpisodeMeta?, selected: Boolean, playing: () -> Boolean,
    onClick: () -> Unit,
) {
    val title = episode.name.ifBlank { meta?.name?.takeIf { it.isNotBlank() } ?: fallbackName }
    val still = episode.displayImage.ifBlank { TmdbApi.getImageUrl(meta?.stillPath, "w300") }
    ModernEpisodeCard(
        meta?.episodeNumber?.let { "第${it}集 · $title" } ?: title,
        episode.displaySubtitle.ifBlank { meta?.overview.orEmpty() }, still, selected, playing, onClick,
        imageDescription = title, url = episode.url,
    )
}

@Composable
internal fun ModernEpisodeCard(
    title: String, description: String, still: String, selected: Boolean, playing: () -> Boolean,
    onClick: () -> Unit, imageDescription: String = title, url: String = "",
) {
    val palette = modernPalette()
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .modernClick(pressed = 0.98f, onClick = onClick)
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.fill)
            .then(if (selected) Modifier.border(1.dp, palette.accent.copy(alpha = 0.6f), shape) else Modifier)
            .padding(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 104.dp, height = 58.dp).clip(RoundedCornerShape(8.dp))) {
            ModernPoster(still, imageDescription, Modifier.fillMaxSize(), iconSize = 18.dp)
            if (selected) {
                Row(
                    Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EqualizerBars(Color.White, playing = playing())
                    Text(" 播放中", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (selected) palette.accent else palette.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
                    .then(if (selected) Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 30.dp) else Modifier),
            )
            if (description.isNotBlank()) {
                Text(description, color = palette.secondary, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            if (url.isNotBlank()) PanLinkBadge(url, Modifier.padding(top = 4.dp))
        }
    }
}
