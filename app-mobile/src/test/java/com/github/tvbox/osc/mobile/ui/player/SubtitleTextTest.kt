package com.github.tvbox.osc.mobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTextTest {
    @Test
    fun missingSubtitleBecomesEmptyText() {
        assertEquals("", plainSubtitleText(null))
        assertEquals("", plainSubtitleText("  \n  "))
    }

    @Test
    fun lineBreaksAndMarkupBecomePlainText() {
        assertEquals("甲\n乙\n丙", plainSubtitleText("""{\an8}甲<br/>乙<BR>丙"""))
        assertEquals("2 < 3 > 1", plainSubtitleText("2 < 3 > 1"))
        assertEquals("第一行\n第二行", plainSubtitleText("第一行<br />第二行"))
        assertEquals("第一行\n第二行", plainSubtitleText("第一行\\N第二行"))
        assertEquals("愿你此刻可会知", plainSubtitleText("<i>愿你此刻可会知</i>"))
    }
}
