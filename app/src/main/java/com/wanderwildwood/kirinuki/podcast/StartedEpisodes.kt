package com.wanderwildwood.kirinuki.podcast

/** An episode with a place saved in it: started, not heard to the end. */
data class StartedEpisode(
    val itemId: Long,
    val positionMs: Long,
    val durationMs: Long,
    /** When the place was last saved, in epoch milliseconds. 0 for a place saved before that was written down. */
    val savedAt: Long,
)

/**
 * What the episode store holds, as its preferences file keeps it, read as the episodes that
 * were started and not finished, most recently stopped first. Episodes saved before the time
 * was written down come after every dated one, the higher item id (the newer episode) first.
 *
 * Whether the episode is still there, and whether it was marked played by hand, is for the
 * database to say; this only knows what the preferences know.
 */
fun startedEpisodes(prefs: Map<String, *>): List<StartedEpisode> =
    prefs.keys
        .mapNotNull { key ->
            if (!key.startsWith(EpisodeStore.POSITION)) return@mapNotNull null
            val id = key.removePrefix(EpisodeStore.POSITION).toLongOrNull() ?: return@mapNotNull null
            val position = (prefs[key] as? Long) ?: return@mapNotNull null
            if (position <= 0L) return@mapNotNull null
            if (prefs[EpisodeStore.FINISHED + id] == true) return@mapNotNull null
            StartedEpisode(
                itemId = id,
                positionMs = position,
                durationMs = (prefs[EpisodeStore.DURATION + id] as? Long) ?: 0L,
                savedAt = (prefs[EpisodeStore.POSITION_AT + id] as? Long) ?: 0L,
            )
        }.sortedWith(compareByDescending<StartedEpisode> { it.savedAt }.thenByDescending { it.itemId })

/** One row of the Continue section. */
data class ContinueItem(
    val itemId: Long,
    val title: String,
    val feedTitle: String,
    val positionMs: Long,
    val durationMs: Long,
)

/**
 * The started episodes that the database still has as unplayed audio, in the order they were
 * stopped. An episode with a saved place that was since marked played, blocked or deleted
 * is not in [rows], so it drops out here.
 */
fun continueItems(
    started: List<StartedEpisode>,
    rows: List<com.wanderwildwood.kirinuki.model.ContinueEpisode>,
): List<ContinueItem> {
    val byId = rows.associateBy { it.id }
    return started.mapNotNull { s ->
        val row = byId[s.itemId] ?: return@mapNotNull null
        ContinueItem(
            itemId = s.itemId,
            title = row.title,
            feedTitle = row.feedTitle,
            positionMs = s.positionMs,
            durationMs = s.durationMs,
        )
    }
}

/** "12:05", or "1:02:05" past the hour. */
fun clockText(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) {
        "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "$m:${s.toString().padStart(2, '0')}"
    }
}
