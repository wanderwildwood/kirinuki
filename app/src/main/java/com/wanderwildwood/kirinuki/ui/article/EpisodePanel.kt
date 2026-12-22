package com.wanderwildwood.kirinuki.ui.article

import android.content.ComponentName
import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.mudita.mmd.components.divider.HorizontalDividerMMD
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.podcast.DownloadState
import com.wanderwildwood.kirinuki.podcast.EpisodeExtras
import com.wanderwildwood.kirinuki.podcast.EpisodeService
import com.wanderwildwood.kirinuki.podcast.chapterIndexAt
import com.wanderwildwood.kirinuki.podcast.lineIndexAt
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.text.style.TextAlign
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.wanderwildwood.kirinuki.ui.compose.theme.HouseButton
import com.wanderwildwood.kirinuki.podcast.EpisodeStore
import com.wanderwildwood.kirinuki.podcast.episodeMediaItem
import com.wanderwildwood.kirinuki.ui.compose.theme.HOUSE_MIN
import com.wanderwildwood.kirinuki.ui.compose.theme.Icons
import com.wanderwildwood.kirinuki.ui.compose.theme.houseSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import com.wanderwildwood.kirinuki.ui.compose.theme.rememberArmedFlag

/** What an episode is, as far as the panel needs to know. */
data class Episode(
    val itemId: Long,
    val url: String,
    val title: String,
    val show: String,
)

/**
 * The episode under the show notes: where it is, the buttons that move it, and whether it is
 * kept on the phone.
 *
 * Fixed below the text rather than scrolled with it, so the buttons are always where the
 * thumb left them -- and so they are clear of the page-turning edges, which take every tap
 * in the outer fifth of the text above.
 */
