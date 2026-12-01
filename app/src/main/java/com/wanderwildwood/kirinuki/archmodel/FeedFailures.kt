package com.wanderwildwood.kirinuki.archmodel

import android.app.Application
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Why a feed's last fetch failed, the server's code if it answered, and when (epoch ms). */
data class FeedFailure(
    val kind: FailKind,
    val code: Int,
    val at: Long,
)

/**
 * The last failed fetch of each feed, until it is next fetched cleanly: so the feed's own page
 * can say why it is empty or old, after the line above the list has gone. Kept in memory and in
 * the app's preferences, not in the database: it is a note about the last try, not the feed.
 */
class FeedFailures(
    application: Application,
) {
    private val prefs by lazy { application.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private val _all by lazy { MutableStateFlow(readAll()) }

    /** Every feed whose last fetch failed, by feed id. */
    val all: StateFlow<Map<Long, FeedFailure>> get() = _all.asStateFlow()

    private fun readAll(): Map<Long, FeedFailure> =
        prefs.all
            .mapNotNull { (key, value) ->
                val id = key.toLongOrNull() ?: return@mapNotNull null
                val failure = (value as? String)?.let(::decodeFeedFailure) ?: return@mapNotNull null
                id to failure
            }.toMap()

    fun failed(
        feedId: Long,
        failure: SyncFailure,
        at: Long = System.currentTimeMillis(),
    ) {
        val kept = FeedFailure(failure.kind, failure.code, at)
        _all.update { it + (feedId to kept) }
        prefs.edit().putString(feedId.toString(), encodeFeedFailure(kept)).apply()
    }

    fun fetched(feedId: Long) {
        if (!_all.value.containsKey(feedId)) return
        _all.update { it - feedId }
        prefs.edit().remove(feedId.toString()).apply()
    }

    private companion object {
        const val PREFS = "feed_failures"
    }
}

/** "KIND|code|at", read back by [decodeFeedFailure]. */
internal fun encodeFeedFailure(failure: FeedFailure): String = "${failure.kind.name}|${failure.code}|${failure.at}"

/** Null for anything not written by [encodeFeedFailure]; a kind this version does not know reads as OTHER. */
internal fun decodeFeedFailure(text: String): FeedFailure? {
    val parts = text.split('|')
    if (parts.size != 3) return null
    val kind = FailKind.entries.firstOrNull { it.name == parts[0] } ?: FailKind.OTHER
    val code = parts[1].toIntOrNull() ?: return null
    val at = parts[2].toLongOrNull() ?: return null
    return FeedFailure(kind, code, at)
}
