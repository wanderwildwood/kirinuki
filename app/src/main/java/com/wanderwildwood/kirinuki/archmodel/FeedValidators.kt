package com.wanderwildwood.kirinuki.archmodel

import android.app.Application
import android.content.Context

/**
 * What was kept of the last body of a feed that was taken in whole, so the next fetch can ask
 * "anything new?" and skip the reading when there is not.
 *
 * ⚠ These are only ever sent back to the same address they came from ([url], exactly as asked
 * for), in an ordinary GET, as HTTP defines them. They have nothing to do with what a reading
 * server (Nextcloud News, FreshRSS, Miniflux) keeps: feeds that come from one are never fetched
 * here, and nothing here is mixed with what those keep.
 */
data class FeedValidator(
    /** The address these were got from, exactly as it was asked for. */
    val url: String,
    /** The ETag the server sent, as it was sent (weak ones too), or null. */
    val etag: String?,
    /** The Last-Modified the server sent, as it was sent, or null. */
    val lastModified: String?,
    /** SHA-256 of the body last read whole, in hex. */
    val bodyHash: String,
    /** The app version and the feed's settings that shape how a body is taken in, when it was: see processingFingerprint. */
    val fingerprint: String,
    /** When a body was last read whole (epoch ms): after a week of "nothing new", the next fetch asks plainly. */
    val since: Long,
)

/** How to ask for a feed this time. */
data class FetchPlan(
    /** What was kept from the last body, to ask with and to compare to; null to ask plainly and read whatever comes. */
    val conditional: FeedValidator?,
    /** Leave the HTTP cache out too, so nothing answers from what it kept. */
    val noCache: Boolean = false,
) {
    /** The request headers that ask "anything new since?", where the server gave something to ask with. */
    val conditions: List<Pair<String, String>>
        get() =
            conditional?.let { v ->
                listOfNotNull(
                    v.etag?.let { "If-None-Match" to it },
                    v.lastModified?.let { "If-Modified-Since" to it },
                )
            } ?: emptyList()
}

/** A feed that has answered "nothing new" this long is asked plainly once: some hosts say "not modified" when it is. */
const val VALIDATORS_TRUSTED_FOR_MS = 7L * 24 * 60 * 60 * 1000

/**
 * How to ask for a feed at [url] when [stored] was kept for it. Plainly -- nothing sent, the body
 * read whatever it is -- when nothing was kept, when it was kept for another address, when the
 * app or the feed's settings have changed since ([fingerprint]), or once it has been trusted for
 * [VALIDATORS_TRUSTED_FOR_MS].
 */
fun planFetch(
    stored: FeedValidator?,
    url: String,
    fingerprint: String,
    now: Long,
): FetchPlan =
    when {
        stored == null -> FetchPlan(null)
        stored.url != url || stored.fingerprint != fingerprint -> FetchPlan(null)
        now - stored.since >= VALIDATORS_TRUSTED_FOR_MS || now < stored.since -> FetchPlan(null, noCache = true)
        else -> FetchPlan(stored)
    }

/**
 * What decides how a body is taken in, besides the body: the app's version (a new one may read
 * feeds differently, so every feed is read whole once after an update), the most articles kept
 * per feed, and the feed's own rules and switches. When any of these changes, the next fetch
 * reads the body whole even if it has not changed.
 */
fun processingFingerprint(
    versionCode: Int,
    maxItemsPerFeed: Int,
    blockRules: String,
    allowRules: String,
    skipDuplicates: Boolean,
    alternateId: Boolean,
    fetchOgImages: Boolean,
    fullTextByDefault: Boolean,
): String =
    sha256Hex(
        listOf(
            "v$versionCode",
            "max$maxItemsPerFeed",
            blockRules,
            allowRules,
            "dup$skipDuplicates",
            "alt$alternateId",
            "og$fetchOgImages",
            "full$fullTextByDefault",
        ).joinToString("\u0000").toByteArray(Charsets.UTF_8),
    )

fun sha256Hex(bytes: ByteArray): String =
    java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

/** One line per field: a header value can hold no line break, nor can an address or a hash. */
internal fun encodeFeedValidator(v: FeedValidator): String =
    listOf(v.url, v.etag.orEmpty(), v.lastModified.orEmpty(), v.bodyHash, v.fingerprint, v.since.toString())
        .joinToString("\n")

/** Null for anything not written by [encodeFeedValidator]. */
internal fun decodeFeedValidator(text: String): FeedValidator? {
    val parts = text.split('\n')
    if (parts.size != 6) return null
    val since = parts[5].toLongOrNull() ?: return null
    if (parts[0].isEmpty() || parts[3].isEmpty()) return null
    return FeedValidator(
        url = parts[0],
        etag = parts[1].ifEmpty { null },
        lastModified = parts[2].ifEmpty { null },
        bodyHash = parts[3],
        fingerprint = parts[4],
        since = since,
    )
}

/**
 * The [FeedValidator] of each feed, by feed id. In the app's preferences, not the database: it
 * is a note about the last fetch, losing it costs one whole read of each feed, and a preferences
 * file needs no schema change.
 */
class FeedValidators(
    application: Application,
) {
    private val prefs by lazy { application.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun get(feedId: Long): FeedValidator? = prefs.getString(feedId.toString(), null)?.let(::decodeFeedValidator)

    fun put(
        feedId: Long,
        validator: FeedValidator,
    ) {
        prefs.edit().putString(feedId.toString(), encodeFeedValidator(validator)).apply()
    }

    /** The next fetch of this feed asks plainly and reads the body whole. */
    fun forget(feedId: Long) {
        if (prefs.contains(feedId.toString())) prefs.edit().remove(feedId.toString()).apply()
    }

    private companion object {
        const val PREFS = "feed_validators"
    }
}
