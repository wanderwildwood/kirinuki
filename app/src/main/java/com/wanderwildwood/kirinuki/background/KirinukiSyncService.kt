package com.wanderwildwood.kirinuki.background

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.model.RssLocalSync
import com.wanderwildwood.kirinuki.ui.ARG_FEED_ID
import com.wanderwildwood.kirinuki.ui.ARG_FEED_TAG
import com.wanderwildwood.kirinuki.util.logDebug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.android.closestDI
import org.kodein.di.bind
import org.kodein.di.instance

class KirinukiSyncService : Service(), DIAware {
    private val parentDI: DI by closestDI()
    override val di: DI by DI.lazy {
        extend(parentDI)
        bind<KirinukiSyncService>() with instance(this@KirinukiSyncService)
    }

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val notificationManager: NotificationManagerCompat by instance()
    private val repository: Repository by instance()
    private val rssLocalSync: RssLocalSync by instance()

    override fun onCreate() {
        super.onCreate()
        logDebug(LOG_TAG, "Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val feedId = intent?.getLongExtra(ARG_FEED_ID, ID_UNSET) ?: ID_UNSET
        val feedTag = intent?.getStringExtra(ARG_FEED_TAG) ?: ""
        val forceNetwork = intent?.getBooleanExtra(ARG_FORCE_NETWORK, false) ?: false
        val minFeedAgeMinutes = intent?.getIntExtra(MIN_FEED_AGE_MINUTES, 5) ?: 5
        val staleBefore = intent?.getLongExtra(ARG_STALE_BEFORE, 0L) ?: 0L
        val follows = intent?.getLongExtra(ARG_FOLLOWS, 0L) ?: 0L

        val request =
            SyncRequest(
                feedId = feedId,
                feedTag = feedTag,
                forceNetwork = forceNetwork,
                userInitiated = intent?.getBooleanExtra(ARG_USER_INITIATED, false) ?: false,
                staleBefore = staleBefore,
                follows = follows,
            )

        val notification = getNotification(this, notificationManager)
        try {
            startForeground(SYNC_NOTIFICATION_ID, notification)
        } catch (e: IllegalStateException) {
            // Android 12 and later refuse the foreground to an app in the background
            // (ForegroundServiceStartNotAllowedException; a Discord crash note, 12-21). The sync is
            // still kept: it runs as a job instead, which holds this ask until it ends.
            Log.w(LOG_TAG, "Foreground refused; the sync runs as a job", e)
            if (!scheduleRssSyncJob(di, request)) RssSyncRequests.finished()
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        serviceScope.launch {
            var pass = request
            var minAge = minFeedAgeMinutes
            while (true) {
                try {
                    rssLocalSync.syncFeeds(
                        feedId = pass.feedId,
                        feedTag = pass.feedTag,
                        forceNetwork = pass.forceNetwork,
                        minFeedAgeMinutes = minAge,
                        staleBefore = pass.staleBefore,
                        follows = pass.follows,
                    )
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Sync service failure", e)
                }
                // What was asked meanwhile runs here, in this service while it is still in the
                // foreground: starting the service again from the background is what Android refuses.
                val next = RssSyncRequests.finished() ?: break
                // A service being stopped (its time used up, or Android ending it) takes on nothing more.
                if (!isActive) break
                if (!RssSyncRequests.claim(next, System.currentTimeMillis())) break
                pass = next
                minAge = 5
            }
            // Stopping by this start's id leaves the service running for a newer start, and only the
            // last pass takes the notice away.
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
        }

        return START_NOT_STICKY
    }

    /**
     * Android 15 and later give a data sync six hours a day in the foreground, then ask it to stop;
     * one that does not is ended with an error. Long before that the feeds are done, but it stops.
     */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        Log.w(LOG_TAG, "Foreground time used up; stopping")
        RssSyncRequests.finished()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
        logDebug(LOG_TAG, "Service destroyed")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val LOG_TAG = "KIRINUKI_SYNC_SERVICE"
    }
}
