package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import androidx.media3.common.text.Cue
import com.github.tvbox.osc.subtitle.SubtitleLoadSuccessResult
import com.github.tvbox.osc.subtitle.SubtitleLoader
import com.github.tvbox.osc.subtitle.model.Subtitle
import com.github.tvbox.osc.mobile.data.AiAssistant
import com.orhanobut.hawk.Hawk
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class AiSubtitleConfig(
    val enabled: Boolean,
    val targetLanguage: String,
    val serverUrl: String,
    val apiKey: String,
    val model: String,
    val sourceLanguage: String = "自动识别",
) {
    val ready: Boolean
        get() = enabled &&
            targetLanguage.isNotBlank() &&
            serverUrl.isNotBlank() &&
            model.isNotBlank()
}

/** 设置页和播放器共用的 AI 字幕配置。 */
internal object AiSubtitlePrefs {
    private const val KEY_ENABLED = "ai_subtitle_enabled"
    private const val KEY_TARGET = "ai_subtitle_target"
    private const val KEY_SERVER = "ai_subtitle_server"
    private const val KEY_API_KEY = "ai_subtitle_api_key"
    private const val KEY_MODEL = "ai_subtitle_model"
    private const val KEY_ASR_ENABLED = "ai_subtitle_asr_enabled"
    private const val KEY_ASR_SERVER = "ai_subtitle_asr_server"
    private const val KEY_ASR_API_KEY = "ai_subtitle_asr_api_key"
    private const val KEY_ASR_MODEL = "ai_subtitle_asr_model"
    private const val KEY_SOURCE_LANGUAGE = "ai_subtitle_source_language"

    var enabled: Boolean
        get() = Hawk.get(KEY_ENABLED, false)
        set(value) {
            Hawk.put(KEY_ENABLED, value)
        }

    var targetLanguage: String
        get() = Hawk.get(KEY_TARGET, "简体中文")
        set(value) {
            Hawk.put(KEY_TARGET, value)
        }

    var serverUrl: String
        get() = Hawk.get(KEY_SERVER, "")
        set(value) {
            Hawk.put(KEY_SERVER, value)
        }

    var apiKey: String
        get() = Hawk.get(KEY_API_KEY, "")
        set(value) {
            Hawk.put(KEY_API_KEY, value)
        }

    var model: String
        get() = Hawk.get(KEY_MODEL, "gpt-4o-mini")
        set(value) {
            Hawk.put(KEY_MODEL, value)
        }

    var sourceLanguage: String
        get() = Hawk.get(KEY_SOURCE_LANGUAGE, "自动识别")
        set(value) {
            Hawk.put(KEY_SOURCE_LANGUAGE, value)
        }

    var asrEnabled: Boolean
        get() = Hawk.get(KEY_ASR_ENABLED, false)
        set(value) {
            Hawk.put(KEY_ASR_ENABLED, value)
        }

    var asrServerUrl: String
        get() = Hawk.get(KEY_ASR_SERVER, "")
        set(value) {
            Hawk.put(KEY_ASR_SERVER, value)
        }

    var asrApiKey: String
        get() = Hawk.get(KEY_ASR_API_KEY, "")
        set(value) {
            Hawk.put(KEY_ASR_API_KEY, value)
        }

    var asrModel: String
        get() = Hawk.get(KEY_ASR_MODEL, "whisper-1")
        set(value) {
            Hawk.put(KEY_ASR_MODEL, value)
        }

    fun config(): AiSubtitleConfig {
        // 与陪看机器人共用同一个智谱 API：服务器/Key/模型留空时自动用智谱，不用另外填 Key。
        // 填了自己的服务器则用自己的；模型留空或仍是旧默认 gpt-4o-mini 时用智谱模型名。
        val server = serverUrl.trim()
        val useZhipu = server.isBlank()
        return AiSubtitleConfig(
            enabled = enabled,
            targetLanguage = targetLanguage.trim(),
            serverUrl = if (useZhipu) "https://open.bigmodel.cn/api/paas/v4" else server,
            apiKey = apiKey.trim().ifBlank { AiAssistant.apiKey() },
            model = model.trim().takeUnless { it.isBlank() || (useZhipu && it == "gpt-4o-mini") }
                ?: AiAssistant.model(),
            sourceLanguage = sourceLanguage.trim(),
        )
    }

    fun speech(): AiSpeechConfig {
        val translation = config()
        return AiSpeechConfig(
            enabled = asrEnabled,
            serverUrl = asrServerUrl.trim().ifBlank { translation.serverUrl },
            apiKey = asrApiKey.trim().ifBlank { translation.apiKey },
            model = asrModel.trim().ifBlank { "whisper-1" },
            translation = translation,
        )
    }
}

internal fun aiSubtitleSummary(): String {
    val config = AiSubtitlePrefs.config()
    return when {
        !config.enabled -> "已关闭"
        !config.ready -> "已开启 · 未配置"
        else -> "已开启 · " +
            (config.sourceLanguage.takeIf { it.isNotBlank() && it != "自动识别" }
                ?.let { "$it → " }
                ?: "") +
            config.targetLanguage +
            (if (AiSubtitlePrefs.asrEnabled) " · 语音" else "")
    }
}

