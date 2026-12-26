package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import androidx.media3.common.C
import com.github.tvbox.osc.player.AudioCapture
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

internal data class AiSpeechConfig(
    val enabled: Boolean,
    val serverUrl: String,
    val apiKey: String,
    val model: String,
    val translation: AiSubtitleConfig,
) {
    val ready: Boolean
        get() = enabled &&
            translation.ready &&
            serverUrl.isNotBlank() &&
            (looksLikeDeepSeekAsr(serverUrl) || model.isNotBlank())
}

internal fun aiSpeechLanguageCode(label: String): String? = when (label.trim()) {
    "简体中文", "繁體中文", "中文" -> "zh"
    "英语" -> "en"
    "日语" -> "ja"
    "韩语" -> "ko"
    "法语" -> "fr"
    "德语" -> "de"
    "西班牙语" -> "es"
    "俄语" -> "ru"
    "葡萄牙语" -> "pt"
    "意大利语" -> "it"
    "阿拉伯语" -> "ar"
    "泰语" -> "th"
    "越南语" -> "vi"
    "印度尼西亚语" -> "id"
    else -> null
}

internal fun looksLikeDeepSeekAsr(serverUrl: String): Boolean {
    val lower = serverUrl.trim().lowercase()
    return lower.contains("deepseek.com") || lower.contains("/tools/asr")
}

internal data class SpeechSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * 第二阶段语音字幕：
 * - 从 ExoPlayer 解码后的 PCM 分块，不修改原音频；
 * - 每 5 秒送一次 OpenAI Whisper 兼容的 /audio/transcriptions；
 * - 识别文本继续走现有的 chat/completions 翻译成目标语言；
 * - 第一版边播边出，字幕会比声音晚几秒。
 */
