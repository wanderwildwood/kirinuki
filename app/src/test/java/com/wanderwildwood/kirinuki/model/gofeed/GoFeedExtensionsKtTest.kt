package com.wanderwildwood.kirinuki.model.gofeed

import com.wanderwildwood.kirinuki.model.ImageFromHTML
import com.wanderwildwood.kirinuki.model.MediaImage
import org.junit.Test
import java.net.URL
import kotlin.test.assertEquals

class GoFeedExtensionsKtTest {
    private val baseUrl = URL("http://test.com")

    // Essentially a test for XKCD
    @Test
    fun descriptionWithOnlyImageDoesNotReturnBlankSummaryAndGetsImageSet() {
        val expectedSummary = "[An image]"
        val html = "  <img src='http://google.com/image.png' alt='An image'/> "

        val item =
            KirinukiGoItem(
                goItem =
                    makeGoItem(
                        guid = "$baseUrl/id",
                        title = "",
                        content = html,
                        description = html,
                    ),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )

        assertEquals(
            item.thumbnail,
            ImageFromHTML(url = "http://google.com/image.png", width = null, height = null),
        )

        assertEquals(expectedSummary, item.snippet)
    }

    @Test
    fun linkFallsBackToGuidWhenGuidIsUrl() {
        val item =
            KirinukiGoItem(
                goItem =
                    makeGoItem(
                        guid = "https://example.com/article/123",
                        link = null,
                    ),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )

        assertEquals("https://example.com/article/123", item.link)
    }

    @Test
    fun linkDoesNotFallBackToGuidWhenGuidIsNonHttpUri() {
        val item =
            KirinukiGoItem(
                goItem =
                    makeGoItem(
                        guid = "urn:uuid:some-non-url-id",
                        link = null,
                    ),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )

        assertEquals(null, item.link)
    }

    @Test
    fun linkDoesNotFallBackToGuidWhenGuidIsInvalidUri() {
        // Double ## makes the fragment contain a bare '#', which is invalid in RFC 3986
        val item =
            KirinukiGoItem(
                goItem =
                    makeGoItem(
                        guid = "http://example.com/sub/##",
                        link = null,
                    ),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )

        assertEquals(null, item.link)
    }

    @Test
    fun linkIsPreferredOverGuidWhenBothPresent() {
        val item =
            KirinukiGoItem(
                goItem =
                    makeGoItem(
                        guid = "https://example.com/guid",
                        link = "https://example.com/link",
                    ),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )

        assertEquals("https://example.com/link", item.link)
    }

    @Test
    fun feedThumbnailCandidateIsPreservedEvenWhenBodyFallbackIsChosen() {
        val imageUrl = "https://example.com/feed.jpg"
        val html = "<img src='$imageUrl' alt='Article image'/>"
        val item =
            KirinukiGoItem(
                goItem =
                    makeGoItem(
                        guid = "$baseUrl/id",
                        content = html,
                        description = html,
                        extensions =
                            mapOf(
                                "media" to
                                    mapOf(
                                        "content" to
                                            listOf(
                                                GoExtension(
                                                    name = "content",
                                                    value = null,
                                                    attrs = mapOf("url" to imageUrl),
                                                    children = null,
                                                ),
                                            ),
                                    ),
                            ),
                    ),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )

        assertEquals(MediaImage(url = imageUrl), item.feedThumbnail)
        assertEquals(ImageFromHTML(url = imageUrl), item.thumbnail)
    }

    private fun itunesSummary(summary: String) =
        GoITunesItemExtension(
            author = null, block = null, duration = null, explicit = null, keywords = null,
            subtitle = null, summary = summary, image = null, isClosedCaptioned = null,
            episode = null, season = null, order = null, episodeType = null,
        )

    private val fullNotes =
        "In this episode Ada Whitlock walks the ridge trail with Tomas Reyes. " +
            "They talk about lichens, old stone walls, and why slow walks matter. " +
            "Links: the trail map, the lichen guide, and last week's episode."

    @Test
    fun longItunesSummaryWinsOverShortDescription() {
        val item =
            KirinukiGoItem(
                goItem = makeGoItem(description = "A walk on the ridge.", iTunesExt = itunesSummary(fullNotes)),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )
        assertEquals(fullNotes, item.content)
    }

    @Test
    fun longDescriptionWinsOverShortContentEncoded() {
        val item =
            KirinukiGoItem(
                goItem = makeGoItem(content = "<p>A walk on the ridge.</p>", description = "<p>$fullNotes</p>"),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )
        assertEquals("<p>$fullNotes</p>", item.content)
    }

    @Test
    fun contentEncodedKeptWhenOthersAreOnlySlightlyLonger() {
        val html = "<p><b>Ridge walk.</b> $fullNotes</p>"
        val item =
            KirinukiGoItem(
                goItem = makeGoItem(content = html, description = "$fullNotes Thanks for listening."),
                feedBaseUrl = baseUrl,
                feedAuthor = null,
            )
        assertEquals(html, item.content)
    }

    @Test
    fun noTextAtAllGivesEmptyContent() {
        val item = KirinukiGoItem(goItem = makeGoItem(guid = "x"), feedBaseUrl = baseUrl, feedAuthor = null)
        assertEquals("", item.content)
    }

    @Test
    fun plainTextNotesKeepTheirParagraphs() {
        assertEquals(
            "<p>Ada &amp; Tomas<br>walk on.</p><p>Two &gt; one</p>",
            paragraphed("Ada & Tomas\nwalk on.\n\n  \nTwo > one\n"),
        )
    }

    @Test
    fun htmlAndSingleLineNotesAreLeftAsTheyCame() {
        assertEquals("<p>One</p>\n<p>Two</p>", paragraphed("<p>One</p>\n<p>Two</p>"))
        assertEquals("One line & more", paragraphed("One line & more"))
    }
}
