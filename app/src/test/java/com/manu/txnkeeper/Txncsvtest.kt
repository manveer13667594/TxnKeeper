package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/** Put in app/src/test/java/com/example/txnkeeper/ . Run: right-click > Run 'TxnCsvTest'. */
class TxnCsvTest {

    private fun millis(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(text)!!.time

    private fun row(
        title: String = "Chai",
        amountPaise: Long = 2000L,
        type: String = "EXPENSE",
        description: String = "",
        account: String = "Main account",
        currency: String? = "INR"
    ) = TxnRow(millis("2026-11-02 12:15:00"), title, amountPaise, type, "UPI", account, description, currency = currency)

    @Test fun roundTrip_keepsEveryField_includingCommasQuotesAndNewlines() {
        val rows = listOf(
            row(),
            row(title = "Dal, rice \"thali\"", amountPaise = 125050L, type = "INCOME", description = "line one\nline two, with comma"),
            row(title = "₹ symbol ok", account = "HDFC; savings")
        )
        val back = TxnCsv.read(TxnCsv.write(rows))
        assertNull(back.fileError)
        assertTrue(back.errors.isEmpty())
        assertEquals(rows, back.rows)
    }

    @Test fun text_startingLikeAFormula_isGuardedInTheFileAndRestoredOnImport() {
        val csv = TxnCsv.write(listOf(row(title = "=SUM(A1)", description = "-5 refund")))
        assertTrue(csv.contains("'=SUM(A1)"))
        val back = TxnCsv.read(csv).rows.single()
        assertEquals("=SUM(A1)", back.title)
        assertEquals("-5 refund", back.description)
    }

    @Test fun read_acceptsIndianDates_semicolons_andReorderedColumns() {
        val csv = "Amount;Type;Title;Date\n1,25,000;credit;Salary;02/11/2026 09:30\n"
        val r = TxnCsv.read(csv).rows.single()
        assertEquals(12_500_000L, r.amountPaise)
        assertEquals("INCOME", r.type)
        assertEquals(millis("2026-11-02 09:30:00"), r.dateTime)
        assertEquals("CASH", r.paymentMethod)   // column missing -> CASH
    }

    @Test fun read_reportsBadRows_andKeepsGoodOnes() {
        val csv = "Date,Title,Amount,Type\n" +
                "2026-11-02,Good,10,EXPENSE\n" +
                "not a date,Bad date,10,EXPENSE\n" +
                "2026-11-02,Bad amount,abc,EXPENSE\n" +
                "2026-11-02,Bad type,10,maybe\n" +
                "2026-11-02,,10,EXPENSE\n"
        val result = TxnCsv.read(csv)
        assertEquals(listOf("Good"), result.rows.map { it.title })
        assertEquals(listOf(3, 4, 5, 6), result.errors.map { it.row })
    }

    @Test fun read_missingRequiredColumn_isAFileError() {
        val result = TxnCsv.read("Date,Title,Amount\n2026-11-02,Chai,20\n")
        assertNotNull(result.fileError)
        assertTrue(result.rows.isEmpty())
    }

    @Test fun read_emptyFile_isAFileError() {
        assertNotNull(TxnCsv.read("").fileError)
        assertNotNull(TxnCsv.read("\n\n").fileError)
    }

    @Test fun amount_decimalCommaIsNotMistakenForThousands() {
        assertEquals(1250L, TxnCsv.parseAmountPaise("12,50"))
        assertEquals(125000L, TxnCsv.parseAmountPaise("1,250"))
        assertEquals(125050L, TxnCsv.parseAmountPaise("₹1,250.50"))
        assertNull(TxnCsv.parseAmountPaise("1.250,50"))   // ambiguous: rejected instead of guessed
        assertNull(TxnCsv.parseAmountPaise("NaN"))
    }

    @Test fun date_needsTheWholeTextToMatch_andASaneYear() {
        val parsers = listOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false })
        assertNotNull(TxnCsv.parseDate("2026-11-02", parsers))
        assertNull(TxnCsv.parseDate("2026-11-02 and more", parsers))
        assertNull(TxnCsv.parseDate("0026-11-02", parsers))
        assertNull(TxnCsv.parseDate("2026-13-45", parsers))
    }

    @Test fun image_columnIsWrittenOnlyOnRequest_andReadBack() {
        val rows = listOf(
            row().copy(imageFile = "r_20261102-121500_ab12cd34.jpg"),
            row(title = "Tea")
        )
        val plain = TxnCsv.write(rows)
        assertFalse(plain.contains("Image"))

        val withImages = TxnCsv.write(rows, withImageColumn = true)
        assertTrue(withImages.lineSequence().first().endsWith(",Image"))
        val back = TxnCsv.read(withImages)
        assertNull(back.fileError)
        assertEquals(rows, back.rows)
    }

    @Test fun image_aFileWithoutTheColumnHasNoImages() {
        val back = TxnCsv.read(TxnCsv.write(listOf(row().copy(imageFile = "r_x.jpg"))))
        assertNull(back.rows.single().imageFile)
    }

    // ---------------------------------------------------------------- currency

    @Test fun currency_roundTripsPerRow() {
        val rows = listOf(row(currency = "INR"), row(title = "Coffee", amountPaise = 450L, currency = "USD"), row(title = "Ramen", amountPaise = 90000L, currency = "JPY"))
        val back = TxnCsv.read(TxnCsv.write(rows))
        assertTrue(back.errors.isEmpty())
        assertEquals(listOf("INR", "USD", "JPY"), back.rows.map { it.currency })
    }

    @Test fun currency_oldFileWithoutTheColumnHasNoCurrency() {
        val r = TxnCsv.read("Date,Title,Amount,Type\n2026-11-02,Chai,20,EXPENSE\n").rows.single()
        assertNull(r.currency)
        assertEquals(2000L, r.amountPaise)
    }

    @Test fun currency_columnWinsAndUnsupportedCodeIsARowError() {
        val ok = TxnCsv.read("Date,Title,Amount,Type,Currency\n2026-11-02,Coffee,4.50,EXPENSE,usd\n").rows.single()
        assertEquals("USD", ok.currency)
        assertEquals(450L, ok.amountPaise)
        val bad = TxnCsv.read("Date,Title,Amount,Type,Currency\n2026-11-02,Coffee,4.50,EXPENSE,ZZZ\n")
        assertTrue(bad.rows.isEmpty())
        assertEquals(1, bad.errors.size)
    }

    @Test fun amount_withSymbolOrCodeNamesItsCurrency() {
        assertEquals(1250L to "USD", TxnCsv.parseAmountWithCurrency("USD 12.50"))
        assertEquals(1200L to "EUR", TxnCsv.parseAmountWithCurrency("12 EUR"))
        assertEquals(30000L to "INR", TxnCsv.parseAmountWithCurrency("Rs. 300"))
        assertEquals(1200L to null, TxnCsv.parseAmountWithCurrency("$12"))   // "$" alone is ambiguous
    }
}
