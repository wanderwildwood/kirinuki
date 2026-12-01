package com.wanderwildwood.kirinuki.model.opml

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.archmodel.SettingsStore
import com.wanderwildwood.kirinuki.db.room.Feed
import android.app.Application
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.background.SyncRequest
import com.wanderwildwood.kirinuki.background.requestRssSync
import com.wanderwildwood.kirinuki.net.sameFeedKey
import com.wanderwildwood.kirinuki.util.currentlyUnmetered
import com.wanderwildwood.kirinuki.db.room.FeedDao
import com.wanderwildwood.kirinuki.model.OPMLParserHandler
import com.wanderwildwood.kirinuki.podcast.isLocalFolder
import com.wanderwildwood.kirinuki.util.Either
import com.wanderwildwood.kirinuki.util.ToastMaker
import com.wanderwildwood.kirinuki.util.logDebug
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.kodein.di.DI
import org.kodein.di.direct
import org.kodein.di.instance
import kotlin.system.measureTimeMillis

private const val LOG_TAG = "KIRINUKI_OPMLACTIONS"

/**
 * Exports OPML on a background thread
 */
suspend fun exportOpml(
    di: DI,
    uri: Uri,
): Either<OpmlExportError, Unit> =
    Either.catching(
        onCatch = {
            Log.e(LOG_TAG, "Failed to export OPML", it)
            val toastMaker = di.direct.instance<ToastMaker>()
            toastMaker.makeToast(R.string.failed_to_export_OPML)

            OpmlExportUnknownError(it)
        },
    ) {
        withContext(Dispatchers.IO) {
            val time =
                measureTimeMillis {
                    val contentResolver: ContentResolver by di.instance()
                    val feedDao: FeedDao by di.instance()
                    val settingsStore: SettingsStore by di.instance()
                    contentResolver.openOutputStream(uri, "wt")?.let {
                        writeOutputStream(
                            os = it,
                            settings = settingsStore.getAllSettings(),
                            blockedPatterns = settingsStore.blockListPreference.first(),
                            tags = feedDao.loadTags(),
                        ) { tag ->
                            // A folder on this phone means nothing on another, and its
                            // permission does not travel with the file.
                            feedDao.getFeedsByTitle(tag = tag).filterNot { it.isLocalFolder }
                        }
                    }
                }
            logDebug(LOG_TAG, "Exported OPML in $time ms on ${Thread.currentThread().name}")
        }
    }

/** What an OPML file would bring in: feeds not yet followed, feeds already here, and whether it carries settings. */
data class OpmlPreview(
    val newFeeds: Int,
    val knownFeeds: Int,
    val hasSettings: Boolean,
)

/**
 * Reads an OPML file without saving anything, to say what importing it would do. Null when the
 * file cannot be read as OPML.
 */
suspend fun previewOpml(
    di: DI,
    uri: Uri,
): OpmlPreview? =
    withContext(Dispatchers.IO) {
        val feedDao: FeedDao by di.instance()
        val contentResolver: ContentResolver by di.instance()
        // By [sameFeedKey]: http and https of one feed, or one feed twice in the file, count once.
        val newUrls = mutableSetOf<String>()
        val knownUrls = mutableSetOf<String>()
        var hasSettings = false
        val counter =
            object : OPMLParserHandler {
                override suspend fun saveFeed(feed: Feed) {
                    val key = sameFeedKey(feed.url.toString())
                    if (key in newUrls || key in knownUrls) return
                    if (feedDao.loadFeedWithSameAddress(feed.url) == null) newUrls += key else knownUrls += key
                }

                override suspend fun saveSetting(
                    key: String,
                    value: String,
                ) {
                    hasSettings = true
                }

                override suspend fun saveBlocklistPatterns(patterns: Iterable<String>) {
                    if (patterns.any()) hasSettings = true
                }
            }
        val parsed =
            try {
                contentResolver.openInputStream(uri)?.use { OpmlPullParser(counter).parseInputStreamWithFallback(it) }
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to read OPML", e)
                null
            }
        if (parsed == null || parsed.isLeft()) null else OpmlPreview(newUrls.size, knownUrls.size, hasSettings)
    }

