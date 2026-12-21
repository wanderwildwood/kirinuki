package com.wanderwildwood.kirinuki.background

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.core.content.getSystemService
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.model.RssLocalSync
import com.wanderwildwood.kirinuki.model.notify
import com.wanderwildwood.kirinuki.ui.ARG_FEED_ID
import com.wanderwildwood.kirinuki.ui.ARG_FEED_TAG
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.android.closestDI
import org.kodein.di.instance
import org.kodein.di.instanceOrNull
import java.time.Duration

const val ARG_FORCE_NETWORK = "force_network"

/** Feeds fetched since this time (epoch ms) are left out; 0 leaves none out. */
const val ARG_STALE_BEFORE = "stale_before"

/** When the pass this one follows began (epoch ms), so its outcome adds to that one's; 0 for none. */
const val ARG_FOLLOWS = "follows"

/** Whether the reader asked for this sync, so a pass merged into it keeps that. */
const val ARG_USER_INITIATED = "user_initiated"

internal const val MIN_FEED_AGE_MINUTES = "min_feed_age_minutes"

class RssSyncJob(
    private val context: Context,
    override val params: JobParameters,
) : BackgroundJob,
    DIAware {
    override val di: DI by closestDI(context)

    private val rssLocalSync: RssLocalSync by instance()

    override val jobId: Int = params.jobId

    override suspend fun doWork() {
        try {
            val feedId = params.extras.getLong(ARG_FEED_ID, ID_UNSET)
            val feedTag = params.extras.getString(ARG_FEED_TAG) ?: ""
            val forceNetwork = params.extras.getBoolean(ARG_FORCE_NETWORK, false)
            val minFeedAgeMinutes = params.extras.getInt(MIN_FEED_AGE_MINUTES, 5)
            val staleBefore = params.extras.getLong(ARG_STALE_BEFORE, 0L)
            val follows = params.extras.getLong(ARG_FOLLOWS, 0L)

            rssLocalSync.syncFeeds(
                feedId = feedId,
                feedTag = feedTag,
                forceNetwork = forceNetwork,
                minFeedAgeMinutes = minFeedAgeMinutes,
                staleBefore = staleBefore,
                follows = follows,
            )
        } catch (e: Exception) {
            Log.e("KirinukiFeedSyncer", "Failure during sync", e)
        } finally {
            // Send notifications for configured feeds
            notify(context.applicationContext)
        }
    }

    companion object {
        const val LOG_TAG = "KIRINUKI_RSSSYNCJOB"
    }
}

/**
 * Asks for the feeds to be fetched. A sync already running is never stopped for this: the ask
 * waits and runs when that one ends (see [RssSyncRequests]). One scheduled and not yet started
 * is replaced by one that covers both asks.
 */
fun runOnceRssSync(
    di: DI,
    feedId: Long = ID_UNSET,
    feedTag: String = "",
    forceNetwork: Boolean = false,
    triggeredByUser: Boolean,
) {
    requestRssSync(
        di,
        SyncRequest(
            feedId = feedId,
            feedTag = feedTag,
            forceNetwork = forceNetwork,
            userInitiated = triggeredByUser,
        ),
    )
}

internal fun requestRssSync(
    di: DI,
    request: SyncRequest,
) {
    val context: Application by di.instance()

    startSyncPass(request, System.currentTimeMillis()) { req ->
        // Scheduling again under the same id replaces what is waiting there, so it takes in what that asked for.
        val pending = context.getSystemService<JobScheduler>()?.getMyPendingJob(BackgroundJobId.RSS_SYNC.jobId)?.extras?.let(::syncRequestOf)
        val merged = mergedRequest(pending, req)

        // Use foreground service instead of JobScheduler to avoid cancellation timeouts
        val intent = Intent(context, KirinukiSyncService::class.java).apply {
            putExtra(ARG_FEED_ID, merged.feedId)
            putExtra(ARG_FEED_TAG, merged.feedTag)
            putExtra(ARG_FORCE_NETWORK, merged.forceNetwork)
            putExtra(MIN_FEED_AGE_MINUTES, 5)
            putExtra(ARG_STALE_BEFORE, merged.staleBefore)
            putExtra(ARG_FOLLOWS, merged.follows)
            putExtra(ARG_USER_INITIATED, merged.userInitiated)
        }
        try {
            context.startForegroundService(intent)
        } catch (e: IllegalStateException) {
            // From the background (a job's follow-up, the app closed) Android 12 and later refuse a
            // foreground service; the sync then runs as a job, as it did before the service.
            Log.w(RssSyncJob.LOG_TAG, "Foreground service refused; the sync runs as a job", e)
            if (!scheduleRssSyncJob(di, merged)) throw e
        }
    }
}

