package com.github.tvbox.osc.mobile.ui.library

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.FavoriteItem
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.data.LibraryViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode
import com.github.tvbox.osc.mobile.ui.tv.TvFocusIndication
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import java.text.Collator
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sign

/*
 * 播放历史 / 我的收藏的「影院」版式：横屏、竖屏、平板、折叠屏都走这里，按窗口形状切两种主视觉。
 *
 * 一整页只有一条竖向滚动，从上到下：
 *   1. 主视觉（Hero）：整页铺一层焦点影片的海报氛围底（放大、强模糊、缓慢漂移），左边是大片名、
 *      看到第几集、进度、一颗大的「继续播放」；右边是带倒影、微微透视的海报叠层，后排是接下来几部，
 *      每 8 秒自动换一部，换片时海报叠层洗牌、整页氛围色一起换；点后排海报直接切过去，点前排就播放。
 *      往下滚时主视觉视差上移并淡出，顶栏渐渐长出底色。
 *   2. 横向货架：历史是「继续观看」宽卡（模糊海报做底 + 清晰海报 + 剩余时长 + 进度）；
 *      收藏是「片库」站源合集卡（三张海报扇形叠放），点了就按站源筛选。
 *   3. 工具条：筛选 / 排序 + 观看统计。
 *   4. 海报墙：按「今天 / 昨天 / 本周 / 近一个月 / 更早」分段，段头是大字日期。
 * 「管理」进入多选：海报右上角出勾选，底部浮出操作条（全选 / 删除），长按海报也能直接进入。
 * 顶栏的搜索按钮展开成输入框，按片名即时过滤；返回键先退出多选、再清空搜索。
 *
 * 竖屏（窗口高大于宽）：主视觉换成居中的「封面流」——当前那部海报居中、带倒影，前后两部向内侧倾斜
 * 露在两边，左右滑动或点两边的海报切换；片名、看到哪、进度、整行宽的主按钮在海报下面居中排开。
 * 工具条的筛选可横向滑动，统计挪到筛选下面一行；海报墙手机上三列、平板竖放按宽度加列。
 */

// ================================================================ 入口

/** TV 焦点链的请求器集合：历史/收藏共用同一套版式，显式方向链都挂在这里。 */
private class CinemaFocus {
    val back = FocusRequester()
    val search = FocusRequester()
    val manage = FocusRequester()
    val heroPrimary = FocusRequester()
    val heroDelete = FocusRequester()
    val heroPoster = FocusRequester()
    val shelfFirst = FocusRequester()
    val toolbarFirst = FocusRequester()
    val wallFirst = FocusRequester()
}


