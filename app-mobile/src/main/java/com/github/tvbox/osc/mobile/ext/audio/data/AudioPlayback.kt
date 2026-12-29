package com.github.tvbox.osc.mobile.ext.audio.data

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingDownload
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 听书的全局播放内核。
 *
 * 播放器不再跟着 Composable 生死：退出播放页、切到别的 tab 都继续播，
 * 回到听书 tab 后底部有迷你播放条可以点开（这就是「悬浮播放器」）。
 * 所有状态都是 Compose 状态，播放页/迷你条直接读。
 */
object AudioPlayback {

    private var player: ExoPlayer? = null
    private var appContext: Context? = null
    private var loadJob: Job? = null
    private var scope: CoroutineScope? = null
    private var pendingSeek = 0L
    private var tick = 0
    private var sleepDeadline = 0L

    var item by mutableStateOf<ReadingItem?>(null)
        private set
    var chapters by mutableStateOf<List<ReadingChapter>>(emptyList())
        private set
    var chapterIndex by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var position by mutableStateOf(0L)
        private set
    var duration by mutableStateOf(0L)
        private set
    var speed by mutableFloatStateOf(AudioStore.speed())
        private set
    var sleepMinutes by mutableIntStateOf(0)
        private set

    /** 点了悬浮播放条：希望听书 tab 直接打开播放页（tab 首次组合时消费掉） */
    var openRequest by mutableStateOf(false)

    /** 是否有可展示/可播的会话（迷你条据此出现） */
    val alive: Boolean get() = item != null && chapters.isNotEmpty()

    val chapter: ReadingChapter? get() = chapters.getOrNull(chapterIndex)

    // ---------------- 生命周期 ----------------

