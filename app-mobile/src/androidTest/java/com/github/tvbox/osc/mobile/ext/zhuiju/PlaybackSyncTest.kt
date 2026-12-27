package com.github.tvbox.osc.mobile.ext.zhuiju

import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuNowPlaying
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth
import com.github.tvbox.osc.mobile.extension.PlaybackListener
import com.github.tvbox.osc.mobile.extension.PlaybackProgress
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test

class PlaybackSyncTest {
    private val key = "playback-test-${UUID.randomUUID()}"
    private val listener = Class.forName("com.github.tvbox.osc.mobile.ext.zhuiju.PlaybackSync")
        .getDeclaredConstructor().apply { isAccessible = true }.newInstance() as PlaybackListener

    private fun localFollow(test: () -> Unit) = withLocalFollow(key, test)

    private fun report(position: Long, duration: Long = 100_000, ended: Boolean = false, name: String = "S01E03") {
        listener.onProgress(PlaybackProgress(
            tmdbId = null, title = key, sourceKey = key, sourceName = key, vodId = key, pic = "",
            episodeName = name, episodeIndex = 2, position = position, duration = duration,
        ).apply { if (ended) completed = true })
        assertEquals(key, ZhuijuNowPlaying.state.value?.followKey)
    }

    private fun follow() = requireNotNull(ZhuijuFollowStore.byKey(key))

    @Test fun switchingEpisodesImmediatelySavesTheNewPosition() = localFollow {
        report(60_000)
        report(80_000, ended = true, name = "S01E04")
        assertFalse(follow().progress.isWatched(1, 3))
        assertTrue(follow().progress.isWatched(1, 4))
        assertEquals("S01E04", follow().lastPlay?.episodeName)
        assertEquals(80_000L, follow().lastPlay?.playPosition)
    }

    @Test fun completionWithinTheThrottleWindowStillSavesItsPosition() = localFollow {
        report(60_000)
        report(64_000)
        assertEquals(60_000L, follow().lastPlay?.playPosition)
        report(80_000, ended = true)
        assertEquals("S01E03", follow().lastPlay?.episodeName)
        assertEquals(80_000L, follow().lastPlay?.playPosition)
    }

    companion object {
        internal fun withLocalFollow(key: String, test: () -> Unit) {
            // A connected account would enqueue real history. Never sign out or clear the user's data.
            synchronized(TraktAuth) {
                assumeFalse("Requires offline tracking", TraktAuth.isConnected)
                val previous = ZhuijuNowPlaying.state.value
                val now = System.currentTimeMillis()
                try {
                    ZhuijuFollowStore.upsert(ZhuijuFollow(key, key, addedAt = now, updatedAt = now), fromSync = true)
                    test()
                } finally {
                    ZhuijuFollowStore.remove(key, fromSync = true)
                    if (ZhuijuNowPlaying.state.value?.followKey == key) {
                        @Suppress("UNCHECKED_CAST")
                        val state = ZhuijuNowPlaying::class.java.getDeclaredField("_state")
                            .apply { isAccessible = true }.get(null) as MutableStateFlow<ZhuijuNowPlaying.State?>
                        state.value = previous
                    }
                }
            }
        }
    }

    @Test fun sixtyPercentExitDoesNotMarkButCompletionDoes() = localFollow {
        report(60_000)
        assertFalse(follow().progress.hasAny)
        report(60_000, ended = true)
        assertTrue(follow().progress.isWatched(1, 3))
        assertFalse(follow().progress.isWatched(1, 4))
        assertEquals(0.6f, requireNotNull(ZhuijuNowPlaying.state.value).fraction, 0.0001f)
        assertTrue(requireNotNull(ZhuijuNowPlaying.state.value).marked)
    }

    @Test fun normalPlaybackStillRequiresEightyFivePercent() = localFollow {
        report(84_999)
        assertFalse(follow().progress.hasAny)
        report(85_000)
        assertTrue(follow().progress.isWatched(1, 3))
    }

    @Test fun minimumDurationAppliesEvenWhenFinished() = localFollow {
        report(59_999, duration = 59_999, ended = true)
        assertFalse(follow().progress.hasAny)
        report(36_000, duration = 60_000, ended = true)
        assertTrue(follow().progress.isWatched(1, 3))
    }

    @Test fun duplicateCompletionRespectsManualUncheckAndNewEpisode() = localFollow {
        report(60_000, ended = true)
        assertTrue(follow().progress.isWatched(1, 3))
        ZhuijuFollowStore.setWatched(key, 1, listOf(3), false)
        report(60_000, ended = true)
        assertFalse(follow().progress.hasAny)
        report(60_000, ended = true, name = "S01E04")
        assertTrue(follow().progress.isWatched(1, 4))
        assertFalse(follow().progress.isWatched(1, 3))
    }

    @Test fun unmatchedEpisodesAndSpecialsRemainUnmarked() = localFollow {
        for (name in listOf("花絮", "S00E03", "第3集")) {
            report(100_000, ended = true, name = name)
            assertFalse(follow().progress.hasAny)
            assertNull(ZhuijuNowPlaying.state.value?.episode)
        }
    }
}
