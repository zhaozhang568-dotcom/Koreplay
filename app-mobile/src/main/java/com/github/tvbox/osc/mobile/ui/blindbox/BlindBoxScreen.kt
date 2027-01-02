package com.github.tvbox.osc.mobile.ui.blindbox

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.music.MusicState
import com.github.tvbox.osc.mobile.ui.music.Player
import com.github.tvbox.osc.mobile.ui.music.Search
import com.github.tvbox.osc.mobile.ui.music.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

private const val DAILY_LIMIT = 5
private val Bg = Color(0xFF101014)
private val CardBg = Color(0xFF1C1C24)
private val Accent = Color(0xFFFF4D6D)
private val Accent2 = Color(0xFFFFB347)
private val TextMain = Color.White
private val TextSub = Color(0xFFB8B8C4)

private data class Mood(val label: String, val keys: List<String>)
private val Moods = listOf(
    Mood("全部", emptyList()),
    Mood("热血", listOf("动作", "战争", "冒险", "武侠")),
    Mood("治愈", listOf("剧情", "家庭", "喜剧", "生活")),
    Mood("心跳", listOf("爱情", "悬疑", "惊悚", "恐怖")),
    Mood("烧脑", listOf("悬疑", "科幻", "犯罪", "推理")),
    Mood("轻松", listOf("喜剧", "动画", "家庭")),
)

private fun remainingToday(context: Context): Int {
    val prefs = context.getSharedPreferences("blind_box", Context.MODE_PRIVATE)
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    if (prefs.getString("date", "") != today) {
        prefs.edit().putString("date", today).putInt("used", 0).apply()
        return DAILY_LIMIT
    }
    return (DAILY_LIMIT - prefs.getInt("used", 0)).coerceAtLeast(0)
}

private fun consumeToday(context: Context): Int {
    val prefs = context.getSharedPreferences("blind_box", Context.MODE_PRIVATE)
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val used = if (prefs.getString("date", "") == today) prefs.getInt("used", 0) else 0
    prefs.edit().putString("date", today).putInt("used", used + 1).apply()
    return (DAILY_LIMIT - used - 1).coerceAtLeast(0)
}

/**
 * 盲盒双页：第一页盲盒电影（海报墙漂移、加速随机停一部进详情），
 * 第二页盲盒音乐（专辑封面墙、随机开歌、左右滑/点击切换）。
 * 入口默认收在底栏「更多」里；每日开启次数有限，顶部小卡显示今日剩余。
 */
