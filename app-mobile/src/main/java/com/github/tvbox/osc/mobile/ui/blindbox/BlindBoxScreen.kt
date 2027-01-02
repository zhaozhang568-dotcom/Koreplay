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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.key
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
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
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

/**
* 心情分类：站源条目按类型/分类名/备注关键词感知，
* TMDB 条目按 genre id 感知并直接用 discover 按类型拉热门，
* 音乐按心情关键词搜歌。选了心情就只出该心情，匹配不到明确提示，绝不整池乱混。
*/
private data class Mood(
val label: String,
val keys: List<String>,
val movieGenres: List<Int>,
val tvGenres: List<Int>,
val musicQueries: List<String>,
)

private val Moods = listOf(
Mood("全部", emptyList(), emptyList(), emptyList(), emptyList()),
Mood(
"热血",
listOf("动作", "战争", "冒险", "武侠", "热血", "战斗", "竞技", "体育", "功夫", "枪战", "超级英雄"),
listOf(28, 12, 10752, 37), listOf(10759, 10768),
listOf("热血", "燃向", "摇滚 热血"),
),
Mood(
"治愈",
listOf("剧情", "家庭", "生活", "治愈", "温情", "亲情", "成长", "美食", "田园"),
listOf(18, 10751), listOf(18, 10751),
listOf("治愈", "温暖 治愈", "民谣 治愈"),
),
Mood(
"心跳",
listOf("爱情", "悬疑", "惊悚", "恐怖", "心跳", "恋爱", "甜宠", "灵异"),
listOf(10749, 53, 27, 9648), listOf(9648),
listOf("心动 情歌", "甜蜜 爱情", "浪漫 情歌"),
),
Mood(
"烧脑",
listOf("悬疑", "科幻", "犯罪", "推理", "烧脑", "谍战", "刑侦", "悬念"),
listOf(9648, 878, 80), listOf(9648, 10765, 80),
listOf("电子 烧脑", "悬疑 纯音乐", "科幻 电子"),
),
Mood(
"轻松",
listOf("喜剧", "动画", "家庭", "轻松", "搞笑", "综艺", "动漫", "少儿"),
listOf(35, 16, 10751), listOf(35, 16, 10762),
listOf("轻松 欢快", "搞笑 歌曲", "轻音乐 轻松"),
),
)

private val GenreNames = mapOf(
28 to "动作", 12 to "冒险", 16 to "动画", 35 to "喜剧", 80 to "犯罪",
99 to "纪录", 18 to "剧情", 10751 to "家庭", 14 to "奇幻", 36 to "历史",
27 to "恐怖", 10402 to "音乐", 9648 to "悬疑", 10749 to "爱情", 878 to "科幻",
53 to "惊悚", 10752 to "战争", 37 to "西部", 10759 to "动作冒险",
10762 to "少儿", 10765 to "科幻奇幻", 10768 to "战争政治", 10766 to "肥皂剧",
10763 to "新闻", 10764 to "真人秀", 10767 to "脱口秀",
)

/** 墙上一张卡：电影（站源条目或 TMDB 热门）与音乐共用渲染。 */
private data class WallCard(
val key: String,
val title: String,
val image: String,
val meta: String,
val rank: Int,
val vod: VodItem? = null,
val searchTitle: String? = null,
val songIndex: Int = -1,
)

private fun normalizeTitle(raw: String): String = raw
.replace(Regex("<[^>]*>"), "")
.lowercase()
.replace(Regex("[\\s·:：\\-—_《》「」『』\\[\\]()（）!！?？,.，。'’\"]"), "")

/** 海报地址只留能拉的：带 @Headers 的原始串也算有效，交给 rememberPicModel 解析。 */
private fun validPic(raw: String): Boolean {
val url = raw.trim().substringBefore('@')
return url.startsWith("http://") || url.startsWith("https://") ||
url.startsWith("//") || url.startsWith("data:image")
}

