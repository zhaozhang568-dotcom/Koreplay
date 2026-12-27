package com.github.tvbox.osc.mobile.data.live

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveConfigIdsTest {
    @Test
    fun returningToApiKeepsEditedSourceAndRestoredSourceSelectableAfterRestart() {
        val api = LiveConfigEntry("api:https://a", "A", "https://a", fromApi = true)
        val edited = api.copy(url = "https://custom", fromApi = false)
        val other = LiveConfigEntry("api:https://b", "B", "https://b", fromApi = true)
        val beforeReturn = listOf(edited, other).filterNot { it.fromApi }
        val restored = normalizeLiveIds(beforeReturn + api)
        assertEquals(2, restored.map { it.id }.distinct().size)
        assertEquals(edited, restored.first())
        assertEquals(api, restored.last().copy(id = api.id))
        assertEquals(restored, normalizeLiveIds(restored))
    }
}
