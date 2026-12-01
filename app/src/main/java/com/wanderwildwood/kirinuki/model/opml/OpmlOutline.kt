package com.wanderwildwood.kirinuki.model.opml

import com.wanderwildwood.kirinuki.net.isFeedAddress
import com.wanderwildwood.kirinuki.net.opmlFeedAddress
import java.util.Locale

/** Why an outline that named an address was not imported. */
enum class OpmlSkipWhy {
    /** Not a web address, nor one of the podcast schemes that stand for one (a file, mail, a page in another app). */
    NOT_A_WEB_ADDRESS,

    /** Written like one, but not a valid address. */
    BAD_ADDRESS,
}

/** An outline in an OPML file that named an address the import could not use, and why. */
data class SkippedOutline(
    val address: String,
    val why: OpmlSkipWhy,
)

/** What an outline is to the import: a feed at [Feed.address], or an address it cannot use. Null: a folder. */
sealed interface OutlinePick {
    data class Feed(
        val address: String,
    ) : OutlinePick

    data class Unusable(
        val skipped: SkippedOutline,
    ) : OutlinePick
}

/** The outline types that are a feed. A "link" is a web page, an "include" another OPML file. */
private val FEED_TYPES = setOf("rss", "atom", "feed", "podcast")

/**
 * Reads an outline's attributes ([attributes], names in small letters) as an import does. The
 * address is `xmlUrl` in any case -- `xmlurl`, `XMLURL` -- and, where an outline has none, `url`,
 * if the outline is not typed as something else and the address is one a feed can be fetched from.
 * An empty address is a folder, as it was before.
 */
fun pickOutlineAddress(attributes: Map<String, String>): OutlinePick? {
    val xmlUrl = attributes["xmlurl"]
    if (xmlUrl != null) {
        val address = opmlFeedAddress(xmlUrl) ?: return null
        return if (isFeedAddress(address)) {
            OutlinePick.Feed(address)
        } else {
            OutlinePick.Unusable(SkippedOutline(xmlUrl.trim(), OpmlSkipWhy.NOT_A_WEB_ADDRESS))
        }
    }
    val url = attributes["url"] ?: return null
    val type = attributes["type"]?.trim()?.lowercase(Locale.ROOT)
    if (!type.isNullOrEmpty() && type !in FEED_TYPES) return null
    val address = opmlFeedAddress(url) ?: return null
    return if (isFeedAddress(address)) OutlinePick.Feed(address) else null
}

/**
 * Any outline that names a feed (`xmlUrl` in any case, quoted with " or '), on one line or across
 * several. [fallbackOpml] uses it on a file the strict reader refused.
 */
private val OUTLINE_XML_URL =
    Regex(
        """<outline\b[^>]*?\bxmlurl\s*=\s*(["'])(.*?)\1""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

/**
 * A plain OPML file made from a broken one ([text]): one outline per feed address found in it,
 * and nothing else -- names and folders are lost, as they were before, and come back with the
 * first fetch. Built fresh rather than patched, so what was broken in the old file cannot break
 * the new one.
 */
fun fallbackOpml(text: String): String =
    buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><opml version=\"2.0\"><body>")
        for (match in OUTLINE_XML_URL.findAll(text)) {
            append("<outline type=\"rss\" xmlUrl=\"")
            append(xmlEscaped(xmlUnescaped(match.groupValues[2])))
            append("\" />")
        }
        append("</body></opml>")
    }

private fun xmlUnescaped(text: String): String =
    text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&amp;", "&")

private fun xmlEscaped(text: String): String =
    text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
