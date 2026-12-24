package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 插件级状态：Tab 切走不丢，进程退出清空（音源文件持久化在私有目录）。 */
internal object MusicState {
    // 懒初始化：静态初始化不碰 Dispatchers.Main，避免首触 clinit 失败把类标记 erroneous
    val scope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    var sources by mutableStateOf<List<LxSourceFile>>(emptyList())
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
    var recPlaylists by mutableStateOf<List<Playlist>>(emptyList())
    var hqPlaylists by mutableStateOf<List<Playlist>>(emptyList())
    var playlistsLoaded by mutableStateOf(false)
    var status by mutableStateOf<String?>(null)
    var lyric by mutableStateOf("")
    var showLyric by mutableStateOf(false)
    var resolving by mutableStateOf(false)
    var showPlayer by mutableStateOf(false)
    var losslessFirst by mutableStateOf(true)
    var autoNext by mutableStateOf(true)
    var showWave by mutableStateOf(true)
    var lyricScroll by mutableStateOf(true)
    var backgroundPlay by mutableStateOf(true)

    private var consecutiveFailures = 0
    private var playToken = 0
    private var runtime: LxRuntime? = null
    private var runtimeSourceId: String? = null
    private var loaded = false

    fun ensureLoaded(context: Context) {
        runCatching { Player.init(context) }
        // 回调每次都绑（用 applicationContext 防旧 Activity 失效），不依赖 loadFromStore 成功：
        // 此前只在 loadFromStore 末尾绑一次，初始化任一步抛错就永远没有自动下一首。
        val appCtx = context.applicationContext
        Player.onNext = { if (autoNext) playRelative(appCtx, 1) }
        Player.onError = { status = it }
        Player.onPlaybackFailed = { msg ->
            status = msg
            if (autoNext) skipAfterFailure(appCtx)
        }
        // 后台播放：前台服务保活+通知/锁屏控制，开关关时不启动
        MusicPlaybackService.onToggle = { Player.toggle() }
        MusicPlaybackService.onNext = { playRelative(appCtx, 1) }
        MusicPlaybackService.onPrevious = { playRelative(appCtx, -1) }
        MusicPlaybackService.onStopMusic = { Player.stop() }
        Player.onStateChanged = {
            if (backgroundPlay && Player.current != null) {
                MusicPlaybackService.startOrRefresh(appCtx)
            }
        }
        if (loaded) return
        loaded = true
        runCatching { loadFromStore(context) }.onFailure { status = "初始化失败：${it.message}" }
    }

    private fun loadFromStore(context: Context) {
        sources = Store.load(context)
        currentSourceId = Store.currentId(context)?.takeIf { id -> sources.any { it.id == id } }
            ?: sources.firstOrNull()?.id
        quality = Store.quality(context)
        losslessFirst = Store.bool(context, "lossless_first", true)
        autoNext = Store.bool(context, "auto_next", true)
        showWave = Store.bool(context, "show_wave", true)
        lyricScroll = Store.bool(context, "lyric_scroll", true)
        backgroundPlay = Store.bool(context, "background_play", true)
    }

    private fun runtimeFor(context: Context): LxRuntime {
        val id = currentSourceId ?: throw IllegalStateException("还没导入音源，先到「设置」页导入音源")
        if (runtime != null && runtimeSourceId == id) return runtime!!
        runtime?.close()
        val script = Store.script(context, id) ?: throw IllegalStateException("音源文件丢了，重新导入")
        val rt = LxRuntime(context, script)
        rt.start()
        runtime = rt
        runtimeSourceId = id
        return rt
    }

    fun search(context: Context) {
        val kw = keyword.trim()
        if (kw.isEmpty() || searching) return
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
        if (playlistsLoaded) return
        playlistsLoaded = true
        scope.launch {
            try {
                recPlaylists = withContext(Dispatchers.IO) { Search.playlists("rec") }
                hqPlaylists = withContext(Dispatchers.IO) { Search.playlists("hq") }
            } catch (e: Exception) {
                // 推荐区拉不到就隐藏，不打扰
            }
        }
    }

