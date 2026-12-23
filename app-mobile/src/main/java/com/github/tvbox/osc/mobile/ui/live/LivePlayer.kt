package com.github.tvbox.osc.mobile.ui.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.bean.LivePlayerManager
import com.github.tvbox.osc.player.MyVideoView
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import xyz.doikki.videoplayer.player.VideoView

/** 画面比例选项，对应 VideoView.SCREEN_SCALE_* */
val LiveScaleLabels = listOf("默认", "16:9", "4:3", "填充", "原始", "裁剪")

/** 解码选项顺序与 LivePlayerManager.changeLivePlayerType 一致 */
val LiveDecoderLabels = listOf("IJK 硬解", "IJK 软解", "EXO")

/** 超时换源，LIVE_CONNECT_TIMEOUT 0..5 → 5s..30s */
val LiveTimeoutLabels = listOf("5s", "10s", "15s", "20s", "25s", "30s")

/**
 * 直播播放器：包装 MyVideoView，内核配置通过 LivePlayerManager 管理，并处理起播、复用和超时换源。
 */
class LivePlayer(context: Context) {
    val host = FrameLayout(context)
    val videoView = MyVideoView(context)
    private val manager = LivePlayerManager()
    private val main = Handler(Looper.getMainLooper())

    var playState by mutableIntStateOf(VideoView.STATE_IDLE)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var tcpSpeed by mutableLongStateOf(0L)
        private set
    var videoSize by mutableStateOf("")
        private set
    var videoAspect by mutableFloatStateOf(0f)
        private set
    var decoder by mutableIntStateOf(2)
        private set
    var scale by mutableIntStateOf(Hawk.get(HawkConfig.LIVE_PLAY_SCALE, 0))
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    /** 卡在准备/缓冲超时，或出错后 3.5s：交给页面自愈。参数为「卡之前已经在播」 */
    var onStall: ((Boolean) -> Unit)? = null
    /** 真正出画面了 */
    var onStarted: (() -> Unit)? = null

    private var url = ""
    private var headers: Map<String, String> = emptyMap()
    private var released = false
    /** 当前地址已经出过画面 */
    private var started = false
    private var pausedByBackground = false
    private var backgroundBlocked = false
    private var mutedByBackground = false

    val hasSource: Boolean get() = url.isNotBlank()

    /** 当前播放地址（投屏用） */
    val currentUrl: String get() = url

    /** 当前请求头（投屏用） */
    val currentHeaders: Map<String, String> get() = headers

    /**
     * 构造投屏用的视频信息。直播是实时流，没有进度概念，position 恒为 0。
     * [title] 用于投屏端展示（频道名等）。
     */
    fun castVideo(title: String): com.github.tvbox.osc.dlna.CastVideo? {
        if (url.isBlank()) return null
        return com.github.tvbox.osc.dlna.CastVideo(url, title, HashMap(headers), 0L)
    }

    private val stall = Runnable { onStall?.invoke(started) }
    private val ticker = object : Runnable {
        override fun run() {
            position = videoView.currentPosition.coerceAtLeast(0L)
            duration = videoView.duration.coerceAtLeast(0L)
            tcpSpeed = videoView.tcpSpeed.coerceAtLeast(0L)
            syncSize()
            if (!released) main.postDelayed(this, 1000)
        }
    }

    init {
        host.setBackgroundColor(android.graphics.Color.BLACK)
        host.addView(videoView, FrameLayout.LayoutParams(-1, -1))
        videoView.setProgressManager(null)
        normalizePlayType()
        manager.init(videoView)
        decoder = manager.livePlayerType
        scale = manager.livePlayerScale
        videoView.addOnStateChangeListener(object : VideoView.OnStateChangeListener {
            override fun onPlayerStateChanged(playerState: Int) = Unit

            override fun onPlayStateChanged(state: Int) {
                playState = state
                playing = state == VideoView.STATE_PLAYING ||
                    (state == VideoView.STATE_BUFFERED && videoView.isPlaying)
                main.removeCallbacks(stall)
                if (backgroundBlocked) {
                    if (state in listOf(VideoView.STATE_PREPARED, VideoView.STATE_PLAYING, VideoView.STATE_BUFFERED)) {
                        pausedByBackground = true
                        enforceBackgroundPause()
                        // Some engines start just after their prepared callback returns.
                        main.post { enforceBackgroundPause() }
                    }
                    return
                }
                when (state) {
                    VideoView.STATE_PREPARED -> syncSize()
                    VideoView.STATE_BUFFERED, VideoView.STATE_PLAYING -> {
                        syncSize()
                        started = true
                        onStarted?.invoke()
                    }
                    VideoView.STATE_ERROR, VideoView.STATE_PLAYBACK_COMPLETED ->
                        main.postDelayed(stall, 3500)
                    VideoView.STATE_PREPARING ->
                        main.postDelayed(stall, connectTimeout())
                    VideoView.STATE_BUFFERING ->
                        main.postDelayed(stall, if (started) stallGrace() else connectTimeout())
                }
            }
        })
        main.post(ticker)
    }

