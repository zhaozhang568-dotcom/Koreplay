package com.github.tvbox.osc.mobile.ui.shortdrama

import com.github.tvbox.osc.mobile.data.shortdrama.DramaCategory
import com.github.tvbox.osc.mobile.data.shortdrama.DramaHome
import com.github.tvbox.osc.mobile.data.shortdrama.DramaItem
import com.github.tvbox.osc.mobile.data.shortdrama.DramaPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

/** 阅读类分类（听书/小说/漫画）：短剧推荐与默认分类不进，剧场里仍可手动点开。 */
internal fun isReadingDramaCategory(category: DramaCategory): Boolean {
    val id = category.id.trim().lowercase()
    val name = category.name.trim()
    // 只按听书 id 排：红果 comic 是漫剧、ai_comic 是 AI 剧，都是短剧不能误排。
    return id in setOf("audio", "audiobook") ||
        listOf("听书", "聽書", "有声书", "有聲書", "小说", "小說", "漫画", "漫畫").any { name.contains(it) }
}

/** 阅读类条目（如红果听书 audio: 前缀）：不进短剧推荐流。 */
internal fun isReadingDramaItem(item: DramaItem): Boolean =
    item.id.trim().lowercase().startsWith("audio:") ||
        listOf("听书", "聽書", "有声书", "有聲書", "小说", "小說", "漫画", "漫畫").any { item.type.contains(it) }

