package com.wanderwildwood.kirinuki.ui.settings

import com.wanderwildwood.kirinuki.CrashNote
import android.text.format.Formatter
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mudita.mmd.components.switcher.SwitchMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.top_app_bar.TopAppBarMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.archmodel.MainPageShows
import com.wanderwildwood.kirinuki.archmodel.SyncFrequency
import com.wanderwildwood.kirinuki.model.DownloadedArticles
import com.wanderwildwood.kirinuki.podcast.EpisodeButtons
import com.wanderwildwood.kirinuki.podcast.EpisodePlace
import com.wanderwildwood.kirinuki.podcast.EpisodeService
import com.wanderwildwood.kirinuki.ui.PagedColumn
import com.wanderwildwood.kirinuki.ui.compose.components.BarAction
import com.wanderwildwood.kirinuki.ui.compose.components.BarIcon
import com.wanderwildwood.kirinuki.ui.compose.theme.AboutDialog
import com.wanderwildwood.kirinuki.ui.compose.theme.DarkMode
import com.wanderwildwood.kirinuki.ui.compose.theme.Icons
import com.wanderwildwood.kirinuki.util.DuraSpeed
import com.wanderwildwood.kirinuki.util.hasWebBrowser
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.wanderwildwood.kirinuki.ui.compose.theme.rememberArmedFlag

