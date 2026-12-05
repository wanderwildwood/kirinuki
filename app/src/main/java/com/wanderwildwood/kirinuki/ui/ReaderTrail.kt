package com.wanderwildwood.kirinuki.ui

import java.util.WeakHashMap
import kotlin.math.floor

/*
 * A turn back in the reader opens the page a turn forward came from (1 Dec 2026).
 *
 * A turn back used to go up one screen and settle on the first whole row there. A turn forward
 * brings the row the foot cut to the top, so a page that left room under its last row (the row
 * after did not fit) was a page whose rows began lower than one screen up: going back filled that
 * room from above and opened a row early, on a page that was never shown going forward. The shared
 * PagedColumn fixed the same thing the same way that day; this is the reader's own copy, small
 * and without row keys, since a reader's rows do not arrive above the page.
 *
 * The reader keeps the page starts it has shown going forward. A turn back opens the start before
 * this one when the list is where the last turn forward left it and a turn forward from that
 * start, as the rows stand now, would land exactly here; otherwise it is the turn back of before.
 */

/** Where a page opens: its first row's [index] and how far into that row it starts, in pixels. */
internal data class ReaderStart(val index: Int, val offset: Int)

/** One laid-out row: its index, and its top and bottom in pixels down the viewport. */
internal data class ReaderRow(val index: Int, val top: Int, val bottom: Int)

/** A page as laid out: its [rows] (the blank tail left out), the viewport's [height], and how many rows there are, [count]. */
internal data class ReaderPage(val rows: List<ReaderRow>, val height: Int, val count: Int)

/** What a turn forward does. */
internal sealed interface ReaderTurn {
    /** Bring this row to the top. */
    data class To(val index: Int) : ReaderTurn

    /** Move this many pixels, through a row taller than the screen. */
    data class By(val px: Float) : ReaderTurn

    data object None : ReaderTurn
}

/**
 * Where a turn forward from [page] lands, as it always has: the first row that did not fit, brought
 * to the top; through a row taller than the screen, [step] (the line the foot cut) or a screen.
 */
internal fun readerForward(page: ReaderPage, step: () -> Float?): ReaderTurn {
    val bottom = page.height
    val rows = page.rows
    if (rows.isEmpty()) return ReaderTurn.None
    val cut = rows.firstOrNull { it.bottom > bottom }
    return when {
        // The rows on screen fill it exactly: the next page opens on the row after them, if
        // there is one; if not, this is the last page.
        cut == null -> {
            val next = rows.last().index + 1
            if (next < page.count) ReaderTurn.To(next) else ReaderTurn.None
        }
        // One row taller than the screen: through it a page at a time, from the first line the
        // foot cut where that is known, or else a screen.
        // The same for one that starts lower down: it is drawn from where it starts (see spread
        // in ReaderColumn.kt), so the next page goes on from the line the foot cut.
        cut.top <= 0 || cut.bottom - cut.top > bottom ->
            ReaderTurn.By(step()?.takeIf { it > 0f && it < bottom } ?: bottom.toFloat())
        else -> ReaderTurn.To(cut.index)
    }
}

/**
 * Whether [page], opened at [from] on a turn back from [here], is the page a turn forward came
 * from: a turn forward from it lands on [here]. Through a row taller than the screen the step was
 * the line the foot cut, which is not known again until the page is drawn; the trail keeps how far
 * that turn went ([gap]). Without it (a trail brought back after the app was put away) it is
 * enough that [here] is further into the same row by no more than a screen.
 */
internal fun readerOpensExactly(page: ReaderPage, from: ReaderStart, here: ReaderStart, gap: Int? = null): Boolean =
    when (val t = readerForward(page) { null }) {
        is ReaderTurn.To -> here == ReaderStart(t.index, 0)
        // Known: the turn went exactly as far down as it did then, measured on this page as it is
        // now, so a row above that has since changed its height is caught. This is what lets a
        // tall row that starts lower on the page, under the rows above it, be turned back to.
        is ReaderTurn.By -> if (gap != null) {
            readerGap(page, here) == gap
        } else {
            here.index == from.index && here.offset > from.offset && here.offset - from.offset <= page.height
        }
        ReaderTurn.None -> false
    }

/** How far down [page] [here] starts: the top of its row on the page and the offset into it. */
internal fun readerGap(page: ReaderPage, here: ReaderStart): Int? =
    page.rows.firstOrNull { it.index == here.index }?.let { it.top + here.offset }

