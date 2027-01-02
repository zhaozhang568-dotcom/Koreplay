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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val DAILY_LIMIT = 5
private val Bg = Color(0xFF101014)
private val CardBg = Color(0xFF1C1C24)
private val Accent = Color(0xFFFF4D6D)
private val Accent2 = Color(0xFFFFB347)
private val TextMain = Color.White
// 盲盒按钮统一粉色，不吃主题钴蓝（底部蓝色按钮太难看，哥哥要求去掉）
private val BlindBoxButtonColors
    @Composable get() = ButtonDefaults.buttonColors(
        containerColor = Accent,
        contentColor = Color.White,
        disabledContainerColor = CardBg,
        disabledContentColor = TextSub,
    )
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
listOf("热血", "燃向", "摇滚 热血", "励志 歌曲", "战斗 BGM", "运动 燃", "动漫 热血", "摇滚 经典"),
),
Mood(
"治愈",
listOf("剧情", "家庭", "生活", "治愈", "温情", "亲情", "成长", "美食", "田园"),
listOf(18, 10751), listOf(18, 10751),
listOf("治愈", "温暖 治愈", "民谣 治愈", "温柔 歌曲", "安静 民谣", "睡前 治愈", "钢琴 治愈", "小清新"),
),
Mood(
"心跳",
listOf("爱情", "悬疑", "惊悚", "恐怖", "心跳", "恋爱", "甜宠", "灵异"),
listOf(10749, 53, 27, 9648), listOf(9648),
listOf("心动 情歌", "甜蜜 爱情", "浪漫 情歌", "恋爱 歌曲", "告白 情歌", "甜歌", "心跳 歌曲", "情歌 对唱"),
),
Mood(
"烧脑",
listOf("悬疑", "科幻", "犯罪", "推理", "烧脑", "谍战", "刑侦", "悬念"),
listOf(9648, 878, 80), listOf(9648, 10765, 80),
listOf("电子 烧脑", "悬疑 纯音乐", "科幻 电子", "推理 BGM", "悬疑 音乐", "未来 电子", "氛围 电子", "电影 配乐 悬疑"),
),
Mood(
"轻松",
listOf("喜剧", "动画", "家庭", "轻松", "搞笑", "综艺", "动漫", "少儿"),
listOf(35, 16, 10751), listOf(35, 16, 10762),
listOf("轻松 欢快", "搞笑 歌曲", "轻音乐 轻松", "欢快 歌曲", "快乐 歌曲", "儿歌 欢快", "夏日 轻快", "爵士 轻松"),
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

/** TMDB 热门池：全部走趋势+热门多页，心情走 discover 按类型多页拉；
 * 每页单独容错（一页失败不丢整池），池子扩到足够铺墙；失败自动重试。 */
private suspend fun fetchTmdbCards(mood: Mood, homeByTitle: Map<String, VodItem>): List<WallCard> {
if (!TmdbApi.isConfigured) return emptyList()
repeat(3) { attempt ->
val raw = mutableListOf<TmdbItem>()
suspend fun add(block: suspend () -> List<TmdbItem>) {
raw += runCatching { block() }.getOrDefault(emptyList())
}
if (mood.label == "全部") {
add { TmdbApi.getTrending("all", "day", 1).results }
add { TmdbApi.getTrending("all", "week", 1).results }
add { TmdbApi.getTrending("all", "week", 2).results }
add { TmdbApi.getPopularMovies(1).results }
add { TmdbApi.getPopularMovies(2).results }
add { TmdbApi.getPopularTv(1).results }
add { TmdbApi.getPopularTv(2).results }
} else {
val sort = mapOf("sort_by" to "popularity.desc")
for (page in 1..4) add {
TmdbApi.discoverMovie(sort + ("with_genres" to mood.movieGenres.joinToString("|")), page).results
}
for (page in 1..3) add {
TmdbApi.discoverTv(sort + ("with_genres" to mood.tvGenres.joinToString("|")), page).results
}
// 趋势/热门里同类型条目补进来，心情池不靠单一路
val genreSet = (mood.movieGenres + mood.tvGenres).toSet()
add { TmdbApi.getTrending("all", "week", 1).results.filter { it.genreIds.orEmpty().any(genreSet::contains) } }
add { TmdbApi.getPopularMovies(1).results.filter { it.genreIds.orEmpty().any(genreSet::contains) } }
add { TmdbApi.getPopularTv(1).results.filter { it.genreIds.orEmpty().any(genreSet::contains) } }
}
val cards = raw
.filter { it.displayTitle.isNotBlank() && !it.posterPath.isNullOrBlank() }
.distinctBy { normalizeTitle(it.displayTitle) }
.distinctBy { it.posterPath }
.mapIndexed { index, item ->
val title = item.displayTitle.trim()
val genres = item.genreIds.orEmpty().mapNotNull { GenreNames[it] }.take(2)
val year = item.date?.take(4)?.takeIf { it.all(Char::isDigit) }.orEmpty()
val rating = item.voteAverage?.takeIf { it > 0 }
?.let { "★" + String.format(Locale.US, "%.1f", it) }.orEmpty()
val kind = when (item.mediaType) {
"tv" -> "剧集"
"movie" -> "电影"
else -> if (item.title != null) "电影" else "剧集"
}
WallCard(
key = "tmdb|" + (item.mediaType ?: kind) + "|" + item.id,
title = title,
image = TmdbApi.getImageUrl(item.posterPath, "w500"),
meta = listOf(kind, genres.joinToString("/"), year, rating)
.filter { it.isNotBlank() }.joinToString(" · "),
rank = index + 1,
vod = homeByTitle[normalizeTitle(title)],
searchTitle = title,
)
}
.filter { validPic(it.image) }
.take(60)
if (cards.size >= 18 || (cards.isNotEmpty() && attempt == 2)) return cards
if (attempt < 2) delay(1200L * (attempt + 1))
}
return emptyList()
}

/** 歌名归一：去括号版本标注与 Live/DJ/伴奏等后缀，同名不同版本只留一首。 */
private fun normalizeSongName(raw: String): String {
var name = raw.replace(Regex("<[^>]*>"), "")
name = name.replace(Regex("[（(\\[【].*?[）)\\]】]"), "")
name = name.replace(
Regex("(?i)[\\s\\-—_·]*(live|dj|remix|伴奏|纯音乐|完整版|高清版|原版|翻唱|cover|版)$"), "",
)
return normalizeTitle(name)
}

/** 音乐池：全部扩榜单（多榜+多平台+收藏），心情多关键词多平台搜；
 * 按歌名去重（同名不同版本/平台只留一首），过滤空封面，失败重试。 */
private fun fetchSongs(mood: Mood): List<Song> {
fun clean(list: List<Song>): List<Song> = list
.filter { it.name.isNotBlank() && validPic(it.img) }
.distinctBy { normalizeSongName(it.name) }
.distinctBy { it.img.substringBefore('?') }

repeat(3) { attempt ->
val out = mutableListOf<Song>()
if (mood.label == "全部") {
out += MusicState.chartSongs
out += MusicState.favorites
for (platform in listOf(MusicState.platform, "kw", "wy", "tx", "kg", "mg")) {
for (kind in listOf("hot", "new", "rise")) {
if (clean(out).size >= 48) break
out += runCatching { Search.chart(platform, kind) }.getOrDefault(emptyList())
}
if (clean(out).size >= 48) break
}
if (clean(out).size < 24) {
out += runCatching { Search.search(MusicState.platform, "热歌") }.getOrDefault(emptyList())
out += runCatching { Search.search("kw", "热门歌曲") }.getOrDefault(emptyList())
}
} else {
val platforms = listOf(MusicState.platform, "kw", "wy", "tx", "kg").distinct()
for ((index, query) in mood.musicQueries.withIndex()) {
if (clean(out).size >= 36) break
// 每词换平台轮搜，避免单平台同名版本刷屏
out += runCatching { Search.search(platforms[index % platforms.size], query) }.getOrDefault(emptyList())
if (clean(out).size < 24) {
out += runCatching { Search.search(platforms[(index + 1) % platforms.size], query) }.getOrDefault(emptyList())
}
}
if (clean(out).size < 18) {
for (platform in platforms) {
if (clean(out).size >= 36) break
out += runCatching { Search.chart(platform, "hot") }.getOrDefault(emptyList())
.filter { song ->
mood.musicQueries.any { q ->
q.split(" ").any { k -> k.length >= 2 && (song.name.contains(k) || song.singer.contains(k)) }
}
}
}
}
}
val cleaned = clean(out).take(60)
if (cleaned.size >= 18 || (cleaned.isNotEmpty() && attempt == 2)) return cleaned
if (attempt < 2) Thread.sleep(1000L * (attempt + 1))
}
return emptyList()
}

/**
* 盲盒双页：第一页盲盒电影（TMDB 热门+首页推荐海报墙倾斜漂移、HOT 排名卡片、
* 点海报进详情/搜索、加速随机停一部），第二页盲盒音乐（热门封面墙同款卡片、
* 随机开歌、点封面直接播放）。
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
if ((tmdbByMood[mood.label]?.size ?: 0) < 24) {
tmdbLoading = true
val fetched = fetchTmdbCards(mood, homeByTitle)
if (fetched.isNotEmpty()) {
val merged = (fetched + tmdbByMood[mood.label].orEmpty())
.distinctBy { normalizeTitle(it.title) }
.distinctBy { it.image.substringBefore('@').substringBefore('?') }
tmdbByMood = tmdbByMood + (mood.label to merged)
}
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
if (page == 1 && (songsByMood[mood.label]?.size ?: 0) < 24 &&!songsLoading) {
songsLoading = true
val fetched = withContext(Dispatchers.IO) { fetchSongs(mood)}
if (fetched.isNotEmpty()) {
val merged = (fetched + songsByMood[mood.label].orEmpty())
.distinctBy { normalizeSongName(it.name) }
songsByMood = songsByMood + (mood.label to merged)
}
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

// 盲盒计数统一入口：顶部随机开启、点电影卡、点音乐封面都算开启一次；
// 随机开启内部再打开结果时走 openCard/playSongAt，不重复扣次。
fun tryConsumeBlindBox(): Boolean {
remaining = remainingToday(context)
if (remaining <= 0) { status = "今日盲盒开完啦，明天再来开启未知"; return false }
remaining = consumeToday(context)
return true
}
fun openCard(card: WallCard) {
val vod = card.vod
if (vod!= null) onOpenDetail(vod)
else card.searchTitle?.takeIf { it.isNotBlank()}?.let(onSearchTitle)
}
fun openCardCounted(card: WallCard) {
if (spinning) return
if (!tryConsumeBlindBox()) return
status = null
openCard(card)
}

fun openMovie() {
if (spinning) return
if (moviePool.isEmpty()) {
status = if (mood.label == "全部") {
"海报墙还没内容，正在重新加载"
} else {
"「${mood.label}」心情暂时没匹配到片子，换个心情或点重新加载"
}
reloadTick++
return
}
if (!tryConsumeBlindBox()) return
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
fun playSongCounted(index: Int) {
if (index!in songs.indices) return
if (!tryConsumeBlindBox()) return
playSongAt(index)
}
fun openMusic() {
if (songs.isEmpty()) { status = "音乐盲盒还没装好歌，正在重新加载"; reloadTick++; return}
if (!tryConsumeBlindBox()) return
// 随机开一首且不与当前重复
var next = Random.nextInt(songs.size)
if (songs.size > 1) while (next == musicIndex) next = Random.nextInt(songs.size)
playSongAt(next)
}

Box(
Modifier.fillMaxSize().background(Bg)
// 嵌入推荐页时盖住下层推荐列表，空白处也吃掉触摸不误滚
.then(if (embeddedPage != null) Modifier.clickable(
interactionSource = MutableInteractionSource(),
indication = null,
) {} else Modifier)
) {
// 球占满全屏，顶栏/开启未知/心情浮在球上层，不压缩球形
AnimatedContent(
targetState = page,
transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(260))},
label = "blindBoxPage",
modifier = Modifier.fillMaxSize(),
) { current ->
if (current == 0) {
Box(Modifier.fillMaxSize()) {
PosterWall(moviePool, square = false, bottomPadding = bottomPadding, onCardClick =::openCardCounted)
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
} else {
Box(Modifier.fillMaxSize()) {
PosterWall(songCards, square = true, bottomPadding = bottomPadding, onCardClick = { playSongCounted(it.songIndex)})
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
Text("点封面再开一首", color = TextSub, fontSize = 11.sp)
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
}
}
// 浮层：开启未知 logo 卡 + 心情选项，盖在球上层
Column(
Modifier.align(Alignment.TopCenter).fillMaxWidth()
.then(if (embeddedPage == null) Modifier.statusBarsPadding() else Modifier.statusBarsPadding().padding(top = 54.dp))
.padding(horizontal = 16.dp),
) {
Row(
Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
.background(Brush.horizontalGradient(listOf(Accent, Accent2)))
.clickable { if (page == 0) openMovie() else openMusic() }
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
}
status?.let {
Text(it, color = Accent2, fontSize = 13.sp,
modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPadding + 44.dp)
.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f))
.padding(horizontal = 12.dp, vertical = 5.dp))
}
}
}

@Composable
private fun EmptyWall(text: String, loading: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
Column(modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
Text(text, color = TextSub, fontSize = 14.sp)
if (!loading) {
Spacer(Modifier.height(12.dp))
Button(onClick = onRetry, shape = RoundedCornerShape(50), colors = BlindBoxButtonColors) {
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
* 热门卡片墙（参考球面效果）：每张小封面是球面上一个点（斐波那契球面均布），
* 静止不动；手指拖动用四元数旋转整个球（横拖绕 Y、竖拖绕 X，可 360 度转），
* 透视投影到屏幕，近大远小、背面隐藏、按深度排序。拖多久都不走空变空白。
* 轻点卡打开，拖动被墙面手势接管后点击自动取消，不误触。
*/
private data class SphereVec(val x: Float, val y: Float, val z: Float)
private data class SphereQuat(val w: Float, val x: Float, val y: Float, val z: Float) {
    operator fun times(o: SphereQuat) = SphereQuat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )
    fun normalized(): SphereQuat {
        val n = sqrt(w * w + x * x + y * y + z * z).coerceAtLeast(1e-6f)
        return SphereQuat(w / n, x / n, y / n, z / n)
    }
    fun rotate(v: SphereVec): SphereVec {
        val qv = SphereQuat(0f, v.x, v.y, v.z)
        val inv = SphereQuat(w, -x, -y, -z)
        val r = this * qv * inv
        return SphereVec(r.x, r.y, r.z)
    }
    companion object {
        fun axisAngle(ax: Float, ay: Float, az: Float, angle: Float): SphereQuat {
            val half = angle / 2f
            val s = sin(half)
            return SphereQuat(cos(half), ax * s, ay * s, az * s)
        }
    }
}