/**
 * Everything worth deciding, on one screen. What is not here is not a setting:
 * the app has one look, and it is MMD's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onImportOpml: () -> Unit,
    onExportOpml: () -> Unit,
    onServerSync: () -> Unit,
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val syncOnlyOnWifi by viewModel.syncOnlyOnWifi.collectAsStateWithLifecycle()
    val episodesOnlyOnWifi by viewModel.episodesOnlyOnWifi.collectAsStateWithLifecycle()
    val episodeButtons by viewModel.episodeButtons.collectAsStateWithLifecycle()
    val playNextEpisode by viewModel.playNextEpisode.collectAsStateWithLifecycle()
    val episodesPlace by viewModel.episodesPlace.collectAsStateWithLifecycle()
    val cardMounted by viewModel.cardMounted.collectAsStateWithLifecycle()
    val podcastsInAllFeeds by viewModel.podcastsInAllFeeds.collectAsStateWithLifecycle()
    val mainPageShows by viewModel.mainPageShows.collectAsStateWithLifecycle()
    val turnWithPhone by viewModel.turnWithPhone.collectAsStateWithLifecycle()
    val syncOnlyWhenCharging by viewModel.syncOnlyWhenCharging.collectAsStateWithLifecycle()
    val syncFrequency by viewModel.syncFrequency.collectAsStateWithLifecycle()
    val textScale by viewModel.textScale.collectAsStateWithLifecycle()
    val showReadArticles by viewModel.showReadArticles.collectAsStateWithLifecycle()
    val openTitleInBrowser by viewModel.openTitleInBrowser.collectAsStateWithLifecycle()
    val capsuleCertificates by viewModel.capsuleCertificates.collectAsStateWithLifecycle()
    val removeDownloadedAfterDays by viewModel.removeDownloadedAfterDays.collectAsStateWithLifecycle()
    val downloadedBytes by viewModel.downloadedBytes.collectAsStateWithLifecycle()
    val serverSync by viewModel.serverSync.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val hasBrowser = remember(context) { context.hasWebBrowser() }
    val hasDuraSpeed = remember(context) { DuraSpeed.isPresent(context) }
    var aboutOpen by remember { mutableStateOf(false) }
    val crashNoteKept = remember(context) { CrashNote.exists(context) }
    LaunchedEffect(Unit) { viewModel.countDownloadedArticles() }
    LaunchedEffect(Unit) { viewModel.checkCard() }


    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBarMMD(
                title = { TextMMD(text = stringResource(R.string.action_settings)) },
                navigationIcon = {
                    BarIcon(
                        icon = Icons.Back,
                        contentDescription = stringResource(R.string.go_back),
                        onClick = onBack,
                    )
                },
                // About is not a setting, and it is the one thing a stranger looks for
                // before trusting an app. An i in the top right, as everywhere else here.
                actions = {
                    BarIcon(
                        icon = Icons.Info,
                        contentDescription = stringResource(R.string.about),
                        onClick = { aboutOpen = true },
                    )
                },
            )
        },
    ) { padding ->
        // MMD's list, not a scrolling Column: it steps four rows to a swipe and stops, with no
        // scrollbar beside it. A screen that coasts was the one screen in
        // the app that did not behave like the phone it is on.
        PagedColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            item {
                SwitchRow(
                    title = stringResource(R.string.only_on_wifi),
                    checked = syncOnlyOnWifi,
                    onCheckedChange = viewModel::setSyncOnlyOnWifi,
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.episodes_only_on_wifi),
                    subtitle = stringResource(R.string.episodes_only_on_wifi_summary),
                    checked = episodesOnlyOnWifi,
                    onCheckedChange = viewModel::setEpisodesOnlyOnWifi,
                )
            }
            // Only with a card in the slot: without one there is nothing to choose.
            if (cardMounted) {
                item {
                    ChoiceRow(
                        title = stringResource(R.string.episodes_saved_where),
                        value =
                            stringResource(
                                when (episodesPlace) {
                                    EpisodePlace.PHONE -> R.string.episodes_saved_phone
                                    EpisodePlace.CARD -> R.string.episodes_saved_card
                                },
                            ),
                        note = stringResource(R.string.episodes_saved_where_summary),
                        onClick = {
                            viewModel.setEpisodesPlace(
                                if (episodesPlace == EpisodePlace.PHONE) EpisodePlace.CARD else EpisodePlace.PHONE,
                            )
                        },
                    )
                }
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.play_next_episode),
                    subtitle = stringResource(R.string.play_next_episode_summary),
                    checked = playNextEpisode,
                    onCheckedChange = viewModel::setPlayNextEpisode,
                )
            }
            // Two choices, so a tap turns it over; the line under it says what a press and a
            // long press do in the one chosen.
            item {
                val ahead = (EpisodeService.SEEK_FORWARD_MS / 1000).toInt()
                val back = (EpisodeService.SEEK_BACK_MS / 1000).toInt()
                ChoiceRow(
                    title = stringResource(R.string.episode_buttons),
                    value =
                        stringResource(
                            when (episodeButtons) {
                                EpisodeButtons.SKIP -> R.string.episode_buttons_skip
                                EpisodeButtons.EPISODES -> R.string.episode_buttons_episodes
                            },
                        ),
                    note =
                        when (episodeButtons) {
                            EpisodeButtons.SKIP -> stringResource(R.string.episode_buttons_skip_summary, ahead, back)
                            EpisodeButtons.EPISODES ->
                                stringResource(R.string.episode_buttons_episodes_summary, ahead, back)
                        },
                    onClick = {
                        viewModel.setEpisodeButtons(
                            when (episodeButtons) {
                                EpisodeButtons.SKIP -> EpisodeButtons.EPISODES
                                EpisodeButtons.EPISODES -> EpisodeButtons.SKIP
                            },
                        )
                    },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.podcasts_in_all_feeds),
                    subtitle = stringResource(R.string.podcasts_in_all_feeds_summary),
                    checked = podcastsInAllFeeds,
                    onCheckedChange = viewModel::setPodcastsInAllFeeds,
                )
            }
            // Three choices, so a tap goes to the next; the line under it says what the one
            // chosen leaves out.
            item {
                ChoiceRow(
                    title = stringResource(R.string.main_page_shows),
                    value =
                        stringResource(
                            when (mainPageShows) {
                                MainPageShows.EVERYTHING -> R.string.main_page_everything
                                MainPageShows.PODCASTS -> R.string.main_page_podcasts
                                MainPageShows.ARTICLES -> R.string.main_page_articles
                            },
                        ),
                    note =
                        stringResource(
                            when (mainPageShows) {
                                MainPageShows.EVERYTHING -> R.string.main_page_everything_summary
                                MainPageShows.PODCASTS -> R.string.main_page_podcasts_summary
                                MainPageShows.ARTICLES -> R.string.main_page_articles_summary
                            },
                        ),
                    onClick = { viewModel.setMainPageShows(mainPageShows.next()) },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.turn_with_phone),
                    subtitle = stringResource(R.string.turn_with_phone_summary),
                    checked = turnWithPhone,
                    onCheckedChange = viewModel::setTurnWithPhone,
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.only_when_charging),
                    checked = syncOnlyWhenCharging,
                    onCheckedChange = viewModel::setSyncOnlyWhenCharging,
                )
            }
            item {
                StepperRow(
                    title = stringResource(R.string.check_for_updates),
                    value = stringResource(syncFrequency.stringId),
                    onLess = { viewModel.setSyncFrequency(syncFrequency.previous()) },
                    onMore = { viewModel.setSyncFrequency(syncFrequency.next()) },
                )
            }
            // Only on a phone that has DuraSpeed (the Kompakt): without Feeds on its list,
            // nothing is looked for in the background. Its App info page is the one way in.
            if (hasDuraSpeed) {
                item {
                    ValueRow(
                        title = stringResource(R.string.duraspeed_open),
                        value = stringResource(R.string.duraspeed_open_summary),
                        onClick = { DuraSpeed.open(context) },
                    )
                }
            }
            item {
                StepperRow(
                    title = stringResource(R.string.text_scale),
                    value = stringResource(R.string.text_scale_percent, Math.round(textScale * 100f).toString()),
                    onLess = { viewModel.setTextScale((textScale - 0.1f).coerceAtLeast(0.5f)) },
                    onMore = { viewModel.setTextScale((textScale + 0.1f).coerceAtMost(3.0f)) },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_dark),
                    checked = DarkMode.on,
                    onCheckedChange = { DarkMode.set(context, it) },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.show_read_articles),
                    checked = showReadArticles,
                    onCheckedChange = viewModel::setShowReadArticles,
                )
            }
            // Always here, even where it cannot do anything. A row that hides itself on
            // the phone this app was built for is a feature nobody can find; a row that
            // says why it is off can be read.
            item {
                SwitchRow(
                    title = stringResource(R.string.open_title_in_browser),
                    subtitle =
                        stringResource(
                            if (hasBrowser) {
                                R.string.open_title_in_browser_detail
                            } else {
                                R.string.open_title_in_browser_no_browser
                            },
                        ),
                    checked = hasBrowser && openTitleInBrowser,
                    enabled = hasBrowser,
                    onCheckedChange = viewModel::setOpenTitleInBrowser,
                )
            }
            item {
                StepperRow(
                    title = stringResource(R.string.remove_downloaded_articles),
                    value =
                        if (removeDownloadedAfterDays > 0) {
                            stringResource(R.string.remove_downloaded_after_days, removeDownloadedAfterDays)
                        } else {
                            stringResource(R.string.remove_downloaded_never)
                        },
                    onLess = { viewModel.setRemoveDownloadedAfterDays(removeDownloadedAfterDays.stepped(-1)) },
                    onMore = { viewModel.setRemoveDownloadedAfterDays(removeDownloadedAfterDays.stepped(1)) },
                )
            }
            item {
                ClearDownloadedRow(
                    size = downloadedBytes?.let { Formatter.formatShortFileSize(context, it) },
                    onClear = viewModel::clearDownloadedArticles,
                )
            }
            // A door to its own screen, with where it syncs to as its value.
            item {
                ValueRow(
                    title = stringResource(R.string.server_sync_title),
                    value =
                        serverSync.account?.let { account ->
                            stringResource(
                                R.string.server_sync_on,
                                displayHost(account.apiUrl),
                            )
                        } ?: stringResource(R.string.server_sync_off),
                    onClick = onServerSync,
                )
            }
            item {
                ActionRow(title = stringResource(R.string.import_feeds_from_opml), onClick = onImportOpml)
            }
            item {
                ActionRow(title = stringResource(R.string.export_feeds_to_opml), onClick = onExportOpml)
            }
            // Only after a crash: the person sends it to whoever they choose, nothing is sent by itself.
            if (crashNoteKept) item {
                ActionRow(
                    title = stringResource(R.string.share_last_crash),
                    onClick = { CrashNote.shareIntent(context)?.let(context::startActivity) },
                )
            }
            // Last, because forgetting is the one thing on this screen that cannot be taken
            // back, and it is only ever wanted after a capsule has been refused.
            // The heading is over a list, so it waits for the first pinned certificate.
            if (capsuleCertificates.isNotEmpty()) item {
                TextMMD(
                    text = stringResource(R.string.capsule_certificates),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            capsuleCertificates.forEach { known ->
                item(key = known.host) {
                    CertificateRow(
                        host = known.host,
                        until = certificateDate.format(known.expiresAt.atZone(ZoneId.systemDefault())),
                        onForget = { viewModel.forgetCapsuleCertificate(known.host) },
                    )
                }
            }
        }
    }

    if (aboutOpen) AboutDialog(onDismiss = { aboutOpen = false })
}

/** One step along the choices, which run shortest to longest and then never. */
private fun Int.stepped(by: Int): Int {
    val choices = DownloadedArticles.REMOVE_AFTER_DAYS
    val at = choices.indexOf(this).takeIf { it >= 0 } ?: choices.indexOf(DownloadedArticles.DEFAULT_REMOVE_AFTER_DAYS)
    return choices[(at + by).coerceIn(0, choices.size - 1)]
}

