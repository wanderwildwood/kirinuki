package com.wanderwildwood.kirinuki.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.archmodel.FailKind
import com.wanderwildwood.kirinuki.archmodel.FeedFailure
import com.wanderwildwood.kirinuki.archmodel.SyncFailure
import com.wanderwildwood.kirinuki.archmodel.SyncOutcome
import com.wanderwildwood.kirinuki.archmodel.SyncProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the line above a list says once a swipe down at its top has fetched the feeds again:
 * "Syncing… 3 of 30" while it runs, then "Up to date" or what went wrong, until the next press.
 * A sync nobody pulled for -- an import, a feed added, the schedule -- reads the same way.
 */
sealed interface Pulled {
    /** Under way: [done] of [total] feeds dealt with, when that is known yet ([total] above 0). */
    data class Syncing(val done: Int = 0, val total: Int = 0) : Pulled
    data object UpToDate : Pulled
    /** Asked for, and not begun yet: the phone holds a job back until it has a network, or while it saves battery. */
    data object NotStarted : Pulled
    /** Every feed asked for failed. */
    data object Unreachable : Pulled
    /** Stopped part-way, after [done] of [tried]: not a failure of the feeds it did not reach. */
    data class Interrupted(val done: Int, val tried: Int) : Pulled
    /** Exactly one feed failed, and the reason is known. */
    data class OneFailed(val failure: SyncFailure) : Pulled
    /** Some did, some did not; [failures] says why, where it is known. */
    data class SomeFailed(val titles: List<String>, val failures: List<SyncFailure> = emptyList()) : Pulled
}

/** What a finished sync, which left [outcome] behind (null: nothing did), has to say to the one who pulled. */
fun pulledAfter(outcome: SyncOutcome?): Pulled = when {
    outcome == null -> Pulled.NotStarted
    outcome.interrupted -> Pulled.Interrupted(outcome.done, outcome.tried)
    outcome.ok && outcome.failures.size == 1 && outcome.failed == 1 -> Pulled.OneFailed(outcome.failures.single())
    !outcome.ok -> Pulled.Unreachable
    // Every feed failed. Only when none of them could be connected to is it the connection;
    // when the feeds failed for their own reasons, those are named, as for any other sync.
    outcome.tried > 0 && outcome.failed >= outcome.tried &&
        (outcome.failures.isEmpty() || outcome.failures.all { it.kind == FailKind.NO_CONNECTION }) -> Pulled.Unreachable
    outcome.failed > 0 -> Pulled.SomeFailed(outcome.failedTitles, outcome.failures)
    else -> Pulled.UpToDate
}

/** How many failed feeds the line names before it says "and N more". */
private const val PULLED_NAMES_SHOWN = 3

/**
 * How long a pull waits for the sync to begin before the line says it has not. It keeps
 * waiting after that: a podcast library can take minutes, and the line says how it ended.
 */
const val PULL_START_MS = 10_000L

/** The count on the line moves at most this often: each change is a redraw of the whole panel. */
const val PULL_PROGRESS_EVERY_MS = 2_000L

/** A result shown this long after its sync ended says when it ended. */
const val PULL_STALE_MS = 60_000L