@Composable
internal fun BlindBoxScreen(
    homeState: HomeUiState,
    bottomPadding: Dp,
    onOpenDetail: (VodItem) -> Unit,
    onEnsureSections: () -> Unit,
) {
    val context = LocalContext.current
    var page by remember { mutableIntStateOf(0) }
    var remaining by remember { mutableIntStateOf(remainingToday(context)) }
    var mood by remember { mutableStateOf(Moods.first()) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { onEnsureSections(); MusicState.ensureLoaded(context) }

    val moviePool = remember(homeState, mood) {
        val all = (homeState.recommend + homeState.items +
            homeState.sections.values.flatMap { it.items })
            .filter { it.pic.isNotBlank() && !it.isCategoryEntry && it.action.isNullOrBlank() }
            .distinctBy { it.sourceKey + "|" + it.id }
        if (mood.keys.isEmpty()) all
        else all.filter { item -> mood.keys.any { k -> item.type.contains(k) || item.name.contains(k) || item.note.contains(k) } }
            .ifEmpty { all }
    }

    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var songsLoading by remember { mutableStateOf(false) }
    LaunchedEffect(page) {
        if (page == 1 && songs.isEmpty() && !songsLoading) {
            songsLoading = true
            songs = runCatching {
                withContext(Dispatchers.IO) { Search.chart(MusicState.platform, MusicState.chartKind) }
            }.getOrDefault(emptyList()).filter { it.img.isNotBlank() }
                .ifEmpty { MusicState.chartSongs.filter { it.img.isNotBlank() } }
                .ifEmpty { MusicState.favorites.filter { it.img.isNotBlank() } }
            songsLoading = false
            if (songs.isEmpty()) status = "音乐榜单没拉到，先去音乐页听一首再回来开盲盒"
        }
    }

    var spinning by remember { mutableStateOf(false) }
    var highlight by remember { mutableStateOf<VodItem?>(null) }
    var revealed by remember { mutableStateOf<VodItem?>(null) }
    val scope = rememberCoroutineScope()

    fun openMovie() {
        if (spinning) return
        if (remaining <= 0) { status = "今日盲盒开完啦，明天再来开启未知"; return }
        if (moviePool.isEmpty()) { status = "海报墙还没内容，等首页加载完再开"; return }
        remaining = consumeToday(context)
        spinning = true; revealed = null; status = null
        scope.launch {
            val shuffled = moviePool.shuffled()
            var interval = 240L
            var i = 0
            // 加速滚动：间隔从慢到快，最后一停就是开出的那部
            while (interval > 45L) {
                highlight = shuffled[i % shuffled.size]; i++
                delay(interval)
                interval = (interval * 0.82).toLong().coerceAtLeast(45L)
            }
            repeat(10) {
                highlight = shuffled[i % shuffled.size]; i++
                delay(45L)
            }
            val picked = shuffled[Random.nextInt(shuffled.size)]
            highlight = picked; revealed = picked; spinning = false
            delay(1100L)
            onOpenDetail(picked)
        }
    }

    var musicIndex by remember { mutableIntStateOf(-1) }
    fun openMusic(random: Boolean = true) {
        if (songs.isEmpty()) { status = "音乐盲盒还没装好歌，稍等一下"; return }
        if (random) {
            if (remaining <= 0) { status = "今日盲盒开完啦，明天再来开启未知"; return }
            remaining = consumeToday(context)
            musicIndex = Random.nextInt(songs.size)
        }
        status = null
        MusicState.playAt(context, songs, musicIndex.coerceIn(songs.indices))
    }
    fun switchMusic(delta: Int) {
        if (songs.isEmpty()) return
        musicIndex = Math.floorMod((if (musicIndex < 0) 0 else musicIndex) + delta, songs.size)
        MusicState.playAt(context, songs, musicIndex)
    }

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = bottomPadding),
    ) {
        // 顶部小盲盒卡片
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Brush.horizontalGradient(listOf(Accent, Accent2)))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CardGiftcard, null, tint = Color.White, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("开启未知", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                Text("今日剩余 $remaining 次 · 心情选影，随机开歌", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
            }
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.25f)).padding(3.dp),
            ) {
                listOf("电影", "音乐").forEachIndexed { index, label ->
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (page == index) Color.White else Color.Transparent)
                            .clickable { page = index }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(label, color = if (page == index) Accent else Color.White,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(320)) { dir * it / 3 } + fadeIn(tween(320))) togetherWith
                    (slideOutHorizontally(tween(320)) { -dir * it / 3 } + fadeOut(tween(320)))
            },
            label = "blindBoxPage",
            modifier = Modifier.weight(1f),
        ) { current ->
            if (current == 0) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Moods.forEach { m ->
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(if (mood == m) Accent else CardBg)
                                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                                    .clickable { mood = m }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(m.label, color = TextMain, fontSize = 13.sp,
                                    fontWeight = if (mood == m) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                            .background(CardBg)
                            .pointerInput(Unit) {
                                var total = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { total = 0f },
                                    onHorizontalDrag = { _, drag -> total += drag },
                                    onDragEnd = { if (total < -80f) page = 1 },
                                )
                            },
                    ) {
                        PosterWall(moviePool.map { it.pic }, square = false)
                        val shown = revealed ?: highlight
                        if (shown != null) {
                            Column(
                                Modifier.align(Alignment.Center).width(190.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(2.dp, if (revealed != null) Accent2 else Accent, RoundedCornerShape(20.dp))
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AsyncImage(shown.pic, null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(120.dp).height(168.dp).clip(RoundedCornerShape(14.dp)))
                                Spacer(Modifier.height(8.dp))
                                Text(shown.name, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (revealed != null) "开出来啦，马上进详情" else "命运转动中…",
                                    color = TextSub, fontSize = 12.sp,
                                )
                            }
                        } else if (moviePool.isEmpty()) {
                            Text("海报墙加载中…", color = TextSub, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = ::openMovie,
                        enabled = !spinning && remaining > 0,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(Icons.Rounded.Movie, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (spinning) "转动中…" else "开盲盒电影", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                            .background(CardBg)
                            .pointerInput(songs.size) {
                                var total = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { total = 0f },
                                    onHorizontalDrag = { _, drag -> total += drag },
                                    onDragEnd = {
                                        when {
                                            total < -80f -> switchMusic(1)
                                            total > 80f -> switchMusic(-1)
                                        }
                                    },
                                )
                            },
                    ) {
                        PosterWall(songs.map { it.img }, square = true)
                        val current = Player.current
                        if (current != null && musicIndex >= 0) {
                            Column(
                                Modifier.align(Alignment.Center).width(210.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(2.dp, Accent, RoundedCornerShape(20.dp))
                                    .clickable { openMusic(random = true) }
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AsyncImage(current.img, null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(140.dp).clip(RoundedCornerShape(14.dp)))
                                Spacer(Modifier.height(8.dp))
                                Text(current.name, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(current.singer, color = TextSub, fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("左右滑切歌 · 点封面再开一首", color = TextSub, fontSize = 11.sp)
                            }
                        } else if (songsLoading) {
                            Text("专辑墙加载中…", color = TextSub, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { switchMusic(-1) }, enabled = songs.isNotEmpty(),
                            shape = CircleShape, modifier = Modifier.size(54.dp),
                        ) { Icon(Icons.Rounded.SkipPrevious, "上一首") }
                        Button(
                            onClick = { if (musicIndex < 0) openMusic() else Player.toggle() },
                            enabled = songs.isNotEmpty() && remaining > 0 || musicIndex >= 0,
                            modifier = Modifier.weight(1f).height(54.dp),
                            shape = RoundedCornerShape(50),
                        ) {
                            Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    musicIndex < 0 -> "开盲盒音乐"
                                    Player.playing -> "暂停"
                                    else -> "继续播放"
                                },
                                fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            )
                        }
                        Button(
                            onClick = { switchMusic(1) }, enabled = songs.isNotEmpty(),
                            shape = CircleShape, modifier = Modifier.size(54.dp),
                        ) { Icon(Icons.Rounded.SkipNext, "下一首") }
                    }
                    if (musicIndex < 0) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.MusicNote, null, tint = TextSub, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("随机开一首，左右滑或点封面切换", color = TextSub, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        status?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Accent2, fontSize = 13.sp)
        }
    }
}

/** 海报墙：三列 3D 倾斜、无限向上漂移，图片循环复用不重拉。 */
@Composable
private fun PosterWall(images: List<String>, square: Boolean) {
    if (images.isEmpty()) return
    val transition = rememberInfiniteTransition(label = "posterWall")
    val drift by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Restart),
        label = "drift",
    )
    val tileH = if (square) 118 else 168
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            rotationX = 7f; rotationY = -6f; cameraDistance = 14f * density
            scaleX = 1.12f; scaleY = 1.12f
        },
    ) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { col ->
                val colImages = images.filterIndexed { i, _ -> i % 3 == col }.ifEmpty { images }
                val cyclePx = with(LocalDensity.current) { ((tileH + 10) * colImages.size).dp.toPx() }
                val offsetY = -(((drift * cyclePx) + col * 150f) % cyclePx)
                Column(
                    Modifier.weight(1f)
                        .offset { IntOffset(0, offsetY.roundToInt()) },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 两轮拼接保证漂移无缝
                    repeat(2) {
                        colImages.forEach { url ->
                            AsyncImage(
                                url, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(tileH.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.06f)),
                            )
                        }
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Bg.copy(alpha = 0.55f), Color.Transparent, Bg.copy(alpha = 0.65f)),
                ),
            ),
        )
    }
}