/**
 * Runs [request] as a one-off job, for when the foreground is refused: the job holds the ask (see
 * KirinukiJobService) and passes on what is asked meanwhile. Never marked as asked by the reader,
 * which Android allows only while the app is on screen. False if it could not be scheduled.
 */
internal fun scheduleRssSyncJob(
    di: DI,
    request: SyncRequest,
): Boolean {
    val jobScheduler: JobScheduler? by di.instanceOrNull()
    val scheduler = jobScheduler ?: return false
    return runCatching {
        scheduleRssSync(di, scheduler, request, userJob = false)
    }.isSuccess
}

/**
 * Starts a pass for [request] through [start] if no sync runs, and marks it running first, so an ask
 * made before its service is up waits for it (see [RssSyncRequests.claim]). While one runs the ask is
 * kept for after it. A start that fails gives the claim back, or no sync could ever start again.
 */
internal fun startSyncPass(
    request: SyncRequest,
    now: Long,
    start: (SyncRequest) -> Unit,
): Boolean {
    if (!RssSyncRequests.claim(request, now)) {
        Log.i(RssSyncJob.LOG_TAG, "A sync is running; this one waits for it to end")
        return false
    }
    try {
        start(request)
    } catch (e: Exception) {
        RssSyncRequests.finished()
        Log.e(RssSyncJob.LOG_TAG, "Could not start the sync", e)
        return false
    }
    return true
}

internal fun syncRequestOf(extras: PersistableBundle): SyncRequest =
    SyncRequest(
        feedId = extras.getLong(ARG_FEED_ID, ID_UNSET),
        feedTag = extras.getString(ARG_FEED_TAG) ?: "",
        forceNetwork = extras.getBoolean(ARG_FORCE_NETWORK, false),
        userInitiated = extras.getBoolean(ARG_USER_INITIATED, false),
        staleBefore = extras.getLong(ARG_STALE_BEFORE, 0L),
        follows = extras.getLong(ARG_FOLLOWS, 0L),
    )

private fun scheduleRssSync(
    di: DI,
    jobScheduler: JobScheduler,
    request: SyncRequest,
    userJob: Boolean = request.userInitiated,
) {
    val repository: Repository by di.instance()
    val context: Application by di.instance()

    val componentName = ComponentName(context, KirinukiJobService::class.java)
    val builder =
        JobInfo
            .Builder(BackgroundJobId.RSS_SYNC.jobId, componentName)
            .setRequiredNetworkType(
                if (!request.forceNetwork && repository.syncOnlyOnWifi.value) {
                    JobInfo.NETWORK_TYPE_UNMETERED
                } else {
                    JobInfo.NETWORK_TYPE_ANY
                },
            ).setExtras(
                PersistableBundle().apply {
                    putLong(ARG_FEED_ID, request.feedId)
                    putString(ARG_FEED_TAG, request.feedTag)
                    putBoolean(ARG_FORCE_NETWORK, request.forceNetwork)
                    putBoolean(ARG_USER_INITIATED, request.userInitiated)
                    putLong(ARG_STALE_BEFORE, request.staleBefore)
                    putLong(ARG_FOLLOWS, request.follows)
                },
            )

    if (userJob && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        builder.setUserInitiated(true)
    }

    jobScheduler.schedule(builder.build())
}

fun schedulePeriodicRssSync(
    di: DI,
    replace: Boolean,
) {
    val repository: Repository by di.instance()
    val context: Application by di.instance()
    val jobScheduler: JobScheduler? by di.instanceOrNull()

    if (jobScheduler == null) {
        Log.e(RssSyncJob.LOG_TAG, "JobScheduler not available")
        return
    }

    if (repository.syncFrequency.value.minutes < 1) {
        // Cancel and return
        jobScheduler?.cancel(BackgroundJobId.RSS_SYNC_PERIODIC.jobId)
        return
    }

    val frequency = Duration.ofMinutes(repository.syncFrequency.value.minutes)

    val componentName = ComponentName(context, KirinukiJobService::class.java)
    val jobInfo =
        JobInfo
            .Builder(BackgroundJobId.RSS_SYNC_PERIODIC.jobId, componentName)
            .setRequiresCharging(repository.syncOnlyWhenCharging.value)
            .setRequiredNetworkType(
                if (repository.syncOnlyOnWifi.value) {
                    JobInfo.NETWORK_TYPE_UNMETERED
                } else {
                    JobInfo.NETWORK_TYPE_ANY
                },
            ).setPeriodic(frequency.toMillis())
            .setPersisted(true)
            .build()

    if (replace || jobScheduler?.getMyPendingJob(BackgroundJobId.RSS_SYNC_PERIODIC.jobId) == null) {
        jobScheduler?.schedule(jobInfo)
    }
}

fun JobScheduler.getMyPendingJob(jobId: Int): JobInfo? = allPendingJobs.firstOrNull { it.id == jobId }
