package com.manu.txnkeeper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.manu.txnkeeper.data.local.AccountEntity
import com.manu.txnkeeper.data.local.AppDatabase
import com.manu.txnkeeper.data.local.DEFAULT_ACCOUNT_NAME
import com.manu.txnkeeper.data.local.TagEntity
import com.manu.txnkeeper.data.local.TransactionEntity
import com.manu.txnkeeper.data.local.TransactionTagCrossRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.FileOutputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One line of a result message. [warning] lines are shown in red. */
data class StatusLine(val text: String, val warning: Boolean = false)

/** What an import did. If [fileError] is set nothing was imported. */
data class ImportResult(
    val imported: Int = 0,
    val duplicates: Int = 0,
    val invalid: List<CsvRowError> = emptyList(),
    val accountsCreated: List<String> = emptyList(),
    /** Images brought in (with new transactions, or added to ones the app already had without one). */
    val imagesAdded: Int = 0,
    /** Rows that name an image the ZIP does not hold (or could not be read): imported without it. */
    val imagesMissing: Int = 0,
    val fileError: String? = null,
    /** The newest of the transactions just added (up to ADDED_LIST_LIMIT), to show what came in. */
    val addedSample: List<TransactionEntity> = emptyList(),
    /** The currency of each account in [addedSample] (account id to code), to show the amounts right. */
    val addedCurrencies: Map<Long, String> = emptyMap(),
    /** Dates of the oldest and newest transaction just added (null = none were). */
    val oldestAdded: Long? = null,
    val newestAdded: Long? = null,
    /** The whole file as read (a ZIP's CSV, or an Excel sheet), for the table viewer. Null when it could not be read. */
    val fileTable: CsvTable? = null,
    /** Every transaction just added, newest first, for the table viewer. Null when none were. */
    val addedTable: CsvTable? = null
) {
    /** The words to show the user about this import. */
    fun report(): ImportReport = ImportReport.of(
        imported = imported,
        duplicates = duplicates,
        skippedRows = invalid.map { it.row to it.reason },
        accountsCreated = accountsCreated,
        imagesAdded = imagesAdded,
        imagesMissing = imagesMissing,
        fileError = fileError
    )
}

/** Which transactions an export contains. */
sealed interface ExportScope {
    /** Keep only the newest this-many of the matching transactions (null = no limit). */
    val limit: Int? get() = null

    /** Everything. */
    data object All : ExportScope

    /** Transactions from [from] to [to] (milliseconds, both included). */
    data class DateRange(val from: Long, val to: Long, override val limit: Int? = null) : ExportScope

    /** The newest [count] transactions. */
    data class Latest(val count: Int) : ExportScope {
        override val limit: Int get() = count
    }
}

/**
 * Extra conditions on top of an [ExportScope]. Every condition that is set must match, and they
 * also apply to "Latest N" (the newest N of the transactions that match). null = don't filter on it.
 */
data class ExportFilters(
    val accountId: Long? = null,
    val paymentMethod: String? = null,
    val type: String? = null,               // "INCOME" / "EXPENSE"
    val minAmountPaise: Long? = null,
    val maxAmountPaise: Long? = null,
    val tagIds: Set<Long> = emptySet(),     // has ANY of these tags
    val withImage: Boolean = false,
    val withItems: Boolean = false
) {
    /** How many conditions are on (the min / max pair counts as one). */
    val activeCount: Int
        get() = listOf(
            accountId != null,
            paymentMethod != null,
            type != null,
            minAmountPaise != null || maxAmountPaise != null,
            tagIds.isNotEmpty(),
            withImage,
            withItems
        ).count { it }
}

/**
 * The scope and filters as one [TxnQuery], so export uses the very same condition builder
 * (TxnSql) as the transaction list and the two always agree on what "UPI over 500" means.
 */
