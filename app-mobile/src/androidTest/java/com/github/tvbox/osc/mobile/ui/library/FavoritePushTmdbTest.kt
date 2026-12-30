package com.github.tvbox.osc.mobile.ui.library

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.FavoriteItem
import com.github.tvbox.osc.mobile.data.LibraryViewModel
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.push.PushDialog
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbMatchFailedSheet
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 竖屏真机 UI 端到端测试：单次 Activity 生命周期内顺序验证推送自定义名、
 * 推送 TMDB 手动匹配弹窗、收藏 Hero 菜单改名/匹配 TMDB 以及管理模式单选底栏布局。
 */
class FavoritePushTmdbTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private enum class Stage { PushDialog, PushTmdbPrompt, Favorite }

    @Test fun favoritePushRenameAndTmdbEndToEndUiOnPortrait() {
        val vodId = "https://pan.quark.cn/s/${UUID.randomUUID()}"
        val info = VodInfo().apply {
            id = vodId
            name = "推送播放"
            pic = ""
            sourceKey = "push_agent"
        }
        var stage by mutableStateOf(Stage.PushDialog)
        var pushSubmitted: Pair<String, String>? = null
        var promptSkipped = false
        var matchedTarget: FavoriteItem? = null

        try {
            RoomDataManger.insertVodCollect("push_agent", info)
            compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            compose.mainClock.autoAdvance = false
            compose.setContent {
                MaterialTheme {
                    when (stage) {
                        Stage.PushDialog -> PushDialog(
                            onDismiss = {},
                            onConfirm = { url, name -> pushSubmitted = url to name },
                            onLocalVideo = {},
                        )
                        Stage.PushTmdbPrompt -> TmdbMatchFailedSheet(
                            title = "推送播放",
                            sourceKey = "push_agent",
                            vodId = vodId,
                            pushManualPrompt = true,
                            onDismiss = {},
                            onSkip = { promptSkipped = true },
                            onMatched = { _, _ -> },
                        )
                        Stage.Favorite -> FavoriteScreen(
                            vm = ViewModelProvider(compose.activity)[LibraryViewModel::class.java],
                            onBack = {},
                            onOpenItem = {},
                            tmdbMatchAvailable = true,
                            onMatchTmdb = { matchedTarget = it },
                        )
                    }
                }
            }

            // 1. 推送弹窗：支持填写自定义名称
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("push-link-input").performTextInput("https://pan.quark.cn/s/demo123")
            compose.onNodeWithTag("push-name-input").performTextInput("假面骑士麦斯")
            compose.mainClock.advanceTimeBy(120)
            compose.onNodeWithText("播放").performClick()
            compose.mainClock.advanceTimeBy(200)
            assertEquals("https://pan.quark.cn/s/demo123" to "假面骑士麦斯", pushSubmitted)

            // 2. 推送收藏首次点击关联 TMDB 弹窗：直接播放 + 搜索 TMDB（空白输入，不带占位词「推送播放」）
            stage = Stage.PushTmdbPrompt
            compose.waitUntil(5_000) {
                compose.mainClock.advanceTimeBy(64)
                compose.onAllNodesWithText("关联 TMDB 影视信息").fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("tmdb-match-skip").assertIsDisplayed()
            compose.onNodeWithText("直接播放").assertIsDisplayed()
            compose.onNodeWithTag("tmdb-match-manual-search").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) {
                compose.mainClock.advanceTimeBy(64)
                compose.onAllNodesWithText("搜索 TMDB").fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(300)
            val searchNode = compose.onNodeWithTag("tmdb-search-input").assertIsDisplayed().fetchSemanticsNode()
            assertEquals("", searchNode.config[SemanticsProperties.EditableText].text)
            assertTrue(!promptSkipped)

            // 3. 收藏页 Hero 菜单：重命名（落库 + 界面刷新）+ 匹配 TMDB
            stage = Stage.Favorite
            compose.waitUntil(8_000) {
                compose.mainClock.advanceTimeBy(64)
                compose.onAllNodesWithText("查看详情").fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithTag("favorite-hero-more").assertIsDisplayed().performClick()
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithText("重命名").assertIsDisplayed().performClick()
            compose.mainClock.advanceTimeBy(300)
            compose.onNode(hasSetTextAction()).performTextReplacement("假面骑士麦斯")
            compose.mainClock.advanceTimeBy(120)
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(8_000) {
                compose.mainClock.advanceTimeBy(64)
                RoomDataManger.getVodCollect("push_agent", vodId)?.name == "假面骑士麦斯"
            }
            compose.waitUntil(8_000) {
                compose.mainClock.advanceTimeBy(64)
                compose.onAllNodesWithText("假面骑士麦斯").fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("favorite-hero-more").performClick()
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithText("匹配 TMDB").assertIsDisplayed().performClick()
            compose.mainClock.advanceTimeBy(200)
            assertEquals(vodId, matchedTarget?.vodId)
            assertEquals("假面骑士麦斯", matchedTarget?.name)

            // 4. 收藏页管理模式单选底栏：改名 / 换海报 / 匹配 TMDB 全部完整可见且不越出竖屏宽度
            compose.onNodeWithText("管理").performClick()
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithTag("favorite-grid").performScrollToNode(hasTestTag("favorite-card-$vodId"))
            compose.mainClock.advanceTimeBy(200)
            compose.onNodeWithTag("favorite-card-$vodId").performClick()
            compose.waitUntil(5_000) {
                compose.mainClock.advanceTimeBy(64)
                compose.onAllNodesWithText("改名").fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(400)
            val screenWidthDp = compose.activity.resources.configuration.screenWidthDp.toFloat()
            for (tag in listOf("selection-dock-rename", "selection-dock-cover", "selection-dock-tmdb")) {
                val bounds = compose.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
                assertTrue("$tag left out of bounds: $bounds", bounds.left.value >= 0f)
                assertTrue("$tag right out of bounds: $bounds (screen=$screenWidthDp)", bounds.right.value <= screenWidthDp + 1f)
            }
        } finally {
            RoomDataManger.deleteVodCollect("push_agent", info)
            TmdbStore.deleteSavedMatch("push_agent", vodId)
        }
    }
}
