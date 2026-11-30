package com.wanderwildwood.kirinuki.archmodel

/**
 * What the main page lists: the podcasts, the reading (articles, folders), or both.
 * Settings > Main page shows. Everything until the reader says otherwise.
 */
enum class MainPageShows(
    val showsPodcasts: Boolean,
    val showsArticles: Boolean,
) {
    EVERYTHING(showsPodcasts = true, showsArticles = true),
    PODCASTS(showsPodcasts = true, showsArticles = false),
    ARTICLES(showsPodcasts = false, showsArticles = true),
    ;

    /** The next choice in the order the settings row walks them. */
    fun next(): MainPageShows = entries[(ordinal + 1) % entries.size]
}

fun mainPageShowsFromString(value: String?): MainPageShows =
    MainPageShows.entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: MainPageShows.EVERYTHING
