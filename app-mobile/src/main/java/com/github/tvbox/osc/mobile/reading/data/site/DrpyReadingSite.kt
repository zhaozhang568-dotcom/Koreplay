package com.github.tvbox.osc.mobile.reading.data.site

import com.github.catvod.Proxy
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderNull
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.github.tvbox.osc.mobile.reading.data.ReadingChapter
import com.github.tvbox.osc.mobile.reading.data.ReadingClass
import com.github.tvbox.osc.mobile.reading.data.ReadingDetail
import com.github.tvbox.osc.mobile.reading.data.ReadingFilters
import com.github.tvbox.osc.mobile.reading.data.ReadingHome
import com.github.tvbox.osc.mobile.reading.data.ReadingHttp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingPageResult
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element

/**
 * TVBox 阅读类统一站点适配层（小说 / 听书 / 漫画共用）。
 *
 * 按当前配置中站源的实际类型自动分派：
 * - VPM 阅读推送（`vpm-reading://`）→ [ReadingPushes.bridge]
 * - Node.js 爬虫源（`/spider/...`）→ [NodeJsSpiderService.callSpider]
 * - 爬虫源（`type == 3`：py / js / jar / VPM 引擎）→ [ApiConfig.getCSP]
 * - HTTP 源（`type == 4` T4/drpyS、`type == 1` JSON CMS、`type == 0` XML CMS，或独立 HTTP 地址）→ HTTP 请求
 *
 * 章节 id 在客户端内部编码成 `<flag>|||<地址>`，不假设站点格式。
 */
object DrpyReadingSite {

    const val EXT = "tvbox"

    private const val CHAPTER_SEP = "|||"

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/142.0.0.0 Safari/537.36"

    private const val UNDCOVER_PROXY = "http://127.0.0.1:UndCover/proxy"

