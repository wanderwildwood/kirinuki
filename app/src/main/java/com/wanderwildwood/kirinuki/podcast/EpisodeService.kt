package com.wanderwildwood.kirinuki.podcast

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.wanderwildwood.kirinuki.ApplicationCoroutineScope
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.db.room.FeedItemWithFeed
import com.wanderwildwood.kirinuki.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.android.closestDI
import org.kodein.di.instance

/**
 * Plays an episode, with the screen off and the app closed.
 *
 * The notification, the lock screen, a call arriving and another app wanting the speaker are
 * all MediaSession's and ExoPlayer's to handle. What is this app's own is remembering where
 * the listener stopped -- on every pause, every few seconds while playing, and at the end --
 * the sleep timer, and what the skip buttons on headphones do ([EpisodePlayer],
 * [ButtonPresses]).
 *
 * The same shape as mimidoku's player, cut down to what one episode at a time needs.
 */
class EpisodeService :
    MediaSessionService(),
    DIAware {
    override val di: DI by closestDI()
    private val repository: Repository by instance()
    private val appScope: ApplicationCoroutineScope by instance()

    private var player: ExoPlayer? = null
    private var episodePlayer: EpisodePlayer? = null
    private val presses = ButtonPresses()
    private val pressTimeout =
        Runnable { presses.onTimeout().presses.forEach { episodePlayer?.press(it) } }
    private var session: MediaSession? = null
    private lateinit var store: EpisodeStore

    private val handler = Handler(Looper.getMainLooper())

    /** While playing, the place is written down this often, so a killed app loses little. */
    private val saver =
        object : Runnable {
            override fun run() {
                savePosition()
                handler.postDelayed(this, SAVE_EVERY_MS)
            }
        }

    /** Wall-clock time the sleep timer pauses at, or 0 when it is off. */
    private var sleepAt = 0L
    private val sleeper = Runnable { fallAsleep() }

    override fun onCreate() {
        super.onCreate()
        store = EpisodeStore(this)

        val exoPlayer =
            ExoPlayer
                .Builder(this)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        // Speech, not music: it changes how the system ducks this against
                        // other sound.
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(),
                    // Let ExoPlayer take and give up audio focus, so a call pauses the episode
                    // rather than talking over it.
                    true,
                )
                // Headphones pulled out pause it, instead of carrying on out of the speaker.
                .setHandleAudioBecomingNoisy(true)
                // The screen is off for nearly all of an episode. Streaming needs the wifi
                // awake as well as the processor.
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setSeekBackIncrementMs(SEEK_BACK_MS)
                .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
                .build()
        exoPlayer.setPlaybackSpeed(store.speed)

        exoPlayer.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    handler.removeCallbacks(saver)
                    if (isPlaying) {
                        handler.postDelayed(saver, SAVE_EVERY_MS)
                    } else {
                        savePosition()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        currentItemId()?.let { id ->
                            store.markFinished(id)
                            // Heard to the end is played: the episode leaves the count and,
                            // when the list is showing only what is left, the list.
                            appScope.launch { repository.setPlayed(id, played = true) }
                            // Off unless asked: a listener who falls asleep to one episode
                            // does not want the next one playing into the night. The next is
                            // loaded the way a skip loads it, so a kept copy is used before
                            // streaming; streaming is allowed over any network, as it is
                            // from the panel, and only downloads are held to Wi-Fi.
                            if (repository.playNextEpisode.value) playNextAfter(id)
                        }
                    }
                }
            },
        )

        player = exoPlayer
        val forOthers =
            EpisodePlayer(
                exoPlayer,
                mode = { repository.episodeButtons.value },
                toEpisode = ::stepEpisode,
            )
        episodePlayer = forOthers
        session =
            MediaSession
                .Builder(this, forOthers)
                .setCallback(Commands())
                .setSessionActivity(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ).build()
        publishSleep()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_stat_f)
            },
        )
    }

    /** The sleep timer, which a MediaController has no word for, is asked for by name. */
    private inner class Commands : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            // The system, a headset or a lock-screen panel get the usual play, pause and seek;
            // the sleep timer is this app's own, offered to nothing else on the phone.
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            if (controller.packageName == packageName) commands.add(SessionCommand(SLEEP, Bundle.EMPTY))
            return MediaSession.ConnectionResult
                .AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != SLEEP || controller.packageName != packageName) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            setSleep(args.getInt(SLEEP_MINUTES))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /**
         * A play button pressed while nothing is loaded, usually with the app closed: on
         * headphones, in a car, or in a navigation app. Picks up the episode heard last where
         * it stopped. An episode heard to the end, or gone from its feed, is not started again.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            val id = store.lastItemId
            appScope.launch {
                val episode = if (id > 0L && !store.finished(id)) repository.episode(id) else null
                val link = episode?.enclosureLink
                if (episode == null || link == null) {
                    result.setException(UnsupportedOperationException("nothing to resume"))
                    return@launch
                }
                val kept = store.file(id)?.takeIf { store.downloadState(id) == DownloadState.Kept }
                val item =
                    episodeMediaItem(
                        itemId = id,
                        uri = kept?.toURI()?.toString() ?: link,
                        title = episode.plainTitle,
                        show = episode.feedDisplayTitle,
                    )
                result.set(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, store.position(id)))
            }
            return result
        }

        /**
         * Headphones, a car or a Bluetooth remote: told apart here so a long press can do
         * something other than a press. The notification's own buttons send only a press and
         * are left to the session, which hands them to [EpisodePlayer] all the same.
         */
        @OptIn(UnstableApi::class)
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            if (session.isMediaNotificationController(controllerInfo)) return false
            val event = keyEventOf(intent) ?: return false
            val outcome =
                presses.onKey(
                    keyCode = event.keyCode,
                    action = event.action,
                    repeatCount = event.repeatCount,
                    longPress = event.isLongPress,
                    nowMs = SystemClock.uptimeMillis(),
                )
            if (!outcome.handled) return false
            handler.removeCallbacks(pressTimeout)
            if (outcome.armTimeout) handler.postDelayed(pressTimeout, ButtonPresses.TAP_TIMEOUT_MS)
            outcome.presses.forEach { episodePlayer?.press(it) }
            return true
        }
    }

    @Suppress("DEPRECATION")
    private fun keyEventOf(intent: Intent): KeyEvent? =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }

    /**
     * To the next or previous episode of the same show, from where it was left, and playing
     * if this one was. At either end of the show nothing happens, except that "previous"
     * goes back to the start.
     */
    private fun stepEpisode(next: Boolean) {
        val id = currentItemId() ?: return
        appScope.launch {
            val target = repository.neighborEpisode(id, next)
            withContext(Dispatchers.Main) {
                val current = player ?: return@withContext
                if (currentItemId() != id) return@withContext
                if (target == null) {
                    if (!next) current.seekTo(0L)
                    return@withContext
                }
                load(current, target)
            }
        }
    }

    /** Starts the next unplayed episode of the show, if there is one; if not, stops as before. */
    private fun playNextAfter(endedId: Long) {
        appScope.launch {
            val target = repository.nextEpisodeToPlay(endedId) ?: return@launch
            withContext(Dispatchers.Main) {
                val current = player ?: return@withContext
                // The listener moved on, or started something else, while this was looked up.
                if (currentItemId() != endedId || current.playbackState != Player.STATE_ENDED) return@withContext
                load(current, target, play = true)
            }
        }
    }

    private fun load(
        current: ExoPlayer,
        episode: FeedItemWithFeed,
        play: Boolean = current.playWhenReady,
    ) {
        val link = episode.enclosureLink ?: return
        savePosition()
        val kept = store.file(episode.id)?.takeIf { store.downloadState(episode.id) == DownloadState.Kept }
        current.setMediaItem(
            episodeMediaItem(
                itemId = episode.id,
                uri = kept?.toURI()?.toString() ?: link,
                title = episode.plainTitle,
                show = episode.feedDisplayTitle,
            ),
            store.position(episode.id),
        )
        current.prepare()
        current.playWhenReady = play
    }

    private fun setSleep(minutes: Int) {
        handler.removeCallbacks(sleeper)
        sleepAt =
            if (minutes > 0) {
                val delay = minutes * 60_000L
                handler.postDelayed(sleeper, delay)
                System.currentTimeMillis() + delay
            } else {
                0L
            }
        publishSleep()
    }

    private fun fallAsleep() {
        player?.pause()
        sleepAt = 0L
        publishSleep()
    }

    /** The screen reads when the timer ends from the session, rather than keeping a copy. */
    private fun publishSleep() {
        session?.setSessionExtras(Bundle().apply { putLong(SLEEP_AT, sleepAt) })
    }

    private fun currentItemId(): Long? = player?.currentMediaItem?.mediaId?.toLongOrNull()

    private fun savePosition() {
        val current = player ?: return
        val id = currentItemId() ?: return
        if (current.playbackState == Player.STATE_ENDED) return
        store.savePosition(id, current.currentPosition, current.duration.takeIf { it != C.TIME_UNSET } ?: 0L)
        store.lastItemId = id
        store.speed = current.playbackParameters.speed
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away while paused should not leave a service with nothing to play. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = player
        if (current == null || !current.playWhenReady || current.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        savePosition()
        handler.removeCallbacksAndMessages(null)
        session?.release()
        player?.release()
        session = null
        player = null
        episodePlayer = null
        super.onDestroy()
    }

    companion object {
        const val SLEEP = "com.wanderwildwood.kirinuki.SLEEP"
        const val SLEEP_MINUTES = "minutes"
        const val SLEEP_AT = "sleepAt"

        /** Back a little further than on: going back is usually "I missed that". */
        const val SEEK_BACK_MS = 15_000L
        const val SEEK_FORWARD_MS = 30_000L

        private const val SAVE_EVERY_MS = 10_000L
    }
}
