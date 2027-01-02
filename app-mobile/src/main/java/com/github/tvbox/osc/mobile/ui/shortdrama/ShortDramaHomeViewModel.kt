package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class DramaTheaterLevel(val id: String, val title: String)

internal data class DramaHomeState(
    val sources: List<SourceBean> = emptyList(),
    val sourceKey: String = "",
    val sourceName: String = "",
    /** style declared on the source in the interface config; wins over class and item styles. */
    val sourceStyle: DramaStyle? = null,
    val tab: Int = 0,
    val homeLoading: Boolean = true,
    val homeError: String = "",
    val categories: List<DramaCategory> = emptyList(),
    val selectedCategory: String = "",
    val filters: List<DramaFilter> = emptyList(),
    val selectedFilters: Map<String, String> = emptyMap(),
    val levels: List<DramaTheaterLevel> = emptyList(),
    val folderTitle: String = "",
    val items: List<DramaItem> = emptyList(),
    val listLoading: Boolean = false,
    val listError: String = "",
    val page: Int = 1,
    val pageCount: Int = 1,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val feedLoading: Boolean = true,
    val feedLoadingMore: Boolean = false,
    val feedError: String = "",
    val feed: List<DramaItem> = emptyList(),
    val feedDetails: Map<String, DramaDetail> = emptyMap(),
    val feedDetailErrors: Map<String, String> = emptyMap(),
    val feedIndex: Int = 0,
    val feedGeneration: Int = 0,
)

/** Short-drama navigation owns its source and never changes the main home source. */
internal class ShortDramaHomeViewModel : ViewModel() {
    private val mutable = MutableStateFlow(DramaHomeState())
    val state = mutable.asStateFlow()
    private var initialized = false
    private var sourceSignature = ""
    private var home: DramaHome? = null
    private var homeJob: Job? = null
    private var listJob: Job? = null
    private var feedJob: Job? = null
    private var feedMoreJob: Job? = null
    private var feedRetryJob: Job? = null
    private var homeGeneration = 0
    private var listGeneration = 0
    private var feedGeneration = 0
    private var feedRequest = 0
    private var feedActive = false
    private var feedDirection = 1
    private var feedLoader: ShortDramaFeedLoader? = null
    private var lastBrowsedKey = ""
    private var deferredFeedFailure: DramaItem? = null
    private var consecutiveSkips = 0
    private var feedAutoRetries = 0
    private val detailJobs = mutableMapOf<String, Job>()
    private var detailWindow = emptyList<DramaItem>()
    private val detailCache = LinkedHashMap<String, DramaDetail>(DETAIL_CACHE_SIZE, .75f, true)

    fun syncSources(force: Boolean = false) {
        val sources = ShortDramaRepository.sources()
        val selected = ShortDramaRepository.selectedSource()
        // 签名带上 ext/type/jar：同 key 站源定义被接口版/本地版互换时也要认出变化并刷新，
        // 否则底部显示已选本地源、推荐流却还播着旧定义的内容。
        val signature = Hawk.get(HawkConfig.API_URL, "") + "|" + sources.joinToString("|") {
            "${it.key}:${it.api}:${it.name}:${it.ext}:${it.type}:${it.jar}:" +
                "${it.category}:${it.genre}:${it.style}:${it.categories.orEmpty().joinToString(",")}"
        }
        val changed = force || !initialized || signature != sourceSignature || selected?.key.orEmpty() != mutable.value.sourceKey
        initialized = true
        sourceSignature = signature
        mutable.update { it.copy(sources = sources, sourceKey = selected?.key.orEmpty(), sourceName = selected?.name.orEmpty(),
            sourceStyle = selected?.key?.let(ShortDramaRepository::sourceStyle)) }
        if (!changed) return
        loadTheater()
        refreshFeed()
    }

    fun selectSource(key: String) {
        ShortDramaRepository.selectSource(key)
        // 不强制跳剧场：留在当前页，推荐流/剧场都按新选源立即刷新。
        syncSources(force = true)
    }

    fun selectTab(tab: Int) {
        if (mutable.value.tab == tab && tab == 0) refreshFeed()
        mutable.update { it.copy(tab = tab) }
    }

