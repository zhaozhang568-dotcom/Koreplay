package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * VPM 字体服务应用到全局排版的桥：FontHost.apply/reset 写入当前字体族，
 * KoreplayTheme 收集后重建 Typography。null 表示宿主默认字体。
 */
object ModuleFontState {

    private val _family = MutableStateFlow<FontFamily?>(null)
    val family: StateFlow<FontFamily?> = _family.asStateFlow()

    fun apply(family: FontFamily?) {
        _family.value = family
    }

    fun reset() {
        _family.value = null
    }
}
