package com.wanderwildwood.kirinuki.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The reader's turn back ([readerBackOn]) on a made-up list laid out the way the reader's is: rows
 * one under another with a gap between, the blank tail a screen tall after the last, a pixel of
 * padding after that. Text rows have lines, so a row taller than the screen turns on the line the
 * foot cut, as the line fence does; picture rows have none and turn a screen at a time.
 */
class ReaderTrailTest {
    /** A row: its height, and its line height (0 for a picture, which has no lines). */
    private data class Row(var size: Int, val line: Int)

    private class Sheet(val rows: List<Row>, val height: Int, val gap: Int) {
        var y = 0
        val trail = ReaderTrail()

        private fun startOf(i: Int): Int {
            var s = 0
            for (k in 0 until i) s += rows[k].size + gap
            return s
        }

        private val maxY: Int get() = startOf(rows.size) + 1

        fun here(): ReaderStart {
            var s = 0
            for (i in rows.indices) {
                val next = s + rows[i].size + gap
                if (next > y) return ReaderStart(i, y - s)
                s = next
            }
            return ReaderStart(rows.size, y - s)
        }

        fun page(): ReaderPage {
            val laid = ArrayList<ReaderRow>()
            var s = 0
            for (i in rows.indices) {
                val top = s - y
                val bottom = top + rows[i].size
                if (bottom + gap > 0 && top < height) laid.add(ReaderRow(i, top, bottom))
                s += rows[i].size + gap
            }
            return ReaderPage(laid, height, rows.size)
        }

        /** The line fence's step: the top of the first line the foot cuts, if any. */
        fun step(): Float? {
            var best: Float? = null
            for (r in page().rows) {
                val line = rows[r.index].line
                if (line <= 0) continue
                val k = floor((height - r.top).toDouble() / line).toInt()
                val start = r.top + k * line
                // Whole lines only: the few pixels a row may have under its last line are not one.
                val lastLineEnd = r.top + rows[r.index].size / line * line
                if (start < height && start + line > height + 1 && start < lastLineEnd) {
                    if (best == null || start < best) best = start.toFloat()
                }
            }
            return best?.takeIf { it > 0f }
        }

        fun toRow(index: Int, offset: Int) {
            y = (startOf(index) + offset).coerceIn(0, maxY)
        }

        fun by(px: Float) {
            y = (y + px.roundToInt()).coerceIn(0, maxY)
        }

        fun forward(withTrail: Boolean = true) =
            readerForwardOn(if (withTrail) trail else null, { page() }, { here() }, { step() }, { i, o -> toRow(i, o) }, { by(it) })

        fun back(trail: ReaderTrail? = this.trail) =
            readerBackOn(trail, { page() }, { here() }, { i, o -> toRow(i, o) }, { by(it) })

        /** The turn back as it was in 0.6.25 (ReaderColumn.pageBack), copied, to hold the fallback to. */
        fun backAsIn0625() {
            if (y == 0) return
            val from = here().index
            by(-height.toFloat())
            val cut = here().offset
            val first = here().index
            if (cut > 0 && first + 1 < from) {
                val before = page().rows.firstOrNull { it.index == from - 1 }
                val room = before?.let { height - it.bottom } ?: 0
                toRow(if (cut <= room) first else first + 1, 0)
            }
        }
    }

    private fun randomSheet(r: Random): Sheet {
        val rows = List(r.nextInt(10, 60)) {
            when (r.nextInt(10)) {
                0 -> Row(r.nextInt(100, 500), 0) // a picture
                1 -> {
                    val line = r.nextInt(20, 41)
                    Row(line * r.nextInt(20, 80) + r.nextInt(0, 5), line) // a paragraph taller than a page
                }
                else -> {
                    val line = r.nextInt(20, 41)
                    Row(line * r.nextInt(1, 10), line)
                }
            }
        }
        return Sheet(rows, r.nextInt(400, 801), if (r.nextBoolean()) 8 else 0)
    }

    /** Turns forward to the end, the starts shown on the way, the first included. */
    private fun Sheet.forwardToEnd(): List<ReaderStart> {
        val shown = arrayListOf(here())
        while (true) {
            forward()
            val now = here()
            if (now == shown.last()) return shown
            shown.add(now)
        }
    }

