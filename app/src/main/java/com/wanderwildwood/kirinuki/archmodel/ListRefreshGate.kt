package com.wanderwildwood.kirinuki.archmodel

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Passes on a list's "the data changed, read it again" no more than once a second while a sync runs.
 *
 * Room tells a list to read itself again after every write to its tables, and a sync writes many
 * times a second: each time the list of feeds counted every unread article again and the article
 * list read its first hundred rows again, about a fifth of a sync's processor time on screens that
 * nobody could read that fast anyway. During a sync the first change is passed on at once, the
 * next ones within the second are folded into one a second later, and whatever is still waiting
 * when the sync ends goes at once, so nothing is missed. Outside a sync, and for a moment after
 * the reader does something (marks read, saves, plays), every change goes at once, as before.
 */
class RefreshGate(
    private val clock: () -> Long,
    private val schedule: (delayMs: Long, run: () -> Unit) -> Unit,
    private val gapMs: Long = GAP_MS,
    private val userWindowMs: Long = USER_WINDOW_MS,
) {
    private var syncs = 0
    private var lastPassed = Long.MIN_VALUE / 2
    private var userUntil = Long.MIN_VALUE / 2
    private var scheduled = false
    private val waiting = LinkedHashMap<Any, () -> Unit>()

    /** [action] for [key] (one list): now, or folded with any other waiting for the same key. */
    fun request(
        key: Any,
        action: () -> Unit,
    ) {
        val now = clock()
        val runNow: Boolean
        var scheduleIn = -1L
        synchronized(this) {
            runNow = syncs == 0 || now < userUntil || now - lastPassed >= gapMs
            if (runNow) {
                if (syncs > 0) lastPassed = now
            } else {
                waiting[key] = action
                if (!scheduled) {
                    scheduled = true
                    scheduleIn = (lastPassed + gapMs - now).coerceAtLeast(0L)
                }
            }
        }
        if (runNow) action()
        if (scheduleIn >= 0) schedule(scheduleIn) { flush(fromSchedule = true) }
    }

    fun syncStarted() {
        synchronized(this) { syncs++ }
    }

    /** The sync has ended: what is waiting goes now. */
    fun syncEnded() {
        synchronized(this) { syncs = (syncs - 1).coerceAtLeast(0) }
        flush(fromSchedule = false)
    }

    /** The reader did something: the change it makes shows at once, and so does anything waiting. */
    fun userActed() {
        synchronized(this) { userUntil = clock() + userWindowMs }
        flush(fromSchedule = false)
    }

    private fun flush(fromSchedule: Boolean) {
        val actions: List<() -> Unit>
        synchronized(this) {
            if (fromSchedule) scheduled = false
            if (waiting.isEmpty()) return
            actions = waiting.values.toList()
            waiting.clear()
            if (syncs > 0) lastPassed = clock()
        }
        actions.forEach { it() }
    }

    companion object {
        const val GAP_MS = 1_000L
        const val USER_WINDOW_MS = 2_000L
    }
}

/** The app's one gate, for every paged list. */
object ListRefresh {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val gate =
        RefreshGate(
            clock = { System.currentTimeMillis() },
            schedule = { delayMs, run ->
                scope.launch {
                    delay(delayMs)
                    run()
                }
            },
        )
}

/**
 * A paged list read through [make] (a Room paging source), whose "read it again" goes through [gate].
 * While a change is held back, a page still to be loaded is read from a new source of the same query,
 * so scrolling works on; the whole list is read again when the change is passed on.
 */
class GatedPagingSource<V : Any>(
    private val gate: RefreshGate,
    private val make: () -> PagingSource<Int, V>,
) : PagingSource<Int, V>() {
    @Volatile
    private var inner: PagingSource<Int, V> = fresh()

    init {
        registerInvalidatedCallback { inner.invalidate() }
    }

    private fun fresh(): PagingSource<Int, V> =
        make().also { source ->
            source.registerInvalidatedCallback { gate.request(this) { invalidate() } }
        }

    override val jumpingSupported: Boolean get() = inner.jumpingSupported

    override val keyReuseSupported: Boolean get() = inner.keyReuseSupported

    override fun getRefreshKey(state: PagingState<Int, V>): Int? = inner.getRefreshKey(state)

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, V> {
        if (invalid) return LoadResult.Invalid()
        val result = inner.load(params)
        if (result !is LoadResult.Invalid || invalid) return result
        val next =
            synchronized(this) {
                if (inner.invalid) fresh().also { inner = it } else inner
            }
        return next.load(params)
    }
}
