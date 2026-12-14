package com.manu.txnkeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.manu.manudesignsystem.components.ManuCard

/*
 * DEBUG BUILDS ONLY. Shows what a scan or a voice recording found: the raw text, and which value went
 * into which field of the Add form, so you can see what the parsers get right and wrong.
 * Everything checks BuildConfig.DEBUG, which is a constant false in release builds, so R8 removes this
 * code from the release APK: nothing is recorded and nothing is shown there.
 */

/** What one scan or recording found. */
class DebugReport(
    /** "Scan" or "Voice". */
    val source: String,
    /** Everything the OCR read, or the words the speech recogniser heard. */
    val rawText: String,
    /** What the parser put in the form fields (one per spoken entry; one for a scan). */
    val entries: List<ParsedTransaction>,
    /** Extra lines: object labels and scores, the product-name guess, title suggestions, timing ... */
    val notes: List<String>,
    /** The normal reading next to the on-device model's reading, when the model ran. */
    val comparison: SmartComparison? = null
)

object DebugInsights {
    /** The latest report; the Add screen shows it. Null in release builds. */
    var report by mutableStateOf<DebugReport?>(null)

    /** Google's and PaddleOCR's reading of the latest scan, side by side (null until a scan has been compared). */
    var ocrCompare by mutableStateOf<OcrCompare?>(null)

    fun recordScan(rawText: String, parsed: ParsedTransaction, notes: List<String>) {
        if (!DebugMode.on) return
        report = DebugReport("Scan", rawText, listOf(parsed), notes)
        DebugDataLog.addSamples("Scan", rawText, listOf(parsed), notes)
    }

    fun recordVoice(heard: String, entries: List<ParsedTransaction>, notes: List<String> = emptyList()) {
        if (!DebugMode.on) return
        report = DebugReport("Voice", heard, entries, notes)
        DebugDataLog.addSamples("Voice", heard, entries, notes)
        VoiceTap.rowCreated()
    }

    /** Adds a line to the card's "Other" notes and to the latest log rows (used by the voice comparison, which finishes a bit later). */
    fun addNote(line: String) {
        if (!DebugMode.on) return
        report = report?.let { DebugReport(it.source, it.rawText, it.entries, it.notes + line, it.comparison) }
        DebugDataLog.appendNote(line)
    }

    /** Adds the normal-vs-model comparison to the latest report (and its timing line to the log). */
    fun attachComparison(cmp: SmartComparison) {
        if (!DebugMode.on) return
        report = report?.let { DebugReport(it.source, it.rawText, it.entries, it.notes, cmp) }
        DebugDataLog.attachModel(
            cmp.model?.toFieldMap(), cmp.kit?.toFieldMap(), cmp.rulesMs, cmp.modelMs, cmp.kitMs,
            if (SmartExtractor.fillWithModel && cmp.model != null) "model" else "normal"
        )
    }

    fun clear() {
        if (!DebugMode.on) return
        report = null
    }
}

/** The plain number: the currency is shown on its own row, because it depends on the text and the account. */
private fun money(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(java.util.Locale.US, v)

/** "INR", or "USD/CAD/AUD" when the text allowed several readings of a sign like $. */
private fun currencyText(p: ParsedTransaction): String? = p.currency?.candidates?.joinToString("/")

/** The form fields with what the parser found for each ("not found" when nothing). */
private fun fieldRows(p: ParsedTransaction): List<Pair<String, String?>> = listOf(
    "Title" to p.title,
    "Amount" to p.amount?.let { money(it) + (currencyText(p)?.let { c -> " $c" } ?: "") },
    "Type" to p.type,
    "Payment" to p.paymentMethod,
    "Date" to p.dateMillis?.let {
        java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it))
    },
    "Time" to clockText(p.timeOfDayMs),
    "Currency" to currencyText(p),
    "Description" to p.description
)

/** The two OCR engines on one picture. [paddle] is null when PaddleOCR could not run ([note] says why). */
class OcrCompare(
    val googleText: String,
    val googleMs: Double,
    val googleParsed: ParsedTransaction,
    val paddle: PaddleResult?,
    val paddleParsed: ParsedTransaction?,
    val note: String?
) {
    /** One line for the log. */
    fun summary(): String {
        val p = paddle
        return if (p == null) "PaddleOCR: ${note ?: "no result"}" else
            "OCR compare: Google ${"%.0f".format(googleMs)} ms, ${googleText.lines().size} lines · Paddle ${"%.0f".format(p.totalMs)} ms " +
                "(find ${"%.0f".format(p.detectMs)}, read ${"%.0f".format(p.recogniseMs)}), ${p.pieceCount} pieces" +
                (note?.let { " · $it" } ?: "") + "\nPaddle text:\n" + p.text
    }
}

private fun ms(v: Double?): String = if (v == null) "n/a" else "%.1f ms".format(v)

internal class CompareRow(val field: String, val normal: String?, val model: String?, val kit: String? = null) {
    val differs: Boolean get() = listOfNotNull(normal, model, kit).map { it.lowercase() }.distinct().size > 1
}

private fun dayText(millis: Long?): String? = millis?.let {
    java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it))
}

private fun clockText(ms: Long?): String? = ms?.let { "%02d:%02d".format(it / 3_600_000L, it / 60_000L % 60) }

