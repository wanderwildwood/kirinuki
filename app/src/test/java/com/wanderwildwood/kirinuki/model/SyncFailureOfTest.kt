package com.wanderwildwood.kirinuki.model

import com.wanderwildwood.kirinuki.archmodel.FailKind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class SyncFailureOfTest {
    private val url = "https://example.org/podcast.xml"

    @Test
    fun aServerNeverReachedCouldNotConnect() {
        assertEquals(FailKind.NO_CONNECTION, syncFailureOf(FetchError(url, UnknownHostException("example.org"))).kind)
        assertEquals(FailKind.NO_CONNECTION, syncFailureOf(FetchError(url, ConnectException("refused"))).kind)
        assertEquals(FailKind.NO_CONNECTION, syncFailureOf(FetchError(url, null)).kind)
    }

    @Test
    fun aServerThatWentQuietTimedOut() {
        assertEquals(FailKind.TIMED_OUT, syncFailureOf(FetchError(url, SocketTimeoutException("read timed out"))).kind)
        // OkHttp's whole-call timeout.
        assertEquals(FailKind.TIMED_OUT, syncFailureOf(FetchError(url, InterruptedIOException("timeout"))).kind)
        // While the body was read, it is still a timeout, not "not a feed".
        assertEquals(FailKind.TIMED_OUT, syncFailureOf(RSSParseError(SocketTimeoutException("timeout"), url)).kind)
    }

    @Test
    fun aDownloadCutShortBrokeOff() {
        assertEquals(FailKind.BROKE_OFF, syncFailureOf(RSSParseError(SocketException("Connection reset"), url)).kind)
        assertEquals(FailKind.BROKE_OFF, syncFailureOf(RSSParseError(EOFException("\\n not found"), url)).kind)
        assertEquals(FailKind.BROKE_OFF, syncFailureOf(FetchError(url, IOException("unexpected end of stream"))).kind)
        // Wrapped one level down.
        assertEquals(
            FailKind.BROKE_OFF,
            syncFailureOf(RSSParseError(RuntimeException("read", SocketException("reset")), url)).kind,
        )
    }

    @Test
    fun anAnswerThatIsNotAFeedSaysSo() {
        assertEquals(FailKind.NOT_A_FEED, syncFailureOf(RSSParseError(NullPointerException("Parsed feed is null"), url)).kind)
        assertEquals(FailKind.NOT_A_FEED, syncFailureOf(UnsupportedContentType(url, "image/png")).kind)
        assertEquals(FailKind.NOT_A_FEED, syncFailureOf(NoBody(url)).kind)
    }

    @Test
    fun aBodyOverTheLimitIsTooLarge() {
        assertEquals(FailKind.TOO_LARGE, syncFailureOf(RSSParseError(FeedTooLargeException(10L), url)).kind)
    }

    @Test
    fun aFeedThatRanOutOfMemoryIsTooLargeNotUnreadable() {
        assertEquals(FailKind.TOO_LARGE, syncFailureOf(RSSParseError(OutOfMemoryError("Failed to allocate"), url)).kind)
        assertEquals(
            FailKind.TOO_LARGE,
            syncFailureOf(RSSParseError(RuntimeException("parse", OutOfMemoryError("Failed to allocate")), url)).kind,
        )
    }

    @Test
    fun theServersAnswerKeepsItsCode() {
        val failure = syncFailureOf(HttpError(url, code = 404, message = "Not Found", retryAfterSeconds = null))
        assertEquals(FailKind.SERVER_ANSWERED, failure.kind)
        assertEquals(404, failure.code)
    }

    @Test
    fun aFaultThatIsNotTheNetworkIsNotCalledOne() {
        assertEquals(FailKind.OTHER, syncFailureOf(FetchError(url, IllegalStateException("no such table"))).kind)
    }
}
