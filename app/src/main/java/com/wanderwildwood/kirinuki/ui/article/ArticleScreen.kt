package com.wanderwildwood.kirinuki.ui.article

import com.wanderwildwood.kirinuki.ui.compose.utils.textActions
import androidx.compose.foundation.text.selection.SelectionContainer
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wanderwildwood.kirinuki.model.html.textWeight
import com.wanderwildwood.kirinuki.ui.ReaderColumn
import com.wanderwildwood.kirinuki.ui.ReaderProgressLine
import com.wanderwildwood.kirinuki.ui.rememberReaderProgress
import com.wanderwildwood.kirinuki.ui.dropReaderTrail
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.ui.compose.theme.TopAppBarMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.archmodel.TextToDisplay
import com.wanderwildwood.kirinuki.archmodel.isAudio
import com.wanderwildwood.kirinuki.net.isSmolnetUrl
import com.wanderwildwood.kirinuki.net.isWebUrl
import com.wanderwildwood.kirinuki.ui.compose.theme.HouseButton
import com.wanderwildwood.kirinuki.ui.compose.theme.HOUSE_GAP
import com.wanderwildwood.kirinuki.ui.qr.QrLinkDialog
import com.wanderwildwood.kirinuki.ui.compose.components.BarIcon
import com.wanderwildwood.kirinuki.ui.compose.components.rememberLineFence
import com.wanderwildwood.kirinuki.ui.compose.components.LineFenceCover
import com.wanderwildwood.kirinuki.ui.compose.components.LocalLineFence
import com.wanderwildwood.kirinuki.ui.compose.components.ReaderEdges
import com.wanderwildwood.kirinuki.ui.compose.html.LocalFollowsWebLinks
import com.wanderwildwood.kirinuki.ui.compose.html.LocalSpoken
import com.wanderwildwood.kirinuki.ui.compose.html.linearArticleContent
import com.wanderwildwood.kirinuki.model.readaloud.ReadAloudTimeline
import com.wanderwildwood.kirinuki.ui.compose.theme.Icons
import com.wanderwildwood.kirinuki.ui.compose.theme.TextScaleDialog
import com.wanderwildwood.kirinuki.ui.compose.utils.ProvideScaledText
import com.wanderwildwood.kirinuki.util.hasWebBrowser
import com.wanderwildwood.kirinuki.util.openInBrowser
import com.wanderwildwood.kirinuki.util.canShareText
import com.wanderwildwood.kirinuki.util.shareLink
import kotlinx.coroutines.launch

