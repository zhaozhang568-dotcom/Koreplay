package com.github.tvbox.osc.mobile.ext.novel

import com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen

/**
 * 小说阅读器全屏与二级页导航栏隐藏状态，托管于宿主 [ReadingFullscreen]。
 */
object NovelFullscreen {
    private const val TAG = "novel"

    var active: Boolean
        get() = ReadingFullscreen.isActive(TAG)
        set(value) {
            ReadingFullscreen.set(TAG, value)
        }

    var navHidden: Boolean
        get() = ReadingFullscreen.isNavHidden(TAG)
        set(value) {
            ReadingFullscreen.setNavHidden(TAG, value)
        }

    val shouldHideHostNav: Boolean
        get() = ReadingFullscreen.shouldHideHostNav(TAG)
}
