package com.manu.txnkeeper

/** How an import ended, for the icon and colour of the result popup. */
enum class ImportOutcome { ADDED, NOTHING_NEW, FAILED }

/** One "label: value" line of the result popup. */
data class ImportFact(val label: String, val value: String)

/**
 * What the app tells the user after an import: a title, one sentence that says what changed, a few
 * numbers, and anything that went wrong. Plain Kotlin (no Android), so the wording can be tested.
 */
data class ImportReport(
    val outcome: ImportOutcome,
    val title: String,
    val message: String,
    val facts: List<ImportFact> = emptyList(),
    /** Shown in red. */
    val problems: List<String> = emptyList()
) {
    companion object {
        private const val MAX_SHOWN_ROWS = 5
        private const val MAX_SHOWN_ACCOUNTS = 4

        private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"

        /** [skippedRows] is each unreadable row as (row number, reason). */
        fun of(
            imported: Int,
            duplicates: Int,
            skippedRows: List<Pair<Int, String>>,
            accountsCreated: List<String>,
            imagesAdded: Int,
            imagesMissing: Int,
            fileError: String?
        ): ImportReport {
            if (fileError != null) return failed(fileError)

            val problems = mutableListOf<String>()
            if (imagesMissing > 0) {
                problems += "${count(imagesMissing, "image")} ${if (imagesMissing == 1) "was" else "were"} missing from the ZIP."
            }
            if (skippedRows.isNotEmpty()) {
                problems += "${count(skippedRows.size, "row")} could not be read:"
                skippedRows.take(MAX_SHOWN_ROWS).forEach { (row, reason) -> problems += "Row $row: $reason" }
                if (skippedRows.size > MAX_SHOWN_ROWS) problems += "…and ${skippedRows.size - MAX_SHOWN_ROWS} more"
            }

            val accounts = if (accountsCreated.isEmpty()) null else {
                val shown = accountsCreated.take(MAX_SHOWN_ACCOUNTS).joinToString(", ")
                val more = accountsCreated.size - MAX_SHOWN_ACCOUNTS
                ImportFact(
                    if (accountsCreated.size == 1) "New account" else "New accounts",
                    if (more > 0) "$shown +$more more" else shown
                )
            }
            val skipped = if (duplicates > 0) ImportFact("Already in the app, skipped", "$duplicates") else null

            return when {
                imported > 0 -> ImportReport(
                    ImportOutcome.ADDED,
                    "Import complete",
                    "${count(imported, "transaction")} added.",
                    listOfNotNull(
                        skipped,
                        if (imagesAdded > 0) ImportFact("Images added", "$imagesAdded") else null,
                        accounts
                    ),
                    problems
                )
                // No new rows, but the ZIP completed transactions that had no image
                imagesAdded > 0 -> ImportReport(
                    ImportOutcome.ADDED,
                    "Import complete",
                    "${count(imagesAdded, "image")} added to transactions you already had.",
                    listOfNotNull(skipped, accounts),
                    problems
                )
                else -> ImportReport(
                    ImportOutcome.NOTHING_NEW,
                    "Nothing new to add",
                    when {
                        duplicates > 0 && skippedRows.isEmpty() ->
                            if (duplicates == 1) "The transaction in this file is already in the app."
                            else "All $duplicates transactions in this file are already in the app."
                        duplicates > 0 ->
                            "${count(duplicates, "transaction")} in this file ${if (duplicates == 1) "is" else "are"} already in the app."
                        skippedRows.isNotEmpty() -> "No transactions could be read from this file."
                        else -> "This file has no transactions."
                    },
                    listOfNotNull(accounts),
                    problems
                )
            }
        }

        fun failed(reason: String): ImportReport = ImportReport(
            ImportOutcome.FAILED,
            "Import didn't finish",
            "Nothing was imported.",
            problems = listOf(reason)
        )
    }
}
