package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.api.DanmakuApi
import com.orhanobut.hawk.Hawk

/**
 * 影视车弹幕服务地址（设置页 → 弹幕外观），配置键为 danmaku_shell_base。
 * 影视车默认优先调用本地 Node.js 项目自建地址（http://127.0.0.1:9321）。
 * 此处支持 LogVar 地址，填写后优先使用此处填写的；此处留空表示不启用
 * 此服务，自动回退下方「LogVar 弹幕地址」列表第一个（LogvarSources），
 * 下方也未填写则不启用弹幕服务。
 */
object DanmakuServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"

    /** 用户在影视车弹幕框里实际填写的地址（可空），设置页回显用这个，不含回退 */
    var danmakuShellBaseFilled: String
        get() = Hawk.get(KEY_DANMAKU_SHELL_BASE, "").trim()
        set(value) {
            val normalized = value.trim().trimEnd('/')
            if (normalized.isEmpty()) Hawk.delete(KEY_DANMAKU_SHELL_BASE) else Hawk.put(KEY_DANMAKU_SHELL_BASE, normalized)
            DanmakuApi.setCustomApi(normalized.ifEmpty { LogvarSources.load().firstOrNull()?.url.orEmpty() })
        }

    /**
     * 实际使用的影视车弹幕地址：填了优先用填的，没填回退 LogVar 列表第一个。
     * 播放页自动匹配走 DanmakuApi（只认 DANMU_API 自定义接口），手动搜索走
     * LogVar 列表——两处都不读本框，所以这里把生效地址同步进 DanmakuApi，
     * 否则填了 LogVar 地址检测通、播放页却不加载（旧版已填的也在此迁移）。
     */
    val danmakuShellBase: String
        get() {
            val effective = danmakuShellBaseFilled.ifEmpty { LogvarSources.load().firstOrNull()?.url.orEmpty() }
            if (effective.isNotEmpty()) DanmakuApi.setCustomApi(effective)
            return effective
        }

    val danmakuShellAvailable: Boolean get() = danmakuShellBase.isNotEmpty()
}
