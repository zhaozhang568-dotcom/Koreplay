package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 通用搜索：小说 / 听书 / 漫画共用一套交互。
 * - 「当前源」只问当前这一个站；
 * - 「全部源」并发问所有同类源，左侧是源栏（最上面「全部」= 聚合），右侧是选中源的结果。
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

    /** 已加载到第几页 / 一共几页（每个源一份，0 = 源没给总页数） */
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

    /** 当前视图还有没有下一页（给列表底部的「上滑加载更多」用） */
    fun canLoadMore(): Boolean = if (allMode) {
        if (pickKey.isEmpty()) sources.any { canMoreOf(it.key) } else canMoreOf(pickKey)
    } else {
        canMoreCurrent()
    }

    suspend fun run() {
        val input = keyword.trim()
        if (input.isEmpty() || running) return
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

    /** 滑到底继续翻页：当前源翻自己那一页，全部源模式下把每个有下一页的源都往后翻一页 */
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

@Composable
fun ReadingSearchScreen(
    state: ReadingSearchState,
    kind: String,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
) {
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "返回") }
            OutlinedTextField(
                value = state.keyword,
                onValueChange = state::updateKeyword,
                modifier = Modifier.weight(1f).height(50.dp),
                placeholder = { Text("搜索$kind…", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.keyword.isNotEmpty()) {
                        IconButton(onClick = { state.updateKeyword("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "清空")
                        }
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { scope.launch { state.run() } }),
            )
            TextButton(onClick = { scope.launch { state.run() } }, enabled = !state.running) {
                Text("搜索", fontSize = 13.sp)
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReadingChip(
                text = state.current?.let { "当前源：${it.name}" } ?: "当前源",
                selected = !state.allMode,
                onClick = { if (state.current != null) state.switchMode(false) },
            )
            ReadingChip(
                text = if (state.sources.size > 1) "全部源（${state.sources.size}）" else "全部源",
                selected = state.allMode,
                onClick = { state.switchMode(true) },
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.running && state.totalCount() == 0 -> ReadingLoading("正在搜索…")
                !state.searched -> ReadingEmpty("输入关键词后搜索。\n当前源只问一个站，全部源会并发问所有${kind}源。")
                state.allMode -> AllResult(state, bottomPadding, onOpen)
                else -> SingleResult(state, bottomPadding, onOpen)
            }
        }
    }
}

@Composable
private fun SingleResult(state: ReadingSearchState, bottomPadding: Dp, onOpen: (ReadingItem) -> Unit) {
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
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = readingBottomSpacer(bottomPadding)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { ReadingError(error) {} }
        } else if (state.currentItems.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { ReadingEmpty("这个源没搜到结果。") }
        }
        items(state.currentItems, key = { it.sourceKey + "#" + it.id }) { item ->
            ReadingItemCell(item) { onOpen(item) }
        }
        if (state.currentItems.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LoadMoreFooter(state.loadingMore, state.canMoreCurrent())
            }
        }
    }
}

@Composable
private fun LoadMoreFooter(loading: Boolean, more: Boolean) {
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(
            text = when {
                loading -> "加载下一页…"
                more -> "上滑加载更多"
                else -> "没有更多结果了"
            },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AllResult(state: ReadingSearchState, bottomPadding: Dp, onOpen: (ReadingItem) -> Unit) {
    val all = state.pickKey.isEmpty()
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier
                .width(96.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.20f)),
            contentPadding = PaddingValues(top = 6.dp, bottom = readingBottomSpacer(bottomPadding)),
        ) {
            item(key = "__all__") {
                RailRow("全部", state.totalCount(), all, state.running) { state.pick("") }
            }
            items(state.sources, key = { it.key }) { source ->
                RailRow(
                    name = source.name,
                    count = state.countOf(source.key),
                    selected = state.pickKey == source.key,
                    loading = state.busy[source.key] == true,
                    failed = state.errors[source.key] != null,
                ) { state.pick(source.key) }
            }
        }

        val list = if (all) {
            state.sources.flatMap { state.hits[it.key].orEmpty() }
        } else {
            state.hits[state.pickKey].orEmpty()
        }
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

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = grid,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = readingBottomSpacer(bottomPadding)),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = if (word.isEmpty()) title else "$title · “$word” · ${list.size} 个",
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (error != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { ReadingError(error) {} }
            } else if (list.isEmpty() && !state.running) {
                item(span = { GridItemSpan(maxLineSpan) }) { ReadingEmpty("这个源没搜到结果。") }
            }
            items(list, key = { it.sourceKey + "#" + it.id }) { item ->
                ReadingItemCell(item) { onOpen(item) }
            }
            if (list.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LoadMoreFooter(state.loadingMore, state.canLoadMore())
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
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) scheme.primary.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = name,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = when {
                loading -> "…"
                failed -> "失败"
                else -> "$count"
            },
            modifier = Modifier.padding(top = 2.dp),
            fontSize = 10.sp,
            color = if (failed) scheme.error else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
