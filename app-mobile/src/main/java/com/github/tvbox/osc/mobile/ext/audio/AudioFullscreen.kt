package com.github.tvbox.osc.mobile.ext.audio

import com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen

/**
 * 听书播放器占整屏时置为 true，宿主据此收起底部导航（NavTab.hideNavigation）。
 *
 * 状态托管在宿主（com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen）：它是 Compose 快照状态，
 * 宿主重组能读到变化，底栏不会继续盖住进度条；同时也让三个阅读扩展共用一个可见性来源。
 */
object AudioFullscreen {
    private const val TAG = "audio"

    var active: Boolean
        get() = ReadingFullscreen.isActive(TAG)
        set(value) {
            ReadingFullscreen.set(TAG, value)
        }
}
