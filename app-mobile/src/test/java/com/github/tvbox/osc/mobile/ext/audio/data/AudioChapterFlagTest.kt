package com.github.tvbox.osc.mobile.ext.audio.data

import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioChapterFlagTest {
    @Test
    fun matchesReadingFormatForTaggedAndLegacyIds() {
        for (id in listOf("线路一|||url|||extra", "|||url", "https://example.org/audio", "")) {
            assertEquals(id, DrpyReadingSite.chapterFlag(id), AudioRepository.chapterFlag(id))
        }
    }
}
