package com.github.tvbox.osc.mobile.security

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ReleaseIntegrityTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun lowercaseHexIncludesLeadingZerosAndNegativeBytes() {
        assertEquals("00010f1080ff", ReleaseIntegrity.hex(byteArrayOf(0, 1, 15, 16, -128, -1)))
    }

    @Test fun checksEveryEntryIncludingEmptyAndMultipleBufferFiles() {
        val apk = directory.newFile()
        val files = JSONArray()
        ZipOutputStream(apk.outputStream()).use { zip ->
            for (size in listOf(131073, 0, 37)) {
                val name = "assets/$size.bin"
                val bytes = ByteArray(size) { it.toByte() }
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
                files.put(JSONObject().put("path", name).put("capability", "host").put("size", size)
                    .put("sha256", ReleaseIntegrity.hex(MessageDigest.getInstance("SHA-256").digest(bytes))))
            }
            zip.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
            zip.closeEntry()
        }
        ZipFile(apk).use { zip ->
            val descriptor = JSONObject().put("files", files)
            fun verify() {
                val groups = ReleaseIntegrity.hostEntries(zip, descriptor)
                assertEquals(listOf(1, 2), groups.map { it.size }.sorted())
                assertEquals(3, groups.flatten().toSet().size)
                groups.forEach { ReleaseIntegrity.verifyEntries(zip, it) }
            }
            verify()
            val last = files.getJSONObject(2)
            last.put("size", 38)
            assertThrows(IllegalStateException::class.java) { verify() }
            last.put("size", 37).put("sha256", "0".repeat(64))
            assertThrows(IllegalStateException::class.java) { verify() }
            files.remove(2)
            assertThrows(IllegalArgumentException::class.java) { verify() }
            files.put(files.getJSONObject(0))
            assertThrows(IllegalArgumentException::class.java) { verify() }
        }
    }
}
