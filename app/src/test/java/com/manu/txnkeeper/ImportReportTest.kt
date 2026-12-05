package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportReportTest {

    private fun report(
        imported: Int = 0, duplicates: Int = 0, skipped: List<Pair<Int, String>> = emptyList(),
        accounts: List<String> = emptyList(), images: Int = 0, missing: Int = 0, error: String? = null
    ) = ImportReport.of(imported, duplicates, skipped, accounts, images, missing, error)

    @Test
    fun addedTransactionsAreSaidClearly() {
        val r = report(imported = 12, duplicates = 3, accounts = listOf("HDFC"), images = 2)
        assertEquals(ImportOutcome.ADDED, r.outcome)
        assertEquals("12 transactions added.", r.message)
        assertEquals(listOf("3", "2", "HDFC"), r.facts.map { it.value })
        assertTrue(r.problems.isEmpty())
    }

    @Test
    fun sameFileAgainSaysNothingNew() {
        val r = report(duplicates = 5)
        assertEquals(ImportOutcome.NOTHING_NEW, r.outcome)
        assertEquals("All 5 transactions in this file are already in the app.", r.message)
        assertEquals("The transaction in this file is already in the app.", report(duplicates = 1).message)
    }

    @Test
    fun imagesOnlyStillCountsAsAChange() {
        val r = report(duplicates = 4, images = 1)
        assertEquals(ImportOutcome.ADDED, r.outcome)
        assertEquals("1 image added to transactions you already had.", r.message)
    }

    @Test
    fun emptyAndUnreadableFiles() {
        assertEquals("This file has no transactions.", report().message)
        val bad = report(skipped = (2..9).map { it to "Bad date" })
        assertEquals("No transactions could be read from this file.", bad.message)
        assertEquals("8 rows could not be read:", bad.problems.first())
        assertEquals("…and 3 more", bad.problems.last())
    }

    @Test
    fun fileErrorMeansNothingWasImported() {
        val r = report(error = "This ZIP file could not be read.")
        assertEquals(ImportOutcome.FAILED, r.outcome)
        assertEquals("Nothing was imported.", r.message)
        assertEquals(listOf("This ZIP file could not be read."), r.problems)
    }

    @Test
    fun longAccountListIsShortened() {
        val r = report(imported = 1, accounts = listOf("A", "B", "C", "D", "E", "F"))
        assertEquals("1 transaction added.", r.message)
        assertEquals("A, B, C, D +2 more", r.facts.single().value)
    }
}
