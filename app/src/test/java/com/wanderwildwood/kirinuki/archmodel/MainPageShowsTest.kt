package com.wanderwildwood.kirinuki.archmodel

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MainPageShowsTest {
    @Test
    fun everythingIsTheDefaultAndShowsBothKinds() {
        assertEquals(MainPageShows.EVERYTHING, mainPageShowsFromString(null))
        assertEquals(MainPageShows.EVERYTHING, mainPageShowsFromString("nonsense"))
        assertTrue(MainPageShows.EVERYTHING.showsPodcasts)
        assertTrue(MainPageShows.EVERYTHING.showsArticles)
    }

    @Test
    fun podcastsOnlyLeavesTheArticlesOut() {
        val shows = mainPageShowsFromString("podcasts")
        assertTrue(shows.showsPodcasts)
        assertFalse(shows.showsArticles)
    }

    @Test
    fun articlesOnlyLeavesThePodcastsOutAndReadsAnyCase() {
        val shows = mainPageShowsFromString("ARTICLES")
        assertFalse(shows.showsPodcasts)
        assertTrue(shows.showsArticles)
    }

    @Test
    fun theRowWalksThroughAllThreeAndBackAround() {
        assertEquals(MainPageShows.PODCASTS, MainPageShows.EVERYTHING.next())
        assertEquals(MainPageShows.ARTICLES, MainPageShows.PODCASTS.next())
        assertEquals(MainPageShows.EVERYTHING, MainPageShows.ARTICLES.next())
    }

    @Test
    fun theSavedNameComesBackAsTheSameChoice() {
        MainPageShows.entries.forEach {
            assertEquals(it, mainPageShowsFromString(it.name.lowercase()))
        }
    }
}
