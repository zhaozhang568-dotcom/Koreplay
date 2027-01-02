package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player as Media3Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import java.io.File
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.github.tvbox.osc.mobile.data.keepalive.KeepAlive

/**
 * 音乐播放控制：用 ExoPlayer（media3 + FFmpeg 扩展解码），
 * 无损/跳转/带头链接都能播，不再用挑格式的框架 MediaPlayer。
 * 状态供 Compose 直接读。
 */
internal object Player {
    private var exo: ExoPlayer? = null
    private var appContext: Context? = null
    private val main = Handler(Looper.getMainLooper())

    var current: Song? by mutableStateOf(null); private set
    var playing: Boolean by mutableStateOf(false); private set
    var preparing: Boolean by mutableStateOf(false); private set
    var durationMs: Int by mutableStateOf(0); private set
    var positionMs: Int by mutableStateOf(0)
    var bufferedMs: Int by mutableStateOf(0); private set
    var speed: Float by mutableStateOf(1f); private set
    private var mediaCache: SimpleCache? = null

    var queue: List<Song> = emptyList()
    var queueIndex: Int = -1
    var onNext: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onPlaybackFailed: ((String) -> Unit)? = null
    var onStateChanged: (() -> Unit)? = null
    private var lastUrlHint: String = ""

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun ensure(): ExoPlayer? {
        exo?.let { return it }
        val ctx = appContext ?: return null
        val renderers = DefaultRenderersFactory(ctx)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(Http.UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
        val upstreamFactory = DefaultDataSource.Factory(ctx, httpFactory)
        // 不换内核：仍是原 ExoPlayer，只给网络歌曲加一层媒体缓存；电台直播与本地文件绕过缓存。
        val cacheFactory = runCatching {
            val cache = mediaCache ?: SimpleCache(
                File(ctx.cacheDir, "music-media-cache"),
                LeastRecentlyUsedCacheEvictor(512L * 1024L * 1024L),
                StandaloneDatabaseProvider(ctx),
            ).also { mediaCache = it }
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }.getOrNull()
        val dataSourceFactory = DataSource.Factory {
            val upstream = upstreamFactory.createDataSource()
            val cached = cacheFactory?.createDataSource()
            object : DataSource by upstream {
                private var active: DataSource = upstream
                override fun open(dataSpec: DataSpec): Long {
                    active = if (cached != null && dataSpec.key?.startsWith("music|") == true) cached else upstream
                    return active.open(dataSpec)
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    active.read(buffer, offset, length)
                override fun getUri() = active.uri
                override fun getResponseHeaders() = active.responseHeaders
                override fun close() = active.close()
                override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
                    upstream.addTransferListener(transferListener)
                    cached?.addTransferListener(transferListener)
                }
            }
        }
        val player = ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(object : Media3Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Media3Player.STATE_READY -> {
                        preparing = false
                        durationMs = player.duration.coerceAtLeast(0).toInt()
                        // 版权公告音检测：实际时长远短于歌曲时长（如酷我“只能在App听”提示音）
                        val expectMs = (current?.intervalSec ?: 0) * 1000
                        if (expectMs > 120_000 && durationMs in 1..60_000) {
                            runCatching { player.stop() }
                            onPlaybackFailed?.invoke("版权提示音，自动换源")
                        } else onStateChanged?.invoke()
                    }
                    Media3Player.STATE_ENDED -> {
                        playing = false
                        appContext?.let { KeepAlive.release(it, KeepAlive.Reason.MUSIC) }
                        positionMs = durationMs
                        onStateChanged?.invoke()
                        onNext?.invoke()
                    }
                    Media3Player.STATE_BUFFERING -> preparing = true
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) preparing = false
                appContext?.let {
                    if (isPlaying || preparing) KeepAlive.acquire(it, KeepAlive.Reason.MUSIC)
                    else KeepAlive.release(it, KeepAlive.Reason.MUSIC)
                }
                onStateChanged?.invoke()
            }

            override fun onPlayerError(error: PlaybackException) {
                preparing = false
                playing = false
                appContext?.let { KeepAlive.release(it, KeepAlive.Reason.MUSIC) }
                // 刷新系统媒体通知状态，别停在假的「播放中」
                onStateChanged?.invoke()
                onPlaybackFailed?.invoke("播放失败（${error.errorCodeName}）$lastUrlHint")
            }
        })
        exo = player
        return player
    }

    fun play(song: Song, url: String) {
        lastUrlHint = runCatching {
            val u = Uri.parse(url)
            val ext = u.path?.substringAfterLast('.', "")?.takeIf { it.length in 2..5 }
            " [${u.scheme}://${u.host}${ext?.let { ".$it" } ?: ""}]"
        }.getOrDefault("")
        current = song
        appContext?.let { KeepAlive.acquire(it, KeepAlive.Reason.MUSIC) }
        preparing = true
        playing = false
        positionMs = 0
        durationMs = 0
        bufferedMs = 0
        if (song.source == "radio") speed = 1f
        main.post {
            try {
                val player = ensure() ?: run {
                    onPlaybackFailed?.invoke("播放器未初始化")
                    return@post
                }
                player.setMediaItem(
                    MediaItem.Builder()
                        .setUri(url)
                        .setCustomCacheKey(cacheKey(song, url))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(song.name)
                                .setArtist(song.singer)
                                .setAlbumTitle(song.albumName)
                                .apply {
                                    song.img.takeIf { it.isNotBlank() }
                                        ?.let { setArtworkUri(Uri.parse(it)) }
                                }
                                .build()
                        )
                        .build()
                )
                player.setPlaybackSpeed(speed)
                player.prepare()
                player.play()
                // 准备超时兜底：链接失效时一直转圈不报错就判失败换档/跳歌
                main.postDelayed({
                    if (preparing && current == song) {
                        preparing = false
                        runCatching { player.stop() }
                        onPlaybackFailed?.invoke("播放准备超时$lastUrlHint")
                    }
                }, 30000)
                onStateChanged?.invoke()
            } catch (e: Exception) {
                preparing = false
                onPlaybackFailed?.invoke("播放失败：${e.message}")
            }
        }
    }

    fun toggle() {
        main.post {
            val player = exo ?: return@post
            try {
                if (player.isPlaying) player.pause() else player.play()
                playing = player.isPlaying
                onStateChanged?.invoke()
            } catch (e: Exception) {
                onError?.invoke("播放状态异常：${e.message}")
            }
        }
    }

    fun stop() {
        main.post {
            runCatching { exo?.pause() }
            playing = false
            preparing = false
            appContext?.let { KeepAlive.release(it, KeepAlive.Reason.MUSIC, immediate = true) }
            onStateChanged?.invoke()
        }
    }

    private fun cacheKey(song: Song, url: String): String {
        if (song.source == "radio" || song.source == "local") return "${song.source}|${song.songmid}"
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val stableUrl = if (uri?.scheme?.startsWith("http") == true) {
            "${uri.scheme}://${uri.host}${uri.path.orEmpty()}"
        } else url.substringBefore('?')
        // 键含稳定地址：换音质/换候选链接不会误吃上一条坏缓存，签名参数变化仍能命中。
        return "music|${song.source}|${song.songmid}|${song.hash}|$stableUrl"
    }

    fun setSpeed(value: Float) {
        speed = if (current?.source == "radio") 1f else value.coerceIn(0.5f, 2f)
        main.post {
            runCatching { exo?.setPlaybackSpeed(speed) }
            onStateChanged?.invoke()
        }
    }

    fun seekBy(deltaMs: Int) {
        if (current?.source == "radio") return
        val target = (positionMs + deltaMs).coerceAtLeast(0)
            .let { if (durationMs > 0) it.coerceAtMost(durationMs) else it }
        seekTo(target)
    }

    fun seekTo(ms: Int) {
        main.post {
            runCatching { exo?.seekTo(ms.toLong()) }
            // 系统媒体通知/锁屏拖进度后同步 session 位置
            onStateChanged?.invoke()
        }
        positionMs = ms
    }

    fun refreshPosition() {
        val player = exo ?: return
        if (preparing) return
        runCatching {
            positionMs = player.currentPosition.coerceAtLeast(0).toInt()
            bufferedMs = player.bufferedPosition.coerceAtLeast(0).toInt()
            if (durationMs <= 0) durationMs = player.duration.coerceAtLeast(0).toInt()
            playing = player.isPlaying
        }
    }
}