/**
 * What an import did: [added] feeds new here, [known] already followed (at that address or the same
 * one written another way), and the outlines it could not use, with why. [waitsForWifi]: the new
 * feeds are not fetched yet because "Fetch only on Wi-Fi" is on and the phone is not on Wi-Fi.
 */
data class OpmlImportResult(
    val added: Int,
    val known: Int,
    val skipped: List<SkippedOutline>,
    val waitsForWifi: Boolean,
)

/**
 * Imports OPML on a background thread, then asks for the feeds it added to be fetched -- those
 * only, and on Wi-Fi only if that is set. Null when the file could not be read (a toast says so).
 */
suspend fun importOpml(
    di: DI,
    uri: Uri,
): OpmlImportResult? =
    withContext(Dispatchers.IO) {
        val opmlToRoom: OPMLParserHandler by di.instance()
        val feedDao: FeedDao by di.instance()
        try {
            var added = 0
            var known = 0
            val seen = mutableSetOf<String>()
            val unusable = mutableListOf<SkippedOutline>()
            val counting =
                object : OPMLParserHandler {
                    override suspend fun saveFeed(feed: Feed) {
                        // The same feed twice in one file is one feed, counted once.
                        if (seen.add(sameFeedKey(feed.url.toString()))) {
                            if (feedDao.loadFeedWithSameAddress(feed.url) == null) added++ else known++
                        }
                        opmlToRoom.saveFeed(feed)
                    }

                    override suspend fun saveSetting(
                        key: String,
                        value: String,
                    ) = opmlToRoom.saveSetting(key, value)

                    override suspend fun saveBlocklistPatterns(patterns: Iterable<String>) = opmlToRoom.saveBlocklistPatterns(patterns)

                    override suspend fun skipped(outlines: List<SkippedOutline>) {
                        unusable += outlines
                    }
                }
            var result: OpmlImportResult? = null
            val time =
                measureTimeMillis {
                    val parser = OpmlPullParser(counting)
                    val contentResolver: ContentResolver by di.instance()
                    val parsed =
                        contentResolver.openInputStream(uri).use {
                            it?.let { stream ->
                                parser.parseInputStreamWithFallback(stream)
                            }
                        }

                    if (parsed == null || parsed.isLeft()) {
                        val toastMaker = di.direct.instance<ToastMaker>()
                        toastMaker.makeToast(R.string.failed_to_import_OPML)
                    } else {
                        val repository: Repository by di.instance()
                        val application: Application by di.instance()
                        // Only the feeds never fetched -- those this import added -- and over the
                        // network the settings allow: the job waits for Wi-Fi if that is asked.
                        if (added > 0) requestRssSync(di, SyncRequest(userInitiated = true, staleBefore = NEVER_FETCHED))
                        result =
                            OpmlImportResult(
                                added = added,
                                known = known,
                                skipped = unusable.distinct(),
                                waitsForWifi = added > 0 && repository.syncOnlyOnWifi.value && !currentlyUnmetered(application),
                            )
                    }
                }
            logDebug(LOG_TAG, "Imported OPML in $time ms on ${Thread.currentThread().name}")
            result
        } catch (e: Throwable) {
            Log.e(LOG_TAG, "Failed to import OPML", e)
            val toastMaker = di.direct.instance<ToastMaker>()
            toastMaker.makeToast(R.string.failed_to_import_OPML)
            null
        }
    }

/** A sync limited to feeds fetched before this instant (epoch ms) fetches only those never fetched. */
private const val NEVER_FETCHED = 1L

sealed class OpmlExportError {
    abstract val throwable: Throwable?
}

data class OpmlExportUnknownError(
    override val throwable: Throwable,
) : OpmlExportError()
