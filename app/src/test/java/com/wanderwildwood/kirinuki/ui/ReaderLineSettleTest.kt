package com.wanderwildwood.kirinuki.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLineSettleTest {
    /** [count] lines of [height] pixels, the first starting at [from]. */
    private fun lines(from: Float, height: Float, count: Int) =
        (0 until count).map { from + it * height..from + (it + 1) * height }.asSequence()

    @Test
    fun aLineCutByTheTopMovesUpToItsStart() {
        // Lines of 52.5 px from -1000: line 20 runs 50.0 to 102.5, and the top at 100 cuts it.
        val px = readerLineSettle(lines(-1000f, 52.5f, 60), 100f)
        assertEquals(-50f, px!!, 0f)
    }

    @Test
    fun theStepRoundsUpwardSoTheLineIsNeverLeftCut() {
        // The cut line starts at 63.4: a move of -36.6 rounds to -37, never to -36.
        val px = readerLineSettle(sequenceOf(10.9f..63.4f, 63.4f..115.9f), 100f)!!
        assertEquals(-37f, px, 0f)
        assertTrue(63.4f - px >= 100f)
        // After the move the line that was cut starts at the top or just under it, and the line
        // above ends within the slack: nothing more to settle.
        assertNull(readerLineSettle(sequenceOf(10.9f - px..63.4f - px, 63.4f - px..115.9f - px), 100f))
    }

    @Test
    fun aTopBetweenLinesOrOnALineStartIsLeftAlone() {
        assertNull(readerLineSettle(lines(-1000f, 50f, 60), 100f)) // -1000 + 22 * 50 = 100
        assertNull(readerLineSettle(lines(-999.5f, 50f, 60), 100f)) // within a pixel
        // A gap between paragraphs across the top.
        assertNull(readerLineSettle(sequenceOf(0f..90f, 110f..160f), 100f))
        assertNull(readerLineSettle(emptySequence(), 100f))
    }

    @Test
    fun itNeverMovesDown() {
        for (k in 0 until 500) {
            val height = 30f + (k % 37)
            val from = -2000f + k * 7.3f
            val px = readerLineSettle(lines(from, height, 200), 100f) ?: continue
            assertTrue(px < 0f)
            // The line that showed partly at the top now shows whole, from its first pixel.
            val cut = lines(from, height, 200).first { it.start < 100f && it.endInclusive > 100f }
            assertTrue(cut.start - px >= 99.999f && cut.start - px < 101f)
        }
    }

    @Test
    fun aTrailMovedWithThePageGoesOnFromWhereItOpens() {
        val trail = ReaderTrail()
        val a = ReaderStart(3, 0)
        val b = ReaderStart(3, 1700)
        val c = ReaderStart(3, 1680)
        trail.turnedOn(a, b)
        trail.moved(b, c)
        assertEquals(a, trail.back(c))
        assertNull(trail.back(b))
        // Not the last start: left as it was.
        trail.moved(b, ReaderStart(3, 1600))
        assertEquals(a, trail.back(c))
    }
}
