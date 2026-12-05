package com.manu.txnkeeper

import com.manu.txnkeeper.ads.AdFreeRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFreeRulesTest {
    private val granted = 1_700_000_000_000L
    private val until = granted + AdFreeRules.DURATION_MS
    private val hour = 60L * 60 * 1000

    @Test
    fun activeUntilTheLastMoment() {
        assertTrue(AdFreeRules.isActive(granted, granted, until, granted))
        assertTrue(AdFreeRules.isActive(until - 1, granted, until, granted))
    }

    @Test
    fun oneRewardLastsADay() {
        assertTrue(AdFreeRules.DURATION_MS == 24 * hour)
    }

    @Test
    fun endsWhenTimeIsUp() {
        assertFalse(AdFreeRules.isActive(until, granted, until, granted))
    }

    @Test
    fun smallClockCorrectionIsAllowed() {
        assertTrue(AdFreeRules.isActive(granted - hour / 2, granted, until, granted))
    }

    @Test
    fun clockMovedBeforeTheRewardEndsIt() {
        assertFalse(AdFreeRules.isActive(granted - 2 * hour, granted, until, granted))
    }

    @Test
    fun clockMovedBackAfterLaterUseEndsIt() {
        val lastSeen = granted + 20 * hour
        assertFalse(AdFreeRules.isActive(granted + 2 * hour, granted, until, lastSeen))
    }

    @Test
    fun longerThanOneRewardIsRejected() {
        assertFalse(AdFreeRules.isActive(granted, granted, until + 1, granted))
    }
}
