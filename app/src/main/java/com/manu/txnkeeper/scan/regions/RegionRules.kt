package com.manu.txnkeeper

import java.util.Locale

/*
 * How receipts differ from country to country, kept apart from the general parser.
 *
 * TransactionParser keeps the logic that works everywhere (and for India / English, which it grew up
 * with). Each region then adds only what is special to it, in its own file:
 *
 *   RegionJapan.kt          合計 totals, 年月日 dates, 現金 / クレジット, yen
 *   RegionEurope.kt         German / French / Spanish / Italian total words, Barzahlung / EFECTIVO
 *   RegionIndia.kt          fuel pump slips, "Net To Pay", INR from GST / UPI hints
 *   RegionNorthAmerica.kt   Subtotal + tax + TOTAL slips, US / Canadian address lines
 *   RegionGlobal.kt         things that are wrong in any country: promo lines, tax-only totals, taglines
 *
 * To add a country: add one object implementing [RegionRules] and list it in [ReceiptRegions.all].
 * Every hook has a do-nothing default, so a region only writes the ones it needs, and a region
 * can only act on text that carries its own words, so it cannot disturb the other regions.
 */
interface RegionRules {
    val name: String

    /** The amount to pay, when the receipt labels it in a way only this region uses; null otherwise. */
    fun total(lines: List<OcrLine>): Double? = null

    /** The date, when it is written the way this region writes it. [build] makes the epoch value (null if invalid). */
    fun date(text: String, build: (day: Int, month: Int, year: Int) -> Long?): Long? = null

    /** "CASH" / "CARD" / ... from this region's words, or null. */
    fun payment(lower: String): String? = null

    /** The currency after this region's hints ([found] is what the general detector read, maybe null). */
    fun currency(text: String, found: CurrencyMention?): CurrencyMention? = found

    /** True when a line is not a shop name or title in this region (an address, a tax number...). */
    fun notATitle(line: String): Boolean = false
}

object ReceiptRegions {
    /** Order matters only for the first answer: the first region with an opinion wins. */
    val all: List<RegionRules> = listOf(JapanRules, EuropeRules, IndiaRules, NorthAmericaRules, GlobalRules)

    fun total(lines: List<OcrLine>): Double? = all.firstNotNullOfOrNull { it.total(lines) }

    fun date(text: String, build: (Int, Int, Int) -> Long?): Long? =
        all.firstNotNullOfOrNull { it.date(text, build) }

    fun payment(lower: String): String? = all.firstNotNullOfOrNull { it.payment(lower) }

    fun currency(text: String, found: CurrencyMention?): CurrencyMention? =
        all.fold(found) { acc, region -> region.currency(text, acc) }

    fun notATitle(line: String): Boolean = all.any { it.notATitle(line) }

    /** Points taken off an amount candidate on this line (promo text, tax-only totals). 0 for a normal line. */
    fun penalty(lowerLine: String): Double = GlobalRules.penalty(lowerLine)
}

/** Small tools the region files share. */
internal object RegionText {

    /** "1,280" / "1.617" / "1 280" / "38,397" (a currency with no decimals): every separator is a thousands mark. */
    fun wholeNumber(raw: String): Double? =
        raw.filter { it.isDigit() }.toDoubleOrNull()?.takeIf { it > 0 && it < 1_000_000_000 }

    /** "9,35" / "1.234,56" / "1,234.56" / "9.35": the last separator with exactly two digits after it is the decimal point. */
    fun decimal(raw: String): Double? {
        val t = raw.trim().replace(" ", "").replace(" ", "")
        val lastDot = t.lastIndexOf('.')
        val lastComma = t.lastIndexOf(',')
        val decimalAt = maxOf(lastDot, lastComma)
        val s = if (decimalAt >= 0 && t.length - decimalAt - 1 == 2) {
            t.substring(0, decimalAt).filter { it.isDigit() } + "." + t.substring(decimalAt + 1)
        } else t.filter { it.isDigit() }
        return s.toDoubleOrNull()?.takeIf { it > 0 && it < 1_000_000_000 }
    }

    /**
     * The first figure that follows a label on a line (or on the next line, when the label stands alone).
     * [labels] finds the label, [figure] must match right after it (only spaces, colons and a currency sign may sit between).
     */
    fun figureAfter(
        lines: List<OcrLine>,
        labels: Regex,
        figure: Regex,
        read: (String) -> Double?,
        skipLine: Regex? = null
    ): Double? {
        val gap = """[\s:：=.\-]*(?:[€$£¥￥]|eur|usd|inr|rs\.?|[YV](?=\d))?\s*"""
        val after = Regex("^" + gap + "(" + figure.pattern + ")")
        for ((i, line) in lines.withIndex()) {
            val text = line.text
            if (skipLine != null && skipLine.containsMatchIn(text.lowercase(Locale.ROOT))) continue
            val m = labels.find(text) ?: continue
            val rest = text.substring(m.range.last + 1)
            after.find(rest)?.let { hit -> read(hit.groupValues[1])?.let { return it } }
            if (rest.isBlank()) {
                lines.getOrNull(i + 1)?.text?.let { next ->
                    after.find(next)?.let { hit -> read(hit.groupValues[1])?.let { return it } }
                }
            }
        }
        return null
    }
}
