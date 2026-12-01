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
}
