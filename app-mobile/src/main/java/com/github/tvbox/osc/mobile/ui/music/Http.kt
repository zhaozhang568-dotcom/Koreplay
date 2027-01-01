package com.github.tvbox.osc.mobile.ui.music

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

internal data class HttpResult(
    val status: Int,
    val headers: Map<String, String>,
    val body: ByteArray,
    /** 原始 Set-Cookie 列表（登录流程要逐条收，拼一起会把过期时间里的逗号弄混） */
    val setCookies: List<String> = emptyList(),
) {
    val text: String get() = String(body, Charsets.UTF_8)
}

internal object Http {
    const val UA = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        timeoutMs: Int = 15000,
        followRedirects: Boolean = true,
    ): HttpResult {
        var current = url
        var m = method.uppercase()
        var payload = body
        repeat(6) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.requestMethod = m
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept-Encoding", "gzip")
            for ((k, v) in headers) {
                if (!k.equals("host", true) && !k.equals("content-length", true)) {
                    conn.setRequestProperty(k, v)
                }
            }
            if (payload != null && m != "GET" && m != "HEAD") {
                conn.doOutput = true
                conn.outputStream.use { it.write(payload) }
            }
            val status = conn.responseCode
            if (followRedirects && status in 301..308 && status != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (!loc.isNullOrBlank()) {
                    current = URL(URL(current), loc).toString()
                    if (status == 303 || ((status == 301 || status == 302) && m == "POST")) {
                        m = "GET"; payload = null
                    }
                    return@repeat
                }
            }
            val stream = try {
                if (status >= 400) conn.errorStream else conn.inputStream
            } catch (e: Exception) {
                conn.errorStream
            }
            val bytes = if (stream == null) ByteArray(0) else {
                val raw = if (conn.contentEncoding?.contains("gzip", true) == true) {
                    GZIPInputStream(stream)
                } else stream
                raw.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > 32 * 1024 * 1024) break
                    }
                    out.toByteArray()
                }
            }
            val hdrs = mutableMapOf<String, String>()
            var setCookies: List<String> = emptyList()
            for ((k, v) in conn.headerFields) {
                if (k != null && v != null) {
                    hdrs[k.lowercase()] = v.joinToString(", ")
                    if (k.equals("Set-Cookie", true)) setCookies = v
                }
            }
            conn.disconnect()
            return HttpResult(status, hdrs, bytes, setCookies)
        }
        throw IllegalStateException("重定向过多")
    }

    fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 15000): HttpResult =
        request(url, "GET", headers, null, timeoutMs)

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
