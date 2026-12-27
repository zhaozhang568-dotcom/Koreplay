package com.github.tvbox.osc.mobile.ui.detail

import android.net.Uri
import com.github.tvbox.osc.mobile.data.PlaybackHistory
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.history.SharedHistoryPrefs
import com.github.tvbox.osc.mobile.data.history.SharedHistoryStore
import com.github.tvbox.osc.mobile.data.history.WorkIdentity
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.bean.VodInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.DetailViewModel
import com.orhanobut.hawk.Hawk
import com.github.tvbox.osc.mobile.data.EpisodeDisplayMode
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.loadEpisodeMetadata
import com.github.tvbox.osc.mobile.ui.TmdbPlayMeta
import kotlinx.coroutines.runBlocking
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.tmdb.TmdbResponseCache
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.github.tvbox.osc.viewmodel.SourceViewModel
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** 本地 HTTP 站源经过真实 SourceViewModel/解析器，再由 DetailViewModel 驱动页面。 */
class DetailDataTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val style = mutableStateOf(UiStyle.CLASSIC)
    private lateinit var vm: DetailViewModel
    private lateinit var server: FixtureServer
    private lateinit var sourceKey: String
    private lateinit var sources: MutableMap<String, SourceBean>

    private var previousEpisodeMode: String? = null
    private val pickedEpisodes = mutableListOf<Int>()

    @Before fun setUp() {
        previousEpisodeMode = Hawk.get<String?>("detailEpisodeDisplayMode", null)
        Hawk.put("detailEpisodeDisplayMode", EpisodeDisplayMode.SHORT.name)
        server = FixtureServer()
        sourceKey = "detail-data-test-${server.port}"
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val field = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            sources = field.get(ApiConfig.get()) as MutableMap<String, SourceBean>
            sources[sourceKey] = SourceBean().apply {
                key = sourceKey
                name = "详情测试站源"
                type = 4
                api = "http://127.0.0.1:${server.port}/api"
                ext = ""
            }
            vm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[DetailViewModel::class.java]
        }
    }

    @After fun tearDown() {
        previousEpisodeMode?.let { Hawk.put("detailEpisodeDisplayMode", it) } ?: Hawk.delete("detailEpisodeDisplayMode")
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            store.clear()
            sources.remove(sourceKey)
            SourceViewModel.clearSortCache(sourceKey)
        }
        server.close()
    }

    private var resumeTest = false

    private fun withResume(
        episode: Int = 1,
        position: Long = 42000,
        targetYear: Int = 2026,
        verify: (WorkIdentity) -> Unit,
    ) {
        val previousAuto = PlaybackPrefs.autoPlay
        val previousEnabled = SharedHistoryPrefs.enabled
        val title = "测试片名" + server.port
        val identity = WorkIdentity(null, title, 2026)
        try {
            resumeTest = true
            PlaybackPrefs.autoPlay = true
            SharedHistoryPrefs.enabled = true
            val info = VodInfo().apply {
                id = "origin"
                sourceKey = "source-a"
                name = title
                year = 2026
                playFlag = "A"
                playIndex = episode - 1
                watchedEpisodeName = "第" + episode + "集"
                watchedEpisodeIndex = episode - 1
                watchedEpisodeCount = 2
            }
            val request = PlayRequest(title, "http://127.0.0.1/test.mp4", emptyMap(),
                historyEntry = info, historyApi = "fixture", sharedSourceName = "测试源A")
            PlaybackHistory.Session(request).apply {
                start()
                save(position, 100000L)
            }
            runBlocking { PlaybackHistory.read("fixture", "source-a", "origin") }
            assertEquals(position, SharedHistoryStore.lookup(identity)?.progress?.positionMs)
            server.reply = { uri ->
                if (uri.getQueryParameter("play") != null) {
                    """{"parse":0,"url":"http://127.0.0.1:1/test.mp4"}"""
                } else payload(vod("self", title).put("vod_year", targetYear.toString()).put("vod_play_from", "B")
                    .put("vod_play_url", "EP01\$one#EP02\$two"))
            }
            verify(identity)
        } finally {
            PlaybackPrefs.autoPlay = previousAuto
            SharedHistoryPrefs.enabled = previousEnabled
        }
    }

    private fun awaitPosition(expected: Long) {
        compose.waitUntil(8000) { vm.state.value.inlinePlay != null && !vm.state.value.resolving }
        assertEquals(expected, vm.state.value.inlinePlay!!.startPositionMs)
    }

    @Test fun sharedUnconfirmedDoesNotSeek() = withResume {
        show()
        awaitPosition(0)
        assertTrue(vm.state.value.sharedResumeHint.isNotEmpty())
        compose.onNodeWithText("不是同一部").performClick()
        assertEquals(null, SharedHistoryStore.lookup(it))
    }

    @Test fun sharedConfirmedSeeksOnlyOnce() = withResume(2) {
        show()
        awaitPosition(0)
        compose.onNodeWithText("疑似同一部", substring = true).performClick()
        compose.waitUntil(8000) { vm.state.value.playingEpisodeIndex == 1 }
        awaitPosition(42000)
        assertTrue(vm.state.value.sharedResumeHint.isEmpty())
        assertTrue(SharedHistoryStore.lookup(it)!!.strong)
        compose.runOnIdle { vm.play(0) }
        compose.waitUntil(8000) { vm.state.value.playingEpisodeIndex == 0 }
        compose.runOnIdle { vm.play(1) }
        compose.waitUntil(8000) { vm.state.value.playingEpisodeIndex == 1 }
        awaitPosition(0)
    }

    @Test fun sharedDeletionAndConflictingTmdbIds() = withResume { identity ->
        val progress = SharedHistoryStore.lookup(identity)!!.progress.copy(updatedAt = System.currentTimeMillis() + 1)
        val movie = identity.copy(tmdbId = server.port.toLong(), movie = true)
        val origin = SharedHistoryStore.origin("fixture", "source-a", "origin")
        SharedHistoryStore.record(movie, progress, "A", origin)
        assertTrue(SharedHistoryStore.lookup(movie)!!.strong)
        assertEquals(null, SharedHistoryStore.lookup(movie.copy(movie = false)))
        assertEquals(null, SharedHistoryStore.lookup(movie.copy(tmdbId = movie.tmdbId!! + 1)))
        SharedHistoryStore.remove("other")
        assertEquals(progress, SharedHistoryStore.lookup(movie)?.progress)
        SharedHistoryStore.remove("fixture", "source-a", "origin")
        assertEquals(null, SharedHistoryStore.lookup(movie))
        assertEquals(null, SharedHistoryStore.lookup(identity))
    }

    @Test fun sharedDifferentYearStartsFromZero() = withResume(targetYear = 1990) {
        show()
        awaitPosition(0)
        assertTrue(vm.state.value.sharedResumeHint.isEmpty())
    }

    @Test fun sharedDisabledSkipsResume() = withResume {
        SharedHistoryPrefs.enabled = false
        show()
        awaitPosition(0)
        assertTrue(vm.state.value.sharedResumeHint.isEmpty())
    }

    @Test fun sharedFinishedStartsNextEpisode() = withResume(position = 96000) {
        SharedHistoryStore.confirmWeak(it)
        show()
        awaitPosition(0)
        assertEquals(1, vm.state.value.playingEpisodeIndex)
    }

    private fun show() {
        compose.setContent {
            val state by vm.state.collectAsState()
            MaterialTheme {
                CompositionLocalProvider(LocalThemeConfig provides LocalThemeConfig.current.copy(uiStyle = style.value)) {
                    DetailScreen(
                        state = state, showKey = sourceKey, onBack = {}, onRetry = vm::retry,
                        onSelectSource = vm::selectSource, onSelectEpisode = vm::selectEpisode,
                        onPlay = { if (resumeTest) vm.play(it) else pickedEpisodes += it },
                        onConfirmSharedResume = vm::confirmSharedResume,
                        onRejectSharedResume = vm::rejectSharedResume,
                        onToggleReversed = vm::toggleReversed,
                        onToggleEpisodeLayout = vm::toggleEpisodeLayout,
                        onToggleSummary = vm::toggleSummary,
                        onLoadRecommend = vm::loadRecommend, onQuickSearch = vm::quickSearchMulti,
                        onOpenItem = {},
                    )
                }
            }
        }
        compose.runOnIdle {
            vm.open(VodItem("self", "测试片名", "", "", 2026, "电视剧", "中国", sourceKey, ""), "详情测试站源", onReady = {}, onError = {})
        }
        compose.waitUntil(8_000) { !vm.state.value.detailLoading && vm.state.value.info?.content == "完整简介" }
    }

    @Test fun missingCategoryUsesHomeRecommendationAndExcludesSelf() {
        server.reply = { uri ->
            if (uri.getQueryParameter("ids") != null) payload(vod("self", "测试片名"))
            else JSONObject(payload(vod("self", "测试片名"), vod("rec", "首页推荐影片")))
                .put("class", JSONArray().put(JSONObject().put("type_id", "drama").put("type_name", "电视剧"))).toString()
        }
        show()
        compose.onNodeWithTag("detailTab3").performClick()
        compose.waitUntil(8_000) { vm.state.value.recommend.isNotEmpty() }
        assertFalse(vm.state.value.recommendLoading)
        assertEquals(listOf("rec"), vm.state.value.recommend.map { it.id })
        compose.onNodeWithText("首页推荐影片").assertIsDisplayed()
        assertTrue(server.requests.none { it.getQueryParameter("t") == "0" || it.getQueryParameter("t") == "self" })
    }

    @Test fun emptyHomeFallsBackToActualStringCategory() {
        server.reply = { uri ->
            when {
                uri.getQueryParameter("ids") != null -> payload(vod("self", "测试片名"))
                uri.getQueryParameter("t") == "drama-list" -> payload(vod("category-rec", "分类推荐影片"))
                else -> JSONObject(payload()).put("class", JSONArray().put(
                    JSONObject().put("type_id", "drama-list").put("type_name", "电视剧"),
                )).toString()
            }
        }
        show()
        compose.onNodeWithTag("detailTab3").performClick()
        compose.waitUntil(8_000) { vm.state.value.recommend.isNotEmpty() }
        compose.onNodeWithText("分类推荐影片").assertIsDisplayed()
        assertTrue(server.requests.any { it.getQueryParameter("t") == "drama-list" })
    }

    @Test fun successfulQuickSearchReachesLiveDataAndPosterGrid() {
        server.reply = { uri ->
            if (uri.getQueryParameter("wd") != null) payload(vod("search", "快搜结果影片"))
            else payload(vod("self", "测试片名"))
        }
        show()
        compose.onNodeWithTag("detailTab4").performClick()
        compose.waitUntil(8_000) { vm.state.value.searchResults.isNotEmpty() }
        assertFalse(vm.state.value.searchLoading)
        compose.onNodeWithText("快搜结果影片").assertIsDisplayed()
        assertTrue(server.requests.any { it.getQueryParameter("quick") == "true" })
        assertTrue(server.requests.none { it.getQueryParameter("quick") == "false" })
    }

    @Test fun emptyQuickSearchFallsBackToFullSearchWithCorrectChineseKeyword() {
        server.reply = { uri ->
            when {
                uri.getQueryParameter("quick") == "true" -> payload()
                uri.getQueryParameter("quick") == "false" -> payload(vod("full", "完整搜索结果"))
                else -> payload(vod("self", "测试片名"))
            }
        }
        show()
        compose.onNodeWithTag("detailTab4").performClick()
        compose.waitUntil(8_000) { vm.state.value.searchResults.isNotEmpty() }
        compose.onNodeWithText("完整搜索结果").assertIsDisplayed()
        val searches = server.requests.filter { it.getQueryParameter("wd") != null }
        assertEquals(listOf("true", "false"), searches.map { it.getQueryParameter("quick") })
        assertTrue(searches.all { it.getQueryParameter("wd") == "测试片名" })
    }

    @Test fun sharedTmdbResumesAcrossDifferentTitles() {
        val autoPlay = PlaybackPrefs.autoPlay
        val enabled = SharedHistoryPrefs.enabled
        try {
            PlaybackPrefs.autoPlay = true
            SharedHistoryPrefs.enabled = true
            withMatchedSeries(seedResume = true) {
                awaitPosition(42000)
                assertEquals(1, vm.state.value.playingEpisodeIndex)
                assertTrue(vm.state.value.sharedResumeHint.isEmpty())
            }
        } finally {
            PlaybackPrefs.autoPlay = autoPlay
            SharedHistoryPrefs.enabled = enabled
        }
    }

    private fun withMatchedSeries(
        seasonGate: CountDownLatch? = null,
        failFirst: Boolean = false,
        seedResume: Boolean = false,
        verify: (String) -> Unit,
    ) {
        val failSeason = AtomicBoolean(failFirst)
        val tvId = kotlin.random.Random.nextInt(1_000_000_000, Int.MAX_VALUE)
        val seasonPath = "/3/tv/$tvId/season/1"
        val oldToken = TmdbStore.accessToken
        val oldProxy = TmdbStore.apiProxy
        val oldEnabled = TmdbStore.integrationEnabled
        try {
            TmdbStore.apiProxy = "http://127.0.0.1:${server.port}"
            TmdbStore.accessToken = "local-fixture"
            TmdbStore.integrationEnabled = true
            TmdbStore.saveMatch(sourceKey, "self", TmdbStore.SavedMatch(tvId, false, "测试剧", null, null))
            if (seedResume) {
                SharedHistoryStore.record(
                    WorkIdentity(tvId.toLong(), "另一个译名", 2026),
                    com.github.tvbox.osc.mobile.data.history.SharedProgress(2, 42000, 100000, System.currentTimeMillis()),
                    "测试源A",
                )
            }
            val first = "档案 S01E01 4K\$one#档案 S01E02 4K\$two"
            val second = "第2集\$two#第1集\$one"
            server.reply = { uri ->
                when (uri.path) {
                    "/api" -> if (seedResume && uri.getQueryParameter("play") != null) {
                        """{"parse":0,"url":"http://127.0.0.1:1/test.mp4"}"""
                    } else payload(vod("self", "测试片名").put("vod_play_from", "A\$\$\$B")
                        .put("vod_play_url", "$first\$\$\$$second")
                        .put("vod_flags", JSONArray("""[{"flag":"A","episodes":[{"name":"档案 S01E01 4K","url":"one","subtitle":"站源自己的简介"},{"name":"档案 S01E02 4K","url":"two"}]}]""")))
                    "/3/tv/$tvId" -> """{"seasons":[{"season_number":1,"episode_count":2}]}"""
                    seasonPath -> {
                        seasonGate?.await(8, TimeUnit.SECONDS)
                        if (failSeason.getAndSet(false)) "invalid fixture response" else """{"season_number":1,"episodes":[{"season_number":1,"episode_number":1,"name":"初次相遇","overview":"两人于车站重逢。"},{"season_number":1,"episode_number":2,"name":"重逢"}]}"""
                    }
                    else -> "{}"
                }
            }
            show()
            verify(seasonPath)
        } finally {
            seasonGate?.countDown()
            TmdbStore.deleteSavedMatch(sourceKey, "self")
            TmdbStore.integrationEnabled = oldEnabled
            TmdbStore.accessToken = oldToken
            TmdbStore.apiProxy = oldProxy
        }
    }

    private fun awaitTitles(vararg titles: String) = compose.waitUntil(5_000) {
        vm.state.value.episodeMeta.map { it?.name } == titles.toList()
    }

    @Test fun episodeButtonCyclesThreeDistinctDisplaysInBothThemes() = withMatchedSeries {
        awaitTitles("初次相遇", "重逢")
        fun cell(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("detailEpisodeViewport")))
        assertEquals("站源自己的简介", vm.state.value.currentSource!!.episodes.first().displaySubtitle)
        for (theme in listOf(UiStyle.CLASSIC, UiStyle.MODERN)) {
            compose.runOnIdle { style.value = theme }
            cell("第1集").assertIsDisplayed().performClick()
            cell("档案 S01E01 4K").assertDoesNotExist()
            cell("第1集 · 初次相遇").assertDoesNotExist()
            cell("两人于车站重逢。").assertDoesNotExist()
            compose.onNodeWithContentDescription("切换为源集名").performClick()
            cell("档案 S01E01 4K").assertIsDisplayed().performClick()
            cell("站源自己的简介").assertDoesNotExist()
            cell("第1集").assertDoesNotExist()
            cell("第1集 · 初次相遇").assertDoesNotExist()
            cell("两人于车站重逢。").assertDoesNotExist()
            compose.onNodeWithContentDescription("切换为TMDB 分集资料").performClick()
            cell("第1集 · 初次相遇").assertIsDisplayed().performClick()
            cell("两人于车站重逢。").assertIsDisplayed()
            cell("站源自己的简介").assertDoesNotExist()
            cell("档案 S01E01 4K").assertDoesNotExist()
            compose.onNodeWithContentDescription("切换为短集名").performClick()
            cell("第1集").assertIsDisplayed()
        }
        assertEquals(List(6) { 0 }, pickedEpisodes)
    }

    @Test fun legacyGridAndListPreferencesKeepTheirDisplayOnUpgrade() {
        val previousGrid = Hawk.get<Boolean?>("detailEpisodeGrid", null)
        try {
            Hawk.delete("detailEpisodeDisplayMode")
            for (grid in listOf(true, false)) {
                Hawk.put("detailEpisodeGrid", grid)
                val fresh = ViewModelStore()
                compose.runOnIdle {
                    try {
                        val state = ViewModelProvider(fresh, ViewModelProvider.NewInstanceFactory())[DetailViewModel::class.java].state.value
                        assertEquals(if (grid) EpisodeDisplayMode.SHORT else EpisodeDisplayMode.TMDB, state.episodeDisplayMode.visible(true))
                        assertEquals(if (grid) EpisodeDisplayMode.SHORT else EpisodeDisplayMode.SOURCE, state.episodeDisplayMode.visible(false))
                    } finally { fresh.clear() }
                }
            }
        } finally {
            if (previousGrid == null) Hawk.delete("detailEpisodeGrid") else Hawk.put("detailEpisodeGrid", previousGrid)
        }
    }

    @Test fun unmatchedEpisodesSkipTmdbAndKeepTheSelectedModeOnReopen() {
        server.reply = { payload(vod("self", "测试片名").put("vod_play_from", "A")
            .put("vod_play_url", "番外幕后故事\$one")) }
        show()
        compose.onNodeWithContentDescription("切换为源集名").performClick()
        compose.onNodeWithText("番外幕后故事").assertIsDisplayed()
        compose.runOnIdle {
            vm.close()
            vm.open(VodItem("self", "测试片名", "", "", 2026, "电视剧", "", sourceKey, ""), "测试站源", {}, {})
        }
        compose.waitUntil(5_000) { !vm.state.value.detailLoading && vm.state.value.sources.isNotEmpty() }
        compose.onNodeWithText("番外幕后故事").assertIsDisplayed()
        val nextStore = ViewModelStore()
        compose.runOnIdle {
            try {
                val reopened = ViewModelProvider(nextStore, ViewModelProvider.NewInstanceFactory())[DetailViewModel::class.java]
                assertEquals(EpisodeDisplayMode.SOURCE, reopened.state.value.episodeDisplayMode)
            } finally { nextStore.clear() }
        }
        compose.onNodeWithContentDescription("切换为短集名").performClick()
        compose.onNodeWithText("第1集").assertIsDisplayed()
    }

    @Test fun reopeningRestoresEpisodeTitlesWithoutAnotherSeasonRequest() = withMatchedSeries { path ->
        awaitTitles("初次相遇", "重逢")
        compose.runOnIdle { vm.close() }
        TmdbResponseCache.dropMemory()
        compose.runOnIdle {
            vm.open(VodItem("self", "测试片名", "", "", 2026, "电视剧", "", sourceKey, ""), "测试站源", {}, {})
        }
        awaitTitles("初次相遇", "重逢")
        assertEquals(1, server.requests.count { it.path == path })
    }

    @Test fun failedSeasonCanBeRetriedOnTheSameDetail() = withMatchedSeries(failFirst = true) { path ->
        compose.waitUntil(5_000) { server.requests.any { it.path == path } }
        val job = DetailViewModel::class.java.getDeclaredField("episodeMetaJob").apply { isAccessible = true }
        compose.waitUntil(5_000) { (job.get(vm) as? kotlinx.coroutines.Job)?.isCompleted == true }
        assertTrue(vm.state.value.episodeMeta.isEmpty())
        compose.runOnIdle { vm.retry() }
        awaitTitles("初次相遇", "重逢")
        assertEquals(2, server.requests.count { it.path == path })
    }

    @Test fun switchingLinesBeforeTheSeasonArrivesUsesTheNewEpisodeOrder() {
        val gate = CountDownLatch(1)
        withMatchedSeries(gate) { path ->
            compose.waitUntil(5_000) { server.requests.any { it.path == path } }
            compose.runOnIdle { vm.selectSource(1) }
            gate.countDown()
            awaitTitles("重逢", "初次相遇")
        }
    }

    @Test fun equalEpisodeNumbersInDifferentSeasonsKeepTheirOwnTitles() = withMatchedSeries {
        awaitTitles("初次相遇", "重逢")
        val tvId = kotlin.random.Random.nextInt(500_000_000, 900_000_000)
        server.reply = { uri ->
            if (uri.path == "/3/tv/$tvId") {
                """{"seasons":[{"season_number":1,"episode_count":2},{"season_number":2,"episode_count":2}]}"""
            } else {
                val season = uri.lastPathSegment?.toIntOrNull() ?: 0
                val episodes = JSONArray((1..2).map { n -> JSONObject().put("episode_number", n).put("name", "$season-$n") })
                JSONObject().put("episodes", episodes).toString()
            }
        }
        fun names(vararg names: String) = runBlocking {
            loadEpisodeMetadata(tvId, PlaySource("线路", names.map { Episode(it, it) }), "测试剧").map { it?.name }
        }
        assertEquals(listOf("2-1", "1-1", null), names("S02E01", "S01E01", "S02E08"))
        assertEquals(listOf("2-2", "2-1", "1-2", "1-1"), names("第4集", "第3集", "第2集", "第1集"))
        assertTrue(names("第1集", "第2集").isEmpty())
    }

    @Test fun explicitBindingSurvivesReturningThroughTheSourceDetail() = withMatchedSeries {
        awaitTitles("初次相遇", "重逢")
        val tvId = checkNotNull(vm.state.value.tmdb).tmdbId
        val item = VodItem("self", "站源片名", "", "", 2026, "电视剧", "", sourceKey, "")
        TmdbStore.deleteSavedMatch(sourceKey, item.id)
        val meta = TmdbPlayMeta(tvId, false, "手动匹配的片名", null, null, null, null, null, "")
        compose.runOnIdle { vm.openWithTmdb(item, "测试站源", meta, {}, {}) }
        awaitTitles("初次相遇", "重逢")
        compose.runOnIdle { vm.close(); vm.open(item, "测试站源", {}, {}) }
        awaitTitles("初次相遇", "重逢")
        assertEquals(meta.title, vm.state.value.tmdb?.title)
    }

    private fun vod(id: String, title: String) = JSONObject().put("vod_id", id).put("vod_name", title)
        .put("vod_content", "完整简介").put("type_name", "电视剧")
        .put("vod_actor", "演员").put("vod_director", "导演").put("vod_year", "2026")

    private fun payload(vararg videos: JSONObject) = JSONObject().put("list", JSONArray(videos.toList()))
        .put("page", 1).put("pagecount", 1).toString()

    private class FixtureServer : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val workers = Executors.newCachedThreadPool()
        val port get() = socket.localPort
        val requests = CopyOnWriteArrayList<Uri>()
        @Volatile var reply: (Uri) -> String = { "{\"list\":[]}" }
        private val acceptor = thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                workers.execute {
                    client.use {
                        it.soTimeout = 5_000
                        val reader = it.getInputStream().bufferedReader()
                        val target = reader.readLine().split(' ')[1]
                        while (!reader.readLine().isNullOrEmpty()) { /* headers */ }
                        val uri = Uri.parse("http://127.0.0.1$target")
                        requests += uri
                        val bytes = reply(uri).toByteArray(Charsets.UTF_8)
                        val output = it.getOutputStream()
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        output.write(bytes)
                        output.flush()
                    }
                }
            }
        }
        override fun close() {
            socket.close()
            workers.shutdownNow()
            acceptor.join(1_000)
        }
    }
}
