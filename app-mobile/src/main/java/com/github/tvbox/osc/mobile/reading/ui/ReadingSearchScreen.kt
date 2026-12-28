package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray

/** 本地搜索历史（按类型独立持久化，最多保留 14 条） */
object ReadingSearchHistory {
    private fun key(kind: String) = "reading_search_history_v1_$kind"

    fun list(kind: String): List<String> = runCatching {
        val raw = Hawk.get<String>(key(kind), "") ?: ""
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())

    fun push(kind: String, word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val next = (listOf(clean) + list(kind).filterNot { it.equals(clean, ignoreCase = true) }).take(14)
        val arr = JSONArray()
        next.forEach { arr.put(it) }
        runCatching { Hawk.put(key(kind), arr.toString()) }
    }

    fun clear(kind: String) {
        runCatching { Hawk.put(key(kind), "") }
    }
}

/**
 * 通用搜索：小说 / 听书 / 漫画共用一套交互。
 * - 「当前源」只问当前这一个站；
 * - 「全部源」并发问所有同类源，左侧是精致源栏（最上面「全部」= 聚合），右侧是选中源的响应式网格。
 */
class ReadingSearchState(
    val sources: List<ReadingSource>,
    val current: ReadingSource?,
    private val kind: String,
    private val query: suspend (ReadingSource, String, Int) -> ReadingPageResult,
) {
    var keyword by mutableStateOf("")
        private set
    var allMode by mutableStateOf(current == null)
        private set
    var pickKey by mutableStateOf("")
        private set
    var running by mutableStateOf(false)
        private set
    var searched by mutableStateOf(false)
        private set
    var currentItems by mutableStateOf<List<ReadingItem>>(emptyList())
        private set
    var currentError by mutableStateOf<String?>(null)
        private set
    val hits = mutableStateMapOf<String, List<ReadingItem>>()
    val errors = mutableStateMapOf<String, String>()
    val busy = mutableStateMapOf<String, Boolean>()

    var currentPage by mutableIntStateOf(0)
        private set
    var currentPages by mutableIntStateOf(1)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    val pages = mutableStateMapOf<String, Int>()
    val pagesTotal = mutableStateMapOf<String, Int>()
    private var word = ""

    fun updateKeyword(text: String) {
        keyword = text
    }

    fun switchMode(all: Boolean) {
        if (allMode == all) return
        allMode = all
        reset()
    }

    fun pick(key: String) {
        pickKey = key
    }

    fun reset() {
        searched = false
        running = false
        currentItems = emptyList()
        currentError = null
        currentPage = 0
        currentPages = 1
        hits.clear()
        errors.clear()
        busy.clear()
        pages.clear()
        pagesTotal.clear()
    }

    fun totalCount(): Int = if (allMode) hits.values.sumOf { it.size } else currentItems.size

    fun countOf(key: String): Int = hits[key]?.size ?: 0

    fun canMoreOf(key: String): Boolean =
        hits[key].orEmpty().isNotEmpty() && (pages[key] ?: 1) < (pagesTotal[key] ?: 1)

    fun canMoreCurrent(): Boolean = currentItems.isNotEmpty() && currentPage < currentPages

    fun canLoadMore(): Boolean = if (allMode) {
        if (pickKey.isEmpty()) sources.any { canMoreOf(it.key) } else canMoreOf(pickKey)
    } else {
        canMoreCurrent()
    }

    suspend fun run() {
        val input = keyword.trim()
        if (input.isEmpty() || running) return
        ReadingSearchHistory.push(kind, input)
        reset()
        word = input
        searched = true
        running = true
        if (allMode) {
            pickKey = ""
            sources.forEach { busy[it.key] = true }
            coroutineScope {
                sources.map { source ->
                    async {
                        runCatching { query(source, input, 1) }
                            .onSuccess {
                                hits[source.key] = it.items
                                pages[source.key] = 1
                                pagesTotal[source.key] = it.pageCount.coerceAtLeast(if (it.items.isEmpty()) 1 else 0)
                            }
                            .onFailure {
                                errors[source.key] = it.message?.takeIf(String::isNotBlank) ?: "搜索失败"
                            }
                        busy.remove(source.key)
                    }
                }.awaitAll()
            }
        } else {
            val source = current
            if (source == null) {
                currentError = "当前没有选中的${kind}源"
            } else {
                runCatching { query(source, input, 1) }
                    .onSuccess {
                        currentItems = it.items
                        currentPage = 1
                        currentPages = it.pageCount.coerceAtLeast(if (it.items.isEmpty()) 1 else 0)
                    }
                    .onFailure { currentError = it.message?.takeIf(String::isNotBlank) ?: "搜索失败" }
            }
        }
        running = false
    }

    suspend fun loadMore() {
        val input = word
        if (input.isEmpty() || running || loadingMore || !canLoadMore()) return
        loadingMore = true
        try {
            if (allMode) {
                val keys = if (pickKey.isEmpty()) sources.map { it.key } else listOf(pickKey)
                coroutineScope {
                    keys.mapNotNull { key ->
                        val source = sources.firstOrNull { it.key == key } ?: return@mapNotNull null
                        if (!canMoreOf(key)) return@mapNotNull null
                        val next = (pages[key] ?: 1) + 1
                        busy[key] = true
                        async {
                            runCatching { query(source, input, next) }
                                .onSuccess { res ->
                                    hits[key] = (hits[key].orEmpty() + res.items).distinctBy { it.id }
                                    pages[key] = next
                                    if (res.pageCount > 0) {
                                        pagesTotal[key] = res.pageCount
                                    } else if (res.items.isEmpty()) {
                                        pagesTotal[key] = next
                                    }
                                }
                                .onFailure {
                                    errors[key] = it.message?.takeIf(String::isNotBlank) ?: "翻页失败"
                                    pagesTotal[key] = pages[key] ?: 1
                                }
                            busy.remove(key)
                        }
                    }.awaitAll()
                }
            } else {
                val source = current ?: return
                val next = currentPage + 1
                runCatching { query(source, input, next) }
                    .onSuccess { res ->
                        currentItems = (currentItems + res.items).distinctBy { it.id }
                        currentPage = next
                        if (res.pageCount > 0) {
                            currentPages = res.pageCount
                        } else if (res.items.isEmpty()) {
                            currentPages = next
                        }
                    }
                    .onFailure {
                        currentError = it.message?.takeIf(String::isNotBlank) ?: "翻页失败"
                        currentPages = currentPage
                    }
            }
        } finally {
            loadingMore = false
        }
    }
}

