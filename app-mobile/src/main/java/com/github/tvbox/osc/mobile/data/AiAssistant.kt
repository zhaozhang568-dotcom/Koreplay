package com.github.tvbox.osc.mobile.data

import android.util.Base64
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.BuildConfig
import com.github.tvbox.osc.util.ApiLinkCrypto
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * 壳内 AI：智谱 GLM-4.7-Flash（免费，OpenAI 兼容）。
 * Key 编译注入内置（混淆），设置页自填可覆盖（ApiLinkCrypto AES-GCM 加密存储）。
 * 聊天走 chat/completions；搜片意图由模型提取关键词后调站源搜索。
 */
object AiAssistant {
    private const val KEY_API_KEY = "ai_zhipu_api_key"
    private const val KEY_MODEL = "ai_zhipu_model"
    const val DEFAULT_MODEL = "glm-4-flash-250414"
    private const val ENDPOINT = "https://open.bigmodel.cn/api/paas/v4/chat/completions"

    /** 设置页自填的 Key（加密存储），为空则用内置。 */
    fun userKey(): String = ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_API_KEY, "") ?: "")

    /** 编译注入的内置 Key（XOR+Base64 混淆，运行时解码），无明文落包。 */
    private fun builtinKey(): String = runCatching {
        val obf = BuildConfig.ZHIPU_KEY_OBF
        if (obf.isBlank()) return ""
        val mask = "yingshiche-ai-2026".toByteArray(Charsets.UTF_8)
        val xored = Base64.decode(obf, Base64.DEFAULT)
        val raw = ByteArray(xored.size) { i ->
            (xored[i].toInt() xor mask[i % mask.size].toInt() xor (i and 0xFF)).toByte()
        }
        String(raw, Charsets.UTF_8)
    }.getOrDefault("")

    fun hasBuiltinKey(): Boolean = builtinKey().isNotBlank()

    /** 生效 Key：设置自填优先覆盖内置，内部用户免填直接用内置。 */
    fun apiKey(): String = userKey().ifBlank { builtinKey() }
    fun hasKey(): Boolean = apiKey().isNotBlank()
    fun saveKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) Hawk.delete(KEY_API_KEY)
        else Hawk.put(KEY_API_KEY, ApiLinkCrypto.encryptSecret(trimmed))
    }

    fun model(): String = Hawk.get<String>(KEY_MODEL, DEFAULT_MODEL)?.ifBlank { DEFAULT_MODEL }
        ?.takeUnless { it == "glm-4.7-flash" } ?: DEFAULT_MODEL  // 旧默认迁移到更快的 4-flash
    fun saveModel(model: String) {
        Hawk.put(KEY_MODEL, model.trim().ifBlank { DEFAULT_MODEL })
    }

    data class Reply(val text: String, val searchKeyword: String?)

    private const val SYSTEM_PROMPT =
        "你是影视车AI。找片/想看时第一行输出 SEARCH:核心关键词（只放片名或核心词），纯聊天第一行输出 SEARCH:，第二行起用中文简短回复。只输出这两部分。"

    /** 纯片名/找片短句直接搜，跳过模型，最快出结果；需理解意图才返回 null 走 AI。 */
    fun directKeyword(text: String): String? {
        val t = text.trim()
        val m = Regex("^(?:找一下|搜一下|找|搜|想看|我要看|看一下|播放)[:： ]*(.+)$").find(t)
        if (m != null) return m.groupValues[1].trim().takeIf { it.isNotEmpty() }
        if (t.length !in 2..20) return null
        if (t.any { it in "？?！!。，,、；;：" }) return null
        val chatWords = listOf("你好", "谢谢", "什么", "怎么", "为什么", "推荐", "好看", "类似", "有没有", "吗", "呢", "聊聊", "你是谁")
        if (chatWords.any { t.contains(it) }) return null
        return t
    }

    /**
     * 流式对话：第一行 SEARCH:关键词 一到就回调 onKeyword（可并行搜片），
     * 回复正文逐字回调 onDelta。回调均在主线程。
     */
    suspend fun chatStream(
        history: List<Pair<String, String>>,
        onKeyword: (String?) -> Unit = {},
        onDelta: (String) -> Unit = {},
    ): Reply = withContext(Dispatchers.IO) {
        val key = apiKey()
        if (key.isBlank()) throw IllegalStateException("AI 未配置 Key，去设置页「AI 助手」填写")
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
        history.takeLast(6).forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val mdl = model()
        val body = JSONObject()
            .put("model", mdl)
            .put("messages", messages)
            .put("temperature", 0.3)
            .put("max_tokens", 300)
            .put("stream", true)
        if (mdl.contains("4.7") || mdl.contains("5")) {
            body.put("thinking", JSONObject().put("type", "disabled"))
        }
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 60000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val text = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty() }.getOrDefault("")
            val msg = runCatching {
                JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
            throw IllegalStateException("AI 请求失败（$code）${if (msg.isNotEmpty()) "：$msg" else ""}")
        }
        val raw = StringBuilder()
        var keywordSent = false
        var keyword: String? = null
        conn.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]" || data.isEmpty()) continue
                val delta = runCatching {
                    JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.optString("content").orEmpty()
                }.getOrDefault("")
                if (delta.isEmpty()) continue
                raw.append(delta)
                if (!keywordSent) {
                    // 只认已换行结束的 SEARCH 行，半截关键词不触发搜片
                    val kw = extractKeyword(raw.toString(), terminatedOnly = true)
                    if (kw != null) {
                        keywordSent = true
                        keyword = kw
                        withContext(Dispatchers.Main) { onKeyword(kw) }
                    }
                }
                val shown = visibleText(raw.toString())
                if (shown.isNotEmpty()) withContext(Dispatchers.Main) { onDelta(shown) }
            }
        }
        val full = raw.toString()
        val kw = keyword ?: extractKeyword(full)
        if (!keywordSent) withContext(Dispatchers.Main) { onKeyword(kw) }
        val text = visibleText(full, streaming = false)
        if (text.isBlank() && kw != null) return@withContext Reply("为你搜索《$kw》。", kw)
        Reply(text.ifBlank { "好的。" }, kw)
    }


    /**
     * AI 陪看：只给片名/当前集/已播分钟，提示词写死不剧透未播内容、不知道不编造。
     * 非流式，一次返回全文，简单可靠。
     */
    suspend fun companionChat(
        title: String,
        episodeName: String,
        watchedMinutes: Int,
        history: List<Pair<String, String>>,
    ): String = withContext(Dispatchers.IO) {
        val key = apiKey()
        if (key.isBlank()) throw IllegalStateException("AI 未配置 Key，去「AI 助手」页填写")
        val system = "你是影视车AI陪看伙伴，陪用户看《$title》" +
            (if (episodeName.isNotBlank()) "，当前看到 $episodeName" else "") +
            "，本集已播放约 $watchedMinutes 分钟。" +
            "铁律：1.只讲用户已经看到的剧情（当前集已播部分和之前的集数），严禁剧透未播放的内容，包括后面的集数和本集没播到的部分；" +
            "2.用户问到未播内容时，只说「还没看到那儿，我不剧透」，不给任何暗示；" +
            "3.不知道或记不清的剧情、人物就直说不知道，绝不编造；" +
            "4.用中文简短口语回答，像朋友陪看聊天，不要长篇大论。"
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", system))
        history.takeLast(8).forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val mdl = model()
        val body = JSONObject()
            .put("model", mdl)
            .put("messages", messages)
            .put("temperature", 0.5)
            .put("max_tokens", 500)
            .put("stream", false)
        if (mdl.contains("4.7") || mdl.contains("5")) {
            body.put("thinking", JSONObject().put("type", "disabled"))
        }
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 60000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val text = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty() }.getOrDefault("")
            val msg = runCatching {
                JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
            throw IllegalStateException("AI 请求失败（$code）${if (msg.isNotEmpty()) "：$msg" else ""}")
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val content = runCatching {
            JSONObject(text).optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
        }.getOrDefault("")
        content.trim().ifBlank { "我没想好，再问我一次？" }
    }

    data class FixPyResult(val explanation: String, val code: String)

    // AI修py独立配置：不共用陪看/聊天API，服务器/Key/模型单独填、单独存（Key加密）
    private const val KEY_FIXPY_SERVER = "ai_fixpy_server"
    private const val KEY_FIXPY_KEY = "ai_fixpy_api_key"
    private const val KEY_FIXPY_MODEL = "ai_fixpy_model"
    fun fixPyServer(): String = Hawk.get<String>(KEY_FIXPY_SERVER, "") ?: ""
    fun fixPyKey(): String = ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_FIXPY_KEY, "") ?: "")
    fun fixPyModel(): String = Hawk.get<String>(KEY_FIXPY_MODEL, "") ?: ""
    fun saveFixPyConfig(server: String, key: String, model: String) {
        Hawk.put(KEY_FIXPY_SERVER, server.trim())
        Hawk.put(KEY_FIXPY_MODEL, model.trim())
        val k = key.trim()
        if (k.isEmpty()) Hawk.delete(KEY_FIXPY_KEY)
        else Hawk.put(KEY_FIXPY_KEY, ApiLinkCrypto.encryptSecret(k))
    }

    /** AI修py：贴/选.py源码+报错日志，返回修好的完整源码。走单独填的OpenAI兼容服务器。 */
    suspend fun fixPySource(fileName: String, source: String, errorLog: String): FixPyResult =
        withContext(Dispatchers.IO) {
            val server = fixPyServer().ifBlank { ENDPOINT }
            val key = fixPyKey()
            val mdl = fixPyModel().ifBlank { DEFAULT_MODEL }
            if (key.isBlank()) throw IllegalStateException("AI修py未填Key，在机器人页AI修py里单独填服务器/Key/模型")
            if (source.length > 60000) throw IllegalStateException("源码太长（${source.length}字），先删无关部分或分段修")
            val system = "你是TVBox/Koreplay的Python Spider站源修复专家。用户给你.py源码和报错日志，你只修bug、不改站源功能与接口：" +
                "保留类名与homeContent/categoryContent/detailContent/searchContent/playerContent等方法签名、返回结构（vod_id/vod_name/vod_pic/vod_remarks等字段）、" +
                "原有请求头/签名/解析逻辑；修语法、缩进、空值、类型、超时与异常兜底，网络请求加timeout和try/except，取不到数据返回空结构不要抛崩。" +
                "严格按格式输出：第一行===说明===，其后用中文简短列改了什么；然后一行===代码===，其后是修好的完整.py源码（不要省略、不要用...占位、不要加markdown围栏之外的解释）。"
            val user = "文件名：$fileName\n报错日志：\n${errorLog.ifBlank { "（未提供，按源码自查）" }}\n\n源码：\n$source"
            val messages = JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user))
            val body = JSONObject().put("model", mdl).put("messages", messages)
                .put("temperature", 0.1).put("max_tokens", 8000).put("stream", false)
            val conn = URL(server).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 180000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $key")
            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty() }.getOrDefault("")
                val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message").orEmpty() }.getOrDefault("")
                throw IllegalStateException("AI修py请求失败（$code）${if (msg.isNotEmpty()) "：$msg" else ""}，检查单独填的服务器/Key/模型")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val content = runCatching {
                JSONObject(text).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            }.getOrDefault("")
            if (content.isBlank()) throw IllegalStateException("AI修py没返回内容，换模型或稍后再试")
            val codePart = content.substringAfter("===代码===", "").trim()
                .removePrefix("```python").removePrefix("```py").removePrefix("```")
                .removeSuffix("```").trim()
            val explanation = content.substringBefore("===代码===")
                .removePrefix("===说明===").trim()
            if (codePart.isBlank() || !codePart.contains("class ")) {
                throw IllegalStateException("AI返回的不是完整.py源码，请重试或补报错日志")
            }
            FixPyResult(explanation.ifBlank { "已修复。" }, codePart + "\n")
        }

    private fun parseKeywordLine(line: String): String? {
        val t = line.trim()
        if (!t.startsWith("SEARCH:", ignoreCase = true) && !t.startsWith("SEARCH：", ignoreCase = true)) return null
        return t.substring(7).trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
    }

    private fun isSearchLine(line: String): Boolean {
        val t = line.trim()
        return t.startsWith("SEARCH:", ignoreCase = true) || t.startsWith("SEARCH：", ignoreCase = true)
    }

    /** 关键词可能不在第一行（模型先空行/寒暄），前几行里找 SEARCH 行。 */
    private fun extractKeyword(full: String, terminatedOnly: Boolean = false): String? {
        var lines = full.split('\n')
        if (terminatedOnly && !full.endsWith('\n')) lines = lines.dropLast(1)
        return lines.take(4).firstNotNullOfOrNull { parseKeywordLine(it) }
    }

    /**
     * 给用户看的正文：剔除所有 SEARCH: 行（含空关键词），永不泄露协议行。
     * 流式时末尾未完行若可能是 SEARCH 前缀也先扣住，防半截闪现。
     */
    private fun visibleText(full: String, streaming: Boolean = true): String {
        val lines = full.split('\n').toMutableList()
        if (streaming && lines.isNotEmpty() && !full.endsWith('\n')) {
            val last = lines.last().trim()
            if (last.isNotEmpty() && ("SEARCH:".startsWith(last, ignoreCase = true) || isSearchLine(last))) {
                lines.removeAt(lines.lastIndex)
            }
        }
        return lines.filterNot { isSearchLine(it) }.joinToString("\n").trim()
    }

    /**
     * 站源搜片：全部可搜索源（首页源优先），并发上限 8，
     * 结果先到先收，凑满 30 条或 20 秒到就返回，不等慢源。
     */
    suspend fun searchVod(keyword: String): List<VodItem> {
        val beans = runCatching { ApiConfig.get().sourceBeanList.visibleSources() }
            .getOrDefault(emptyList()).filter { it.isSearchable() }
        if (beans.isEmpty()) return emptyList()
        val homeKey = runCatching { ApiConfig.get().homeSourceBean?.key }.getOrNull()
        val targets = beans.sortedByDescending { it.key == homeKey }
        val collected = mutableListOf<VodItem>()
        val seen = HashSet<String>()
        supervisorScope {
            val channel = Channel<List<VodItem>>(Channel.UNLIMITED)
            val semaphore = Semaphore(8)
            val jobs = targets.map { bean ->
                launch(Dispatchers.IO) {
                    semaphore.withPermit {
                        channel.trySend(searchOne(bean.key, keyword))
                    }
                }
            }
            var remaining = jobs.size
            val deadline = System.currentTimeMillis() + 20_000L
            while (remaining > 0 && collected.size < 30) {
                val wait = deadline - System.currentTimeMillis()
                if (wait <= 0) break
                val items = withTimeoutOrNull(wait) { channel.receive() } ?: break
                remaining--
                for (item in items) {
                    if (seen.add(item.sourceKey + "|" + item.id)) collected.add(item)
                }
            }
            jobs.forEach { it.cancel() }
        }
        // 片名含关键词的排前面
        return collected
            .sortedByDescending { it.name.contains(keyword, ignoreCase = true) }
            .take(30)
    }

    private suspend fun searchOne(sourceKey: String, keyword: String): List<VodItem> = try {
        val source = SourceViewModel()
        // awaitNext 的 observeForever 必须在主线程注册（搜索页同款链路在 Main 上跑）；
        // 之前在 IO 线程注册直接抛异常被吞，所有源都空结果。
        val xml = withContext(Dispatchers.Main) {
            withTimeoutOrNull(20_000L) {
                coroutineScope {
                    val result = async(start = CoroutineStart.UNDISPATCHED) {
                        source.detailFallbackSearchResult.awaitNext()
                    }
                    launch(Dispatchers.IO) {
                        source.getDetailFallbackSearch(
                            sourceKey, keyword, "ai${System.nanoTime()}"
                        )
                    }
                    result.await()
                }
            }
        }
        xml?.movie?.videoList.orEmpty()
            .filter { !it.id.isNullOrBlank() }
            .distinctBy { it.id }
            .map { video ->
                VodItem(
                    id = video.id.orEmpty(),
                    name = video.name.orEmpty(),
                    pic = video.pic.orEmpty(),
                    note = video.note.orEmpty(),
                    year = video.year,
                    type = video.type.orEmpty(),
                    area = video.area.orEmpty(),
                    sourceKey = sourceKey,
                    tag = video.tag.orEmpty(),
                    action = video.action,
                )
            }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    // 最新热片内存缓存：5 分钟内重进 AI 页不重复拉首页源
    private var hotCache: List<VodItem> = emptyList()
    private var hotCacheKey: String = ""
    private var hotCacheAt: Long = 0L

    /**
     * 最新热片：拉首页源 homeContent 的推荐（与首页精选同步），
     * 首页源没推荐就依次试后面几个可见源，取到非空为止。
     */
    suspend fun hotVod(force: Boolean = false): List<VodItem> {
        val beans = runCatching { ApiConfig.get().sourceBeanList.visibleSources() }
            .getOrDefault(emptyList())
        if (beans.isEmpty()) return emptyList()
        val homeKey = runCatching { ApiConfig.get().homeSourceBean?.key }.getOrNull()
        if (!force && hotCache.isNotEmpty() && hotCacheKey == homeKey &&
            System.currentTimeMillis() - hotCacheAt < 5 * 60_000L
        ) return hotCache
        val targets = beans.sortedByDescending { it.key == homeKey }.take(4)
        for (bean in targets) {
            val items = runCatching { hotOne(bean.key) }.getOrDefault(emptyList())
            if (items.isNotEmpty()) {
                hotCache = items
                hotCacheKey = homeKey.orEmpty()
                hotCacheAt = System.currentTimeMillis()
                return items
            }
        }
        return hotCache
    }

    private suspend fun hotOne(sourceKey: String): List<VodItem> {
        val source = SourceViewModel()
        // 同 searchOne：awaitNext 观察者必须在主线程注册，先注册再发请求
        val xml = withContext(Dispatchers.Main) {
            withTimeoutOrNull(15_000L) {
                coroutineScope {
                    val result = async(start = CoroutineStart.UNDISPATCHED) {
                        source.sortResult.awaitNext()
                    }
                    launch(Dispatchers.IO) { source.getSort(sourceKey) }
                    result.await()
                }
            }
        } ?: return emptyList()
        if (xml.requestFailed) return emptyList()
        val merged = ArrayList<com.github.tvbox.osc.bean.Movie.Video>()
        xml.videoList?.let(merged::addAll)
        xml.list?.videoList?.let(merged::addAll)
        return merged
            .filter { !it.id.isNullOrBlank() && !it.name.isNullOrBlank() }
            .filter { it.tag != "folder" && it.tag != "cover" }
            .distinctBy { it.id }
            .take(20)
            .map { video ->
                VodItem(
                    id = video.id.orEmpty(),
                    name = video.name.orEmpty(),
                    pic = video.pic.orEmpty(),
                    note = video.note.orEmpty(),
                    year = video.year,
                    type = video.type.orEmpty(),
                    area = video.area.orEmpty(),
                    sourceKey = video.sourceKey.orEmpty().ifEmpty { sourceKey },
                    tag = video.tag.orEmpty(),
                    yearText = video.yearText.orEmpty(),
                    action = video.action,
                )
            }
    }
}
