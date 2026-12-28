package com.github.tvbox.osc.mobile.ext.audio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ext.audio.AudioFullscreen
import com.github.tvbox.osc.mobile.ext.audio.data.AudioPlayback
import com.github.tvbox.osc.mobile.ext.audio.data.AudioProgress
import com.github.tvbox.osc.mobile.ext.audio.data.AudioRepository
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.DownloadCenterScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingSearchScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingShelfScreen
import com.github.tvbox.osc.mobile.reading.ui.rememberReadingSearchState
import kotlinx.coroutines.launch

/** 听书 tab 内部路由：首页 → 专辑详情 → 沉浸播放器，外加搜索、收藏书架、下载与历史 */
internal sealed interface AudioRoute {
    object Home : AudioRoute
    object Search : AudioRoute
    object History : AudioRoute
    object Downloads : AudioRoute
    object Shelf : AudioRoute
    object Play : AudioRoute
    data class Detail(val item: ReadingItem) : AudioRoute
}

@Composable
internal fun AudioTabScreen(bottomPadding: Dp) {
    val context = LocalContext.current
    val state = remember { AudioHomeState() }
    val scope = rememberCoroutineScope()
    var route by remember { mutableStateOf<AudioRoute>(AudioRoute.Home) }
    var resuming by remember { mutableStateOf(false) }

    LaunchedEffect(AudioPlayback.openRequest) {
        if (AudioPlayback.openRequest && AudioPlayback.alive) {
            AudioPlayback.openRequest = false
            route = AudioRoute.Play
        } else if (AudioPlayback.openRequest) {
            AudioPlayback.openRequest = false
        }
    }

    val searchState = rememberReadingSearchState(state.sources, state.source, "听书") { source, word, page ->
        AudioRepository.search(source, word, page)
    }

    fun sourceOf(key: String): ReadingSource? =
        state.sources.firstOrNull { it.key == key }
            ?: AudioStore.sources().firstOrNull { it.key == key }
            ?: state.source

    fun start(detail: ReadingDetail, index: Int, positionMs: Long) {
        if (detail.chapters.isEmpty()) return
        AudioPlayback.open(
            context = context,
            sourceKey = detail.item.sourceKey,
            target = detail.item,
            list = detail.chapters,
            index = index.coerceIn(0, detail.chapters.size - 1),
            startMs = positionMs,
        )
        route = AudioRoute.Play
    }

    fun resume(record: AudioProgress) {
        val source = sourceOf(record.sourceKey)
        if (source == null) {
            route = AudioRoute.Detail(record.item)
            return
        }
        scope.launch {
            resuming = true
            val detail = runCatching { AudioRepository.detail(source, record.item.id) }.getOrNull()
            resuming = false
            if (detail != null && detail.chapters.isNotEmpty()) {
                val item = detail.item.copy(sourceKey = record.sourceKey)
                start(detail.copy(item = item), record.chapterIndex, record.positionMs)
            } else {
                route = AudioRoute.Detail(record.item)
            }
        }
    }

    val miniBarShown = route != AudioRoute.Play && AudioPlayback.alive
    val homeBottomPadding = if (miniBarShown) bottomPadding + 78.dp else bottomPadding
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val subpageBottom = if (miniBarShown) systemBottom + 78.dp else systemBottom

    LaunchedEffect(route) {
        AudioFullscreen.navHidden = route != AudioRoute.Home
    }
    DisposableEffect(Unit) {
        onDispose { AudioFullscreen.navHidden = false }
    }

    BackHandler(enabled = route != AudioRoute.Home) {
        state.revision += 1
        route = when (route) {
            AudioRoute.Play -> AudioPlayback.item?.let { AudioRoute.Detail(it) } ?: AudioRoute.Home
            else -> AudioRoute.Home
        }
    }

    Box(Modifier.fillMaxSize()) {
        Crossfade(targetState = route, animationSpec = tween(180), label = "audioRoute") { current ->
            when (current) {
                AudioRoute.Home -> AudioHomeScreen(
                    state = state,
                    bottomPadding = homeBottomPadding,
                    onOpen = { item -> route = AudioRoute.Detail(item) },
                    onResume = ::resume,
                    onOpenPlayer = { if (AudioPlayback.alive) route = AudioRoute.Play },
                    onSearch = { route = AudioRoute.Search },
                    onHistory = { route = AudioRoute.History },
                    onShelf = { route = AudioRoute.Shelf },
                    onDownloads = { route = AudioRoute.Downloads },
                )

                AudioRoute.Shelf -> ReadingShelfScreen(
                    title = "听书收藏",
                    items = AudioStore.shelf(),
                    bottomPadding = subpageBottom,
                    onBack = {
                        state.revision += 1
                        route = AudioRoute.Home
                    },
                    onOpen = { item -> route = AudioRoute.Detail(item) },
                    onRemove = { item ->
                        AudioStore.toggleShelf(item)
                        state.revision += 1
                    },
                    domain = ReadingDomain.Audio,
                    progressHint = { item -> AudioStore.progress(item.sourceKey, item.id)?.hint },
                )

                AudioRoute.Downloads -> DownloadCenterScreen(
                    bottomPadding = subpageBottom,
                    onBack = { route = AudioRoute.Home },
                )

                AudioRoute.Search -> ReadingSearchScreen(
                    state = searchState,
                    kind = "听书",
                    bottomPadding = subpageBottom,
                    onBack = { route = AudioRoute.Home },
                    onOpen = { item -> route = AudioRoute.Detail(item) },
                    domain = ReadingDomain.Audio,
                )

                AudioRoute.History -> AudioHistoryScreen(
                    bottomPadding = subpageBottom,
                    onBack = { route = AudioRoute.Home },
                    onResume = ::resume,
                )

                is AudioRoute.Detail -> AudioDetailScreen(
                    source = sourceOf(current.item.sourceKey),
                    item = current.item,
                    bottomPadding = systemBottom,
                    onBack = {
                        state.revision += 1
                        route = AudioRoute.Home
                    },
                    onPlay = { detail, chapterIndex, positionMs ->
                        start(detail, chapterIndex, positionMs)
                    },
                    onChanged = { state.revision += 1 },
                )

                AudioRoute.Play -> AudioPlayerScreen(
                    onBack = {
                        AudioPlayback.saveProgress()
                        state.revision += 1
                        route = AudioPlayback.item?.let { AudioRoute.Detail(it) } ?: AudioRoute.Home
                    },
                )
            }
        }

        if (resuming) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                ReadingLoading("正在连接音频进度…")
            }
        }
    }
}