/** One recommendation generation. Sources keep their cursors when an inactive tab cancels a batch. */
internal class ShortDramaFeedLoader(
    sourceKeys: List<String>,
    private val loadHome: suspend (String) -> DramaHome,
    private val loadCategory: suspend (String, String, Int) -> DramaPage,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val random: Random = Random.Default,
    // 冷启动本地脚本源初始化本身最长可达30秒，推荐还要 home+category 两轮，
    // 旧的12秒请求上限会在源还没就绪时先把推荐判死、只剩未能加载。
    private val requestTimeoutMs: Long = 35_000,
    private val batchTimeoutMs: Long = 45_000,
) {
    private class Cursor(val sourceKey: String) {
        var home: DramaHome? = null
        var categories: List<DramaCategory> = emptyList()
        var categoryIndex = 0
        val pages = mutableMapOf<String, Int>()
        val exhausted = mutableSetOf<String>()
        val pending = mutableListOf<DramaItem>()
        var availableAt = 0L
        var failures = 0

        val hasMore: Boolean get() = home == null || pending.isNotEmpty() || categories.any { it.id !in exhausted }
    }

    /** 最近一次失败原因，空推荐时带给界面，别只剩一句未能加载无从下手。 */
    var lastFailure: String = ""
        private set
    private val cursors = sourceKeys.distinct().map(::Cursor)
    private val seen = mutableSetOf<String>()
    private val batchLock = Mutex()
    private var availableAt = 0L

    /** Null means every declared category was exhausted; a positive delay prevents empty-batch loops. */
    fun retryDelayMs(): Long? {
        val sourceAt = cursors.filter { it.hasMore }.minOfOrNull { it.availableAt } ?: return null
        return (maxOf(availableAt, sourceAt) - now()).coerceAtLeast(0)
    }

    /** Publish each ready source immediately; a slow source never holds already usable titles. */
    suspend fun append(count: Int, onItems: (List<DramaItem>) -> Unit): Int = batchLock.withLock {
        if (count <= 0 || (retryDelayMs() ?: return@withLock 0) > 0) return@withLock 0
        var appended = 0
        withTimeoutOrNull(batchTimeoutMs) {
            // A single configured source can fill the buffer too, using its next page/pending titles.
            for (round in 0 until 3) {
                val eligible = cursors.filter { it.hasMore && it.availableAt <= now() }.shuffled(random)
                if (eligible.isEmpty() || appended >= count) break
                loadRound(eligible) { cursor, items ->
                    val fresh = items.filter { it.key !in seen }.distinctBy { it.key }.take(count - appended)
                    if (fresh.isNotEmpty()) {
                        coroutineContext.ensureActive()
                        onItems(fresh)
                        seen += fresh.map { it.key }
                        appended += fresh.size
                    }
                    // Unpublished titles stay queued if a faster source filled this batch first.
                    cursor.pending.removeAll { it.key in seen }
                    appended < count
                }
            }
        }
        availableAt = if (appended == 0) now() + EMPTY_BATCH_BACKOFF_MS else 0L
        appended
    }

    private suspend fun loadRound(
        sources: List<Cursor>,
        consume: suspend (Cursor, List<DramaItem>) -> Boolean,
    ) = coroutineScope {
        val queue = Channel<Cursor>(Channel.UNLIMITED)
        sources.forEach { queue.trySend(it) }
        queue.close()
        val ready = Channel<Pair<Cursor, List<DramaItem>>>(Channel.UNLIMITED)
        val workers = List(minOf(SOURCE_CONCURRENCY, sources.size)) {
            launch {
                for (cursor in queue) {
                    val items = try {
                        withTimeoutOrNull(requestTimeoutMs) { nextItems(cursor) }
                            ?: throw IllegalStateException("推荐源请求超时")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        lastFailure = failure.message.orEmpty()
                        cursor.failures = (cursor.failures + 1).coerceAtMost(4)
                        cursor.availableAt = now() + (5_000L shl cursor.failures).coerceAtMost(60_000L)
                        emptyList()
                    }
                    ready.send(cursor to items)
                }
            }
        }
        try {
            for (index in sources.indices) {
                val (cursor, items) = ready.receive()
                if (!consume(cursor, items)) break
            }
        } finally {
            workers.forEach { it.cancel() }
            workers.joinAll()
            queue.cancel()
            ready.cancel()
        }
    }

    private suspend fun nextItems(cursor: Cursor): List<DramaItem> {
        if (cursor.pending.isNotEmpty()) return cursor.pending.take(TITLES_PER_SOURCE)
        val home = cursor.home ?: loadHome(cursor.sourceKey).also {
            coroutineContext.ensureActive()
            cursor.home = it
            // 推荐流只抽短剧分类：红果等源带听书分类时全分类打乱抽取会默认抽到
            // 听书，进短剧模式先出听书。阅读分类只在剧场手动点开，不进推荐。
            // home 什么都没返回（分类和条目都空）是源还没就绪，不是推荐已抽完：
            // 抛出去走失败重试，别把空当成抽完钉死在未能加载。
            if (it.categories.isEmpty() && it.items.isEmpty()) {
                throw IllegalStateException("源未返回短剧分类")
            }
            val declared = it.categories.distinctBy { category -> category.id }
            val dramaOnly = declared.filterNot(::isReadingDramaCategory)
            cursor.categories = (dramaOnly.ifEmpty { declared }).shuffled(random)
        }
        val remaining = cursor.categories.filter { it.id !in cursor.exhausted }
        if (remaining.isEmpty()) return emptyList()
        val category = remaining[cursor.categoryIndex.mod(remaining.size)]
        val items = if (category.id == "recommend") {
            cursor.exhausted += category.id
            home.items
        } else {
            val page = cursor.pages[category.id] ?: 1
            val result = loadCategory(cursor.sourceKey, category.id, page)
            coroutineContext.ensureActive()
            if (result.items.isEmpty() || (result.pageCount > 0 && page >= result.pageCount)) {
                cursor.exhausted += category.id
            } else {
                cursor.pages[category.id] = page + 1
            }
            result.items
        }
        cursor.categoryIndex++
        cursor.failures = 0
        cursor.availableAt = 0L
        cursor.pending += items.filter {
            it.id.isNotBlank() && !it.isFolder && it.tag != "action" && it.action.isEmpty() &&
                !isReadingDramaItem(it)
        }
            .distinctBy { it.key }.shuffled(random).take(MAX_PENDING_TITLES)
        return cursor.pending.take(TITLES_PER_SOURCE)
    }

    private companion object {
        const val SOURCE_CONCURRENCY = 2
        const val TITLES_PER_SOURCE = 3
        const val MAX_PENDING_TITLES = 64
        const val EMPTY_BATCH_BACKOFF_MS = 5_000L
    }
}
