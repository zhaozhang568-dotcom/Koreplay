package com.github.tvbox.osc.mobile.ext.comic.data

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 极简 GET 客户端：只依赖 JDK，不引入新的网络栈，避免和 core 的 OkGo / 界面插件的 Ktor 抢同名依赖。
 * 所有调用都在 IO 线程发起（见 [ComicRepository]）。
 */
internal object ComicHttp {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/121.0.0.0 Mobile Safari/537.36"

    fun get(url: String, header: Map<String, String> = emptyMap(), timeoutMs: Int = 15000): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "*/*")
            header.forEach { (name, value) ->
                if (name.isNotBlank() && value.isNotBlank()) {
                    runCatching { setRequestProperty(name, value) }
                }
            }
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                runCatching { connection.errorStream?.close() }
                throw IllegalStateException("HTTP $code")
            }
            connection.inputStream.use { read(it, connection.contentType) }
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private fun read(input: InputStream, contentType: String?): String {
        val bytes = input.readBytes()
        val declared = contentType
            ?.substringAfter("charset=", "")
            ?.substringBefore(';')
            ?.trim()
            ?.trim('"')
            ?.takeIf { it.isNotEmpty() }
        val charset = declared
            ?.let { name -> runCatching { java.nio.charset.Charset.forName(name) }.getOrNull() }
            ?: Charsets.UTF_8
        return String(bytes, charset)
    }
}
