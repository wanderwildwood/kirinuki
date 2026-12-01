package com.wanderwildwood.kirinuki.model

import com.wanderwildwood.kirinuki.archmodel.FailKind
import com.wanderwildwood.kirinuki.archmodel.SyncFailure
import com.wanderwildwood.kirinuki.archmodel.SyncOutcome
import com.wanderwildwood.kirinuki.archmodel.mergedOutcome
import com.wanderwildwood.kirinuki.ui.Pulled
import com.wanderwildwood.kirinuki.ui.pulledAfter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class OutcomeToShowTest {
    private val alpha = SyncFailure("Alpha Notes", FailKind.NOT_A_FEED, feedId = 1L)
    private val beta = SyncFailure("Beta Walks", FailKind.SERVER_ANSWERED, 404, feedId = 2L)

    private val firstPass =
        SyncOutcome(
            tried = 10,
            failed = 2,
            failedTitles = listOf(alpha.title, beta.title),
            failures = listOf(alpha, beta),
            at = 5_000L,
        )

    @Test
    fun aFollowUpThatFetchedANewFeedStillNamesWhatFailedBefore() {
        val followUp = SyncOutcome(tried = 1, failed = 0, at = 12_000L)
        val shown = outcomeToShow(followUp, firstPass, follows = 1_000L, triedIds = setOf(11L), followUp = true)!!
        assertEquals(11, shown.tried)
        assertEquals(2, shown.failed)
        assertEquals(12_000L, shown.at)
        assertEquals(Pulled.SomeFailed(listOf(alpha.title, beta.title), listOf(alpha, beta)), pulledAfter(shown))
    }

    @Test
    fun aFeedGotInTheFollowUpIsNoLongerNamed() {
        val followUp = SyncOutcome(tried = 1, failed = 0, at = 12_000L)
        val shown = mergedOutcome(firstPass, followUp, laterTried = setOf(2L))
        assertEquals(10, shown.tried)
        assertEquals(1, shown.failed)
        assertEquals(listOf(alpha.title), shown.failedTitles)
        assertEquals(Pulled.OneFailed(alpha), pulledAfter(shown))
    }

    @Test
    fun aFeedThatFailsAgainInTheFollowUpIsNamedOnce() {
        val again = beta.copy(kind = FailKind.TIMED_OUT, code = 0)
        val followUp =
            SyncOutcome(tried = 1, failed = 1, failedTitles = listOf(beta.title), failures = listOf(again), at = 12_000L)
        val shown = mergedOutcome(firstPass, followUp, laterTried = setOf(2L))
        assertEquals(10, shown.tried)
        assertEquals(2, shown.failed)
        assertEquals(listOf(alpha, again), shown.failures)
        assertEquals(listOf(alpha.title, beta.title), shown.failedTitles)
    }

    @Test
    fun aFollowUpOfAStoppedPassCountsOnlyWhatThatOneReached() {
        val stopped = SyncOutcome(tried = 30, failed = 0, ok = false, done = 4, interrupted = true, at = 5_000L)
        val rest = SyncOutcome(tried = 26, failed = 0, at = 9_000L)
        val shown = mergedOutcome(stopped, rest, laterTried = emptySet())
        assertEquals(30, shown.tried)
        assertEquals(30, shown.done)
        assertEquals(Pulled.UpToDate, pulledAfter(shown))
    }

    @Test
    fun anOutcomeFromBeforeThePassFollowedIsNotAddedTo() {
        val old = firstPass
        val own = SyncOutcome(tried = 3, failed = 0, at = 20_000L)
        // The pass followed began at 6000, after the old outcome: that one was another ask.
        assertSame(own, outcomeToShow(own, old, follows = 6_000L, triedIds = setOf(5L), followUp = true))
        // Not a follow-up at all: its own outcome.
        assertSame(own, outcomeToShow(own, old, follows = 0L, triedIds = setOf(5L), followUp = false))
    }

    @Test
    fun aSyncWithNothingDueLeavesTheLastFailuresStanding() {
        val nothing = SyncOutcome(tried = 0, failed = 0, at = 30_000L)
        val shown = outcomeToShow(nothing, firstPass, follows = 0L, triedIds = emptySet(), followUp = false)!!
        assertEquals(2, shown.failed)
        assertEquals(30_000L, shown.at)
        // After a clean sync, nothing due is up to date.
        val clean = SyncOutcome(tried = 10, failed = 0, at = 5_000L)
        assertSame(nothing, outcomeToShow(nothing, clean, follows = 0L, triedIds = emptySet(), followUp = false))
        // A follow-up with nothing to fetch and nothing to add to says nothing.
        assertNull(outcomeToShow(nothing, null, follows = 1_000L, triedIds = emptySet(), followUp = true))
    }
}
