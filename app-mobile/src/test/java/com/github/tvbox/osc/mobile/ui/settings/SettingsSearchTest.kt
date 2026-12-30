package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.mobile.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    @Test
    fun exactTitleRanksAheadOfLongerTitlesAndAliases() {
        val entries = listOf(
            SettingsSearchResult("默认内核", "播放设置", "EXO 视频解码") {},
            SettingsSearchResult("EXO 视频解码方式", "播放设置") {},
            SettingsSearchResult("EXO 视频解码", "播放设置") {},
        )

        assertEquals(entries.reversed(), searchSettings("　ｅｘｏ  视频解码　", entries))
    }

    @Test
    fun matchesMultipleTermsAcrossTitlePathAndKeywords() {
        val expected = SettingsSearchResult("自动画中画", "设置 › 播放设置", "PiP 小窗") {}
        val entries = listOf(
            expected,
            SettingsSearchResult("小窗控制按钮", "设置 › 播放设置") {},
            SettingsSearchResult("底部导航栏", "设置 › 个性化", "PiP") {},
        )

        assertEquals(listOf(expected), searchSettings("播放 pip 小窗", entries))
        assertTrue(searchSettings("找不到的内容", entries).isEmpty())
        assertTrue(searchSettings("　 ", entries).isEmpty())
    }

    @Test
    fun catalogRoutesNestedPagesAndNavigationPanels() {
        val episodeRules = settingsSearchLinks.getValue(Page.PlaybackSetting).single { it.title == "自定义规则" }
        assertEquals(Page.EpisodeRuleSetting, episodeRules.page)
        assertEquals("自定义规则", episodeRules.location?.anchor)

        val iconSize = settingsSearchLinks.getValue(Page.NavigationSetting).single { it.title == "图标大小" }
        assertEquals(NavSection.ICONS.name, iconSize.location?.section)
        assertEquals("图标大小", iconSize.location?.anchor)

        val playbackTitles = settingsSearchLinks.getValue(Page.PlaybackSetting).map { it.title }.toSet()
        assertTrue("站源健康排序" in playbackTitles)
        assertTrue("清除站源健康数据" in playbackTitles)
        assertTrue("播放失败自动换源" in playbackTitles)
        assertTrue("自动换源等待时间" in playbackTitles)

        val apiTitles = settingsSearchLinks.getValue(Page.ApiList).map { it.title }.toSet()
        assertTrue("恢复已删除的自定义站源" in apiTitles)
    }

    @Test
    fun highlightRangesMatchAcrossCaseAndFullWidthForms() {
        assertEquals(listOf(0..2, 6..7), findSearchHighlightRanges("EXO 视频解码", "　ｅｘｏ 解码"))
        assertEquals(listOf(0..5), findSearchHighlightRanges("WebDAV 备份与恢复", "webdav"))
        assertTrue(findSearchHighlightRanges("播放设置", "   ").isEmpty())
    }
}
