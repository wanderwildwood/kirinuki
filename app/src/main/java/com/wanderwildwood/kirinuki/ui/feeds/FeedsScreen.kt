package com.wanderwildwood.kirinuki.ui.feeds

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.wanderwildwood.kirinuki.ui.compose.components.DottedRule
import com.wanderwildwood.kirinuki.ui.PagedColumn
import com.wanderwildwood.kirinuki.ui.pulledWords
import com.wanderwildwood.kirinuki.ui.rememberPull
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.top_app_bar.TopAppBarMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.db.room.ID_ALL_FEEDS
import com.wanderwildwood.kirinuki.db.room.ID_PODCASTS
import com.wanderwildwood.kirinuki.db.room.ID_READING
import com.wanderwildwood.kirinuki.db.room.READING_EXPANDED_KEY
import com.wanderwildwood.kirinuki.db.room.ID_SAVED_ARTICLES
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.db.room.PODCASTS_EXPANDED_KEY
import com.wanderwildwood.kirinuki.archmodel.MainPageShows
import com.wanderwildwood.kirinuki.model.FeedUnreadCount
import com.wanderwildwood.kirinuki.podcast.ContinueItem
import com.wanderwildwood.kirinuki.podcast.clockText
import com.wanderwildwood.kirinuki.ui.compose.components.BarIcon
import com.wanderwildwood.kirinuki.ui.compose.theme.Icons
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription

