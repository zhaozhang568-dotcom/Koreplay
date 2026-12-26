package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.github.tvbox.osc.mobile.ui.TmdbRoute
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlaybackBinding
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import xyz.doikki.videoplayer.player.VideoView

internal data class TmdbInlineOwner(
    val route: TmdbRoute.Detail,
    val binding: TmdbPlaybackBinding,
)

/**
 * Owns the TMDB detail inline player when it outlives or collapses on the TMDB
 * detail page into the app-level mini player.
 *
 * [showInline] is true while the full inline player (with episodes, sources
 * and quality controls) is visible in the TMDB detail page; false means the
 * floating mini player is the active presentation.
 */
internal class GlobalTmdbInline(private val context: Context) {
    var session: PlayerSession? by mutableStateOf(null)
        private set

    var owner: TmdbInlineOwner? by mutableStateOf(null)
        private set

    /** True after the first stream of this owner actually started. */
    var started: Boolean by mutableStateOf(false)
        private set

    var showInline: Boolean by mutableStateOf(true)

    /** TMDB stack to restore when the mini player is expanded. */
    var returnStack: List<TmdbRoute> = emptyList()

    /** Called synchronously when a stream starts so any competing VOD mini player closes. */
    var onStarted: (() -> Unit)? = null

    /** Optional prev/next callbacks wired while the owner TMDB detail page is active. */
    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null

    fun isActiveForMini(): Boolean {
        val current = session ?: return false
        return started &&
            current.userStartedPlayback &&
            current.title.isNotBlank() &&
            current.playState != VideoView.STATE_IDLE
    }

    fun prepare(route: TmdbRoute.Detail, binding: TmdbPlaybackBinding): PlayerSession {
        val previous = owner
        if (session != null && previous != null && previous.binding != binding) {
            releaseSession()
        }
        if (session == null) {
            session = PlayerSession(context)
            started = false
            showInline = true
        }
        owner = TmdbInlineOwner(route, binding)
        return session!!
    }

    /**
     * Marks playback active for the current owner. Subsequent episode/source
     * switches preserve [showInline] unless explicitly changed.
     */
    fun onPlaybackStarted(showInline: Boolean = true) {
        if (!started) {
            started = true
            this.showInline = showInline
        }
        onStarted?.invoke()
    }

    fun sessionFor(binding: TmdbPlaybackBinding): PlayerSession? =
        session?.takeIf { owner?.binding == binding }

    fun releaseOnPageExit(session: PlayerSession?, keep: Boolean) {
        if (this.session === session && !keep) close()
    }

    fun close() {
        onPrev = null
        onNext = null
        session?.release()
        session = null
        owner = null
        started = false
        showInline = true
        returnStack = emptyList()
    }

    private fun releaseSession() {
        onPrev = null
        onNext = null
        val current = session ?: return
        current.release()
        session = null
        started = false
    }
}

/**
 * Keeps lifecycle (ON_STOP/ON_START), background playback notification and Node
 * danmaku pushes active for the global TMDB inline session even when [PlayerHost]
 * is collapsed or the TMDB detail page has been popped.
 */
@Composable
internal fun GlobalTmdbInlineRuntime(
    session: PlayerSession,
    context: Context,
    holder: GlobalTmdbInline,
) {
    LaunchedEffect(session) {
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

    val backgroundPlayback = session.backgroundPlayback
    DisposableEffect(session, backgroundPlayback, context) {
        if (backgroundPlayback) {
            BackgroundPlaybackService.enable(
                context,
                session,
                { holder.onPrev?.invoke() },
                { holder.onNext?.invoke() },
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

internal val LocalGlobalTmdbInline = staticCompositionLocalOf<GlobalTmdbInline?> { null }
