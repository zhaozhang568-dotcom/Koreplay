package com.github.tvbox.osc.mobile.ext.novel

import androidx.activity.compose.BackHandler
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.rounded.MenuBook
import com.github.tvbox.osc.mobile.ext.novel.data.NovelRepository
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import com.github.tvbox.osc.mobile.ext.novel.ui.NovelReaderScreen
import com.github.tvbox.osc.mobile.ext.novel.ui.NovelTabScreen
import com.github.tvbox.osc.mobile.extension.DownloadWorker
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.PushedSource
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.reading.data.ReadingDownload
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite

/**
 * 小说扩展入口。类名固定为 `com.github.tvbox.osc.mobile.ext.<插件 id>.PluginEntry`，无参构造。
 *
 * 站源由「特殊源归类」统一管理，导航仅在有可用站源时显示。
 * 全屏时通过 [NavTab.hideNavigation] 收起导航。
 */
class PluginEntry : MobileExtension {

    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "novel.main",
                label = "小说",
                icon = Icons.Outlined.MenuBook,
                activeIcon = Icons.Rounded.MenuBook,
                order = 45,
            ) { bottomPadding ->
                NovelTabScreen(bottomPadding = bottomPadding)
            }.apply { hideNavigation = { NovelFullscreen.shouldHideHostNav } },
        )
        registry.readingPositions += {
            NovelStore.progressList().filter { it.sourceKey.startsWith("episode:") }.map {
                com.github.tvbox.osc.mobile.data.ReadingPosition(it.sourceKey, it.chapterId, it.updatedAt)
            }
        }
        registry.episodeReaders["novel"] = { book, close ->
            val source = remember(book) {
                ReadingSource(book.key, book.info.sourceName, book.sessionApi, episodeBook = book)
            }
            val detail = remember(book) {
                val item = ReadingItem(book.info.id, book.info.name, book.info.pic, sourceKey = book.key)
                ReadingDetail(item, book.line.episodes.map { ReadingChapter(it.url, it.name) })
            }
            val progress = remember(book) { NovelStore.progress(book.key, book.info.id) }
            val start = progress?.takeIf { it.chapterId == detail.chapters[book.index].id }?.offset ?: 0
            BackHandler { close(book.currentIndex) }
            NovelReaderScreen(source, detail, book.index, start, { close(book.currentIndex) }) {
                book.currentIndex = it
            }
        }
        registry.registerReader("novel") { pushed, itemId, chapterId, offset, onBack ->
            val source = ReadingSource(pushed.key, pushed.name, pushed.api, ext = pushed.ext)
            val detail = remember(source.key, itemId) {
                runCatching { DrpyReadingSite.detail(source, itemId) }.getOrNull()
            }
            if (detail == null || detail.chapters.isEmpty()) {
                BackHandler(onBack = onBack)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这本书没有可阅读的章节", color = MaterialTheme.colorScheme.onSurface)
                }
            } else {
                val index = detail.chapters.indexOfFirst { it.id == chapterId }.takeIf { it >= 0 } ?: 0
                NovelReaderScreen(source, detail, index, offset, onBack)
            }
        }
        // 下载中心下小说：本体按 kind 分派到这里，本模块自己取正文并落盘
        registry.downloadWorker(
            DownloadWorker("novel") { context, sourceKey, bookName, chapterName, chapterId ->
                val source = NovelStore.sources().firstOrNull { it.key == sourceKey }
                    ?: throw IllegalStateException("找不到小说源")
                val content = NovelRepository.chapter(source, chapterId)
                if (content.text.isBlank()) throw IllegalStateException("正文为空")
                ReadingDownload.saveNovelChapter(
                    context = context,
                    bookName = bookName,
                    chapterName = chapterName,
                    title = content.title.ifBlank { chapterName },
                    text = content.text,
                )
            },
        )
    }
}
