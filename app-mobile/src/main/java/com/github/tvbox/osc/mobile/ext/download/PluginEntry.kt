package com.github.tvbox.osc.mobile.ext.download

import androidx.compose.runtime.Composable
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.extension.*
import com.github.tvbox.osc.mobile.ui.detail.VideoDownloads

class PluginEntry : MobileExtension, VideoDownloads {
    override fun register(registry: ExtensionRegistry) {
        registry.registerFeature(VideoDownloads::class.java, this)
        // 设置页下载入口只留宿主那一行「离线下载」，由宿主打开本页；这里不再登记设置行，
        // 免得和宿主行重复成两个入口。页面本身照常登记，详情/播放器选集入口不变。
        registry.page(ExtensionPage("download.library", wallpaper = false) { back -> DownloadLibrary(back) })
    }

    @Composable
    override fun Sheet(state: DetailUiState, current: () -> PlayRequest?, close: () -> Unit) {
        DownloadSheet(state, current, close)
    }
}
