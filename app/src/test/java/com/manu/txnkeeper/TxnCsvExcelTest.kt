package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A CSV that was opened and saved in Excel (or another viewer) must still import. */
class TxnCsvExcelTest {

    private fun millis(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(text)!!.time

    private val header = "Date,Title,Amount,Type,Payment Method,Account,Description,Tags\r\n"

    @Test fun datesThatExcelRewrites_areRead() {
        val csv = header +
            "01-12-2026 21:22,Chai,20,EXPENSE,UPI,Main account,,\r\n" +          // seconds dropped
            "1/12/2026 9:22 pm,Lunch,\"1,250.50\",EXPENSE,UPI,Main account,,\r\n" + // 12-hour clock
            "12/25/2026 10:00,Gift,500,INCOME,CASH,Main account,,\r\n" +          // US order (25 cannot be a month)
            "02-Dec-2026,Fuel,300,EXPENSE,UPI,Main account,,\r\n"
        val r = TxnCsv.read(csv)
        assertNull(r.fileError)
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(millis("2026-12-01 21:22:00"), r.rows[0].dateTime)
        assertEquals(millis("2026-12-01 21:22:00"), r.rows[1].dateTime)
        assertEquals(125050L, r.rows[1].amountPaise)
        assertEquals(millis("2026-12-25 10:00:00"), r.rows[2].dateTime)
        assertEquals(millis("2026-12-02 00:00:00"), r.rows[3].dateTime)
    }

    @Test fun excelDayNumber_isADate() {
        // 46357.5 = 1 Dec 2026, 12:00
        val r = TxnCsv.read(header + "46357.5,Chai,20,EXPENSE,UPI,,,\r\n")
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(millis("2026-12-01 12:00:00"), r.rows.single().dateTime)
    }

    @Test fun tabAndSemicolonFiles_areRead() {
        val tab = "Date\tTitle\tAmount\tType\r\n2026-12-01 10:00:00\tChai\t20\tEXPENSE\r\n"
        assertEquals(1, TxnCsv.read(tab).rows.size)
        val semi = "Date;Title;Amount;Type\r\n2026-12-01 10:00:00;Chai;20,50;EXPENSE\r\n"
        assertEquals(2050L, TxnCsv.read(semi).rows.single().amountPaise)
    }

    @Test fun oldExcelEncodings_areDecoded() {
        val text = "Date,Title,Amount,Type\r\n2026-12-01 10:00:00,Café,20,EXPENSE\r\n"
        assertEquals("Café", TxnCsv.read(TxnCsv.decode(text.toByteArray(charset("windows-1252")))).rows.single().title)
        assertEquals("Café", TxnCsv.read(TxnCsv.decode(text.toByteArray(Charsets.UTF_8))).rows.single().title)
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        assertEquals("Café", TxnCsv.read(TxnCsv.decode(utf16)).rows.single().title)
    }

    private fun zip(vararg parts: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            parts.forEach { (name, body) ->
                z.putNextEntry(ZipEntry(name))
                z.write(body.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun xlsxWorkbook_isReadAsATable() {
        val shared = "<sst><si><t>Date</t></si><si><t>Title</t></si><si><t>Amount</t></si><si><t>Type</t></si>" +
            "<si><t>Tea &amp; snacks</t></si><si><t>EXPENSE</t></si></sst>"
        val sheet = "<worksheet><sheetData>" +
            "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c><c r=\"C1\" t=\"s\"><v>2</v></c><c r=\"D1\" t=\"s\"><v>3</v></c></row>" +
            "<row r=\"2\"><c r=\"A2\"><v>46357.5</v></c><c r=\"B2\" t=\"s\"><v>4</v></c><c r=\"C2\"><v>125.5</v></c><c r=\"D2\" t=\"s\"><v>5</v></c></row>" +
            "<row r=\"4\"><c r=\"A4\"><v>46359</v></c><c r=\"B4\" t=\"inlineStr\"><is><t>Direct</t></is></c><c r=\"D4\" t=\"str\"><v>INCOME</v></c><c r=\"C4\"><v>10</v></c></row>" +
            "</sheetData></worksheet>"
        val bytes = zip(
            "xl/workbook.xml" to "<workbook/>",
            "xl/sharedStrings.xml" to shared,
            "xl/worksheets/sheet1.xml" to sheet
        )
        val table = XlsxReader.read(ByteArrayInputStream(bytes))!!
        assertEquals(listOf("Date", "Title", "Amount", "Type"), table[0])
        assertEquals(4, table.size)                // the empty row 3 keeps its place
        val r = TxnCsv.readTable(table)
        assertNull(r.fileError)
        assertEquals(listOf("Tea & snacks", "Direct"), r.rows.map { it.title })
        assertEquals(12550L, r.rows[0].amountPaise)
        assertEquals(millis("2026-12-01 12:00:00"), r.rows[0].dateTime)
        assertEquals("INCOME", r.rows[1].type)
    }

    @Test fun anAppZip_isNotAWorkbook() {
        val bytes = zip("transactions.csv" to "Date,Title\r\n")
        assertNull(XlsxReader.read(ByteArrayInputStream(bytes)))
    }

    @Test fun columnLetters() {
        assertEquals(0, XlsxReader.columnIndex("A"))
        assertEquals(25, XlsxReader.columnIndex("Z"))
        assertEquals(26, XlsxReader.columnIndex("AA"))
    }
}
