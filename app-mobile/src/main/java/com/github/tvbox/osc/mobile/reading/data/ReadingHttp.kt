package com.github.tvbox.osc.mobile.reading.data

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 极简 GET 客户端（阅读类扩展共用）：只依赖 JDK，不引入新的网络栈。
 * 所有调用都在 IO 线程发起。
 */
object ReadingHttp {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/121.0.0.0 Mobile Safari/537.36"

    fun get(url: String, header: Map<String, String> = emptyMap(), timeoutMs: Int = 15000): String {
        val connection = open(url, header, timeoutMs)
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

    /** 下载二进制（漫画图片用） */
    fun bytes(url: String, header: Map<String, String> = emptyMap(), timeoutMs: Int = 20000): ByteArray {
        val connection = open(url, header, timeoutMs)
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                runCatching { connection.errorStream?.close() }
                throw IllegalStateException("HTTP $code")
            }
            connection.inputStream.use { it.readBytes() }
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    /** 长音轨直接流式写入临时文件，完整接收后由调用方提交。 */
    fun download(url: String, headers: Map<String, String>, temp: java.io.File) {
        val connection = open(url, headers, 60000)
        try {
            val code = connection.responseCode
            check(code in 200..299) { "HTTP $code" }
            val expected = connection.contentLengthLong
            val size = connection.inputStream.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            check(size > 0 && (expected < 0 || size == expected)) { "音频数据不完整" }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, header: Map<String, String>, timeoutMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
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
