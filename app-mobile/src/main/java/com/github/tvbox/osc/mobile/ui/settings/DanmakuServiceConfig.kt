package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.api.DanmakuApi
import com.orhanobut.hawk.Hawk

/**
 * 影视车弹幕服务地址（设置页 → 弹幕外观），配置键为 danmaku_shell_base。
 * 弹幕降级链：此处填的地址最优先，其次接口自带弹幕地址，最后下方
 * 「LogVar 弹幕地址」列表第一个；前一处连不上/超时/空结果依次试下一处。
 * 此处支持 LogVar 地址，从未填过时预置本地 Node.js 自建 http://127.0.0.1:9321，
 * 没部署本地项目会自动降级到接口自带与下方列表，不会压住后面两处；
 * 用户已填的不覆盖，主动清空后不再预置。
 */
object DanmakuServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"

    /** 影视车弹幕框地址：从未填过时预置本地地址；用户主动清空存空串，不再预置。 */
    var danmakuShellBaseFilled: String
        get() {
            val raw: String? = Hawk.get(KEY_DANMAKU_SHELL_BASE, null)
            if (raw == null) {
                Hawk.put(KEY_DANMAKU_SHELL_BASE, DanmakuApi.PRESET_LOCAL_DANMAKU)
                return DanmakuApi.PRESET_LOCAL_DANMAKU
            }
            return raw.trim()
        }
        set(value) {
            val normalized = value.trim().trimEnd('/')
            Hawk.put(KEY_DANMAKU_SHELL_BASE, normalized)
            DanmakuApi.clearLocalUnavailable()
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
     * 降级链第一候选：影视车框填的 > 接口自带 > 下方 LogVar 列表第一个。
     * 播放页自动匹配走 DanmakuApi 同一降级链（直读三处，不再同步镜像），
     * 手动搜索列表也按此顺序排，搜不到依次试下一处。
     */
    val danmakuShellBase: String
        get() = danmakuShellBaseFilled
            .ifEmpty { interfaceDanmakuBase }
            .ifEmpty { LogvarSources.load().firstOrNull()?.url.orEmpty() }

    val danmakuShellAvailable: Boolean get() = danmakuShellBase.isNotEmpty()
}