/**
 * The feeds, and above them the rows that are not feeds: everything, what was kept, and the
 * podcasts -- kept apart from the reading, with their shows under the Podcasts row's +.
 *
 * A tag holding feeds is a row that opens; tapping the tag itself reads the whole tag.
 * A long press on a feed opens it for editing -- its name, and the folder it sits in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedsScreen(
    onOpenFeed: () -> Unit,
    onOpenEpisode: () -> Unit,
    onAddFeed: () -> Unit,
    onEditFeed: (Long) -> Unit,
    onSettings: () -> Unit,
    viewModel: FeedsViewModel,
    modifier: Modifier = Modifier,
) {
    val items = viewModel.items.collectAsLazyPagingItems()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle(initialValue = false)
    val expandedTags by viewModel.expandedTags.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val pull = rememberPull(viewModel::refresh, viewModel.syncOutcome, viewModel.syncRunning, viewModel.syncProgress)
    val continueList by viewModel.continueList.collectAsStateWithLifecycle()
    val mainPageShows by viewModel.mainPageShows.collectAsStateWithLifecycle()
    val nothingFetched by viewModel.nothingFetched.collectAsStateWithLifecycle()
    var continueAll by rememberSaveable { mutableStateOf(false) }

    // The place moves while an episode plays, so it is read again each time this page returns.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.reloadContinue() }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBarMMD(
                title = {
                    TextMMD(
                        text =
                            when {
                                syncing -> stringResource(R.string.syncing)
                                else -> stringResource(R.string.app_name)
                            },
                    )
                },
                actions = {
                    // Ahead of the two that were already here, so nothing moved out from
                    // under a thumb that had learnt where it was.
                    BarIcon(
                        icon = Icons.Refresh,
                        contentDescription = stringResource(R.string.sync),
                        onClick = { pull.pull() },
                    )
                    BarIcon(
                        icon = Icons.Plus,
                        contentDescription = stringResource(R.string.add_feed),
                        onClick = onAddFeed,
                    )
                    BarIcon(
                        icon = Icons.Settings,
                        contentDescription = stringResource(R.string.action_settings),
                        onClick = onSettings,
                    )
                },
            )
        },
    ) { padding ->
        // A refresh can leave the list empty for a moment between the old rows and the new
        // (Feeder #1288). Then the page stays blank and the list keeps its place, rather than
        // saying there is nothing here and laying itself out again from the top: two full
        // repaints on E Ink for a list that never changed. Only a load that has finished
        // and found nothing says so.
        if (items.itemCount == 0 && items.loadState.refresh !is LoadState.NotLoading) {
            return@Scaffold
        }
        // Under "Podcasts only" a page with no podcast yet can still list feeds with nothing fetched.
        if (items.itemCount == 0 && nothingFetched.isEmpty()) {
            TextMMD(
                text =
                    stringResource(
                        if (mainPageShows == MainPageShows.EVERYTHING) R.string.no_feeds_yet else R.string.main_page_empty,
                    ),
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
            )
            return@Scaffold
        }

        Column(Modifier.fillMaxSize().padding(padding)) {
                    pulledWords(pull.pulled, pull.pulledAt)?.let { line ->
                        TextMMD(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                        DottedRule(start = 20.dp)
                    }
        Box(Modifier.weight(1f)) {
            // Continue is read off the main thread, so it can arrive after the list is laid out.
            // A list keeps the row it had at the top when rows go in above it, which would leave
            // Continue above page one; a list that was at its top is asked to stay at its top.
            val hasContinue = continueList.isNotEmpty()
            val hadContinue = remember { booleanArrayOf(hasContinue) }
            if (hasContinue != hadContinue[0]) {
                val atTop =
                    Snapshot.withoutReadObservation {
                        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    }
                if (continueArrivedAtTop(hadContinue[0], hasContinue, atTop)) {
                    listState.requestScrollToItem(0)
                }
                hadContinue[0] = hasContinue
            }
            PagedColumn(
                state = listState,
                onPullAtTop = pull::pull,
                showCutRow = true,
            ) {
                // Started and not finished, newest first; nothing at all when there is none.
                // Three, and a row for the rest, directly under the heading.
                if (continueList.isNotEmpty()) {
                    item(key = "continue-heading") {
                        TextMMD(
                            text = stringResource(R.string.continue_heading),
                            fontWeight = FontWeight.Bold,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                        DottedRule(start = 16.dp)
                    }
                    // The control sits under the heading, so it is whole on page one, never the cut row.
                    if (continueList.size > CONTINUE_SHOWN) {
                        item(key = "continue-more") {
                            TextMMD(
                                text =
                                    if (continueAll) {
                                        stringResource(R.string.continue_fewer)
                                    } else {
                                        stringResource(R.string.continue_more, continueList.size - CONTINUE_SHOWN)
                                    },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { continueAll = !continueAll }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                            DottedRule(start = 16.dp)
                        }
                    }
                    val shown = if (continueAll) continueList else continueList.take(CONTINUE_SHOWN)
                    items(
                        count = shown.size,
                        key = { index -> "continue-${shown[index].itemId}" },
                    ) { index ->
                        val episode = shown[index]
                        ContinueRow(
                            item = episode,
                            onClick = {
                                viewModel.openEpisode(episode.itemId)
                                onOpenEpisode()
                            },
                        )
                        DottedRule(start = 16.dp)
                    }
                }
                items(
                    count = items.itemCount,
                    key = { index -> items.peek(index)?.let { "${it.id}/${it.tag}" } ?: index },
                ) { index ->
                    val item = items[index] ?: return@items
                    // The Podcasts and Reading rows open like a folder: tapped, every episode or
                    // article; their +, the shows or the feeds in no folder.
                    val groupKey =
                        when (item.id) {
                            ID_PODCASTS -> PODCASTS_EXPANDED_KEY
                            ID_READING -> READING_EXPANDED_KEY
                            else -> null
                        }
                    FeedRow(
                        item = item,
                        expanded =
                            (groupKey ?: item.tag) in expandedTags,
                        onClick = {
                            when {
                                item.id == ID_UNSET && item.tag.isNotEmpty() -> {
                                    viewModel.open(feedId = ID_UNSET, tag = item.tag)
                                    onOpenFeed()
                                }
                                else -> {
                                    viewModel.open(feedId = item.id, tag = item.tag)
                                    onOpenFeed()
                                }
                            }
                        },
                        onToggleTag = {
                            viewModel.toggleTagExpansion(groupKey ?: item.tag)
                        },
                        // A tag, All feeds and Saved articles are not feeds, so there is
                        // nothing to edit on those rows either.
                        onEdit =
                            when {
                                item.id > ID_UNSET -> ({ onEditFeed(item.id) })
                                else -> null
                            },
                    )
                    DottedRule(start = 16.dp)
                }
                // "Podcasts only": feeds with nothing fetched yet are not known to be podcasts or
                // not, so they wait here, named, rather than out of sight. Tapped, the feed's page
                // says whether it is waiting for its first fetch or why that failed.
                if (nothingFetched.isNotEmpty()) {
                    item(key = "nothing-fetched-heading") {
                        TextMMD(
                            text = stringResource(R.string.nothing_fetched_heading),
                            fontWeight = FontWeight.Bold,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                        DottedRule(start = 16.dp)
                    }
                    items(
                        count = nothingFetched.size,
                        key = { index -> "nothing-fetched-${nothingFetched[index].id}" },
                    ) { index ->
                        val feed = nothingFetched[index]
                        TextMMD(
                            text = feed.displayTitle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.open(feedId = feed.id, tag = "")
                                        onOpenFeed()
                                    }.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                        DottedRule(start = 16.dp)
                    }
                }
            }
        }
        }
    }
}

private const val CONTINUE_SHOWN = 3

/**
 * Whether the list must be put back at its top: the Continue rows have just appeared
 * ([had] false, [has] true) above a list that stood at its first row ([atTop]). A reader
 * who has paged on keeps their place.
 */
