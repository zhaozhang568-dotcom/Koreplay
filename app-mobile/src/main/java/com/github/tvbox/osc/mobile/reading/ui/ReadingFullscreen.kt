package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.runtime.mutableStateMapOf

/**
 * 阅读类扩展共享的「整屏页已打开」状态。
 *
 * 小说/漫画/听书是三个互相独立的扩展插件，打包时不允许互相引用（封包会报
 * "must not reference extension"）。谁开了阅读页、听书悬浮条要不要让位，
 * 这类跨扩展的共享状态统一放在宿主这里，各扩展只跟宿主打交道。
 */
object ReadingFullscreen {
    private val states = mutableStateMapOf<String, Boolean>()

    fun set(tag: String, active: Boolean) {
        if (active) states[tag] = true else states.remove(tag)
    }

    fun isActive(tag: String): Boolean = states[tag] == true

    fun anyActive(): Boolean = states.isNotEmpty()
}