@Composable
internal fun CinemaHistoryScreen(vm: LibraryViewModel, onBack: () -> Unit, onOpenHistory: (HistoryItem) -> Unit) {
    val state by vm.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, vm) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.loadHistory()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val haptic = LocalHapticFeedback.current
    val gridState = rememberLazyGridState()
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.All) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var heroIndex by rememberSaveable { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
    var posterTarget by remember { mutableStateOf<HistoryItem?>(null) }

    val all = remember(state.history) { state.history.sortedByDescending { it.updateTime }.distinctBy { it.key } }
    val watching = remember(all) { all.filter { it.inProgress } }
    // 主视觉先轮在看的，再补最近看过的
    val pool = remember(all, watching) { (watching + all.filterNot { it.inProgress }).take(HeroMax) }
    val heroAt = if (pool.isEmpty()) 0 else heroIndex.mod(pool.size)
    val searching = query.isNotBlank()
    val visible = remember(all, filter, query) { all.filter { filter.accept(it) && matches(it.vodInfo.name, query) } }
    val sections = remember(visible) { groupByDay(visible) { it.updateTime } }
    val heroVisible = pool.isNotEmpty() && !searching
    // 数据晚到 / 清空搜索后主视觉才插到最前面：列表会按 key 停在原来那一项，这里拉回顶部让主视觉露出来
    var heroShown by rememberSaveable { mutableStateOf(heroVisible) }
    LaunchedEffect(heroVisible) {
        if (heroVisible && !heroShown) gridState.scrollToItem(0)
        heroShown = heroVisible
    }
    val isTv = LocalTvMode.current
    val focus = remember { CinemaFocus() }
    val shelfVisible = !searching && filter == HistoryFilter.All && watching.size >= 2
    val heroDownMod = if (shelfVisible) Modifier.focusProperties { down = focus.shelfFirst } else Modifier
    val toggle: (HistoryItem) -> Unit = { val k = it.key; selected = if (k in selected) selected - k else selected + k }
    val startEdit: (HistoryItem) -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        editing = true
        selected = setOf(it.key)
    }

    // 删掉的条目从选择里剔除；删空了自动退出管理
    LaunchedEffect(all) {
        val keys = all.mapTo(HashSet()) { it.key }
        selected = selected.filterTo(HashSet()) { it in keys }
        if (all.isEmpty()) editing = false
    }
    BackHandler(enabled = editing) { editing = false; selected = emptySet() }
    BackHandler(enabled = !editing && searching) { query = "" }

    CinemaScaffold(
        title = "播放历史",
        subtitle = when {
            editing -> if (selected.isEmpty()) "点选影片，可删除或换海报" else "已选 ${selected.size} 条记录"
            all.isEmpty() -> "看过的影片会按时间排在这里"
            else -> "${all.size} 条记录 · ${watching.size} 部在看"
        },
        ambient = if (heroVisible) pool[heroAt].coverPic else visible.firstOrNull()?.coverPic,
        gridState = gridState,
        heroVisible = heroVisible,
        isEmpty = all.isEmpty(),
        editing = editing,
        query = query,
        onQuery = { query = it },
        searchHint = "搜索看过的影片",
        onBack = onBack,
        onToggleEdit = { editing = !editing; selected = emptySet() },
        onClearAll = { confirmClear = true },
        selectedCount = selected.size,
        totalCount = visible.size,
        onSelectAll = { selected = if (selected.size >= visible.size) emptySet() else visible.mapTo(HashSet()) { it.key } },
        onDeleteSelected = { pendingDelete = all.filter { it.key in selected } },
        onChangeCover = {
            val key = selected.singleOrNull()
            posterTarget = all.firstOrNull { it.key == key }
        },
        focus = focus,
        topDown = if (heroVisible) focus.heroPrimary else focus.wallFirst,
        initialFocus = if (heroVisible) focus.heroPrimary else focus.wallFirst,
        empty = {
            Column(
                modifier = Modifier.horizontalSafePadding().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StatStrip(listOf("累计观看" to formatWatched(state.totalWatchedMs)))
                Spacer(Modifier.height(24.dp))
                CinemaEmpty(Icons.Rounded.History, "还没有播放记录", "播放过的影片会出现在这里，\n下次一点就能从上次停下的地方接着看")
            }
        },
    ) { m ->
        LazyVerticalGrid(
            state = gridState,
            columns = if (m.fixedColumns > 0) GridCells.Fixed(m.fixedColumns) else GridCells.Adaptive(m.cell),
            modifier = Modifier.fillMaxSize().horizontalSafePadding(),
            contentPadding = PaddingValues(start = m.gutter, end = m.gutter, top = if (heroVisible) 0.dp else m.topInset + 8.dp, bottom = m.bottom),
            horizontalArrangement = Arrangement.spacedBy(m.cellGap),
            verticalArrangement = Arrangement.spacedBy(m.rowGap),
        ) {
            if (heroVisible) {
                item(key = "hero", span = FullSpan, contentType = "hero") {
                    CinemaHero(
                        m = m,
                        gridState = gridState,
                        pool = pool,
                        index = heroAt,
                        autoPlay = !editing && !isTv,
                        onIndex = { heroIndex = it },
                        keyOf = { it.key },
                        picOf = { it.coverPic },
                        nameOf = { it.vodInfo.name },
                        onOpenFront = { if (!editing) onOpenHistory(it) },
                        modifier = Modifier.bleed(m.gutter),
                        posterModifier = Modifier.focusRequester(focus.heroPoster).focusProperties {
                            left = focus.heroDelete; up = focus.manage
                        }.then(heroDownMod),
                    ) { item ->
                        HistoryHeroInfo(
                            item, m, onPlay = { onOpenHistory(item) }, onDelete = { pendingDelete = listOf(item) },
                            primaryModifier = if (m.portrait) Modifier else Modifier.focusRequester(focus.heroPrimary).focusProperties {
                                right = focus.heroDelete; up = focus.back
                            }.then(heroDownMod),
                            deleteModifier = if (m.portrait) Modifier else Modifier.focusRequester(focus.heroDelete).focusProperties {
                                left = focus.heroPrimary; right = focus.heroPoster; up = focus.search
                            }.then(heroDownMod),
                        )
                    }
                }
            }
            if (!searching && filter == HistoryFilter.All && watching.size >= 2) {
                item(key = "upnext", span = FullSpan, contentType = "shelf") {
                    Column(Modifier.bleed(m.gutter)) {
                        SectionHeader("继续观看", "还没看完的", "${watching.size} 部", Modifier.padding(horizontal = m.gutter), top = 6.dp)
                        Spacer(Modifier.height(14.dp))
                        LazyRow(
                            contentPadding = PaddingValues(start = m.gutter, end = m.gutter, top = 2.dp, bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (m.compact) 14.dp else 18.dp),
                        ) {
                            itemsIndexed(watching, key = { _, it -> "u:" + it.key }) { idx, item ->
                                UpNextCard(
                                    item, m.compact, onClick = { if (editing) toggle(item) else onOpenHistory(item) },
                                    modifier = (if (idx == 0) Modifier.focusRequester(focus.shelfFirst) else Modifier)
                                        .focusProperties { up = focus.heroPrimary },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "toolbar", span = FullSpan, contentType = "toolbar") {
                val stats = remember(all, state.totalWatchedMs) {
                    val weekStart = System.currentTimeMillis() - 7 * 86_400_000L
                    val sourceCount = all.mapNotNull { it.sourceName?.takeIf { s -> s.isNotBlank() } }.distinct().size
                    listOfNotNull(
                        "本周看过" to "${all.count { it.updateTime >= weekStart }} 部",
                        "累计观看" to formatWatched(state.totalWatchedMs),
                        if (sourceCount > 0) "站源" to "$sourceCount 个" else null,
                    )
                }
                LibraryToolbar(m, top = if (heroVisible) 8.dp else 4.dp, stats = stats, showCompactStats = true) {
                    SegmentRow(
                        HistoryFilter.entries.map { it to "${it.label}  ${all.count(it.accept)}" }, filter, { filter = it },
                        firstModifier = Modifier.focusRequester(focus.toolbarFirst),
                        itemModifier = Modifier.focusProperties {
                            up = if (shelfVisible) focus.shelfFirst else focus.heroPrimary
                        },
                    )
                }
            }
            if (visible.isEmpty()) {
                item(key = "none", span = FullSpan) {
                    NoResults(if (searching) "没有找到「${query.trim()}」" else "这个筛选下没有记录")
                }
            }
            sections.forEachIndexed { sectionIdx, section ->
                item(key = "h:" + section.label, span = FullSpan, contentType = "header") {
                    SectionHeader(section.label, section.hint, "${section.items.size} 部")
                }
                itemsIndexed(section.items, key = { _, it -> "r:" + it.key }, contentType = { _, _ -> "poster" }) { itemIdx, item ->
                    val finished = item.hasProgress && !item.inProgress
                    PosterCard(
                        pic = item.coverPic,
                        name = item.vodInfo.name,
                        title = libraryDisplayTitle(item.vodInfo.name),
                        meta = listOfNotNull(item.watchedText?.let { libraryDisplayTitle(it) }, formatRelativeTime(item.updateTime)).joinToString(" · "),
                        editing = editing,
                        selected = item.key in selected,
                        onClick = { if (editing) toggle(item) else onOpenHistory(item) },
                        onLongClick = { if (editing) toggle(item) else startEdit(item) },
                        modifier = Modifier.animateItem().then(
                            if (sectionIdx == 0 && itemIdx == 0) Modifier.focusRequester(focus.wallFirst) else Modifier
                        ),
                    ) {
                        if (finished) {
                            GlassBadge("已看完", Icons.Rounded.Check, Modifier.align(Alignment.TopStart).padding(8.dp))
                        } else if (item.hasProgress && item.progressRatio >= 0.01f) {
                            Box(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(46.dp)
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)))),
                            )
                            Row(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 9.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) {
                                    ProgressBar(item.progressRatio, MaterialTheme.colorScheme.primary, 3.5.dp, track = Color.White.copy(alpha = 0.28f))
                                }
                                Spacer(Modifier.width(7.dp))
                                Text("${(item.progressRatio * 100).toInt()}%", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ConfirmWide(
            title = "清空播放历史",
            message = "当前接口的 ${all.size} 条记录都会删除，续播位置也一起清掉。此操作不能撤销。",
            confirm = "全部清空",
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                editing = false
                selected = emptySet()
                vm.clearHistory()
            },
        )
    }
    if (pendingDelete.isNotEmpty()) {
        val targets = pendingDelete
        ConfirmWide(
            title = if (targets.size == 1) "删除这条记录" else "删除 ${targets.size} 条记录",
            message = if (targets.size == 1) "「${libraryDisplayTitle(targets[0].vodInfo.name)}」的播放记录和续播位置会一起删除。"
            else "选中的 ${targets.size} 条播放记录和续播位置会一起删除。",
            confirm = "删除",
            onDismiss = { pendingDelete = emptyList() },
            onConfirm = {
                targets.forEach { vm.deleteHistory(it) }
                selected = selected - targets.mapTo(HashSet()) { it.key }
                pendingDelete = emptyList()
            },
        )
    }
    posterTarget?.let { target ->
        PosterOverrideDialog(
            name = target.vodInfo.name.orEmpty(),
            sourceKey = target.vodInfo.sourceKey.orEmpty(),
            vodId = target.vodInfo.id.orEmpty(),
            hasCustomPoster = target.hasCustomPoster,
            onDismiss = { posterTarget = null },
            onChanged = { vm.loadHistory(); vm.loadFavorites() },
        )
    }
}

@Composable
internal fun CinemaFavoriteScreen(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onOpenItem: (VodItem) -> Unit,
    tmdbMatchAvailable: Boolean = false,
    onMatchTmdb: ((FavoriteItem) -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    LaunchedEffect(Unit) { vm.loadFavorites() }
    val haptic = LocalHapticFeedback.current
    val gridState = rememberLazyGridState()
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var byName by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var heroIndex by rememberSaveable { mutableIntStateOf(0) }
    var heroMenuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<List<FavoriteItem>>(emptyList()) }
    var posterTarget by remember { mutableStateOf<FavoriteItem?>(null) }
    var renameTarget by remember { mutableStateOf<FavoriteItem?>(null) }

    val all = remember(state.favorites) { state.favorites.sortedByDescending { it.updateTime } }
    val singleSelected = remember(all, selected) {
        selected.singleOrNull()?.let { key -> all.firstOrNull { it.key == key } }
    }
    val canMatchTmdb = tmdbMatchAvailable && onMatchTmdb != null
    val sources = remember(all) {
        all.groupBy { it.sourceLabel }.map { (name, items) -> SourceGroup(name, items) }.sortedByDescending { it.items.size }
    }
    // 筛选的站源被删光了就回到全部
    LaunchedEffect(sources) { if (source != null && sources.none { it.name == source }) source = null }
    val collator = remember { Collator.getInstance(Locale.CHINA) }
    val searching = query.isNotBlank()
    val visible = remember(all, source, byName, query) {
        all.filter { (source == null || it.sourceLabel == source) && matches(it.name, query) }
            .let { list -> if (byName) list.sortedWith(compareBy(collator) { f: FavoriteItem -> libraryDisplayTitle(f.name) }) else list }
    }
    val sections = remember(visible, byName) {
        if (byName) listOf(DaySection("", "", visible)) else groupByDay(visible) { it.updateTime }
    }
    val pool = remember(all) { all.take(HeroMax) }
    val freshKeys = remember(all) {
        val now = System.currentTimeMillis()
        all.take(3).filter { now - it.updateTime < 3 * 86_400_000L }.mapTo(HashSet()) { it.key }
    }
    val heroAt = if (pool.isEmpty()) 0 else heroIndex.mod(pool.size)
    val heroVisible = pool.isNotEmpty() && !searching
    // 数据晚到 / 清空搜索后主视觉才插到最前面：列表会按 key 停在原来那一项，这里拉回顶部让主视觉露出来
    var heroShown by rememberSaveable { mutableStateOf(heroVisible) }
    LaunchedEffect(heroVisible) {
        if (heroVisible && !heroShown) gridState.scrollToItem(0)
        heroShown = heroVisible
    }
    val isTv = LocalTvMode.current
    val focus = remember { CinemaFocus() }
    val shelfVisible = !searching && sources.size >= 2
    val heroDownMod = if (shelfVisible) Modifier.focusProperties { down = focus.shelfFirst } else Modifier
    val open: (FavoriteItem) -> Unit = { onOpenItem(it.vodItem) }
    val toggle: (FavoriteItem) -> Unit = { val k = it.key; selected = if (k in selected) selected - k else selected + k }
    val startEdit: (FavoriteItem) -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        editing = true
        selected = setOf(it.key)
    }

    LaunchedEffect(all) {
        val keys = all.mapTo(HashSet()) { it.key }
        selected = selected.filterTo(HashSet()) { it in keys }
        if (all.isEmpty()) editing = false
    }
    BackHandler(enabled = editing) { editing = false; selected = emptySet() }
    BackHandler(enabled = !editing && searching) { query = "" }

    CinemaScaffold(
        title = "我的收藏",
        subtitle = when {
            editing -> if (selected.isEmpty()) "点选影片，可改名、换海报或移除" else "已选 ${selected.size} 部"
            all.isEmpty() -> "在详情页点按爱心，喜欢的影片会出现在这里"
            else -> "${all.size} 部影片 · 来自 ${sources.size} 个站源"
        },
        ambient = if (heroVisible) pool[heroAt].pic else visible.firstOrNull()?.pic,
        gridState = gridState,
        heroVisible = heroVisible,
        isEmpty = all.isEmpty(),
        editing = editing,
        query = query,
        onQuery = { query = it },
        searchHint = "搜索收藏的影片",
        onBack = onBack,
        onToggleEdit = { editing = !editing; selected = emptySet() },
        onClearAll = { confirmClear = true },
        selectedCount = selected.size,
        totalCount = visible.size,
        onSelectAll = { selected = if (selected.size >= visible.size) emptySet() else visible.mapTo(HashSet()) { it.key } },
        onDeleteSelected = { pendingDelete = all.filter { it.key in selected } },
        onRename = { singleSelected?.let { renameTarget = it } },
        onChangeCover = { singleSelected?.let { posterTarget = it } },
        onMatchTmdb = if (canMatchTmdb) {
            {
                singleSelected?.let { target ->
                    editing = false
                    selected = emptySet()
                    onMatchTmdb.invoke(target)
                }
            }
        } else null,
        matchTmdbLabel = if (singleSelected?.hasTmdbMatch == true) "改匹配" else "匹配 TMDB",
        focus = focus,
        topDown = if (shelfVisible) focus.shelfFirst else focus.heroPoster,
        initialFocus = if (shelfVisible) focus.shelfFirst else focus.heroPoster,
        empty = { CinemaEmpty(Icons.Rounded.FavoriteBorder, "还没有收藏", "在详情页点按爱心，\n喜欢的影片会收进这面海报墙") },
    ) { m ->
        LazyVerticalGrid(
            state = gridState,
            columns = if (m.fixedColumns > 0) GridCells.Fixed(m.fixedColumns) else GridCells.Adaptive(m.cell),
            modifier = Modifier.fillMaxSize().horizontalSafePadding().testTag("favorite-grid"),
            contentPadding = PaddingValues(start = m.gutter, end = m.gutter, top = if (heroVisible) 0.dp else m.topInset + 8.dp, bottom = m.bottom),
            horizontalArrangement = Arrangement.spacedBy(m.cellGap),
            verticalArrangement = Arrangement.spacedBy(m.rowGap),
        ) {
            if (heroVisible) {
                item(key = "hero", span = FullSpan, contentType = "hero") {
                    CinemaHero(
                        m = m,
                        gridState = gridState,
                        pool = pool,
                        index = heroAt,
                        autoPlay = !editing && !isTv && !heroMenuOpen && renameTarget == null && posterTarget == null && pendingDelete.isEmpty() && !confirmClear,
                        onIndex = { heroIndex = it },
                        keyOf = { it.key },
                        picOf = { it.pic },
                        nameOf = { it.name },
                        onOpenFront = { if (!editing) open(it) },
                        modifier = Modifier.bleed(m.gutter),
                        posterModifier = Modifier.focusRequester(focus.heroPoster).focusProperties {
                            left = focus.heroDelete; up = focus.manage
                        }.then(heroDownMod),
                    ) { item ->
                        FavoriteHeroInfo(
                            item = item,
                            total = all.size,
                            m = m,
                            onOpen = { open(item) },
                            onDelete = { pendingDelete = listOf(item) },
                            onRename = { renameTarget = item },
                            onChangeCover = { posterTarget = item },
                            onMatchTmdb = if (canMatchTmdb) { { onMatchTmdb.invoke(item) } } else null,
                            onMenuOpenChange = { heroMenuOpen = it },
                            primaryModifier = if (m.portrait) Modifier else Modifier.focusRequester(focus.heroPrimary).focusProperties {
                                right = focus.heroDelete; up = focus.back
                            }.then(heroDownMod),
                            deleteModifier = if (m.portrait) Modifier else Modifier.focusRequester(focus.heroDelete).focusProperties {
                                left = focus.heroPrimary; right = focus.heroPoster; up = focus.search
                            }.then(heroDownMod),
                        )
                    }
                }
            }
            if (!searching && sources.size >= 2) {
                item(key = "sources", span = FullSpan, contentType = "shelf") {
                    Column(Modifier.bleed(m.gutter)) {
                        SectionHeader("片库", "按站源浏览", "${sources.size} 个站源", Modifier.padding(horizontal = m.gutter), top = 6.dp)
                        Spacer(Modifier.height(14.dp))
                        LazyRow(
                            contentPadding = PaddingValues(start = m.gutter, end = m.gutter, top = 2.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            item(key = "all") {
                                CollectionCard(
                                    "全部收藏", all.size, all.take(3).map { it.pic to it.name }, source == null, m.compact,
                                    modifier = Modifier.focusRequester(focus.shelfFirst)
                                        .focusProperties { up = focus.heroPrimary },
                                ) { source = null }
                            }
                            items(sources, key = { "s:" + it.name }) { g ->
                                CollectionCard(
                                    g.name, g.items.size, g.items.take(3).map { it.pic to it.name }, source == g.name, m.compact,
                                    modifier = Modifier.focusProperties { up = focus.heroPrimary },
                                ) {
                                    source = if (source == g.name) null else g.name
                                }
                            }
                        }
                    }
                }
            }
            item(key = "toolbar", span = FullSpan, contentType = "toolbar") {
                val stats = remember(all, sources) {
                    val monthStart = System.currentTimeMillis() - 30 * 86_400_000L
                    listOf(
                        "收藏" to "${all.size} 部",
                        "近 30 天新增" to "${all.count { it.updateTime >= monthStart }} 部",
                        "站源" to "${sources.count { it.name != "未知站源" }.coerceAtLeast(1)} 个",
                    )
                }
                LibraryToolbar(m, top = if (heroVisible) 8.dp else 4.dp, stats = stats) {
                    SegmentRow(
                        listOf(false to "最近添加", true to "按名称"), byName, { byName = it },
                        firstModifier = Modifier.focusRequester(focus.toolbarFirst),
                        itemModifier = Modifier.focusProperties {
                            up = if (shelfVisible) focus.shelfFirst else focus.heroPrimary
                        },
                    )
                    source?.let { s ->
                        Spacer(Modifier.width(12.dp))
                        ClosableChip(s) { source = null }
                    }
                }
            }
            if (visible.isEmpty()) {
                item(key = "none", span = FullSpan) {
                    NoResults(if (searching) "没有找到「${query.trim()}」" else "这个站源下没有收藏")
                }
            }
            sections.forEachIndexed { sectionIdx, section ->
                if (section.label.isNotEmpty()) {
                    item(key = "h:" + section.label, span = FullSpan, contentType = "header") {
                        SectionHeader(section.label, section.hint, "${section.items.size} 部")
                    }
                }
                itemsIndexed(section.items, key = { _, it -> it.key }, contentType = { _, _ -> "poster" }) { itemIdx, item ->
                    // 「新」只标最近加的三部（且在三天内），全是新的时不满屏都是角标
                    val fresh = item.key in freshKeys
                    PosterCard(
                        pic = item.pic,
                        name = item.name,
                        title = libraryDisplayTitle(item.name),
                        meta = listOfNotNull(item.knownSource, formatRelativeTime(item.updateTime)).joinToString(" · "),
                        editing = editing,
                        selected = item.key in selected,
                        onClick = { if (editing) toggle(item) else open(item) },
                        onLongClick = { if (editing) toggle(item) else startEdit(item) },
                        modifier = Modifier.animateItem().testTag("favorite-card-${item.vodId}").then(
                            if (sectionIdx == 0 && itemIdx == 0) Modifier.focusRequester(focus.wallFirst) else Modifier
                        ),
                    ) {
                        if (fresh && !editing) AccentBadge("新", Modifier.align(Alignment.TopStart).padding(8.dp))
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ConfirmWide(
            title = "清空收藏",
            message = "全部 ${all.size} 部收藏都会移除。此操作不能撤销。",
            confirm = "全部清空",
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                editing = false
                selected = emptySet()
                vm.clearFavorites()
            },
        )
    }
    if (pendingDelete.isNotEmpty()) {
        val targets = pendingDelete
        ConfirmWide(
            title = if (targets.size == 1) "取消收藏" else "移除 ${targets.size} 部收藏",
            message = if (targets.size == 1) "把「${libraryDisplayTitle(targets[0].name)}」从收藏里移除？" else "选中的 ${targets.size} 部影片会从收藏里移除。",
            confirm = "移除",
            onDismiss = { pendingDelete = emptyList() },
            onConfirm = {
                targets.forEach { vm.deleteFavorite(it) }
                selected = selected - targets.mapTo(HashSet()) { it.key }
                pendingDelete = emptyList()
            },
        )
    }
    posterTarget?.let { target ->
        PosterOverrideDialog(
            name = target.name,
            sourceKey = target.sourceKey,
            vodId = target.vodId,
            hasCustomPoster = target.hasCustomPoster,
            onDismiss = { posterTarget = null },
            onChanged = { vm.loadFavorites(); vm.loadHistory() },
        )
    }
    renameTarget?.let { target ->
        FavoriteRenameDialog(
            currentName = target.name,
            onDismiss = { renameTarget = null },
            onSave = { newName, done -> vm.renameFavorite(target, newName, done) },
        )
    }
}

// ================================================================ 骨架

private const val HeroMax = 6
private const val HeroIntervalMs = 8000
private val TopBarHeight = 64.dp
private val FullSpan: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/** 版式尺寸：按窗口高度定主视觉高度，矮屏（手机横放）走紧凑档 */
@Immutable
private data class CinemaMetrics(
    val topInset: Dp,
    val heroHeight: Dp,
    val gutter: Dp,
    val compact: Boolean,
    /** 主视觉够高：片名两行、显示简介和标签 */
    val tall: Boolean,
    /** 竖屏：封面流主视觉 + 居中信息 */
    val portrait: Boolean,
    /** 竖屏封面流的海报高度（横屏按 heroHeight 算） */
    val posterHeight: Dp,
    /** 海报墙固定列数，0 = 按 [cell] 自适应。手机被压到 360dp 宽，自适应只排得下两列，竖屏固定三列 */
    val fixedColumns: Int,
    val cell: Dp,
    val cellGap: Dp,
    val rowGap: Dp,
    val bottom: Dp,
)

@Composable
private fun CinemaScaffold(
    title: String,
    subtitle: String,
    ambient: String?,
    gridState: LazyGridState,
    heroVisible: Boolean,
    isEmpty: Boolean,
    editing: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    searchHint: String,
    onBack: () -> Unit,
    onToggleEdit: () -> Unit,
    onClearAll: () -> Unit,
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onRename: (() -> Unit)? = null,
    onChangeCover: (() -> Unit)? = null,
    onMatchTmdb: (() -> Unit)? = null,
    matchTmdbLabel: String = "匹配 TMDB",
    focus: CinemaFocus,
    topDown: FocusRequester,
    initialFocus: FocusRequester,
    empty: @Composable () -> Unit,
    content: @Composable (CinemaMetrics) -> Unit,
) {
    val isTv = LocalTvMode.current
    // TV 打开页面焦点直接落到主操作/第一张卡，数据晚到就重试几轮
    LaunchedEffect(isTv, isEmpty, initialFocus) {
        if (!isTv || isEmpty) return@LaunchedEffect
        repeat(12) {
            delay(150)
            if (runCatching { initialFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    // 整页自己画底：壁纸开着也用原主题配色，海报氛围底才有统一的底色可压
    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        BoxWithConstraints(Modifier.fillMaxSize().background(scheme.background)) {
            val topInset = statusTop + TopBarHeight
            val portrait = maxHeight > maxWidth
            val m = remember(topInset, maxWidth, maxHeight, navBottom) {
                if (portrait) {
                    // 竖屏：手机三列海报墙；平板竖放海报更大、列更多
                    val narrow = maxWidth < 600.dp
                    val poster = minOf(maxWidth * (if (narrow) 0.50f else 0.40f) * 1.5f, (maxHeight - topInset) * 0.36f)
                        .coerceIn(180.dp, 480.dp)
                    CinemaMetrics(
                        topInset = topInset,
                        heroHeight = poster + 300.dp,
                        gutter = if (narrow) 20.dp else 32.dp,
                        compact = narrow,
                        tall = false,
                        portrait = true,
                        posterHeight = poster,
                        fixedColumns = if (narrow) 3 else 0,
                        cell = if (narrow) 104.dp else 132.dp,
                        cellGap = if (narrow) 12.dp else 18.dp,
                        rowGap = if (narrow) 18.dp else 24.dp,
                        bottom = navBottom + 112.dp,
                    )
                } else {
                    val hero = ((maxHeight - topInset) * 0.72f).coerceIn(250.dp, 540.dp)
                    val compact = hero < 340.dp || maxWidth < 760.dp
                    CinemaMetrics(
                        topInset = topInset,
                        heroHeight = hero,
                        gutter = if (compact) 24.dp else 40.dp,
                        compact = compact,
                        tall = hero >= 460.dp,
                        portrait = false,
                        posterHeight = hero * (if (compact) 0.74f else 0.72f),
                        fixedColumns = 0,
                        cell = if (compact) 118.dp else 148.dp,
                        cellGap = if (compact) 14.dp else 22.dp,
                        rowGap = if (compact) 20.dp else 26.dp,
                        bottom = navBottom + 112.dp,
                    )
                }
            }
            val hero = m.heroHeight
            val thresholdPx = with(density) { if (heroVisible) (hero * 0.6f).toPx() else 56.dp.toPx() }
            val collapse = remember(gridState, thresholdPx) {
                derivedStateOf {
                    if (gridState.firstVisibleItemIndex > 0) 1f
                    else (gridState.firstVisibleItemScrollOffset / thresholdPx).coerceIn(0f, 1f)
                }
            }

            AmbientBackdrop(ambient, collapse, m.portrait)
            if (isEmpty) {
                Box(Modifier.fillMaxSize().padding(top = topInset), contentAlignment = Alignment.Center) { empty() }
            } else {
                content(m)
            }
            CinemaTopBar(
                title = title,
                subtitle = subtitle,
                collapse = collapse,
                editing = editing,
                showTools = !isEmpty,
                query = query,
                onQuery = onQuery,
                searchHint = searchHint,
                compact = m.compact,
                portrait = m.portrait,
                gutter = m.gutter,
                statusTop = statusTop,
                onBack = onBack,
                onToggleEdit = onToggleEdit,
                onClearAll = onClearAll,
                focus = focus,
                topDown = topDown,
            )
            SelectionDock(
                visible = editing && !isEmpty,
                count = selectedCount,
                total = totalCount,
                onSelectAll = onSelectAll,
                onDelete = onDeleteSelected,
                onRename = onRename,
                onChangeCover = onChangeCover,
                onMatchTmdb = onMatchTmdb,
                matchTmdbLabel = matchTmdbLabel,
            )
        }
    }
}

/** 氛围底：焦点影片的海报放大、强模糊、缓慢漂移地铺满整页，再压一层底色；换片时整页一起换色 */
@Composable
private fun AmbientBackdrop(pic: String?, collapse: State<Float>, portrait: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val bg = scheme.background
    val accent = scheme.primary
    val dark = bg.luminance() < 0.4f
    val blurOk = Build.VERSION.SDK_INT >= 31
    val drift = rememberInfiniteTransition(label = "ambientDrift")
    val t by drift.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(28_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "ambientT",
    )
    Crossfade(targetState = pic, animationSpec = tween(900), label = "ambient") { url ->
        if (!url.isNullOrBlank()) {
            AsyncImage(
                // 低于 Android 12 没有实时模糊：解码成极小的图再拉大，本身就是柔的
                model = rememberPicModel(url, sizePx = if (blurOk) 120 else 28),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = 1.18f + 0.10f * t
                        scaleX = s
                        scaleY = s
                        translationX = (t - 0.5f) * size.width * 0.05f
                        translationY = (0.5f - t) * size.height * 0.03f
                        alpha = 1f
                    }
                    .then(if (blurOk) Modifier.blur(80.dp) else Modifier),
            )
        }
    }
    Box(
        Modifier.fillMaxSize().drawBehind {
            if (portrait) {
                // 竖屏：海报那一截透出氛围色，往下到片名处压暗托字，再到海报墙变成实底
                drawRect(bg.copy(alpha = if (dark) 0.32f else 0.24f))
                drawRect(
                    Brush.verticalGradient(
                        0f to bg.copy(alpha = 0.30f),
                        0.18f to Color.Transparent,
                        0.40f to bg.copy(alpha = 0.40f),
                        0.62f to bg.copy(alpha = 0.86f),
                        0.80f to bg,
                        1f to bg,
                    ),
                )
            } else {
                // 底色整体压一层 + 左侧加重托住片名 + 往下渐变成实底托住海报墙
                drawRect(bg.copy(alpha = if (dark) 0.30f else 0.20f))
                drawRect(
                    Brush.horizontalGradient(
                        0f to bg.copy(alpha = if (dark) 0.70f else 0.74f),
                        0.42f to bg.copy(alpha = if (dark) 0.30f else 0.34f),
                        0.70f to Color.Transparent,
                        1f to Color.Transparent,
                    ),
                )
                drawRect(
                    Brush.verticalGradient(
                        0f to bg.copy(alpha = 0.25f),
                        0.30f to Color.Transparent,
                        0.62f to bg.copy(alpha = 0.55f),
                        0.85f to bg.copy(alpha = 0.92f),
                        1f to bg,
                    ),
                )
            }
            drawRect(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = if (dark) 0.14f else 0.08f), Color.Transparent),
                    center = if (portrait) Offset(size.width * 0.5f, size.height * 0.20f) else Offset(size.width * 0.80f, size.height * 0.16f),
                    radius = size.maxDimension * (if (portrait) 0.42f else 0.55f),
                ),
            )
            // 滚下去以后氛围底再暗一档，海报墙更清楚
            val c = collapse.value
            if (c > 0f) drawRect(bg.copy(alpha = 0.45f * c))
        },
    )
}

@Composable
private fun BoxScope.CinemaTopBar(
    title: String,
    subtitle: String,
    collapse: State<Float>,
    editing: Boolean,
    showTools: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    searchHint: String,
    compact: Boolean,
    portrait: Boolean,
    gutter: Dp,
    statusTop: Dp,
    onBack: () -> Unit,
    onToggleEdit: () -> Unit,
    onClearAll: () -> Unit,
    focus: CinemaFocus,
    topDown: FocusRequester,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = scheme.background
    val line = scheme.outlineVariant
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(statusTop + TopBarHeight)
            .drawBehind {
                // 底色连状态栏那一截一起盖住，滚上去的海报不会从状态栏底下透出来
                val a = collapse.value
                if (a > 0f) {
                    drawRect(bg.copy(alpha = 0.97f * a))
                    drawRect(line.copy(alpha = 0.40f * a), topLeft = Offset(0f, size.height - 1f), size = Size(size.width, 1f))
                }
            }
            .padding(top = statusTop),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(TopBarHeight)
                .horizontalSafePadding()
                .padding(start = gutter - 6.dp, end = gutter - 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack,
                modifier = Modifier.focusRequester(focus.back).focusProperties { down = topDown },
            )
            Spacer(Modifier.width(14.dp))
            var searchOpen by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
            val searchWidth by animateDpAsState(
                if (searchOpen) (if (compact) 220.dp else 280.dp) else 44.dp,
                tween(320, easing = FastOutSlowInEasing),
                label = "searchW",
            )
            // 竖屏屏宽不够：搜索展开时收起标题，输入框占满中间
            val searchFills = portrait && searchOpen && showTools && !editing
            if (searchFills) {
                SearchPill(
                    query, onQuery, searchHint, true, { searchOpen = it },
                    Modifier.weight(1f).focusRequester(focus.search).focusProperties { down = topDown },
                )
                Spacer(Modifier.width(10.dp))
                TextPill(
                    "管理", onToggleEdit, PillStyle.Glass,
                    modifier = Modifier.focusRequester(focus.manage).focusProperties { down = topDown },
                )
            } else {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onBackground, letterSpacing = (-0.3).sp, maxLines = 1)
                    AnimatedContent(
                        targetState = subtitle,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                        label = "subtitle",
                    ) { text ->
                        Text(text, fontSize = 12.5.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (showTools) {
                    AnimatedContent(
                        targetState = editing,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                        label = "topTools",
                    ) { edit ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (edit) {
                                TextPill(
                                    "清空全部", onClearAll, PillStyle.DangerGhost,
                                    modifier = Modifier.focusProperties { down = topDown },
                                )
                                Spacer(Modifier.width(10.dp))
                                TextPill(
                                    "完成", onToggleEdit, PillStyle.Filled,
                                    modifier = Modifier.focusRequester(focus.manage).focusProperties { down = topDown },
                                )
                            } else {
                                SearchPill(
                                    query, onQuery, searchHint, searchOpen, { searchOpen = it },
                                    Modifier.width(searchWidth).focusRequester(focus.search)
                                        .focusProperties { down = topDown },
                                )
                                Spacer(Modifier.width(10.dp))
                                TextPill(
                    "管理", onToggleEdit, PillStyle.Glass,
                    modifier = Modifier.focusRequester(focus.manage).focusProperties { down = topDown },
                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 多选时底部浮出的操作条 */
@Composable
private fun BoxScope.SelectionDock(
    visible: Boolean,
    count: Int,
    total: Int,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit,
    onRename: (() -> Unit)? = null,
    onChangeCover: (() -> Unit)? = null,
    onMatchTmdb: (() -> Unit)? = null,
    matchTmdbLabel: String = "匹配 TMDB",
) {
    val scheme = MaterialTheme.colorScheme
    val singleActions = if (count == 1) {
        buildList {
            onRename?.let { add(Triple("改名", "selection-dock-rename", it)) }
            onChangeCover?.let { add(Triple("换海报", "selection-dock-cover", it)) }
            onMatchTmdb?.let { add(Triple(matchTmdbLabel, "selection-dock-tmdb", it)) }
        }
    } else {
        emptyList()
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 22.dp),
        enter = slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it * 2 } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(240)) { it * 2 } + fadeOut(tween(160)),
    ) {
        if (singleActions.size >= 2) {
            val dockShape = RoundedCornerShape(26.dp)
            Column(
                Modifier
                    .shadow(28.dp, dockShape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.45f))
                    .clip(dockShape)
                    .background(scheme.surfaceContainerHigh)
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), dockShape)
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    singleActions.forEach { (label, tag, action) ->
                        TextPill(
                            text = label,
                            onClick = action,
                            style = PillStyle.Glass,
                            height = 40.dp,
                            horizontalPadding = 14.dp,
                            modifier = Modifier.testTag(tag),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedContent(targetState = count, label = "dockCount") { c ->
                        Text(
                            if (c == 0) "点选海报" else "已选 $c 项",
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    TextPill(if (total > 0 && count >= total) "取消全选" else "全选", onSelectAll, PillStyle.Glass, height = 40.dp, horizontalPadding = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    TextPill("删除", onDelete, PillStyle.Danger, enabled = count > 0, height = 40.dp, horizontalPadding = 16.dp)
                }
            }
        } else {
            Row(
                Modifier
                    .shadow(28.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.45f))
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHigh)
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), CircleShape)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(targetState = count, label = "dockCount") { c ->
                    Text(
                        if (c == 0) "点选海报" else "已选 $c 项",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
                TextPill(if (total > 0 && count >= total) "取消全选" else "全选", onSelectAll, PillStyle.Glass)
                Spacer(Modifier.width(6.dp))
                singleActions.singleOrNull()?.let { (label, tag, action) ->
                    TextPill(label, action, PillStyle.Glass, modifier = Modifier.testTag(tag))
                    Spacer(Modifier.width(6.dp))
                }
                TextPill("删除", onDelete, PillStyle.Danger, enabled = count > 0)
            }
        }
    }
}

// ================================================================ 主视觉

@Composable
private fun <T> CinemaHero(
    m: CinemaMetrics,
    gridState: LazyGridState,
    pool: List<T>,
    index: Int,
    autoPlay: Boolean,
    onIndex: (Int) -> Unit,
    keyOf: (T) -> String,
    picOf: (T) -> String?,
    nameOf: (T) -> String?,
    onOpenFront: (T) -> Unit,
    modifier: Modifier = Modifier,
    posterModifier: Modifier = Modifier,
    info: @Composable (T) -> Unit,
) {
    val density = LocalDensity.current
    val heroH = m.topInset + m.heroHeight
    val heroPx = with(density) { heroH.toPx() }
    val progress = remember { Animatable(0f) }
    val latestOnIndex by rememberUpdatedState(onIndex)
    // 自动轮换：圆点里的进度条走满就换下一部；管理模式下停住
    LaunchedEffect(index, autoPlay, pool.size) {
        if (!autoPlay || pool.size < 2) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(HeroIntervalMs, easing = LinearEasing))
        latestOnIndex((index + 1) % pool.size)
    }
    // 整块主视觉都能左右滑动换片（竖直方向照常滚动页面）
    val n = pool.size
    val swipe = modifier.heroSwipe { d -> if (n > 1) latestOnIndex(((index + d) % n + n) % n) }
    if (m.portrait) {
        PortraitHero(m, gridState, pool, index, progress, onIndex, keyOf, picOf, nameOf, onOpenFront, swipe, posterModifier, info)
    } else {
        LandscapeHero(m, gridState, heroH, heroPx, pool, index, progress, onIndex, keyOf, picOf, nameOf, onOpenFront, swipe, posterModifier, info)
    }
}

@Composable
private fun <T> LandscapeHero(
    m: CinemaMetrics,
    gridState: LazyGridState,
    heroH: Dp,
    heroPx: Float,
    pool: List<T>,
    index: Int,
    progress: Animatable<Float, AnimationVector1D>,
    onIndex: (Int) -> Unit,
    keyOf: (T) -> String,
    picOf: (T) -> String?,
    nameOf: (T) -> String?,
    onOpenFront: (T) -> Unit,
    modifier: Modifier,
    posterModifier: Modifier,
    info: @Composable (T) -> Unit,
) {
    val posterH = m.posterHeight
    val reflection = posterH * (if (m.compact) 0.12f else 0.20f)
    Box(
        modifier
            .fillMaxWidth()
            .height(heroH)
            .clipToBounds(),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // 视差：内容比页面滚得慢、在主视觉框里往下沉并淡出，框外的部分裁掉，不会压到下面的工具条
                    val off = if (gridState.firstVisibleItemIndex == 0) gridState.firstVisibleItemScrollOffset.toFloat() else heroPx
                    translationY = off * 0.45f
                    alpha = (1f - off / (heroPx * 0.62f)).coerceIn(0f, 1f)
                }
                .padding(start = m.gutter, end = m.gutter, top = m.topInset, bottom = if (m.compact) 6.dp else 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            // 轮换圆点和主按钮同一行、贴在文字区右下角，不再单独占一行高度
            Box(Modifier.weight(1f).padding(end = if (m.compact) 20.dp else 48.dp, bottom = reflection + 8.dp)) {
                AnimatedContent(
                    targetState = pool[index],
                    contentKey = { keyOf(it) },
                    transitionSpec = {
                        (fadeIn(tween(520, delayMillis = 140)) + slideInVertically(tween(560, delayMillis = 140, easing = FastOutSlowInEasing)) { it / 12 }) togetherWith
                            fadeOut(tween(220))
                    },
                    label = "heroInfo",
                ) { item -> info(item) }
                if (pool.size > 1) {
                    Box(Modifier.align(Alignment.BottomEnd).height(if (m.compact) 44.dp else 54.dp), contentAlignment = Alignment.Center) {
                        HeroDots(pool.size, index, progress, onIndex)
                    }
                }
            }
            PosterStack(pool, index, keyOf, picOf, nameOf, posterH, reflection, onSelect = onIndex, onOpenFront = onOpenFront, frontModifier = posterModifier)
        }
    }
}

/**
 * 竖屏主视觉：上面是封面流（当前海报居中，前后两部向内侧倾斜露在两边，左右滑动切换），
 * 下面片名、进度、主按钮居中排开，最底下是轮换圆点。
 */
@Composable
private fun <T> PortraitHero(
    m: CinemaMetrics,
    gridState: LazyGridState,
    pool: List<T>,
    index: Int,
    progress: Animatable<Float, AnimationVector1D>,
    onIndex: (Int) -> Unit,
    keyOf: (T) -> String,
    picOf: (T) -> String?,
    nameOf: (T) -> String?,
    onOpenFront: (T) -> Unit,
    modifier: Modifier,
    posterModifier: Modifier,
    info: @Composable (T) -> Unit,
) {
    var heroPx by remember { mutableIntStateOf(1) }
    val n = pool.size
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { heroPx = it.height.coerceAtLeast(1) }
            .clipToBounds(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val off = if (gridState.firstVisibleItemIndex == 0) gridState.firstVisibleItemScrollOffset.toFloat() else heroPx.toFloat()
                    translationY = off * 0.45f
                    alpha = (1f - off / (heroPx * 0.62f)).coerceIn(0f, 1f)
                }
                .padding(top = m.topInset + 6.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CoverFlow(
                pool = pool,
                index = index,
                keyOf = keyOf,
                picOf = picOf,
                nameOf = nameOf,
                posterHeight = m.posterHeight,
                reflection = m.posterHeight * 0.12f,
                onSelect = onIndex,
                onOpenFront = onOpenFront,
                frontModifier = posterModifier,
            )
            Spacer(Modifier.height(10.dp))
            // Adjacent slides may have different title lengths, metadata and progress rows.
            // Reserve the tallest slide and place only the current one so the grid never moves.
            Layout(
                modifier = Modifier.fillMaxWidth().padding(horizontal = m.gutter),
                content = {
                    pool.forEachIndexed { slide, item -> key(keyOf(item)) {
                        val semantics = if (slide == index) Modifier else Modifier.clearAndSetSemantics { }
                        Box(semantics) { info(item) }
                    } }
                },
            ) { measurables, constraints ->
                val slides = measurables.map { it.measure(constraints) }
                val height = slides.maxOf { it.height }
                val active = slides[index]
                layout(constraints.maxWidth, height) {
                    active.placeRelative((constraints.maxWidth - active.width) / 2, height - active.height)
                }
            }
            if (n > 1) {
                Spacer(Modifier.height(6.dp))
                HeroDots(n, index, progress, onIndex)
            }
        }
    }
}

/** 封面流关键帧：位置 -2（左侧隐藏）、-1（左）、0（居中）、1（右）、2（右侧隐藏） */
private val FlowX = floatArrayOf(-1.12f, -0.66f, 0f, 0.66f, 1.12f)
private val FlowScale = floatArrayOf(0.62f, 0.80f, 1f, 0.80f, 0.62f)
private val FlowAlpha = floatArrayOf(0f, 0.9f, 1f, 0.9f, 0f)
private val FlowRot = floatArrayOf(34f, 24f, 0f, -24f, -34f)
private val FlowDim = floatArrayOf(0.60f, 0.38f, 0f, 0.38f, 0.60f)

private fun flowLerp(p: Float, v: FloatArray): Float {
    val c = p.coerceIn(-2f, 2f) + 2f
    val i = c.toInt().coerceAtMost(3)
    val f = c - i
    return v[i] + (v[i + 1] - v[i]) * f
}

@Composable
private fun <T> CoverFlow(
    pool: List<T>,
    index: Int,
    keyOf: (T) -> String,
    picOf: (T) -> String?,
    nameOf: (T) -> String?,
    posterHeight: Dp,
    reflection: Dp,
    onSelect: (Int) -> Unit,
    onOpenFront: (T) -> Unit,
    frontModifier: Modifier = Modifier,
) {
    val n = pool.size
    val w = posterHeight * (2f / 3f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(posterHeight + 8.dp + reflection),
        contentAlignment = Alignment.TopCenter,
    ) {
        pool.forEachIndexed { i, item ->
            key(keyOf(item)) {
                val d = ((i - index) % n + n) % n
                val signed = if (d > n / 2) d - n else d
                val target = signed.coerceIn(-2, 2).toFloat()
                val pos = remember { Animatable(target) }
                LaunchedEffect(target) {
                    // 从一侧换到另一侧（转了一圈）：先从当前那侧淡出，再从另一侧进来，不从中间穿过
                    val cur = pos.value
                    if (cur * target < 0f && abs(target - cur) >= 1.5f) {
                        pos.animateTo(sign(cur) * 2f, tween(320, easing = FastOutSlowInEasing))
                        pos.snapTo(sign(target) * 2f)
                    }
                    pos.animateTo(target, tween(640, easing = FastOutSlowInEasing))
                }
                val p = pos.value
                if (abs(p) < 1.995f || abs(target) < 2f) {
                    StackPoster(
                        pic = picOf(item),
                        name = nameOf(item),
                        width = w,
                        height = posterHeight,
                        reflection = reflection,
                        pos = pos,
                        flow = true,
                        onClick = { if (signed == 0) onOpenFront(item) else onSelect(i) },
                        tvFocusable = signed == 0,
                        modifier = Modifier.zIndex(-abs(p)).then(if (signed == 0) frontModifier else Modifier),
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryHeroInfo(item: HistoryItem, m: CinemaMetrics, onPlay: () -> Unit, onDelete: () -> Unit, primaryModifier: Modifier = Modifier, deleteModifier: Modifier = Modifier) {
    if (m.portrait) {
        HistoryHeroInfoPortrait(item, m, onPlay, onDelete)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Column {
        Eyebrow(if (item.inProgress) "继续观看" else "最近看过", formatRelativeTime(item.updateTime), accent, pulse = item.inProgress)
        Spacer(Modifier.height(if (m.compact) 8.dp else 12.dp))
        HeroTitle(libraryDisplayTitle(item.vodInfo.name), m)
        item.watchedText?.let {
            Spacer(Modifier.height(if (m.compact) 4.dp else 8.dp))
            Text(
                libraryDisplayTitle(it),
                fontSize = if (m.compact) 15.sp else 18.sp, fontWeight = FontWeight.SemiBold,
                color = scheme.onBackground.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (m.tall) {
            val chips = listOfNotNull(
                item.sourceName?.takeIf { it.isNotBlank() },
                item.vodInfo.year.takeIf { it > 0 }?.toString(),
                item.vodInfo.area.meaningful()?.let { firstTags(it) },
                item.vodInfo.type.meaningful()?.let { firstTags(it) },
            )
            if (chips.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                MetaChips(chips)
            }
            Synopsis(item.vodInfo.des)
        }
        if (item.hasProgress) {
            Spacer(Modifier.height(if (m.compact) 10.dp else 18.dp))
            HeroProgress(item, m.compact)
        }
        Spacer(Modifier.height(if (m.compact) 12.dp else 22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroPrimaryButton(Icons.Rounded.PlayArrow, if (item.inProgress) "继续播放" else "再看一遍", onPlay, m.compact, modifier = primaryModifier)
            Spacer(Modifier.width(12.dp))
            GlassIconButton(Icons.Rounded.DeleteOutline, "删除这条记录", onDelete, size = if (m.compact) 44.dp else 54.dp, modifier = deleteModifier)
        }
    }
}

@Composable
private fun FavoriteHeroInfo(
    item: FavoriteItem,
    total: Int,
    m: CinemaMetrics,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onChangeCover: () -> Unit,
    onMatchTmdb: (() -> Unit)?,
    onMenuOpenChange: (Boolean) -> Unit,
    primaryModifier: Modifier = Modifier,
    deleteModifier: Modifier = Modifier,
) {
    if (m.portrait) {
        FavoriteHeroInfoPortrait(
            item = item,
            total = total,
            m = m,
            onOpen = onOpen,
            onDelete = onDelete,
            onRename = onRename,
            onChangeCover = onChangeCover,
            onMatchTmdb = onMatchTmdb,
            onMenuOpenChange = onMenuOpenChange,
        )
        return
    }
    val scheme = MaterialTheme.colorScheme
    Column {
        Eyebrow("最近收藏", "${formatRelativeTime(item.updateTime)}加入", scheme.primary, pulse = false)
        Spacer(Modifier.height(if (m.compact) 8.dp else 14.dp))
        // 收藏没有简介和进度可放：片名放大一号当海报字，下面一行收藏日期
        HeroTitle(libraryDisplayTitle(item.name), m, display = true)
        Spacer(Modifier.height(if (m.compact) 6.dp else 10.dp))
        Text(
            "收藏于 ${formatDay(item.updateTime)}",
            fontSize = if (m.compact) 14.sp else 17.sp, fontWeight = FontWeight.Medium,
            color = scheme.onBackground.copy(alpha = 0.78f), maxLines = 1,
        )
        Spacer(Modifier.height(if (m.compact) 8.dp else 16.dp))
        if (m.compact) {
            Text(
                listOfNotNull(item.knownSource, "共 $total 部收藏").joinToString(" · "),
                fontSize = 13.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else {
            MetaChips(listOfNotNull(item.knownSource, "收藏夹 · 共 $total 部"))
        }
        Spacer(Modifier.height(if (m.compact) 12.dp else 26.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroPrimaryButton(Icons.Rounded.PlayArrow, "查看详情", onOpen, m.compact, modifier = primaryModifier)
            Spacer(Modifier.width(12.dp))
            GlassIconButton(Icons.Rounded.Favorite, "取消收藏", onDelete, size = if (m.compact) 44.dp else 54.dp, tint = HeartRed, modifier = deleteModifier)
            Spacer(Modifier.width(10.dp))
            FavoriteHeroMoreButton(
                item = item,
                size = if (m.compact) 44.dp else 54.dp,
                onRename = onRename,
                onChangeCover = onChangeCover,
                onMatchTmdb = onMatchTmdb,
                onDelete = onDelete,
                onMenuOpenChange = onMenuOpenChange,
            )
        }
    }
}

@Composable
private fun HistoryHeroInfoPortrait(item: HistoryItem, m: CinemaMetrics, onPlay: () -> Unit, onDelete: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Eyebrow(if (item.inProgress) "继续观看" else "最近看过", formatRelativeTime(item.updateTime), accent, pulse = item.inProgress)
        Spacer(Modifier.height(8.dp))
        HeroTitle(libraryDisplayTitle(item.vodInfo.name), m)
        item.watchedText?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                libraryDisplayTitle(it), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                color = scheme.onBackground.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val meta = listOfNotNull(
            item.sourceName?.takeIf { it.isNotBlank() },
            item.vodInfo.year.takeIf { it > 0 }?.toString(),
            item.vodInfo.area.meaningful()?.let { firstTags(it) },
            item.vodInfo.type.meaningful()?.let { firstTags(it) },
        )
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                meta.joinToString("  ·  "), fontSize = 12.5.sp, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
        if (item.hasProgress) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(if (m.compact) 150.dp else 220.dp)) {
                    ProgressBar(item.progressRatio, accent, 4.dp, track = scheme.onBackground.copy(alpha = 0.14f))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (item.progressRatio < 0.01f) "刚开始" else "${(item.progressRatio * 100).toInt()}%",
                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text("  ·  ${remainText(item)}", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HeroPrimaryButton(
                Icons.Rounded.PlayArrow, if (item.inProgress) "继续播放" else "再看一遍", onPlay, compact = false,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            GlassIconButton(Icons.Rounded.DeleteOutline, "删除这条记录", onDelete, size = 54.dp)
        }
    }
}

@Composable
private fun FavoriteHeroInfoPortrait(
    item: FavoriteItem,
    total: Int,
    m: CinemaMetrics,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onChangeCover: () -> Unit,
    onMatchTmdb: (() -> Unit)?,
    onMenuOpenChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Eyebrow("最近收藏", "${formatRelativeTime(item.updateTime)}加入", scheme.primary, pulse = false)
        Spacer(Modifier.height(8.dp))
        HeroTitle(libraryDisplayTitle(item.name), m, display = true)
        Spacer(Modifier.height(6.dp))
        Text(
            listOfNotNull("收藏于 ${formatDay(item.updateTime)}", item.knownSource).joinToString("  ·  "),
            fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = scheme.onBackground.copy(alpha = 0.75f),
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text("收藏夹 · 共 $total 部", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HeroPrimaryButton(Icons.Rounded.PlayArrow, "查看详情", onOpen, compact = false, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            GlassIconButton(Icons.Rounded.Favorite, "取消收藏", onDelete, size = 54.dp, tint = HeartRed)
            Spacer(Modifier.width(10.dp))
            FavoriteHeroMoreButton(
                item = item,
                size = 54.dp,
                onRename = onRename,
                onChangeCover = onChangeCover,
                onMatchTmdb = onMatchTmdb,
                onDelete = onDelete,
                onMenuOpenChange = onMenuOpenChange,
            )
        }
    }
}

@Composable
private fun FavoriteHeroMoreButton(
    item: FavoriteItem,
    size: Dp,
    onRename: () -> Unit,
    onChangeCover: () -> Unit,
    onMatchTmdb: (() -> Unit)?,
    onDelete: () -> Unit,
    onMenuOpenChange: (Boolean) -> Unit,
) {
    var expanded by remember(item.key) { mutableStateOf(false) }
    DisposableEffect(item.key) {
        onDispose { onMenuOpenChange(false) }
    }
    LaunchedEffect(expanded) { onMenuOpenChange(expanded) }
    Box {
        GlassIconButton(
            icon = Icons.Rounded.MoreHoriz,
            description = "更多操作",
            onClick = { expanded = true },
            size = size,
            modifier = Modifier.testTag("favorite-hero-more"),
        )
        BaseThemeOverlay {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("重命名") },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp)) },
                    onClick = {
                        expanded = false
                        onRename()
                    },
                )
                if (onMatchTmdb != null) {
                    DropdownMenuItem(
                        text = { Text(if (item.hasTmdbMatch) "修改 TMDB 匹配" else "匹配 TMDB") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                        onClick = {
                            expanded = false
                            onMatchTmdb()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("换海报") },
                    leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp)) },
                    onClick = {
                        expanded = false
                        onChangeCover()
                    },
                )
                DropdownMenuItem(
                    text = { Text("取消收藏", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    },
                    onClick = {
                        expanded = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun HeroTitle(text: String, m: CinemaMetrics, display: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.4f
    val size = when {
        m.portrait && m.compact -> if (display) 34.sp else 30.sp
        m.portrait -> if (display) 44.sp else 38.sp
        m.compact -> if (display) 32.sp else 28.sp
        m.tall -> if (display) 60.sp else 46.sp
        else -> if (display) 48.sp else 38.sp
    }
    Text(
        text,
        fontSize = size,
        lineHeight = size * 1.1f,
        fontWeight = if (display) FontWeight.Black else FontWeight.ExtraBold,
        letterSpacing = if (display) (-1.6).sp else (-1).sp,
        color = scheme.onBackground,
        // 片名两行只在主视觉很高时给，不然会把简介和按钮顶出去；收藏信息少，高的时候就给两行
        maxLines = if (m.portrait || m.heroHeight >= 530.dp || (display && m.tall)) 2 else 1,
        textAlign = if (m.portrait) TextAlign.Center else TextAlign.Start,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            shadow = if (dark) androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 3f), 18f) else null,
        ),
    )
}

@Composable
private fun Synopsis(des: String?) {
    val text = clean(des).replace(Regex("\\s+"), " ")
    if (text.length < 8) return
    Spacer(Modifier.height(14.dp))
    Text(
        text,
        fontSize = 14.sp, lineHeight = 21.sp,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.70f),
        maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 560.dp),
    )
}

@Composable
private fun HeroProgress(item: HistoryItem, compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (compact) 200.dp else 300.dp)) {
                ProgressBar(item.progressRatio, scheme.primary, if (compact) 4.dp else 6.dp, track = scheme.onBackground.copy(alpha = 0.14f))
            }
            Spacer(Modifier.width(12.dp))
            Text(
                // 只看了几秒时写「刚开始」，比 0% 好看
                if (item.progressRatio < 0.01f) "刚开始" else "${(item.progressRatio * 100).toInt()}%",
                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            if (compact) {
                Spacer(Modifier.width(10.dp))
                Text(remainText(item), fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (!compact) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${formatDuration(item.vodInfo.playPosition / 1000)} / ${formatDuration(item.vodInfo.totalDuration / 1000)}  ·  ${remainText(item)}",
                fontSize = 12.5.sp, color = scheme.onSurfaceVariant,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

/** 轮换圆点：当前那颗拉长，里面的进度条走满就换下一部 */
@Composable
private fun HeroDots(count: Int, index: Int, progress: Animatable<Float, AnimationVector1D>, onSelect: (Int) -> Unit) {
    val on = MaterialTheme.colorScheme.onBackground
    val isTv = LocalTvMode.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val active = i == index
            val w by animateDpAsState(if (active) 30.dp else 7.dp, tween(420, easing = FastOutSlowInEasing), label = "dotW")
            Box(
                Modifier
                    .clip(CircleShape)
                    .then(if (isTv) Modifier.focusProperties { canFocus = false } else Modifier)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) }
                    .padding(horizontal = 3.dp, vertical = 10.dp),
            ) {
                Box(
                    Modifier
                        .width(w)
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(on.copy(alpha = if (active) 0.20f else 0.30f))
                        .drawBehind {
                            if (active) drawRect(on.copy(alpha = 0.92f), size = Size(size.width * progress.value, size.height))
                        },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 海报叠层

/** 叠层关键帧：位置 -1（从左侧飞出）、0（前排）、1、2（后排）、3（隐藏在最后） */
private val StackX = floatArrayOf(-0.36f, 0f, 0.46f, 0.80f, 1.04f)
private val StackScale = floatArrayOf(1.05f, 1f, 0.84f, 0.70f, 0.60f)
private val StackAlpha = floatArrayOf(0f, 1f, 0.92f, 0.62f, 0f)
private val StackRot = floatArrayOf(8f, -4f, -12f, -16f, -18f)
private val StackDim = floatArrayOf(0f, 0f, 0.30f, 0.50f, 0.60f)

/** 叠层 / 封面流共用的海报：按 0 位移、1 缩放、2 透明、3 旋转、4 压暗 取表 */
private val StackTables = arrayOf(StackX, StackScale, StackAlpha, StackRot, StackDim)
private val FlowTables by lazy { arrayOf(FlowX, FlowScale, FlowAlpha, FlowRot, FlowDim) }

private fun stackLerp(p: Float, v: FloatArray): Float {
    val c = p.coerceIn(-1f, 3f) + 1f
    val i = c.toInt().coerceAtMost(3)
    val f = c - i
    return v[i] + (v[i + 1] - v[i]) * f
}

@Composable
private fun <T> PosterStack(
    pool: List<T>,
    index: Int,
    keyOf: (T) -> String,
    picOf: (T) -> String?,
    nameOf: (T) -> String?,
    posterHeight: Dp,
    reflection: Dp,
    onSelect: (Int) -> Unit,
    onOpenFront: (T) -> Unit,
    frontModifier: Modifier = Modifier,
) {
    val n = pool.size
    val w = posterHeight * (2f / 3f)
    val spread = when {
        n >= 3 -> 1.74f
        n == 2 -> 1.42f
        else -> 1f
    }
    Box(Modifier.width(w * spread).height(posterHeight + 8.dp + reflection)) {
        pool.forEachIndexed { i, item ->
            key(keyOf(item)) {
                val slot = ((i - index) % n + n) % n
                val target = slot.coerceAtMost(3).toFloat()
                val pos = remember { Animatable(target) }
                LaunchedEffect(target) {
                    // 前排换到最后时：先从左侧飞出淡掉，再从最后面悄悄回到队尾
                    if (pos.value < 0.5f && target >= 2f) {
                        pos.animateTo(-1f, tween(380, easing = FastOutSlowInEasing))
                        pos.snapTo(3f)
                    }
                    pos.animateTo(target, tween(760, easing = FastOutSlowInEasing))
                }
                val p = pos.value
                if (p < 2.995f || target < 3f) {
                    StackPoster(
                        pic = picOf(item),
                        name = nameOf(item),
                        width = w,
                        height = posterHeight,
                        reflection = reflection,
                        pos = pos,
                        onClick = { if (slot == 0) onOpenFront(item) else onSelect(i) },
                        tvFocusable = slot == 0,
                        modifier = Modifier.zIndex(-p).then(if (slot == 0) frontModifier else Modifier),
                    )
                }
            }
        }
    }
}

@Composable
private fun StackPoster(
    pic: String?,
    name: String?,
    width: Dp,
    height: Dp,
    reflection: Dp,
    pos: Animatable<Float, AnimationVector1D>,
    onClick: () -> Unit,
    modifier: Modifier,
    flow: Boolean = false,
    tvFocusable: Boolean = true,
) {
    val lerp: (Float, Int) -> Float = { p, k ->
        if (flow) flowLerp(p, FlowTables[k]) else stackLerp(p, StackTables[k])
    }
    val density = LocalDensity.current
    val isTv = LocalTvMode.current
    val accent = MaterialTheme.colorScheme.primary
    val wPx = with(density) { width.toPx() }
    val shape = RoundedCornerShape(if (height > 280.dp) 22.dp else 16.dp)
    val pivotY = (height / (height + reflection + 8.dp)) * 0.5f
    Column(
        modifier
            .graphicsLayer {
                val p = pos.value
                translationX = lerp(p, 0) * wPx
                val s = lerp(p, 1)
                scaleX = s
                scaleY = s
                alpha = lerp(p, 2)
                rotationY = lerp(p, 3)
                cameraDistance = 18f * density.density
                transformOrigin = TransformOrigin(0.5f, pivotY)
            }
            .then(if (isTv && !tvFocusable) Modifier.focusProperties { canFocus = false } else Modifier)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (isTv) TvFocusIndication(accent) else null,
                onClick = onClick,
            ),
    ) {
        Box(
            Modifier
                .width(width)
                .height(height)
                .shadow(30.dp, shape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.6f))
                .clip(shape),
        ) {
            PosterImage(pic, name, Modifier.fillMaxSize())
            // 后排压暗 + 左上一道玻璃高光 + 细描边
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val d = lerp(pos.value, 4)
                    if (d > 0f) drawRect(Color.Black.copy(alpha = d))
                    drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.16f), 0.32f to Color.Transparent))
                },
            )
            Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.14f), shape))
        }
        Spacer(Modifier.height(8.dp))
        PosterReflection(pic, name, width, height, reflection, shape)
    }
}

/** 海报倒影：上下翻转，只露出靠近海报底边的一截，往下渐隐 */
@Composable
private fun PosterReflection(pic: String?, name: String?, width: Dp, posterHeight: Dp, height: Dp, shape: Shape) {
    if (height <= 1.dp || (pic.isNullOrBlank() && name.isNullOrBlank())) {
        Spacer(Modifier.height(height))
        return
    }
    Box(Modifier.width(width).height(height).clipToBounds()) {
        Box(
            Modifier
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .width(width)
                .height(posterHeight)
                .graphicsLayer {
                    scaleY = -1f
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val r = height.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.30f)), startY = size.height - r, endY = size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
                .clip(shape),
        ) {
            PosterImage(pic, name, Modifier.fillMaxSize())
        }
    }
}

// ================================================================ 货架

/** 「继续观看」宽卡：模糊海报做底，左边清晰海报，右边片名、看到哪、剩余时长、进度 */
@Composable
private fun UpNextCard(item: HistoryItem, compact: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val width = if (compact) 280.dp else 344.dp
    val shape = RoundedCornerShape(20.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val isTv = LocalTvMode.current
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(140), label = "upNextPress")
    val pic = item.coverPic
    Box(
        modifier
            .width(width)
            .aspectRatio(16f / 9f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.42f))
            .clip(shape)
            .background(Color(0xFF16171C))
            .then(if (isTv && focused) Modifier.border(3.dp, accent, shape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = if (isTv) TvFocusIndication(accent) else null,
                onClick = onClick,
            ),
    ) {
        if (!pic.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModel(pic, sizePx = if (Build.VERSION.SDK_INT >= 31) 240 else 48),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(0f, -0.3f),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = 1.35f; scaleY = 1.35f }
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(26.dp) else Modifier),
            )
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.22f))))
                drawRect(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f)))
            },
        )
        Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.10f), shape))
        Row(Modifier.fillMaxSize().padding(12.dp)) {
            PosterImage(
                pic, item.vodInfo.name,
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(2f / 3f, matchHeightConstraintsFirst = true)
                    .shadow(10.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 2.dp)) {
                Text(
                    libraryDisplayTitle(item.vodInfo.name),
                    color = Color.White, fontSize = if (compact) 15.sp else 17.sp, lineHeight = if (compact) 19.sp else 22.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                item.watchedText?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(libraryDisplayTitle(it), color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        remainText(item), color = Color.White.copy(alpha = 0.88f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, "播放", tint = Color.Black, modifier = Modifier.size(19.dp))
                    }
                }
                Spacer(Modifier.height(9.dp))
                ProgressBar(item.progressRatio, accent, 4.dp, track = Color.White.copy(alpha = 0.22f))
            }
        }
    }
}

