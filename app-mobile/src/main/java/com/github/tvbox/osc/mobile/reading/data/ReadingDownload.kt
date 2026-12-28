package com.github.tvbox.osc.mobile.reading.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 离线下载的落盘层（小说正文 / 漫画图片 / 听书音频）。
 *
 * 位置都在应用私有外部目录里，卸载 App 才会清掉：
 * - 小说：`Android/data/<包名>/files/novels/<书名>/<章节>.txt`
 * - 漫画：`Android/data/<包名>/files/comics/<书名>/<话>/001.jpg`
 * - 听书：`Android/data/<包名>/files/audio/<书名>/<章节>.mp3`
 * 这样文件管理器能直接翻到，又不需要申请存储权限。
 *
 * 任务队列 / 暂停 / 删除在 [DownloadCenter] 里，这里只管「把一个东西写下去」。
 */
object ReadingDownload {

    fun novelsRoot(context: Context): File =
        File(context.getExternalFilesDir(null), "novels").apply { runCatching { mkdirs() } }

    fun comicsRoot(context: Context): File =
        File(context.getExternalFilesDir(null), "comics").apply { runCatching { mkdirs() } }

    fun audioRoot(context: Context): File =
        File(context.getExternalFilesDir(null), "audio").apply { runCatching { mkdirs() } }

    fun novelDir(context: Context, bookName: String): File =
        File(novelsRoot(context), safeName(bookName).ifBlank { "未命名" }).apply { runCatching { mkdirs() } }

    fun comicDir(context: Context, bookName: String, chapterName: String): File =
        File(File(comicsRoot(context), safeName(bookName).ifBlank { "未命名" }), safeName(chapterName).ifBlank { "chapter" })
            .apply { runCatching { mkdirs() } }

    fun audioDir(context: Context, bookName: String): File =
        File(audioRoot(context), safeName(bookName).ifBlank { "未命名" }).apply { runCatching { mkdirs() } }

    /** 小说章节文件（还没写的时候也能算出路径，删除/查重都用它） */
    fun novelChapterFile(context: Context, bookName: String, chapterName: String): File =
        File(novelDir(context, bookName), safeName(chapterName).ifBlank { "chapter" } + ".txt")

    fun audioChapterFile(context: Context, bookName: String, chapterName: String, url: String): File =
        File(audioDir(context, bookName), safeName(chapterName).ifBlank { "chapter" } + audioExt(url))

    suspend fun saveNovelChapter(
        context: Context,
        bookName: String,
        chapterName: String,
        title: String,
        text: String,
    ): File = withContext(Dispatchers.IO) {
        val file = novelChapterFile(context, bookName, chapterName)
        val body = buildString {
            if (title.isNotBlank()) append(title).append("\n\n")
            append(text)
        }
        writeAtomic(file, body.toByteArray())
        file
    }

