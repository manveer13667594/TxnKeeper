package com.manu.txnkeeper

/**
 * A CSV (or the first sheet of an Excel file) as a plain table, for the in-app viewer. The first
 * non-empty row is the header; blank rows are dropped. Nothing is cut: every row of the file is here.
 */
class CsvTable private constructor(
    val header: List<String>,
    val rows: List<List<String>>
) {
    /** The widest row or header decides how many columns the viewer draws. */
    val columns: Int = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)

    fun cell(row: Int, column: Int): String = rows[row].getOrNull(column).orEmpty()

    /** Position of the column whose header is [name] (ignoring case and spaces), or -1. */
    fun columnOf(name: String): Int {
        val want = name.filter { !it.isWhitespace() }
        return header.indexOfFirst { it.filter { c -> !c.isWhitespace() }.equals(want, ignoreCase = true) }
    }

    /** Indexes of the rows with [query] in any cell (ignoring case); every row when the query is blank. */
    fun search(query: String): List<Int> {
        val q = query.trim()
        if (q.isEmpty()) return rows.indices.toList()
        return rows.indices.filter { i -> rows[i].any { it.contains(q, ignoreCase = true) } }
    }

    /**
     * How many characters wide each column should be: the longest text in it (looking at the first
     * [sample] rows and the header), kept between [min] and [max].
     */
    fun widthsInChars(sample: Int = 300, min: Int = 6, max: Int = 28): List<Int> =
        (0 until columns).map { c ->
            var longest = header.getOrNull(c)?.length ?: 0
            for (r in 0 until minOf(rows.size, sample)) {
                val len = rows[r].getOrNull(c)?.length ?: 0
                if (len > longest) longest = len
            }
            longest.coerceIn(min, max)
        }

    companion object {
        /** Null when there is nothing in the table at all. */
        fun of(table: List<List<String>>): CsvTable? {
            val used = table.filter { row -> row.any { it.isNotBlank() } }
            if (used.isEmpty()) return null
            val header = used.first().mapIndexed { i, s -> if (i == 0) s.removePrefix("﻿") else s }
            return CsvTable(header.map { it.trim() }, used.drop(1))
        }
    }
}
