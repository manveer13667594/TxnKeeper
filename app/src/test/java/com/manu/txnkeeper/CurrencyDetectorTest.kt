package com.manu.txnkeeper

import com.manu.txnkeeper.data.local.AccountSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrencyDetectorTest {

    private fun primary(text: String) = CurrencyDetector.detect(text)?.primary
    private fun exact(text: String) = CurrencyDetector.detect(text)?.takeIf { it.isExact }?.primary

    // ------------------------------------------------------------------ reading text

    @Test fun symbolsAndCodesNextToNumbers() {
        assertEquals("INR", exact("Paid ₹450 to Zomato"))
        assertEquals("EUR", exact("Total € 12,50"))
        assertEquals("GBP", exact("£3.20"))
        assertEquals("USD", exact("Amount: USD 12.50"))
        assertEquals("USD", exact("Charged US$ 5"))
        assertEquals("CHF", exact("Total 45.00 CHF"))
        assertEquals("JPY", exact("合計 1,250 円"))
        assertEquals("CAD", exact("Canadian dollars 5"))
        assertEquals("QAR", exact("Taxi QAR 40"))      // not a "common" code: only read in capitals
    }

    @Test fun doubtfulSignsKeepAllReadings() {
        val dollar = CurrencyDetector.detect("Coffee $5")!!
        assertFalse(dollar.isExact)
        assertEquals("USD", dollar.primary)
        assertTrue("CAD" in dollar.candidates)

        val yen = CurrencyDetector.detect("¥1,200")!!
        assertEquals(listOf("JPY", "CNY"), yen.candidates)

        val rs = CurrencyDetector.detect("Rs. 450 debited")!!
        assertEquals("INR", rs.primary)
        assertTrue("PKR" in rs.candidates)
    }

    @Test fun ordinaryTextIsNotACurrency() {
        assertNull(CurrencyDetector.detect("Thank yours truly, order 12 items"))
        assertNull(CurrencyDetector.detect("TAX 18 QTY 3 MRP 120"))
        assertNull(CurrencyDetector.detect("ALL 500"))      // a real code, but also a word
        assertNull(CurrencyDetector.detect("I will try 5 times"))
        assertNull(CurrencyDetector.detect("Chicken 2 pounds\nRice 5 pounds\nTotal 14.50"))   // a weight
        assertEquals("GBP", primary("Total pounds 14"))
        assertNull(CurrencyDetector.detect(""))
    }

    @Test fun mostMentionedWinsAndTiesGoToTheFirst() {
        assertEquals("USD", primary("USD 50 charged (INR 4,150)"))
        assertEquals("GBP", primary("EUR 5 ... GBP 3 ... GBP 4"))
        assertEquals("INR", primary("Rs 500 debited. Avl Bal Rs 9000"))
    }

    @Test fun signAtTheEndOfALine() {
        assertEquals("INR", CurrencyDetector.atEnd("credited with Rs")?.primary)
        assertEquals("USD", CurrencyDetector.atEnd("credited with USD")?.primary)
        assertNull(CurrencyDetector.atEnd("Total"))
    }

    @Test fun signBeforeAFigure() {
        val text = "Total USD 12.50"
        assertEquals("USD", CurrencyDetector.before(text, text.indexOf("12"))?.primary)
        assertNull(CurrencyDetector.before(text, 0))
    }

    // ------------------------------------------------------------------ receipts and speech

    private fun lines(vararg t: String) = t.map { OcrLine(it, 20) }

    @Test fun receiptTakesTheSignOfItsAmount() {
        val chf = TransactionParser.parse(lines("Cafe Central", "Total CHF 45.00"))
        assertEquals(45.0, chf.amount!!, 0.001)
        assertEquals("CHF", chf.currency?.primary)

        val yen = TransactionParser.parse(lines("Paid to Ramen House", "¥1,250", "Payment successful"))
        assertEquals(listOf("JPY", "CNY"), yen.currency?.candidates)

        val sms = TransactionParser.parse(lines("Rs 500 debited from A/c XX1234 at AMAZON. Avl Bal Rs 9000"))
        assertEquals(500.0, sms.amount!!, 0.001)
        assertEquals("INR", sms.currency?.primary)
    }

    @Test fun amountWithItsSignOnTheLineAbove() {
        val p = TransactionParser.parse(lines("Your account was credited with USD", "2,622.00 on 18/09/2026"))
        assertEquals(2622.0, p.amount!!, 0.001)
        assertEquals("USD", p.currency?.primary)
    }

    @Test fun receiptWithNoSignHasNoCurrency() {
        val p = TransactionParser.parse(lines("Paid to Rahul", "500", "Payment successful"))
        assertNull(p.currency)
    }

    @Test fun currencyDoesNotMakeAScanLookNonEmpty() {
        assertTrue(ParsedTransaction(currency = CurrencyMention(listOf("USD"))).isEmpty)
    }

    @Test fun spokenCurrency() {
        fun say(s: String) = SpokenTransactionParser.parseAll(s).map { it.currency }
        assertEquals("INR", say("paid 500 rupees to Rahul").single()?.primary)
        assertEquals("USD", say("paid 20 US dollars for lunch").single()?.primary)
        assertEquals("CAD", say("paid 20 canadian dollars for lunch").single()?.primary)
        assertEquals("JPY", say("paid 1500 yen for ramen").single()?.primary)
        assertEquals("EUR", say("I spent 12 euros on coffee").single()?.primary)
        assertFalse(say("paid 5 dollars to Amit").single()!!.isExact)
        assertNull(say("paid 500 to Rahul").single())
    }

    @Test fun spokenAmountIsUnchangedByCurrencyWords() {
        val p = SpokenTransactionParser.parse("paid 1500 yen to Rahul for ramen")
        assertEquals(1500.0, p.amount!!, 0.001)
        assertEquals("Rahul", p.title)
    }

    @Test fun eachSpokenEntryKeepsItsOwnCurrency() {
        val all = SpokenTransactionParser.parseAll("paid 500 rupees to Rahul and then paid 20 dollars to Sam")
        assertEquals(2, all.size)
        assertEquals("INR", all[0].currency?.primary)
        assertEquals("USD", all[1].currency?.primary)
    }

    // ------------------------------------------------------------------ choosing the account

    private fun acc(id: Long, currency: String) =
        AccountSummary(id = id, name = "A$id", type = "BANK", openingBalancePaise = 0, balancePaise = 0, txnCount = 0, currency = currency)

    private val usd = CurrencyMention(listOf("USD"))
    private val dollar = CurrencyMention(listOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "MXN"))

    @Test fun exactMentionResolvesToItself() {
        assertEquals("JPY", CurrencyChoice.resolve(CurrencyMention(listOf("JPY")), "INR", "INR", listOf("INR")))
    }

    @Test fun doubtfulMentionPrefersWhatTheUserWorksIn() {
        // the current account first, then the app default, then other accounts, then the usual reading
        assertEquals("CAD", CurrencyChoice.resolve(dollar, "CAD", "USD", listOf("CAD", "USD")))
        assertEquals("AUD", CurrencyChoice.resolve(dollar, "INR", "AUD", listOf("INR")))
        assertEquals("CAD", CurrencyChoice.resolve(dollar, "INR", "INR", listOf("INR", "CAD")))
        assertEquals("USD", CurrencyChoice.resolve(dollar, "INR", "INR", listOf("INR")))
        val yen = CurrencyMention(listOf("JPY", "CNY"))
        assertEquals("CNY", CurrencyChoice.resolve(yen, "INR", "CNY", listOf("INR")))
        assertEquals("JPY", CurrencyChoice.resolve(yen, "INR", "INR", listOf("INR")))
    }

    @Test fun decisionKeepsSwitchesOrAsksForAnAccount() {
        val accounts = listOf(acc(1, "INR"), acc(2, "USD"))
        assertEquals(CurrencyDecision.Keep, CurrencyChoice.decide(CurrencyMention(listOf("INR")), accounts, 1, "INR"))
        assertEquals(CurrencyDecision.UseAccount(2), CurrencyChoice.decide(usd, accounts, 1, "INR"))
        assertEquals(CurrencyDecision.Keep, CurrencyChoice.decide(usd, accounts, 2, "INR"))
        assertEquals(CurrencyDecision.NeedAccount("JPY"), CurrencyChoice.decide(CurrencyMention(listOf("JPY")), accounts, 1, "INR"))
        // "$" with only a rupee account: an account in the usual dollar is offered
        assertEquals(CurrencyDecision.NeedAccount("USD"), CurrencyChoice.decide(dollar, listOf(acc(1, "INR")), 1, "INR"))
    }

    @Test fun severalAccountsInTheSameCurrencyUseTheDefaultAccount() {
        val accounts = listOf(acc(1, "INR"), acc(2, "USD"), acc(3, "USD"))
        assertEquals(CurrencyDecision.UseAccount(2), CurrencyChoice.decide(usd, accounts, 1, "INR"))
        assertEquals(CurrencyDecision.UseAccount(3), CurrencyChoice.decide(usd, accounts, 1, "INR", preferredAccountId = 3))
    }

    @Test fun unusableCurrencyChangesNothing() {
        val accounts = listOf(acc(1, "INR"))
        // Kuwaiti dinar has three decimals: the app does not offer it
        assertEquals(CurrencyDecision.Keep, CurrencyChoice.decide(CurrencyMention(listOf("KWD")), accounts, 1, "INR"))
        assertEquals(CurrencyDecision.Keep, CurrencyChoice.decide(usd, emptyList(), null, "INR"))
    }

    @Test fun appDefaultCurrencyFollowsSettingsThenThePhone() {
        val before = Currencies.preferred
        try {
            Currencies.preferred = "EUR"
            assertEquals("EUR", Currencies.appDefault())
            Currencies.preferred = "ZZZ"                 // not a currency the app knows
            assertEquals(Currencies.forPhone(), Currencies.appDefault())
            Currencies.preferred = null
            assertEquals(Currencies.forPhone(), Currencies.appDefault())
        } finally {
            Currencies.preferred = before
        }
    }
}