    /** 下载一话的全部图片，返回成功张数；[onProgress] 在后台线程回调 (已完成, 总数) */
    suspend fun saveComicChapter(
        context: Context,
        bookName: String,
        chapterName: String,
        pages: List<String>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "这一话没有图片" }
        val dir = comicDir(context, bookName, chapterName)
        val marker = File(dir, ".complete")
        marker.delete()
        pages.forEachIndexed { index, url ->
            val target = File(dir, "${index + 1}.jpg")
            if (target.length() == 0L) {
                val bytes = ReadingHttp.bytes(url)
                check(bytes.isNotEmpty()) { "第 ${index + 1} 页为空" }
                writeAtomic(target, bytes)
            }
            onProgress(index + 1, pages.size)
        }
        writeAtomic(marker, pages.size.toString().toByteArray())
        pages.size
    }

    fun localPages(context: Context, book: String, chapter: String): List<String>? {
        val dir = File(File(comicsRoot(context), safeName(book)), safeName(chapter))
        val count = File(dir, ".complete").takeIf { it.isFile }?.readText()?.toIntOrNull() ?: return null
        if (count <= 0) return null
        return (1..count).map {
            val page = File(dir, "$it.jpg")
            if (page.length() == 0L) return null
            android.net.Uri.fromFile(page).toString()
        }
    }

    private fun writeAtomic(file: File, bytes: ByteArray) {
        val tmp = File(file.absolutePath + ".part")
        try {
            tmp.writeBytes(bytes)
            check(tmp.renameTo(file)) { "无法保存 ${file.name}" }
        } finally {
            tmp.delete()
        }
    }

    /** 下载一章音频（听书），已存在就跳过 */
    suspend fun saveAudioChapter(
        context: Context,
        bookName: String,
        chapterName: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): File = withContext(Dispatchers.IO) {
        val file = audioChapterFile(context, bookName, chapterName, url)
        if (file.exists() && file.length() > 0L) return@withContext file
        val tmp = File(file.absolutePath + ".part")
        try {
            ReadingHttp.download(url, headers, tmp)
            check(tmp.renameTo(file)) { "音频保存失败" }
        } finally {
            tmp.delete()
        }
        file
    }

    /** 本地已下过的音频（有就直接播本地，省流量也稳） */
    fun localAudio(context: Context, bookName: String, chapterName: String): File? =
        runCatching {
            val dir = audioDir(context, bookName)
            val base = safeName(chapterName).ifBlank { "chapter" }
            dir.listFiles()?.firstOrNull { it.isFile && it.name.substringBeforeLast('.') == base && it.length() > 0L }
        }.getOrNull()


    /** 扫描某一类已落盘的书（用于下载管理里展示「之前就下好的文件」） */
    fun scan(context: Context, kind: String): List<DownloadedBook> = runCatching {
        val root = when (kind) {
            DownloadKind.Comic.key -> comicsRoot(context)
            DownloadKind.Audio.key -> audioRoot(context)
            else -> novelsRoot(context)
        }
        root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { dir ->
            val chapters = when (kind) {
                DownloadKind.Comic.key -> dir.listFiles().orEmpty()
                    .count { it.isDirectory && File(it, ".complete").isFile }
                DownloadKind.Audio.key -> dir.listFiles().orEmpty().count { it.isFile && it.extension != "part" && it.length() > 0L }
                else -> dir.listFiles().orEmpty().count { it.isFile && it.name.endsWith(".txt") && it.length() > 0L }
            }
            val size = sizeRecursively(dir)
            if (chapters <= 0) return@mapNotNull null
            DownloadedBook(kind, dir.name, chapters, size, dir.lastModified())
        }.sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())

    fun sizeText(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0)
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    fun deleteBook(context: Context, kind: String, bookName: String): Int = runCatching {
        val dir = when (kind) {
            DownloadKind.Comic.key -> File(comicsRoot(context), safeName(bookName).ifBlank { "未命名" })
            DownloadKind.Audio.key -> File(audioRoot(context), safeName(bookName).ifBlank { "未命名" })
            else -> File(novelsRoot(context), safeName(bookName).ifBlank { "未命名" })
        }
        deleteRecursively(dir)
    }.getOrDefault(0)

    private fun deleteRecursively(file: File): Int {
        if (!file.exists()) return 0
        var count = 0
        if (file.isDirectory) {
            file.listFiles()?.forEach { count += deleteRecursively(it) }
        }
        if (file.delete()) count += 1
        return count
    }

    fun sizeOf(context: Context, kind: String, bookName: String): Long = runCatching {
        val dir = when (kind) {
            DownloadKind.Comic.key -> File(comicsRoot(context), safeName(bookName).ifBlank { "未命名" })
            DownloadKind.Audio.key -> File(audioRoot(context), safeName(bookName).ifBlank { "未命名" })
            else -> File(novelsRoot(context), safeName(bookName).ifBlank { "未命名" })
        }
        sizeRecursively(dir)
    }.getOrDefault(0L)

    private fun sizeRecursively(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { sizeRecursively(it) } ?: 0L
    }

    private fun audioExt(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m4a") -> ".m4a"
            path.endsWith(".aac") -> ".aac"
            path.endsWith(".flac") -> ".flac"
            path.endsWith(".wav") -> ".wav"
            else -> ".mp3"
        }
    }

    // 同名书按来源、同名章节按章节 ID 分开，后缀保留在 60 字符限制内。
    fun storageName(label: String, key: String): String {
        val suffix = java.util.UUID.nameUUIDFromBytes(key.toByteArray()).toString().take(12)
        return safeName(label).take(47) + "-" + suffix
    }

    fun safeName(raw: String): String =
        raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .take(60)
            .trim()
            .trimEnd('.')
}

/** 本机上已存在的下载（没有任务记录的老文件） */
data class DownloadedBook(
    val kind: String,
    val bookName: String,
    val chapters: Int,
    val size: Long,
    val updatedAt: Long,
)