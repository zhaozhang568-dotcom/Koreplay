package com.github.tvbox.osc.mobile.ui.player

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.cache.CacheManager
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.ext.zhuiju.PlaybackSyncTest
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuNowPlaying
import com.github.tvbox.osc.mobile.extension.PlaybackListener
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import java.io.File
import java.nio.ByteBuffer
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Real Media3 decoder and queue transitions. No network source, tracking account or Room history. */
class PlayerCompletionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val short = File.createTempFile("completion-short", ".mp4", context.cacheDir)
    private val long = File.createTempFile("completion-long", ".mp4", context.cacheDir)
    private val series = long.nameWithoutExtension
    private val prefs = mapOf(
        HawkConfig.PLAY_TYPE to 2, HawkConfig.PLAY_SPEED to 1f,
        "mobile_resume_progress" to false, "mobile_auto_next" to true,
        "mobile_play_repeat" to "Order", "mobile_skip_outro_$series" to 0,
    )
    private val original = prefs.mapValues { Hawk.get<Any?>(it.key, null) }
    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private lateinit var player: PlayerSession
    private data class Event(val id: Int, val position: Long, val duration: Long, val completed: Boolean)
    private val events = mutableListOf<Event>()
    private val order = mutableListOf<String>()
    private var progressSink: ((PlayRequest, Long, Long, Boolean) -> Unit)? = null

    private fun episode(id: Int, clip: File = long) = PlayRequest(
        title = "$series · $id", url = clip.toURI().toString(), headers = emptyMap(),
        requestId = id, preloadEpisodeIndex = id - 1, historyApi = series,
        historyEntry = VodInfo().apply {
            this.id = series
            sourceKey = series
            name = series
            playFlag = "test"
            playIndex = id - 1
            watchedEpisodeName = "S01E0$id"
        },
        danmaku = """<i><d p="1,5,25,16777215,0,0,0,1">TEST</d></i>""",
    )

    private fun trackedState(selectedEpisode: Int = 1) = DetailUiState(
        info = DetailInfo(
            id = series, tid = "", name = series, pic = "", year = 2026,
            area = "", type = "电视剧", remarks = "", actor = "", director = "",
            content = "", sourceKey = series, sourceName = series, historyApi = series,
        ),
        episodeIndex = selectedEpisode,
    )

    @Before fun prepare() {
        instrumentation.context.assets.open("drama-preload-test.mp4").use { input -> short.outputStream().use(input::copyTo) }
        // Four passes over the silent 30s H.264 asset, preserving frame order and keyframes.
        val mux = MediaMuxer(long.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val data = ByteBuffer.allocateDirect(512 * 1024)
        val info = MediaCodec.BufferInfo()
        var track = -1
        try {
            repeat(4) { pass ->
                val input = MediaExtractor()
                try {
                    input.setDataSource(short.path)
                    input.selectTrack(0)
                    if (pass == 0) {
                        track = mux.addTrack(input.getTrackFormat(0))
                        mux.start()
                    }
                    do {
                        data.clear()
                        val size = input.readSampleData(data, 0)
                        if (size < 0) break
                        val sync = input.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                        info.set(0, size, pass * 30_000_000L + input.sampleTime, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        mux.writeSampleData(track, data, info)
                    } while (input.advance())
                } finally { input.release() }
            }
            mux.stop()
        } finally { mux.release() }
        prefs.forEach { (key, value) -> Hawk.put(key, value) }
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { activity ->
            player = PlayerSession(activity)
            activity.setContentView(player.host)
            player.onHistoryProgress = { media, position, duration ->
                events += Event(media.requestId, position, duration, false)
                progressSink?.invoke(media, position, duration, false)
            }
            player.onHistoryCompleted = { media, position, duration ->
                events += Event(media.requestId, position, duration, true)
                order += "completed-${media.requestId}"
                progressSink?.invoke(media, position, duration, true)
            }
            player.onCompleted = {
                order += "next"
                player.play(episode(2, short))
            }
            player.onSeamlessAdopted = { order += it }
        }
    }

    @After fun cleanup() {
        try {
            if (::scenario.isInitialized) scenario.use { if (::player.isInitialized) main { release() } }
        } finally {
            original.forEach { (key, value) -> if (value == null) Hawk.delete(key) else Hawk.put(key, value) }
            context.getSharedPreferences("watch_time", 0).edit().remove("total_watched_ms:$series").apply()
            for (file in listOf(short, long)) {
                val identity = series + '\u0000' + file.toURI().toString()
                CacheManager.delete("vod-progress:" + identity.encodeUtf8().sha256().hex(), 0L)
                file.delete()
            }
        }
    }

    private fun main(block: PlayerSession.() -> Unit) = instrumentation.runOnMainSync { player.block() }

    private fun await(condition: PlayerSession.() -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 12_000
        do {
            var ready = false
            main { ready = condition() }
            if (ready) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("state=${player.playState} ${player.position}/${player.duration} ${player.message} events=$events order=$order")
    }

    private fun start(
        intro: Int = 0,
        outro: Int = 0,
        auto: Boolean = true,
        queue: Boolean = false,
        clip: File = long,
        repeatOne: Boolean = false,
    ) {
        Hawk.put("mobile_skip_intro_$series", intro)
        Hawk.put("mobile_skip_outro_$series", outro)
        Hawk.put("mobile_auto_next", auto)
        if (repeatOne) Hawk.put("mobile_play_repeat", "One")
        main { play(episode(1, clip)) }
        await { videoView.isPlaying && position > 0 && duration > 0 }
        main {
            assertTrue("duration=$duration", duration in (if (clip == long) 119_000L..121_000L else 29_000L..31_000L))
            if (queue) assertTrue(queueSeamlessNext("adopted", episode(2, short), null, 0L))
        }
    }

    private fun checkCompletion(range: LongRange, vararg expected: String) = main {
        assertEquals(listOf("completed-1", *expected), order)
        val signal = events.single { it.completed }
        assertTrue(signal.toString(), signal.position in range)
        assertTrue(events.toString(), events.none { it.id == 2 && it.completed })
    }

    @Test fun naturalEndBeforeAutoAdvance() {
        start()
        main { seekTo(duration - 1500) }
        await { title.endsWith(" · 2") && videoView.isPlaying }
        checkCompletion(117_000L..121_000L, "next")
    }

    @Test fun legacyProgressCallbackStillReceivesNaturalCompletion() {
        start(auto = false)
        main {
            onHistoryCompleted = null
            seekTo(duration - 1500)
        }
        await { events.any { it.id == 1 && it.position >= 117_000L } }
        main {
            val event = events.last { it.id == 1 && it.position >= 117_000L }
            assertTrue(event.toString(), event.position in 117_000L..121_000L)
            assertFalse(event.completed)
            assertTrue(events.toString(), events.none { it.completed })
        }
    }

    @Test fun legacyProgressCallbackStillReceivesCreditsCompletion() {
        start(outro = 48, auto = false)
        main {
            onHistoryCompleted = null
            seekTo(71_000)
        }
        await { !videoView.isPlaying && events.any { it.id == 1 && it.position >= 71_500L } }
        main {
            val event = events.last { it.id == 1 && it.position >= 71_500L }
            assertTrue(event.toString(), event.position in 71_500L..74_000L)
            assertFalse(event.completed)
            assertTrue(events.toString(), events.none { it.completed })
        }
    }

    @Test fun shortClipStillReportsItsRealDuration() {
        start(auto = false, clip = short)
        main { seekTo(duration - 1500) }
        await { order.isNotEmpty() }
        checkCompletion(27_000L..31_000L)
        main { assertTrue(events.single { it.completed }.duration < 60_000) }
    }

    @Test fun creditsAtSixtyPercentWithAutoNextOff() {
        start(outro = 48, auto = false)
        main { seekTo(71_000) }
        await { order.isNotEmpty() && !videoView.isPlaying }
        checkCompletion(71_500L..74_000L)
    }

    @Test fun creditsAtSixtyPercentBeforeAutoAdvance() {
        start(outro = 48)
        main { seekTo(71_000) }
        await { title.endsWith(" · 2") && videoView.isPlaying }
        checkCompletion(71_500L..74_000L, "next")
    }

    @Test fun creditsAtSixtyPercentBeforeSeamlessAdvance() {
        start(outro = 48, queue = true)
        main { seekTo(71_000) }
        await { "adopted" in order && videoView.isPlaying }
        checkCompletion(71_500L..74_000L, "adopted")
    }

    @Test fun naturalSeamlessAdvance() {
        start(queue = true)
        main { seekTo(duration - 2000) }
        await { "adopted" in order && videoView.isPlaying }
        checkCompletion(117_000L..121_000L, "adopted")
    }

    @Test fun manualSeamlessNextAtSixtyPercentIsNotCompletion() {
        start(queue = true)
        main { seekTo(72_000) }
        await { position > 72_100 && videoView.isPlaying }
        main { assertTrue(trySeamlessNext(1)) }
        await { "adopted" in order && videoView.isPlaying }
        main {
            assertEquals(listOf("adopted"), order)
            assertTrue(events.toString(), events.last { it.id == 1 }.position in 72_000L..76_000L)
        }
    }

    @Test fun stoppingAtSixtyPercentSavesOnlyProgress() {
        start()
        main { seekTo(72_000) }
        await { position > 72_100 && videoView.isPlaying }
        main {
            stopForSwitch()
            assertTrue(order.isEmpty())
            assertTrue(events.toString(), events.last().position in 72_000L..76_000L)
        }
    }

    @Test fun oversizedOutroDoesNotAdvance() {
        start(outro = 180)
        await { position > 1100 }
        main { assertTrue(order.toString(), order.isEmpty()) }
    }

    @Test fun pausedNearTheEndDoesNotCompleteOrAdvance() {
        start(intro = 5, queue = true)
        main {
            pause()
            assertFalse(videoView.isPlaying)
            seekTo(duration - 100)
        }
        await { !videoView.isPlaying && position >= duration - 200 }
        SystemClock.sleep(1_000)
        main {
            assertTrue(order.toString(), order.isEmpty())
            assertTrue(events.toString(), events.none { it.completed })
        }
    }

    @Test fun repeatOneRestartsTheSameEpisodeAtCredits() {
        start(outro = 48, repeatOne = true)
        main { seekTo(71_000) }
        await { order.isNotEmpty() && position in 1L..5000L && videoView.isPlaying }
        checkCompletion(71_500L..74_000L)
    }

    @Test fun eightyPercentCreditsMarksTheActualEpisodeWithoutChangingPosition() {
        val listener = Class.forName("com.github.tvbox.osc.mobile.ext.zhuiju.PlaybackSync")
            .getDeclaredConstructor().apply { isAccessible = true }
            .newInstance() as PlaybackListener
        PlaybackSyncTest.withLocalFollow(series) {
            // 页面已经选中下一集，播放器事件仍应落在实际播放的 S01E01。
            val state = trackedState(selectedEpisode = 1)
            progressSink = { _, position, duration, completed ->
                // 使用与页面相同的请求归属转换，避免测试手工构造出正确集号。
                val media = episode(1, long)
                state.playbackProgress(media, position, duration, completed)?.let(listener::onProgress)
            }
            try {
                start(outro = 24, auto = false)
                var target = 0L
                main {
                    target = duration * 4 / 5
                    seekTo(target)
                }
                await { events.any { it.completed } && !videoView.isPlaying }
                val follow = requireNotNull(ZhuijuFollowStore.byKey(series))
                val state = requireNotNull(ZhuijuNowPlaying.state.value)
                assertTrue(follow.progress.isWatched(1, 1))
                assertFalse(follow.progress.isWatched(1, 2))
                assertEquals("S01E01", follow.lastPlay?.episodeName)
                assertEquals("S01E01", state.episodeText)
                assertTrue("fraction=${state.fraction}", state.fraction in 0.79f..0.81f)
                assertTrue("lastPlay=${follow.lastPlay}, target=$target", follow.lastPlay?.playPosition in target - 500L..target + 1_000L)
            } finally {
                progressSink = null
            }
        }
    }

    @Test fun pausedInsideCreditsWaitsForResumeAndMarksOnlyOnce() {
        val listener = Class.forName("com.github.tvbox.osc.mobile.ext.zhuiju.PlaybackSync")
            .getDeclaredConstructor().apply { isAccessible = true }
            .newInstance() as PlaybackListener
        PlaybackSyncTest.withLocalFollow(series) {
            val state = trackedState(selectedEpisode = 1)
            progressSink = { media, position, duration, completed ->
                state.playbackProgress(media, position, duration, completed)?.let(listener::onProgress)
            }
            try {
                start(outro = 48, auto = false)
                main {
                    pause()
                    assertFalse(videoView.isPlaying)
                    seekTo(74_000)
                }
                await { !videoView.isPlaying && position in 73_000L..76_000L }
                SystemClock.sleep(1_000)
                main {
                    assertFalse(ZhuijuFollowStore.byKey(series)!!.progress.hasAny)
                    assertTrue(events.toString(), events.none { it.completed })
                    play()
                }
                await { events.count { it.completed } == 1 && !videoView.isPlaying }
                SystemClock.sleep(600)
                main {
                    assertEquals(1, events.count { it.completed })
                    val follow = ZhuijuFollowStore.byKey(series)!!
                    assertTrue(follow.progress.isWatched(1, 1))
                    assertFalse(follow.progress.isWatched(1, 2))
                }
            } finally {
                progressSink = null
            }
        }
    }
}
