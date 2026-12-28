package com.github.tvbox.osc.mobile.reading.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.mobile.extension.MobileExtensions
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** 下载的东西属于哪个模块 */
enum class DownloadKind(val key: String, val label: String) {
    Novel("novel", "小说"),
    Comic("comic", "漫画"),
    Audio("audio", "听书"),
    ;

    companion object {
        fun of(key: String): DownloadKind = entries.firstOrNull { it.key == key } ?: Novel
    }
}

/**
 * 一条下载任务 = 「一本书的一次批量下载」（1 章到整本都算一条）。
 * 章节列表以换行分隔存在任务里，App 重启后还能接着下。
 */
data class DownloadTask(
    val id: String,
    val kind: String,
    val sourceKey: String,
    val bookName: String,
    /** 范围说明，展示用：「第 1 章 ~ 第 20 章」/「整本 2912 章」 */
    val scopeLabel: String,
    val chapterNames: List<String>,
    val chapterIds: List<String>,
    val total: Int,
    val done: Int,
    val status: String,
    val message: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** true = 本机上已经存在的文件（没有任务记录），只能删不能暂停 */
    val disk: Boolean = false,
) {
    val kindEnum: DownloadKind get() = DownloadKind.of(kind)
    val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100)

    val running: Boolean get() = status == DownloadCenter.RUNNING
    val queued: Boolean get() = status == DownloadCenter.QUEUED
    val paused: Boolean get() = status == DownloadCenter.PAUSED
    val doneAll: Boolean get() = status == DownloadCenter.DONE
    val failed: Boolean get() = status == DownloadCenter.FAILED
    val canceled: Boolean get() = status == DownloadCenter.CANCELED

    val statusLabel: String
        get() = if (disk) "本机已有文件" else when (status) {
            DownloadCenter.QUEUED -> "排队中"
            DownloadCenter.RUNNING -> if (message.isNotBlank()) message else "下载中"
            DownloadCenter.PAUSED -> "已暂停"
            DownloadCenter.DONE -> "已完成"
            DownloadCenter.FAILED -> "失败" + if (message.isNotBlank()) "：$message" else ""
            DownloadCenter.CANCELED -> "已取消"
            else -> status
        }
}

/**
 * 三模块共用的下载中心：排队 → 顺序下载 → 可暂停 / 继续 / 取消 / 删除。
 *
 * - 一次只跑一条任务，避免几十个请求把源打挂；
 * - 每章更新进度，每五章或任务状态变化时保存进度；
 * - 暂停 / 取消是「软标记」，当前这一章下完才停，不会留下半个文件；
 * - 删除任务的同时把这本书已下到本机的文件删掉。
 */
object DownloadCenter {

    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val PAUSED = "paused"
    const val DONE = "done"
    const val FAILED = "failed"
    const val CANCELED = "canceled"

    private const val KEY_TASKS = "reading_download_tasks_v1"

    private var appContext: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private val fileLock = Mutex()
    private var worker: Job? = null
    private var loaded = false

    /** 全部任务，新的在上面（Compose 状态，管理页直接读） */
    var tasks by mutableStateOf<List<DownloadTask>>(emptyList())
        private set

    /** 本机上已经有、但任务列表里没有的旧下载（v3/v4 下好的、或手动拷进来的） */
    var diskItems by mutableStateOf<List<DownloadTask>>(emptyList())
        private set

    /** 管理页真正要展示的列表：任务 + 本机文件 */
    val allTasks: List<DownloadTask> get() = tasks + diskItems

    fun sizeText(bytes: Long): String = ReadingDownload.sizeText(bytes)

    /** 组合层第一次用到下载功能时调一下就行，重复调用是安全的 */
    fun bind(context: Context) = init(context)

    @Synchronized
    fun init(context: Context) {
        appContext = context.applicationContext
        if (!loaded) {
            loaded = true
            tasks = read()
            rescanDisk()
            // 重启后把「排队 / 下载中」的任务重新排上，别的保持原样
            tasks = tasks.map {
                if (it.status == RUNNING) it.copy(status = QUEUED) else it
            }
        }
        kick()
    }

    // ---------------- 入队 ----------------

