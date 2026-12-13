package com.manu.txnkeeper

import android.content.Context
import android.os.Handler
import android.os.Looper
import uniffi.tx_extractor.ExtractedTransaction
import uniffi.tx_extractor.extractTransaction
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * DEBUG BUILDS ONLY. The on-device model (Rust + ONNX, loaded through UniFFI and JNA) next to the
 * rule-based parsers, so the two can be compared.
 *
 * In a release build [usable] is always false (BuildConfig.DEBUG is a constant there): the model is not
 * loaded, its pack is not copied, and nothing here runs.
 *
 * In a debug build every scan and single spoken entry is read by the rules (as always) and by the model.
 * [SmartComparison] holds both results with their timings. Which one fills the form is a debug setting
 * ([fillWithModel]); the Add page's debug card can also fill from either one by hand.
 *
 * Every model call runs on one background thread, in order, so the engine never runs twice at once and
 * the main thread is never blocked. If the native library can't load (the .so is arm64 only, so an x86
 * emulator can't run it) the model is switched off and only the rules' result is used.
 */

/** Both readings of one text. Times are in milliseconds. */
class SmartComparison(
    val rules: ParsedTransaction,
    /** The model's reading, or null when it gave nothing ([note] says why). */
    val model: ParsedTransaction?,
    /** What the engine returned, exactly as text. */
    val modelFields: SmartFields?,
    /** The rules' result completed by the model (rules win, the model fills the gaps). */
    val merged: ParsedTransaction,
    val rulesMs: Double,
    /** Time of the engine call itself, or null when it did not run. */
    val modelMs: Double?,
    val note: String? = null,
    /** Google's ML Kit Entity Extraction reading (amount, currency, date, time only), or null when it gave nothing. */
    val kit: ParsedTransaction? = null,
    /** Where ML Kit found each field in the text. */
    val kitSpans: List<KitSpan> = emptyList(),
    val kitMs: Double? = null
)

object SmartExtractor {

    /** "Run the model" debug switch in Settings. */
    @Volatile var enabled: Boolean = true

    /** Debug setting: the form is filled with the model's reading (rules + model) instead of the normal one. */
    @Volatile var fillWithModel: Boolean = false

    @Volatile private var packs: TransactionPackManager? = null
    @Volatile private var broken = false           // the native library can't load on this device
    @Volatile private var packReady = false
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "smart-extractor").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    val manager: TransactionPackManager? get() = packs

    /** Call once at start-up. Does nothing in a release build. Copies the bundled pack in the background. */
    fun init(context: Context, runModel: Boolean, fillFormWithModel: Boolean) {
        if (!BuildConfig.DEBUG) return
        enabled = runModel
        fillWithModel = fillFormWithModel
        val manager = TransactionPackManager(context)
        packs = manager
        worker.execute {
            packReady = try { manager.ensureBundledPack() || manager.isInstalled(manager.activeRegion) } catch (e: Throwable) { false }
        }
    }

    /** True when [compare] would run the model: a debug build, debug features shown, switch on, library loadable. */
    val usable: Boolean get() = BuildConfig.DEBUG && DebugMode.on && enabled

    /**
     * Reads [rawText] with the model in the background and gives [onDone], on the main thread, both
     * readings with their timings. [onDone] gets null when the model is not in use (release build, switched
     * off, no pack...), so callers keep the normal reading unchanged.
     */
    fun compare(rawText: String, rules: ParsedTransaction, rulesMs: Double, onDone: (SmartComparison?) -> Unit) {
        if (!usable || rawText.isBlank()) {
            onDone(null)
            return
        }
        worker.execute {
            val result = try { run(rawText, rules, rulesMs) } catch (e: Throwable) { null }
            main.post { onDone(result) }
        }
    }

    private fun run(rawText: String, rules: ParsedTransaction, rulesMs: Double): SmartComparison {
        val t0 = System.nanoTime()
        val fields = readWithModel(rawText)
        val modelMs = if (fields == null) null else (System.nanoTime() - t0) / 1_000_000.0
        val model = fields?.let { SmartMerge.toParsed(it) }

        val k0 = System.nanoTime()
        val kitResult = try { KitReader.read(rawText) } catch (e: Throwable) { null }
        val kitMs = if (kitResult == null) null else (System.nanoTime() - k0) / 1_000_000.0

        val notes = listOfNotNull(
            if (model == null) "Rust model: no result (no pack yet, or no native library)" else null,
            if (kitResult == null) (KitReader.lastError ?: "ML Kit: no result") else null
        )
        return SmartComparison(
            rules, model, fields, if (model != null) SmartMerge.merge(rules, model) else rules,
            rulesMs, modelMs, notes.joinToString(" · ").ifEmpty { null },
            kitResult?.parsed, kitResult?.spans.orEmpty(), kitMs
        )
    }

    private fun readWithModel(rawText: String): SmartFields? {
        val manager = packs ?: return null
        if (broken) return null
        if (!packReady) {
            // First launch: the pack may still be copying (same worker thread, so we are already after it)
            packReady = manager.isInstalled(manager.activeRegion)
            if (!packReady) return null
        }
        return try {
            val r: ExtractedTransaction = extractTransaction(rawText, manager.activeDir().absolutePath, LocalDate.now().toString())
            SmartFields(r.currency, r.amount, r.date, r.time, r.title, r.account, r.paymentMode)
        } catch (e: UnsatisfiedLinkError) {
            broken = true       // no native library for this device's CPU: stop trying
            null
        } catch (e: NoClassDefFoundError) {
            broken = true       // JNA missing or the library failed to initialise
            null
        } catch (e: Throwable) {
            null                // one bad text must not turn the helper off
        }
    }
}
