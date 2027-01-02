package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** 插件级状态：Tab 切走不丢，进程退出清空（音源文件持久化在私有目录）。 */
internal object MusicState {
    // 懒初始化：静态初始化不碰 Dispatchers.Main，避免首触 clinit 失败把类标记 erroneous
    val scope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    var sources by mutableStateOf<List<LxSourceFile>>(emptyList())
    var importingSources by mutableStateOf(false)
    var currentSourceId by mutableStateOf<String?>(null)
    var quality by mutableStateOf("flac")
    var keyword by mutableStateOf("")
    var platform by mutableStateOf("kw")
    var songs by mutableStateOf<List<Song>>(emptyList())
    var searching by mutableStateOf(false)
    var chartSongs by mutableStateOf<List<Song>>(emptyList())
    var chartPlatform by mutableStateOf<String?>(null)
    var chartKind by mutableStateOf("hot")
    var chartLoading by mutableStateOf(false)
    // 各平台首页甄选歌单（各平台甄选拉法），按平台缓存，互不冒充
    var homePlaylists by mutableStateOf<Map<String, List<Playlist>>>(emptyMap())
    private val playlistsLoading = mutableSetOf<String>()
    var status by mutableStateOf<String?>(null)
    private var statusJob: Job? = null
    private var statusSeq = 0L