/** Field by field: what the normal parsers found and what the model found. */
internal fun compareRows(normal: ParsedTransaction, model: ParsedTransaction, kit: ParsedTransaction = ParsedTransaction()): List<CompareRow> = listOf(
    CompareRow("Title", normal.title, model.title, kit.title),
    CompareRow("Amount", normal.amount?.let { money(it) }, model.amount?.let { money(it) }, kit.amount?.let { money(it) }),
    CompareRow("Payment", normal.paymentMethod, model.paymentMethod, kit.paymentMethod),
    CompareRow("Date", dayText(normal.dateMillis), dayText(model.dateMillis), dayText(kit.dateMillis)),
    CompareRow("Time", clockText(normal.timeOfDayMs), clockText(model.timeOfDayMs), clockText(kit.timeOfDayMs)),
    CompareRow("Currency", currencyText(normal), currencyText(model), currencyText(kit)),
    CompareRow("Account/ref", normal.description, model.description, kit.description)
)

/** Debug-only card for the top of the Add screen. Draws nothing in release builds or with no report. */
@Composable
fun DebugInsightsCard(modifier: Modifier = Modifier, onFill: ((ParsedTransaction) -> Unit)? = null) {
    if (!DebugMode.on) return
    val context = androidx.compose.ui.platform.LocalContext.current
    var logOpen by remember { mutableStateOf(false) }
    if (logOpen) DebugDataDialog(onDismiss = { logOpen = false })
    val report = DebugInsights.report
    if (report == null) {
        // Nothing scanned yet: just the way into the saved samples
        ManuCard(modifier = modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { logOpen = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DEBUG · transactions log (${DebugDataLog.samples.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text("Open", style = MaterialTheme.typography.labelMedium)
            }
        }
        return
    }
    var open by remember(report) { mutableStateOf(true) }
    val found = report.entries.sumOf { e -> fieldRows(e).count { it.second != null } }
    val total = report.entries.size * 8

    ManuCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { open = !open },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DEBUG · ${report.source} · $found/$total fields found",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(if (open) "Hide" else "Show", style = MaterialTheme.typography.labelMedium)
            }
            if (open) {
                Text("Raw text", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                SelectionContainer {
                    Text(
                        text = report.rawText.ifBlank { "(nothing read)" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
                report.entries.forEachIndexed { index, entry ->
                    Text(
                        text = if (report.entries.size > 1) "Entry ${index + 1}: text → form fields" else "Text → form fields",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    fieldRows(entry).forEach { (field, value) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = (if (value != null) "✓ " else "✗ ") + field,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (value != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(end = 4.dp)
                            )
                            Text(
                                text = value ?: "not found",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (value != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                DebugInsights.ocrCompare?.let { oc ->
                    Text("OCR: Google vs PaddleOCR", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    val p = oc.paddle
                    Text(
                        "Google ${ms(oc.googleMs)}, ${oc.googleText.lines().size} lines · Paddle ${ms(p?.totalMs)}" +
                            (p?.let { " (find ${ms(it.detectMs)}, read ${ms(it.recogniseMs)}), ${it.pieceCount} pieces" } ?: "") +
                            (oc.note?.let { "\n$it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace
                    )
                    if (p != null && oc.paddleParsed != null) {
                        // What the normal parsers make of each engine's text
                        compareRows(oc.googleParsed, oc.paddleParsed).forEach { r ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    (if (r.differs) "≠ " else "  ") + r.field, style = MaterialTheme.typography.bodySmall,
                                    color = if (r.differs) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(0.9f)
                                )
                                Text("google: ${r.normal ?: "-"}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1.3f))
                                Text("paddle: ${r.model ?: "-"}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1.3f))
                            }
                        }
                        Text("Google text", style = MaterialTheme.typography.labelSmall)
                        Text(oc.googleText.take(700), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        Text("Paddle text", style = MaterialTheme.typography.labelSmall)
                        Text(p.text.take(700), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                report.comparison?.let { cmp ->
                    Text("Normal vs model", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Normal ${ms(cmp.rulesMs)} · Rust model ${ms(cmp.modelMs)} · ML Kit ${ms(cmp.kitMs)}" + (cmp.note?.let { "\n$it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    if (cmp.model != null || cmp.kit != null) {
                        compareRows(cmp.rules, cmp.model ?: ParsedTransaction(), cmp.kit ?: ParsedTransaction()).forEach { r ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    (if (r.differs) "≠ " else "  ") + r.field,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (r.differs) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(0.9f)
                                )
                                Text(
                                    "normal: ${r.normal ?: "-"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(1.3f)
                                )
                                Text(
                                    "rust: ${r.model ?: "-"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(1.3f)
                                )
                                Text(
                                    "kit: ${r.kit ?: "-"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(1.3f)
                                )
                            }
                        }
                        if (onFill != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { DebugDataLog.setFilledWith("normal"); onFill(cmp.rules) }) { Text("Fill normal") }
                                cmp.model?.let { m -> TextButton(onClick = { DebugDataLog.setFilledWith("rust model only"); onFill(m) }) { Text("Fill rust") } }
                                cmp.kit?.let { k -> TextButton(onClick = { DebugDataLog.setFilledWith("ml kit + normal"); onFill(SmartMerge.merge(cmp.rules, k)) }) { Text("Fill kit") } }
                                if (cmp.model != null) TextButton(onClick = { DebugDataLog.setFilledWith("rust model + normal"); onFill(cmp.merged) }) { Text("Fill merged") }
                            }
                        }
                    }
                }
                if (report.notes.isNotEmpty()) {
                    Text("Other", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    report.notes.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { logOpen = true }) { Text("Log (${DebugDataLog.samples.size})") }
                    TextButton(onClick = {
                        val rows = DebugDataLog.samples.filter { it.id in DebugDataLog.latestGroup }
                        DebugDataLog.share(context, rows, redact = false, format = DebugExportFormat.CSV)
                    }) { Text("Share this") }
                    TextButton(onClick = { DebugInsights.clear() }) { Text("Clear card") }
                }
            }
        }
    }
}
