package com.wanderwildwood.kirinuki.model

import android.app.Application
import android.util.Log
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.model.gemtext.GemsubParser
import com.wanderwildwood.kirinuki.model.gopher.GopherLogParser
import com.wanderwildwood.kirinuki.net.gemini.GeminiClient
import com.wanderwildwood.kirinuki.net.gopher.GopherClient
import com.wanderwildwood.kirinuki.net.gopher.GopherResponse
import com.wanderwildwood.kirinuki.net.gemini.GeminiResponse
import com.wanderwildwood.kirinuki.background.runOnceFullTextSync
import com.wanderwildwood.kirinuki.blob.blobFile
import com.wanderwildwood.kirinuki.blob.blobFullFile
import com.wanderwildwood.kirinuki.blob.blobInputStream
import com.wanderwildwood.kirinuki.blob.writeBlob
import com.wanderwildwood.kirinuki.db.room.isSavedPages
import com.wanderwildwood.kirinuki.podcast.LocalFolderSync
import com.wanderwildwood.kirinuki.podcast.isLocalFolder
import com.wanderwildwood.kirinuki.db.room.Feed
import com.wanderwildwood.kirinuki.db.room.FeedItem
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.util.Either
import com.wanderwildwood.kirinuki.archmodel.FailKind
import com.wanderwildwood.kirinuki.archmodel.ListRefresh
import com.wanderwildwood.kirinuki.archmodel.SyncFailure
import com.wanderwildwood.kirinuki.archmodel.SyncOutcome
import com.wanderwildwood.kirinuki.archmodel.SyncProgress
import com.wanderwildwood.kirinuki.archmodel.mergedOutcome
import com.wanderwildwood.kirinuki.BuildConfig
import com.wanderwildwood.kirinuki.archmodel.FeedValidator
import com.wanderwildwood.kirinuki.archmodel.planFetch
import com.wanderwildwood.kirinuki.archmodel.processingFingerprint
import com.wanderwildwood.kirinuki.util.FilePathProvider
import com.wanderwildwood.kirinuki.util.fetchOgImage
import com.wanderwildwood.kirinuki.util.flatMap
import com.wanderwildwood.kirinuki.util.left
import com.wanderwildwood.kirinuki.util.logDebug
import com.wanderwildwood.kirinuki.util.right
import com.wanderwildwood.kirinuki.util.sloppyLinkToStrictURLNoThrows
import com.wanderwildwood.kirinuki.util.urlHasNoAuthParams
import com.wanderwildwood.kirinuki.util.urlHasNoQueryParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Response
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import java.io.File
import java.io.IOException
import java.net.URL
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.system.measureTimeMillis

val singleThreadedSync = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
val syncMutex = Mutex()

/**
 * WARNING. DO NOT CHANGE THE DISPATCHER WITHIN THE LOGIC!
 */
