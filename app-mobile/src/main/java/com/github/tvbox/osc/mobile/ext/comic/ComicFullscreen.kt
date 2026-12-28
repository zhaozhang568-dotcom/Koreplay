package com.github.tvbox.osc.mobile.ext.comic

import com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen

/**
 * 阅读器是否正在占用整屏。
 *
 * 由 [PluginEntry] 登记的 NavTab.hideNavigation 读取，[com.github.tvbox.osc.mobile.ext.comic.ui.ComicReaderScreen]
 * 进入时置 true、退出时置 false，宿主会在重组时收起底部导航。
 * 状态托管在宿主（com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen），与小说/听书共用一处，
 * 避免扩展之间互相引用。
 */
object ComicFullscreen {
    private const val TAG = "comic"

    var active: Boolean
        get() = ReadingFullscreen.isActive(TAG)
        set(value) {
            ReadingFullscreen.set(TAG, value)
        }
}
