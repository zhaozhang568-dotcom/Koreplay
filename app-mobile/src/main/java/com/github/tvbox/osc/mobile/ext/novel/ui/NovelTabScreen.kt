package com.github.tvbox.osc.mobile.ext.novel.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.github.tvbox.osc.mobile.ext.novel.data.NovelProgress
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.DownloadCenterScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingSearchScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingShelfScreen
import com.github.tvbox.osc.mobile.reading.ui.rememberReadingSearchState
import kotlinx.coroutines.launch

/** 小说 tab 内部路由：首页 → 详情 → 阅读器，外加搜索与历史 */
internal sealed interface NovelRoute {
    object Home : NovelRoute
    object Search : NovelRoute
    object History : NovelRoute
    object Shelf : NovelRoute
    object Downloads : NovelRoute
    data class Detail(val item: ReadingItem) : NovelRoute
    data class Read(val detail: ReadingDetail, val chapterIndex: Int, val offset: Int) : NovelRoute
}

@Composable
internal fun NovelTabScreen(bottomPadding: Dp) {
    val state = remember { NovelHomeState() }
    val scope = rememberCoroutineScope()
    var route by remember { mutableStateOf<NovelRoute>(NovelRoute.Home) }
    var resuming by remember { mutableStateOf(false) }
    val searchState = rememberReadingSearchState(state.sources, state.source, "小说") { source, word, page ->
        NovelRepository.search(source, word, page)
    }

    fun sourceOf(key: String): ReadingSource? =
        state.sources.firstOrNull { it.key == key }
            ?: NovelStore.sources().firstOrNull { it.key == key }
            ?: state.source

    // 历史里点一条：拉详情拿章节表，再跳回上次那一章那个位置
    fun resume(record: NovelProgress) {
        val source = sourceOf(record.sourceKey)
        if (source == null) {
            route = NovelRoute.Detail(record.item)
            return
        }
        scope.launch {
            resuming = true
            val detail = runCatching { NovelRepository.detail(source, record.item.id) }.getOrNull()
            resuming = false
            if (detail != null && detail.chapters.isNotEmpty()) {
                val index = record.chapterIndex.coerceIn(0, detail.chapters.size - 1)
                route = NovelRoute.Read(detail, index, record.offset)
            } else {
                route = NovelRoute.Detail(record.item)
            }
        }
    }

    BackHandler(enabled = route != NovelRoute.Home) {
        state.revision += 1
        route = when (val current = route) {
            is NovelRoute.Read -> NovelRoute.Detail(current.detail.item)
            NovelRoute.Shelf, NovelRoute.Search, NovelRoute.History, NovelRoute.Downloads -> NovelRoute.Home
            else -> NovelRoute.Home
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (val current = route) {
            NovelRoute.Home -> NovelHomeScreen(
                state = state,
                bottomPadding = bottomPadding,
                onOpen = { item -> route = NovelRoute.Detail(item) },
                onSearch = { route = NovelRoute.Search },
                onHistory = { route = NovelRoute.History },
                onShelf = { route = NovelRoute.Shelf },
                onDownloads = { route = NovelRoute.Downloads },
            )

            NovelRoute.Downloads -> DownloadCenterScreen(
                bottomPadding = bottomPadding,
                onBack = { route = NovelRoute.Home },
            )

            NovelRoute.Shelf -> ReadingShelfScreen(
                title = "书架",
                items = NovelStore.shelf(),
                bottomPadding = bottomPadding,
                onBack = {
                    state.revision += 1
                    route = NovelRoute.Home
                },
                onOpen = { item -> route = NovelRoute.Detail(item) },
                onRemove = { item ->
                    NovelStore.toggleShelf(item)
                    state.revision += 1
                },
            )

            NovelRoute.Search -> ReadingSearchScreen(
                state = searchState,
                kind = "小说",
                bottomPadding = bottomPadding,
                onBack = { route = NovelRoute.Home },
                onOpen = { item -> route = NovelRoute.Detail(item) },
            )

            NovelRoute.History -> NovelHistoryScreen(
                bottomPadding = bottomPadding,
                onBack = { route = NovelRoute.Home },
                onOpen = { item ->
                    val record = NovelStore.progress(item.sourceKey, item.id)
                    if (record != null) resume(record) else route = NovelRoute.Detail(item)
                },
            )

            is NovelRoute.Detail -> NovelDetailScreen(
                source = sourceOf(current.item.sourceKey),
                item = current.item,
                bottomPadding = bottomPadding,
                onBack = {
                    state.revision += 1
                    route = NovelRoute.Home
                },
                onRead = { detail, chapterIndex, offset ->
                    route = NovelRoute.Read(detail, chapterIndex, offset)
                },
                onChanged = { state.revision += 1 },
            )

            is NovelRoute.Read -> NovelReaderScreen(
                source = sourceOf(current.detail.item.sourceKey),
                detail = current.detail,
                initialChapterIndex = current.chapterIndex,
                initialOffset = current.offset,
                onBack = {
                    state.revision += 1
                    route = NovelRoute.Detail(current.detail.item)
                },
            )
        }

        if (resuming) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                ReadingLoading("正在加载上次进度…")
            }
        }
    }
}