/**
 * Clears every downloaded article but the kept ones, after asking in its own face -- the
 * same two taps as forgetting a certificate, and for the same reason: it cannot be undone,
 * and anything cleared has to be fetched again, which needs a network you may not have.
 */
@Composable
private fun ClearDownloadedRow(
    size: String?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var armed by rememberArmedFlag()
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable {
                    if (armed) {
                        onClear()
                        armed = false
                    } else {
                        armed = true
                    }
                }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        TextMMD(text = stringResource(R.string.clear_downloaded_articles))
        when {
            armed ->
                TextMMD(
                    text = stringResource(R.string.clear_downloaded_articles_armed),
                    style = MaterialTheme.typography.bodySmall,
                )
            size != null ->
                TextMMD(
                    text = stringResource(R.string.clear_downloaded_articles_size, size),
                    style = MaterialTheme.typography.bodySmall,
                )
        }
    }
}

private fun SyncFrequency.next(): SyncFrequency {
    val values = SyncFrequency.entries
    return values[(values.indexOf(this) + 1).coerceAtMost(values.size - 1)]
}

private fun SyncFrequency.previous(): SyncFrequency {
    val values = SyncFrequency.entries
    return values[(values.indexOf(this) - 1).coerceAtLeast(0)]
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = enabled) { onCheckedChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TextMMD(text = title)
            // Only where the row cannot say what it does in its own name. This one has to
            // explain that it is off for a reason.
            subtitle?.let {
                TextMMD(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        SwitchMMD(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun StepperRow(
    title: String,
    value: String,
    onLess: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TextMMD(text = title)
            TextMMD(text = value)
        }
        BarAction("−", onLess)
        BarAction("+", onMore)
    }

}

private val certificateDate: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/**
 * One capsule's remembered certificate. The first tap only says what the second will do,
 * and it stays armed until the next other touch, Back or leaving, like removing a feed: forgetting means the
 * next visit trusts whatever it is shown, which is the one moment this whole check exists for.
 */
@Composable
private fun CertificateRow(
    host: String,
    until: String,
    onForget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var armed by rememberArmedFlag(host)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable { if (armed) onForget() else armed = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        TextMMD(text = host)
        TextMMD(
            text =
                if (armed) {
                    stringResource(R.string.capsule_certificate_forget_armed)
                } else {
                    stringResource(R.string.capsule_certificate_until, until)
                },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}


@Composable
private fun ValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        TextMMD(text = title)
        TextMMD(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

/** A setting with a few named choices: the title, the one chosen, and what it means. */
@Composable
private fun ChoiceRow(
    title: String,
    value: String,
    note: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        TextMMD(text = title)
        TextMMD(text = value)
        TextMMD(text = note, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextMMD(
        text = title,
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
    )
}
