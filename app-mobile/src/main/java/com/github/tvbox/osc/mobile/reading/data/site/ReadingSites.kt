package com.github.tvbox.osc.mobile.reading.data.site

import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk

object ReadingSites {
    fun all(kind: SpecialKind): List<ReadingSource> {
        val configUrl = Hawk.get(HawkConfig.API_URL, "")
        val sites = kind.selected(ApiConfig.get().sourceBeanList, SpecialSources.manual(kind))
        val configured = sites.asSequence()
            .mapNotNull { bean ->
                val name = bean.name.ifBlank { bean.key }
                val api = normalize(bean.api, configUrl)
                if (api.isBlank()) {
                    null
                } else {
                    ReadingSource(key = bean.key.ifBlank { name }, name = name, api = api)
                }
            }
            .distinctBy { it.api }
            .toList()
        val pushed = ReadingPushes.bridge?.sources(kind.name.lowercase()).orEmpty()
        return (configured + pushed.map { ReadingSource(it.key, it.name, it.api) }).distinctBy { it.key }
    }

    private fun normalize(raw: String, configUrl: String): String {
        val api = raw.trim().ifBlank { return "" }
        // 本地 .py 源原样保留（clan/127 文件地址/裸路径），请求层直调 Spider，
        // 不能改写 loopback 主机，否则 pyLoader 找不到脚本。
        if (LocalPyReadingSite.handles(api)) return api
        val absolute = when {
            api.startsWith("http://") || api.startsWith("https://") -> api
            api.startsWith("//") -> "https:$api"
            api.startsWith("/") -> originOf(configUrl) + api
            else -> return ""
        }
        return rewriteLoopback(absolute, configUrl)
    }

    private fun rewriteLoopback(api: String, configUrl: String): String {
        val host = originOf(api)
        if (host.isBlank()) return api
        val loopback = host.contains("127.0.0.1") || host.contains("localhost") || host.contains("[::1]")
        if (!loopback) return api
        val target = originOf(configUrl)
        if (target.isBlank() || target == host) return api
        return target + api.removePrefix(host)
    }

    private fun originOf(url: String): String {
        if (url.isBlank() || !url.contains("://")) return ""
        val scheme = url.substringBefore("://")
        val authority = url.substringAfter("://").substringBefore('/')
        val host = authority.substringAfterLast('@')
        if (host.isBlank()) return ""
        return "$scheme://$host"
    }
}