internal object AiSpeechService {
    private const val TAG = "AiSpeech"
    private const val CHUNK_MS = 5_000
    private const val TARGET_SAMPLE_RATE = 16_000
    private val AUDIO_MEDIA_TYPE: MediaType? = MediaType.parse("audio/wav")
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
    }

    private var session: Session? = null
    @Volatile
    private var logFile: File? = null

    private fun log(message: String) {
        runCatching { android.util.Log.i(TAG, message) }
        val file = logFile ?: return
        runCatching {
            synchronized(this) {
                file.appendText("${System.currentTimeMillis()} $message\n")
            }
        }
    }

    @Synchronized
    fun start(
        context: Context,
        config: AiSpeechConfig,
        onLines: (List<String>) -> Unit,
        onStatus: (String) -> Unit,
    ): Boolean {
        stop()
        if (!config.ready) return false
        logFile = File(context.cacheDir, "ai-speech.log")
        runCatching { logFile?.writeText("") }
        log(
            "start endpoint=${speechEndpoint(config.serverUrl)} " +
                "model=${config.model} deepseek=${looksLikeDeepSeekAsr(config.serverUrl)} " +
                "processors=${AudioCapture.processorCount()}",
        )
        val next = Session(config, onLines, onStatus)
        session = next
        next.start()
        return true
    }

    @Synchronized
    fun stop() {
        session?.stop()
        session = null
    }

    internal fun speechEndpoint(serverUrl: String): String {
        val base = serverUrl.trim().trimEnd('/')
        require(base.isNotBlank()) { "请填写语音识别服务地址" }
        if (looksLikeDeepSeekAsr(base)) {
            return when {
                base.endsWith("/tools/asr") -> base
                base.endsWith("/chat/completions") ->
                    base.removeSuffix("/chat/completions") + "/tools/asr"
                base.endsWith("/v1") -> "$base/tools/asr"
                else -> "$base/v1/tools/asr"
            }
        }
        return when {
            base.endsWith("/audio/transcriptions") -> base
            base.endsWith("/chat/completions") ->
                base.removeSuffix("/chat/completions") + "/audio/transcriptions"
            base.endsWith("/v1") -> "$base/audio/transcriptions"
            else -> "$base/v1/audio/transcriptions"
        }
    }

    internal fun parseResponse(body: String, fallbackDurationMs: Long): List<SpeechSegment> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return emptyList()
        val json = runCatching { JSONObject(trimmed) }.getOrNull()
        if (json == null) {
            if (trimmed.startsWith("<")) return emptyList()
            return listOf(SpeechSegment(0L, fallbackDurationMs, trimmed))
        }
        val segments = json.optJSONArray("segments")
        if (segments != null && segments.length() > 0) {
            val raw = (0 until segments.length()).mapNotNull { index ->
                val item = segments.optJSONObject(index) ?: return@mapNotNull null
                val text = item.optString("text").trim()
                if (text.isBlank()) return@mapNotNull null
                val start = item.optDouble("start", 0.0)
                val end = item.optDouble("end", 0.0)
                Triple(start, end, text)
            }
            if (raw.isNotEmpty()) {
                val maxEnd = raw.maxOf { it.second }
                val timestampsInMs = maxEnd > max(60.0, fallbackDurationMs / 1000.0 * 4)
                return raw.map { (start, end, text) ->
                    val startMs = if (timestampsInMs) start.toLong() else (start * 1000.0).toLong()
                    val endMs = if (timestampsInMs) end.toLong() else (end * 1000.0).toLong()
                    SpeechSegment(startMs, if (endMs > startMs) endMs else startMs, text)
                }
            }
        }
        val text = json.optString("text").trim()
        if (text.isBlank()) return emptyList()
        val durationMs = json.optLong("duration_ms", 0L)
        val duration = json.optDouble("duration", Double.NaN)
        val endMs = when {
            durationMs > 0L -> durationMs
            duration.isFinite() && duration > 0 ->
                if (duration > 3600.0) duration.toLong() else (duration * 1000.0).toLong()
            else -> fallbackDurationMs
        }
        return listOf(SpeechSegment(0L, endMs, text))
    }

    internal suspend fun transcribe(
        config: AiSpeechConfig,
        wav: ByteArray,
    ): List<SpeechSegment> = withContext(Dispatchers.IO) {
        val fileBody = RequestBody.create(AUDIO_MEDIA_TYPE, wav)
        val deepSeek = looksLikeDeepSeekAsr(config.serverUrl)
        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "subtitle-${System.currentTimeMillis()}.wav", fileBody)
        if (!deepSeek) {
            multipartBuilder
                .addFormDataPart("model", config.model)
                .addFormDataPart("response_format", "verbose_json")
            aiSpeechLanguageCode(config.translation.sourceLanguage)?.let { language ->
                multipartBuilder.addFormDataPart("language", language)
            }
        }
        val multipart = multipartBuilder.build()
        val request = Request.Builder()
            .url(speechEndpoint(config.serverUrl))
            .post(multipart)
            .header("Accept", "application/json")
            .apply {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey}")
                }
            }
            .build()
        val body = client.newCall(request).execute().use { response ->
            val responseText = response.body()?.string().orEmpty()
            log("asr HTTP ${response.code()} bytes=${responseText.length}")
            if (!response.isSuccessful) {
                val detail = runCatching {
                    JSONObject(responseText).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().take(240)
                log("asr error ${response.code()}: $detail")
                throw IllegalStateException(
                    "语音识别服务返回 HTTP ${response.code()}" +
                        if (detail.isNotBlank()) "：$detail" else "",
                )
            }
            responseText
        }
        parseResponse(body, CHUNK_MS.toLong())
    }

    private class Session(
        private val config: AiSpeechConfig,
        private val onLines: (List<String>) -> Unit,
        private val onStatus: (String) -> Unit,
    ) : AudioCapture.Listener {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val events = Channel<AudioEvent>(Channel.UNLIMITED)
        private val chunks = Channel<SpeechChunk>(capacity = 3)
        private val generation = AtomicLong(0L)
        private val chunker = PcmChunker(CHUNK_MS)
        private val sawPcm = java.util.concurrent.atomic.AtomicBoolean(false)
        private val sawChunk = java.util.concurrent.atomic.AtomicBoolean(false)
        private val sawNonSilent = java.util.concurrent.atomic.AtomicBoolean(false)

        @Volatile
        private var active = true

        fun start() {
            AudioCapture.setListener(this)
            scope.launch { consumeAudio() }
            scope.launch { consumeChunks() }
            onStatus("语音识别中…")
            scope.launch {
                delay(12_000)
                if (active && !sawNonSilent.get()) {
                    val processors = AudioCapture.processorCount()
                    val pcmBatches = AudioCapture.pcmBatchCount()
                    log(
                        "watchdog sawPcm=${sawPcm.get()} sawChunk=${sawChunk.get()} " +
                            "processors=$processors pcmBatches=$pcmBatches",
                    )
                    onStatus(
                        when {
                            !sawPcm.get() && pcmBatches > 0L -> "音频监听未接通"
                            !sawPcm.get() && processors == 0L -> "播放器未创建音频处理器"
                            !sawPcm.get() -> "播放器音频没有进入处理器"
                            !sawChunk.get() -> "播放器音频格式无法识别"
                            else -> "没有采集到有效音频"
                        },
                    )
                }
            }
        }

        fun stop() {
            active = false
            AudioCapture.clearListener(this)
            scope.cancel()
            events.close()
            chunks.close()
        }

        override fun onPcm(
            data: ByteArray,
            sampleRate: Int,
            channelCount: Int,
            encoding: Int,
            startPositionUs: Long,
            endPositionUs: Long,
        ) {
            if (!active) return
            if (sawPcm.compareAndSet(false, true)) {
                log(
                    "pcm format rate=$sampleRate channels=$channelCount " +
                        "encoding=$encoding bytes=${data.size}",
                )
            }
            events.trySend(
                AudioEvent.Pcm(
                    data = data,
                    sampleRate = sampleRate,
                    channelCount = channelCount,
                    encoding = encoding,
                    startPositionUs = startPositionUs,
                    generation = generation.get(),
                ),
            )
        }

        override fun onDiscontinuity(positionUs: Long) {
            if (!active) return
            log("pcm discontinuity at ${positionUs}us")
            generation.incrementAndGet()
            events.trySend(AudioEvent.Reset)
            onLines(emptyList())
        }

        private suspend fun consumeAudio() {
            for (event in events) {
                when (event) {
                    is AudioEvent.Reset -> chunker.reset()
                    is AudioEvent.Pcm -> {
                        if (event.generation != generation.get()) continue
                        val produced = chunker.accept(
                            data = event.data,
                            sampleRate = event.sampleRate,
                            channelCount = event.channelCount,
                            encoding = event.encoding,
                            startPositionUs = event.startPositionUs,
                            generation = event.generation,
                        )
                        produced.forEach { chunk ->
                            if (chunk.generation == generation.get()) {
                                sawChunk.set(true)
                                if (!chunk.silent) {
                                    val first = sawNonSilent.compareAndSet(false, true)
                                    if (first) onStatus("正在识别语音…")
                                }
                                log(
                                    "chunk bytes=${chunk.pcm16.size} silent=${chunk.silent} " +
                                        "start=${chunk.startPositionUs}us",
                                )
                                chunks.trySend(chunk)
                            }
                        }
                    }
                }
            }
        }

        private suspend fun consumeChunks() {
            var announced = false
            for (chunk in chunks) {
                if (!active || chunk.generation != generation.get() || chunk.silent) continue
                try {
                    val wav = wavFromPcm(chunk.pcm16)
                    log("request endpoint=${speechEndpoint(config.serverUrl)} bytes=${wav.size}")
                    val segments = transcribe(config, wav)
                    log("segments=${segments.size}")
                    if (!active || chunk.generation != generation.get()) continue
                    val texts = segments.map { it.text.trim() }.filter { it.isNotBlank() }
                    if (texts.isEmpty()) continue
                    val translated = AiSubtitleService.translateLines(config.translation, texts)
                    log("translated=${translated.size}")
                    if (!active || chunk.generation != generation.get()) continue
                    val lines = translated.filter { it.isNotBlank() }
                    if (lines.isEmpty()) continue
                    onLines(lines)
                    if (!announced) {
                        announced = true
                        onStatus("语音字幕已启用")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    log("failed: ${error.javaClass.simpleName}: ${error.message}")
                    if (active && chunk.generation == generation.get()) {
                        onStatus("语音识别失败：${error.message ?: "未知错误"}")
                    }
                }
            }
        }
    }

    private sealed class AudioEvent {
        class Pcm(
            val data: ByteArray,
            val sampleRate: Int,
            val channelCount: Int,
            val encoding: Int,
            val startPositionUs: Long,
            val generation: Long,
        ) : AudioEvent()

        object Reset : AudioEvent()
    }

    internal data class SpeechChunk(
        val pcm16: ByteArray,
        val startPositionUs: Long,
        val generation: Long,
        val silent: Boolean,
    )

    private fun wavFromPcm(pcm: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcm.size)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(TARGET_SAMPLE_RATE)
        header.putInt(TARGET_SAMPLE_RATE * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcm.size)
        return ByteArray(44 + pcm.size).also {
            header.rewind()
            header.get(it, 0, 44)
            pcm.copyInto(it, 44)
        }
    }

    /**
     * Converts arbitrary decoded PCM to a fixed 16 kHz mono 16-bit stream and
     * emits five-second chunks. Completely silent chunks are marked and skipped.
     */
    internal class PcmChunker(private val chunkMs: Int = CHUNK_MS) {
        private var format: Format? = null
        private var buffer = ShortArray(0)
        private var size = 0
        private var chunkStartUs = 0L
        private var hasStart = false

        fun reset() {
            format = null
            buffer = ShortArray(0)
            size = 0
            hasStart = false
        }

        fun accept(
            data: ByteArray,
            sampleRate: Int,
            channelCount: Int,
            encoding: Int,
            startPositionUs: Long,
            generation: Long,
        ): List<SpeechChunk> {
            if (sampleRate <= 0 || channelCount <= 0) return emptyList()
            val nextFormat = Format(sampleRate, channelCount, encoding)
            if (format != nextFormat) {
                format = nextFormat
                size = 0
                hasStart = false
            }
            val mono = decodeMono(data, channelCount, encoding) ?: return emptyList()
            if (mono.isEmpty()) return emptyList()
            if (!hasStart) {
                chunkStartUs = startPositionUs
                hasStart = true
            }
            ensureCapacity(size + mono.size)
            mono.copyInto(buffer, size)
            size += mono.size
            val targetFrames = sampleRate * chunkMs / 1000
            if (targetFrames <= 0) return emptyList()
            val produced = ArrayList<SpeechChunk>()
            while (size >= targetFrames) {
                val part = buffer.copyOfRange(0, targetFrames)
                val target = resample(part, sampleRate)
                val pcm = shortArrayToLeBytes(target)
                produced += SpeechChunk(
                    pcm16 = pcm,
                    startPositionUs = chunkStartUs,
                    generation = generation,
                    silent = isSilent(target),
                )
                val remain = size - targetFrames
                if (remain > 0) System.arraycopy(buffer, targetFrames, buffer, 0, remain)
                size = remain
                chunkStartUs += chunkMs * 1000L
            }
            if (size == 0) {
                // Start the next chunk at the end of the previous full chunk.
                hasStart = true
            }
            return produced
        }

        private fun ensureCapacity(required: Int) {
            if (buffer.size >= required) return
            val next = max(buffer.size * 2, required)
            buffer = buffer.copyOf(next)
        }

        private fun decodeMono(data: ByteArray, channels: Int, encoding: Int): ShortArray? {
            val bytesPerSample = bytesPerSample(encoding) ?: return null
            val frameBytes = bytesPerSample * channels
            if (frameBytes <= 0) return null
            val frames = data.size / frameBytes
            if (frames <= 0) return null
            val order = if (isBigEndian(encoding)) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
            val buffer = ByteBuffer.wrap(data).order(order)
            val result = ShortArray(frames)
            for (frame in 0 until frames) {
                var sum = 0f
                for (channel in 0 until channels) {
                    sum += readSample(buffer, encoding, bytesPerSample)
                }
                val mono = (sum / channels).coerceIn(-1f, 1f)
                result[frame] = (mono * 32767f).toInt().toShort()
            }
            return result
        }

        private fun readSample(buffer: ByteBuffer, encoding: Int, bytesPerSample: Int): Float {
            return when (encoding) {
                C.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 0xFF) - 128) / 128f
                C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                    buffer.short / 32768f
                C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                    val b0 = buffer.get().toInt() and 0xFF
                    val b1 = buffer.get().toInt() and 0xFF
                    val b2 = buffer.get().toInt() and 0xFF
                    val unsigned = if (isBigEndian(encoding)) {
                        (b0 shl 16) or (b1 shl 8) or b2
                    } else {
                        b0 or (b1 shl 8) or (b2 shl 16)
                    }
                    val signed = if (unsigned and 0x800000 != 0) {
                        unsigned or 0xFF000000.toInt()
                    } else {
                        unsigned
                    }
                    signed / 8388608f
                }
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                    buffer.int / 2147483648f
                C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_FLOAT_BIG_ENDIAN ->
                    buffer.float
                else -> {
                    buffer.position(buffer.position() + bytesPerSample)
                    0f
                }
            }
        }

        private fun resample(input: ShortArray, sourceRate: Int): ShortArray {
            if (sourceRate == TARGET_SAMPLE_RATE) return input
            val outputFrames = (input.size.toLong() * TARGET_SAMPLE_RATE / sourceRate).toInt()
            if (outputFrames <= 0) return ShortArray(0)
            val result = ShortArray(outputFrames)
            val step = sourceRate.toDouble() / TARGET_SAMPLE_RATE
            val last = input.lastIndex
            for (index in 0 until outputFrames) {
                val position = index * step
                val base = position.toInt().coerceAtMost(last)
                val next = (base + 1).coerceAtMost(last)
                val fraction = position - base
                val value = input[base] + (input[next] - input[base]) * fraction
                result[index] = value.toInt().toShort()
            }
            return result
        }

        private fun shortArrayToLeBytes(values: ShortArray): ByteArray {
            val buffer = ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            values.forEach { buffer.putShort(it) }
            return buffer.array()
        }

        private fun isSilent(values: ShortArray): Boolean {
            for (value in values) {
                if (abs(value.toInt()) > 96) return false
            }
            return true
        }

        private fun bytesPerSample(encoding: Int): Int? = when (encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
            C.ENCODING_PCM_FLOAT,
            C.ENCODING_PCM_FLOAT_BIG_ENDIAN -> 4
            else -> null
        }

        private fun isBigEndian(encoding: Int): Boolean =
            encoding == C.ENCODING_PCM_16BIT_BIG_ENDIAN ||
                encoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
                encoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN ||
                encoding == C.ENCODING_PCM_FLOAT_BIG_ENDIAN

        private data class Format(
            val sampleRate: Int,
            val channelCount: Int,
            val encoding: Int,
        )
    }
}
