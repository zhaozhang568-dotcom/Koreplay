package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.api.DanmakuApi
import com.orhanobut.hawk.Hawk

/**
 * 影视车弹幕服务地址（设置页 → 弹幕外观），配置键为 danmaku_shell_base。
 * 弹幕降级链：此处填的地址最优先，其次接口自带弹幕地址，最后下方
 * 「LogVar 弹幕地址」列表第一个；前一处连不上/超时/空结果依次试下一处。
 * 此处支持 LogVar 地址，不预置任何地址：没填就是空，降级链直接走
 * 接口自带与下方列表；用户已填的不覆盖。
 */
object DanmakuServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"

    /** 壳子弹幕地址（影视车弹幕框）：不预置，没填就是空；已填的不覆盖。 */
    var danmakuShellBaseFilled: String
        get() = Hawk.get<String?>(KEY_DANMAKU_SHELL_BASE, null)?.trim().orEmpty()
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

    /** 下方 LogVar 列表第一个地址（降级链③），手机扫码推送时一键带上用。 */
    val logvarFirstUrl: String get() = LogvarSources.load().firstOrNull()?.url.orEmpty()

    /**
     * 扫码推送的 LogVar 地址落到下方列表：放列表第一个（降级链③），
     * 已有同地址只挪到最前并更新名称，不重复添加。地址无效返回 false。
     */
    fun savePushedLogvar(name: String, url: String): Boolean {
        val normalized = LogvarSources.normalizeUrl(url) ?: return false
        val existing = LogvarSources.load()
        val hit = existing.firstOrNull { it.url == normalized }
        val entry = when {
            hit != null && name.isNotBlank() -> hit.copy(name = name.trim())
            hit != null -> hit
            else -> LogvarSources.create(name.trim().ifBlank { "LogVar 接口" }, normalized)
        }
        LogvarSources.save(listOf(entry) + existing.filterNot { it.id == entry.id })
        DanmakuApi.clearLocalUnavailable()
        return true
    }
}
