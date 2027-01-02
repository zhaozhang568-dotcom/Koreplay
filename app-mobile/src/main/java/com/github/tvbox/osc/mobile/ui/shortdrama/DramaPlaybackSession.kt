package com.github.tvbox.osc.mobile.ui.shortdrama

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.*
import com.github.tvbox.osc.mobile.data.shortdrama.DramaPlay
import com.github.tvbox.osc.player.ExoPlayer
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.PlayerFactory
import xyz.doikki.videoplayer.player.VideoView
import xyz.doikki.videoplayer.render.IRenderView
import xyz.doikki.videoplayer.render.RenderViewFactory
import xyz.doikki.videoplayer.render.TextureRenderView

internal data class DramaDecoderKey(val owner: Any, val source: Int, val episode: Int)
internal class DramaPlaybackPool {
    private val resources = DramaResourcePool<DramaDecoderKey, DramaDecoder>(2) { it.release() }
    val size: Int get() = resources.size
    val peakSize: Int get() = resources.peakSize
    fun acquire(key: DramaDecoderKey, foreground: Boolean, create: () -> DramaDecoder) = resources.acquire(key, foreground, create)
    fun release(decoder: DramaDecoder) = resources.release(decoder)
    fun clear() = resources.clear()
}
internal val LocalDramaPlaybackPool = staticCompositionLocalOf<DramaPlaybackPool?> { null }

