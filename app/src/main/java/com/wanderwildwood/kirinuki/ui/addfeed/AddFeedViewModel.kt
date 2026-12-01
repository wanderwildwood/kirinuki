package com.wanderwildwood.kirinuki.ui.addfeed

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.base.DIAwareViewModel
import com.wanderwildwood.kirinuki.background.runOnceFullTextSync
import com.wanderwildwood.kirinuki.background.runOnceRssSync
import com.wanderwildwood.kirinuki.db.room.Feed
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.model.AddressLook
import com.wanderwildwood.kirinuki.model.isToRead
import com.wanderwildwood.kirinuki.model.FeedParser
import com.wanderwildwood.kirinuki.model.firstFeedOf
import com.wanderwildwood.kirinuki.model.SiteMetaData
import com.wanderwildwood.kirinuki.net.isSmolnetUrl
import com.wanderwildwood.kirinuki.net.isWebUrl
import com.wanderwildwood.kirinuki.net.parseUrlLeniently
import com.wanderwildwood.kirinuki.podcast.LocalFolderSync
import com.wanderwildwood.kirinuki.podcast.DirectoryBusyException
import com.wanderwildwood.kirinuki.podcast.PodcastSearch
import com.wanderwildwood.kirinuki.podcast.keepFolderPermission
import com.wanderwildwood.kirinuki.podcast.localFolderTree
import com.wanderwildwood.kirinuki.podcast.localFolderUrl
import com.wanderwildwood.kirinuki.podcast.releaseFolderPermission
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.kodein.di.DI
import org.kodein.di.instance
import java.net.MalformedURLException

