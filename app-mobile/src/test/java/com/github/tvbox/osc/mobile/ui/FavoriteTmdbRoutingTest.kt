package com.github.tvbox.osc.mobile.ui

import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.isGenericPushTitle
import com.github.tvbox.osc.mobile.data.mergeFavoriteTmdbMetadata
import com.github.tvbox.osc.mobile.data.resolveVodDisplayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteTmdbRoutingTest {

    private fun sampleItem(
        id: String = "vod-1001",
        name: String = "测试剧集",
        sourceKey: String = "src_a",
    ) = VodItem(
        id = id,
        name = name,
        pic = "",
        note = "",
        year = 2025,
        type = "电视剧",
        area = "中国大陆",
        sourceKey = sourceKey,
        tag = "",
    )

    @Test fun resolvesTmdbWhenEnabledForNormalFavorite() {
        assertEquals(
            FavoriteTmdbRoute.Resolve,
            favoriteTmdbRoute(
                item = sampleItem(),
                tmdbConfigured = true,
                integrationEnabled = true,
                sourceMatchEnabled = true,
                isPushSource = false,
            ),
        )
        assertTrue(
            shouldResolveFavoriteTmdb(
                item = sampleItem(),
                tmdbConfigured = true,
                integrationEnabled = true,
                sourceMatchEnabled = true,
                isPushSource = false,
            ),
        )
    }

    @Test fun skipsTmdbWhenDisabledOrInvalidId() {
        assertEquals(FavoriteTmdbRoute.OpenVod, favoriteTmdbRoute(sampleItem(), false, true, true, false))
        assertEquals(FavoriteTmdbRoute.OpenVod, favoriteTmdbRoute(sampleItem(), true, false, true, false))
        assertEquals(FavoriteTmdbRoute.OpenVod, favoriteTmdbRoute(sampleItem(), true, true, false, false))
        assertEquals(FavoriteTmdbRoute.OpenVod, favoriteTmdbRoute(sampleItem(id = ""), true, true, true, false))
        assertEquals(FavoriteTmdbRoute.OpenVod, favoriteTmdbRoute(sampleItem(id = "msearch:abc"), true, true, true, false))
    }

    @Test fun pushFavoriteRoutesBySavedMatchAndTitle() {
        val defaultPush = sampleItem(id = "https://pan.quark.cn/s/demo", name = "推送播放", sourceKey = "push_agent")
        val rawUrlPush = sampleItem(id = "https://pan.quark.cn/s/demo", name = "https://pan.quark.cn/s/demo", sourceKey = "push_agent")
        val renamedPush = sampleItem(id = "https://pan.quark.cn/s/demo", name = "假面骑士麦斯", sourceKey = "push_agent")

        // 默认占位名且未匹配：允许弹窗时直接弹手动搜索 TMDB，开启静默跳过时直接播
        assertEquals(
            FavoriteTmdbRoute.PromptPushSearch,
            favoriteTmdbRoute(defaultPush, true, true, true, isPushSource = true, hasSavedMatch = false, allowMatchPrompt = true),
        )
        assertEquals(
            FavoriteTmdbRoute.PromptPushSearch,
            favoriteTmdbRoute(rawUrlPush, true, true, true, isPushSource = true, hasSavedMatch = false, allowMatchPrompt = true),
        )
        assertEquals(
            FavoriteTmdbRoute.OpenVod,
            favoriteTmdbRoute(defaultPush, true, true, true, isPushSource = true, hasSavedMatch = false, allowMatchPrompt = false),
        )
        assertFalse(shouldResolveFavoriteTmdb(defaultPush, true, true, true, isPushSource = true))

        // 已有保存的 TMDB 匹配：无论标题是否为占位名、是否静默跳过，都直接走 TMDB
        assertEquals(
            FavoriteTmdbRoute.Resolve,
            favoriteTmdbRoute(defaultPush, true, true, true, isPushSource = true, hasSavedMatch = true, allowMatchPrompt = false),
        )

        // 用户已重命名为真实片名：走正常 TMDB 匹配链
        assertEquals(
            FavoriteTmdbRoute.Resolve,
            favoriteTmdbRoute(renamedPush, true, true, true, isPushSource = true, hasSavedMatch = false, allowMatchPrompt = true),
        )

        // 关闭 TMDB 或关闭该站源匹配时，推送条目同样直接进入 VOD
        assertEquals(
            FavoriteTmdbRoute.OpenVod,
            favoriteTmdbRoute(defaultPush, false, true, true, isPushSource = true, hasSavedMatch = true, allowMatchPrompt = true),
        )
        assertEquals(
            FavoriteTmdbRoute.OpenVod,
            favoriteTmdbRoute(defaultPush, true, true, false, isPushSource = true, hasSavedMatch = true, allowMatchPrompt = true),
        )
    }

    @Test fun detectsGenericPushTitles() {
        assertTrue(isGenericPushTitle(""))
        assertTrue(isGenericPushTitle("   "))
        assertTrue(isGenericPushTitle("推送播放"))
        assertTrue(isGenericPushTitle("推送"))
        assertTrue(isGenericPushTitle("https://pan.quark.cn/s/123"))
        assertTrue(isGenericPushTitle("push://https://example.com/a.m3u8"))
        assertTrue(isGenericPushTitle("magnet:?xt=urn:btih:123"))
        assertFalse(isGenericPushTitle("假面骑士麦斯"))
        assertFalse(isGenericPushTitle("推送侠"))
    }

    @Test fun preservesCustomPushTitleOverGenericRemoteName() {
        assertEquals("假面骑士麦斯", resolveVodDisplayName("推送播放", "假面骑士麦斯", isPushSource = true))
        assertEquals("假面骑士麦斯", resolveVodDisplayName("", "假面骑士麦斯", isPushSource = true))
        assertEquals("网盘真实片名", resolveVodDisplayName("网盘真实片名", "推送播放", isPushSource = true))
        assertEquals("推送播放", resolveVodDisplayName("推送播放", "推送播放", isPushSource = true))
        assertEquals("原站源名", resolveVodDisplayName("原站源名", "收藏名", isPushSource = false))
    }

    @Test fun mergesFavoriteTmdbMetadataWithoutClobberingCustomNameOrSourcePic() {
        assertEquals(
            "假面骑士" to "https://image.tmdb.org/t/p/w500/a.jpg",
            mergeFavoriteTmdbMetadata(
                currentName = "推送播放",
                currentPic = "",
                tmdbTitle = "假面骑士",
                tmdbPosterUrl = "https://image.tmdb.org/t/p/w500/a.jpg",
            ),
        )
        assertEquals(
            "我的夸克合集" to "https://image.tmdb.org/t/p/w500/a.jpg",
            mergeFavoriteTmdbMetadata(
                currentName = "我的夸克合集",
                currentPic = "",
                tmdbTitle = "假面骑士",
                tmdbPosterUrl = "https://image.tmdb.org/t/p/w500/a.jpg",
            ),
        )
        assertEquals(
            "我的夸克合集" to "https://source.example/poster.jpg",
            mergeFavoriteTmdbMetadata(
                currentName = "我的夸克合集",
                currentPic = "https://source.example/poster.jpg",
                tmdbTitle = "假面骑士",
                tmdbPosterUrl = "https://image.tmdb.org/t/p/w500/a.jpg",
            ),
        )
        // 改绑 TMDB：之前自动回填的旧 TMDB 片名与海报同步更新
        assertEquals(
            "假面骑士新" to "https://image.tmdb.org/t/p/w500/b.jpg",
            mergeFavoriteTmdbMetadata(
                currentName = "假面骑士旧",
                currentPic = "https://image.tmdb.org/t/p/w500/a.jpg",
                tmdbTitle = "假面骑士新",
                tmdbPosterUrl = "https://image.tmdb.org/t/p/w500/b.jpg",
                previousTmdbTitle = "假面骑士旧",
                previousTmdbPosterUrl = "https://image.tmdb.org/t/p/w500/a.jpg",
            ),
        )
        // 改绑 TMDB：用户自己改过的片名不被覆盖
        assertEquals(
            "自定义收藏名" to "https://image.tmdb.org/t/p/w500/b.jpg",
            mergeFavoriteTmdbMetadata(
                currentName = "自定义收藏名",
                currentPic = "https://image.tmdb.org/t/p/w500/a.jpg",
                tmdbTitle = "假面骑士新",
                tmdbPosterUrl = "https://image.tmdb.org/t/p/w500/b.jpg",
                previousTmdbTitle = "假面骑士旧",
                previousTmdbPosterUrl = "https://image.tmdb.org/t/p/w500/a.jpg",
            ),
        )
    }
}
