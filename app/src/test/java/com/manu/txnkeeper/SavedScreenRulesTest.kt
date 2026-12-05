package com.manu.txnkeeper

import com.manu.txnkeeper.ads.SavedAdRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedScreenRulesTest {
    @Test
    fun `ad only on a screen that holds all of it`() {
        assertTrue(SavedAdRules.fits(360f, 740f))
        assertFalse(SavedAdRules.fits(280f, 740f))
        assertFalse(SavedAdRules.fits(740f, 360f))   // landscape
    }

    @Test
    fun `a loaded ad goes stale, one still loading does not`() {
        val minute = 60_000L
        assertFalse(SavedAdRules.isStale(loadedAt = 0, now = 500 * minute))
        assertFalse(SavedAdRules.isStale(loadedAt = minute, now = 30 * minute))
        assertTrue(SavedAdRules.isStale(loadedAt = minute, now = 57 * minute))
    }

    @Test
    fun `the card label says when there is more to swipe`() {
        assertEquals("1 of 3 · swipe for next", SavedRules.pageLabel(0, 3))
        assertEquals("3 of 3", SavedRules.pageLabel(2, 3))
    }

    @Test
    fun `empty lines are left out`() {
        val rows = SavedRules.rows(false, "", "CASH", "1 Dec", emptyList(), emptyList())
        assertEquals(listOf("Type" to "Expense", "Payment" to "CASH", "Date" to "1 Dec"), rows)
        val bill = SavedRules.rows(true, "Main", "UPI", "1 Dec", listOf("Food"), listOf("Milk"))
        assertEquals("1 item" to "Milk", bill.last())
        assertEquals(6, bill.size)
    }

    @Test
    fun `long bills are shortened`() {
        assertEquals("Milk, Bread", SavedRules.shortList(listOf("Milk", " ", "Bread")))
        assertEquals("a, b, c +2 more", SavedRules.shortList(listOf("a", "b", "c", "d", "e")))
    }

    @Test
    fun `colours are written the way Lottie reads them`() {
        assertEquals("[1.0000,0.0000,0.0000,1]", SavedAnimationColors.lottieColor(0xFFFF0000.toInt()))
        assertEquals(
            "[0.0000,1.0000,0.0000,1] [0.0000,0.0000,1.0000,1]",
            SavedAnimationColors.apply(
                SavedAnimationColors.DISC + " " + SavedAnimationColors.CONFETTI_SOFT,
                disc = 0xFF00FF00.toInt(), check = 0, confetti = 0, confettiSoft = 0xFF0000FF.toInt()
            )
        )
    }
}
