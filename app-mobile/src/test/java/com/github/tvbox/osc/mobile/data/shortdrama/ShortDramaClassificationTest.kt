package com.github.tvbox.osc.mobile.data.shortdrama

import com.github.tvbox.osc.bean.SourceBean
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortDramaClassificationTest {
    private fun source(name: String = "", category: String = "", genre: String = "") = SourceBean().apply {
        key = "test"
        this.name = name
        this.category = category
        this.genre = genre
    }

    @Test fun declaredCategoryOrGenreIsAutomatic() {
        assertTrue(ShortDramaRepository.isAutomatic(source(category = "短剧")))
        assertTrue(ShortDramaRepository.isAutomatic(source(category = " ShortDrama ")))
        assertTrue(ShortDramaRepository.isAutomatic(source(genre = "short_drama")))
    }

    @Test fun dramaNamesAndSeparateMarkersAreAutomatic() {
        assertTrue(ShortDramaRepository.isAutomatic(source(name = "短┃精选")))
        assertTrue(ShortDramaRepository.isAutomatic(source(name = "精彩短劇")))
        assertTrue(ShortDramaRepository.isAutomatic(source(name = "🍉短剧┃好看🍉")))
        assertTrue(ShortDramaRepository.isAutomatic(source(name = "🍉漫短┃小红🍉")))
        assertTrue(ShortDramaRepository.isAutomatic(source(name = "[短]红果")))
    }

    @Test fun unrelatedSourcesStayManual() {
        assertFalse(ShortDramaRepository.isAutomatic(source(name = "短视频")))
        assertFalse(ShortDramaRepository.isAutomatic(source(name = "短篇小说", category = "小说")))
        assertFalse(ShortDramaRepository.isAutomatic(source(name = "🍉漫剧┃小龙🍉")))
        assertFalse(ShortDramaRepository.isAutomatic(source(name = "红果")))
        assertFalse(ShortDramaRepository.isAutomatic(source(name = "红果", category = "电影", genre = "movie")))
    }
}