class PullState internal constructor(
    private val scope: CoroutineScope,
    private val refresh: () -> Unit,
    private val outcome: StateFlow<SyncOutcome?>,
    private val running: StateFlow<Boolean>,
    private val progress: StateFlow<SyncProgress?>,
) {
    var pulled by mutableStateOf<Pulled?>(null)
        private set

    /** When the sync behind [pulled] ended, when that was long enough ago to be worth saying. */
    var pulledAt by mutableStateOf<Long?>(null)
        private set
    private var job: Job? = null
    private var reported: Job? = null

    /** Whether [job] is following a sync somebody else started, rather than a pull. */
    private var watching = false

    /**
     * A sync that nobody pulled for -- the refresh button, a feed just added, the schedule --
     * says how it went the same way, once it has finished. Each outcome is said once:
     * wherever the screen was when it arrived.
     */
    fun finished(done: SyncOutcome?) {
        if (done == null || done === lastReported || job?.isActive == true) return
        show(done)
    }

    /** Runs the same sync as the refresh button, and reports it. A second pull meanwhile is the same pull. */
    fun pull() {
        if (job?.isActive == true) {
            // A sync nobody pulled for is running and the line is counting it: this ask waits for
            // it and then fetches what it did not, and the line goes on to say how both went.
            // Not begun yet: asked again, in case what held it back has passed. The same pull still.
            if (watching || pulled == Pulled.NotStarted) refresh()
            return
        }
        reported?.cancel()
        pullAskedAt = System.currentTimeMillis()
        val before = outcome.value
        watching = false
        job = scope.launch {
            pulled = Pulled.Syncing()
            pulledAt = null
            refresh()
            val started = withTimeoutOrNull(PULL_START_MS) {
                combine(running, outcome) { r, o -> r || o !== before }.first { it }
            }
            if (started == null) pulled = Pulled.NotStarted
            untilEnded { it !== before }?.let { show(it) }
        }
    }

    /**
     * A sync has begun that this line is not following yet: one nobody pulled for here (an
     * import, a feed added, the schedule, a pull on another page), or the pass that follows one.
     * The line counts it and then says how it ended, as it does for a pull. The count still moves
     * at most every [PULL_PROGRESS_EVERY_MS].
     */
    internal fun syncBegan() {
        if (job?.isActive == true) return
        val before = outcome.value
        val shown = pulled
        reported?.cancel()
        watching = true
        job = scope.launch {
            pulled = progress.value?.takeIf { it.total > 0 }?.let { Pulled.Syncing(it.done, it.total) } ?: Pulled.Syncing()
            pulledAt = null
            val ended = untilEnded(orWhenStopped = true) { it !== before }
            val latest = outcome.value
            when {
                ended != null -> show(ended)
                // It ended before this saw it begin: what it left is still to be said.
                latest != null && latest !== lastReported -> show(latest)
                // It ended with nothing to add (a follow-up with nothing left to fetch): the line as it was.
                shown != null && lastReported != null -> show(lastReported!!)
                else -> {
                    pulled = null
                    pulledAt = null
                }
            }
        }
    }

    /**
     * A pull asked for before this page was left and not yet answered: its count, and then how it
     * ended, are shown here now -- straight away if it ended while the page was away.
     */
    internal fun resume() {
        if (pullAskedAt == 0L || job?.isActive == true) return
        job = scope.launch {
            pulled =
                when {
                    running.value -> Pulled.Syncing()
                    System.currentTimeMillis() - pullAskedAt > PULL_START_MS -> Pulled.NotStarted
                    else -> Pulled.Syncing()
                }
            untilEnded { it !== lastReported }?.let { show(it) }
        }
    }

    /**
     * Keeps the line's count up to date until a sync leaves an outcome that [isNew] says is the
     * one waited for. The count changes at most once every [PULL_PROGRESS_EVERY_MS]: the flow
     * keeps only its latest value while this waits, so a fast run of feeds is one redraw.
     * [orWhenStopped]: also stop, with null, when no sync is running any more and none left one.
     */
    private suspend fun untilEnded(
        orWhenStopped: Boolean = false,
        isNew: (SyncOutcome) -> Boolean,
    ): SyncOutcome? =
        coroutineScope {
            val counting =
                launch {
                    progress.collect { p ->
                        if (p != null && p.total > 0) {
                            pulled = Pulled.Syncing(p.done, p.total)
                            delay(PULL_PROGRESS_EVERY_MS)
                        }
                    }
                }
            val done =
                if (orWhenStopped) {
                    combine(running, outcome) { r, o -> r to o }
                        .first { (r, o) -> (o != null && isNew(o)) || !r }
                        .second
                        ?.takeIf { isNew(it) }
                } else {
                    outcome.filterNotNull().first { isNew(it) }
                }
            counting.cancel()
            done
        }

    /** [done] on the line, until the next press: on this panel a line on a timer could be gone before it had been read. */
    private fun show(done: SyncOutcome) {
        lastReported = done
        pullAskedAt = 0L
        reported?.cancel()
        pulled = pulledAfter(done)
        pulledAt = done.at.takeIf { System.currentTimeMillis() - it > PULL_STALE_MS }
        reported = scope.launch {
            NextPress.await()
            pulled = null
            pulledAt = null
        }
    }
}

/** The last sync outcome a line was shown for, so each one is said once. */
private var lastReported: SyncOutcome? = null

/** When a pull still waiting for its answer was asked for (0: none is), so a page come back to can show it. */
private var pullAskedAt: Long = 0L

@Composable
fun rememberPull(
    refresh: () -> Unit,
    outcome: StateFlow<SyncOutcome?>,
    running: StateFlow<Boolean>,
    progress: StateFlow<SyncProgress?>,
): PullState {
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(refresh)
    val state = remember { PullState(scope, { latest.value() }, outcome, running, progress) }
    val done by outcome.collectAsState()
    LaunchedEffect(Unit) {
        state.resume()
        // Whoever started it, a sync running is counted on this line and then said how it went.
        running.collect { if (it) state.syncBegan() }
    }
    LaunchedEffect(done) { state.finished(done) }
    return state
}

