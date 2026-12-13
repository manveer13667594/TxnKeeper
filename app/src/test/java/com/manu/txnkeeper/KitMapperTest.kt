package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class KitMapperTest {

    private val utc = ZoneId.of("UTC")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDate.of(y, m, d).atTime(h, min).atZone(utc).toInstant().toEpochMilli()

    @Test fun largestAmountWinsAndItsCurrencyIsUsed() {
        val r = KitMapper.toParsed(
            listOf(KitMoney("Rs", 120, 0, 0, 6), KitMoney("Rs", 1250, 50, 10, 20), KitMoney("Rs", 30, 0, 25, 30)),
            emptyList(), utc
        )
        assertEquals(1250.5, r.parsed.amount!!, 0.001)
        assertEquals("INR", r.parsed.currency?.primary)
        assertEquals(KitSpan("amount", 10, 20), r.spans.single())
    }

    @Test fun fractionalDigitsAreReadAfterThePoint() {
        assertEquals(12.5, KitMapper.toParsed(listOf(KitMoney("$", 12, 5, 0, 1)), emptyList(), utc).parsed.amount!!, 0.001)
    }

    @Test fun dateAndTimeAreSeparated() {
        val dates = listOf(KitDate(at(2026, 3, 14, 17, 30), hasDay = true, hasTime = true, start = 0, end = 16))
        val r = KitMapper.toParsed(emptyList(), dates, utc)
        assertEquals(LocalDate.of(2026, 3, 14).atTime(12, 0).atZone(utc).toInstant().toEpochMilli(), r.parsed.dateMillis)
        assertEquals((17 * 60L + 30) * 60_000L, r.parsed.timeOfDayMs)
        assertEquals(setOf("date", "time"), r.spans.map { it.label }.toSet())
    }

    @Test fun yearOnlyOrNothingGivesNothing() {
        val r = KitMapper.toParsed(emptyList(), listOf(KitDate(at(2026, 1, 1, 0, 0), hasDay = false, hasTime = false, start = 0, end = 4)), utc)
        assertNull(r.parsed.dateMillis)
        assertNull(r.parsed.timeOfDayMs)
        assertTrue(r.spans.isEmpty())
        assertNull(KitMapper.toParsed(emptyList(), emptyList(), utc).parsed.amount)
    }

    @Test fun dateWithoutClockGivesNoTime() {
        val r = KitMapper.toParsed(emptyList(), listOf(KitDate(at(2026, 3, 14, 0, 0), hasDay = true, hasTime = false, start = 0, end = 8)), utc)
        assertTrue(r.parsed.dateMillis != null)
        assertNull(r.parsed.timeOfDayMs)
    }
}
