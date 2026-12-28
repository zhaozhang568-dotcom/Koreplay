package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.github.tvbox.osc.mobile.data.DetailViewModel
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.extension.MobileExtensions
import com.github.tvbox.osc.mobile.extension.PlaybackProgress
import com.github.tvbox.osc.mobile.plugins.vpm.VpmRuntime
import com.fongmi.vodplus.module.PlaybackSession
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

internal fun PlayRequest.reportVpmPlayback(position: Long, completed: Boolean, event: PlaybackSession.Event) {
    val entry = historyEntry ?: return
    VpmRuntime.reportPlayback(
        entry.sourceKey, entry.id, episodeReference.ifBlank { entry.watchedEpisodeName },
        position, completed, event,
    )
}

/** 切集时页面可能已选中下一集，季集信息始终取自播放请求。 */
internal fun DetailUiState.dispatchPlaybackProgress(
    media: PlayRequest,
    position: Long,
    duration: Long,
    completed: Boolean,
) {
    media.reportVpmPlayback(position, completed, if (completed) PlaybackSession.Event.STOP else PlaybackSession.Event.PROGRESS)
    val progress = playbackProgress(media, position, duration, completed) ?: return
    MobileExtensions.registry.playbackListeners.forEach { listener ->
        runCatching { listener.onProgress(progress) }
            .onFailure { android.util.Log.e("PlayerSession", "Playback listener failed", it) }
    }
}

internal fun DetailUiState.playbackProgress(
    media: PlayRequest,
    position: Long,
    duration: Long,
    completed: Boolean,
): PlaybackProgress? {
    val info = info ?: return null
    val entry = media.historyEntry ?: return null
    if (info.historyApi != media.historyApi || info.id != entry.id || info.sourceKey != entry.sourceKey) return null
    return PlaybackProgress(
        tmdbId = tmdb?.tmdbId?.toString(),
        title = info.name,
        sourceKey = info.sourceKey,
        sourceName = info.sourceName,
        vodId = info.id,
        pic = info.pic,
        position = position,
        episodeName = entry.watchedEpisodeName,
        episodeIndex = entry.playIndex,
        duration = duration,
    ).apply { this.completed = completed }
}

/**
 * Keeps the detail-page playback controller alive outside the detail page.
 * The detail screen only renders controls now; session ownership, request
 * collection, auto-next, background playback and lifecycle all live here.
 */
@Composable
internal fun GlobalPlayerRuntime(
    session: PlayerSession,
    detailVm: DetailViewModel,
    context: Context,
    ownerKey: String?,
    holder: GlobalPlayerSession,
) {
    DisposableEffect(session, detailVm, context) {
        detailVm.attachSeamlessDriver(session)
        session.onHistoryProgress = { media, position, duration ->
            detailVm.state.value.dispatchPlaybackProgress(media, position, duration, completed = false)
        }
        session.onHistoryCompleted = { media, position, duration ->
            detailVm.state.value.dispatchPlaybackProgress(media, position, duration, completed = true)
        }
        session.onPlaybackError = detailVm::onPlaybackError
        session.onRefreshLive = { active -> detailVm.refreshLivePlayback(active) }
        session.onPreloadTick = { snap -> detailVm.onPreloadProgress(context, snap) }
        session.onSeamlessAdopted = { token -> detailVm.adoptSeamlessTransition(context, token) }
        session.onRecoverPreload = { failed -> detailVm.recoverFailedPreload(context, failed) }
        session.onAbortQueuedPreload = { failed -> detailVm.abortQueuedPreload(context, failed) }
        session.onEpisodePlaybackReady = { detailVm.onEpisodePlaybackReady() }
        session.onPlaybackFailed = { failed, pos -> detailVm.autoSwitchSourceOnFailure(failed, pos) }
        session.preloadStatusProvider = { detailVm.preloadStatusText() }
        session.onCompleted = {
            if (!detailVm.state.value.resolving) {
                playAdjacentFromState(session, detailVm, 1)
            }
        }
        onDispose {
            val current = holder.session
            if (current == null || current === session) {
                detailVm.attachSeamlessDriver(null)
            }
            session.onHistoryProgress = null
            session.onHistoryCompleted = null
            session.onPlaybackError = null
            session.onRefreshLive = null
            session.onPreloadTick = null
            session.onSeamlessAdopted = null
            session.onRecoverPreload = null
            session.onAbortQueuedPreload = null
            session.onEpisodePlaybackReady = null
            session.onPlaybackFailed = null
            session.preloadStatusProvider = null
            session.onCompleted = null
        }
    }

    LaunchedEffect(session, ownerKey) {
        coroutineScope {
            launch {
                com.github.tvbox.osc.mobile.node.NodeUiEvents.danmuPushes.collect { url ->
                    if (session.applyPushedDanmaku(url)) {
                        com.github.tvbox.osc.mobile.node.NodeJsSpiderService.acknowledgeDanmuPush(url)
                    }
                }
            }
            yield()
            com.github.tvbox.osc.mobile.node.NodeJsSpiderService.dispatchPendingDanmuPushIfAny()
        }
    }

    LaunchedEffect(session, detailVm, ownerKey) {
        var lastRequest: PlayRequest? = null
        detailVm.state.collect { latest ->
            session.updateEpisodeTitle(latest.currentEpisode?.name.orEmpty())
            val request = latest.inlinePlay
            session.onLiveResolutionState(latest.resolving, request)
            if (request != lastRequest) {
                lastRequest = request
                if (request != null &&
                    !session.isAdoptedSeamless(request) &&
                    !session.isCurrentMediaActive(request)
                ) {
                    session.play(request)
                    com.github.tvbox.osc.mobile.node.NodeJsSpiderService.dispatchPendingDanmuPushIfAny()
                }
            }
        }
    }

    val backgroundPlayback = session.backgroundPlayback
    DisposableEffect(session, backgroundPlayback, context) {
        if (backgroundPlayback) {
            BackgroundPlaybackService.enable(
                context,
                session,
                { playAdjacentFromState(session, detailVm, -1) },
                { playAdjacentFromState(session, detailVm, 1) },
            )
        } else {
            BackgroundPlaybackService.disable(context, session)
        }
        onDispose {
            if (backgroundPlayback) BackgroundPlaybackService.disable(context, session)
        }
    }

    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, session) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> session.onBackground()
                androidx.lifecycle.Lifecycle.Event.ON_START -> session.onForeground()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

internal fun playAdjacentFromState(
    session: PlayerSession,
    detailVm: DetailViewModel,
    offset: Int,
) {
    val latest = detailVm.state.value
    val episodes = latest.visibleEpisodes
    val at = episodes.indexOfFirst { it.first == latest.episodeIndex }
    if (at < 0) return
    val next = episodes.getOrNull(at + offset)
    if (next != null) {
        if (offset == 1 && session.trySeamlessNext(next.first)) return
        detailVm.play(next.first)
    } else if (offset > 0 && session.repeat == RepeatMode.Loop && episodes.size > 1) {
        val loopFirst = episodes.first().first
        if (session.trySeamlessNext(loopFirst)) return
        detailVm.play(loopFirst)
    }
}
