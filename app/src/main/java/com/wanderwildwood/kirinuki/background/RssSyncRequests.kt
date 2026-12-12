package com.wanderwildwood.kirinuki.background

import com.wanderwildwood.kirinuki.db.room.ID_UNSET

/**
 * One ask for the feeds to be fetched: all of them ([feedId] unset, [feedTag] empty), one feed,
 * or one tag. [staleBefore] (epoch ms, 0 for none) leaves out every feed fetched since then:
 * a pass that follows a running one fetches only what that one did not. [follows] (epoch ms, 0 for
 * none) is when the pass this one follows began: its outcome is added to that pass's, so the line
 * says how the whole ask went.
 */
data class SyncRequest(
    val feedId: Long = ID_UNSET,
    val feedTag: String = "",
    val forceNetwork: Boolean = false,
    val userInitiated: Boolean = false,
    val staleBefore: Long = 0L,
    val follows: Long = 0L,
) {
    val isAllFeeds: Boolean get() = feedId == ID_UNSET && feedTag.isEmpty()

    fun sameScopeAs(other: SyncRequest): Boolean = feedId == other.feedId && feedTag == other.feedTag
}

/**
 * Two asks made into one: the same feeds if both asked for the same ones, else every feed;
 * the network forced if either forced it. A feed left out by one is left out only if both
 * leave it out.
 */
fun mergedRequest(
    earlier: SyncRequest?,
    later: SyncRequest,
): SyncRequest {
    if (earlier == null) return later
    val scope = if (earlier.sameScopeAs(later)) earlier else SyncRequest()
    return SyncRequest(
        feedId = scope.feedId,
        feedTag = scope.feedTag,
        forceNetwork = earlier.forceNetwork || later.forceNetwork,
        userInitiated = earlier.userInitiated || later.userInitiated,
        staleBefore =
            if (earlier.staleBefore > 0L && later.staleBefore > 0L) {
                minOf(earlier.staleBefore, later.staleBefore)
            } else {
                0L
            },
        follows = maxOf(earlier.follows, later.follows),
    )
}

/**
 * The one-off sync of the feeds runs as a single job, and scheduling that job again stops the
 * one running: a podcast added, an import, or a refresh on another page used to cut a long
 * sync off part-way and report every feed it had not reached as failed. So while one runs, a
 * new ask is kept here instead, and asked again once it ends -- for the feeds that pass did not
 * fetch, so a feed added meanwhile is still fetched and nothing is fetched twice.
 */
object RssSyncRequests {
    private var running: SyncRequest? = null
    private var runningSince: Long = 0L
    private var wanted: SyncRequest? = null

    /** A one-off sync has begun, at [now]. */
    @Synchronized
    fun started(
        request: SyncRequest,
        now: Long,
    ) {
        running = request
        runningSince = now
    }

    /**
     * [request] is to run now if nothing runs, and then counts as running from [now] at once: before its
     * service has even started, so a second Sync tapped in between waits for it too instead of starting a
     * second pass. False: a sync is running, and this is kept for after it.
     */
    @Synchronized
    fun claim(
        request: SyncRequest,
        now: Long,
    ): Boolean {
        if (running == null) {
            running = request
            runningSince = now
            return true
        }
        wanted = mergedRequest(wanted, request)
        return false
    }

    /** Whether [request] may be scheduled now. False: a sync is running, and this is kept for after it. */
    @Synchronized
    fun offer(request: SyncRequest): Boolean {
        if (running == null) return true
        wanted = mergedRequest(wanted, request)
        return false
    }

    /**
     * The running sync has ended (run through or stopped). Gives back what was asked meanwhile, if
     * anything, limited to the feeds not fetched since that sync began.
     */
    @Synchronized
    fun finished(): SyncRequest? {
        val since = runningSince
        val next = wanted
        running = null
        wanted = null
        return next?.let { followUp(it, since) }
    }

    @Synchronized
    fun isRunning(): Boolean = running != null

    /** [wanted], kept to the feeds not fetched since [since]: those the pass that just ended did fetch are left. */
    internal fun followUp(
        wanted: SyncRequest,
        since: Long,
    ): SyncRequest =
        wanted.copy(
            staleBefore = if (wanted.staleBefore > 0L) minOf(wanted.staleBefore, since) else since,
            follows = since,
        )

    /** For tests: back to nothing running and nothing asked. */
    @Synchronized
    internal fun reset() {
        running = null
        runningSince = 0L
        wanted = null
    }
}