/** [pulled] in words, with the time it ended when [at] says it ended a while ago. */
@Composable
fun pulledWords(
    pulled: Pulled?,
    at: Long? = null,
): String? {
    val words = pulledWordsNow(pulled) ?: return null
    if (at == null) return words
    val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(at))
    return stringResource(R.string.pull_result_at, words, time)
}

@Composable
private fun pulledWordsNow(pulled: Pulled?): String? = when (pulled) {
    null -> null
    is Pulled.Syncing ->
        if (pulled.total > 0) {
            stringResource(R.string.pull_syncing_count, pulled.done, pulled.total)
        } else {
            stringResource(R.string.pull_syncing)
        }
    Pulled.UpToDate -> stringResource(R.string.pull_up_to_date)
    Pulled.NotStarted -> stringResource(R.string.pull_not_started)
    Pulled.Unreachable -> stringResource(R.string.pull_unreachable)
    is Pulled.Interrupted ->
        if (pulled.tried > 0) {
            stringResource(R.string.pull_interrupted, pulled.done, pulled.tried)
        } else {
            // Stopped before it knew how many feeds there were.
            stringResource(R.string.pull_interrupted_early)
        }
    is Pulled.OneFailed -> pulled.failure.let { f ->
        when (f.kind) {
            FailKind.NO_CONNECTION -> stringResource(R.string.pull_one_no_connection, f.title)
            FailKind.SERVER_ANSWERED -> stringResource(R.string.pull_one_server_answered, f.title, f.code)
            FailKind.NOT_A_FEED -> stringResource(R.string.pull_one_not_a_feed, f.title)
            FailKind.SIGN_IN_REFUSED -> stringResource(R.string.pull_one_sign_in_refused, f.title)
            FailKind.OTHER -> stringResource(R.string.pull_failed_named, f.title)
            FailKind.NOT_HOME_NETWORK -> stringResource(R.string.pull_one_not_home_network, f.title)
            FailKind.TIMED_OUT -> stringResource(R.string.pull_one_timed_out, f.title)
            FailKind.BROKE_OFF -> stringResource(R.string.pull_one_broke_off, f.title)
            FailKind.TOO_LARGE -> stringResource(R.string.pull_one_too_large, f.title)
        }
    }
    is Pulled.SomeFailed -> {
        // Each name with why, where that is known: "Alpha (timed out), Beta (server answered 404)".
        val shown =
            pulled.titles.take(PULLED_NAMES_SHOWN).map { title ->
                val why = pulled.failures.firstOrNull { it.title == title }?.let { failReason(it.kind, it.code) }
                if (why == null) title else stringResource(R.string.pull_named_reason, title, why)
            }
        val more = pulled.titles.size - shown.size
        when {
            shown.isEmpty() -> stringResource(R.string.pull_some_failed)
            more > 0 -> stringResource(R.string.pull_failed_named_more, shown.joinToString(", "), more)
            else -> stringResource(R.string.pull_failed_named, shown.joinToString(", "))
        }
    }
}

/** Why a feed was not got, in a few words to follow its name; null where there is nothing more to say than that it failed. */
@Composable
fun failReason(
    kind: FailKind,
    code: Int,
): String? =
    when (kind) {
        FailKind.NO_CONNECTION -> stringResource(R.string.reason_no_connection)
        FailKind.TIMED_OUT -> stringResource(R.string.reason_timed_out)
        FailKind.SERVER_ANSWERED -> stringResource(R.string.reason_server_answered, code)
        FailKind.BROKE_OFF -> stringResource(R.string.reason_broke_off)
        FailKind.NOT_A_FEED -> stringResource(R.string.reason_not_a_feed)
        FailKind.TOO_LARGE -> stringResource(R.string.reason_too_large)
        FailKind.SIGN_IN_REFUSED -> stringResource(R.string.reason_sign_in_refused)
        FailKind.NOT_HOME_NETWORK -> stringResource(R.string.reason_not_home_network)
        FailKind.OTHER -> null
    }

/** Why [failure]'s feed was last not got, and when: for the feed's own page. */
@Composable
fun feedFailureWords(failure: FeedFailure): String {
    val whenText =
        android.text.format.DateUtils.formatDateTime(
            LocalContext.current,
            failure.at,
            android.text.format.DateUtils.FORMAT_SHOW_DATE or
                android.text.format.DateUtils.FORMAT_SHOW_TIME or
                android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
        )
    val why = failReason(failure.kind, failure.code)
    return if (why == null) {
        stringResource(R.string.feed_last_failed_plain, whenText)
    } else {
        stringResource(R.string.feed_last_failed, why, whenText)
    }
}
