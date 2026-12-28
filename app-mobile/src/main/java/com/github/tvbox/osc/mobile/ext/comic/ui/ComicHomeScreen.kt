package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.comic.data.ComicClass
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.ext.comic.data.ComicPageResult
import com.github.tvbox.osc.mobile.ext.comic.data.ComicProgress
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.reading.data.FilterGroup
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.ui.ReadingClassRow
import com.github.tvbox.osc.mobile.reading.ui.ReadingContinueCard
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingFilterRows
import com.github.tvbox.osc.mobile.reading.ui.ReadingGridSkeleton
import com.github.tvbox.osc.mobile.reading.ui.ReadingHomeTopBar
import com.github.tvbox.osc.mobile.reading.ui.ReadingListItem
import com.github.tvbox.osc.mobile.reading.ui.ReadingStylePrefs
import com.github.tvbox.osc.mobile.reading.ui.readingGridColumns
import com.github.tvbox.osc.mobile.reading.ui.toastStyle
import kotlinx.coroutines.launch

/** 漫画首页状态：源、分类页签、筛选、分页、追漫书架、最近续看 */
internal class ComicHomeState {
    var sources by mutableStateOf<List<ComicSource>>(emptyList())
    var source by mutableStateOf<ComicSource?>(null)
    var classes by mutableStateOf<List<ComicClass>>(emptyList())
    var tab by mutableStateOf("")
    var items by mutableStateOf<List<ComicItem>>(emptyList())
    var page by mutableStateOf(1)
    var more by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var shelf by mutableStateOf<List<ComicItem>>(emptyList())
    var latestProgress by mutableStateOf<ComicProgress?>(null)
    var revision by mutableStateOf(0)

    var filters by mutableStateOf<Map<String, List<FilterGroup>>>(emptyMap())
    var filterSel by mutableStateOf<Map<String, String>>(emptyMap())
    var filterOpen by mutableStateOf(false)

