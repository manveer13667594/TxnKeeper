package com.manu.txnkeeper

/*
 * DEBUG BUILDS ONLY (for now). The "Review on image" screen: the scanned photo with every word tappable.
 * Words are marked with a label (Title, Amount, Date, Time, Payment, Note). The labels start from what the
 * parsers and ML Kit found, the user fixes them by tapping or dragging over words, and "Next" fills the form.
 *
 * This file is plain Kotlin (no Android UI) so it is unit-tested: see ReviewModelTest.
 */

/** One word of the scan: its box in the picture (pixels of the scanned image) and where it sits in [ReviewData.text]. */
data class OcrWord(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    /** Range [start, end) of this word in the text that was given to the models. */
    val start: Int,
    val end: Int,
    val line: Int
) {
    val height: Int get() = bottom - top
}

enum class ReviewLabel(val title: String) {
    TITLE("Title"), AMOUNT("Amount"), DATE("Date"), TIME("Time"), PAYMENT("Payment"), NOTE("Note")
}

/** A word as read from the recogniser, before offsets are known. */
class RawWord(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val line: Int)

object ReviewLogic {

    /** Gives every word its place in one text: words separated by a space, lines by a newline. */
    fun layout(raw: List<RawWord>): Pair<List<OcrWord>, String> {
        val sb = StringBuilder()
        val words = ArrayList<OcrWord>(raw.size)
        var lastLine = -1
        for (w in raw) {
            if (w.text.isBlank()) continue
            if (words.isNotEmpty()) sb.append(if (w.line != lastLine) '\n' else ' ')
            val start = sb.length
            sb.append(w.text)
            words.add(OcrWord(w.text, w.left, w.top, w.right, w.bottom, start, sb.length, w.line))
            lastLine = w.line
        }
        return words to sb.toString()
    }

    /** Words that overlap the range [start, end) of the text. */
    fun wordsInSpan(words: List<OcrWord>, start: Int, end: Int): List<Int> =
        words.indices.filter { words[it].end > start && words[it].start < end }

    /** The word under a point (in image pixels), allowing a little slack so small print can be hit. */
    fun wordAt(words: List<OcrWord>, x: Float, y: Float, slack: Float): Int? {
        var best: Int? = null
        var bestDistance = Float.MAX_VALUE
        for (i in words.indices) {
            val w = words[i]
            val dx = maxOf(w.left - x, 0f, x - w.right)
            val dy = maxOf(w.top - y, 0f, y - w.bottom)
            if (dx > slack || dy > slack) continue
            val d = dx * dx + dy * dy
            if (d < bestDistance) { bestDistance = d; best = i }
        }
        return best
    }

    // ------------------------------------------------------------------ starting labels

    /**
     * Labels to start with. What the normal parsers found comes first (it is found again among the words
     * by its text), then ML Kit's positions fill what is still missing.
     */
    fun initialLabels(words: List<OcrWord>, normal: ParsedTransaction, kitSpans: List<KitSpan>): Map<Int, ReviewLabel> {
        val out = LinkedHashMap<Int, ReviewLabel>()
        fun put(label: ReviewLabel, indices: List<Int>) { indices.forEach { if (it !in out) out[it] = label } }

        normal.amount?.let { wanted -> findWindow(words, 1) { t -> SmartMerge.parseAmount(t)?.let { Math.abs(it - wanted) < 0.005 } == true }?.let { put(ReviewLabel.AMOUNT, it) } }
        normal.title?.let { t -> findWindow(words, 8) { it.equals(t, ignoreCase = true) }?.let { put(ReviewLabel.TITLE, it) } }
        normal.paymentMethod?.let { m -> findWindow(words, 2) { SmartMerge.canonicalPayment(it) == m }?.let { put(ReviewLabel.PAYMENT, it) } }
        normal.dateMillis?.let { wanted ->
            findWindow(words, 4) { t -> dateOf(t)?.let { sameDay(it, wanted) } == true }?.let { put(ReviewLabel.DATE, it) }
        }
        normal.timeOfDayMs?.let { wanted -> findWindow(words, 2) { SmartMerge.parseTimeOfDay(it) == wanted }?.let { put(ReviewLabel.TIME, it) } }

        // ML Kit's own positions for what the text matching did not find
        kitSpans.forEach { s ->
            val label = when (s.label) { "amount" -> ReviewLabel.AMOUNT; "date" -> ReviewLabel.DATE; "time" -> ReviewLabel.TIME; else -> null } ?: return@forEach
            if (out.values.none { it == label }) put(label, wordsInSpan(words, s.start, s.end))
        }
        return out
    }

