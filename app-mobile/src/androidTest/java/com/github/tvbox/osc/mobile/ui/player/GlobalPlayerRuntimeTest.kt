package com.github.tvbox.osc.mobile.ui.player

import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.data.DetailTmdbInfo
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.PlayRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalPlayerRuntimeTest {
    private val entry = VodInfo().apply {
        id = "vod"
        sourceKey = "source"
        playIndex = 0
        watchedEpisodeName = "S01E01"
    }
    private val state = DetailUiState(
        info = DetailInfo(
            id = "vod", tid = "", name = "测试剧", pic = "", year = 2026,
            area = "", type = "电视剧", remarks = "", actor = "", director = "",
            content = "", sourceKey = "source", sourceName = "测试线路", historyApi = "history",
        ),
        // 用户已经点选下一集，但旧集的尾部进度仍必须归属 S01E01。
        episodeIndex = 1,
        tmdb = DetailTmdbInfo(42, false, "测试剧"),
    )
    private val media = PlayRequest(
        title = "测试剧 · S01E01",
        url = "https://example.test/1.mp4",
        headers = emptyMap(),
        historyApi = "history",
        historyEntry = entry,
    )

    @Test fun progressUsesTheEpisodeFromThePlaybackRequest() {
        val progress = requireNotNull(state.playbackProgress(media, 72_000, 120_000, completed = true))
        assertEquals("42", progress.tmdbId)
        assertEquals("测试剧", progress.title)
        assertEquals("S01E01", progress.episodeName)
        assertEquals(0, progress.episodeIndex)
        assertEquals(72_000L, progress.position)
        assertEquals(120_000L, progress.duration)
        assertTrue(progress.completed)
    }

    @Test fun mismatchWithTheCurrentDetailPageDropsTheCallback() {
        val staleMedia = media.copy(historyApi = "another-history")
        assertNull(state.playbackProgress(staleMedia, 72_000, 120_000, completed = false))
    }

    @Test fun normalProgressRemainsIncomplete() {
        val progress = requireNotNull(state.playbackProgress(media, 72_000, 120_000, completed = false))
        assertFalse(progress.completed)
    }
}
