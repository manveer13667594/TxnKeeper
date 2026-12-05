package com.manu.txnkeeper.ads

/** Where the ads go in the transaction list. No Android code, so it can be tested on a plain JVM. */
object InlineAdRules {
    /** At least this many transactions come between two list ads (and before the first one). */
    const val MIN_ROWS_BETWEEN = 10

    /** The narrowest screen (in dp) that has room for the banner inside the list's side margins. */
    const val MIN_SCREEN_WIDTH_DP = 360

    /**
     * A day is never split: an ad can only follow a whole day, the first one at which at least
     * [minRows] transactions have gone by since the previous ad. So the gap is often more than that.
     *
     * The last day in [dayCounts] never gets an ad: nothing follows it yet, and when only part of
     * the list is loaded that day may not be complete.
     *
     * Adding days at the end never moves the ads before them.
     *
     * @param dayCounts how many transactions each day holds, in list order
     * @return day index -> which ad follows that day (0, 1, 2 ...)
     */
    fun positions(dayCounts: List<Int>, minRows: Int = MIN_ROWS_BETWEEN): Map<Int, Int> {
        val out = LinkedHashMap<Int, Int>()
        var rows = 0
        for (day in 0 until dayCounts.size - 1) {
            rows += dayCounts[day]
            if (rows >= minRows) {
                out[day] = out.size
                rows = 0
            }
        }
        return out
    }
}