    fun filterGroups(): List<FilterGroup> {
        val direct = filters[tab]
        if (!direct.isNullOrEmpty()) return direct
        return filters.values.firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    fun activeFilterCount(): Int = ReadingFilters.activeCount(filterGroups(), filterSel)

    private fun ext(): String = ReadingFilters.encodeExt(filterSel, filterGroups())

    fun openTab(classId: String) {
        tab = classId
        filterSel = emptyMap()
    }

    suspend fun pickFilter(group: FilterGroup, value: String) {
        if (tab.isBlank()) {
            val owner = filters.entries.firstOrNull { entry -> entry.value.any { it.key == group.key } }?.key
            tab = owner ?: classes.firstOrNull()?.id.orEmpty()
        }
        filterSel = if (value.isBlank()) filterSel - group.key else filterSel + (group.key to value)
        load(true)
    }

    suspend fun resetFilters() {
        filterSel = emptyMap()
        load(true)
    }

    private var started = false

    suspend fun start() {
        if (started) {
            refreshLocal()
            val previous = source
            reloadSources()
            if (source != previous) {
                filterSel = emptyMap()
                filters = emptyMap()
                tab = ""
                items = emptyList()
                classes = emptyList()
                page = 1
                more = false
                error = null
            }
            if (source != null && !loading && (source != previous || (items.isEmpty() && classes.isEmpty()))) {
                load(true)
            }
            return
        }
        started = true
        sources = ComicStore.sources()
        source = ComicStore.selectedSource(sources)
        refreshLocal()
        load(true)
    }

    fun refreshLocal() {
        shelf = ComicStore.shelf()
        latestProgress = ComicStore.progressList().firstOrNull()
    }

    fun reloadSources() {
        sources = ComicStore.sources()
        val current = source
        source = sources.firstOrNull { it.key == current?.key } ?: ComicStore.selectedSource(sources)
    }

    fun selectSource(next: ComicSource) {
        if (source?.key == next.key) return
        source = next
        filters = emptyMap()
        filterSel = emptyMap()
        ComicStore.selectSource(next)
        tab = ""
        items = emptyList()
        classes = emptyList()
        error = null
        loading = false
        more = false
        page = 1
    }

    private var requestId = 0L

    suspend fun load(reset: Boolean) {
        val src = source ?: return
        if (loading && !reset) return
        val request = ++requestId
        loading = true
        error = null
        val target = if (reset) 1 else page + 1
        try {
            if (tab.isBlank()) {
                val home = ComicRepository.home(src)
                if (request != requestId || src != source) return
                classes = home.classes
                filters = home.filters
                items = home.items.distinctBy { it.id }
                page = 1
                more = false
            } else {
                val result = ComicRepository.category(src, tab, target, ext())
                if (request == requestId && src == source) apply(result, reset)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (request != requestId || src != source) return
            this.error = error.message?.takeIf { it.isNotBlank() } ?: "加载失败，请检查漫画源地址"
        } finally {
            if (request == requestId) loading = false
        }
    }

    private fun apply(result: ComicPageResult, reset: Boolean) {
        val before = if (reset) 0 else items.size
        items = (if (reset) result.items else items + result.items).distinctBy { it.id }
        page = result.page
        more = items.size > before && result.pageCount > result.page
    }
}

@Composable
internal fun ComicHomeScreen(
    state: ComicHomeState,
    bottomPadding: Dp,
    onOpen: (ComicItem) -> Unit,
    onResume: (ComicProgress) -> Unit,
    onSearch: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onShelf: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val context = LocalContext.current
    var style by remember { mutableStateOf(ReadingStylePrefs.load()) }
    var pickerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { state.start() }
    LaunchedEffect(state.revision) { state.refreshLocal() }

    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(gridState) {
        snapshotFlow { nearEnd }.collect { reached ->
            if (reached && state.more && !state.loading) scope.launch { state.load(false) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ReadingHomeTopBar(
            domain = ReadingDomain.Comic,
            sourceName = state.source?.name,
            shelfCount = state.shelf.size,
            onPickSource = { pickerOpen = true },
            onSearch = onSearch,
            onShelf = onShelf,
            onDownloads = onDownloads,
            onHistory = onHistory,
        )

        if (state.source == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReadingEmpty(
                    text = "当前接口配置里没有漫画站点。\n可在「设置 → 特殊源归类 → 漫画」中添加站源。",
                    icon = ReadingDomain.Comic.icon,
                    actionLabel = "重新选择源",
                    onAction = { pickerOpen = true },
                )
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cols = readingGridColumns(maxWidth, style, ReadingDomain.Comic)
                val horizPad = if (maxWidth >= 720.dp) 20.dp else 14.dp
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizPad,
                        end = horizPad,
                        top = 2.dp,
                        bottom = bottomSpacer(bottomPadding),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (style.isGrid) 16.dp else 10.dp),
                ) {
                    state.latestProgress?.let { recent ->
                        item(key = "continue_comic", span = { GridItemSpan(maxLineSpan) }) {
                            ReadingContinueCard(
                                domain = ReadingDomain.Comic,
                                title = recent.item.name,
                                subtitle = recent.percentHint,
                                cover = recent.item.cover,
                                badge = "继续追漫",
                                onClick = { onResume(recent) },
                                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                            )
                        }
                    }

                    if (state.classes.isNotEmpty() || state.filterGroups().isNotEmpty()) {
                        item(key = "class_row", span = { GridItemSpan(maxLineSpan) }) {
                            ReadingClassRow(
                                classes = state.classes.map { it.id to it.name },
                                currentId = state.tab.ifBlank { state.classes.firstOrNull()?.id.orEmpty() },
                                onSelect = { id ->
                                    if (state.tab != id) {
                                        state.openTab(id)
                                        scope.launch { state.load(true) }
                                    }
                                },
                                filterAvailable = state.filterGroups().isNotEmpty(),
                                filterVisible = state.filterOpen,
                                onToggleFilter = { state.filterOpen = !state.filterOpen },
                                style = style,
                                onPickStyle = { picked ->
                                    style = picked
                                    ReadingStylePrefs.save(style)
                                    toastStyle(context, style)
                                },
                                domain = ReadingDomain.Comic,
                                activeFilterCount = state.activeFilterCount(),
                            )
                        }
                    }

                    if (state.filterGroups().isNotEmpty()) {
                        item(key = "filter_rows", span = { GridItemSpan(maxLineSpan) }) {
                            ReadingFilterRows(
                                groups = state.filterGroups(),
                                selected = state.filterSel,
                                onSelect = { group, value -> scope.launch { state.pickFilter(group, value) } },
                                domain = ReadingDomain.Comic,
                                visible = state.filterOpen,
                            )
                        }
                    }

                    val message = state.error
                    if (message != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ComicError(message) { scope.launch { state.load(true) } }
                        }
                    } else if (state.loading && state.items.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ReadingGridSkeleton(columns = cols.coerceAtLeast(3), domain = ReadingDomain.Comic)
                        }
                    } else if (!state.loading && state.items.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ComicEmpty("这个分类暂时没有返回漫画，换个分类或检查站源。")
                        }
                    }

                    gridItems(state.items, key = { it.sourceKey + "/" + it.id }) { item ->
                        if (style.isGrid) {
                            ComicItemCell(item) { onOpen(item) }
                        } else {
                            ReadingListItem(
                                name = item.name,
                                cover = item.cover,
                                author = item.author,
                                remarks = item.remarks,
                                intro = item.intro,
                                style = style,
                                domain = ReadingDomain.Comic,
                                onClick = { onOpen(item) },
                            )
                        }
                    }

                    if (state.items.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (state.loading) {
                                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.8.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    text = when {
                                        state.loading -> "正在加载更多…"
                                        state.more -> "上滑加载更多"
                                        else -> "— 已经到底了 —"
                                    },
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        ComicSourcePicker(
            sources = state.sources,
            currentKey = state.source?.key.orEmpty(),
            onDismiss = { pickerOpen = false },
            onSelect = { source ->
                pickerOpen = false
                val changed = state.source?.key != source.key
                state.selectSource(source)
                if (changed) scope.launch { state.load(true) }
            },
        )
    }
}