/** 斐波那契球面均布点：卡片在球面上不重叠、不扎堆。 */
private fun sphereBasePoint(index: Int, count: Int): SphereVec {
    if (count <= 1) return SphereVec(0f, 0f, 1f)
    val golden = PI.toFloat() * (3f - sqrt(5f))
    val y = 1f - (index.toFloat() / (count - 1)) * 2f
    val r = sqrt((1f - y * y).coerceAtLeast(0f))
    val theta = golden * index
    return SphereVec(cos(theta) * r, y, sin(theta) * r)
}

@Composable
private fun PosterWall(cards: List<WallCard>, square: Boolean, bottomPadding: Dp = 0.dp, onCardClick: (WallCard) -> Unit) {
    if (cards.isEmpty()) return
    // 参考球面：整球约24张大卡，正面可见约10-12张，松散不挤
    val wallCards = remember(cards) { cards.take(24) }
    var quat by remember {
        mutableStateOf(
            SphereQuat.axisAngle(0f, 1f, 0f, -0.14f) *
                SphereQuat.axisAngle(1f, 0f, 0f, 0.10f)
        )
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .pointerInput(wallCards) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    // 拖动增量转四元数：横拖绕 Y 轴、竖拖绕 X 轴，跟随手指方向
                    val qy = SphereQuat.axisAngle(0f, 1f, 0f, dragAmount.x * 0.0048f)
                    val qx = SphereQuat.axisAngle(1f, 0f, 0f, dragAmount.y * 0.0048f)
                    quat = (qy * qx * quat).normalized()
                }
            },
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        // 参考量测：球心约在屏高52%，卡心横向溢出屏边、纵向约占屏高一半；
        // 正面卡宽约屏宽1/3，边缘卡约0.28屏宽，近大远小幅度温和
        val radiusX = widthPx * 0.44f
        val radiusY = heightPx * 0.27f
        val baseW = widthPx / 3.05f
        val projected = wallCards.mapIndexed { index, card ->
            val p = quat.rotate(sphereBasePoint(index, wallCards.size))
            Triple(card, p, index)
        }.filter { it.second.z > -0.18f }
            .sortedBy { it.second.z }
        projected.forEach { (card, p, _) ->
            val persp = 1f / (1f - p.z * 0.18f)
            val depth = ((p.z + 1f) / 2f).coerceIn(0f, 1f)
            val depthScale = 0.76f + 0.30f * depth
            val cardW = baseW * persp * depthScale
            val cardH = if (square) cardW else cardW * 1.42f
            val cx = widthPx / 2f + p.x * radiusX * persp
            val cy = heightPx * 0.54f + p.y * radiusY * persp
            Box(
                Modifier
                    .offset { IntOffset((cx - cardW / 2f).roundToInt(), (cy - cardH / 2f).roundToInt()) }
                    .size(with(density) { cardW.toDp() }, with(density) { cardH.toDp() })
                    .shadow((14f * depth).dp, RoundedCornerShape(18.dp), clip = false)
                    .graphicsLayer {
                        rotationY = Math.toDegrees(atan2(p.x, p.z).toDouble()).toFloat() * 0.72f
                        rotationX = -Math.toDegrees(asin(p.y.coerceIn(-1f, 1f)).toDouble()).toFloat() * 0.72f
                        // 参考卡片带平面倾斜：越靠左右边缘越向外倒
                        rotationZ = p.x * 16f + p.y * p.x * 8f
                        cameraDistance = 14f * density.density
                        alpha = 0.42f + 0.58f * depth
                        shadowElevation = 22f * depth
                    },
            ) {
                WallTile(card, -1, square) { onCardClick(card) }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPadding + 10.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text("拖动旋转海报球 · 停下点卡直接打开", color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun WallTile(card: WallCard, tileH: Int, square: Boolean, onClick: () -> Unit) {
val tileInteraction = remember { MutableInteractionSource() }
Box(
if (tileH > 0) Modifier.fillMaxWidth().height(tileH.dp) else Modifier.fillMaxSize()
.clip(RoundedCornerShape(if (tileH == -1) 18.dp else 14.dp))
.border(0.5.dp, Color.White.copy(alpha = if (tileH == -1) 0.22f else 0.14f), RoundedCornerShape(if (tileH == -1) 18.dp else 14.dp))
.clickable(
interactionSource = tileInteraction,
indication = null,
) { onClick() },
) {
WallImage(card, Modifier.fillMaxSize())
if (tileH == -1) {
// 参考卡面：左下小标签 + 片名/歌名 + 类型·年份（或歌手）
Column(
Modifier.align(Alignment.BottomStart).fillMaxWidth()
.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
.padding(horizontal = 10.dp, vertical = 8.dp),
) {
Text(if (card.rank in 1..10) "HOT ${card.rank}" else if (square) "音乐" else "TMDB",
color = Color.White.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
Text(card.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black,
maxLines = 2, overflow = TextOverflow.Ellipsis)
if (card.meta.isNotBlank()) {
Text(card.meta, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp,
maxLines = 1, overflow = TextOverflow.Ellipsis)
}
}
}
if (tileH != -1) {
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
}
if (square && tileH != -1) {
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

