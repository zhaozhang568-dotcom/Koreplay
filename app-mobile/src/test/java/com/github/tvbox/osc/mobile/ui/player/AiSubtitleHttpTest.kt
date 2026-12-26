package com.github.tvbox.osc.mobile.ui.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSubtitleHttpTest {
    @Test
    fun sendsOpenAiCompatibleRequestAndParsesTranslation() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var authorization = ""
        var requestBody = ""
        server.createContext("/v1/chat/completions") { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            requestBody = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            val response = """
                {"choices":[{"message":{"content":"[{\"id\":0,\"text\":\"测试成功\"}]"}}]}
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val port = server.address.port
            val result = AiSubtitleService.testConnection(
                AiSubtitleConfig(
                    enabled = true,
                    targetLanguage = "简体中文",
                    serverUrl = "http://127.0.0.1:$port",
                    apiKey = "test-key",
                    model = "test-model",
                ),
            )
            assertEquals("测试成功", result)
            assertEquals("Bearer test-key", authorization)
            assertTrue(requestBody.contains("\"model\":\"test-model\""))
            assertTrue(requestBody.contains("\"role\":\"system\""))
        } finally {
            server.stop(0)
        }
    }
}
