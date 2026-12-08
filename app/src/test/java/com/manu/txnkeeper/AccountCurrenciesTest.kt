package com.manu.txnkeeper

import com.manu.txnkeeper.data.local.AccountSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountCurrenciesTest {

    private fun acc(id: Long, currency: String, balance: Long, opening: Long = 0L) =
        AccountSummary(id, "A$id", "BANK", opening, balance, 0, currency)

    private val mixed = AccountCurrencies(listOf(acc(1, "INR", 10_000), acc(2, "USD", 500), acc(3, "INR", 5_000)))

    @Test fun listsCurrenciesInUseInAccountOrder() {
        assertEquals(listOf("INR", "USD"), mixed.currencies)
        assertTrue(mixed.isMixed)
        assertFalse(AccountCurrencies(listOf(acc(1, "INR", 1))).isMixed)
    }

    @Test fun scopePrefersAccountThenPickThenFirst() {
        assertEquals("USD", mixed.scope(2L, null))
        assertEquals("USD", mixed.scope(null, "USD"))
        assertEquals("INR", mixed.scope(null, "JPY"))   // not in use -> first
        assertEquals("INR", mixed.scope(null, null))
        assertEquals(DEFAULT_CURRENCY, AccountCurrencies(emptyList()).scope(null))
    }

    @Test fun nextWraps() {
        assertEquals("USD", mixed.next("INR"))
        assertEquals("INR", mixed.next("USD"))
        assertEquals("INR", AccountCurrencies(listOf(acc(1, "INR", 1))).next("INR"))
    }

    @Test fun balancesAreNeverAddedAcrossCurrencies() {
        assertEquals(15_000L, mixed.balance("INR"))
        assertEquals(500L, mixed.balance("USD"))
        assertEquals(mapOf("INR" to 15_000L, "USD" to 500L), mixed.balancesByCurrency())
        assertEquals(0L, mixed.balance("USD", accountId = 1L))
    }

    @Test fun unknownAccountIsTheDefaultCurrency() {
        assertEquals(DEFAULT_CURRENCY, mixed.of(99L))
    }
}
