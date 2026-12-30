package com.github.tvbox.osc.mobile.data

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SourceBackupsTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir get() = temp.root
    private val backups get() = SourceBackups(dir, "sources.json")
    private val http = LocalScriptSourceStore.Record("1", "test", "http", "", "t4", "https://example.org", 4, "{}", "header")
    private fun script() = LocalScriptSourceStore.Record("2", "script", "js", File(dir, "test.js").path, "js")

    @Test fun bulkRoundTripAndRetention() {
        val records = listOf(script(), http)
        val file = File(dir, "test.js").apply { writeText("script") }
        val extra = File(dir, "sub/data").apply { parentFile.mkdirs(); writeText("data") }
        File(dir, "sources.json").writeText("old")
        repeat(6) { backups.save(records) }
        backups.backupOnly(records)
        assertEquals(5, backups.times().size)
        val time = backups.times().first()
        ZipFile(File(dir, "备份/sources-$time.zip")).use {
            assertEquals(3, it.size())
        }
        // 删全部只备份不清文件：py/js 与托管数据都保留，刷新即可重新登记
        assertTrue(file.exists())
        assertTrue(extra.exists())
        var result = emptyList<LocalScriptSourceStore.Record>()
        backups.restore(time, emptyList()) { result = it }
        assertEquals(records, result)
        assertEquals("script", file.readText())
        assertEquals("data", extra.readText())
    }

    @Test fun singleRetainsPosition() {
        backups.save(listOf(http), 0)
        backups.restore(backups.times().single(), listOf(script())) { assertEquals(listOf(http, script()), it) }
    }

    @Test fun conflictKeepsCurrentFileAndRestoresRecord() {
        val file = File(dir, "test.js").apply { writeText("old") }
        backups.save(listOf(script()), 0)
        file.writeText("new!")
        var result = emptyList<LocalScriptSourceStore.Record>()
        backups.restore(backups.times().single(), emptyList()) { result = it }
        assertEquals(listOf(script()), result)
        assertEquals("new!", file.readText())
    }

    @Test fun failedCommitRemovesRestoredFiles() {
        val file = File(dir, "test.js").apply { writeText("old") }
        backups.save(listOf(script()), 0)
        file.delete()
        assertThrows(IllegalStateException::class.java) {
            backups.restore(backups.times().single(), emptyList()) { error("write failed") }
        }
        assertFalse(file.exists())
    }

    @Test fun blockedBackupDirectoryLeavesScriptIntact() {
        File(dir, "备份").writeText("occupied")
        val file = File(dir, "test.js").apply { writeText("original") }
        assertThrows(IllegalStateException::class.java) { backups.backupOnly(listOf(script())) }
        assertEquals("original", file.readText())
    }
}
