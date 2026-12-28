package com.github.tvbox.osc.mobile.plugins.vpm

import android.os.Handler
import android.os.Looper

/**
 * 宿主事件总线（SDK 10 HostEvent 名称）。
 *
 * UI 层在站源/配置/主题/选集等状态变化时 [emit]，模块页面经
 * PageHost.listen 订阅；回调统一在主线程派发，单个监听异常不影响其他监听。
 */
object VpmEvents {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = HashMap<String, MutableList<Runnable>>()

    fun emit(event: String) {
        if (event.isEmpty()) return
        mainHandler.post {
            val targets = synchronized(listeners) { listeners[event]?.toList().orEmpty() }
            for (target in targets) {
                runCatching { target.run() }
                    .onFailure { VpmRuntime.log("host", "事件 $event 回调异常：${it.javaClass.simpleName}") }
            }
        }
    }

    fun listen(event: String, cb: Runnable): AutoCloseable {
        synchronized(listeners) {
            listeners.getOrPut(event) { mutableListOf() }.add(cb)
        }
        return AutoCloseable {
            synchronized(listeners) {
                listeners[event]?.remove(cb)
                if (listeners[event]?.isEmpty() == true) listeners.remove(event)
            }
        }
    }
}
