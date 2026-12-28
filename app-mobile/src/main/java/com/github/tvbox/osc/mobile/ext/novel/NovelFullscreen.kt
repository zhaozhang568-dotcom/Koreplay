package com.github.tvbox.osc.mobile.ext.novel

import com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen

/**
 * 小说阅读器占整屏时置为 true，宿主据此收起底部导航（NavTab.hideNavigation）。
 *
 * 状态托管在宿主（com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen）：
 * 它是 Compose 快照状态，宿主重组时会重新读取，底栏能正确收起；
 * 同时听书悬浮条也能读到小说/漫画阅读页已打开，三个扩展之间不用互相引用。
 */
object NovelFullscreen {
    private const val TAG = "novel"

    var active: Boolean
        get() = ReadingFullscreen.isActive(TAG)
        set(value) {
            ReadingFullscreen.set(TAG, value)
        }
}
