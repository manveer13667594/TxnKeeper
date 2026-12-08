package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportAccountsTest {

    private val known = mapOf("main" to "INR")

    @Test fun rowWithoutCurrencyUsesTheName() {
        assertEquals("Main", ImportAccounts.targetName("Main", null) { known[it] })
    }

    @Test fun sameCurrencyKeepsTheAccount() {
        assertEquals("Main", ImportAccounts.targetName(" Main ", "INR") { known[it] })
    }

    @Test fun differentCurrencyGoesToASeparateAccount() {
        assertEquals("Main (USD)", ImportAccounts.targetName("Main", "USD") { known[it] })
    }

    @Test fun unknownAccountKeepsTheName() {
        assertEquals("Travel", ImportAccounts.targetName("Travel", "EUR") { known[it] })
    }

    @Test fun exportSummaryHasOneLinePerCurrency() {
        fun r(type: String, paise: Long, cur: String) = TxnRow(0L, "t", paise, type, "CASH", "A", "", currency = cur)
        assertEquals(1, exportSummaryLines(listOf(r("INCOME", 100, "INR"), r("EXPENSE", 50, "INR"))).size)
        val lines = exportSummaryLines(listOf(r("INCOME", 100, "INR"), r("EXPENSE", 50, "USD")))
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("INR"))
        assertTrue(lines[1].startsWith("USD"))
    }
}
