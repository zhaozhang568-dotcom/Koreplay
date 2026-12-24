package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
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
    var queueIndex: Int = -1
    var onNext: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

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
        }
        player.setOnCompletionListener {
            playing = false
            positionMs = durationMs
            onNext?.invoke()
        }
        player.setOnErrorListener { _, what, extra ->
            preparing = false
            playing = false
            onError?.invoke("播放失败（$what/$extra），链接可能失效或格式不支持")
            true
        }
        mp = player
        return player
    }

    fun play(song: Song, url: String) {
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
        } catch (e: Exception) {
            preparing = false
            onError?.invoke("播放失败：${e.message}")
        }
    }

    fun toggle() {
        val player = mp ?: return
        try {
            if (player.isPlaying) {
                player.pause(); playing = false
            } else {
                player.start(); playing = true
            }
        } catch (e: Exception) {
            onError?.invoke("播放状态异常：${e.message}")
        }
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
