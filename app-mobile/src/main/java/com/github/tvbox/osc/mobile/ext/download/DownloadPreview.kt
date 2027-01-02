package com.github.tvbox.osc.mobile.ext.download

import fi.iki.elonen.NanoHTTPD
import java.io.*
import java.util.UUID
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Loopback only. Never forward a URL from the caller or serve an arbitrary path. */
internal class DownloadPreview(val task: String, private val transfer: OfflineTransfer) :
    NanoHTTPD("127.0.0.1", 0) {
    private val prefix = "/offline-${UUID.randomUUID()}/"
    @Volatile private var lastAccess = SystemClock.elapsedRealtime()
    @Volatile private var closed = false
    private val handler = Handler(Looper.getMainLooper())
    private val expire = object : Runnable {
        override fun run() {
            if (closed) return
            if (SystemClock.elapsedRealtime() - lastAccess > 300_000) close()
            else handler.postDelayed(this, 60_000)
        }
    }

    fun open(): String {
        val name = if (transfer.playlist != null) "index.m3u8" else "video.mp4"
        if (!isAlive) {
            check(!closed)
            start(5000, true)
            transfer.previewing = true
            handler.postDelayed(expire, 60_000)
        }
        lastAccess = SystemClock.elapsedRealtime()
        return "http://127.0.0.1:$listeningPort$prefix$name"
    }

    fun close() {
        if (closed) return
        closed = true
        handler.removeCallbacks(expire)
        kotlin.concurrent.thread(isDaemon = true) { stop() }
    }

    override fun serve(session: IHTTPSession): Response {
        fun fail(status: Response.Status) = newFixedLengthResponse(status, MIME_PLAINTEXT, "")
        if (closed || transfer.stopped || !session.uri.startsWith(prefix) ||
            session.method !in listOf(Method.GET, Method.HEAD)) return fail(Response.Status.NOT_FOUND)
        lastAccess = SystemClock.elapsedRealtime()
        val name = session.uri.removePrefix(prefix)
        val hls = transfer.playlist
        if (name == "index.m3u8" && hls != null) {
            return newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", hls.playlist)
        }
        val direct = hls == null && name == "video.mp4"
        if (!direct && hls?.parts?.none { it.file == name } != false) return fail(Response.Status.NOT_FOUND)
        fun current() = File(transfer.folder, if (direct) transfer.finished?.name ?: "video.part" else name)
        val deadline = lastAccess + 20_000
        while (!current().isFile && !closed && !transfer.stopped && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(80)
        }
        val file = current()
        if (!file.isFile) return fail(Response.Status.NOT_FOUND)
        val total = if (direct) transfer.size else file.length()
        val range = session.headers["range"]
        val match = range?.let { Regex("bytes=([0-9]+)-([0-9]*)").matchEntire(it) }
        val start = match?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val end = minOf(total - 1, match?.groupValues?.get(2)?.toLongOrNull() ?: (total - 1))
        if (range != null && match == null || start > end || start < 0) return fail(Response.Status.RANGE_NOT_SATISFIABLE)
        val stream = object : InputStream() {
            private val data = RandomAccessFile(file, "r").apply { seek(start) }
            private var pos = start
            override fun read(): Int {
                val b = ByteArray(1)
                return if (read(b, 0, 1) == 1) b[0].toInt() and 255 else -1
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pos > end) return -1
                val timeout = SystemClock.elapsedRealtime() + 20_000
                while (!closed && !transfer.stopped && SystemClock.elapsedRealtime() < timeout) {
                    val n = data.read(buffer, offset, minOf(length.toLong(), end - pos + 1).toInt())
                    if (n >= 0) {
                        pos += n
                        lastAccess = SystemClock.elapsedRealtime()
                        return n
                    }
                    if (!direct || transfer.finished != null) break
                    Thread.sleep(60)
                }
                return -1
            }
            override fun close() = data.close()
        }
        return newFixedLengthResponse(if (range == null) Response.Status.OK else Response.Status.PARTIAL_CONTENT,
            if (name.endsWith(".ts")) "video/mp2t" else "video/mp4", stream, end - start + 1).apply {
            addHeader("Accept-Ranges", "bytes")
            if (range != null) addHeader("Content-Range", "bytes $start-$end/$total")
        }
    }
}