private fun remainingToday(context: Context): Int {
val prefs = context.getSharedPreferences("blind_box", Context.MODE_PRIVATE)
val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
if (prefs.getString("date", "")!= today) {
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

/** TMDB 热门池：全部走趋势+热门，心情走 discover 按类型拉；失败自动重试 3 次。 */
private suspend fun fetchTmdbCards(mood: Mood, homeByTitle: Map<String, VodItem>): List<WallCard> {
if (!TmdbApi.isConfigured) return emptyList()
repeat(3) { attempt ->
val items = runCatching {
val raw = mutableListOf<TmdbItem>()
if (mood.label == "全部") {
raw += TmdbApi.getTrending("all", "day", 1).results
raw += TmdbApi.getTrending("all", "week", 1).results
raw += TmdbApi.getPopularMovies(1).results
raw += TmdbApi.getPopularTv(1).results
} else {
raw += TmdbApi.discoverMovie(
mapOf("with_genres" to mood.movieGenres.joinToString("|")), 1,
).results
raw += TmdbApi.discoverTv(
mapOf("with_genres" to mood.tvGenres.joinToString("|")), 1,
).results
raw += TmdbApi.discoverMovie(
mapOf("with_genres" to mood.movieGenres.joinToString("|")), 2,
).results
}
raw
}.getOrDefault(emptyList())
val cards = items
.filter { it.displayTitle.isNotBlank() &&!it.posterPath.isNullOrBlank()}
.distinctBy { normalizeTitle(it.displayTitle)}
.mapIndexed { index, item ->
val title = item.displayTitle.trim()
val genres = item.genreIds.orEmpty().mapNotNull { GenreNames[it]}.take(2)
val year = item.date?.take(4)?.takeIf { it.all(Char::isDigit)}.orEmpty()
val rating = item.voteAverage?.takeIf { it > 0}
?.let { "★" + String.format(Locale.US, "%.1f", it)}.orEmpty()
val kind = when (item.mediaType) {
"tv" -> "剧集"
"movie" -> "电影"
else -> if (item.title!= null) "电影" else "剧集"
}
WallCard(
key = "tmdb|" + (item.mediaType?: kind) + "|" + item.id,
title = title,
image = TmdbApi.getImageUrl(item.posterPath, "w500"),
meta = listOf(kind, genres.joinToString("/"), year, rating)
.filter { it.isNotBlank()}.joinToString(" · "),
rank = index + 1,
// 首页有同名站源条目就直接进详情，没有才点开全站搜索
vod = homeByTitle[normalizeTitle(title)],
searchTitle = title,
)
}
.filter { validPic(it.image)}
if (cards.isNotEmpty()) return cards
if (attempt < 2) delay(1200L * (attempt + 1))
}
return emptyList()
}

/** 音乐池：全部扩榜单（多榜+多平台+收藏），心情按关键词搜；去重、过滤空封面、失败重试。 */
private fun fetchSongs(mood: Mood): List<Song> {
fun clean(list: List<Song>): List<Song> = list
.filter { it.name.isNotBlank() && validPic(it.img)}
.distinctBy { it.source + "|" + it.songmid}
.distinctBy { normalizeTitle(it.name) + "|" + normalizeTitle(it.singer)}
.distinctBy { it.img.substringBefore('?')}

repeat(3) { attempt ->
val out = mutableListOf<Song>()
if (mood.label == "全部") {
out += MusicState.chartSongs
out += MusicState.favorites
// 当前平台三榜先扩，不够再借其它平台热歌榜，池子太小不重复铺满
for (kind in listOf("hot", "new", "rise")) {
if (clean(out).size >= 36) break
out += runCatching { Search.chart(MusicState.platform, kind)}.getOrDefault(emptyList())
}
for (platform in listOf("kw", "wy", "tx", "kg")) {
if (clean(out).size >= 36) break
if (platform == MusicState.platform) continue
out += runCatching { Search.chart(platform, "hot")}.getOrDefault(emptyList())
}
if (clean(out).size < 12) {
out += runCatching { Search.search(MusicState.platform, "热歌")}.getOrDefault(emptyList())
out += runCatching { Search.search("kw", "热门歌曲")}.getOrDefault(emptyList())
}
} else {
for (query in mood.musicQueries) {
if (clean(out).size >= 24) break
out += runCatching { Search.search(MusicState.platform, query)}.getOrDefault(emptyList())
if (clean(out).size < 12) {
out += runCatching { Search.search("kw", query)}.getOrDefault(emptyList())
out += runCatching { Search.search("wy", query)}.getOrDefault(emptyList())
}
}
}
val cleaned = clean(out)
if (cleaned.isNotEmpty()) return cleaned
if (attempt < 2) Thread.sleep(1000L * (attempt + 1))
}
return emptyList()
}

/**
* 盲盒双页：第一页盲盒电影（TMDB 热门+首页推荐海报墙倾斜漂移、HOT 排名卡片、
* 点海报进详情/搜索、加速随机停一部），第二页盲盒音乐（热门封面墙同款卡片、
* 随机开歌、点封面切歌、上一首/下一首按钮切歌）。
* 切页只点顶部切换，墙面不做滑动切页/切歌，防误触。
* 入口在推荐页顶部（推荐/电影盲盒/音乐盲盒），底栏不再单独占入口；
* 每日开启次数有限，顶部小卡显示今日剩余。
*/
@Composable
internal fun BlindBoxScreen(
homeState: HomeUiState,
bottomPadding: Dp,
onOpenDetail: (VodItem) -> Unit,
onEnsureSections: () -> Unit,
onSearchTitle: (String) -> Unit = {},
embeddedPage: Int? = null,
) {
val context = LocalContext.current
var page by remember { mutableIntStateOf(embeddedPage ?: 0)}
// 嵌入推荐页时由顶部三切换驱动电影/音乐，只点切换不滑动
LaunchedEffect(embeddedPage) { if (embeddedPage != null) page = embeddedPage }
var remaining by remember { mutableIntStateOf(remainingToday(context))}
var mood by remember { mutableStateOf(Moods.first())}
var status by remember { mutableStateOf<String?>(null)}
var reloadTick by remember { mutableIntStateOf(0)}

LaunchedEffect(Unit) { onEnsureSections(); MusicState.ensureLoaded(context)}

// 首页池：推荐+当前列表+各分区（带分类名做类型感知），按片名/海报去重
val homeCards = remember(homeState) {
val classNames = homeState.classes.associate { it.id to it.name}
val tagged = mutableListOf<Pair<VodItem, String>>()
homeState.recommend.forEach { tagged += it to ""}
homeState.items.forEach { tagged += it to (classNames[homeState.selectedTypeId]?: "")}
homeState.sections.forEach { (typeId, section) ->
section.items.forEach { tagged += it to (classNames[typeId]?: "")}
}
tagged
.filter { (item, _) ->
item.name.isNotBlank() && validPic(item.pic) &&
!item.isCategoryEntry && item.action.isNullOrBlank()
}
.distinctBy { (item, _) -> item.sourceKey + "|" + item.id}
.distinctBy { (item, _) -> normalizeTitle(item.name)}
.distinctBy { (item, _) -> item.pic.substringBefore('@').substringBefore('?')}
.mapIndexed { index, (item, category) ->
val year = item.yearText.ifBlank { if (item.year > 0) item.year.toString() else ""}
WallCard(
key = "vod|" + item.sourceKey + "|" + item.id,
title = item.name.replace(Regex("<[^>]*>"), "").trim(),
image = item.pic,
meta = listOf(item.type.ifBlank { category}, year, item.note)
.map { it.replace(Regex("<[^>]*>"), "").trim()}
.filter { it.isNotBlank()}.distinct().joinToString(" · "),
rank = index + 1,
vod = item,
searchTitle = item.name,
)
}
}
val homeByTitle = remember(homeCards) {
homeCards.mapNotNull { card -> card.vod?.let { normalizeTitle(card.title) to it}}.toMap()
}

// TMDB 热门池按心情拉取并缓存；心情切换即换池
var tmdbByMood by remember { mutableStateOf<Map<String, List<WallCard>>>(emptyMap())}
var tmdbLoading by remember { mutableStateOf(false)}
LaunchedEffect(mood, reloadTick) {
if (tmdbByMood[mood.label].isNullOrEmpty()) {
tmdbLoading = true
val fetched = fetchTmdbCards(mood, homeByTitle)
if (fetched.isNotEmpty()) tmdbByMood = tmdbByMood + (mood.label to fetched)
tmdbLoading = false
}
}

// 池子为空自动重试拉分区（首页还没加载完时盲盒先开的常见情况）
LaunchedEffect(homeState.phase, homeCards.isEmpty(), reloadTick) {
if (homeCards.isEmpty()) {
repeat(3) {
onEnsureSections()
delay(2000L)
if (homeCards.isNotEmpty()) return@LaunchedEffect
}
}
}

val moviePool = remember(homeCards, tmdbByMood, mood) {
val homeFiltered = if (mood.keys.isEmpty()) homeCards else homeCards.filter { card ->
mood.keys.any { k -> card.meta.contains(k) || card.title.contains(k)}
}
val tmdb = tmdbByMood[mood.label].orEmpty()
// TMDB 热门在前（HOT 排名），首页独有条目补后；同名/同海报只留一张
(tmdb + homeFiltered)
.distinctBy { normalizeTitle(it.title)}
.distinctBy { it.image.substringBefore('@').substringBefore('?')}
.mapIndexed { index, card -> card.copy(rank = index + 1)}
}
val movieLoading = tmdbLoading || (moviePool.isEmpty() && homeState.phase == LoadPhase.Loading)

// 音乐池按心情拉取并缓存
var songsByMood by remember { mutableStateOf<Map<String, List<Song>>>(emptyMap())}
var songsLoading by remember { mutableStateOf(false)}
val songs = songsByMood[mood.label].orEmpty()
LaunchedEffect(page, mood, reloadTick) {
if (page == 1 && songsByMood[mood.label].isNullOrEmpty() &&!songsLoading) {
songsLoading = true
val fetched = withContext(Dispatchers.IO) { fetchSongs(mood)}
if (fetched.isNotEmpty()) songsByMood = songsByMood + (mood.label to fetched)
songsLoading = false
if (fetched.isEmpty()) {
status = if (mood.label == "全部") {
"音乐榜单没拉到，点重新加载再试"
} else {
"「${mood.label}」心情暂时没匹配到歌，换个心情或点重新加载"
}
}
}
}
val songCards = remember(songs) {
songs.mapIndexed { index, song ->
WallCard(
key = "song|" + song.source + "|" + song.songmid,
title = song.name,
image = song.img,
meta = listOf(
song.singer, song.albumName,
if (song.isVip) "VIP" else "", song.intervalText,
).filter { it.isNotBlank()}.joinToString(" · "),
rank = index + 1,
songIndex = index,
)
}
}

var spinning by remember { mutableStateOf(false)}
var highlight by remember { mutableStateOf<WallCard?>(null)}
var revealed by remember { mutableStateOf<WallCard?>(null)}
val scope = rememberCoroutineScope()

fun openCard(card: WallCard) {
val vod = card.vod
if (vod!= null) onOpenDetail(vod)
else card.searchTitle?.takeIf { it.isNotBlank()}?.let(onSearchTitle)
}

fun openMovie() {
if (spinning) return
if (remaining <= 0) { status = "今日盲盒开完啦，明天再来开启未知"; return}
if (moviePool.isEmpty()) {
status = if (mood.label == "全部") {
"海报墙还没内容，正在重新加载"
} else {
"「${mood.label}」心情暂时没匹配到片子，换个心情或点重新加载"
}
reloadTick++
return
}
remaining = consumeToday(context)
spinning = true; revealed = null; status = null
scope.launch {
val shuffled = moviePool.shuffled()
var interval = 240L
var i = 0
// 加速滚动：间隔从慢到快，最后一停就是开出的那部；不重复采样轮转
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
openCard(picked)
}
}

var musicIndex by remember { mutableIntStateOf(-1)}
fun playSongAt(index: Int) {
if (index!in songs.indices) return
musicIndex = index
status = null
MusicState.playAt(context, songs, index)
}
fun openMusic() {
if (songs.isEmpty()) { status = "音乐盲盒还没装好歌，正在重新加载"; reloadTick++; return}
if (remaining <= 0) { status = "今日盲盒开完啦，明天再来开启未知"; return}
remaining = consumeToday(context)
// 随机开一首且不与当前重复
var next = Random.nextInt(songs.size)
if (songs.size > 1) while (next == musicIndex) next = Random.nextInt(songs.size)
playSongAt(next)
}
fun switchMusic(delta: Int) {
if (songs.isEmpty()) return
playSongAt(Math.floorMod((if (musicIndex < 0) 0 else musicIndex) + delta, songs.size))
}

Column(
Modifier.fillMaxSize().background(Bg)
// 嵌入推荐页时盖住下层推荐列表，空白处也吃掉触摸不误滚
.then(if (embeddedPage != null) Modifier.clickable(
interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
indication = null,
) {} else Modifier)
.then(if (embeddedPage == null) Modifier.statusBarsPadding() else Modifier.padding(top = 64.dp))
.padding(horizontal = 16.dp).padding(bottom = bottomPadding),
) {
// 顶部小盲盒卡片：电影/音乐只点这里切换，不滑动切页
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
if (embeddedPage == null) Row(
Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.25f)).padding(3.dp),
) {
listOf("电影", "音乐").forEachIndexed { index, label ->
Box(
Modifier.clip(RoundedCornerShape(50))
.background(if (page == index) Color.White else Color.Transparent)
.clickable { page = index}
.padding(horizontal = 14.dp, vertical = 6.dp),
) {
Text(label, color = if (page == index) Accent else Color.White,
fontSize = 13.sp, fontWeight = FontWeight.Bold)
}
}
}
}
Spacer(Modifier.height(12.dp))

// 心情分类双页共用：选心情后电影池与音乐池都按心情过滤
Row(
Modifier.horizontalScroll(rememberScrollState()),
horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
Moods.forEach { m ->
Box(
Modifier.clip(RoundedCornerShape(50))
.background(if (mood == m) Accent else CardBg)
.border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
.clickable { mood = m; status = null}
.padding(horizontal = 14.dp, vertical = 7.dp),
) {
Text(m.label, color = TextMain, fontSize = 13.sp,
fontWeight = if (mood == m) FontWeight.Bold else FontWeight.Normal)
}
}
}
Spacer(Modifier.height(12.dp))

AnimatedContent(
targetState = page,
transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(260))},
label = "blindBoxPage",
modifier = Modifier.weight(1f),
) { current ->
if (current == 0) {
Column(Modifier.fillMaxSize()) {
Box(
Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
.background(CardBg),
) {
PosterWall(moviePool, square = false, onCardClick =::openCard)
val shown = revealed?: highlight
if (shown!= null) {
Column(
Modifier.align(Alignment.Center).width(190.dp)
.clip(RoundedCornerShape(20.dp))
.background(Color.Black.copy(alpha = 0.78f))
.border(2.dp, if (revealed!= null) Accent2 else Accent, RoundedCornerShape(20.dp))
.padding(12.dp),
horizontalAlignment = Alignment.CenterHorizontally,
) {
WallImage(shown, Modifier.width(120.dp).height(168.dp).clip(RoundedCornerShape(14.dp)))
Spacer(Modifier.height(8.dp))
Text(shown.title, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold,
maxLines = 1, overflow = TextOverflow.Ellipsis)
if (shown.meta.isNotBlank()) {
Text(shown.meta, color = TextSub, fontSize = 11.sp,
maxLines = 1, overflow = TextOverflow.Ellipsis)
}
Text(
if (revealed!= null) "开出来啦，马上打开" else "命运转动中…",
color = TextSub, fontSize = 12.sp,
)
}
} else if (moviePool.isEmpty()) {
EmptyWall(
text = when {
movieLoading -> "热门海报墙加载中…"
mood.label == "全部" -> "海报墙暂时没内容"
else -> "「${mood.label}」心情暂时没匹配到片子"
},
loading = movieLoading,
onRetry = { onEnsureSections(); reloadTick++},
modifier = Modifier.align(Alignment.Center),
)
}
}
Spacer(Modifier.height(14.dp))
Button(
onClick =::openMovie,
enabled =!spinning && remaining > 0,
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
.background(CardBg),
) {
// 点封面切到那首歌；不滑动切歌
PosterWall(songCards, square = true, onCardClick = { playSongAt(it.songIndex)})
val currentSong = Player.current
if (currentSong!= null && musicIndex >= 0) {
Column(
Modifier.align(Alignment.Center).width(210.dp)
.clip(RoundedCornerShape(20.dp))
.background(Color.Black.copy(alpha = 0.78f))
.border(2.dp, Accent, RoundedCornerShape(20.dp))
.clickable { openMusic()}
.padding(12.dp),
horizontalAlignment = Alignment.CenterHorizontally,
) {
WallImage(
WallCard("now", currentSong.name, currentSong.img, "", 0),
Modifier.size(140.dp).clip(RoundedCornerShape(14.dp)),
)
Spacer(Modifier.height(8.dp))
Text(currentSong.name, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold,
maxLines = 1, overflow = TextOverflow.Ellipsis)
Text(currentSong.singer, color = TextSub, fontSize = 12.sp,
maxLines = 1, overflow = TextOverflow.Ellipsis)
Text("点封面再开一首 · 用下方按钮切歌", color = TextSub, fontSize = 11.sp)
}
} else if (songs.isEmpty()) {
EmptyWall(
text = when {
songsLoading -> "热门封面墙加载中…"
mood.label == "全部" -> "封面墙暂时没内容"
else -> "「${mood.label}」心情暂时没匹配到歌"
},
loading = songsLoading,
onRetry = { reloadTick++},
modifier = Modifier.align(Alignment.Center),
)
}
}
Spacer(Modifier.height(14.dp))
Row(
Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.spacedBy(10.dp),
verticalAlignment = Alignment.CenterVertically,
) {
Button(
onClick = { switchMusic(-1)}, enabled = songs.isNotEmpty(),
shape = CircleShape, modifier = Modifier.size(54.dp),
) { Icon(Icons.Rounded.SkipPrevious, "上一首")}
Button(
onClick = { if (musicIndex < 0) openMusic() else Player.toggle()},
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
onClick = { switchMusic(1)}, enabled = songs.isNotEmpty(),
shape = CircleShape, modifier = Modifier.size(54.dp),
) { Icon(Icons.Rounded.SkipNext, "下一首")}
}
if (musicIndex < 0) {
Spacer(Modifier.height(8.dp))
Row(verticalAlignment = Alignment.CenterVertically) {
Icon(Icons.Rounded.MusicNote, null, tint = TextSub, modifier = Modifier.size(16.dp))
Spacer(Modifier.width(6.dp))
Text("随机开一首，点封面切歌，上一首/下一首按钮切换", color = TextSub, fontSize = 12.sp)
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

@Composable
private fun EmptyWall(text: String, loading: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
Column(modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
Text(text, color = TextSub, fontSize = 14.sp)
if (!loading) {
Spacer(Modifier.height(12.dp))
Button(onClick = onRetry, shape = RoundedCornerShape(50)) {
Text("重新加载", fontSize = 13.sp, fontWeight = FontWeight.Bold)
}
}
}
}

/**
* 海报图：走 rememberPicModel 解析 @Headers 并补防盗链 Referer（此前直喂原始
* URL 是空白墙主因）；加载失败自动重试一次，再失败显示片名占位卡，绝不留空白格。
*/
@Composable
private fun WallImage(card: WallCard, modifier: Modifier = Modifier) {
var attempt by remember(card.key, card.image) { mutableIntStateOf(0)}
var failed by remember(card.key, card.image) { mutableStateOf(false)}
Box(
modifier.background(
Brush.verticalGradient(listOf(Color(0xFF2A2A38), Color(0xFF17171F))),
),
contentAlignment = Alignment.Center,
) {
if (failed) {
Column(
Modifier.padding(10.dp),
horizontalAlignment = Alignment.CenterHorizontally,
) {
Icon(Icons.Rounded.Movie, null, tint = Accent2, modifier = Modifier.size(26.dp))
Spacer(Modifier.height(6.dp))
Text(
card.title, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.Bold,
maxLines = 3, overflow = TextOverflow.Ellipsis,
)
if (card.meta.isNotBlank()) {
Text(card.meta, color = TextSub, fontSize = 10.sp,
maxLines = 2, overflow = TextOverflow.Ellipsis)
}
}
} else {
key(attempt) {
AsyncImage(
model = rememberPicModel(card.image),
contentDescription = card.title,
contentScale = ContentScale.Crop,
modifier = Modifier.fillMaxSize(),
onError = {
if (attempt < 1) attempt++ else failed = true
},
)
}
}
}
}

/**
* 热门卡片墙：三列 3D 倾斜、无限向上漂移，卡片带 HOT 排名/片名/类型年份评分，
* 点卡打开。墙面只用不重复采样：池子小就少列少格，绝不同一张铺满；
* 只有列内足够多（循环副本不会与本体同屏）才做无缝漂移循环。
*/
@Composable
private fun PosterWall(cards: List<WallCard>, square: Boolean, onCardClick: (WallCard) -> Unit) {
if (cards.isEmpty()) return
val wallCards = remember(cards) { cards.take(24)}
val columns = minOf(3, wallCards.size)
val transition = rememberInfiniteTransition(label = "posterWall")
val drift by transition.animateFloat(
initialValue = 0f, targetValue = 1f,
animationSpec = infiniteRepeatable(tween(30000, easing = LinearEasing), RepeatMode.Restart),
label = "drift",
)
val tileH = if (square) 132 else 188
Box(
Modifier.fillMaxSize().graphicsLayer {
rotationX = 7f; rotationY = -6f; cameraDistance = 14f * density
scaleX = 1.1f; scaleY = 1.1f
},
) {
Row(
Modifier.fillMaxSize().padding(horizontal = 10.dp),
horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
repeat(columns) { col ->
val colCards = wallCards.filterIndexed { i, _ -> i % columns == col}
val loop = colCards.size >= 5
val cyclePx = with(LocalDensity.current) { ((tileH + 10) * colCards.size).dp.toPx()}
val offsetY = if (loop && cyclePx > 0f) {
-(((drift * cyclePx) + col * 150f) % cyclePx)
} else {
-col * 36f
}
Column(
Modifier.weight(1f)
.offset { IntOffset(0, offsetY.roundToInt())},
verticalArrangement = Arrangement.spacedBy(10.dp),
) {
repeat(if (loop) 2 else 1) {
colCards.forEach { card ->
WallTile(card, tileH, square) { onCardClick(card)}
}
}
}
}
}
Box(
Modifier.fillMaxSize().background(
Brush.verticalGradient(
listOf(Bg.copy(alpha = 0.5f), Color.Transparent, Bg.copy(alpha = 0.6f)),
),
),
)
}
}

@Composable
private fun WallTile(card: WallCard, tileH: Int, square: Boolean, onClick: () -> Unit) {
Box(
Modifier.fillMaxWidth().height(tileH.dp)
.clip(RoundedCornerShape(14.dp))
.border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
.clickable(onClick = onClick),
) {
WallImage(card, Modifier.fillMaxSize())
// HOT 排名角标
Box(
Modifier.align(Alignment.TopStart)
.clip(RoundedCornerShape(topStart = 14.dp, bottomEnd = 10.dp))
.background(if (card.rank <= 3) Accent else Color.Black.copy(alpha = 0.62f))
.padding(horizontal = 7.dp, vertical = 3.dp),
) {
Text(
"HOT ${card.rank}", color = Color.White, fontSize = 10.sp,
fontWeight = FontWeight.Black,
)
}
// 底部信息：片名/歌名 + 类型·年份·评分（或歌手·专辑·时长）
Column(
Modifier.align(Alignment.BottomCenter).fillMaxWidth()
.background(
Brush.verticalGradient(
listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
),
)
.padding(horizontal = 8.dp, vertical = 6.dp),
) {
Text(
card.title, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold,
maxLines = 1, overflow = TextOverflow.Ellipsis,
)
if (card.meta.isNotBlank()) {
Text(
card.meta, color = TextSub, fontSize = 10.sp,
maxLines = 1, overflow = TextOverflow.Ellipsis,
)
}
}
if (square) {
Box(
Modifier.align(Alignment.TopEnd).padding(6.dp)
.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
.padding(4.dp),
) {
Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(13.dp))
}
}
}
}
