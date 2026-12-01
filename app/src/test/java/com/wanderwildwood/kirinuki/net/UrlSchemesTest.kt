package com.wanderwildwood.kirinuki.net

import com.wanderwildwood.kirinuki.util.sloppyLinkToStrictURLNoThrows
import org.junit.Test
import java.net.MalformedURLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class UrlSchemesTest {
    @Test
    fun `the jvm really cannot parse a gemini address unaided`() {
        // The control. Without this failing, nothing below proves anything.
        assertFailsWith<MalformedURLException> {
            java.net.URL("gemini://example.space/log/")
        }
    }

    @Test
    fun `a gemini address survives being parsed`() {
        val url = parseUrlLeniently("gemini://example.space/log/")

        assertEquals("gemini", url.protocol)
        assertEquals("example.space", url.host)
        assertEquals("gemini://example.space/log/", url.toString())
    }

    @Test
    fun `a gemini address survives the round trip the database puts it through`() {
        // Room stores the string and reads it back through this. Before the handler it
        // came back as http:// -- a subscribed capsule silently turning into nothing.
        val restored = sloppyLinkToStrictURLNoThrows("gemini://example.space/log/")

        assertEquals("gemini://example.space/log/", restored.toString())
        assertNotEquals("http://", restored.toString())
    }

    @Test
    fun `a gopher address survives too`() {
        val url = parseUrlLeniently("gopher://example.org:70/1/phlog")

        assertEquals("gopher", url.protocol)
        assertEquals("example.org", url.host)
        assertEquals(70, url.port)
    }

    @Test
    fun `a gopher address survives the database round trip`() {
        assertEquals(
            "gopher://example.org/1/phlog",
            sloppyLinkToStrictURLNoThrows("gopher://example.org/1/phlog").toString(),
        )
    }

    @Test
    fun `ordinary addresses are untouched`() {
        assertEquals(
            "https://example.com/feed.xml",
            sloppyLinkToStrictURLNoThrows("https://example.com/feed.xml").toString(),
        )
    }

    @Test
    fun `comparing two gemini addresses does not need the network`() {
        // The inherited handler resolves the host to compare, which is a DNS lookup on
        // whichever thread happened to put a feed in a set.
        val one = parseUrlLeniently("gemini://example.space/a")
        val two = parseUrlLeniently("gemini://example.space/a")
        val three = parseUrlLeniently("gemini://example.space/b")

        assertEquals(one, two)
        assertEquals(one.hashCode(), two.hashCode())
        assertNotEquals(one, three)
    }

    @Test
    fun `a shared headline and address gives the address`() {
        assertEquals(
            "https://example.com/news/one",
            addressIn("Amazon Launches Early Prime Day https://example.com/news/one"),
        )
        assertEquals("https://example.com/feed.xml", addressIn("  https://example.com/feed.xml\n"))
        assertEquals("gemini://example.space/", addressIn("look gemini://example.space/"))
    }

    @Test
    fun `shared text with no address is left for the box to refuse`() {
        assertEquals("example.com", addressIn(" example.com "))
        assertEquals("not an address", addressIn("not an address"))
    }

    @Test
    fun `podcast schemes in an opml file become the web address they stand for`() {
        assertEquals("http://example.org/show.xml", opmlFeedAddress("itpc://example.org/show.xml"))
        assertEquals("http://example.org/show.xml", opmlFeedAddress("ITPC://example.org/show.xml"))
        assertEquals("http://example.org/show.xml", opmlFeedAddress("pcast://example.org/show.xml"))
        assertEquals("http://example.org/show.xml", opmlFeedAddress("podcast://example.org/show.xml"))
        assertEquals("http://example.org/rss", opmlFeedAddress("feed://example.org/rss"))
        assertEquals("https://example.org/rss", opmlFeedAddress("feed:https://example.org/rss"))
        assertEquals("https://example.org/rss", opmlFeedAddress("feed://https://example.org/rss"))
    }

    @Test
    fun `an opml address is trimmed and otherwise left as written`() {
        assertEquals("https://example.org/rss", opmlFeedAddress("  https://example.org/rss\n "))
        assertEquals("gemini://example.space/log/", opmlFeedAddress("gemini://example.space/log/"))
        assertEquals(null, opmlFeedAddress("   "))
        // Not a scheme it knows: left for the import to refuse, and say so.
        assertEquals("mailto:ada@example.org", opmlFeedAddress("mailto:ada@example.org"))
    }

    @Test
    fun `http and https and a slash at the end are the same feed`() {
        val forms = sameFeedAddresses("http://example.org/feed")
        assertEquals("http://example.org/feed", forms.first())
        assertEquals(
            setOf("http://example.org/feed", "http://example.org/feed/", "https://example.org/feed", "https://example.org/feed/"),
            forms.toSet(),
        )
        assertEquals(listOf("gemini://example.space/"), sameFeedAddresses("gemini://example.space/"))
    }

    @Test
    fun `one key for every way of writing the same feed`() {
        val key = sameFeedKey("https://Example.org/Show/")
        assertEquals(key, sameFeedKey("http://example.org/Show"))
        // The path keeps its case: two different files on one server stay two feeds.
        assertNotEquals(key, sameFeedKey("http://example.org/show"))
    }
}
