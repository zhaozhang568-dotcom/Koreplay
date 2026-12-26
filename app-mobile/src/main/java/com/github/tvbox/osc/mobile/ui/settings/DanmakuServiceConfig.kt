package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.api.ApiConfig
import com.orhanobut.hawk.Hawk

/**
 * 影视车弹幕服务地址（设置页 → 弹幕外观），配置键为 danmaku_shell_base。
 * 弹幕优先级：此处填的地址最优先，其次接口自带弹幕地址，最后下方
 * 「LogVar 弹幕地址」列表第一个；三处都没有则不启用弹幕服务。
 * 此处支持 LogVar 地址（默认可填本地 Node.js 自建 http://127.0.0.1:9321），
 * 留空表示不启用此服务，按上面顺序回退接口自带与下方列表。
 */
object DanmakuServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"

    /** 用户在影视车弹幕框里实际填写的地址（可空），设置页回显用这个，不含回退 */
    var danmakuShellBaseFilled: String
        get() = Hawk.get(KEY_DANMAKU_SHELL_BASE, "").trim()
        set(value) {
            val normalized = value.trim().trimEnd('/')
            if (normalized.isEmpty()) Hawk.delete(KEY_DANMAKU_SHELL_BASE) else Hawk.put(KEY_DANMAKU_SHELL_BASE, normalized)
        }

    /**
     * 接口自带弹幕地址（LogVar 型根地址才算；占位符/搜索型接口手动搜索与
     * 测试连接用不了，播放自动匹配仍由 DanmakuApi 按原协议处理）。
     */
    val interfaceDanmakuBase: String
        get() = LogvarSources.normalizeUrl(
            runCatching { ApiConfig.get().getDanmaku() }.getOrDefault(""),
        ).orEmpty()

    /**
     * 实际使用的弹幕地址：影视车框填的 > 接口自带 > 下方 LogVar 列表第一个。
     * 播放页自动匹配走 DanmakuApi 同一优先级（直读三处，不再同步镜像），
     * 手动搜索列表也按此顺序排。
     */
    val danmakuShellBase: String
        get() = danmakuShellBaseFilled
            .ifEmpty { interfaceDanmakuBase }
            .ifEmpty { LogvarSources.load().firstOrNull()?.url.orEmpty() }

    val danmakuShellAvailable: Boolean get() = danmakuShellBase.isNotEmpty()
}
