package com.wanderwildwood.kirinuki.podcast

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import okhttp3.OkHttpClient
import org.kodein.di.DIAware
import org.kodein.di.direct
import org.kodein.di.instance
import java.io.File

/**
 * What the app remembers about an episode: where the listener stopped, and whether the sound
 * has been kept on the phone.
 *
 * Kept in its own preferences file rather than as columns on the feed item. A place in an
 * episode is a few numbers per episode heard, and a schema change for it would be a migration
 * every phone runs to hold something most feeds never need.
 */
class EpisodeStore(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val volumes = EpisodeVolumes(appContext)

    /** Where the listener stopped, or 0 for an episode not started or heard to the end. */
    fun position(itemId: Long): Long = prefs.getLong(POSITION + itemId, 0L)

    /** How long the episode is, once the player has found out. 0 until then. */
    fun duration(itemId: Long): Long = prefs.getLong(DURATION + itemId, 0L)

    fun finished(itemId: Long): Boolean = prefs.getBoolean(FINISHED + itemId, false)

    /** The episodes started and not heard to the end, the one stopped most recently first. */
    fun started(): List<StartedEpisode> = startedEpisodes(prefs.all)

    /**
     * The episodes whose sound is whole on the phone, by item id. Reads the folder and asks
     * [downloadState] about each, so one still arriving is left out. Off the main thread.
     */
    fun keptIds(): Set<Long> =
        volumes
            .all()
            .flatMap { it.listFiles()?.toList().orEmpty() }
            .mapNotNull { it.name.toLongOrNull() }
            .filter { downloadState(it) == DownloadState.Kept }
            .toSet()

    fun savePosition(
        itemId: Long,
        positionMs: Long,
        durationMs: Long,
    ) {
        prefs.edit {
            putLong(POSITION + itemId, positionMs.coerceAtLeast(0L))
            putLong(POSITION_AT + itemId, System.currentTimeMillis())
            if (durationMs > 0L) putLong(DURATION + itemId, durationMs)
            remove(FINISHED + itemId)
        }
    }

    /**
     * Heard to the end. The place goes back to the start, and the kept copy goes: an episode
     * once heard is rarely heard again, and it is tens of megabytes.
     */
    fun markFinished(itemId: Long) {
        prefs.edit {
            remove(POSITION + itemId)
            remove(POSITION_AT + itemId)
            putBoolean(FINISHED + itemId, true)
        }
        removeDownload(itemId)
    }

    /** Marked unplayed: "heard" no longer stands, and it starts again from the beginning. */
    fun clearFinished(itemId: Long) {
        prefs.edit { remove(FINISHED + itemId) }
    }

    /**
     * The episode heard last, for a play button pressed while the app is closed: on
     * headphones, in a car or in a navigation app. 0 for none yet.
     */
    var lastItemId: Long
        get() = prefs.getLong(LAST, 0L)
        set(value) = prefs.edit { putLong(LAST, value) }

    /** One speed for every episode: a listener who likes 1.5x likes it for all of them. */
    var speed: Float
        get() = prefs.getFloat(SPEED, 1f)
        set(value) = prefs.edit { putFloat(SPEED, value) }

    // ---- Keeping the sound on the phone ----------------------------------------------------

    /**
     * The kept copy, wherever it was saved: on the phone or on the card. In the app's own
     * external files either way, which is where [DownloadManager] can write without a storage
     * permission, and which goes with the app when it is uninstalled. With none yet, where a
     * new one would go. A card that is out of the slot is not looked in, so what is on it
     * reads as not downloaded rather than as an error.
     */
    fun file(itemId: Long): File? {
        val name = itemId.toString()
        return volumes.all().map { it.resolve(name) }.firstOrNull { it.exists() }
            ?: volumes.of(place())?.resolve(name)
    }

    /** Whether the kept copy is on the removable card, not the phone's own storage. */
    fun onCard(itemId: Long): Boolean {
        val card = volumes.card() ?: return false
        return card.resolve(itemId.toString()).exists()
    }

    /** Where a new download goes: the reader's choice, or the phone when the card is gone. */
    private fun place(): EpisodePlace =
        episodePlaceFromString(
            PreferenceManager.getDefaultSharedPreferences(appContext).getString(PREF_PLACE, null),
        )

    /**
     * Where the episode stands. Asked for every time rather than remembered, because the
     * download runs in the system's download service, which finishes on its own schedule.
     */
    fun downloadState(itemId: Long): DownloadState {
        val pending = prefs.getLong(DOWNLOAD + itemId, NONE)
        if (pending == NONE) {
            // A download that failed stays said until the reader tries again or removes it,
            // not for one look and then back to a plain "Download".
            if (prefs.getBoolean(FAILED + itemId, false) && file(itemId)?.isFile != true) return DownloadState.Failed
            val short = prefs.getInt(NO_ROOM + itemId, 0)
            if (short != 0 && file(itemId)?.isFile != true) return DownloadState.NoRoom(onCard = short == 2)
        }
        if (pending != NONE) {
            val manager = appContext.getSystemService(DownloadManager::class.java)
            val status =
                manager?.query(DownloadManager.Query().setFilterById(pending))?.use { cursor ->
                    if (!cursor.moveToFirst()) {
                        null
                    } else {
                        val state = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                        // ⚠ The download service runs on JobScheduler now, and one held back for
                        // wifi simply stays PENDING -- the PAUSED reasons are what older phones
                        // said. So a wifi-only download with nothing fetched, on a phone with no
                        // wifi, is asked about directly.
                        val waiting =
                            (
                                state == DownloadManager.STATUS_PAUSED &&
                                    (
                                        reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI ||
                                            reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK
                                    )
                            ) ||
                                (
                                    state == DownloadManager.STATUS_PENDING &&
                                        done == 0L &&
                                        prefs.getBoolean(WIFI_ONLY + itemId, false) &&
                                        !onUnmeteredNetwork()
                                )
                        Status(state, done, total, waiting)
                    }
                }
            when (status?.state) {
                DownloadManager.STATUS_PENDING,
                DownloadManager.STATUS_RUNNING,
                DownloadManager.STATUS_PAUSED,
                -> {
                    val (_, done, total, waiting) = status
                    return if (waiting) {
                        DownloadState.WaitingForWifi
                    } else {
                        DownloadState.Downloading(
                            percent = if (total > 0) (done * 100 / total).toInt() else null,
                        )
                    }
                }

                DownloadManager.STATUS_SUCCESSFUL -> prefs.edit { remove(DOWNLOAD + itemId) }

                // Failed, or the download service has forgotten it. Either way what is on
                // disk is not a whole episode, and playing it would stop partway through.
                else -> {
                    prefs.edit {
                        remove(DOWNLOAD + itemId)
                        if (status != null) putBoolean(FAILED + itemId, true)
                    }
                    file(itemId)?.delete()
                    return if (status == null) DownloadState.None else DownloadState.Failed
                }
            }
        }
        return if (file(itemId)?.isFile == true) DownloadState.Kept else DownloadState.None
    }

    /**
     * Hands the fetch to the system, which carries on with the app closed and the screen off.
     *
     * Before it starts, the place chosen is asked whether it has room: a download that breaks
     * off on a full card is tens of megabytes of waiting for nothing. [lengthBytes] is the
     * episode's declared length, 0 when not known. False when it did not start; [downloadState]
     * then says whether that was for want of room.
     *
     * Wifi only unless the reader has said otherwise, under a switch of its own: an episode is
     * tens of megabytes, and the feeds a few kilobytes. Asked for away from wifi, it waits and
     * starts on the next network that is not metered.
     */
    fun download(
        itemId: Long,
        url: String,
        title: String,
        onlyOnWifi: Boolean,
        lengthBytes: Long = 0L,
    ): Boolean {
        val manager = appContext.getSystemService(DownloadManager::class.java) ?: return false
        file(itemId)?.delete()
        // Only new downloads follow the setting; a card that has gone since it was chosen is
        // the phone again (the settings screen puts the choice back the next time it opens).
        val onCard = place() == EpisodePlace.CARD && volumes.card() != null
        val folder = volumes.of(if (onCard) EpisodePlace.CARD else EpisodePlace.PHONE) ?: return false
        folder.mkdirs()
        if (!hasRoomFor(folder.usableSpace, lengthBytes)) {
            prefs.edit { putInt(NO_ROOM + itemId, if (onCard) 2 else 1) }
            return false
        }
        prefs.edit {
            remove(NO_ROOM + itemId)
            remove(FAILED + itemId)
        }
        // Tracking links chain more redirects than the download service follows, so the last
        // address is found here first. Not on a metered network when wifi only is set: the
        // download waits for wifi, and so does this. Any failure keeps the original address.
        val address =
            if (onlyOnWifi && !onUnmeteredNetwork()) {
                url
            } else {
                try {
                    val client = (appContext as? DIAware)?.di?.direct?.instance<OkHttpClient>()
                    client?.let { resolveRedirects(url, probeWith(it)) } ?: url
                } catch (e: Exception) {
                    url
                }
            }
        // An address the download service will not take (not http or https), or the service
        // itself switched off: false, and the panel says the download failed.
        val id =
            try {
                val request =
                    DownloadManager
                        .Request(Uri.parse(address))
                        .setTitle(title)
                        .let {
                            if (onCard) {
                                it.setDestinationUri(Uri.fromFile(folder.resolve(itemId.toString())))
                            } else {
                                it.setDestinationInExternalFilesDir(appContext, DIR, itemId.toString())
                            }
                        }
                        .setAllowedOverMetered(!onlyOnWifi)
                        .setAllowedOverRoaming(false)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                manager.enqueue(request)
            } catch (e: Exception) {
                return false
            }
        prefs.edit {
            putLong(DOWNLOAD + itemId, id)
            putBoolean(WIFI_ONLY + itemId, onlyOnWifi)
        }
        return true
    }

    private fun onUnmeteredNetwork(): Boolean {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun removeDownload(itemId: Long) {
        val pending = prefs.getLong(DOWNLOAD + itemId, NONE)
        if (pending != NONE) {
            appContext.getSystemService(DownloadManager::class.java)?.remove(pending)
            prefs.edit { remove(DOWNLOAD + itemId) }
        }
        prefs.edit {
            remove(NO_ROOM + itemId)
            remove(FAILED + itemId)
        }
        file(itemId)?.delete()
    }

    /**
     * Everything this store holds for an episode whose item is gone: its place, and its kept
     * copy. Called by the daily sweep, with the ids that still exist.
     */
    fun forgetAllBut(validIds: Set<Long>): Int {
        var removed = 0
        volumes.all().flatMap { it.listFiles()?.toList().orEmpty() }.forEach { file ->
            val id = file.name.toLongOrNull()
            if (id == null || id !in validIds) {
                if (file.delete()) removed++
            }
        }
        val stale =
            prefs.all.keys.filter { key ->
                val id = KEYED.firstOrNull { key.startsWith(it) }?.let { key.removePrefix(it).toLongOrNull() }
                id != null && id !in validIds
            }
        if (stale.isNotEmpty()) prefs.edit { stale.forEach { remove(it) } }
        return removed
    }

    companion object {
        private const val PREFS = "episodes"
        private const val DIR = EPISODES_DIR
        private const val PREF_PLACE = com.wanderwildwood.kirinuki.archmodel.PREF_EPISODES_PLACE
        private const val NO_ROOM = "noroom_"
        private const val FAILED = "failed_"
        private const val NONE = -1L

        internal const val POSITION = "position_"
        internal const val POSITION_AT = "positionat_"
        internal const val DURATION = "duration_"
        internal const val FINISHED = "finished_"
        private const val DOWNLOAD = "download_"
        private const val WIFI_ONLY = "wifionly_"
        private const val SPEED = "speed"
        private const val LAST = "last"
        private val KEYED = listOf(POSITION, POSITION_AT, DURATION, FINISHED, DOWNLOAD, WIFI_ONLY, NO_ROOM, FAILED)
    }
}

private data class Status(
    val state: Int,
    val done: Long,
    val total: Long,
    val waiting: Boolean,
)

sealed interface DownloadState {
    data object None : DownloadState

    data class Downloading(
        val percent: Int?,
    ) : DownloadState

    data object WaitingForWifi : DownloadState

    data object Kept : DownloadState

    data object Failed : DownloadState

    /** Not started: the place chosen has too little room. */
    data class NoRoom(
        val onCard: Boolean,
    ) : DownloadState
}
