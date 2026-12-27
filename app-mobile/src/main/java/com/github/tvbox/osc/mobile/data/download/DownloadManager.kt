package com.github.tvbox.osc.mobile.data.download

import android.content.Context
import com.github.tvbox.osc.mobile.data.keepalive.KeepAlive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, DONE, FAILED }

data class DownloadTask(
    val id: String, val title: String, val episodeName: String,
    val url: String, val headers: Map<String, String>,
    val state: DownloadState = DownloadState.QUEUED,
    val downloadedBytes: Long = 0, val totalBytes: Long = 0,
    val segmentsDone: Int = 0, val segmentsTotal: Int = 0,
    val localPath: String = "", val error: String = "", val poster: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** 下载分类（短剧/电影/电视剧/动漫/综艺等），空=未知，只进「全部」。 */
    val category: String = "",
) {
    val progress: Float get() = when {
        state == DownloadState.DONE -> 1f
        segmentsTotal > 0 -> segmentsDone.toFloat() / segmentsTotal
        totalBytes > 0 -> (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        else -> 0f
    }
}

/**
 * 手动下载：只在用户点「下载」时启动，绝不自动下载下一集，
 * 与 NextEpisodePreloader 下一集预缓存完全独立（不同目录/队列，不冲突）。
 * 直链 Range 断点续传；HLS 分片续传 + AES-128 解密 + 本地 m3u8 离线播放。
 * 目录结构：downloads/剧名/集文件（HLS 分片在剧名目录下的隐藏子目录），
 * 同一部剧的各集放同一目录，不再一集一个哈希目录。旧结构自动迁移。
 * 重启后任务停在暂停，等用户手动继续。
 */
object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()
    private val jobs = ConcurrentHashMap<String, Job>()
    // 删除/清空后的文件清理任务：同集立刻重下必须等清理完，否则清理会删掉新文件
    private val pendingCleanup = ConcurrentHashMap<String, Job>()
    private val pendingStarts = ConcurrentHashMap<String, Job>()
    @Volatile private var appContext: Context? = null
    @Volatile private var loaded = false
    private val loadLock = Any()
    private val startLock = Any()

    fun init(context: Context) {
        synchronized(loadLock) {
            if (appContext != null) return
            appContext = context.applicationContext
        }
        scope.launch { ensureLoaded() }
    }

    /** 任务表只加载一次；入队/删除等改表操作先等加载完，避免覆盖旧任务表。 */
    private fun ensureLoaded() {
        if (loaded || appContext == null) return
        synchronized(loadLock) {
            if (loaded) return
            loaded = true
            load()
        }
    }

    private fun root(): File {
        val ctx = appContext ?: error("DownloadManager 未初始化")
        return File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "downloads").apply { mkdirs() }
    }

    private fun sanitize(name: String, fallback: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
            .take(80).ifBlank { fallback }

    /** 同一部剧同一目录：downloads/剧名/ */
    private fun showDir(task: DownloadTask): File =
        File(root(), sanitize(task.title, "未命名")).apply { mkdirs() }

    /** 集文件名（不含扩展名）；同剧同集不同来源时加短 id 防撞名。 */
    private fun episodeBase(task: DownloadTask): String {
        val base = sanitize(task.episodeName, "正片")
        val clash = _tasks.value.any {
            it.id != task.id && sanitize(it.title, "未命名") == sanitize(task.title, "未命名") &&
                sanitize(it.episodeName, "正片") == base
        }
        return if (clash) "$base (${task.id.take(6)})" else base
    }

    private fun segmentDir(task: DownloadTask): File =
        File(showDir(task), ".${episodeBase(task)}.segments").apply { mkdirs() }

    /** 旧结构 downloads/<id>/... 迁移到 downloads/剧名/集文件，返回新 localPath（无迁移返回空）。 */
    private fun migrateLegacy(task: DownloadTask): String {
        val legacy = File(root(), task.id)
        if (!legacy.isDirectory) return ""
        val dir = showDir(task); val base = episodeBase(task)
        var newPath = ""
        legacy.listFiles()?.forEach { f ->
            when {
                f.isFile && f.name.startsWith("video.") -> {
                    val target = File(dir, "$base.${f.name.substringAfterLast('.')}")
                    if (!target.exists() && f.renameTo(target)) newPath = target.absolutePath
                }
                f.isFile && f.name == "index.m3u8" -> {
                    val segDir = segmentDir(task)
                    legacy.listFiles()?.filter { it.isFile && it.name.startsWith("seg_") }
                        ?.forEach { seg -> seg.renameTo(File(segDir, seg.name)) }
                    val target = File(dir, "$base.m3u8")
                    if (!target.exists()) {
                        target.writeText(f.readText().lines().joinToString("\n") { line ->
                            if (line.startsWith("seg_")) ".${base}.segments/$line" else line
                        })
                        f.delete(); newPath = target.absolutePath
                    }
                }
            }
        }
        if (legacy.listFiles().isNullOrEmpty()) legacy.delete()
        return newPath
    }

    private fun deleteTaskFiles(task: DownloadTask?) {
        if (task == null) return
        runCatching { File(root(), task.id).deleteRecursively() }
        runCatching {
            val dir = showDir(task); val base = sanitize(task.episodeName, "正片")
            val suffixed = "$base (${task.id.take(6)})"
            File(dir, ".$suffixed.segments").deleteRecursively()
            val otherUsesBase = _tasks.value.any {
                it.id != task.id && sanitize(it.title, "未命名") == sanitize(task.title, "未命名") &&
                    sanitize(it.episodeName, "正片") == base
            }
            if (!otherUsesBase) File(dir, ".$base.segments").deleteRecursively()
            dir.listFiles()?.filter {
                it.isFile && (it.name.startsWith("$suffixed.") ||
                    (!otherUsesBase && it.name.startsWith("$base.")))
            }?.forEach { it.delete() }
            if (dir.listFiles().isNullOrEmpty()) dir.delete()
        }
    }

    fun totalSizeBytes(): Long = runCatching {
        root().walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0)

    /** 把源给的类型/分类归一到下载页分类；认不出（剧情/爱情等题材）返回空。 */
    fun normalizeCategory(raw: String): String {
        val s = raw.trim()
        return when {
            s.isEmpty() -> ""
            "漫剧" in s -> "漫剧"
            "短剧" in s || "微短" in s -> "短剧"
            "动漫" in s || "动画" in s || "番剧" in s || "国漫" in s || "日漫" in s -> "动漫"
            "综艺" in s || "真人秀" in s -> "综艺"
            "纪录" in s -> "纪录片"
            "电影" in s || "影片" in s || "院线" in s -> "电影"
            "电视剧" in s || "剧集" in s || "连续剧" in s || "国产剧" in s ||
                "港台剧" in s || "韩剧" in s || "日剧" in s || "美剧" in s ||
                "英剧" in s || "泰剧" in s || "网剧" in s || "网络剧" in s -> "电视剧"
            else -> ""
        }
    }

    fun enqueue(context: Context, title: String, episodeName: String, url: String,
                headers: Map<String, String>, poster: String = "", knownSizeBytes: Long = 0,
                category: String = ""): String {
        init(context); ensureLoaded()
        val id = md5("$title|$episodeName|$url")
        val existing = _tasks.value.firstOrNull { it.id == id }
        if (existing != null) {
            update(id) { it.copy(
                poster = it.poster.ifBlank { poster },
                category = it.category.ifBlank { normalizeCategory(category) },
                totalBytes = if (it.totalBytes > 0) it.totalBytes else knownSizeBytes) }
            when (existing.state) {
                DownloadState.PAUSED, DownloadState.FAILED -> resume(id)
                // 已完成但本地文件被删：重置后重下，不假报已开始
                DownloadState.DONE -> if (existing.localPath.isBlank() ||
                    !File(existing.localPath).exists()) {
                    val reset = existing.copy(state = DownloadState.QUEUED, localPath = "",
                        downloadedBytes = 0, segmentsDone = 0, error = "",
                        poster = existing.poster.ifBlank { poster },
                        category = existing.category.ifBlank { normalizeCategory(category) },
                        totalBytes = if (knownSizeBytes > 0) knownSizeBytes else existing.totalBytes)
                    update(id) { reset }; persist(); start(reset)
                }
                else -> Unit
            }
            return id
        }
        val task = DownloadTask(id, title, episodeName, url, headers,
            totalBytes = knownSizeBytes, poster = poster,
            category = normalizeCategory(category))
        _tasks.value = listOf(task) + _tasks.value
        persist(); start(task)
        return id
    }

    fun pause(id: String) {
        ensureLoaded()
        // 不提前摘 jobs：阻塞 IO 取消后还会写一会儿，立刻继续会双写同一文件。
        // start() 会等旧 job 真正结束再起新 job。
        jobs[id]?.cancel()
        update(id) { if (it.state == DownloadState.DONE) it
            else it.copy(state = DownloadState.PAUSED, error = "") }
        scope.launch { persist() }
    }

    fun resume(id: String) {
        ensureLoaded()
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.state == DownloadState.DONE || task.state == DownloadState.DOWNLOADING) return
        start(task.copy(state = DownloadState.QUEUED, error = ""))
    }

    fun delete(id: String) {
        ensureLoaded()
        // 与 start() 的最终起播判定互斥，避免清理登记与重下起播交叉
        synchronized(startLock) {
            val job = jobs[id]; job?.cancel()
            val task = _tasks.value.firstOrNull { it.id == id }
            _tasks.value = _tasks.value.filterNot { it.id == id }
            // 等写线程真停了再删文件；清理期间同集重下由 start() 等这份清理
            val cleanup = scope.launch {
                job?.join(); deleteTaskFiles(task); persist()
                pendingCleanup.remove(id, currentCoroutineContext()[Job])
            }
            pendingCleanup[id] = cleanup
        }
    }

    fun clearFinished() {
        ensureLoaded()
        val done = _tasks.value.filter { it.state == DownloadState.DONE }
        if (done.isEmpty()) return
        synchronized(startLock) {
            _tasks.value = _tasks.value.filterNot { it.state == DownloadState.DONE }
            val cleanup = scope.launch {
                done.forEach { deleteTaskFiles(it) }; persist()
                val self = currentCoroutineContext()[Job]
                done.forEach { pendingCleanup.remove(it.id, self) }
            }
            done.forEach { pendingCleanup[it.id] = cleanup }
        }
    }

    private fun start(task: DownloadTask) = synchronized(startLock) {
        // 先把排队状态写回表：等待期间用户暂停/删除，等待者醒来能据此放弃
        update(task.id) { cur -> task.copy(
            downloadedBytes = maxOf(cur.downloadedBytes, task.downloadedBytes),
            totalBytes = maxOf(cur.totalBytes, task.totalBytes),
            segmentsDone = maxOf(cur.segmentsDone, task.segmentsDone),
            segmentsTotal = maxOf(cur.segmentsTotal, task.segmentsTotal),
            poster = cur.poster.ifBlank { task.poster },
            category = cur.category.ifBlank { task.category },
            localPath = cur.localPath.ifBlank { task.localPath }) }
        val blockers = listOfNotNull(jobs[task.id]?.takeIf { it.isActive },
            pendingCleanup[task.id]?.takeIf { it.isActive })
        if (blockers.isNotEmpty()) {
            if (pendingStarts[task.id]?.isActive == true) return
            pendingStarts[task.id] = scope.launch {
                blockers.forEach { it.join() }
                // 等待期间又删了一次：新清理也要等完，别让它删新文件
                while (true) {
                    val cleanup = pendingCleanup[task.id]?.takeIf { it.isActive } ?: break
                    cleanup.join()
                }
                // 最终判定与起播登记同锁，删除/重下不能插进中间
                // currentCoroutineContext() 是挂起函数，不能在 synchronized 临界区内调用，先在锁外取
                val self = currentCoroutineContext()[Job]
                synchronized(startLock) {
                    if (self != null) pendingStarts.remove(task.id, self)
                    val cur = _tasks.value.firstOrNull { it.id == task.id }
                    if (cur != null && cur.state == DownloadState.QUEUED) startInternal(cur)
                }
            }
            return
        }
        startInternal(_tasks.value.firstOrNull { it.id == task.id } ?: task)
    }

    private fun startInternal(task: DownloadTask) {
        appContext?.let { KeepAlive.acquire(it, KeepAlive.Reason.DOWNLOAD) }
        jobs[task.id] = scope.launch {
            try {
                update(task.id) { it.copy(state = DownloadState.DOWNLOADING, error = "") }
                migrateLegacy(task)
                val dir = showDir(task)
                val isHls = task.url.substringBefore('?').endsWith(".m3u8", true)
                val local = if (isHls) downloadHls(task, dir) else downloadFile(task, dir)
                val localFile = File(local)
                val size = if (local.endsWith(".m3u8", true))
                    localFile.length() + segmentDir(task).walkTopDown()
                        .filter { it.isFile }.sumOf { it.length() }
                else localFile.length()
                update(task.id) {
                    it.copy(state = DownloadState.DONE, localPath = local, downloadedBytes = size,
                        totalBytes = if (it.totalBytes > 0) it.totalBytes else size,
                        segmentsDone = if (it.segmentsTotal > 0) it.segmentsTotal else it.segmentsDone)
                }
            } catch (e: CancellationException) {
            } catch (e: Exception) {
                update(task.id) { it.copy(state = DownloadState.FAILED, error = e.message ?: "下载失败") }
            } finally {
                // 只摘自己：旧 job 收尾不能把新 job 的登记摘掉
                jobs.remove(task.id, currentCoroutineContext()[Job]); persist()
                if (jobs.values.none { it.isActive })
                    appContext?.let { KeepAlive.release(it, KeepAlive.Reason.DOWNLOAD) }
            }
        }
    }

    private fun downloadFile(task: DownloadTask, dir: File, restarted: Boolean = false): String {
        // 扩展名只看最后一段路径，无扩展名（如 /video）不能把域名拼成假扩展名
        val lastSegment = task.url.substringBefore('?').substringAfterLast('/')
        val rawExt = if ('.' in lastSegment) lastSegment.substringAfterLast('.').lowercase() else ""
        val ext = rawExt.takeIf { it in setOf("mp4", "mkv", "mov", "avi", "webm", "flv",
            "ts", "m4v", "mpg", "mpeg", "3gp", "rmvb", "wmv") } ?: "mp4"
        val file = File(dir, "${episodeBase(task)}.$ext")
        var downloaded = if (file.exists()) file.length() else 0L
        val conn = open(task.url, task.headers)
        if (downloaded > 0) conn.setRequestProperty("Range", "bytes=$downloaded-")
        conn.connect()
        if (conn.responseCode == 416) return file.absolutePath
        check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
        val ctype = conn.contentType.orEmpty().lowercase()
        if (ctype.contains("mpegurl") || ctype.contains("m3u8")) {
            conn.disconnect(); return downloadHls(task, dir)
        }
        var resumed = conn.responseCode == 206
        if (resumed && downloaded > 0) {
            // 206 也要核对续传起点，起点对不上硬拼会把文件拼坏：截断重下一次
            val startAt = conn.getHeaderField("Content-Range")
                ?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull()
            if (startAt != null && startAt != downloaded) {
                conn.disconnect()
                if (restarted) error("服务器续传位置不符")
                runCatching { file.writeBytes(ByteArray(0)) }
                update(task.id) { it.copy(downloadedBytes = 0) }
                return downloadFile(task, dir, restarted = true)
            }
        }
        if (!resumed) downloaded = 0
        val total = conn.contentLengthLong.let { if (it > 0) it + downloaded else 0L }
        // 服务器没给总长时保留下载前探到的大小，提示不丢总大小
        update(task.id) { it.copy(
            totalBytes = if (total > 0) total else it.totalBytes,
            downloadedBytes = downloaded) }
        val sniff = java.io.BufferedInputStream(conn.inputStream, 8192)
        sniff.mark(8192)
        val head = ByteArray(7); val hn = sniff.read(head)
        if (hn >= 7 && String(head, Charsets.UTF_8) == "#EXTM3U") {
            conn.disconnect(); return downloadHls(task, dir)
        }
        sniff.reset()
        sniff.use { input ->
            java.io.FileOutputStream(file, resumed).use { out ->
                val buf = ByteArray(64 * 1024); var last = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); downloaded += n
                    if (downloaded - last > 512 * 1024) {
                        last = downloaded; val d = downloaded
                        update(task.id) { it.copy(downloadedBytes = d) }
                    }
                }
            }
        }
        return file.absolutePath
    }

    private fun downloadHls(task: DownloadTask, dir: File): String {
        var playlistUrl = task.url
        var text = fetchText(playlistUrl, task.headers)
        if (text.contains("#EXT-X-STREAM-INF")) {
            var bestUrl: String? = null; var bestBw = -1L
            val lines = text.lines()
            for (i in lines.indices) if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0
                val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (next != null && bw >= bestBw) { bestBw = bw; bestUrl = resolve(playlistUrl, next.trim()) }
            }
            playlistUrl = bestUrl ?: error("HLS 无可用清晰度")
            text = fetchText(playlistUrl, task.headers)
        }
        // 每片记自己当时的密钥：密钥轮换/METHOD=NONE 时不能拿最后一把钥匙解全部
        val segments = mutableListOf<Triple<String, String?, ByteArray?>>()
        var keyUrl: String? = null; var keyIv: ByteArray? = null; var mediaSeq = 0L
        // fMP4 初始化段（EXT-X-MAP）也要下到本地并改写 URI，否则离线播不了
        val maps = mutableListOf<Triple<String, String, String?>>()
        val outLines = mutableListOf<String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0; outLines += line
                }
                line.startsWith("#EXT-X-KEY:") -> when {
                    line.contains("METHOD=NONE") -> { keyUrl = null; keyIv = null }
                    line.contains("METHOD=AES-128") -> {
                        keyUrl = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                            ?.let { resolve(playlistUrl, it) }
                            ?: error("HLS 密钥地址缺失")
                        keyIv = Regex("IV=0[xX]([0-9a-fA-F]+)").find(line)
                            ?.groupValues?.get(1)?.let { hexToBytes(it) }
                    }
                    else -> error("HLS 加密方式不支持下载")
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    if (uri == null) outLines += line else {
                        val ext = uri.substringBefore('?').substringAfterLast('/')
                            .substringAfterLast('.', "mp4").filter { it.isLetterOrDigit() }
                            .take(5).ifBlank { "mp4" }
                        val localName = "init_${maps.size}.$ext"
                        val range = Regex("BYTERANGE=\"([0-9]+)(?:@([0-9]+))?\"").find(line)?.let {
                            val len = it.groupValues[1].toLong()
                            val off = it.groupValues[2].toLongOrNull() ?: 0L
                            "bytes=$off-${off + len - 1}"
                        }
                        maps += Triple(resolve(playlistUrl, uri), localName, range)
                        outLines += line
                            .replace(Regex("URI=\"[^\"]+\""),
                                "URI=\".${episodeBase(task)}.segments/$localName\"")
                            .replace(Regex(",?BYTERANGE=\"[^\"]+\""), "")
                    }
                }
                line.startsWith("#EXT-X-ENDLIST") || line.isEmpty() -> Unit
                line.startsWith("#") -> outLines += line
                else -> {
                    outLines += ".${episodeBase(task)}.segments/seg_${segments.size}.ts"
                    segments += Triple(resolve(playlistUrl, line), keyUrl, keyIv)
                }
            }
        }
        check(segments.isNotEmpty()) { "HLS 无分片" }
        val keyCache = HashMap<String, ByteArray>()
        var doneBytes = 0L
        update(task.id) { it.copy(segmentsTotal = segments.size) }
        val segDir = segmentDir(task)
        maps.forEach { (mapUrl, localName, range) ->
            val mapFile = File(segDir, localName)
            if (!mapFile.exists() || mapFile.length() == 0L) {
                val tmp = File(segDir, "$localName.tmp")
                tmp.writeBytes(fetchBytes(mapUrl, task.headers, range))
                if (!tmp.renameTo(mapFile)) { tmp.copyTo(mapFile, overwrite = true); tmp.delete() }
            }
            doneBytes += mapFile.length()
        }
        segments.forEachIndexed { idx, (segUrl, segKeyUrl, segKeyIv) ->
            val segFile = File(segDir, "seg_$idx.ts")
            if (!segFile.exists() || segFile.length() == 0L) {
                var bytes = fetchBytes(segUrl, task.headers)
                val key = segKeyUrl?.let { url ->
                    keyCache.getOrPut(url) { fetchBytes(url, task.headers) }
                }
                if (key != null) {
                    val iv = segKeyIv ?: ByteArray(16).also { b ->
                        var seq = mediaSeq + idx
                        for (i in 15 downTo 0) { b[i] = (seq and 0xff).toByte(); seq = seq shr 8 }
                    }
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.copyOf(16), "AES"), IvParameterSpec(iv.copyOf(16)))
                    bytes = cipher.doFinal(bytes)
                }
                val tmp = File(segDir, "seg_$idx.tmp"); tmp.writeBytes(bytes)
                if (!tmp.renameTo(segFile)) { tmp.copyTo(segFile, overwrite = true); tmp.delete() }
            }
            doneBytes += segFile.length(); val d = doneBytes
            update(task.id) { it.copy(segmentsDone = idx + 1, downloadedBytes = d,
                // HLS 总大小按已下分片均值估算，下载中能显示 已下/约总大小
                totalBytes = if (idx + 1 >= 3) d * segments.size / (idx + 1) else it.totalBytes) }
        }
        outLines += "#EXT-X-ENDLIST"
        val local = File(dir, "${episodeBase(task)}.m3u8")
        local.writeText(outLines.joinToString("\n"))
        return local.absolutePath
    }

    private fun open(url: String, headers: Map<String, String>, timeoutMs: Int = 0): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = if (timeoutMs > 0) timeoutMs else 15_000
        conn.readTimeout = if (timeoutMs > 0) timeoutMs else 30_000
        conn.instanceFollowRedirects = true
        headers.forEach { (k, v) -> runCatching { conn.setRequestProperty(k, v) } }
        if (headers.keys.none { it.equals("User-Agent", true) })
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
        return conn
    }

    private fun fetchBytes(url: String, headers: Map<String, String>,
                           range: String? = null): ByteArray {
        val conn = open(url, headers)
        if (range != null) conn.setRequestProperty("Range", range)
        conn.connect()
        check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
        return conn.inputStream.use { it.readBytes() }
    }

    private fun fetchText(url: String, headers: Map<String, String>) = String(fetchBytes(url, headers), Charsets.UTF_8)
    private fun resolve(base: String, ref: String) =
        if (ref.startsWith("http")) ref else URL(URL(base), ref).toString()
    private fun hexToBytes(hex: String): ByteArray {
        val h = hex.padStart(32, '0').takeLast(32)
        return ByteArray(16) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
    private fun md5(s: String) =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    @Synchronized private fun update(id: String, f: (DownloadTask) -> DownloadTask) {
        _tasks.value = _tasks.value.map { if (it.id == id) f(it) else it }
    }


    /** 大小格式化，下载确认/下载中/下载页共用。 */
    fun formatBytes(bytes: Long): String = when {
        bytes >= 1_073_741_824 -> "%.2f GB".format(bytes / 1073741824.0)
        bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1048576.0)
        bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes > 0 -> "$bytes B"
        else -> "未知"
    }

    /**
     * 下载前探大小：返回 (字节数, 是否估算)。直链 HEAD/Range 取准确值；
     * HLS 用码率×时长或抽样分片均值估算。探不到返回 0，不拦下载。
     */
    suspend fun probeSize(url: String, headers: Map<String, String>): Pair<Long, Boolean> =
        withContext(Dispatchers.IO) {
            runCatching { probeSizeBlocking(url, headers) }.getOrDefault(0L to false)
        }

    private fun probeSizeBlocking(url: String, headers: Map<String, String>): Pair<Long, Boolean> {
        val isHlsUrl = url.substringBefore('?').endsWith(".m3u8", true)
        if (!isHlsUrl) {
            val (size, ctype) = headSize(url, headers)
            if (!ctype.contains("mpegurl") && !ctype.contains("m3u8")) return size to false
        }
        // HLS：拉播放列表估算
        var playlistUrl = url
        var text = fetchText(playlistUrl, headers)
        if (!text.contains("#EXTM3U")) return headSize(url, headers).first to false
        if (text.contains("#EXT-X-STREAM-INF")) {
            var bestUrl: String? = null; var bestBw = -1L
            val lines = text.lines()
            for (i in lines.indices) if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0
                val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (next != null && bw >= bestBw) { bestBw = bw; bestUrl = resolve(playlistUrl, next.trim()) }
            }
            playlistUrl = bestUrl ?: return 0L to true
            text = fetchText(playlistUrl, headers)
            val duration = Regex("#EXTINF:([0-9.]+)").findAll(text)
                .sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }
            if (bestBw > 0 && duration > 0) return (bestBw * duration / 8).toLong() to true
        }
        val segments = text.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { resolve(playlistUrl, it) }
        if (segments.isEmpty()) return 0L to true
        // 抽样最多 5 片取均值估算总大小，避免逐片 HEAD 太慢
        val sampleIdx = (0 until minOf(5, segments.size)).map { it * segments.size / minOf(5, segments.size) }
            .distinct()
        val sizes = sampleIdx.mapNotNull { headSize(segments[it], headers).first.takeIf { s -> s > 0 } }
        if (sizes.isEmpty()) return 0L to true
        return (sizes.average() * segments.size).toLong() to true
    }

    /** HEAD 取大小，失败改 Range 探 1 字节读 Content-Range 总长。返回 (大小, content-type)。 */
    private fun headSize(url: String, headers: Map<String, String>): Pair<Long, String> {
        runCatching {
            val conn = open(url, headers, 8_000)
            conn.requestMethod = "HEAD"; conn.connect()
            val size = conn.contentLengthLong
            val ctype = conn.contentType.orEmpty().lowercase()
            conn.disconnect()
            if (size > 0 || ctype.contains("mpegurl") || ctype.contains("m3u8")) return size.coerceAtLeast(0) to ctype
        }
        return runCatching {
            val conn = open(url, headers, 8_000)
            conn.setRequestProperty("Range", "bytes=0-0"); conn.connect()
            val ctype = conn.contentType.orEmpty().lowercase()
            val total = conn.getHeaderField("Content-Range")?.substringAfterLast('/')
                ?.toLongOrNull() ?: conn.contentLengthLong
            conn.disconnect()
            total.coerceAtLeast(0) to ctype
        }.getOrDefault(0L to "")
    }

    @Synchronized private fun persist() {
        runCatching {
            val arr = JSONArray()
            _tasks.value.forEach { t ->
                arr.put(JSONObject().apply {
                    put("id", t.id); put("title", t.title); put("episodeName", t.episodeName)
                    put("url", t.url); put("headers", JSONObject(t.headers))
                    put("state", if (t.state == DownloadState.DOWNLOADING || t.state == DownloadState.QUEUED)
                        DownloadState.PAUSED.name else t.state.name)
                    put("downloadedBytes", t.downloadedBytes); put("totalBytes", t.totalBytes)
                    put("segmentsDone", t.segmentsDone); put("segmentsTotal", t.segmentsTotal)
                    put("localPath", t.localPath); put("error", t.error); put("createdAt", t.createdAt)
                    put("poster", t.poster); put("category", t.category)
                })
            }
            File(root(), "tasks.json").writeText(arr.toString())
        }
    }

    private fun load() {
        runCatching {
            val file = File(root(), "tasks.json"); if (!file.exists()) return
            val arr = JSONArray(file.readText()); val list = mutableListOf<DownloadTask>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val headers = mutableMapOf<String, String>()
                o.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.optString(k) } }
                list += DownloadTask(
                    id = o.optString("id"), title = o.optString("title"),
                    episodeName = o.optString("episodeName"),
                    url = o.optString("url"), headers = headers,
                    state = runCatching { DownloadState.valueOf(o.optString("state")) }
                        .getOrDefault(DownloadState.PAUSED),
                    downloadedBytes = o.optLong("downloadedBytes"),
                    totalBytes = o.optLong("totalBytes"),
                    segmentsDone = o.optInt("segmentsDone"),
                    segmentsTotal = o.optInt("segmentsTotal"),
                    localPath = o.optString("localPath"), error = o.optString("error"),
                    poster = o.optString("poster"), createdAt = o.optLong("createdAt"),
                    category = o.optString("category"),
                )
            }
            _tasks.value = list
            _tasks.value = list.map {
                val moved = runCatching { migrateLegacy(it) }.getOrDefault("")
                val t = if (moved.isNotBlank()) it.copy(localPath = moved) else it
                if (t.state == DownloadState.DOWNLOADING || t.state == DownloadState.QUEUED)
                    t.copy(state = DownloadState.PAUSED) else t
            }
            persist()
        }
    }
}