/**
 * The page starts the reader has shown going forward, one turn after another, the last being
 * where the list is now. A turn forward from anywhere else starts it again; a turn back opens the
 * start before the last and drops the last. The list's size and row count are kept with it, so a
 * page of another size or other rows drops it.
 */
internal class ReaderTrail {
    private val starts = ArrayList<ReaderStart>()
    // How far down the page before each start the turn to it went (see readerGap); null where not
    // known. Kept beside the starts, not saved with them.
    private val gaps = ArrayList<Int?>()
    private var width = 0
    private var height = 0
    private var rows = -1

    val size: Int get() = starts.size

    fun clear() {
        starts.clear()
        gaps.clear()
    }

    /**
     * The list is laid out [w] by [h] with [count] rows. Another size (rotation, the bar or the
     * read-aloud strip coming or going) or another number of rows (the full text fetched, the page
     * reloaded) has other page starts: the trail is dropped.
     */
    fun sized(w: Int, h: Int, count: Int) {
        if (w <= 0 || h <= 0) return
        if (width > 0 && (w != width || h != height || count != rows)) clear()
        width = w
        height = h
        rows = count
    }

    /** A turn forward from [from] opened [to], [gap] pixels down the page it was on. */
    fun turnedOn(from: ReaderStart, to: ReaderStart, gap: Int? = null) {
        if (from == to) return
        if (starts.lastOrNull() != from) {
            clear()
            starts.add(from)
            gaps.add(null)
        }
        starts.add(to)
        gaps.add(gap)
        while (starts.size > MOST) {
            starts.removeAt(0)
            gaps.removeAt(0)
        }
    }

    /** How far down the page a turn back opens the turn forward to [here] went, if known. */
    fun gapTo(here: ReaderStart): Int? =
        if (starts.size >= 2 && starts[starts.size - 1] == here) gaps[gaps.size - 1] else null

    /** Where a turn back from [here] opens, or null when the trail does not reach here. */
    fun back(here: ReaderStart): ReaderStart? {
        if (starts.size < 2 || starts[starts.size - 1] != here) return null
        return starts[starts.size - 2]
    }

    /** A turn back opened [at], the start before the last. At the very top there is nothing to keep. */
    fun turnedBack(at: ReaderStart) {
        if (starts.size < 2 || (at.index == 0 && at.offset == 0)) return clear()
        starts.removeAt(starts.size - 1)
        gaps.removeAt(gaps.size - 1)
        if (starts[starts.size - 1] != at) gaps[gaps.size - 1] = null
        starts[starts.size - 1] = at
    }

    /**
     * The page was moved from [from] to [to] without a turn: up to the start of the line the top cut
     * ([readerLineSettle]). The trail goes on from where it now opens.
     */
    fun moved(from: ReaderStart, to: ReaderStart) {
        if (from != to && starts.lastOrNull() == from) {
            starts[starts.size - 1] = to
            // Within one row the turn to it went that much further; across rows it is not known.
            val gap = gaps[gaps.size - 1]
            gaps[gaps.size - 1] = if (gap != null && to.index == from.index) gap + to.offset - from.offset else null
        }
    }

    /** The size, then two numbers a start, for the screen's saved state. */
    fun save(): IntArray = IntArray(3 + starts.size * 2).also { out ->
        out[0] = width
        out[1] = height
        out[2] = rows
        starts.forEachIndexed { i, s ->
            out[3 + 2 * i] = s.index
            out[4 + 2 * i] = s.offset
        }
    }

    companion object {
        /** How many starts are kept; a turn back past the oldest is worked out as before. */
        const val MOST = 128

        fun restore(saved: IntArray): ReaderTrail = ReaderTrail().also { trail ->
            if (saved.size < 3) return@also
            trail.width = saved[0]
            trail.height = saved[1]
            trail.rows = saved[2]
            for (i in 0 until minOf((saved.size - 3) / 2, MOST)) {
                trail.starts.add(ReaderStart(saved[3 + 2 * i], saved[4 + 2 * i]))
                trail.gaps.add(null)
            }
        }

        /** Which trail belongs to which reader's list, for the keys and edges to turn on. */
        private val byList = WeakHashMap<Any, ReaderTrail>()

        fun of(list: Any): ReaderTrail? = byList[list]

        fun attach(list: Any, trail: ReaderTrail) {
            byList[list] = trail
        }

        /** Only its own: a reader arriving may attach to the same list before the one leaving lets go. */
        fun detach(list: Any, trail: ReaderTrail) {
            if (byList[list] === trail) byList.remove(list)
        }
    }
}

