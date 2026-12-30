package com.github.tvbox.osc.mobile.bootstrap

import android.content.Intent
import android.widget.Button
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

class StartupRecoveryTest {
    @Test fun corruptPayloadOfTheSameLengthIsRejectedAtImport() {
        val good = byteArrayOf(1, 2, 3)
        val bad = byteArrayOf(1, 2, 4)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(good).joinToString("") { "%02x".format(it) }
        com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller.verifyIncomingPayload(good.inputStream(), 3, hash)
        assertTrue(runCatching { com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller.verifyIncomingPayload(bad.inputStream(), 3, hash) }.isFailure)
    }

    @Test fun ijkPreparationFailureIsRecordedWithoutMaskingFatalHostErrors() {
        assertTrue(CapabilityBootstrap.rejectOptionalPlayer("ijk", IOException("test storage failure")))
        assertTrue(CapabilityBootstrap.pluginFailures()["ijk"].orEmpty().contains("test storage failure"))
        assertFalse(CapabilityBootstrap.rejectOptionalPlayer("ui", SecurityException("bad signature")))
        assertFalse(CapabilityBootstrap.rejectOptionalPlayer("ijk", OutOfMemoryError("process limit")))
    }

    @Test fun hostFailurePageCanShareAndExportWithoutTheUiPlugin() {
        val instr = InstrumentationRegistry.getInstrumentation()
        val context = instr.targetContext
        val error = IOException("IJK 解包失败", IllegalStateException("test-root-cause"))
        val field = ReleaseIntegrity::class.java.getDeclaredField("startupFailure").apply { isAccessible = true }
        val previous = field.get(ReleaseIntegrity)
        try {
            ReleaseIntegrity.recordFailure("准备启动组件和插件", "启动组件加载失败", error)
            val saveFile = File(context.cacheDir, "diagnostics_share/test-export.txt").apply { parentFile!!.mkdirs(); delete() }
            val savedUri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", saveFile)
            val shared = java.util.concurrent.LinkedBlockingQueue<Intent>()
            val monitor = object : android.app.Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): android.app.Instrumentation.ActivityResult? = when (intent.action) {
                    Intent.ACTION_CHOOSER -> {
                        @Suppress("DEPRECATION")
                        shared.add(requireNotNull(intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)))
                        android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null)
                    }
                    Intent.ACTION_CREATE_DOCUMENT -> android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK, Intent().setData(savedUri))
                    else -> null
                }
            }
            instr.addMonitor(monitor)
            try {
                ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                    fun press(label: String) = scenario.onActivity { activity ->
                        val views = mutableListOf<View>()
                        fun walk(v: View) { views += v; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
                        walk(activity.window.decorView)
                        assertTrue(views.filterIsInstance<TextView>().any { it.text.contains("IJK 解包失败") })
                        views.filterIsInstance<Button>().single { it.text == label }.performClick()
                    }
                    press("分享诊断报告")
                    val send = requireNotNull(shared.poll(8, java.util.concurrent.TimeUnit.SECONDS))
                    assertEquals(Intent.ACTION_SEND, send.action)
                    assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    val report = context.contentResolver.openInputStream(send.clipData!!.getItemAt(0).uri)!!.bufferedReader().use { it.readText() }
                    assertTrue(report.contains("test-root-cause"))
                    assertTrue(report.contains("进程 ABI"))
                    assertTrue(report.contains("失败阶段 准备启动组件和插件"))
                    press("保存报告到文件")
                    val until = android.os.SystemClock.elapsedRealtime() + 8000
                    while ((!saveFile.isFile || saveFile.length() != report.toByteArray().size.toLong()) && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(50)
                    assertEquals(report, saveFile.readText())
                }
            } finally { instr.removeMonitor(monitor); saveFile.delete() }
        } finally { field.set(ReleaseIntegrity, previous) }
    }
}
