package com.manu.txnkeeper

/** The numbers and wording behind the Profile page. Plain Kotlin, so it can be tested without a phone. */
object ProfileStats {

    private const val DAY_MS = 86_400_000L

    /** [current] days in a row (ending today or yesterday), the [best] run ever, and the days with an entry in the last 7. */
    data class Streak(val current: Int, val best: Int, val activeLast7: Int, val doneToday: Boolean = false)

    /**
     * [days] are the days the app was used, each as a day number (days since 1 Jan 1970 in the
     * phone's time zone). [today] is today's number. A run that ended yesterday still counts as current, so
     * today is not "broken" until the day is over. Days after [today] (entries dated in the future) are ignored.
     */
    fun streak(days: Collection<Long>, today: Long): Streak {
        val set = days.filter { it <= today }.toSet()
        if (set.isEmpty()) return Streak(0, 0, 0)

        var day = when {
            today in set -> today
            today - 1 in set -> today - 1
            else -> Long.MIN_VALUE
        }
        var current = 0
        while (day != Long.MIN_VALUE && day in set) {
            current++
            day--
        }

        var best = 0
        var run = 0
        var previous = Long.MIN_VALUE
        for (d in set.sorted()) {
            run = if (previous != Long.MIN_VALUE && d == previous + 1) run + 1 else 1
            if (run > best) best = run
            previous = d
        }

        return Streak(current, best, set.count { it > today - 7 }, doneToday = today in set)
    }

    /** The day number of [timeMillis] in a time zone [offsetSeconds] from UTC. */
    fun dayNumber(timeMillis: Long, offsetSeconds: Int): Long =
        Math.floorDiv(timeMillis / 1000 + offsetSeconds, 86_400L)

    /** "today", "yesterday", "5 days ago", "3 months ago", "2 years ago". */
    fun ago(now: Long, then: Long): String {
        val days = ((now - then) / DAY_MS).toInt().coerceAtLeast(0)
        return when {
            days == 0 -> "today"
            days == 1 -> "yesterday"
            days < 60 -> "$days days ago"
            days < 730 -> "${days / 30} months ago"
            else -> "${days / 365} years ago"
        }
    }

    /** "23 h 10 min left", "45 min left", "Less than a minute left". */
    fun timeLeft(millis: Long): String {
        val minutes = (millis / 60_000L).coerceAtLeast(0)
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 -> "$h h $m min left"
            m > 0 -> "$m min left"
            else -> "Less than a minute left"
        }
    }

    /** "1 day", "5 days". */
    fun days(count: Int): String = if (count == 1) "1 day" else "$count days"
}
