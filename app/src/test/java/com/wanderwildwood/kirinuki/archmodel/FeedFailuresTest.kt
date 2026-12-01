package com.wanderwildwood.kirinuki.archmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedFailuresTest {
    @Test
    fun aKeptFailureReadsBackTheSame() {
        val failure = FeedFailure(FailKind.SERVER_ANSWERED, 503, 1_764_600_000_000L)
        assertEquals(failure, decodeFeedFailure(encodeFeedFailure(failure)))
        val timedOut = FeedFailure(FailKind.TIMED_OUT, 0, 42L)
        assertEquals(timedOut, decodeFeedFailure(encodeFeedFailure(timedOut)))
    }

    @Test
    fun aKindThisVersionDoesNotKnowReadsAsOther() {
        assertEquals(FeedFailure(FailKind.OTHER, 0, 7L), decodeFeedFailure("SOMETHING_NEW|0|7"))
    }

    @Test
    fun anythingElseIsNothing() {
        assertNull(decodeFeedFailure(""))
        assertNull(decodeFeedFailure("TIMED_OUT|x|7"))
        assertNull(decodeFeedFailure("TIMED_OUT|0"))
    }
}
