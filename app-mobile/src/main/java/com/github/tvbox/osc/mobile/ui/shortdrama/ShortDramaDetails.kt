package com.github.tvbox.osc.mobile.ui.shortdrama

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.shortdrama.DramaDetail
import com.github.tvbox.osc.mobile.data.shortdrama.DramaItem
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan
import com.github.tvbox.osc.mobile.ui.detail.VodLinkText
import com.github.tvbox.osc.mobile.ui.detail.parseVodLinks
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The vod_detail snapshot is shown immediately; dramaInfo is requested only for lazy snapshots. */
@Composable
fun ShortDramaDetailScreen(
    detail: DramaDetail,
    onBack: () -> Unit,
    onPlay: (DramaItem) -> Unit,
    onOpenLink: (VodLinkSpan) -> Unit = {},
) {
    val item = detail.item
    var info by remember(item.sourceKey, item.id) { mutableStateOf(detail.info ?: JSONObject()) }
    var refreshing by remember(item.sourceKey, item.id) { mutableStateOf(false) }
    var relatedLoading by remember(item.sourceKey, item.id) { mutableStateOf(true) }
    var related by remember(item.sourceKey, item.id) { mutableStateOf(emptyList<JSONObject>()) }
    var actor by remember(item.sourceKey, item.id) { mutableStateOf<JSONObject?>(null) }
    var allReviews by remember(item.sourceKey, item.id) { mutableStateOf(false) }
    var badge by remember { mutableStateOf<JSONObject?>(null) }
    val context = LocalContext.current
    val activity = remember(context) { dramaActivity(context) }
    DisposableEffect(activity) {
        val old = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        onDispose { if (old != null) activity.requestedOrientation = old }
    }
    LaunchedEffect(item.sourceKey, item.id) {
        if (info.optBoolean("lazy")) {
            refreshing = true
            try {
                ShortDramaRepository.info(item.sourceKey, item.id)?.takeIf { it.length() > 0 }?.let { info = it }
            } finally { refreshing = false }
        }
        try {
            val first = info.rows("celebrities").firstOrNull()
            if (first != null) {
                related = ShortDramaRepository.actor(item.sourceKey, first)?.rows("works")
                    .orEmpty().filter { it.text("id") != item.id }.take(12)
            }
        } finally { relatedLoading = false }
    }
    val back = { when { actor != null -> actor = null; allReviews -> allReviews = false; else -> onBack() } }
    BackHandler(onBack = back)
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 640 && config.screenWidthDp > config.screenHeightDp
    val title = info.text("title").ifEmpty { item.name }
    val cover = info.text("cover").ifEmpty { item.pic }
    val playWork: (JSONObject) -> Unit = { work -> onPlay(work.toDramaWork(item.sourceKey)) }
    val accent = runCatching { Color(android.graphics.Color.parseColor(info.text("color"))) }.getOrDefault(DramaRed)
    val tint = lerp(accent, Color.Black, if (accent.luminance() > .45f) .62f else .4f)
    DramaPageBackdrop {
        val palette = dramaPalette()
        SystemBarIconClaim(lightIcons = !wide || palette.lightContent)
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width((config.screenWidthDp * .34f).coerceIn(300f, 420f).dp).fillMaxHeight()) {
                    DramaCoverBackdrop(cover, tint, Modifier.matchParentSize(), fadeTo = Color.Black.copy(alpha = .35f))
                    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 56.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        DramaDetailPoster(cover, Modifier.width(124.dp).aspectRatio(.72f))
                        DramaHeaderText(title, info)
                        DramaBadges(info.entries("badges")) { badge = it }
                        DramaStats(info.rows("stats"), item.sourceKey + ":" + item.id)
                        if (info.text("record").isNotEmpty()) Text("备案号 ${info.text("record")}", color = Color.White.copy(alpha = .5f), fontSize = 10.5.sp)
                    }
                    DramaDetailTopBar("", back, Color.White)
                }
                Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding().verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 36.dp)) {
                    DramaInfoBody(info, refreshing, related, relatedLoading, palette, { actor = it }, { allReviews = true }, playWork, onOpenLink)
                }
            }
        } else {
            val list = rememberLazyListState()
            val collapsed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 420 } }
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 32.dp)) {
                item(key = "header") {
                    Box(Modifier.fillMaxWidth()) {
                        DramaCoverBackdrop(cover, tint, Modifier.matchParentSize(), fadeTo = palette.background)
                        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().align(Alignment.TopCenter)
                            .statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 40.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                DramaDetailPoster(cover, Modifier.width(108.dp).aspectRatio(.72f))
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f).padding(top = 2.dp)) { DramaHeaderText(title, info) }
                            }
                            if (refreshing) { Spacer(Modifier.height(16.dp)); LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Color.White.copy(alpha = .8f), trackColor = Color.White.copy(alpha = .15f)) }
                            if (info.entries("badges").isNotEmpty()) { Spacer(Modifier.height(16.dp)); DramaBadges(info.entries("badges")) { badge = it } }
                            if (info.rows("stats").isNotEmpty()) { Spacer(Modifier.height(16.dp)); DramaStats(info.rows("stats"), item.sourceKey + ":" + item.id) }
                        }
                    }
                }
                item(key = "body") {
                    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                        DramaInfoBody(info, false, related, relatedLoading, palette, { actor = it }, { allReviews = true }, playWork, onOpenLink)
                        if (info.text("record").isNotEmpty()) { Spacer(Modifier.height(24.dp)); Text("备案号 ${info.text("record")}", color = palette.tertiary, fontSize = 10.5.sp) }
                    }
                }
            }
            // Over the cover the bar is white; once the cover scrolls away it takes the page colors.
            Box(Modifier.fillMaxWidth().then(if (collapsed) Modifier.background(if (palette.wallpaper) palette.bar else palette.background) else Modifier)) {
                DramaDetailTopBar(if (collapsed) title else "", back, if (collapsed) palette.text else Color.White)
            }
            if (collapsed) SystemBarIconClaim(lightIcons = palette.lightContent)
        }
        if (allReviews) DramaReviewPage(item.sourceKey, item.id, info, { allReviews = false })
        actor?.let { celebrity -> DramaActorPage(item.sourceKey, celebrity, { actor = null }, playWork) }
    }
    badge?.let { value ->
        BaseThemeOverlay {
            val sheet = dramaSheetPalette()
            AlertDialog(onDismissRequest = { badge = null }, containerColor = sheet.background, titleContentColor = sheet.text, textContentColor = sheet.secondary,
                shape = RoundedCornerShape(18.dp), title = { Text(value.text("text"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                text = { Text(value.text("intro"), fontSize = 14.sp, lineHeight = 21.sp) },
                confirmButton = { TextButton(onClick = { badge = null }) { Text("知道了", color = sheet.accent) } })
        }
    }
}

/** Blurred cover with a dark scrim that fades into [fadeTo]; the solid tint covers covers that fail to load. */
@Composable
private fun DramaCoverBackdrop(cover: String, tint: Color, modifier: Modifier, fadeTo: Color) {
    Box(modifier.background(tint)) {
        if (cover.isNotEmpty()) AsyncImage(model = rememberPicModel(cover), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(36.dp))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .5f), .55f to Color.Black.copy(alpha = .42f), .82f to lerp(Color.Black.copy(alpha = .42f), fadeTo, .55f), 1f to fadeTo,
        )))
    }
}