class RssLocalSync(
    override val di: DI,
) : DIAware {
    private val repository: Repository by instance()
    private val feedParser: FeedParser by instance()
    private val okHttpClient: OkHttpClient by instance()
    private val geminiClient: GeminiClient by instance()
    private val gopherClient: GopherClient by instance()
    private val filePathProvider: FilePathProvider by instance()
    private val application: Application by instance()
    private val serverSync: com.wanderwildwood.kirinuki.sync.ServerSync by instance()
    private val localFolderSync: LocalFolderSync by instance()
    private val serverPodcastTags: com.wanderwildwood.kirinuki.sync.ServerPodcastTags by instance()
    private val feedFailures: com.wanderwildwood.kirinuki.archmodel.FeedFailures by instance()
    private val feedValidators: com.wanderwildwood.kirinuki.archmodel.FeedValidators by instance()

    // Held while one fetched feed is parsed and stored (see syncFeed).
    private val takeIn = Mutex()

    suspend fun syncFeeds(
        feedId: Long = ID_UNSET,
        feedTag: String = "",
        forceNetwork: Boolean = false,
        minFeedAgeMinutes: Int = 5,
        // Used in tests to force network without having to wait
        debugReallyForceNetwork: Boolean = false,
        // A pass that follows one that ran: feeds fetched since this time (epoch ms) are left out.
        staleBefore: Long = 0L,
        // When the pass this one follows began (epoch ms): what this one comes to is added to that.
        follows: Long = 0L,
    ): Boolean {
        logDebug(LOG_TAG, "${Thread.currentThread().name}: Taking sync mutex")
        return syncMutex.withLock {
            withContext(singleThreadedSync) {
                try {
                    repository.setSyncWorkerRunning(true)
                    ListRefresh.gate.syncStarted()

                    syncFeeds(
                        feedId = feedId,
                        feedTag = feedTag,
                        maxFeedItemCount = repository.maximumCountPerFeed.value,
                        forceNetwork = forceNetwork,
                        minFeedAgeMinutes = minFeedAgeMinutes,
                        debugReallyForceNetwork = debugReallyForceNetwork,
                        staleBefore = staleBefore,
                        follows = follows,
                    )
                } finally {
                    repository.setSyncWorkerRunning(false)
                    // Lists read again once now, with whatever the sync held back.
                    ListRefresh.gate.syncEnded()
                }
            }
        }
    }

    internal suspend fun syncFeeds(
        feedId: Long = ID_UNSET,
        feedTag: String = "",
        maxFeedItemCount: Int = 100,
        forceNetwork: Boolean = false,
        minFeedAgeMinutes: Int = 5,
        // Used in tests to force network without having to wait
        debugReallyForceNetwork: Boolean = false,
        staleBefore: Long = 0L,
        follows: Long = 0L,
    ): Boolean {
        // A pass that follows one that ran fetches only what that one did not, and its server
        // sync was done by that one.
        val followUp = staleBefore > 0L && !debugReallyForceNetwork
        var result = false
        var needFullTextSync = false
        val tried = java.util.concurrent.atomic.AtomicInteger()
        val failed = java.util.concurrent.atomic.AtomicInteger()
        // Feeds dealt with so far, got or not: what a sync stopped part-way had done.
        val done = java.util.concurrent.atomic.AtomicInteger()
        var interrupted = false
        val failedTitles = java.util.Collections.synchronizedList(mutableListOf<String>())
        val failures = java.util.Collections.synchronizedList(mutableListOf<SyncFailure>())
        // The feeds this pass asked for, so a failure an earlier pass left that this one tried again is not kept.
        val triedIds = java.util.Collections.synchronizedSet(mutableSetOf<Long>())
        // Let all new items share download time
        val downloadTime = Instant.now()
        val time =
            measureTimeMillis {
                try {
                    supervisorScope {
                        val baseStaleTime: Long =
                            if (debugReallyForceNetwork) {
                                Instant.now().plus(1, ChronoUnit.DAYS).toEpochMilli()
                            } else if (forceNetwork) {
                                // Under no circumstances should we spam servers more than once per minute intentionally
                                Instant.now().minus(1, ChronoUnit.MINUTES).toEpochMilli()
                            } else {
                                Instant
                                    .now()
                                    .minus(minFeedAgeMinutes.toLong().coerceAtLeast(1), ChronoUnit.MINUTES)
                                    .toEpochMilli()
                            }
                        val staleTime = if (followUp) minOf(baseStaleTime, staleBefore) else baseStaleTime
                        // Sync with a feed server, when it is on, goes first: it brings the
                        // subscriptions and the articles of every feed the server has, so those
                        // are not fetched from their sites below. A failure there is one line
                        // on the pull, under the server's name, like a feed that failed.
                        val serverFailure = if (followUp) null else serverSync.syncNow(keepReadPerFeed = maxFeedItemCount)
                        // Stopped while the server was asked: that is not the server failing.
                        currentCoroutineContext().ensureActive()
                        if (serverSync.isOn && !followUp) done.incrementAndGet()
                        if (serverFailure != null) {
                            failed.incrementAndGet()
                            failedTitles.add(serverFailure.title)
                            failures.add(serverFailure)
                        }
                        val serverFeeds = serverSync.serverFeedIds()
                        // Their podcast chapters and transcripts come from the feeds' own XML, in the background.
                        if (serverFeeds.isNotEmpty()) serverPodcastTags.launchAfterSync(serverFeeds)
                        val allCandidates = feedsToSync(feedId, feedTag, staleTime = staleTime)
                        val candidates = allCandidates.filterNot { it.id in serverFeeds }
                        // The saved pages have no feed to fetch -- but they do want the
                        // whole article, and a page saved with no network is fetched by
                        // the full text pass this sync chains. So they count for that.
                        needFullTextSync = allCandidates.any { it.fullTextByDefault }
                        // A folder on the phone is read, not fetched: no network for it.
                        val folders = candidates.filter { it.isLocalFolder }
                        val feedsToFetch = candidates.filterNot { it.isSavedPages || it.isLocalFolder }
                        tried.set(done.get() + feedsToFetch.size + folders.size)
                        feedsToFetch.forEach { triedIds.add(it.id) }
                        folders.forEach { triedIds.add(it.id) }
                        repository.setSyncProgress(SyncProgress(done.get(), tried.get()))
                        folders.forEach { folder ->
                            if (!localFolderSync.sync(folder)) {
                                failed.incrementAndGet()
                                failedTitles.add(folder.displayTitle)
                                failures.add(SyncFailure(folder.displayTitle, FailKind.OTHER, feedId = folder.id))
                            }
                            repository.setSyncProgress(SyncProgress(done.incrementAndGet(), tried.get()))
                        }

                        logDebug(LOG_TAG, "Syncing ${feedsToFetch.size} feeds")

                        // Fetch feeds concurrently with coroutineScope + async (foreground style).
                        // Each feed runs independently; a failure in one does not cancel the others.
                        // At most MAX_CONCURRENT_FETCHES at a time: the fetch is a blocking OkHttp
                        // call, so OkHttp's own per-host limit does not hold, and forty podcasts on
                        // one host all at once time out or get turned away.
                        val fetchSlots = Semaphore(MAX_CONCURRENT_FETCHES)
                        coroutineScope {
                            feedsToFetch.map { feed ->
                                async {
                                    val fetchFailure =
                                        fetchSlots.withPermit {
                                            handleFeed(
                                                feed = feed,
                                                maxFeedItemCount = maxFeedItemCount,
                                                forceNetwork = forceNetwork,
                                                downloadTime = downloadTime,
                                            )
                                        }
                                    if (fetchFailure != null) {
                                        failed.incrementAndGet()
                                        failedTitles.add(feed.displayTitle)
                                        failures.add(fetchFailure.copy(title = feed.displayTitle, feedId = feed.id))
                                    }
                                    repository.setSyncProgress(SyncProgress(done.incrementAndGet(), tried.get()))
                                }
                            }.awaitAll()
                        }

                        try {
                            repository.applyRemoteReadMarks()
                        } catch (e: Exception) {
                            Log.e(LOG_TAG, "Error on final apply", e)
                        }
                        currentCoroutineContext().ensureActive()

                        result = true
                    }
                } catch (e: CancellationException) {
                    // Stopped part-way -- by the system, or the app going away. The feeds not
                    // reached were not tried, so they are not failures.
                    interrupted = true
                    Log.i(LOG_TAG, "Sync stopped after ${done.get()} of ${tried.get()}")
                } catch (e: Throwable) {
                    Log.e(LOG_TAG, "Outer error", e)
                } finally {
                    repository.setSyncProgress(null)
                    val own =
                        SyncOutcome(
                            tried = tried.get(),
                            failed = failed.get(),
                            ok = result,
                            failedTitles = failedTitles.toList(),
                            failures = failures.toList(),
                            done = done.get(),
                            interrupted = interrupted,
                        )
                    outcomeToShow(
                        own = own,
                        earlier = repository.syncOutcome.value,
                        follows = follows,
                        triedIds = triedIds.toSet(),
                        followUp = followUp,
                    )?.let { repository.setSyncOutcome(it) }
                    if (needFullTextSync) {
                        runOnceFullTextSync(
                            di = di,
                            triggeredByUser = false,
                        )
                    }
                }
            }
        logDebug(LOG_TAG, "Completed in $time ms")
        return result
    }

    private suspend fun handleFeed(
        feed: Feed,
        maxFeedItemCount: Int,
        forceNetwork: Boolean,
        downloadTime: Instant,
    ): SyncFailure? {
        // Null once the feed has been got; otherwise why not.
        var failure: SyncFailure? = SyncFailure("", FailKind.OTHER)
        try {
            // Want unique sync times.
            val syncTime = Instant.now()
            repository.setCurrentlySyncingOn(
                feedId = feed.id,
                syncing = true,
                lastSync = syncTime,
            )
            val fetched =
                syncFeed(
                    feedId = feed.id,
                    maxFeedItemCount = maxFeedItemCount,
                    forceNetwork = forceNetwork,
                    downloadTime = downloadTime,
                )
            // Stopped part-way: the error that left behind is the stop's, not the feed's.
            currentCoroutineContext().ensureActive()
            fetched.onLeft { feedParserError ->
                failure = syncFailureOf(feedParserError)
                // A body that could not be read or taken in: the next fetch reads it whole, asking nothing.
                if (syncFailureOf(feedParserError).kind in BODY_FAILURES) feedValidators.forget(feed.id)
                // Kept for the feed's own page, after the line above the list has gone.
                feedFailures.failed(feed.id, syncFailureOf(feedParserError))
                logDebug(
                    LOG_TAG,
                    "Failed to sync ${feed.displayTitle}: ${feed.url} because:\n${feedParserError.description}",
                )

                // Handle retry-after
                if (feedParserError is HttpError) {
                    feedParserError.retryAfterSeconds?.let { retryAfterSeconds ->
                        // Feeds can share retry after if they are on the same server
                        repository.setRetryAfterForFeedsWithBaseUrl(
                            host = feed.url.host,
                            retryAfter = Instant.now().plusSeconds(retryAfterSeconds),
                        )
                    }
                }
            }.onRight {
                failure = null
                feedFailures.fetched(feed.id)
                repository.setBlockStatusForNewInFeed(feedId = feed.id, blockTime = syncTime)
            }
        } catch (e: CancellationException) {
            // Not a failure of this feed: the sync was stopped. It goes up so the sync stops here.
            throw e
        } catch (e: Throwable) {
            feedValidators.forget(feed.id)
            feedFailures.failed(feed.id, SyncFailure("", FailKind.OTHER))
            Log.e(LOG_TAG, "Failed to sync feed ${feed.id}: ${e.javaClass.simpleName}")
            logDebug(LOG_TAG, "Failed to sync ${feed.displayTitle}: ${feed.url}", e)
        } finally {
            // Also when stopped, or the feed would show as syncing until the next sync.
            withContext(NonCancellable) {
                repository.setCurrentlySyncingOn(
                    feedId = feed.id,
                    syncing = false,
                )
            }
        }
        return failure
    }

    /**
     * Get the feed, however this one is published. Both branches hand back the same
     * [Feed], so everything after this point -- guids, storage, unread counts, every
     * screen -- is the same code whether it came from RSS, Atom, JSON Feed or a gemlog.
     */
    private suspend fun fetchFeed(
        feedSql: Feed,
        url: URL,
        forceNetwork: Boolean,
        maxFeedItemCount: Int,
    ): Either<FeedParserError, Taken> =
        when (url.protocol) {
            "gemini" -> fetchGemlog(feedSql, url, maxFeedItemCount).map { Taken(it, null) }
            "gopher" -> fetchPhlog(feedSql, url, maxFeedItemCount).map { Taken(it, null) }
            // Opened as a page, not followed as a feed: there is no dated-link convention to read.
            "spartan" -> NoAlternateFeeds(url = url.toString()).left()
            else -> fetchOverHttp(feedSql, url, forceNetwork, maxFeedItemCount)
        }

    /**
     * A feed fetched: [parsed] to take in, or null when nothing has changed since it last was. [keep] is kept once it has been.
     * [body] is a feed read over HTTP and not parsed yet: that is done in [read], one feed at a time.
     */
    private class Taken(
        val parsed: ParsedFeed?,
        val keep: FeedValidator?,
        var body: FeedBody.Changed? = null,
    )

    /**
     * [taken] with its body parsed, if it came with one still to parse. The body is let go of as the
     * parser takes it: a large podcast's body is many megabytes, and it is not needed again.
     */
    private suspend fun read(taken: Taken): Either<FeedParserError, Taken> {
        val url = taken.body?.url ?: return taken.right()
        var bytes: ByteArray? = taken.body?.bytes
        taken.body = null
        return withContext(Dispatchers.Default) {
            feedParser.parseFeedBodyOnce(url) { checkNotNull(bytes).also { bytes = null } }
        }.map { Taken(it, taken.keep) }
    }

    /**
     * A phlog is a gopher menu whose text-file lines carry dates, read the way a gemlog is.
     * Gopher is a bare socket: no certificate, no status line, so what comes back is the menu or an error.
     */
    private suspend fun fetchPhlog(
        feedSql: Feed,
        url: URL,
        maxFeedItemCount: Int,
    ): Either<FeedParserError, ParsedFeed> =
        Either
            .catching(
                onCatch = { t -> FetchError(url = url.toString(), throwable = t) },
            ) {
                withContext(Dispatchers.IO) {
                    gopherClient.fetch(url.toString())
                }
            }.flatMap { response ->
                when (response) {
                    is GopherResponse.Menu ->
                        GopherLogParser()
                            .parse(response.url, response.text)
                            ?.let { withEntryText(feedSql, it, maxFeedItemCount, ::gopherTextAt).right() }
                            ?: NoBody(url = url.toString()).left()

                    else -> NotHTML(url = url.toString()).left()
                }
            }

    private suspend fun gopherTextAt(link: String): String =
        try {
            withContext(Dispatchers.IO) {
                (gopherClient.fetch(link) as? GopherResponse.Text)?.text.orEmpty()
            }
        } catch (e: Exception) {
            logDebug(LOG_TAG, "Could not fetch the entry at $link", e)
            ""
        }

    /**
     * Asks the feed's address whether there is anything new since the body last taken in (see
     * FeedValidators), and reads the body only when there is: a feed that has not changed costs a
     * short answer, or at most the download, and none of the reading and storing of every article.
     */
    private suspend fun fetchOverHttp(
        feedSql: Feed,
        url: URL,
        forceNetwork: Boolean,
        maxFeedItemCount: Int,
    ): Either<FeedParserError, Taken> {
        val fingerprint =
            processingFingerprint(
                versionCode = BuildConfig.VERSION_CODE,
                maxItemsPerFeed = maxFeedItemCount,
                blockRules = feedSql.blockRules,
                allowRules = feedSql.allowRules,
                skipDuplicates = feedSql.skipDuplicates,
                alternateId = feedSql.alternateId,
                fetchOgImages = feedSql.fetchOgImages,
                fullTextByDefault = feedSql.fullTextByDefault,
            )
        val now = System.currentTimeMillis()
        val plan = planFetch(feedValidators.get(feedSql.id), url.toString(), fingerprint, now)
        // Read off the single sync thread: a podcast feed is often several MB, and while one was
        // being read here every other feed waited, so the two sync jobs fetched one at a time.
        return withContext(Dispatchers.IO) {
            okHttpClient.fetchFeedBody(url, forceNetwork = forceNetwork, plan = plan, fingerprint = fingerprint, now = now)
        }
            .onLeft { error ->
                if (error is HttpError) {
                    error.retryAfterSeconds?.let { retryAfterSeconds ->
                        logDebug(LOG_TAG, "$url, Retry after: $retryAfterSeconds")
                    }
                }
            }.map { body ->
                when (body) {
                    is FeedBody.Unchanged -> Taken(null, body.keep)
                    is FeedBody.Changed -> Taken(null, body.keep, body = body)
                }
            }
    }

    /**
     * A gemlog is an ordinary page whose links carry dates. There is no feed document to
     * fetch, so this reads the page a person would read and takes the dated links out of it.
     */
    private suspend fun fetchGemlog(
        feedSql: Feed,
        url: URL,
        maxFeedItemCount: Int,
    ): Either<FeedParserError, ParsedFeed> =
        Either
            .catching(
                onCatch = { t -> FetchError(url = url.toString(), throwable = t) },
            ) {
                withContext(Dispatchers.IO) {
                    geminiClient.fetch(url.toString())
                }
            }.flatMap { response ->
                when {
                    response !is GeminiResponse.Body ->
                        NotHTML(url = url.toString()).left()

                    !response.isGemtext ->
                        UnsupportedContentType(url = url.toString(), mimeType = response.mimeType).left()

                    else ->
                        GemsubParser()
                            .parse(response.url, response.text())
                            ?.let { withEntryText(feedSql, it, maxFeedItemCount, ::gemtextAt).right() }
                            // Dated links are what makes a page a gemlog. Without any,
                            // there is nothing here to subscribe to, and saying so beats
                            // reporting a successful sync that can never produce an entry.
                            ?: NoBody(url = url.toString()).left()
                }
            }

    /**
     * Fetch the text of entries that are new, so a gemlog can be read with the radio off.
     *
     * A gemlog index carries only titles and dates -- the writing is at the other end of
     * each link. Left to be fetched when an entry is opened, "sync once, read for a week"
     * would be untrue of exactly the feeds this was built for.
     *
     * Only entries not already stored are fetched, so this costs a page per new post
     * rather than the whole gemlog every sync. An entry whose page cannot be fetched is
     * still stored: a missing body is worth less than a missing post.
     *
     * An entry already stored carries the text saved for it before (at its first sync, or
     * when it was opened). The index has none, and syncFeed writes each entry's text back
     * to its file, so passing the index's empty text along would empty the file and blank
     * the entry's reading time and snippet on every later sync.
     */
    private suspend fun withEntryText(
        feedSql: Feed,
        parsed: ParsedFeed,
        maxFeedItemCount: Int,
        textAt: suspend (String) -> String,
    ): ParsedFeed {
        val items =
            parsed.items
                .orEmpty()
                .take(maxFeedItemCount)
                .map { item ->
                    val guid = item.id ?: return@map item
                    val link = item.url ?: return@map item
                    val stored = repository.loadFeedItem(guid = guid, feedId = feedSql.id)
                    if (stored != null) {
                        return@map item.copy(
                            content_text = storedEntryText(stored.id, filePathProvider.articleDir),
                        )
                    }
                    item.copy(content_text = textAt(link))
                }
        return parsed.copy(items = items)
    }

    private suspend fun gemtextAt(link: String): String =
        try {
            withContext(Dispatchers.IO) {
                val response = geminiClient.fetch(link)
                if (response is GeminiResponse.Body && response.isGemtext) {
                    response.text()
                } else {
                    ""
                }
            }
        } catch (e: Exception) {
            logDebug(LOG_TAG, "Could not fetch the entry at $link", e)
            ""
        }

    private suspend fun syncFeed(
        feedId: Long,
        maxFeedItemCount: Int,
        forceNetwork: Boolean = false,
        downloadTime: Instant,
    ): Either<FeedParserError, Unit> {
        // Load it again to ensure we get the latest value for retry-after since this can be shared across feeds
        // if they share the same server
        val feedSql =
            repository.syncLoadFeed(feedId, retryAfter = Instant.now())
                ?: run {
                    // not loaded due to retry-after
                    Log.i(LOG_TAG, "Skipping feed $feedId due to retry-after changing mid sync")
                    return Unit.right()
                }

        val url = feedSql.url

        // Belts and suspenders
        if (feedSql.retryAfter > Instant.now()) {
            logDebug(LOG_TAG, "Skipping ${feedSql.displayTitle} due to retry-after. Earliest retry: ${feedSql.retryAfter}")
            return Unit.right()
        }

        logDebug(LOG_TAG, "Fetching ${feedSql.displayTitle}")

        val fetched = fetchFeed(feedSql, url, forceNetwork, maxFeedItemCount)
        // Fetched side by side, but parsed and stored one feed at a time. Four large podcast feeds
        // parsed at once ran out of memory (the app was stopped mid-sync, or the feeds came back
        // empty) and took more processor time than parsing them one after the other.
        return takeIn.withLock {
            fetched
                .flatMap { read(it) }
                .onLeft {
                    // Nothing was parsed, nothing to do. lastSync time has already been updated
                }.flatMap { taken ->
                    // Nothing new since the body was last taken in: fetched, and nothing to do. Its
                    // articles, their files and the feed stay as they are.
                    val feed =
                        taken.parsed ?: run {
                            taken.keep?.let { feedValidators.put(feedSql.id, it) }
                            logDebug(LOG_TAG, "Unchanged: ${feedSql.displayTitle}")
                            return@flatMap Unit.right()
                        }
                    Either.catching(
                        onCatch = { t ->
                            FetchError(url = url.toString(), throwable = t)
                        },
                    ) {
                        val items = feed.items
                        val uniqueIdCount = items?.map { it.id }?.toSet()?.size
                        // This can only detect between items present in one feed. See NIXOS
                        val isNotUniqueIds = uniqueIdCount != items?.size

                        val alreadyReadGuids = repository.getGuidsWhichAreSyncedAsReadInFeed(feedSql)

                        // Compiled once per feed per sync. Never inside the item loop.
                        val articleFilterRules =
                            ArticleFilterRules.compile(
                                blockRulesText = feedSql.blockRules,
                                allowRulesText = feedSql.allowRules,
                            )

                        val itemsWithGuids =
                            items
                                ?.map {
                                    val guid =
                                        when (isNotUniqueIds || feedSql.alternateId) {
                                            true -> it.alternateId
                                            else -> it.id ?: it.alternateId
                                        }

                                    it to guid
                                    // Feed convention: items are listed newest-first.
                                    // Reverse so we process oldest-first, giving items at higher
                                    // indices (earlier in the feed) a more recent fallback timestamp.
                                }?.reversed()
                                ?: emptyList()

                        val totalItems = itemsWithGuids.size

                        val feedItemSqls =
                            itemsWithGuids
                                .mapIndexedNotNull { index, (item, guid) ->
                                    // Per-feed block/allow rules. Applied before any DB read, og:image fetch,
                                    // or blob write, so a filtered item never becomes a row, file, or notification.
                                    //
                                    // Deliberately inside this lambda rather than before it: filtering the list
                                    // earlier would change the input of the isNotUniqueIds computation (flipping
                                    // the guid scheme for the whole feed) and would renumber index/totalItems,
                                    // making the fallback clock of a kept item depend on how many other items
                                    // were filtered ahead of it.
                                    if (!ArticleFilterPolicy.shouldKeep(item, articleFilterRules)) {
                                        logDebug(LOG_TAG, "Filtered by feed rules: [${item.title}] [${feed.title}]")
                                        return@mapIndexedNotNull null
                                    }

                                    // Each undated item in the feed gets a distinct fallback clock.
                                    // Items are in reversed feed order here (oldest position = index 0),
                                    // so higher indices correspond to items that appeared earlier in the feed
                                    // and should therefore be considered more recent.
                                    val fallbackClock =
                                        Clock.fixed(
                                            downloadTime.minusSeconds((totalItems - 1 - index).toLong()),
                                            ZoneOffset.UTC,
                                        )
                                    // Always attempt to load existing items using both id schemes
                                    // Id is rewritten to preferred on update
                                    val feedItemSql =
                                        repository.loadFeedItem(
                                            guid = item.alternateId,
                                            feedId = feedSql.id,
                                        ) ?: repository.loadFeedItem(
                                            guid = item.id ?: item.alternateId,
                                            feedId = feedSql.id,
                                        ) ?: FeedItem(firstSyncedTime = downloadTime)

                                    // If new item, see if duplicates exist
                                    if (feedItemSql.id != ID_UNSET ||
                                        !feedSql.skipDuplicates ||
                                        !repository.duplicateStoryExists(
                                            id = feedItemSql.id,
                                            title = item.title ?: "",
                                            link = item.url,
                                        )
                                    ) {
                                        feedItemSql.updateFromParsedEntry(item, guid, feed, fallbackClock)
                                        feedItemSql.feedId = feedSql.id

                                        if (feedSql.fetchOgImages) {
                                            feedItemSql.thumbnailImage =
                                                resolveThumbnailImage(
                                                    current = feedItemSql.thumbnailImage,
                                                    articleUrl = item.url,
                                                    hasFeedImage = item.hasFeedImage,
                                                )
                                        }

                                        if (feedItemSql.guid in alreadyReadGuids) {
                                            // TODO get read time from sync service
                                            feedItemSql.readTime = feedItemSql.readTime ?: Instant.now()
                                            feedItemSql.notified = true
                                        }

                                        feedItemSql to (item.content_html ?: item.content_text ?: "")
                                    } else {
                                        logDebug(LOG_TAG, "Duplicate story ignored: [${item.title}] [${feed.title}]")
                                        null
                                    }
                                } ?: emptyList()

                        repository.upsertFeedItems(feedItemSqls) { feedItem, text ->
                            filePathProvider.articleDir.mkdirs()
                            writeBlob(feedItem.id, filePathProvider.articleDir, text)
                            // If this item was pre-marked as read from a remote read-mark (alreadyReadGuids),
                            // immediately set it as synced so it won't be echoed back to the server.
                            if (feedItem.guid in alreadyReadGuids) {
                                repository.setSynced(feedItem.id)
                            }
                        }
                        // Try to look for image if not done before
                        if (feedSql.imageUrl == null && feedSql.siteFetched == Instant.EPOCH) {
                            val siteUrl =
                                try {
                                    val url = URL(feed.home_page_url)
                                    URL(url.protocol, url.host, url.port, "")
                                } catch (e: Throwable) {
                                    logDebug(LOG_TAG, "Bad site url: ${feed.home_page_url}", e)
                                    null
                                }
                            if (siteUrl != null) {
                                feedSql.siteFetched = Instant.now()
                                feedParser
                                    .getSiteMetaData(siteUrl)
                                    .onRight { metadata ->
                                        try {
                                            feedSql.imageUrl = URL(metadata.feedImage)
                                        } catch (e: Throwable) {
                                            logDebug(LOG_TAG, "Bad feedImage url: ${feed.home_page_url}", e)
                                        }
                                    }
                            }
                        }

                        // Update feed last so lastsync is only set after all items have been handled
                        // for the rare case that the job is cancelled prematurely
                        feedSql.title = feed.title ?: feedSql.title

                        // Do not update feed url if auth or token params
                        if (urlHasNoAuthParams(feedSql.url) && urlHasNoQueryParams(feedSql.url)) {
                            feedSql.url = feed.feed_url?.let { sloppyLinkToStrictURLNoThrows(it) } ?: feedSql.url
                        }

                        // Important to keep image if there is one in case of null
                        // the image is fetched when adding a feed by fetching the main site and looking
                        // for favicons - but only when first added and icon missing from feed.
                        feedSql.imageUrl = feed.icon?.let { sloppyLinkToStrictURLNoThrows(it) }
                            ?: feedSql.imageUrl

                        repository.upsertFeed(feedSql)

                        // Finally, prune database of old items
                        // Ensure we don't delete items that are still present in the feed
                        val presentIds =
                            feedItemSqls
                                .mapTo(mutableSetOf()) { (fi, _) -> fi.id }

                        val articlesToDelete =
                            repository
                                .getItemsToBeCleanedFromFeed(
                                    feedId = feedSql.id,
                                    // Deliberately the raw parsed count, not the filtered one - this is
                                    // what keeps keepCount >= the served count, so a feed at steady state
                                    // never prunes anything the filter dropped. Known limitation: if a feed
                                    // shrinks (or the user lowers the max item count) so that stored rows
                                    // exceed keepCount, a still-served article that the rules now filter can
                                    // be pruned, since it is absent from presentIds.
                                    keepCount = max(maxFeedItemCount, items?.size ?: 0),
                                ).filterNot { id ->
                                    // Don't delete articles that are present in feed or currently selected
                                    id in presentIds || id == repository.currentArticleId.value
                                }

                        for (id in articlesToDelete) {
                            blobFile(itemId = id, filesDir = filePathProvider.articleDir).let { file ->
                                try {
                                    if (file.isFile) {
                                        file.delete()
                                    }
                                } catch (e: IOException) {
                                    Log.e(LOG_TAG, "Failed to delete $file", e)
                                }
                                Unit
                            }
                            blobFullFile(
                                itemId = id,
                                filesDir = filePathProvider.fullArticleDir,
                            ).let { file ->
                                try {
                                    if (file.isFile) {
                                        file.delete()
                                    }
                                } catch (e: IOException) {
                                    Log.e(LOG_TAG, "Failed to delete $file", e)
                                }
                                Unit
                            }
                        }

                        repository.deleteFeedItems(articlesToDelete)
                        repository.deleteStaleRemoteReadMarks()

                        // Only now that every article is in: a sync stopped before this reads the body again.
                        taken.keep?.let { feedValidators.put(feedSql.id, it) }

                        logDebug(LOG_TAG, "Fetched ${feedSql.displayTitle}")
                    }
                }
        }
    }

    internal suspend fun feedsToSync(
        feedId: Long,
        tag: String,
        staleTime: Long = -1L,
    ): List<Feed> =
        when {
            feedId > 0 -> {
                val feed =
                    if (staleTime > 0) {
                        repository.syncLoadFeedIfStale(
                            feedId,
                            staleTime = staleTime,
                            retryAfter = Instant.now(),
                        )
                    } else {
                        // Used internally too
                        repository.syncLoadFeed(feedId, retryAfter = Instant.now())
                    }
                if (feed != null) {
                    listOf(feed)
                } else {
                    emptyList()
                }
            }

            tag.isNotEmpty() ->
                if (staleTime > 0) {
                    repository.syncLoadFeedsIfStale(
                        tag = tag,
                        staleTime = staleTime,
                        retryAfter = Instant.now(),
                    )
                } else {
                    repository.syncLoadFeeds(tag, retryAfter = Instant.now())
                }

            else ->
                if (staleTime > 0) {
                    repository.syncLoadFeedsIfStale(
                        staleTime,
                        retryAfter = Instant.now(),
                    )
                } else {
                    repository.syncLoadFeeds(retryAfter = Instant.now())
                }
        }

    /**
     * Final thumbnail priority policy:
     * 1) Keep feed-provided thumbnail (media/enclosure/etc) when it's not body-derived.
     * 2) Otherwise try og:image from article <head>.
     * 3) If no og:image found, keep current value (body fallback or null).
     */
    private suspend fun resolveThumbnailImage(
        current: ThumbnailImage?,
        articleUrl: String?,
        hasFeedImage: Boolean,
    ): ThumbnailImage? {
        val url = articleUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return current
        if (!ThumbnailImagePolicy.shouldFetchOgImage(current, url, hasFeedImage)) return current

        val ogImage =
            try {
                okHttpClient.fetchOgImage(url)
            } catch (e: Exception) {
                logDebug(LOG_TAG, "Failed to fetch og:image for $url", e)
                null
            }

        return ThumbnailImagePolicy.applyOgImage(current, ogImage)
    }

    companion object {
        private const val LOG_TAG = "KIRINUKI_RSS_LOCAL_SYNC"

        // How many feeds are fetched at once in one sync.
        private const val MAX_CONCURRENT_FETCHES = 4

        /** Failures of the body itself, after which nothing kept from an earlier body is trusted. */
        private val BODY_FAILURES = setOf(FailKind.NOT_A_FEED, FailKind.BROKE_OFF, FailKind.TOO_LARGE, FailKind.OTHER)
    }
}

