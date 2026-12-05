package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CsvTableTest {
    private val raw = listOf(
        listOf("﻿Date", "Title", "Amount", "Type"),
        listOf("2026-12-01 10:00:00", "Tea", "20.00", "EXPENSE"),
        listOf("", "", "", ""),
        listOf("2026-12-02 09:30:00", "Salary", "5000.00", "INCOME", "extra")
    )

    @Test fun firstRowIsHeaderAndBlankRowsAreDropped() {
        val t = CsvTable.of(raw)!!
        assertEquals(listOf("Date", "Title", "Amount", "Type"), t.header)
        assertEquals(2, t.rows.size)
        assertEquals(5, t.columns)
    }

    @Test fun cellsBeyondARowAreEmpty() {
        val t = CsvTable.of(raw)!!
        assertEquals("", t.cell(0, 4))
        assertEquals("extra", t.cell(1, 4))
    }

    @Test fun columnLookupIgnoresCaseAndSpaces() {
        val t = CsvTable.of(listOf(listOf("Payment Method", "TYPE"), listOf("Cash", "INCOME")))!!
        assertEquals(1, t.columnOf("type"))
        assertEquals(0, t.columnOf("paymentmethod"))
        assertEquals(-1, t.columnOf("Tags"))
    }

    @Test fun searchFindsAnyCellAndBlankShowsAll() {
        val t = CsvTable.of(raw)!!
        assertEquals(listOf(0, 1), t.search("  "))
        assertEquals(listOf(1), t.search("salary"))
        assertEquals(emptyList<Int>(), t.search("zzz"))
    }

    @Test fun widthsAreKeptInRange() {
        val t = CsvTable.of(listOf(listOf("A", "B"), listOf("x".repeat(100), "y")))!!
        assertEquals(listOf(28, 6), t.widthsInChars())
    }

    @Test fun emptyInputGivesNoTable() {
        assertNull(CsvTable.of(emptyList()))
        assertNull(CsvTable.of(listOf(listOf("", " "))))
    }

    @Test fun everyRowIsKeptNoMatterHowMany() {
        val big = listOf(listOf("Date", "Title")) + (1..5000).map { listOf("d$it", "t$it") }
        assertEquals(5000, CsvTable.of(big)!!.rows.size)
    }
}