@Composable
fun EpisodePanel(
    episode: Episode,
    onlyOnWifi: Boolean,
    modifier: Modifier = Modifier,
    extras: EpisodeExtras = EpisodeExtras(),
    onKeepExtras: () -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember(context) { EpisodeStore(context) }
    val controller = rememberEpisodeController()

    // Read from the player and the store once a second rather than followed by listener: the
    // clock is the only thing that changes while it plays, and on E Ink a second is as fine
    // as a clock is worth drawing.
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var isThis by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(store.position(episode.itemId)) }
    var durationMs by remember { mutableStateOf(store.duration(episode.itemId)) }
    var finished by remember { mutableStateOf(store.finished(episode.itemId)) }
    var speed by remember { mutableStateOf(store.speed) }
    var sleepAt by remember { mutableStateOf(0L) }
    var sleepChoice by remember { mutableIntStateOf(0) }
    // The download service is another process: nothing is asked of it on the main thread.
    // Unknown (null) until the first tick below has asked, a moment after the panel opens.
    var download by remember { mutableStateOf<DownloadState?>(null) }
    // Whether the kept copy is on the SD card, asked with the state (it reads the volumes).
    var keptOnCard by remember { mutableStateOf(false) }
    var downloadBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var removeArmed by rememberArmedFlag()
    var chaptersOpen by remember { mutableStateOf(false) }
    // Where a drag along the progress bar would jump to; the time line shows it until the finger lifts.
    var dragMs by remember { mutableStateOf<Long?>(null) }
    var transcriptOpen by remember { mutableStateOf(false) }
    // Which chapter and which line the sound is at. Derived, so what reads them is drawn again
    // when the answer changes, not every second as the position does.
    val chapterNow = remember(extras.chapters) { derivedStateOf { chapterIndexAt(extras.chapters, positionMs) } }
    val lineNow = remember(extras.transcript) { derivedStateOf { lineIndexAt(extras.transcript, positionMs) } }

    // A tap on a chapter or a line: on the playing episode it seeks; on one not loaded it sets
    // the place Play will start from.
    // Read when called, not when this function was made: a seek handed down to the bar keeps
    // the function from the panel's first drawing, when the controller was still connecting.
    val currentController by rememberUpdatedState(controller)

    fun seekToMs(ms: Long) {
        val c = currentController
        if (c != null && isThis) {
            c.seekTo(ms)
        } else {
            store.savePosition(episode.itemId, ms, durationMs)
        }
        positionMs = ms
    }

    LaunchedEffect(controller, episode.itemId) {
        while (true) {
            val c = controller
            isThis = c?.currentMediaItem?.mediaId == episode.itemId.toString()
            if (c != null && isThis) {
                playing = c.isPlaying
                failed = c.playerError != null
                positionMs = c.currentPosition
                c.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { durationMs = it }
                speed = c.playbackParameters.speed
            } else {
                playing = false
                failed = false
                positionMs = store.position(episode.itemId)
                durationMs = store.duration(episode.itemId)
            }
            finished = store.finished(episode.itemId) && !(isThis && playing)
            val nowSleepAt = c?.sessionExtras?.getLong(EpisodeService.SLEEP_AT) ?: 0L
            // The timer ran out: the next press starts again from the shortest.
            if (sleepAt > 0L && nowSleepAt == 0L) sleepChoice = 0
            sleepAt = nowSleepAt
            // The download service is another process: asked off the main thread.
            withContext(Dispatchers.IO) {
                val state = store.downloadState(episode.itemId)
                keptOnCard = state == DownloadState.Kept && store.onCard(episode.itemId)
                download = state
            }
            delay(TICK_MS)
        }
    }


    fun playOrPause() {
        val c = controller ?: return
        if (isThis && c.playerError == null) {
            // Heard to the end and still loaded: Play starts it over rather than doing nothing.
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0L)
            if (c.isPlaying) c.pause() else c.play()
            return
        }
        val kept = store.file(episode.itemId)?.takeIf { download == DownloadState.Kept }
        val item =
            episodeMediaItem(
                itemId = episode.itemId,
                uri = kept?.toURI()?.toString() ?: episode.url,
                title = episode.title,
                show = episode.show,
            )
        c.setMediaItem(item, store.position(episode.itemId))
        c.setPlaybackSpeed(store.speed)
        c.prepare()
        c.play()
    }

    if (chaptersOpen) {
        ChaptersWindow(
            chapters = extras.chapters,
            loading = extras.chaptersLoading,
            nowIndex = { chapterNow.value },
            onSeek = ::seekToMs,
            onClose = { chaptersOpen = false },
        )
    }
    if (transcriptOpen) {
        TranscriptWindow(
            lines = extras.transcript,
            loading = extras.transcriptLoading,
            nowIndex = { lineNow.value },
            onSeek = ::seekToMs,
            onClose = { transcriptOpen = false },
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDividerMMD()

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextMMD(
                text =
                    if (failed) {
                        stringResource(R.string.episode_failed)
                    } else {
                        dragMs?.let { stringResource(R.string.episode_position_of, it.asClock(), durationMs.asClock()) }
                            ?: clockLine(positionMs, durationMs, finished, isThis)
                    },
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            // A file already on the phone has nothing to keep: no download line for it.
            if (!episode.url.startsWith("content://")) {
                TextMMD(
                    text =
                        when (val d = download) {
                            null -> ""
                            DownloadState.None -> stringResource(R.string.episode_keep)
                            is DownloadState.Downloading ->
                                d.percent?.let { stringResource(R.string.episode_downloading_percent, it) }
                                    ?: stringResource(R.string.episode_downloading)
                            DownloadState.WaitingForWifi -> stringResource(R.string.episode_waiting_for_wifi)
                            DownloadState.Kept ->
                                if (removeArmed) {
                                    stringResource(R.string.episode_remove_armed)
                                } else if (keptOnCard) {
                                    stringResource(R.string.episode_kept_card)
                                } else {
                                    stringResource(R.string.episode_kept)
                                }
                            DownloadState.Failed -> stringResource(R.string.episode_download_failed)
                            is DownloadState.NoRoom ->
                                stringResource(
                                    if (d.onCard) R.string.episode_no_room_card else R.string.episode_no_room_phone,
                                )
                        },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier.clickable {
                            // One press at a time: a second press while the service is being
                            // asked would enqueue the episode twice.
                            if (downloadBusy) return@clickable
                            fun ask(work: () -> DownloadState) {
                                downloadBusy = true
                                scope.launch {
                                    try {
                                        download = withContext(Dispatchers.IO) { work() }
                                    } finally {
                                        downloadBusy = false
                                    }
                                }
                            }
                            when (download) {
                                null -> Unit
                                DownloadState.None, DownloadState.Failed, is DownloadState.NoRoom ->
                                    ask {
                                        if (store.download(episode.itemId, episode.url, episode.title, onlyOnWifi)) {
                                            // Chapters and transcript go with the sound, so they open offline too.
                                            onKeepExtras()
                                            store.downloadState(episode.itemId)
                                        } else {
                                            // Too little room is its own answer; anything else
                                            // is a download that could not be started.
                                            store.downloadState(episode.itemId).takeIf { it is DownloadState.NoRoom }
                                                ?: DownloadState.Failed
                                        }
                                    }
                                is DownloadState.Downloading, DownloadState.WaitingForWifi ->
                                    ask {
                                        store.removeDownload(episode.itemId)
                                        DownloadState.None
                                    }
                                DownloadState.Kept ->
                                    if (removeArmed) {
                                        removeArmed = false
                                        // The one playing keeps playing from its open file; it
                                        // simply won't be there next time.
                                        ask {
                                            store.removeDownload(episode.itemId)
                                            DownloadState.None
                                        }
                                    } else {
                                        removeArmed = true
                                    }
                            }
                        },
                )
            }
        }

        if (durationMs > 0L && !failed) {
            EpisodeSeekBar(
                positionMs = if (finished) durationMs else positionMs,
                durationMs = durationMs,
                description = stringResource(R.string.episode_seek_bar),
                onDragAt = { dragMs = it },
                onSeek = ::seekToMs,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (extras.hasChapters || extras.hasTranscript) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (extras.hasChapters) {
                    // The name of the chapter playing is the note under the label.
                    ChaptersButton(
                        chapter = extras.chapters.getOrNull(chapterNow.value)?.title,
                        onClick = { chaptersOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (extras.hasTranscript) {
                    HouseButton(
                        label = stringResource(R.string.episode_transcript),
                        onClick = { transcriptOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            // Clear of the bottom edge: a Kompakt has no navigation bar under the app, so
            // without this the labels under the buttons sit on the very last row of pixels.
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).height(56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PanelButton(
                icon = Icons.Speed,
                description = stringResource(R.string.episode_speed),
                size = 28.dp,
                label = speed.asSpeed(),
            ) {
                val next = SPEEDS.firstOrNull { it > speed + 0.01f } ?: SPEEDS.first()
                store.speed = next
                speed = next
                controller?.setPlaybackSpeed(next)
            }
            PanelButton(
                icon = Icons.Rewind,
                description = stringResource(R.string.episode_back_seconds, EpisodeService.SEEK_BACK_MS / 1000),
                size = 32.dp,
                label = (EpisodeService.SEEK_BACK_MS / 1000).toString(),
                enabled = isThis,
            ) { controller?.seekBack() }
            PanelButton(
                icon = if (playing) Icons.Pause else Icons.Play,
                description = stringResource(if (playing) R.string.episode_pause else R.string.episode_play),
                size = 48.dp,
                enabled = controller != null,
            ) { playOrPause() }
            PanelButton(
                icon = Icons.Forward,
                description = stringResource(R.string.episode_on_seconds, EpisodeService.SEEK_FORWARD_MS / 1000),
                size = 32.dp,
                label = (EpisodeService.SEEK_FORWARD_MS / 1000).toString(),
                enabled = isThis,
            ) { controller?.seekForward() }
            PanelButton(
                icon = if (sleepAt > 0L) Icons.SleepTimerOn else Icons.SleepTimerOff,
                description = stringResource(R.string.episode_sleep),
                size = 28.dp,
                label =
                    if (sleepAt > 0L) {
                        stringResource(R.string.episode_sleep_minutes, minutesLeft(sleepAt))
                    } else {
                        null
                    },
            ) {
                sleepChoice = (sleepChoice + 1) % SLEEP_MINUTES.size
                controller?.sendCustomCommand(
                    SessionCommand(EpisodeService.SLEEP, Bundle.EMPTY),
                    Bundle().apply { putInt(EpisodeService.SLEEP_MINUTES, SLEEP_MINUTES[sleepChoice]) },
                )
            }
        }
    }
}

/** A controller for the episode service, for as long as the panel is on screen. */
@Composable
private fun rememberEpisodeController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, EpisodeService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            { controller = runCatching { future.get() }.getOrNull() },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            controller = null
            MediaController.releaseFuture(future)
        }
    }
    return controller
}

@Composable
private fun PanelButton(
    icon: ImageVector,
    description: String,
    size: Dp,
    label: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    // Black either way: no grey on this paper. A button that can do nothing yet simply does nothing.
    val ink = Color.Black
    Box(
        modifier = Modifier.fillMaxHeight().width(56.dp).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // The label sits under the icon at the house floor (16 sp, its own full line height), so
        // the two stack in the 56 dp row instead of the label being squeezed onto the icon.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = ink,
                modifier = Modifier.size(size),
            )
            if (label != null) {
                TextMMD(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink,
                    softWrap = false,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun clockLine(
    positionMs: Long,
    durationMs: Long,
    finished: Boolean,
    isThis: Boolean,
): String =
    when {
        finished -> stringResource(R.string.episode_heard)
        positionMs <= 0L && !isThis && durationMs > 0L -> durationMs.asClock()
        positionMs <= 0L && !isThis -> stringResource(R.string.episode_not_started)
        durationMs > 0L -> stringResource(R.string.episode_position_of, positionMs.asClock(), durationMs.asClock())
        else -> positionMs.asClock()
    }

private fun minutesLeft(sleepAt: Long): Long = ((sleepAt - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1)

private fun Float.asSpeed(): String = String.format(Locale.ROOT, "%.2f", this).trimEnd('0').trimEnd('.').let { if ('.' in it) it else "$it.0" } + "×"

private fun Long.asClock(): String {
    val total = (this / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) {
        "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "$m:${s.toString().padStart(2, '0')}"
    }
}

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 1.75f, 2f)
private val SLEEP_MINUTES = listOf(0, 15, 30, 45, 60)
private const val TICK_MS = 1000L

/** A house button whose second line, the chapter playing, is one line and ends in an ellipsis. */
@Composable
private fun ChaptersButton(chapter: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButtonMMD(
        onClick = onClick,
        modifier = modifier.heightIn(min = HOUSE_MIN).widthIn(min = HOUSE_MIN),
        contentPadding = PaddingValues(horizontal = houseSide(compact = false), vertical = 8.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            TextMMD(
                text = stringResource(R.string.episode_chapters),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                textAlign = TextAlign.Center,
            )
            if (chapter != null) {
                TextMMD(
                    text = chapter,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
