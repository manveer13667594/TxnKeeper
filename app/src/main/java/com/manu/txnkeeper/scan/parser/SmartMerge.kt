package com.manu.txnkeeper

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/*
 * The on-device model (the Rust + ONNX engine, see SmartExtractor.kt) returns plain text fields. This file
 * turns them into a ParsedTransaction and merges that with what the rule-based parsers found.
 *
 * The rules always speak first: they are checked against hundreds of real receipts and sentences. The
 * model only fills what the rules left empty (and adds a clock time, which the rules never read).
 * Wrong or odd model output is dropped here, never passed on to the form.
 *
 * Pure Kotlin (no Android code), so it is unit-tested: see SmartMergeTest.
 */

/** What the engine returned for one text. Every field is optional text, exactly as the engine wrote it. */
data class SmartFields(
    val currency: String? = null,
    val amount: String? = null,
    val date: String? = null,      // "YYYY-MM-DD"
    val time: String? = null,      // "HH:mm" (also "5:30 PM" and "17:30:00" are understood)
    val title: String? = null,
    val account: String? = null,   // "A/c XX1234"
    val paymentMode: String? = null
)

object SmartMerge {

    /** Turns the engine's text fields into a ParsedTransaction. Anything unreadable is left null. */
    fun toParsed(f: SmartFields, zone: ZoneId = ZoneId.systemDefault()): ParsedTransaction = ParsedTransaction(
        title = cleanTitle(f.title),
        amount = parseAmount(f.amount),
        type = null,   // the engine does not say income or expense: the rules (or you) decide
        paymentMethod = canonicalPayment(f.paymentMode),
        dateMillis = parseDate(f.date, zone),
        description = accountNote(f.account),
        currency = parseCurrency(f.currency),
        timeOfDayMs = parseTimeOfDay(f.time)
    )

    /** Rules first; the model fills only what the rules left empty. */
    fun merge(rules: ParsedTransaction, model: ParsedTransaction): ParsedTransaction = rules.copy(
        title = rules.title ?: model.title,
        amount = rules.amount ?: model.amount,
        paymentMethod = rules.paymentMethod ?: model.paymentMethod,
        dateMillis = rules.dateMillis ?: model.dateMillis,
        description = rules.description ?: model.description,
        currency = rules.currency ?: model.currency,
        timeOfDayMs = rules.timeOfDayMs ?: model.timeOfDayMs
    )

    /**
     * Where the rules and the model both found something and disagree: one line each. Not used to
     * decide anything. Shown in the debug insights, so you can see how often the model is right.
     */
    fun differences(rules: ParsedTransaction, model: ParsedTransaction): List<String> {
        val out = ArrayList<String>()
        val a = rules.amount
        val b = model.amount
        if (a != null && b != null && Math.abs(a - b) > 0.005) out.add("amount: rules $a, model $b")
        if (rules.dateMillis != null && model.dateMillis != null &&
            startOfDay(rules.dateMillis) != startOfDay(model.dateMillis)
        ) out.add("date: rules and model name different days")
        val rc = rules.currency?.primary
        val mc = model.currency?.primary
        if (rc != null && mc != null && rc != mc && mc !in rules.currency.candidates) out.add("currency: rules $rc, model $mc")
        if (rules.paymentMethod != null && model.paymentMethod != null && rules.paymentMethod != model.paymentMethod)
            out.add("payment: rules ${rules.paymentMethod}, model ${model.paymentMethod}")
        val rt = rules.title?.trim()?.lowercase(Locale.ROOT)
        val mt = model.title?.trim()?.lowercase(Locale.ROOT)
        if (rt != null && mt != null && rt != mt && !rt.contains(mt) && !mt.contains(rt))
            out.add("title: rules \"${rules.title}\", model \"${model.title}\"")
        return out
    }

    // ------------------------------------------------------------------ field by field