/**
 * The cutting itself. Title, where it came from, and the text -- the summary the feed
 * carried, or the whole article fetched from the page and kept.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleScreen(
    onBack: () -> Unit,
    onFollowGemini: (String) -> Unit,
    onFollowPage: (String) -> Unit,
    viewModel: ArticleViewModel,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val article by viewModel.article.collectAsStateWithLifecycle()
    val content by viewModel.content.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val showingFullText by viewModel.showingFullText.collectAsStateWithLifecycle()
    val textScale by viewModel.textScale.collectAsStateWithLifecycle()
    val openTitleInBrowser by viewModel.openTitleInBrowser.collectAsStateWithLifecycle()
    val onlyOnWifi by viewModel.onlyOnWifi.collectAsStateWithLifecycle()
    val episodeExtras by viewModel.episodeExtras.collectAsStateWithLifecycle()
    var scaleOpen by remember { mutableStateOf(false) }
    var qrOpen by remember { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = menuOpen) { menuOpen = false }
    val lineFence = rememberLineFence(listState)
    val scope = rememberCoroutineScope()

    val readAloudOpen by viewModel.readAloudOpen.collectAsStateWithLifecycle()
    val readAloud by viewModel.readAloudState.collectAsStateWithLifecycle()
    val script by viewModel.readAloudScript.collectAsStateWithLifecycle()
    // Reckoned at an ordinary pace until the voice has been heard; then at the pace it keeps.
    val timeline = remember(script, readAloud.pace) { ReadAloudTimeline.at(script, readAloud.pace) }
    // The sentence being read, for the text to underline and the page to follow; null when
    // read aloud is closed, so a closed panel leaves no mark on the page, and null once it has
    // read to the end, so the page stays on the last words rather than going back to the top.
    val spoken =
        rememberUpdatedState(
            if (readAloudOpen && !readAloud.finished) script.getOrNull(readAloud.index) else null,
        )
    // Set by a press that moves the voice: the page goes to it even if the reader had paged away.
    var jumpToSpoken by remember { mutableStateOf(false) }
    FollowSpoken(
        spoken = spoken.value,
        content = content,
        title = article?.title.orEmpty(),
        listState = listState,
        jump = { jumpToSpoken.also { jumpToSpoken = false } },
    )
    // Leaving the reader stops the voice; it does not go on reading a page nobody can see.
    DisposableEffect(viewModel) { onDispose { viewModel.closeReadAloud() } }

    val context = LocalContext.current
    // Three things have to be true, and the default is that the first is not: the setting
    // is on, this phone has something that is not the WebView shell, and the cutting
    // remembers where it came from. Anything less and the title is what it always was.
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val articleLink = article?.link
    val hasBrowser = remember(context) { context.hasWebBrowser() }
    val titleOpensPage = openTitleInBrowser && articleLink != null && hasBrowser
    val canShare = remember(context) { context.canShareText() }
    val shareChooserTitle = stringResource(R.string.share_link)

    // The menu lies over the page rather than in a window of its own; while it is up the page
    // behind it is not there for a screen reader either.
    Box(modifier = modifier) {
    Scaffold(
        modifier = if (menuOpen) Modifier.clearAndSetSemantics {} else Modifier,
        topBar = {
            TopAppBarMMD(
                title = {
                    TextMMD(
                        text = article?.feedDisplayTitle.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    BarIcon(
                        icon = Icons.Back,
                        contentDescription = stringResource(R.string.go_back),
                        onClick = onBack,
                    )
                },
                actions = {
                    BarIcon(
                        icon =
                            if (article?.bookmarked == true) {
                                Icons.Star
                            } else {
                                Icons.StarBorder
                            },
                        contentDescription =
                            if (article?.bookmarked == true) {
                                stringResource(R.string.remove_bookmark)
                            } else {
                                stringResource(R.string.add_bookmark)
                            },
                        onClick = { viewModel.toggleBookmarked() },
                    )
                    BarIcon(
                        icon = Icons.More,
                        contentDescription = stringResource(R.string.article_menu),
                        onClick = { menuOpen = true },
                    )
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                CompositionLocalProvider(
                    LocalLineFence provides lineFence,
                    LocalSpoken provides spoken,
                    LocalFollowsWebLinks provides true,
                ) {
                    // Selectable again, as it was before the MMD rebuild dropped it: a word in an
                    // article is what Define and Note are most often wanted for. The menu over a
                    // selection is the shop's, with its ⋮ given back (TextActions.kt).
                    SelectionContainer(modifier = Modifier.textActions()) {
                    ReaderColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                        rowStep = { lineFence.stepToCut() },
                        // Another article, or its full text in place of the summary, has other pages.
                        pageKey = article?.id to showingFullText,
                    ) {
                        item {
                            // The body is bodyLarge through ProvideScaledText, and the title was the
                            // ambient style at no scale at all: a step smaller than the text under it
                            // at 100%, and further adrift at every step of the text scale. Same style,
                            // same scale, bold -- which is the only emphasis there is here.
                            ProvideScaledText(style = MaterialTheme.typography.bodyLarge) {
                                TextMMD(
                                    text = article?.title.orEmpty(),
                                    fontWeight = FontWeight.Bold,
                                    // Underlined only when it leads somewhere. An underline on a title
                                    // that does nothing is the thing this app took out.
                                    textDecoration =
                                        if (titleOpensPage) TextDecoration.Underline else null,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (articleLink != null && titleOpensPage) {
                                                    Modifier.clickable { context.openInBrowser(articleLink) }
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                )
                            }
                        }

                        when (state) {
                            TextToDisplay.CONTENT ->
                                linearArticleContent(
                                    articleContent = content,
                                    // Feeds follows a link itself and hands nothing to the system: a
                                    // stock Kompakt has no browser, only the AOSP WebView test shell,
                                    // which crashes on a real page. A capsule goes to the capsule reader,
                                    // a web page to the page reader, and Back comes back here; a footnote
                                    // moves to its place in this story. An address Feeds cannot read
                                    // (mailto and the like) is not drawn as a link, and does nothing.
                                    onLinkClick = { url, index ->
                                        when (val target = storyLink(url, index, articleLink, article?.feedUrl)) {
                                            is StoryLink.Capsule -> onFollowGemini(target.url)
                                            is StoryLink.Page -> onFollowPage(target.url)
                                            is StoryLink.Place ->
                                                scope.launch {
                                                    listState.dropReaderTrail()
                                                    listState.scrollToItem(target.item)
                                                }
                                            StoryLink.Nowhere -> Unit
                                        }
                                    },
                                )

                            else ->
                                item {
                                    TextMMD(
                                        text = stringResource(state.messageRes()),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                        }

                        // The story's address as a QR code, to finish it on a computer or another
                        // phone, since a stock Kompakt has no browser. At the foot, where a story
                        // is done with, rather than one more icon in a bar that already has to
                        // leave room for the feed's name. Beside it, the same address handed to
                        // another app (a note, a message), when something other than Feeds takes it.
                        // Above them, on a phone that does have a browser, the page itself.
                        if (articleLink != null && (isWebUrl(articleLink) || isSmolnetUrl(articleLink))) {
                            item {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(HOUSE_GAP),
                                ) {
                                    if (hasBrowser && isWebUrl(articleLink)) {
                                        HouseButton(
                                            label = stringResource(R.string.gemini_open_in_browser),
                                            onClick = { context.openInBrowser(articleLink) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    // Same height for both, though only the QR label wraps at half width.
                                    Row(
                                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                        horizontalArrangement = Arrangement.spacedBy(HOUSE_GAP),
                                    ) {
                                        HouseButton(
                                            label = stringResource(R.string.qr_show_link),
                                            onClick = { qrOpen = true },
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            maxLines = 2,
                                        )
                                        if (canShare) {
                                            HouseButton(
                                                label = stringResource(R.string.share_link),
                                                onClick = {
                                                    context.shareLink(
                                                        title = article?.title.orEmpty(),
                                                        link = articleLink,
                                                        chooserTitle = shareChooserTitle,
                                                    )
                                                },
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                maxLines = 2,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }

                // The line the bottom edge cuts is covered, so the page stops on a whole one.
                LineFenceCover(fence = lineFence, insetTop = 8.dp, insetBottom = 8.dp)

                // Last, so it is on top: the edges take their taps before the text
                // under them does.
                ReaderEdges(listState = listState)
            }

            // How far in, for a story longer than a screen: under the text.
            ReaderProgressLine(
                progress =
                    rememberReaderProgress(
                        listState,
                        pageKey = article?.id to showingFullText,
                        // Row 0 is the title; the story's blocks follow it, and the link buttons end it.
                        weight = { row ->
                            when {
                                row == 0 -> article?.title?.length
                                state == TextToDisplay.CONTENT -> content.elements.getOrNull(row - 1)?.textWeight()
                                else -> null
                            }
                        },
                    ),
            )

            // While it is reading aloud (or getting ready to), its strip is under the text, where
            // an episode's player is. It is started from the menu. Not for an episode, which has
            // its own sound.
            if (readAloudOpen && article != null && article?.enclosure?.isAudio != true) {
                ReadAloudPanel(
                    compact = sideways,
                    onStop = viewModel::toggleReadAloud,
                    state = readAloud,
                    timeline = timeline,
                    onPlayOrPause = viewModel::playOrPauseReadAloud,
                    onSeek = { index ->
                        jumpToSpoken = true
                        viewModel.seekReadAloud(index)
                    },
                )
            }

            // A podcast episode: the text above is its show notes, and the sound is played
            // from here. Outside the page-turning edges, which cover the whole text.
            val current = article
            if (current != null && current.enclosure.isAudio) {
                EpisodePanel(
                    episode =
                        Episode(
                            itemId = current.id,
                            url = current.enclosure.link,
                            title = current.title,
                            show = current.feedDisplayTitle,
                        ),
                    onlyOnWifi = onlyOnWifi,
                    extras = episodeExtras,
                    onKeepExtras = viewModel::keepExtras,
                )
            }
        }
    }

    if (menuOpen) {
        val item = article
        val isEpisode = item?.enclosure?.isAudio == true
        ArticleMenu(
            entries =
                buildList {
                    if (item != null && !isEpisode) {
                        add(
                            MenuEntry(
                                stringResource(if (readAloudOpen) R.string.read_aloud_close else R.string.read_aloud),
                                viewModel::toggleReadAloud,
                            ),
                        )
                    }
                    add(
                        MenuEntry(
                            stringResource(if (showingFullText) R.string.show_summary else R.string.fetch_full_article),
                        ) { viewModel.toggleFullText() },
                    )
                    // The setting is in settings, where it is set once. This is the same setting
                    // reached from the one screen where the size is a question you can actually
                    // answer, because the page you are judging is behind it.
                    add(MenuEntry(stringResource(R.string.text_scale)) { scaleOpen = true })
                    // An article is read once opened and an episode once heard to the end; this
                    // says so, or takes it back, by hand.
                    if (item != null) {
                        add(
                            MenuEntry(
                                stringResource(
                                    when {
                                        isEpisode && item.unread -> R.string.mark_played
                                        isEpisode -> R.string.mark_unplayed
                                        item.unread -> R.string.mark_read
                                        else -> R.string.mark_unread
                                    },
                                ),
                            ) { viewModel.togglePlayed() },
                        )
                    }
                },
            onDismiss = { menuOpen = false },
        )
    }
    }

    if (qrOpen && articleLink != null) {
        QrLinkDialog(link = articleLink, onDismiss = { qrOpen = false })
    }

    if (scaleOpen) {
        TextScaleDialog(
            scale = textScale,
            onScale = viewModel::setTextScale,
            onDismiss = { scaleOpen = false },
        )
    }
}

/**
 * What went wrong is said plainly, rather than left as an empty page.
 */
private fun TextToDisplay.messageRes(): Int =
    when (this) {
        TextToDisplay.CONTENT -> R.string.empty_article
        TextToDisplay.LOADING_FULLTEXT -> R.string.fetching_full_article
        TextToDisplay.FAILED_TO_LOAD_FULLTEXT -> R.string.failed_to_fetch_full_article
        TextToDisplay.FAILED_MISSING_BODY -> R.string.failed_to_fetch_full_article_missing_body
        TextToDisplay.FAILED_MISSING_LINK -> R.string.failed_to_fetch_full_article_missing_link
        TextToDisplay.FAILED_NOT_HTML -> R.string.failed_to_fetch_full_article_not_html
        TextToDisplay.FAILED_FULLTEXT_TOO_LARGE -> R.string.failed_to_fetch_full_article_too_large
    }
