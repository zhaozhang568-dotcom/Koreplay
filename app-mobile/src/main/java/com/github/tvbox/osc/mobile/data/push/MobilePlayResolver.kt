package com.github.tvbox.osc.mobile.data.push

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.network.awaitTextResponse
import com.github.tvbox.osc.mobile.data.playHeaders
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.OkGoHelper
import java.io.IOException
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** 点播、TMDB 与短剧共用的播放结果解析；每次请求独立取消，不取消其他播放器的任务。 */
object MobilePlayResolver {
    data class Result(
        val url: String,
        val headers: Map<String, String>,
        val parsed: Boolean,
        val from: String = "",
        /** 接口是按解析列表（jx / VIP flag）要的解析，播放器才给换解析 */
        val switchable: Boolean = false,
    )

    /** 换解析的去向：直连原始地址，或接口配置里的默认解析器 / 指定名字的解析器 */
    internal sealed interface ParseTarget {
        data object Direct : ParseTarget
        data object Default : ParseTarget
        data class Named(val name: String) : ParseTarget
    }

    internal data class ParseOption(val label: String, val target: ParseTarget, val detail: String = "")

    internal data class Parser(val name: String = "", val url: String = "", val type: Int = 0, val ext: String = "", val click: String = "") {
        fun headers(): Map<String, String> = jsonObject(ext)?.let(::resultHeaders).orEmpty()
        fun matchesFlag(flag: String): Boolean = jsonObject(ext)?.optJSONArray("flag")?.let { flags ->
            (0 until flags.length()).any { flags.optString(it) == flag }
        } == true
        fun mixedUrl(): String {
            val question = url.indexOf('?')
            if (ext.isBlank() || question < 0) return url
            val encoded = Base64.getUrlEncoder().encodeToString(ext.toByteArray(Charsets.UTF_8))
            return url.substring(0, question + 1) + "cat_ext=$encoded&" + url.substring(question + 1)
        }
        fun typeLabel(): String = when (type) {
            0 -> "网页"
            1 -> "JSON"
            2, 3 -> "插件"
            4 -> "聚合"
            else -> "类型$type"
        }
    }

    internal data class Configuration(
        val parsers: List<Parser> = emptyList(),
        val defaultParser: Parser? = null,
        val vipFlags: List<String> = emptyList(),
    )

    internal interface Backend {
        fun configuration(): Configuration
        fun proxyUrl(url: String): String
        /** Owns the sniff timeout, including pausing it while a verification page needs user input. */
        suspend fun sniff(url: String, headers: Map<String, String>, timeoutMs: Long, sourceKey: String, click: String): Result
        suspend fun sniff(
            url: String,
            headers: Map<String, String>,
            timeoutMs: Long,
            sourceKey: String,
            click: String,
            allowInteractiveChallenge: Boolean,
            probe: Boolean = true,
        ): Result = sniff(url, headers, timeoutMs, sourceKey, click)
        suspend fun json(url: String, headers: Map<String, String>): JSONObject
        suspend fun extension(parser: Parser, parsers: List<Parser>, flag: String, url: String): JSONObject?
    }

    suspend fun resolve(
        response: JSONObject,
        sourceKey: String,
        flag: String = response.optString("flag"),
        url: String = response.optString("url"),
        headers: Map<String, String> = resultHeaders(response),
        timeoutMs: Long = 45_000,
        allowInteractiveChallenge: Boolean = true,
    ): Result = resolve(response, sourceKey, flag, url, headers, timeoutMs, RuntimeBackend, allowInteractiveChallenge)

