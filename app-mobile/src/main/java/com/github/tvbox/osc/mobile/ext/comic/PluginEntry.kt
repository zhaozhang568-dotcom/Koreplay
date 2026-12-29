package com.github.tvbox.osc.mobile.ext.comic

import androidx.activity.compose.BackHandler
import com.github.tvbox.osc.mobile.ext.comic.data.ComicDetail
import com.github.tvbox.osc.mobile.ext.comic.data.ComicChapter
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Image
import com.github.tvbox.osc.mobile.ext.comic.data.ComicRepository
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.ext.comic.data.site.TvBoxApiSite
import com.github.tvbox.osc.mobile.ext.comic.data.ComicStore
import com.github.tvbox.osc.mobile.ext.comic.ui.ComicReaderScreen
import com.github.tvbox.osc.mobile.ext.comic.ui.ComicTabScreen
import com.github.tvbox.osc.mobile.extension.DownloadWorker
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.PushedSource
import com.github.tvbox.osc.mobile.reading.data.ReadingDownload
import com.github.tvbox.osc.mobile.reading.data.ReadingHttp
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import java.io.File

/**
 * 漫画扩展入口。类名固定为 `com.github.tvbox.osc.mobile.ext.<插件 id>.PluginEntry`，无参构造。
 *
 * 站源由「特殊源归类」统一管理，导航仅在有可用站源时显示。
 * 全屏时通过 [NavTab.hideNavigation] 收起导航。
 */
class PluginEntry : MobileExtension {

    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "comic.main",
                label = "漫画",
                icon = Icons.Outlined.Image,
                activeIcon = Icons.Rounded.Image,
                order = 50,
            ) { bottomPadding ->
                ComicTabScreen(bottomPadding = bottomPadding)
            }.apply { hideNavigation = { ComicFullscreen.shouldHideHostNav } },
        )
        registry.readingPositions += {
            ComicStore.progressList().filter { it.sourceKey.startsWith("episode:") }.map {
                com.github.tvbox.osc.mobile.data.ReadingPosition(it.sourceKey, it.chapterId, it.updatedAt)
            }
        }
        registry.episodeReaders["comic"] = { book, close ->
            val source = remember(book) {
                ComicSource(book.key, book.info.sourceName, book.sessionApi, episodeBook = book)
            }
            val detail = remember(book) {
                val item = ComicItem(book.info.id, book.info.name, book.info.pic, sourceKey = book.key)
                ComicDetail(item, book.line.episodes.map { ComicChapter(it.url, it.name) })
            }
            val progress = remember(book) { ComicStore.progress(book.key, book.info.id) }
            val start = progress?.takeIf { it.chapterId == detail.chapters[book.index].id }?.page ?: 0
            BackHandler { close(book.currentIndex) }
            ComicReaderScreen(source, detail, book.index, start, { close(book.currentIndex) }) {
                book.currentIndex = it
            }
        }
        registry.registerReader("comic") { pushed, itemId, chapterId, page, onBack ->
            val reading = ReadingSource(pushed.key, pushed.name, pushed.api, ext = pushed.ext)
            val source = remember(reading) {
                ComicSource(reading.key, reading.name, reading.api, reading.header, TvBoxApiSite.EXT)
            }
            val detail = remember(source.key, itemId) {
                runCatching { TvBoxApiSite.detail(source, itemId) }.getOrNull()
            }
            if (detail == null || detail.chapters.isEmpty()) {
                BackHandler(onBack = onBack)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这本漫画没有可阅读的章节", color = MaterialTheme.colorScheme.onSurface)
                }
            } else {
                val index = detail.chapters.indexOfFirst { it.id == chapterId }.takeIf { it >= 0 } ?: 0
                ComicReaderScreen(source, detail, index, page, onBack)
            }
        }
        // 下载中心下漫画：本模块自己取图片并落盘（带章节及单页请求头，兼容防盗链与代理源）
        registry.downloadWorker(
            DownloadWorker("comic") { context, sourceKey, bookName, chapterName, chapterId ->
                val source = ComicStore.sources().firstOrNull { it.key == sourceKey }
                    ?: throw IllegalStateException("找不到漫画源")
                val pages = ComicRepository.chapterPages(source, chapterId)
                if (pages.isEmpty()) throw IllegalStateException("这一话没有图片")
                val chapterHeaders = LinkedHashMap<String, String>().apply {
                    source.header.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k, v) }
                    ComicRepository.cachedHeaders(source, chapterId).forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) {
                            keys.firstOrNull { it.equals(k, ignoreCase = true) }?.let(::remove)
                            put(k, v)
                        }
                    }
                }
                if (chapterHeaders.isEmpty() && pages.none { it.contains('@') }) {
                    ReadingDownload.saveComicChapter(context, bookName, chapterName, pages)
                } else {
                    val dir = ReadingDownload.comicDir(context, bookName, chapterName)
                    val marker = File(dir, ".complete")
                    marker.delete()
                    pages.forEachIndexed { index, rawUrl ->
                        val target = File(dir, "${index + 1}.jpg")
                        if (target.length() == 0L) {
                            val (cleanUrl, merged) = TvBoxApiSite.splitPageUrlAndHeaders(rawUrl, chapterHeaders)
                            val bytes = ReadingHttp.bytes(cleanUrl, merged)
                            check(bytes.isNotEmpty()) { "第 ${index + 1} 页为空" }
                            val tmp = File(target.absolutePath + ".part")
                            try {
                                tmp.writeBytes(bytes)
                                check(tmp.renameTo(target)) { "无法保存 ${target.name}" }
                            } finally {
                                tmp.delete()
                            }
                        }
                    }
                    val markerTmp = File(marker.absolutePath + ".part")
                    try {
                        markerTmp.writeBytes(pages.size.toString().toByteArray())
                        check(markerTmp.renameTo(marker)) { "无法保存完成标记" }
                    } finally {
                        markerTmp.delete()
                    }
                }
            },
        )
    }
}
