package com.github.tvbox.osc.mobile.ui.detail

import android.net.Uri
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.PlaybackHistory
import com.github.tvbox.osc.mobile.data.DetailViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.orhanobut.hawk.Hawk
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Real source resolution, decoder and MediaSession controls while the detail Activity is stopped. */
class BackgroundEpisodePlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = ViewModelStore()
    private lateinit var vm: DetailViewModel
    private lateinit var server: EpisodeServer
    private lateinit var clip: File
    private lateinit var sourceKey: String
    private lateinit var sources: MutableMap<String, SourceBean>
    private val previousPreferences = LinkedHashMap<String, Any?>()

    @Before fun setUp() {
        clip = File(instrumentation.targetContext.cacheDir, "background-episode-test.mp4")
        instrumentation.context.assets.open("drama-preload-test.mp4").use { input ->
            clip.outputStream().use(input::copyTo)
        }
        server = EpisodeServer(clip)
        sourceKey = "background-episode-test-${server.port}"
        instrumentation.runOnMainSync {
            mapOf(
                "mobile_bg_play" to true,
                "mobile_auto_play" to false,
                "mobile_auto_next" to true,
                "mobile_auto_pip" to false,
                "mobile_auto_fullscreen" to false,
                "mobile_resume_progress" to false,
                "mobile_remember_speed" to false,
                "mobile_play_repeat" to "Order",
                HawkConfig.PLAY_SPEED to 1f,
                HawkConfig.PLAY_TYPE to 2,
                HawkConfig.HISTORY_MERGE to false,
            ).forEach { (key, value) ->
                previousPreferences[key] = Hawk.get<Any?>(key, null)
                Hawk.put(key, value)
            }
            val field = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            sources = field.get(ApiConfig.get()) as MutableMap<String, SourceBean>
            sources[sourceKey] = SourceBean().apply {
                key = sourceKey
                name = "后台切集测试"
                type = 4
                api = "http://127.0.0.1:${server.port}/api"
                ext = ""
            }
            vm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[DetailViewModel::class.java]
        }
        compose.setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            MaterialTheme {
                DetailScreen(
                    state = state,
                    playbackState = vm.state,
                    showKey = sourceKey,
                    onBack = {},
                    onRetry = vm::retry,
                    onSelectSource = vm::selectSource,
                    onSelectEpisode = vm::selectEpisode,
                    onPlay = vm::play,
                    onConfirmSharedResume = vm::confirmSharedResume,
                    onRejectSharedResume = vm::rejectSharedResume,
                    onToggleReversed = vm::toggleReversed,
                    onToggleEpisodeLayout = vm::toggleEpisodeLayout,
                    onToggleSummary = vm::toggleSummary,
                    onLoadRecommend = {},
                    onQuickSearch = {},
                    onOpenItem = {},
                )
            }
        }
        compose.runOnIdle {
            vm.open(
                VodItem("show", "后台测试剧", "", "", 2026, "电视剧", "", sourceKey, ""),
                "后台切集测试",
                onReady = {},
                onError = { throw AssertionError(it) },
            )
        }
        await("Detail source did not load") { vm.state.value.sources.isNotEmpty() }
        instrumentation.runOnMainSync { vm.play(0) }
        awaitEpisode(0)
    }

    @After fun tearDown() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        instrumentation.runOnMainSync {
            activePlayer()?.updateBackgroundPlayback(false)
            store.clear()
            if (::sources.isInitialized) sources.remove(sourceKey)
            if (::sourceKey.isInitialized) SourceViewModel.clearSortCache(sourceKey)
            previousPreferences.forEach { (key, value) ->
                if (value == null) Hawk.delete(key) else Hawk.put(key, value)
            }
        }
        if (::sourceKey.isInitialized) {
            RoomDataManger.deleteVodRecord(sourceKey, VodInfo().apply { id = "show" })
        }
        if (::server.isInitialized) server.close()
        if (::clip.isInitialized) clip.delete()
    }

    @Test fun stoppedActivityHandlesConsecutiveNativeNextAndPreviousCommands() {
        val controller = mediaController()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        controller.transportControls.skipToNext()
        awaitEpisode(1)
        awaitMetadata(controller, 1)
        controller.transportControls.skipToNext()
        awaitEpisode(2)
        awaitMetadata(controller, 2)
        controller.transportControls.skipToPrevious()
        awaitEpisode(1)
        controller.transportControls.skipToPrevious()
        awaitEpisode(0)
        awaitMetadata(controller, 0)
        assertEquals(Lifecycle.State.CREATED, compose.activityRule.scenario.state)
        assertEquals(listOf("episode-1", "episode-2", "episode-3", "episode-2", "episode-1"), server.playRequests.toList())
    }

    @Test fun identicalSourceAndMediaUrlResumeOnlyWithinTheOriginalInterface() {
        val original = Hawk.get<String?>(HawkConfig.API_URL, null)
        val apiA = RoomDataManger.currentHistoryApi()
        val apiB = "https://example.test/$sourceKey"
        val item = VodItem("show", "后台测试剧", "", "", 2026, "电视剧", "", sourceKey, "")
        fun open(api: String) {
            instrumentation.runOnMainSync {
                activePlayer()?.stopForSwitch()
                Hawk.put(HawkConfig.API_URL, api)
                vm.open(item, "后台切集测试", {}, { throw AssertionError(it) }, requestedAutoplay = true)
            }
            await("Did not play the fixture under $api") {
                vm.state.value.inlinePlay?.historyApi == api && activePlayer()?.playing == true &&
                    activePlayer()!!.videoView.currentPosition > 0L
            }
        }
        try {
            instrumentation.runOnMainSync {
                Hawk.put("mobile_resume_progress", true)
                checkNotNull(activePlayer()).seekTo(15_000L)
            }
            await("First interface did not seek") { activePlayer()!!.videoView.currentPosition >= 15_000L }
            open(apiB)
            instrumentation.runOnMainSync {
                assertTrue("Second interface inherited playback progress", activePlayer()!!.videoView.currentPosition < 5_000L)
            }
            open(apiA)
            await("Returning to the first interface lost its progress") { activePlayer()!!.videoView.currentPosition >= 15_000L }
        } finally {
            if (original == null) Hawk.delete(HawkConfig.API_URL) else Hawk.put(HawkConfig.API_URL, original)
            com.github.tvbox.osc.data.AppDataManager.get().vodRecordDao.deleteAll(apiB)
        }
    }

    @Test fun autoAdvanceKeepsSelectedSpeedOnTheNewEpisode() {
        instrumentation.runOnMainSync {
            val session = checkNotNull(activePlayer())
            session.updateSpeed(2f)
            assertEquals(2f, session.videoView.speed, 0f)
            session.seekTo(session.duration - 1_000L)
        }
        awaitEpisode(1)
        var startPosition = 0L
        var startTime = 0L
        instrumentation.runOnMainSync {
            val session = checkNotNull(activePlayer())
            assertEquals(2f, session.speed, 0f)
            assertEquals("New episode decoder speed", 2f, session.videoView.speed, 0f)
            startPosition = session.videoView.currentPosition
            startTime = SystemClock.elapsedRealtime()
        }
        SystemClock.sleep(1_500L)
        instrumentation.runOnMainSync {
            val positionDelta = checkNotNull(activePlayer()).videoView.currentPosition - startPosition
            val elapsed = SystemClock.elapsedRealtime() - startTime
            val rate = positionDelta.toFloat() / elapsed
            assertEquals("New episode media time / wall time", 2f, rate, 0.35f)
        }
    }

    @Test fun stoppedActivityAutoAdvancesAndResumingDoesNotRestartTheNewEpisode() {
        val controller = mediaController()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        instrumentation.runOnMainSync {
            val session = checkNotNull(activePlayer())
            controller.transportControls.seekTo((session.duration - 500L).coerceAtLeast(0L))
        }
        awaitEpisode(1)
        await("New episode did not advance in the background") { activePlayer()?.position?.let { it >= 750L } == true }

        lateinit var playerBeforeResume: Any
        var tokenBeforeResume = 0
        instrumentation.runOnMainSync {
            playerBeforeResume = checkNotNull(activePlayer()?.videoView?.mediaPlayer)
            tokenBeforeResume = checkNotNull(activePlayer()).playToken
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        instrumentation.runOnMainSync {
            val session = checkNotNull(activePlayer())
            assertSame("Returning to the detail page recreated the decoder", playerBeforeResume, session.videoView.mediaPlayer)
            assertEquals(tokenBeforeResume, session.playToken)
            assertEquals("后台测试剧 · 第2集", session.title)
            assertEquals(1, vm.state.value.episodeIndex)
        }
        assertEquals(listOf("episode-1", "episode-2"), server.playRequests.toList())
    }

    private fun readHistory() = kotlinx.coroutines.runBlocking {
        PlaybackHistory.read(RoomDataManger.currentHistoryApi(), sourceKey, "show")
    }

    @Test fun checkpointReachesRoomBeforePlayerRelease() {
        val deadline = SystemClock.elapsedRealtime() + 16_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if ((readHistory()?.playPosition ?: 0L) >= 5_000L) return
            SystemClock.sleep(200L)
        }
        throw AssertionError("No playback checkpoint while playing")
    }

    @Test fun unstartedAndSupersededSessionsCannotOverwriteHistory() {
        val request = checkNotNull(vm.state.value.inlinePlay)
        instrumentation.runOnMainSync { checkNotNull(activePlayer()).stopForSwitch() }
        val old = PlaybackHistory.Session(request)
        old.start()
        old.save(7_000L, 30_000L)
        val next = PlaybackHistory.Session(request.copy(historyEntry = VodInfo().also {
            it.id = "show"
            it.name = "后台测试剧"
            it.sourceKey = sourceKey
            it.playFlag = request.historyEntry!!.playFlag
            it.playIndex = 1
            it.watchedEpisodeName = "第2集"
        }))
        next.save(0, 0)
        assertEquals(7_000L, checkNotNull(readHistory()).playPosition)
        next.start()
        next.save(3_000L, 30_000L)
        old.save(0, 30_000L)
        assertEquals(3_000L, checkNotNull(readHistory()).playPosition)
        val replay = PlaybackHistory.Session(request)
        replay.start()
        replay.save(9_000L, 30_000L)
        old.save(1_000L, 30_000L)
        assertEquals(9_000L, checkNotNull(readHistory()).playPosition)
    }

    @Test fun progressSurvivesStopAndDoesNotLeakIntoNextEpisode() {
        instrumentation.runOnMainSync { checkNotNull(activePlayer()).seekTo(12_000L) }
        await("Seek failed") { activePlayer()!!.videoView.currentPosition >= 12_000L }
        instrumentation.runOnMainSync { checkNotNull(activePlayer()).stopForSwitch() }
        val first = checkNotNull(readHistory())
        assertEquals(0, first.playIndex)
        assertTrue(first.playPosition >= 12_000L)
        instrumentation.runOnMainSync { vm.play(1) }
        awaitEpisode(1)
        val next = checkNotNull(readHistory())
        assertEquals(1, next.playIndex)
        assertEquals("第2集", next.watchedEpisodeName)
        assertTrue(next.playPosition < 5_000L)
    }

    @Test fun failedResolutionKeepsLastPlayableEpisodeAndPosition() {
        server.failedEpisode = "episode-3"
        instrumentation.runOnMainSync { checkNotNull(activePlayer()).seekTo(11_000L) }
        await("Seek failed") { activePlayer()!!.videoView.currentPosition >= 11_000L }
        instrumentation.runOnMainSync {
            checkNotNull(activePlayer()).stopForSwitch()
            vm.play(2)
        }
        await("Expected a failed resolution") {
            "episode-3" in server.playRequests && !vm.state.value.resolving
        }
        val saved = checkNotNull(readHistory())
        assertEquals(0, saved.playIndex)
        assertTrue(saved.playPosition >= 11_000L)
    }

    @Test fun sharedResumeAfterChangingSiteAndReordering() {
        val other = "$sourceKey-other"
        try {
            instrumentation.runOnMainSync {
                Hawk.put("mobile_resume_progress", true)
                checkNotNull(activePlayer()).seekTo(13_000L)
            }
            await("Seek failed") { activePlayer()!!.videoView.currentPosition >= 13_000L }
            server.order = listOf(3, 2, 1)
            instrumentation.runOnMainSync {
                checkNotNull(activePlayer()).stopForSwitch()
                sources[other] = SourceBean().apply {
                    key = other
                    name = "第二个站源"
                    type = 4
                    api = "http://127.0.0.1:${server.port}/api"
                    ext = ""
                }
                vm.open(
                    VodItem("show", "后台测试剧", "", "", 2026, "电视剧", "", other, ""),
                    "第二个站源", {}, { throw AssertionError(it) },
                )
            }
            await("Missing cross-site hint") { vm.state.value.sharedResumeEpisode == 2 }
            instrumentation.runOnMainSync { vm.confirmSharedResume() }
            await("Wrong episode or position after changing sites") {
                vm.state.value.playingEpisodeIndex == 2 && activePlayer()?.playing == true &&
                    activePlayer()!!.videoView.currentPosition >= 13_000L
            }
            assertEquals("episode-1", server.playRequests.last())
        } finally {
            instrumentation.runOnMainSync { sources.remove(other) }
            RoomDataManger.deleteVodRecord(other, VodInfo().apply { id = "show" })
        }
    }

    @Test fun reopeningAfterReorderUsesEpisodeNameAndRoomPosition() {
        instrumentation.runOnMainSync {
            Hawk.put("mobile_resume_progress", true)
            checkNotNull(activePlayer()).seekTo(13_000L)
        }
        await("Seek failed") { activePlayer()!!.videoView.currentPosition >= 13_000L }
        server.order = listOf(3, 2, 1)
        instrumentation.runOnMainSync {
            checkNotNull(activePlayer()).stopForSwitch()
            vm.open(
                VodItem("show", "后台测试剧", "", "", 2026, "电视剧", "", sourceKey, ""),
                "后台切集测试", {}, { throw AssertionError(it) },
                resumeFlag = "test", resumeIndex = 0, requestedAutoplay = true,
            )
        }
        await("Did not resume the original episode after reordering") {
            vm.state.value.playingEpisodeIndex == 2 && activePlayer()?.playing == true &&
                activePlayer()!!.videoView.currentPosition >= 13_000L
        }
        assertEquals("episode-1", server.playRequests.last())
        assertEquals(2, checkNotNull(readHistory()).playIndex)
    }

    private fun awaitEpisode(index: Int) {
        await("Episode ${index + 1} did not start before reopening the detail page") {
            val session = activePlayer()
            vm.state.value.episodeIndex == index &&
                session?.title == "后台测试剧 · 第${index + 1}集" &&
                session.playing && session.duration > 0L
        }
    }

    private fun awaitMetadata(controller: MediaControllerCompat, index: Int) {
        await("Native media metadata did not update while the Activity was stopped") {
            controller.metadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE) == "后台测试剧 · 第${index + 1}集"
        }
    }

    private fun await(message: String, timeoutMs: Long = 15_000L, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var ready = false
        while (!ready && SystemClock.elapsedRealtime() < deadline) {
            compose.mainClock.advanceTimeByFrame()
            instrumentation.runOnMainSync { ready = predicate() }
            if (!ready) SystemClock.sleep(50L)
        }
        assertTrue(message, ready)
    }

    private fun activePlayer(): PlayerSession? = BackgroundPlaybackService::class.java
        .getDeclaredField("player").apply { isAccessible = true }.get(null) as? PlayerSession

    private fun mediaController(): MediaControllerCompat {
        val service = BackgroundPlaybackService::class.java
            .getDeclaredField("service").apply { isAccessible = true }.get(null)
        val session = BackgroundPlaybackService::class.java
            .getDeclaredField("mediaSession").apply { isAccessible = true }.get(service) as MediaSessionCompat
        return MediaControllerCompat(instrumentation.targetContext, session.sessionToken)
    }

    private class EpisodeServer(private val clip: File) : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val workers = Executors.newCachedThreadPool()
        val port get() = socket.localPort
        val playRequests = CopyOnWriteArrayList<String>()
        @Volatile var order = listOf(1, 2, 3)
        @Volatile var failedEpisode: String? = null
        private val acceptor = thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                workers.execute {
                    client.use {
                        it.soTimeout = 5_000
                        val reader = it.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        val target = requestLine.split(' ')[1]
                        while (!reader.readLine().isNullOrEmpty()) { /* headers */ }
                        val uri = Uri.parse("http://127.0.0.1$target")
                        val episode = uri.getQueryParameter("play")
                        val payload = if (episode != null) {
                            playRequests += episode
                            val url = if (episode == failedEpisode) "" else clip.toURI().toString()
                            JSONObject().put("parse", 0).put("url", url).toString()
                        } else {
                            val video = JSONObject().put("vod_id", "show").put("vod_name", "后台测试剧")
                                .put("vod_play_from", "test")
                                .put("vod_play_url", order.joinToString("#") { index -> "第${index}集${'$'}episode-$index" })
                            JSONObject().put("list", JSONArray().put(video)).toString()
                        }
                        val bytes = payload.toByteArray(Charsets.UTF_8)
                        it.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            write(bytes)
                            flush()
                        }
                    }
                }
            }
        }

        override fun close() {
            socket.close()
            workers.shutdownNow()
            acceptor.join(1_000L)
        }
    }
}