internal fun exportQuery(scope: ExportScope, filters: ExportFilters): TxnQuery = TxnQuery(
    txType = filters.type,
    payMethod = filters.paymentMethod,
    minAmount = filters.minAmountPaise?.let { it / 100.0 },
    maxAmount = filters.maxAmountPaise?.let { it / 100.0 },
    dateFrom = (scope as? ExportScope.DateRange)?.from,
    dateTo = (scope as? ExportScope.DateRange)?.to,
    accountId = filters.accountId,
    search = "",
    newestFirst = true,
    tagIds = filters.tagIds,
    hasImage = filters.withImage,
    hasItems = filters.withItems
)

/**
 * The whole PDF, drawn page by page only when a page is on screen (a long export can have hundreds of
 * pages, too many to hold as pictures). Call [close] when the preview is closed.
 */
class PdfPreview internal constructor(
    private val file: File,
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val totalPages: Int,
    val transactions: Int,
    /** Height divided by width of a page, to reserve the room before the page is drawn. */
    val aspect: Float
) {
    private val lock = Mutex()
    private val cache = android.util.LruCache<Int, Bitmap>(6)
    private var closed = false

    /** Page [index] (from 0) as a picture, or null when the preview was closed meanwhile. */
    suspend fun page(index: Int, widthPx: Int = 1000): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(index)?.let { return@withContext it }
        lock.withLock {
            if (closed) return@withLock null
            cache.get(index)?.let { return@withLock it }
            // PdfRenderer draws one page at a time, which is what the lock is for
            renderer.openPage(index).use { page ->
                val h = (widthPx.toFloat() * page.height / page.width).toInt()
                val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(index, bmp)
                bmp
            }
        }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (closed) return@withLock
            closed = true
            runCatching { renderer.close() }
            runCatching { fd.close() }
            file.delete()
        }
    }
}

/** What an export would contain (see [DataTransfer.preview]). [rows] is only the first part of them. */
data class ExportPreview(
    val count: Int,
    val incomePaise: Long,
    val expensePaise: Long,
    val rows: List<TransactionEntity>,
    /** In / out per currency, never added together. */
    val byCurrency: List<com.manu.txnkeeper.data.local.CurrencyTotals> = emptyList()
)

/** What an export wrote: how many transactions, and how many images went with them. */
data class ExportResult(val transactions: Int, val images: Int = 0)

/** How many of the added transactions the import result keeps to list on the screen. */
private const val ADDED_LIST_LIMIT = 200

/** File layout of the ZIP made by "export with images" (and read back by import). */
private const val ZIP_CSV_NAME = "transactions.csv"
private const val ZIP_IMAGES_DIR = "images/"

/** The CSV inside a ZIP is read into memory, so a damaged file cannot use it all up. */
private const val MAX_ZIP_CSV_BYTES = 64 * 1024 * 1024

/** Longest side of an image drawn into a PDF: sharp enough to read a receipt, keeps the PDF small. */
private const val PDF_IMAGE_PX = 1200

/**
 * Reads and writes the files the user picked in the system file picker. The picker hands over a
 * Uri we may read or write directly, so no storage permission is needed.
 */
object DataTransfer {

    /** Writes the transactions of [scope] that match [filters] to [uri] as CSV. Returns how many were written. */
    suspend fun exportCsv(
        context: Context, database: AppDatabase, uri: Uri,
        scope: ExportScope = ExportScope.All,
        filters: ExportFilters = ExportFilters()
    ): Int = withContext(Dispatchers.IO) {
        val rows = loadRows(context, database, scope, filters, withImages = false)
        val csv = TxnCsv.write(rows)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            ?: error("Could not open the file for writing")
        rows.size
    }

    /**
     * Writes the transactions of [scope] that match [filters] to [uri] as a PDF. With [withImages] the
     * receipt images follow the table, one per page. Returns how many transactions (and images) were written.
     */
    suspend fun exportPdf(
        context: Context, database: AppDatabase, uri: Uri,
        scope: ExportScope = ExportScope.All,
        filters: ExportFilters = ExportFilters(),
        withImages: Boolean = false
    ): ExportResult = withContext(Dispatchers.IO) {
        val rows = loadRows(context, database, scope, filters, withImages)
        val accountList = database.transactionDao().getAccountsOnce()
        val accountName = filters.accountId?.let { id -> accountList.firstOrNull { it.id == id }?.name }
        val label = scopeLabel(scope, filters, accountName, exportCurrency(filters, accountList))
        var images = 0
        context.contentResolver.openOutputStream(uri, "wt")?.use {
            images = TxnPdf.write(
                rows, it, scopeLabel = label,
                imageLoader = if (withImages) { name -> ReceiptStore.decodeSampled(context, name, PDF_IMAGE_PX) } else null
            )
        } ?: error("Could not open the file for writing")
        ExportResult(rows.size, images)
    }

