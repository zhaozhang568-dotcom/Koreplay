package com.github.tvbox.osc.mobile.ext.audio

import com.github.tvbox.osc.mobile.reading.ui.ReadingFullscreen

/**
 * 听书播放器全屏与二级页导航栏隐藏状态，托管于宿主 [ReadingFullscreen]。
 */
object AudioFullscreen {
    private const val TAG = "audio"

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