    /**
     * The shortest run of neighbouring words on one line (up to [maxWords]) whose text satisfies [matches].
     * Several matches: the one with the biggest print wins (the total is printed big), then the lowest on the page.
     */
    private fun findWindow(words: List<OcrWord>, maxWords: Int, matches: (String) -> Boolean): List<Int>? {
        var best: List<Int>? = null
        var bestKey = Pair(Int.MIN_VALUE, Int.MIN_VALUE)
        for (len in 1..maxWords) {
            for (i in 0..words.size - len) {
                val line = words[i].line
                if ((i until i + len).any { words[it].line != line }) continue
                val text = (i until i + len).joinToString(" ") { words[it].text }
                if (!matches(text)) continue
                val key = Pair(words.subList(i, i + len).maxOf { it.height }, words[i].top)
                if (best == null || key.first > bestKey.first || (key.first == bestKey.first && key.second > bestKey.second)) {
                    best = (i until i + len).toList()
                    bestKey = key
                }
            }
            if (best != null) return best   // shorter windows are preferred
        }
        return best
    }

    private fun dateOf(text: String): Long? = TransactionParser.parse(listOf(OcrLine(text, 20))).dateMillis

    private fun sameDay(a: Long, b: Long) = startOfDay(a) == startOfDay(b)

    // ------------------------------------------------------------------ from labels to fields

    /** The text of every label that has words, words in reading order. */
    fun fieldTexts(words: List<OcrWord>, labels: Map<Int, ReviewLabel>): Map<ReviewLabel, String> =
        ReviewLabel.values().mapNotNull { label ->
            val text = labels.filterValues { it == label }.keys.sorted().joinToString(" ") { words[it].text }
            if (text.isBlank()) null else label to text
        }.toMap()

    /**
     * What the form gets: [base] (what the parsers found) for every label the user did not touch, and the
     * words under a label for every label the user changed. A label the user emptied clears that field.
     * [problems] lists text that could not be read as that field (the field then keeps the base value).
     */
    class Applied(val parsed: ParsedTransaction, val problems: List<String>)

    fun apply(words: List<OcrWord>, labels: Map<Int, ReviewLabel>, touched: Set<ReviewLabel>, base: ParsedTransaction): Applied {
        val texts = fieldTexts(words, labels)
        val problems = ArrayList<String>()
        var p = base
        for (label in touched) {
            val text = texts[label]
            when (label) {
                ReviewLabel.TITLE -> p = p.copy(title = SmartMerge.cleanTitle(text))
                ReviewLabel.AMOUNT -> {
                    if (text == null) p = p.copy(amount = null)
                    else {
                        val v = SmartMerge.parseAmount(text)
                        if (v == null) problems.add("Amount: can't read \"$text\" as a number")
                        else p = p.copy(amount = v, currency = CurrencyDetector.detect(text) ?: p.currency)
                    }
                }
                ReviewLabel.DATE -> {
                    if (text == null) p = p.copy(dateMillis = null)
                    else {
                        val d = dateOf(text)
                        if (d == null) problems.add("Date: can't read \"$text\" as a date") else p = p.copy(dateMillis = d)
                    }
                }
                ReviewLabel.TIME -> {
                    if (text == null) p = p.copy(timeOfDayMs = null)
                    else {
                        val t = SmartMerge.parseTimeOfDay(text)
                        if (t == null) problems.add("Time: can't read \"$text\" as a time") else p = p.copy(timeOfDayMs = t)
                    }
                }
                ReviewLabel.PAYMENT -> {
                    if (text == null) p = p.copy(paymentMethod = null)
                    else {
                        val m = SmartMerge.canonicalPayment(text)
                        if (m == null) problems.add("Payment: \"$text\" is not UPI, card, cash or bank transfer") else p = p.copy(paymentMethod = m)
                    }
                }
                ReviewLabel.NOTE -> p = p.copy(description = text?.take(200))
            }
        }
        return Applied(p, problems)
    }
}