    /** 一次性提示：显示几秒后自动消失；期间来了新提示就不再清掉新的。 */
    fun showTransientStatus(message: String, millis: Long = 3500L) {
        val seq = ++statusSeq
        statusJob?.cancel()
        status = message
        statusJob = scope.launch {
            delay(millis)
            if (seq == statusSeq && status == message) status = null
        }
    }
    var lyric by mutableStateOf("")
    var showLyric by mutableStateOf(false)
    var resolving by mutableStateOf(false)
    var showPlayer by mutableStateOf(false)
    var losslessFirst by mutableStateOf(true)
    var autoNext by mutableStateOf(true)
    var showWave by mutableStateOf(true)
    var lyricScroll by mutableStateOf(true)
    var backgroundPlay by mutableStateOf(true)
    var favorites by mutableStateOf<List<Song>>(emptyList())
    /** 正在下载的歌：key -> 进度百分比（-1 表示解析中/未知总长）。 */
    var downloading by mutableStateOf<Map<String, Int>>(emptyMap())
    /** 已下载到 Music/Yingshiche 的文件名（去扩展名、小写），列表里显示绿勾。 */
    var downloadedNames by mutableStateOf<Set<String>>(emptySet())
    var repeatOne by mutableStateOf(false)
    var viewMode by mutableStateOf("home") // home/playlists/chart/singers/detail（歌单/歌手详情）
    var detailTitle by mutableStateOf("")
    var detailCover by mutableStateOf("")
    var pendingTab by mutableStateOf<Int?>(null)
    var radioKind by mutableStateOf("broadcast") // broadcast 广播电台 / dj DJ
    var radioStations by mutableStateOf<Map<String, List<RadioStation>>>(emptyMap())
    var radioLoading by mutableStateOf(false)
    var radioError by mutableStateOf<String?>(null)
    var sleepMinutes by mutableStateOf(0)
    private var sleepJob: Job? = null
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel(); sleepJob = null; sleepMinutes = minutes
        if (minutes > 0) {
            status = "定时关闭：${minutes}分钟后停止播放"
            sleepJob = scope.launch { delay(minutes * 60_000L); Player.stop(); sleepMinutes = 0; status = "定时关闭已停止播放" }
        } else status = "定时关闭已取消"
    }
    fun replayCurrent(context: Context) {
        val song = Player.current ?: return
        urlCache.remove(cacheKey(song))
        playAt(context, Player.queue, Player.queueIndex)
    }
    fun isFav(song: Song) = favorites.any { it.source==song.source && it.songmid==song.songmid }
    fun toggleFav(context: Context, song: Song) { favorites = if (isFav(song)) favorites.filterNot{it.source==song.source&&it.songmid==song.songmid} else listOf(song)+favorites; Store.saveFavorites(context, favorites) }

    fun downloadKey(song: Song) = "${song.source}|${song.songmid}|${song.hash}"

    /** 下载文件名（不带扩展名）：歌手 - 歌名，清掉路径非法字符。 */
    fun songBaseName(song: Song): String {
        val raw = listOf(song.singer, song.name).filter { it.isNotBlank() }.joinToString(" - ")
            .ifBlank { song.name }
        return raw.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ").trim().trim('.').take(80).ifBlank { "未知歌曲" }
    }

    fun isDownloaded(song: Song) = songBaseName(song).lowercase() in downloadedNames

    /** 扫一遍 Music/Yingshiche 已有文件，列表绿勾才准；查不到不报错。 */
    fun refreshDownloaded(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            val names = withContext(Dispatchers.IO) {
                runCatching {
                    val out = mutableSetOf<String>()
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        appCtx.contentResolver.query(
                            android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            arrayOf(android.provider.MediaStore.Audio.Media.DISPLAY_NAME),
                            android.provider.MediaStore.Audio.Media.RELATIVE_PATH + "=?",
                            arrayOf("Music/Yingshiche/"), null,
                        )?.use { c ->
                            while (c.moveToNext()) c.getString(0)?.let {
                                out.add(it.substringBeforeLast('.').lowercase())
                            }
                        }
                    } else {
                        val dir = java.io.File(
                            android.os.Environment.getExternalStoragePublicDirectory(
                                android.os.Environment.DIRECTORY_MUSIC), "Yingshiche")
                        dir.listFiles()?.forEach {
                            if (it.isFile) out.add(it.name.substringBeforeLast('.').lowercase())
                        }
                    }
                    out
                }.getOrDefault(emptySet())
            }
            if (names.isNotEmpty()) downloadedNames = downloadedNames + names
        }
    }

    /**
     * 下载一首歌：走播放同一套解析直链（同平台 ID、自动换源换档），
     * 流式存到手机 Music/Yingshiche/，本地页读取本地音乐就能扫到。
     * 候选链逐个试，坏链/网页内容/版权提示音不落盘。
     */
    fun downloadSong(context: Context, song: Song) {
        val appCtx = context.applicationContext
        when (song.source) {
            "local" -> { showTransientStatus("这首已经在手机本地了"); return }
            "radio" -> { showTransientStatus("电台是直播流，不能下载"); return }
        }
        val key = downloadKey(song)
        if (downloading.containsKey(key)) { showTransientStatus("正在下载：${song.name}"); return }
        downloading = downloading + (key to -1)
        status = "解析下载链接：${song.name}"
        scope.launch {
            try {
                val urls = resolveFast(appCtx, song, 0)
                var lastError: Exception? = null
                var savedPath: String? = null
                for (url in urls) {
                    try {
                        savedPath = withContext(Dispatchers.IO) {
                            saveSongFile(appCtx, song, url) { pct ->
                                if (downloading[key] != pct) downloading = downloading + (key to pct)
                            }
                        }
                        break
                    } catch (e: Exception) { lastError = e }
                }
                if (savedPath == null) throw lastError ?: IllegalStateException("全部链接都下载失败")
                downloadedNames = downloadedNames + songBaseName(song).lowercase()
                showTransientStatus("下载完成：${song.name}（$savedPath）", 4000L)
            } catch (e: Exception) {
                showTransientStatus("下载失败：${song.name}（${e.message}）", 6000L)
            } finally {
                downloading = downloading - key
            }
        }
    }

    /** 流式下载并落盘，返回给用户看的保存位置；内容不是音频就抛错让上层换候选链。 */
    private fun saveSongFile(context: Context, song: Song, url: String, onProgress: (Int) -> Unit): String {
        var current = url
        var conn: java.net.HttpURLConnection? = null
        for (hop in 0 until 6) {
            val c = java.net.URL(current).openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", Http.UA)
            val code = c.responseCode
            if (code in 301..308 && code != 304) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (!loc.isNullOrBlank()) {
                    current = java.net.URL(java.net.URL(current), loc).toString()
                    continue
                }
            }
            if (code !in 200..299) { c.disconnect(); throw IllegalStateException("HTTP $code") }
            conn = c
            break
        }
        val c = conn ?: throw IllegalStateException("重定向过多")
        try {
            val contentType = c.contentType?.lowercase().orEmpty()
            if (contentType.contains("text/html") || contentType.contains("application/json")) {
                throw IllegalStateException("链接返回的不是音频")
            }
            val ext = audioExt(current, contentType)
            val fileName = songBaseName(song) + "." + ext
            val mime = when (ext) {
                "flac" -> "audio/flac"; "m4a" -> "audio/mp4"; "ogg" -> "audio/ogg"
                "wav" -> "audio/wav"; "aac" -> "audio/aac"; else -> "audio/mpeg"
            }
            val total = c.contentLengthLong
            var written = 0L
            var head = ByteArray(0)
            fun pump(out: java.io.OutputStream) {
                c.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (head.size < 16) head += buf.copyOf(minOf(n, 16 - head.size))
                        out.write(buf, 0, n)
                        written += n
                        if (total > 0) onProgress((written * 100 / total).toInt().coerceIn(0, 100))
                    }
                }
                out.flush()
            }
            fun checkAudio() {
                if (written < 32 * 1024) throw IllegalStateException("文件太小，不像完整歌曲")
                // 长歌只下到几百 KB 多半是版权提示音，不落盘、换候选链
                if (song.intervalSec > 120 && written < 300 * 1024) {
                    throw IllegalStateException("疑似版权提示音")
                }
                val h = String(head, Charsets.US_ASCII)
                val okMagic = h.startsWith("ID3") || h.startsWith("fLaC") || h.startsWith("OggS") ||
                    h.startsWith("RIFF") || (head.size > 8 && String(head.copyOfRange(4, 8), Charsets.US_ASCII) == "ftyp") ||
                    (head.size > 1 && head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0)
                if (!okMagic) throw IllegalStateException("内容不是音频文件")
            }
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val resolver = context.contentResolver
                val collection = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                // 同名旧文件先删（自己下的才删得掉），避免越下越多份
                runCatching {
                    resolver.query(collection,
                        arrayOf(android.provider.MediaStore.Audio.Media._ID),
                        android.provider.MediaStore.Audio.Media.DISPLAY_NAME + "=? AND " +
                            android.provider.MediaStore.Audio.Media.RELATIVE_PATH + "=?",
                        arrayOf(fileName, "Music/Yingshiche/"), null)?.use { cur ->
                        while (cur.moveToNext()) {
                            resolver.delete(
                                android.content.ContentUris.withAppendedId(collection, cur.getLong(0)),
                                null, null)
                        }
                    }
                }
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Audio.Media.MIME_TYPE, mime)
                    put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, "Music/Yingshiche")
                    put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
                    put(android.provider.MediaStore.Audio.Media.TITLE, song.name)
                    put(android.provider.MediaStore.Audio.Media.ARTIST, song.singer)
                    if (song.albumName.isNotBlank()) {
                        put(android.provider.MediaStore.Audio.Media.ALBUM, song.albumName)
                    }
                }
                val uri = resolver.insert(collection, values)
                    ?: throw IllegalStateException("创建文件失败")
                try {
                    val out = resolver.openOutputStream(uri)
                        ?: throw IllegalStateException("打开文件失败")
                    out.use { pump(it) }
                    checkAudio()
                    values.clear()
                    values.put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                return "Music/Yingshiche/$fileName"
            }
            // Android 9 及以下：写公共 Music 目录，写不了退应用外部目录
            val publicDir = java.io.File(
                android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_MUSIC), "Yingshiche")
            val dir = if (runCatching { publicDir.mkdirs() || publicDir.isDirectory }.getOrDefault(false)) publicDir
                else java.io.File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "Yingshiche")
                    .apply { mkdirs() }
            val target = java.io.File(dir, fileName)
            val part = java.io.File(dir, "$fileName.part")
            try {
                java.io.FileOutputStream(part).use { pump(it) }
                checkAudio()
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) throw IllegalStateException("保存文件失败")
            } catch (e: Exception) {
                part.delete()
                throw e
            }
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(target.absolutePath), arrayOf(mime), null)
            return if (dir == publicDir) "Music/Yingshiche/$fileName" else target.absolutePath
        } finally {
            c.disconnect()
        }
    }

    private fun audioExt(url: String, contentType: String): String {
        val path = runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("")
        val fromUrl = path.substringAfterLast('.', "").lowercase()
        if (fromUrl in setOf("flac", "mp3", "m4a", "ogg", "wav", "aac")) return fromUrl
        return when {
            contentType.contains("flac") -> "flac"
            contentType.contains("mp4") || contentType.contains("m4a") -> "m4a"
            contentType.contains("ogg") -> "ogg"
            contentType.contains("wav") -> "wav"
            contentType.contains("aac") -> "aac"
            else -> "mp3"
        }
    }

    private var consecutiveFailures = 0
    private var lastResolvedSourceId: String? = null
    private val triedSourceIds = mutableSetOf<String>()
    private var playToken = 0
    private var runtime: LxRuntime? = null
    private var runtimeSourceId: String? = null
    private var loaded = false

    fun ensureLoaded(context: Context) {
        runCatching { Player.init(context) }
        // 回调每次都绑（用 applicationContext 防旧 Activity 失效），不依赖 loadFromStore 成功：
        // 此前只在 loadFromStore 末尾绑一次，初始化任一步抛错就永远没有自动下一首。
        val appCtx = context.applicationContext
        Player.onNext = {
            if (Player.current?.source == "radio") {
                // 直播流断开/结束：重连同一台，不跳台
                Player.current?.let { Player.play(it, it.songmid) }
            } else if (repeatOne) { Player.seekTo(0); if (!Player.playing) Player.toggle() }
            else if (autoNext) playRelative(appCtx, 1)
        }
        Player.onError = { status = it }
        Player.onPlaybackFailed = { msg ->
            if (Player.current?.source == "radio") {
                consecutiveFailures++
                if (!autoNext || consecutiveFailures >= minOf(Player.queue.size, 10)) {
                    status = "电台连续播放失败，已停止自动切台"
                } else {
                    status = "这台播不了，自动切下一台"
                    playRelative(appCtx, 1)
                }
            } else {
            val nextUrl = if (pendingCandidates.isEmpty()) null else pendingCandidates.removeFirst()
            val song = Player.current
            if (nextUrl != null && song != null) {
                status = "这档播不了，换一档重试：${song.name}"
                Player.play(song, nextUrl)
            } else if (song != null) {
                // 播放失败先换下一个音源重新解析这首，全部音源试完才跳歌
                status = "这源播不了，换源重试：${song.name}"
                scope.launch {
                    try {
                        val urls = resolveFast(appCtx, song, playToken, exclude = triedSourceIds.toSet())
                        pendingCandidates.clear(); pendingCandidates.addAll(urls.drop(1))
                        Player.play(song, urls.first())
                    } catch (e: Exception) {
                        status = msg
                        if (autoNext) skipAfterFailure(appCtx)
                    }
                }
            } else {
                status = msg
                if (autoNext) skipAfterFailure(appCtx)
            }
            }
        }
        // 后台播放：前台服务保活+通知/锁屏控制，开关关时不启动
        MusicPlaybackService.onToggle = { Player.toggle() }
        MusicPlaybackService.onNext = { playRelative(appCtx, 1) }
        MusicPlaybackService.onPrevious = { playRelative(appCtx, -1) }
        MusicPlaybackService.onStopMusic = { Player.stop() }
        Player.onStateChanged = {
            if (Player.playing) consecutiveFailures = 0
            if (backgroundPlay && Player.current != null) {
                MusicPlaybackService.startOrRefresh(appCtx)
            }
        }
        if (loaded) return
        loaded = true
        runCatching { loadFromStore(context) }.onFailure { status = "初始化失败：${it.message}" }
    }

    private fun loadFromStore(context: Context) {
        // 跟 py 一样：进音乐就自动建音源文件夹（与 peekpro_sources 分开）
        runCatching { Store.externalMusicDir() }
        sources = Store.load(context)
        currentSourceId = Store.currentId(context)?.takeIf { id -> sources.any { it.id == id } }
            ?: sources.firstOrNull()?.id
        quality = Store.quality(context)
        losslessFirst = Store.bool(context, "lossless_first", true)
        autoNext = Store.bool(context, "auto_next", true)
        showWave = Store.bool(context, "show_wave", true)
        lyricScroll = Store.bool(context, "lyric_scroll", true)
        backgroundPlay = Store.bool(context, "background_play", true)
        favorites = Store.favorites(context)
        refreshDownloaded(context)
    }

    private fun runtimeFor(context: Context, sourceId: String? = null): LxRuntime {
        val id = sourceId ?: currentSourceId ?: throw IllegalStateException("还没导入音源，先到「设置」页导入音源")
        if (runtime != null && runtimeSourceId == id) return runtime!!
        runtime?.close()
        val script = Store.script(context, id) ?: throw IllegalStateException("音源文件丢了，重新导入")
        val rt = LxRuntime(context, script)
        rt.start()
        runtime = rt
        runtimeSourceId = id
        return rt
    }

    fun search(context: Context, jumpToDetail: Boolean = false) {
        val kw = keyword.trim()
        if (kw.isEmpty() || searching) return
        // 首页歌手卡点击：结果要跳详情展示，不然只把 songs 填了、画面停在首页看起来像死点击
        if (jumpToDetail) { detailTitle = kw; viewMode = "detail"; songs = emptyList() }
        searching = true
        status = null
        val plat = platform
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Search.search(plat, kw) }
                songs = result
                status = if (result.isEmpty()) {
                    "没搜到（${Search.platforms.first { it.first == plat }.second}接口没返回，换个平台试试）"
                } else null
            } catch (e: Exception) {
                songs = emptyList()
                status = "搜索失败：${e.message}"
            } finally {
                searching = false
            }
        }
    }

    /** 榜单：按当前平台+榜单类型拉取，失败如实提示不伪造。 */
    fun loadChart(force: Boolean = false) {
        val plat = platform
        val kind = chartKind
        val key = "$plat-$kind"
        if (chartLoading || (!force && chartPlatform == key)) return
        chartLoading = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Search.chart(plat, kind) }
                if (platform == plat && chartKind == kind) {
                    chartSongs = result
                    chartPlatform = key
                    if (result.isEmpty()) {
                        status = "榜单没拉到（${Search.platforms.first { it.first == plat }.second}接口没返回）"
                    }
                }
            } catch (e: Exception) {
                if (platform == plat) status = "榜单加载失败：${e.message}"
            } finally {
                chartLoading = false
            }
        }
    }

    fun loadPlaylists() {
        val plat = platform
        if (homePlaylists.containsKey(plat) || !playlistsLoading.add(plat)) return
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { Search.homePlaylists(plat) }
                homePlaylists = homePlaylists + (plat to list)
            } catch (e: Exception) {
                homePlaylists = homePlaylists + (plat to emptyList())
            } finally {
                playlistsLoading.remove(plat)
            }
        }
    }

    fun loadRadio(kind: String = radioKind, force: Boolean = false) {
        radioKind = kind
        if (radioLoading || (!force && radioStations[kind]?.isNotEmpty() == true)) return
        radioLoading = true
        radioError = null
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { Radio.load(kind) }
                radioStations = radioStations + (kind to list)
                if (list.isEmpty()) radioError = "暂时没拉到电台，点刷新再试"
            } catch (e: Exception) {
                radioError = "电台加载失败：${e.message}"
            } finally {
                radioLoading = false
            }
        }
    }

    fun playRadioAt(context: Context, stations: List<RadioStation>, index: Int) {
        if (index !in stations.indices) return
        val songs = stations.map { it.toSong() }
        showPlayer = true
        consecutiveFailures = 0
        Player.queue = songs
        Player.queueIndex = index
        playSong(context, songs[index])
    }

    fun openPlaylist(context: Context, playlist: Playlist, cookie: String = "") {
        if (searching) return
        searching = true
        // 立刻跳歌单详情：此前只把歌曲填进 songs（只有搜索页展示），首页/歌单页点封面画面不动，
        // 看起来就是封面死点击。各平台歌单卡都走这里，统一进详情。
        detailTitle = playlist.name
        detailCover = playlist.img
        songs = emptyList()
        viewMode = "detail"
        status = "加载歌单：${playlist.name}"
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Search.playlistTracksById(playlist.id, cookie) }
                songs = result
                platform = playlist.id.substringBefore(":", "wy")
                    .takeIf { it in Search.platforms.map { p -> p.first } } ?: "wy"
                status = if (result.isEmpty()) "歌单没拉到歌曲" else "歌单 · ${playlist.name}"
            } catch (e: Exception) {
                status = "歌单加载失败：${e.message}"
            } finally {
                searching = false
            }
        }
    }

    fun playAt(context: Context, list: List<Song>, index: Int) {
        if (index !in list.indices) return
        showPlayer = true
        consecutiveFailures = 0
        Player.queue = list
        Player.queueIndex = index
        playSong(context, list[index])
    }

    /** 上一首/下一首/播完自动切：队尾队首循环，歌单连续播放不停。 */
    fun playRelative(context: Context, delta: Int) {
        val queue = Player.queue
        if (queue.isEmpty()) return
        val next = Math.floorMod(Player.queueIndex + delta, queue.size)
        Player.queueIndex = next
        playSong(context, queue[next])
    }

    /** 解析/播放失败自动跳下一首；整单都失败才停，防死循环。 */
    private fun skipAfterFailure(context: Context) {
        if (Player.queue.isEmpty() || (currentSourceId == null && Player.current?.source != "radio")) return
        consecutiveFailures++
        if (consecutiveFailures >= Player.queue.size) {
            status = "歌单连续解析/播放失败，已停止自动播放"
            return
        }
        status = "这首放不了，自动跳下一首…"
        playRelative(context, 1)
    }

    // 秒播缓存：预解析下一首，点开/切歌直接用，不等解析
    private val urlCache = mutableMapOf<String, String>()
    // 当前歌的备选链接（按音质从高到低），播放失败逐个换，不直接跳歌
    private val pendingCandidates = ArrayDeque<String>()
    private fun cacheKey(song: Song) = "${song.source}|${song.songmid}|${song.hash}"

    /**
     * 秒播解析：各音质档并行请求，不串行降级等。
     * 最高档先回来直接用；低档先回来只给高档留 2.5 秒宽限，
     * 宽限内高档回来用高档，否则立刻播已拿到的最高档。
     * 当前音源全失败才换下一个音源（同样并行）。
     */
    private suspend fun resolveFast(context: Context, song: Song, token: Int, allowCross: Boolean = true, exclude: Set<String> = emptySet()): List<String> {
        if (exclude.isEmpty()) urlCache[cacheKey(song)]?.let { return listOf(it) }
        val ladder = listOf("flac24bit", "flac", "320k", "128k")
        val ordered = sources.filter { it.id !in exclude }.sortedByDescending { it.id == currentSourceId }
        if (ordered.isEmpty()) throw IllegalStateException("还没导入音源，先到「设置」页导入音源")
        var lastError: Exception? = null
        for ((index, source) in ordered.withIndex()) {
            if (token != 0 && token != playToken) throw IllegalStateException("已切歌")
            try {
                val rt = runtimeFor(context, source.id)
                rt.awaitInited()
                // 音源没声明这个平台（如杰翔不支持汽水 qs）直接跳过，不报未知音源
                if (rt.platformQualitys.isNotEmpty() && song.source !in rt.platformQualitys) continue
                val declared = rt.platformQualitys[song.source]
                val capIdx = when (quality) { "flac" -> 1; "320k" -> 2; "128k" -> 3; else -> 0 }
                val qualities = (if (declared.isNullOrEmpty()) listOf("flac", "320k", "128k")
                    else ladder.filter { it in declared }.ifEmpty { listOf("320k", "128k") })
                    .filter { ladder.indexOf(it) >= capIdx }.ifEmpty { listOf(ladder[capIdx]) }
                val timeoutMs = if (index == 0) 20000L else 12000L
                val jobs = qualities.map { q ->
                    q to scope.async {
                        runCatching { rt.musicUrl(song, q, timeoutMs) }
                    }
                }
                var best: Pair<Int, String>? = null
                val got = sortedMapOf<Int, String>()
                var graceDeadline = Long.MAX_VALUE
                val hardDeadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < hardDeadline) {
                    for ((i, pair) in jobs.withIndex()) {
                        val (q, job) = pair
                        if (job.isCompleted) {
                            job.await().onSuccess { u ->
                                if (u.isNotBlank()) {
                                    got[i] = u
                                    if (best == null || i < best!!.first) {
                                        if (best == null) graceDeadline = System.currentTimeMillis() + 2500
                                        best = i to u
                                    }
                                }
                            }.onFailure { lastError = it as? Exception ?: lastError }
                        }
                    }
                    if (best != null && (best!!.first == 0 || System.currentTimeMillis() >= graceDeadline)) break
                    if (jobs.all { it.second.isCompleted }) break
                    delay(80)
                }
                jobs.forEach { it.second.cancel() }
                val url = best?.second
                if (!url.isNullOrBlank()) {
                    val urls = got.values.distinct()
                    lastResolvedSourceId = source.id; triedSourceIds.add(source.id)
                    if (source.id != currentSourceId) selectSource(context, source.id)
                    urlCache[cacheKey(song)] = url
                    return urls
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        // 同平台逻辑：只按歌曲所在平台 ID 解析，失败就报错跳歌，不跨平台搜同名歌凑其他版本
        throw lastError ?: IllegalStateException("全部音源都没返回链接")
    }

    private fun prefetchNext(context: Context) {
        if (Player.current?.source == "radio") return
        val queue = Player.queue
        if (queue.isEmpty()) return
        val next = queue[Math.floorMod(Player.queueIndex + 1, queue.size)]
        if (urlCache.containsKey(cacheKey(next))) return
        scope.launch { delay(15000); if (Player.playing) runCatching { resolveFast(context, next, 0) } }
    }

    private fun playSong(context: Context, song: Song) {
        val token = ++playToken
        resolving = true
        triedSourceIds.clear()
        status = "解析中：${song.name}"
        lyric = ""
        scope.launch {
            try {
                val urls = if (song.source == "local" || song.source == "radio") listOf(song.songmid) else resolveFast(context, song, token)
                if (token != playToken) return@launch
                status = null
                consecutiveFailures = 0
                pendingCandidates.clear()
                pendingCandidates.addAll(urls.drop(1))
                Player.play(song, urls.first())
                prefetchNext(context)
                if (song.source == "radio") {
                    lyric = "直播电台 · ${song.singer}"
                } else launch {
                    // 同平台逻辑：先用当前音源按平台 ID 取自家歌词，取不到再走平台公开接口，不跨平台猜配
                    val fromSource = runCatching { runtimeFor(context).lyric(song) }.getOrNull().orEmpty()
                    val text = fromSource.ifBlank {
                        withContext(Dispatchers.IO) { Search.lyric(song) }
                    }
                    if (token == playToken) lyric = text
                }
            } catch (e: Exception) {
                if (token == playToken) {
                    status = "解析失败：${e.message}（自动跳下一首）"
                    if (autoNext) { delay(4000); if (token == playToken) skipAfterFailure(context) }
                }
            } finally {
                if (token == playToken) resolving = false
            }
        }
    }

    fun importScript(context: Context, script: String, origin: String, done: () -> Unit) {
        if (script.isBlank()) {
            status = "脚本是空的"
            return
        }
        if (importingSources) {
            status = "音源正在导入，等这一批完成再导入"
            return
        }
        importingSources = true
        status = "导入中，验证音源…"
        scope.launch {
            try {
                val (list, entry) = withContext(Dispatchers.IO) { Store.add(context, script, origin) }
                sources = list
                selectSource(context, entry.id)
                // 立即加载验证 inited，拿到支持平台
                val rt = runtimeFor(context)
                val platforms = rt.awaitInited()
                sources = withContext(Dispatchers.IO) {
                    Store.updatePlatforms(context, entry.id, platforms)
                }
                status = "已导入「${entry.name}」" +
                    if (platforms.isNotEmpty()) "，支持 ${platforms.joinToString("/")}" else ""
                done()
            } catch (e: Exception) {
                status = "导入了但音源没跑起来：${e.message}"
            } finally {
                importingSources = false
            }
        }
    }

    /** 批量导入：一次多选文件，逐个读入并验证；重复跳过，单个坏文件不影响其他文件。 */
    fun importFiles(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (importingSources) {
            status = "音源正在导入，等这一批完成再导入"
            return
        }
        importingSources = true
        val selected = uris.take(100)
        status = "批量导入中，共 ${selected.size} 个…"
        scope.launch {
            try {
                runBatchImport(
                    context, selected.size, uris.size - selected.size,
                    verb = "批量导入", originPrefix = "批量文件导入",
                ) { index -> readImportFile(context, selected[index]) }
            } finally {
                importingSources = false
            }
        }
    }

    /**
     * 刷新导入 Yingshiche/music_sources 里的 .js 音源（跟 py 放文件夹刷新一个道理，
     * 但与 peekpro_sources 分开）。只新增：已导入的重复跳过，文件夹删文件不影响
     * 已导入音源，当前音源不被换掉；没有当前源时首个成功源设为当前。
     */
    fun refreshFolderSources(context: Context) {
        if (importingSources) {
            status = "音源正在导入，等这一批完成再导入"
            return
        }
        importingSources = true
        status = "刷新音源文件夹…"
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    val dir = Store.externalMusicDir()
                    if (!dir.isDirectory) null
                    else dir.listFiles()
                        ?.filter { it.isFile && it.name.endsWith(".js", ignoreCase = true) }
                        ?.sortedBy { it.name.lowercase() }
                }
                when {
                    files == null -> showTransientStatus(
                        "音源文件夹建不了或读不到，检查存储权限：Yingshiche/music_sources", 6000L,
                    )
                    files.isEmpty() -> showTransientStatus(
                        "Yingshiche/music_sources 还没有 .js 音源，把音源放进去再点刷新导入", 6000L,
                    )
                    else -> {
                        val selected = files.take(100)
                        status = "刷新导入中，共 ${selected.size} 个…"
                        runBatchImport(
                            context, selected.size, files.size - selected.size,
                            verb = "刷新导入", originPrefix = "文件夹刷新导入",
                        ) { index -> readImportFile(selected[index]) }
                    }
                }
            } finally {
                importingSources = false
            }
        }
    }

    /** 批量/文件夹刷新共用：逐个验证导入，重复跳过，坏文件不影响其他，已有当前源保留。 */
    private suspend fun runBatchImport(
        context: Context,
        total: Int,
        skipped: Int,
        verb: String,
        originPrefix: String,
        loadItem: suspend (Int) -> Pair<String, String>,
    ) {
        val previousCurrentId = currentSourceId
        var success = 0
        var duplicate = 0
        var failed = 0
        var firstSuccessId: String? = null
        val seenIds = sources.map { it.id }.toMutableSet()
        for (index in 0 until total) {
            status = "$verb ${index + 1}/$total，验证音源…"
            try {
                val (fileName, script) = withContext(Dispatchers.IO) { loadItem(index) }
                if (script.isBlank()) throw IllegalStateException("文件是空的")
                val id = Store.idFor(script)
                if (id in seenIds) {
                    duplicate++
                    continue
                }
                val (list, entry) = withContext(Dispatchers.IO) {
                    Store.add(context, script, "$originPrefix · $fileName")
                }
                sources = list
                seenIds.add(entry.id)
                // 独立运行时逐个验证，不切换正在使用的当前音源
                val rt = LxRuntime(context, script)
                try {
                    rt.start()
                    val platforms = rt.awaitInited()
                    sources = withContext(Dispatchers.IO) {
                        Store.updatePlatforms(context, entry.id, platforms)
                    }
                } finally {
                    rt.close()
                }
                success++
                if (firstSuccessId == null) firstSuccessId = entry.id
            } catch (e: Exception) {
                failed++
            }
        }
        val targetId = previousCurrentId?.takeIf { id -> sources.any { it.id == id } }
            ?: firstSuccessId
            ?: sources.firstOrNull()?.id
        if (targetId != null && targetId != currentSourceId) {
            selectSource(context, targetId)
        }
        showTransientStatus(
            buildString {
                append("$verb" + "完成：成功 $success 个")
                if (duplicate > 0) append("，重复跳过 $duplicate 个")
                if (failed > 0) append("，失败 $failed 个")
                if (skipped > 0) append("，超过100个未导入 $skipped 个")
            },
            7000L,
        )
    }

    private fun readImportFile(context: Context, uri: Uri): Pair<String, String> {
        val fileName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "音源文件"
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("文件读不到内容")
        val bytes = input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > 8 * 1024 * 1024) {
                    throw IllegalStateException("文件太大（超过8MB）")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return fileName to bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private fun readImportFile(file: java.io.File): Pair<String, String> {
        if (file.length() > 8 * 1024 * 1024) {
            throw IllegalStateException("文件太大（超过8MB）")
        }
        return file.name to file.readText(Charsets.UTF_8).removePrefix("\uFEFF")
    }

    fun importFromUrl(context: Context, url: String, done: () -> Unit) {
        val u = url.trim()
        if (!u.startsWith("http")) {
            status = "填 http/https 开头的音源链接"
            return
        }
        if (importingSources) {
            status = "音源正在导入，等这一批完成再导入"
            return
        }
        importingSources = true
        status = "下载音源中…"
        scope.launch {
            try {
                val script = withContext(Dispatchers.IO) {
                    val r = Http.get(u, timeoutMs = 30000)
                    if (r.status !in 200..299) throw IllegalStateException("下载失败 HTTP ${r.status}")
                    r.text
                }
                importingSources = false
                importScript(context, script, u, done)
            } catch (e: Exception) {
                importingSources = false
                status = "下载失败：${e.message}"
            }
        }
    }

    fun selectSource(context: Context, id: String) {
        if (runtimeSourceId != null && runtimeSourceId != id) {
            runtime?.close()
            runtime = null
            runtimeSourceId = null
        }
        currentSourceId = id
        Store.setCurrentId(context, id)
    }

    fun deleteSource(context: Context, id: String) {
        if (runtimeSourceId == id) {
            runtime?.close()
            runtime = null
            runtimeSourceId = null
        }
        sources = Store.remove(context, id)
        currentSourceId = Store.currentId(context)
        status = "已删除"
    }

    fun setQuality(context: Context, q: String) {
        quality = q
        Store.setQuality(context, q)
    }
}

