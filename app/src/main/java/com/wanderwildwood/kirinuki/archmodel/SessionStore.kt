package com.wanderwildwood.kirinuki.archmodel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

class SessionStore {
    private val _resumeTime = MutableStateFlow(Instant.EPOCH)

    /**
     * Observe this value in compose to get actions to happen when the
     * activity returns to the foreground
     */
    val resumeTime: StateFlow<Instant> = _resumeTime.asStateFlow()

    fun setResumeTime(instant: Instant) {
        _resumeTime.update {
            instant
        }
    }

    private val _expandedTags = MutableStateFlow(emptySet<String>())
    val expandedTags: StateFlow<Set<String>> = _expandedTags.asStateFlow()

    fun toggleTagExpansion(tag: String) {
        _expandedTags.update {
            if (tag in expandedTags.value) {
                _expandedTags.value - tag
            } else {
                _expandedTags.value + tag
            }
        }
    }

    private val _syncWorkerRunning = MutableStateFlow(false)
    val syncWorkerRunning: StateFlow<Boolean> = _syncWorkerRunning.asStateFlow()

    fun setSyncWorkerRunning(running: Boolean) {
        _syncWorkerRunning.update {
            running
        }
    }

    private val _syncOutcome = MutableStateFlow<SyncOutcome?>(null)

    /** How the last sync of the feeds went; a new object each time, so a pull can tell its own. */
    val syncOutcome: StateFlow<SyncOutcome?> = _syncOutcome.asStateFlow()

    fun setSyncOutcome(outcome: SyncOutcome) {
        _syncOutcome.value = outcome
    }

    private val _syncProgress = MutableStateFlow<SyncProgress?>(null)

    /** How far the sync running now has got; null when none is running. */
    val syncProgress: StateFlow<SyncProgress?> = _syncProgress.asStateFlow()

    fun setSyncProgress(progress: SyncProgress?) {
        _syncProgress.value = progress
    }
}

/** A sync under way: [done] of [total] feeds dealt with. */
data class SyncProgress(val done: Int, val total: Int)

/** What a sync of the feeds did: [tried] feeds asked for, [failed] of them not got, [ok] if it ran through. */
class SyncOutcome(
    val tried: Int,
    val failed: Int,
    val ok: Boolean = true,
    /** Titles of the feeds that were not got, so a pull can name them. */
    val failedTitles: List<String> = emptyList(),
    /** Why each of those was not got, so a line can say more than "could not fetch". */
    val failures: List<SyncFailure> = emptyList(),
    /** Feeds dealt with, got or not. Short of [tried] only when the sync was stopped part-way. */
    val done: Int = tried,
    /** Stopped part-way, by the system or the app going away: the feeds not reached were not tried. */
    val interrupted: Boolean = false,
    /** When it ended, epoch ms: a line shown well after says when. */
    val at: Long = System.currentTimeMillis(),
)

/** Why a feed was not got, in the few ways a reader can act on. */
enum class FailKind {
    NO_CONNECTION,
    SERVER_ANSWERED,
    NOT_A_FEED,
    SIGN_IN_REFUSED,
    OTHER,
    NOT_HOME_NETWORK,
    /** The server was reached and then went quiet for longer than the app waits. */
    TIMED_OUT,
    /** The download began and stopped before the end: the connection dropped or was reset. */
    BROKE_OFF,
    /** More than the most the app reads for one feed. */
    TOO_LARGE,
}

/**
 * One feed that was not got: its name, why, and the server's code when it answered with one.
 * [feedId] is 0 where there is no one feed behind it (the reading server).
 */
data class SyncFailure(val title: String, val kind: FailKind, val code: Int = 0, val feedId: Long = 0L)

/**
 * One ask for the feeds can take two passes: the one running when it was made, and a follow-up
 * for the feeds that pass did not fetch. The line says how the whole ask went, so the follow-up's
 * [later] is added to the [earlier] pass's outcome rather than put in its place. A feed that
 * failed in the earlier pass stays failed unless the later one tried it again ([laterTried], by
 * feed id): then only how it went the second time counts.
 */
fun mergedOutcome(
    earlier: SyncOutcome,
    later: SyncOutcome,
    laterTried: Set<Long>,
): SyncOutcome {
    val (retried, kept) = earlier.failures.partition { it.feedId != 0L && it.feedId in laterTried }
    val keptTitles = earlier.failedTitles.toMutableList()
    retried.forEach { keptTitles.remove(it.title) }
    // A pass stopped part-way tried only the feeds it reached; the follow-up asks for the rest.
    val earlierTried = if (earlier.interrupted) earlier.done else earlier.tried
    return SyncOutcome(
        tried = (earlierTried - retried.size).coerceAtLeast(0) + later.tried,
        failed = (earlier.failed - retried.size).coerceAtLeast(0) + later.failed,
        ok = later.ok && (earlier.ok || earlier.interrupted),
        failedTitles = keptTitles + later.failedTitles,
        failures = kept + later.failures,
        done = (earlier.done - retried.size).coerceAtLeast(0) + later.done,
        interrupted = later.interrupted,
        at = later.at,
    )
}
