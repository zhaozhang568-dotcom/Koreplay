package com.github.tvbox.osc.mobile.extension

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * VPM 推送内容接入阅读扩展的协议桥。
 *
 * VPM 模块推送的电子书、漫画、有声书由模块自己的 resolver 提供内容，
 * 但列表、书架、阅读器和收听进度统一复用宿主阅读扩展。这里只定义接口，
 * 由 VPM 运行时注册实现；未安装或未启用模块时保持为空，原阅读源不受影响。
 */
data class PushedSource(val key: String, val name: String, val api: String, val ext: String = "tvbox")

typealias ReaderContent = @Composable (PushedSource, String, String, Int, () -> Unit) -> Unit

interface ReadingPushBridge {
    fun sources(kind: String): List<PushedSource>
    fun handles(api: String): Boolean
    fun request(api: String, query: String): String
    fun closed(sourceKey: String, itemId: String, chapterId: String) {}
    fun opened(sourceKey: String, itemId: String, chapterId: String, position: Int)
    fun progress(sourceKey: String, itemId: String, chapterId: String, position: Int, completed: Boolean)
}

object ReadingPushes {
    @Volatile
    var bridge: ReadingPushBridge? = null

    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()

    fun changed() {
        _revision.update { it + 1 }
    }
}
