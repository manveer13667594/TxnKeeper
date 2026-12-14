package com.manu.txnkeeper

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One transaction as it appears in a CSV / PDF file. It has no database ids: the account is
 * written by name, so a file can be imported on another phone (or after a reinstall).
 */
data class TxnRow(
    val dateTime: Long,
    val title: String,
    val amountPaise: Long,       // whole paise: 1250 = 12.50
    val type: String,            // "INCOME" or "EXPENSE"
    val paymentMethod: String,   // a payment method name (CASH when the file has none)
    val accountName: String,
    val description: String,
    /**
     * The name of the receipt image kept with this transaction (a file in the ZIP's images folder),
     * or null. Only filled when an export includes images, and read back from the "Image" column.
     */
    val imageFile: String? = null,
    /** Names of the tags on this transaction (the "Tags" column, written as `Food; Travel`). */
    val tags: List<String> = emptyList(),
    /**
     * The currency code of the amount ("INR", "USD"...), or null when the file does not say
     * (an older file): the account's own currency is then used.
     */
    val currency: String? = null
)

/** A CSV row that could not be turned into a transaction. [row] counts the header as row 1. */
data class CsvRowError(val row: Int, val reason: String)

/** What reading a CSV file produced. If [fileError] is set the whole file is unusable. */
data class CsvReadResult(
    val rows: List<TxnRow> = emptyList(),
    val errors: List<CsvRowError> = emptyList(),
    val fileError: String? = null
)

/**
 * CSV writing and reading, with no Android or database code so it can be unit-tested.
 *
 * File format (header row, then one transaction per row):
 *   Date,Title,Amount,Type,Payment Method,Account,Description,Tags
 *   2026-11-02 12:15:00,Chai,20,EXPENSE,UPI,Main account,,Food; Coffee
 *   (the Tags column is optional when reading: older files without it still import)
 *
 * The Currency column (after Tags) says which currency the amount is in: `INR`, `USD`, `EUR`...
 * It is optional when reading (older files import as before). A currency sign or code inside the
 * Amount cell ("$12.50", "EUR 9") is understood too.
 *
 * A file exported "with images" has one more last column, Image, holding the image's file name
 * (the image itself is in the images folder of the ZIP). The column is optional when reading.
 *
 * - Written as UTF-8 with a BOM, so Excel shows ₹ and other characters correctly.
 * - Reading is forgiving: columns can be in any order, `;` or tab is accepted instead of `,`,
 *   the file may be UTF-8, Windows-1252 or UTF-16 ([decode]), and dates may be yyyy-MM-dd, dd/MM/yyyy,
 *   with or without a time or seconds, or an Excel day number.
 */
object TxnCsv {

    private val HEADER = listOf("Date", "Title", "Amount", "Type", "Payment Method", "Account", "Description")
    private const val TAGS_HEADER = "Tags"
    private const val CURRENCY_HEADER = "Currency"
    private const val IMAGE_HEADER = "Image"
    private val REQUIRED = listOf("date", "title", "amount", "type")

    private const val DATE_OUT = "yyyy-MM-dd HH:mm:ss"
    // What this app writes first, then what Excel and Sheets turn a date into when a file is saved again
    // (seconds dropped, 12-hour clock, month names, US order as the last resort when dd/MM cannot fit)
    private val DATE_IN = listOf(
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd",
        "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd/MM/yyyy",
        "dd-MM-yyyy HH:mm:ss", "dd-MM-yyyy HH:mm", "dd-MM-yyyy",
        "dd/MM/yyyy hh:mm:ss a", "dd/MM/yyyy hh:mm a", "dd-MM-yyyy hh:mm:ss a", "dd-MM-yyyy hh:mm a",
        "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm", "yyyy/MM/dd",
        "dd-MMM-yyyy HH:mm:ss", "dd-MMM-yyyy HH:mm", "dd-MMM-yyyy", "dd MMM yyyy HH:mm", "dd MMM yyyy",
        "dd/MM/yy HH:mm:ss", "dd/MM/yy HH:mm", "dd/MM/yy",
        "MM/dd/yyyy HH:mm:ss", "MM/dd/yyyy HH:mm", "MM/dd/yyyy",
        "MM/dd/yyyy hh:mm:ss a", "MM/dd/yyyy hh:mm a"
    )
    private val EXCEL_DAY_NUMBER = Regex("""^\d{5}(\.\d+)?$""")
    private const val MIN_MILLIS = 0L                 // 1 Jan 1970
    private const val MAX_MILLIS = 4_102_444_800_000L // 1 Jan 2100: anything outside is a typo

    // 1,250  1,250.50  1,25,000 (Indian grouping): the last group is always exactly 3 digits
    private val THOUSANDS = Regex("""^\d{1,3}(,\d{2,3})*,\d{3}(\.\d+)?$""")

    // ------------------------------------------------------------------ writing