    fun openPlaylist(context: Context, playlist: Playlist) {
        if (searching) return
        searching = true
        status = "加载歌单：${playlist.name}"
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Search.playlistTracks(playlist.id) }
                songs = result
                platform = "wy"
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
        if (Player.queue.isEmpty() || currentSourceId == null) return
        consecutiveFailures++
        if (consecutiveFailures >= Player.queue.size) {
            status = "歌单连续解析/播放失败，已停止自动播放"
            return
        }
        status = "这首放不了，自动跳下一首…"
        playRelative(context, 1)
    }

    private fun playSong(context: Context, song: Song) {
        val token = ++playToken
        resolving = true
        status = "解析中：${song.name}"
        lyric = ""
        scope.launch {
            try {
                val rt = runtimeFor(context)
                val platforms = rt.awaitInited()
                if (platforms.isNotEmpty() && song.source !in platforms) {
                    status = "当前音源不支持${Search.platforms.firstOrNull { it.first == song.source }?.second ?: song.source}，试着解析…"
                }
                // 选中音质失败时逐级降
                val ladder = (if (losslessFirst) listOf("flac", quality, "320k", "128k") else listOf(quality, "320k", "128k")).distinct()
                var lastError: Exception? = null
                var url: String? = null
                for (q in ladder) {
                    try {
                        url = rt.musicUrl(song, q)
                        break
                    } catch (e: Exception) {
                        lastError = e
                    }
                }
                if (url.isNullOrBlank()) throw lastError ?: IllegalStateException("音源没返回链接")
                if (token != playToken) return@launch // 已切到别的歌，丢弃过期解析结果
                status = null
                consecutiveFailures = 0
                Player.play(song, url)
                launch {
                    lyric = withContext(Dispatchers.IO) { Search.lyric(song) }
                }
            } catch (e: Exception) {
                if (token == playToken) {
                    status = "解析失败：${e.message}"
                    // 此前解析失败就停住（插件版一首就停的主因），现在自动跳下一首
                    if (autoNext) skipAfterFailure(context)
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
            }
        }
    }

    fun importFromUrl(context: Context, url: String, done: () -> Unit) {
        val u = url.trim()
        if (!u.startsWith("http")) {
            status = "填 http/https 开头的音源链接"
            return
        }
        status = "下载音源中…"
        scope.launch {
            try {
                val script = withContext(Dispatchers.IO) {
                    val r = Http.get(u, timeoutMs = 30000)
                    if (r.status !in 200..299) throw IllegalStateException("下载失败 HTTP ${r.status}")
                    r.text
                }
                importScript(context, script, u, done)
            } catch (e: Exception) {
                status = "下载失败：${e.message}"
            }
        }
    }

    fun selectSource(context: Context, id: String) {
        if (currentSourceId != id) {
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

// 界面按参考 ZØRA（Apple Music 风）复刻：浅灰底、白卡片、红粉强调、大标题、iOS 分组列表、白色悬浮播放栏。
private val Accent = Color(0xFFFA2D48)
private val PageBg = Color(0xFFF3F3F6)
private val CardBg = Color.White
private val FieldBg = Color(0xFFE9E9EC)
private val TextMain = Color(0xFF1C1C1E)
private val TextGray = Color(0xFF8E8E93)
private val DividerColor = Color(0xFFE5E5EA)

@Composable
internal fun MusicScreen(bottomPadding: Dp) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MusicState.ensureLoaded(context) }
    var tab by remember { mutableStateOf(0) } // 0 搜索 1 音源设置

    Box(Modifier.fillMaxSize().background(PageBg)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomPadding + 84.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(greeting(), color = TextGray, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (tab == 0) "音乐" else "音乐设置",
                        color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        MusicState.sources.firstOrNull { it.id == MusicState.currentSourceId }
                            ?.let { "当前音源 · ${it.name}" } ?: "还没导入音源",
                        color = TextGray, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (tab == 1) Accent else FieldBg)
                        .clickable { tab = if (tab == 0) 1 else 0 }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text(
                        if (tab == 0) "设置" else "返回",
                        color = if (tab == 1) Color.White else Accent,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
            MusicState.status?.let {
                Text(it, color = Accent, fontSize = 13.sp)
            }
            if (tab == 0) SearchPane(context, Modifier.weight(1f))
            else SourcesPane(context, Modifier.weight(1f))
            PlayerBar(context)
        }
        if (MusicState.showPlayer) ImmersivePlayer(context)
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
                    .background(if (on) Color.White else Color.Transparent)
                    .clickable { onSelect(code) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, color = if (on) TextMain else TextGray,
                    fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun SearchPane(context: Context, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 搜索栏：浅灰胶囊
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FieldBg)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = TextGray,
                modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f)) {
                if (MusicState.keyword.isEmpty()) {
                    Text("搜歌曲、歌手、专辑都可以", color = TextGray, fontSize = 15.sp)
                }
                BasicTextField(
                    value = MusicState.keyword,
                    onValueChange = { MusicState.keyword = it },
                    singleLine = true,
                    textStyle = TextStyle(color = TextMain, fontSize = 15.sp),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { MusicState.search(context) }),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
                )
            }
            if (MusicState.searching) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
            } else if (MusicState.keyword.isNotBlank()) {
                Text(
                    "搜索", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { MusicState.search(context) }
                        .padding(horizontal = 4.dp, vertical = 11.dp),
                )
            }
        }
        Segmented(Search.platforms, MusicState.platform) { code ->
            MusicState.platform = code
            if (MusicState.keyword.isNotBlank() && MusicState.songs.isNotEmpty()) {
                MusicState.search(context)
            } else {
                MusicState.loadChart()
            }
        }
        LaunchedEffect(Unit) { MusicState.loadChart() }
        if (MusicState.songs.isEmpty() && !MusicState.searching) {
            LaunchedEffect(Unit) { MusicState.loadPlaylists() }
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    // 分类卡片区：三榜单切换
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val cards = listOf(
                            Triple("hot", "热歌榜", listOf(Color(0xFFFF6482), Accent)),
                            Triple("new", "新歌榜", listOf(Color(0xFF64D2FF), Color(0xFF0A84FF))),
                            Triple("rise", "飙升榜", listOf(Color(0xFFFF9F0A), Color(0xFFFF375F))),
                        )
                        for ((kind, label, colors) in cards) {
                            val on = MusicState.chartKind == kind
                            Box(
                                Modifier.weight(1f).height(72.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(colors))
                                    .clickable {
                                        MusicState.chartKind = kind
                                        MusicState.loadChart()
                                    }
                                    .padding(12.dp),
                            ) {
                                Column(Modifier.align(Alignment.BottomStart)) {
                                    Text(label, color = Color.White, fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold)
                                    Text(
                                        Search.platforms.first { it.first == MusicState.platform }.second +
                                            if (on) " · 当前" else "",
                                        color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Search.platforms.first { it.first == MusicState.platform }.second +
                                Search.chartKinds.first { it.first == MusicState.chartKind }.second,
                            color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (MusicState.chartLoading) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
                        } else {
                            Text("刷新", color = Accent, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { MusicState.loadChart(force = true) }
                                    .padding(4.dp))
                        }
                    }
                }
                if (MusicState.chartSongs.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            Text(
                                if (MusicState.chartLoading) "榜单加载中…" else "今天去哪首歌里旅行",
                                color = TextGray, fontSize = 15.sp,
                            )
                        }
                    }
                } else {
                    item {
                        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(CardBg)) {
                            MusicState.chartSongs.take(30).forEachIndexed { index, song ->
                                SongRow(song, playing = Player.current == song, rank = index + 1) {
                                    MusicState.playAt(context, MusicState.chartSongs, index)
                                }
                                if (index < minOf(30, MusicState.chartSongs.size) - 1) {
                                    Box(Modifier.fillMaxWidth().padding(start = 108.dp)
                                        .height(0.5.dp).background(DividerColor))
                                }
                            }
                        }
                    }
                }
                if (MusicState.recPlaylists.isNotEmpty()) {
                    item { PlaylistSection(context, "为你推荐", MusicState.recPlaylists) }
                }
                if (MusicState.hqPlaylists.isNotEmpty()) {
                    item { PlaylistSection(context, "精品榜单", MusicState.hqPlaylists) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(CardBg),
            ) {
                itemsIndexed(MusicState.songs) { index, song ->
                    SongRow(song, playing = Player.current == song) {
                        MusicState.playAt(context, MusicState.songs, index)
                    }
                    if (index < MusicState.songs.lastIndex) {
                        Box(
                            Modifier.fillMaxWidth().padding(start = 80.dp)
                                .height(0.5.dp).background(DividerColor)
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun PlaylistSection(context: Context, title: String, playlists: List<Playlist>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(playlists) { _, playlist ->
                Column(
                    Modifier.width(128.dp).clickable { MusicState.openPlaylist(context, playlist) },
                ) {
                    Cover(playlist.img, 128.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(playlist.name, color = TextMain, fontSize = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    if (playlist.playCount > 0) {
                        Text(
                            "播放 " + if (playlist.playCount >= 10000)
                                "%.1f万".format(playlist.playCount / 10000.0)
                            else playlist.playCount.toString(),
                            color = TextGray, fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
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
            Text(
                listOf(song.singer, song.albumName).filter { it.isNotBlank() }
                    .joinToString(" · "),
                color = TextGray, fontSize = 13.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (playing) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Accent,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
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
                    val bytes = Http.get(url, timeoutMs = 10000).body
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            CoverCache.map[url] = loaded
            bmp = loaded
        }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(8.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFFF6482), Accent))),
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
    var paste by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionTitle("播放音质")
        Segmented(
            listOf("128k" to "128k", "320k" to "320k", "flac" to "无损"),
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
        Spacer(Modifier.height(6.dp))
        SectionTitle("音源启用、排序与导入")
        Text(
            "壳内音乐不内置音源，把你自己的 LX 音源脚本粘贴进来或填链接下载。脚本存在应用私有目录，只在本机运行。",
            color = TextGray, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(CardBg)) {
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
                        Text("当前", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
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
        SectionTitle("在线导入")
        OutlinedTextField(
            value = url, onValueChange = { url = it },
            label = { Text("音源链接（https://…/xxx.js）") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = lightFieldColors(),
        )
        Button(
            onClick = { MusicState.importFromUrl(context, url) { url = "" } },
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
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
        ) { Text("粘贴导入", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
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
    Column(
        Modifier.fillMaxWidth().clickable { MusicState.showPlayer = true }
            .shadow(12.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp)).background(CardBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(current.img, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(current.name, color = TextMain, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(current.singer, color = TextGray, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { MusicState.playRelative(context, -1) }) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一首", tint = TextMain,
                    modifier = Modifier.size(28.dp))
            }
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Accent)
                    .clickable(enabled = !Player.preparing && !MusicState.resolving) { Player.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (Player.preparing || MusicState.resolving) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(
                        if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (Player.playing) "暂停" else "播放",
                        tint = Color.White, modifier = Modifier.size(28.dp),
                    )
                }
            }
            IconButton(onClick = { MusicState.playRelative(context, 1) }) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "下一首", tint = TextMain,
                    modifier = Modifier.size(28.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fmtTime(Player.positionMs), color = TextGray, fontSize = 12.sp)
            Slider(
                value = if (Player.durationMs > 0)
                    Player.positionMs.toFloat() / Player.durationMs else 0f,
                onValueChange = { frac ->
                    if (Player.durationMs > 0) Player.seekTo((frac * Player.durationMs).toInt())
                },
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = Accent, activeTrackColor = Accent,
                    inactiveTrackColor = FieldBg,
                ),
            )
            Text(fmtTime(Player.durationMs), color = TextGray, fontSize = 12.sp)
            TextButton(
                onClick = { MusicState.showLyric = !MusicState.showLyric },
                enabled = MusicState.lyric.isNotBlank(),
            ) {
                Text(
                    if (MusicState.lyric.isBlank()) "无歌词" else "歌词",
                    color = if (MusicState.lyric.isBlank()) TextGray else Accent,
                )
            }
        }
        if (MusicState.showLyric && MusicState.lyric.isNotBlank()) {
            Text(
                stripLrc(MusicState.lyric),
                color = TextMain, fontSize = 14.sp, lineHeight = 22.sp,
                modifier = Modifier.heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }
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

/** 沉浸式播放页（QQ音乐风）：深色渐变、大封面、滚动歌词、波形进度。 */
@Composable
private fun ImmersivePlayer(context: Context) {
    val current = Player.current ?: return
    LaunchedEffect(Player.playing, Player.preparing) {
        while (Player.playing || Player.preparing) { Player.refreshPosition(); delay(300) }
    }
    val lines = remember(MusicState.lyric) { parseLrc(MusicState.lyric) }
    val curIdx = lines.indexOfLast { it.timeMs <= Player.positionMs }.coerceAtLeast(0)
    val scroll = rememberScrollState()
    LaunchedEffect(curIdx, MusicState.lyricScroll) {
        if (MusicState.lyricScroll && lines.isNotEmpty()) {
            scroll.animateScrollTo((curIdx * 34).coerceAtLeast(0))
        }
    }
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF2B2135), Color(0xFF14101C), Color(0xFF0B0B10))))
            .statusBarsPadding().padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("⌄", color = Color.White, fontSize = 28.sp,
                modifier = Modifier.clickable { MusicState.showPlayer = false }.padding(8.dp))
            Spacer(Modifier.weight(1f))
            Text(if (MusicState.losslessFirst) "无损优先" else MusicState.quality,
                color = Color(0xFFFFD60A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp))
        }
        Spacer(Modifier.height(18.dp))
        Box(Modifier.shadow(24.dp, RoundedCornerShape(20.dp))) { Cover(current.img, 300.dp) }
        Spacer(Modifier.height(26.dp))
        Text(current.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Text(current.singer, color = Color.White.copy(alpha = 0.65f), fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            if (lines.isEmpty()) {
                Text(if (MusicState.lyric.isBlank()) "暂无歌词" else stripLrc(MusicState.lyric),
                    color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, lineHeight = 24.sp,
                    modifier = Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()))
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    lines.forEachIndexed { i, line ->
                        val on = i == curIdx
                        Text(line.text,
                            color = if (on) Color.White else Color.White.copy(alpha = 0.45f),
                            fontSize = if (on) 18.sp else 15.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (MusicState.showWave) {
            val frac = if (Player.durationMs > 0) Player.positionMs.toFloat() / Player.durationMs else 0f
            Canvas(Modifier.fillMaxWidth().height(44.dp).clickable { }) {
                val bars = 56
                val bw = size.width / bars
                for (i in 0 until bars) {
                    val h = (0.25f + 0.75f * abs(sin(i * 1.7f) * 0.6f + sin(i * 0.43f) * 0.4f)) * size.height
                    drawRoundRect(
                        color = if (i.toFloat() / bars <= frac) Accent else Color.White.copy(alpha = 0.25f),
                        topLeft = Offset(i * bw + bw * 0.25f, (size.height - h) / 2),
                        size = Size(bw * 0.5f, h),
                        cornerRadius = CornerRadius(bw * 0.25f, bw * 0.25f),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fmtTime(Player.positionMs), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            Slider(
                value = if (Player.durationMs > 0) Player.positionMs.toFloat() / Player.durationMs else 0f,
                onValueChange = { f -> if (Player.durationMs > 0) Player.seekTo((f * Player.durationMs).toInt()) },
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
            )
            Text(fmtTime(Player.durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            IconButton(onClick = { MusicState.playRelative(context, -1) }) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一首",
                    tint = Color.White, modifier = Modifier.size(38.dp))
            }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Accent)
                    .clickable(enabled = !Player.preparing && !MusicState.resolving) { Player.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (Player.preparing || MusicState.resolving) {
                    CircularProgressIndicator(Modifier.size(30.dp), color = Color.White, strokeWidth = 3.dp)
                } else {
                    Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (Player.playing) "暂停" else "播放",
                        tint = Color.White, modifier = Modifier.size(40.dp))
                }
            }
            IconButton(onClick = { MusicState.playRelative(context, 1) }) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "下一首",
                    tint = Color.White, modifier = Modifier.size(38.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
