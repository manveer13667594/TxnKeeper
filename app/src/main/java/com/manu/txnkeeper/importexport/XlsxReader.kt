package com.manu.txnkeeper

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Reads the first sheet of an Excel workbook (.xlsx) as a table of text cells, so a CSV that was
 * opened and saved in Excel (which makes it .xlsx) still imports. Plain Kotlin, no Android.
 * A date cell comes out as its Excel day number; [TxnCsv] turns that into a date.
 */
object XlsxReader {
    private const val MAX_PART_BYTES = 64 * 1024 * 1024
    private val SHEET_FILE = Regex("""xl/worksheets/sheet(\d+)\.xml""")
    private val SI = Regex("<si\\b[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)
    private val PHONETIC = Regex("<rPh\\b.*?</rPh>", RegexOption.DOT_MATCHES_ALL)
    private val TEXT = Regex("<t\\b[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
    private val ROW = Regex("<row\\b([^>]*?)(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
    private val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val ROW_NUMBER = Regex("""\br="(\d+)"""")
    private val CELL_REF = Regex("""\br="([A-Za-z]+)\d+"""")
    private val CELL_TYPE = Regex("""\bt="([^"]*)"""")
    private val VALUE = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#\\d+|lt|gt|quot|apos|amp);")

    /** The rows of the first sheet, or null when [input] is not an Excel workbook. */
    fun read(input: InputStream): List<List<String>>? {
        var isWorkbook = false
        var shared: ByteArray? = null
        var sheet: ByteArray? = null
        var sheetNumber = Int.MAX_VALUE
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name
                if (name == "xl/workbook.xml") {
                    isWorkbook = true
                } else if (name == "xl/sharedStrings.xml") {
                    shared = readPart(zip)
                } else {
                    val number = SHEET_FILE.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    if (number < sheetNumber) {
                        sheetNumber = number
                        sheet = readPart(zip)
                    }
                }
            }
        }
        if (!isWorkbook) return null
        val sheetXml = sheet ?: return emptyList()
        val strings = shared?.let { parseSharedStrings(String(it, Charsets.UTF_8)) }.orEmpty()
        return parseSheet(String(sheetXml, Charsets.UTF_8), strings)
    }

    private fun readPart(zip: ZipInputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = zip.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            check(out.size() <= MAX_PART_BYTES) { "The Excel file is too large." }
        }
        return out.toByteArray()
    }

    internal fun parseSharedStrings(xml: String): List<String> =
        SI.findAll(xml).map { si ->
            val body = si.groupValues[1].replace(PHONETIC, "")
            TEXT.findAll(body).joinToString("") { unescape(it.groupValues[1]) }
        }.toList()

    internal fun parseSheet(xml: String, strings: List<String>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var lastRow = 0
        for (rowMatch in ROW.findAll(xml)) {
            val number = ROW_NUMBER.find(rowMatch.groupValues[1])?.groupValues?.get(1)?.toIntOrNull() ?: (lastRow + 1)
            lastRow = number
            val cells = ArrayList<String>()
            var nextColumn = 0
            for (cellMatch in CELL.findAll(rowMatch.groupValues[2])) {
                val attrs = cellMatch.groupValues[1]
                val body = cellMatch.groupValues[2]
                val column = CELL_REF.find(attrs)?.groupValues?.get(1)?.let { columnIndex(it) } ?: nextColumn
                nextColumn = column + 1
                val text = cellText(attrs, body, strings)
                while (cells.size <= column) cells.add("")
                cells[column] = text
            }
            while (rows.size < number - 1) rows.add(emptyList())   // skipped (empty) rows keep their row numbers
            rows.add(cells)
        }
        return rows
    }

    private fun cellText(attrs: String, body: String, strings: List<String>): String {
        val type = CELL_TYPE.find(attrs)?.groupValues?.get(1)
        if (type == "inlineStr") return TEXT.findAll(body).joinToString("") { unescape(it.groupValues[1]) }
        val value = VALUE.find(body)?.groupValues?.get(1)?.let { unescape(it) } ?: return ""
        return when (type) {
            "s" -> value.trim().toIntOrNull()?.let { strings.getOrNull(it) }.orEmpty()
            "b" -> if (value == "1") "TRUE" else "FALSE"
            else -> value
        }
    }

    /** A, B ... Z, AA ... as 0, 1 ... 25, 26 ... */
    internal fun columnIndex(letters: String): Int =
        letters.uppercase().fold(0) { acc, c -> acc * 26 + (c - 'A' + 1) } - 1

    private fun unescape(s: String): String =
        if ('&' !in s) s else ENTITY.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "amp" -> "&"
                else -> {
                    val code = if (e[1] == 'x') e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                    if (code == null || code !in 1..0x10FFFF) m.value else String(Character.toChars(code))
                }
            }
        }
}
