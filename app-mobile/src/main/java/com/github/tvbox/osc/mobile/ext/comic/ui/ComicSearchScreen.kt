package com.github.tvbox.osc.mobile.ext.comic.ui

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
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 搜索页状态。
 *
 * 两种模式：
 * - 当前源：只调正在访问的源的 search 接口，结果直接平铺；
 * - 全部源：并发调所有漫画源的 search 接口，左侧列源名，右侧显示选中源（或「全部」聚合）的结果。
 */
internal class ComicSearchState(
    val sources: List<ComicSource>,
    val current: ComicSource?,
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
    var currentItems by mutableStateOf<List<ComicItem>>(emptyList())
        private set
    var currentError by mutableStateOf<String?>(null)
        private set
    val hits = mutableStateMapOf<String, List<ComicItem>>()
    val errors = mutableStateMapOf<String, String>()
    val busy = mutableStateMapOf<String, Boolean>()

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
        hits.clear()
        errors.clear()
        busy.clear()
    }

    fun totalCount(): Int = if (allMode) hits.values.sumOf { it.size } else currentItems.size

    fun countOf(key: String): Int = hits[key]?.size ?: 0

    fun totalPages(): Int = sources.size

    /** 已加载到第几页 / 一共几页（每源一份；pageCount 为 0 表示未知，按「翻到空页」收敛） */
    var currentPage by mutableIntStateOf(0)
        private set
    var currentPages by mutableIntStateOf(1)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    val pages = mutableStateMapOf<String, Int>()
    val pagesTotal = mutableStateMapOf<String, Int>()
    private var word = ""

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
                        runCatching { ComicRepository.search(source, input, 1) }
                            .onSuccess {
                                hits[source.key] = it.items
                                pages[source.key] = 1
                                pagesTotal[source.key] = it.pageCount.coerceAtLeast(if (it.items.isEmpty()) 1 else 0)
                            }
                            .onFailure {
                                errors[source.key] =
                                    it.message?.takeIf(String::isNotBlank) ?: "搜索失败"
                            }
                        busy.remove(source.key)
                    }
                }.awaitAll()
            }
        } else {
            val source = current
            if (source == null) {
                currentError = "当前没有选中的漫画源"
            } else {
                runCatching { ComicRepository.search(source, input, 1) }
                    .onSuccess {
                        currentItems = it.items
                        currentPage = 1
                        currentPages = it.pageCount.coerceAtLeast(if (it.items.isEmpty()) 1 else 0)
                    }
                    .onFailure {
                        currentError = it.message?.takeIf(String::isNotBlank) ?: "搜索失败"
                    }
            }
        }
        running = false
    }

    /** 滑到底继续翻页 */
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
                            runCatching { ComicRepository.search(source, input, next) }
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
                runCatching { ComicRepository.search(source, input, next) }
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
internal fun rememberComicSearchState(
    sources: List<ComicSource>,
    current: ComicSource?,
): ComicSearchState = remember(sources, current) { ComicSearchState(sources, current) }

@Composable
internal fun ComicSearchScreen(
    state: ComicSearchState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (ComicItem) -> Unit,
) {
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
            }
            OutlinedTextField(
                value = state.keyword,
                onValueChange = state::updateKeyword,
                modifier = Modifier.weight(1f).height(50.dp),
                placeholder = { Text("搜索漫画…", fontSize = 13.sp) },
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
            ComicChip(
                text = state.current?.let { "当前源：${it.name}" } ?: "当前源",
                selected = !state.allMode,
                onClick = { if (state.current != null) state.switchMode(false) },
            )
            ComicChip(
                text = if (state.sources.size > 1) "全部源（${state.sources.size}）" else "全部源",
                selected = state.allMode,
                onClick = { state.switchMode(true) },
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.running && state.totalCount() == 0 -> ComicLoading("正在搜索…")

                !state.searched -> ComicEmpty("输入关键词后搜索。\n当前源只问一个站，全部源会并发问所有漫画源。")

                state.allMode -> AllSourceResult(state, bottomPadding, onOpen)

                else -> SingleSourceResult(state, bottomPadding, onOpen)
            }
        }
    }
}

@Composable
private fun SingleSourceResult(
    state: ComicSearchState,
    bottomPadding: Dp,
    onOpen: (ComicItem) -> Unit,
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
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 12.dp,
            end = 12.dp,
            top = 6.dp,
            bottom = bottomSpacer(bottomPadding),
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { ComicError(error) {} }
        } else if (state.currentItems.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ComicEmpty("这个源没搜到结果。")
            }
        }
        items(state.currentItems, key = { it.sourceKey + "#" + it.id }) { item ->
            ComicItemCell(item) { onOpen(item) }
        }
        if (state.currentItems.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ComicLoadMoreFooter(state.loadingMore, state.canMoreCurrent())
            }
        }
    }
}

@Composable
private fun ComicLoadMoreFooter(loading: Boolean, more: Boolean) {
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
private fun AllSourceResult(
    state: ComicSearchState,
    bottomPadding: Dp,
    onOpen: (ComicItem) -> Unit,
) {
    val all = state.pickKey.isEmpty()
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier
                .width(96.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.20f)),
            contentPadding = PaddingValues(
                top = 6.dp,
                bottom = bottomSpacer(bottomPadding),
            ),
        ) {
            item(key = "__all__") {
                SourceRailRow(
                    name = "全部",
                    count = state.totalCount(),
                    selected = all,
                    loading = state.running,
                ) { state.pick("") }
            }
            items(state.sources, key = { it.key }) { source ->
                SourceRailRow(
                    name = source.name,
                    count = state.countOf(source.key),
                    selected = state.pickKey == source.key,
                    loading = state.busy[source.key] == true,
                    failed = state.errors[source.key] != null,
                ) { state.pick(source.key) }
            }
        }

        val keywordWord = state.keyword.trim()
        val list = if (all) {
            state.sources.flatMap { source -> state.hits[source.key].orEmpty() }
        } else {
            state.hits[state.pickKey].orEmpty()
        }
        val error = if (all) null else state.errors[state.pickKey]
        val title = if (all) "全部结果" else {
            state.sources.firstOrNull { it.key == state.pickKey }?.name ?: ""
        }
        val scope = rememberCoroutineScope()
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
            contentPadding = PaddingValues(
                start = 10.dp,
                end = 10.dp,
                top = 6.dp,
                bottom = bottomSpacer(bottomPadding),
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = if (keywordWord.isEmpty()) title else "$title · “$keywordWord” · ${list.size} 部",
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (error != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { ComicError(error) {} }
            } else if (list.isEmpty() && !state.running) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ComicEmpty("这个源没搜到结果。")
                }
            }
            items(list, key = { it.sourceKey + "#" + it.id }) { item ->
                ComicItemCell(item) { onOpen(item) }
            }
            if (list.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ComicLoadMoreFooter(state.loadingMore, state.canLoadMore())
                }
            }
        }
    }
}

@Composable
private fun SourceRailRow(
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