/** 站源合集卡：三张海报扇形叠放 + 站源名 + 部数，选中时描边染成强调色 */
@Composable
private fun CollectionCard(title: String, count: Int, pics: List<Pair<String?, String?>>, selected: Boolean, compact: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    val shape = RoundedCornerShape(22.dp)
    val h = if (compact) 108.dp else 128.dp
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.16f) else scheme.surfaceContainer.copy(alpha = 0.58f), tween(240), label = "colBg")
    val ring by animateColorAsState(if (selected) accent.copy(alpha = 0.85f) else glassEdge(), tween(240), label = "colRing")
    Row(
        modifier
            .height(h)
            .widthIn(min = if (compact) 196.dp else 228.dp)
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, ring, shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniFan(pics, h - 24.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.widthIn(max = 150.dp)) {
            Text(
                title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                color = if (selected) accent else scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text("$count 部", fontSize = 12.5.sp, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
    }
}

@Composable
private fun MiniFan(pics: List<Pair<String?, String?>>, height: Dp) {
    val w = height * (2f / 3f)
    val step = w * 0.34f
    val shown = pics.take(3)
    if (shown.isEmpty()) {
        PosterImage(null, null, Modifier.width(w).height(height).clip(RoundedCornerShape(10.dp)))
        return
    }
    Box(Modifier.width(w + step * (shown.size - 1)).height(height)) {
        for (j in shown.indices.reversed()) {
            val s = 1f - j * 0.12f
            Box(
                Modifier
                    .offset(x = step * j)
                    .width(w)
                    .height(height)
                    .graphicsLayer {
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }
                    .shadow(6.dp, RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp)),
            ) {
                PosterImage(shown[j].first, shown[j].second, Modifier.fillMaxSize())
                if (j > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f * j)))
            }
        }
    }
}

