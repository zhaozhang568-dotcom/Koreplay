package com.github.tvbox.osc.mobile.ui.player

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.core.content.FileProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody

class SubtitleImportDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val srt = "1\n00:00:01,000 --> 00:00:05,000\n测试字幕\n\n"

    @Test fun pickerFailureThenRetry() {
        val dir = File(context.cacheDir, "diagnostics_share").apply { mkdirs() }
        val file = File.createTempFile("test", ".SRT", dir)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>,
                    input: I, options: ActivityOptionsCompat?) {
                    dispatchResult(requestCode, uri)
                }
            }
        }
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        lateinit var session: PlayerSession
        var dismissed = false
        fun find(text: String, click: Boolean = false) {
            repeat(100) {
                var found = false
                scenario.onActivity { activity ->
                    val root = activity.window.decorView.allViews.filterIsInstance<ViewRootForTest>().firstOrNull()
                    val node = root?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = true)?.firstOrNull {
                        it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == text } == true
                    }
                    found = if (click) node?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                        else node != null
                }
                if (found) return
                Thread.sleep(50)
            }
            error("Missing $text")
        }
        try {
            scenario.onActivity { activity ->
                session = PlayerSession(activity)
                activity.setContent {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                        SubtitleSearchSection(session) { dismissed = true }
                    }
                }
            }
            find("搜索字幕", true)
            find("搜索")
            find("加载本地字幕", true)
            find("字幕文件为空")
            assertFalse(dismissed)
            file.writeText(srt)
            find("加载本地字幕", true)
            for (i in 1..100) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                if (dismissed) break
                Thread.sleep(50)
            }
            scenario.onActivity {
                assertTrue(dismissed)
                assertTrue(session.subtitleOn)
                assertEquals(file.name, session.importedSubtitle?.label)
                assertEquals(srt, File(session.externalSubtitleUrl).readText())
            }
        } finally {
            scenario.onActivity {
                session.importedSubtitle?.let { File(it.url).delete() }
                session.release()
            }
            scenario.close()
            file.delete()
        }
    }

    @Test fun rejectInvalidAndOversizeAndCleanUp() = runBlocking {
        val dir = File(context.cacheDir, "subtitle-test-${System.nanoTime()}")
        try {
            for ((name, bytes) in listOf("bad.srt" to "invalid".toByteArray(),
                "bad.zip" to srt.toByteArray(), "big.ass" to ByteArray(10485761))) {
                val failure = runCatching { SubtitleImport.prepare(dir, name, bytes.inputStream(), -1) }.exceptionOrNull()
                assertTrue("$name $failure", failure is SubtitleProblem)
                assertTrue(File(dir, "subtitles").listFiles().isNullOrEmpty())
            }
        } finally { dir.deleteRecursively() }
        Unit
    }

    @Test fun parsesSupportedFormats() = runBlocking {
        val ass = "[Script Info]\nScriptType: v4.00+\n\n[Events]\n" +
            "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:01.00,0:00:05.00,Default,,0,0,0,,测试字幕\n"
        for ((ext, text) in mapOf("srt" to srt, "ass" to ass, "ssa" to ass,
            "vtt" to "WEBVTT\n\n00:00:01.000 --> 00:00:05.000\n测试字幕\n\n")) {
            val result = SubtitleImport.prepare(context.cacheDir, "test.$ext", text.byteInputStream(), -1)
            try {
                assertTrue(ext, result.timedTextObject.captions.values.first().content.contains("测试字幕"))
            } finally { File(result.subtitlePath).delete() }
        }
    }

    @Test fun retryAfterNetworkAndInvalidResponse() = runBlocking {
        var attempt = 0
        val entry = SubtitleEntry("test.srt", "https://example.invalid/subtitle")
        val calls = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals(entry.url, chain.request().url().toString())
            when (++attempt) {
                1 -> throw java.io.IOException("offline")
                2 -> Response.Builder().request(chain.request()).code(302).message("missing location")
                    .protocol(Protocol.HTTP_1_1).body(ResponseBody.create(null, "")).build()
                else -> Response.Builder().request(chain.request()).code(200).message("OK")
                    .protocol(Protocol.HTTP_1_1).body(ResponseBody.create(null, srt)).build()
            }
        }.build()
        repeat(2) {
            val failure = runCatching { SubtitleImport.download(context, entry, calls) }.exceptionOrNull()
            assertTrue(failure is java.io.IOException || failure is SubtitleProblem)
        }
        val result = SubtitleImport.download(context, entry, calls)
        try { assertEquals(1, result.timedTextObject.captions.size) }
        finally { File(result.subtitlePath).delete() }
    }

    @Test fun onlineSearchAndDownload() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("online") == "true")
        val page = SubtitleImport.search("Avatar", 1)
        assertTrue(page.total > 1)
        assertNotEquals(page.items, SubtitleImport.search("Avatar", 2).items)
        val files = SubtitleImport.files(page.items.first())
        val entry = files.first { it.name.endsWith(".srt") }
        val result = SubtitleImport.download(context, entry)
        try {
            assertTrue(result.timedTextObject.captions.isNotEmpty())
        } finally { File(result.subtitlePath).delete() }
    }
}
