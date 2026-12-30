package com.github.tvbox.osc.mobile.ext.zhuiju.recommend

import org.junit.Assert.assertEquals
import org.junit.Test

class ShelfRowsTest {
    @Test fun galleryKeepsEntireUpstreamPages() {
        val rows = listOf((1..20).toList(), (21..40).toList(), (41..46).toList(), (47..52).toList())
        assertEquals((1..52).toList(), mergeShelfRows(rows, Int.MAX_VALUE) { it.toString() }.sorted())
        assertEquals(listOf(1, 21, 41, 47, 2), mergeShelfRows(rows, 5) { it.toString() })
    }

    @Test fun skipsInvalidAndRepeatedItemsWithoutLosingLaterRows() {
        val rows = listOf(emptyList(), listOf("", "b", "a"), listOf("a", "c", "d"))
        assertEquals(listOf("a", "b", "c", "d"), mergeShelfRows(rows, 8) { it.ifEmpty { null } })
    }
}