@Composable
fun rememberReadingSearchState(
    sources: List<ReadingSource>,
    current: ReadingSource?,
    kind: String,
    query: suspend (ReadingSource, String, Int) -> ReadingPageResult,
): ReadingSearchState = remember(sources, current) { ReadingSearchState(sources, current, kind, query) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingSearchScreen(
    state: ReadingSearchState,
    kind: String,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
    domain: ReadingDomain = when (kind) {
        "漫画" -> ReadingDomain.Comic
        "听书" -> ReadingDomain.Audio
        else -> ReadingDomain.Novel
    },
) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()
    var historyRevision by remember { mutableIntStateOf(0) }
    val history = remember(kind, historyRevision, state.searched) { ReadingSearchHistory.list(kind) }

    fun triggerSearch() {
        scope.launch {
            state.run()
            historyRevision += 1
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // 顶部现代胶囊搜索栏
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
            }
            Row(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(50))
                    .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.54f else 0.72f))
                    .border(0.7.dp, readingCardBorder(), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.keyword.isEmpty()) {
                        Text("搜索${kind}名、作者或关键词…", fontSize = 13.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                    }
                    BasicTextField(
                        value = state.keyword,
                        onValueChange = state::updateKeyword,
                        singleLine = true,
                        cursorBrush = SolidColor(accent),
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 14.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.keyword.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable { state.updateKeyword("") },
                    )
                }
            }
            Box(
                Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (state.keyword.isNotBlank() && !state.running) accent else scheme.surfaceVariant.copy(alpha = 0.55f))
                    .clickable(enabled = state.keyword.isNotBlank() && !state.running) { triggerSearch() }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "搜索",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.keyword.isNotBlank() && !state.running) {
                        if (accent.luminance() > 0.52f) Color(0xFF14141A) else Color.White
                    } else {
                        scheme.onSurfaceVariant
                    },
                )
            }
        }

        // 精致分段模式切换：当前源 / 全部源
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReadingChip(
                text = state.current?.let { "当前源 · ${it.name}" } ?: "当前源",
                selected = !state.allMode,
                onClick = { if (state.current != null) state.switchMode(false) },
                accent = accent,
            )
            ReadingChip(
                text = if (state.sources.size > 1) "全部源 (${state.sources.size})" else "全部源",
                selected = state.allMode,
                onClick = { state.switchMode(true) },
                accent = accent,
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(top = 4.dp),
            thickness = 0.5.dp,
            color = readingCardBorder().copy(alpha = 0.55f),
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.running && state.totalCount() == 0 -> ReadingLoading("正在全速搜索…")

                !state.searched -> {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                    ) {
                        if (history.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "最近搜索",
                                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                )
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            ReadingSearchHistory.clear(kind)
                                            historyRevision += 1
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "清空历史",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text("清空", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                history.forEach { term ->
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(readingCardContainer())
                                            .border(0.6.dp, readingCardBorder(), RoundedCornerShape(50))
                                            .clickable {
                                                state.updateKeyword(term)
                                                triggerSearch()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = term,
                                            fontSize = 13.sp,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            ReadingEmpty(
                                text = "输入关键词即可查找${kind}。\n切换「全部源」可一键并发聚合搜索全部 ${state.sources.size} 个站点。",
                                icon = domain.icon,
                            )
                        }
                    }
                }

                state.allMode -> AllResult(state, domain, bottomPadding, onOpen)

                else -> SingleResult(state, domain, bottomPadding, onOpen)
            }
        }
    }
}

