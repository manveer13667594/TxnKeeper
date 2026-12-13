package com.manu.txnkeeper

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.manu.manudesignsystem.components.ManuCard
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/*
 * DEBUG BUILDS ONLY. Keeps a private log for improving the scan and voice parsers, ONE ROW PER
 * TRANSACTION: where it came from (Scan / Voice / Manual), the raw text, what the normal parsers found,
 * what the on-device model found, which of the two filled the form, how long each took, and the fields
 * you actually saved (with the account's currency), so the mistakes of each can be found. The rows can be exported as a CSV
 * (opens in Excel / Google Sheets) or a JSON file: all of them, the latest scan or recording, or only the
 * ticked ones. Everything checks BuildConfig.DEBUG (constant false in release),
 * so none of this exists in the release APK, and nothing ever leaves the phone unless you share the file.
 */

/**
 * One transaction. [detected] is what the normal parsers found (null for a manually typed one); [model] is
 * what the on-device model found (null when it did not run); [saved] is null until it is saved.
 * Currency is written as the codes the text allowed ("USD/CAD/AUD" for a plain "$"), and as the account's
 * code in [saved].
 */
data class DebugSample(
    val id: String,
    val time: Long,
    /** "Scan", "Voice" or "Manual". */
    val source: String,
    val rawText: String,
    val detected: Map<String, String?>?,
    val saved: Map<String, String?>? = null,
    val notes: List<String> = emptyList(),
    /** Entries of one recording share a group. */
    val group: String = id,
    val model: Map<String, String?>? = null,
    /** Milliseconds the normal parsers / the model took, or null when not measured. */
    val rulesMs: Double? = null,
    val modelMs: Double? = null,
    /** ML Kit Entity Extraction's reading (amount, currency, date, time) and its time. */
    val kit: Map<String, String?>? = null,
    val kitMs: Double? = null,
    /** What filled the form: "normal", "model" (model + normal) or a button on the debug card. */
    val filledWith: String = "normal"
) {
    private fun wrong(found: Map<String, String?>?, fields: List<String>): List<String> {
        val final = saved ?: return emptyList()
        val f = found ?: return emptyList()
        return fields.filter { differs(it, f[it], final[it]) }
    }

    /** The fields you changed from what the normal parsers detected (empty for manual or unsaved ones). */
    fun editedFields(): List<String> = wrong(detected, FIELD_NAMES)

    /** The fields where the model's reading is not what you saved (empty when it did not run). */
    fun modelWrongFields(): List<String> = wrong(model, MODEL_FIELD_NAMES)

    /** The same for ML Kit, which can only read these four fields. */
    fun kitWrongFields(): List<String> = wrong(kit, KIT_FIELD_NAMES)

    val status: String
        get() = when {
            saved == null -> "not saved"
            detected == null -> "manual, saved"
            editedFields().isEmpty() -> "saved, no edits"
            else -> "saved, edited"
        }
}

private fun same(a: String?, b: String?) = (a ?: "").trim().equals((b ?: "").trim(), ignoreCase = true)

/**
 * True when what a reading found for [field] is not what was saved. A currency the text allowed in
 * several ways ("USD/CAD") is right when the saved one is among them, and a currency or clock time the
 * reading did not find is not judged (the form fills them in by itself).
 */
internal fun differs(field: String, found: String?, saved: String?): Boolean = when (field) {
    "currency" -> {
        val options = found?.split('/')?.map { it.trim() }.orEmpty()
        options.isNotEmpty() && (saved == null || options.none { it.equals(saved.trim(), ignoreCase = true) })
    }
    "time" -> found != null && !same(found, saved)
    else -> !same(found, saved)
}

private val FIELD_NAMES = listOf("title", "amount", "type", "payment", "date", "time", "currency", "description")

/** The model never says income or expense. */
private val MODEL_FIELD_NAMES = FIELD_NAMES - "type"