@Composable
private fun DramaHeaderText(title: String, info: JSONObject) {
    Text(title, color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 3,
        overflow = TextOverflow.Ellipsis, style = DramaVideoText)
    val subtitle = info.strings("sub_titles").joinToString("  ·  ")
    if (subtitle.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = Color.White.copy(alpha = .8f), fontSize = 12.5.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val score = info.text("score").toDoubleOrNull() ?: 0.0
    if (score > 0) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("%.1f".format(score), color = DramaFavorite, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("分", color = DramaFavorite, fontSize = 11.sp, modifier = Modifier.padding(start = 1.dp, end = 6.dp, top = 3.dp))
            DramaStars(score, 12.dp)
        }
    }
    val tags = buildList { info.text("season").takeIf { it.isNotEmpty() }?.let { add(it) }; addAll(info.entries("tags").map { it.text("text") }) }
    if (tags.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        DramaTags(tags)
    }
}

@Composable
private fun DramaDetailPoster(url: String, modifier: Modifier) {
    Box(modifier.shadow(12.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MovieFilter, null, tint = Color.White.copy(alpha = .4f), modifier = Modifier.size(30.dp))
        DramaPicture(url, Modifier.fillMaxSize())
    }
}

@Composable
private fun DramaInfoBody(info: JSONObject, loading: Boolean, related: List<JSONObject>, relatedLoading: Boolean, palette: DramaPalette,
    onActor: (JSONObject) -> Unit, onReviews: () -> Unit, onPlay: (JSONObject) -> Unit, onOpenLink: (VodLinkSpan) -> Unit) {
    if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.fill); Spacer(Modifier.height(18.dp)) }
    if (info.text("intro").isNotEmpty()) {
        DramaExpandableText("剧情简介", info.text("intro"), 3, palette, onOpenLink)
        Spacer(Modifier.height(28.dp))
    }
    val actors = info.rows("celebrities")
    if (actors.isNotEmpty()) {
        DramaSectionTitle("演员", actors.size.toString(), palette)
        Spacer(Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(actors) { _, celebrity ->
                Column(Modifier.width(68.dp).clip(RoundedCornerShape(8.dp)).clickable { onActor(celebrity) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    DramaAvatar(celebrity.text("avatar"), 60.dp, palette)
                    Spacer(Modifier.height(8.dp))
                    Text(celebrity.text("name"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (celebrity.text("role").isNotEmpty()) Text("饰 ${celebrity.text("role")}", fontSize = 11.sp, color = palette.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
    val reviews = info.rows("reviews")
    val total = info.optInt("review_count")
    if (reviews.isNotEmpty() || total > 0 || info.text("score").toDoubleOrNull()?.let { it > 0 } == true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DramaSectionTitle("剧评", if (total > 0) dramaDetailCount(total) else "", palette)
            Spacer(Modifier.weight(1f))
            DramaMoreLink("全部", palette, onReviews)
        }
        val score = info.text("score").toDoubleOrNull() ?: 0.0
        if (score > 0) {
            Spacer(Modifier.height(12.dp))
            DramaDetailCard(palette) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (info.text("score_icon").isNotEmpty()) { DramaPicture(info.text("score_icon"), Modifier.size(22.dp), ContentScale.Fit); Spacer(Modifier.width(8.dp)) }
                    Text("%.1f".format(score), color = palette.accent, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
                    Text("分", fontSize = 12.sp, color = palette.secondary, modifier = Modifier.padding(start = 2.dp, top = 8.dp))
                    Box(Modifier.padding(horizontal = 16.dp).width(.6.dp).height(30.dp).background(palette.divider))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        DramaStars(score, 16.dp)
                        Text(if (total > 0) "${dramaDetailCount(total)} 人参与评价" else "观众评分", fontSize = 11.5.sp, color = palette.secondary)
                    }
                }
            }
        }
        reviews.take(3).forEach { review -> Spacer(Modifier.height(10.dp)); DramaReviewCard(review, 4, palette) }
        if (reviews.isEmpty() && total > 0) Text("查看 $total 条剧评", Modifier.clickable(onClick = onReviews).padding(top = 10.dp), color = palette.accent, fontSize = 13.sp)
        Spacer(Modifier.height(28.dp))
    }
    if (relatedLoading || related.isNotEmpty()) {
        DramaSectionTitle("相关作品", palette = palette)
        Spacer(Modifier.height(14.dp))
        if (relatedLoading) Row(Modifier.dramaPulse(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(4) { Box(Modifier.width(100.dp).aspectRatio(.72f).clip(RoundedCornerShape(8.dp)).background(palette.fill)) }
        }
        else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(related) { _, work -> DramaWorkCard(work, Modifier.width(100.dp), palette, onPlay) }
        }
    }
}

@Composable
private fun DramaMoreLink(text: String, palette: DramaPalette, onClick: () -> Unit) {
    Row(Modifier.clip(CircleShape).clickable(onClick = onClick).padding(start = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 13.sp, color = palette.secondary)
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = palette.secondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaTags(tags: List<String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { text ->
            Text(text, Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = .16f)).padding(horizontal = 7.dp, vertical = 3.dp),
                color = Color.White.copy(alpha = .92f), fontSize = 11.5.sp, lineHeight = 14.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaBadges(badges: List<JSONObject>, onClick: (JSONObject) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        badges.forEach { badge ->
            Row(Modifier.clip(CircleShape).background(Color.White.copy(alpha = .14f)).border(.5.dp, Color.White.copy(alpha = .2f), CircleShape)
                .clickable(enabled = badge.text("intro").isNotEmpty()) { onClick(badge) }.padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (badge.text("icon").isNotEmpty()) { DramaPicture(badge.text("icon"), Modifier.size(16.dp), ContentScale.Fit); Spacer(Modifier.width(5.dp)) }
                Text(badge.text("text"), fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.Medium)
                if (badge.text("intro").isNotEmpty()) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(13.dp), tint = Color.White.copy(alpha = .6f))
            }
        }
    }
}

@Composable
private fun DramaStats(stats: List<JSONObject>, likeKey: String = "") {
    if (stats.isEmpty()) return
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .18f)).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        stats.forEachIndexed { index, stat ->
            if (index > 0) Box(Modifier.width(.6.dp).height(22.dp).background(Color.White.copy(alpha = .18f)))
            if (stat.text("label") == "点赞") {
                DramaLikeStat(stat, likeKey, Modifier.weight(1f))
            } else {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stat.text("value"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(stat.text("label"), color = Color.White.copy(alpha = .62f), fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

/** 本地点赞显示效果：默认空心爱心，点一下变红色实心、数量加一，再点取消。不调源站接口。 */
@Composable
private fun DramaLikeStat(stat: JSONObject, likeKey: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("drama_like", Context.MODE_PRIVATE) }
    var liked by remember(likeKey) { mutableStateOf(likeKey.isNotEmpty() && prefs.getBoolean(likeKey, false)) }
    val baseCount = remember(stat) { stat.optLong("count", 0L) }
    val display = if (baseCount > 0) formatDramaCount(baseCount + if (liked) 1 else 0) else stat.text("value")
    val scale by animateFloatAsState(if (liked) 1.18f else 1f, spring(dampingRatio = .45f, stiffness = 420f), label = "likeScale")
    Column(modifier.clickable {
        liked = !liked
        if (likeKey.isNotEmpty()) prefs.edit().putBoolean(likeKey, liked).apply()
    }.padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "点赞",
                Modifier.size(16.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                tint = if (liked) Color(0xFFFF2E4D) else Color.White.copy(alpha = .85f))
            Spacer(Modifier.width(4.dp))
            Text(display, color = if (liked) Color(0xFFFF5C73) else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text("点赞", color = Color.White.copy(alpha = .62f), fontSize = 11.sp, maxLines = 1)
    }
}

private fun formatDramaCount(count: Long): String = when {
    count >= 100_000_000 -> "%g亿".format(Math.round(count / 10_000_000.0) / 10.0)
    count >= 10_000 -> "%g万".format(Math.round(count / 1_000.0) / 10.0)
    else -> count.toString()
}

@Composable
private fun DramaExpandableText(title: String, body: String, lines: Int, palette: DramaPalette, onOpenLink: (VodLinkSpan) -> Unit = {}) {
    var expanded by remember(body) { mutableStateOf(false) }
    val hasLink = remember(body) { parseVodLinks(body).any { it.isLink } }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DramaSectionTitle(title, palette = palette)
            Spacer(Modifier.weight(1f))
            if (body.length > 90) Row(Modifier.clip(CircleShape).clickable { expanded = !expanded }.padding(start = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (expanded) "收起" else "展开", fontSize = 13.sp, color = palette.secondary)
                Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp), tint = palette.secondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        val maxLines = if (expanded) Int.MAX_VALUE else lines
        // 有超链接时不套 SelectionContainer，免得选字吃掉链接点击
        if (hasLink) VodLinkText(body, fontSize = 14.sp, lineHeight = 23.sp, color = palette.text.copy(alpha = .78f),
            maxLines = maxLines, overflow = TextOverflow.Ellipsis, linkColor = palette.accent, onOpenLink = onOpenLink)
        else SelectionContainer { Text(body, fontSize = 14.sp, lineHeight = 23.sp, color = palette.text.copy(alpha = .78f),
            maxLines = maxLines, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun DramaSectionTitle(title: String, count: String = "", palette: DramaPalette) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.text)
        if (count.isNotEmpty()) Text(count, Modifier.padding(start = 6.dp, bottom = 1.dp), fontSize = 12.5.sp, color = palette.tertiary)
    }
}

@Composable
private fun DramaReviewPage(sourceKey: String, id: String, info: JSONObject, onBack: () -> Unit) {
    var reviews by remember(sourceKey, id) { mutableStateOf(info.rows("reviews")) }
    var cursor by remember(sourceKey, id) { mutableStateOf(info.text("reviews_cursor")) }
    var hasMore by remember(sourceKey, id) { mutableStateOf(info.optBoolean("reviews_has_more", reviews.isEmpty() && info.optInt("review_count") > 0)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var total by remember { mutableIntStateOf(info.optInt("review_count")) }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    fun loadMore() {
        if (loading || !hasMore) return
        loading = true
        error = ""
        scope.launch {
            try {
                val oldCursor = cursor
                val result = ShortDramaRepository.reviews(sourceKey, id, oldCursor)
                val rows = result.rows("list")
                val known = reviews.map { it.stableId() }.toMutableSet()
                val fresh = rows.filter { known.add(it.stableId()) }
                reviews = reviews + fresh
                cursor = result.text("cursor")
                hasMore = result.optBoolean("has_more") && rows.isNotEmpty() && (fresh.isNotEmpty() || cursor != oldCursor)
                total = maxOf(total, result.optInt("total"))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "剧评加载失败" }
            finally { loading = false }
        }
    }
    LaunchedEffect(reviews.size, hasMore, loading, error) {
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.distinctUntilChanged().collect { last ->
            if (last >= reviews.size - 3 && !loading && error.isEmpty()) loadMore()
        }
    }
    DramaPageBackdrop {
        val palette = dramaPalette()
        SystemBarIconClaim(palette.lightContent)
        Column(Modifier.fillMaxSize()) {
            DramaDetailTopBar(if (total > 0) "全部剧评 · ${dramaDetailCount(total)}" else "全部剧评", onBack, palette.text)
            LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp, 6.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(reviews, key = { index, row -> "${row.stableId()}_$index" }) { _, review ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = 680.dp).fillMaxWidth()) { DramaReviewCard(review, 6, palette) } }
                }
                item { DramaPagingFooter(loading, error, if (hasMore) "上滑加载更多" else "没有更多剧评了", palette, ::loadMore) }
            }
        }
    }
}

@Composable
private fun DramaReviewCard(review: JSONObject, previewLines: Int, palette: DramaPalette) {
    var expanded by remember(review.stableId()) { mutableStateOf(false) }
    val body = review.text("text")
    DramaDetailCard(palette) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DramaAvatar(review.text("avatar"), 34.dp, palette)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(review.text("author").ifEmpty { "匿名用户" }, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                        if (review.text("badge").isNotEmpty()) Text(review.text("badge"), Modifier.padding(start = 6.dp).background(palette.accentSoft, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp), color = palette.accent, fontSize = 10.sp)
                    }
                    DramaStars(review.optDouble("star", 0.0), 12.dp)
                }
            }
            Spacer(Modifier.height(10.dp))
            SelectionContainer { Text(body, fontSize = 14.sp, lineHeight = 22.sp, color = palette.text.copy(alpha = .86f),
                maxLines = if (expanded) Int.MAX_VALUE else previewLines, overflow = TextOverflow.Ellipsis) }
            if (body.length > previewLines * 26) Text(if (expanded) "收起" else "展开全文", Modifier.clickable { expanded = !expanded }.padding(top = 6.dp),
                color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(listOf(review.text("time"), review.text("subtitle")).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.weight(1f),
                    fontSize = 11.5.sp, color = palette.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (review.optInt("likes") > 0) {
                    Icon(Icons.Rounded.FavoriteBorder, null, Modifier.size(14.dp), tint = palette.tertiary)
                    Text(dramaDetailCount(review.optInt("likes")), Modifier.padding(start = 4.dp), color = palette.tertiary, fontSize = 11.5.sp)
                }
                if (review.optInt("replies") > 0) {
                    Spacer(Modifier.width(14.dp))
                    Icon(Icons.Rounded.ChatBubbleOutline, null, Modifier.size(14.dp), tint = palette.tertiary)
                    Text(dramaDetailCount(review.optInt("replies")), Modifier.padding(start = 4.dp), color = palette.tertiary, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@Composable
private fun DramaStars(rawValue: Double, size: Dp) {
    val value = (if (rawValue > 5) rawValue / 2 else rawValue).coerceIn(0.0, 5.0)
    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        repeat(5) { index ->
            Icon(when { value >= index + 1 -> Icons.Rounded.Star; value > index + .25 -> Icons.Rounded.StarHalf; else -> Icons.Rounded.StarBorder }, null,
                Modifier.size(size), tint = DramaFavorite)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaActorPage(sourceKey: String, celebrity: JSONObject, onBack: () -> Unit, onPlay: (JSONObject) -> Unit) {
    var actor by remember(sourceKey, celebrity.stableId()) { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var badge by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(sourceKey, celebrity.stableId()) {
        try { actor = ShortDramaRepository.actor(sourceKey, celebrity) } finally { loading = false }
    }
    val current = actor ?: celebrity
    val name = current.text("name").ifEmpty { celebrity.text("name") }
    val avatar = current.text("avatar").ifEmpty { celebrity.text("avatar") }
    val intro = current.text("intro").ifEmpty { celebrity.text("intro") }
    val works = current.rows("works")
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 640 && config.screenWidthDp > config.screenHeightDp
    val columns = when { config.screenWidthDp >= 1100 -> 6; config.screenWidthDp >= 840 -> 5; config.screenWidthDp >= 600 -> 4; else -> 3 }
    val actorTags = buildList {
        current.text("gender_text").takeIf { it.isNotEmpty() }?.let { add(JSONObject().put("text", it)) }
        addAll(current.entries("tags"))
    }.distinctBy { it.text("text") }
    DramaPageBackdrop {
        val palette = dramaPalette()
        SystemBarIconClaim(true)
        @Composable fun header() {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(if (wide) 92.dp else 80.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = .85f), CircleShape)) {
                        DramaAvatar(avatar, if (wide) 92.dp else 80.dp, palette)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(name.ifEmpty { "演员" }, color = Color.White, fontSize = if (wide) 24.sp else 22.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            actorTags.forEach { tag ->
                                Row(Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = .16f)).padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (tag.text("icon").isNotEmpty()) { DramaPicture(tag.text("icon"), Modifier.size(13.dp), ContentScale.Fit); Spacer(Modifier.width(4.dp)) }
                                    Text(tag.text("text"), color = Color.White.copy(alpha = .92f), fontSize = 11.5.sp)
                                }
                            }
                            if (current.text("rank_title").isNotEmpty()) Text(current.text("rank_title"), Modifier.clip(RoundedCornerShape(4.dp))
                                .background(Brush.horizontalGradient(DramaGradient)).padding(horizontal = 7.dp, vertical = 3.dp),
                                color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                val honors = current.entries("honors").distinctBy { it.text("text") }
                if (honors.isNotEmpty()) DramaBadges(honors) { badge = it }
                if (intro.isNotEmpty()) SelectionContainer { Text(intro, color = Color.White.copy(alpha = .78f), fontSize = 13.5.sp, lineHeight = 21.sp, maxLines = 6, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            Box(Modifier.width((config.screenWidthDp * .34f).coerceIn(300f, 400f).dp).fillMaxHeight()) {
                DramaCoverBackdrop(avatar, lerp(DramaRed, Color.Black, .55f), Modifier.matchParentSize(), fadeTo = Color.Black.copy(alpha = .4f))
                Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 60.dp, bottom = 24.dp)) { header() }
                DramaDetailTopBar("", onBack, Color.White)
            }
            LazyVerticalGrid(columns = GridCells.Adaptive(110.dp), modifier = Modifier.weight(1f).statusBarsPadding(),
                contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { DramaSectionTitle("参演作品", works.size.takeIf { it > 0 }?.toString().orEmpty(), palette) }
                if (loading || works.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DramaPagingFooter(loading, "", "暂无可展示的作品", palette) {} }
                gridItemsIndexed(works) { _, work -> DramaWorkCard(work, Modifier.fillMaxWidth(), palette, onPlay) }
            }
        } else Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth()) {
                        DramaCoverBackdrop(avatar, lerp(DramaRed, Color.Black, .55f), Modifier.matchParentSize(), fadeTo = palette.background)
                        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 36.dp)) { header() }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.padding(horizontal = 16.dp)) { DramaSectionTitle("参演作品", works.size.takeIf { it > 0 }?.toString().orEmpty(), palette) }
                }
                if (loading || works.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DramaPagingFooter(loading, "", "暂无可展示的作品", palette) {} }
                gridItemsIndexed(works) { index, work ->
                    val column = index % columns
                    DramaWorkCard(work, Modifier.fillMaxWidth().padding(start = if (column == 0) 16.dp else 0.dp, end = if (column == columns - 1) 16.dp else 0.dp), palette, onPlay)
                }
            }
            DramaDetailTopBar("", onBack, Color.White)
        }
    }
    badge?.let { value ->
        BaseThemeOverlay {
            val sheet = dramaSheetPalette()
            AlertDialog(onDismissRequest = { badge = null }, containerColor = sheet.background, titleContentColor = sheet.text, textContentColor = sheet.secondary,
                shape = RoundedCornerShape(18.dp), title = { Text(value.text("text"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                text = { Text(value.text("intro"), fontSize = 14.sp, lineHeight = 21.sp) },
                confirmButton = { TextButton(onClick = { badge = null }) { Text("知道了", color = sheet.accent) } })
        }
    }
}

@Composable
private fun DramaWorkCard(work: JSONObject, modifier: Modifier, palette: DramaPalette, onPlay: (JSONObject) -> Unit) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = work.text("id").isNotEmpty()) { onPlay(work) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(8.dp)).background(palette.fill), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MovieFilter, null, tint = palette.tertiary.copy(alpha = .6f), modifier = Modifier.size(26.dp))
            DramaPicture(work.text("cover"), Modifier.fillMaxSize())
            if (work.text("remarks").isNotEmpty()) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .62f)))).padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 5.dp)) {
                Text(work.text("remarks"), color = Color.White, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(work.text("name"), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = palette.text, maxLines = 2, minLines = 2,
            overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
    }
}

@Composable
private fun DramaDetailCard(palette: DramaPalette, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(palette.card)
        .then(if (palette.wallpaper) Modifier.border(.5.dp, palette.cardBorder, shape) else Modifier)
        .padding(horizontal = 14.dp, vertical = 12.dp)) { content() }
}

