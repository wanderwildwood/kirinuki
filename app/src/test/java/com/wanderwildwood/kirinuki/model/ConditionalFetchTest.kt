package com.wanderwildwood.kirinuki.model

import com.wanderwildwood.kirinuki.archmodel.FeedValidator
import com.wanderwildwood.kirinuki.archmodel.FetchPlan
import com.wanderwildwood.kirinuki.archmodel.VALIDATORS_TRUSTED_FOR_MS
import com.wanderwildwood.kirinuki.archmodel.decodeFeedValidator
import com.wanderwildwood.kirinuki.archmodel.encodeFeedValidator
import com.wanderwildwood.kirinuki.archmodel.planFetch
import com.wanderwildwood.kirinuki.archmodel.processingFingerprint
import com.wanderwildwood.kirinuki.archmodel.sha256Hex
import com.wanderwildwood.kirinuki.util.Either
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URL

class ConditionalFetchTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient()

    private val body =
        """
        <?xml version="1.0"?>
        <rss version="2.0"><channel><title>Quiet Walks</title><link>https://example.org/</link>
        <item><title>Fog over the ridge</title><link>https://example.org/fog</link><guid>fog</guid></item>
        </channel></rss>
        """.trimIndent()

    private val newerBody = body.replace("<item>", "<item><title>Rain at dusk</title><guid>rain</guid></item><item>")

    private val fingerprint = fp(versionCode = 76)
    private val now = 1_800_000_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun fp(
        versionCode: Int,
        maxItems: Int = 100,
        blockRules: String = "",
    ) = processingFingerprint(versionCode, maxItems, blockRules, "", false, false, false, false)

    private fun feedUrl(path: String = "/walks.xml"): URL = server.url(path).toUrl()

    private fun kept(
        url: URL = feedUrl(),
        etag: String? = "\"walks-1\"",
        lastModified: String? = "Tue, 01 Dec 2026 08:00:00 GMT",
        of: String = body,
        since: Long = now - 60_000L,
    ) = FeedValidator(url.toString(), etag, lastModified, sha256Hex(of.toByteArray()), fingerprint, since)

    private fun fetch(
        url: URL,
        plan: FetchPlan,
    ): FeedBody =
        runBlocking {
            when (val got = client.fetchFeedBody(url, forceNetwork = true, plan = plan, fingerprint = fingerprint, now = now)) {
                is Either.Right -> got.value
                is Either.Left -> throw AssertionError("Expected a body, got ${got.value}")
            }
        }

    private fun feedResponse(
        text: String,
        etag: String? = null,
    ) = MockResponse()
        .setHeader("Content-Type", "application/rss+xml")
        .setBody(text)
        .apply { if (etag != null) setHeader("ETag", etag) }

    @Test
    fun notModifiedIsFetchedWithNothingToRead() {
        val stored = kept()
        server.enqueue(MockResponse().setResponseCode(304))

        val got = fetch(feedUrl(), planFetch(stored, feedUrl().toString(), fingerprint, now))

        assertEquals(FeedBody.Unchanged(keep = null), got)
        val asked = server.takeRequest()
        assertEquals("\"walks-1\"", asked.getHeader("If-None-Match"))
        assertEquals("Tue, 01 Dec 2026 08:00:00 GMT", asked.getHeader("If-Modified-Since"))
    }

    @Test
    fun theSameBytesAgainAreNotReadAndTheNewETagIsKept() {
        val stored = kept()
        // A host that ignores If-None-Match and sends everything again, under a new ETag.
        server.enqueue(feedResponse(body, etag = "\"walks-2\""))

        val got = fetch(feedUrl(), planFetch(stored, feedUrl().toString(), fingerprint, now)) as FeedBody.Unchanged

        assertEquals("\"walks-2\"", got.keep?.etag)
        // Still the old body's hash and time: nothing was read whole.
        assertEquals(stored.bodyHash, got.keep?.bodyHash)
        assertEquals(stored.since, got.keep?.since)
    }

    @Test
    fun aChangedBodyIsReadAndKeptAfresh() {
        val stored = kept()
        server.enqueue(feedResponse(newerBody, etag = "\"walks-3\"").setHeader("Last-Modified", "Tue, 01 Dec 2026 09:00:00 GMT"))

        val got = fetch(feedUrl(), planFetch(stored, feedUrl().toString(), fingerprint, now)) as FeedBody.Changed

        assertEquals(newerBody, String(got.bytes))
        assertEquals(feedUrl().toString(), got.keep.url)
        assertEquals("\"walks-3\"", got.keep.etag)
        assertEquals("Tue, 01 Dec 2026 09:00:00 GMT", got.keep.lastModified)
        assertEquals(sha256Hex(newerBody.toByteArray()), got.keep.bodyHash)
        assertEquals(now, got.keep.since)
    }

    @Test
    fun anotherAddressIsAskedPlainlyAndReadWhole() {
        val stored = kept(url = feedUrl("/old-walks.xml"))
        server.enqueue(feedResponse(body))

        val plan = planFetch(stored, feedUrl().toString(), fingerprint, now)
        assertNull(plan.conditional)
        val got = fetch(feedUrl(), plan)

        // The very same bytes, but from an address nothing was kept for: read whole.
        assertTrue(got is FeedBody.Changed)
        assertNull(server.takeRequest().getHeader("If-None-Match"))
    }

    @Test
    fun aWeekOfNothingNewIsFollowedByOnePlainFetch() {
        val stored = kept(since = now - VALIDATORS_TRUSTED_FOR_MS - 1)
        server.enqueue(feedResponse(body, etag = "\"walks-1\""))

        val plan = planFetch(stored, feedUrl().toString(), fingerprint, now)
        assertEquals(FetchPlan(null, noCache = true), plan)
        val got = fetch(feedUrl(), plan) as FeedBody.Changed

        val asked = server.takeRequest()
        assertNull(asked.getHeader("If-None-Match"))
        assertNull(asked.getHeader("If-Modified-Since"))
        // Read whole, and trusted for another week from now.
        assertEquals(now, got.keep.since)
        // Within the week, it is asked with what was kept.
        val fresh = kept(since = now - VALIDATORS_TRUSTED_FOR_MS + 60_000L)
        assertEquals(FetchPlan(fresh), planFetch(fresh, feedUrl().toString(), fingerprint, now))
    }

    @Test
    fun aNewVersionOrChangedSettingsReadEveryFeedWholeOnce() {
        val stored = kept()
        assertEquals(FetchPlan(stored), planFetch(stored, stored.url, fp(versionCode = 76), now))
        assertEquals(FetchPlan(null), planFetch(stored, stored.url, fp(versionCode = 77), now))
        assertEquals(FetchPlan(null), planFetch(stored, stored.url, fp(versionCode = 76, maxItems = 50), now))
        assertEquals(FetchPlan(null), planFetch(stored, stored.url, fp(versionCode = 76, blockRules = "sponsored"), now))
        assertNotEquals(fp(versionCode = 76), fp(versionCode = 77))
    }

    @Test
    fun notModifiedToAPlainRequestIsStillAnError() {
        server.enqueue(MockResponse().setResponseCode(304))
        val got = runBlocking { client.fetchFeedBody(feedUrl(), forceNetwork = true, plan = FetchPlan(null), fingerprint = fingerprint, now = now) }
        assertTrue(got is Either.Left && got.value is HttpError)
    }

    @Test
    fun aFeedThatSendsNoValidatorsIsStillComparedByItsBody() {
        val stored = kept(etag = null, lastModified = null)
        server.enqueue(feedResponse(body))

        val plan = planFetch(stored, feedUrl().toString(), fingerprint, now)
        assertTrue(plan.conditions.isEmpty())
        assertEquals(FeedBody.Unchanged(keep = null), fetch(feedUrl(), plan))
    }

    @Test
    fun whatIsKeptReadsBackTheSame() {
        val stored = kept(etag = "W/\"walks|1\"")
        assertEquals(stored, decodeFeedValidator(encodeFeedValidator(stored)))
        val bare = kept(etag = null, lastModified = null)
        assertEquals(bare, decodeFeedValidator(encodeFeedValidator(bare)))
        assertNull(decodeFeedValidator("not a note"))
    }
}
