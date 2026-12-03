package com.wanderwildwood.kirinuki.podcast

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** One answer from a server: its status and, for a redirect, where it points. */
data class Hop(
    val code: Int,
    val location: String?,
)

private const val MAX_HOPS = 20

/**
 * Follows redirects from [start] and returns the address the sound is finally served from.
 *
 * Why: podcast links often chain tracking redirects (podtrac, chartable and the like), more
 * than the system's download service will follow; it gives up with "too many redirects". The
 * download is then handed the last address instead. Null when the chain cannot be followed
 * (not http or https, a loop, too long, or a failure), and the caller keeps the original.
 * [probe] asks one address for its status and Location; it throws on a network failure.
 */
fun resolveRedirects(
    start: String,
    probe: (HttpUrl) -> Hop,
): String? {
    var current = start.toHttpUrlOrNull() ?: return null
    val seen = HashSet<String>()
    repeat(MAX_HOPS + 1) {
        if (!seen.add(current.toString())) return null
        val hop = probe(current)
        if (hop.code !in REDIRECTS) return current.toString()
        current = hop.location?.let { current.resolve(it) } ?: return null
    }
    return null
}

private val REDIRECTS = setOf(301, 302, 303, 307, 308)

/**
 * The probe used for real: HEAD, and where a server refuses HEAD, a GET for one byte, so no
 * episode is fetched here. Redirects are followed by [resolveRedirects], not by the client.
 */
fun probeWith(client: OkHttpClient): (HttpUrl) -> Hop {
    val plain = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    fun ask(request: Request): Hop =
        plain.newCall(request).execute().use { Hop(it.code, it.header("Location")) }
    return { url ->
        val head = ask(Request.Builder().url(url).head().build())
        if (head.code in HEAD_REFUSED) {
            ask(Request.Builder().url(url).header("Range", "bytes=0-0").build())
        } else {
            head
        }
    }
}

private val HEAD_REFUSED = setOf(400, 403, 404, 405, 501)
