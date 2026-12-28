package com.github.tvbox.osc.mobile.plugins.vpm

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.fongmi.vodplus.module.player.PlayerLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 宿主层与 UI 层之间的桥（第二批 2b）。
 *
 * UI 层（MobileRoot/Theme/DetailScreen）注册 [Host] 并更新主题色板、目录加载、
 * 音乐状态；宿主层（PageHost/插槽/内容/媒体推送）经 request* 发起跳转。
 * 无 Host 时请求排队并拉起 MainActivity，register 后在主线程 drain。
 */
object VpmUiBridge {

    interface Host {
        fun openDetail(sourceKey: String, id: String, title: String, poster: String)
        fun playUrl(url: String, title: String)
        /** host.* 与 module:<id>:<tabId> 入口；不支持返回 false。 */
        fun openEntry(id: String): Boolean
        fun showAll()
        /** HostDialog 常量值；当前场景不可用返回 false。 */
        fun showDialog(name: String): Boolean
        fun openLive(group: String, channel: String): Boolean
        fun openSearch(keyword: String)
        /** 当前入口 id，如 host.vod。 */
        fun currentEntry(): String
    }

    interface MusicControls {
        fun toggle()
        fun previous()
        fun next()
        fun seek(ms: Long)
        fun select(index: Int)
        fun stop()
    }

    data class MusicState(
        val active: Boolean,
        val playing: Boolean,
        val title: String,
        val artist: String,
        val artwork: String,
        val index: Int,
        val position: Long,
        val duration: Long,
        val queueSize: Int,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pending = ArrayDeque<(Host) -> Unit>()

    @Volatile
    private var host: Host? = null

    @Volatile
    private var appContext: Context? = null

    /** 详情页注册的 detail.* 面板处理；离开详情页注销。 */
    @Volatile
    var detailDialogHandler: ((String) -> Boolean)? = null

    /** 详情页注册的预告片处理（url, title）；离开详情页注销。 */
    @Volatile
    var trailerHandler: ((String, String) -> Boolean)? = null

    @Volatile
    var musicControls: MusicControls? = null

    private val _themeColors = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** ARGB 色板：primary/secondary/background/surface/surfaceVariant 及 on* 前景。 */
    val themeColors: StateFlow<Map<String, Int>> = _themeColors.asStateFlow()

    private val _catalogLoading = MutableStateFlow(false)
    val catalogLoading: StateFlow<Boolean> = _catalogLoading.asStateFlow()

    private val _musicState = MutableStateFlow(
        MusicState(false, false, "", "", "", 0, 0L, 0L, 0)
    )
    val musicState: StateFlow<MusicState> = _musicState.asStateFlow()

    private val _miniLayout = MutableStateFlow<PlayerLayout?>(null)
    /** 音乐胶囊/小窗布局（player.music），null 表示恢复宿主默认。 */
    val miniLayout: StateFlow<PlayerLayout?> = _miniLayout.asStateFlow()

    internal fun attach(context: Context) {
        appContext = context.applicationContext
    }

    fun register(host: Host) {
        this.host = host
        val queued = synchronized(pending) {
            val copy = pending.toList()
            pending.clear()
            copy
        }
        if (queued.isEmpty()) return
        mainHandler.post {
            for (action in queued) {
                runCatching { action(host) }
                    .onFailure { VpmRuntime.log("host", "排队请求派发异常：${it.javaClass.simpleName}") }
            }
        }
    }

    fun unregister(host: Host) {
        if (this.host === host) this.host = null
    }

    fun updateThemeColors(colors: Map<String, Int>) {
        _themeColors.value = colors.toMap()
    }

    fun setCatalogLoading(value: Boolean) {
        _catalogLoading.value = value
    }

    fun updateMusicState(state: MusicState) {
        _musicState.value = state
    }

    fun setMiniLayout(layout: PlayerLayout?) {
        _miniLayout.value = layout
    }

    fun requestOpenDetail(sourceKey: String, id: String, title: String, poster: String) {
        dispatch { it.openDetail(sourceKey, id, title, poster) }
    }

    fun requestPlayUrl(url: String, title: String) {
        dispatch { it.playUrl(url, title) }
    }

    fun requestOpenEntry(id: String): Boolean {
        val current = host ?: run {
            dispatch { it.openEntry(id) }
            return true
        }
        return runCatching { current.openEntry(id) }.getOrDefault(false)
    }

    fun requestShowAll() {
        dispatch { it.showAll() }
    }

    fun requestShowDialog(name: String): Boolean {
        // detail.* 优先交给当前详情页；无详情上下文时再问全局 Host。
        if (name.startsWith("detail.")) {
            val handler = detailDialogHandler
            if (handler != null && runCatching { handler(name) }.getOrDefault(false)) return true
        }
        val current = host ?: run {
            dispatch { it.showDialog(name) }
            return true
        }
        return runCatching { current.showDialog(name) }.getOrDefault(false)
    }

    fun requestOpenLive(group: String, channel: String): Boolean {
        val current = host ?: run {
            dispatch { it.openLive(group, channel) }
            return true
        }
        return runCatching { current.openLive(group, channel) }.getOrDefault(false)
    }

    fun requestSearch(keyword: String) {
        dispatch { it.openSearch(keyword) }
    }

    fun currentEntry(): String =
        host?.let { runCatching { it.currentEntry() }.getOrNull() }.orEmpty()

    /** 预告片交给当前详情播放器；无详情上下文返回 false。 */
    internal fun requestTrailer(url: String, title: String): Boolean {
        val handler = trailerHandler ?: return false
        return runCatching { handler(url, title) }.getOrDefault(false)
    }

    private fun dispatch(action: (Host) -> Unit) {
        val current = host
        if (current != null) {
            mainHandler.post {
                runCatching { action(current) }
                    .onFailure { VpmRuntime.log("host", "UI 请求异常：${it.javaClass.simpleName}") }
            }
            return
        }
        synchronized(pending) {
            // 排队上限防止无 UI 时无限积压；超出丢弃最旧请求。
            while (pending.size >= 16) pending.removeFirst()
            pending.addLast(action)
        }
        launchMain()
    }

    private fun launchMain() {
        val context = appContext ?: runCatching { VpmRuntime.appContext() }.getOrNull() ?: return
        runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: return
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            context.startActivity(intent)
        }.onFailure { VpmRuntime.log("host", "拉起主界面失败：${it.javaClass.simpleName}") }
    }
}