/** A warm decoder prepares while paused; only the visible decoder polls progress and takes focus. */
internal class DramaDecoder(
    context: Context, val play: DramaPlay, loop: Boolean, startAt: Long = 0,
    val resolutionId: String = "",
) {
    /** Display size after container rotation; 0 until the first video format arrives. */
    var videoWidth by mutableIntStateOf(0)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set
    val landscape: Boolean get() = videoWidth > 0 && videoHeight > 0 && videoWidth > videoHeight * 1.1f
    private var rawWidth = 0
    private var rawHeight = 0
    private var videoRotation = 0
    val view: VideoView<ExoPlayer> = object : VideoView<ExoPlayer>(context) {
        override fun onVideoSizeChanged(videoWidth: Int, videoHeight: Int) {
            super.onVideoSizeChanged(videoWidth, videoHeight)
            rawWidth = videoWidth
            rawHeight = videoHeight
            applyVideoSize()
        }

        override fun onInfo(what: Int, extra: Int) {
            super.onInfo(what, extra)
            if (what == AbstractPlayer.MEDIA_INFO_VIDEO_ROTATION_CHANGED) {
                videoRotation = extra
                applyVideoSize()
            }
        }
    }
    private var engine: ExoPlayer? = null
    var state by mutableIntStateOf(VideoView.STATE_IDLE)
        private set
    var position by mutableLongStateOf(startAt)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var firstFrame by mutableStateOf(false)
        private set
    var audioReady by mutableStateOf(false)
        private set
    val renderReady: Boolean get() = firstFrame || audioReady
    /** 当前这块画布上有没有画出过画面；换画布（TextureView 重新附着）时归零 */
    var frameShown by mutableStateOf(false)
        private set
    var released by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var wanted = false
        private set
    var pausedByUser by mutableStateOf(false)
        private set
    private var handoffMuted = false
    private var available = false
    private var speed = 1f
    val playbackSpeed: Float get() = speed
    var seekGeneration by mutableIntStateOf(0)
        private set
    private var activationAt = 0L
    private var bufferingStarted = 0L
    private var bufferingCycles = 0
    private var wasBuffering = false
    var onComplete: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            if (released || !wanted) return
            readProgress()
            playing = view.isPlaying
            view.keepScreenOn = playing
            handler.postDelayed(this, 100)
        }
    }

    init {
        view.setBackgroundColor(android.graphics.Color.BLACK)
        view.setPlayerFactory(object : PlayerFactory<ExoPlayer>() {
            override fun createPlayer(context: Context): ExoPlayer = ExoPlayer.forShortDrama(context).also { player ->
                engine = player
                player.setOnRenderedFirstFrameListener {
                    if (!released) {
                        firstFrame = true
                        if (activationAt > 0) reportFirstFrame(false)
                    }
                }
            }
        })
        view.setRenderViewFactory(object : RenderViewFactory() {
            override fun createRenderView(context: Context): IRenderView = FrameRenderView(context)
        })
        view.setScreenScaleType(VideoView.SCREEN_SCALE_DEFAULT)
        view.setProgressManager(null)
        view.setEnableAudioFocus(true)
        view.setMute(true)
        view.setLooping(loop)
        if (startAt > 0) view.skipPositionWhenPlay(startAt.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        view.addOnStateChangeListener(object : VideoView.OnStateChangeListener {
            override fun onPlayerStateChanged(playerState: Int) = Unit
            override fun onPlayStateChanged(playState: Int) {
                if (released) return
                state = playState
                if (playState == VideoView.STATE_ERROR) error = "视频源异常，暂时无法播放"
                if (playState == VideoView.STATE_PLAYBACK_COMPLETED && wanted) onComplete?.invoke()
                if (playState == VideoView.STATE_PREPARED) {
                    audioReady = engine?.isAudioOnlyReady == true
                    readProgress()
                    view.setSpeed(speed)
                    if (wanted) view.start() else view.pause()
                }
                if (!wanted && (playState == VideoView.STATE_PLAYING || playState == VideoView.STATE_BUFFERED)) view.pause()
                val buffering = playState == VideoView.STATE_BUFFERING
                if (wanted && wasBuffering && !buffering) {
                    val now = SystemClock.uptimeMillis()
                    if (now - bufferingStarted < 5000) bufferingCycles++
                    else { bufferingStarted = now; bufferingCycles = 1 }
                    if (bufferingCycles >= 8) {
                        error = "音视频数据异常，无法正常播放"
                        activate(false)
                    }
                }
                wasBuffering = buffering
                playing = wanted && view.isPlaying
            }
        })
        view.setUrl(play.url, HashMap(play.headers))
        // VideoView.start creates/prepares the engine; the short-drama engine starts paused.
        view.start()
    }

    fun activate(enabled: Boolean, rate: Float = speed) {
        if (released) return
        available = enabled
        speed = rate
        val nextWanted = enabled && !pausedByUser
        val becomingActive = nextWanted && !wanted
        wanted = nextWanted
        engine?.setPreloadMode(!wanted)
        view.setSpeed(speed)
        handler.removeCallbacks(ticker)
        if (wanted) {
            if (becomingActive) {
                activationAt = SystemClock.elapsedRealtime()
                if (firstFrame) reportFirstFrame(true)
            }
            view.setMute(handoffMuted)
            view.start()
            handler.post(ticker)
        } else {
            activationAt = 0L
            readProgress()
            view.pause()
            view.setMute(true)
            playing = false
        }
        view.keepScreenOn = wanted
    }

    /** 交接：先静音起播，等这一集出画再把声音交过来，避免两路声音重叠 */
    fun beginHandoff() {
        if (released) return
        handoffMuted = true
        if (wanted) view.setMute(true)
    }

    fun endHandoff() {
        if (released) return
        handoffMuted = false
        if (wanted) view.setMute(false)
    }

    private fun applyVideoSize() {
        if (released) return
        val swap = videoRotation % 180 != 0
        videoWidth = if (swap) rawHeight else rawWidth
        videoHeight = if (swap) rawWidth else rawHeight
    }

    private fun readProgress() {
        if (released) return
        if (view.currentPosition > 0 || firstFrame) position = view.currentPosition.coerceAtLeast(0L)
        duration = view.duration.coerceAtLeast(0L)
    }
    private fun reportFirstFrame(preloaded: Boolean) {
        Log.d("DramaPreload", "first_frame switchMs=${SystemClock.elapsedRealtime() - activationAt} preloadHit=$preloaded")
        activationAt = 0L
    }
    fun changeSpeed(value: Float) { if (!released) { speed = value; view.setSpeed(value) } }
    fun toggle() { pausedByUser = !pausedByUser; activate(available) }
    fun seek(ms: Long) { if (!released) {
        position = ms.coerceAtLeast(0L)
        seekGeneration++
        view.seekTo(position)
    } }
    fun release() {
        if (released) return
        readProgress()
        released = true
        wanted = false
        playing = false
        onComplete = null
        engine?.setOnRenderedFirstFrameListener(null)
        handler.removeCallbacksAndMessages(null)
        view.keepScreenOn = false
        view.release()
        engine = null
        (view.parent as? ViewGroup)?.removeView(view)
    }

    /** 只关心"这块画布上出现过画面"，用来决定封面什么时候让位 */
    private inner class FrameRenderView(context: Context) : TextureRenderView(context) {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            super.onSurfaceTextureAvailable(surface, width, height)
            // 已经出过画的画布重新挂上来时保留上一帧，只有还没出画才需要露封面
            if (!released && !firstFrame) frameShown = false
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
            super.onSurfaceTextureUpdated(surface)
            if (!released && !frameShown) frameShown = true
        }
    }
}
