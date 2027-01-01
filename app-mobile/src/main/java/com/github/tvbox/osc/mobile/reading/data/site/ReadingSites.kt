package com.github.tvbox.osc.mobile.reading.data.site

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import org.json.JSONObject

object ReadingSites {
    fun all(kind: SpecialKind): List<ReadingSource> {
        val configUrl = Hawk.get(HawkConfig.API_URL, "")
        // 本地注入源也要进阅读三类：只看当前接口站源表时，注入快照没被
        // applyInjectedSources 补进表（冷启动直进/切接口竞态）小说漫画听书就全空。
        val current = ApiConfig.get().sourceBeanList
        val keys = current.map { it.key }.toSet()
        val merged = current + ApiConfig.get().injectedSources.filter { it.key !in keys }
        val sites = kind.selected(merged, SpecialSources.manual(kind))
        val configured = fromBeans(sites, configUrl)
        val pushed = ReadingPushes.bridge?.sources(kind.name.lowercase()).orEmpty()
        return (configured + pushed.map { ReadingSource(it.key, it.name, it.api) }).distinctBy { it.key }
    }

    internal fun fromBeans(sites: List<SourceBean>, configUrl: String): List<ReadingSource> =
        sites.asSequence()
            .mapNotNull { bean ->
                val name = bean.name.ifBlank { bean.key }
                val api = normalizeForBean(bean, configUrl)
                if (api.isBlank()) {
                    null
                } else {
                    ReadingSource(
                        key = bean.key.ifBlank { name },
                        name = name,
                        api = api,
                        header = parseHeaderMap(bean.header),
                    )
                }
            }
            .distinctBy { it.key }
            .toList()

    internal fun normalizeForBean(bean: SourceBean, configUrl: String): String {
        val raw = bean.api.trim()
        if (raw.isEmpty()) return ""
        if (bean.type == 3 || ApiConfig.isNodeJsSource(bean)) return raw
        return normalize(raw, configUrl)
    }

    internal fun parseHeaderMap(raw: String?): Map<String, String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || !text.startsWith("{")) return emptyMap()
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k, "").trim()
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        return out
    }

    internal fun normalize(raw: String, configUrl: String): String {
        val api = raw.trim().ifBlank { return "" }
        // 本地 .py 源原样保留（clan/127 文件地址/裸路径），请求层直调 Spider，
        // 不能改写 loopback 主机，否则 pyLoader 找不到脚本。
        if (LocalPyReadingSite.handles(api)) return api
        val absolute = when {
            api.startsWith("http://") || api.startsWith("https://") -> api
            api.startsWith("//") -> "https:$api"
            api.startsWith("/") -> {
                val origin = httpOriginOf(configUrl)
                if (origin.isBlank()) return "" else origin + api
            }
            else -> return ""
        }
        return rewriteLoopback(absolute, configUrl)
    }

    private fun rewriteLoopback(api: String, configUrl: String): String {
        val host = originOf(api)
        if (host.isBlank()) return api
        val loopback = host.contains("127.0.0.1") || host.contains("localhost") || host.contains("[::1]")
        if (!loopback) return api
        val target = httpOriginOf(configUrl)
        if (target.isBlank() || target == host) return api
        return target + api.removePrefix(host)
    }

    private fun httpOriginOf(url: String): String {
        val origin = originOf(url)
        return if (origin.startsWith("http://", true) || origin.startsWith("https://", true)) origin else ""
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
