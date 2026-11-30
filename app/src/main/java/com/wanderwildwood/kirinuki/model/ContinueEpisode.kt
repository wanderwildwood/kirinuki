package com.wanderwildwood.kirinuki.model

/** An episode's title and its show's name, as the Continue section needs them. */
data class ContinueEpisode(
    val id: Long,
    val title: String,
    val feedTitle: String,
)
