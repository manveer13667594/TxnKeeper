package com.manu.txnkeeper

/**
 * Reads the time of day printed on a receipt ("10:26 AM", "06.29 PM", "9:17P", "Time: 19:15",
 * "16:35h", "20時36分"). Same for every country, so it lives here and not in a region file.
 *
 * Returns milliseconds since midnight, the same form as ParsedTransaction.timeOfDayMs.
 * Pure Kotlin, tested by ReceiptTimeTest.
 */
object ReceiptTime {

    // 10:26 AM / 06.29 PM / 9:17P / 5:42 pm  (a dot is only trusted when AM or PM follows it)
    private val twelveHour = Regex(
        """(?<![\d:.])(\d{1,2})[:.]([0-5]\d)(?:[:.][0-5]\d)?\s*([AaPp])\.?\s?[Mm]?(?!\w)"""
    )

    // 19:15 / 08:32:00 / 16:35h
    private val twentyFourHour = Regex(
        """(?<![\d.,/$])(?<!\d:)([01]?\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?(?![\d:])"""
    )

    // 20時36分
    private val japanese = Regex("""(\d{1,2})\s*時\s*(\d{1,2})\s*分""")

    private fun ms(hour: Int, minute: Int): Long = (hour * 60L + minute) * 60_000L

    fun find(text: String): Long? {
        twelveHour.findAll(text).forEach { m ->
            val h = m.groupValues[1].toInt()
            if (h !in 1..12) return@forEach
            val pm = m.groupValues[3].equals("p", ignoreCase = true)
            val hour = (h % 12) + if (pm) 12 else 0
            return ms(hour, m.groupValues[2].toInt())
        }
        japanese.find(text)?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            if (h in 0..23 && min in 0..59) return ms(h, min)
        }
        twentyFourHour.find(text)?.let { m ->
            return ms(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        return null
    }
}
