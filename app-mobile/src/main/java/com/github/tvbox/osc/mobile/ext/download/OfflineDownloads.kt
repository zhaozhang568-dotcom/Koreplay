package com.github.tvbox.osc.mobile.ext.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import com.github.tvbox.osc.mobile.extension.ExtensionSyncService
import android.net.Uri
import android.widget.Toast
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.EpisodeStream
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.push.localVideoItem
import com.github.tvbox.osc.mobile.data.resolveEpisodeStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 状态只在主线程修改，磁盘索引按提交顺序写入。任务不持有详情页或 Activity。 */
internal object OfflineDownloads : ExtensionSyncService.Task {
    override suspend fun run(report: (String, String, Float?) -> Unit) = coroutineScope {
        val updates = launch {
            items.collect { rows ->
                val running = rows?.filter {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.RESOLVING
                }.orEmpty()
                val primary = running.firstOrNull() ?: return@collect
                val remaining = rows.orEmpty().count { it.status.active }
                val title = if (running.size > 1) "${primary.label} 等 ${running.size} 项" else primary.label
                val detail = if (running.size > 1) {
                    "同时下载 ${running.size} 项 · 剩余 $remaining 项"
                } else {
                    "${primary.status.label} · 剩余 $remaining 项"
                }
                report(title, detail, primary.progress.fraction)
            }
        }
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val observer = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                scope.launch { checkNetwork() }
            }
            override fun onLost(network: Network) {
                scope.launch { checkNetwork() }
            }
        }
        try {
            manager?.registerDefaultNetworkCallback(observer)
            drain()
        } finally {
            cellularNotified = false
            updates.cancel()
            runCatching { manager?.unregisterNetworkCallback(observer) }
        }
    }

    override fun stopped(reason: String) = stopQueue(reason)

    private fun wifiAllowed(): Boolean {
        if (!OfflineDownloadPrefs.wifiOnly.value) return true
        val network = app.getSystemService(ConnectivityManager::class.java) ?: return false
        return network.getNetworkCapabilities(network.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private var cellularNotified = false
    fun checkNetwork() {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val caps = manager?.getNetworkCapabilities(manager.activeNetwork)
        val cellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ||
            (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        if (!cellular) cellularNotified = false
        if (wifiAllowed()) {
            if (cellular && !cellularNotified && state.value.orEmpty().any { it.status.active }) {
                Toast.makeText(app, "正在使用移动或计费网络下载，请留意流量", Toast.LENGTH_LONG).show()
                cellularNotified = true
            }
            return
        }
        val active = state.value.orEmpty().filter { it.status.active }
        active.forEach { pause(it.id) }
        if (active.isNotEmpty()) Toast.makeText(app, "仅允许 Wi-Fi 下载，已暂停任务", Toast.LENGTH_SHORT).show()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val indexIO = Dispatchers.IO.limitedParallelism(1)
    private val state = MutableStateFlow<List<DownloadItem>?>(null)
    val items = state.asStateFlow()
    private lateinit var app: Context
    private lateinit var store: OfflineStore
    private val jobs = mutableMapOf<String, Job>()
    private val transfers = mutableMapOf<String, OfflineTransfer>()
    private val mergingIds = mutableSetOf<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var preview: DownloadPreview? = null

    fun preview(item: DownloadItem): VodItem? {
        val worker = transfers[item.id]?.takeIf { item.id !in mergingIds && !it.stopped } ?: return null
        if (worker.size <= 0 && worker.playlist == null) return null
        val server = preview?.takeIf { it.task == item.id && it.isAlive } ?: run {
            preview?.close()
            DownloadPreview(item.id, worker).also { preview = it }
        }
        val url = server.open()
        val name = item.label.replace('$', '＄').replace('#', '＃')
        return VodItem("$name\$$url", name, "", "", 0, "下载预览", "", "push_fallback", "")
    }

    fun onConcurrencyChanged() {
        wake.trySend(Unit)
        if (::app.isInitialized && state.value.orEmpty().any { it.status == DownloadStatus.QUEUED }) {
            start()
        }
    }

    private fun closePreview(id: String) {
        if (preview?.task == id) {
            preview?.close()
            preview = null
        }
    }
    private data class Stream(val url: String, val headers: Map<String, String>, val live: Boolean)
    private val immediate = mutableMapOf<String, Stream>()

    fun load(context: Context) {
        if (::store.isInitialized) return
        app = context.applicationContext
        OfflineDownloadPrefs.load(app)
        store = OfflineStore(File(app.noBackupFilesDir, "offline-v1"))
        scope.launch {
            state.value = withContext(indexIO) { store.load(::mediaDirectory) }
        }
    }

    fun enqueue(batch: List<DownloadItem>, playing: PlayRequest?) {
        enqueue(batch, playing, OfflineDownloadPrefs.storage.value)
    }

    fun enqueue(batch: List<DownloadItem>, playing: PlayRequest?, storage: DownloadStorage) {
        val existing = state.value ?: return
        val keys = existing.mapTo(hashSetOf()) { it.key }
        val added = batch.filter { keys.add(it.key) }.map { it.copy(storage = storage) }
        if (added.isEmpty()) return
        // 立即执行的当前集可以沿用用户手动换解析或交互验证得到的地址。
        // 其余任务及重试都在实际轮到时重新取址，不在队列中保存临时凭据。
        if (playing != null && added.first().id == batch.first().id &&
            existing.count { it.status.active } < OfflineDownloadPrefs.maxConcurrent.value) {
            immediate[added.first().id] = Stream(playing.url, playing.headers.toMap(), playing.isLive)
        }
        state.value = existing + added
        added.forEach(::persist)
        Toast.makeText(app, "已加入 ${added.size} 个下载任务", Toast.LENGTH_SHORT).show()
        start()
    }

    fun resumeAll() {
        val waiting = state.value.orEmpty().filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
        if (waiting.isEmpty()) return
        waiting.forEach { update(it.copy(status = DownloadStatus.QUEUED, error = "")) }
        start()
    }

    fun resume(id: String) {
        val item = find(id) ?: return
        if (item.status != DownloadStatus.PAUSED && item.status != DownloadStatus.FAILED) return
        update(item.copy(status = DownloadStatus.QUEUED, error = ""))
        start()
    }

    fun pause(id: String) {
        val item = find(id) ?: return
        if (!item.status.active) return
        immediate.remove(id)
        update(item.copy(status = DownloadStatus.PAUSED, packing = false))
        closePreview(id)
        transfers[id]?.cancel()
        jobs[id]?.cancel()
        wake.trySend(Unit)
    }

    fun remove(id: String) {
        val item = find(id) ?: return
        closePreview(id)
        val job = jobs[id]
        pause(id)
        state.value = state.value.orEmpty().filterNot { it.id == id }
        scope.launch {
            job?.join()
            val deletedMedia = withContext(indexIO) { deleteMedia(item) }
            val deletedTask = withContext(indexIO) { store.directory(id).deleteRecursively() }
            if (!deletedMedia || !deletedTask) Toast.makeText(app, "部分文件未能删除", Toast.LENGTH_SHORT).show()
        }
    }

    fun removeAll(ids: Collection<String>) {
        ids.distinct().forEach(::remove)
    }

    suspend fun playbackItem(item: DownloadItem): VodItem = withContext(Dispatchers.IO) {
        require(item.status == DownloadStatus.DONE)
        require(item.entry.matches(Regex("""index\.m3u8|video\.[a-z0-9]+""")))
        val entry = File(mediaDirectory(item), item.entry)
        localVideoItem(app, Uri.fromFile(entry), item.label)
    }

    private fun find(id: String) = state.value?.firstOrNull { it.id == id }

    private fun update(value: DownloadItem, save: Boolean = true) {
        val rows = state.value ?: return
        if (rows.none { it.id == value.id }) return
        state.value = rows.map { if (it.id == value.id) value else it }
        if (save) persist(value)
    }

    private fun persist(item: DownloadItem) {
        scope.launch {
            try {
                withContext(indexIO) { store.save(item) }
            } catch (_: Exception) {
                if (find(item.id) != null) Toast.makeText(app, "下载记录无法保存，请检查存储空间", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun start() {
        try {
            checkNetwork()
            wake.trySend(Unit)
            if (state.value.orEmpty().any { it.status.active }) ExtensionSyncService.start(app, this)
        } catch (_: Exception) {
            stopQueue("无法启动下载服务，请检查本体版本或后台运行权限")
        }
    }

    fun stopQueue(reason: String) {
        state.value.orEmpty().filter { it.status.active }.forEach {
            pause(it.id)
            update(it.copy(status = DownloadStatus.FAILED, error = reason, packing = false))
        }
    }

    /** 按并发上限同时调度任务。取消后等旧任务关闭文件，再允许重试写同一目录。 */
    suspend fun drain() = coroutineScope {
        while (true) {
            ensureActive()
            checkNetwork()
            val limit = OfflineDownloadPrefs.maxConcurrent.value.coerceIn(1, 3)
            while (jobs.size < limit) {
                val next = state.value?.firstOrNull { it.status == DownloadStatus.QUEUED && it.id !in jobs } ?: break
                val id = next.id
                val job = launch(start = CoroutineStart.LAZY) { download(next) }
                jobs[id] = job
                job.invokeOnCompletion {
                    scope.launch {
                        if (jobs[id] === job) {
                            mergingIds.remove(id)
                            transfers.remove(id)
                            jobs.remove(id)
                            wake.trySend(Unit)
                        }
                    }
                }
                job.start()
            }
            if (jobs.isEmpty()) break
            wake.receive()
        }
    }

    private suspend fun resolve(item: DownloadItem): Stream {
        immediate.remove(item.id)?.let { return it }
        val key = item.key
        val stream = when (val result = resolveEpisodeStream(
            key.source, key.flag, key.episode, key.quality.ifBlank { null },
            item.qualityIndex, allowInteractiveChallenge = false,
        )) {
            is EpisodeStream.Failure -> throw DownloadError(result.message)
            is EpisodeStream.Reading -> throw DownloadError("请在阅读页面下载章节")
            is EpisodeStream.Redirect -> throw DownloadError("请先打开推送详情，再选择实际剧集")
            is EpisodeStream.Ready -> result
        }
        if (key.quality.isNotBlank() && stream.qualities.getOrNull(stream.qualityIndex)?.name != key.quality) {
            throw DownloadError("该画质已不可用，请重新选集")
        }
        return Stream(stream.resolved.url, stream.resolved.headers, stream.isLive)
    }

    private suspend fun download(item: DownloadItem) {
        val key = item.key
        update(item.copy(status = DownloadStatus.RESOLVING), save = false)
        try {
            if (key.source != "push_fallback" && key.api != RoomDataManger.currentHistoryApi()) {
                throw DownloadError("请切回添加任务时的接口再重试")
            }
            val stream = resolve(item)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (key.source != "push_fallback" && key.api != RoomDataManger.currentHistoryApi()) {
                throw DownloadError("解析期间接口已切换，请切回原接口重试")
            }
            checkNetwork()
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (stream.live) throw DownloadError("不支持下载直播")
            val running = item.copy(status = DownloadStatus.DOWNLOADING)
            update(running, save = false)
            val owner = kotlinx.coroutines.currentCoroutineContext()[Job]
            val worker = OfflineTransfer(mediaDirectory(item), stream.headers, OfflineDownloadPrefs.threads.value) { progress ->
                scope.launch {
                    if (jobs[item.id] !== owner || item.id in mergingIds) return@launch
                    if (!wifiAllowed()) checkNetwork()
                    if (find(item.id)?.status == DownloadStatus.DOWNLOADING) {
                        update(running.copy(progress = progress), save = false)
                    }
                }
            }
            transfers[item.id] = worker
            val original = withContext(Dispatchers.IO) { worker.download(stream.url) }
            val plan = worker.playlist
            val media = if (plan != null && !worker.previewing && OfflineDownloadPrefs.mergeVideo.value) {
                mergingIds.add(item.id)
                update(running.copy(progress = DownloadProgress(original.bytes, 1f, totalBytes = original.bytes), packing = true), save = false)
                withContext(Dispatchers.IO) { OfflineMux.convert(worker.folder, plan, original) }
            } else original
            val completed = item.copy(status = DownloadStatus.DONE, entry = media.name,
                progress = DownloadProgress(media.bytes, 1f, totalBytes = media.bytes))
            update(completed, save = media == original)
            if (item.id in mergingIds && media == original) {
                Toast.makeText(app, "已保存为本地播放清单，可直接离线观看", Toast.LENGTH_SHORT).show()
            }
            if (media != original && plan != null) {
                scope.launch(indexIO) {
                    if (runCatching { store.save(completed) }.isSuccess) {
                        plan.parts.forEach { File(worker.folder, it.file).delete() }
                        File(worker.folder, "segments").delete()
                        File(worker.folder, "index.m3u8").delete()
                    } else withContext(Dispatchers.Main) {
                        Toast.makeText(app, "下载记录无法保存，请检查存储空间", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            closePreview(item.id)
            immediate.remove(item.id)
            val active = find(item.id) ?: return
            if (active.status == DownloadStatus.PAUSED || active.status == DownloadStatus.QUEUED) return
            // 网络和站源异常可能带签名地址，禁止把原始异常写进记录。
            val message = (error as? DownloadError)?.message ?: "下载中断，请检查网络、站源或可用空间后重试"
            update(active.copy(status = DownloadStatus.FAILED, error = message, packing = false))
        }
    }

    private fun mediaDirectory(item: DownloadItem): File = when (item.storage) {
        DownloadStorage.PRIVATE -> store.directory(item.id)
        DownloadStorage.PUBLIC -> OfflineMediaPaths.publicDirectory(item)
    }

    private fun deleteMedia(item: DownloadItem): Boolean {
        val directory = mediaDirectory(item)
        if (!directory.exists()) return true
        if (item.storage == DownloadStorage.PRIVATE) return directory.deleteRecursively()
        // 公共目录只删除本下载器生成的文件，用户手动放入同一任务目录的文件会被保留。
        directory.listFiles().orEmpty().forEach { file ->
            if (isGeneratedMedia(file.name) && !file.delete()) return false
        }
        return directory.listFiles().orEmpty().isEmpty() && directory.delete()
    }

    private fun isGeneratedMedia(name: String): Boolean = name == "index.m3u8" ||
        name.matches(Regex("""(?:range[0-3]|mux-input|mux-output|(?:seg|init)\d+\.(?:ts|mp4|m4s))\.part""")) ||
        name == "video.part" || name == "chunk.part" || name == "resume" || name == "segments" ||
        name.matches(Regex("video\\.[a-z0-9]+")) || name.matches(Regex("(?:seg|init)\\d+\\.(?:ts|m4s|mp4)"))
}