    private fun ensure(context: Context): ExoPlayer {
        player?.let { return it }
        val app = context.applicationContext
        appContext = app
        val created = ExoPlayer.Builder(app).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            setPlaybackSpeed(speed)
        }
        created.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                when (state) {
                    Player.STATE_READY -> {
                        if (pendingSeek > 0L) {
                            created.seekTo(pendingSeek)
                            pendingSeek = 0L
                        }
                        playing = created.isPlaying
                    }
                    Player.STATE_ENDED -> {
                        playing = false
                        item?.let { book ->
                            chapter?.let { done ->
                                ReadingPushes.bridge?.progress(book.sourceKey, book.id, done.id, 1000, true)
                            }
                        }
                        if (chapterIndex < chapters.size - 1) {
                            load(chapterIndex + 1, 0L)
                        } else {
                            saveProgress()
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                saveProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) closeChapter()
            }

            override fun onPlayerError(e: PlaybackException) {
                closeChapter()
                buffering = false
                error = "播放失败：${e.errorCodeName}"
            }
        })
        player = created
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { s ->
            s.launch {
                while (isActive) {
                    val p = player ?: break
                    if (p.playbackState == Player.STATE_READY || p.isPlaying) {
                        position = p.currentPosition.coerceAtLeast(0L)
                        if (p.duration > 0L) duration = p.duration
                    }
                    playing = p.isPlaying
                    // 每 ~10 秒落一次进度
                    tick += 1
                    if (tick % 25 == 0) saveProgress()
                    // 定时关闭
                    if (sleepDeadline > 0L && System.currentTimeMillis() >= sleepDeadline) {
                        sleepDeadline = 0L
                        sleepMinutes = 0
                        p.pause()
                    }
                    delay(400)
                }
            }
        }
        return created
    }

    // ---------------- 播放控制 ----------------

    fun open(
        context: Context,
        sourceKey: String,
        target: ReadingItem,
        list: List<ReadingChapter>,
        index: Int,
        startMs: Long = 0L,
    ) {
        if (list.isEmpty()) return
        val p = ensure(context)
        p.pause()
        saveProgress()
        closeChapter()
        val resolvedKey = sourceKey.ifBlank { target.sourceKey }
        // 列表接口经常不带封面，详情页/书架/进度里存过的话用它兜底，播放页大封面才不会空着
        val cover = target.cover.ifBlank {
            runCatching { AudioStore.coverOf(resolvedKey, target.id) }.getOrDefault("")
        }
        // 有的源（酷我听书）详情接口不回书名，这里从书架/收听记录/名字缓存里补一个
        val name = runCatching { AudioStore.resolveName(resolvedKey, target.id, target.name) }
            .getOrDefault(target.name)
        item = target.copy(
            sourceKey = resolvedKey,
            cover = cover,
            name = name.ifBlank { target.name },
        )
        chapters = list
        error = null
        position = startMs.coerceAtLeast(0L)
        duration = 0L
        speed = AudioStore.speed()
        p.setPlaybackSpeed(speed)
        load(index.coerceIn(0, (list.size - 1).coerceAtLeast(0)), startMs)
    }

    private fun load(index: Int, startMs: Long) {
        val target = chapters.getOrNull(index) ?: return
        val p = player ?: return
        loadJob?.cancel()
        closeChapter()
        p.stop()
        p.clearMediaItems()
        chapterIndex = index
        error = null
        buffering = true
        pendingSeek = startMs
        position = startMs.coerceAtLeast(0L)
        duration = 0L
        val bookItem = item ?: return
        val work = scope ?: return
        loadJob = work.launch {
            // 下到本机的音频优先播，省流量也稳（「下载管理」里下的就是这些）
            val local = runCatching {
                val ctx = appContext ?: return@runCatching null
                withContext(Dispatchers.IO) {
                    ReadingDownload.localAudio(
                        ctx, ReadingDownload.storageName(bookItem.name, bookItem.sourceKey),
                        ReadingDownload.storageName(target.name, target.id),
                    )
                }
            }.getOrNull()
            ensureActive()
            if (local != null && local.exists() && local.length() > 0L) {
                p.setMediaItem(MediaItem.fromUri(Uri.fromFile(local).toString()))
                p.setPlaybackSpeed(speed)
                p.prepare()
                p.playWhenReady = true
                ReadingPushes.bridge?.opened(bookItem.sourceKey, bookItem.id, target.id, 0)
                saveProgress()
                return@launch
            }
            val source = withContext(Dispatchers.IO) { resolveSource(bookItem.sourceKey) }
            if (source == null) {
                error = "找不到这本书对应的听书源"
                buffering = false
                return@launch
            }
            val track = runCatching {
                withContext(Dispatchers.IO) { AudioRepository.track(source, target.id) }
            }.getOrElse { throwable ->
                ensureActive()
                error = throwable.message?.takeIf(String::isNotBlank) ?: "取音频地址失败"
                buffering = false
                return@launch
            }
            val media = MediaItem.fromUri(track.url)
            if (track.url.startsWith("http://", true) || track.url.startsWith("https://", true)) {
                val ua = track.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                val otherHeaders = track.headers.filterKeys { !it.equals("User-Agent", true) }
                val http = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .apply {
                        if (!ua.isNullOrBlank()) setUserAgent(ua)
                        if (otherHeaders.isNotEmpty()) setDefaultRequestProperties(otherHeaders)
                    }
                p.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(media))
            } else {
                p.setMediaItem(media)
            }
            p.setPlaybackSpeed(speed)
            p.prepare()
            p.playWhenReady = true
            ReadingPushes.bridge?.opened(bookItem.sourceKey, bookItem.id, target.id, 0)
            saveProgress()
        }
    }

    fun toggle() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(ms: Long) {
        val p = player ?: return
        val target = ms.coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE / 2)
        p.seekTo(target)
        position = target
    }

    fun skip(deltaMs: Long) = seekTo(position + deltaMs)

    fun next() {
        if (chapterIndex < chapters.size - 1) load(chapterIndex + 1, 0L)
    }

    fun previous() {
        if (chapterIndex > 0) load(chapterIndex - 1, 0L)
    }

    fun jumpTo(index: Int) {
        if (index in chapters.indices && index != chapterIndex) load(index, 0L)
    }

    fun changeSpeed(value: Float) {
        speed = value
        AudioStore.setSpeed(value)
        player?.setPlaybackSpeed(value)
    }

    fun setSleep(minutes: Int) {
        sleepMinutes = minutes
        sleepDeadline = if (minutes <= 0) 0L else System.currentTimeMillis() + minutes * 60_000L
    }

    fun retry() {
        load(chapterIndex, position)
    }

    private fun closeChapter() {
        val book = item ?: return
        val current = chapter ?: return
        ReadingPushes.bridge?.closed(book.sourceKey, book.id, current.id)
    }

    fun saveProgress() {
        val bookItem = item ?: return
        val target = chapter ?: return
        runCatching { AudioStore.saveProgress(bookItem, chapterIndex, target.name, position) }
        val permille = if (duration > 0L) {
            (position.coerceIn(0L, duration) * 1000L / duration).toInt().coerceIn(0, 1000)
        } else {
            0
        }
        if (!playing) return
        ReadingPushes.bridge?.progress(bookItem.sourceKey, bookItem.id, target.id, permille, false)
    }

    fun stop() {
        saveProgress()
        closeChapter()
        runCatching {
            player?.pause()
            player?.release()
        }
        player = null
        scope?.cancel()
        loadJob = null
        scope = null
        item = null
        chapters = emptyList()
        chapterIndex = 0
        playing = false
        buffering = false
        error = null
        position = 0L
        duration = 0L
        sleepDeadline = 0L
        sleepMinutes = 0
    }

    private fun resolveSource(key: String): ReadingSource? =
        runCatching { AudioStore.sources().firstOrNull { it.key == key } }.getOrNull()
}
