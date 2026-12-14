package com.manu.txnkeeper

import java.util.Locale

/** Plain rules of the "saved" screen, so tests can check them. */
object SavedRules {
    /** With more entries than this, only the "3 of 12" text shows the place (no dots). */
    const val MAX_DOTS = 8

    private const val ITEM_NAMES = 3

    /** The line under the swipeable cards. [page] starts at 0. */
    fun pageLabel(page: Int, total: Int): String =
        "${page + 1} of $total" + if (page + 1 < total) " · swipe for next" else ""

    /** The label and value lines of one entry. Empty values are left out. */
    fun rows(
        income: Boolean,
        account: String,
        payment: String,
        date: String,
        tags: List<String>,
        items: List<String>
    ): List<Pair<String, String>> = listOf(
        "Type" to if (income) "Income" else "Expense",
        "Account" to account,
        "Payment" to payment,
        "Date" to date,
        "Tags" to tags.joinToString(", "),
        (if (items.size == 1) "1 item" else "${items.size} items") to shortList(items)
    ).filter { it.second.isNotBlank() }

    /** "Milk, Bread, Eggs +2 more" */
    fun shortList(names: List<String>, shown: Int = ITEM_NAMES): String {
        val clean = names.map { it.trim() }.filter { it.isNotEmpty() }
        val start = clean.take(shown).joinToString(", ")
        return if (clean.size > shown) "$start +${clean.size - shown} more" else start
    }
}

/**
 * Puts the app's colours into the tick animation (res/raw/txn_saved.json). The file has four marker
 * colours where the real ones go.
 */
object SavedAnimationColors {
    const val DISC = "[0.0111,0.0222,0.0333,1]"
    const val CHECK = "[0.0444,0.0555,0.0666,1]"
    const val CONFETTI = "[0.0777,0.0888,0.0999,1]"
    const val CONFETTI_SOFT = "[0.1111,0.1222,0.1333,1]"

    /** Colours are ordinary ARGB numbers. */
    fun apply(json: String, disc: Int, check: Int, confetti: Int, confettiSoft: Int): String =
        json.replace(DISC, lottieColor(disc))
            .replace(CHECK, lottieColor(check))
            .replace(CONFETTI, lottieColor(confetti))
            .replace(CONFETTI_SOFT, lottieColor(confettiSoft))

    /** Lottie writes colours as four numbers from 0 to 1. Locale.US keeps the decimal point a point. */
    fun lottieColor(argb: Int): String {
        fun part(shift: Int) = String.format(Locale.US, "%.4f", ((argb shr shift) and 0xFF) / 255.0)
        return "[${part(16)},${part(8)},${part(0)},1]"
    }
}
