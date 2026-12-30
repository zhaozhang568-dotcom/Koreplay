package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailViewModel
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbVodRef
import fi.iki.elonen.NanoHTTPD
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 真机端到端集成测试（不依赖前台 Activity 切换，覆盖真实 Room、DetailViewModel、
 * Push 解析源与 TmdbDetailViewModel 内联播放链路）。
 */
class FavoritePushIntegrationTest {
    private val store = ViewModelStore()
    private lateinit var server: FixtureServer
    private lateinit var sources: MutableMap<String, SourceBean>
    private lateinit var savedSources: Map<String, SourceBean>
    private var savedAutoPlay = false

    @Before fun setUp() {
        server = FixtureServer().apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }
        main {
            val field = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            sources = field.get(ApiConfig.get()) as MutableMap<String, SourceBean>
            savedSources = LinkedHashMap(sources)
            savedAutoPlay = PlaybackPrefs.autoPlay
            PlaybackPrefs.autoPlay = false
        }
    }

    @After fun tearDown() {
        main {
            store.clear()
            PlaybackPrefs.autoPlay = savedAutoPlay
            sources.clear()
            sources.putAll(savedSources)
        }
        server.stop()
    }

    @Test fun customPushNameSurvivesGenericSpiderTitleAndPersistsToFavorite() = runBlocking {
        val pushKey = "push_test_${UUID.randomUUID().toString().take(8)}"
        addPushSource(pushKey)
        val shareUrl = "https://pan.quark.cn/s/${UUID.randomUUID()}"
        server.reply = { req ->
            if (req.params.containsKey("play")) {
                JSONObject().put("url", "https://media.example/ep1.mp4").put("parse", 0).toString()
            } else {
                JSONObject().put(
                    "list",
                    JSONArray().put(
                        JSONObject()
                            .put("vod_id", shareUrl)
                            .put("vod_name", "推送播放")
                            .put("vod_play_from", "夸克原画")
                            .put("vod_play_url", "第01集\$quark-ep-1"),
                    ),
                ).toString()
            }
        }
        lateinit var detailVm: DetailViewModel
        try {
            main {
                detailVm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[DetailViewModel::class.java]
                detailVm.open(
                    VodItem(shareUrl, "假面骑士麦斯", "", "", 0, "", "", pushKey, ""),
                    "推送接收",
                    {},
                    {},
                )
            }
            await { detailVm.state.value.info != null }
            assertEquals("假面骑士麦斯", detailVm.state.value.info?.name)

            main { detailVm.toggleFavorite() }
            await { RoomDataManger.getVodCollect(pushKey, shareUrl) != null }
            val saved = requireNotNull(RoomDataManger.getVodCollect(pushKey, shareUrl))
            assertEquals("假面骑士麦斯", saved.name)

            // 在收藏页重命名后持久更新
            assertTrue(RoomDataManger.updateVodCollectName(saved.id, "假面骑士麦斯 4K"))
            assertEquals("假面骑士麦斯 4K", RoomDataManger.getVodCollect(pushKey, shareUrl)?.name)
        } finally {
            RoomDataManger.deleteVodCollect(pushKey, VodInfo().apply { id = shareUrl })
        }
    }

    @Test fun syncFavoriteFromTmdbMatchBackfillsGenericPushAndUpdatesOnRematch() = runBlocking {
        val genericId = "https://pan.quark.cn/s/${UUID.randomUUID()}"
        val customId = "https://pan.quark.cn/s/${UUID.randomUUID()}"
        val genericInfo = VodInfo().apply { id = genericId; name = "推送播放"; pic = ""; sourceKey = "push_agent" }
        val customInfo = VodInfo().apply { id = customId; name = "我的夸克合集"; pic = ""; sourceKey = "push_agent" }
        try {
            RoomDataManger.insertVodCollect("push_agent", genericInfo)
            RoomDataManger.insertVodCollect("push_agent", customInfo)
            lateinit var libraryVm: LibraryViewModel
            main { libraryVm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[LibraryViewModel::class.java] }

            val matchA = TmdbStore.SavedMatch(10001, false, "假面骑士A", "/posterA.jpg", null)
            main {
                libraryVm.syncFavoriteFromTmdbMatch("push_agent", genericId, matchA)
                libraryVm.syncFavoriteFromTmdbMatch("push_agent", customId, matchA)
            }
            val posterA = TmdbApi.getImageUrl("/posterA.jpg", "w500")
            await {
                RoomDataManger.getVodCollect("push_agent", genericId)?.name == "假面骑士A" &&
                    RoomDataManger.getVodCollect("push_agent", customId)?.pic == posterA
            }
            assertEquals(posterA, RoomDataManger.getVodCollect("push_agent", genericId)?.pic)
            assertEquals("我的夸克合集", RoomDataManger.getVodCollect("push_agent", customId)?.name)

            // 修改 TMDB 匹配到 B：自动填充的标题与海报跟随更新，用户自定义名保持不动
            val matchB = TmdbStore.SavedMatch(10002, false, "假面骑士B", "/posterB.jpg", null)
            main {
                libraryVm.syncFavoriteFromTmdbMatch("push_agent", genericId, matchB, previousMatch = matchA)
                libraryVm.syncFavoriteFromTmdbMatch("push_agent", customId, matchB, previousMatch = matchA)
            }
            val posterB = TmdbApi.getImageUrl("/posterB.jpg", "w500")
            await {
                RoomDataManger.getVodCollect("push_agent", genericId)?.name == "假面骑士B" &&
                    RoomDataManger.getVodCollect("push_agent", customId)?.pic == posterB
            }
            assertEquals(posterB, RoomDataManger.getVodCollect("push_agent", genericId)?.pic)
            assertEquals("我的夸克合集", RoomDataManger.getVodCollect("push_agent", customId)?.name)
        } finally {
            RoomDataManger.deleteVodCollect("push_agent", genericInfo)
            RoomDataManger.deleteVodCollect("push_agent", customInfo)
        }
    }

    @Test fun tmdbInlineVodLoadsAndResolvesBothSpiderPushAndDirectFallbackPush() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pushKey = "push_inline_${UUID.randomUUID().toString().take(8)}"
        addPushSource(pushKey)
        val shareUrl = "https://pan.quark.cn/s/${UUID.randomUUID()}"
        server.reply = { req ->
            when {
                req.params.containsKey("play") ->
                    JSONObject().put("url", "https://media.example/quark_1080p.mp4").put("parse", 0).toString()
                req.params["ids"] == shareUrl ->
                    JSONObject().put(
                        "list",
                        JSONArray().put(
                            JSONObject()
                                .put("vod_id", shareUrl)
                                .put("vod_name", "推送播放")
                                .put("vod_play_from", "夸克原画")
                                .put("vod_play_url", "第16集\$ep16-id"),
                        ),
                    ).toString()
                else -> "{\"list\":[]}"
            }
        }

        // 1. 网盘推送源在 TMDB 内联播放器下正常拉取线路、解析播放地址
        lateinit var tmdbVm: TmdbDetailViewModel
        main {
            tmdbVm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[TmdbDetailViewModel::class.java]
            tmdbVm.start(999001, false, TmdbVodRef(pushKey, shareUrl, "假面骑士麦斯", ""))
            tmdbVm.loadInlineVod()
        }
        await { tmdbVm.inline.value.sources.isNotEmpty() }
        assertEquals(listOf("夸克原画"), tmdbVm.inline.value.sources.map { it.flag })
        val payload = tmdbVm.consumeOrResolveInlinePlay(context, 0, 0)
        assertNotNull(payload)
        assertEquals("https://media.example/quark_1080p.mp4", payload?.request?.url)
        assertEquals("假面骑士麦斯", payload?.request?.historyEntry?.name)

        // 2. 推送源未解析而回退到 push_fallback 直链时，内联播放器也跟随 resolvedSourceKey 正常解析
        val directUrl = "https://media.example/direct_movie.mp4"
        main {
            tmdbVm.start(999002, true, TmdbVodRef(pushKey, directUrl, "直链电影", ""))
            tmdbVm.loadInlineVod()
        }
        await { tmdbVm.inline.value.sources.isNotEmpty() }
        assertEquals("push_fallback", tmdbVm.inline.value.resolvedSourceKey)
        val directPayload = tmdbVm.consumeOrResolveInlinePlay(context, 0, 0)
        assertNotNull(directPayload)
        assertEquals(directUrl, directPayload?.request?.url)
        assertEquals("直链电影", directPayload?.request?.historyEntry?.name)
    }

    private fun addPushSource(key: String) {
        val bean = SourceBean().apply {
            this.key = key
            name = "推送接收"
            type = 4
            api = "http://127.0.0.1:${server.listeningPort}/$key"
            setPush(1)
        }
        main { sources[key] = bean }
    }

    private suspend fun await(condition: () -> Boolean) = withTimeout(8_000) {
        while (!condition()) delay(25)
    }

    private fun main(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private data class Request(val path: String, val params: Map<String, String>)

    private class FixtureServer : NanoHTTPD("127.0.0.1", 0) {
        val requests = CopyOnWriteArrayList<Request>()
        @Volatile var reply: (Request) -> String = { "{\"list\":[]}" }
        override fun serve(session: IHTTPSession): Response {
            val request = Request(session.uri, session.parms.toMap())
            requests += request
            return newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", reply(request))
        }
    }
}