/**
 * A turn forward, told how to read the list and move it: the page as laid out ([page]), where it
 * opens ([here]), the line the foot cut ([step]), and moving it to a row and offset ([toRow]) or by
 * pixels ([byPixels]). Written once for the list and for the tests (inline, so the moves may suspend).
 */
internal inline fun readerForwardOn(
    trail: ReaderTrail?,
    page: () -> ReaderPage,
    here: () -> ReaderStart,
    noinline step: () -> Float?,
    toRow: (index: Int, offset: Int) -> Unit,
    byPixels: (px: Float) -> Unit,
) {
    val from = here()
    val before = page()
    when (val t = readerForward(before, step)) {
        is ReaderTurn.To -> toRow(t.index, 0)
        is ReaderTurn.By -> byPixels(t.px)
        ReaderTurn.None -> return
    }
    val to = here()
    trail?.turnedOn(from, to, readerGap(before, to))
}

/**
 * A turn back: to the start before this one on the [trail] if the list still says it is right
 * ([readerOpensExactly]); otherwise the turn back of before ([readerBackAsBefore]).
 */
internal inline fun readerBackOn(
    trail: ReaderTrail?,
    page: () -> ReaderPage,
    here: () -> ReaderStart,
    toRow: (index: Int, offset: Int) -> Unit,
    byPixels: (px: Float) -> Unit,
) {
    val now = here()
    if (now.index == 0 && now.offset == 0) {
        trail?.clear()
        return
    }
    if (trail != null) {
        val back = trail.back(now)
        val gap = trail.gapTo(now)
        if (back != null) {
            toRow(back.index, back.offset)
            val opened = here()
            if (opened == back && readerOpensExactly(page(), opened, now, gap)) {
                trail.turnedBack(opened)
                return
            }
            // Not the page it was: back where the list was, and on as before.
            toRow(now.index, now.offset)
        }
        trail.clear()
    }
    readerBackAsBefore(page, here, toRow, byPixels)
}

/**
 * The turn back of before: the row before the top one comes to rest whole at the foot, with as
 * many whole rows above it as fit.
 */
internal inline fun readerBackAsBefore(
    page: () -> ReaderPage,
    here: () -> ReaderStart,
    toRow: (index: Int, offset: Int) -> Unit,
    byPixels: (px: Float) -> Unit,
) {
    val start = here()
    if (start.index == 0 && start.offset == 0) return
    val from = start.index
    byPixels(-page().height.toFloat())
    // A row cut by the top edge waits for the page before; unless it is the one row being
    // gone back to, taller than the screen, or it is cut by no more than the room left under
    // that row. A spaced list leaves its gap there, and the row still fits whole.
    val after = here()
    val cut = after.offset
    if (cut > 0 && after.index + 1 < from) {
        val laid = page()
        val before = laid.rows.firstOrNull { it.index == from - 1 }
        val room = before?.let { laid.height - it.bottom } ?: 0
        toRow(if (cut <= room) after.index else after.index + 1, 0)
    }
}

/** A line that crosses the top by less than this is taken as whole, as the fence takes the foot. */
private const val SETTLE_SLACK = 1f

/**
 * Inside a row taller than the screen, how far to move so no line is cut by the [top] edge: up to
 * the start of the line it cuts, in whole pixels and never short of it, or null when it cuts none.
 * Never down, so the line that showed partly at the top is the first one whole, and none is skipped.
 * [lines] are the reader's lines, top to bottom in pixels on the same scale as [top] (the LineFence's).
 *
 * The turn forward through such a row brings the line the foot cut flush with the top, and so opens
 * on a whole line; a turn back goes to a pixel offset in the row, which after the text size, face or
 * width changed is no longer between two lines (1 Dec 2026).
 */
internal fun readerLineSettle(lines: Sequence<ClosedFloatingPointRange<Float>>, top: Float): Float? {
    val start = lines
        .filter { it.start < top - SETTLE_SLACK && it.endInclusive > top + SETTLE_SLACK }
        .minOfOrNull { it.start } ?: return null
    return floor(start - top)
}
