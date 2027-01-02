package com.github.tvbox.osc.mobile.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrialAccountPolicyTest {
    @Test
    fun onlyDesignatedAccountIsTrial() {
        assertTrue(TrialAccountPolicy.isTrialAccount("ysccs"))
        assertTrue(TrialAccountPolicy.isTrialAccount(" YSCCS "))
        assertFalse(TrialAccountPolicy.isTrialAccount("ysccs1"))
        assertFalse(TrialAccountPolicy.isTrialAccount("formal-user"))
    }

    @Test
    fun trialLastsOneHourFromFirstSeen() {
        val first = 1_000_000L
        assertEquals(3_600_000L, TrialAccountPolicy.remainingMs(first, first))
        assertEquals(1_800_000L, TrialAccountPolicy.remainingMs(first, first + 1_800_000L))
        assertEquals(0L, TrialAccountPolicy.remainingMs(first, first + 3_600_000L))
        assertEquals(0L, TrialAccountPolicy.remainingMs(first, first + 7_200_000L))
    }

    @Test
    fun clockBeforeFirstSeenDoesNotExtendTrial() {
        val first = 1_000_000L
        assertEquals(3_600_000L, TrialAccountPolicy.remainingMs(first, first - 60_000L))
    }
}
