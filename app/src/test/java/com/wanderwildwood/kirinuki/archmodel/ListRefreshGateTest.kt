package com.wanderwildwood.kirinuki.archmodel

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ListRefreshGateTest {
    private var now = 10_000L
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private val gate = RefreshGate(clock = { now }, schedule = { delay, run -> timers.add(now + delay to run) })

    /** Moves the clock on to [to], running every timer that falls due on the way. */
    private fun advanceTo(to: Long) {
        while (true) {
            val due = timers.filter { it.first <= to }.minByOrNull { it.first } ?: break
            timers.remove(due)
            now = due.first
            due.second()
        }
        now = to
    }

    @Test
    fun withNoSyncEveryChangeGoesAtOnce() {
        var reads = 0
        repeat(5) { gate.request("list") { reads++ } }
        assertEquals(5, reads)
        assertTrue(timers.isEmpty())
    }

    @Test
    fun duringASyncChangesGoAtMostOnceASecondAndNoneIsLost() {
        var reads = 0
        gate.syncStarted()
        gate.request("list") { reads++ } // the first goes at once
        assertEquals(1, reads)
        // A burst within the second: held, then one read a second after the first.
        for (t in 1..9) {
            advanceTo(10_000L + t * 100)
            gate.request("list") { reads++ }
        }
        assertEquals(1, reads)
        advanceTo(11_000L)
        assertEquals(2, reads)
        // Twenty seconds of a write every 50 ms: about one read a second.
        for (t in 1..400) {
            advanceTo(11_000L + t * 50)
            gate.request("list") { reads++ }
        }
        assertTrue(reads in 20..23, "reads: $reads")
        // The sync ends with a change still held: it goes at once.
        gate.request("list") { reads++ }
        val before = reads
        gate.syncEnded()
        assertEquals(before + 1, reads)
        // And after the sync, every change goes at once again.
        gate.request("list") { reads++ }
        assertEquals(before + 2, reads)
    }

    @Test
    fun eachListIsReadAgainOnItsOwn() {
        val read = mutableListOf<String>()
        gate.syncStarted()
        gate.request("feeds") { read.add("feeds") }
        advanceTo(10_200L)
        gate.request("articles") { read.add("articles") }
        gate.request("feeds") { read.add("feeds") }
        gate.request("articles") { read.add("articles") }
        advanceTo(11_000L)
        assertEquals(listOf("feeds", "articles", "feeds"), read)
    }

    @Test
    fun whatTheReaderDoesShowsAtOnceDuringASync() {
        var reads = 0
        gate.syncStarted()
        gate.request("list") { reads++ }
        advanceTo(10_100L)
        gate.request("list") { reads++ } // a sync write: held
        assertEquals(1, reads)
        // Marking an article read: what is held goes now, and the mark's own change too.
        gate.userActed()
        assertEquals(2, reads)
        advanceTo(10_150L)
        gate.request("list") { reads++ }
        assertEquals(3, reads)
        // Two seconds on: the next change goes (a second has passed), the one after is held again.
        advanceTo(12_200L)
        gate.request("list") { reads++ }
        advanceTo(12_300L)
        gate.request("list") { reads++ }
        assertEquals(4, reads)
        gate.syncEnded()
        assertEquals(5, reads)
    }

    /** A paging source over [rows], as Room's: invalid once told, after which its loads say so. */
    private class Rows(
        private val rows: List<String>,
    ) : PagingSource<Int, String>() {
        override fun getRefreshKey(state: PagingState<Int, String>): Int? = null

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, String> {
            if (invalid) return LoadResult.Invalid()
            val from = params.key ?: 0
            val page = rows.drop(from).take(params.loadSize)
            return LoadResult.Page(page, prevKey = null, nextKey = if (from + page.size < rows.size) from + page.size else null)
        }
    }

    @Test
    fun aHeldChangeStillLetsTheListScrollOnWithTheNewRows() =
        runTest {
            var rows = listOf("a", "b", "c", "d")
            val made = mutableListOf<Rows>()
            gate.syncStarted()
            gate.request("warm") {} // the second's first change has gone
            val source = GatedPagingSource(gate) { Rows(rows).also { made.add(it) } }

            rows = listOf("a", "b", "c", "d", "e")
            made.last().invalidate() // Room saw a write: held back
            assertFalse(source.invalid)

            val page = source.load(PagingSource.LoadParams.Append(key = 2, loadSize = 10, placeholdersEnabled = false))
            assertIs<PagingSource.LoadResult.Page<Int, String>>(page)
            assertEquals(listOf("c", "d", "e"), page.data)
            assertEquals(2, made.size)

            advanceTo(11_000L)
            assertTrue(source.invalid) // the whole list is read again a second on
            assertTrue(made.all { it.invalid })
        }

    @Test
    fun withNoSyncTheListIsReadAgainAtOnce() {
        val made = mutableListOf<Rows>()
        val source = GatedPagingSource(gate) { Rows(listOf("a")).also { made.add(it) } }
        made.last().invalidate()
        assertTrue(source.invalid)
    }
}
