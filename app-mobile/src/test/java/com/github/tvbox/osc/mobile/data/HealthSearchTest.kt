package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.AbsXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.mobile.data.health.SourceHealthRecord
import com.github.tvbox.osc.mobile.data.search.AggregatedSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 站源健康分 + 聚合搜索去重的纯逻辑单测（无 Android 依赖，可直接跑 JVM 测试）。 */
class HealthSearchTest {
    @Test fun failedRequestsAndValidEmptyListsAreDifferent() {
        assertEquals(null, (null as AbsXml?).searchVideos())
        val response = AbsXml()
        assertEquals(null, response.searchVideos())
        response.movie = Movie()
        assertTrue(response.searchVideos()?.isEmpty() == true)
        response.movie.videoList = arrayListOf()
        assertTrue(response.searchVideos()?.isEmpty() == true)
        response.searchFailed = true
        assertEquals(null, response.searchVideos())
    }


    // ---- 健康分 ----

    @Test fun noSampleIsNeutral() {
        assertEquals(50, SourceHealthRecord("k").score())
    }

    @Test fun longTermGoodSourceScoresHigh() {
        val r = SourceHealthRecord("k", searchRate = 1.0, detailRate = 1.0, playRate = 1.0,
            samples = 100, emaLatencyMs = 200, updatedAt = System.currentTimeMillis())
        assertTrue(r.score() >= 95)
    }

    @Test fun longTermBadSourceSinks() {
        val r = SourceHealthRecord("k", searchRate = 0.0, detailRate = 0.0, playRate = 0.0,
            samples = 100, emaLatencyMs = 9000, consecutiveFails = 5,
            updatedAt = System.currentTimeMillis())
        assertTrue(r.score() <= 5)
    }

    @Test fun singleSampleStaysNearNeutral() {
        val ok = SourceHealthRecord("k", searchRate = 1.0, samples = 1, emaLatencyMs = 200,
            updatedAt = System.currentTimeMillis())
        val bad = SourceHealthRecord("k", searchRate = 0.0, samples = 1, emaLatencyMs = 5000,
            consecutiveFails = 1, updatedAt = System.currentTimeMillis())
        assertTrue(ok.score() in 51..69)
        assertTrue(bad.score() in 31..49)
    }

    @Test fun playWeightBeatsSearchWeight() {
        val now = System.currentTimeMillis()
        val playOk = SourceHealthRecord("k", searchRate = 0.0, playRate = 1.0, samples = 50, updatedAt = now)
        val searchOk = SourceHealthRecord("k", searchRate = 1.0, playRate = 0.0, samples = 50, updatedAt = now)
        assertTrue(playOk.score() > searchOk.score())
    }

    // ---- 聚合去重 ----

    private fun item(id: String, name: String, note: String, year: Int, src: String, pic: String = "") =
        VodItem(id = id, name = name, pic = pic, note = note, year = year,
            type = "", area = "", sourceKey = src, tag = "")

    @Test fun sameWorkAcrossSourcesMerges() {
        val health = mapOf("good" to 90, "bad" to 20, "mid" to 50)
        val groups = AggregatedSearch.group(
            listOf(
                item("1", "庆余年 第二季", "更新至24集 4K", 2024, "good", "p"),
                item("2", "庆余年第二季", "更新至20集", 2024, "bad"),
                item("3", "庆余年 第2季 1080P", "全24集", 0, "mid", "p"),
                item("4", "庆余年 第一季", "全46集", 2019, "good", "p"),
            ),
            keyword = "庆余年",
            healthScore = { health[it] ?: 50 },
        )
        val top = groups.first()
        assertEquals(3, top.sourceCount)
        assertEquals("good", top.representative.sourceKey)
        assertEquals(24, top.maxEpisode)
        assertEquals("4K", top.bestQuality)
        assertTrue(groups.any { it.maxEpisode == 46 }) // 第一季独立成组
    }

    @Test fun folderEntriesNeverMerge() {
        val groups = AggregatedSearch.group(
            listOf(
                item("1", "庆余年", "", 2024, "a").copy(tag = "folder"),
                item("2", "庆余年", "更新至24集", 2024, "b"),
            ),
            keyword = "庆余年",
        )
        assertEquals(2, groups.size)
    }

    @Test fun sameTitleDifferentYearNeverMerges() {
        val groups = AggregatedSearch.group(
            listOf(
                item("1", "射雕英雄传", "", 1983, "a"),
                item("2", "射雕英雄传", "", 2017, "b"),
                item("3", "射雕英雄传", "", 0, "c"),
            ),
            keyword = "射雕英雄传",
        )
        assertEquals(3, groups.size) // 无年份多候选时自成一组，防串剧
    }

    @Test fun actionEntriesNeverHideEachOtherOrVideos() {
        val video = item("1", "测试", "", 2025, "a")
        val groups = AggregatedSearch.group(
            listOf(video, video.copy(id = "2", action = "open"), video.copy(id = "3", tag = "action"),
                video.copy(sourceKey = "config"), video.copy(sourceKey = "other")),
            "测试", actionSources = setOf("config"),
        )
        assertEquals(listOf(1, 1, 1, 2), groups.map { it.items.size }.sorted())
    }

    @Test fun ambiguousYearsStaySeparateRegardlessOfInputOrder() {
        val entries = listOf(0, 2000, 0, 2025, 2000).mapIndexed { i, year ->
            item("$i", "测试", "", year, "$i")
        }
        for (order in listOf(entries, entries.reversed())) {
            val groups = AggregatedSearch.group(order, "测试")
            assertEquals(3, groups.size)
            assertTrue(groups.all { it.items.map { v -> v.year }.distinct().size == 1 })
        }
    }

    @Test fun manyUnknownYearsJoinOnlyMatchingTitlesAndSeasons() {
        val entries = (1..2000).flatMap { i ->
            val v = item("$i", "测试$i 第二季", "", 0, "a")
            listOf(v, v.copy(sourceKey = "b", year = 2025), v.copy(name = "测试$i 第一季", sourceKey = "c"))
        }
        val groups = AggregatedSearch.group(entries, "测试")
        assertEquals(4000, groups.size)
        assertEquals(2000, groups.count { it.sourceCount == 2 })
    }
}