    /** [withImageColumn] adds the Image column (used by the ZIP export). */
    fun write(rows: List<TxnRow>, withImageColumn: Boolean = false): String {
        val dateFormat = SimpleDateFormat(DATE_OUT, Locale.US)
        val sb = StringBuilder("﻿")
        sb.append((HEADER + TAGS_HEADER + CURRENCY_HEADER + (if (withImageColumn) listOf(IMAGE_HEADER) else emptyList())).joinToString(",")).append("\r\n")
        for (r in rows) {
            val cells = listOfNotNull(
                dateFormat.format(Date(r.dateTime)),
                guard(r.title),
                formatAmountPaise(r.amountPaise),
                r.type,
                r.paymentMethod,
                guard(r.accountName),
                guard(r.description),
                r.tags.joinToString("; ") { it.replace(';', ',') },
                Currencies.clean(r.currency),
                if (withImageColumn) r.imageFile.orEmpty() else null
            )
            sb.append(cells.joinToString(",") { quote(it) }).append("\r\n")
        }
        return sb.toString()
    }

    private fun quote(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
            "\"" + s.replace("\"", "\"\"") + "\""
        else s

    /**
     * Excel and Sheets run text that starts with = + - @ as a formula. Receipt text can start
     * with anything, so such text gets a leading ' (removed again by [unguard] on import).
     */
    private fun guard(s: String): String =
        if (s.isNotEmpty() && s[0] in FORMULA_STARTS) "'$s" else s

    private fun unguard(s: String): String =
        if (s.length > 1 && s[0] == '\'' && s[1] in FORMULA_STARTS) s.substring(1) else s

    private const val FORMULA_STARTS = "=+-@\t\r"

    // ------------------------------------------------------------------ reading

    fun read(text: String): CsvReadResult = readTable(parseTable(text))

    /**
     * The file's bytes as text. UTF-8 (this app, Google Sheets, Excel's "CSV UTF-8") is read as is. Excel's
     * plain "CSV" is Windows-1252, and its "Unicode Text" is UTF-16: both are recognised, so names with
     * accents or ₹ do not turn into question marks.
     */
    fun decode(bytes: ByteArray): String {
        fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            } catch (e: java.nio.charset.CharacterCodingException) {
                // Not UTF-8: Excel in China saves CSV as GBK; anything else is read as Western (windows-1252)
                decodeGbk(bytes) ?: String(bytes, java.nio.charset.Charset.forName("windows-1252"))
            }
        }
    }

    /** The bytes as GBK when they are valid GBK and hold Chinese text, else null. */
    private fun decodeGbk(bytes: ByteArray): String? = try {
        val text = java.nio.charset.Charset.forName("GBK").newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        if (text.any { it in '\u4e00'..'\u9fff' }) text else null
    } catch (e: Exception) {
        null
    }

    /** Reads rows of cells that are already split (a CSV file, or the first sheet of an .xlsx file). */
    fun readTable(table: List<List<String>>): CsvReadResult {
        val headerIndex = table.indexOfFirst { row -> row.any { it.isNotBlank() } }
        if (headerIndex < 0) return CsvReadResult(fileError = "The file is empty.")

        val columns = HashMap<String, Int>()
        table[headerIndex].forEachIndexed { i, name -> canonicalColumn(name)?.let { columns.putIfAbsent(it, i) } }
        val missing = REQUIRED.filter { it !in columns }
        if (missing.isNotEmpty()) {
            return CsvReadResult(
                fileError = "Missing column(s): ${missing.joinToString(", ")}. " +
                        "The first row must be a header like: ${HEADER.joinToString(", ")}"
            )
        }

        val dateParsers = DATE_IN.map { SimpleDateFormat(it, Locale.US).apply { isLenient = false } }
        val rows = ArrayList<TxnRow>()
        val errors = ArrayList<CsvRowError>()

        for (i in headerIndex + 1 until table.size) {
            val cells = table[i]
            if (cells.all { it.isBlank() }) continue
            val rowNumber = i + 1
            fun cell(key: String): String = columns[key]?.let { cells.getOrNull(it) }?.trim().orEmpty()

            val dateText = cell("date")
            val dateTime = parseDate(dateText, dateParsers)
            if (dateTime == null) {
                errors += CsvRowError(rowNumber, "Unreadable date \"$dateText\"")
                continue
            }
            val title = unguard(cell("title"))
            if (title.isBlank()) {
                errors += CsvRowError(rowNumber, "Title is empty")
                continue
            }
            // The Currency column wins; otherwise a sign or code written in the amount ("$12", "EUR 9")
            val currencyCell = cell("currency")
            val columnCurrency = if (currencyCell.isBlank()) null else Currencies.fromText(currencyCell)
            if (currencyCell.isNotBlank() && columnCurrency == null) {
                errors += CsvRowError(rowNumber, "Currency \"$currencyCell\" is not supported (use a code such as INR or USD)")
                continue
            }
            val (amountPaise, amountCurrency) = parseAmountWithCurrency(cell("amount"))
            if (amountPaise == null || amountPaise <= 0L) {
                errors += CsvRowError(rowNumber, "Amount \"${cell("amount")}\" is not a number above 0")
                continue
            }
            val type = parseType(cell("type"))
            if (type == null) {
                errors += CsvRowError(rowNumber, "Type \"${cell("type")}\" must be INCOME or EXPENSE")
                continue
            }
            rows += TxnRow(
                dateTime = dateTime,
                title = title,
                amountPaise = amountPaise,
                type = type,
                paymentMethod = parsePayment(cell("payment")),
                accountName = unguard(cell("account")),
                description = unguard(cell("description")),
                imageFile = cell("image").ifBlank { null },
                tags = cell("tags").split(';').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                currency = columnCurrency ?: amountCurrency
            )
        }
        return CsvReadResult(rows = rows, errors = errors)
    }

    /** "Payment Method", "payment_method", "PAYMENT" ... all map to one key. */
    private fun canonicalColumn(header: String): String? =
        when (header.lowercase().filter { it in 'a'..'z' }) {
            "date", "datetime" -> "date"
            "title", "name" -> "title"
            "amount" -> "amount"
            "type" -> "type"
            "paymentmethod", "payment", "method", "mode" -> "payment"
            "account", "accountname" -> "account"
            "description", "note", "notes", "details" -> "description"
            "tags", "tag", "labels", "label" -> "tags"
            "currency", "currencycode", "curr", "ccy" -> "currency"
            "image", "imagefile", "receipt", "attachment" -> "image"
            else -> null
        }

    internal fun parseDate(text: String, parsers: List<SimpleDateFormat>): Long? {
        val s = text.trim()
        if (s.isEmpty()) return null
        // A date that Excel shows as 46357.39 (a day count since 1899-12-30; the part after the dot is the time)
        if (EXCEL_DAY_NUMBER.matches(s)) {
            val days = s.toDouble()
            return if (days in 20000.0..80000.0) fromExcelDays(days) else null
        }
        for (parser in parsers) {
            val pos = ParsePosition(0)
            val date = parser.parse(s, pos)
            // The whole text must match, not just its beginning
            if (date != null && pos.index == s.length && date.time in MIN_MILLIS..MAX_MILLIS) return date.time
        }
        return null
    }

    private fun fromExcelDays(days: Double): Long {
        val whole = Math.floor(days).toInt()
        val seconds = Math.round((days - whole) * 86_400.0).toInt()
        val calendar = java.util.Calendar.getInstance().apply {
            clear()
            set(1899, java.util.Calendar.DECEMBER, 30, 0, 0, 0)
            add(java.util.Calendar.DAY_OF_YEAR, whole)
            add(java.util.Calendar.SECOND, seconds)
        }
        return calendar.timeInMillis
    }

    /** The amount cell as whole paise, or null if it is not a clear number. */
    internal fun parseAmountPaise(text: String): Long? = parseAmountWithCurrency(text).first

    /** The amount cell as whole hundredths, and the currency its sign or code names (null when it names none). */
    internal fun parseAmountWithCurrency(text: String): Pair<Long?, String?> {
        val (cleaned, currency) = splitAmountText(text)
        return amountFromCleanText(cleaned) to currency
    }

    private fun amountFromCleanText(text: String): Long? {
        var s = text.replace(" ", "")
        if (s.isEmpty()) return null
        s = when {
            THOUSANDS.matches(s) -> s.replace(",", "")                              // 1,250.50 or 1,25,000
            s.count { it == ',' } == 1 && '.' !in s -> s.replace(',', '.')          // 12,50 (decimal comma)
            else -> s                                                               // anything else must parse as is
        }
        return parsePaise(s)
    }

    internal fun parseType(text: String): String? =
        when (text.trim().lowercase()) {
            "income", "credit", "cr" -> "INCOME"
            "expense", "debit", "dr" -> "EXPENSE"
            else -> null
        }

    /**
     * A blank method becomes CASH. Any other name is kept (tidied), so payment methods you added
     * yourself survive an export and import.
     */
    internal fun parsePayment(text: String): String =
        cleanPaymentMethodName(text.replace('_', ' ')).ifEmpty { "CASH" }

    /**
     * Splits CSV text into rows of cells. Handles "quoted, cells", "" for a quote inside a
     * quoted cell, line breaks inside quotes, and a leading BOM. The separator is `;` when the
     * first line has more semicolons than commas (Excel does that in some countries).
     */
    internal fun parseTable(raw: String): List<List<String>> {
        val text = raw.removePrefix("﻿")
        val firstLine = text.substringBefore('\n')
        // The separator is whichever of , ; and tab the header line has most of (Excel uses ; or tab in some settings)
        val separator = listOf(',', ';', '\t').maxByOrNull { s -> firstLine.count { it == s } }
            ?.takeIf { s -> firstLine.any { it == s } } ?: ','

        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cell.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    separator -> {
                        row.add(cell.toString())
                        cell.setLength(0)
                    }
                    '\n' -> {
                        row.add(cell.toString())
                        cell.setLength(0)
                        rows.add(row)
                        row = ArrayList()
                    }
                    '\r' -> Unit   // the \n that follows ends the row
                    else -> cell.append(c)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {   // last row had no line break after it
            row.add(cell.toString())
            rows.add(row)
        }
        return rows
    }
}