@Composable
private fun SingleResult(
    state: ReadingSearchState,
    domain: ReadingDomain,
    bottomPadding: Dp,
    onOpen: (ReadingItem) -> Unit,
) {
    val error = state.currentError
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val info = grid.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd) {
        if (nearEnd && state.canLoadMore() && !state.loadingMore) scope.launch { state.loadMore() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols = readingPosterColumns(maxWidth)
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 12.dp,
                bottom = readingBottomSpacer(bottomPadding),
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (error != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ReadingError(error) { scope.launch { state.run() } }
                }
            } else if (state.currentItems.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ReadingEmpty("当前源没有找到相关结果，试试切换「全部源」搜索。", icon = Icons.Outlined.SearchOff)
                }
            }
            items(state.currentItems, key = { it.sourceKey + "#" + it.id }) { item ->
                ReadingItemCell(item, domain = domain) { onOpen(item) }
            }
            if (state.currentItems.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LoadMoreFooter(state.loadingMore, state.canMoreCurrent())
                }
            }
        }
    }
}

@Composable
private fun LoadMoreFooter(loading: Boolean, more: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.8.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = when {
                loading -> "正在加载下一页…"
                more -> "上滑加载更多"
                else -> "— 已展示全部结果 —"
            },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
        )
    }
}

@Composable
private fun AllResult(
    state: ReadingSearchState,
    domain: ReadingDomain,
    bottomPadding: Dp,
    onOpen: (ReadingItem) -> Unit,
) {
    val all = state.pickKey.isEmpty()
    val scope = rememberCoroutineScope()
    val accent = readingAccent(domain)
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val railWidth = if (wide) 148.dp else 94.dp
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier
                    .width(railWidth)
                    .fillMaxHeight()
                    .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.24f else 0.34f)),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = readingBottomSpacer(bottomPadding),
                ),
            ) {
                item(key = "__all__") {
                    RailRow(
                        name = "全部聚合",
                        count = state.totalCount(),
                        selected = all,
                        loading = state.running,
                        accent = accent,
                    ) { state.pick("") }
                }
                items(state.sources, key = { it.key }) { source ->
                    RailRow(
                        name = source.name,
                        count = state.countOf(source.key),
                        selected = state.pickKey == source.key,
                        loading = state.busy[source.key] == true,
                        failed = state.errors[source.key] != null,
                        accent = accent,
                    ) { state.pick(source.key) }
                }
            }

            val list = if (all) {
                state.sources.flatMap { state.hits[it.key].orEmpty() }
            } else {
                state.hits[state.pickKey].orEmpty()
            }
            val sourceMap = remember(state.sources) { state.sources.associate { it.key to it.name } }
            val error = if (all) null else state.errors[state.pickKey]
            val title = if (all) "全部结果" else state.sources.firstOrNull { it.key == state.pickKey }?.name ?: ""
            val word = state.keyword.trim()
            val grid = rememberLazyGridState()
            val nearEnd by remember {
                derivedStateOf {
                    val info = grid.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                    info.totalItemsCount > 0 && last >= info.totalItemsCount - 4
                }
            }
            LaunchedEffect(nearEnd, state.pickKey) {
                if (nearEnd && state.canLoadMore() && !state.loadingMore) scope.launch { state.loadMore() }
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val cols = readingPosterColumns(maxWidth, narrowRailPresent = true)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 10.dp,
                        bottom = readingBottomSpacer(bottomPadding),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (word.isEmpty()) title else "$title · “$word”",
                                modifier = Modifier.weight(1f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ReadingMetaPill(text = "${list.size} 项", accent = accent)
                        }
                    }
                    if (error != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ReadingError(error) { scope.launch { state.run() } }
                        }
                    } else if (list.isEmpty() && !state.running) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ReadingEmpty("该站点未搜到匹配作品。", icon = Icons.Outlined.SearchOff)
                        }
                    }
                    items(list, key = { it.sourceKey + "#" + it.id }) { item ->
                        ReadingItemCell(
                            item = item,
                            domain = domain,
                            badgeOverride = if (all) {
                                sourceMap[item.sourceKey]?.take(8) ?: item.remarks
                            } else {
                                item.remarks
                            },
                        ) { onOpen(item) }
                    }
                    if (list.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LoadMoreFooter(state.loadingMore, state.canLoadMore())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RailRow(
    name: String,
    count: Int,
    selected: Boolean,
    loading: Boolean,
    failed: Boolean = false,
    accent: Color,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) accent.copy(alpha = if (dark) 0.18f else 0.12f)
                else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(if (selected) 18.dp else 0.dp)
                .clip(CircleShape)
                .background(if (selected) accent else Color.Transparent),
        )
        Column(
            Modifier.weight(1f).padding(start = 6.dp),
        ) {
            Text(
                text = name,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.4.dp, color = accent)
                }
                Text(
                    text = when {
                        loading -> "搜索中"
                        failed -> "失败"
                        else -> "$count 项"
                    },
                    fontSize = 10.5.sp,
                    color = when {
                        failed -> scheme.error
                        selected -> accent.copy(alpha = 0.85f)
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
