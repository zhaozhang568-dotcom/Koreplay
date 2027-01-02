package com.github.tvbox.osc.mobile.ui.shortdrama

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.graphics.PixelFormat
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.*
import com.github.tvbox.osc.mobile.data.shortdrama.DramaPlay
import com.github.tvbox.osc.player.ExoPlayer
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.PlayerFactory
import xyz.doikki.videoplayer.player.VideoView
import xyz.doikki.videoplayer.render.IRenderView
import xyz.doikki.videoplayer.render.MeasureHelper
import xyz.doikki.videoplayer.render.RenderViewFactory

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
    // 详情播放页照主播放器用 SurfaceView：TextureView 靠应用渲染管线出画，
    // 进小窗/切后台时管线被系统停住就只剩声音、画面冻住；SurfaceView 解码器
    // 直达合成器，和正常视频小窗/后台同一条路。推荐流要翻页裁剪，仍用 TextureView。
    private val useSurfaceView: Boolean = false,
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
                        // SurfaceView 没有逐帧更新回调，首帧渲染即让封面让位
                        if (useSurfaceView) frameShown = true
                        if (activationAt > 0) reportFirstFrame(false)
                    }
                }
            }
        })
        view.setRenderViewFactory(object : RenderViewFactory() {
            override fun createRenderView(context: Context): IRenderView =
                if (useSurfaceView) FrameSurfaceRenderView(context) else FrameRenderView(context)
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

    /**
     * 短剧画布：与主播放器 SurfaceView 同一套摘挂语义。
     * 切后台、切集翻页、全屏进出都会销毁/重建 SurfaceTexture；旧实现把已销毁的
     * SurfaceTexture 留着复用、重挂时又不重新把 Surface 交给播放器，解码器就往
     * 一块没人消费的画布里出帧——有声音、卡封面、画面冻住。这里销毁时摘掉
     * 播放器 Surface 并交还系统释放，重挂时用新 SurfaceTexture 重新接上，
     * 正在播的顺手再 start 一下把首帧顶出来；frameShown 只认当前这块画布
     * 真正更新过，封面才让位。
     */
    private inner class FrameRenderView(context: Context) :
        TextureView(context), IRenderView, TextureView.SurfaceTextureListener {
        private val measureHelper = MeasureHelper()
        private var player: AbstractPlayer? = null
        private var surface: Surface? = null

        init { surfaceTextureListener = this }

        override fun attachToPlayer(player: AbstractPlayer) {
            this.player = player
            surface?.let { player.setSurface(it) }
        }

        override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
            if (videoWidth > 0 && videoHeight > 0) {
                measureHelper.setVideoSize(videoWidth, videoHeight)
                requestLayout()
            }
        }

        override fun setVideoRotation(degree: Int) {
            measureHelper.setVideoRotation(degree)
            rotation = degree.toFloat()
        }

        override fun setScaleType(scaleType: Int) {
            measureHelper.setScreenScale(scaleType)
            requestLayout()
        }

        override fun getView(): View = this

        override fun doScreenShot(): Bitmap? = bitmap

        override fun release() {
            player?.setSurface(null)
            player = null
            surface?.release()
            surface = null
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = measureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
            setMeasuredDimension(size[0], size[1])
        }

        override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
            if (!released) frameShown = false
            surface?.release()
            val next = Surface(surfaceTexture)
            surface = next
            player?.let {
                it.setSurfaceSize(width, height)
                it.setSurface(next)
            }
            // 切集/回前台/退全屏后画布是新的：正在播的把帧顶到新画布上，别只出声不出画
            if (!released && wanted && !pausedByUser) this@DramaDecoder.view.start()
        }

        override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
            // 进出小窗/全屏只是尺寸变、画布不销毁：不重新交 Surface，解码器还往
            // 旧尺寸的缓冲里出帧，画面冻住只有声音。重新接上并顶一帧。
            player?.let { p ->
                p.setSurfaceSize(width, height)
                surface?.let { p.setSurface(it) }
            }
            if (!released && wanted && !pausedByUser) this@DramaDecoder.view.start()
        }

        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
            if (!released) frameShown = false
            player?.setSurface(null)
            surface?.release()
            surface = null
            return true
        }

        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            if (!released && !frameShown) frameShown = true
        }
    }

    /**
     * 详情页画布：照主播放器 SurfaceRenderView 同一套摘挂语义。
     * surfaceCreated/Changed 都重新 setDisplay，销毁摘掉；小窗、后台、全屏
     * 进出都走这条，解码器直达合成器不靠应用渲染管线，画面不再冻住。
     */
    private inner class FrameSurfaceRenderView(context: Context) :
        SurfaceView(context), IRenderView, SurfaceHolder.Callback {
        private val measureHelper = MeasureHelper()
        private var player: AbstractPlayer? = null

        init {
            holder.addCallback(this)
            holder.setFormat(PixelFormat.RGBX_8888)
        }

        override fun attachToPlayer(player: AbstractPlayer) {
            this.player = player
            val surface = holder.surface
            if (surface != null && surface.isValid) player.setDisplay(holder)
        }

        override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
            if (videoWidth > 0 && videoHeight > 0) {
                measureHelper.setVideoSize(videoWidth, videoHeight)
                requestLayout()
            }
        }

        override fun setVideoRotation(degree: Int) {
            measureHelper.setVideoRotation(degree)
            rotation = degree.toFloat()
        }

        override fun setScaleType(scaleType: Int) {
            measureHelper.setScreenScale(scaleType)
            requestLayout()
        }

        override fun getView(): View = this

        override fun doScreenShot(): Bitmap? = null

        override fun release() {
            player?.setDisplay(null)
            player = null
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = measureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
            setMeasuredDimension(size[0], size[1])
        }

        override fun surfaceCreated(holder: SurfaceHolder) {
            if (!released) frameShown = firstFrame
            player?.setDisplay(holder)
            if (!released && wanted && !pausedByUser) this@DramaDecoder.view.start()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            player?.let {
                it.setSurfaceSize(width, height)
                it.setDisplay(holder)
            }
            if (!released && firstFrame) frameShown = true
            if (!released && wanted && !pausedByUser) this@DramaDecoder.view.start()
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            if (!released) frameShown = false
            player?.setDisplay(null)
        }
    }
}
