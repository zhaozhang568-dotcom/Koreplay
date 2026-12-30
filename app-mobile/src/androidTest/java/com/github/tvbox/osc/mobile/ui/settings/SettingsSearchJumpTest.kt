package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsSearchJumpTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun searchExpandsInPlaceAndBackClosesEvenAnEmptyField() {
        rule.setContent {
            SettingsScreen(
                onOpenPage = { _, _ -> },
                onExtensionEntry = { _, _ -> },
                onAbout = {},
                onPluginManager = {},
            )
        }
        val search = rule.onNodeWithContentDescription("搜索设置")
        val title = rule.onNodeWithText("设置")
        val menu = rule.onNodeWithText("内容源")
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        val icon = search.assertIsDisplayed().assertTouchWidthIsEqualTo(48.dp).fetchSemanticsNode().touchBoundsInRoot
        val heading = title.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(icon.left > heading.right && icon.center.y in heading.top..heading.bottom)
        val menuTop = menu.fetchSemanticsNode().boundsInRoot.top

        search.performClick()
        val field = rule.onNode(hasSetTextAction()).assertIsFocused().fetchSemanticsNode().boundsInRoot
        assertTrue(field.width > icon.width)
        assertEquals(icon.right, field.right, 1f)
        assertEquals(menuTop, menu.fetchSemanticsNode().boundsInRoot.top, 1f)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        title.assertIsDisplayed()
        search.assertIsDisplayed()
    }

    @Test
    fun searchUsesAvailableWidthAndKeepsTitleOnWideScreens() {
        var width by mutableStateOf(320.dp)
        rule.setContent {
            Box(Modifier.requiredWidth(width)) {
                SettingsSearchHeader("播放", onQueryChange = {}, onClose = {})
            }
        }
        rule.onNodeWithText("设置").assertDoesNotExist()
        rule.onNode(hasSetTextAction()).assertWidthIsEqualTo(288.dp)
        rule.runOnIdle { width = 800.dp }
        rule.onNodeWithText("设置").assertExists()
        rule.onNode(hasSetTextAction()).assertWidthIsEqualTo(480.dp)
    }

    @Test
    fun settingsSearchOpensCatalogDestinationAndClearRestoresMenu() {
        var opened by mutableStateOf<Pair<Page, SettingsSearchLocation?>?>(null)
        rule.setContent {
            val pages = rememberSaveableStateHolder()
            if (opened == null) {
                pages.SaveableStateProvider("settings") {
                    SettingsScreen(
                        onOpenPage = { page, location -> opened = page to location },
                        onExtensionEntry = { _, _ -> },
                        onAbout = {},
                        onPluginManager = {},
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("搜索设置").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("图标大小")
        rule.onNodeWithText("个性化 › 底部导航栏 › 图标与选中").assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertEquals(Page.NavigationSetting, opened?.first)
            assertEquals(NavSection.ICONS.name, opened?.second?.section)
            assertEquals("图标大小", opened?.second?.anchor)
            opened = null
        }
        rule.onNodeWithText("个性化 › 底部导航栏 › 图标与选中").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
        rule.onNodeWithContentDescription("清空设置搜索").performClick()
        rule.onNode(hasSetTextAction()).assertIsFocused()
        rule.onNodeWithText("内容源").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("播放")
        rule.onNodeWithContentDescription("收起设置搜索").performClick()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onNodeWithText("内容源").assertIsDisplayed()
    }

    @Test
    fun selectingResultScrollsToSettingWithoutChangingIt() {
        var changes = 0
        rule.setContent {
            var target by remember { mutableStateOf<SettingsSearchLocation?>(null) }
            if (target == null) {
                SettingsSearchResults(
                    "自动播放",
                    listOf(SettingsSearchResult("自动播放下一集", "播放 › 播放设置") {
                        target = SettingsSearchLocation("自动播放下一集")
                    }),
                )
            } else {
                CompositionLocalProvider(LocalSettingsSearchLocation provides target) {
                    SettingsPage(title = "播放设置", onBack = {}, columns = false) {
                        Spacer(Modifier.height(1200.dp))
                        SettingsSwitchRow("自动播放下一集", checked = false, onCheckedChange = { changes++ })
                    }
                }
            }
        }

        rule.onNodeWithText("播放 › 播放设置").assertIsDisplayed()
        rule.onNodeWithText("自动播放下一集").performClick()
        rule.onNodeWithText("播放设置").assertIsDisplayed()
        rule.onNodeWithText("自动播放下一集").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, changes) }
    }
}