    @Test
    fun theFoundCaseNowOpensThePageItCameFrom() {
        // A short page (its next row did not fit) that left room under it for the row before.
        fun sheet() = Sheet(listOf(Row(300, 25), Row(250, 25), Row(100, 25), Row(100, 25), Row(500, 25), Row(300, 25)), 600, 8)
        val old = sheet()
        old.forward()
        old.forward()
        assertEquals(ReaderStart(4, 0), old.here())
        old.backAsIn0625()
        assertEquals("0.6.25 went back a row early", ReaderStart(1, 0), old.here())

        val now = sheet()
        now.forward()
        assertEquals(ReaderStart(2, 0), now.here())
        now.forward()
        now.back()
        assertEquals(ReaderStart(2, 0), now.here())
        now.back()
        assertEquals(ReaderStart(0, 0), now.here())
        assertEquals("dropped at the top", 0, now.trail.size)
    }

    @Test
    fun forwardThenBackReturnsTheSameStarts() {
        repeat(300) { seed ->
            val sheet = randomSheet(Random(seed))
            val shown = sheet.forwardToEnd()
            val back = arrayListOf(sheet.here())
            repeat(shown.size - 1) {
                sheet.back()
                back.add(sheet.here())
            }
            assertEquals("seed $seed", shown.reversed(), back)
        }
    }

    @Test
    fun aRandomWalkTurnsBackToWhereEachTurnForwardCameFrom() {
        repeat(200) { seed ->
            val r = Random(1000 + seed)
            val sheet = randomSheet(r)
            val came = ArrayList<ReaderStart>()
            repeat(300) { step ->
                if (r.nextInt(3) > 0 && came.size < 100) {
                    val before = sheet.here()
                    sheet.forward()
                    if (sheet.here() != before) came.add(before)
                } else {
                    val expected = came.removeLastOrNull() ?: ReaderStart(0, 0)
                    sheet.back()
                    assertEquals("seed $seed step $step", expected, sheet.here())
                }
            }
        }
    }

    @Test
    fun withNoTrailTheTurnBackIsTheOldOne() {
        repeat(300) { seed ->
            val r = Random(5000 + seed)
            val a = randomSheet(Random(seed))
            val b = randomSheet(Random(seed))
            val c = randomSheet(Random(seed))
            val y = r.nextInt(0, 40_000)
            a.by(y.toFloat())
            b.by(y.toFloat())
            c.by(y.toFloat())
            a.backAsIn0625()
            b.back(trail = null)
            c.back() // an empty trail
            assertEquals("seed $seed", a.here(), b.here())
            assertEquals("seed $seed", a.here(), c.here())
        }
    }

    @Test
    fun aJumpGetsTheOldTurnBack() {
        repeat(200) { seed ->
            // With the trail dropped, as a link to a place in the page and the voice do, and without.
            for (drop in listOf(true, false)) {
                val sheet = randomSheet(Random(seed))
                val old = randomSheet(Random(seed))
                repeat(3) { sheet.forward() }
                val was = sheet.here()
                val target = Random(seed).nextInt(sheet.rows.size)
                sheet.toRow(target, 0)
                if (sheet.here() == was || sheet.here() == ReaderStart(0, 0)) continue
                if (drop) sheet.trail.clear()
                old.toRow(target, 0)
                sheet.back()
                old.backAsIn0625()
                assertEquals("seed $seed drop $drop", old.here(), sheet.here())
                assertEquals(0, sheet.trail.size)
            }
        }
    }

    @Test
    fun afterAJumpATurnForwardStartsANewTrail() {
        val trail = ReaderTrail()
        trail.turnedOn(ReaderStart(0, 0), ReaderStart(3, 0))
        trail.turnedOn(ReaderStart(3, 0), ReaderStart(7, 0))
        trail.turnedOn(ReaderStart(20, 0), ReaderStart(24, 0))
        assertEquals(2, trail.size)
        assertEquals(ReaderStart(20, 0), trail.back(ReaderStart(24, 0)))
        assertNull(trail.back(ReaderStart(7, 0)))
    }

    @Test
    fun rowsThatChangedAreNeverTurnedBackToWrongly() {
        repeat(300) { seed ->
            val r = Random(9000 + seed)
            val sheet = randomSheet(Random(seed))
            repeat(r.nextInt(2, 6)) { sheet.forward() }
            val now = sheet.here()
            if (now.index == 0) return@repeat
            // A picture comes in taller or shorter above the page: the trail is not told.
            val changed = r.nextInt(now.index)
            sheet.rows[changed].size += r.nextInt(-40, 200)
            sheet.rows[changed].size = sheet.rows[changed].size.coerceAtLeast(10)
            sheet.toRow(now.index, now.offset)
            val at = sheet.here()
            val old = Sheet(sheet.rows.map { it.copy() }, sheet.height, sheet.gap).also { it.toRow(at.index, at.offset) }
            sheet.back()
            old.backAsIn0625()
            val landed = sheet.here()
            if (landed != old.here()) {
                // Then it is a page whose turn forward lands exactly where the list was.
                sheet.forward(withTrail = false)
                assertEquals("seed $seed", at, sheet.here())
            }
        }
    }

