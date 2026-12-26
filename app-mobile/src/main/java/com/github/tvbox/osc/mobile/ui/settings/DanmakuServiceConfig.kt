package com.github.tvbox.osc.mobile.ui.settings

import com.orhanobut.hawk.Hawk

/**
 * 影视车弹幕服务地址（设置页 → 弹幕外观），配置键为 danmaku_shell_base。
 * 未填写时默认本机 LogVar http://127.0.0.1:9321。
 */
object DanmakuServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"

    /** 影视车弹幕服务地址（弹幕搜索 /detail /dm），未填默认本机 LogVar */
    var danmakuShellBase: String
        get() = Hawk.get(KEY_DANMAKU_SHELL_BASE, "http://127.0.0.1:9321").trim()
        set(value) {
            val normalized = value.trim().trimEnd('/')
            if (normalized.isEmpty()) Hawk.delete(KEY_DANMAKU_SHELL_BASE) else Hawk.put(KEY_DANMAKU_SHELL_BASE, normalized)
        }

    val danmakuShellAvailable: Boolean get() = danmakuShellBase.isNotEmpty()
}
