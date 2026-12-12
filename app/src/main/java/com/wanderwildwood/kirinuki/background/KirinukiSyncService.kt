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

        val notification = getNotification(this, notificationManager)
        startForeground(SYNC_NOTIFICATION_ID, notification)

        serviceScope.launch {
            try {
                rssLocalSync.syncFeeds(
                    feedId = feedId,
                    feedTag = feedTag,
                    forceNetwork = forceNetwork,
                    minFeedAgeMinutes = minFeedAgeMinutes,
                    staleBefore = staleBefore,
                    follows = follows,
                )
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Sync service failure", e)
            } finally {
                // What was asked meanwhile starts first, so it is not cut off: stopping by this start's id
                // leaves the service running for a newer start, and only the last pass takes the notice away.
                RssSyncRequests.finished()?.let { requestRssSync(di, it) }
                if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
            }
        }

        return START_NOT_STICKY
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
