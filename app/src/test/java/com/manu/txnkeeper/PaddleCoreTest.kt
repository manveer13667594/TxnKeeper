package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleCoreTest {

    @Test fun detectorSizeIsAMultipleOf32AndNotTooBig() {
        val (w, h) = PaddleCore.detSize(3000, 4000)
        assertTrue(w % 32 == 0 && h % 32 == 0)
        assertTrue(maxOf(w, h) <= PaddleCore.DET_MAX_SIDE + 32)
        assertEquals(64 to 32, PaddleCore.detSize(50, 20))
    }

    @Test fun recogniserWidthKeepsTheShape() {
        assertEquals(480, PaddleCore.recWidth(200, 20))   // 200/20 * 48
        assertEquals(16, PaddleCore.recWidth(1, 100))
        assertEquals(1600, PaddleCore.recWidth(100000, 10))
    }

    @Test fun boxesAreFoundGrownAndFiltered() {
        val w = 40
        val h = 20
        val map = FloatArray(w * h)
        for (y in 5..10) for (x in 5..30) map[y * w + x] = 0.9f      // a strong text area
        for (y in 15..17) for (x in 2..4) map[y * w + x] = 0.35f     // weak: below the box threshold
        val boxes = PaddleCore.boxes(map, w, h)
        assertEquals(1, boxes.size)
        val b = boxes[0]
        assertTrue(b.left < 5 && b.right > 31 && b.top < 5 && b.bottom > 11)   // grown outward
        assertTrue(b.left >= 0 && b.right <= w && b.top >= 0 && b.bottom <= h)
    }

    @Test fun ctcMergesRepeatsDropsBlanksAndReadsSpaces() {
        val dict = listOf("A", "B")          // classes: 0 blank, 1 A, 2 B, 3 space
        fun step(c: Int) = FloatArray(4).also { it[c] = 0.9f }
        val seq = listOf(step(1), step(1), step(0), step(1), step(3), step(2), step(2))
        val flat = seq.flatMap { it.toList() }.toFloatArray()
        val (text, confidence) = PaddleCore.ctcDecode(flat, seq.size, 4, dict)
        assertEquals("AA B", text)
        assertEquals(0.9, confidence.toDouble(), 0.001)
    }

    @Test fun rowsGroupByHeightAndSortLeftToRight() {
        fun piece(t: String, l: Int, top: Int) = PaddleCore.Piece(PaddleCore.Box(l, top, l + 50, top + 20, 0.9f), t, 0.9f)
        val rows = PaddleCore.rows(listOf(piece("450.00", 200, 102), piece("Total", 10, 100), piece("Cafe", 10, 10)))
        assertEquals(listOf("Cafe", "Total  450.00"), rows.map { it.text })
    }

    @Test fun decodingTellsWhereEachCharacterWasRead() {
        val dict = listOf("A", "B")
        fun step(c: Int) = FloatArray(4).also { it[c] = 0.9f }
        val seq = listOf(step(0), step(1), step(1), step(3), step(2), step(0))
        val flat = seq.flatMap { it.toList() }.toFloatArray()
        val d = PaddleCore.ctcDecodeFull(flat, seq.size, 4, dict)
        assertEquals("A B", d.text)
        assertEquals(listOf(1, 3, 4), d.charSteps.toList())
        assertEquals(6, d.steps)
    }

    @Test fun wordsGetTheirOwnBoxesFromWhereTheyWereRead() {
        // "Total 450.00" over a box 0..120 wide: "Total" is read in the first steps, "450.00" in the last ones
        val text = "Total 450.00"
        val steps = IntArray(text.length) { i -> if (i < 5) i else i + 10 }   // a gap in the middle
        val piece = PaddleCore.Piece(PaddleCore.Box(0, 0, 120, 20, 0.9f), text, 0.9f, steps, 40)
        val words = PaddleCore.words(piece)
        assertEquals(listOf("Total", "450.00"), words.map { it.text })
        assertEquals(0, words[0].left)
        assertEquals(120, words[1].right)
        assertTrue(words[0].right <= words[1].left + 1)
        assertTrue(words[0].right in 10..40)
    }

    @Test fun aSingleWordKeepsTheWholeBoxAndUnknownStepsUseTheTextPlace() {
        val one = PaddleCore.Piece(PaddleCore.Box(10, 0, 90, 20, 0.9f), "148.50", 0.9f)
        assertEquals(listOf(PaddleCore.WordSpan("148.50", 10, 90)), PaddleCore.words(one))
        val two = PaddleCore.Piece(PaddleCore.Box(0, 0, 100, 20, 0.9f), "AB CD", 0.9f)
        val w = PaddleCore.words(two)
        assertEquals(2, w.size)
        assertTrue(w[0].right in 30..70)
    }

    @Test fun rowsKnowTheirTopBottomAndLeft() {
        fun piece(t: String, l: Int, top: Int) = PaddleCore.Piece(PaddleCore.Box(l, top, l + 50, top + 20, 0.9f), t, 0.9f)
        val row = PaddleCore.rows(listOf(piece("b", 80, 102), piece("a", 10, 100))).single()
        assertEquals(10, row.left)
        assertEquals(100, row.top)
        assertEquals(122, row.bottom)
    }
}