@Composable
private fun DramaDetailTopBar(title: String, onBack: () -> Unit, tint: Color) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.size(20.dp), tint = tint) }
        Text(title, color = tint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun DramaAvatar(url: String, size: Dp, palette: DramaPalette) {
    Box(Modifier.size(size).clip(CircleShape).background(palette.fill), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Person, null, Modifier.size(size * .6f), tint = palette.tertiary)
        DramaPicture(url, Modifier.fillMaxSize())
    }
}

@Composable
private fun DramaPicture(url: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    if (url.isNotEmpty()) AsyncImage(model = rememberPicModel(url), contentDescription = null, modifier = modifier, contentScale = scale)
}

@Composable
private fun DramaPagingFooter(loading: Boolean, error: String, label: String, palette: DramaPalette, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.2.dp, color = palette.accent, trackColor = palette.fill)
        else if (error.isNotEmpty()) {
            Text(error, fontSize = 12.5.sp, color = palette.secondary)
            Spacer(Modifier.height(10.dp))
            DramaOutlineButton("重试", palette.accent, retry)
        }
        else Text(label, fontSize = 12.5.sp, color = palette.tertiary)
    }
}

internal fun JSONObject.text(key: String): String = opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim().orEmpty()
internal fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.let { rows -> (0 until rows.length()).mapNotNull { rows.optJSONObject(it) } }.orEmpty()
internal fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { rows -> (0 until rows.length()).mapNotNull { rows.opt(it)?.takeUnless { v -> v == JSONObject.NULL }?.toString()?.takeIf(String::isNotEmpty) } }.orEmpty()
internal fun JSONObject.entries(key: String): List<JSONObject> = optJSONArray(key)?.let { rows -> (0 until rows.length()).mapNotNull { index -> when (val entry = rows.opt(index)) { is JSONObject -> JSONObject(entry.toString()).apply { if (!has("text")) put("text", text("name")) }; is String -> JSONObject().put("text", entry); else -> null } } }.orEmpty()
internal fun JSONObject.stableId(): String = text("id").ifEmpty { toString().hashCode().toString() }
private fun JSONObject.toDramaWork(sourceKey: String) = DramaItem(id = text("id"), name = text("name"), pic = text("cover"), remarks = text("remarks"), sourceKey = sourceKey)
internal fun dramaDetailCount(value: Int): String = when { value >= 100_000_000 -> "%.1f".format(value / 100_000_000.0).removeSuffix(".0") + "亿"; value >= 10_000 -> "%.1f".format(value / 10_000.0).removeSuffix(".0") + "万"; else -> value.toString() }
private tailrec fun dramaActivity(context: Context): Activity? = when (context) { is Activity -> context; is ContextWrapper -> dramaActivity(context.baseContext); else -> null }