    /** 同内核且播放器已建立时只换地址重播（exo 保留上一帧，切台不黑屏） */
    fun play(url: String, headers: Map<String, String>) {
        if (released) return
        pausedByBackground = false
        this.url = url
        this.headers = headers
        started = false
        videoSize = ""
        videoAspect = 0f
        main.removeCallbacks(stall)
        val header = HashMap(headers).takeIf { it.isNotEmpty() }
        try {
            if (videoView.currentPlayState != VideoView.STATE_IDLE) {
                videoView.setUrl(url, header)
                videoView.replay(true)
            } else {
                videoView.setUrl(url, header)
                videoView.start()
            }
        } catch (error: LinkageError) {
            // 内核 native 库缺失：回退 EXO 再播，不闪退
            videoView.release()
            manager.changeLivePlayerType(videoView, 2)
            decoder = manager.livePlayerType
            videoView.setUrl(url, header)
            runCatching { videoView.start() }
        }
        videoView.setSpeed(speed)
    }

    /** ijk/exo 互换后重播同一地址 */
    fun switchDecoderAndReplay(): Boolean {
        if (url.isBlank()) return false
        started = false
        videoView.release()
        if (!manager.switchLivePlayer(videoView)) return false
        decoder = manager.livePlayerType
        return startSafely()
    }

    fun changeDecoder(index: Int) {
        if (index == decoder) return
        started = false
        videoView.release()
        manager.changeLivePlayerType(videoView, index)
        decoder = manager.livePlayerType
        if (url.isNotBlank()) startSafely()
    }

    /** 内核 native 库缺失（如 IJK .so 没进包）时回退 EXO 重播，不闪退 */
    private fun startSafely(): Boolean {
        videoView.setUrl(url, HashMap(headers).takeIf { it.isNotEmpty() })
        return try {
            videoView.start()
            true
        } catch (error: LinkageError) {
            videoView.release()
            manager.changeLivePlayerType(videoView, 2)
            decoder = manager.livePlayerType
            videoView.setUrl(url, HashMap(headers).takeIf { it.isNotEmpty() })
            runCatching { videoView.start() }.isSuccess
        }
    }

    fun changeScale(index: Int) {
        manager.changeLivePlayerScale(videoView, index)
        scale = index
    }

    fun changeSpeed(value: Float) {
        speed = value
        videoView.setSpeed(value)
    }

    fun togglePlay() {
        pausedByBackground = false
        if (videoView.isPlaying) videoView.pause() else videoView.start()
    }

    fun pause() {
        pausedByBackground = false
        if (videoView.isPlaying) videoView.pause()
    }

    fun resume() {
        pausedByBackground = false
        if (!videoView.isPlaying && videoView.currentPlayState != VideoView.STATE_IDLE) videoView.start()
    }

    /** 只恢复由生命周期暂停的播放，保留用户手动暂停的意图。 */
    fun onBackground(keepPlaying: Boolean) {
        backgroundBlocked = !keepPlaying
        if (!backgroundBlocked) return
        if (videoView.isPlaying || playState in listOf(VideoView.STATE_PREPARING, VideoView.STATE_PREPARED, VideoView.STATE_BUFFERING)) {
            pausedByBackground = true
        }
        enforceBackgroundPause()
    }

    fun onForeground() {
        backgroundBlocked = false
        if (mutedByBackground) {
            mutedByBackground = false
            videoView.setMute(false)
        }
        if (pausedByBackground) resume()
    }

    private fun enforceBackgroundPause() {
        if (!backgroundBlocked || released) return
        if (!videoView.isMute) {
            mutedByBackground = true
            videoView.setMute(true)
        }
        if (videoView.isPlaying) videoView.pause()
    }

    /** 换源时彻底停掉，旧画面和声音都不留 */
    fun stop() {
        pausedByBackground = false
        main.removeCallbacks(stall)
        url = ""
        headers = emptyMap()
        started = false
        videoSize = ""
        videoAspect = 0f
        if (videoView.currentPlayState != VideoView.STATE_IDLE) videoView.release()
    }

    fun seekTo(ms: Long) {
        val target = if (duration > 0) ms.coerceIn(0L, duration) else ms
        videoView.seekTo(target)
        position = target
    }

    /** 直播配置里的 playerType 在每次加载后才确定，加载完重新套一次内核配置 */
    fun applyConfig() {
        if (released) return
        started = false
        main.removeCallbacks(stall)
        videoView.release()
        normalizePlayType()
        manager.init(videoView)
        decoder = manager.livePlayerType
        scale = manager.livePlayerScale
    }

    /** 起播超时，设置里的「超时换源」 */
    private fun connectTimeout(): Long = (Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1) + 1) * 5000L

    /** 播放中卡顿的余量：比起播多给 10s，闪一下不至于直接换解码 */
    private fun stallGrace(): Long = connectTimeout() + 10_000L

    /** 配置里的 playerType 会被 core 以字符串写入，LivePlayerManager 按 Integer 读 */
    private fun normalizePlayType() {
        val raw: Any? = runCatching { Hawk.get<Any>(HawkConfig.LIVE_PLAY_TYPE) }.getOrNull()
        val value = when (raw) {
            is Number -> return
            is String -> raw.trim().toIntOrNull()
            else -> null
        } ?: Hawk.get(HawkConfig.PLAY_TYPE, 2)
        Hawk.put(HawkConfig.LIVE_PLAY_TYPE, value)
    }

    fun release() {
        released = true
        onStall = null
        onStarted = null
        main.removeCallbacksAndMessages(null)
        videoView.release()
    }

    private fun syncSize() {
        val size = videoView.videoSize ?: return
        if (size.size >= 2 && size[0] > 0 && size[1] > 0) {
            videoSize = "${size[0]}×${size[1]}"
            videoAspect = size[0].toFloat() / size[1]
        }
    }
}
