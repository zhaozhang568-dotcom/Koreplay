package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.readingKind

interface VideoDownloads {
    @Composable fun Sheet(state: DetailUiState, current: () -> PlayRequest?, close: () -> Unit)
}

val LocalOfflinePlayback = staticCompositionLocalOf<(VodItem) -> Unit> {
    error("Missing playback host")
}

fun downloadableEpisode(url: String) = url.isNotBlank() && readingKind(url) == null &&
    !(url.contains("127.0.0.1:") && url.contains("/offline-")) && !url.startsWith("file:", true) && !url.startsWith("content:", true)
