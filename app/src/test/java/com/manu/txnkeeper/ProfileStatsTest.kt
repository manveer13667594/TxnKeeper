package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileStatsTest {
    @Test fun noDaysMeansNoStreak() {
        assertEquals(ProfileStats.Streak(0, 0, 0), ProfileStats.streak(emptyList(), 100))
    }

    @Test fun runEndingTodayCounts() {
        val s = ProfileStats.streak(listOf(100L, 99, 98, 90), 100)
        assertEquals(3, s.current)
        assertEquals(3, s.best)
    }

    @Test fun runEndingYesterdayIsStillCurrent() {
        assertEquals(2, ProfileStats.streak(listOf(99L, 98), 100).current)
    }

    @Test fun twoDaysWithoutAnEntryBreaksIt() {
        val s = ProfileStats.streak(listOf(98L, 97, 96, 95), 100)
        assertEquals(0, s.current)
        assertEquals(4, s.best)
    }

    @Test fun bestRunCanBeOlderThanCurrent() {
        val s = ProfileStats.streak(listOf(100L, 60, 59, 58, 57), 100)
        assertEquals(1, s.current)
        assertEquals(4, s.best)
    }

    @Test fun futureDaysAreIgnored() {
        assertEquals(1, ProfileStats.streak(listOf(100L, 101, 102), 100).current)
    }

    @Test fun activeLast7CountsTodayAndSixBefore() {
        assertEquals(3, ProfileStats.streak(listOf(100L, 96, 94, 93), 100).activeLast7)
    }

    @Test fun dayNumberFollowsTheTimeZone() {
        // 20:00 UTC on day 10 is already day 11 in India (+5:30)
        val t = (10L * 86_400 + 20 * 3_600) * 1000
        assertEquals(10L, ProfileStats.dayNumber(t, 0))
        assertEquals(11L, ProfileStats.dayNumber(t, 19_800))
    }

    @Test fun agoWording() {
        val day = 86_400_000L
        val now = 1000 * day
        assertEquals("today", ProfileStats.ago(now, now - 3_600_000))
        assertEquals("yesterday", ProfileStats.ago(now, now - day))
        assertEquals("5 days ago", ProfileStats.ago(now, now - 5 * day))
        assertEquals("3 months ago", ProfileStats.ago(now, now - 95 * day))
        assertEquals("2 years ago", ProfileStats.ago(now, now - 800 * day))
    }

    @Test fun timeLeftWording() {
        assertEquals("23 h 10 min left", ProfileStats.timeLeft((23 * 60 + 10) * 60_000L))
        assertEquals("45 min left", ProfileStats.timeLeft(45 * 60_000L))
        assertEquals("Less than a minute left", ProfileStats.timeLeft(10_000L))
    }
}
