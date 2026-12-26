package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.LazyListState
import com.github.tvbox.osc.mobile.ui.player.rememberSelectionRowState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.EpisodeMeta
import com.github.tvbox.osc.mobile.data.inlinePlayerEpisodeMetadata
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.previewEpisodeIndices
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonSummary
import com.github.tvbox.osc.mobile.ui.detail.PanLinkBadge
import com.github.tvbox.osc.mobile.ui.detail.PanLinkBadgeStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class TmdbPreviewPlayback(
    val sources: List<PlaySource>,
    val sourceIndex: Int,
    val seasonNumber: Int?,
    val targets: Map<Int, Int>?,
    val playingIndex: Int?,
    val selectSource: (Int) -> Unit,
    val play: (Int) -> Unit,
) {
    fun canPlay(ep: TmdbEpisodeDetail): Boolean =
        (ep.seasonNumber == null || ep.seasonNumber == seasonNumber) && targets?.containsKey(ep.episodeNumber) == true

    fun episodeUrl(ep: TmdbEpisodeDetail): String? {
        if (!canPlay(ep)) return null
        val index = targets?.get(ep.episodeNumber) ?: return null
        return sources.getOrNull(sourceIndex)?.episodes?.getOrNull(index)?.url
    }
}

@Composable
internal fun rememberPreviewRowState(season: TmdbSeasonDetail, playback: TmdbPreviewPlayback?): LazyListState {
    val current = playback?.playingIndex
    val index = if (current == null || playback.targets == null) -1 else season.episodes.indexOfFirst { ep ->
        playback.canPlay(ep) && playback.targets[ep.episodeNumber] == current
    }
    return rememberSelectionRowState(index)
}

@Composable
internal fun rememberPreviewIndices(
    seasons: List<TmdbSeasonSummary>, source: PlaySource, vodName: String, season: TmdbSeasonDetail,
): Map<Int, Int>? = key(seasons, source, vodName, season) {
    val targets by produceState<Map<Int, Int>?>(null) {
        value = withContext(Dispatchers.IO) { previewEpisodeIndices(seasons, source, vodName, season) }
    }
    targets
}

@Composable
internal fun rememberPlayerPanelMetadata(
    tvId: Int, seasons: List<TmdbSeasonSummary>, source: PlaySource, vodName: String,
    featured: TmdbSeasonDetail?, panelOpen: Boolean,
): List<EpisodeMeta?> = key(tvId, source, seasons, vodName) {
    var metadata by remember { mutableStateOf(emptyList<EpisodeMeta?>()) }
    LaunchedEffect(panelOpen) {
        if (panelOpen) {
            inlinePlayerEpisodeMetadata(tvId, seasons, source, vodName, featured).collect { metadata = it }
        }
    }
    metadata
}

@Composable
internal fun PreviewSourcePicker(playback: TmdbPreviewPlayback) {
    var expanded by remember(playback.sources) { mutableStateOf(false) }
    val canSwitch = playback.sources.size > 1
    val label = playback.sources[playback.sourceIndex].flag.ifBlank { "线路${playback.sourceIndex + 1}" }
    Box {
        Row(
            Modifier.widthIn(max = 180.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .1f))
                .testTag("tmdbPreviewSource")
                .then(if (canSwitch) Modifier.clickable(role = Role.Button, onClickLabel = "选择播放源") { expanded = true } else Modifier)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (canSwitch) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = Color.White)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 320.dp), containerColor = Color(0xFF25262C)) {
            playback.sources.forEachIndexed { index, source ->
                DropdownMenuItem(
                    text = { Text(source.flag.ifBlank { "线路${index + 1}" }, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { if (index == playback.sourceIndex) Icon(Icons.Rounded.Check, "已选", tint = Color.White) },
                    onClick = { expanded = false; playback.selectSource(index) },
                )
            }
        }
    }
}

internal fun Modifier.previewPlayAction(playback: TmdbPreviewPlayback?, ep: TmdbEpisodeDetail): Modifier {
    if (playback == null) return this
    val number = ep.episodeNumber ?: return this
    return testTag("tmdbPreview-${playback.seasonNumber}-$number").clickable(
        enabled = playback.canPlay(ep), role = Role.Button, onClickLabel = "播放第${number}集",
    ) { playback.play(number) }
}

@Composable
internal fun BoxScope.PreviewPlayBadge(playback: TmdbPreviewPlayback?, ep: TmdbEpisodeDetail) {
    if (playback?.targets == null) return
    val badge = Modifier.align(Alignment.BottomStart).padding(7.dp)
        .background(Color.Black.copy(alpha = .65f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp)
    if (playback.canPlay(ep)) Icon(Icons.Rounded.PlayArrow, null, badge.size(16.dp), tint = Color.White)
    else Text("此源未匹配", modifier = badge, color = Color.White, fontSize = 10.sp)
    playback.episodeUrl(ep)?.let { url ->
        PanLinkBadge(
            url = url,
            modifier = Modifier.align(Alignment.TopEnd).padding(7.dp),
            style = PanLinkBadgeStyle.OnMedia,
        )
    }
}
