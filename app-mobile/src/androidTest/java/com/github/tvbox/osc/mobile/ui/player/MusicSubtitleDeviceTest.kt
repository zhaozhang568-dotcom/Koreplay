package com.github.tvbox.osc.mobile.ui.player

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.core.view.children
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.reading.data.site.SpecialKind
import com.github.tvbox.osc.subtitle.model.Subtitle
import com.github.tvbox.osc.subtitle.model.Time
import com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicSubtitleDeviceTest {

    @Test fun automaticAndManualDramaSources() {
        fun source(id: String, label: String) = SourceBean().apply { key = id; name = label }
        val all = listOf(source("1", "精选漫短"), source("2", "短视频"), source("3", "短篇小说"),
            source("4", "专题").apply { category = "短剧" })
        assertEquals(listOf("1", "4"), SpecialKind.Drama.selected(all, emptySet()).map { it.key })
        assertEquals(listOf("1", "2", "4"), SpecialKind.Drama.selected(all, setOf("2")).map { it.key })
    }

    @Test fun cueSurvivesToggleAndSwitchBetweenFullscreenAndInline() {
        val full = mutableStateOf(true)
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        lateinit var session: PlayerSession
        lateinit var view: SimpleSubtitleView
        fun checkCue(expected: Boolean) {
            repeat(80) {
                var visible = false
                scenario.onActivity { activity ->
                    val root = activity.window.decorView.allViews.filterIsInstance<ViewRootForTest>().firstOrNull()
                    visible = root?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = false)?.any { node ->
                        !node.boundsInWindow.isEmpty &&
                            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "第一行 第二行" } == true
                    } == true
                }
                if (visible == expected) return
                Thread.sleep(50)
            }
            error("Expected subtitle visibility: $expected")
        }
        try {
            scenario.onActivity { activity ->
                session = PlayerSession(activity)
                view = session.host.children.filterIsInstance<SimpleSubtitleView>().single()
                session.musicUiActive = true
                session.showSubtitle(true)
                val cues = (0..4).map { i ->
                    Subtitle().apply {
                        start = Time(1000)
                        end = Time(2000)
                        lyricCurrent = i == 2
                        content = if (lyricCurrent) """{\an8}第一行<br/>第二行""" else "其他行$i"
                    }
                }
                view.onSubtitlePrepared(cues)
                view.onSubtitleChanged(cues.first())
                assertEquals(View.GONE, view.visibility)
            }
            scenario.onActivity { activity -> activity.setContent {
                MusicPlayer(session, "", "测试", "", full.value, false, false, false, emptyList(), 0,
                    {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            } }
            checkCue(true)
            scenario.onActivity { session.showSubtitle(false) }
            checkCue(false)
            scenario.onActivity { session.showSubtitle(true); full.value = false }
            checkCue(true)
            scenario.onActivity {
                view.onSubtitleChanged(null)
                session.musicUiActive = false
                assertEquals(View.VISIBLE, view.visibility)
            }
            checkCue(false)
        } finally {
            scenario.onActivity { session.release() }
            scenario.close()
        }
    }
}
