package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FieldTextTest {
    private fun hm(h: Int, m: Int) = (h * 60L + m) * 60_000L

    @Test fun amounts() {
        assertEquals(450.0, FieldText.parseAmount("₹ 450")!!, 0.001)
        assertEquals(1250.5, FieldText.parseAmount("1,250.50")!!, 0.001)
        assertEquals(1250.5, FieldText.parseAmount("1.250,50")!!, 0.001)
        assertEquals(12.5, FieldText.parseAmount("12,50")!!, 0.001)
        assertEquals(1250000.0, FieldText.parseAmount("12,50,000")!!, 0.001)
        assertNull(FieldText.parseAmount("abc"))
        assertNull(FieldText.parseAmount("0"))
    }

    @Test fun times() {
        assertEquals(hm(17, 30), FieldText.parseTimeOfDay("5:30 PM"))
        assertEquals(hm(0, 5), FieldText.parseTimeOfDay("12:05 am"))
        assertNull(FieldText.parseTimeOfDay("25:00"))
        assertNull(FieldText.parseTimeOfDay("noon"))
    }

    @Test fun titlesAndPaymentMethods() {
        assertEquals("Zomato", FieldText.cleanTitle("  Zomato. "))
        assertNull(FieldText.cleanTitle("450"))
        assertEquals("UPI", FieldText.canonicalPayment("Google Pay"))
        assertEquals("CARD", FieldText.canonicalPayment("Visa debit"))
        assertNull(FieldText.canonicalPayment("barter"))
    }
}