class AddFeedViewModel(
    di: DI,
) : DIAwareViewModel(di) {
    private val repository: Repository by instance()
    private val feedParser: FeedParser by instance()
    private val localFolderSync: LocalFolderSync by instance()
    private val okHttpClient: OkHttpClient by instance()

    /** Find a podcast: where the search stands. Nothing is sent until [searchPodcasts]. */
    private val _podcastSearch = MutableStateFlow<PodcastSearchState>(PodcastSearchState.Idle)
    val podcastSearch: StateFlow<PodcastSearchState> = _podcastSearch

    fun searchPodcasts(term: String) {
        val words = term.trim()
        if (words.isEmpty()) return
        _podcastSearch.value = PodcastSearchState.Searching(words)
        viewModelScope.launch {
            _podcastSearch.value =
                try {
                    val answer = PodcastSearch(okHttpClient).search(words)
                    PodcastSearchState.Found(words, answer.shows, capped = answer.capped)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DirectoryBusyException) {
                    Log.w("KIRINUKI_SEARCH", "Podcast directory answered ${e.code}")
                    PodcastSearchState.Busy(words)
                } catch (e: Exception) {
                    Log.w("KIRINUKI_SEARCH", "Podcast search failed", e)
                    PodcastSearchState.Failed(words)
                }
        }
    }

    /** True while a site's page is being read for the feed it names, before subscribing. */
    private val _looking = MutableStateFlow(false)
    val looking: StateFlow<Boolean> = _looking

    /**
     * What the address in the box turned out to be, once it has been fetched: shown on the
     * screen, so that a story is offered for reading rather than quietly subscribed to.
     */
    private val _looked = MutableStateFlow<LookedAt?>(null)
    val looked: StateFlow<LookedAt?> = _looked

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** The address is being fixed, so what was said about the last one no longer applies. */
    fun clearError() {
        _error.value = null
    }

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved

    /** The feed being edited, once it has been read. Null while adding one. */
    private val _feed = MutableStateFlow<Feed?>(null)
    val feed: StateFlow<Feed?> = _feed

    /** The folders that exist, so that putting a feed in one is a tap and not a spelling test. */
    val folders: Flow<List<String>> = repository.allTags

    /**
     * Unsubscribes, and takes the articles that came with the feed with it, except those kept with the star, which stay.
     *
     * This lived on the feeds screen as a bin on every row. It is here because it belongs
     * with the other two things you can do to a feed, and because a list of names and
     * counts is a better list than one carrying a live delete on every line.
     */
    fun delete(feedId: Long) {
        if (feedId <= ID_UNSET) return
        viewModelScope.launch {
            val tree = repository.getFeed(feedId)?.localFolderTree
            repository.deleteFeeds(listOf(feedId))
            tree?.let { releaseFolderPermission(getApplication<Application>(), it) }
            _saved.value = true
        }
    }

    /**
     * A folder of sound files, followed as one podcast. Read at once, here and not in the
     * sync job, which waits for a network this does not need.
     */
    fun addFolder(tree: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                keepFolderPermission(app, tree)
            } catch (e: SecurityException) {
                // A picker that gave no lasting grant: it reads now, and until a restart.
                Log.w("KIRINUKI_FOLDER", "No lasting permission for the folder", e)
            }
            val url = localFolderUrl(tree)
            val feed =
                repository.getFeed(url)
                    ?: repository.saveFeed(Feed(url = url, title = tree.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/').orEmpty()))
                        .let { repository.getFeed(it) }
            if (feed != null) localFolderSync.sync(feed)
            _saved.value = true
        }
    }

    /**
     * Fetches a shared or scanned address once, to say whether it is a feed, a page naming one,
     * or a single story. Only for an address that arrived whole -- never while one is typed.
     */
    fun look(url: String) {
        val address = addressKey(url) ?: return
        if (!isWebUrl(address) || _looked.value?.address == address) return
        viewModelScope.launch {
            lookAt(address)?.let { _looked.value = LookedAt(address, it) }
        }
    }

    private suspend fun lookAt(address: String): AddressLook? {
        _looking.value = true
        return try {
            withTimeoutOrNull(DISCOVERY_MILLIS) {
                feedParser.lookAt(parseUrlLeniently(address)).getOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            _looking.value = false
        }
    }

    fun load(feedId: Long) {
        _feed.value = null
        if (feedId <= ID_UNSET) return
        viewModelScope.launch {
            _feed.value = repository.getFeed(feedId)
        }
    }

    /**
     * One page kept to read, rather than a feed followed. The whole of it is fetched now
     * if there is a network, and on the next sync if there is not.
     */
    fun savePage(url: String) {
        _error.value = null
        val parsed =
            try {
                parseUrlLeniently(if (url.contains("://")) url.trim() else "https://${url.trim()}")
                    .also { if (!looksLikeAddress(it)) throw MalformedURLException(url) }
            } catch (e: MalformedURLException) {
                _error.value = url
                return
            }
        viewModelScope.launch {
            repository.savePage(parsed, pagesTitle = getApplication<Application>().getString(R.string.saved_pages_feed))
            runOnceFullTextSync(di = di, triggeredByUser = true)
            _saved.value = true
        }
    }

    /**
     * The view model outlives the screen -- it is scoped to the activity -- so "saved"
     * has to be taken back once it has been acted on. Left set, opening Add feed a
     * second time closes it again before anything can be typed.
     */
    fun savedHandled() {
        _saved.value = false
    }

    /**
     * A bare hostname is what people actually type, so it is treated as one rather
     * than rejected: https is assumed, and the feed says what its own title is.
     */
    fun save(
        url: String,
        title: String,
        folder: String,
        feedId: Long = ID_UNSET,
        fullTextByDefault: Boolean = false,
        blockRules: String = "",
        allowRules: String = "",
    ) {
        _error.value = null
        val parsed =
            try {
                // A bare hostname is what people type, so https is assumed -- but never
                // over a scheme that was given, including gemini, which java.net.URL
                // cannot parse without a handler of its own.
                parseUrlLeniently((if (url.contains("://")) url else "https://$url").trim())
                    .also { if (!looksLikeAddress(it)) throw MalformedURLException(url) }
            } catch (e: MalformedURLException) {
                _error.value = url
                return
            }

        viewModelScope.launch {
            // A site's own address is what a person finds, types or scans; the feed is a
            // link in its page. Only for a new web subscription, and only once: an address
            // that is already a feed, or no network at all, leaves the address as it was
            // given, which is what happened before this. A page that names no feed is a
            // story, and is said to be one instead of becoming a feed that stays empty --
            // unless it was said already, and Subscribe was pressed again regardless.
            val discovered =
                if (feedId <= ID_UNSET && isWebUrl(parsed.toString()) && repository.getFeed(parsed) == null) {
                    val address = parsed.toString()
                    val shown = _looked.value?.takeIf { it.address == address }?.look
                    val look = shown ?: lookAt(address)?.also { _looked.value = LookedAt(address, it) }
                    when (val target = subscribeTarget(look, anyway = shown?.isToRead == true)) {
                        SubscribeTarget.Stop -> return@launch
                        SubscribeTarget.AsGiven -> null
                        is SubscribeTarget.Feed -> target.url
                    }
                } else {
                    null
                }
            val feedUrl = discovered ?: parsed
            // Editing knows which row it is editing. Adding has only the address to go on,
            // and the address may already be here -- in which case this is that feed, not
            // a second copy of it.
            val existing =
                when {
                    feedId > ID_UNSET -> repository.getFeed(feedId)
                    else -> repository.getFeed(feedUrl)
                }
            // A feed with no title yet is a blank row in the list, and it stays blank if
            // the first fetch fails. Stand the host in until the feed says its own name:
            // this is `title`, not `customTitle`, so the sync overwrites it.
            val placeholder = placeholderTitle(feedUrl)
            // A blank box means two different things in the two screens. Editing loaded
            // the boxes from the feed, so emptying one is how a rename or a move is taken
            // back -- the feed's own title returns, and it leaves the folder. Adding never
            // loaded anything into them, so a blank box there is no opinion, and it must
            // not wipe the name and folder of a feed that turns out to be already here.
            val editing = feedId > ID_UNSET
            // A custom title that only repeats what the feed calls itself is not a custom
            // title. The edit screen arrives with the name in the box, so this is what
            // keeps opening it and saving it from pinning a name the feed may later change.
            val newCustomTitle =
                when {
                    editing || existing == null ->
                        title.trim().takeUnless { it == existing?.title }.orEmpty()
                    else -> title.trim().ifBlank { existing.customTitle }
                }
            val newTag =
                when {
                    editing || existing == null -> folder.trim()
                    else -> folder.trim().ifBlank { existing.tag }
                }
            // A switch off means two things, as a blank box does. Editing shows the feed's
            // own setting, so off is a decision. Adding never loaded it, so off there is no
            // opinion at all, and it must not quietly undo a feed that already wants the
            // whole article.
            val newFullText =
                when {
                    editing || existing == null -> fullTextByDefault
                    else -> fullTextByDefault || existing.fullTextByDefault
                }
            // Same reading again for the rule boxes. Editing loaded them, so emptying one
            // is how a rule is taken back. Adding never loaded them, so a blank box there
            // is no opinion and must not wipe the rules of a feed already subscribed to.
            val newBlockRules =
                when {
                    editing || existing == null -> blockRules.trim()
                    else -> blockRules.trim().ifBlank { existing.blockRules }
                }
            val newAllowRules =
                when {
                    editing || existing == null -> allowRules.trim()
                    else -> allowRules.trim().ifBlank { existing.allowRules }
                }
            val savedId =
                repository.saveFeed(
                    existing?.copy(
                        url = feedUrl,
                        customTitle = newCustomTitle,
                        tag = newTag,
                        fullTextByDefault = newFullText,
                        blockRules = newBlockRules,
                        allowRules = newAllowRules,
                    )
                        ?: Feed(
                            url = feedUrl,
                            title = placeholder,
                            customTitle = newCustomTitle,
                            tag = newTag,
                            fullTextByDefault = newFullText,
                            blockRules = newBlockRules,
                            allowRules = newAllowRules,
                        ),
                )
            // A rename or a move is not a reason to go to the network. A new feed is, and
            // so is one whose address just changed, because nothing here came from it.
            // ⚠ Compared as text: java.net.URL.equals resolves both hosts, and this runs
            // on the main dispatcher.
            if (existing == null || existing.url.toString() != feedUrl.toString()) {
                // A sync of a feed that wants the whole article chains the full text pass
                // itself, so this covers the new feed too.
                runOnceRssSync(di = di, feedId = savedId, forceNetwork = true, triggeredByUser = true)
            } else if (newFullText && !existing.fullTextByDefault) {
                // The feed has nothing new to give, but every article it already gave has
                // a page behind it that has not been fetched. Turning this on and seeing
                // nothing change would read as the switch not working.
                runOnceFullTextSync(di = di, triggeredByUser = true)
            }
            _saved.value = true
        }
    }
}

/** Long enough for a slow page, short enough that a dead one does not hold the screen. */
private const val DISCOVERY_MILLIS = 15_000L

/**
 * The feed a site's page names, if it names one: the first it lists, as a browser's own feed
 * button would take. RSS or Atom ahead of anything else, since a JSON link is as often oEmbed.
 */
internal fun feedNamedBy(site: SiteMetaData): java.net.URL? = firstFeedOf(site.alternateFeedLinks)

/**
 * Whether what was typed can be an address at all. java.net.URL accepts "https://what is this"
 * and "https://word"; neither names a host, and the first fetch would fail with nothing said.
 */
internal fun looksLikeAddress(url: java.net.URL): Boolean {
    // Only what the app can fetch: a web address, or gemini, gopher or spartan.
    val spec = url.toString()
    if (!isWebUrl(spec) && !isSmolnetUrl(spec)) return false
    val host = url.host
    if (host.isBlank() || host.any { it.isWhitespace() }) return false
    if (url.toString().any { it.isWhitespace() }) return false
    return host.contains('.') || host.contains(':') || host.equals("localhost", ignoreCase = true)
}

/**
 * What a feed is called until it says its own name: the host, with the path after it when there
 * is one, so two feeds from one server are told apart in the list when neither has answered.
 */
internal fun placeholderTitle(url: java.net.URL): String {
    val host = url.host.removePrefix("www.")
    val path = url.path.orEmpty().trimEnd('/')
    val named = if (path.isEmpty()) host else host + path
    return if (named.length <= 40) named else named.take(39) + "…"
}

/** An address and what fetching it showed. */
data class LookedAt(
    val address: String,
    val look: AddressLook,
)

/**
 * The address as the box will fetch it: trimmed, and https when no scheme was typed. Null for
 * an empty box. Used to tell whether what was looked at is still what is in the box.
 */
fun addressKey(typed: String): String? {
    val trimmed = typed.trim()
    if (trimmed.isEmpty()) return null
    return if (trimmed.contains("://")) trimmed else "https://$trimmed"
}

sealed interface SubscribeTarget {
    /** Subscribe to the address as it was given. */
    data object AsGiven : SubscribeTarget

    /** Subscribe to the feed the page names. */
    data class Feed(
        val url: java.net.URL,
    ) : SubscribeTarget

    /** Subscribe to nothing yet: the page is a story, and the screen now says so. */
    data object Stop : SubscribeTarget
}

/**
 * What Subscribe does with what the address turned out to be. Not knowing -- no network, a
 * timeout, an answer that is neither -- subscribes as given, as it always did.
 */
fun subscribeTarget(
    look: AddressLook?,
    anyway: Boolean,
): SubscribeTarget =
    when (look) {
        is AddressLook.PageWithFeed -> SubscribeTarget.Feed(look.feedUrl)
        is AddressLook.Page, AddressLook.TextFile -> if (anyway) SubscribeTarget.AsGiven else SubscribeTarget.Stop
        is AddressLook.Feed, AddressLook.Neither, null -> SubscribeTarget.AsGiven
    }
