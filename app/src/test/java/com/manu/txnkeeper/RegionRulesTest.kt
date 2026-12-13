package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One small test per region rule, so a failure says which country's rule broke. */
class RegionRulesTest {

    private fun lines(vararg t: String) = t.map { OcrLine(it, 24) }
    private fun amount(vararg t: String) = TransactionParser.parse(lines(*t)).amount
    private fun ms(h: Int, m: Int) = (h * 60L + m) * 60_000L

    // ---- time of day (all regions)
    @Test fun timeInTheFormatsReceiptsPrint() {
        assertEquals(ms(10, 26), ReceiptTime.find("Date: 11/25/2025  Time: 10:26 AM"))
        assertEquals(ms(12, 7), ReceiptTime.find("12:07 PM, 11 Nov 2026"))
        assertEquals(ms(0, 5), ReceiptTime.find("12:05 AM"))
        assertEquals(ms(21, 17), ReceiptTime.find("TIME  9:17P"))
        assertEquals(ms(18, 29), ReceiptTime.find("Time  06.29 PM  User"))
        assertEquals(ms(8, 32), ReceiptTime.find("TIME:08:32:00"))
        assertEquals(ms(16, 35), ReceiptTime.find("14.03.2025  16:35h"))
        assertEquals(ms(20, 36), ReceiptTime.find("2018年04月03日(火)  20時36分"))
        assertNull(ReceiptTime.find("Total 1,250.50 on 12/03/2026"))
        assertNull(ReceiptTime.find("Ref 123456 order 24"))
    }

    // ---- Japan
    @Test fun japanTotalWinsOverTaxAndItems() {
        assertEquals(1280.0, amount("ポールペン  ¥220", "合計  ￥1,280", "(10%対象  ¥650 内消費税 ¥59)", "クレジット  ¥1,280"))
        assertEquals(1617.0, amount("合  ¥1.617", "現金計  ¥1.617", "お釣り  ¥405"))
        assertEquals(2180.0, amount("言十  ￥2.180", "お  ¥10.230"))
        assertEquals(38397.0, amount("小計額  ¥32,540", "合計  ¥38,397", "合計点数  10点"))
    }

    @Test fun japanDates() {
        val p = TransactionParser.parse(lines("領収書", "2019年7月18日(木)21時09分"))
        assertEquals(java.time.LocalDate.of(2019, 7, 18), java.time.Instant.ofEpochMilli(p.dateMillis!!).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
        val q = TransactionParser.parse(lines("領収証", "レシ0103  2019/11/ 9(土)  20:20"))
        assertEquals(java.time.LocalDate.of(2019, 11, 9), java.time.Instant.ofEpochMilli(q.dateMillis!!).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
    }

    @Test fun japanPaymentAndCurrency() {
        val p = TransactionParser.parse(lines("領収書", "合計 ¥420", "クレジット ¥420"))
        assertEquals("CARD", p.paymentMethod)
        assertEquals(listOf("JPY"), p.currency?.candidates)
        assertEquals("CASH", TransactionParser.parse(lines("領収書", "現金 ¥500", "合計 ¥420")).paymentMethod)
    }

    // ---- Europe
    @Test fun germanAmountToPayAndCash() {
        val p = TransactionParser.parse(lines("Quittung", "MwSt-pfl. Beträge 19%  6,30 €", "Gesamt MwSt-pfl.  7,50 €", "Zahlbetrag  9,35 €", "Barzahlung"))
        assertEquals(9.35, p.amount!!, 0.001)
        assertEquals("CASH", p.paymentMethod)
    }

    @Test fun frenchTotalWithTaxIncluded() {
        assertEquals(13.90, amount("#CDE  84 - Caisse 3", "Tota) (TVA INCL)  13.90", "TVA A 10.00% INCL. = 1.26")!!, 0.001)
    }

    @Test fun spanishTaxTotalIsNotTheTotal() {
        val p = TransactionParser.parse(lines("SUBTOTAL  \$8.50", "IMPUEST1  \$0.77", "IMPU TOTAL  \$0.77", "TOTAL  \$9.27", "EFECTIVO  \$20.00"))
        assertEquals(9.27, p.amount!!, 0.001)
        assertEquals("CASH", p.paymentMethod)
    }

    @Test fun anEmailAddressIsNotAUpiId() {
        assertNull(TransactionParser.parse(lines("Quittung", "emailaddy@email.com", "Zahlbetrag 9,35 €")).paymentMethod)
        assertEquals("UPI", TransactionParser.parse(lines("Paid to Raj", "raj@oksbi", "Rs 50")).paymentMethod)
    }

    // ---- India
    @Test fun pumpSlips() {
        assertEquals(1000.0, amount("Rate(Rs/L)  105.01", "Volume(L)  00009.52", "Amount(Rs)  ：01000.00")!!, 0.001)
        assertEquals(4516.14, amount("Rate   66.19", "Sale   4516.14")!!, 0.001)
        assertEquals(580.0, amount("VOLUME:  5.19 Ltr", "AMOUNT:  580 INR")!!, 0.001)
    }

    @Test fun netToPayAndQuantityTotal() {
        assertEquals(620.0, amount("Bill Total  590.00", "Round off  0.50", "Net To Pay  620.00")!!, 0.001)
        assertEquals(198.0, amount("Round Off  -0.46", "Total  1  198.00", "Total", "9.48")!!, 0.001)
    }

    @Test fun indianHintsSettleTheRupee() {
        val p = TransactionParser.parse(lines("GSTIN: 27CORPP3939N1ZQ", "Total Rs 450.00"))
        assertEquals(listOf("INR"), p.currency?.candidates)
    }

    // ---- North America
    @Test fun plainTotalAfterSubtotalAndTax() {
        assertEquals(15.54, amount("5 Naan  \$13.75", "Net Total:  \$13.75", "HST:  \$1.79", "TOTAL :  \$15.54")!!, 0.001)
        assertEquals(16.03, amount("Soft Drink  \$2.29", "Subtotal  \$14.77", "Tax  \$1.26", "Total  \$16.03")!!, 0.001)
    }

    @Test fun promoTextIsNotTheBill() {
        assertEquals(23.19, amount("See back of receipt for your chance to win \$1000", "SUBTOTAL  21.74", "TOTAL  23.19", "DEBIT TEND  23.19")!!, 0.001)
    }

    @Test fun addressesAndSlogansAreNotShopNames() {
        val p = TransactionParser.parse(lines("Walmart  Save money. Live better.", "2717 ROCK ISLAND PL", "SUBTOTAL  21.74", "TOTAL  23.19", "INVOICE"))
        assertEquals("Walmart", p.title)
        assertNull(TransactionParser.parse(lines("City, State ZIP", "Subtotal  \$5.00", "Tax  \$0.40", "Total  \$5.40", "Receipt")).title)
    }
}
