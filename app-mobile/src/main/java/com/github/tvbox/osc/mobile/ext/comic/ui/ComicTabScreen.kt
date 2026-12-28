package com.github.tvbox.osc.mobile.ext.comic.ui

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
import com.github.tvbox.osc.mobile.ext.comic.ComicFullscreen
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.ext.comic.data.ComicProgress
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.reading.ui.DownloadCenterScreen
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingShelfScreen
import kotlinx.coroutines.launch

/** 漫画 tab 内部的页面：首页 → 详情 → 阅读器，外加搜索、追漫书架、下载与历史 */
internal sealed interface ComicRoute {
    object Home : ComicRoute
    object Search : ComicRoute
    object History : ComicRoute
    object Shelf : ComicRoute
    object Downloads : ComicRoute
    data class Detail(val item: ComicItem) : ComicRoute
    data class Read(val detail: ComicDetail, val chapterIndex: Int, val page: Int) : ComicRoute
}

@Composable
internal fun ComicTabScreen(bottomPadding: Dp) {
    val state = remember { ComicHomeState() }
    val scope = rememberCoroutineScope()
    var route by remember { mutableStateOf<ComicRoute>(ComicRoute.Home) }
    var resuming by remember { mutableStateOf(false) }
    val searchState = rememberComicSearchState(state.sources, state.source)

    LaunchedEffect(route) {
        ComicFullscreen.navHidden = route != ComicRoute.Home
    }
    DisposableEffect(Unit) {
        onDispose { ComicFullscreen.navHidden = false }
    }
    val subpageBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    fun sourceOf(key: String): ComicSource? =
        state.sources.firstOrNull { it.key == key }
            ?: ComicStore.sources().firstOrNull { it.key == key }
            ?: state.source

    fun resume(progress: ComicProgress) {
        val source = sourceOf(progress.sourceKey)
        if (source == null) {
            route = ComicRoute.Detail(progress.item)
            return
        }
        scope.launch {
            resuming = true
            val detail = runCatching { ComicRepository.detail(source, progress.item.id) }.getOrNull()
            resuming = false
            if (detail != null && detail.chapters.isNotEmpty()) {
                val index = progress.chapterIndex.coerceIn(0, detail.chapters.size - 1)
                route = ComicRoute.Read(detail, index, progress.page)
            } else {
                route = ComicRoute.Detail(progress.item)
            }
        }
    }

    BackHandler(enabled = route != ComicRoute.Home) {
        state.revision += 1
        route = when (val current = route) {
            is ComicRoute.Read -> ComicRoute.Detail(current.detail.item)
            else -> ComicRoute.Home
        }
    }

    Box(Modifier.fillMaxSize()) {
        Crossfade(targetState = route, animationSpec = tween(180), label = "comicRoute") { current ->
            when (current) {
                ComicRoute.Home -> ComicHomeScreen(
                    state = state,
                    bottomPadding = bottomPadding,
                    onOpen = { item -> route = ComicRoute.Detail(item) },
                    onResume = ::resume,
                    onSearch = { route = ComicRoute.Search },
                    onHistory = { route = ComicRoute.History },
                    onShelf = { route = ComicRoute.Shelf },
                    onDownloads = { route = ComicRoute.Downloads },
                )

                ComicRoute.Downloads -> DownloadCenterScreen(
                    bottomPadding = subpageBottom,
                    onBack = { route = ComicRoute.Home },
                )

                ComicRoute.Shelf -> ReadingShelfScreen(
                    title = "追漫书架",
                    items = ComicStore.shelf().map { it.toReadingItem() },
                    bottomPadding = subpageBottom,
                    onBack = {
                        state.revision += 1
                        route = ComicRoute.Home
                    },
                    onOpen = { item ->
                        ComicStore.shelf()
                            .firstOrNull { it.id == item.id && it.sourceKey == item.sourceKey }
                            ?.let { comic -> route = ComicRoute.Detail(comic) }
                    },
                    onRemove = { item ->
                        ComicStore.shelf()
                            .firstOrNull { it.id == item.id && it.sourceKey == item.sourceKey }
                            ?.let { comic -> ComicStore.toggleShelf(comic) }
                        state.revision += 1
                    },
                    domain = ReadingDomain.Comic,
                    progressHint = { item -> ComicStore.progress(item.sourceKey, item.id)?.percentHint },
                )

                ComicRoute.Search -> ComicSearchScreen(
                    state = searchState,
                    bottomPadding = subpageBottom,
                    onBack = { route = ComicRoute.Home },
                    onOpen = { item -> route = ComicRoute.Detail(item) },
                )

                ComicRoute.History -> ComicHistoryScreen(
                    bottomPadding = subpageBottom,
                    onBack = { route = ComicRoute.Home },
                    onResume = ::resume,
                )

                is ComicRoute.Detail -> ComicDetailScreen(
                    source = sourceOf(current.item.sourceKey),
                    item = current.item,
                    bottomPadding = subpageBottom,
                    onBack = {
                        state.revision += 1
                        route = ComicRoute.Home
                    },
                    onRead = { detail, chapterIndex, page ->
                        route = ComicRoute.Read(detail, chapterIndex, page)
                    },
                    onChanged = { state.revision += 1 },
                )

                is ComicRoute.Read -> ComicReaderScreen(
                    source = sourceOf(current.detail.item.sourceKey),
                    detail = current.detail,
                    initialChapterIndex = current.chapterIndex,
                    initialPage = current.page,
                    onBack = {
                        state.revision += 1
                        route = ComicRoute.Detail(current.detail.item)
                    },
                )
            }
        }

        if (resuming) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                ComicLoading("正在定位上次阅读进度…")
            }
        }
    }
}
