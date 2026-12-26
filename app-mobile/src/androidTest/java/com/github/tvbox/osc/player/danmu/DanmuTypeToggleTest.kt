package com.github.tvbox.osc.player.danmu

import com.github.tvbox.osc.bean.Danmu
import com.github.tvbox.osc.mobile.ui.danmaku.DanmakuStyleState
import com.github.tvbox.osc.util.DanmuHelper
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DanmuTypeToggleTest {
    private val xml = """
        <i>
          <d p="1.0,1,25,16777215">scroll1</d>
          <d p="2.0,2,25,16777215">scroll2</d>
          <d p="3.0,3,25,16777215">scroll3</d>
          <d p="4.0,4,25,16777215">bottom</d>
          <d p="5.0,5,25,16777215">top</d>
          <d p="6.0,6,25,16777215">reverse</d>
        </i>
    """.trimIndent()

    private var saved = booleanArrayOf()

    @Before
    fun saveToggles() {
        saved = booleanArrayOf(
            DanmuHelper.isShowScroll(),
            DanmuHelper.isShowTop(),
            DanmuHelper.isShowBottom(),
            DanmuHelper.isShowReverse(),
        )
    }

    @After
    fun restoreToggles() {
        setAll(saved[0], saved[1], saved[2], saved[3])
    }

    private fun setAll(scroll: Boolean, top: Boolean, bottom: Boolean, reverse: Boolean) {
        DanmuHelper.setShowScroll(scroll)
        DanmuHelper.setShowTop(top)
        DanmuHelper.setShowBottom(bottom)
        DanmuHelper.setShowReverse(reverse)
    }

    private fun texts(data: FrameComments): List<String> = (0 until data.size).map { data.text[it] }

    @Test
    fun frameEngineFiltersByType() {
        setAll(true, true, true, true)
        val data = Danmu.fromXml(xml).data
        assertEquals(6, FrameComments.build(data, null).size)

        DanmuHelper.setShowScroll(false)
        assertEquals(listOf("bottom", "top", "reverse"), texts(FrameComments.build(data, null)))
        DanmuHelper.setShowScroll(true)

        DanmuHelper.setShowTop(false)
        assertEquals(listOf("scroll1", "scroll2", "scroll3", "bottom", "reverse"), texts(FrameComments.build(data, null)))
        DanmuHelper.setShowTop(true)

        DanmuHelper.setShowBottom(false)
        assertEquals(listOf("scroll1", "scroll2", "scroll3", "top", "reverse"), texts(FrameComments.build(data, null)))
        DanmuHelper.setShowBottom(true)

        DanmuHelper.setShowReverse(false)
        assertEquals(listOf("scroll1", "scroll2", "scroll3", "bottom", "top"), texts(FrameComments.build(data, null)))
        DanmuHelper.setShowReverse(true)

        setAll(false, false, false, false)
        assertEquals(0, FrameComments.build(data, null).size)
    }

    @Test
    fun dfmParserFiltersByType() {
        setAll(true, true, true, true)
        val all = Parser(xml).also { it.setConfig(DanmakuContext.create()) }.danmakus
        assertEquals(6, all.size())
        assertEquals(
            setOf("scroll1", "scroll2", "scroll3", "bottom", "top", "reverse"),
            all.collection.map { it.text.toString() }.toSet(),
        )

        DanmuHelper.setShowScroll(false)
        assertEquals(3, Parser(xml).also { it.setConfig(DanmakuContext.create()) }.danmakus.size())
        DanmuHelper.setShowScroll(true)

        DanmuHelper.setShowTop(false)
        assertEquals(5, Parser(xml).also { it.setConfig(DanmakuContext.create()) }.danmakus.size())
        DanmuHelper.setShowTop(true)

        DanmuHelper.setShowBottom(false)
        assertEquals(5, Parser(xml).also { it.setConfig(DanmakuContext.create()) }.danmakus.size())
        DanmuHelper.setShowBottom(true)

        DanmuHelper.setShowReverse(false)
        assertEquals(5, Parser(xml).also { it.setConfig(DanmakuContext.create()) }.danmakus.size())
        DanmuHelper.setShowReverse(true)

        setAll(false, false, false, false)
        assertEquals(0, Parser(xml).also { it.setConfig(DanmakuContext.create()) }.danmakus.size())
    }

    @Test
    fun styleStateResetRestoresTypeToggles() {
        setAll(false, false, false, false)
        val state = DanmakuStyleState {}
        assertFalse(state.showScroll)
        assertFalse(state.showTop)
        assertFalse(state.showBottom)
        assertFalse(state.showReverse)

        state.reset()
        assertTrue(state.showScroll)
        assertTrue(state.showTop)
        assertTrue(state.showBottom)
        assertTrue(state.showReverse)
        assertTrue(DanmuHelper.isShowScroll())
        assertTrue(DanmuHelper.isShowTop())
        assertTrue(DanmuHelper.isShowBottom())
        assertTrue(DanmuHelper.isShowReverse())
    }
}
