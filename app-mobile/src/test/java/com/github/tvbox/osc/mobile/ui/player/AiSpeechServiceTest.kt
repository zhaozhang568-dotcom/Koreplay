package com.github.tvbox.osc.mobile.ui.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSpeechServiceTest {
    @Test
    fun normalizesWhisperEndpoints() {
        assertEquals(
            "https://api.openai.com/v1/audio/transcriptions",
            AiSpeechService.speechEndpoint("https://api.openai.com/v1"),
        )
        assertEquals(
            "https://api.openai.com/v1/audio/transcriptions",
            AiSpeechService.speechEndpoint("https://api.openai.com/v1/audio/transcriptions"),
        )
        assertEquals(
            "https://api.openai.com/v1/audio/transcriptions",
            AiSpeechService.speechEndpoint("https://api.openai.com/v1/chat/completions"),
        )
    }

    @Test
    fun normalizesDeepSeekAsrEndpoint() {
        assertEquals(
            "https://api.deepseek.com/v1/tools/asr",
            AiSpeechService.speechEndpoint("https://api.deepseek.com/v1"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/tools/asr",
            AiSpeechService.speechEndpoint("https://api.deepseek.com/v1/tools/asr"),
        )
    }

    @Test
    fun parsesVerboseWhisperSegments() {
        val segments = AiSpeechService.parseResponse(
            """
            {
              "text": "hello world",
              "segments": [
                {"start": 0.25, "end": 1.1, "text": "hello"},
                {"start": 1.2, "end": 2.0, "text": "world"}
              ]
            }
            """.trimIndent(),
            5_000,
        )
        assertEquals(2, segments.size)
        assertEquals(250L, segments[0].startMs)
        assertEquals(1100L, segments[0].endMs)
        assertEquals("world", segments[1].text)
    }

    @Test
    fun parsesPlainTextAndDurationFallback() {
        val segments = AiSpeechService.parseResponse(
            """{"text":"只有识别文本","duration":2.5}""",
            5_000,
        )
        assertEquals(1, segments.size)
        assertEquals(2_500L, segments[0].endMs)
        assertEquals("只有识别文本", segments[0].text)

        val plain = AiSpeechService.parseResponse("纯文本识别结果", 5_000)
        assertEquals("纯文本识别结果", plain.single().text)

        val deepSeek = AiSpeechService.parseResponse(
            """{"request_id":"r","text":"语音字幕","duration_ms":3200}""",
            5_000,
        )
        assertEquals(3_200L, deepSeek.single().endMs)
        assertEquals("语音字幕", deepSeek.single().text)
    }

    @Test
    fun chunksAndResamplesStereo48kToMono16k() {
        val chunker = AiSpeechService.PcmChunker(1_000)
        val frames = 48_000
        val bytes = ByteArray(frames * 2 * 2)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until frames) {
            val sample = (kotlin.math.sin(frame * 2.0 * Math.PI * 440.0 / 48_000.0) * 20_000).toInt().toShort()
            buffer.putShort(sample)
            buffer.putShort(sample)
        }
        val chunks = chunker.accept(
            data = bytes,
            sampleRate = 48_000,
            channelCount = 2,
            encoding = 2,
            startPositionUs = 1_000_000L,
            generation = 7L,
        )
        assertEquals(1, chunks.size)
        assertEquals(7L, chunks.single().generation)
        assertEquals(1_000_000L, chunks.single().startPositionUs)
        assertEquals(16_000 * 2, chunks.single().pcm16.size)
        assertTrue(!chunks.single().silent)
    }

    @Test
    fun sendsMultipartWhisperRequest() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var authorization = ""
        var body = ""
        server.createContext("/v1/audio/transcriptions") { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            body = String(exchange.requestBody.readBytes(), StandardCharsets.ISO_8859_1)
            val response = """
                {"text":"hello","segments":[{"start":0,"end":1,"text":"hello"}]}
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val port = server.address.port
            val config = AiSpeechConfig(
                enabled = true,
                serverUrl = "http://127.0.0.1:$port/v1",
                apiKey = "asr-key",
                model = "whisper-1",
                translation = AiSubtitleConfig(
                    enabled = true,
                    sourceLanguage = "日语",
                    targetLanguage = "简体中文",
                    serverUrl = "http://127.0.0.1:$port/v1",
                    apiKey = "asr-key",
                    model = "chat-model",
                ),
            )
            val result = AiSpeechService.transcribe(config, ByteArray(3200) { 1 })
            assertEquals("hello", result.single().text)
            assertEquals("Bearer asr-key", authorization)
            assertTrue(body.contains("name=\"model\""))
            assertTrue(body.contains("whisper-1"))
            assertTrue(body.contains("verbose_json"))
            assertTrue(body.contains("name=\"language\""))
            assertTrue(body.contains("\r\nja\r\n"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun sendsDeepSeekAsrRequestWithoutWhisperFields() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var body = ""
        server.createContext("/v1/tools/asr") { exchange ->
            body = String(exchange.requestBody.readBytes(), StandardCharsets.ISO_8859_1)
            val response = """{"text":"DeepSeek 识别成功","duration_ms":2000}"""
                .toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val port = server.address.port
            val config = AiSpeechConfig(
                enabled = true,
                serverUrl = "http://127.0.0.1:$port/v1/tools/asr",
                apiKey = "deepseek-key",
                model = "whisper-1",
                translation = AiSubtitleConfig(
                    enabled = true,
                    targetLanguage = "简体中文",
                    serverUrl = "http://127.0.0.1:$port/v1",
                    apiKey = "deepseek-key",
                    model = "deepseek-chat",
                ),
            )
            val result = AiSpeechService.transcribe(config, ByteArray(3200) { 1 })
            assertEquals("DeepSeek 识别成功", result.single().text)
            assertEquals(2_000L, result.single().endMs)
            assertTrue(body.contains("name=\"file\""))
            assertTrue(!body.contains("name=\"model\""))
            assertTrue(!body.contains("verbose_json"))
        } finally {
            server.stop(0)
        }
    }
}