    private fun parseCurrency(raw: String?): CurrencyMention? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val code = text.uppercase(Locale.ROOT)
        // The engine writes ISO codes ("INR"); a sign or word ("₹", "rs") is read as the detector would
        if (code.length == 3 && code.all { it in 'A'..'Z' } && Currencies.isSupported(code)) return CurrencyMention(listOf(code))
        return CurrencyDetector.fromWord(text)
    }

    internal fun parseAmount(raw: String?): Double? {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        text = text.filter { it.isDigit() || it == '.' || it == ',' }
        if (text.none { it.isDigit() }) return null
        val lastDot = text.lastIndexOf('.')
        val lastComma = text.lastIndexOf(',')
        text = when {
            lastDot >= 0 && lastComma >= 0 ->
                // both: the later one is the decimal point ("1,250.50" or "1.250,50")
                if (lastDot > lastComma) text.replace(",", "") else text.replace(".", "").replace(',', '.')
            lastComma >= 0 ->
                // one comma and 1-2 digits after it is a decimal comma ("12,50"); otherwise thousands ("1,250", "12,50,000")
                if (text.count { it == ',' } == 1 && text.length - lastComma - 1 in 1..2) text.replace(',', '.') else text.replace(",", "")
            else -> text
        }
        val paise = parsePaise(text) ?: return null
        return if (paise > 0) paise / 100.0 else null
    }

    /** Local noon of that day, like the rule parser, so the date picker shows the same calendar day. */
    private fun parseDate(raw: String?, zone: ZoneId): Long? {
        val text = raw?.trim().orEmpty()
        if (text.length < 10) return null
        val day = try { LocalDate.parse(text.take(10)) } catch (e: Exception) { return null }
        if (day.year !in 2000..2100) return null
        return day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    private val timeRegex = Regex("""^\s*(\d{1,2})[:.](\d{2})(?:[:.]\d{2})?\s*([AaPp])?\.?[Mm]?\.?\s*$""")

    /** Milliseconds since midnight, or null. "5:30 PM", "17:30" and "17:30:00" all give 17:30. */
    internal fun parseTimeOfDay(raw: String?): Long? {
        val m = timeRegex.matchEntire(raw ?: return null) ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toInt()
        val meridiem = m.groupValues[3].lowercase(Locale.ROOT)
        if (minute !in 0..59) return null
        if (meridiem.isNotEmpty()) {
            if (hour !in 1..12) return null
            hour = (hour % 12) + if (meridiem == "p") 12 else 0
        }
        if (hour !in 0..23) return null
        return (hour * 60L + minute) * 60_000L
    }

    internal fun cleanTitle(raw: String?): String? {
        val t = raw?.replace(Regex("""\s+"""), " ")?.trim()?.trim('.', ',', ':', ';', '-', '|', '*', '#')?.trim().orEmpty()
        if (t.length !in 2..60) return null
        if (t.none { it.isLetter() }) return null   // "450" or "-" is not a title
        return t
    }

    /** The names the app's own payment methods use (see TransactionParser). Anything else is not passed on. */
    internal fun canonicalPayment(raw: String?): String? {
        val t = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (t.isEmpty()) return null
        return when {
            Regex("""\b(upi|gpay|google pay|phonepe|paytm|bhim|paypay)\b""").containsMatchIn(t) -> "UPI"
            Regex("""\b(card|credit|debit|visa|mastercard|amex|rupay)\b""").containsMatchIn(t) -> "CARD"
            Regex("""\bcash\b|現金""").containsMatchIn(t) -> "CASH"
            Regex("""\b(neft|imps|rtgs|sepa|iban|transfer|bank|wire)\b|振込""").containsMatchIn(t) -> "BANK TRANSFER"
            else -> null
        }
    }

    /** The account the engine read ("XX1234"), kept as a short note when the text had no reference. */
    internal fun accountNote(raw: String?): String? {
        val t = raw?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        if (t.length !in 2..40 || t.none { it.isLetterOrDigit() }) return null
        return if (Regex("""(?i)^(a/c|ac|acct|account)\b""").containsMatchIn(t)) t else "A/c $t"
    }
}