    fun loadTheater() {
        homeJob?.cancel()
        listJob?.cancel()
        val generation = ++homeGeneration
        ++listGeneration
        val sourceKey = mutable.value.sourceKey
        home = null
        mutable.update {
            it.copy(homeLoading = sourceKey.isNotEmpty(), homeError = if (sourceKey.isEmpty()) "没有找到短剧源" else "",
                categories = emptyList(), selectedCategory = "", items = emptyList(), levels = emptyList(),
                folderTitle = "", selectedFilters = emptyMap(), filters = emptyList(), listError = "", listLoading = false)
        }
        if (sourceKey.isEmpty()) return
        homeJob = viewModelScope.launch {
            try {
                val result = ShortDramaRepository.home(sourceKey)
                if (generation != homeGeneration) return@launch
                home = result
                val categories = result.categories.toMutableList()
                if (result.items.isNotEmpty() && categories.none { it.id == "recommend" || it.name == "推荐" || it.name == "精选" }) {
                    categories.add(0, DramaCategory("recommend", "精选"))
                }
                mutable.update { it.copy(homeLoading = false, categories = categories, homeError = "") }
                // 默认分类选第一个短剧分类，源把听书排前面时不默认进听书。
                (categories.firstOrNull { !isReadingDramaCategory(it) } ?: categories.firstOrNull())
                    ?.let { selectCategory(it.id) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (generation == homeGeneration) mutable.update { it.copy(homeLoading = false, homeError = error.message ?: "加载失败") }
            }
        }
    }

    fun selectCategory(id: String) {
        val filters = home?.filters?.get(id).orEmpty()
        mutable.update { it.copy(selectedCategory = id, levels = emptyList(), folderTitle = "",
            filters = filters, selectedFilters = filters.associate { f -> f.key to f.initial }) }
        loadCategory()
    }

    fun moveCategory(delta: Int) {
        val current = mutable.value
        if (current.levels.isNotEmpty()) return
        val index = current.categories.indexOfFirst { it.id == current.selectedCategory }
        current.categories.getOrNull(index + delta)?.let { selectCategory(it.id) }
    }

    fun enterFolder(item: DramaItem) {
        if (item.id.isEmpty()) return
        mutable.update { it.copy(levels = it.levels + DramaTheaterLevel(it.selectedCategory, it.folderTitle),
            folderTitle = item.name, selectedCategory = item.id, filters = emptyList(), selectedFilters = emptyMap()) }
        loadCategory()
    }

    fun backFolder(): Boolean {
        val current = mutable.value
        val previous = current.levels.lastOrNull() ?: return false
        val levels = current.levels.dropLast(1)
        val filters = if (levels.isEmpty()) home?.filters?.get(previous.id).orEmpty() else emptyList()
        mutable.update { it.copy(levels = levels, selectedCategory = previous.id,
            folderTitle = if (levels.isEmpty()) "" else previous.title,
            filters = filters, selectedFilters = filters.associate { f -> f.key to f.initial }) }
        loadCategory()
        return true
    }

    fun selectFilter(key: String, value: String) {
        mutable.update { it.copy(selectedFilters = it.selectedFilters + (key to value)) }
        loadCategory()
    }

    fun loadCategory(more: Boolean = false) {
        val current = mutable.value
        if (current.sourceKey.isEmpty() || current.selectedCategory.isEmpty()) return
        if (more && (current.loadingMore || !current.hasMore || current.listLoading)) return
        listJob?.cancel()
        val generation = ++listGeneration
        val page = if (more) current.page + 1 else 1
        if (current.selectedCategory == "recommend" && current.levels.isEmpty()) {
            mutable.update { it.copy(items = home?.items.orEmpty(), listLoading = false, listError = "", page = 1, pageCount = 1, hasMore = false) }
            return
        }
        mutable.update { it.copy(listLoading = !more, loadingMore = more, listError = if (more) it.listError else "") }
        listJob = viewModelScope.launch {
            try {
                val result = ShortDramaRepository.category(current.sourceKey, current.selectedCategory, page, current.selectedFilters)
                if (generation != listGeneration) return@launch
                mutable.update { it.copy(items = if (more) merge(it.items, result.items) else result.items,
                    listLoading = false, loadingMore = false, page = page, pageCount = result.pageCount,
                    hasMore = result.items.isNotEmpty() && (result.pageCount <= 0 || page < result.pageCount)) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (generation == listGeneration) mutable.update { it.copy(listLoading = false, loadingMore = false, listError = error.message ?: "加载失败") }
            }
        }
    }

    fun refreshFeed(resetAutoRetries: Boolean = true) {
        val generation = ++feedGeneration
        cancelFeedRequests()
        cancelDetailRequests()
        detailCache.clear()
        detailWindow = emptyList()
        // 推荐流只播底部当前选中的站源：此前混播全部短剧源，底部显示已选
        // [本地]红果、内容却还是接口红果，必须手动再点一次才切过去。
        feedLoader = ShortDramaFeedLoader(
            sourceKeys = listOfNotNull(mutable.value.sourceKey.takeIf { it.isNotEmpty() }),
            loadHome = ShortDramaRepository::home,
            loadCategory = { source, category, page -> ShortDramaRepository.category(source, category, page) },
        )
        ShortDramaRepository.invalidatePlayCache()
        consecutiveSkips = 0
        if (resetAutoRetries) feedAutoRetries = 0
        deferredFeedFailure = null
        lastBrowsedKey = ""
        feedDirection = 1
        mutable.update { it.copy(feedLoading = true, feedLoadingMore = false, feedError = "", feed = emptyList(),
            feedDetails = emptyMap(), feedDetailErrors = emptyMap(), feedIndex = 0, feedGeneration = generation) }
        if (feedActive) startFeedLoad(initial = true)
    }

    /** Visibility comes from the feed route, including its overlays and the app's current tab. */
    fun setFeedActive(active: Boolean) {
        if (feedActive == active) return
        feedActive = active
        if (!active) {
            deferredFeedFailure = null
            cancelFeedRequests()
            cancelDetailRequests()
            mutable.update { it.copy(feedLoading = false, feedLoadingMore = false) }
            return
        }
        if (!initialized) return
        // 冷启动/覆盖安装后首次加载可能赶上接口与本地脚本还没就绪而失败：
        // 重新进入推荐页时自动再试，不把错误页钉死到重启为止。
        if (mutable.value.feed.isEmpty() && mutable.value.feedError.isNotEmpty()) {
            feedAutoRetries = 0
            mutable.update { it.copy(feedError = "") }
            startFeedLoad(initial = true)
            return
        }
        if (mutable.value.feedError.isNotEmpty()) return
        if (mutable.value.feed.isEmpty()) startFeedLoad(initial = true)
        else {
            preloadAround(mutable.value.feedIndex)
            loadMoreFeed()
        }
    }

    private fun loadMoreFeed() {
        if (!feedActive || !needsMoreFeed() || mutable.value.feedError.isNotEmpty()) return
        if (feedJob?.isActive == true || feedMoreJob?.isActive == true) return
        val wait = feedLoader?.retryDelayMs() ?: return
        if (wait > 0) scheduleFeedRetry(wait) else startFeedLoad(initial = false)
    }

    private fun startFeedLoad(initial: Boolean) {
        if (!feedActive || feedJob?.isActive == true || feedMoreJob?.isActive == true) return
        val loader = feedLoader ?: return
        val generation = feedGeneration
        val request = ++feedRequest
        feedRetryJob?.cancel()
        feedRetryJob = null
        mutable.update { it.copy(feedLoading = initial && it.feed.isEmpty(), feedLoadingMore = !initial) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                loader.append(if (initial) 6 else 4) { items ->
                    if (generation == feedGeneration && request == feedRequest && feedActive) {
                        feedAutoRetries = 0
                        mutable.update { it.copy(feed = merge(it.feed, items), feedLoading = false, feedLoadingMore = true, feedError = "") }
                        deferredFeedFailure?.takeIf { mutable.value.feed.size > 1 }?.let { failed ->
                            deferredFeedFailure = null
                            failFeed(failed)
                        }
                        preloadAround(mutable.value.feedIndex)
                    }
                }
                if (generation == feedGeneration && request == feedRequest && mutable.value.feed.isEmpty()) {
                    val reason = loader.lastFailure.takeIf { it.isNotBlank() }
                    mutable.update { it.copy(feedError = when {
                        it.sources.isEmpty() -> "没有可用的短剧源"
                        reason != null -> "未能加载到短剧内容（$reason）"
                        else -> "未能加载到短剧内容"
                    }) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == feedGeneration && request == feedRequest && mutable.value.feed.isEmpty()) {
                    mutable.update { it.copy(feedError = failure.message ?: "加载推荐失败，请重试") }
                }
            } finally {
                // A cancelled batch must not clear the flags belonging to its replacement.
                if (generation == feedGeneration && request == feedRequest) {
                    if (initial) feedJob = null else feedMoreJob = null
                    mutable.update { it.copy(feedLoading = false, feedLoadingMore = false) }
                    deferredFeedFailure?.let { failed ->
                        deferredFeedFailure = null
                        failFeed(failed)
                    }
                    if (feedActive && mutable.value.feed.isNotEmpty() && mutable.value.feedError.isEmpty() && needsMoreFeed()) {
                        loader.retryDelayMs()?.let { scheduleFeedRetry(it.coerceAtLeast(250L)) }
                    }
                    // 首次冷启动接口/本地 Python 源未就绪时首刷会超时或未加载成功，
                    // 此前空推荐只报错不重试，必须重启才好。现在等3/6/12秒有限次
                    // 自动重试，成功即停；手动重试按钮照常可用。
                    if (feedActive && mutable.value.feed.isEmpty() && mutable.value.feedError.isNotEmpty() &&
                        mutable.value.sources.isNotEmpty() && feedAutoRetries < 3
                    ) {
                        feedAutoRetries++
                        val wait = 3_000L shl (feedAutoRetries - 1)
                        feedRetryJob = viewModelScope.launch {
                            delay(wait)
                            feedRetryJob = null
                            if (generation == feedGeneration && feedActive && mutable.value.feed.isEmpty()) {
                                // 新加载器重刷，避开旧加载器的失败退避把重试空转掉
                                refreshFeed(resetAutoRetries = false)
                            }
                        }
                    }
                }
            }
        }
        if (initial) feedJob = job else feedMoreJob = job
        job.start()
    }

    private fun needsMoreFeed(): Boolean = mutable.value.run { feed.size - feedIndex <= 3 }

    private fun scheduleFeedRetry(wait: Long) {
        if (!feedActive || feedRetryJob?.isActive == true) return
        val generation = feedGeneration
        feedRetryJob = viewModelScope.launch {
            delay(wait)
            feedRetryJob = null
            if (generation == feedGeneration) loadMoreFeed()
        }
    }

    private fun cancelFeedRequests() {
        ++feedRequest
        feedJob?.cancel()
        feedMoreJob?.cancel()
        feedRetryJob?.cancel()
        feedJob = null
        feedMoreJob = null
        feedRetryJob = null
    }

    private fun recordFeedBrowse(item: DramaItem) {
        if (lastBrowsedKey == item.key) return
        lastBrowsedKey = item.key
        ShortDramaRepository.recordBrowse(item)
    }

    fun setFeedIndex(index: Int) {
        val previous = mutable.value.feedIndex
        mutable.update { it.copy(feedIndex = index.coerceIn(0, (it.feed.size - 1).coerceAtLeast(0))) }
        val selected = mutable.value.feedIndex
        if (selected != previous) feedDirection = if (selected > previous) 1 else -1
        mutable.value.feed.getOrNull(selected)?.let(::recordFeedBrowse)
        preloadAround(selected)
        loadMoreFeed()
    }

    fun feedPlayed() { consecutiveSkips = 0 }

    fun failFeed(item: DramaItem) {
        val state = mutable.value
        val index = state.feedIndex
        if (state.feed.getOrNull(index) != item) return
        // The first published title may fail while slower sources are still filling this batch.
        if (state.feed.size <= 1 && (feedJob?.isActive == true || feedMoreJob?.isActive == true)) {
            deferredFeedFailure = item
            return
        }
        consecutiveSkips++
        if (consecutiveSkips >= 5 || state.feed.size <= 1) {
            cancelFeedRequests()
            cancelDetailRequests()
            mutable.update { it.copy(feedError = "连续播放失败，请重试或切换短剧源", feedLoading = false, feedLoadingMore = false) }
            return
        }
        val remaining = state.feed.toMutableList().apply { removeAt(index) }
        mutable.update { it.copy(feed = remaining, feedIndex = minOf(index, remaining.lastIndex)) }
        remaining.getOrNull(mutable.value.feedIndex)?.let(::recordFeedBrowse)
        preloadAround(mutable.value.feedIndex)
        loadMoreFeed()
    }

    fun retryFeedDetail(item: DramaItem) {
        mutable.update { it.copy(feedDetailErrors = it.feedDetailErrors - item.key) }
        preloadAround(mutable.value.feedIndex)
    }

    private fun preloadAround(index: Int) {
        if (!feedActive || mutable.value.feedError.isNotEmpty()) return
        val current = mutable.value
        detailWindow = listOf(index, index + feedDirection, index + 2 * feedDirection, index - feedDirection)
            .distinct().mapNotNull { current.feed.getOrNull(it) }
        val keys = detailWindow.map { it.key }.toSet()
        detailWindow.forEach { detailCache[it.key] }
        mutable.update { it.copy(feedDetailErrors = it.feedDetailErrors.filterKeys(keys::contains)) }
        trimDetailCache(keys)
        drainDetailQueue()
    }

    private fun drainDetailQueue() {
        if (!feedActive || mutable.value.feedError.isNotEmpty()) return
        // Reserve the available slots for the current title before speculative neighbours.
        val wanted = detailWindow.filter { it.key !in detailCache && it.key !in mutable.value.feedDetailErrors }
            .take(DETAIL_CONCURRENCY)
        val keys = wanted.map { it.key }.toSet()
        detailJobs.keys.filter { it !in keys }.toList().forEach { key -> detailJobs.remove(key)?.cancel() }
        wanted.forEach { item -> if (item.key !in detailJobs) loadFeedDetail(item) }
    }

    private fun trimDetailCache(keep: Set<String>) {
        while (detailCache.size > DETAIL_CACHE_SIZE) {
            val oldest = detailCache.keys.firstOrNull { it !in keep } ?: break
            detailCache.remove(oldest)
        }
        mutable.update { it.copy(feedDetails = LinkedHashMap(detailCache)) }
    }

    private fun cancelDetailRequests() {
        val jobs = detailJobs.values.toList()
        detailJobs.clear()
        jobs.forEach { it.cancel() }
    }

    private fun loadFeedDetail(item: DramaItem) {
        if (!feedActive || item.key in detailCache || item.key in detailJobs || item.key in mutable.value.feedDetailErrors) return
        val generation = feedGeneration
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val detail = withTimeoutOrNull(DETAIL_TIMEOUT_MS) { ShortDramaRepository.detail(item) }
                    ?: error("详情请求超时，请重试")
                if (generation != feedGeneration) return@launch
                if (detail.sources.none { it.episodes.isNotEmpty() }) error("暂无可播放的剧集")
                detailCache[item.key] = detail
                trimDetailCache(detailWindow.map { it.key }.toSet())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == feedGeneration) mutable.update { it.copy(feedDetailErrors = it.feedDetailErrors + (item.key to (error.message ?: "加载失败"))) }
            } finally {
                if (generation == feedGeneration && detailJobs[item.key] === coroutineContext[Job]) {
                    detailJobs.remove(item.key)
                    drainDetailQueue()
                }
            }
        }
        detailJobs[item.key] = job
        job.start()
    }

    private fun merge(previous: List<DramaItem>, next: List<DramaItem>): List<DramaItem> =
        (previous + next).distinctBy { it.key }

    private companion object {
        const val DETAIL_CONCURRENCY = 2
        const val DETAIL_CACHE_SIZE = 24
        const val DETAIL_TIMEOUT_MS = 12_000L
    }
}

internal val DramaItem.key: String get() = "$sourceKey|$id"
