package com.wanderwildwood.kirinuki.ui.addfeed

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.imePadding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.db.room.isSavedPages
import com.wanderwildwood.kirinuki.model.AddressLook
import com.wanderwildwood.kirinuki.model.isToRead
import com.wanderwildwood.kirinuki.net.isSmolnetUrl
import com.wanderwildwood.kirinuki.net.isWebUrl
import com.wanderwildwood.kirinuki.podcast.isLocalFolder
import com.wanderwildwood.kirinuki.ui.FilesPicker
import com.wanderwildwood.kirinuki.ui.compose.components.BarIcon
import com.wanderwildwood.kirinuki.ui.compose.components.DottedRule
import com.wanderwildwood.kirinuki.ui.compose.theme.Icons
import com.wanderwildwood.kirinuki.ui.compose.theme.TopAppBarMMD
import com.wanderwildwood.kirinuki.ui.qr.QrScanScreen
import com.wanderwildwood.kirinuki.ui.compose.theme.rememberArmedFlag

/**
 * One screen for subscribing and for changing a feed afterwards, because the two hold the
 * same three things. Given a feed it arrives filled in and saves; given nothing it is
 * blank and subscribes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFeedScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onRead: (String) -> Unit,
    onReadPage: (String) -> Unit,
    viewModel: AddFeedViewModel,
    modifier: Modifier = Modifier,
    initialUrl: String = "",
    feedId: Long = ID_UNSET,
) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var title by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    var fullText by rememberSaveable { mutableStateOf(false) }
    var blockRules by rememberSaveable { mutableStateOf("") }
    var allowRules by rememberSaveable { mutableStateOf("") }
    // The feed arrives after the first composition, and it must fill the boxes once and
    // then leave them alone: without this, a second emission would undo what was typed.
    var filledIn by rememberSaveable { mutableStateOf(false) }
    val error by viewModel.error.collectAsStateWithLifecycle()
    val formScroll = rememberScrollState()
    // The message sits under the address box at the top; a press of Subscribe at the foot
    // of a scrolled form would otherwise leave it out of sight.
    LaunchedEffect(error) { if (error != null) formScroll.scrollTo(0) }
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    val editing = feedId > ID_UNSET
    val looking by viewModel.looking.collectAsStateWithLifecycle()
    // The scanner takes the whole screen while it is open, and hands back only an address the
    // box could have been given by hand; Subscribe, or Save page, is still the reader's press.
    var scanning by rememberSaveable { mutableStateOf(false) }
    var inRules by rememberSaveable { mutableStateOf(false) }
    var pickingFolder by rememberSaveable { mutableStateOf(false) }
    // Find a podcast takes the whole screen too, and hands back a show's feed to subscribe to.
    var finding by rememberSaveable { mutableStateOf(false) }
    val podcastSearch by viewModel.podcastSearch.collectAsStateWithLifecycle()
    val looked by viewModel.looked.collectAsStateWithLifecycle()
    // Only while it is still about the address in the box: an edit leaves it behind.
    val look = looked?.takeIf { it.address == addressKey(url) }?.look

    // Stays armed until the next other touch, Back or leaving the screen.
    var armed by rememberArmedFlag()

    // A folder of sound files is followed as one podcast; the picker's answer is all it needs.
    val pickFolder =
        rememberLauncherForActivityResult(OpenAudioFolder()) { uri ->
            if (uri != null) viewModel.addFolder(uri)
        }
    val isFolder = feed?.isLocalFolder == true

    LaunchedEffect(feedId) { viewModel.load(feedId) }

    // A shared link arrives whole, so it is looked at straight away, once: is it a feed, a
    // site naming one, or a single story? A typed one is looked at when Subscribe is pressed.
    LaunchedEffect(initialUrl) {
        if (!editing && initialUrl.isNotBlank()) viewModel.look(initialUrl)
    }

    LaunchedEffect(feed) {
        val loaded = feed
        // The id has to match: the view model is reused, so the feed left over from the
        // last visit is what is in hand until this one's read comes back.
        if (loaded == null || loaded.id != feedId || filledIn) return@LaunchedEffect
        url = loaded.url.toString()
        // The name it goes by, which is a custom one only if it has been given one. An
        // empty box would be a feed that looks nameless, and there is nowhere else on this
        // screen to read the name off. Saving it back unchanged stores nothing: the view
        // model drops a custom title that only repeats what the feed calls itself.
        title = loaded.displayTitle
        folder = loaded.tag
        fullText = loaded.fullTextByDefault
        blockRules = loaded.blockRules
        allowRules = loaded.allowRules
        filledIn = true
    }

    LaunchedEffect(saved) {
        if (saved) {
            viewModel.savedHandled()
            onSaved()
        }
    }

    if (finding) {
        PodcastSearchScreen(
            state = podcastSearch,
            onSearch = viewModel::searchPodcasts,
            onPick = { show ->
                url = show.feedUrl
                finding = false
                viewModel.save(url = show.feedUrl, title = "", folder = "")
            },
            onClose = { finding = false },
            modifier = modifier,
        )
        return
    }

    if (scanning) {
        QrScanScreen(
            onScanned = { scanned ->
                url = scanned
                viewModel.clearError()
                scanning = false
                viewModel.look(scanned)
            },
            onClose = { scanning = false },
            modifier = modifier,
        )
        return
    }

    // The rules page is the same screen showing other boxes, so nothing typed is left behind.
    BackHandler(enabled = inRules) { inRules = false }

    val existingFolders = folders.filter { it.isNotBlank() }
    if (pickingFolder) {
        FolderDialog(
            folders = existingFolders,
            onPick = {
                folder = it
                pickingFolder = false
            },
            onDismiss = { pickingFolder = false },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBarMMD(
                title = {
                    TextMMD(
                        text =
                            stringResource(
                                when {
                                    inRules -> R.string.rules_title
                                    editing -> R.string.edit_feed
                                    else -> R.string.add_feed
                                },
                            ),
                    )
                },
                navigationIcon = {
                    BarIcon(
                        icon = Icons.Back,
                        contentDescription = stringResource(R.string.go_back),
                        onClick = { if (inRules) inRules = false else onBack() },
                    )
                },
            )
        },
    ) { padding ->
        if (inRules) {
            FeedRules(
                blockRules = blockRules,
                onBlockRules = { blockRules = it },
                allowRules = allowRules,
                onAllowRules = { allowRules = it },
                modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            )
            return@Scaffold
        }
        // The keyboard takes the foot of the panel: the form gives it the room, so
        // the box being typed in scrolls up above the keys instead of under them.
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            // The foot sits at the bottom of the page when the form is short, and follows the
            // form when it is not: sideways, large text, or a long note about the address.
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(formScroll)
                        .heightIn(min = maxHeight)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Column {
                    // The pages feed has an address nothing answers at, and changing it would only
                    // stop it being the pages feed. There is nothing in the box worth reading.
                    // Nor has a folder on the phone: its address is the one the picker gave.
                    if (feed?.isSavedPages != true && !isFolder) {
                        QuietField(
                            value = url,
                            onValueChange = {
                                url = it
                                if (error != null) viewModel.clearError()
                            },
                            placeholder = stringResource(R.string.add_feed_url),
                            keyboardType = KeyboardType.Uri,
                            textStyle = MaterialTheme.typography.titleMedium,
                        )
                        HorizontalDivider(thickness = 1.5.dp, color = MaterialTheme.colorScheme.onSurface)
                        // Said under the box it is about, not at the foot of the page where the
                        // one who pressed Subscribe has to look to find out why nothing happened.
                        if (error != null) {
                            TextMMD(
                                text = stringResource(R.string.add_feed_url_invalid),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            )
                        }
                        // The other ways in, offered while the box is empty, which is when they
                        // are of use.
                        if (!editing && url.isBlank()) {
                            // By name, for someone who knows the show but not where its feed is.
                            OpenRow(
                                title = stringResource(R.string.find_podcast),
                                onClick = { finding = true },
                            )
                            DottedRule(start = 0.dp)
                            // The Kompakt has no browser to find a feed with, so the address is often
                            // found on a computer, and a QR code made there is the short way across.
                            OpenRow(
                                title = stringResource(R.string.qr_scan),
                                onClick = { scanning = true },
                            )
                            DottedRule(start = 0.dp)
                            // Sound files already on the phone, for someone with no feed to give.
                            OpenRow(
                                title = stringResource(R.string.add_audio_folder),
                                onClick = { pickFolder.launch(null) },
                            )
                            DottedRule(start = 0.dp)
                        }
                        // What the address turned out to be, said where it was given, with reading the
                        // page on offer beside whatever was found -- rather than guessed at silently.
                        if (!editing && look != null) {
                            LookedAtNote(look = look)
                            if (look.isToRead || look is AddressLook.PageWithFeed) {
                                val read = { onReadPage(addressKey(url).orEmpty()) }
                                if (look.isToRead) {
                                    ButtonMMD(onClick = read, modifier = Modifier.fillMaxWidth()) {
                                        TextMMD(text = stringResource(R.string.read_this_page))
                                    }
                                } else {
                                    OutlinedButtonMMD(onClick = read, modifier = Modifier.fillMaxWidth()) {
                                        TextMMD(text = stringResource(R.string.read_this_page))
                                    }
                                }
                            }
                        }
                    }
                    // Nothing to name or file away until there is an address.
                    if (formShown(editing, url)) {
                        QuietField(
                            value = title,
                            onValueChange = { title = it },
                            label = stringResource(R.string.feed_name),
                        )
                        DottedRule(start = 0.dp)
                        // A folder is only a word the feeds agree on, so a folder typed a second time
                        // slightly differently is a second folder. The ones already in use are one tap
                        // away, which is also the only place in the app they can be read off.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            QuietField(
                                value = folder,
                                onValueChange = { folder = it },
                                label = stringResource(R.string.feed_folder),
                                modifier = Modifier.weight(1f),
                            )
                            if (existingFolders.isNotEmpty()) {
                                OpenFoldersButton(onClick = { pickingFolder = true })
                            }
                        }
                        DottedRule(start = 0.dp)
                        // A folder has no web page behind its files and nothing to filter: only its
                        // name and where it is listed.
                        if (!isFolder) {
                            // The answer to a feed that carries only a paragraph. Before this it existed
                            // and was reachable only by hand-editing an OPML file and importing it, which
                            // is not a setting anybody can find. What it costs is said on the rules page.
                            SwitchRow(
                                title = stringResource(R.string.full_text_by_default),
                                checked = fullText,
                                onCheckedChange = { fullText = it },
                            )
                            DottedRule(start = 0.dp)
                            OpenRow(
                                title = stringResource(R.string.rules_for_what_comes_in),
                                note =
                                    when (rulesNote(blockRules, allowRules)) {
                                        RulesNote.NONE -> null
                                        RulesNote.SET -> stringResource(R.string.rules_set)
                                        RulesNote.LINES_IGNORED -> stringResource(R.string.rules_line_ignored)
                                    },
                                onClick = { inRules = true },
                            )
                            DottedRule(start = 0.dp)
                        }
                    }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 16.dp),
                ) {
                    val subscribe = {
                        viewModel.save(
                            url = url,
                            title = title,
                            folder = folder,
                            feedId = feedId,
                            fullTextByDefault = fullText,
                            blockRules = blockRules,
                            allowRules = allowRules,
                        )
                    }
                    // A story has Read this page as its first button, at the top; subscribing to it
                    // is still allowed, but it is the second thing, and says so.
                    if (!editing && look?.isToRead == true) {
                        OutlinedButtonMMD(
                            onClick = subscribe,
                            enabled = !looking,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextMMD(text = stringResource(R.string.subscribe_anyway))
                        }
                    } else if (formShown(editing, url)) {
                        ButtonMMD(
                            onClick = subscribe,
                            enabled = url.isNotBlank() && !looking,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextMMD(
                                text =
                                    stringResource(
                                        if (editing) R.string.save else R.string.subscribe,
                                    ),
                            )
                        }
                    }

                    // A site's address is looked at for the feed it names before it is saved, which
                    // takes a moment on a slow network; said, so the press does not look ignored.
                    if (looking) {
                        TextMMD(
                            text = stringResource(R.string.add_feed_looking),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    // A capsule address is as likely to be a page as a gemlog, and subscribing to
                    // a page gets you a feed that can never have an entry in it. Offer the other
                    // thing here rather than making that the only way in.
                    if (isSmolnetUrl(url.trim())) {
                        OutlinedButtonMMD(
                            onClick = { onRead(url.trim()) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextMMD(text = stringResource(R.string.read_it))
                        }
                    }

                    // An article's address is what gets shared, far more often than a feed's, and
                    // subscribing to it finds no feed. Keeping the page is what was meant.
                    if (!editing && isWebUrl(url.trim())) {
                        OutlinedButtonMMD(
                            onClick = { viewModel.savePage(url) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextMMD(text = stringResource(R.string.save_page))
                        }
                    }

                    // Last, after everything that only adjusts -- see STYLE.md. Unsubscribing cannot
                    // be undone, so the button asks in its own face rather than stacking a dialog on
                    // a screen, and it disarms itself, because a live delete left under a thumb is a
                    // trap for whoever picks the phone up next.
                    if (editing) {
                        OutlinedButtonMMD(
                            onClick = { if (armed) viewModel.delete(feedId) else armed = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextMMD(
                                text =
                                    stringResource(
                                        if (armed) R.string.remove_feed_armed else R.string.remove_feed,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Choose a folder, kept across restarts: read access, and the grant asked for as one that
 * lasts. Files answers it when installed, as for every other picker in the app.
 */
private class OpenAudioFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(
        context: Context,
        input: Uri?,
    ): Intent =
        FilesPicker.aim(
            context,
            super.createIntent(context, input).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            ),
        )
}

/** What fetching the address showed, in a sentence. */
@Composable
private fun LookedAtNote(look: AddressLook) {
    val text =
        when (look) {
            is AddressLook.Feed ->
                look.title?.let { stringResource(R.string.looked_feed_named, it) }
                    ?: stringResource(R.string.looked_feed)
            is AddressLook.PageWithFeed -> stringResource(R.string.looked_page_with_feed, look.feedUrl.toString())
            is AddressLook.Page ->
                look.pageTitle?.let { stringResource(R.string.looked_story_named, it) }
                    ?: stringResource(R.string.looked_story)
            AddressLook.TextFile -> stringResource(R.string.looked_text_file)
            AddressLook.Neither -> stringResource(R.string.looked_neither)
        }
    TextMMD(text = text, modifier = Modifier.fillMaxWidth())
}

/** The rest of the form is of use only for a feed that exists or an address that is given. */
internal fun formShown(
    editing: Boolean,
    url: String,
): Boolean = editing || url.isNotBlank()
