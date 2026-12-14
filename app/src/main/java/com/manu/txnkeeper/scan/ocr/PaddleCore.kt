package com.manu.txnkeeper

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The plain-Kotlin parts of running PaddleOCR (PP-OCRv6 small, or v5: detection + recognition): sizes, finding
 * text boxes in the detector's probability map, decoding the recogniser's output (with where each character
 * sits, so words get their own boxes), and putting the pieces back into rows.
 * No Android code here, so it is unit-tested: see PaddleCoreTest. The model runs in PaddleOcr.kt.
 */
object PaddleCore {

    /** Longest side the detector sees. 1600 read dates and addresses slightly better than 960 on 967 test receipts. */
    const val DET_MAX_SIDE = 1600

    /** What the recogniser said: the text, its average confidence, and the step each character was read at. */
    class Decoded(val text: String, val confidence: Float, val charSteps: IntArray, val steps: Int)

    /** A text box in pixels, with the detector's confidence. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int, val score: Float) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * One piece of recognised text with its box. [charSteps] says, for every character of [text], the recogniser
     * step it was read at (0 until [steps]); that is how far along the box it sits.
     */
    class Piece(
        val box: Box,
        val text: String,
        val confidence: Float,
        val charSteps: IntArray? = null,
        val steps: Int = 0
    ) {
        operator fun component1() = box
        operator fun component2() = text
        operator fun component3() = confidence
    }

    /** One word of a piece, with its left and right edge in pixels. */
    data class WordSpan(val text: String, val left: Int, val right: Int)

    /** One row of the page: pieces left to right. */
    class Row(val pieces: List<Piece>) {
        val text: String get() = pieces.joinToString("  ") { it.text }
        val height: Int get() = pieces.maxOf { it.box.height }
        val top: Int get() = pieces.minOf { it.box.top }
        val bottom: Int get() = pieces.maxOf { it.box.bottom }
        val left: Int get() = pieces.minOf { it.box.left }
    }

    /**
     * The words of a piece with their own left and right edges. The text is split at spaces; each word's edges
     * come from where its first and last character were read along the box (or from their place in the text when
     * that is unknown). A piece of one word keeps the whole box.
     */
    fun words(piece: Piece): List<WordSpan> {
        val text = piece.text
        val parts = Regex("""\S+""").findAll(text).toList()
        if (parts.isEmpty()) return emptyList()
        if (parts.size == 1) return listOf(WordSpan(parts[0].value, piece.box.left, piece.box.right))
        val width = piece.box.width.toFloat()
        val cs = piece.charSteps
        val total = if (piece.steps > 0) piece.steps else 0
        fun xAt(fraction: Float) = piece.box.left + (width * fraction.coerceIn(0f, 1f)).roundToInt()
        return parts.mapIndexed { i, m ->
            val first = m.range.first
            val last = m.range.last
            val (a, b) = if (cs != null && total > 0 && last < cs.size) {
                cs[first] / total.toFloat() to (cs[last] + 1) / total.toFloat()
            } else {
                first / max(1, text.length).toFloat() to (last + 1) / max(1, text.length).toFloat()
            }
            // The first word starts at the box edge and the last one ends at it
            val left = if (i == 0) piece.box.left else xAt(a)
            val right = if (i == parts.size - 1) piece.box.right else xAt(b)
            WordSpan(m.value, left, max(right, left + 1))
        }
    }

    /** Size the detector sees: long side at most [maxSide], both sides a multiple of 32 (what the model needs). */
    fun detSize(width: Int, height: Int, maxSide: Int = DET_MAX_SIDE): Pair<Int, Int> {
        val ratio = if (max(width, height) > maxSide) maxSide / max(width, height).toFloat() else 1f
        fun snap(v: Int) = max(32, (v * ratio / 32f).roundToInt() * 32)
        return snap(width) to snap(height)
    }

    /** Width the recogniser gets for a crop of [width] x [height] when the height is set to [targetHeight]. */
    fun recWidth(width: Int, height: Int, targetHeight: Int = 48, minWidth: Int = 16, maxWidth: Int = 1600): Int =
        ceil(targetHeight * width / max(1, height).toFloat()).toInt().coerceIn(minWidth, maxWidth)

