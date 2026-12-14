package com.manu.txnkeeper

import java.time.Instant
import java.time.ZoneId

/*
 * Turns what Google's ML Kit Entity Extraction found (money amounts and dates/times, each with its
 * position in the text) into a ParsedTransaction, plus the positions for highlighting.
 * Pure Kotlin so it is unit-tested: see KitMapperTest. The Android part is KitReader.kt.
 */

/** A money entity: "Rs 1,250.50" gives currencyText "Rs", integerPart 1250, fractionalPart 50. */
data class KitMoney(val currencyText: String?, val integerPart: Int, val fractionalPart: Int, val start: Int, val end: Int)

/** A date or time entity. [hasDay] / [hasTime]: the text was precise enough to name a day / a clock time. */
data class KitDate(val timestampMillis: Long, val hasDay: Boolean, val hasTime: Boolean, val start: Int, val end: Int)

/** Where in the text a field was found: [label] is "amount", "date" or "time". Range is [start, end). */
data class KitSpan(val label: String, val start: Int, val end: Int)

class KitResult(val parsed: ParsedTransaction, val spans: List<KitSpan>)

object KitMapper {

    fun toParsed(money: List<KitMoney>, dates: List<KitDate>, zone: ZoneId = ZoneId.systemDefault()): KitResult {
        val spans = ArrayList<KitSpan>()

        // A bill lists many amounts; its total is the largest.
        val best = money.filter { value(it) > 0 }.maxByOrNull { value(it) }
        val currencyText = best?.currencyText?.takeIf { it.isNotBlank() } ?: money.firstNotNullOfOrNull { it.currencyText?.takeIf { t -> t.isNotBlank() } }
        if (best != null) spans.add(KitSpan("amount", best.start, best.end))

        val dayEntity = dates.firstOrNull { it.hasDay }
        val timeEntity = dates.firstOrNull { it.hasTime }
        if (dayEntity != null) spans.add(KitSpan("date", dayEntity.start, dayEntity.end))
        if (timeEntity != null) spans.add(KitSpan("time", timeEntity.start, timeEntity.end))

        val parsed = ParsedTransaction(
            amount = best?.let { value(it) },
            currency = currencyText?.let { CurrencyDetector.fromWord(it) },
            dateMillis = dayEntity?.let { noonOfDay(it.timestampMillis, zone) },
            timeOfDayMs = timeEntity?.let { timeOfDay(it.timestampMillis, zone) }
        )
        return KitResult(parsed, spans)
    }

    /** 12 + 50 -> 12.50. A fractional part longer than two digits ("125") is read as digits after the point. */
    private fun value(m: KitMoney): Double {
        if (m.integerPart < 0 || m.fractionalPart < 0) return 0.0
        val digits = m.fractionalPart.toString().length
        val fraction = if (m.fractionalPart == 0) 0.0 else m.fractionalPart / Math.pow(10.0, digits.toDouble())
        return m.integerPart + fraction
    }

    private fun noonOfDay(millis: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun timeOfDay(millis: Long, zone: ZoneId): Long {
        val t = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
        return (t.hour * 60L + t.minute) * 60_000L
    }
}