/**
 * Remember that text or title literally can mean injection problems if the contain % or similar,
 * so do NOT use them literally
 */
/**
 * The text stored for an entry, or "" when there is none (no file yet, or one that cannot be read).
 */
internal fun storedEntryText(
    itemId: Long,
    articleDir: File,
): String =
    try {
        if (blobFile(itemId = itemId, filesDir = articleDir).isFile) {
            blobInputStream(itemId = itemId, filesDir = articleDir).bufferedReader().use { it.readText() }
        } else {
            ""
        }
    } catch (e: IOException) {
        ""
    }

private val ParsedArticle.alternateId: String
    get() = "$id|${content_text.hashCode()}|${title.hashCode()}"

/**
 * What the line is to say after a pass that came to [own], when the last outcome was [earlier];
 * null to leave the line as it is.
 *
 * A pass that follows another ([follows] is when that one began, and [earlier] is its outcome)
 * is the rest of the same ask: the two add up, so a failure the first pass found is still named
 * after the second fetched a feed added meanwhile. A pass that had nothing due to fetch leaves
 * the last sync's failures standing rather than putting "Up to date" over them, since it did not
 * try those feeds again. A follow-up that had nothing to fetch and nothing to add to says nothing.
 */
internal fun outcomeToShow(
    own: SyncOutcome,
    earlier: SyncOutcome?,
    follows: Long,
    triedIds: Set<Long>,
    followUp: Boolean,
): SyncOutcome? =
    when {
        follows > 0L && earlier != null && earlier.at >= follows -> mergedOutcome(earlier, own, triedIds)
        own.ok && own.tried == 0 && earlier != null && earlier.ok && !earlier.interrupted && earlier.failed > 0 ->
            mergedOutcome(earlier, own, triedIds)
        followUp && own.ok && own.tried == 0 -> null
        else -> own
    }

internal val Response.retryAfterSeconds: Long?
    get() =
        headers("retry-after").maxOfOrNull { retryAfter ->
            // Fallback to 1 hour if response is incorrect
            retryAfter.toLongOrNull() ?: 3600L
        }