    /**
     * Text boxes in the detector's probability map ([prob], [width] x [height], values 0..1): groups of
     * connected pixels above [thresh], grown outward again (the detector draws text a bit thinner than it is),
     * kept when their average confidence is at least [boxThresh]. Coordinates are those of the map.
     */
    fun boxes(
        prob: FloatArray, width: Int, height: Int,
        thresh: Float = 0.3f, boxThresh: Float = 0.6f, unclipRatio: Float = 1.5f, minSide: Int = 3
    ): List<Box> {
        val seen = BooleanArray(width * height)
        val queue = IntArray(width * height)
        val out = ArrayList<Box>()
        for (start in prob.indices) {
            if (seen[start] || prob[start] <= thresh) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var minX = width; var minY = height; var maxX = -1; var maxY = -1
            var sum = 0f
            while (head < tail) {
                val p = queue[head++]
                val x = p % width
                val y = p / width
                sum += prob[p]
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (x > 0) { val q = p - 1; if (!seen[q] && prob[q] > thresh) { seen[q] = true; queue[tail++] = q } }
                if (x < width - 1) { val q = p + 1; if (!seen[q] && prob[q] > thresh) { seen[q] = true; queue[tail++] = q } }
                if (y > 0) { val q = p - width; if (!seen[q] && prob[q] > thresh) { seen[q] = true; queue[tail++] = q } }
                if (y < height - 1) { val q = p + width; if (!seen[q] && prob[q] > thresh) { seen[q] = true; queue[tail++] = q } }
            }
            val w = maxX - minX + 1
            val h = maxY - minY + 1
            val score = sum / tail
            if (min(w, h) < minSide || score < boxThresh) continue
            // Grow every side by area * ratio / perimeter, as the detector's own post-processing does
            val d = (w * h * unclipRatio) / (2f * (w + h))
            out.add(
                Box(
                    max(0, (minX - d).roundToInt()), max(0, (minY - d).roundToInt()),
                    min(width, (maxX + 1 + d).roundToInt()), min(height, (maxY + 1 + d).roundToInt()), score
                )
            )
        }
        return out
    }

    /**
     * Reads the recogniser's output ([steps] x [classes] probabilities, flat): the best class per step, repeats
     * merged, blanks dropped (class 0). Class k (k >= 1) is dict[k-1]; the class after the dictionary is a space.
     * Returns the text and the average confidence of the characters kept.
     */
    fun ctcDecode(probs: FloatArray, steps: Int, classes: Int, dict: List<String>): Pair<String, Float> {
        val d = ctcDecodeFull(probs, steps, classes, dict)
        return d.text to d.confidence
    }

    /** Same as [ctcDecode], and also tells which step each character of the text was read at. */
    fun ctcDecodeFull(probs: FloatArray, steps: Int, classes: Int, dict: List<String>): Decoded {
        val sb = StringBuilder()
        val at = ArrayList<Int>()
        var confidenceSum = 0f
        var kept = 0
        var previous = -1
        for (t in 0 until steps) {
            var best = 0
            var bestValue = probs[t * classes]
            for (c in 1 until classes) {
                val v = probs[t * classes + c]
                if (v > bestValue) { bestValue = v; best = c }
            }
            if (best != 0 && best != previous) {
                val ch = when {
                    best - 1 < dict.size -> dict[best - 1]
                    best - 1 == dict.size -> " "
                    else -> ""
                }
                sb.append(ch)
                repeat(ch.length) { at.add(t) }
                confidenceSum += bestValue
                kept++
            }
            previous = best
        }
        return Decoded(sb.toString(), if (kept == 0) 0f else confidenceSum / kept, at.toIntArray(), steps)
    }

    /**
     * Puts pieces back into rows: pieces whose vertical centres are close (within half the row's height) are one
     * row, rows run top to bottom, pieces in a row left to right.
     */
    fun rows(pieces: List<Piece>): List<Row> {
        val sorted = pieces.sortedBy { (it.box.top + it.box.bottom) / 2 }
        val groups = ArrayList<MutableList<Piece>>()
        for (p in sorted) {
            val centre = (p.box.top + p.box.bottom) / 2f
            val last = groups.lastOrNull()
            if (last != null) {
                val lastCentre = last.map { (it.box.top + it.box.bottom) / 2f }.average().toFloat()
                val lastHeight = last.maxOf { it.box.height }
                if (Math.abs(centre - lastCentre) <= 0.5f * max(lastHeight, p.box.height)) {
                    last.add(p)
                    continue
                }
            }
            groups.add(mutableListOf(p))
        }
        return groups.map { g -> Row(g.sortedBy { it.box.left }) }
    }
}
