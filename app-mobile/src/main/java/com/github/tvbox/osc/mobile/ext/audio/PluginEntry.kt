package com.github.tvbox.osc.mobile.ext.audio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.rounded.Headphones
import com.github.tvbox.osc.mobile.ext.audio.data.AudioPlayback
import com.github.tvbox.osc.mobile.ext.audio.data.AudioRepository
import com.github.tvbox.osc.mobile.ext.audio.data.AudioStore
import com.github.tvbox.osc.mobile.ext.audio.ui.AudioFloatBar
import com.github.tvbox.osc.mobile.ext.audio.ui.AudioPlayerScreen
import com.github.tvbox.osc.mobile.ext.audio.ui.AudioTabScreen
import com.github.tvbox.osc.mobile.extension.DownloadWorker
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.RootOverlay
import com.github.tvbox.osc.mobile.reading.data.ReadingDownload
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite

/**
 * 听书扩展入口。类名固定为 `com.github.tvbox.osc.mobile.ext.<插件 id>.PluginEntry`，无参构造。
 *
 * 站源由「特殊源归类」统一管理，导航仅在有可用站源时显示。
 * 全屏时通过 [NavTab.hideNavigation] 收起导航。
 */
class PluginEntry : MobileExtension {

    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "audio.main",
                label = "听书",
                icon = Icons.Outlined.Headphones,
                activeIcon = Icons.Rounded.Headphones,
                order = 55,
            ) { bottomPadding ->
                AudioTabScreen(bottomPadding = bottomPadding)
            }.apply { hideNavigation = { AudioFullscreen.shouldHideHostNav } },
        )
        // 听书悬浮播放条：挂到宿主的根层，切 tab 也不消失；点它跳回听书 tab
        registry.rootOverlay(
            RootOverlay { ctx ->
                AudioFloatBar(
                    navInset = ctx.navInset,
                    hidden = ctx.hidden,
                    onOpen = {
                        AudioPlayback.openRequest = true
                        ctx.openTab("audio.main")
                    },
                )
            },
        )
        registry.registerReader("audio") { pushed, itemId, chapterId, position, onBack ->
            val source = remember(pushed) { ReadingSource(pushed.key, pushed.name, pushed.api, ext = pushed.ext) }
            val context = LocalContext.current.applicationContext
            val same = AudioPlayback.item?.let { it.sourceKey == source.key && it.id == itemId } == true &&
                AudioPlayback.chapters.isNotEmpty() &&
                (chapterId.isBlank() || AudioPlayback.chapters.getOrNull(AudioPlayback.chapterIndex)?.id == chapterId)
            var ready by remember(source.key, itemId) { mutableStateOf(same) }
            var error by remember(source.key, itemId) { mutableStateOf<String?>(null) }
            LaunchedEffect(source.key, itemId) {
                if (ready) return@LaunchedEffect
                runCatching { withContext(Dispatchers.IO) { DrpyReadingSite.detail(source, itemId) } }
                    .onSuccess { detail ->
                        if (detail.chapters.isEmpty()) {
                            error = "这本书没有可播放的章节"
                            return@onSuccess
                        }
                        val index = detail.chapters.indexOfFirst { it.id == chapterId }.takeIf { it >= 0 } ?: 0
                        AudioPlayback.open(context, source.key, detail.item, detail.chapters, index, position.toLong().coerceAtLeast(0))
                        ready = true
                    }.onFailure { error = it.message?.takeIf(String::isNotBlank) ?: "听书内容加载失败" }
            }
            when {
                ready -> AudioPlayerScreen(onBack = onBack)
                error != null -> {
                    BackHandler(onBack = onBack)
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(error.orEmpty(), color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
        // 下载中心下听书：本模块自己解析音轨并落盘
        registry.downloadWorker(
            DownloadWorker("audio") { context, sourceKey, bookName, chapterName, chapterId ->
                val source = AudioStore.sources().firstOrNull { it.key == sourceKey }
                    ?: throw IllegalStateException("找不到听书源")
                val track = AudioRepository.track(source, chapterId)
                ReadingDownload.saveAudioChapter(context, bookName, chapterName, track.url, track.headers)
            },
        )
    }
}
