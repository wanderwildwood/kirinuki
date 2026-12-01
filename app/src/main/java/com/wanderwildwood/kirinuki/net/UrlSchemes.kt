package com.wanderwildwood.kirinuki.net

import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler

/**
 * `java.net.URL` only knows the protocols the JVM ships a handler for, and gemini is not
 * one: `URL("gemini://example.space/")` throws `MalformedURLException: unknown protocol`.
 *
 * That matters here because feed addresses are stored as `URL`, and the Room converter
 * turns anything unparseable into `URL("http://")` **without complaining** — so a
 * subscribed capsule would come back out of the database as a broken http address and
 * nobody would be told.
 *
 * Registering a handler globally (`URL.setURLStreamHandlerFactory`) can only be done once
 * per process and throws if anything else got there first, which is a poor thing to risk
 * at startup. The three-argument `URL` constructor takes a handler directly and skips the
 * lookup entirely, so the handler stays local to this app's parsing.
 */
object SmolnetUrlHandler : URLStreamHandler() {
    /**
     * Nothing opens one of these this way. Gemini needs trust on first use rather than the
     * JVM's trust store, and gopher is a bare socket; both own their own connection.
     */
    override fun openConnection(u: URL?): URLConnection =
        throw UnsupportedOperationException("Fetched by its own client, not through URL")

    /**
     * The inherited implementations resolve the host to compare and hash, which means a
     * DNS lookup -- on whatever thread happens to put a feed in a set.
     */
    override fun hashCode(u: URL): Int = u.toString().hashCode()

    override fun equals(
        u1: URL,
        u2: URL,
    ): Boolean = u1.toString() == u2.toString()
}

fun isGeminiUrl(spec: String): Boolean = spec.startsWith("gemini://", ignoreCase = true)

fun isGopherUrl(spec: String): Boolean = spec.startsWith("gopher://", ignoreCase = true)

fun isSpartanUrl(spec: String): Boolean = spec.startsWith("spartan://", ignoreCase = true)

fun isWebUrl(spec: String): Boolean =
    spec.startsWith("https://", ignoreCase = true) || spec.startsWith("http://", ignoreCase = true)

/**
 * The address in what another app shared. Most share the address alone, but plenty put
 * the headline in front of it, and the whole of that in the address box is not an address.
 * Text with no address in it comes back as it was, for the box to say so.
 */
fun addressIn(shared: String): String {
    val text = shared.trim()
    return text
        .split(Regex("\\s+"))
        .firstOrNull { isWebUrl(it) || isSmolnetUrl(it) }
        ?: text
}

/** An address this app can fetch but the JVM cannot be relied on to parse. */
fun isSmolnetUrl(spec: String): Boolean =
    isGeminiUrl(spec) || isGopherUrl(spec) || isSpartanUrl(spec)

/**
 * Parse an address, including the schemes `java.net.URL` does not know.
 *
 * Gopher is the awkward one: the JDK used to ship a handler and dropped it, and Android
 * never had one, so whether `URL("gopher://...")` works depends on where the code is
 * running. Handling it here rather than finding out at runtime.
 */
fun parseUrlLeniently(spec: String): URL =
    when {
        isSmolnetUrl(spec) -> URL(null, spec, SmolnetUrlHandler)
        else -> URL(spec)
    }

/** The podcast schemes some apps write in front of a web address, or in place of http. */
private val PODCAST_SCHEMES = listOf("feed:", "itpc:", "pcast:", "podcast:")

/**
 * A feed address as an OPML file may write it, made fetchable: spaces trimmed, and the podcast
 * schemes some apps write turned back into the web address they stand for -- `itpc://`,
 * `pcast://`, `podcast://` and `feed://` become `http://` (a server that wants https says so with
 * a redirect), and `feed:https://...` loses its `feed:`. Null if nothing is left.
 */
fun opmlFeedAddress(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val scheme = PODCAST_SCHEMES.firstOrNull { text.startsWith(it, ignoreCase = true) } ?: return text
    val rest = text.substring(scheme.length)
    return when {
        // feed:https://example.org/rss
        isWebUrl(rest) -> rest
        // feed://https://example.org/rss, as a few apps write it
        rest.startsWith("//") && isWebUrl(rest.substring(2)) -> rest.substring(2)
        // itpc://example.org/rss
        rest.startsWith("//") -> "http:$rest"
        else -> text
    }
}

/** An address this app can fetch a feed from: the web, or a capsule, gopher hole or spartan site. */
fun isFeedAddress(spec: String): Boolean = isWebUrl(spec) || isSmolnetUrl(spec)

/**
 * The same feed written another way -- http or https, with or without a slash at the end -- with
 * [address] itself first. A web address only; any other comes back alone.
 */
fun sameFeedAddresses(address: String): List<String> {
    val rest =
        when {
            address.startsWith("https://", ignoreCase = true) -> address.substring("https://".length)
            address.startsWith("http://", ignoreCase = true) -> address.substring("http://".length)
            else -> return listOf(address)
        }
    val bodies = if (rest.endsWith("/")) listOf(rest, rest.dropLast(1)) else listOf(rest, "$rest/")
    return (listOf(address) + listOf("https://", "http://").flatMap { scheme -> bodies.map { scheme + it } })
        .filter { it.length > "https://".length }
        .distinct()
}

/**
 * One text for every way [sameFeedAddresses] writes a feed, for telling two in one file apart:
 * no http or https, no slash at the end, the host in small letters (the path keeps its case).
 */
fun sameFeedKey(address: String): String {
    val rest =
        when {
            address.startsWith("https://", ignoreCase = true) -> address.substring("https://".length)
            address.startsWith("http://", ignoreCase = true) -> address.substring("http://".length)
            else -> return address
        }.trimEnd('/')
    val slash = rest.indexOf('/')
    return if (slash < 0) rest.lowercase() else rest.substring(0, slash).lowercase() + rest.substring(slash)
}
