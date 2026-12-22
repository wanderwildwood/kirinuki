package com.wanderwildwood.kirinuki.ui.article

import org.junit.Test
import kotlin.test.assertEquals

class StoryLinkTest {
    private val story = "https://example.org/a-walk"
    private val feed = "https://example.org/feed.xml"

    private fun pressed(
        url: String,
        index: Int? = null,
        articleLink: String? = story,
    ) = storyLink(url, index, articleLink, feed)

    @Test
    fun `a web address opens in the page reader`() {
        assertEquals(StoryLink.Page("https://example.org/the-rain"), pressed("https://example.org/the-rain"))
        assertEquals(StoryLink.Page("http://example.net/#top"), pressed("http://example.net/#top"))
    }

    @Test
    fun `another page's fragment is not a place in this story`() {
        assertEquals(StoryLink.Page("https://example.org/the-rain#fn-1"), pressed("https://example.org/the-rain#fn-1", index = 4))
    }

    @Test
    fun `a capsule opens in the capsule reader`() {
        assertEquals(StoryLink.Capsule("gemini://example.space/"), pressed("gemini://example.space/"))
        assertEquals(StoryLink.Capsule("gopher://example.space/"), pressed("gopher://example.space/", articleLink = null))
    }

    @Test
    fun `a footnote is a place in the story, past its title`() {
        assertEquals(StoryLink.Place(8), pressed("$story#fn-1", index = 7))
        assertEquals(StoryLink.Place(8), pressed("$feed#fn-1", index = 7))
        assertEquals(StoryLink.Place(8), pressed("$feed#fn-1", index = 7, articleLink = null))
    }

    @Test
    fun `a footnote the feed left out is on the story's page`() {
        assertEquals(StoryLink.Page("$story#fn-1"), pressed("$feed#fn-1"))
        assertEquals(StoryLink.Page("$story#fn-1"), pressed("$story#fn-1"))
        assertEquals(StoryLink.Nowhere, pressed("$feed#fn-1", articleLink = null))
    }

    @Test
    fun `anything else leads nowhere`() {
        assertEquals(StoryLink.Nowhere, pressed("mailto:ada@example.org"))
        assertEquals(StoryLink.Nowhere, pressed("#fn-1", index = 7))
    }
}
