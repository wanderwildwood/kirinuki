package com.wanderwildwood.kirinuki.model.opml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpmlOutlineTest {
    @Test
    fun xmlUrlIsFoundInAnyCaseAndTrimmed() {
        assertEquals(
            OutlinePick.Feed("https://example.org/walks.xml"),
            pickOutlineAddress(mapOf("text" to "Walks", "xmlurl" to "  https://example.org/walks.xml  ")),
        )
    }

    @Test
    fun podcastSchemesAreTurnedIntoWebAddresses() {
        assertEquals(OutlinePick.Feed("http://example.org/rivers.xml"), pickOutlineAddress(mapOf("xmlurl" to "itpc://example.org/rivers.xml")))
        assertEquals(OutlinePick.Feed("https://example.org/tides"), pickOutlineAddress(mapOf("xmlurl" to "feed:https://example.org/tides")))
    }

    @Test
    fun urlIsTakenWhenThereIsNoXmlUrl() {
        assertEquals(OutlinePick.Feed("https://example.org/moss.xml"), pickOutlineAddress(mapOf("url" to "https://example.org/moss.xml")))
        assertEquals(OutlinePick.Feed("https://example.org/moss.xml"), pickOutlineAddress(mapOf("type" to "RSS", "url" to "https://example.org/moss.xml")))
        // A link to a page, or another OPML file, is not a feed: read as a folder, as before.
        assertNull(pickOutlineAddress(mapOf("type" to "link", "url" to "https://example.org/about")))
        assertNull(pickOutlineAddress(mapOf("type" to "include", "url" to "https://example.org/more.opml")))
        // Nor is an address no feed can be fetched from.
        assertNull(pickOutlineAddress(mapOf("url" to "mailto:ada@example.org")))
    }

    @Test
    fun anOutlineWithNoAddressIsAFolder() {
        assertNull(pickOutlineAddress(mapOf("text" to "Podcasts")))
        assertNull(pickOutlineAddress(mapOf("text" to "Podcasts", "xmlurl" to "")))
    }

    @Test
    fun anAddressNoFeedCanComeFromIsSaidWhy() {
        assertEquals(
            OutlinePick.Unusable(SkippedOutline("file:///sdcard/show.xml", OpmlSkipWhy.NOT_A_WEB_ADDRESS)),
            pickOutlineAddress(mapOf("xmlurl" to " file:///sdcard/show.xml")),
        )
    }

    @Test
    fun theFallbackFindsOutlinesTheOldOneMissed() {
        val broken =
            """
            <opml><body>
              <outline text="Walks & Talks" xmlUrl="https://example.org/walks.xml"/>
              <outline text='Rivers' xmlUrl='https://example.org/rivers.xml'></outline>
              <outline
                  text="Moss"
                  XMLURL="https://example.org/moss.xml?a=1&amp;b=2"
                  type="rss">
              </outline>
              <outline text="Folder"><outline text="Tides" xmlUrl="itpc://example.org/tides.xml" />
            </body>
            """.trimIndent()
        val rebuilt = fallbackOpml(broken)
        val addresses = Regex("xmlUrl=\"([^\"]*)\"").findAll(rebuilt).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf(
                "https://example.org/walks.xml",
                "https://example.org/rivers.xml",
                "https://example.org/moss.xml?a=1&amp;b=2",
                "itpc://example.org/tides.xml",
            ),
            addresses,
        )
        // What is built is well-formed: the stray & in the old file's names is gone with the names.
        assertEquals(false, rebuilt.contains("& "))
    }
}
