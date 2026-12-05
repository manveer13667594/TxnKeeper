package com.manu.txnkeeper

import com.manu.txnkeeper.ads.AdBox
import com.manu.txnkeeper.ads.AdClearRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 360 x 700 list: "back to top" in the bottom middle, the taller + button at the bottom right. */
class AdClearRulesTest {
    private val topButton = AdBox(158f, 640f, 202f, 684f)
    private val addButton = AdBox(284f, 628f, 340f, 684f)
    private val both = listOf(topButton, addButton)
    private val gap = 8f

    private fun ad(top: Float) = AdBox(20f, top, 340f, top + 50f)

    @Test
    fun anAdWellAboveTheButtonsIsClear() {
        assertFalse(AdClearRules.isCovered(ad(500f), both, gap))
        assertEquals(0f, AdClearRules.distanceUpToClear(ad(500f), both, gap), 0.01f)
    }

    @Test
    fun anAdUnderAButtonIsCovered() {
        assertTrue(AdClearRules.isCovered(ad(620f), listOf(topButton), gap))
        assertTrue(AdClearRules.isCovered(ad(600f), listOf(addButton), gap))
        assertFalse(AdClearRules.isCovered(ad(620f), emptyList(), gap))
    }

    @Test
    fun movingUpByTheGivenDistanceClearsEveryButton() {
        var top = 560f
        while (top <= 720f) {
            val distance = AdClearRules.distanceUpToClear(ad(top), both, gap)
            assertFalse(AdClearRules.isCovered(ad(top - distance), both, gap))
            top += 1f
        }
    }

    @Test
    fun itAlsoClearsATallerButtonMetOnTheWayUp() {
        // Under "back to top" only, but just above it the ad would be under the + button
        val low = AdBox(20f, 685f, 340f, 735f)
        val distance = AdClearRules.distanceUpToClear(low, both, gap)
        assertFalse(AdClearRules.isCovered(low.copy(top = low.top - distance, bottom = low.bottom - distance), both, gap))
    }

    @Test
    fun aButtonBesideTheAdDoesNotCoverIt() {
        val beside = AdBox(500f, 628f, 556f, 684f)
        assertFalse(AdClearRules.isCovered(ad(640f), listOf(beside), gap))
    }
}