    @Synchronized
    fun enqueue(kind: DownloadKind, sourceKey: String, bookName: String, chapters: List<Pair<String, String>>) {
        if (chapters.isEmpty()) return
        val clean = chapters.filter { it.second.isNotBlank() }
        if (clean.isEmpty()) return
        val task = DownloadTask(
            id = System.currentTimeMillis().toString() + "-" + (0..999).random(),
            kind = kind.key,
            sourceKey = sourceKey,
            bookName = bookName.ifBlank { "未命名" },
            scopeLabel = buildString {
                append(if (clean.size == 1) clean.first().first else "共 ${clean.size} 章")
            },
            chapterNames = clean.map { it.first },
            chapterIds = clean.map { it.second },
            total = clean.size,
            done = 0,
            status = QUEUED,
        )
        tasks = listOf(task) + tasks
        persist()
        kick()
    }

    /** 重新扫描本机已下载的书，把没有任务的补成「已完成」条目 */
    fun rescanDisk() {
        val context = appContext ?: return
        scope.launch {
            val found = DownloadKind.entries.flatMap { kind ->
                ReadingDownload.scan(context, kind.key).map { book ->
                    DownloadTask(
                        id = "disk:" + kind.key + ":" + book.bookName,
                        kind = kind.key,
                        sourceKey = "",
                        bookName = book.bookName,
                        scopeLabel = "本机 ${book.chapters} 章 · ${sizeText(book.size)}",
                        chapterNames = emptyList(),
                        chapterIds = emptyList(),
                        total = book.chapters,
                        done = book.chapters,
                        status = DONE,
                        message = "",
                        createdAt = book.updatedAt,
                        updatedAt = book.updatedAt,
                        disk = true,
                    )
                }
            }
            val owned = tasks.map { it.kind + "#" + ReadingDownload.storageName(it.bookName, it.sourceKey) }.toSet()
            diskItems = found
                .filterNot { it.kind + "#" + it.bookName in owned }
                .sortedByDescending { it.updatedAt }
        }
    }

    // ---------------- 控制 ----------------

    @Synchronized
    fun pause(id: String) {
        update(id) {
            if (it.status == QUEUED || it.status == RUNNING) it.copy(status = PAUSED) else it
        }
        persist()
    }

    @Synchronized
    fun resume(id: String) {
        update(id) {
            if (it.status == PAUSED || it.status == FAILED || it.status == CANCELED) {
                it.copy(status = QUEUED, message = "")
            } else {
                it
            }
        }
        persist()
        kick()
    }

    @Synchronized
    fun cancel(id: String) {
        update(id) {
            if (it.status == DONE) it else it.copy(status = CANCELED)
        }
        persist()
    }

    /** 删除任务，并把这本书已下到本机的文件一起删掉 */
    @Synchronized
    fun remove(id: String) {
        val onDisk = diskItems.firstOrNull { it.id == id }
        if (onDisk != null) {
            diskItems = diskItems.filterNot { it.id == id }
            val ctx = appContext ?: return
            scope.launch { runCatching { ReadingDownload.deleteBook(ctx, onDisk.kind, onDisk.bookName) } }
            return
        }
        val target = tasks.firstOrNull { it.id == id } ?: return
        // 删除对话框确认的是整本书，避免其他章节任务指向已删除的文件。
        tasks = tasks.filterNot {
            it.kind == target.kind && it.bookName == target.bookName && it.sourceKey == target.sourceKey
        }
        persist()
        val context = appContext ?: return
        scope.launch {
            fileLock.withLock {
                val storage = ReadingDownload.storageName(target.bookName, target.sourceKey)
                ReadingDownload.deleteBook(context, target.kind, storage)
            }
            rescanDisk()
        }
    }

    fun pauseAll() {
        tasks.filter { it.status == QUEUED || it.status == RUNNING }.forEach { pause(it.id) }
    }

    fun resumeAll() {
        tasks.filter { it.status == PAUSED || it.status == FAILED }.forEach { resume(it.id) }
    }

    @Synchronized
    fun clearFinished() {
        tasks = tasks.filterNot { it.status == DONE || it.status == CANCELED }
        persist()
    }

    fun hasRunning(): Boolean = tasks.any { it.status == RUNNING || it.status == QUEUED }

    fun taskOf(kind: DownloadKind, bookName: String): DownloadTask? =
        tasks.firstOrNull { it.kind == kind.key && it.bookName == bookName }

    // ---------------- 队列 ----------------

