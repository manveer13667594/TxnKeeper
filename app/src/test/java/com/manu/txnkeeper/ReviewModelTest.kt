package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewModelTest {

    // A small receipt: line 0 "Cafe Aroma", line 1 "Total Rs 450.00", line 2 "14/03/2026 17:30", line 3 "Paid by UPI"
    private fun receipt(): Pair<List<OcrWord>, String> {
        val raw = ArrayList<RawWord>()
        fun w(t: String, l: Int, x: Int, h: Int = 20) { raw.add(RawWord(t, x, l * 40, x + t.length * 10, l * 40 + h, l)) }
        w("Cafe", 0, 0, 40); w("Aroma", 0, 60, 40)
        w("Total", 1, 0); w("Rs", 1, 80); w("450.00", 1, 120, 30)
        w("14/03/2026", 2, 0); w("17:30", 2, 150)
        w("Paid", 3, 0); w("by", 3, 50); w("UPI", 3, 80)
        return ReviewLogic.layout(raw)
    }

    @Test fun layoutGivesOffsetsInTheJoinedText() {
        val (words, text) = receipt()
        assertEquals("Cafe Aroma\nTotal Rs 450.00\n14/03/2026 17:30\nPaid by UPI", text)
        words.forEach { assertEquals(it.text, text.substring(it.start, it.end)) }
    }

    @Test fun wordsInSpanAndWordAt() {
        val (words, text) = receipt()
        val i = text.indexOf("450.00")
        assertEquals(listOf(4), ReviewLogic.wordsInSpan(words, i, i + 6))
        assertEquals(4, ReviewLogic.wordAt(words, 130f, 10f + 40, 2f))
        assertNull(ReviewLogic.wordAt(words, 900f, 900f, 5f))
    }

    @Test fun startingLabelsFromTheParsers() {
        val (words, _) = receipt()
        val normal = ParsedTransaction(title = "Cafe Aroma", amount = 450.0, paymentMethod = "UPI", dateMillis = java.time.LocalDate.of(2026, 3, 14).atTime(12, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), timeOfDayMs = (17 * 60L + 30) * 60_000L)
        val labels = ReviewLogic.initialLabels(words, normal)
        assertEquals(ReviewLabel.TITLE, labels[0]); assertEquals(ReviewLabel.TITLE, labels[1])
        assertEquals(ReviewLabel.AMOUNT, labels[4])
        assertEquals(ReviewLabel.PAYMENT, labels[9])
        assertEquals(ReviewLabel.DATE, labels[5])
        assertEquals(ReviewLabel.TIME, labels[6])
    }

    @Test fun textsAreInReadingOrder() {
        val (words, _) = receipt()
        val texts = ReviewLogic.fieldTexts(words, mapOf(1 to ReviewLabel.TITLE, 0 to ReviewLabel.TITLE, 4 to ReviewLabel.AMOUNT))
        assertEquals("Cafe Aroma", texts[ReviewLabel.TITLE])
        assertEquals("450.00", texts[ReviewLabel.AMOUNT])
    }

    @Test fun untouchedFieldsKeepTheBaseAndTouchedOnesFollowTheWords() {
        val (words, _) = receipt()
        val base = ParsedTransaction(title = "Cafe Aroma", amount = 450.0, type = "EXPENSE", paymentMethod = "UPI")
        // The user marks "Total" as the title instead, and nothing else
        val applied = ReviewLogic.apply(words, mapOf(2 to ReviewLabel.TITLE), setOf(ReviewLabel.TITLE), base)
        assertEquals("Total", applied.parsed.title)
        assertEquals(450.0, applied.parsed.amount!!, 0.001)
        assertEquals("UPI", applied.parsed.paymentMethod)
        assertEquals("EXPENSE", applied.parsed.type)
    }

    @Test fun anEmptiedLabelClearsTheField() {
        val (words, _) = receipt()
        val base = ParsedTransaction(amount = 450.0, paymentMethod = "UPI")
        val applied = ReviewLogic.apply(words, emptyMap(), setOf(ReviewLabel.PAYMENT), base)
        assertNull(applied.parsed.paymentMethod)
        assertEquals(450.0, applied.parsed.amount!!, 0.001)
    }

    @Test fun unreadableTextIsReportedAndKeepsTheBase() {
        val (words, _) = receipt()
        val base = ParsedTransaction(amount = 450.0)
        val applied = ReviewLogic.apply(words, mapOf(0 to ReviewLabel.AMOUNT), setOf(ReviewLabel.AMOUNT), base)
        assertEquals(450.0, applied.parsed.amount!!, 0.001)
        assertEquals(1, applied.problems.size)
    }

    @Test fun amountDateTimeAndPaymentAreReadFromWords() {
        val (words, _) = receipt()
        val labels = mapOf(3 to ReviewLabel.AMOUNT, 4 to ReviewLabel.AMOUNT, 5 to ReviewLabel.DATE, 6 to ReviewLabel.TIME, 9 to ReviewLabel.PAYMENT)
        val applied = ReviewLogic.apply(words, labels, labels.values.toSet(), ParsedTransaction())
        assertEquals(450.0, applied.parsed.amount!!, 0.001)
        assertEquals((17 * 60L + 30) * 60_000L, applied.parsed.timeOfDayMs)
        assertEquals("UPI", applied.parsed.paymentMethod)
        assertTrue(applied.parsed.dateMillis != null)
        assertTrue(applied.problems.isEmpty())
    }
}