internal fun continueArrivedAtTop(
    had: Boolean,
    has: Boolean,
    atTop: Boolean,
): Boolean = !had && has && atTop

/** An episode with a place in it: its title, then its show and how far in. */
@Composable
private fun ContinueRow(
    item: ContinueItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        TextMMD(
            text = item.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextMMD(
                text = item.feedTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            TextMMD(
                text =
                    if (item.durationMs > 0L) {
                        stringResource(R.string.episode_position_of, clockText(item.positionMs), clockText(item.durationMs))
                    } else {
                        clockText(item.positionMs)
                    },
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeedRow(
    item: FeedUnreadCount,
    expanded: Boolean,
    onClick: () -> Unit,
    onToggleTag: () -> Unit,
    onEdit: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val isTag = item.id == ID_UNSET && item.tag.isNotEmpty()
    val opens = isTag || item.id == ID_PODCASTS || item.id == ID_READING
    val title =
        when (item.id) {
            ID_ALL_FEEDS -> stringResource(R.string.all_feeds)
            ID_SAVED_ARTICLES -> stringResource(R.string.saved_articles)
            ID_PODCASTS -> stringResource(R.string.podcasts)
            ID_READING -> stringResource(R.string.reading)
            else -> item.displayTitle
        }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .fillMaxWidth()
                // Renaming a feed, moving it and removing it are all rare next to opening
                // it, and none is worth an icon on every row or a mode over the whole
                // screen. A long press opens the one screen that holds all three, which
                // leaves the list as names and counts and nothing else.
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.edit_feed),
                    onLongClick = onEdit,
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (opens) {
            val toggleLabel = stringResource(R.string.toggle_tag_expansion)
            val toggleState = stringResource(if (expanded) R.string.expanded_tag else R.string.contracted_tag)
            Box(
                modifier = Modifier
                    .semantics {
                        contentDescription = toggleLabel
                        stateDescription = toggleState
                    }
                    .clickable(onClick = onToggleTag),
            ) {
                TextMMD(text = if (expanded) "−" else "+")
            }
        }
        TextMMD(
            text = title,
            // The reading list, All feeds and Saved articles are not feeds. They sat in the
            // same column drawn the same way, so they read as subscriptions. Weight separates
            // the kinds without a second type size or a row of its own.
            fontWeight = if (onEdit == null && !isTag) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (item.unreadCount > 0) {
            TextMMD(text = item.unreadCount.toString())
        }
    }
}