/** What ML Kit Entity Extraction can read. */
private val KIT_FIELD_NAMES = listOf("amount", "currency", "date", "time")

/** The fields compared in the summary at the top of the log. */
private val SCORED_FIELDS = listOf("title", "amount", "payment", "date", "currency")

private fun fmtAmount(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(Locale.US, v)

private fun dayOf(millis: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

private fun clockOf(millis: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))

fun ParsedTransaction.toFieldMap(): Map<String, String?> = mapOf(
    "title" to title,
    "amount" to amount?.let { fmtAmount(it) },
    "type" to type,
    "payment" to paymentMethod,
    "date" to dateMillis?.let { dayOf(it) },
    "time" to timeOfDayMs?.let { "%02d:%02d".format(it / 3_600_000L, it / 60_000L % 60) },
    "currency" to currency?.candidates?.joinToString("/"),
    "description" to description
)

private fun com.manu.txnkeeper.data.local.TransactionEntity.toFieldMap(currency: String?): Map<String, String?> = mapOf(
    "title" to title,
    "amount" to fmtAmount(amountPaise / 100.0),
    "type" to type,
    "payment" to paymentMethod,
    "date" to dayOf(dateTime),
    "time" to clockOf(dateTime),
    "currency" to currency,
    "description" to description.ifBlank { null }
)

enum class DebugExportFormat(val label: String, val extension: String, val mime: String) {
    CSV("CSV (Excel / Sheets)", "csv", "text/csv"),
    JSON("JSON", "json", "application/json")
}

object DebugDataLog {
    /** Newest first. Compose reads this, so the screens update by themselves. */
    var samples by mutableStateOf<List<DebugSample>>(emptyList())
        private set

    /** The rows of the latest scan or recording (what the insights card is showing). */
    var latestGroup by mutableStateOf<List<String>>(emptyList())
        private set

    private var file: File? = null
    /** Entry number -> sample id, for the scan / recording being reviewed. */
    private val pending = mutableMapOf<Int, String>()
    private val writer = Executors.newSingleThreadExecutor()

    /** Opens (and reads) the log file. Called once when the app starts; does nothing in release. */
    fun attach(context: Context) {
        if (!DebugMode.on || file != null) return
        val f = File(context.applicationContext.filesDir, "debug_samples.jsonl")
        file = f
        samples = try {
            if (f.isFile) f.readLines().mapNotNull { fromJson(it) }.reversed() else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** A scan or recording was read: one row per detected entry (a scan has one). */
    fun addSamples(source: String, rawText: String, entries: List<ParsedTransaction>, notes: List<String>) {
        if (!DebugMode.on) return
        val group = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val created = entries.mapIndexed { i, e ->
            DebugSample(
                id = UUID.randomUUID().toString(), time = now + i, source = source, rawText = rawText,
                detected = e.toFieldMap(), notes = notes, group = group
            )
        }
        pending.clear()
        created.forEachIndexed { i, s -> pending[i] = s.id }
        latestGroup = created.map { it.id }
        samples = created.reversed() + samples
        persist()
    }

    /** A speech-engine test (no form fields): one row with the heard text and the timing notes. */
    fun addSpeechTest(source: String, heard: String, notes: List<String>) {
        if (!DebugMode.on) return
        val id = UUID.randomUUID().toString()
        val sample = DebugSample(id = id, time = System.currentTimeMillis(), source = source, rawText = heard, detected = null, notes = notes)
        samples = listOf(sample) + samples
        persist()
    }

    private fun update(id: String, change: (DebugSample) -> DebugSample) {
        samples = samples.map { if (it.id == id) change(it) else it }
    }

    /** A transaction was saved from the Add screen: keep what was really saved. */
    fun markSaved(entity: com.manu.txnkeeper.data.local.TransactionEntity, entryIndex: Int, currency: String? = null) {
        if (!DebugMode.on) return
        val id = pending.remove(entryIndex)
        if (id != null) {
            update(id) { it.copy(saved = entity.toFieldMap(currency)) }
        } else {
            // Typed by hand (or not from the current scan): a row with only the saved values
            val now = System.currentTimeMillis()
            val manual = DebugSample(
                id = UUID.randomUUID().toString(), time = now, source = "Manual", rawText = "",
                detected = null, saved = entity.toFieldMap(currency)
            )
            samples = listOf(manual) + samples
        }
        persist()
    }

    /** "Save & exit" on a recording: saved ones are matched to the detected entries by amount, then by order. */
    fun markSavedAll(entities: List<com.manu.txnkeeper.data.local.TransactionEntity>, currencyOf: (Long) -> String? = { null }) {
        if (!DebugMode.on) return
        entities.forEach { e ->
            val amount = fmtAmount(e.amountPaise / 100.0)
            val index = pending.keys.sorted().firstOrNull { k ->
                samples.firstOrNull { it.id == pending[k] }?.detected?.get("amount") == amount
            } ?: pending.keys.minOrNull() ?: -1
            markSaved(e, index, currencyOf(e.accountId))
        }
    }

    /** The model's reading and the two timings, for the rows of the latest scan / single spoken entry. */
    fun attachModel(model: Map<String, String?>?, kit: Map<String, String?>?, rulesMs: Double, modelMs: Double?, kitMs: Double?, filledWith: String) {
        if (!DebugMode.on || latestGroup.isEmpty()) return
        samples = samples.map {
            if (it.id in latestGroup) it.copy(model = model, kit = kit, rulesMs = rulesMs, modelMs = modelMs, kitMs = kitMs, filledWith = filledWith) else it
        }
        persist()
    }

    /** What filled the form changed (a "Fill ..." button on the debug card). */
    fun setFilledWith(filledWith: String) {
        if (!DebugMode.on || latestGroup.isEmpty()) return
        samples = samples.map { if (it.id in latestGroup) it.copy(filledWith = filledWith) else it }
        persist()
    }

    /** Adds a note to the rows of the latest scan / recording. */
    fun appendNote(line: String) {
        if (!DebugMode.on) return
        if (latestGroup.isEmpty()) return
        samples = samples.map { if (it.id in latestGroup) it.copy(notes = it.notes + line) else it }
        persist()
    }

    fun delete(ids: Set<String>) {
        if (!DebugMode.on) return
        samples = samples.filter { it.id !in ids }
        pending.entries.removeAll { it.value in ids }
        persist()
    }

    private fun persist() {
        val f = file ?: return
        val lines = samples.reversed().map { toJson(it, redact = false).toString() }
        writer.execute {
            try {
                f.writeText(lines.joinToString("\n") + "\n")
            } catch (_: Exception) {
            }
        }
    }

    // ------------------------------------------------------------ JSON

    private fun fieldsJson(m: Map<String, String?>?, redact: Boolean): Any {
        if (m == null) return JSONObject.NULL
        return JSONObject().also { o ->
            FIELD_NAMES.forEach { o.put(it, m[it]?.let { v -> if (redact) mask(v) else v } ?: JSONObject.NULL) }
        }
    }

    fun toJson(s: DebugSample, redact: Boolean): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("group", s.group)
        put("time", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(s.time)))
        put("source", s.source)
        put("status", s.status)
        put("raw_text", if (redact) mask(s.rawText) else s.rawText)
        put("detected", fieldsJson(s.detected, redact))   // what the normal parsers found
        put("model", fieldsJson(s.model, redact))
        put("kit", fieldsJson(s.kit, redact))
        put("kit_ms", s.kitMs ?: JSONObject.NULL)
        put("kit_wrong_fields", JSONArray(s.kitWrongFields()))
        put("saved", fieldsJson(s.saved, redact))
        put("normal_ms", s.rulesMs ?: JSONObject.NULL)
        put("model_ms", s.modelMs ?: JSONObject.NULL)
        put("filled_with", s.filledWith)
        put("edited_fields", JSONArray(s.editedFields()))
        put("model_wrong_fields", JSONArray(s.modelWrongFields()))
        put("notes", JSONArray(s.notes.map { if (redact) mask(it) else it }))
    }

    private fun fromJson(line: String): DebugSample? = try {
        val o = JSONObject(line)
        fun fields(name: String): Map<String, String?>? {
            if (o.isNull(name)) return null
            val j = o.getJSONObject(name)
            return FIELD_NAMES.associateWith { if (j.isNull(it)) null else j.getString(it) }
        }
        val notes = o.getJSONArray("notes").let { a -> (0 until a.length()).map { a.getString(it) } }
        val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(o.getString("time"))?.time ?: 0L
        DebugSample(
            o.getString("id"), time, o.getString("source"), o.getString("raw_text"),
            fields("detected"), fields("saved"), notes, o.optString("group", o.getString("id")),
            fields("model"),
            if (o.isNull("normal_ms")) null else o.optDouble("normal_ms"),
            if (o.isNull("model_ms")) null else o.optDouble("model_ms"),
            filledWith = o.optString("filled_with", "normal"),
            kit = if (o.has("kit")) fields("kit") else null,
            kitMs = if (!o.has("kit_ms") || o.isNull("kit_ms")) null else o.optDouble("kit_ms")
        )
    } catch (e: Exception) {
        null
    }

    /** Hides long digit runs (account, card, phone, reference numbers) and UPI ids / emails. Amounts stay. */
    private fun mask(text: String): String = text
        .replace(Regex("[\\w.\\-]+@[\\w.\\-]+"), "<id>")
        .replace(Regex("\\d{8,}"), "<num>")

    // ------------------------------------------------------------ CSV

    private fun cell(value: String?): String {
        val v = value ?: ""
        return "\"" + v.replace("\"", "\"\"") + "\""
    }

    /** One row per transaction; opens in Excel / Google Sheets. */
    private fun toCsv(chosen: List<DebugSample>, redact: Boolean): String {
        fun m(v: String?) = if (redact && v != null) mask(v) else v
        val header = listOf("time", "source", "status", "raw_text") +
                FIELD_NAMES.map { "normal_$it" } + FIELD_NAMES.map { "model_$it" } + KIT_FIELD_NAMES.map { "kit_$it" } + FIELD_NAMES.map { "saved_$it" } +
                listOf("normal_ms", "model_ms", "kit_ms", "filled_with", "normal_edited_fields", "model_wrong_fields", "kit_wrong_fields", "notes")
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val rows = chosen.sortedBy { it.time }.map { s ->
            (listOf(fmt.format(Date(s.time)), s.source, s.status, m(s.rawText)) +
                    FIELD_NAMES.map { m(s.detected?.get(it)) } +
                    FIELD_NAMES.map { m(s.model?.get(it)) } +
                    KIT_FIELD_NAMES.map { m(s.kit?.get(it)) } +
                    FIELD_NAMES.map { m(s.saved?.get(it)) } +
                    listOf(
                        s.rulesMs?.let { "%.1f".format(Locale.US, it) }, s.modelMs?.let { "%.1f".format(Locale.US, it) },
                        s.kitMs?.let { "%.1f".format(Locale.US, it) },
                        s.filledWith, s.editedFields().joinToString(", "), s.modelWrongFields().joinToString(", "), s.kitWrongFields().joinToString(", "),
                        m(s.notes.joinToString(" | "))
                    ))
                .joinToString(",") { cell(it) }
        }
        // The byte-order mark makes Excel read the file as UTF-8 (the rupee sign shows properly)
        return "\uFEFF" + (listOf(header.joinToString(",") { cell(it) }) + rows).joinToString("\r\n") + "\r\n"
    }

    // ------------------------------------------------------------ export

    /** Writes the chosen rows to one file (CSV or JSON) and opens the share sheet. */
    fun share(context: Context, chosen: List<DebugSample>, redact: Boolean, format: DebugExportFormat) {
        if (!DebugMode.on) return
        if (chosen.isEmpty()) {
            Toast.makeText(context, "Nothing to share", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val dir = File(context.cacheDir, "shared").also { it.mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val out = File(dir, "txnkeeper-samples-$stamp.${format.extension}")
            when (format) {
                DebugExportFormat.CSV -> out.writeText(toCsv(chosen, redact))
                DebugExportFormat.JSON -> out.writeText(
                    JSONArray(chosen.sortedBy { it.time }.map { toJson(it, redact) }).toString(2)
                )
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = format.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "TxnKeeper samples (${chosen.size})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share samples").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(context, "Couldn't share: ${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }
}

/** How often each reading matched what was saved, over the saved rows the model also read. */
internal fun modelStats(samples: List<DebugSample>): List<String> {
    val rows = samples.filter { it.saved != null && it.detected != null && (it.model != null || it.kit != null) }
    if (rows.isEmpty()) return listOf("No saved entries read by the models yet")
    val lines = ArrayList<String>()
    lines.add("Over ${rows.size} saved entries (right = same as you saved; rust / kit count only entries that model read):")
    SCORED_FIELDS.forEach { f ->
        val normal = rows.count { !differs(f, it.detected!![f], it.saved!![f]) }
        val rust = rows.filter { it.model != null }
        val kit = rows.filter { it.kit != null }
        val rustText = "rust ${rust.count { !differs(f, it.model!![f], it.saved!![f]) }}/${rust.size}"
        val kitText = if (f in KIT_FIELD_NAMES) " · kit ${kit.count { !differs(f, it.kit!![f], it.saved!![f]) }}/${kit.size}" else ""
        lines.add("  ${f.replaceFirstChar { c -> c.uppercase() }}: normal $normal/${rows.size} · $rustText$kitText")
    }
    fun avg(v: List<Double>) = if (v.isEmpty()) "n/a" else "%.1f ms".format(Locale.US, v.average())
    lines.add("  Average time: normal ${avg(rows.mapNotNull { it.rulesMs })} · rust ${avg(rows.mapNotNull { it.modelMs })} · kit ${avg(rows.mapNotNull { it.kitMs })}")
    return lines
}

/** One reading's value, or a dash. */
private fun cellText(v: String?) = v ?: "-"

/** The details of one row: raw text, then a Field / Normal / Model / Saved table, then timings. */
@Composable
private fun SampleDetails(s: DebugSample) {
    val ok = MaterialTheme.colorScheme.primary
    val bad = MaterialTheme.colorScheme.error
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(start = 40.dp, bottom = 8.dp)) {
        if (s.rawText.isNotBlank()) {
            Text("Raw text", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text(s.rawText, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        Row {
            listOf("Field", "Normal", "Rust", "Kit", "Saved").forEachIndexed { i, h ->
                Text(h, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(if (i == 0) 0.9f else 1.2f))
            }
        }
        FIELD_NAMES.forEach { f ->
            val saved = s.saved?.get(f)
            fun colour(found: Map<String, String?>?): Color =
                if (s.saved == null || found == null || found[f] == null) Color.Unspecified
                else if (differs(f, found[f], saved)) bad else ok
            Row {
                Text(f, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.9f))
                Text(cellText(s.detected?.get(f)), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = colour(s.detected), modifier = Modifier.weight(1.2f))
                Text(cellText(s.model?.get(f)), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = if (f == "type") Color.Unspecified else colour(s.model), modifier = Modifier.weight(1.2f))
                Text(cellText(s.kit?.get(f)), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = if (f in KIT_FIELD_NAMES) colour(s.kit) else Color.Unspecified, modifier = Modifier.weight(1.2f))
                Text(cellText(saved), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1.2f))
            }
        }
        if (s.rulesMs != null || s.modelMs != null) {
            Text(
                "Normal ${s.rulesMs?.let { "%.1f ms".format(Locale.US, it) } ?: "n/a"} · Rust ${s.modelMs?.let { "%.1f ms".format(Locale.US, it) } ?: "n/a"} · Kit ${s.kitMs?.let { "%.1f ms".format(Locale.US, it) } ?: "n/a"} · form filled with: ${s.filledWith}",
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace
            )
        }
        s.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Debug-only list of the collected samples: tick some (or all), then share or delete them. */
@Composable
fun DebugDataDialog(onDismiss: () -> Unit) {
    if (!DebugMode.on) return
    val context = LocalContext.current
    val samples = DebugDataLog.samples
    val selected: SnapshotStateList<String> = remember { emptyList<String>().toMutableStateList() }
    val redact = false   // everything is shared as it is (nothing is hidden)
    var format by remember { mutableStateOf(DebugExportFormat.CSV) }
    val chosen = if (selected.isEmpty()) samples else samples.filter { it.id in selected }
    val dateFormat = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }
    val open = remember { emptyList<String>().toMutableStateList() }
    val stats = remember(samples) { modelStats(samples) }

    Dialog(onDismissRequest = onDismiss) {
        ManuCard(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "DEBUG · transactions log (${samples.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        selected.clear()
                        selected.addAll(samples.map { it.id })
                    }) { Text("Select all") }
                    TextButton(onClick = { selected.clear() }) { Text("None") }
                    TextButton(onClick = {
                        selected.clear()
                        selected.addAll(DebugDataLog.latestGroup)
                    }) { Text("Latest scan") }
                }
                SelectionContainer {
                    Column {
                        stats.forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(samples, key = { it.id }) { s ->
                        val on = s.id in selected
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { if (s.id in open) open.remove(s.id) else open.add(s.id) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = on, onCheckedChange = { if (on) selected.remove(s.id) else selected.add(s.id) })
                                Column(modifier = Modifier.padding(start = 8.dp)) {
                                    Text(
                                        "${s.source} · ${dateFormat.format(Date(s.time))} · ${s.status}" +
                                                (if (s.model != null) " · rust: ${s.modelWrongFields().let { w -> if (w.isEmpty()) "all right" else "wrong ${w.joinToString()}" }}" else "") +
                                                (if (s.kit != null) " · kit: ${s.kitWrongFields().let { w -> if (w.isEmpty()) "all right" else "wrong ${w.joinToString()}" }}" else ""),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    val edits = s.editedFields()
                                    if (edits.isNotEmpty()) {
                                        Text(
                                            "edited: " + edits.joinToString(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        (s.saved?.get("title") ?: s.detected?.get("title") ?: "(no title)") +
                                                (s.saved?.get("amount")?.let { " · ${s.saved?.get("currency")?.let { c -> "$c " } ?: ""}$it" } ?: "") +
                                                (if (s.rawText.isNotBlank()) " — " + s.rawText.replace('\n', ' ') else ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (s.id !in open) {
                                        Text("tap to see raw / normal / model / saved", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (s.id in open) SampleDetails(s)
                        }
                    }
                }
                Text(
                    text = if (selected.isEmpty()) "Nothing ticked: Share sends all ${samples.size}"
                    else "${selected.size} ticked",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DebugExportFormat.values().forEach { f ->
                        TextButton(onClick = { format = f }) {
                            Text(if (f == format) "● ${f.label}" else "○ ${f.label}")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { DebugDataLog.share(context, chosen, redact, format) }) { Text("Share") }
                    TextButton(
                        onClick = {
                            DebugDataLog.delete(chosen.map { it.id }.toSet())
                            selected.clear()
                        },
                        enabled = samples.isNotEmpty()
                    ) { Text(if (selected.isEmpty()) "Delete all" else "Delete ticked") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}