    internal suspend fun resolve(
        response: JSONObject,
        sourceKey: String,
        flag: String,
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
        backend: Backend,
        allowInteractiveChallenge: Boolean = true,
    ): Result {
        require(timeoutMs > 0)
        val configuration = backend.configuration()
        val input = normalizeUrl(url, backend)
        if (input.isBlank()) throw IOException(response.optString("msg").ifBlank { "没有拿到播放地址" })
        val playUrl = response.optString("playUrl").trim()
        val parse = response.optInt("parse", if (playUrl.isEmpty() && (MobileWebSniffRules.hasMediaExtension(input) || url.startsWith("proxy://"))) 0 else 1) == 1
        val jx = response.optInt("jx", 0) == 1
        val playbackHeaders = mergeHeaders(resultHeaders(response), headers)
        val effectiveFlag = response.optString("flag").ifBlank { flag }
        // 接口要的是解析列表（jx / VIP flag）；只有这种才给播放器换解析，和 TV 端解析条一致
        val userJxList = jx || (playUrl.isEmpty() && effectiveFlag in configuration.vipFlags)
        val resolved = if (!parse && !jx && !url.startsWith("video://") && !playUrl.startsWith("json:") && !playUrl.startsWith("parse:")) {
            Result(normalizeUrl(playUrl + input, backend), playbackHeaders, false)
        } else {
            val parser = when {
                playUrl.startsWith("json:") -> Parser(url = playUrl.removePrefix("json:"), type = 1)
                playUrl.startsWith("parse:") -> configuration.parsers.firstOrNull { it.name == playUrl.removePrefix("parse:") }
                    ?: throw IOException("未找到指定解析器：${playUrl.removePrefix("parse:")}")
                userJxList -> configuration.defaultParser ?: Parser()
                else -> Parser(url = playUrl)
            }
            resolveParser(parser, input, playbackHeaders, sourceKey, effectiveFlag,
                response.optString("click").ifBlank { parser.click }, timeoutMs, configuration, backend, allowInteractiveChallenge).copy(switchable = userJxList)
        }
        val format = mergeHeaders(resultHeaders(response), headers).filterKeys { it.equals("TVBox-Format", true) }
        return resolved.copy(headers = mergeHeaders(format, resolved.headers))
    }

    /** 换解析：拿解析前的页面地址按指定去向重跑一遍；直连时只还原原始地址 */
    internal suspend fun reparse(
        pageUrl: String,
        sourceKey: String,
        flag: String,
        headers: Map<String, String>,
        click: String,
        target: ParseTarget,
        timeoutMs: Long = 45_000,
    ): Result = reparse(pageUrl, sourceKey, flag, headers, click, target, timeoutMs, RuntimeBackend)

    internal suspend fun reparse(
        pageUrl: String,
        sourceKey: String,
        flag: String,
        headers: Map<String, String>,
        click: String,
        target: ParseTarget,
        timeoutMs: Long,
        backend: Backend,
    ): Result {
        require(timeoutMs > 0)
        val configuration = backend.configuration()
        val input = normalizeUrl(pageUrl, backend)
        if (input.isBlank()) throw IOException("没有可解析的地址")
        if (target == ParseTarget.Direct) return Result(input, headers, false, switchable = true)
        val parser = when (target) {
            is ParseTarget.Named -> configuration.parsers.firstOrNull { it.name == target.name }
                ?: throw IOException("未找到指定解析器：${target.name}")
            else -> configuration.defaultParser ?: Parser()
        }
        return resolveParser(parser, input, headers, sourceKey, flag, click.ifBlank { parser.click },
            timeoutMs, configuration, backend).copy(switchable = true)
    }

    /** 换解析面板的选项：默认解析 → 接口配置的解析器 → 直连 */
    internal fun options(configuration: Configuration = RuntimeBackend.configuration()): List<ParseOption> = buildList {
        add(ParseOption("默认解析", ParseTarget.Default, configuration.defaultParser?.name.orEmpty().ifBlank { "接口默认" }))
        val seen = HashSet<String>()
        configuration.parsers.forEach { parser ->
            val name = parser.name.ifBlank { return@forEach }
            if (!seen.add(name)) return@forEach
            add(ParseOption(name, ParseTarget.Named(name), parser.typeLabel()))
        }
        add(ParseOption("直连", ParseTarget.Direct, "不解析，直接播原始地址"))
    }

    private suspend fun resolveParser(
        parser: Parser,
        input: String,
        headers: Map<String, String>,
        sourceKey: String,
        flag: String,
        click: String,
        timeoutMs: Long,
        configuration: Configuration,
        backend: Backend,
        allowInteractiveChallenge: Boolean = true,
    ): Result {
        val parserHeaders = headersOrFallback(parser.headers(), headers)
        val result = when (parser.type) {
            0 -> backend.sniff(normalizeUrl(parser.url + input, backend), parserHeaders, timeoutMs, sourceKey, click, allowInteractiveChallenge, probe = parser.url.isBlank()).copy(parsed = true)
            1 -> resolveJson(request(timeoutMs) { backend.json(parser.url + input, parserHeaders) }, parserHeaders, sourceKey, click, timeoutMs, backend, allowInteractiveChallenge)
            2, 3 -> resolveJson(request(timeoutMs) { backend.extension(parser, configuration.parsers, flag, input) }
                ?: throw IOException("解析器未返回播放地址"), parserHeaders, sourceKey, click, timeoutMs, backend, allowInteractiveChallenge)
            4 -> superParse(input, parserHeaders, sourceKey, flag, click, timeoutMs, configuration, backend, allowInteractiveChallenge)
            else -> throw IOException("不支持的解析器类型：${parser.type}")
        }
        return result.copy(url = normalizeUrl(result.url, backend), from = result.from.ifBlank { parser.name })
    }

