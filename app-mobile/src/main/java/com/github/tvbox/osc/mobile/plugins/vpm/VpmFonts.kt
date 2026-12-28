package com.github.tvbox.osc.mobile.plugins.vpm

import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.fongmi.vodplus.module.font.FontHost
import com.fongmi.vodplus.module.font.FontInfo
import com.github.tvbox.osc.mobile.ui.theme.ModuleFontState
import com.orhanobut.hawk.Hawk
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * FontHost（第二批 2a）：用户导入字体存宿主 filesDir/vpm-fonts，
 * 字体包/模块声明字体从已启用模块的签名清单 fonts 读取；
 * apply 经 ui.theme.ModuleFontState 应用到全局 Compose 排版。
 */
internal class VpmFonts : FontHost {

    private data class Face(
        val info: FontInfo,
        val regular: File,
        val medium: File?,
        val bold: File?,
    )

    override fun list(): List<FontInfo> = faces().map { it.info }

    override fun current(): String = Hawk.get(KEY_CURRENT, "").orEmpty()

    override fun importFont(uri: Uri, name: String): FontInfo {
        val context = VpmRuntime.appContext()
        val dir = fontDir()
        val temp = File(dir, "import-${System.nanoTime()}.tmp")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_FONT_BYTES) { "字体文件超过 64 MiB 上限" }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw IllegalArgumentException("无法读取所选字体文件")
            // 解析校验：坏字体不入库。
            Typeface.createFromFile(temp)
            val id = md5(temp.readBytes())
            val target = File(dir, "$id.ttf")
            if (!target.isFile) temp.copyTo(target, overwrite = true)
            val displayName = name.ifBlank { "导入字体" }
            saveImported(id, displayName)
            return FontInfo("user:$id", displayName, "user", true)
        } finally {
            temp.delete()
        }
    }

    override fun preview(id: String): Typeface {
        val face = faces().firstOrNull { it.info.id == id }
            ?: throw IllegalArgumentException("字体不存在：$id")
        return Typeface.createFromFile(face.regular)
    }

    override fun apply(id: String) {
        val face = faces().firstOrNull { it.info.id == id }
            ?: throw IllegalArgumentException("字体不存在：$id")
        val fonts = mutableListOf(Font(face.regular, FontWeight.Normal))
        face.medium?.let { fonts += Font(it, FontWeight.Medium) }
        face.bold?.let { fonts += Font(it, FontWeight.Bold) }
        val family = FontFamily(fonts)
        Hawk.put(KEY_CURRENT, id)
        Handler(Looper.getMainLooper()).post { ModuleFontState.apply(family) }
    }

    override fun reset() {
        Hawk.put(KEY_CURRENT, "")
        Handler(Looper.getMainLooper()).post { ModuleFontState.reset() }
    }

    override fun remove(id: String) {
        if (!id.startsWith("user:")) return
        val rawId = id.removePrefix("user:")
        File(fontDir(), "$rawId.ttf").delete()
        val array = importedArray()
        val kept = JSONArray()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("id") != rawId) kept.put(item)
        }
        Hawk.put(KEY_IMPORTED, kept.toString())
        if (current() == id) reset()
    }

    /** 模块停用/卸载时，若当前字体来自该模块则恢复默认。 */
    fun onModuleGone(moduleId: String) {
        if (current().startsWith("$moduleId:")) reset()
    }

    /** 启动时恢复上次应用的字体（模块仍启用才生效）。 */
    fun restoreCurrent() {
        val id = current()
        if (id.isBlank()) return
        runCatching { apply(id) }
            .onFailure { Hawk.put(KEY_CURRENT, "") }
    }

    private fun faces(): List<Face> {
        val result = mutableListOf<Face>()
        val imported = importedArray()
        for (i in 0 until imported.length()) {
            val item = imported.optJSONObject(i) ?: continue
            val rawId = item.optString("id")
            val file = File(fontDir(), "$rawId.ttf")
            if (!file.isFile) continue
            result += Face(
                FontInfo("user:$rawId", item.optString("name", "导入字体"), "user", true),
                file, null, null,
            )
        }
        for (record in VpmRuntime.enabledRecords()) {
            val fonts = record.manifest.json.optJSONArray("fonts") ?: continue
            for (i in 0 until fonts.length()) {
                val item = fonts.optJSONObject(i) ?: continue
                val faceId = item.optString("id")
                val regular = File(record.moduleDir(), item.optString("regular"))
                if (faceId.isBlank() || !regular.isFile) continue
                result += Face(
                    FontInfo(
                        "${record.id}:$faceId",
                        item.optString("name", faceId),
                        record.id,
                        false,
                    ),
                    regular,
                    item.optString("medium").takeIf { it.isNotBlank() }
                        ?.let { File(record.moduleDir(), it) }?.takeIf { it.isFile },
                    item.optString("bold").takeIf { it.isNotBlank() }
                        ?.let { File(record.moduleDir(), it) }?.takeIf { it.isFile },
                )
            }
        }
        return result
    }

    private fun fontDir(): File =
        File(VpmRuntime.appContext().filesDir, "vpm-fonts").apply { mkdirs() }

    private fun importedArray(): JSONArray =
        runCatching { JSONArray(Hawk.get(KEY_IMPORTED, "[]").orEmpty()) }
            .getOrDefault(JSONArray())

    private fun saveImported(id: String, name: String) {
        val array = importedArray()
        val kept = JSONArray()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("id") != id) kept.put(item)
        }
        kept.put(JSONObject().put("id", id).put("name", name))
        Hawk.put(KEY_IMPORTED, kept.toString())
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY_CURRENT = "vpm_font_current"
        const val KEY_IMPORTED = "vpm_font_imported"
        const val MAX_FONT_BYTES = 64L * 1024 * 1024
    }
}
