package com.wanderwildwood.kirinuki.background

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RssSyncRequestsTest {
    @Before
    fun setUp() = RssSyncRequests.reset()

    @After
    fun tearDown() = RssSyncRequests.reset()

    @Test
    fun withNothingRunningAnAskIsScheduledAtOnce() {
        assertTrue(RssSyncRequests.offer(SyncRequest(forceNetwork = true)))
        assertNull(RssSyncRequests.finished())
    }

    @Test
    fun anAskWhileOneRunsWaitsForItAndDoesNotStopIt() {
        RssSyncRequests.started(SyncRequest(), now = 1_000L)
        assertFalse(RssSyncRequests.offer(SyncRequest(feedId = 7L, forceNetwork = true, userInitiated = true)))
        assertTrue(RssSyncRequests.isRunning())

        val next = RssSyncRequests.finished()
        // The feed just added is still fetched, after; only if the running pass did not get to it.
        assertEquals(
            SyncRequest(feedId = 7L, forceNetwork = true, userInitiated = true, staleBefore = 1_000L, follows = 1_000L),
            next,
        )
        assertFalse(RssSyncRequests.isRunning())
        // Asked once, so it comes back once.
        assertNull(RssSyncRequests.finished())
    }

    @Test
    fun severalAsksWhileOneRunsBecomeOnePass() {
        RssSyncRequests.started(SyncRequest(), now = 5_000L)
        RssSyncRequests.offer(SyncRequest(feedId = 3L, forceNetwork = true))
        RssSyncRequests.offer(SyncRequest(feedId = 4L))
        RssSyncRequests.offer(SyncRequest(userInitiated = true))

        val next = RssSyncRequests.finished()!!
        assertTrue(next.isAllFeeds)
        assertTrue(next.forceNetwork)
        assertTrue(next.userInitiated)
        assertEquals(5_000L, next.staleBefore)
        // Its outcome is added to that of the pass it followed.
        assertEquals(5_000L, next.follows)
    }

    @Test
    fun theSameFeedAskedTwiceStaysThatFeed() {
        val merged = mergedRequest(SyncRequest(feedId = 9L), SyncRequest(feedId = 9L, forceNetwork = true))
        assertEquals(SyncRequest(feedId = 9L, forceNetwork = true), merged)
    }

    @Test
    fun differentTagsBecomeEveryFeed() {
        val merged = mergedRequest(SyncRequest(feedTag = "Walks"), SyncRequest(feedTag = "Rivers"))
        assertTrue(merged.isAllFeeds)
    }

    @Test
    fun aFeedIsLeftOutOnlyIfBothAsksLeaveItOut() {
        assertEquals(0L, mergedRequest(SyncRequest(staleBefore = 10L), SyncRequest()).staleBefore)
        assertEquals(10L, mergedRequest(SyncRequest(staleBefore = 10L), SyncRequest(staleBefore = 20L)).staleBefore)
    }

    @Test
    fun aFollowUpOfAFollowUpKeepsTheEarlierLimit() {
        assertEquals(100L, RssSyncRequests.followUp(SyncRequest(staleBefore = 100L), since = 200L).staleBefore)
        assertEquals(200L, RssSyncRequests.followUp(SyncRequest(), since = 200L).staleBefore)
    }

    @Test
    fun aSecondSyncTappedBeforeTheFirstHasStartedWaitsForIt() {
        val started = mutableListOf<SyncRequest>()
        // The first tap's service has not run yet when the second comes: still only one pass.
        assertTrue(startSyncPass(SyncRequest(forceNetwork = true, userInitiated = true), now = 1_000L) { started.add(it) })
        assertFalse(startSyncPass(SyncRequest(forceNetwork = true, userInitiated = true), now = 1_500L) { started.add(it) })
        assertEquals(1, started.size)
        assertTrue(RssSyncRequests.isRunning())

        // When the pass ends, the second tap is one follow-up pass, for the feeds the first did not fetch.
        val next = RssSyncRequests.finished()
        assertEquals(SyncRequest(forceNetwork = true, userInitiated = true, staleBefore = 1_000L, follows = 1_000L), next)
        assertTrue(startSyncPass(next!!, now = 2_000L) { started.add(it) })
        assertEquals(2, started.size)
        assertNull(RssSyncRequests.finished())
        assertFalse(RssSyncRequests.isRunning())
    }

    @Test
    fun manyTapsDuringOnePassMakeOneFollowUp() {
        val started = mutableListOf<SyncRequest>()
        startSyncPass(SyncRequest(), now = 1_000L) { started.add(it) }
        repeat(5) { startSyncPass(SyncRequest(forceNetwork = true), now = 1_100L + it) { started.add(it) } }
        assertEquals(1, started.size)
        assertEquals(SyncRequest(forceNetwork = true, staleBefore = 1_000L, follows = 1_000L), RssSyncRequests.finished())
        assertNull(RssSyncRequests.finished())
    }

    @Test
    fun aStartThatFailsDoesNotBlockTheNextSync() {
        assertFalse(startSyncPass(SyncRequest(), now = 1_000L) { throw IllegalStateException("not allowed now") })
        assertFalse(RssSyncRequests.isRunning())
        val started = mutableListOf<SyncRequest>()
        assertTrue(startSyncPass(SyncRequest(), now = 2_000L) { started.add(it) })
        assertEquals(1, started.size)
    }
}
