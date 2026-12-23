package com.github.tvbox.osc.mobile.bootstrap

import android.content.Context
import android.os.Build
import android.os.Process
import com.github.tvbox.osc.mobile.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile
import android.util.JsonReader

/** Runs from the host even when application initialization or the UI plugin failed. */
internal class StartupFailure(val stage: String, val message: String, val error: Throwable) {
    private val occurred = System.currentTimeMillis()
    val filename: String get() = "Koreplay-startup-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(occurred))}.txt"
    val reason: String get() = listOfNotNull(error.message, error.cause?.message).filter { it.isNotBlank() }
        .distinct().joinToString(" · ").ifBlank { error.javaClass.simpleName }

    fun report(context: Context): String = buildString {
        appendLine("影视车启动诊断")
        appendLine("时间 ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(occurred))}")
        appendLine("应用 ${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("设备 ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        val abis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        appendLine("进程 ABI ${abis.joinToString()}")
        appendLine("失败阶段 $stage")
        appendLine("$message\n$reason")
        appendLine("\n已安装的插件文件")
        val files = File(context.noBackupFilesDir, "plugins").listFiles { f -> f.isFile && f.name.endsWith(".koreplugin") }
        if (files.isNullOrEmpty()) appendLine("未发现插件文件")
        files.orEmpty().sortedBy { it.name }.forEach { f ->
            // Do not invoke the plugin verifier or load any native code on the recovery screen.
            val version = runCatching { ZipFile(f).use { z ->
                val entry = requireNotNull(z.getEntry("plugin.json"))
                require(entry.size in 1..(8L * 1024 * 1024))
                JsonReader(z.getInputStream(entry).bufferedReader()).use { reader ->
                    reader.beginObject()
                    var found = "未知"
                    while (reader.hasNext()) {
                        if (reader.nextName() == "pluginVersion") { found = reader.nextString().take(32); break }
                        reader.skipValue()
                    }
                    found
                }
            } }.getOrDefault("无法读取")
            appendLine("${f.name}  版本 $version  ${f.length()} bytes")
        }
        appendLine("\n异常堆栈")
        append(error.stackTraceToString())
    }
}
