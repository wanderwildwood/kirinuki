package com.wanderwildwood.kirinuki.ui.article

import com.wanderwildwood.kirinuki.net.isSmolnetUrl
import com.wanderwildwood.kirinuki.net.isWebUrl
import com.wanderwildwood.kirinuki.ui.webpage.samePage

/** Where a link pressed inside a story leads. */
internal sealed interface StoryLink {
    /** A capsule, for the capsule reader. */
    data class Capsule(
        val url: String,
    ) : StoryLink

    /** A web page, for the page reader. */
    data class Page(
        val url: String,
    ) : StoryLink

    /** Another place in this same story: the list item it is drawn in. */
    data class Place(
        val item: Int,
    ) : StoryLink

    /** An address Feeds has no reader for. */
    data object Nowhere : StoryLink
}

/**
 * Sorts out a link pressed in a story. [index] is the block that carries the link's fragment, when
 * the story has one. A footnote is a link into the story itself, and may be written against the
 * page ([articleLink]) or, where the feed gave only the fragment, against the feed's own address
 * ([feedUrl]), which is what a feed's links are resolved against.
 */
internal fun storyLink(
    url: String,
    index: Int?,
    articleLink: String?,
    feedUrl: String?,
): StoryLink {
    if (isSmolnetUrl(url)) return StoryLink.Capsule(url)
    if (!isWebUrl(url)) return StoryLink.Nowhere
    val intoFeed = '#' in url && feedUrl != null && samePage(url, feedUrl)
    val intoStory = intoFeed || (articleLink != null && samePage(url, articleLink))
    return when {
        // The title is the list's first item, so the blocks are one further on.
        index != null && intoStory -> StoryLink.Place(index + 1)
        // A place the feed's text left out: it is on the story's page, not in the feed's file.
        intoFeed ->
            if (articleLink != null && isWebUrl(articleLink)) {
                StoryLink.Page(articleLink.substringBefore('#') + "#" + url.substringAfter('#'))
            } else {
                StoryLink.Nowhere
            }
        else -> StoryLink.Page(url)
    }
}
