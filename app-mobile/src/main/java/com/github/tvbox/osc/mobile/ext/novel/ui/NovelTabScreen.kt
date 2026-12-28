package com.github.tvbox.osc.mobile.ext.novel.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.github.tvbox.osc.mobile.ext.novel.NovelFullscreen
import com.github.tvbox.osc.mobile.ext.novel.data.NovelProgress
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.DownloadCenterScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingSearchScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingShelfScreen
import com.github.tvbox.osc.mobile.reading.ui.rememberReadingSearchState
import kotlinx.coroutines.launch

/** 小说 tab 内部路由：首页 → 详情 → 阅读器，外加搜索、书架、下载与历史 */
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

    // 进入任意子页（详情/搜索/书架/历史/下载/阅读器）时自动隐藏宿主导航栏，避免遮挡底部操作条
    LaunchedEffect(route) {
        NovelFullscreen.navHidden = route != NovelRoute.Home
    }
    DisposableEffect(Unit) {
        onDispose { NovelFullscreen.navHidden = false }
    }
    val subpageBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    fun sourceOf(key: String): ReadingSource? =
        state.sources.firstOrNull { it.key == key }
            ?: NovelStore.sources().firstOrNull { it.key == key }
            ?: state.source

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
        Crossfade(targetState = route, animationSpec = tween(180), label = "novelRoute") { current ->
            when (current) {
                NovelRoute.Home -> NovelHomeScreen(
                    state = state,
                    bottomPadding = bottomPadding,
                    onOpen = { item -> route = NovelRoute.Detail(item) },
                    onResume = ::resume,
                    onSearch = { route = NovelRoute.Search },
                    onHistory = { route = NovelRoute.History },
                    onShelf = { route = NovelRoute.Shelf },
                    onDownloads = { route = NovelRoute.Downloads },
                )

                NovelRoute.Downloads -> DownloadCenterScreen(
                    bottomPadding = subpageBottom,
                    onBack = { route = NovelRoute.Home },
                )

                NovelRoute.Shelf -> ReadingShelfScreen(
                    title = "小说书架",
                    items = NovelStore.shelf(),
                    bottomPadding = subpageBottom,
                    onBack = {
                        state.revision += 1
                        route = NovelRoute.Home
                    },
                    onOpen = { item -> route = NovelRoute.Detail(item) },
                    onRemove = { item ->
                        NovelStore.toggleShelf(item)
                        state.revision += 1
                    },
                    domain = ReadingDomain.Novel,
                    progressHint = { item -> NovelStore.progress(item.sourceKey, item.id)?.hint },
                )

                NovelRoute.Search -> ReadingSearchScreen(
                    state = searchState,
                    kind = "小说",
                    bottomPadding = subpageBottom,
                    onBack = { route = NovelRoute.Home },
                    onOpen = { item -> route = NovelRoute.Detail(item) },
                    domain = ReadingDomain.Novel,
                )

                NovelRoute.History -> NovelHistoryScreen(
                    bottomPadding = subpageBottom,
                    onBack = { route = NovelRoute.Home },
                    onOpen = { item ->
                        val record = NovelStore.progress(item.sourceKey, item.id)
                        if (record != null) resume(record) else route = NovelRoute.Detail(item)
                    },
                )

                is NovelRoute.Detail -> NovelDetailScreen(
                    source = sourceOf(current.item.sourceKey),
                    item = current.item,
                    bottomPadding = subpageBottom,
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
        }

        if (resuming) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                ReadingLoading("正在定位上次阅读位置…")
            }
        }
    }
}