// ================================================================ 海报墙

@Composable
private fun PosterCard(
    pic: String?,
    name: String?,
    title: String,
    meta: String,
    editing: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val isTv = LocalTvMode.current
    val scale by animateFloatAsState(
        when {
            pressed -> 0.95f
            editing && selected -> 0.92f
            else -> 1f
        },
        tween(180, easing = FastOutSlowInEasing),
        label = "posterScale",
    )
    val ring by animateColorAsState(if (isTv && focused) accent else if (selected && editing) accent else Color.White.copy(alpha = 0.10f), tween(200), label = "posterRing")
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.combinedClickable(
            interactionSource = interaction,
            indication = if (isTv) TvFocusIndication(accent) else null,
            onClick = onClick, onLongClick = onLongClick,
        ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(12.dp, shape, ambientColor = Color.Black.copy(alpha = 0.20f), spotColor = Color.Black.copy(alpha = 0.34f))
                .clip(shape)
                .border(if ((selected && editing) || (isTv && focused)) 3.dp else 0.5.dp, ring, shape),
        ) {
            PosterImage(pic, name, Modifier.fillMaxSize())
            overlay()
            if (editing) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (selected) 0.12f else 0.34f)))
                CheckBadge(selected, Modifier.align(Alignment.TopEnd).padding(8.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(meta, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CheckBadge(selected: Boolean, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(if (selected) accent else Color.Black.copy(alpha = 0.30f), tween(160), label = "checkBg")
    Box(
        modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.5.dp, Color.White.copy(alpha = if (selected) 0f else 0.9f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun GlassBadge(text: String, icon: ImageVector?, modifier: Modifier) {
    Row(
        modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.50f)).padding(start = 7.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
private fun AccentBadge(text: String, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimary,
        modifier = modifier.clip(CircleShape).background(scheme.primary).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/**
 * 海报墙上方的工具条：横屏是「筛选 …… 统计」一行；竖屏筛选单独一行（放不下时可横向滑动），统计挪到下一行
 */
@Composable
private fun LibraryToolbar(
    m: CinemaMetrics,
    top: Dp,
    stats: List<Pair<String, String>>,
    showCompactStats: Boolean = false,
    controls: @Composable RowScope.() -> Unit,
) {
    if (m.portrait || (m.compact && showCompactStats)) {
        Column(Modifier.fillMaxWidth().padding(top = top)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                content = controls,
            )
            if (stats.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { StatStrip(stats) }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(top = top), verticalAlignment = Alignment.CenterVertically) {
            controls()
            Spacer(Modifier.weight(1f))
            if (!m.compact && stats.isNotEmpty()) StatStrip(stats)
        }
    }
}

@Composable
private fun SectionHeader(title: String, hint: String?, trailing: String?, modifier: Modifier = Modifier, top: Dp = 18.dp) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(top = top, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            title, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onBackground, letterSpacing = (-0.3).sp,
            modifier = Modifier.alignByBaseline(),
        )
        if (!hint.isNullOrBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(hint, fontSize = 13.sp, color = scheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        Spacer(Modifier.weight(1f))
        if (!trailing.isNullOrBlank()) {
            Text(trailing, fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.alignByBaseline())
        }
    }
}

// ================================================================ 公共小件

private enum class HistoryFilter(val label: String, val accept: (HistoryItem) -> Boolean) {
    All("全部", { true }),
    Watching("在看", { it.inProgress }),
    Finished("看完", { it.hasProgress && it.progressRatio >= FinishedRatio }),
}

private const val FinishedRatio = 0.95f
private val HeartRed = Color(0xFFFF4D6D)

private class SourceGroup(val name: String, val items: List<FavoriteItem>)
private class DaySection<T>(val label: String, val hint: String, val items: List<T>)

private val HistoryItem.inProgress: Boolean get() = hasProgress && progressRatio < FinishedRatio
private val HistoryItem.key: String get() = "${vodInfo.sourceKey}:${vodInfo.id}"
private val FavoriteItem.key: String get() = "f:$rowId"
private val FavoriteItem.knownSource: String? get() = sourceName?.takeIf { it.isNotBlank() }
private val FavoriteItem.sourceLabel: String get() = knownSource ?: "未知站源"

private fun clean(text: String?): String = text.orEmpty()
    .replace(Regex("<[^>]*>"), "")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&nbsp;", " ")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&amp;", "&")
    .trim()

/** 站源返回的字段常有字面量 "null" / "未知"，这种不显示 */
private fun String?.meaningful(): String? = clean(this).takeIf { it.isNotEmpty() && it != "null" && it !in JunkTags }

private val JunkTags = setOf("未知", "其它", "其他", "全部")

/** 站源的类型 / 地区常是「电视,情,国产,都市,…」一长串，只留前两个有意义的 */
private fun firstTags(text: String): String? =
    text.split(',', '，', '/', '|', '、', ' ').map { it.trim() }.filter { it.isNotEmpty() && it !in JunkTags }
        .distinct().take(2).joinToString(" / ").ifEmpty { null }

private fun matches(name: String?, query: String): Boolean =
    query.isBlank() || clean(name).contains(query.trim(), ignoreCase = true) ||
        libraryDisplayTitle(name).contains(query.trim(), ignoreCase = true)

private fun remainText(item: HistoryItem): String {
    val left = ((item.vodInfo.totalDuration - item.vodInfo.playPosition) / 60_000L).coerceAtLeast(0)
    return if (left > 0) "还剩 $left 分钟" else "即将看完"
}

private fun formatWatched(ms: Long): String {
    val minutes = ms.coerceAtLeast(0L) / 60_000L
    return when {
        ms <= 0L -> "0 分钟"
        minutes == 0L -> "不足1分钟"
        minutes < 60 -> "$minutes 分钟"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}

@Composable
private fun glassEdge(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.background.luminance() < 0.4f) Color.White.copy(alpha = 0.09f) else scheme.outlineVariant.copy(alpha = 0.45f)
}

/**
 * 左右滑动换片：只在横向位移先超过触摸阈值时接管，竖向拖动仍交给外层列表滚动；
 * 松手时横向滑过 40dp 才算一次（左滑下一部、右滑上一部）
 */
@Composable
private fun Modifier.heroSwipe(onStep: (Int) -> Unit): Modifier {
    val step by rememberUpdatedState(onStep)
    return pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                val threshold = 40.dp.toPx()
                if (total < -threshold) step(1) else if (total > threshold) step(-1)
            },
            onHorizontalDrag = { change, dx ->
                change.consume()
                total += dx
            },
        )
    }
}

/** 让整行内容伸出网格左右留白，铺到屏幕边（主视觉、横向货架用） */
private fun Modifier.bleed(horizontal: Dp): Modifier = layout { measurable, constraints ->
    val extra = horizontal.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

@Composable
private fun Eyebrow(text: String, trailing: String?, color: Color, pulse: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "pulse")
    val a by transition.animateFloat(1f, 0.25f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulseA")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).graphicsLayer { alpha = if (pulse) a else 1f }.clip(CircleShape).background(color))
        Spacer(Modifier.width(9.dp))
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color, letterSpacing = 1.5.sp, maxLines = 1)
        if (!trailing.isNullOrBlank()) {
            Text("  ·  $trailing", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onBackground.copy(alpha = 0.6f), maxLines = 1)
        }
    }
}

@Composable
private fun MetaChips(parts: List<String>) {
    val on = MaterialTheme.colorScheme.onBackground
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.filter { it.isNotBlank() }.take(4).forEach { part ->
            Text(
                part, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = on.copy(alpha = 0.86f), maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = 180.dp)
                    .clip(CircleShape)
                    .background(on.copy(alpha = 0.08f))
                    .border(1.dp, on.copy(alpha = 0.10f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun StatStrip(stats: List<Pair<String, String>>) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        stats.forEachIndexed { i, (label, value) ->
            if (i > 0) Box(Modifier.padding(horizontal = 18.dp).width(1.dp).height(26.dp).background(scheme.outlineVariant.copy(alpha = 0.45f)))
            Column {
                Text(
                    value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground, maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text(label, fontSize = 11.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ProgressBar(ratio: Float, color: Color, height: Dp, track: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)) {
    val animated by animateFloatAsState(ratio.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing), label = "libProgress")
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height)).background(track)) {
        if (animated > 0f) Box(Modifier.fillMaxWidth(animated).fillMaxHeight().clip(RoundedCornerShape(height)).background(color))
    }
}

@Composable
private fun PosterImage(pic: String?, name: String?, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    var failed by remember(pic) { mutableStateOf(false) }
    if (!pic.isNullOrBlank() && !failed) {
        Box(modifier.background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = rememberPicModel(pic),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
            )
        }
    } else {
        LibraryFallbackPoster(name, modifier)
    }
}

/** 主操作：单色实心大胶囊（深色主题白底黑字，浅色主题黑底白字） */
@Composable
private fun HeroPrimaryButton(icon: ImageVector, text: String, onClick: () -> Unit, compact: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val isTv = LocalTvMode.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "heroBtn")
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .height(if (compact) 44.dp else 54.dp)
            .shadow(18.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.35f))
            .clip(CircleShape)
            .background(scheme.onBackground)
            .then(if (isTv && focused) Modifier.border(3.dp, scheme.primary, CircleShape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = if (isTv) TvFocusIndication(scheme.primary) else null,
                onClick = onClick,
            )
            .padding(start = if (compact) 18.dp else 24.dp, end = if (compact) 22.dp else 30.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = scheme.background, modifier = Modifier.size(if (compact) 22.dp else 27.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = if (compact) 15.sp else 17.sp, fontWeight = FontWeight.Bold, color = scheme.background, maxLines = 1)
    }
}

@Composable
private fun GlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    tint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(scheme.surfaceContainer.copy(alpha = 0.66f))
            .border(1.dp, glassEdge(), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (tint == Color.Unspecified) scheme.onSurface else tint, modifier = Modifier.size(size * 0.46f))
    }
}

private enum class PillStyle { Glass, Filled, Danger, DangerGhost }

@Composable
private fun TextPill(
    text: String,
    onClick: () -> Unit,
    style: PillStyle,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    horizontalPadding: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (style) {
        PillStyle.Glass -> scheme.surfaceContainer.copy(alpha = 0.66f) to scheme.onSurface
        PillStyle.Filled -> scheme.onBackground to scheme.background
        PillStyle.Danger -> SettingsTint.Red to Color.White
        PillStyle.DangerGhost -> SettingsTint.Red.copy(alpha = 0.12f) to SettingsTint.Red
    }
    Box(
        modifier
            .height(height)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(CircleShape)
            .background(bg)
            .then(if (style == PillStyle.Glass) Modifier.border(1.dp, glassEdge(), CircleShape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}

/** 顶栏搜索：圆钮点开展开成输入框，按片名即时过滤 */
@Composable
private fun SearchPill(
    query: String,
    onQuery: (String) -> Unit,
    hint: String,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier
            .height(44.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainer.copy(alpha = 0.66f))
            .border(1.dp, if (open) scheme.primary.copy(alpha = 0.6f) else glassEdge(), CircleShape)
            .clickable(enabled = !open) { onOpen(true) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(12.dp))
        Icon(Icons.Rounded.Search, "搜索", tint = scheme.onSurface, modifier = Modifier.size(20.dp))
        if (open) {
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = scheme.onSurface, fontSize = 14.sp),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(hint, fontSize = 14.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                        inner()
                    }
                },
            )
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable {
                    onQuery("")
                    onOpen(false)
                    keyboard?.hide()
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "关闭搜索", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(4.dp))
        }
    }
    LaunchedEffect(open) { if (open && query.isEmpty()) runCatching { focus.requestFocus() } }
}

@Composable
private fun <T> SegmentRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, firstModifier: Modifier = Modifier, itemModifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(CircleShape)
            .background(scheme.surfaceContainer.copy(alpha = 0.66f))
            .border(1.dp, glassEdge(), CircleShape)
            .padding(4.dp),
    ) {
        options.forEachIndexed { idx, (value, label) ->
            val on = value == selected
            val bg by animateColorAsState(if (on) scheme.onBackground else Color.Transparent, tween(220), label = "seg")
            val fg by animateColorAsState(if (on) scheme.background else scheme.onSurfaceVariant, tween(220), label = "segFg")
            Text(
                label,
                fontSize = 13.5.sp,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                modifier = (if (idx == 0) firstModifier else Modifier).then(itemModifier)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ClosableChip(text: String, onClose: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
            .clickable(onClick = onClose)
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.Close, "清除站源筛选", tint = accent, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun NoResults(text: String) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.SearchOff, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, fontSize = 15.sp, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun CinemaEmpty(icon: ImageVector, title: String, message: String) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    val transition = rememberInfiniteTransition(label = "emptyFloat")
    val float by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "emptyY")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 480.dp).padding(bottom = 48.dp)) {
        Box(Modifier.size(160.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().drawBehind { drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent))) })
            Box(
                Modifier
                    .graphicsLayer { translationY = (float - 0.5f) * 14.dp.toPx() }
                    .size(100.dp)
                    .shadow(28.dp, RoundedCornerShape(32.dp), ambientColor = accent.copy(alpha = 0.4f), spotColor = accent.copy(alpha = 0.6f))
                    .clip(RoundedCornerShape(32.dp))
                    .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.62f)))),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = scheme.onPrimary, modifier = Modifier.size(48.dp)) }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onBackground)
        Spacer(Modifier.height(10.dp))
        Text(message, fontSize = 15.sp, lineHeight = 23.sp, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ConfirmWide(title: String, message: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    SettingsFormDialog(
        icon = Icons.Rounded.DeleteOutline,
        iconColor = SettingsTint.Red,
        title = title,
        confirmText = confirm,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    ) {
        Text(message, fontSize = 14.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val DayLabels = arrayOf("今天", "昨天", "本周", "近一个月", "更早")
private val WeekNames = arrayOf("日", "一", "二", "三", "四", "五", "六")

private fun formatDay(ms: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    return "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日 星期${WeekNames[c.get(Calendar.DAY_OF_WEEK) - 1]}"
}

private fun <T> groupByDay(items: List<T>, time: (T) -> Long): List<DaySection<T>> {
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val day = 86_400_000L
    val buckets = sortedMapOf<Int, MutableList<T>>()
    items.forEach {
        val t = time(it)
        val b = when {
            t >= start -> 0
            t >= start - day -> 1
            t >= start - 6 * day -> 2
            t >= start - 29 * day -> 3
            else -> 4
        }
        buckets.getOrPut(b) { mutableListOf() }.add(it)
    }
    return buckets.map { (b, list) ->
        val hint = when (b) {
            0 -> formatDay(start)
            1 -> formatDay(start - day)
            2 -> "近 7 天"
            3 -> "近 30 天"
            else -> "一个月以前"
        }
        DaySection(DayLabels[b], hint, list)
    }
}
