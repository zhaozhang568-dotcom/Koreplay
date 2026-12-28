package com.github.tvbox.osc.mobile.ext.novel.ui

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
import com.github.tvbox.osc.mobile.ext.novel.data.NovelProgress
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.reading.data.FilterGroup
import com.github.tvbox.osc.mobile.reading.data.ReadingClass
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.ReadingClassRow
import com.github.tvbox.osc.mobile.reading.ui.ReadingContinueCard
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingError
import com.github.tvbox.osc.mobile.reading.ui.ReadingFilterRows
import com.github.tvbox.osc.mobile.reading.ui.ReadingGridSkeleton
import com.github.tvbox.osc.mobile.reading.ui.ReadingHomeTopBar
import com.github.tvbox.osc.mobile.reading.ui.ReadingItemCell
import com.github.tvbox.osc.mobile.reading.ui.ReadingListItem
import com.github.tvbox.osc.mobile.reading.ui.ReadingSourcePicker
import com.github.tvbox.osc.mobile.reading.ui.ReadingStylePrefs
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer
import com.github.tvbox.osc.mobile.reading.ui.readingGridColumns
import com.github.tvbox.osc.mobile.reading.ui.toastStyle
import kotlinx.coroutines.launch

/** 小说首页状态：源、分类、筛选、分页、书架、最近续读 */
internal class NovelHomeState {
    var sources by mutableStateOf<List<ReadingSource>>(emptyList())
    var source by mutableStateOf<ReadingSource?>(null)
    var classes by mutableStateOf<List<ReadingClass>>(emptyList())
    var tab by mutableStateOf("")
    var items by mutableStateOf<List<ReadingItem>>(emptyList())
    var page by mutableStateOf(1)
    var more by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var shelf by mutableStateOf<List<ReadingItem>>(emptyList())
    var latestProgress by mutableStateOf<NovelProgress?>(null)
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

    fun refreshLocal() {
        shelf = NovelStore.shelf()
        latestProgress = NovelStore.progressList().firstOrNull()
    }

    private var started = false

    suspend fun start() {
        if (started) {
            refreshLocal()
            val previous = source
            sources = NovelStore.sources()
            source = sources.firstOrNull { it.key == previous?.key } ?: NovelStore.selectedSource(sources)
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
        sources = NovelStore.sources()
        source = NovelStore.selectedSource(sources)
        refreshLocal()
        load(true)
    }

    fun selectSource(next: ReadingSource) {
        if (source?.key == next.key) return
        source = next
        filters = emptyMap()
        filterSel = emptyMap()
        NovelStore.selectSource(next)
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
                val home = NovelRepository.home(src)
                if (request != requestId || src != source) return
                classes = home.classes
                filters = home.filters
                items = home.items.distinctBy { it.id }
                page = 1
                more = false
            } else {
                val result = NovelRepository.category(src, tab, target, ext())
                if (request == requestId && src == source) apply(result, reset)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (request != requestId || src != source) return
            error = e.message?.takeIf(String::isNotBlank) ?: "加载失败，请检查小说源地址"
        } finally {
            if (request == requestId) loading = false
        }
    }

    private fun apply(result: ReadingPageResult, reset: Boolean) {
        val before = if (reset) 0 else items.size
        items = (if (reset) result.items else items + result.items).distinctBy { it.id }
        page = result.page
        more = items.size > before && result.pageCount > result.page
    }
}

@Composable
internal fun NovelHomeScreen(
    state: NovelHomeState,
    bottomPadding: Dp,
    onOpen: (ReadingItem) -> Unit,
    onResume: (NovelProgress) -> Unit,
    onSearch: () -> Unit,
    onHistory: () -> Unit,
    onShelf: () -> Unit,
    onDownloads: () -> Unit,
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
            domain = ReadingDomain.Novel,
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
                    text = "当前接口配置里没有小说站点。\n可在「设置 → 特殊源归类 → 小说」中添加站源。",
                    icon = ReadingDomain.Novel.icon,
                    actionLabel = "重新选择源",
                    onAction = { pickerOpen = true },
                )
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cols = readingGridColumns(maxWidth, style, ReadingDomain.Novel)
                val horizPad = if (maxWidth >= 720.dp) 20.dp else 14.dp
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizPad,
                        end = horizPad,
                        top = 2.dp,
                        bottom = readingBottomSpacer(bottomPadding),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (style.isGrid) 12.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (style.isGrid) 16.dp else 10.dp),
                ) {
                    state.latestProgress?.let { recent ->
                        item(key = "continue_reading", span = { GridItemSpan(maxLineSpan) }) {
                            ReadingContinueCard(
                                domain = ReadingDomain.Novel,
                                title = recent.item.name,
                                subtitle = recent.hint,
                                cover = recent.item.cover,
                                badge = "最近阅读",
                                progressFraction = recent.offset / 1000f,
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
                                domain = ReadingDomain.Novel,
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
                                domain = ReadingDomain.Novel,
                                visible = state.filterOpen,
                            )
                        }
                    }

                    val message = state.error
                    if (message != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ReadingError(message) { scope.launch { state.load(true) } }
                        }
                    } else if (state.loading && state.items.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ReadingGridSkeleton(columns = cols.coerceAtLeast(3), domain = ReadingDomain.Novel)
                        }
                    } else if (!state.loading && state.items.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ReadingEmpty("这个分类暂时没有返回书籍，换个分类或站点试试。", icon = ReadingDomain.Novel.icon)
                        }
                    }

                    gridItems(state.items, key = { it.sourceKey + "/" + it.id }) { item ->
                        if (style.isGrid) {
                            ReadingItemCell(item, domain = ReadingDomain.Novel) { onOpen(item) }
                        } else {
                            ReadingListItem(
                                name = item.name,
                                cover = item.cover,
                                author = item.author,
                                remarks = item.remarks,
                                intro = item.intro,
                                style = style,
                                domain = ReadingDomain.Novel,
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
        ReadingSourcePicker(
            sources = state.sources,
            currentKey = state.source?.key.orEmpty(),
            onDismiss = { pickerOpen = false },
            onSelect = { source ->
                pickerOpen = false
                val changed = state.source?.key != source.key
                state.selectSource(source)
                if (changed) scope.launch { state.load(true) }
            },
            domain = ReadingDomain.Novel,
        )
    }
}
