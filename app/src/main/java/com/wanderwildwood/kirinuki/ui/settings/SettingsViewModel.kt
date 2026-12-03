package com.wanderwildwood.kirinuki.ui.settings

import androidx.lifecycle.viewModelScope
import com.wanderwildwood.kirinuki.archmodel.MainPageShows
import com.wanderwildwood.kirinuki.archmodel.Repository
import com.wanderwildwood.kirinuki.archmodel.SyncFrequency
import com.wanderwildwood.kirinuki.base.DIAwareViewModel
import com.wanderwildwood.kirinuki.db.room.FeedItemDao
import com.wanderwildwood.kirinuki.model.DownloadedArticles
import com.wanderwildwood.kirinuki.net.gemini.KnownHost
import com.wanderwildwood.kirinuki.net.gemini.KnownHosts
import com.wanderwildwood.kirinuki.podcast.EpisodeButtons
import com.wanderwildwood.kirinuki.podcast.EpisodePlace
import com.wanderwildwood.kirinuki.podcast.EpisodeVolumes
import com.wanderwildwood.kirinuki.util.FilePathProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance

class SettingsViewModel(
    di: DI,
) : DIAwareViewModel(di) {
    private val repository: Repository by instance()
    private val knownHosts: KnownHosts by instance()
    private val filePathProvider: FilePathProvider by instance()
    private val feedItemDao: FeedItemDao by instance()
    private val serverSyncer: com.wanderwildwood.kirinuki.sync.ServerSync by instance()

    /** Whether, and where, the app syncs with a feed server; the row shows it. */
    val serverSync: StateFlow<com.wanderwildwood.kirinuki.sync.ServerSyncState> = serverSyncer.state

    val syncOnlyOnWifi: StateFlow<Boolean> = repository.syncOnlyOnWifi

    val episodesOnlyOnWifi: StateFlow<Boolean> = repository.episodesOnlyOnWifi

    val podcastsInAllFeeds: StateFlow<Boolean> = repository.podcastsInAllFeeds

    fun setPodcastsInAllFeeds(value: Boolean) = repository.setPodcastsInAllFeeds(value)

    val mainPageShows: StateFlow<MainPageShows> = repository.mainPageShows

    fun setMainPageShows(value: MainPageShows) = repository.setMainPageShows(value)

    val turnWithPhone: StateFlow<Boolean> = repository.turnWithPhone

    fun setTurnWithPhone(value: Boolean) = repository.setTurnWithPhone(value)

    fun setEpisodesOnlyOnWifi(value: Boolean) = repository.setEpisodesOnlyOnWifi(value)

    val episodeButtons: StateFlow<EpisodeButtons> = repository.episodeButtons

    fun setEpisodeButtons(value: EpisodeButtons) = repository.setEpisodeButtons(value)

    val playNextEpisode: StateFlow<Boolean> = repository.playNextEpisode

    fun setPlayNextEpisode(value: Boolean) = repository.setPlayNextEpisode(value)

    val episodesPlace: StateFlow<EpisodePlace> = repository.episodesPlace

    fun setEpisodesPlace(value: EpisodePlace) = repository.setEpisodesPlace(value)

    /** Whether a card is in the slot; asked when the screen opens, off the main thread. */
    private val _cardMounted = MutableStateFlow(false)
    val cardMounted: StateFlow<Boolean> = _cardMounted

    fun checkCard() {
        viewModelScope.launch(Dispatchers.IO) {
            val mounted = EpisodeVolumes(getApplication<android.app.Application>()).card() != null
            _cardMounted.value = mounted
            // The card is gone: new downloads go to the phone, and the choice says so.
            if (!mounted && repository.episodesPlace.value == EpisodePlace.CARD) {
                repository.setEpisodesPlace(EpisodePlace.PHONE)
            }
        }
    }
    val syncOnlyWhenCharging: StateFlow<Boolean> = repository.syncOnlyWhenCharging
    val syncFrequency: StateFlow<SyncFrequency> = repository.syncFrequency
    val textScale: StateFlow<Float> = repository.textScale
    val maximumCountPerFeed: StateFlow<Int> = repository.maximumCountPerFeed
    val openTitleInBrowser: StateFlow<Boolean> = repository.openTitleInBrowser

    /**
     * One face of the list filter, which is the only face of it this app has ever shown.
     * Off leaves what you have read in the database and out of the list; it comes back
     * the moment this is on again.
     */
    val showReadArticles: StateFlow<Boolean> =
        repository.feedListFilter
            .map { it.read }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = repository.feedListFilter.value.read,
            )

    fun setSyncOnlyOnWifi(value: Boolean) = repository.setSyncOnlyOnWifi(value)

    fun setSyncOnlyWhenCharging(value: Boolean) = repository.setSyncOnlyWhenCharging(value)

    fun setSyncFrequency(value: SyncFrequency) = repository.setSyncFrequency(value)

    fun setTextScale(value: Float) = repository.setTextScale(value)

    fun setMaxCountPerFeed(value: Int) = repository.setMaxCountPerFeed(value)

    fun setShowReadArticles(value: Boolean) = repository.setFeedListFilterRead(value)

    fun setOpenTitleInBrowser(value: Boolean) = repository.setOpenTitleInBrowser(value)

    val removeDownloadedAfterDays: StateFlow<Int> = repository.removeDownloadedAfterDays

    fun setRemoveDownloadedAfterDays(value: Int) = repository.setRemoveDownloadedAfterDays(value)

    private val _downloadedBytes = MutableStateFlow<Long?>(null)

    /** What the whole articles take up, kept ones included. Null until it has been counted. */
    val downloadedBytes: StateFlow<Long?> = _downloadedBytes

    /** Counted each time the screen opens: the sweep and the full text pass both change it. */
    fun countDownloadedArticles() {
        viewModelScope.launch(Dispatchers.IO) {
            _downloadedBytes.value = DownloadedArticles.size(filePathProvider.fullArticleDir)
        }
    }

    /** Every downloaded article but the kept ones. Each is fetched again if it is opened. */
    fun clearDownloadedArticles() {
        viewModelScope.launch(Dispatchers.IO) {
            DownloadedArticles.remove(
                dir = filePathProvider.fullArticleDir,
                keep = feedItemDao.getBookmarkedIds().toSet(),
            )
            _downloadedBytes.value = DownloadedArticles.size(filePathProvider.fullArticleDir)
        }
    }

    private val _capsuleCertificates = MutableStateFlow(knownHosts.all())

    /**
     * The certificate each Gemini capsule showed the first time, which is what a later visit
     * is checked against. Listed so one can be let go: the refusal for a changed certificate
     * tells the reader to forget it here, and until now there was nowhere to do it -- a
     * capsule that renewed its key early stayed unreachable for good.
     */
    val capsuleCertificates: StateFlow<List<KnownHost>> = _capsuleCertificates

    /** The next visit to [host] takes whatever certificate it shows, and remembers that one. */
    fun forgetCapsuleCertificate(host: String) {
        knownHosts.forget(host)
        _capsuleCertificates.value = knownHosts.all()
    }
}