    @Synchronized
    private fun kick() {
        val context = appContext ?: return
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (true) {
                val next = synchronized(this@DownloadCenter) {
                    tasks.firstOrNull { it.status == QUEUED }.also {
                        if (it == null) worker = null
                    }
                } ?: break
                runTask(context, next.id)
            }
        }
    }

    private suspend fun runTask(context: Context, id: String) {
        val start = synchronized(this) {
            val queued = tasks.firstOrNull { it.id == id && it.status == QUEUED } ?: return
            update(id) { it.copy(status = RUNNING, message = "下载中") }
            queued
        }
        var index = start.done
        while (index < start.total) {
            val name = start.chapterNames.getOrNull(index).orEmpty()
            val chapterId = start.chapterIds.getOrNull(index).orEmpty()
            val outcome = fileLock.withLock {
                if (tasks.none { it.id == id && it.running }) return
                runCatching { downloadOne(context, start, name, chapterId) }
            }
            if (outcome.isFailure) {
                val reason = outcome.exceptionOrNull()?.message ?: "下载失败"
                update(id) {
                    if (it.status != RUNNING) it
                    else it.copy(status = FAILED, message = "第 ${index + 1} 章失败（$reason），点击重试")
                }
                persist()
                return
            }
            update(id) { it.copy(done = index + 1) }
            index += 1
            // 整本章节表可能几千条，落盘别每章都写，够 5 章或到末尾再存
            if (index % 5 == 0 || index >= start.total) persist()
        }
        update(id) { if (it.status == RUNNING) it.copy(status = DONE, message = "已完成") else it }
        persist()
    }

    private suspend fun downloadOne(context: Context, task: DownloadTask, name: String, chapterId: String) {
        // 各模块的下载能力由模块插件登记，宿主不直接引用模块代码
        val worker = MobileExtensions.registry.downloadWorkers.firstOrNull { it.kind == task.kind }
            ?: throw IllegalStateException("没装「${DownloadKind.of(task.kind).label}」插件，下不了这一类")
        worker.download(
            context, task.sourceKey, ReadingDownload.storageName(task.bookName, task.sourceKey),
            ReadingDownload.storageName(name, chapterId), chapterId,
        )
    }

    // ---------------- 状态更新 / 持久化 ----------------

    @Synchronized
    private fun update(id: String, block: (DownloadTask) -> DownloadTask) {
        tasks = tasks.map { if (it.id == id) block(it).copy(updatedAt = System.currentTimeMillis()) else it }
    }

    private fun persist() {
        scope.launch {
            writeLock.withLock {
                runCatching {
                    val array = JSONArray()
                    tasks.forEach { task ->
                        array.put(
                            JSONObject()
                                .put("id", task.id)
                                .put("kind", task.kind)
                                .put("sourceKey", task.sourceKey)
                                .put("bookName", task.bookName)
                                .put("scopeLabel", task.scopeLabel)
                                .put("chapterNames", JSONArray(task.chapterNames))
                                .put("chapterIds", JSONArray(task.chapterIds))
                                .put("total", task.total)
                                .put("done", task.done)
                                .put("status", task.status)
                                .put("message", task.message)
                                .put("createdAt", task.createdAt)
                                .put("updatedAt", task.updatedAt),
                        )
                    }
                    Hawk.put(KEY_TASKS, array.toString())
                }
            }
        }
    }

    private fun read(): List<DownloadTask> = runCatching {
        val raw = runCatching { Hawk.get<String>(KEY_TASKS, "") ?: "" }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val o = array.optJSONObject(index) ?: return@mapNotNull null
            val names = o.optJSONArray("chapterNames") ?: JSONArray()
            val ids = o.optJSONArray("chapterIds") ?: JSONArray()
            val list = ArrayList<String>()
            val idList = ArrayList<String>()
            for (i in 0 until names.length()) list.add(names.optString(i))
            for (i in 0 until ids.length()) idList.add(ids.optString(i))
            DownloadTask(
                id = o.optString("id").ifBlank { return@mapNotNull null },
                kind = o.optString("kind", DownloadKind.Novel.key),
                sourceKey = o.optString("sourceKey"),
                bookName = o.optString("bookName"),
                scopeLabel = o.optString("scopeLabel"),
                chapterNames = list,
                chapterIds = idList,
                total = o.optInt("total", list.size),
                done = o.optInt("done"),
                status = o.optString("status", DONE),
                message = o.optString("message"),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
            )
        }.sortedByDescending { it.createdAt }
    }.getOrDefault(emptyList())
}
