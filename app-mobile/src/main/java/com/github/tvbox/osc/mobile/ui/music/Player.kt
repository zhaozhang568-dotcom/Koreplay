package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** MediaPlayer 播放控制（宿主无 media3，用框架类）。状态供 Compose 直接读。 */
internal object Player {
    private var mp: MediaPlayer? = null
    private var appContext: Context? = null

    var current: Song? by mutableStateOf(null); private set
    var playing: Boolean by mutableStateOf(false); private set
    var preparing: Boolean by mutableStateOf(false); private set
    var durationMs: Int by mutableStateOf(0); private set
    var positionMs: Int by mutableStateOf(0)

    var queue: List<Song> = emptyList()
    private var lastUrlHint: String = ""
    var queueIndex: Int = -1
    var onNext: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    /** 真正播放失败（链接失效/格式不支持），供自动跳下一首；手动操作报错走 onError 不跳。 */
    var onPlaybackFailed: ((String) -> Unit)? = null
    /** 播放状态变化（起播/暂停/切歌），供后台播放通知刷新。 */
    var onStateChanged: (() -> Unit)? = null
    private var resumeOnFocusGain = false
    private var focusRequest: AudioFocusRequest? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun ensure(): MediaPlayer {
        mp?.let { return it }
        val player = MediaPlayer()
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        player.setOnPreparedListener {
            preparing = false
            durationMs = it.duration.coerceAtLeast(0)
            it.start()
            playing = true
            onStateChanged?.invoke()
        }
        player.setOnCompletionListener {
            playing = false
            positionMs = durationMs
            onStateChanged?.invoke()
            onNext?.invoke()
        }
        // 熄屏/切后台保活，避免一首播完系统回收导致不自动下一首
        runCatching { appContext?.let { player.setWakeMode(it, PowerManager.PARTIAL_WAKE_LOCK) } }
        player.setOnErrorListener { _, what, extra ->
            preparing = false
            playing = false
            onPlaybackFailed?.invoke("播放失败（$what/$extra）$lastUrlHint")
            true
        }
        mp = player
        return player
    }

    private fun requestAudioFocus() {
        val ctx = appContext ?: return
        runCatching {
            val am = ctx.getSystemService(AudioManager::class.java) ?: return
            val listener = AudioManager.OnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocusGain = false; if (playing) toggle() }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        resumeOnFocusGain = playing
                        if (playing) toggle()
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        if (resumeOnFocusGain && !playing) toggle()
                        resumeOnFocusGain = false
                    }
                }
            }
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(listener)
                .build()
            focusRequest = request
            am.requestAudioFocus(request)
        }
    }

    fun play(song: Song, url: String) {
        // 只留域名和后缀做诊断，不外显完整链接
        lastUrlHint = runCatching {
            val u = Uri.parse(url)
            " [${u.scheme}://${u.host}${u.path?.substringAfterLast('.', "")?.let { if (it.length in 2..5) ".$it" else "" } ?: ""}]"
        }.getOrDefault("")
        requestAudioFocus()
        current = song
        preparing = true
        playing = false
        positionMs = 0
        durationMs = 0
        try {
            val player = ensure()
            player.reset()
            val ctx = appContext
            if (ctx != null) {
                player.setDataSource(ctx, Uri.parse(url), mapOf("User-Agent" to Http.UA))
            } else {
                player.setDataSource(url)
            }
            player.prepareAsync()
            // 准备超时兜底：链接失效时 MediaPlayer 可能一直转圈不报错
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (preparing && current == song) {
                    preparing = false
                    runCatching { player.reset() }
                    onPlaybackFailed?.invoke("播放准备超时$lastUrlHint")
                }
            }, 30000)
            onStateChanged?.invoke()
        } catch (e: Exception) {
            preparing = false
            onPlaybackFailed?.invoke("播放失败：${e.message}")
        }
    }

    fun toggle() {
        val player = mp ?: return
        try {
            if (player.isPlaying) {
                player.pause(); playing = false
            } else {
                requestAudioFocus()
                player.start(); playing = true
            }
            onStateChanged?.invoke()
        } catch (e: Exception) {
            onError?.invoke("播放状态异常：${e.message}")
        }
    }

    fun stop() {
        runCatching { mp?.pause() }
        playing = false
        preparing = false
        onStateChanged?.invoke()
    }

    fun seekTo(ms: Int) {
        try {
            mp?.seekTo(ms)
            positionMs = ms
        } catch (ignored: Exception) {
        }
    }

    fun refreshPosition() {
        try {
            val player = mp ?: return
            if (preparing) return
            positionMs = player.currentPosition
            if (durationMs <= 0) durationMs = player.duration.coerceAtLeast(0)
            playing = player.isPlaying
        } catch (ignored: Exception) {
        }
    }
}
