package com.manu.txnkeeper

import java.util.Locale

/*
 * Reads one field (amount, time, title, payment method) from a short piece of text, for the
 * "Review on image" screen. Pure Kotlin (no Android code), so it is unit-tested: see FieldTextTest.
 */
object FieldText {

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
}
