package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class SmartMergeTest {

    private val utc = ZoneId.of("UTC")
    private fun parsed(f: SmartFields) = SmartMerge.toParsed(f, utc)
    private fun hm(h: Int, m: Int) = (h * 60L + m) * 60_000L

    @Test fun amountFormats() {
        assertEquals(450.0, parsed(SmartFields(amount = "450")).amount!!, 0.001)
        assertEquals(1250.5, parsed(SmartFields(amount = "1,250.50")).amount!!, 0.001)
        assertEquals(1250.5, parsed(SmartFields(amount = "1.250,50")).amount!!, 0.001)
        assertEquals(12.5, parsed(SmartFields(amount = "12,50")).amount!!, 0.001)
        assertEquals(1250.0, parsed(SmartFields(amount = "1,250")).amount!!, 0.001)
        assertEquals(1250000.0, parsed(SmartFields(amount = "12,50,000")).amount!!, 0.001)
        assertEquals(450.0, parsed(SmartFields(amount = "₹ 450")).amount!!, 0.001)
        assertNull(parsed(SmartFields(amount = "abc")).amount)
        assertNull(parsed(SmartFields(amount = "0")).amount)
        assertNull(parsed(SmartFields(amount = "")).amount)
    }

    @Test fun timeFormats() {
        assertEquals(hm(17, 30), parsed(SmartFields(time = "17:30")).timeOfDayMs)
        assertEquals(hm(17, 30), parsed(SmartFields(time = "17:30:45")).timeOfDayMs)
        assertEquals(hm(17, 30), parsed(SmartFields(time = "5:30 PM")).timeOfDayMs)
        assertEquals(hm(0, 5), parsed(SmartFields(time = "12:05 am")).timeOfDayMs)
        assertEquals(hm(12, 0), parsed(SmartFields(time = "12:00 PM")).timeOfDayMs)
        assertNull(parsed(SmartFields(time = "25:00")).timeOfDayMs)
        assertNull(parsed(SmartFields(time = "13:00 PM")).timeOfDayMs)
        assertNull(parsed(SmartFields(time = "noon")).timeOfDayMs)
    }

    @Test fun dateIsLocalNoon() {
        val p = parsed(SmartFields(date = "2026-03-14"))
        assertEquals(java.time.LocalDate.of(2026, 3, 14).atTime(12, 0).atZone(utc).toInstant().toEpochMilli(), p.dateMillis)
        assertNull(parsed(SmartFields(date = "14/03/2026")).dateMillis)
        assertNull(parsed(SmartFields(date = "1999-01-01")).dateMillis)
        assertNull(parsed(SmartFields(date = "2026-13-45")).dateMillis)
    }

    @Test fun currencyCodesAndSigns() {
        assertEquals("INR", parsed(SmartFields(currency = "INR")).currency?.primary)
        assertEquals("EUR", parsed(SmartFields(currency = "eur")).currency?.primary)
        assertEquals("INR", parsed(SmartFields(currency = "₹")).currency?.primary)
        assertNull(parsed(SmartFields(currency = "XYZ")).currency)
        assertNull(parsed(SmartFields(currency = null)).currency)
    }

    @Test fun paymentModeUsesTheAppsNames() {
        assertEquals("UPI", parsed(SmartFields(paymentMode = "Google Pay")).paymentMethod)
        assertEquals("CARD", parsed(SmartFields(paymentMode = "Visa debit")).paymentMethod)
        assertEquals("CASH", parsed(SmartFields(paymentMode = "cash")).paymentMethod)
        assertEquals("BANK TRANSFER", parsed(SmartFields(paymentMode = "NEFT")).paymentMethod)
        assertNull(parsed(SmartFields(paymentMode = "barter")).paymentMethod)
    }

    @Test fun titleAndAccountCleaning() {
        assertEquals("Zomato", parsed(SmartFields(title = "  Zomato. ")).title)
        assertNull(parsed(SmartFields(title = "450")).title)
        assertNull(parsed(SmartFields(title = "-")).title)
        assertEquals("A/c XX1234", parsed(SmartFields(account = "XX1234")).description)
        assertEquals("A/c XX1234", parsed(SmartFields(account = "A/c XX1234")).description)
    }

    @Test fun neverSaysIncomeOrExpense() {
        assertNull(parsed(SmartFields(amount = "5")).type)
    }

    @Test fun rulesWinAndModelFillsGaps() {
        val rules = ParsedTransaction(title = "Rahul", amount = 35.0, type = "EXPENSE")
        val model = parsed(SmartFields(title = "Someone else", amount = "40", date = "2026-03-14", time = "10:15", paymentMode = "UPI", currency = "INR"))
        val merged = SmartMerge.merge(rules, model)
        assertEquals("Rahul", merged.title)
        assertEquals(35.0, merged.amount!!, 0.001)
        assertEquals("EXPENSE", merged.type)
        assertEquals("UPI", merged.paymentMethod)
        assertEquals(hm(10, 15), merged.timeOfDayMs)
        assertEquals("INR", merged.currency?.primary)
        assertTrue(merged.dateMillis != null)
    }

    @Test fun differencesAreReported() {
        val rules = ParsedTransaction(title = "Rahul", amount = 35.0, paymentMethod = "CASH")
        val model = parsed(SmartFields(title = "Priya", amount = "40", paymentMode = "UPI"))
        val d = SmartMerge.differences(rules, model)
        assertEquals(3, d.size)
        assertTrue(SmartMerge.differences(rules, rules).isEmpty())
    }
}
