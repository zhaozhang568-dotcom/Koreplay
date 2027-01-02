package com.github.tvbox.osc.mobile.ext.download

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.extension.*
import com.github.tvbox.osc.mobile.ui.detail.VideoDownloads

class PluginEntry : MobileExtension, VideoDownloads {
    override fun register(registry: ExtensionRegistry) {
        registry.registerFeature(VideoDownloads::class.java, this)
        registry.settingsEntry(SettingsEntry(
            "download.library", "服务与存储", "离线下载", Icons.Rounded.DownloadForOffline, Color(0xFF138E82),
            value = { OfflineDownloads.items.value?.size?.takeIf { it > 0 }?.let { "$it 个任务" } },
        ) { it.openPage("download.library") })
        registry.page(ExtensionPage("download.library", wallpaper = false) { back -> DownloadLibrary(back) })
    }

    @Composable
    override fun Sheet(state: DetailUiState, current: () -> PlayRequest?, close: () -> Unit) {
        DownloadSheet(state, current, close)
    }
}
