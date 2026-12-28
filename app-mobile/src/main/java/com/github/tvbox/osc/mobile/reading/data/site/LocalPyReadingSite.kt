package com.github.tvbox.osc.mobile.reading.data.site

import android.util.Base64
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import java.net.URLDecoder
import org.json.JSONObject

/**
 * 本地 .py 阅读源直调：阅读 tab 的五接口 query 不再拼 HTTP 地址去 GET，
 * 而是翻译成 Spider 五方法直接调用。本地 py 的 api 形态有三种：
 * clan://localhost/.../xxx.py、http://127.0.0.1:9978/file/.../xxx.py（clan 配置
 * 被 clanContentFix 改写）、裸路径 xxx.py；此前按 HTTP 接口请求只会拿到 py 源码
 * 文本，JSON 解析失败，分类/首页恒空。
 */
object LocalPyReadingSite {

    fun handles(api: String): Boolean {
        val path = api.trim().substringBefore('?').lowercase()
        if (!path.endsWith(".py")) return false
        return path.startsWith("clan://") || path.startsWith("file://") ||
            path.contains("peekpro_sources") ||
            path.startsWith("http://127.0.0.1") || path.startsWith("http://localhost") ||
            !path.contains("://")
    }

    fun request(key: String, api: String, query: String): String {
        val params = parseQuery(query)
        val bean = ApiConfig.get().sourceBeanList.firstOrNull { it.key == key }
            ?: SourceBean().apply {
                setKey(key); setName(key); setType(3); setApi(api)
            }
        val spider = ApiConfig.get().getCSP(bean)
        val result = when {
            params.containsKey("play") ->
                spider.playerContent(params["flag"].orEmpty(), params["play"].orEmpty(), emptyList())
            params["ac"] == "detail" || params.containsKey("ids") ->
                spider.detailContent(listOf(params["ids"].orEmpty()))
            params.containsKey("wd") ->
                spider.searchContent(params["wd"].orEmpty(), false, params["pg"] ?: "1")
            params["ac"] == "list" ->
                spider.categoryContent(params["t"].orEmpty(), params["pg"] ?: "1", true, extendOf(params["ext"]))
            else -> spider.homeContent(true)
        }
        return result.orEmpty().ifBlank { "{}" }
    }

    private fun parseQuery(query: String): Map<String, String> =
        query.split('&').filter { it.isNotBlank() }.associate { part ->
            val name = part.substringBefore('=')
            val value = if (part.contains('=')) part.substringAfter('=') else ""
            URLDecoder.decode(name, "UTF-8") to URLDecoder.decode(value, "UTF-8")
        }

    private fun extendOf(ext: String?): HashMap<String, String> {
        val out = HashMap<String, String>()
        if (ext.isNullOrBlank()) return out
        runCatching {
            val json = JSONObject(String(Base64.decode(ext, Base64.DEFAULT), Charsets.UTF_8))
            json.keys().forEach { name -> out[name] = json.optString(name) }
        }
        return out
    }
}