    private data class ResponseValue<T>(val value: T)

    /** HTTP/JAR 阶段限时；WebView 自己计时，网页验证期间不被外层定时器关闭。 */
    private suspend fun <T> request(timeoutMs: Long, block: suspend () -> T): T {
        val response = withTimeoutOrNull(timeoutMs) { ResponseValue(block()) }
            ?: throw IOException("播放地址解析超时，请重试或切换线路")
        return response.value
    }

    private suspend fun superParse(
        input: String,
        headers: Map<String, String>,
        sourceKey: String,
        flag: String,
        click: String,
        timeoutMs: Long,
        configuration: Configuration,
        backend: Backend,
        allowInteractiveChallenge: Boolean = true,
    ): Result = coroutineScope {
        val candidates = listOf(0, 1).flatMap { type ->
            val all = configuration.parsers.filter { it.type == type }
            all.filter { it.matchesFlag(flag) }.ifEmpty { all }
        }
        if (candidates.isEmpty()) throw IOException("没有可用的网页或 JSON 解析器")
        // Cold start: unlimited parallel WebViews/requests fail fast and all die.
        // Cap concurrency and retry one round (what manual refresh used to do).
        var failure: Throwable? = null
        repeat(3) { round ->
            if (round > 0) delay(800L * round)
            val gate = Semaphore(4)
            val results = Channel<kotlin.Result<Result>>(Channel.UNLIMITED)
            val jobs = candidates.map { parser -> launch {
                try {
                    val result = gate.withPermit {
                        resolveParser(parser, input, headers, sourceKey, flag, click.ifBlank { parser.click }, timeoutMs, configuration, backend, allowInteractiveChallenge)
                    }
                    results.send(kotlin.Result.success(result))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    results.send(kotlin.Result.failure(IOException("${parser.name.ifBlank { "解析器" }}: ${error.message}", error)))
                }
            } }
            try {
                repeat(candidates.size) {
                    val result = results.receive()
                    result.getOrNull()?.let { return@coroutineScope it }
                    failure = result.exceptionOrNull()
                }
            } finally {
                jobs.forEach { it.cancel() }
                results.close()
            }
        }
        throw IOException("所有解析器均未找到播放地址（${failure?.message}）", failure)
    }

    private suspend fun resolveJson(
        response: JSONObject,
        fallbackHeaders: Map<String, String>,
        sourceKey: String,
        fallbackClick: String,
        timeoutMs: Long,
        backend: Backend,
        allowInteractiveChallenge: Boolean = true,
    ): Result {
        val data = response.optJSONObject("data") ?: jsonObject(response.optString("data")) ?: response
        val payload = if (response.optString("url").isNotBlank()) response else data
        val rawUrl = payload.optString("url")
        if (rawUrl.isBlank()) throw IOException(data.optString("msg").ifBlank { response.optString("msg").ifBlank { "解析器未返回播放地址" } })
        val url = normalizeUrl(payload.optString("playUrl", response.optString("playUrl")) + normalizeUrl(rawUrl, backend), backend)
        val headers = headersOrFallback(mergeHeaders(resultHeaders(response), resultHeaders(payload)), fallbackHeaders)
        return if (rawUrl.startsWith("video://") || payload.optInt("parse", response.optInt("parse", 0)) == 1 ||
            payload.optInt("jx", response.optInt("jx", 0)) == 1) {
            val click = payload.optString("click").ifBlank { response.optString("click") }.ifBlank { fallbackClick }
            backend.sniff(url, headers, timeoutMs, sourceKey, click, allowInteractiveChallenge, probe = false).copy(parsed = true)
        } else Result(url, headers, true)
    }

    /** Internal media format metadata is not a replacement for configured HTTP headers. */
    private fun headersOrFallback(preferred: Map<String, String>, fallback: Map<String, String>): Map<String, String> {
        val httpHeaders = preferred.filterKeys { !it.equals("TVBox-Format", true) }
        val format = mergeHeaders(fallback, preferred).filterKeys { it.equals("TVBox-Format", true) }
        return mergeHeaders(httpHeaders.ifEmpty { fallback }, format)
    }

