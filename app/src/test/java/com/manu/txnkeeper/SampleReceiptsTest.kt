package com.manu.txnkeeper

import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

/**
 * Real receipts scanned on a phone (US, India, Japan, Germany, France, Spain...), read by the whole
 * text pipeline. resources/sample_receipts.tsv holds what the phone's OCR returned; the expectations
 * in sample_receipts_expected.tsv were checked by hand against that text (the user's own saved values
 * were sometimes defaults or slips, so they are not used as the truth).
 *
 * A new region rule must not make any of these worse: every expectation has to pass.
 */
class SampleReceiptsTest {

    private val day = SimpleDateFormat("yyyy-MM-dd").apply { timeZone = TimeZone.getDefault() }

    private fun resource(name: String) =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).readLines()

    private fun readAll(): Map<Int, ParsedTransaction> = resource("sample_receipts.tsv").associate { row ->
        val c = row.split("\t")
        val lines = c[2].split("␞").map { OcrLine(it.substringAfter("@@"), it.substringBefore("@@").toInt()) }
        val fixed = OcrCorrector.correct(lines)
        c[0].toInt() to ReceiptInterpreter.fillFromRows(TransactionParser.parse(fixed.lines), lines)
    }

    @Test fun everyCheckedFieldOfEveryReceiptIsRead() {
        val parsed = readAll()
        val misses = ArrayList<String>()
        var checks = 0
        for (row in resource("sample_receipts_expected.tsv").filter { it.isNotBlank() && !it.startsWith("#") }) {
            val c = row.split("\t")
            val id = c[0].toInt()
            val p = parsed.getValue(id)
            fun check(field: String, expected: String, actual: String?) {
                if (expected.isEmpty()) return
                checks++
                if (expected != (actual ?: "null")) misses.add("#$id $field: expected $expected but got $actual")
            }
            check("amount", c.getOrElse(1) { "" }, p.amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() })
            check("date", c.getOrElse(2) { "" }, p.dateMillis?.let { day.format(Date(it)) })
            check("time", c.getOrElse(3) { "" }, p.timeOfDayMs?.let { "%02d:%02d".format(it / 3_600_000, it / 60_000 % 60) })
            check("payment", c.getOrElse(4) { "" }, p.paymentMethod)
            check("currency", c.getOrElse(5) { "" }, p.currency?.candidates?.joinToString("/"))
        }
        println("sample receipts: ${checks - misses.size}/$checks")
        assertTrue(misses.joinToString("\n"), misses.isEmpty())
    }
}
