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
import kotlinx.coroutines.awaitAll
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
    const val DEFAULT_MODEL = "glm-4.7-flash"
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

    fun model(): String = Hawk.get<String>(KEY_MODEL, DEFAULT_MODEL)?.ifBlank { DEFAULT_MODEL } ?: DEFAULT_MODEL
    fun saveModel(model: String) {
        Hawk.put(KEY_MODEL, model.trim().ifBlank { DEFAULT_MODEL })
    }

    data class Reply(val text: String, val searchKeyword: String?)

    private const val SYSTEM_PROMPT = """你是影视车壳内的 AI 助手，帮用户聊天和找片。
规则：
1. 用户想找片/看片/搜片（提到片名、类型、演员、想看什么）时，回复 JSON：{"reply":"简短回复","search":"搜索关键词"}，search 只放片名或最核心关键词，不要带"电影/电视剧"等泛词（除非是片名的一部分）。
2. 纯聊天时回复 JSON：{"reply":"你的回复","search":null}
3. 只输出 JSON，不要输出其他内容。reply 用中文，简短自然。"""

    /** 发一轮对话，返回回复与可选搜片关键词。失败抛异常带可读信息。 */
    suspend fun chat(history: List<Pair<String, String>>): Reply = withContext(Dispatchers.IO) {
        val key = apiKey()
        if (key.isBlank()) throw IllegalStateException("AI 未配置 Key，去设置页「AI 助手」填写")
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
        history.takeLast(12).forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val body = JSONObject()
            .put("model", model())
            .put("messages", messages)
            .put("temperature", 0.7)
            .toString()
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        OutputStreamWriter(conn.outputStream).use { it.write(body) }
        val code = conn.responseCode
        val text = runCatching {
            (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (code !in 200..299) {
            val msg = runCatching {
                JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
            throw IllegalStateException("AI 请求失败（$code）${if (msg.isNotEmpty()) "：$msg" else ""}")
        }
        val content = JSONObject(text)
            .optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optString("content").orEmpty()
        parseReply(content)
    }

    private fun parseReply(content: String): Reply {
        val trimmed = content.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: return Reply(content.ifBlank { "（AI 没回复）" }, null)
        val reply = json.optString("reply").ifBlank { content }
        val search = if (json.isNull("search")) null
        else json.optString("search").trim().takeIf { it.isNotEmpty() && it != "null" }
        return Reply(reply, search)
    }

    /**
     * 站源搜片：首页源优先，最多并发搜 8 个可搜索源，单源 15 秒超时，
     * 结果按源顺序聚合去重，最多 30 条。
     */
    suspend fun searchVod(keyword: String): List<VodItem> {
        val beans = runCatching { ApiConfig.get().sourceBeanList.visibleSources() }
            .getOrDefault(emptyList()).filter { it.isSearchable() }
        if (beans.isEmpty()) return emptyList()
        val homeKey = runCatching { ApiConfig.get().homeSourceBean?.key }.getOrNull()
        val targets = beans.sortedByDescending { it.key == homeKey }.take(8)
        val perSource = coroutineScope {
            targets.map { bean ->
                async(Dispatchers.IO) { searchOne(bean.key, keyword) }
            }.awaitAll()
        }
        val seen = HashSet<String>()
        return perSource.flatten().filter { seen.add(it.sourceKey + "|" + it.id) }.take(30)
    }

    private suspend fun searchOne(sourceKey: String, keyword: String): List<VodItem> = try {
        val source = SourceViewModel()
        val xml = withTimeoutOrNull(15_000L) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) {
                    source.detailFallbackSearchResult.awaitNext()
                }
                withContext(Dispatchers.IO) {
                    source.getDetailFallbackSearch(sourceKey, keyword, "ai${System.currentTimeMillis()}")
                }
                result.await()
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
}