    internal fun resultHeaders(response: JSONObject): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        fun put(name: String, value: String) {
            if (value.isBlank()) return
            headers.keys.firstOrNull { it.equals(name, true) }?.let(headers::remove)
            headers[name] = value.trim()
        }
        playHeaders(response).forEach(::put)
        response.keys().asSequence().forEach { key ->
            when {
                key.equals("ua", true) || key.equals("user-agent", true) || key.equals("userAgent", true) -> put("User-Agent", response.optString(key))
                key.equals("referer", true) -> put("Referer", response.optString(key))
                key.equals("cookie", true) -> put("Cookie", response.optString(key))
            }
        }
        put("TVBox-Format", response.optString("format"))
        return headers
    }

    internal fun mergeHeaders(vararg maps: Map<String, String>): Map<String, String> = linkedMapOf<String, String>().apply {
        maps.forEach { map -> map.forEach { (name, value) ->
            keys.firstOrNull { it.equals(name, true) }?.let(::remove)
            put(name, value)
        } }
    }

    /** 播放地址统一入口：proxy:// 与写死别家本地代理端口都换成本壳代理。 */
    internal fun normalizeUrl(raw: String): String = normalizeUrl(raw, RuntimeBackend)

    private fun normalizeUrl(raw: String, backend: Backend): String {
        var url = raw.trim().removePrefix("video://")
        if (url.startsWith("//")) url = "https:$url"
        // Some plugins hardcode the default port even when another app already owns it.
        val defaultProxy = "http://127.0.0.1:9978/proxy?"
        if (url.startsWith(defaultProxy)) {
            return backend.proxyUrl("proxy://") + url.removePrefix(defaultProxy)
        }
        return backend.proxyUrl(url)
    }

    private fun jsonObject(value: String): JSONObject? = runCatching { JSONObject(value) }.getOrNull()

    private object RuntimeBackend : Backend {
        private val fallbackClient by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }
        private val extensionExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "mobile-play-parser").apply { isDaemon = true } }

        override fun configuration(): Configuration {
            fun com.github.tvbox.osc.bean.ParseBean.snapshot() = Parser(name.orEmpty(), url.orEmpty(), type, ext.orEmpty(), click.orEmpty())
            val api = ApiConfig.get()
            return Configuration(api.parseBeanList.orEmpty().map { it.snapshot() }, api.defaultParse?.snapshot(), api.vipParseFlags.orEmpty().toList())
        }

        override fun proxyUrl(url: String): String = DefaultConfig.checkReplaceProxy(url)

        override suspend fun sniff(url: String, headers: Map<String, String>, timeoutMs: Long, sourceKey: String, click: String): Result =
            sniff(url, headers, timeoutMs, sourceKey, click, allowInteractiveChallenge = true)

        override suspend fun sniff(
            url: String,
            headers: Map<String, String>,
            timeoutMs: Long,
            sourceKey: String,
            click: String,
            allowInteractiveChallenge: Boolean,
            probe: Boolean,
        ): Result {
            val sniffed = MobileWebSniffer.resolve(url, headers, timeoutMs, sourceKey, click, allowInteractiveChallenge, probe)
            return Result(normalizeUrl(sniffed.url, this), sniffed.headers, true)
        }

        override suspend fun json(url: String, headers: Map<String, String>): JSONObject {
            val request = Request.Builder().url(url)
            MobileWebSniffRules.safeHeaders(headers).forEach { (name, value) ->
                if (!name.equals("TVBox-Format", true)) request.header(name, value)
            }
            val response = (OkGoHelper.getDefaultClient() ?: fallbackClient).newCall(request.build()).awaitTextResponse()
            if (!response.isSuccessful) throw IOException("解析器请求失败：HTTP ${response.code}")
            return jsonObject(response.body) ?: throw IOException("解析器没有返回有效 JSON")
        }

        override suspend fun extension(parser: Parser, parsers: List<Parser>, flag: String, url: String): JSONObject? =
            suspendCancellableCoroutine { continuation ->
                val future = extensionExecutor.submit {
                    try {
                        val api = ApiConfig.get()
                        val result = if (parser.type == 2) {
                            val jsonParsers = LinkedHashMap<String, String>()
                            parsers.filter { it.type == 1 }.forEach { jsonParsers[it.name] = it.mixedUrl() }
                            api.jsonExt(parser.url, jsonParsers, url)
                        } else {
                            val allParsers = LinkedHashMap<String, HashMap<String, String>>()
                            parsers.forEach { allParsers[it.name] = hashMapOf("url" to it.url, "type" to it.type.toString(), "ext" to it.ext) }
                            api.jsonExtMix(flag, parser.url, parser.name, allParsers, url)
                        }
                        continuation.resumeWith(kotlin.Result.success(result))
                    } catch (error: Exception) {
                        continuation.resumeWith(kotlin.Result.failure(error))
                    }
                }
                continuation.invokeOnCancellation { future.cancel(true) }
            }
    }
}
