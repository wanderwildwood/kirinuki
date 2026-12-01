package com.wanderwildwood.kirinuki.model

import com.wanderwildwood.kirinuki.archmodel.FeedValidator
import com.wanderwildwood.kirinuki.archmodel.FetchPlan
import com.wanderwildwood.kirinuki.archmodel.sha256Hex
import com.wanderwildwood.kirinuki.util.Either
import com.wanderwildwood.kirinuki.util.flatMap
import com.wanderwildwood.kirinuki.util.left
import com.wanderwildwood.kirinuki.util.right
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.URL

/** What a feed's address gave back, asked the way a [FetchPlan] says. */
internal sealed interface FeedBody {
    /**
     * Nothing new since the body last read whole: the server said "not modified", or sent the same
     * bytes again. [keep], when not null, is the same note with what the server now sends to ask
     * with, to be kept in place of the old one.
     */
    data class Unchanged(
        val keep: FeedValidator?,
    ) : FeedBody

    /** A body to read: [bytes], from [url] (where any redirect ended). [keep] is kept once it has been taken in. */
    class Changed(
        val url: URL,
        val bytes: ByteArray,
        val keep: FeedValidator,
    ) : FeedBody
}

/**
 * Fetches a feed over HTTP as [plan] says. A "not modified" answer, or the same bytes as the last
 * body read whole, is [FeedBody.Unchanged]: nothing to read, nothing failed. Errors are the ones
 * the plain fetch always gave.
 *
 * The ETag and Last-Modified kept are those this address sent back to a GET from this client: they
 * are kept only when no redirect moved the request elsewhere, and sent back only to the address
 * they were kept for (see planFetch). The hash is the body's own and needs neither.
 */
internal suspend fun OkHttpClient.fetchFeedBody(
    url: URL,
    forceNetwork: Boolean,
    plan: FetchPlan,
    fingerprint: String,
    now: Long,
): Either<FeedParserError, FeedBody> =
    Either
        .catching(
            onCatch = { t -> FetchError(url = url.toString(), throwable = t) },
        ) {
            getResponse(url, forceNetwork = forceNetwork, conditions = plan.conditions, noCache = plan.noCache)
        }.flatMap { response ->
            response.use {
                val stored = plan.conditional
                // Validators belong to the address that sent them: after a redirect, only the hash is kept.
                val sameAddress = response.request.url == url.toString().toHttpUrlOrNull()
                val etag = response.header("ETag")?.takeIf { sameAddress && it.isNotBlank() }
                val lastModified = response.header("Last-Modified")?.takeIf { sameAddress && it.isNotBlank() }
                when {
                    // Only ever an answer to what was sent: a 304 to a plain request is an error, as before.
                    response.code == 304 && stored != null && plan.conditions.isNotEmpty() ->
                        FeedBody.Unchanged(keep = null).right()

                    response.isSuccessful ->
                        readFeedBody(response.request.url.toUrl(), response.body).flatMap { bytes ->
                            val hash = sha256Hex(bytes)
                            if (stored != null && hash == stored.bodyHash) {
                                val refreshed =
                                    if (etag != stored.etag || lastModified != stored.lastModified) {
                                        stored.copy(etag = etag, lastModified = lastModified)
                                    } else {
                                        null
                                    }
                                FeedBody.Unchanged(keep = refreshed).right()
                            } else {
                                FeedBody
                                    .Changed(
                                        url = response.request.url.toUrl(),
                                        bytes = bytes,
                                        keep =
                                            FeedValidator(
                                                url = url.toString(),
                                                etag = etag,
                                                lastModified = lastModified,
                                                bodyHash = hash,
                                                fingerprint = fingerprint,
                                                since = now,
                                            ),
                                    ).right()
                            }
                        }

                    else -> {
                        HttpError(
                            url = url.toString(),
                            code = response.code,
                            retryAfterSeconds = response.retryAfterSeconds,
                            message = response.message,
                        ).left()
                    }
                }
            }
        }