// 界面参考深灰风：深灰渐变底、白字，榜单/频道卡用封面图加暗色遮罩，不用纯色底。
private val Accent = Color(0xFFE94A56)
private val PageBgTop = Color(0xFF6E6E73)
private val PageBgBottom = Color(0xFF3C3C40)
private val CardBg = Color(0xFF55555B)
private val FieldBg = Color(0xFF6E6E72)
private val TextMain = Color(0xFFFFFFFF)
private val TextGray = Color(0xFFC9C9CC)
private val DividerColor = Color(0xFF77777D)

// 平台柔和色：顶栏音源胶囊背景跟随所选平台，压暗不刺眼、白字可读
private fun platformColor(code: String): Color = when (code) {
    "kw" -> Color(0xFF7A5C2E) // 酷我 暖琥珀
    "tx" -> Color(0xFF2E7D5B) // QQ 柔绿
    "wy" -> Color(0xFF8E3B3B) // 网易 柔红
    "kg" -> Color(0xFF3B6EA5) // 酷狗 柔蓝
    "qs" -> Color(0xFF5555A8) // 汽水 紫蓝
    "mg" -> Color(0xFF8A4B7A) // 咪咕 紫粉
    else -> Color(0xFF5A5A60)
}

/** 平台文字徽标（平台标识做法）：白圆底 + 平台色首字，不用假 logo 图片。 */
@Composable
private fun PlatformBadge(code: String, size: Dp = 22.dp) {
    val label = when (code) {
        "kw" -> "酷"; "tx" -> "Q"; "wy" -> "云"; "kg" -> "K"; "qs" -> "汽"; "mg" -> "咪"
        else -> "♪"
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = platformColor(code), fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

/** 当前音源名流动显示：短名静止，长名跑马灯循环滚动（双份拼接无缝）。 */
@Composable
private fun SourceNameMarquee(name: String) {
    val scroll = name.length > 7
    val shift = remember(name) { Animatable(0f) }
    // 估算单份宽度（15sp 中文约 15dp/字，含分隔符），滚完一份回到起点
    val unitDp = (name.length * 15 + 36).toFloat()
    LaunchedEffect(name) {
        if (!scroll) { shift.snapTo(0f); return@LaunchedEffect }
        while (true) {
            delay(900)
            shift.animateTo(-unitDp, tween((unitDp * 55).toInt().coerceAtLeast(2600), easing = LinearEasing))
            shift.snapTo(0f)
        }
    }
    Box(Modifier.width(60.dp).clip(RoundedCornerShape(50))) {
        Text(
            if (scroll) "$name   •   $name" else name,
            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
            modifier = Modifier.offset(x = shift.value.dp),
        )
    }
}

@Composable
internal fun MusicScreen(bottomPadding: Dp, onBackHome: () -> Unit = {}) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MusicState.ensureLoaded(context); MusicState.loadChart(); MusicState.loadPlaylists() }
    var tab by remember { mutableStateOf(0) } // 0主页 1设置 2收藏 3本地 4搜索 5电台 6我的歌单
    LaunchedEffect(MusicState.pendingTab) { MusicState.pendingTab?.let { tab = it; MusicState.pendingTab = null } }
    // 收藏/本地/搜索/设置页按手机返回先回音乐主页，不跳软件主页；播放页返回由播放页自己处理
    BackHandler(enabled = !MusicState.showPlayer && tab != 0) { tab = 0 }
    val titles = listOf("主页", "设置", "收藏", "本地", "搜索", "电台", "我的")
    val platShort = mapOf("kw" to "酷我", "tx" to "QQ", "wy" to "网易", "kg" to "酷狗", "qs" to "汽水", "mg" to "咪咕")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(PageBgTop, PageBgBottom)))) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = bottomPadding + 84.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 视频式顶栏：左大标题 + 右平台胶囊
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // 标题保底横排：固定宽度+单行不换行，避免被右侧胶囊挤成竖排重叠
                Text(titles[tab], color = TextMain, fontSize = 32.sp, fontWeight = FontWeight.Black,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                    modifier = Modifier.width(72.dp))
                Spacer(Modifier.weight(1f))
                // 当前音源胶囊：实时流动显示已选音源名，背景跟随所选平台柔和变色；点它仍进设置导入
                val capsuleBg by animateColorAsState(platformColor(MusicState.platform), tween(450), label = "sourceCapsuleBg")
                Row(Modifier.shadow(6.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                    .background(capsuleBg)
                    .clickable { tab = 1 }
                    .padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    PlatformBadge(MusicState.platform)
                    Spacer(Modifier.width(6.dp))
                    SourceNameMarquee(
                        MusicState.sources.firstOrNull { it.id == MusicState.currentSourceId }?.name ?: "导入音源"
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(Modifier.shadow(6.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                    .background(capsuleBg.copy(alpha = 0.38f))
                    .clickable {
                        val idx = Search.platforms.indexOfFirst { it.first == MusicState.platform }
                        MusicState.platform = Search.platforms[(idx + 1) % Search.platforms.size].first
                        MusicState.viewMode = "home"
                        MusicState.loadChart(); MusicState.loadPlaylists()
                    }.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    PlatformBadge(MusicState.platform, 24.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(platShort[MusicState.platform] ?: "酷我", color = TextMain, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text("  ⌄", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            MusicState.status?.let { msg ->
                Text(msg, color = Accent, fontSize = 13.sp, maxLines = 2,
                    modifier = if (msg.contains("音源")) Modifier.clickable { tab = 1 }.padding(vertical = 2.dp)
                    else Modifier)
            }
            when (tab) {
                0 -> SearchPane(context, Modifier.weight(1f)) { tab = it }
                2 -> FavPane(context, Modifier.weight(1f))
                3 -> LocalPane(context, Modifier.weight(1f)) { tab = it }
                4 -> SearchOnlyPane(context, Modifier.weight(1f))
                5 -> RadioPane(context, Modifier.weight(1f))
                6 -> AccountPane(context, Modifier.weight(1f))
                else -> SourcesPane(context, Modifier.weight(1f))
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = bottomPadding + 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayerBar(context)
            // 视频式底部导航：悬浮胶囊五入口，选中红色
            Row(Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
                .background(Color(0xE63A3A40))
                .padding(horizontal = 4.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                NavItem("返回主页", Icons.Rounded.Home, false) { onBackHome() }
                NavItem("主页", Icons.Rounded.MusicNote, tab == 0) { tab = 0 }
                NavItem("电台", Icons.Rounded.Radio, tab == 5) { tab = 5; MusicState.loadRadio() }
                NavItem("收藏", Icons.Rounded.Favorite, tab == 2) { tab = 2 }
                NavItem("本地", Icons.Rounded.LibraryMusic, tab == 3) { tab = 3 }
                NavItem("搜索", Icons.Rounded.Search, tab == 4) { tab = 4 }
                NavItem("我的", Icons.Rounded.Person, tab == 6) { tab = 6 }
                NavItem("设置", Icons.Rounded.Settings, tab == 1) { tab = 1 }
            }
        }
        if (MusicState.showPlayer) ImmersivePlayer(context)
    }
}

@Composable
private fun NavItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, click: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable { click() }
        .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = if (on) Accent else Color(0xFFD8D8DC), modifier = Modifier.size(21.dp))
        Text(label, color = if (on) Accent else Color(0xFFD8D8DC), fontSize = 10.sp,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun FavPane(context: Context, modifier: Modifier) {
    if (MusicState.favorites.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("还没有喜欢的歌，点歌曲右侧红心收藏", color = TextGray, fontSize = 15.sp)
        }
    } else {
        LazyColumn(modifier.clip(RoundedCornerShape(20.dp)).background(CardBg)) {
            itemsIndexed(MusicState.favorites) { index, song ->
                SongRow(song, playing = Player.current == song) { MusicState.playAt(context, MusicState.favorites, index) }
            }
        }
    }
}

@Composable
private fun LocalPane(context: Context, modifier: Modifier, goTab: (Int) -> Unit) {
    var localSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var localMsg by remember { mutableStateOf("") }
    // 下载与本地隔离：download 只读影视车专门目录 Music/Yingshiche，other 只读其他本地音乐，两边不混
    var localMode by remember { mutableStateOf("download") }
    var pendingMode by remember { mutableStateOf("download") }
    fun scanLocal(mode: String) {
        val list = mutableListOf<Song>()
        runCatching {
            val uri = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val sdk29 = android.os.Build.VERSION.SDK_INT >= 29
            val proj = if (sdk29) arrayOf(android.provider.MediaStore.Audio.Media._ID,
                android.provider.MediaStore.Audio.Media.TITLE,
                android.provider.MediaStore.Audio.Media.ARTIST,
                android.provider.MediaStore.Audio.Media.DURATION,
                android.provider.MediaStore.Audio.Media.RELATIVE_PATH)
            else arrayOf(android.provider.MediaStore.Audio.Media._ID,
                android.provider.MediaStore.Audio.Media.TITLE,
                android.provider.MediaStore.Audio.Media.ARTIST,
                android.provider.MediaStore.Audio.Media.DURATION,
                android.provider.MediaStore.Audio.Media.DATA)
            val selection: String
            val args: Array<String>?
            if (sdk29) {
                selection = if (mode == "download")
                    android.provider.MediaStore.Audio.Media.RELATIVE_PATH + "=?"
                else android.provider.MediaStore.Audio.Media.IS_MUSIC + "!=0 AND (" +
                    android.provider.MediaStore.Audio.Media.RELATIVE_PATH + " IS NULL OR " +
                    android.provider.MediaStore.Audio.Media.RELATIVE_PATH + "!=?)"
                args = arrayOf("Music/Yingshiche/")
            } else {
                selection = android.provider.MediaStore.Audio.Media.IS_MUSIC + "!=0"
                args = null
            }
            context.contentResolver.query(uri, proj, selection, args,
                android.provider.MediaStore.Audio.Media.TITLE + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    if (!sdk29) {
                        val path = c.getString(4).orEmpty().replace('\\', '/')
                        val inDownloadDir = path.contains("/Music/Yingshiche/")
                        if ((mode == "download") != inDownloadDir) continue
                    }
                    val id = c.getLong(0)
                    list.add(Song(source = "local",
                        songmid = android.content.ContentUris.withAppendedId(uri, id).toString(),
                        name = c.getString(1) ?: "未知歌曲",
                        singer = c.getString(2) ?: "未知歌手",
                        intervalSec = ((c.getLong(3)) / 1000).toInt()))
                }
            }
            // Android 9 及以下写不进公共目录时下载落在应用外部目录，下载区一并扫到、按歌名去重
            if (mode == "download") {
                val seen = list.map { it.name.lowercase() }.toMutableSet()
                val fallbackDir = java.io.File(
                    context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "Yingshiche")
                fallbackDir.listFiles()?.filter {
                    it.isFile && it.extension.lowercase() in setOf("flac", "mp3", "m4a", "ogg", "wav", "aac")
                }?.sortedBy { it.name }?.forEach { f ->
                    val base = f.nameWithoutExtension
                    val title = base.substringAfter(" - ", base)
                    if (seen.add(title.lowercase())) {
                        list.add(Song(source = "local", songmid = f.absolutePath,
                            name = title,
                            singer = base.substringBefore(" - ", "未知歌手"),
                            intervalSec = 0))
                    }
                }
            }
        }
        localSongs = list
        localMsg = if (mode == "download")
            if (list.isEmpty()) "下载目录 Music/Yingshiche 还没有歌" else "影视车下载 ${list.size} 首 · Music/Yingshiche"
        else if (list.isEmpty()) "没扫到其他本地音乐" else "其他本地音乐 ${list.size} 首"
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanLocal(pendingMode) else localMsg = "没给音乐权限，读不了本地音乐"
    }
    fun requestScan(mode: String) {
        localMode = mode
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
            android.Manifest.permission.READ_MEDIA_AUDIO
        else android.Manifest.permission.READ_EXTERNAL_STORAGE
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, perm) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) scanLocal(mode)
        else { pendingMode = mode; permLauncher.launch(perm) }
    }
    // 进本地页默认打开下载专门目录；刚下完一首回来也自动刷新下载区
    LaunchedEffect(MusicState.downloadedNames) {
        if (localMode == "download") {
            val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
                android.Manifest.permission.READ_MEDIA_AUDIO
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, perm) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) scanLocal("download")
        }
    }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(CardBg).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("音源", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("已导入 ${MusicState.sources.size} 个", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(MusicState.sources.firstOrNull { it.id == MusicState.currentSourceId }?.let { "当前 · ${it.name}" } ?: "还没导入音源",
                    color = TextGray, fontSize = 13.sp, maxLines = 2)
                Spacer(Modifier.weight(1f))
                Text("去设置导入/切换", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { goTab(1) }.padding(vertical = 4.dp))
            }
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(CardBg).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("本地音乐", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(if (localMsg.isBlank()) "下载单独放 Music/Yingshiche，不跟其他本地混" else localMsg,
                    color = TextGray, fontSize = 13.sp, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("download" to "影视车下载", "other" to "其他本地").forEach { (mode, label) ->
                        Text(label,
                            color = if (localMode == mode) Color.White else TextGray,
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                .background(if (localMode == mode) Accent else Color.Transparent)
                                .clickable { requestScan(mode) }
                                .padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(if (localMode == "download") "读取下载目录" else "读取本地音乐",
                    color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { requestScan(localMode) }.padding(vertical = 4.dp))
            }
        }
        if (localSongs.isNotEmpty()) {
            Text(if (localMode == "download") "影视车下载" else "其他本地音乐",
                color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.clip(RoundedCornerShape(20.dp)).background(CardBg)) {
                localSongs.forEachIndexed { index, song ->
                    SongRow(song, playing = Player.current == song) { MusicState.playAt(context, localSongs, index) }
                }
            }
        } else if (localMsg.isNotBlank()) {
            Text(if (localMode == "download") "还没下载的歌，去榜单点收藏下边的下载按钮，下好就单独出现在这里"
                else "其他本地音乐没扫到，影视车下载的歌在「影视车下载」里",
                color = TextGray, fontSize = 14.sp)
        }
        Text("播放队列", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (Player.queue.isEmpty()) Text("暂无队列，先去推荐里点一首", color = TextGray, fontSize = 14.sp)
        else Column(Modifier.clip(RoundedCornerShape(20.dp)).background(CardBg)) {
            Player.queue.forEachIndexed { index, song ->
                SongRow(song, playing = Player.current == song) { MusicState.playAt(context, Player.queue, index) }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
@Composable
private fun SearchOnlyPane(context: Context, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchBar(context)
        PlatformRow(context)
        if (MusicState.songs.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                Text(if (MusicState.searching) "搜索中…" else "搜索歌曲、歌手、专辑或歌单…", color = TextGray, fontSize = 15.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(CardBg)) {
                itemsIndexed(MusicState.songs) { index, song ->
                    SongRow(song, playing = Player.current == song) { MusicState.playAt(context, MusicState.songs, index) }
                }
            }
        }
    }
}

@Composable
private fun SearchBar(context: Context) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(CardBg)
        .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = TextGray, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (MusicState.keyword.isEmpty()) Text("搜索歌曲、歌手、专辑或歌单...", color = TextGray, fontSize = 15.sp)
            BasicTextField(value = MusicState.keyword, onValueChange = { MusicState.keyword = it },
                singleLine = true, textStyle = TextStyle(color = TextMain, fontSize = 15.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { MusicState.search(context) }),
                modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp))
        }
        if (MusicState.searching) CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
        else if (MusicState.keyword.isNotBlank()) Text("搜索", color = Accent, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable { MusicState.search(context) }.padding(6.dp))
    }
}

@Composable
private fun PlatformRow(context: Context) {
    val colors = mapOf("kw" to Color(0xFFFFC400), "tx" to Color(0xFF31C27C), "wy" to Color(0xFFE60026),
        "kg" to Color(0xFF2CA2F9), "qs" to Color(0xFF00C2A8), "mg" to Color(0xFFE40077))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(CardBg)
        .horizontalScroll(rememberScrollState()).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((code, label) in Search.platforms) {
            val on = MusicState.platform == code
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (on) Accent else Color.Transparent)
                .clickable {
                    MusicState.platform = code; MusicState.viewMode = "home"; MusicState.loadChart(); MusicState.loadPlaylists()
                }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(colors[code] ?: Accent),
                    contentAlignment = Alignment.Center) {
                    Text(label.take(1), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(6.dp))
                Text(label, color = if (on) Color.White else TextGray, fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false)
            }
        }
    }
}

private fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..10 -> "上午好"
        in 11..13 -> "午安"
        in 14..18 -> "下午好"
        in 19..22 -> "晚上好"
        else -> "夜安"
    }
}

/** iOS 分段控件：灰底轨道，选中白块。 */
@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FieldBg)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((code, label) in options) {
            val on = selected == code
            Box(
                Modifier.weight(1f)
                    .then(if (on) Modifier.shadow(2.dp, RoundedCornerShape(8.dp)) else Modifier)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) Accent else Color.Transparent)
                    .clickable { onSelect(code) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, color = if (on) Color.White else TextGray,
                    fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun SearchPane(context: Context, modifier: Modifier, goTab: (Int) -> Unit) {
    val platName = Search.platforms.first { it.first == MusicState.platform }.second
    val kindLabel = Search.chartKinds.first { it.first == MusicState.chartKind }.second
    val listState = rememberLazyListState()
    // 跳歌单页：切 viewMode 后滚到歌单区（第3项），不然停在原滚动位置看起来像没跳
    fun goPlaylists() {
        MusicState.viewMode = "playlists"; MusicState.loadPlaylists()
        MusicState.scope.launch { runCatching { listState.animateScrollToItem(2) } }
    }
    // 歌单/歌手详情：返回先回歌单页，不跳出音乐
    BackHandler(enabled = MusicState.viewMode == "detail") { MusicState.viewMode = "playlists" }
    LaunchedEffect(MusicState.viewMode) {
        if (MusicState.viewMode == "detail") runCatching { listState.scrollToItem(0) }
    }
    LazyColumn(modifier, state = listState, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (MusicState.viewMode == "detail") {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        BigCover(MusicState.detailCover, Modifier.size(84.dp), 16.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(MusicState.detailTitle, color = TextMain, fontSize = 22.sp,
                                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (MusicState.searching) "加载中…"
                                else if (MusicState.songs.isEmpty()) "没拉到歌曲，换个歌单试试"
                                else "${MusicState.songs.size} 首",
                                color = TextGray, fontSize = 14.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("播放全部", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                                .clickable {
                                    if (MusicState.songs.isNotEmpty())
                                        MusicState.playAt(context, MusicState.songs, 0)
                                }
                                .padding(horizontal = 18.dp, vertical = 8.dp))
                        Text("返回歌单", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(CardBg)
                                .clickable { MusicState.viewMode = "playlists"; MusicState.loadPlaylists() }
                                .padding(horizontal = 18.dp, vertical = 8.dp))
                    }
                    if (MusicState.songs.isNotEmpty()) SongListCard(context, MusicState.songs)
                }
            }
        } else {
        // 为你推荐 · 榜单：大封面横滑卡
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("为你推荐 · $kindLabel", color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.clickable { MusicState.viewMode = "chart" })
                if (MusicState.chartSongs.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        Text(if (MusicState.chartLoading) "加载中…" else "暂无歌曲，点右上角换个平台试试",
                            color = TextGray, fontSize = 15.sp)
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(MusicState.chartSongs.take(15)) { index, song ->
                            Column(Modifier.width(168.dp).clickable {
                                MusicState.playAt(context, MusicState.chartSongs, index)
                            }) {
                                BigCover(song.img, Modifier.fillMaxWidth().aspectRatio(1f), 20.dp)
                                Spacer(Modifier.height(10.dp))
                                Text(song.name, color = if (Player.current == song) Accent else TextMain,
                                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.singer, color = TextGray, fontSize = 14.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        // 频道：彩色大卡
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("频道", color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                val covers = (MusicState.chartSongs.map { it.img } +
                    (MusicState.homePlaylists[MusicState.platform] ?: emptyList()).map { it.img }).filter { it.isNotBlank() }
                fun coverAt(i: Int) = covers.getOrNull(i) ?: ""
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ChannelCard("热歌榜", coverAt(0), Modifier.weight(1f)) {
                        MusicState.chartKind = "hot"; MusicState.viewMode = "chart"; MusicState.loadChart()
                    }
                    ChannelCard("新歌榜", coverAt(1), Modifier.weight(1f)) {
                        MusicState.chartKind = "new"; MusicState.viewMode = "chart"; MusicState.loadChart()
                    }
                    ChannelCard("飙升榜", coverAt(2), Modifier.weight(1f)) {
                        MusicState.chartKind = "rise"; MusicState.viewMode = "chart"; MusicState.loadChart()
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ChannelCard("歌单", coverAt(3), Modifier.weight(1f)) { goPlaylists() }
                    ChannelCard("歌手", coverAt(4), Modifier.weight(1f)) { MusicState.viewMode = "singers" }
                    ChannelCard("喜欢", coverAt(5), Modifier.weight(1f)) { goTab(2) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RadioEntryCard("广播电台", "新闻 · 音乐 · 交通直播", coverAt(6),
                        listOf(Color(0xFF8E3B3B), Color(0xFF3B6EA5)), Modifier.weight(1f)) {
                        MusicState.radioKind = "broadcast"; MusicState.loadRadio("broadcast"); goTab(5)
                    }
                    RadioEntryCard("DJ 电台", "电子 · 舞曲 · 夜店现场", coverAt(7),
                        listOf(Color(0xFF5555A8), Color(0xFFE94A56)), Modifier.weight(1f)) {
                        MusicState.radioKind = "dj"; MusicState.loadRadio("dj"); goTab(5)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RadioEntryCard("我的歌单", "网易云 · QQ · 酷狗 · 汽水扫码登录", coverAt(8),
                        listOf(Color(0xFF8E3B3B), Color(0xFF2E7D5B)), Modifier.weight(1f)) {
                        goTab(6)
                    }
                }
            }
        }
        when (MusicState.viewMode) {
            "singers" -> item { SingerSection(context) }
            "chart" -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        for ((kind, label) in Search.chartKinds) {
                            val on = MusicState.chartKind == kind
                            Text(label, color = if (on) Color.White else TextMain, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(if (on) Accent else CardBg)
                                    .clickable { MusicState.chartKind = kind; MusicState.loadChart() }
                                    .padding(horizontal = 16.dp, vertical = 8.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Text("刷新", color = Accent, fontSize = 14.sp,
                            modifier = Modifier.clickable { MusicState.loadChart(force = true) }.padding(8.dp))
                    }
                }
                item { SongListCard(context, MusicState.chartSongs.take(30)) }
            }
            "playlists" -> {
                val pls = MusicState.homePlaylists[MusicState.platform] ?: emptyList()
                if (pls.isNotEmpty()) {
                    item { PlaylistSection(context, "$platName · 甄选歌单", pls.take(12)) }
                    if (pls.size > 12) item { PlaylistGrid(context, "更多${platName}歌单", pls.drop(12)) }
                } else item {
                    Text("${platName}暂无歌单推荐，先听榜单吧", color = TextGray, fontSize = 15.sp)
                }
            }
            else -> {
                val homePls = MusicState.homePlaylists[MusicState.platform] ?: emptyList()
                if (homePls.isNotEmpty()) {
                    item { PlaylistSection(context, "$platName · 甄选歌单", homePls.take(12)) }
                    if (homePls.size > 12) item {
                        PlaylistGrid(context, "更多${platName}歌单", homePls.drop(12), onMore = { goPlaylists() })
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("新歌榜", color = TextMain, fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f).clickable {
                                    MusicState.chartKind = "new"; MusicState.viewMode = "chart"; MusicState.loadChart()
                                })
                            Text("播放全部", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(CardBg)
                                    .clickable {
                                        if (MusicState.chartSongs.isNotEmpty())
                                            MusicState.playAt(context, MusicState.chartSongs, 0)
                                        else MusicState.loadChart(force = true)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                        SongListCard(context, MusicState.chartSongs.take(10))
                    }
                }
                item { SingerSection(context) }
            }
        }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun RadioEntryCard(
    title: String, subtitle: String, img: String, colors: List<Color>,
    modifier: Modifier, click: () -> Unit,
) {
    Box(
        modifier.height(104.dp).shadow(10.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(colors))
            .clickable { click() },
    ) {
        if (img.isNotBlank()) {
            Box(Modifier.fillMaxSize()) { BigCover(img, Modifier.fillMaxSize(), 0.dp) }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                listOf(colors.first().copy(alpha = 0.88f), Color.Black.copy(alpha = 0.25f)))))
        }
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Radio, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Text("LIVE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                        .padding(horizontal = 8.dp, vertical = 3.dp))
            }
            Column {
                Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RadioPane(context: Context, modifier: Modifier) {
    val kind = MusicState.radioKind
    val stations = MusicState.radioStations[kind] ?: emptyList()
    var filter by remember(kind) { mutableStateOf("") }
    var region by remember(kind) { mutableStateOf("全部") }
    // 地区胶囊：按台数排，全国靠前、其他垫底，带数量一眼看清覆盖。
    val regions = remember(stations) {
        val counts = stations.groupingBy { it.region }.eachCount()
        listOf("全部" to stations.size) + counts.entries
            .sortedWith(compareBy<Map.Entry<String, Int>> {
                when (it.key) { "全国" -> 0; "其他" -> 2; else -> 1 }
            }.thenByDescending { it.value }.thenBy { it.key })
            .map { it.key to it.value }
    }
    val shown = remember(stations, filter, region) {
        val q = filter.trim()
        stations.filter { station ->
            (region == "全部" || station.region == region) &&
                (q.isEmpty() || station.name.contains(q, true) || station.tags.contains(q, true) ||
                    station.region.contains(q, true) || station.state.contains(q, true) ||
                    station.country.contains(q, true) || station.language.contains(q, true))
        }
    }
    LaunchedEffect(kind) { MusicState.loadRadio(kind) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 头图横幅：渐变 + 封面拼贴感 + 直播徽标
        Box(
            Modifier.fillMaxWidth().height(56.dp).shadow(8.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(
                    if (kind == "dj") listOf(Color(0xFF3B2E7A), Color(0xFFE94A56))
                    else listOf(Color(0xFF274B73), Color(0xFF8E3B3B)))),
        ) {
            stations.firstOrNull { it.cover.isNotBlank() }?.let {
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(84.dp)) {
                    BigCover(it.cover, Modifier.fillMaxSize(), 0.dp)
                }
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                    listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent))))
            }
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Radio, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("LIVE 直播", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                            .padding(horizontal = 8.dp, vertical = 2.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(if (kind == "dj") "DJ 电台" else "广播电台",
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text(
                        if (kind == "dj") "电子 · 舞曲 · 派对现场，点开就播"
                        else "全国广播 · 新闻音乐交通，点开就播",
                        color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // 两类点播切换
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(CardBg).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((k, label) in listOf("broadcast" to "广播电台", "dj" to "DJ 电台")) {
                val on = kind == k
                Text(label, color = if (on) Color.White else TextGray,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .background(if (on) Accent else Color.Transparent)
                        .clickable { MusicState.loadRadio(k) }
                        .padding(vertical = 7.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(FieldBg)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                if (filter.isEmpty()) Text("搜台名 / 风格 / 地区", color = TextGray, fontSize = 14.sp)
                BasicTextField(
                    value = filter, onValueChange = { filter = it },
                    singleLine = true,
                    textStyle = TextStyle(color = TextMain, fontSize = 14.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text("刷新", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(CardBg)
                    .clickable { MusicState.loadRadio(kind, force = true) }
                    .padding(horizontal = 14.dp, vertical = 8.dp))
        }
        if (stations.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((name, count) in regions) {
                    val on = region == name
                    Text("$name $count", color = if (on) Color.White else TextGray,
                        fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) Accent else CardBg)
                            .clickable { region = name }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        maxLines = 1)
                }
            }
        }
        when {
            MusicState.radioLoading && stations.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = Accent)
                    Text("正在找台…", color = TextGray, fontSize = 15.sp)
                }
            }
            shown.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center,
            ) {
                Text(MusicState.radioError ?: if (region != "全部") "$region 暂时没台，换个地区看看" else "没找到台，换个词或点刷新",
                    color = TextGray, fontSize = 15.sp)
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(CardBg),
            ) {
                itemsIndexed(shown) { index, station ->
                    RadioRow(station, playing = Player.current?.songmid == station.streamUrl &&
                        Player.current?.source == "radio") {
                        if (Player.current?.songmid == station.streamUrl &&
                            Player.current?.source == "radio") {
                            Player.toggle()
                        } else MusicState.playRadioAt(context, shown, index)
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioRow(station: RadioStation, playing: Boolean, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (playing) Color(0xFF6B3A44) else Color.Transparent)
            .clickable { click() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(
                    if (station.kind == "dj") listOf(Color(0xFF5555A8), Color(0xFFE94A56))
                    else listOf(Color(0xFF3B6EA5), Color(0xFF8E3B3B)))),
            contentAlignment = Alignment.Center,
        ) {
            if (station.cover.isNotBlank()) BigCover(station.cover, Modifier.fillMaxSize(), 0.dp)
            else Icon(Icons.Rounded.Radio, null, tint = Color.White, modifier = Modifier.size(28.dp))
            Text("LIVE", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                    .clip(RoundedCornerShape(50)).background(Accent)
                    .padding(horizontal = 5.dp, vertical = 2.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(station.name, color = if (playing) Accent else TextMain,
                fontSize = 16.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(station.region, station.tags, station.language,
                    station.codec, if (station.bitrate > 0) "${station.bitrate}k" else "")
                    .filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    .ifBlank { if (station.kind == "dj") "DJ 直播" else "广播直播" },
                color = TextGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (playing) Box(Modifier.width(36.dp)) {
            EqualizerBars(playing = Player.playing, bars = 6, heightDp = 18)
        }
        Box(
            Modifier.size(38.dp).shadow(6.dp, CircleShape).clip(CircleShape)
                .background(if (playing) Accent else Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (playing && Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing && Player.playing) "暂停" else "播放",
                tint = if (playing) Color.White else Accent,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun ChannelCard(label: String, img: String, modifier: Modifier, click: () -> Unit) {
    // 参考精品榜单卡：封面图打底、暗色遮罩、榜单名居中压图，下方再标名字，不用纯色底
    Column(modifier.clickable { click() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF5A5A60), Color(0xFF3C3C40)))),
            contentAlignment = Alignment.Center) {
            if (img.isNotBlank()) BigCover(img, Modifier.fillMaxSize(), 0.dp)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
            Text(label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SongListCard(context: Context, list: List<Song>) {
    if (list.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
            Text(if (MusicState.chartLoading) "加载中…" else "暂无歌曲，换个平台试试", color = TextGray, fontSize = 15.sp)
        }
        return
    }
    Column(Modifier.clip(RoundedCornerShape(20.dp)).background(CardBg)) {
        list.forEachIndexed { index, song ->
            SongRow(song, playing = Player.current == song, rank = index + 1) {
                MusicState.playAt(context, list, index)
            }
        }
    }
}

@Composable
private fun ChartCard(context: Context, platName: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$platName · 官方风向榜", color = TextMain, fontSize = 20.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("全部", color = TextMain, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                    .clickable { MusicState.viewMode = "chart" }.padding(horizontal = 14.dp, vertical = 6.dp))
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardBg)
            .clickable { MusicState.viewMode = "chart" }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Cover(MusicState.chartSongs.firstOrNull()?.img ?: "", 92.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$platName${Search.chartKinds.first { it.first == MusicState.chartKind }.second}",
                        color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    val cal = java.util.Calendar.getInstance()
                    Text("%04d-%02d-%02d".format(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH)+1, cal.get(java.util.Calendar.DAY_OF_MONTH)),
                        color = TextGray, fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(FieldBg).padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text("榜单规则：按${platName}热度排序，点开看完整榜单并连播",
                    color = TextGray, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SingerSection(context: Context) {
    val singers = MusicState.chartSongs.filter { it.singer.isNotBlank() }
        .distinctBy { it.singer }.take(8)
    if (singers.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("热门歌手", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(singers) { _, song ->
                Column(Modifier.width(84.dp).clickable {
                    MusicState.keyword = song.singer; MusicState.detailCover = song.img
                    MusicState.search(context, jumpToDetail = true)
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(76.dp).clip(CircleShape)) { Cover(song.img, 76.dp) }
                    Spacer(Modifier.height(6.dp))
                    Text(song.singer, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.name, color = TextGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PlaylistGrid(context: Context, title: String, playlists: List<Playlist>, onMore: (() -> Unit)? = null) {
    var expanded by remember(title) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).then(
                    if (onMore != null) Modifier.clickable { onMore() } else Modifier))
            // 首页传 onMore：点「更多」跳歌单页（此前只是原地展开，歌单不超过6个时点了没任何变化）；
            // 歌单页内不传：点「更多」原地展开全部，超过6个才显示按钮，不留死按钮
            if (onMore != null || playlists.size > 6) {
                Text(if (onMore == null && expanded) "收起" else "更多", color = TextMain, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                        .clickable { if (onMore != null) onMore() else expanded = !expanded }
                        .padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }
        (if (expanded) playlists else playlists.take(6)).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { pl -> PlaylistCard(context, pl, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PlaylistCard(context: Context, playlist: Playlist, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(CardBg)
        .clickable { MusicState.openPlaylist(context, playlist) }) {
        Box {
            BigCover(playlist.img, Modifier.fillMaxWidth().aspectRatio(1f), 0.dp)
            if (playlist.playCount > 0) Text("▶ " + fmtCount(playlist.playCount), color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 7.dp, vertical = 2.dp))
        }
        Text(playlist.name, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp).height(46.dp))
    }
}

private fun fmtCount(n: Long): String = if (n >= 10000) "%.1f万".format(n / 10000.0) else n.toString()


@Composable
private fun PlaylistSection(context: Context, title: String, playlists: List<Playlist>) {
    var expanded by remember(title) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).clickable { expanded = !expanded })
            Text(if (expanded) "收起" else "更多", color = TextMain, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 6.dp))
        }
        if (expanded) {
            playlists.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { pl -> PlaylistCard(context, pl, Modifier.weight(1f)) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(playlists) { _, playlist -> PlaylistCard(context, playlist, Modifier.width(168.dp)) }
            }
        }
    }
}

@Composable
private fun EqualizerBars(playing: Boolean, bars: Int = 40, heightDp: Int = 38) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(1100, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart,
        ),
        label = "eqPhase",
    )
    val energy by animateFloatAsState(if (playing) 1f else 0.08f, tween(450), label = "eqEnergy")
    Canvas(Modifier.fillMaxWidth().height(heightDp.dp)) {
        val gap = size.width / bars
        val barW = gap * 0.52f
        for (i in 0 until bars) {
            val seed = kotlin.math.sin(i * 12.9898f) * 43758.5453f
            val rnd = seed - kotlin.math.floor(seed)
            val wave = 0.5f + 0.5f * kotlin.math.sin(phase * (1.6f + rnd * 1.8f) + i * 0.85f)
            val wave2 = 0.5f + 0.5f * kotlin.math.sin(phase * 3.1f - i * 0.45f)
            val centerBoost = 1f - kotlin.math.abs(i - bars / 2f) / (bars / 2f) * 0.35f
            val h = (0.10f + 0.90f * wave * wave2 * centerBoost) * energy
            val barH = (size.height * h).coerceAtLeast(3f)
            val x = i * gap + (gap - barW) / 2f
            drawRoundRect(
                color = Color.White.copy(alpha = 0.35f + 0.65f * h),
                topLeft = androidx.compose.ui.geometry.Offset(x, (size.height - barH) / 2f),
                size = androidx.compose.ui.geometry.Size(barW, barH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
private fun VipBadge() {
    Text(
        "VIP", color = Color(0xFF3A2A00), fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(5.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFFD76A), Color(0xFFF0A92E))))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
private fun SongRow(song: Song, playing: Boolean, rank: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rank > 0) {
            Text(
                rank.toString(),
                color = if (rank <= 3) Accent else TextGray,
                fontSize = 16.sp,
                fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.width(28.dp),
            )
        }
        Cover(song.img, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.name, color = if (playing) Accent else TextMain,
                fontSize = 16.sp,
                fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOf(song.singer, song.albumName).filter { it.isNotBlank() }
                        .joinToString(" · "),
                    color = TextGray, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (song.isVip) { Spacer(Modifier.width(6.dp)); VipBadge() }
            }
        }
        if (playing) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Accent,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        val ctx = LocalContext.current
        val fav = MusicState.isFav(song)
        // 右侧一列：收藏在上、下载在收藏下边（哥哥定的位置）；本地/电台不给下载留空位对齐
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Favorite, "喜欢", tint = if (fav) Color(0xFFE53935) else Color(0xFFD8D5E3),
                modifier = Modifier.size(20.dp).clickable { MusicState.toggleFav(ctx, song) }.padding(2.dp))
            Spacer(Modifier.height(2.dp))
            if (song.source == "local" || song.source == "radio") {
                Spacer(Modifier.size(20.dp))
            } else {
                val dlPct = MusicState.downloading[MusicState.downloadKey(song)]
                val downloaded = MusicState.isDownloaded(song)
                Box(
                    Modifier.size(20.dp).clickable { MusicState.downloadSong(ctx, song) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (dlPct != null) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                    } else {
                        Icon(
                            if (downloaded) Icons.Rounded.Check else Icons.Rounded.Download,
                            if (downloaded) "已下载，点按重新下载" else "下载",
                            tint = if (downloaded) Color(0xFF66BB6A) else Color(0xFFD8D5E3),
                            modifier = Modifier.size(20.dp).padding(2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(song.intervalText, color = TextGray, fontSize = 12.sp)
    }
}

private object CoverCache {
    val map = mutableMapOf<String, ImageBitmap?>()
}

@Composable
private fun Cover(url: String, size: Dp) {
    var bmp by remember(url) { mutableStateOf(CoverCache.map[url]) }
    LaunchedEffect(url) {
        if (url.isNotBlank() && !CoverCache.map.containsKey(url)) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    var bytes = Http.get(url, timeoutMs = 10000).body
                    val asText = bytes.decodeToString().trim()
                    if (asText.startsWith("http")) bytes = Http.get(asText, timeoutMs = 10000).body
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            CoverCache.map[url] = loaded
            bmp = loaded
        }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF5A5A60), Color(0xFF3C3C40)))),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(b, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Rounded.MusicNote, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(size / 2))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = TextGray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp))
}

@Composable
private fun SourcesPane(context: Context, modifier: Modifier) {
    // 进音源管理就自动建 Yingshiche/music_sources（与 py 文件夹分开）
    LaunchedEffect(Unit) { runCatching { Store.externalMusicDir() } }
    var paste by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var section by remember { mutableStateOf("sources") }
    // 文件导入：从手机文件里选 .js 音源，读全文导入，不怕粘贴截断
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()
            if (!text.isNullOrBlank()) MusicState.importScript(context, text, "文件导入") {}
            else MusicState.status = "文件读不到内容，换个 .js 文件试试"
        }
    }
    // 批量文件导入：系统文件选择器里一次勾选多个 .js 音源
    val batchFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) MusicState.importFiles(context, uris)
    }
    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 当前状态卡（按参考图分组卡样式）
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg)
            .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("音源", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("LX ${MusicState.sources.size} 个已导入 · 自动换源开", color = TextGray, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("音质", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("自动最高 · 失败降级", color = TextGray, fontSize = 12.sp)
                }
            }
            Text("脚本存在应用私有目录，只在本机运行。点音源设为当前，解析失败自动换下一个。",
                color = TextGray, fontSize = 12.sp)
        }
        // 分组菜单（按参考图）：点开哪组看哪组，音源再多不往下顶
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg)) {
            for ((key, title, sub) in listOf(
                Triple("play", "播放与歌词", "音质、歌词滚动、后台播放与波形进度"),
                Triple("sources", "音源管理", "LX 音源启用、排序与导入"),
            )) {
                Row(Modifier.fillMaxWidth().clickable { section = if (section == key) "" else key }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(sub, color = TextGray, fontSize = 12.sp)
                    }
                    Text(if (section == key) "⌄" else "›", color = TextGray, fontSize = 20.sp)
                }
                if (key == "play") Box(Modifier.fillMaxWidth().padding(start = 18.dp)
                    .height(0.5.dp).background(DividerColor))
            }
        }
        if (section == "sources") {
        Column(Modifier.heightIn(max = 264.dp).verticalScroll(rememberScrollState())
            .clip(RoundedCornerShape(20.dp)).background(CardBg)) {
            if (MusicState.sources.isEmpty()) {
                Text(
                    "还没有音源，先导入一个。", color = TextMain, fontSize = 15.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
            MusicState.sources.forEachIndexed { index, source ->
                val current = source.id == MusicState.currentSourceId
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { if (!current) MusicState.selectSource(context, source.id) }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            source.name,
                            color = if (current) Accent else TextMain,
                            fontSize = 16.sp,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOf(source.version, source.author,
                                if (source.platforms.isNotEmpty()) "支持 " + source.platforms.joinToString("/")
                                else "")
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            color = TextGray, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (current) {
                        Text("当前", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                                .padding(horizontal = 10.dp, vertical = 3.dp))
                        Spacer(Modifier.width(2.dp))
                    }
                    IconButton(onClick = { MusicState.deleteSource(context, source.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "删除", tint = TextGray)
                    }
                }
                if (index < MusicState.sources.lastIndex) {
                    Box(
                        Modifier.fillMaxWidth().padding(start = 16.dp)
                            .height(0.5.dp).background(DividerColor)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        SectionTitle("导入音源")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { fileLauncher.launch(arrayOf("*/*")) },
                enabled = !MusicState.importingSources,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
            ) { Text("单个导入", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            Button(
                onClick = { batchFileLauncher.launch(arrayOf("*/*")) },
                enabled = !MusicState.importingSources,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
            ) {
                Text(
                    if (MusicState.importingSources) "导入中…" else "批量导入（多选）",
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Button(
            onClick = { MusicState.refreshFolderSources(context) },
            enabled = !MusicState.importingSources,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
        ) {
            Text(
                if (MusicState.importingSources) "导入中…" else "刷新导入（Yingshiche/music_sources）",
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            "批量导入可一次多选 .js 音源；也可把 .js 放进自动创建的 Yingshiche/music_sources 文件夹（与 py 站源文件夹分开），点刷新导入自动导入。重复自动跳过，坏文件不影响其他；已有当前音源不会被换掉，文件夹里删文件不影响已导入音源。",
            color = TextGray, fontSize = 12.sp,
        )
        OutlinedTextField(
            value = url, onValueChange = { url = it },
            label = { Text("音源链接（https://…/xxx.js）") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = lightFieldColors(),
        )
        Button(
            onClick = { MusicState.importFromUrl(context, url) { url = "" } },
            enabled = !MusicState.importingSources,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
        ) { Text("从链接导入", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        OutlinedTextField(
            value = paste, onValueChange = { paste = it },
            label = { Text("粘贴音源 JS 全文") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
            shape = RoundedCornerShape(12.dp),
            colors = lightFieldColors(),
        )
        Button(
            onClick = { MusicState.importScript(context, paste, "粘贴导入") { paste = "" } },
            enabled = !MusicState.importingSources,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
        ) { Text("粘贴导入", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
        if (section == "play") {
        SectionTitle("播放音质")
        Segmented(
            listOf("auto" to "自动", "128k" to "128k", "320k" to "320k", "flac" to "无损"),
            MusicState.quality,
        ) { MusicState.setQuality(context, it) }
        Spacer(Modifier.height(6.dp))
        SectionTitle("播放设置")
        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(CardBg)) {
            SettingSwitch("无损音质优先", "优先解析 FLAC 无损，失败自动降级", MusicState.losslessFirst) {
                MusicState.losslessFirst = it; Store.setBool(context, "lossless_first", it)
                if (it) MusicState.setQuality(context, "flac")
            }
            SettingSwitch("后台播放", "切后台/熄屏继续播放，通知栏可控制", MusicState.backgroundPlay) {
                MusicState.backgroundPlay = it; Store.setBool(context, "background_play", it)
                if (it) {
                    if (Player.current != null) MusicPlaybackService.startOrRefresh(context)
                } else {
                    MusicPlaybackService.stop(context)
                }
            }
            SettingSwitch("自动下一首", "播完自动切下一首", MusicState.autoNext) {
                MusicState.autoNext = it; Store.setBool(context, "auto_next", it)
            }
            SettingSwitch("歌词滚动", "沉浸播放页歌词随进度滚动高亮", MusicState.lyricScroll) {
                MusicState.lyricScroll = it; Store.setBool(context, "lyric_scroll", it)
            }
            SettingSwitch("波形进度", "沉浸播放页显示波形进度条", MusicState.showWave) {
                MusicState.showWave = it; Store.setBool(context, "show_wave", it)
            }
        }
        }
        // 底部留白：宿主悬浮导航栏高度，避免输入框/按钮被遮挡
        Spacer(Modifier.height(96.dp))
    }
}

@Composable
private fun lightFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedContainerColor = CardBg,
    unfocusedContainerColor = CardBg,
    focusedBorderColor = Accent,
    unfocusedBorderColor = DividerColor,
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextGray,
    cursorColor = Accent,
)

@Composable
private fun PlayerBar(context: Context) {
    val current = Player.current ?: return
    LaunchedEffect(Player.playing, Player.preparing) {
        while (Player.playing || Player.preparing) {
            Player.refreshPosition()
            delay(500)
        }
    }
    // 视频式粉色悬浮播放栏：圆封面 + 歌名/歌手 + 播放/下一首
    Row(
        Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(Color(0xFF5A5A60), Color(0xFF48484E))))
            .clickable { MusicState.showPlayer = true }
            .padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val coverAngle = remember { Animatable(0f) }
        LaunchedEffect(Player.playing) {
            if (Player.playing) {
                while (true) {
                    coverAngle.animateTo(coverAngle.value + 360f, tween(12000, easing = LinearEasing))
                }
            }
        }
        Box(Modifier.size(52.dp).clip(CircleShape).graphicsLayer { rotationZ = coverAngle.value % 360f }) { Cover(current.img, 52.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(current.name, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current.singer, color = Accent, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (current.isVip) { Spacer(Modifier.width(6.dp)); VipBadge() }
            }
        }
        Box(Modifier.width(54.dp)) { EqualizerBars(playing = Player.playing, bars = 12, heightDp = 26) }
        Spacer(Modifier.width(10.dp))
        if (Player.preparing || MusicState.resolving) {
            CircularProgressIndicator(Modifier.size(26.dp), color = Accent, strokeWidth = 2.dp)
        } else {
            Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (Player.playing) "暂停" else "播放", tint = TextMain,
                modifier = Modifier.size(34.dp).clickable { Player.toggle() }.padding(2.dp))
        }
        Spacer(Modifier.width(18.dp))
        Icon(Icons.Rounded.SkipNext, contentDescription = "下一首", tint = TextMain,
            modifier = Modifier.size(32.dp).clickable { MusicState.playRelative(context, 1) }.padding(2.dp))
    }
}

private fun fmtTime(ms: Int): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

internal fun stripLrc(lrc: String): String = lrc.lines()
    .map { it.replace(Regex("""\[\d{1,2}:\d{2}(\.\d+)?]"""), "").trim() }
    .filter { it.isNotEmpty() && !it.startsWith("[") }
    .joinToString("\n")


@Composable
private fun SettingSwitch(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontSize = 16.sp)
            Text(desc, color = TextGray, fontSize = 12.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Accent),
        )
    }
}

private data class LrcLine(val timeMs: Int, val text: String)

private fun parseLrc(lrc: String): List<LrcLine> {
    val re = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")
    val out = mutableListOf<LrcLine>()
    for (line in lrc.lines()) {
        val ms = re.findAll(line).toList()
        if (ms.isEmpty()) continue
        val text = line.replace(re, "").trim()
        if (text.isEmpty()) continue
        for (m in ms) {
            val frac = (m.groupValues[3] + "000").take(3).toIntOrNull() ?: 0
            out.add(LrcLine((m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()) * 1000 + frac, text))
        }
    }
    return out.sortedBy { it.timeMs }
}

/** 播放页（按视频）：米白底、歌曲/歌词胶囊切换、大封面、当前歌词行、收藏/歌手/队列、粗进度条、红色大圆播放钮；歌词页居中滚动高亮；队列底部抽屉。 */
@Composable
private fun ImmersivePlayer(context: Context) {
    val current = Player.current ?: return
    LaunchedEffect(Player.playing, Player.preparing) {
        while (Player.playing || Player.preparing) { Player.refreshPosition(); delay(300) }
    }
    var lyricMode by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    // 手机返回键回音乐主页（先关队列抽屉），不再跳回软件主页
    BackHandler {
        when {
            showQueue -> showQueue = false
            showQuality || showTimer || showSpeed -> { showQuality = false; showTimer = false; showSpeed = false }
            else -> MusicState.showPlayer = false
        }
    }
    val lines = remember(MusicState.lyric) { parseLrc(MusicState.lyric) }
    // 歌词校准：每首歌单独记偏移，正数=高亮延后（歌词比唱的快时调大）
    val lrcKey = "lrc_off_${current.source}_${current.songmid}"
    var lrcOffsetMs by remember(lrcKey) { mutableStateOf(Store.int(context, lrcKey, 0)) }
    val curIdx = if (lines.isEmpty()) -1
        else lines.indexOfLast { it.timeMs <= Player.positionMs - lrcOffsetMs }
    val coverScale by animateFloatAsState(
        targetValue = if (Player.playing) 1f else 0.93f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 220f), label = "coverScale",
    )
    Box(Modifier.fillMaxSize().background(Color(0xFF2A2A2E))) {
        // 全屏同图雾化打底保同色，上半截清晰封面渐隐融入
        BigCover(current.img, Modifier.fillMaxSize().blur(64.dp), 0.dp)
        BigCover(current.img, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter), 0.dp)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.30f),
            0.38f to Color.Transparent,
            0.55f to Color.Black.copy(alpha = 0.22f),
            0.72f to Color.Black.copy(alpha = 0.50f),
            1f to Color.Black.copy(alpha = 0.72f))))
        Column(
            Modifier.fillMaxSize().statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶栏：歌曲/歌词切换 + 音质（返回走手机返回键，顶栏不放返回钮）
            Box(Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Rounded.ArrowBack, "返回", tint = Color.White,
                    modifier = Modifier.align(Alignment.CenterStart).size(28.dp)
                        .clickable { MusicState.showPlayer = false }.padding(2.dp))
                Row(Modifier.align(Alignment.Center).shadow(4.dp, RoundedCornerShape(50))
                    .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f)).padding(4.dp)) {
                    for ((mode, label) in listOf(false to "歌曲", true to "歌词")) {
                        val on = lyricMode == mode
                        Text(label, color = if (on) Color.White else TextGray, fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(if (on) Accent else Color.Transparent)
                                .clickable { lyricMode = mode }
                                .padding(horizontal = 26.dp, vertical = 9.dp))
                    }
                }
                Text("自动音质",
                    color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(50))
                        .background(FieldBg).padding(horizontal = 10.dp, vertical = 4.dp))
            }
            MusicState.status?.let {
                Text(it, color = Accent, fontSize = 13.sp, maxLines = 2,
                    modifier = Modifier.padding(top = 4.dp))
            }
            AnimatedContent(
                targetState = lyricMode,
                transitionSpec = {
                    (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { if (targetState) it / 4 else -it / 4 })
                        .togetherWith(fadeOut(tween(200)))
                },
                label = "songLyric",
                modifier = Modifier.weight(1f).fillMaxWidth()
                    // 左右滑动切换歌曲/歌词页：只认横向拖动（横向过阈值才切换），
                    // 纵向歌词滚动与点按歌词行 seek 不受影响；波浪进度条在此区域下方，拖动互不干扰
                    .pointerInput(lyricMode) {
                        var totalDragX = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDragX = 0f },
                            onDragEnd = {
                                if (totalDragX < -120f) lyricMode = true
                                else if (totalDragX > 120f) lyricMode = false
                            },
                            onDragCancel = { totalDragX = 0f },
                        ) { change, dragAmount ->
                            totalDragX += dragAmount
                            if (kotlin.math.abs(totalDragX) > 24f) change.consume()
                        }
                    },
            ) { mode ->
                if (!mode) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.Start) {
                        Spacer(Modifier.weight(1f))
                        Text(current.name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(current.singer, color = Color.White.copy(alpha = 0.65f), fontSize = 15.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (current.isVip) VipBadge()
                            val platName = if (current.source == "radio") "电台直播" else Search.platforms.firstOrNull { it.first == current.source }?.second ?: ""
                            if (platName.isNotBlank()) Text(platName, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FieldBg)
                                    .padding(horizontal = 8.dp, vertical = 3.dp))
                            if (current.albumName.isNotBlank()) Text(current.albumName, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FieldBg)
                                    .padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        // 当前歌词行大字 + 下一行，不固定高度避免裁切跳动
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopStart) {
                            if (lines.isEmpty()) {
                                Text(if (current.source == "radio") "● LIVE 直播中 · 上一台 / 下一台切台" else if (MusicState.lyric.isBlank()) "暂无歌词" else "点上方「歌词」查看",
                                    color = Color.White.copy(alpha = 0.65f), fontSize = 15.sp)
                            } else {
                                Column(horizontalAlignment = Alignment.Start) {
                                    AnimatedContent(
                                        targetState = curIdx,
                                        transitionSpec = {
                                            (fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 2 })
                                                .togetherWith(fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 })
                                        },
                                        label = "curLyric",
                                    ) { idx ->
                                        Text(lines.getOrNull(idx)?.text ?: lines.first().text,
                                            color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                                            lineHeight = 30.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(lines.getOrNull(curIdx + 1)?.text ?: "",
                                        color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                } else {
                    // 歌词页：居中滚动，当前行放大加粗
                    if (lines.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(if (MusicState.lyric.isBlank()) "暂无歌词" else stripLrc(MusicState.lyric),
                                color = Color.White.copy(alpha = 0.65f), fontSize = 16.sp, lineHeight = 28.sp,
                                modifier = Modifier.verticalScroll(rememberScrollState()))
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("歌词校准", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                            Spacer(Modifier.width(10.dp))
                            Text("快一点", color = Color.White, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .clickable {
                                        lrcOffsetMs -= 500
                                        Store.setInt(context, lrcKey, lrcOffsetMs)
                                    }.padding(horizontal = 10.dp, vertical = 4.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (lrcOffsetMs == 0) "0.0s"
                                else String.format("%+.1fs", lrcOffsetMs / 1000f),
                                color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("慢一点", color = Color.White, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .clickable {
                                        lrcOffsetMs += 500
                                        Store.setInt(context, lrcKey, lrcOffsetMs)
                                    }.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                        // 普通滚动列 + 按行高算像素位置平滑滚到居中，不用 LazyColumn 的 animateScrollToItem（真机不滚/抖）
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                            val scrollState = rememberScrollState()
                            val density = androidx.compose.ui.platform.LocalDensity.current
                            val viewportDp = maxHeight
                            LaunchedEffect(curIdx, MusicState.lyricScroll) {
                                if (MusicState.lyricScroll && curIdx >= 0) {
                                    // 每行 56dp + 间距 6dp，顶部留白 260dp
                                    val targetDp = 260 + curIdx * 62 + 28 - viewportDp.value / 2
                                    val targetPx = with(density) { targetDp.dp.roundToPx() }.coerceAtLeast(0)
                                    scrollState.animateScrollTo(targetPx, tween(600))
                                }
                            }
                            Column(
                                Modifier.fillMaxSize().verticalScroll(scrollState),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Spacer(Modifier.height(260.dp))
                                lines.forEachIndexed { i, line ->
                                    val on = i == curIdx
                                    val alpha by animateFloatAsState(if (on) 1f else 0.45f, tween(300), label = "lrcAlpha")
                                    val fs by animateFloatAsState(if (on) 21f else 17f, tween(350), label = "lrcSize")
                                    Box(
                                        Modifier.fillMaxWidth().height(56.dp)
                                            .clickable { Player.seekTo(line.timeMs) }
                                            .padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(line.text,
                                            color = Color.White.copy(alpha = alpha),
                                            fontSize = fs.sp,
                                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                            lineHeight = 28.sp,
                                            maxLines = 2,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                    }
                                }
                                Spacer(Modifier.height(260.dp))
                            }
                        }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            // 波浪线进度（点按/拖动 seek），已播白色实线、未播半透明
            val frac = if (Player.durationMs > 0)
                (Player.positionMs.toFloat() / Player.durationMs).coerceIn(0f, 1f) else 0f
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(28.dp)
                    .pointerInput(Player.durationMs) {
                        detectTapGestures { offset ->
                            if (Player.durationMs > 0)
                                Player.seekTo((offset.x / size.width * Player.durationMs).toInt())
                        }
                    }
                    .pointerInput(Player.durationMs) {
                        detectHorizontalDragGestures { change, _ ->
                            if (Player.durationMs > 0)
                                Player.seekTo((change.position.x / size.width * Player.durationMs).toInt()
                                    .coerceIn(0, Player.durationMs))
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val midY = size.height / 2f
                    val amp = size.height / 3.2f
                    val path = androidx.compose.ui.graphics.Path()
                    var x = 0f
                    while (x <= size.width) {
                        val y = midY + amp * kotlin.math.sin(x / size.width * 14f * Math.PI.toFloat())
                        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                        x += 4f
                    }
                    drawPath(path, Color.White.copy(alpha = 0.4f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
                    clipRect(right = size.width * frac) {
                        drawPath(path, Color.White,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.5f))
                    }
                    drawCircle(Color.White, radius = 9f,
                        center = androidx.compose.ui.geometry.Offset(size.width * frac, midY))
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (current.source == "radio") {
                    Text("● LIVE", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 4.dp))
                    Spacer(Modifier.weight(1f))
                    Text("直播电台 · 已听 " + fmtTime(Player.positionMs),
                        color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                } else {
                    Text(fmtTime(Player.positionMs), color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp,
                        modifier = Modifier.weight(1f))
                    Text("-15s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                            .clickable { Player.seekBy(-15_000) }.padding(horizontal = 8.dp, vertical = 4.dp))
                    val cachePct = if (Player.durationMs > 0)
                        (Player.bufferedMs * 100 / Player.durationMs).coerceIn(0, 100) else 0
                    Text("缓存$cachePct%", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 4.dp))
                    Text("+15s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                            .clickable { Player.seekBy(15_000) }.padding(horizontal = 8.dp, vertical = 4.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(fmtTime(Player.durationMs), color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            // 柱状频谱：播放时跟着节奏跳动，暂停时落平
            EqualizerBars(playing = Player.playing)
            Spacer(Modifier.height(6.dp))
            // 控制行：顺序/单曲、上一首、红色大圆、下一首、队列数
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.width(56.dp).clickable { MusicState.repeatOne = !MusicState.repeatOne }
                    .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (MusicState.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "播放模式", tint = if (MusicState.repeatOne) Accent else TextMain,
                        modifier = Modifier.size(26.dp))
                    Text(if (MusicState.repeatOne) "单曲" else "顺序",
                        color = if (MusicState.repeatOne) Accent else TextGray, fontSize = 12.sp)
                }
                Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White,
                    modifier = Modifier.size(40.dp).clickable { MusicState.playRelative(context, -1) }.padding(2.dp))
                Box(Modifier.size(78.dp)
                    .clickable(enabled = !Player.preparing && !MusicState.resolving) { Player.toggle() },
                    contentAlignment = Alignment.Center) {
                    if (Player.preparing || MusicState.resolving) {
                        CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
                    } else {
                        Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (Player.playing) "暂停" else "播放",
                            tint = Color.White, modifier = Modifier.size(56.dp))
                    }
                }
                Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White,
                    modifier = Modifier.size(40.dp).clickable { MusicState.playRelative(context, 1) }.padding(2.dp))
                Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.QueueMusic, "节目单", tint = Color.White,
                        modifier = Modifier.size(28.dp).clickable { showQueue = true }.padding(2.dp))
                    if (Player.queue.isNotEmpty()) {
                        Text(Player.queue.size.toString(), color = Color.White, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape)
                                .background(Color(0xFF12C48B)).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            // 底部半透明胶囊：收藏 / 歌手 / 音质 / 定时 / 切源
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.20f)).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                val fav = MusicState.isFav(current)
                PlayerAction(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "收藏",
                    if (fav) Accent else Color.White) { MusicState.toggleFav(context, current) }
                if (current.source == "radio") {
                    PlayerAction(Icons.Rounded.SkipPrevious, "上一台", Color.White) {
                        MusicState.playRelative(context, -1)
                    }
                    PlayerAction(Icons.Rounded.Radio, "电台", Accent) {
                        MusicState.pendingTab = 5; MusicState.showPlayer = false
                    }
                    PlayerAction(Icons.Rounded.SkipNext, "下一台", Color.White) {
                        MusicState.playRelative(context, 1)
                    }
                } else {
                PlayerAction(Icons.Rounded.Person, "歌手", Color.White) {
                    MusicState.keyword = current.singer.substringBefore('/').trim()
                    MusicState.platform = current.source
                    MusicState.pendingTab = 4
                    MusicState.search(context)
                    MusicState.showPlayer = false
                }
                PlayerAction(Icons.Rounded.HighQuality, "音质", Color.White) { showQuality = true }
                PlayerAction(Icons.Rounded.Timer, if (MusicState.sleepMinutes > 0) "定时${MusicState.sleepMinutes}分" else "定时", Color.White) { showTimer = true }
                PlayerAction(Icons.Rounded.Speed, "倍速${if (Player.speed == 1f) "" else Player.speed.toString().removeSuffix(".0") + "x"}", Color.White) { showSpeed = true }
                PlayerAction(Icons.Rounded.SwapHoriz, "切源", Color.White) {
                    val list = MusicState.sources
                    if (list.size > 1) {
                        val idx = list.indexOfFirst { it.id == MusicState.currentSourceId }
                        MusicState.selectSource(context, list[(idx + 1) % list.size].id)
                        MusicState.playAt(context, Player.queue, Player.queueIndex)
                    } else MusicState.status = "只有一个音源，先在设置里多导入几个"
                }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        if (showQuality || showTimer || showSpeed) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                .clickable { showQuality = false; showTimer = false; showSpeed = false }) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(CardBg)
                    .clickable(enabled = false) {}
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(when {
                        showQuality -> "选择音质（选完按新音质重播当前歌）"
                        showSpeed -> "播放倍速"
                        else -> "定时关闭"
                    },
                        color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    if (showQuality) {
                        for ((q, label) in listOf("auto" to "自动（最高优先）", "flac" to "无损 FLAC", "320k" to "320k", "128k" to "128k")) {
                            val on = MusicState.quality == q
                            Text((if (on) "● " else "○ ") + label, color = if (on) Accent else Color.White,
                                fontSize = 16.sp,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Accent.copy(alpha = 0.18f) else Color.Transparent)
                                    .clickable { MusicState.setQuality(context, q); showQuality = false; MusicState.replayCurrent(context) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp))
                        }
                    } else if (showSpeed) {
                        for (speed in listOf(0.75f, 1f, 1.25f, 1.5f, 2f)) {
                            val on = Player.speed == speed
                            Text((if (on) "● " else "○ ") + speed.toString().removeSuffix(".0") + "x",
                                color = if (on) Accent else Color.White, fontSize = 16.sp,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Accent.copy(alpha = 0.18f) else Color.Transparent)
                                    .clickable { Player.setSpeed(speed); showSpeed = false }
                                    .padding(horizontal = 14.dp, vertical = 12.dp))
                        }
                    } else {
                        for (m in listOf(15, 30, 45, 60, 90, 0)) {
                            val on = MusicState.sleepMinutes == m
                            Text((if (on) "● " else "○ ") + if (m == 0) "关闭定时" else "${m}分钟后停止",
                                color = if (on) Accent else Color.White, fontSize = 16.sp,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Accent.copy(alpha = 0.18f) else Color.Transparent)
                                    .clickable { MusicState.setSleepTimer(m); showTimer = false }
                                    .padding(horizontal = 14.dp, vertical = 12.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
        // 播放队列底部抽屉
        if (showQueue) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                .clickable { showQueue = false }) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(CardBg)
                    .clickable(enabled = false) {}
                    .padding(horizontal = 20.dp, vertical = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (current.source == "radio") "电台节目单 ${Player.queue.size} 台" else "节目单 ${Player.queue.size} 首", color = Color.White, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("✕", color = Color.White.copy(alpha = 0.65f), fontSize = 18.sp,
                            modifier = Modifier.clickable { showQueue = false }.padding(6.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(Player.queue) { index, song ->
                            val on = Player.current == song
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(if (on) Accent.copy(alpha = 0.25f) else Color.Transparent)
                                .clickable { MusicState.playAt(context, Player.queue, index) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Cover(song.img, 46.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(song.name, color = if (on) Accent else TextMain, fontSize = 15.sp,
                                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(song.singer, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false))
                                        if (song.isVip) { Spacer(Modifier.width(6.dp)); VipBadge() }
                                    }
                                }
                                if (on) Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    null, tint = Accent, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, click: () -> Unit,
) {
    Column(Modifier.width(52.dp).clickable { click() }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(5.dp))
        Text(label, color = TextGray, fontSize = 13.sp, maxLines = 1, softWrap = false)
    }
}

/** 大封面（任意尺寸填充，圆角可调）。 */
@Composable
private fun BigCover(url: String, modifier: Modifier, corner: Dp) {
    var bmp by remember(url) { mutableStateOf(CoverCache.map[url]) }
    LaunchedEffect(url) {
        if (url.isNotBlank() && !CoverCache.map.containsKey(url)) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    var bytes = Http.get(url, timeoutMs = 10000).body
                    val asText = bytes.decodeToString().trim()
                    if (asText.startsWith("http")) bytes = Http.get(asText, timeoutMs = 10000).body
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            CoverCache.map[url] = loaded
            bmp = loaded
        }
    }
    Box(modifier.clip(RoundedCornerShape(corner))
        .background(Brush.linearGradient(listOf(Color(0xFF5A5A60), Color(0xFF3C3C40)))),
        contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(b, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Rounded.MusicNote, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(64.dp))
        }
    }
}