    @Test
    fun aNewSizeOrRowCountDropsTheTrail() {
        val trail = ReaderTrail()
        trail.sized(480, 700, 40)
        trail.turnedOn(ReaderStart(0, 0), ReaderStart(5, 0))
        trail.sized(480, 700, 40)
        assertEquals(2, trail.size)
        trail.sized(0, 0, 40) // not laid out yet: ignored
        assertEquals(2, trail.size)
        trail.sized(480, 650, 40)
        assertEquals(0, trail.size)
        trail.turnedOn(ReaderStart(0, 0), ReaderStart(5, 0))
        trail.sized(752, 650, 40)
        assertEquals(0, trail.size)
        trail.turnedOn(ReaderStart(0, 0), ReaderStart(5, 0))
        trail.sized(752, 650, 41)
        assertEquals(0, trail.size)
    }

    @Test
    fun theTopDropsTheTrail() {
        val trail = ReaderTrail()
        trail.turnedOn(ReaderStart(0, 0), ReaderStart(5, 0))
        trail.turnedBack(ReaderStart(0, 0))
        assertEquals(0, trail.size)
        // A turn back at the top is nothing, and drops what there was.
        val sheet = Sheet(listOf(Row(300, 20), Row(300, 20), Row(300, 20)), 500, 8)
        sheet.trail.turnedOn(ReaderStart(1, 0), ReaderStart(2, 0))
        sheet.back()
        assertEquals(ReaderStart(0, 0), sheet.here())
        assertEquals(0, sheet.trail.size)
    }

    @Test
    fun theTrailIsSavedAndBroughtBack() {
        val trail = ReaderTrail()
        trail.sized(480, 700, 40)
        trail.turnedOn(ReaderStart(0, 0), ReaderStart(5, 0))
        trail.turnedOn(ReaderStart(5, 0), ReaderStart(5, 640))
        val saved = trail.save()
        val back = ReaderTrail.restore(saved)
        assertArrayEquals(saved, back.save())
        assertEquals(ReaderStart(5, 0), back.back(ReaderStart(5, 640)))
        back.sized(480, 700, 40)
        assertEquals(3, back.size)
        back.sized(700, 480, 40) // turned sideways while away
        assertEquals(0, back.size)
        assertEquals(0, ReaderTrail.restore(IntArray(0)).size)
    }

    @Test
    fun theTrailKeepsAtMostItsLimit() {
        val trail = ReaderTrail()
        for (i in 0 until ReaderTrail.MOST + 20) trail.turnedOn(ReaderStart(i, 0), ReaderStart(i + 1, 0))
        assertEquals(ReaderTrail.MOST, trail.size)
        assertEquals(ReaderTrail.MOST, ReaderTrail.restore(trail.save()).size)
    }

    @Test
    fun theRegistryLetsGoOnlyOfItsOwn() {
        val list = Any()
        val leaving = ReaderTrail()
        val arriving = ReaderTrail()
        ReaderTrail.attach(list, leaving)
        ReaderTrail.attach(list, arriving)
        ReaderTrail.detach(list, leaving)
        assertTrue(ReaderTrail.of(list) === arriving)
        ReaderTrail.detach(list, arriving)
        assertNull(ReaderTrail.of(list))
    }

    // Show notes in one block: the title, then a row taller than the screen. It is drawn from
    // where it starts, so the next page goes on through it, not to its start.
    @Test
    fun tallRowUnderTheTitleIsReadOnFromTheCut() {
        val page = ReaderPage(listOf(ReaderRow(0, 0, 60), ReaderRow(1, 70, 2500)), height = 800, count = 2)
        assertEquals(ReaderTurn.By(760f), readerForward(page) { 760f })
        assertEquals(ReaderTurn.By(800f), readerForward(page) { null })
    }

    // A row that would fit on a page of its own still waits for the next page.
    @Test
    fun rowThatFitsOnAPageWaitsForIt() {
        val page = ReaderPage(listOf(ReaderRow(0, 0, 60), ReaderRow(1, 300, 900)), height = 800, count = 3)
        assertEquals(ReaderTurn.To(1), readerForward(page) { 760f })
    }
}