/**
 * 第一版 AI 字幕：
 * - 外挂字幕先整体翻译成 SRT，再交给现有字幕渲染器；
 * - 内挂文本字幕按当前字幕句实时翻译；
 * - 不处理 PGS 等图片字幕。
 */
internal object AiSubtitleService {
    private val JSON_MEDIA_TYPE: MediaType? = MediaType.parse("application/json; charset=utf-8")
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }
    private val tagPattern = Regex("""<[^>]+>|\{[^}]*\}""")
    private val brPattern = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val cueCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > 512
        },
    )

    suspend fun translatedSubtitleFile(
        context: Context,
        subtitleUrl: String,
        config: AiSubtitleConfig,
    ): File = withContext(Dispatchers.IO) {
        require(config.ready) { "AI 字幕还没有配置完整" }
        val file = cacheFile(context, subtitleUrl, config)
        if (file.isFile && file.length() > 0) return@withContext file
        val result = loadSubtitle(subtitleUrl)
        val timedText = result.timedTextObject
            ?: throw IllegalStateException("字幕解析失败")
        val captions = timedText.captions?.values?.toList().orEmpty()
        if (captions.isEmpty()) throw IllegalStateException("字幕没有文本内容")
        val texts = captions.map(::plainSubtitleText)
        val translated = translateTexts(config, texts)
        captions.forEachIndexed { index, caption ->
            val value = translated.getOrNull(index).orEmpty()
            if (value.isNotBlank()) caption.content = value
        }
        val srt = timedText.toSRT()?.joinToString("\n")
            ?: throw IllegalStateException("字幕格式无法写出")
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeText(srt, Charsets.UTF_8)
        if (!temporary.renameTo(file)) {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }
        file
    }

    suspend fun translateCues(
        cues: List<Cue>,
        config: AiSubtitleConfig,
    ): List<Cue> {
        val texts = cues.map { it.text?.toString().orEmpty() }
        val translated = translateCueTexts(config, texts)
        return cues.mapIndexed { index, cue ->
            val value = translated.getOrNull(index).orEmpty()
            if (cue.bitmap != null || value.isBlank()) {
                cue
            } else {
                cue.buildUpon().setText(value).build()
            }
        }
    }

    suspend fun testConnection(config: AiSubtitleConfig): String {
        require(config.ready) { "请先填写服务器、模型和目标语言" }
        return translateTexts(config, listOf("Hello, this is a subtitle test."))
            .firstOrNull()
            .orEmpty()
            .ifBlank { throw IllegalStateException("服务器没有返回译文") }
    }

    suspend fun translateLines(
        config: AiSubtitleConfig,
        texts: List<String>,
    ): List<String> = translateTexts(config, texts)

    fun clearCache(context: Context) {
        cueCache.clear()
        val directory = cacheDirectory(context)
        if (directory.exists()) directory.deleteRecursively()
    }

    internal fun normalizedEndpoint(serverUrl: String): String {
        val base = serverUrl.trim().trimEnd('/')
        require(base.isNotBlank()) { "请填写 AI 服务地址" }
        return when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
    }

    internal fun parseTranslations(content: String, expected: Int): List<String> {
        if (expected <= 0) return emptyList()
        val cleaned = content.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOfFirst { it == '[' || it == '{' }
        val end = maxOf(cleaned.lastIndexOf(']'), cleaned.lastIndexOf('}'))
        val jsonText = if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
        val value = runCatching { JSONTokener(jsonText).nextValue() }.getOrNull()
        val array = when (value) {
            is JSONArray -> value
            is JSONObject -> value.optJSONArray("translations")
                ?: value.optJSONArray("items")
                ?: value.optJSONArray("data")
            else -> null
        }
        if (array == null) {
            if (expected == 1) return listOf(cleaned)
            throw IllegalStateException("AI 返回格式异常，期望 JSON 数组")
        }
        val result = MutableList(expected) { "" }
        var nextIndex = 0
        for (index in 0 until array.length()) {
            when (val item = array.opt(index)) {
                is JSONObject -> {
                    val id = item.optInt("id", nextIndex)
                    val text = item.optString("text")
                        .ifBlank { item.optString("translation") }
                        .ifBlank { item.optString("translated") }
                        .trim()
                    if (id in 0 until expected) result[id] = text
                    nextIndex++
                }
                is String -> {
                    if (nextIndex < expected) result[nextIndex] = item.trim()
                    nextIndex++
                }
            }
        }
        if (result.all { it.isBlank() } && expected == 1) return listOf(cleaned)
        return result
    }

    internal fun plainSubtitleText(subtitle: Subtitle): String {
        val raw = subtitle.content.ifBlank {
            subtitle.lines?.joinToString("\n") { it.content }.orEmpty()
        }
        return raw
            .replace(brPattern, "\n")
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .replace(tagPattern, "")
            .trim()
    }

    private suspend fun translateTexts(
        config: AiSubtitleConfig,
        texts: List<String>,
    ): List<String> = withContext(Dispatchers.IO) {
        val nonBlank = texts.mapIndexedNotNull { index, text ->
            if (text.isBlank()) null else index to text
        }
        if (nonBlank.isEmpty()) return@withContext texts
        val translated = ArrayList<String>(nonBlank.size)
        var start = 0
        while (start < nonBlank.size) {
            var end = start
            var chars = 0
            while (end < nonBlank.size) {
                val text = nonBlank[end].second
                if (end > start && (end - start >= 40 || chars + text.length > 3500)) break
                chars += text.length
                end++
            }
            val chunk = nonBlank.subList(start, end)
            val values = translateOnce(config, chunk.map { it.second })
            values.forEachIndexed { index, value ->
                translated += value.ifBlank { chunk[index].second }
            }
            start = end
        }
        val result = texts.toMutableList()
        nonBlank.forEachIndexed { index, entry ->
            val value = translated.getOrNull(index).orEmpty()
            if (value.isNotBlank()) result[entry.first] = value
        }
        result
    }

    private suspend fun translateCueTexts(
        config: AiSubtitleConfig,
        texts: List<String>,
    ): List<String> {
        val result = texts.toMutableList()
        val missingIndices = ArrayList<Int>()
        val missingTexts = ArrayList<String>()
        texts.forEachIndexed { index, text ->
            if (text.isBlank()) return@forEachIndexed
            val key = cacheKey(config, text)
            val cached = cueCache[key]
            if (cached != null) {
                result[index] = cached
            } else {
                missingIndices += index
                missingTexts += text
            }
        }
        if (missingTexts.isEmpty()) return result
        val translated = translateTexts(config, missingTexts)
        missingIndices.forEachIndexed { position, index ->
            val value = translated.getOrNull(position).orEmpty()
            if (value.isNotBlank()) {
                result[index] = value
                cueCache[cacheKey(config, texts[index])] = value
            }
        }
        return result
    }

    private suspend fun translateOnce(
        config: AiSubtitleConfig,
        texts: List<String>,
    ): List<String> {
        val items = JSONArray()
        texts.forEachIndexed { index, text ->
            items.put(JSONObject().put("id", index).put("text", text))
        }
        val system = buildString {
            append("你是影视字幕翻译器。把用户给出的 JSON 数组中每条 text 翻译成")
            append(config.targetLanguage)
            append("。要求：保留 id；不合并、不拆分、不遗漏；保留换行和语气；不添加解释；")
            if (config.sourceLanguage.isNotBlank() && config.sourceLanguage != "自动识别") {
                append("源语言是")
                append(config.sourceLanguage)
                append("；")
            }
            append("只返回 JSON 数组，格式为 [{\"id\":0,\"text\":\"译文\"}]。")
        }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", items.toString()))
        val body = JSONObject()
            .put("model", config.model)
            .put("messages", messages)
            .put("temperature", 0.2)
            .put("stream", false)
        val request = Request.Builder()
            .url(normalizedEndpoint(config.serverUrl))
            .post(RequestBody.create(JSON_MEDIA_TYPE, body.toString()))
            .header("Accept", "application/json")
            .apply {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey}")
                }
            }
            .build()
        val content = client.newCall(request).execute().use { response ->
            val responseText = response.body()?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    JSONObject(responseText).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().take(240)
                throw IllegalStateException(
                    "AI 服务返回 HTTP ${response.code()}" +
                        if (detail.isNotBlank()) "：$detail" else "",
                )
            }
            val json = runCatching { JSONObject(responseText) }.getOrNull()
                ?: throw IllegalStateException("AI 返回内容不是 JSON")
            val choices = json.optJSONArray("choices")
            choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                ?: choices?.optJSONObject(0)?.optString("text")
                ?: throw IllegalStateException("AI 返回中没有 choices[0].message.content")
        }
        return parseTranslations(content, texts.size)
    }

    private suspend fun loadSubtitle(path: String): SubtitleLoadSuccessResult =
        suspendCancellableCoroutine { continuation ->
            SubtitleLoader.loadSubtitle(path, object : SubtitleLoader.Callback {
                override fun onSuccess(result: SubtitleLoadSuccessResult?) {
                    if (!continuation.isActive) return
                    if (result == null) {
                        continuation.resumeWithException(IllegalStateException("字幕下载或解析失败"))
                    } else {
                        continuation.resume(result)
                    }
                }

                override fun onError(exception: Exception?) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            exception ?: IllegalStateException("字幕下载或解析失败"),
                        )
                    }
                }
            })
        }

    private fun cacheDirectory(context: Context): File =
        File(context.cacheDir, "ai-subtitle")

    private fun cacheFile(
        context: Context,
        subtitleUrl: String,
        config: AiSubtitleConfig,
    ): File {
        val key = sha256(
            listOf(
                subtitleUrl,
                config.targetLanguage,
                config.serverUrl,
                config.model,
            ).joinToString("\n"),
        )
        return File(cacheDirectory(context), "$key.srt")
    }

    private fun cacheKey(config: AiSubtitleConfig, text: String): String =
        sha256(
            listOf(
                config.targetLanguage,
                config.serverUrl,
                config.model,
                text,
            ).joinToString("\n"),
        )

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
