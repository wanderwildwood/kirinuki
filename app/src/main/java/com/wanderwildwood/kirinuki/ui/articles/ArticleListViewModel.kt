package com.wanderwildwood.kirinuki.ui.articles

import com.wanderwildwood.kirinuki.podcast.LocalFolderSync
import androidx.paging.PagingData
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.base.DIAwareViewModel
import com.wanderwildwood.kirinuki.background.runOnceRssSync
import android.app.Application
import com.wanderwildwood.kirinuki.model.DownloadedArticles
import com.wanderwildwood.kirinuki.model.FeedListItem
import com.wanderwildwood.kirinuki.podcast.EpisodeStore
import com.wanderwildwood.kirinuki.podcast.StartedEpisode
import com.wanderwildwood.kirinuki.util.FilePathProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import java.time.Instant
import org.kodein.di.DI
import org.kodein.di.instance

class ArticleListViewModel(
    di: DI,
) : DIAwareViewModel(di) {
    private val repository: Repository by instance()
    private val localFolderSync: LocalFolderSync by instance()
    private val app: Application by instance()
    private val filePathProvider: FilePathProvider by instance()
    private val feedFailures: com.wanderwildwood.kirinuki.archmodel.FeedFailures by instance()

    val items: Flow<PagingData<FeedListItem>> =
        repository.getCurrentFeedListItems().cachedIn(viewModelScope)

    /**
     * The items that work with the radio off: an episode whose sound is on the phone, an
     * article whose whole text is. Read from the folders, so it is asked for again whenever
     * the list or the screen changes. Both kinds are item ids, so one set holds them.
     */
    suspend fun onPhoneIds(): Set<Long> =
        withContext(Dispatchers.IO) {
            EpisodeStore(app).keptIds() + DownloadedArticles.ids(filePathProvider.fullArticleDir)
        }

    /**
     * Where each started episode was left, by item id, for the place on its row. The same
     * episodes as the main page's Continue section: one finished, marked played, blocked or
     * deleted is left out. Read from the episode store, so asked again like [onPhoneIds].
     */
    suspend fun startedPlaces(): Map<Long, StartedEpisode> =
        withContext(Dispatchers.IO) {
            val started = EpisodeStore(app).started()
            if (started.isEmpty()) return@withContext emptyMap()
            val still = repository.getEpisodesToContinue(started.map { it.itemId }).map { it.id }.toSet()
            started.filter { it.itemId in still }.associateBy { it.itemId }
        }

    val screenTitle = repository.getScreenTitleForCurrentFeedOrTag()

    val syncing: Flow<Boolean> = repository.currentlySyncing

    val syncOutcome = repository.syncOutcome
    val syncRunning = repository.syncWorkerRunning
    val syncProgress = repository.syncProgress

    val currentFeedAndTag: StateFlow<Pair<Long, String>> = repository.currentFeedAndTag

    /** Whether the open feed has never been fetched: added or imported, waiting for its first sync. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val neverFetched: Flow<Boolean> =
        combine(repository.currentFeedAndTag, repository.syncOutcome) { (feedId, _), _ -> feedId }
            .mapLatest { feedId -> feedId > 0 && repository.getFeed(feedId)?.lastSync == Instant.EPOCH }

    /** Why the open feed's last fetch failed, until it is next fetched; null on a list that is not one feed. */
    val feedFailure: Flow<com.wanderwildwood.kirinuki.archmodel.FeedFailure?> =
        combine(repository.currentFeedAndTag, feedFailures.all) { (feedId, _), all ->
            if (feedId > 0) all[feedId] else null
        }

    fun open(itemId: Long) = repository.setCurrentArticle(itemId)

    /** Read on opening -- unless it is an episode, which is read once it has been played. */
    fun markAsOpened(itemId: Long) {
        viewModelScope.launch {
            repository.markAsOpened(itemId)
        }
    }

    val isPodcastList: Flow<Boolean> = repository.currentListIsPodcasts

    val unplayedOnly: StateFlow<Boolean> = repository.podcastsUnplayedOnly

    /**
     * Turned on, the played episodes go at once -- including those played a moment ago, which
     * the list otherwise keeps until it is left so a finished episode does not vanish mid-look.
     */
    fun toggleUnplayedOnly() {
        val on = !repository.podcastsUnplayedOnly.value
        if (on) repository.setMinReadTime(Instant.now())
        repository.setPodcastsUnplayedOnly(on)
    }

    fun markAllAsRead() {
        viewModelScope.launch {
            val (feedId, tag) = repository.currentFeedAndTag.value
            repository.markAllAsReadInFeedOrTag(feedId = feedId, tag = tag)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val (feedId, tag) = repository.currentFeedAndTag.value
            // Folders on the phone are read now: the sync job waits for a network they do not need.
            localFolderSync.syncAll()
            runOnceRssSync(
                di = di,
                feedId = feedId,
                feedTag = tag,
                forceNetwork = true,
                triggeredByUser = true,
            )
        }
    }
}
