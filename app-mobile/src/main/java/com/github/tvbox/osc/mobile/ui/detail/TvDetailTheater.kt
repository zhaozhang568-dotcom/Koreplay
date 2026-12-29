package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.episodeLabel
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * TV 详情「剧场版」：左播放框、右简介/评分/演员，底部选集横排剧照
 * （可切网格），线路/集名模式/定位/排序都在底部控制行。
 * 播放器本体仍由 DetailScreen 的 PlayerHost 叠在左上占位上，
 * 这里只画占位与信息区，保证切全屏/经典版不重建播放器。
 * 焦点链：播放框 ⇄ 右侧操作（左键明确回播放框）、操作下键到控制行、
 * 控制行上键按左右位置回播放框/右侧操作、选集上键明确回定位钮，
 * 其余方向几何移动；焦点丢失由 DetailScreen 看门狗交回播放框。
 */
@Composable
internal fun TvDetailTheater(
    state: DetailUiState,
    playerWidth: Dp,
    immersive: Boolean,
    isFavorite: Boolean,
    danmakuOn: Boolean,
    playerFocus: FocusRequester,
    onSelectSource: (Int) -> Unit,
    onSelectQuality: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    onToggleReversed: () -> Unit,
    onToggleEpisodeLayout: () -> Unit,
    onToggleSummary: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onDanmakuSearch: () -> Unit,
    onDownload: (() -> Unit)?,
    onFullscreen: () -> Unit,
    onClassic: () -> Unit,
    onRecommend: () -> Unit,
    onQuickSearch: () -> Unit,
    onGlobalSearch: () -> Unit,
    onRetry: () -> Unit,
    onOpenPerson: (Int, String?) -> Unit,
    onShowPoster: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val fg = if (immersive) Color.White else scheme.onSurface
    val sub = if (immersive) Color.White.copy(alpha = 0.74f) else scheme.onSurfaceVariant
    val chipBg = if (immersive) Color.White.copy(alpha = 0.12f) else scheme.surfaceContainerHighest.copy(alpha = 0.55f)
    val accent = scheme.primary
    val info = state.effectiveInfo ?: state.info
    val scope = rememberCoroutineScope()

    val infoFirstFocus = remember { FocusRequester() }
    val controlsFocus = remember { FocusRequester() }
    val currentEpisodeFocus = remember { FocusRequester() }

    // 底部选集形态：横排剧照（默认）/ 网格，记住上次选择
    var gridMode by rememberSaveable { mutableStateOf(false) }

    val visible = state.visibleEpisodes
    val currentPos = visible.indexOfFirst { it.first == state.episodeIndex }
    val mode = state.episodeDisplayMode.visible(state.hasTmdbEpisodeText)
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    // 换线路/排序后把当前集滚进视口（只滚动不抢焦点）
    LaunchedEffect(state.sourceIndex, state.reversed, gridMode) {
        if (currentPos >= 0) {
            runCatching {
                if (gridMode) gridState.scrollToItem(currentPos) else listState.scrollToItem(currentPos)
            }
        }
    }
    fun locateCurrent() {
        if (currentPos < 0) return
        scope.launch {
            runCatching {
                if (gridMode) gridState.animateScrollToItem(currentPos)
                else listState.animateScrollToItem(currentPos)
            }
            delay(120)
            runCatching { currentEpisodeFocus.requestFocus() }
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 14.dp),
    ) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // 左：播放框占位（PlayerHost 叠在这里，尺寸与 DetailScreen 算好的一致）
            Box(
                Modifier
                    .width(playerWidth)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
            )
            Spacer(Modifier.width(22.dp))
            // 右：简介 / 评分 / 演员 / 操作
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                if (state.phase == LoadPhase.Error) {
                    Text("详情加载失败", color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(state.message.ifBlank { "加载失败" }, color = sub, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    TvTheaterChip(
                        label = "重试",
                        selected = false,
                        fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                        modifier = Modifier
                            .focusRequester(infoFirstFocus)
                            .focusProperties { left = playerFocus; down = controlsFocus },
                        onClick = onRetry,
                    )
                } else {
                    Text(
                        text = info?.name.orEmpty().ifBlank { "加载中…" },
                        color = fg,
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    // 评分 + 年份/地区/类型/备注
                    val rating = state.tmdb?.rating?.takeIf { it > 0 }
                    val meta = listOfNotNull(
                        rating?.let { "★ %.1f".format(it) },
                        (state.tmdb?.year?.takeIf { it.isNotBlank() }
                            ?: info?.year?.takeIf { it > 0 }?.toString()),
                        info?.area?.takeIf { it.isNotBlank() },
                        (state.tmdb?.genres?.takeIf { it.isNotBlank() }
                            ?: info?.type?.takeIf { it.isNotBlank() }),
                        info?.remarks?.takeIf { it.isNotBlank() },
                        state.currentEpisode?.name?.takeIf { it.isNotBlank() }?.let { "正在播放 $it" },
                    ).joinToString("  ·  ")
                    if (meta.isNotBlank()) {
                        Text(meta, color = if (rating != null) accent else sub, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (state.detailLoading || state.phase == LoadPhase.Loading) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("正在加载详情…", color = sub, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    val overview = state.tmdb?.overview?.takeIf { it.isNotBlank() }
                        ?: stripHtml(info?.content.orEmpty())
                    if (overview.isNotBlank()) {
                        Text(
                            overview,
                            color = sub,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    // 演员：有头像横排可点进人物页，没有就一行文字
                    if (state.tmdbCast.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            itemsIndexed(state.tmdbCast.take(10), key = { _, cast -> cast.id }) { index, cast ->
                                Column(
                                    Modifier
                                        .width(58.dp)
                                        .then(
                                            if (index == 0) Modifier.focusProperties { left = playerFocus }
                                            else Modifier,
                                        )
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onOpenPerson(cast.id, cast.name) }
                                        .padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    val avatar = com.github.tvbox.osc.mobile.tmdb.TmdbApi
                                        .getImageUrl(cast.profilePath, "w185")
                                    Box(
                                        Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(chipBg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (avatar.isNotEmpty()) {
                                            AsyncImage(
                                                model = rememberPicModel(avatar),
                                                contentDescription = cast.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Text(cast.name.take(1), color = fg, fontSize = 16.sp)
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        cast.name,
                                        color = sub,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    } else {
                        val people = listOfNotNull(
                            (state.tmdb?.actors?.takeIf { it.isNotBlank() }
                                ?: info?.actor?.takeIf { it.isNotBlank() })?.let { "演员：$it" },
                            (state.tmdb?.directors?.takeIf { it.isNotBlank() }
                                ?: info?.director?.takeIf { it.isNotBlank() })?.let { "导演：$it" },
                        ).joinToString("\n")
                        if (people.isNotBlank()) {
                            Text(people, color = sub, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                    // 操作行一：播放与常用开关（左键回播放框，下键到控制行）
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvTheaterChip(
                            label = "全屏播放",
                            selected = true,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier
                                .focusRequester(infoFirstFocus)
                                .focusProperties { left = playerFocus; down = controlsFocus },
                            onClick = onFullscreen,
                        )
                        TvTheaterChip(
                            label = if (isFavorite) "已收藏" else "收藏",
                            selected = isFavorite,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onToggleFavorite,
                        )
                        TvTheaterChip(
                            label = if (danmakuOn) "弹幕开" else "弹幕关",
                            selected = danmakuOn,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onToggleDanmaku,
                        )
                        TvTheaterChip(
                            label = "弹幕搜索",
                            selected = false,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onDanmakuSearch,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // 操作行二：简介/推荐/快搜/海报/下载/经典版
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvTheaterChip(
                            label = "简介详情",
                            selected = false,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { left = playerFocus; down = controlsFocus },
                            onClick = onToggleSummary,
                        )
                        TvTheaterChip(
                            label = "推荐",
                            selected = false,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onRecommend,
                        )
                        TvTheaterChip(
                            label = "快搜",
                            selected = false,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onQuickSearch,
                        )
                        TvTheaterChip(
                            label = "海报",
                            selected = false,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onShowPoster,
                        )
                        if (onDownload != null) {
                            TvTheaterChip(
                                label = "下载本集",
                                selected = false,
                                fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                                modifier = Modifier.focusProperties { down = controlsFocus },
                                onClick = onDownload,
                            )
                        }
                        TvTheaterChip(
                            label = "经典版",
                            selected = false,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { down = controlsFocus },
                            onClick = onClassic,
                        )
                    }
                    // 画质：多画质才显示，放在操作行下方
                    if (state.qualities.size > 1) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("画质", color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(10.dp))
                            LazyRow(
                                Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(state.qualities, key = { index, _ -> index }) { index, quality ->
                                    TvTheaterChip(
                                        label = quality.name,
                                        selected = index == state.qualityIndex,
                                        fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                                        modifier = Modifier.focusProperties { down = controlsFocus },
                                        onClick = { onSelectQuality(index) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // 底部控制行：线路（左，横滑）+ 集名模式/网格/定位/排序（右）
        Row(
            Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("线路", color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(12.dp))
            LazyRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(state.sources, key = { index, _ -> index }) { index, source ->
                    TvTheaterChip(
                        label = source.flag.ifBlank { "线路${index + 1}" },
                        selected = index == state.sourceIndex,
                        fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                        modifier = Modifier.focusProperties { up = playerFocus },
                        onClick = { onSelectSource(index) },
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            TvTheaterChip(
                label = mode.label,
                selected = false,
                fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                modifier = Modifier.focusProperties { up = infoFirstFocus },
                onClick = onToggleEpisodeLayout,
            )
            Spacer(Modifier.width(8.dp))
            TvTheaterChip(
                label = if (gridMode) "横排" else "网格",
                selected = gridMode,
                fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                modifier = Modifier.focusProperties { up = infoFirstFocus },
                onClick = { gridMode = !gridMode },
            )
            Spacer(Modifier.width(8.dp))
            TvTheaterChip(
                label = "定位当前集",
                selected = false,
                fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                modifier = Modifier
                    .focusRequester(controlsFocus)
                    .focusProperties { up = infoFirstFocus },
                onClick = { locateCurrent() },
            )
            Spacer(Modifier.width(8.dp))
            TvTheaterChip(
                label = if (state.reversed) "倒序" else "正序",
                selected = state.reversed,
                fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                modifier = Modifier.focusProperties { up = infoFirstFocus },
                onClick = onToggleReversed,
            )
        }
        Spacer(Modifier.height(10.dp))
        // 底部选集：横排剧照卡 / 网格格
        Box(Modifier.fillMaxWidth().height(148.dp)) {
            if (visible.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (state.detailLoading) "正在加载剧集…" else "本片暂无播放资源",
                        color = sub,
                        fontSize = 14.sp,
                    )
                    if (!state.detailLoading) {
                        Spacer(Modifier.height(10.dp))
                        TvTheaterChip(
                            label = "全局搜索本片",
                            selected = true,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier.focusProperties { up = controlsFocus },
                            onClick = onGlobalSearch,
                        )
                    }
                }
            } else if (gridMode) {
                val columns = 8
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(visible, key = { _, pair -> pair.first }) { pos, pair ->
                        val (index, episode) = pair
                        val meta = state.episodeMeta.getOrNull(index)
                        TvTheaterEpisodeCell(
                            label = mode.episodeLabel(episode, index, meta),
                            selected = index == state.episodeIndex,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier
                                .then(
                                    if (index == state.episodeIndex) {
                                        Modifier.focusRequester(currentEpisodeFocus)
                                    } else {
                                        Modifier
                                    },
                                )
                                .then(
                                    // 只有第一行上键明确回控制行，其余行上下几何移动
                                    if (pos < columns) {
                                        Modifier.focusProperties { up = controlsFocus }
                                    } else {
                                        Modifier
                                    },
                                ),
                            onClick = { onPlay(index) },
                        )
                    }
                }
            } else {
                LazyRow(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    itemsIndexed(visible, key = { _, pair -> pair.first }) { _, pair ->
                        val (index, episode) = pair
                        val meta = state.episodeMeta.getOrNull(index)
                        val still = episode.displayImage.ifBlank {
                            com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(meta?.stillPath, "w300")
                        }.ifBlank { info?.pic.orEmpty() }
                        TvTheaterEpisodeCard(
                            label = mode.episodeLabel(episode, index, meta),
                            still = still,
                            selected = index == state.episodeIndex,
                            resolving = state.resolving && index == state.episodeIndex,
                            fg = fg, sub = sub, chipBg = chipBg, accent = accent,
                            modifier = Modifier
                                .then(
                                    if (index == state.episodeIndex) {
                                        Modifier.focusRequester(currentEpisodeFocus)
                                    } else {
                                        Modifier
                                    },
                                )
                                .focusProperties { up = controlsFocus },
                            onClick = { onPlay(index) },
                        )
                    }
                }
            }
        }
    }
}

/** 剧场版胶囊钮：聚焦粗描边 + 底色，选中强调色 */
@Composable
internal fun TvTheaterChip(
    label: String,
    selected: Boolean,
    fg: Color,
    sub: Color,
    chipBg: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .height(38.dp)
            .clip(shape)
            .background(
                when {
                    focused -> accent.copy(alpha = 0.28f)
                    selected -> accent.copy(alpha = 0.20f)
                    else -> chipBg
                },
            )
            .border(
                width = if (focused) 2.5.dp else if (selected) 1.5.dp else 1.dp,
                color = when {
                    focused -> accent
                    selected -> accent.copy(alpha = 0.8f)
                    else -> sub.copy(alpha = 0.35f)
                },
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected || focused) fg else sub,
            fontSize = 14.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 横排选集剧照卡：16:9 剧照 + 集名，当前集角标 */
@Composable
private fun TvTheaterEpisodeCard(
    label: String,
    still: String,
    selected: Boolean,
    resolving: Boolean,
    fg: Color,
    sub: Color,
    chipBg: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .width(196.dp)
            .clip(shape)
            .background(if (focused) accent.copy(alpha = 0.22f) else chipBg)
            .border(
                width = if (focused) 3.dp else if (selected) 2.dp else 1.dp,
                color = when {
                    focused -> accent
                    selected -> accent.copy(alpha = 0.85f)
                    else -> sub.copy(alpha = 0.30f)
                },
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            if (still.isNotEmpty()) {
                AsyncImage(
                    model = rememberPicModel(still),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selected) {
                Text(
                    if (resolving) "加载中" else "播放中",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.60f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            label,
            color = if (selected || focused) fg else sub,
            fontSize = 13.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
        )
    }
}

/** 网格选集格 */
@Composable
private fun TvTheaterEpisodeCell(
    label: String,
    selected: Boolean,
    fg: Color,
    sub: Color,
    chipBg: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(
                when {
                    focused -> accent.copy(alpha = 0.28f)
                    selected -> accent.copy(alpha = 0.20f)
                    else -> chipBg
                },
            )
            .border(
                width = if (focused) 2.5.dp else if (selected) 1.5.dp else 1.dp,
                color = when {
                    focused -> accent
                    selected -> accent.copy(alpha = 0.8f)
                    else -> sub.copy(alpha = 0.30f)
                },
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected || focused) fg else sub,
            fontSize = 13.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
