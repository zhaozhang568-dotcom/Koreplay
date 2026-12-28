package com.github.tvbox.osc.mobile.ext.comic

import androidx.activity.compose.BackHandler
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
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite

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
            }.apply { hideNavigation = { ComicFullscreen.active } },
        )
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
        // 下载中心下漫画：本模块自己取图片并落盘
        registry.downloadWorker(
            DownloadWorker("comic") { context, sourceKey, bookName, chapterName, chapterId ->
                val source = ComicStore.sources().firstOrNull { it.key == sourceKey }
                    ?: throw IllegalStateException("找不到漫画源")
                val pages = ComicRepository.chapterPages(source, chapterId)
                if (pages.isEmpty()) throw IllegalStateException("这一话没有图片")
                ReadingDownload.saveComicChapter(context, bookName, chapterName, pages)
            },
        )
    }
}
