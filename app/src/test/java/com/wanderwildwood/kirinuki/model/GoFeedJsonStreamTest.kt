package com.wanderwildwood.kirinuki.model

import com.wanderwildwood.kirinuki.model.gofeed.GoFeedAdapter
import org.junit.Test
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Go parser's JSON read item by item, as a sync reads it (the native parser is not needed). */
class GoFeedJsonStreamTest {
    private val adapter = GoFeedAdapter()
    private val url = URL("https://example.com/feed.xml")

    private fun feedOf(json: String) = adapter.parsedFeedOfJson(url, json.toByteArray(Charsets.UTF_8))

    @Test
    fun eachItemIsMadeOnceAsItIsRead() {
        val seen = mutableListOf<String?>()
        val read =
            adapter.feedOfJson<String>(
                """{"title":"Ridge Radio","items":[{"title":"One","guid":"1"},{"title":"Two","guid":"2"},{"title":"Three","guid":"3"}]}"""
                    .toByteArray(),
            ) { seen += it.guid; it.guid }
        assertEquals(listOf<String?>("1", "2", "3"), seen.toList())
        assertEquals(listOf("1", "2", "3"), read?.second?.toList())
        assertEquals("Ridge Radio", read?.first?.title)
        assertNull(read?.first?.items)
    }

    @Test
    fun theFeedsOwnFieldsAreKeptWhereverTheyStand() {
        val feed =
            feedOf(
                """{"items":[{"title":"Episode 1","guid":"e1","link":"/e1"}],
                   "title":"Ridge Radio","description":"Walks on the ridge","link":"https://example.com/",
                   "image":{"url":"/cover.png","title":"cover"},"feedType":"rss","feedVersion":"2.0"}""",
            )!!
        assertEquals("Ridge Radio", feed.title)
        assertEquals("Walks on the ridge", feed.description)
        assertEquals("https://example.com/", feed.home_page_url)
        assertEquals("https://example.com/cover.png", feed.icon)
        assertEquals(url.toString(), feed.feed_url)
        assertEquals(1, feed.items?.size)
        // A guid that is not a link is made one against the feed, as before.
        assertEquals("https://example.com/e1", feed.items?.first()?.id)
        assertEquals("https://example.com/e1", feed.items?.first()?.url)
    }

    @Test
    fun theFeedsAuthorStandsInForAnItemsOwn() {
        val feed =
            feedOf(
                """{"items":[{"guid":"a","author":{"name":"Tomas Reyes"}},{"guid":"b"}],
                   "author":{"name":"Ada Whitlock"}}""",
            )!!
        assertEquals("Ada Whitlock", feed.author?.name)
        assertEquals(listOf("Tomas Reyes", "Ada Whitlock"), feed.items?.map { it.author?.name })
    }

    @Test
    fun noFeedAuthorLeavesItemsWithoutOne() {
        val feed = feedOf("""{"title":"t","items":[{"guid":"a"}]}""")!!
        assertNull(feed.items?.single()?.author)
    }

    @Test
    fun aNullFeedIsNoFeed() {
        assertNull(feedOf("null"))
    }

    @Test
    fun nullItemsAreLeftOutAndMissingItemsStayNull() {
        assertEquals(listOf("https://example.com/a", "https://example.com/b"), feedOf("""{"items":[null,{"guid":"a"},null,{"guid":"b"}]}""")?.items?.map { it.id })
        assertEquals(emptyList<ParsedArticle>(), feedOf("""{"title":"t","items":[]}""")?.items)
        assertNull(feedOf("""{"title":"t","items":null}""")?.items)
        assertNull(feedOf("""{"title":"t"}""")?.items)
    }

    @Test
    fun oddTokensAndTextComeThroughAsTheyAre() {
        val feed =
            feedOf(
                """{"title":"Caf\u00e9 \u003cnotes\u003e","unknownNumber":12.5,"unknownBool":true,"unknownNull":null,
                   "custom":{"k":"v"},
                   "items":[{"guid":"ü-1","title":"Grüße – 東京","unknown":[1,2,{"x":false}],"categories":["a","b"],
                     "enclosures":[{"url":"https://example.com/a.mp3","length":"123","type":"audio/mpeg"}]}]}""",
            )!!
        assertEquals("Café <notes>", feed.title)
        val item = feed.items!!.single()
        assertEquals("https://example.com/ü-1", item.id)
        assertEquals("Grüße – 東京", item.title)
        assertEquals(listOf("a", "b"), item.tags)
        assertEquals(123L, item.attachments?.firstOrNull()?.size_in_bytes)
    }
}
