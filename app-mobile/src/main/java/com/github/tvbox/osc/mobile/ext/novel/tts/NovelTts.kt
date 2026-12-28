package com.github.tvbox.osc.mobile.ext.novel.tts

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.mobile.ext.novel.data.NovelStore
import java.util.Locale

/** 一个可用的语音引擎 */
data class TtsEngine(val pkg: String, val label: String)

/**
 * 小说「听书」：走系统 TextToSpeech（离线引擎，不依赖网络也不需要第三方语音包）。
 *
 * 正文按 200 字左右切块，一块一块念，念完一块自动接着念下一块；
 * 整章念完回调 [onChapterFinished]，阅读页据此自动翻下一章继续念。
 * 暂停 = 停掉当前块，恢复时从当前块开头重念（TTS 本身没有真正的暂停）。
 */
object NovelTts {

    private const val CHUNK_SIZE = 200

    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var engine: TextToSpeech? = null
    private var pending: Pending? = null
    private var chunks: List<String> = emptyList()

    /** 系统是否有可用语音引擎（false 时 UI 要给出提示） */
    var available by mutableStateOf(true)
        private set

    /** 当前是否处于「正在念」状态（含暂停中） */
    var active by mutableStateOf(false)
        private set

    var speaking by mutableStateOf(false)
        private set

    var paused by mutableStateOf(false)
        private set

    // 上次调过的语速记在 NovelStore 里，重进阅读页还是那个速度
    var speed by mutableFloatStateOf(runCatching { NovelStore.ttsSpeed() }.getOrDefault(1.0f))
        private set

    var chunkIndex by mutableIntStateOf(0)
        private set

    var chunkCount by mutableIntStateOf(0)
        private set

    /** 正在念的书名 / 章节名，给 UI 显示 */
    var title by mutableStateOf("")
        private set

    /** 整章念完时回调（在主线程） */
    var onChapterFinished: (() -> Unit)? = null

    private data class Pending(val title: String, val text: String, val startChunk: Int)