    /**
     * Builds the very same PDF an export would write (without the receipt image pages) and draws its
     * first [maxPages] pages to bitmaps, so the person sees how it will look before saving.
     */
    suspend fun renderPdfPreview(
        context: Context, database: AppDatabase, scope: ExportScope, filters: ExportFilters
    ): PdfPreview = withContext(Dispatchers.IO) {
        val rows = loadRows(context, database, scope, filters, withImages = false)
        val accountList = database.transactionDao().getAccountsOnce()
        val accountName = filters.accountId?.let { id -> accountList.firstOrNull { it.id == id }?.name }
        val file = File(context.cacheDir, "pdf_preview.pdf")
        var fd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            FileOutputStream(file).use { TxnPdf.write(rows, it, scopeLabel = scopeLabel(scope, filters, accountName, exportCurrency(filters, accountList))) }
            fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(fd)
            val aspect = renderer.openPage(0).use { it.height.toFloat() / it.width }
            PdfPreview(file, fd, renderer, renderer.pageCount, rows.size, aspect)
        } catch (e: Throwable) {
            runCatching { renderer?.close() }
            runCatching { fd?.close() }
            file.delete()
            throw e
        }
    }

    /** Every transaction an export with these choices would hold, as the table the CSV would show. */
    suspend fun previewTable(
        context: Context, database: AppDatabase, scope: ExportScope, filters: ExportFilters
    ): CsvTable? = withContext(Dispatchers.IO) {
        val rows = loadRows(context, database, scope, filters, withImages = false)
        CsvTable.of(TxnCsv.parseTable(TxnCsv.write(rows)))
    }

    /**
     * A saved or picked file as a table: a CSV, an export ZIP (its CSV), or an Excel workbook (first
     * sheet). Null when there is nothing to show.
     */
    suspend fun readFileTable(context: Context, uri: Uri): CsvTable? = withContext(Dispatchers.IO) {
        try {
            val isZip = openInput(context, uri).use { looksLikeZip(it) }
            val table: List<List<String>>? = if (isZip) {
                openInput(context, uri).use { XlsxReader.read(it) }
                    ?: readZipCsv(context, uri)?.let { TxnCsv.parseTable(TxnCsv.decode(it)) }
            } else {
                TxnCsv.parseTable(TxnCsv.decode(openInput(context, uri).use { it.readBytes() }))
            }
            table?.let { CsvTable.of(it) }
        } catch (e: ZipException) {
            null
        } catch (e: IllegalStateException) {
            null
        }
    }

    /**
     * Writes a ZIP to [uri]: transactions.csv (with an Image column) and an images folder holding every
     * receipt image of those transactions. [importFile] reads it back, images included.
     */
    suspend fun exportZip(
        context: Context, database: AppDatabase, uri: Uri,
        scope: ExportScope = ExportScope.All,
        filters: ExportFilters = ExportFilters()
    ): ExportResult = withContext(Dispatchers.IO) {
        // Only rows whose image file really exists get an image name, so the CSV never points at nothing
        val rows = loadRows(context, database, scope, filters, withImages = true)
        val csv = TxnCsv.write(rows, withImageColumn = true)
        var images = 0
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not open the file for writing")
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            zip.putNextEntry(ZipEntry(ZIP_CSV_NAME))
            zip.write(csv.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            // The images are already JPEG, so compressing them again only costs time
            zip.setLevel(Deflater.NO_COMPRESSION)
            val written = HashSet<String>()
            for (name in rows.mapNotNull { it.imageFile }) {
                if (!written.add(name)) continue
                val file = ReceiptStore.file(context, name)?.takeIf { it.isFile } ?: continue
                zip.putNextEntry(ZipEntry(ZIP_IMAGES_DIR + name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                images++
            }
        }
        ExportResult(rows.size, images)
    }

    /** How many transactions the choice matches (used to say "nothing to export" before the file picker opens). */
    suspend fun countFor(
        database: AppDatabase, scope: ExportScope, filters: ExportFilters = ExportFilters()
    ): Int = withContext(Dispatchers.IO) {
        // Counted by the database: no need to load every row just to know how many there are
        val where = TxnSql.where(exportQuery(scope, filters))
        val matching = database.transactionDao().rawTotals(
            SimpleSQLiteQuery(
                "SELECT 0 AS incomePaise, 0 AS expensePaise, COUNT(*) AS count FROM transactions WHERE ${where.sql}",
                where.args.toTypedArray()
            )
        ).first().count
        val limit = scope.limit
        if (limit != null) minOf(matching, limit) else matching
    }

    /**
     * What an export would contain, without writing anything: how many, the money in and out, and the
     * first [maxRows] rows (newest first) so the person can see before saving a file.
     */
    suspend fun preview(
        database: AppDatabase, scope: ExportScope, filters: ExportFilters, maxRows: Int = 200
    ): ExportPreview = withContext(Dispatchers.IO) {
        val dao = database.transactionDao()
        val where = TxnSql.where(exportQuery(scope, filters))
        val limit = scope.limit
        val base = "SELECT * FROM transactions WHERE ${where.sql} ORDER BY dateTime DESC, id DESC"
        val inner = if (limit != null) "$base LIMIT ?" else base
        val innerArgs = if (limit != null) where.args + limit else where.args
        val totals = dao.rawTotals(
            SimpleSQLiteQuery(
                "SELECT COALESCE(SUM(CASE WHEN type = 'INCOME' THEN amountPaise END), 0) AS incomePaise, " +
                        "COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN amountPaise END), 0) AS expensePaise, " +
                        "COUNT(*) AS count FROM ($inner)",
                innerArgs.toTypedArray()
            )
        ).first()
        val rowLimit = if (limit != null) minOf(limit, maxRows) else maxRows
        val rows = dao.rawTransactions(
            SimpleSQLiteQuery("$base LIMIT ?", (where.args + rowLimit).toTypedArray())
        ).first()
        val byCurrency = dao.rawCurrencyTotals(
            SimpleSQLiteQuery(
                "SELECT a.currency AS currency, " +
                        "COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amountPaise END), 0) AS incomePaise, " +
                        "COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amountPaise END), 0) AS expensePaise " +
                        "FROM ($inner) t JOIN accounts a ON a.id = t.accountId GROUP BY a.currency ORDER BY a.currency",
                innerArgs.toTypedArray()
            )
        ).first()
        ExportPreview(totals.count, totals.incomePaise, totals.expensePaise, rows, byCurrency)
    }

    /**
     * The currency an export's amount filters are written in: the chosen account's, or the one every
     * account shares, or the default when accounts differ (the Min / Max boxes have no currency of their own then).
     */
    fun exportCurrency(filters: ExportFilters, accounts: List<AccountEntity>): String =
        filters.accountId?.let { id -> accounts.firstOrNull { it.id == id }?.currency }
            ?.let { Currencies.clean(it) }
            ?: accounts.map { Currencies.clean(it.currency) }.distinct().singleOrNull()
            ?: DEFAULT_CURRENCY

    /** Text shown under the PDF title, or null when everything is exported. */
    fun scopeLabel(
        scope: ExportScope,
        filters: ExportFilters = ExportFilters(),
        accountName: String? = null,
        /** The currency the Min / Max amount filters are written in. */
        currency: String = DEFAULT_CURRENCY
    ): String? {
        val parts = mutableListOf<String>()
        when (scope) {
            ExportScope.All -> Unit
            is ExportScope.DateRange -> {
                parts += "${formatDateLong(scope.from)} - ${formatDateLong(scope.to)}"
                scope.limit?.let { parts += "Latest $it" }
            }
            is ExportScope.Latest -> parts += "Latest ${scope.count} transactions"
        }
        filters.accountId?.let { parts += "Account: ${accountName ?: "#$it"}" }
        filters.paymentMethod?.let { parts += "Payment: $it" }
        filters.type?.let { parts += if (it == "INCOME") "Income only" else "Expense only" }
        val min = filters.minAmountPaise
        val max = filters.maxAmountPaise
        when {
            min != null && max != null -> parts += "Amount ${formatMoney(min, currency)} to ${formatMoney(max, currency)}"
            min != null -> parts += "Amount at least ${formatMoney(min, currency)}"
            max != null -> parts += "Amount at most ${formatMoney(max, currency)}"
        }
        if (filters.tagIds.isNotEmpty()) parts += "Tags: ${filters.tagIds.size}"
        if (filters.withImage) parts += "With receipt image"
        if (filters.withItems) parts += "With bill items"
        return if (parts.isEmpty()) null else parts.joinToString("  ·  ")
    }

    private suspend fun loadRows(
        context: Context, database: AppDatabase, scope: ExportScope, filters: ExportFilters, withImages: Boolean
    ): List<TxnRow> {
        val dao = database.transactionDao()
        val accountList = dao.getAccountsOnce()
        val accountNames = accountList.associate { it.id to it.name }
        val accountCurrencies = accountList.associate { it.id to Currencies.clean(it.currency) }

        // Same WHERE builder as the list screen; "Latest N" is the first N of the filtered, newest-first rows
        val where = TxnSql.where(exportQuery(scope, filters))
        val limit = scope.limit
        val sql = "SELECT * FROM transactions WHERE ${where.sql} ORDER BY dateTime DESC, id DESC" +
                (if (limit != null) " LIMIT ?" else "")
        val args = if (limit != null) where.args + limit else where.args
        val transactions = dao.rawTransactions(SimpleSQLiteQuery(sql, args.toTypedArray())).first()

        // Tag names per transaction, so the file carries them (the colours are not exported)
        val tagNames = tagsByTransaction(dao.observeTags().first(), dao.observeTagLinks().first())
            .mapValues { (_, list) -> list.map { it.name } }

        return transactions.map {
            TxnRow(
                dateTime = it.dateTime,
                title = it.title,
                amountPaise = it.amountPaise,
                type = it.type,
                paymentMethod = it.paymentMethod,
                accountName = accountNames[it.accountId].orEmpty(),
                description = it.description,
                tags = tagNames[it.id].orEmpty(),
                currency = accountCurrencies[it.accountId] ?: DEFAULT_CURRENCY,
                // Only an image that is really on the phone is named, so a file never points at nothing
                imageFile = if (withImages) it.imageFile?.takeIf { name -> ReceiptStore.exists(context, name) } else null
            )
        }
    }

    /**
     * Imports the file at [uri]: a CSV, or a ZIP made by "export with images" (CSV + images folder).
     * All or nothing: the whole import is one database transaction.
     *  - A row already in the app (same account, time to the second, amount, type and title) is
     *    skipped, so importing the same file twice adds nothing. Identical rows are counted, so
     *    a file that really has two identical rows still brings in both on a fresh install.
     *  - An account name not found in the app is created (type BANK, opening balance 0).
     *    Opening balances are not part of the CSV, so set them again in Accounts if you need them.
     *  - A blank account goes to the oldest account.
     *  - From a ZIP, each row's image comes along. A row the app already has, but without an image,
     *    gets the image from the ZIP. A row that names an image the ZIP does not hold is imported without it.
     *    Image files are saved under new names, never under the names in the file.
     */
    suspend fun importFile(context: Context, database: AppDatabase, uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val isZip = openInput(context, uri).use { looksLikeZip(it) }

        // An Excel workbook is a ZIP too: a CSV that was opened and saved in Excel ends up as one
        val sheet: List<List<String>>? = if (isZip) {
            try {
                openInput(context, uri).use { XlsxReader.read(it) }
            } catch (e: ZipException) {
                return@withContext ImportResult(fileError = "This ZIP file could not be read.")
            } catch (e: IllegalStateException) {
                return@withContext ImportResult(fileError = e.message ?: "This Excel file is too large.")
            }
        } else {
            null
        }
        val fromExport = isZip && sheet == null   // only a ZIP made by this app's export carries images

        val parsed: CsvReadResult
        val fileRows: List<List<String>>
        if (sheet != null) {
            fileRows = sheet
            parsed = TxnCsv.readTable(sheet)
        } else {
            val bytes: ByteArray = if (isZip) {
                val csv: ByteArray? = try {
                    readZipCsv(context, uri)
                } catch (e: ZipException) {
                    return@withContext ImportResult(fileError = "This ZIP file could not be read.")
                }
                csv ?: return@withContext ImportResult(
                    fileError = "This ZIP has no CSV file in it (expected $ZIP_CSV_NAME)."
                )
            } else {
                openInput(context, uri).use { it.readBytes() }
            }
            fileRows = TxnCsv.parseTable(TxnCsv.decode(bytes))
            parsed = TxnCsv.readTable(fileRows)
        }
        if (parsed.fileError != null) return@withContext ImportResult(fileError = parsed.fileError, fileTable = CsvTable.of(fileRows))

        // From a ZIP: save the images the CSV names (null = a plain CSV, images are not involved)
        val images: Map<String, String>? = if (fromExport) {
            try {
                extractImages(context, uri, parsed.rows.mapNotNull { it.imageFile }.toSet())
            } catch (e: ZipException) {
                return@withContext ImportResult(fileError = "This ZIP file could not be read.")
            }
        } else {
            null
        }
        val extracted = images?.values?.toSet().orEmpty()

        val applied = try {
            importRows(database, parsed, images)
        } catch (e: Throwable) {
            // Nothing was imported, so the image files saved for it are not needed
            ReceiptStore.deleteAll(context, extracted)
            throw e
        }
        // Saved from the ZIP but not used (the app already had that transaction, with its own image)
        ReceiptStore.deleteAll(context, extracted - applied.usedImages)
        applied.result.copy(fileTable = CsvTable.of(fileRows))
    }

    private class Applied(val result: ImportResult, val usedImages: Set<String>)

    /** The database part of an import. [images] maps an image name in the file to the file saved for it. */
    private suspend fun importRows(
        database: AppDatabase,
        parsed: CsvReadResult,
        images: Map<String, String>?
    ): Applied {
        val dao = database.transactionDao()
        return database.withTransaction {
            val accountIds = HashMap<String, Long>()
            val accounts = dao.getAccountsOnce()
            accounts.forEach { accountIds.putIfAbsent(it.name.trim().lowercase(), it.id) }
            val defaultAccount = accounts.minByOrNull { it.id }
            val defaultAccountId = defaultAccount?.id
                ?: dao.insertAccount(AccountEntity(name = DEFAULT_ACCOUNT_NAME))
            val defaultAccountName = defaultAccount?.name ?: DEFAULT_ACCOUNT_NAME
            val defaultAccountCurrency = Currencies.clean(defaultAccount?.currency)
            // The currency of each account by lower-case name: a row in another currency never goes into it
            val accountCurrencyByName = HashMap<String, String>()
            accounts.forEach { accountCurrencyByName.putIfAbsent(it.name.trim().lowercase(), Currencies.clean(it.currency)) }
            val created = mutableListOf<String>()

            // The transactions the app already has, per key (a key can have several identical ones)
            val existing = HashMap<String, ArrayDeque<TransactionEntity>>()
            // The same, per minute: a file that was opened and saved in Excel has lost its seconds
            val existingByMinute = HashMap<String, ArrayDeque<TransactionEntity>>()
            val matched = HashSet<Int>()
            if (parsed.rows.isNotEmpty()) {
                // Only rows inside the file's own time span (to the minute) can be duplicates,
                // so the rest of a big table is not loaded
                val from = parsed.rows.minOf { it.dateTime } / 60_000 * 60_000
                val to = parsed.rows.maxOf { it.dateTime } / 60_000 * 60_000 + 59_999
                dao.getBetweenOnce(from, to).forEach {
                    existing.getOrPut(dupKey(it.accountId, it.dateTime, it.amountPaise, it.type, it.title)) { ArrayDeque() }
                        .addLast(it)
                    existingByMinute.getOrPut(minuteKey(it.accountId, it.dateTime, it.amountPaise, it.type, it.title)) { ArrayDeque() }
                        .addLast(it)
                }
            }
            fun takeFrom(queue: ArrayDeque<TransactionEntity>?): TransactionEntity? {
                while (queue != null) {
                    val next = queue.removeFirstOrNull() ?: return null
                    if (matched.add(next.id)) return next
                }
                return null
            }

            val toInsert = ArrayList<TransactionEntity>()
            val tagsToInsert = ArrayList<List<String>>()   // the tag names of each entry of toInsert, same order
            val used = HashSet<String>()
            var duplicates = 0
            var missing = 0
            for (row in parsed.rows) {
                val name = row.accountName.trim()
                val accountId = if (name.isEmpty() && (row.currency == null || row.currency == defaultAccountCurrency)) {
                    defaultAccountId
                } else {
                    // A row whose currency differs from its account's goes to "Name (USD)", never relabelled
                    val target = ImportAccounts.targetName(name.ifEmpty { defaultAccountName }, row.currency) {
                        accountCurrencyByName[it]
                    }
                    accountIds.getOrPut(target.lowercase()) {
                        created += target
                        val newCurrency = row.currency ?: DEFAULT_CURRENCY
                        accountCurrencyByName[target.lowercase()] = newCurrency
                        dao.insertAccount(AccountEntity(name = target, currency = newCurrency))
                    }
                }

                // The image this row brings along. One saved file belongs to one transaction only.
                var image: String? = null
                if (images != null && row.imageFile != null) {
                    val saved = images[row.imageFile]
                    if (saved != null && saved !in used) image = saved else missing++
                }

                val key = dupKey(accountId, row.dateTime, row.amountPaise, row.type, row.title)
                var already = takeFrom(existing[key])
                if (already == null && row.dateTime % 60_000L == 0L) {
                    already = takeFrom(existingByMinute[minuteKey(accountId, row.dateTime, row.amountPaise, row.type, row.title)])
                }
                if (already != null) {
                    duplicates++
                    // The app has it without an image: the one from the file completes it
                    if (image != null && already.imageFile == null) {
                        dao.update(already.copy(imageFile = image))
                        used += image
                    }
                } else {
                    toInsert += TransactionEntity(
                        title = row.title,
                        amountPaise = row.amountPaise,
                        type = row.type,
                        dateTime = row.dateTime,
                        paymentMethod = row.paymentMethod,
                        description = row.description,
                        accountId = accountId,
                        imageFile = image
                    )
                    tagsToInsert += row.tags
                    if (image != null) used += image
                }
            }
            val newIds = dao.insertAll(toInsert)

            // Tags from the file: an existing tag (same name) is reused, a missing one is created
            if (tagsToInsert.any { it.isNotEmpty() }) {
                val tagIds = HashMap<String, Long>()
                val knownTags = dao.observeTags().first()
                knownTags.forEach { tagIds.putIfAbsent(TagRules.key(it.name), it.id) }
                var nextColor = knownTags.size
                val links = ArrayList<TransactionTagCrossRef>()
                tagsToInsert.forEachIndexed { i, names ->
                    for (raw in names) {
                        val name = cleanTagName(raw)
                        if (name.isEmpty()) continue
                        val id = tagIds.getOrPut(TagRules.key(name)) {
                            dao.insertTag(TagEntity(name = name, colorIndex = nextColor++ % TAG_COLORS.size))
                        }
                        links += TransactionTagCrossRef(newIds[i].toInt(), id)
                    }
                }
                if (links.isNotEmpty()) dao.insertTagLinks(links.distinct())
            }

            // The table of what was added: all of it, with the same columns as an export
            val accountNow = dao.getAccountsOnce()
            val accountNames = accountNow.associate { it.id to it.name }
            val accountCurrencies = accountNow.associate { it.id to Currencies.clean(it.currency) }
            val addedTable = if (toInsert.isEmpty()) null else {
                val date = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                CsvTable.of(
                    listOf(listOf("Date", "Title", "Amount", "Type", "Payment Method", "Account", "Description", "Tags", "Currency")) +
                            toInsert.indices.sortedByDescending { toInsert[it].dateTime }.map { i ->
                                val t = toInsert[i]
                                listOf(
                                    date.format(java.util.Date(t.dateTime)), t.title, formatAmountPaise(t.amountPaise),
                                    t.type, t.paymentMethod, accountNames[t.accountId].orEmpty(), t.description,
                                    tagsToInsert[i].joinToString("; "),
                                    accountCurrencies[t.accountId] ?: DEFAULT_CURRENCY
                                )
                            }
                )
            }

            Applied(
                result = ImportResult(
                    imported = toInsert.size,
                    duplicates = duplicates,
                    invalid = parsed.errors,
                    accountsCreated = created,
                    imagesAdded = used.size,
                    imagesMissing = missing,
                    addedSample = toInsert.sortedByDescending { it.dateTime }.take(ADDED_LIST_LIMIT),
                    addedCurrencies = accountIds.entries.associate { (name, id) ->
                        id to (accountCurrencyByName[name] ?: DEFAULT_CURRENCY)
                    },
                    oldestAdded = toInsert.minOfOrNull { it.dateTime },
                    newestAdded = toInsert.maxOfOrNull { it.dateTime },
                    addedTable = addedTable
                ),
                usedImages = used
            )
        }
    }

    // ------------------------------------------------------------------ reading a ZIP

    private fun openInput(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: error("Could not open the file for reading")

    /** A ZIP file starts with the bytes P K 3 4. */
    private fun looksLikeZip(input: InputStream): Boolean {
        val head = ByteArray(4)
        var read = 0
        while (read < head.size) {
            val n = input.read(head, read, head.size - read)
            if (n < 0) break
            read += n
        }
        return read == head.size && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
                head[2] == 0x03.toByte() && head[3] == 0x04.toByte()
    }

    /** The text of the CSV inside the ZIP (the first .csv outside the images folder), or null if there is none. */
    private fun readZipCsv(context: Context, uri: Uri): ByteArray? {
        var found: ByteArray? = null
        ZipInputStream(BufferedInputStream(openInput(context, uri))).use { zip ->
            while (found == null) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory || name.startsWith(ZIP_IMAGES_DIR) || name.startsWith("__MACOSX/")) continue
                if (!name.lowercase().endsWith(".csv")) continue
                val bytes = readLimited(zip, MAX_ZIP_CSV_BYTES) ?: error("The CSV file inside the ZIP is too large.")
                found = bytes
            }
        }
        return found
    }

    /** Reads up to [limit] bytes; null if there is more than that. */
    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * Saves the images of the ZIP that the CSV names ([wanted]) and returns image name in the file ->
     * file saved in the app. Entry names are only compared with the wanted names, never used as a
     * path, so a ZIP cannot write anywhere outside the receipts folder. Unreadable or oversized
     * images are left out (their rows import without one).
     */
    private suspend fun extractImages(context: Context, uri: Uri, wanted: Set<String>): Map<String, String> {
        val result = HashMap<String, String>()
        if (wanted.isEmpty()) return result
        try {
            ZipInputStream(BufferedInputStream(openInput(context, uri))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory || !entry.name.startsWith(ZIP_IMAGES_DIR)) continue
                    val key = entry.name.removePrefix(ZIP_IMAGES_DIR)
                    if (key !in wanted || key in result) continue
                    ReceiptStore.saveFromStream(context, zip)?.let { result[key] = it }
                }
            }
        } catch (e: Throwable) {
            ReceiptStore.deleteAll(context, result.values)
            throw e
        }
        return result
    }

    // The CSV keeps time to the second and the amount to the paisa, so compare only that much.
    private fun minuteKey(accountId: Long, dateTime: Long, amountPaise: Long, type: String, title: String): String =
        "$accountId|m${dateTime / 60_000}|$amountPaise|$type|${title.trim().lowercase()}"

    private fun dupKey(accountId: Long, dateTime: Long, amountPaise: Long, type: String, title: String): String =
        "$accountId|${dateTime / 1000}|$amountPaise|$type|${title.trim().lowercase()}"
}