package com.manu.txnkeeper

import com.manu.txnkeeper.ads.InlineAdRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineAdRulesTest {

    private fun after(vararg days: Int) = InlineAdRules.positions(days.toList())

    @Test
    fun adComesAfterTheWholeDayThatReachesTen() {
        // 4 + 5 + 3 = 12: after the third day, not in the middle of it
        assertEquals(mapOf(2 to 0), after(4, 5, 3, 2))
    }

    @Test
    fun aBigDayIsNotSplit() {
        assertEquals(mapOf(0 to 0), after(25, 1))
    }

    @Test
    fun countingStartsAgainAfterEachAd() {
        assertEquals(mapOf(0 to 0, 2 to 1, 3 to 2), after(10, 6, 6, 11, 1))
    }

    @Test
    fun nothingAfterTheLastDayOrInAShortList() {
        assertTrue(after(30).isEmpty())
        assertTrue(after().isEmpty())
        assertTrue(after(3, 3, 3).isEmpty())
        assertTrue(after(5, 5).isEmpty())
    }

    @Test
    fun loadingMoreDaysNeverMovesEarlierAds() {
        val days = List(400) { (it * 7) % 9 + 1 }
        val all = InlineAdRules.positions(days)
        for (loaded in 1..days.size) {
            val some = InlineAdRules.positions(days.take(loaded))
            assertEquals(all.filterKeys { it < loaded - 1 }, some)
        }
        // and there are always at least 10 rows between two ads
        var from = 0
        for (day in all.keys) {
            assertTrue(days.subList(from, day + 1).sum() >= InlineAdRules.MIN_ROWS_BETWEEN)
            from = day + 1
        }
    }
}
