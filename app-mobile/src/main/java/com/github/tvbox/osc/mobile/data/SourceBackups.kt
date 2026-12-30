package com.github.tvbox.osc.mobile.data

import com.google.gson.Gson
import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal class SourceBackups(private val directory: File, private val catalog: String) {
    private val root = File(directory, "备份")
    private val gson = Gson()
    private data class Snapshot(val records: List<LocalScriptSourceStore.Record>, val index: Int)
    private fun archive(time: Long) = File(root, "sources-$time.zip")

    fun times() = root.listFiles().orEmpty().mapNotNull { file ->
        if (file.isFile && file.name.matches(Regex("sources-[0-9]{13}\\.zip"))) {
            file.nameWithoutExtension.removePrefix("sources-").toLong()
        } else null
    }.sortedDescending()

    private fun read(zip: ZipFile): Snapshot {
        val entry = checkNotNull(zip.getEntry("records.json"))
        check(entry.size in 1..16_777_216)
        return zip.getInputStream(entry).bufferedReader().use { gson.fromJson(it, Snapshot::class.java) }
    }

    private fun verify(zip: ZipFile, entry: ZipEntry, target: File? = null) {
        val crc = CRC32()
        zip.getInputStream(entry).buffered().use { input ->
            val buffer = ByteArray(32768)
            val output = target?.outputStream()
            output.use {
                while (true) {
                    val length = input.read(buffer)
                    if (length < 0) break
                    crc.update(buffer, 0, length)
                    it?.write(buffer, 0, length)
                }
            }
        }
        check(crc.value == entry.crc)
    }

    /** 只自动备份，不删除托管目录里的 .py/.js 等文件；删登记由调用方处理，刷新可重新登记注入。 */
    fun backupOnly(records: List<LocalScriptSourceStore.Record>) {
        save(records)
    }

    fun save(records: List<LocalScriptSourceStore.Record>, index: Int = -1) {
        check(!Files.isSymbolicLink(root.toPath()) && (root.isDirectory || root.mkdirs()))
        val temp = File.createTempFile("sources-", ".tmp", root)
        try {
            val snapshot = Snapshot(records, index)
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("records.json"))
                zip.write(gson.toJson(snapshot).toByteArray())
                zip.closeEntry()
                fun copy(file: File) {
                    if (file == root || file == File(directory, catalog)) return
                    check(!Files.isSymbolicLink(file.toPath()))
                    if (file.isDirectory) {
                        checkNotNull(file.listFiles()).forEach { copy(it) }
                    } else {
                        check(file.isFile)
                        zip.putNextEntry(ZipEntry("files/" + file.relativeTo(directory).invariantSeparatorsPath))
                        file.inputStream().use { check(it.copyTo(zip) == file.length()) }
                        zip.closeEntry()
                    }
                }
                if (index < 0) copy(directory) else {
                    val path = records.single().path
                    if (path.isNotBlank()) {
                        val file = File(path)
                        check(file.parentFile == directory && file.isFile)
                        copy(file)
                    }
                }
            }
            ZipFile(temp).use { zip ->
                check(read(zip) == snapshot)
                zip.entries().asSequence().forEach { verify(zip, it) }
            }
            val time = maxOf(System.currentTimeMillis(), (times().firstOrNull() ?: 0L) + 1)
            check(temp.renameTo(archive(time)))
            times().drop(5).forEach { archive(it).delete() }
        } finally {
            temp.delete()
        }
    }

    fun restore(time: Long, current: List<LocalScriptSourceStore.Record>, commit: (List<LocalScriptSourceStore.Record>) -> Unit) {
        val created = mutableListOf<File>()
        try {
            ZipFile(archive(time)).use { zip ->
                verify(zip, checkNotNull(zip.getEntry("records.json")))
                val snapshot = read(zip)
                val merged = current.toMutableList()
                for (record in snapshot.records) {
                    if (record.path.isNotBlank()) {
                        val script = File(record.path)
                        check(script.parentFile == directory && script.extension.lowercase() in setOf("py", "js"))
                    }
                    val existing = merged.find { it.id == record.id || it.key == record.key ||
                        (record.apiUrl != null && it.apiUrl == record.apiUrl) ||
                        (record.path.isNotEmpty() && it.path == record.path) }
                    if (existing != null) {
                        // 同 key/路径的登记以备份为准更新元数据，不因名称/ext 等不同整单失败
                        merged[merged.indexOf(existing)] = record
                    } else if (snapshot.index < 0) merged.add(record)
                    else merged.add(snapshot.index.coerceAtMost(merged.size), record)
                }
                zip.entries().asSequence().filter { it.name.startsWith("files/") }.forEach { entry ->
                    val path = entry.name.removePrefix("files/")
                    check(path.split('/').none { it.isEmpty() || it == "." || it == ".." })
                    val target = File(directory, path)
                    check(target.canonicalFile == File(directory.canonicalFile, path))
                    check(!target.startsWith(root) && target != File(directory, catalog))
                    if (target.exists()) {
                        // 同名文件已是用户后来放的新版本时保留现文件、跳过这一份，
                        // 其余登记和文件照常恢复，不整单失败回滚
                        if (!target.isFile || target.length() != entry.size) return@forEach
                        val crc = CRC32()
                        target.inputStream().use { input ->
                            val bytes = ByteArray(32768)
                            while (true) {
                                val n = input.read(bytes)
                                if (n < 0) break
                                crc.update(bytes, 0, n)
                            }
                        }
                        if (crc.value != entry.crc) return@forEach
                    } else {
                        target.parentFile?.mkdirs()
                        check(target.createNewFile())
                        created.add(target)
                        verify(zip, entry, target)
                    }
                }
                check(snapshot.records.all { it.path.isBlank() || File(it.path).isFile })
                commit(merged)
            }
        } catch (error: Exception) {
            created.forEach { it.delete() }
            throw error
        }
    }
}
