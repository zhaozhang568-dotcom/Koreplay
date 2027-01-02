package com.github.tvbox.osc.mobile.ext.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.Executors
import java.util.concurrent.ExecutionException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class DownloadProgress(
    val bytes: Long = 0,
    val fraction: Float? = null,
    val speed: Long = 0,
    val lanes: Int = 1,
    val totalBytes: Long = 0,
) {
    /** Exact total bytes if known, otherwise estimated from bytes/fraction for HLS streams. */
    val effectiveTotalBytes: Long
        get() = when {
            totalBytes > 0L -> maxOf(totalBytes, bytes)
            bytes > 0L && fraction != null && fraction >= 0.03f -> maxOf((bytes / fraction).toLong(), bytes)
            else -> 0L
        }
}
internal data class SavedMedia(val name: String, val bytes: Long)

/** 每个任务独占一个目录和一组可取消的请求。只有完整文件或所有分片都已落盘才返回入口。 */
internal class OfflineTransfer(
    private val directory: File,
    private val headers: Map<String, String>,
    threads: Int = 1,
    private val network: OkHttpClient = client,
    private val progress: (DownloadProgress) -> Unit,
) {
    @Volatile private var cancelled = false
    private val calls = ConcurrentHashMap<Thread, Call>()
    private var lanes = threads.coerceIn(1, 4)
    @Volatile var effectiveLanes = 1
        private set
    @Volatile var playlist: OfflineHls? = null
        private set
    @Volatile var size = -1L
        private set
    @Volatile var finished: SavedMedia? = null
        private set
    @Volatile var previewing = false
    val stopped get() = cancelled
    val folder get() = directory
    private var lastUpdate = 0L
    private lateinit var origin: HttpUrl

    fun cancel() {
        cancelled = true
        calls.values.forEach { it.cancel() }
    }

    fun download(url: String): SavedMedia = try {
        fetch(url).also { finished = it }
    } finally {
        calls.clear()
    }

    private fun fetch(url: String): SavedMedia {
        origin = HttpUrl.parse(url) ?: throw DownloadError("仅支持 HTTP 或 HTTPS 点播地址")
        val format = headers.entries.firstOrNull { it.key.equals("TVBox-Format", true) }?.value.orEmpty().lowercase()
        if (format.contains("dash") || origin.encodedPath().endsWith(".mpd", true)) {
            throw DownloadError("暂不支持 DASH 下载")
        }
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            throw DownloadError("无法创建下载目录，请检查存储权限和可用空间")
        }
        if (!directory.isDirectory) throw DownloadError("下载目录不可用，请检查存储权限")
        val partial = File(directory, "video.part")
        val validator = File(directory, "resume")
        val key = digest(origin.toString())
        val token = validator.takeIf { it.isFile }?.readLines()
            ?.takeIf { it.size == 2 && it[0] == key && partial.length() > 0 }?.last()
        val offset = if (token != null) partial.length() else 0L
        var response = get(origin, offset, token)
        if (offset > 0 && (response.code() == 416 ||
                response.code() == 206 && !validRange(response, offset, token))) {
            response.close()
            response = get(origin)
        }
        var base = response.request().url()
        var lines: List<String> = response.use {
            checkStatus(it)
            val start = if (it.code() == 206) {
                if (offset == 0L || !validRange(it, offset, token)) throw DownloadError("服务器返回了不完整的文件")
                offset
            } else {
                val prefix = prefix(it)
                if (prefix.startsWith("#EXTM3U")) return@use playlist(it)
                if (format == "hls" || format.contains("mpegurl") || format.contains("m3u8") ||
                    base.encodedPath().endsWith(".m3u8", true) || mime(it).contains("mpegurl")) {
                    throw DownloadError("HLS 播放列表无效")
                }
                validateMedia(it, prefix)
                0L
            }
            val remaining = it.body()?.contentLength() ?: -1L
            val identity = validator(it)
            if (lanes > 1 && remaining >= 4L * 1024 * 1024 && identity != null &&
                !it.header("Accept-Ranges").equals("none", true)) {
                val ext = extension(it)
                if (isProxy(origin) || isProxy(base)) lanes = minOf(2, lanes)
                it.close()
                try {
                    return saveRanges(start, start + remaining, identity, key, ext)
                } catch (failure: IOException) {
                    checkActive()
                    // 只保留已按序写入的连续块，降级时通过 If-Range 再核对版本。
                    lanes = 1
                    effectiveLanes = 1
                    backOff(failure)
                    return fetch(url)
                }
            }
            return saveVideo(it, partial, validator, start, key)
        }
        // 在发起下一条请求前先关掉上一条响应，限制嵌套列表深度。
        repeat(4) {
            val variant = OfflineHls.variant(base, lines)
                ?: return saveHls(OfflineHls.media(base, lines))
            get(variant).use {
                checkStatus(it)
                if (it.code() != 200) throw DownloadError("HLS 列表不完整")
                base = it.request().url()
                lines = playlist(it)
            }
        }
        throw DownloadError("HLS 播放列表嵌套过深")
    }

    private fun get(url: HttpUrl, offset: Long = 0, token: String? = null, end: Long? = null): Response {
        var target = url
        repeat(8) {
            val request = Request.Builder().url(target)
            val sameOrigin = target.scheme() == origin.scheme() && target.host() == origin.host() &&
                target.port() == origin.port()
            headers.forEach { (name, value) ->
                val lower = name.lowercase()
                if (lower !in ignoredHeaders && (sameOrigin || lower in publicHeaders) &&
                    name.isNotBlank() && value.isNotBlank()) {
                    request.header(name, value)
                }
            }
            request.header("Accept-Encoding", "identity")
            if (token != null || end != null) request.header("Range", "bytes=$offset-${end ?: ""}")
            if (token != null) request.header("If-Range", token)
            val call = network.newCall(request.build())
            calls[Thread.currentThread()] = call
            checkActive()
            val response = call.execute()
            if (!response.isRedirect) return response
            response.use {
                target = it.header("Location")?.let(target::resolve) ?: throw DownloadError("媒体重定向地址无效")
            }
        }
        throw DownloadError("媒体重定向过多")
    }

    // 取消请求后代理仍可能在回收连接，避免立即重试再次触发限流。
    private fun backOff(error: IOException) {
        val seconds = (error as? DownloadError)?.retrySeconds ?: return
        if (seconds > 30) throw error
        repeat(seconds.coerceAtLeast(1).toInt() * 10) {
            checkActive()
            Thread.sleep(100)
        }
        checkActive()
    }

    private fun checkStatus(response: Response) {
        if (response.code() == 429 || response.code() == 503) {
            val retry = response.header("Retry-After")?.toLongOrNull()
                ?: response.headers().getDate("Retry-After")?.let { (it.time - System.currentTimeMillis() + 999) / 1000 }
            throw DownloadError("服务器忙，请稍后重试", retry ?: 1L)
        }
        if (response.code() != 200 && response.code() != 206) {
            throw DownloadError("下载失败（HTTP ${response.code()}），请重试或换线路")
        }
        if (!response.header("Content-Encoding", "identity").equals("identity", true)) {
            throw DownloadError("不支持该传输编码")
        }
    }

    private fun validator(response: Response): String? =
        response.header("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') }
            ?: response.header("Last-Modified")?.takeIf {
                val modified = response.headers().getDate("Last-Modified") ?: return@takeIf false
                val date = response.headers().getDate("Date") ?: return@takeIf false
                date.time - modified.time >= 60_000L
            }

    private fun validRange(response: Response, offset: Long, token: String?): Boolean {
        val fields = contentRange.matchEntire(response.header("Content-Range").orEmpty())?.groupValues ?: return false
        val total = fields[3].toLongOrNull() ?: return false
        return token != null && token == validator(response) && fields[1].toLongOrNull() == offset &&
            fields[2].toLongOrNull() == total - 1 && total > offset &&
            response.body()?.contentLength() == total - offset
    }

    private fun saveVideo(response: Response, partial: File, info: File, offset: Long, key: String): SavedMedia {
        if (offset == 0L) {
            // 服务器忽略 Range 或资源变更时从头覆盖，绝不把完整响应拼在残片之后。
            FileOutputStream(partial).close()
            info.delete()
            validator(response)?.let { info.writeText("$key\n$it") }
        }
        val length = response.body()?.contentLength() ?: -1
        size = if (length > 0) length + offset else -1L
        val bytes = copy(response, partial, offset > 0) { count ->
            report(offset + count, if (length > 0) (offset + count).toFloat() / (offset + length) else null)
        } + offset
        val ext = extension(response)
        val target = File(directory, "video.$ext")
        publish(partial, target)
        info.delete()
        return SavedMedia(target.name, bytes)
    }

    private fun extension(response: Response): String {
        val suffix = response.request().url().encodedPath().substringAfterLast('.', "").lowercase()
        return suffix.takeIf { it in extensions } ?: when (mime(response)) {
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "audio/mpeg" -> "mp3"
            else -> "mp4"
        }
    }

    private fun isProxy(url: HttpUrl): Boolean {
        val host = url.host().lowercase()
        return host == "localhost" || host == "::1" || host.startsWith("127.") ||
            host.startsWith("192.168.") || host.startsWith("10.") || host == "0.0.0.0" ||
            host.endsWith(".local") || host.matches(Regex("""172\.(1[6-9]|2[0-9]|3[01])\..*""")) ||
            url.encodedPath().contains("/proxy", ignoreCase = true)
    }

    /** Bounded windows limit temporary storage and keep the next playable bytes first. */
    private fun windows(count: Int, width: Int, fetch: (Int) -> Unit, commit: (Int) -> Unit) {
        effectiveLanes = minOf(count, width)
        if (effectiveLanes <= 1) {
            repeat(count) { checkActive(); fetch(it); commit(it) }
            return
        }
        val pool = Executors.newFixedThreadPool(effectiveLanes)
        try {
            // 每写入一个连续块就补一个请求，无需等整批结束。
            val pending = java.util.ArrayDeque<java.util.concurrent.Future<*>>()
            fun submit(index: Int) {
                pending.addLast(pool.submit { checkActive(); fetch(index) })
            }
            repeat(effectiveLanes, ::submit)
            repeat(count) { index ->
                try { pending.removeFirst().get() } catch (e: ExecutionException) {
                    throw (e.cause as? Exception ?: e)
                }
                checkActive()
                commit(index)
                if (index + effectiveLanes < count) submit(index + effectiveLanes)
            }
        } finally {
            pool.shutdownNow()
            calls.filterKeys { it !== Thread.currentThread() }.values.forEach { it.cancel() }
            while (!pool.awaitTermination(1, TimeUnit.SECONDS)) {
                calls.filterKeys { it !== Thread.currentThread() }.values.forEach { it.cancel() }
            }
            calls.keys.removeAll { it !== Thread.currentThread() }
        }
    }

    private fun saveRanges(start: Long, total: Long, identity: String, key: String, ext: String): SavedMedia {
        val temp = File(directory, "video.part")
        val info = File(directory, "resume")
        val block = 2L * 1024 * 1024
        if (directory.usableSpace in 1 until total - start + lanes * block) throw DownloadError("存储空间不足")
        val count = Math.toIntExact((total - start - 1) / block + 1)
        fun part(i: Int) = File(directory, "range${i % lanes}.part")
        fun checked(index: Int): Response {
            val first = start + index * block
            val last = first + minOf(block, total - first) - 1
            val response = get(origin, first, identity, last)
            try {
                checkStatus(response)
                val fields = contentRange.matchEntire(response.header("Content-Range").orEmpty())?.groupValues
                if (response.code() != 206 || validator(response) != identity || fields == null ||
                    fields[1].toLongOrNull() != first || fields[2].toLongOrNull() != last ||
                    fields[3].toLongOrNull() != total || response.body()?.contentLength() != last - first + 1) {
                    throw DownloadError("分段校验失败")
                }
                return response
            } catch (failure: Exception) {
                response.close()
                throw failure
            }
        }
        // 首块兼作探测，避免对忽略 Range 的服务器并发拉取多份完整视频。
        checked(0).use { first ->
            try {
                FileOutputStream(temp, start > 0).use { output ->
                    if (start == 0L) info.writeText("$key\n$identity")
                    size = total
                    windows(count, lanes, { index ->
                        (if (index == 0) first else checked(index)).use { response ->
                            copy(response, part(index), false) {}
                        }
                    }, { index ->
                        part(index).inputStream().use { it.copyTo(output, 64 * 1024) }
                        part(index).delete()
                        report(temp.length(), temp.length().toFloat() / total)
                    })
                }
            } finally {
                repeat(lanes) { part(it).delete() }
            }
        }
        if (temp.length() != total) throw DownloadError("文件长度不符")
        val target = File(directory, "video.$ext")
        publish(temp, target)
        info.delete()
        return SavedMedia(target.name, total)
    }

    private fun saveHls(plan: OfflineHls): SavedMedia {
        val signature = digest(plan.playlist + plan.parts.joinToString("\n") { it.url.toString() + "|" + it.range })
        val marker = File(directory, "segments")
        if (!marker.isFile || marker.readText() != signature) {
            directory.listFiles()?.filter { it.name.matches(Regex("""(?:seg|init)\d+\.(?:ts|mp4|m4s)""")) }
                ?.forEach { if (!it.delete()) throw DownloadError("旧分片清理失败") }
            marker.writeText(signature)
        }
        playlist = plan
        val count = plan.parts.size
        var bytes = 0L
        fun part(index: Int) {
            val piece = plan.parts[index]
            val file = File(directory, piece.file)
            if (file.length() > 0L) return
            val temp = File(directory, piece.file + ".part")
            try {
                val range = piece.range
                get(piece.url, range?.first ?: 0, end = range?.last).use { response ->
                    checkStatus(response)
                    if (range == null) {
                        if (response.code() != 200) throw DownloadError("分片返回的字节范围不完整")
                        validateMedia(response, prefix(response))
                    } else {
                        val fields = contentRange.matchEntire(response.header("Content-Range").orEmpty())?.groupValues
                        if (response.code() != 206 || fields == null || fields[1].toLongOrNull() != range.first ||
                            fields[2].toLongOrNull() != range.last || (fields[3].toLongOrNull() ?: 0) <= range.last ||
                            response.body()?.contentLength() != range.last - range.first + 1) {
                            throw DownloadError("服务器不支持分片所需的字节范围")
                        }
                    }
                    val length = response.body()?.contentLength() ?: -1
                    copy(response, temp, false) { written ->
                        if (effectiveLanes == 1) report(bytes + written,
                            (index + if (length > 0) written.toFloat() / length else 0f) / count)
                    }
                }
                publish(temp, file)
            } finally { temp.delete() }
        }
        fun commit(index: Int) {
            bytes += File(directory, plan.parts[index].file).length()
            report(bytes, (index + 1f) / count)
        }
        val width = if (isProxy(origin) || plan.parts.any { isProxy(it.url) }) minOf(2, lanes) else lanes
        try {
            windows(count, width, ::part, ::commit)
        } catch (e: IOException) {
            checkActive()
            if (width == 1) throw e
            lanes = 1
            effectiveLanes = 1
            backOff(e)
            bytes = 0
            windows(count, 1, ::part, ::commit)
        }
        val temp = File(directory, "chunk.part")
        val entry = File(directory, "index.m3u8")
        temp.writeText(plan.playlist)
        publish(temp, entry)
        return SavedMedia(entry.name, bytes + entry.length())
    }

    private fun playlist(response: Response): List<String> {
        val source = response.body()?.source() ?: throw DownloadError("HLS 列表为空")
        if (source.request(4L * 1024 * 1024 + 1)) throw DownloadError("HLS 播放列表过大")
        return OfflineHls.lines(source.readUtf8())
    }

    private fun prefix(response: Response) = response.peekBody(256).string().trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    private fun mime(response: Response) = response.header("Content-Type").orEmpty().substringBefore(';').lowercase()

    private fun validateMedia(response: Response, prefix: String) {
        val type = mime(response)
        if (type.startsWith("text/") || type.contains("json") || type.contains("xml") ||
            type.contains("dash") || type.startsWith("image/") || type.contains("mpegurl") ||
            prefix.startsWith("#EXTM3U") || prefix.startsWith("<") || prefix.startsWith('{')) {
            throw DownloadError("站源没有返回可下载的媒体文件，请换线路")
        }
    }

    // 只统计实际重叠读取的响应体，避免把配置上限或已缓存的分片显示为并发下载。
    private val reading = AtomicInteger()
    private val peakReaders = AtomicInteger(1)

    private inline fun copy(response: Response, file: File, append: Boolean, update: (Long) -> Unit): Long {
        val active = reading.incrementAndGet()
        try {
            peakReaders.updateAndGet { maxOf(it, active) }
            return copyBody(response, file, append, update)
        } finally {
            reading.decrementAndGet()
        }
    }

    private inline fun copyBody(response: Response, file: File, append: Boolean, update: (Long) -> Unit): Long {
        val body = response.body() ?: throw DownloadError("下载内容为空")
        val expected = body.contentLength()
        if (expected > directory.usableSpace && directory.usableSpace > 0) throw DownloadError("存储空间不足")
        var bytes = 0L
        val input = body.byteStream()
        FileOutputStream(file, append).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                bytes += count
                update(bytes)
            }
        }
        if (bytes == 0L || expected >= 0 && bytes != expected) throw DownloadError("下载内容不完整，请重试")
        return bytes
    }

    private fun publish(temp: File, target: File) {
        checkActive()
        Files.move(temp.toPath(), target.toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun checkActive() {
        if (cancelled) throw InterruptedIOException("下载已停止")
    }

    private var lastBytes = 0L

    private fun report(bytes: Long, fraction: Float?) {
        val now = System.nanoTime()
        if (lastUpdate == 0L || now - lastUpdate >= 350_000_000L) {
            val speed = if (lastUpdate == 0L) 0L else
                ((bytes - lastBytes).coerceAtLeast(0L) * 1e9 / (now - lastUpdate)).toLong()
            lastUpdate = now
            lastBytes = bytes
            progress(
                DownloadProgress(
                    bytes = bytes,
                    fraction = fraction?.coerceIn(0f, 1f),
                    speed = speed,
                    lanes = minOf(effectiveLanes, peakReaders.getAndSet(1)),
                    totalBytes = if (size > 0L) size else 0L,
                ),
            )
        }
    }

    companion object {
        private val client = OkHttpClient.Builder().followRedirects(false)
            .readTimeout(35, TimeUnit.SECONDS).build()
        private val contentRange = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
        private val ignoredHeaders = setOf("tvbox-format", "x-koreplay-preload-key", "host", "range",
            "if-range", "content-length", "connection", "accept-encoding", "transfer-encoding")
        private val publicHeaders = setOf("user-agent", "referer", "origin", "accept", "accept-language")
        private val extensions = setOf("mp4", "mkv", "webm", "mov", "flv", "m4v", "avi", "ts", "mp3", "m4a", "aac", "flac", "ogg", "wav")
        private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
