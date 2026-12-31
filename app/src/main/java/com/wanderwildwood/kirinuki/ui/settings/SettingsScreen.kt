package com.wanderwildwood.kirinuki.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mudita.mmd.components.switcher.SwitchMMD
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.CrashNote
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
import com.wanderwildwood.kirinuki.ui.compose.theme.TopAppBarMMD
import com.wanderwildwood.kirinuki.ui.compose.theme.rememberArmedFlag
import com.wanderwildwood.kirinuki.util.DuraSpeed
import com.wanderwildwood.kirinuki.util.hasWebBrowser
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The first settings page and the pages its rows open. Saveable, so a turn keeps the page. */
private enum class SettingsPage { MAIN, READING, FETCHING, PODCASTS, FEEDS, CERTIFICATES }

/** The settings a press opens in a dialog, with the explanation and the choices. */
private enum class OpenedSetting {
    EPISODES_WIFI, EPISODES_PLACE, PLAY_NEXT, EPISODE_BUTTONS, PODCASTS_IN_ALL,
    MAIN_PAGE, TURN, TITLE_IN_BROWSER, DURASPEED,
}

/**
 * Everything worth deciding: a short first page, and a page each for reading, fetching,
 * podcasts and feeds. What is not here is not a setting: the app has one look, and it is MMD's.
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

    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    var opened by rememberSaveable { mutableStateOf<OpenedSetting?>(null) }
    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }

    val textScalePercent =
        stringResource(R.string.text_scale_percent, Math.round(textScale * 100f).toString())
    val placeName =
        stringResource(
            when (episodesPlace) {
                EpisodePlace.PHONE -> R.string.episodes_saved_phone
                EpisodePlace.CARD -> R.string.episodes_saved_card
            },
        )
    val buttonsName =
        stringResource(
            when (episodeButtons) {
                EpisodeButtons.SKIP -> R.string.episode_buttons_skip
                EpisodeButtons.EPISODES -> R.string.episode_buttons_episodes
            },
        )
    val mainPageName = stringResource(mainPageShows.nameId())

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBarMMD(
                title = {
                    TextMMD(
                        text =
                            stringResource(
                                when (page) {
                                    SettingsPage.MAIN -> R.string.action_settings
                                    SettingsPage.READING -> R.string.settings_page_reading
                                    SettingsPage.FETCHING -> R.string.settings_page_fetching
                                    SettingsPage.PODCASTS -> R.string.settings_page_podcasts
                                    SettingsPage.FEEDS -> R.string.settings_page_feeds
                                    SettingsPage.CERTIFICATES -> R.string.capsule_certificates
                                },
                            ),
                    )
                },
                navigationIcon = {
                    BarIcon(
                        icon = Icons.Back,
                        contentDescription = stringResource(R.string.go_back),
                        onClick = { if (page == SettingsPage.MAIN) onBack() else page = SettingsPage.MAIN },
                    )
                },
                // About is not a setting, and it is the one thing a stranger looks for
                // before trusting an app. An i in the top right, as everywhere else here.
                actions = {
                    if (page == SettingsPage.MAIN) {
                        BarIcon(
                            icon = Icons.Info,
                            contentDescription = stringResource(R.string.about),
                            onClick = { aboutOpen = true },
                        )
                    }
                },
            )
        },
    ) { padding ->
        // MMD's list, not a scrolling Column: it steps four rows to a swipe and stops, with no
        // scrollbar beside it. A screen that coasts was the one screen in
        // the app that did not behave like the phone it is on.
        // Keyed by the page, so each page opens at its top.
        key(page) {
            PagedColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
            ) {
                when (page) {
                    SettingsPage.MAIN -> {
                        item {
                            PageRow(
                                title = stringResource(R.string.settings_page_reading),
                                value = stringResource(R.string.settings_reading_value, textScalePercent),
                                onClick = { page = SettingsPage.READING },
                            )
                        }
                        item {
                            PageRow(
                                title = stringResource(R.string.settings_page_fetching),
                                value = stringResource(syncFrequency.stringId),
                                onClick = { page = SettingsPage.FETCHING },
                            )
                        }
                        item {
                            PageRow(
                                title = stringResource(R.string.settings_page_podcasts),
                                onClick = { page = SettingsPage.PODCASTS },
                            )
                        }
                        item {
                            PageRow(
                                title = stringResource(R.string.settings_page_feeds),
                                value = mainPageName,
                                onClick = { page = SettingsPage.FEEDS },
                            )
                        }
                        // A door to its own screen, with where it syncs to as its value.
                        item {
                            PageRow(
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
                        // It waits for the first pinned certificate.
                        if (capsuleCertificates.isNotEmpty()) item {
                            PageRow(
                                title = stringResource(R.string.capsule_certificates),
                                value = stringResource(R.string.capsule_certificates_count, capsuleCertificates.size),
                                onClick = { page = SettingsPage.CERTIFICATES },
                            )
                        }
                        // Only after a crash: the person sends it to whoever they choose, nothing is sent by itself.
                        if (crashNoteKept) item {
                            ActionRow(
                                title = stringResource(R.string.share_last_crash),
                                onClick = { CrashNote.shareIntent(context)?.let(context::startActivity) },
                            )
                        }
                    }

                    SettingsPage.READING -> {
                        item {
                            StepperRow(
                                title = stringResource(R.string.text_scale),
                                value = textScalePercent,
                                onLess = { viewModel.setTextScale((textScale - 0.1f).coerceAtLeast(0.5f)) },
                                onMore = { viewModel.setTextScale((textScale + 0.1f).coerceAtMost(3.0f)) },
                            )
                        }
                        item {
                            SwitchRow(
                                title = stringResource(R.string.turn_with_phone),
                                checked = turnWithPhone,
                                onCheckedChange = viewModel::setTurnWithPhone,
                                onOpen = { opened = OpenedSetting.TURN },
                            )
                        }
                        if (DarkMode.ownSwitch(context)) item {
                            SwitchRow(
                                title = stringResource(R.string.settings_dark),
                                checked = DarkMode.on,
                                onCheckedChange = { DarkMode.set(context, it) },
                            )
                        }
                        // Always here, even where it cannot do anything. A row that hides itself on
                        // the phone this app was built for is a feature nobody can find; a row that
                        // says why it is off can be read.
                        item {
                            SwitchRow(
                                title = stringResource(R.string.open_title_in_browser),
                                value =
                                    if (hasBrowser) {
                                        null
                                    } else {
                                        stringResource(R.string.open_title_in_browser_none)
                                    },
                                checked = hasBrowser && openTitleInBrowser,
                                enabled = hasBrowser,
                                onCheckedChange = viewModel::setOpenTitleInBrowser,
                                onOpen = { opened = OpenedSetting.TITLE_IN_BROWSER },
                            )
                        }
                    }

                    SettingsPage.FETCHING -> {
                        item {
                            SwitchRow(
                                title = stringResource(R.string.only_on_wifi),
                                checked = syncOnlyOnWifi,
                                onCheckedChange = viewModel::setSyncOnlyOnWifi,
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
                                PageRow(
                                    title = stringResource(R.string.duraspeed_open),
                                    value = stringResource(R.string.duraspeed_open_value),
                                    onClick = { opened = OpenedSetting.DURASPEED },
                                )
                            }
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
                    }

                    SettingsPage.PODCASTS -> {
                        item {
                            SwitchRow(
                                title = stringResource(R.string.episodes_only_on_wifi),
                                checked = episodesOnlyOnWifi,
                                onCheckedChange = viewModel::setEpisodesOnlyOnWifi,
                                onOpen = { opened = OpenedSetting.EPISODES_WIFI },
                            )
                        }
                        // Only with a card in the slot: without one there is nothing to choose.
                        if (cardMounted) {
                            item {
                                ValueRow(
                                    title = stringResource(R.string.episodes_saved_where),
                                    value = placeName,
                                    onClick = { opened = OpenedSetting.EPISODES_PLACE },
                                )
                            }
                        }
                        item {
                            SwitchRow(
                                title = stringResource(R.string.play_next_episode),
                                checked = playNextEpisode,
                                onCheckedChange = viewModel::setPlayNextEpisode,
                                onOpen = { opened = OpenedSetting.PLAY_NEXT },
                            )
                        }
                        item {
                            ValueRow(
                                title = stringResource(R.string.episode_buttons),
                                value = buttonsName,
                                onClick = { opened = OpenedSetting.EPISODE_BUTTONS },
                            )
                        }
                        item {
                            SwitchRow(
                                title = stringResource(R.string.podcasts_in_all_feeds),
                                checked = podcastsInAllFeeds,
                                onCheckedChange = viewModel::setPodcastsInAllFeeds,
                                onOpen = { opened = OpenedSetting.PODCASTS_IN_ALL },
                            )
                        }
                    }

                    SettingsPage.FEEDS -> {
                        item {
                            ValueRow(
                                title = stringResource(R.string.main_page_shows),
                                value = mainPageName,
                                onClick = { opened = OpenedSetting.MAIN_PAGE },
                            )
                        }
                        item {
                            SwitchRow(
                                title = stringResource(R.string.show_read_articles),
                                checked = showReadArticles,
                                onCheckedChange = viewModel::setShowReadArticles,
                            )
                        }
                        item {
                            ActionRow(title = stringResource(R.string.import_feeds_from_opml), onClick = onImportOpml)
                        }
                        item {
                            ActionRow(title = stringResource(R.string.export_feeds_to_opml), onClick = onExportOpml)
                        }
                    }

                    // Forgetting cannot be taken back, and it is only ever wanted after a capsule
                    // has been refused.
                    SettingsPage.CERTIFICATES ->
                        capsuleCertificates.forEach { known ->
                            item(key = known.host) {
                                CertificateRow(
                                    host = known.host,
                                    until = certificateDate.format(known.expiresAt.atZone(ZoneId.systemDefault())),
                                    onForget = {
                                        // With the last one gone there is no list to stay on.
                                        if (capsuleCertificates.size == 1) page = SettingsPage.MAIN
                                        viewModel.forgetCapsuleCertificate(known.host)
                                    },
                                )
                            }
                        }
                }
            }
        }
    }

    val close = { opened = null }
    val offOn = listOf(stringResource(R.string.settings_off), stringResource(R.string.settings_on))

    @Composable
    fun onOff(
        title: Int,
        explanation: Int,
        on: Boolean,
        set: (Boolean) -> Unit,
    ) {
        ChoiceDialog(
            title = stringResource(title),
            explanation = stringResource(explanation),
            options = offOn.map { SettingChoice(it) },
            selected = if (on) 1 else 0,
            onSelect = { set(it == 1) },
            onDismiss = close,
        )
    }

    when (opened) {
        null -> Unit
        OpenedSetting.EPISODES_WIFI ->
            onOff(
                R.string.episodes_only_on_wifi,
                R.string.episodes_only_on_wifi_summary,
                episodesOnlyOnWifi,
                viewModel::setEpisodesOnlyOnWifi,
            )
        OpenedSetting.PLAY_NEXT ->
            onOff(
                R.string.play_next_episode,
                R.string.play_next_episode_summary,
                playNextEpisode,
                viewModel::setPlayNextEpisode,
            )
        OpenedSetting.PODCASTS_IN_ALL ->
            onOff(
                R.string.podcasts_in_all_feeds,
                R.string.podcasts_in_all_feeds_summary,
                podcastsInAllFeeds,
                viewModel::setPodcastsInAllFeeds,
            )
        OpenedSetting.TURN ->
            onOff(
                R.string.turn_with_phone,
                R.string.turn_with_phone_summary,
                turnWithPhone,
                viewModel::setTurnWithPhone,
            )
        OpenedSetting.TITLE_IN_BROWSER ->
            ChoiceDialog(
                title = stringResource(R.string.open_title_in_browser),
                explanation =
                    stringResource(
                        if (hasBrowser) {
                            R.string.open_title_in_browser_detail
                        } else {
                            R.string.open_title_in_browser_no_browser
                        },
                    ),
                // Nothing to choose where there is nothing to open a page with.
                options = if (hasBrowser) offOn.map { SettingChoice(it) } else emptyList(),
                selected = if (openTitleInBrowser) 1 else 0,
                onSelect = { viewModel.setOpenTitleInBrowser(it == 1) },
                onDismiss = close,
            )
        OpenedSetting.EPISODES_PLACE ->
            ChoiceDialog(
                title = stringResource(R.string.episodes_saved_where),
                explanation = stringResource(R.string.episodes_saved_where_summary),
                options =
                    listOf(
                        SettingChoice(stringResource(R.string.episodes_saved_phone)),
                        SettingChoice(stringResource(R.string.episodes_saved_card)),
                    ),
                selected = if (episodesPlace == EpisodePlace.PHONE) 0 else 1,
                onSelect = { viewModel.setEpisodesPlace(if (it == 0) EpisodePlace.PHONE else EpisodePlace.CARD) },
                onDismiss = close,
            )
        OpenedSetting.EPISODE_BUTTONS -> {
            val ahead = (EpisodeService.SEEK_FORWARD_MS / 1000).toInt()
            val back = (EpisodeService.SEEK_BACK_MS / 1000).toInt()
            ChoiceDialog(
                title = stringResource(R.string.episode_buttons),
                options =
                    listOf(
                        SettingChoice(
                            stringResource(R.string.episode_buttons_skip),
                            stringResource(R.string.episode_buttons_skip_summary, ahead, back),
                        ),
                        SettingChoice(
                            stringResource(R.string.episode_buttons_episodes),
                            stringResource(R.string.episode_buttons_episodes_summary, ahead, back),
                        ),
                    ),
                selected = if (episodeButtons == EpisodeButtons.SKIP) 0 else 1,
                onSelect = { viewModel.setEpisodeButtons(if (it == 0) EpisodeButtons.SKIP else EpisodeButtons.EPISODES) },
                onDismiss = close,
            )
        }
        OpenedSetting.MAIN_PAGE ->
            ChoiceDialog(
                title = stringResource(R.string.main_page_shows),
                options =
                    MainPageShows.entries.map {
                        SettingChoice(stringResource(it.nameId()), stringResource(it.noteId()))
                    },
                selected = MainPageShows.entries.indexOf(mainPageShows),
                onSelect = { viewModel.setMainPageShows(MainPageShows.entries[it]) },
                onDismiss = close,
            )
        OpenedSetting.DURASPEED ->
            ContinueDialog(
                title = stringResource(R.string.duraspeed_open),
                explanation = stringResource(R.string.duraspeed_open_summary),
                onContinue = {
                    opened = null
                    DuraSpeed.open(context)
                },
                onDismiss = close,
            )
    }

    if (aboutOpen) AboutDialog(onDismiss = { aboutOpen = false })
}

private fun MainPageShows.nameId(): Int =
    when (this) {
        MainPageShows.EVERYTHING -> R.string.main_page_everything
        MainPageShows.PODCASTS -> R.string.main_page_podcasts
        MainPageShows.ARTICLES -> R.string.main_page_articles
    }

private fun MainPageShows.noteId(): Int =
    when (this) {
        MainPageShows.EVERYTHING -> R.string.main_page_everything_summary
        MainPageShows.PODCASTS -> R.string.main_page_podcasts_summary
        MainPageShows.ARTICLES -> R.string.main_page_articles_summary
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

/**
 * On or off, on the row. Where there is something to explain, [onOpen] is given and the row has
 * two presses: the switch turns it, the name opens the explanation. Without it the whole row
 * turns the switch.
 */
@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    enabled: Boolean = true,
    onOpen: (() -> Unit)? = null,
) {
    val whole =
        Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().then(if (onOpen == null) whole else Modifier),
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            modifier =
                Modifier
                    .weight(1f)
                    .then(
                        if (onOpen == null) {
                            Modifier
                        } else {
                            Modifier.clickable(
                                role = Role.Button,
                                onClickLabel = stringResource(R.string.settings_explain),
                                onClick = onOpen,
                            )
                        },
                    ).heightIn(min = 48.dp)
                    .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        ) {
            TextMMD(text = title)
            value?.let { TextMMD(text = it, style = MaterialTheme.typography.bodySmall) }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .then(if (onOpen == null) Modifier else whole.semantics { contentDescription = title })
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            SwitchMMD(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.clearAndSetSemantics {})
        }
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
            TextMMD(text = value, style = MaterialTheme.typography.bodySmall)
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