    private val spiderExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "reading-spider").apply { isDaemon = true }
    }

    internal interface Backend {
        fun sourceBean(key: String): SourceBean?
        fun spider(bean: SourceBean): Spider?
        fun vipParseFlags(): List<String>
        fun isNodeSource(bean: SourceBean): Boolean
        fun callNode(bean: SourceBean, method: String, args: Map<String, Any?>): String
        fun nodeServerBaseUrl(): String
        fun configUrl(): String
        fun httpGet(url: String, headers: Map<String, String>, timeoutMs: Int): String
        fun localProxyBase(): String
        fun replaceProxy(url: String): String
    }

    private object RuntimeBackend : Backend {
        override fun sourceBean(key: String): SourceBean? =
            if (key.isBlank()) null else runCatching { ApiConfig.get().getSource(key) }.getOrNull()

        override fun spider(bean: SourceBean): Spider? = ApiConfig.get().getCSP(bean)

        override fun vipParseFlags(): List<String> =
            runCatching { ApiConfig.get().vipParseFlags.orEmpty() }.getOrDefault(emptyList())

        override fun isNodeSource(bean: SourceBean): Boolean = ApiConfig.isNodeJsSource(bean)

        override fun callNode(bean: SourceBean, method: String, args: Map<String, Any?>): String {
            val timeoutMs = maxOf(bean.playTimeoutSeconds, 30) * 1000L
            return runBlocking {
                withTimeout(timeoutMs) {
                    NodeJsSpiderService.callSpider(
                        key = bean.key,
                        type = bean.type,
                        method = method,
                        args = args,
                        api = bean.api,
                        expectedUrl = NodeJsApiStore.activeUrl(),
                    ).toString()
                }
            }
        }

        override fun nodeServerBaseUrl(): String =
            runCatching { NodeJsSpiderService.serverBaseUrl }.getOrDefault("")

        override fun configUrl(): String =
            runCatching { Hawk.get<String>(HawkConfig.API_URL, "") ?: "" }.getOrDefault("")

        override fun httpGet(url: String, headers: Map<String, String>, timeoutMs: Int): String =
            ReadingHttp.get(url, headers, timeoutMs)

        override fun localProxyBase(): String =
            runCatching { Proxy.getUrl(true) }.getOrDefault("http://127.0.0.1:9978/proxy")

        override fun replaceProxy(url: String): String =
            runCatching { DefaultConfig.checkReplaceProxy(url) }
                .getOrElse { localProxyBase() + "?" + url.removePrefix("proxy://") }
    }

    @Volatile
    internal var backend: Backend = RuntimeBackend

    internal fun resetBackend() {
        backend = RuntimeBackend
    }

    fun handles(source: ReadingSource): Boolean = source.ext.trim().equals(EXT, ignoreCase = true)

    // ---------------- 五个接口 ----------------

    fun home(source: ReadingSource): ReadingHome {
        if (isPushed(source)) return pushedHome(source)
        val bean = resolveBean(source)
        localPyApi(source, bean)?.let { return localPyHome(source, it) }
        if (bean != null && (backend.isNodeSource(bean) || bean.type == 3)) {
            return spiderOrNodeHome(source, bean)
        }
        return httpHome(source, bean)
    }

    /** [ext] = Base64(JSON) 的筛选参数，空串表示不筛 */
    fun category(source: ReadingSource, classId: String, page: Int, ext: String = ""): ReadingPageResult {
        val pg = page.coerceAtLeast(1)
        if (isPushed(source)) return pushedCategory(source, classId, pg, ext)
        val bean = resolveBean(source)
        localPyApi(source, bean)?.let { api ->
            val query = buildString {
                append("ac=list&t=").append(encode(classId)).append("&pg=").append(pg)
                if (ext.isNotBlank()) append("&filter=1&ext=").append(encode(ext))
            }
            return pageResult(source, parseStructured(LocalPyReadingSite.request(source.key, api, query)), pg, bean)
        }
        if (bean != null && backend.isNodeSource(bean)) {
            val filterMap = decodeExtMap(ext)
            val raw = backend.callNode(
                bean,
                "category",
                mapOf(
                    "id" to classId,
                    "tid" to classId,
                    "page" to pg,
                    "pg" to pg,
                    "filter" to true,
                    "filters" to filterMap,
                    "extend" to filterMap,
                ),
            )
            return pageResult(source, parseStructured(raw), pg, bean)
        }
        if (bean != null && bean.type == 3) {
            val filterMap = decodeExtMap(ext)
            val raw = callSpider(bean) { spider ->
                spider.categoryContent(classId, pg.toString(), true, HashMap(filterMap))
            }
            return pageResult(source, parseStructured(raw), pg, bean)
        }
        return httpCategory(source, bean, classId, pg, ext)
    }

    fun search(source: ReadingSource, keyword: String, page: Int): ReadingPageResult {
        val pg = page.coerceAtLeast(1)
        if (isPushed(source)) {
            val json = parseStructured(requestPushed(source, "wd=${encode(keyword)}&pg=$pg"))
            return pageResult(source, json, pg, null)
        }
        val bean = resolveBean(source)
        localPyApi(source, bean)?.let { api ->
            val raw = LocalPyReadingSite.request(source.key, api, "wd=${encode(keyword)}&pg=$pg")
            return pageResult(source, parseStructured(raw), pg, bean)
        }
        if (bean != null && backend.isNodeSource(bean)) {
            val raw = backend.callNode(
                bean,
                "search",
                mapOf("wd" to keyword, "page" to pg, "pg" to pg, "quick" to false),
            )
            return pageResult(source, parseStructured(raw), pg, bean)
        }
        if (bean != null && bean.type == 3) {
            var paged = true
            val raw = callSpider(bean) { spider ->
                paged = supportsPagedSearch(spider)
                if (pg > 1 && !paged) "" else spider.searchContent(keyword, false, pg.toString())
            }
            if (pg > 1 && !paged) return ReadingPageResult(emptyList(), pg, pg)
            val result = pageResult(source, parseStructured(raw), pg, bean)
            return if (!paged) result.copy(pageCount = 1) else result
        }
        return httpSearch(source, bean, keyword, pg)
    }

    fun detail(source: ReadingSource, id: String): ReadingDetail {
        val bean = if (isPushed(source)) null else resolveBean(source)
        val raw = when {
            isPushed(source) -> requestPushed(source, "ac=detail&ids=${encode(id)}")
            localPyApi(source, bean) != null ->
                LocalPyReadingSite.request(source.key, localPyApi(source, bean)!!, "ac=detail&ids=${encode(id)}")
            bean != null && backend.isNodeSource(bean) ->
                backend.callNode(bean, "detail", mapOf("id" to id, "ids" to listOf(id)))
            bean != null && bean.type == 3 ->
                callSpider(bean) { spider -> spider.detailContent(listOf(id)) }
            else -> httpDetailRaw(source, bean, id)
        }
        val json = parseStructured(raw)
            ?: throw IllegalStateException("详情数据为空或格式无效")
        val node = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val item = ReadingItem(
            id = id,
            // 有的源详情接口不回 vod_name（酷我听书直接空），别拿 id 当书名，交给上层用列表/缓存里的书名兜底
            name = node.optString("vod_name").trim(),
            cover = normalizeMediaUrl(node.optString("vod_pic").trim(), bean),
            remarks = node.optString("vod_remarks").trim(),
            author = node.optString("vod_director").trim().ifBlank { node.optString("vod_actor").trim() },
            intro = node.optString("vod_content").trim(),
            sourceKey = source.key,
        )
        return ReadingDetail(item = item, chapters = extractChapters(node))
    }

    /** 播放接口的原始返回（小说是正文或 JSON，听书/漫画是 JSON） */
    fun playRaw(source: ReadingSource, chapterId: String): String {
        val flag = chapterFlag(chapterId)
        val url = chapterAddress(chapterId)
        if (url.isBlank()) return ""
        if (isPushed(source)) {
            return requestPushed(source, "play=${encode(url)}&flag=${encode(flag)}")
        }
        val bean = resolveBean(source)
        localPyApi(source, bean)?.let { api ->
            val raw = LocalPyReadingSite.request(source.key, api, "play=${encode(url)}&flag=${encode(flag)}")
            return normalizePlayResponse(raw, bean)
        }
        if (bean != null && backend.isNodeSource(bean)) {
            val raw = backend.callNode(bean, "play", mapOf("id" to url, "flag" to flag))
            return normalizePlayResponse(raw, bean)
        }
        if (bean != null && bean.type == 3) {
            val raw = callSpider(bean) { spider ->
                spider.playerContent(flag, url, backend.vipParseFlags())
            }
            if (raw.isBlank() && isDirectPlayable(url)) {
                return JSONObject().put("parse", 0).put("url", normalizeMediaUrl(url, bean)).toString()
            }
            return normalizePlayResponse(raw, bean)
        }
        if (bean != null && (bean.type == 0 || bean.type == 1)) {
            val playUrl = bean.playerUrl.trim()
            val direct = playUrl.isEmpty() && isDirectPlayable(url)
            return JSONObject()
                .put("parse", if (direct) 0 else 1)
                .put("url", normalizeMediaUrl(url, bean))
                .put("playUrl", playUrl)
                .put("flag", flag)
                .toString()
        }
        val query = buildHttpQuery("play=${encode(url)}&flag=${encode(flag)}", bean, includeExtend = true)
        return normalizePlayResponse(httpGet(source, bean, query), bean)
    }

    /** 章节里真正的地址（不含 flag 前缀） */
    fun chapterAddress(chapterId: String): String =
        if (chapterId.contains(CHAPTER_SEP)) chapterId.substringAfter(CHAPTER_SEP) else chapterId

    fun chapterFlag(chapterId: String): String = chapterId.substringBefore(CHAPTER_SEP, "")

    // ---------------- VPM 推送通道 ----------------

    private fun isPushed(source: ReadingSource): Boolean {
        val bridge = ReadingPushes.bridge
        return bridge != null && bridge.handles(source.api)
    }

    // 本地 .py 阅读源直调脚本，不拼 HTTP 地址（否则只会拿到源码文本、分类恒空）
    private fun localPyApi(source: ReadingSource, bean: SourceBean?): String? =
        listOf(source.api, bean?.api.orEmpty()).firstOrNull { LocalPyReadingSite.handles(it) }

    private fun localPyHome(source: ReadingSource, api: String): ReadingHome {
        val root = runCatching {
            parseStructured(LocalPyReadingSite.request(source.key, api, "filter=true"))
        }.getOrNull()
        val classes = runCatching { root?.let(::classesOf) ?: emptyList() }.getOrDefault(emptyList())
        val filters = runCatching { root?.let(ReadingFilters::parse) ?: emptyMap() }.getOrDefault(emptyMap())
        val first = classes.firstOrNull()?.id.orEmpty()
        val items = runCatching { category(source, first, 1, "").items }.getOrDefault(emptyList())
        val initial = items.ifEmpty { parseItems(source, root, null) }
        return ReadingHome(classes = classes, items = initial, filters = filters)
    }

    private fun requestPushed(source: ReadingSource, query: String): String {
        val bridge = ReadingPushes.bridge ?: throw IllegalStateException("阅读推送服务不可用")
        return bridge.request(source.api, query)
    }

    private fun pushedHome(source: ReadingSource): ReadingHome {
        val root = runCatching { parseStructured(requestPushed(source, "filter=true")) }.getOrNull()
        val classes = runCatching { root?.let(::classesOf) ?: emptyList() }.getOrDefault(emptyList())
        val filters = runCatching { root?.let(ReadingFilters::parse) ?: emptyMap() }.getOrDefault(emptyMap())
        val first = classes.firstOrNull()?.id.orEmpty()
        val items = runCatching { pushedCategory(source, first, 1, "").items }.getOrDefault(emptyList())
        val initial = items.ifEmpty { parseItems(source, root, null) }
        if (initial.isNotEmpty() || classes.isNotEmpty()) {
            return ReadingHome(classes = classes, items = initial, filters = filters)
        }
        val fallback = runCatching { parseStructured(requestPushed(source, "ac=list&t=&pg=1")) }.getOrNull()
        return ReadingHome(classes = emptyList(), items = parseItems(source, fallback, null), filters = filters)
    }

    private fun pushedCategory(source: ReadingSource, classId: String, pg: Int, ext: String): ReadingPageResult {
        val query = buildString {
            append("ac=list&t=").append(encode(classId)).append("&pg=").append(pg)
            if (ext.isNotBlank()) append("&filter=1&ext=").append(encode(ext))
        }
        val result = pageResult(source, parseStructured(requestPushed(source, query)), pg, null)
        if (result.items.isEmpty() && pg == 1 && ext.isBlank()) {
            val retry = runCatching {
                pageResult(source, parseStructured(requestPushed(source, "ac=list&t=&pg=1")), 1, null)
            }.getOrNull()
            if (retry != null && retry.items.isNotEmpty()) return retry
        }
        return result
    }

    // ---------------- Spider / Node 通道 ----------------

    private fun spiderOrNodeHome(source: ReadingSource, bean: SourceBean): ReadingHome {
        val isNode = backend.isNodeSource(bean)
        var homeFailure: Throwable? = null
        val root = try {
            val raw = if (isNode) {
                backend.callNode(bean, "home", mapOf("filter" to true))
            } else {
                callSpider(bean) { spider -> spider.homeContent(true) }
            }
            parseStructured(raw)
        } catch (t: Throwable) {
            homeFailure = t
            null
        }
        val rawClasses = root?.let(::classesOf).orEmpty()
        val classes = filterDeclaredClasses(rawClasses, bean)
        val filters = runCatching { root?.let(ReadingFilters::parse) ?: emptyMap() }.getOrDefault(emptyMap())
        var items = parseItems(source, root, bean)

        if (items.isEmpty()) {
            val vodJson = runCatching {
                val raw = if (isNode) {
                    backend.callNode(bean, "homeVod", emptyMap())
                } else {
                    callSpider(bean) { spider -> spider.homeVideoContent() }
                }
                parseStructured(raw)
            }.getOrNull()
            items = parseItems(source, vodJson, bean)
        }

        if (items.isEmpty() && classes.isNotEmpty()) {
            val firstId = classes.first().id
            val firstItems = runCatching { category(source, firstId, 1, "").items }.getOrDefault(emptyList())
            if (firstItems.isNotEmpty()) items = firstItems
        }

        if (items.isEmpty() && classes.isEmpty() && homeFailure != null) {
            throw asException(homeFailure)
        }
        return ReadingHome(classes = classes, items = items, filters = filters)
    }

    private fun callSpider(bean: SourceBean, block: (Spider) -> String?): String {
        val spider = backend.spider(bean)
        if (spider == null || spider is SpiderNull) {
            throw IllegalStateException("站源加载失败，请检查对应脚本引擎插件是否已安装")
        }
        val timeoutSec = maxOf(bean.playTimeoutSeconds, 30).toLong()
        val future = spiderExecutor.submit(Callable { block(spider).orEmpty() })
        return try {
            future.get(timeoutSec, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw IllegalStateException("站源请求超时（${timeoutSec}秒）", e)
        } catch (e: ExecutionException) {
            throw asException(e.cause ?: e)
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            throw IllegalStateException("请求已取消", e)
        }
    }

    private fun supportsPagedSearch(spider: Spider): Boolean = runCatching {
        spider.javaClass.getMethod(
            "searchContent",
            String::class.java,
            Boolean::class.javaPrimitiveType,
            String::class.java,
        ).declaringClass != Spider::class.java
    }.getOrDefault(false)

    // ---------------- HTTP（T0 / T1 / T4 / 独立 URL）通道 ----------------

    private fun httpHome(source: ReadingSource, bean: SourceBean?): ReadingHome {
        val type = bean?.type ?: 4
        var homeFailure: Throwable? = null
        val root = try {
            val raw = if (type == 0 || type == 1) {
                httpGet(source, bean, "")
            } else {
                val query = buildHttpQuery("filter=true", bean, includeExtend = shouldIncludeHomeExtend(bean))
                httpGet(source, bean, query)
            }
            parseStructured(raw)
        } catch (t: Throwable) {
            homeFailure = t
            null
        }
        val classes = filterDeclaredClasses(root?.let(::classesOf).orEmpty(), bean)
        val filters = runCatching { root?.let(ReadingFilters::parse) ?: emptyMap() }.getOrDefault(emptyMap())
        val first = classes.firstOrNull()?.id.orEmpty()
        val firstItems = if (first.isNotEmpty() || (type != 0 && type != 1)) {
            runCatching { httpCategory(source, bean, first, 1, "").items }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val initial = firstItems.ifEmpty { parseItems(source, root, bean) }
        if (initial.isNotEmpty() || classes.isNotEmpty()) {
            return ReadingHome(classes = classes, items = initial, filters = filters)
        }
        val fallbackQueries = when (type) {
            0 -> listOf("ac=videolist&pg=1")
            1 -> listOf("ac=detail&pg=1")
            else -> listOf(
                buildHttpQuery("ac=list&t=&pg=1", bean, includeExtend = true),
                buildHttpQuery("ac=detail&t=&pg=1", bean, includeExtend = true),
            )
        }
        for (q in fallbackQueries) {
            val fallback = runCatching { parseStructured(httpGet(source, bean, q)) }.getOrNull()
            val fallbackItems = parseItems(source, fallback, bean)
            if (fallbackItems.isNotEmpty()) {
                return ReadingHome(classes = emptyList(), items = fallbackItems, filters = filters)
            }
        }
        if (homeFailure != null) throw asException(homeFailure)
        return ReadingHome(classes = emptyList(), items = emptyList(), filters = filters)
    }

    private fun httpCategory(
        source: ReadingSource,
        bean: SourceBean?,
        classId: String,
        pg: Int,
        ext: String,
    ): ReadingPageResult {
        val type = bean?.type ?: 4
        if (type == 0 || type == 1) {
            val ac = if (type == 0) "videolist" else "detail"
            val filterMap = decodeExtMap(ext)
            val query = buildString {
                append("ac=").append(ac).append("&t=").append(encode(classId)).append("&pg=").append(pg)
                filterMap.forEach { (k, v) -> append('&').append(encode(k)).append('=').append(encode(v)) }
                if (filterMap.isNotEmpty()) append("&f=").append(encode(JSONObject(filterMap as Map<*, *>).toString()))
            }
            val json = parseStructured(httpGet(source, bean, query))
            return pageResult(source, json, pg, bean)
        }
        val listQuery = buildString {
            append("ac=list&t=").append(encode(classId)).append("&pg=").append(pg)
            if (ext.isNotBlank()) append("&filter=1&ext=").append(encode(ext))
        }
        val listResult = runCatching {
            pageResult(source, parseStructured(httpGet(source, bean, buildHttpQuery(listQuery, bean, includeExtend = true))), pg, bean)
        }
        val primary = listResult.getOrNull()
        if (primary != null && primary.items.isNotEmpty()) return primary

        // 标准 T4 服务端分类常走 ac=detail&filter=true&ext=...
        val detailQuery = buildString {
            append("ac=detail&filter=true&t=").append(encode(classId)).append("&pg=").append(pg)
            if (ext.isNotBlank()) append("&ext=").append(encode(ext))
        }
        val detailResult = runCatching {
            pageResult(source, parseStructured(httpGet(source, bean, buildHttpQuery(detailQuery, bean, includeExtend = true))), pg, bean)
        }.getOrNull()
        if (detailResult != null && detailResult.items.isNotEmpty()) return detailResult

        if (pg == 1 && ext.isBlank() && classId.isNotBlank()) {
            val retry = runCatching {
                val q = buildHttpQuery("ac=list&t=&pg=1", bean, includeExtend = true)
                pageResult(source, parseStructured(httpGet(source, bean, q)), 1, bean)
            }.getOrNull()
            if (retry != null && retry.items.isNotEmpty()) return retry
        }
        if (primary != null) return primary
        throw asException(listResult.exceptionOrNull() ?: IllegalStateException("分类加载失败"))
    }

    private fun httpSearch(source: ReadingSource, bean: SourceBean?, keyword: String, pg: Int): ReadingPageResult {
        val type = bean?.type ?: 4
        if (type == 0) {
            val json = parseStructured(httpGet(source, bean, "wd=${encode(keyword)}&pg=$pg"))
            return pageResult(source, json, pg, bean)
        }
        if (type == 1) {
            val json = parseStructured(httpGet(source, bean, "ac=detail&wd=${encode(keyword)}&pg=$pg"))
            return pageResult(source, json, pg, bean)
        }
        val q1 = buildHttpQuery("wd=${encode(keyword)}&pg=$pg", bean, includeExtend = true)
        val first = pageResult(source, parseStructured(httpGet(source, bean, q1)), pg, bean)
        if (first.items.isNotEmpty() || pg > 1) return first
        val q2 = buildHttpQuery("ac=detail&wd=${encode(keyword)}&pg=$pg", bean, includeExtend = true)
        val second = runCatching { pageResult(source, parseStructured(httpGet(source, bean, q2)), pg, bean) }.getOrNull()
        return if (second != null && second.items.isNotEmpty()) second else first
    }

    private fun httpDetailRaw(source: ReadingSource, bean: SourceBean?, id: String): String {
        val type = bean?.type ?: 4
        val ac = if (type == 0) "videolist" else "detail"
        val query = buildHttpQuery("ac=$ac&ids=${encode(id)}", bean, includeExtend = type != 0 && type != 1)
        return httpGet(source, bean, query)
    }

    private fun httpGet(source: ReadingSource, bean: SourceBean?, query: String): String {
        val baseUrl = resolveHttpBaseUrl(source, bean)
        if (baseUrl.isBlank()) throw IllegalStateException("接口地址无效")
        return backend.httpGet(apiUrl(baseUrl, query), mergeRequestHeaders(source, bean), 25000)
    }

    private fun resolveHttpBaseUrl(source: ReadingSource, bean: SourceBean?): String {
        val fromSource = source.api.trim()
        if (fromSource.startsWith("http://", true) || fromSource.startsWith("https://", true)) return fromSource
        if (bean != null) return ReadingSites.normalize(bean.api, backend.configUrl())
        return ReadingSites.normalize(fromSource, backend.configUrl())
    }

    private fun mergeRequestHeaders(source: ReadingSource, bean: SourceBean?): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = DESKTOP_UA
        fun putAll(map: Map<String, String>) {
            map.forEach { (name, value) ->
                if (name.isBlank() || value.isBlank()) return@forEach
                headers.keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let(headers::remove)
                headers[name] = value
            }
        }
        putAll(ReadingSites.parseHeaderMap(bean?.header))
        putAll(source.header)
        return headers
    }

    private fun buildHttpQuery(query: String, bean: SourceBean?, includeExtend: Boolean): String {
        if (!includeExtend) return query
        val extend = bean?.ext?.trim().orEmpty()
        if (extend.isEmpty()) return query
        val suffix = "extend=${encode(extend)}"
        return if (query.isBlank()) suffix else "$query&$suffix"
    }

    private fun shouldIncludeHomeExtend(bean: SourceBean?): Boolean {
        val extend = bean?.ext?.trim().orEmpty()
        if (extend.isEmpty()) return false
        return encode(extend).length < 1000
    }

    private fun apiUrl(api: String, query: String): String {
        val base = api.trim()
        if (query.isBlank()) return base
        val join = if (base.contains("?")) "&" else "?"
        return base + join + query
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    // ---------------- 解析与归一化 ----------------

    private fun resolveBean(source: ReadingSource): SourceBean? = backend.sourceBean(source.key)

    internal fun decodeExtMap(ext: String): Map<String, String> {
        val raw = ext.trim()
        if (raw.isEmpty()) return emptyMap()
        val jsonText = if (raw.startsWith("{")) {
            raw
        } else {
            decodeBase64Text(raw) ?: return emptyMap()
        }
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k, "").trim()
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        return out
    }

    private fun decodeBase64Text(raw: String): String? {
        val clean = raw.filterNot { it == '\n' || it == '\r' || it == ' ' }
        val bytes = runCatching { Base64.getDecoder().decode(clean) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(clean) }.getOrNull()
            ?: return null
        return runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
    }

    internal fun parseStructured(raw: String): JSONObject? {
        val decoded = ReadingFilters.decodePayload(raw).trim()
        if (decoded.isEmpty()) return null
        if (decoded.startsWith("<")) return parseXml(decoded)
        if (decoded.startsWith("{")) {
            val obj = JSONObject(decoded)
            if (obj.has("error") && !obj.has("list") && !obj.has("class") && !obj.has("classes") && !obj.has("url")) {
                val msg = obj.optString("error").trim()
                if (msg.isNotEmpty()) throw IllegalStateException(msg)
            }
            return obj
        }
        if (decoded.startsWith("[")) return JSONObject().put("list", JSONArray(decoded))
        throw IllegalStateException("站源返回了无法解析的内容：${decoded.take(80)}")
    }

    internal fun parseXml(raw: String): JSONObject {
        val factory = DocumentBuilderFactory.newInstance().apply {
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)))
        val result = JSONObject()
        val classes = JSONArray()
        val list = JSONArray()

        val listNodes = doc.getElementsByTagName("list")
        if (listNodes.length > 0) {
            val listEl = listNodes.item(0) as? Element
            listEl?.let { el ->
                for (attr in listOf("page", "pagecount", "total")) {
                    val v = el.getAttribute(attr)
                    if (!v.isNullOrBlank()) result.put(attr, v)
                }
            }
        }

        val tyNodes = doc.getElementsByTagName("ty")
        for (i in 0 until tyNodes.length) {
            val el = tyNodes.item(i) as? Element ?: continue
            val name = el.textContent.orEmpty().trim()
            val id = el.getAttribute("id").orEmpty().trim()
            if (name.isNotBlank() || id.isNotBlank()) {
                classes.put(JSONObject().put("type_id", id).put("type_name", name.ifBlank { id }))
            }
        }

        val fieldMap = mapOf(
            "id" to "vod_id",
            "name" to "vod_name",
            "pic" to "vod_pic",
            "note" to "vod_remarks",
            "des" to "vod_content",
            "year" to "vod_year",
            "actor" to "vod_actor",
            "director" to "vod_director",
            "type" to "type_name",
        )
        val videoNodes = doc.getElementsByTagName("video")
        for (i in 0 until videoNodes.length) {
            val videoEl = videoNodes.item(i) as? Element ?: continue
            val node = JSONObject()
            val flags = ArrayList<String>()
            val urls = ArrayList<String>()
            val children = videoEl.childNodes
            for (c in 0 until children.length) {
                val child = children.item(c) as? Element ?: continue
                val tag = child.tagName
                val mapped = fieldMap[tag]
                if (mapped != null) {
                    node.put(mapped, child.textContent.orEmpty().trim())
                } else if (tag == "dl") {
                    val dds = child.getElementsByTagName("dd")
                    for (d in 0 until dds.length) {
                        val dd = dds.item(d) as? Element ?: continue
                        val text = dd.textContent.orEmpty().trim()
                        if (text.isNotBlank()) {
                            flags.add(dd.getAttribute("flag").orEmpty().trim())
                            urls.add(text)
                        }
                    }
                }
            }
            if (urls.isNotEmpty()) {
                node.put("vod_play_from", flags.joinToString("$$$"))
                node.put("vod_play_url", urls.joinToString("$$$"))
            }
            list.put(node)
        }
        return result.put("class", classes).put("list", list)
    }

    private fun filterDeclaredClasses(classes: List<ReadingClass>, bean: SourceBean?): List<ReadingClass> {
        val declared = bean?.categories
        if (declared.isNullOrEmpty() || classes.isEmpty()) return classes
        return classes.filter { it.name in declared || it.id in declared }.ifEmpty { classes }
    }

    private fun classesOf(json: JSONObject): List<ReadingClass> {
        val array = json.optJSONArray("class") ?: json.optJSONArray("classes") ?: return emptyList()
        val out = ArrayList<ReadingClass>()
        for (index in 0 until array.length()) {
            val o = array.optJSONObject(index) ?: continue
            val id = o.optString("type_id").ifBlank { o.optString("id") }.trim()
            val name = o.optString("type_name").ifBlank { o.optString("name") }.trim()
            if (id.isBlank() && name.isBlank()) continue
            out.add(ReadingClass(id = id, name = name.ifBlank { id }))
        }
        return out
    }

    private fun pageResult(
        source: ReadingSource,
        json: JSONObject?,
        page: Int,
        bean: SourceBean?,
    ): ReadingPageResult {
        val items = parseItems(source, json, bean)
        var pageCount = json?.optInt("pagecount") ?: 0
        if (pageCount <= 0) pageCount = json?.optInt("page_count") ?: 0
        if (pageCount <= 0) pageCount = json?.optInt("pageCount") ?: 0
        if (pageCount > 500) pageCount = if (items.size >= 10) 500 else page
        if (pageCount <= 0 && items.size >= 10) pageCount = page + 1
        if (pageCount < page) pageCount = page
        return ReadingPageResult(items = items, page = page, pageCount = pageCount)
    }

    private fun parseItems(source: ReadingSource, json: JSONObject?, bean: SourceBean?): List<ReadingItem> {
        if (json == null) return emptyList()
        val array = json.optJSONArray("list") ?: json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<ReadingItem>()
        for (index in 0 until array.length()) {
            val o = array.optJSONObject(index) ?: continue
            val id = o.optString("vod_id").ifBlank { o.optString("id") }.trim()
            val name = o.optString("vod_name").ifBlank { o.optString("name") }.trim()
            if (id.isBlank() || name.isBlank()) continue
            if (id == "no_data" || name.startsWith("无数据")) continue
            val rawCover = o.optString("vod_pic").ifBlank { o.optString("pic") }.ifBlank { o.optString("cover") }.trim()
            out.add(
                ReadingItem(
                    id = id,
                    name = name,
                    cover = normalizeMediaUrl(rawCover, bean),
                    remarks = o.optString("vod_remarks").ifBlank { o.optString("remarks") }.trim(),
                    intro = o.optString("vod_content").trim(),
                    sourceKey = source.key,
                ),
            )
        }
        return out
    }

    internal fun extractChapters(node: JSONObject): List<ReadingChapter> {
        val structured = node.optJSONArray("vod_play_sources")
            ?: node.optJSONArray("vodFlags")
            ?: node.optJSONArray("vod_flags")
        if (structured != null) {
            for (i in 0 until structured.length()) {
                val group = structured.optJSONObject(i) ?: continue
                val flag = group.optString("flag").ifBlank { group.optString("name") }.ifBlank { group.optString("show") }.trim()
                val episodes = group.optJSONArray("episodes") ?: continue
                val out = ArrayList<ReadingChapter>()
                val seen = HashSet<String>()
                for (j in 0 until episodes.length()) {
                    val ep = episodes.optJSONObject(j) ?: continue
                    val url = ep.optString("url").trim()
                    if (url.isBlank() || !seen.add(url)) continue
                    val name = ep.optString("name").trim().ifBlank { "第 ${out.size + 1} 章" }
                    out.add(ReadingChapter(id = flag + CHAPTER_SEP + url, name = name))
                }
                if (out.isNotEmpty()) return out
            }
        }
        val playFrom = node.optString("vod_play_from").ifBlank { node.optString("vod_play_from_s") }
        val playUrl = node.optString("vod_play_url").ifBlank { node.optString("vod_play_url_s") }
        if (playUrl.isBlank()) return emptyList()
        val flags = playFrom.split("$$$")
        val groups = playUrl.split("$$$")
        for ((groupIndex, group) in groups.withIndex()) {
            val flag = flags.getOrNull(groupIndex)?.trim().orEmpty()
            val chapters = chaptersOfGroup(group, flag)
            if (chapters.isNotEmpty()) return chapters
        }
        return emptyList()
    }

    private fun chaptersOfGroup(group: String, flag: String): List<ReadingChapter> {
        val out = ArrayList<ReadingChapter>()
        val seen = HashSet<String>()
        for ((index, entry) in group.split('#').withIndex()) {
            val line = entry.trim()
            if (line.isEmpty()) continue
            val cut = line.indexOf('$')
            val name = if (cut >= 0) line.substring(0, cut).trim() else ""
            val url = if (cut >= 0) line.substring(cut + 1).trim() else line
            if (url.isBlank() || !seen.add(url)) continue
            out.add(ReadingChapter(id = flag + CHAPTER_SEP + url, name = name.ifBlank { "第 ${index + 1} 章" }))
        }
        return out
    }

    internal fun normalizePlayResponse(raw: String, bean: SourceBean?): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withProxy = trimmed.replace(UNDCOVER_PROXY, backend.localProxyBase())
        if (!withProxy.startsWith("{")) {
            return normalizePlayFieldValue(withProxy, bean)
        }
        val json = runCatching { JSONObject(withProxy) }.getOrNull() ?: return withProxy
        var changed = false
        for (field in listOf("url", "data")) {
            val value = json.opt(field)
            when (value) {
                is String -> {
                    val normalized = normalizePlayFieldValue(value, bean)
                    if (normalized != value) {
                        json.put(field, normalized)
                        changed = true
                    }
                }
                is JSONArray -> {
                    val updated = JSONArray()
                    var arrChanged = false
                    for (i in 0 until value.length()) {
                        val item = value.opt(i)
                        if (item is String) {
                            val normalized = normalizePlayFieldValue(item, bean)
                            if (normalized != item) arrChanged = true
                            updated.put(normalized)
                        } else if (item is JSONObject && item.has("url")) {
                            val u = item.optString("url")
                            val normalized = normalizePlayFieldValue(u, bean)
                            if (normalized != u) {
                                item.put("url", normalized)
                                arrChanged = true
                            }
                            updated.put(item)
                        } else {
                            updated.put(item)
                        }
                    }
                    if (arrChanged) {
                        json.put(field, updated)
                        changed = true
                    }
                }
            }
        }
        return if (changed) json.toString() else withProxy
    }

    private fun normalizePlayFieldValue(value: String, bean: SourceBean?): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return value
        if (trimmed.startsWith("pics://")) {
            val parts = trimmed.removePrefix("pics://").split("&&").map { part ->
                val p = part.trim()
                if (p.isEmpty()) "" else normalizeMediaUrl(p, bean)
            }.filter { it.isNotEmpty() }
            return "pics://" + parts.joinToString("&&")
        }
        if (trimmed.startsWith("novel://")) return trimmed
        if (looksLikeUrl(trimmed)) return normalizeMediaUrl(trimmed, bean)
        return value
    }

    private fun looksLikeUrl(text: String): Boolean {
        val lower = text.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("proxy://") ||
            lower.startsWith("//") ||
            (lower.startsWith("/") && !lower.contains('\n') && !lower.contains(' '))
    }

    internal fun normalizeMediaUrl(raw: String, bean: SourceBean?): String {
        var url = raw.trim()
        if (url.isEmpty()) return ""
        if (url.contains(UNDCOVER_PROXY)) {
            url = url.replace(UNDCOVER_PROXY, backend.localProxyBase())
        }
        if (url.startsWith("proxy://")) {
            url = backend.replaceProxy(url)
        } else if (url.startsWith("//")) {
            url = "https:$url"
        }
        if (bean != null && backend.isNodeSource(bean)) {
            val base = backend.nodeServerBaseUrl()
            if (base.isNotEmpty()) {
                if (url.startsWith("/")) return base + url
                val basePart = url.substringBefore('@')
                val suffix = if (url.contains('@')) "@" + url.substringAfter('@') else ""
                val uri = runCatching { URI(basePart) }.getOrNull()
                if (uri?.host in listOf("localhost", "127.0.0.1", "0.0.0.0")) {
                    return base + uri!!.rawPath.orEmpty() + (uri.rawQuery?.let { "?$it" } ?: "") + suffix
                }
            }
        }
        return url
    }

    private fun isDirectPlayable(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("novel://") ||
            lower.startsWith("pics://") ||
            lower.startsWith("proxy://") ||
            lower.startsWith("http://") ||
            lower.startsWith("https://")
    }

    private fun asException(t: Throwable): Exception =
        if (t is Exception) t else IllegalStateException(t.message ?: t.javaClass.simpleName, t)
}
