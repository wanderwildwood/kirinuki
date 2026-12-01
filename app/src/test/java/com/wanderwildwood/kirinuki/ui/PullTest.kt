package com.wanderwildwood.kirinuki.ui

import com.wanderwildwood.kirinuki.archmodel.FailKind
import com.wanderwildwood.kirinuki.archmodel.SyncFailure
import com.wanderwildwood.kirinuki.archmodel.SyncOutcome
import com.wanderwildwood.kirinuki.archmodel.SyncProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PullTest {
    @Test
    fun nothingFromTheSyncMeansItNeverStarted() {
        assertEquals(Pulled.NotStarted, pulledAfter(null))
    }

    @Test
    fun aCleanSyncIsUpToDate() {
        assertEquals(Pulled.UpToDate, pulledAfter(SyncOutcome(tried = 12, failed = 0)))
        assertEquals(Pulled.UpToDate, pulledAfter(SyncOutcome(tried = 0, failed = 0)))
    }

    @Test
    fun everyFeedFailingForItsOwnReasonIsNamedNotBlamedOnTheConnection() {
        val why = listOf(
            SyncFailure("Good Show", FailKind.SERVER_ANSWERED, 404),
            SyncFailure("More Show", FailKind.NOT_A_FEED),
        )
        val pulled = pulledAfter(SyncOutcome(tried = 2, failed = 2, failedTitles = why.map { it.title }, failures = why))
        assertEquals(Pulled.SomeFailed(why.map { it.title }, why), pulled)
        val offline = listOf(SyncFailure("Good Show", FailKind.NO_CONNECTION), SyncFailure("More Show", FailKind.NO_CONNECTION))
        assertEquals(Pulled.Unreachable, pulledAfter(SyncOutcome(tried = 2, failed = 2, failedTitles = offline.map { it.title }, failures = offline)))
    }

    @Test
    fun everyFeedFailingIsUnreachable() {
        assertEquals(Pulled.Unreachable, pulledAfter(SyncOutcome(tried = 3, failed = 3)))
        assertEquals(Pulled.Unreachable, pulledAfter(SyncOutcome(tried = 3, failed = 0, ok = false)))
    }

    @Test
    fun someFailingIsSaidSo() {
        assertEquals(Pulled.SomeFailed(emptyList()), pulledAfter(SyncOutcome(tried = 5, failed = 2)))
        assertEquals(
            Pulled.SomeFailed(listOf("Alpha", "Beta")),
            pulledAfter(SyncOutcome(tried = 5, failed = 2, failedTitles = listOf("Alpha", "Beta"))),
        )
    }

    @Test
    fun oneFeedFailingSaysWhy() {
        val failure = SyncFailure("Alpha", FailKind.NO_CONNECTION)
        assertEquals(
            Pulled.OneFailed(failure),
            pulledAfter(SyncOutcome(tried = 1, failed = 1, failedTitles = listOf("Alpha"), failures = listOf(failure))),
        )
        assertEquals(
            Pulled.OneFailed(SyncFailure("Beta", FailKind.SERVER_ANSWERED, 404)),
            pulledAfter(
                SyncOutcome(
                    tried = 4,
                    failed = 1,
                    failedTitles = listOf("Beta"),
                    failures = listOf(SyncFailure("Beta", FailKind.SERVER_ANSWERED, 404)),
                ),
            ),
        )
    }

    @Test
    fun aSyncStoppedPartWayIsInterruptedNotUnreachable() {
        // Stopped after 4 of 30: not ok, nothing failed, and the 26 not reached are not failures.
        assertEquals(
            Pulled.Interrupted(done = 4, tried = 30),
            pulledAfter(SyncOutcome(tried = 30, failed = 0, ok = false, done = 4, interrupted = true)),
        )
        // Even when the feeds it did reach all failed, it says it was stopped.
        assertEquals(
            Pulled.Interrupted(done = 2, tried = 30),
            pulledAfter(SyncOutcome(tried = 30, failed = 2, ok = false, done = 2, interrupted = true)),
        )
    }

    @Test
    fun aSyncThatRanThroughHasDoneEveryFeed() {
        assertEquals(12, SyncOutcome(tried = 12, failed = 1).done)
    }

    @Test
    fun aLongSyncShowsItsCountSparinglyAndNeverGivesUp() = runTest {
        val outcome = MutableStateFlow<SyncOutcome?>(null)
        val running = MutableStateFlow(false)
        val progress = MutableStateFlow<SyncProgress?>(null)
        val state = PullState(backgroundScope, { running.value = true }, outcome, running, progress)

        state.pull()
        runCurrent()
        assertEquals(Pulled.Syncing(), state.pulled)

        progress.value = SyncProgress(1, 30)
        runCurrent()
        assertEquals(Pulled.Syncing(1, 30), state.pulled)

        // Within two seconds of the last change the line stays as it is: one redraw, not one per feed.
        progress.value = SyncProgress(2, 30)
        runCurrent()
        assertEquals(Pulled.Syncing(1, 30), state.pulled)
        progress.value = SyncProgress(5, 30)
        advanceTimeBy(PULL_PROGRESS_EVERY_MS)
        runCurrent()
        assertEquals(Pulled.Syncing(5, 30), state.pulled)

        // Ten minutes on it is still syncing, and still says so.
        advanceTimeBy(600_000L)
        runCurrent()
        assertEquals(Pulled.Syncing(5, 30), state.pulled)

        outcome.value = SyncOutcome(tried = 30, failed = 0)
        runCurrent()
        assertEquals(Pulled.UpToDate, state.pulled)
    }

    @Test
    fun aSyncHeldBackSaysSoAndStillReportsWhenItEnds() = runTest {
        val outcome = MutableStateFlow<SyncOutcome?>(null)
        val running = MutableStateFlow(false)
        val progress = MutableStateFlow<SyncProgress?>(null)
        val state = PullState(backgroundScope, {}, outcome, running, progress)

        state.pull()
        advanceTimeBy(PULL_START_MS + 1)
        runCurrent()
        assertEquals(Pulled.NotStarted, state.pulled)

        running.value = true
        progress.value = SyncProgress(0, 4)
        runCurrent()
        assertEquals(Pulled.Syncing(0, 4), state.pulled)

        outcome.value = SyncOutcome(tried = 4, failed = 0, ok = false, done = 1, interrupted = true)
        runCurrent()
        assertEquals(Pulled.Interrupted(1, 4), state.pulled)
    }

    @Test
    fun aSyncNobodyPulledForCountsAndSaysHowItEnded() = runTest {
        val outcome = MutableStateFlow<SyncOutcome?>(null)
        val running = MutableStateFlow(false)
        val progress = MutableStateFlow<SyncProgress?>(null)
        val state = PullState(backgroundScope, {}, outcome, running, progress)

        // An import starts a sync: the line counts it without anybody pulling.
        running.value = true
        progress.value = SyncProgress(0, 12)
        state.syncBegan()
        runCurrent()
        assertEquals(Pulled.Syncing(0, 12), state.pulled)

        progress.value = SyncProgress(7, 12)
        advanceTimeBy(PULL_PROGRESS_EVERY_MS)
        runCurrent()
        assertEquals(Pulled.Syncing(7, 12), state.pulled)

        val failure = SyncFailure("Alpha Notes", FailKind.NOT_A_FEED)
        outcome.value = SyncOutcome(tried = 12, failed = 1, failedTitles = listOf(failure.title), failures = listOf(failure))
        progress.value = null
        running.value = false
        runCurrent()
        assertEquals(Pulled.OneFailed(failure), state.pulled)

        // A follow-up that finds nothing left to fetch, and leaves nothing: the line goes back to what it said.
        running.value = true
        state.syncBegan()
        runCurrent()
        assertEquals(Pulled.Syncing(), state.pulled)
        running.value = false
        runCurrent()
        assertEquals(Pulled.OneFailed(failure), state.pulled)
    }

    @Test
    fun aPullWhileAnotherSyncIsCountedAsksAgainAndKeepsCounting() = runTest {
        val outcome = MutableStateFlow<SyncOutcome?>(null)
        val running = MutableStateFlow(true)
        val progress = MutableStateFlow<SyncProgress?>(SyncProgress(3, 40))
        var asked = 0
        val state = PullState(backgroundScope, { asked++ }, outcome, running, progress)

        state.syncBegan()
        runCurrent()
        state.pull()
        runCurrent()
        assertEquals(1, asked)
        assertEquals(Pulled.Syncing(3, 40), state.pulled)
    }
}