    fun ensure(context: Context) {
        if (engine != null) return
        appContext = context.applicationContext
        available = true
        val wanted = runCatching { NovelStore.ttsEngine() }.getOrDefault("")
        var created: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status ->
            if (status != TextToSpeech.SUCCESS) {
                pending = null
                available = false
                active = false
                speaking = false
                return@OnInitListener
            }
            val result = runCatching { created?.setLanguage(Locale.CHINA) }.getOrNull()
            available = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (!available) {
                pending = null
                active = false
                speaking = false
                runCatching { created?.shutdown() }
                return@OnInitListener
            }
            runCatching { created?.setSpeechRate(speed) }
            runCatching { created?.setOnUtteranceProgressListener(listener) }
            engine = created
            pending?.let { p ->
                pending = null
                doSpeak(p.title, p.text, p.startChunk)
            }
        }
        created = runCatching {
            if (wanted.isBlank()) TextToSpeech(context.applicationContext, listener)
            else TextToSpeech(context.applicationContext, listener, wanted)
        }.getOrNull()
        if (created == null) {
            available = false
            active = false
            speaking = false
        }
    }

    /** 当前设备上装了哪些语音引擎（给「听书设置」里的引擎列表用） */
    fun engines(context: Context): List<TtsEngine> = runCatching {
        val manager = context.packageManager
        val intent = android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val list = if (android.os.Build.VERSION.SDK_INT >= 33) {
            manager.queryIntentServices(intent, android.content.pm.PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            manager.queryIntentServices(intent, 0)
        }
        list.orEmpty().mapNotNull { info ->
            val pkg = info.serviceInfo?.packageName ?: return@mapNotNull null
            val label = runCatching { info.loadLabel(manager).toString() }.getOrDefault(pkg)
            TtsEngine(pkg, label.ifBlank { pkg })
        }.distinctBy { it.pkg }
    }.getOrDefault(emptyList())

    /** 换一个语音引擎：销毁旧的，用新包名重建（下一句话开始生效） */
    fun useEngine(context: Context, pkg: String) {
        runCatching { NovelStore.setTtsEngine(pkg) }
        val wasActive = active
        val title = title
        val text = chunks.joinToString("")
        val at = chunkIndex
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        engine = null
        active = false
        speaking = false
        paused = false
        available = true
        ensure(context)
        if (wasActive && text.isNotBlank()) speak(context, title, text, at)
    }

    /** 开始念一章；[startChunk] 用于从上次的位置接着念 */
    fun speak(context: Context, title: String, text: String, startChunk: Int = 0) {
        ensure(context)
        if (!available) return
        if (engine == null) {
            pending = Pending(title, text, startChunk)
            active = true
            paused = false
            speaking = true
            this.title = title
            return
        }
        doSpeak(title, text, startChunk)
    }

    private fun doSpeak(title: String, text: String, startChunk: Int) {
        chunks = split(text)
        chunkCount = chunks.size
        chunkIndex = startChunk.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        this.title = title
        active = true
        paused = false
        if (chunks.isEmpty()) {
            speaking = false
            active = false
            return
        }
        speakChunk()
    }

    private fun speakChunk() {
        val tts = engine ?: return
        if (chunkIndex !in chunks.indices) {
            finishChapter()
            return
        }
        speaking = true
        val params = Bundle()
        // 章节标题也想听一点？不念，保持安静；这里只给语音引擎留扩展位
        tts.speak(chunks[chunkIndex], TextToSpeech.QUEUE_FLUSH, params, "novel_$chunkIndex")
    }

    private fun finishChapter() {
        speaking = false
        paused = false
        active = false
        onChapterFinished?.invoke()
    }

    fun pause() {
        if (!active) return
        runCatching { engine?.stop() }
        paused = true
        speaking = false
    }

    fun resume() {
        if (!active) return
        paused = false
        speakChunk()
    }

    fun toggle() {
        if (!active) return
        if (paused || !speaking) resume() else pause()
    }

    fun nextChunk() {
        if (!active) return
        chunkIndex = (chunkIndex + 1).coerceAtMost((chunks.size - 1).coerceAtLeast(0))
        paused = false
        speakChunk()
    }

    fun previousChunk() {
        if (!active) return
        chunkIndex = (chunkIndex - 1).coerceAtLeast(0)
        paused = false
        speakChunk()
    }

    fun changeSpeed(value: Float) {
        speed = value.coerceIn(0.5f, 2.0f)
        runCatching { NovelStore.setTtsSpeed(speed) }
        runCatching { engine?.setSpeechRate(speed) }
        if (active && !paused) speakChunk()
    }

    fun stop() {
        pending = null
        runCatching { engine?.stop() }
        chunks = emptyList()
        chunkIndex = 0
        chunkCount = 0
        active = false
        speaking = false
        paused = false
    }

    /** 退出阅读页时调：停念并解除整章回调（避免页面销毁后还被翻章） */
    fun detach() {
        onChapterFinished = null
        stop()
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            main.post {
                if (!active || paused) return@post
                chunkIndex += 1
                if (chunkIndex >= chunks.size) finishChapter() else speakChunk()
            }
        }

        @Deprecated("兼容旧系统")
        override fun onError(utteranceId: String?) {
            main.post {
                speaking = false
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            main.post { speaking = false }
        }
    }

    private fun split(text: String): List<String> {
        val cleaned = text.replace(Regex("[ \\t\\u3000]+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var start = 0
        while (start < cleaned.length) {
            var end = minOf(start + CHUNK_SIZE, cleaned.length)
            if (end < cleaned.length) {
                val slice = cleaned.substring(start, end)
                val cut = slice.indexOfLast { it in "。！？；…\n”」』" }
                if (cut > CHUNK_SIZE / 3) end = start + cut + 1
            }
            val piece = cleaned.substring(start, end).trim()
            if (piece.isNotEmpty()) out.add(piece)
            start = end
        }
        return out
    }
}
