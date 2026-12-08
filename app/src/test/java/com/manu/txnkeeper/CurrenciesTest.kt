package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Currencies.kt: the list, the formats and the amount text rules. */
class CurrenciesTest {

    @Test fun pinnedCurrenciesComeFirstInOrder() {
        val expected = listOf("INR", "USD", "CAD", "EUR", "JPY", "CNY", "GBP", "AUD", "AED")
        assertEquals(expected, Currencies.all.take(expected.size).map { it.code })
    }

    @Test fun cleanFallsBackToDefault() {
        assertEquals("USD", Currencies.clean(" usd "))
        assertEquals(DEFAULT_CURRENCY, Currencies.clean("ZZZ"))
        assertEquals(DEFAULT_CURRENCY, Currencies.clean(null))
    }

    @Test fun rupeeKeepsIndianGroupingAndOthersUseThousands() {
        assertEquals("₹12,50,000", formatMoney(125_000_000L, "INR"))
        assertEquals("$1,250,000", formatMoney(125_000_000L, "USD"))
        assertEquals("₹250", formatMoney(25_000L))
        assertEquals("$12.50", formatMoney(1250L, "USD"))
    }

    @Test fun yenHasNoDecimals() {
        assertEquals(0, currencyDigits("JPY"))
        assertEquals("¥1,251", formatMoney(125_050L, "JPY"))
    }

    @Test fun signedAndBalanceFormats() {
        assertEquals("−$5", formatSignedMoney(-500L, "USD"))
        assertEquals("+$5", formatSignedMoney(500L, "USD"))
        assertEquals("−₹300", formatBalance(-30_000L))
    }

    @Test fun compactMoneyUsesIndianUnitsOnlyForRupees() {
        assertEquals("₹1.5L", compactMoney(15_000_000L, "INR"))
        assertEquals("$1.5M", compactMoney(150_000_000L, "USD"))
        assertEquals("$1.2K", compactMoney(120_000L, "USD"))
    }

    @Test fun balancesByCurrencyKeepCurrenciesApart() {
        assertEquals("₹100  ·  $5", formatBalancesByCurrency(mapOf("USD" to 500L, "INR" to 10_000L)))
    }

    @Test fun searchFindsByCodeNameAndSymbol() {
        assertTrue(searchCurrencies("usd").any { it.code == "USD" })
        assertTrue(searchCurrencies("euro").any { it.code == "EUR" })
        assertTrue(searchCurrencies("€").any { it.code == "EUR" })
        assertTrue(searchCurrencies("qqqq").isEmpty())
        assertEquals(Currencies.all, searchCurrencies("  "))
    }

    @Test fun splitAmountTextFindsCurrencyWhenClear() {
        assertEquals("12.50" to "USD", splitAmountText("USD 12.50"))
        assertEquals("12" to "EUR", splitAmountText("12 EUR"))
        assertEquals("300" to "INR", splitAmountText("Rs. 300"))
        assertEquals("45" to "INR", splitAmountText("₹45"))
        assertEquals("12" to "GBP", splitAmountText("£12"))
        assertEquals("12" to null, splitAmountText("$12"))
        assertEquals("12" to "CAD", splitAmountText("CA$12"))
    }

    @Test fun fromTextIsNullWhenAmbiguous() {
        assertNull(Currencies.fromText("$"))
        assertEquals("EUR", Currencies.fromText("€"))
        assertFalse(Currencies.isSupported(null))
    }
}
