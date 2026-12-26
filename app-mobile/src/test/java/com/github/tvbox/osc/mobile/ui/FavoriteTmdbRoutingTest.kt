package com.github.tvbox.osc.mobile.ui

import com.github.tvbox.osc.mobile.data.VodItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteTmdbRoutingTest {

    private fun sampleItem(id: String = "vod-1001", sourceKey: String = "src_a") = VodItem(
        id = id,
        name = "测试剧集",
        pic = "",
        note = "",
        year = 2025,
        type = "电视剧",
        area = "中国大陆",
        sourceKey = sourceKey,
        tag = "",
    )

    @Test fun resolvesTmdbWhenEnabledForNormalFavorite() {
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

    @Test fun skipsTmdbWhenDisabledOrPushOrInvalidId() {
        assertFalse(shouldResolveFavoriteTmdb(sampleItem(), false, true, true, false))
        assertFalse(shouldResolveFavoriteTmdb(sampleItem(), true, false, true, false))
        assertFalse(shouldResolveFavoriteTmdb(sampleItem(), true, true, false, false))
        assertFalse(shouldResolveFavoriteTmdb(sampleItem(), true, true, true, true))
        assertFalse(shouldResolveFavoriteTmdb(sampleItem(id = ""), true, true, true, false))
        assertFalse(shouldResolveFavoriteTmdb(sampleItem(id = "msearch:abc"), true, true, true, false))
    }
}
