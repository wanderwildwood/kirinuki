@file:Suppress("ktlint:standard:property-naming")

package com.wanderwildwood.kirinuki.archmodel

import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import android.os.Build
import androidx.annotation.StringRes
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.background.schedulePeriodicRssSync
import com.wanderwildwood.kirinuki.db.room.BlocklistDao
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.model.DownloadedArticles
import com.wanderwildwood.kirinuki.model.FeedListFilter
import com.wanderwildwood.kirinuki.podcast.EpisodeButtons
import com.wanderwildwood.kirinuki.podcast.EpisodePlace
import com.wanderwildwood.kirinuki.podcast.episodeButtonsFromString
import com.wanderwildwood.kirinuki.podcast.episodePlaceFromString
import com.wanderwildwood.kirinuki.util.FilePathProvider
import com.wanderwildwood.kirinuki.util.PREF_MAX_ITEM_COUNT_PER_FEED
import com.wanderwildwood.kirinuki.util.getStringNonNull
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsStore(
    override val di: DI,
) : DIAware {
    private val sp: SharedPreferences by instance()
    private val blocklistDao: BlocklistDao by instance()
    private val filePathProvider: FilePathProvider by instance()

    init {
        // An API key or address from the removed AI and translation-service settings must not
        // stay in the phone's preferences once nothing reads it.
        runCatching {
            val old =
                sp.all.keys.filter {
                    it.startsWith("pref_openai_") && it != PREF_PREFERRED_TRANSLATION_LANGUAGE ||
                        it.startsWith("pref_translation_api_")
                }
            if (old.isNotEmpty()) {
                sp.edit().also { e -> old.forEach { e.remove(it) } }.apply()
            }
        }
    }

    private val _addedFeederNews = MutableStateFlow(sp.getBoolean(PREF_ADDED_FEEDER_NEWS, false))
    val addedFeederNews: StateFlow<Boolean> = _addedFeederNews.asStateFlow()

    fun setAddedFeederNews(value: Boolean) {
        sp.edit().putBoolean(PREF_ADDED_FEEDER_NEWS, value).apply()
        _addedFeederNews.value = value
    }

    private val _minReadTime: MutableStateFlow<Instant> =
        MutableStateFlow(
            // by design - min read time is never written to disk
            Instant.now(),
        )
    val minReadTime: StateFlow<Instant> = _minReadTime.asStateFlow()

    fun setMinReadTime(value: Instant) {
        _minReadTime.value = value
    }

    private val _currentFeedAndTag =
        MutableStateFlow(
            sp.getLong(PREF_LAST_FEED_ID, ID_UNSET) to (sp.getString(PREF_LAST_FEED_TAG, null) ?: ""),
        )
    val currentFeedAndTag = _currentFeedAndTag.asStateFlow()

    /**
     * Returns true if the parameters were different from current state
     */
    fun setCurrentFeedAndTag(
        feedId: Long,
        tag: String,
    ): Boolean =
        if (_currentFeedAndTag.value.first != feedId ||
            _currentFeedAndTag.value.second != tag
        ) {
            _currentFeedAndTag.value = feedId to tag
            sp.edit().putLong(PREF_LAST_FEED_ID, feedId).apply()
            sp.edit().putString(PREF_LAST_FEED_TAG, tag).apply()
            true
        } else {
            false
        }

    private val _currentWidgetFeedAndTag =
        MutableStateFlow(
            sp.getLong(PREF_LAST_WIDGET_FEED_ID, ID_UNSET) to (sp.getString(PREF_LAST_WIDGET_FEED_TAG, null) ?: ""),
        )
    val currentWidgetFeedAndTag = _currentWidgetFeedAndTag.asStateFlow()

    /**
     * Returns true if the parameters were different from current state
     */
    fun setCurrentWidgetFeedAndTag(
        feedId: Long,
        tag: String,
    ): Boolean =
        if (_currentWidgetFeedAndTag.value.first != feedId ||
            _currentWidgetFeedAndTag.value.second != tag
        ) {
            _currentWidgetFeedAndTag.value = feedId to tag
            sp.edit().putLong(PREF_LAST_WIDGET_FEED_ID, feedId).apply()
            sp.edit().putString(PREF_LAST_WIDGET_FEED_TAG, tag).apply()
            true
        } else {
            false
        }

    private val _currentArticleId =
        MutableStateFlow(
            sp.getLong(PREF_LAST_ARTICLE_ID, ID_UNSET),
        )
    val currentArticleId = _currentArticleId.asStateFlow()

    fun setCurrentArticle(articleId: Long) {
        _currentArticleId.value = articleId
        sp.edit().putLong(PREF_LAST_ARTICLE_ID, articleId).apply()
    }

    private val _isArticleOpen =
        MutableStateFlow(
            sp.getBoolean(PREF_IS_ARTICLE_OPEN, false),
        )
    val isArticleOpen: StateFlow<Boolean> = _isArticleOpen.asStateFlow()

    fun setIsArticleOpen(open: Boolean) {
        _isArticleOpen.update { open }
        sp.edit().putBoolean(PREF_IS_ARTICLE_OPEN, open).apply()
    }


    private val _maxLines =
        MutableStateFlow(
            sp.getInt(PREF_MAX_LINES, 2),
        )
    val maxLines: StateFlow<Int> = _maxLines.asStateFlow()

    fun setMaxLines(value: Int) {
        if (value > 0) {
            _maxLines.update { value }
            sp.edit().putInt(PREF_MAX_LINES, value).apply()
        }
    }

    private val _showOnlyTitle =
        MutableStateFlow(
            sp.getBoolean(PREF_LIST_SHOW_ONLY_TITLES, false),
        )
    val showOnlyTitle: StateFlow<Boolean> = _showOnlyTitle.asStateFlow()

    fun setShowOnlyTitles(value: Boolean) {
        _showOnlyTitle.update { value }
        sp.edit().putBoolean(PREF_LIST_SHOW_ONLY_TITLES, value).apply()
    }

    private val _feedListFilter =
        MutableStateFlow(
            PrefsFeedListFilter(
                saved = sp.getBoolean(PREFS_FILTER_SAVED, false),
                recentlyRead = sp.getBoolean(PREFS_FILTER_RECENTLY_READ, true),
                read = sp.getBoolean(PREFS_FILTER_READ, true),
            ),
        )
    val feedListFilter: StateFlow<FeedListFilter> = _feedListFilter.asStateFlow()

    fun setFeedListFilterSaved(value: Boolean) {
        _feedListFilter.update { it.copy(saved = value) }
        sp.edit().putBoolean(PREFS_FILTER_SAVED, value).apply()
    }

    fun setFeedListFilterRecentlyRead(value: Boolean) {
        _feedListFilter.update { it.copy(recentlyRead = value) }
        sp.edit().putBoolean(PREFS_FILTER_RECENTLY_READ, value).apply()
    }

    fun setFeedListFilterRead(value: Boolean) {
        _feedListFilter.update { it.copy(read = value) }
        sp.edit().putBoolean(PREFS_FILTER_READ, value).apply()
    }

    private val _currentTheme =
        MutableStateFlow(
            themeOptionsFromString(
                sp.getString(PREF_THEME, null)?.uppercase()
                    ?: ThemeOptions.SYSTEM.name,
            ),
        )
    val currentTheme = _currentTheme.asStateFlow()

    fun setCurrentTheme(value: ThemeOptions) {
        _currentTheme.value = value
        sp.edit().putString(PREF_THEME, value.name.lowercase()).apply()
    }

    private val _darkThemePreference =
        MutableStateFlow(
            darkThemePreferenceFromString(
                sp.getString(PREF_DARK_THEME, null)?.uppercase()
                    ?: DarkThemePreferences.BLACK.name,
            ),
        )
    val darkThemePreference = _darkThemePreference.asStateFlow()

    fun setDarkThemePreference(value: DarkThemePreferences) {
        _darkThemePreference.value = value
        sp.edit().putString(PREF_DARK_THEME, value.name.lowercase()).apply()
    }

    private val _currentSorting =
        MutableStateFlow(
            sortingOptionsFromString(
                sp.getString(PREF_SORT, null)?.uppercase()
                    ?: SortingOptions.NEWEST_FIRST.name,
            ),
        )
    val currentSorting = _currentSorting.asStateFlow()

    fun setCurrentSorting(value: SortingOptions) {
        _currentSorting.value = value
        sp.edit().putString(PREF_SORT, value.name.lowercase()).apply()
    }

    private val _showFab = MutableStateFlow(sp.getBoolean(PREF_SHOW_FAB, true))
    val showFab = _showFab.asStateFlow()

    fun setShowFab(value: Boolean) {
        _showFab.value = value
        sp.edit().putBoolean(PREF_SHOW_FAB, value).apply()
    }

    private val _syncOnResume = MutableStateFlow(sp.getBoolean(PREF_SYNC_ON_RESUME, false))
    val syncOnResume = _syncOnResume.asStateFlow()

    fun setSyncOnResume(value: Boolean) {
        _syncOnResume.value = value
        sp.edit().putBoolean(PREF_SYNC_ON_RESUME, value).apply()
    }

    // On until someone turns it off: on a phone with a data plan, the feeds wait for wifi.
    private val _syncOnlyOnWifi = MutableStateFlow(sp.getBoolean(PREF_SYNC_ONLY_WIFI, true))
    val syncOnlyOnWifi = _syncOnlyOnWifi.asStateFlow()

    // Podcast episodes have their own switch: tens of megabytes each, against the feeds' few
    // kilobytes, so a reader may well let one onto mobile data and not the other.
    private val _episodesOnlyOnWifi = MutableStateFlow(sp.getBoolean(PREF_EPISODES_ONLY_WIFI, true))
    val episodesOnlyOnWifi = _episodesOnlyOnWifi.asStateFlow()

    fun setEpisodesOnlyOnWifi(value: Boolean) {
        _episodesOnlyOnWifi.value = value
        sp.edit().putBoolean(PREF_EPISODES_ONLY_WIFI, value).apply()
    }

    // When an episode ends, the next one of the show starts. Off, unless asked.
    private val _playNextEpisode = MutableStateFlow(sp.getBoolean(PREF_PLAY_NEXT_EPISODE, false))
    val playNextEpisode = _playNextEpisode.asStateFlow()

    fun setPlayNextEpisode(value: Boolean) {
        _playNextEpisode.value = value
        sp.edit().putBoolean(PREF_PLAY_NEXT_EPISODE, value).apply()
    }

    // Where a new download is kept. Episodes already kept stay where they are.
    private val _episodesPlace = MutableStateFlow(episodePlaceFromString(sp.getString(PREF_EPISODES_PLACE, null)))
    val episodesPlace = _episodesPlace.asStateFlow()

    fun setEpisodesPlace(value: EpisodePlace) {
        _episodesPlace.value = value
        sp.edit().putString(PREF_EPISODES_PLACE, value.name.lowercase()).apply()
    }

    // What the skip buttons on headphones do inside an episode. Skipping, unless asked.
    private val _episodeButtons =
        MutableStateFlow(episodeButtonsFromString(sp.getString(PREF_EPISODE_BUTTONS, null)))
    val episodeButtons = _episodeButtons.asStateFlow()

    fun setEpisodeButtons(value: EpisodeButtons) {
        _episodeButtons.value = value
        sp.edit().putString(PREF_EPISODE_BUTTONS, value.name.lowercase()).apply()
    }

    // Podcasts have their own row whatever this says. On, All feeds is everything together.
    private val _podcastsInAllFeeds = MutableStateFlow(sp.getBoolean(PREF_PODCASTS_IN_ALL_FEEDS, false))
    val podcastsInAllFeeds = _podcastsInAllFeeds.asStateFlow()

    fun setPodcastsInAllFeeds(value: Boolean) {
        _podcastsInAllFeeds.value = value
        sp.edit().putBoolean(PREF_PODCASTS_IN_ALL_FEEDS, value).apply()
    }

    // What the main page lists: everything, or only the podcasts, or only the reading.
    private val _mainPageShows = MutableStateFlow(mainPageShowsFromString(sp.getString(PREF_MAIN_PAGE_SHOWS, null)))
    val mainPageShows = _mainPageShows.asStateFlow()

    fun setMainPageShows(value: MainPageShows) {
        _mainPageShows.value = value
        sp.edit().putString(PREF_MAIN_PAGE_SHOWS, value.name.lowercase()).apply()
    }

    // Whether the readers turn sideways with the phone.
    private val _turnWithPhone = MutableStateFlow(sp.getBoolean(PREF_TURN_WITH_PHONE, true))
    val turnWithPhone = _turnWithPhone.asStateFlow()

    fun setTurnWithPhone(value: Boolean) {
        _turnWithPhone.value = value
        sp.edit().putBoolean(PREF_TURN_WITH_PHONE, value).apply()
    }

    // A podcast list shows every episode until asked to show only the ones not yet played.
    private val _podcastsUnplayedOnly = MutableStateFlow(sp.getBoolean(PREF_PODCASTS_UNPLAYED_ONLY, false))
    val podcastsUnplayedOnly = _podcastsUnplayedOnly.asStateFlow()

    fun setPodcastsUnplayedOnly(value: Boolean) {
        _podcastsUnplayedOnly.value = value
        sp.edit().putBoolean(PREF_PODCASTS_UNPLAYED_ONLY, value).apply()
    }

    fun setSyncOnlyOnWifi(value: Boolean) {
        _syncOnlyOnWifi.value = value
        sp.edit().putBoolean(PREF_SYNC_ONLY_WIFI, value).apply()
        schedulePeriodicRssSync(di = di, replace = true)
    }

    private val _syncOnlyWhenCharging =
        MutableStateFlow(sp.getBoolean(PREF_SYNC_ONLY_CHARGING, false))
    val syncOnlyWhenCharging = _syncOnlyWhenCharging.asStateFlow()

    fun setSyncOnlyWhenCharging(value: Boolean) {
        _syncOnlyWhenCharging.value = value
        sp.edit().putBoolean(PREF_SYNC_ONLY_CHARGING, value).apply()
        schedulePeriodicRssSync(di = di, replace = true)
    }

    private val _loadImageOnlyOnWifi = MutableStateFlow(sp.getBoolean(PREF_IMG_ONLY_WIFI, false))
    val loadImageOnlyOnWifi = _loadImageOnlyOnWifi.asStateFlow()

    fun setLoadImageOnlyOnWifi(value: Boolean) {
        _loadImageOnlyOnWifi.value = value
        sp.edit().putBoolean(PREF_IMG_ONLY_WIFI, value).apply()
    }

    private val _showThumbnails = MutableStateFlow(sp.getBoolean(PREF_IMG_SHOW_THUMBNAILS, true))
    val showThumbnails = _showThumbnails.asStateFlow()

    fun setShowThumbnails(value: Boolean) {
        _showThumbnails.value = value
        sp.edit().putBoolean(PREF_IMG_SHOW_THUMBNAILS, value).apply()
    }

    private val _useDetectLanguage =
        MutableStateFlow(sp.getBoolean(PREF_READALOUD_USE_DETECT_LANGUAGE, true))
    val useDetectLanguage = _useDetectLanguage.asStateFlow()

    fun setUseDetectLanguage(value: Boolean) {
        _useDetectLanguage.value = value
        sp.edit().putBoolean(PREF_READALOUD_USE_DETECT_LANGUAGE, value).apply()
    }

    private val _useDynamicTheme =
        MutableStateFlow(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                sp.getBoolean(
                    PREF_DYNAMIC_THEME,
                    true,
                ),
        )
    val useDynamicTheme = _useDynamicTheme.asStateFlow()

    fun setUseDynamicTheme(value: Boolean) {
        _useDynamicTheme.value = value && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        sp.edit().putBoolean(PREF_DYNAMIC_THEME, value).apply()
    }

    private val _textScale =
        MutableStateFlow(
            Math.round(sp.getFloat(PREF_TEXT_SCALE, 1f) * 10f) / 10f,
        )
    val textScale = _textScale.asStateFlow()

    fun setTextScale(value: Float) {
        // Tenths only: 0.5 + 0.1 + ... drifts to 0.79 and would read as 79%.
        val tenths = Math.round(value * 10f) / 10f
        _textScale.value = tenths
        sp.edit().putFloat(PREF_TEXT_SCALE, tenths).apply()
    }

    /**
     * Off, and off is the answer this app is built around: it renders the article itself,
     * and a stock Kompakt registers nothing for http but the AOSP WebView test shell, which
     * is where an external open went the one time it was tried. Turned on by someone who
     * has put a browser on the phone, the reader's title opens the page it came from.
     */
    private val _openTitleInBrowser =
        MutableStateFlow(sp.getBoolean(PREF_OPEN_TITLE_IN_BROWSER, false))
    val openTitleInBrowser = _openTitleInBrowser.asStateFlow()

    fun setOpenTitleInBrowser(value: Boolean) {
        _openTitleInBrowser.value = value
        sp.edit().putBoolean(PREF_OPEN_TITLE_IN_BROWSER, value).apply()
    }

    /** Days after which a downloaded article is removed; 0 is never. Kept ones never are. */
    private val _removeDownloadedAfterDays =
        MutableStateFlow(sp.getInt(PREF_REMOVE_DOWNLOADED_AFTER_DAYS, DownloadedArticles.DEFAULT_REMOVE_AFTER_DAYS))
    val removeDownloadedAfterDays = _removeDownloadedAfterDays.asStateFlow()

    fun setRemoveDownloadedAfterDays(value: Int) {
        _removeDownloadedAfterDays.value = value
        sp.edit().putInt(PREF_REMOVE_DOWNLOADED_AFTER_DAYS, value).apply()
    }

    // At least one: an OPML file can carry any number, and 0 or less would have a server sync
    // remove every read article and a gemlog sync fail (a negative take()).
    private val _maximumCountPerFeed =
        MutableStateFlow(
            sp.getStringNonNull(PREF_MAX_ITEM_COUNT_PER_FEED, "100").toIntOrNull()?.coerceAtLeast(1) ?: 100,
        )
    val maximumCountPerFeed = _maximumCountPerFeed.asStateFlow()

    fun setMaxCountPerFeed(value: Int) {
        val count = value.coerceAtLeast(1)
        _maximumCountPerFeed.value = count
        sp.edit().putString(PREF_MAX_ITEM_COUNT_PER_FEED, "$count").apply()
    }

    private val _itemOpener =
        MutableStateFlow(
            itemOpenerFromString(
                sp.getStringNonNull(
                    PREF_DEFAULT_OPEN_ITEM_WITH,
                    PREF_VAL_OPEN_WITH_READER,
                ),
            ),
        )
    val itemOpener = _itemOpener.asStateFlow()

    fun setItemOpener(value: ItemOpener) {
        _itemOpener.value = value
        sp
            .edit()
            .putString(
                PREF_DEFAULT_OPEN_ITEM_WITH,
                when (value) {
                    ItemOpener.READER -> PREF_VAL_OPEN_WITH_READER
                    ItemOpener.CUSTOM_TAB -> PREF_VAL_OPEN_WITH_CUSTOM_TAB
                    ItemOpener.DEFAULT_BROWSER -> PREF_VAL_OPEN_WITH_BROWSER
                },
            ).apply()
    }

    private val _linkOpener =
        MutableStateFlow(
            linkOpenerFromString(
                sp.getStringNonNull(PREF_OPEN_LINKS_WITH, PREF_VAL_OPEN_WITH_CUSTOM_TAB),
            ),
        )
    val linkOpener = _linkOpener.asStateFlow()

    fun setLinkOpener(value: LinkOpener) {
        _linkOpener.value = value
        sp
            .edit()
            .putString(
                PREF_OPEN_LINKS_WITH,
                when (value) {
                    LinkOpener.CUSTOM_TAB -> PREF_VAL_OPEN_WITH_CUSTOM_TAB
                    LinkOpener.DEFAULT_BROWSER -> PREF_VAL_OPEN_WITH_BROWSER
                },
            ).apply()
    }

    private val _openAdjacent = MutableStateFlow(sp.getBoolean(PREF_OPEN_ADJACENT, true))
    val openAdjacent = _openAdjacent.asStateFlow()

    fun setOpenAdjacent(value: Boolean) {
        _openAdjacent.value = value
        sp.edit().putBoolean(PREF_OPEN_ADJACENT, value).apply()
    }

    private val _useInAppAudioPlayer = MutableStateFlow(sp.getBoolean(PREF_USE_IN_APP_AUDIO_PLAYER, true))
    val useInAppAudioPlayer = _useInAppAudioPlayer.asStateFlow()

    fun setUseInAppAudioPlayer(value: Boolean) {
        _useInAppAudioPlayer.value = value
        sp.edit().putBoolean(PREF_USE_IN_APP_AUDIO_PLAYER, value).apply()
    }

    private val _isPagingMode = MutableStateFlow(sp.getBoolean(PREF_PAGING_MODE, false))
    val isPagingMode = _isPagingMode.asStateFlow()

    fun setIsPagingMode(value: Boolean) {
        _isPagingMode.value = value
        sp.edit().putBoolean(PREF_PAGING_MODE, value).apply()
    }

    private val _isAnimatedPaging = MutableStateFlow(sp.getBoolean(PREF_ANIMATED_PAGING, false))
    val isAnimatedPaging = _isAnimatedPaging.asStateFlow()

    fun setIsAnimatedPaging(value: Boolean) {
        _isAnimatedPaging.value = value
        sp.edit().putBoolean(PREF_ANIMATED_PAGING, value).apply()
    }

    private val _showReadingTime = MutableStateFlow(sp.getBoolean(PREF_LIST_SHOW_READING_TIME, false))
    val showReadingTime = _showReadingTime.asStateFlow()

    fun setShowReadingTime(value: Boolean) {
        _showReadingTime.value = value
        sp.edit().putBoolean(PREF_LIST_SHOW_READING_TIME, value).apply()
    }

    private val _feedItemStyle =
        MutableStateFlow(
            feedItemStyleFromString(sp.getStringNonNull(PREF_FEED_ITEM_STYLE, FeedItemStyle.CARD.name)),
        )
    val feedItemStyle = _feedItemStyle.asStateFlow()

    fun setFeedItemStyle(value: FeedItemStyle) {
        _feedItemStyle.value = value
        sp
            .edit()
            .putString(
                PREF_FEED_ITEM_STYLE,
                value.name,
            ).apply()
    }

    private val _swipeAsRead =
        MutableStateFlow(
            swipeAsReadFromString(
                sp.getStringNonNull(PREF_SWIPE_AS_READ, SwipeAsRead.ONLY_FROM_END.name),
            ),
        )
    val swipeAsRead = _swipeAsRead.asStateFlow()

    fun setSwipeAsRead(value: SwipeAsRead) {
        _swipeAsRead.value = value
        sp
            .edit()
            .putString(
                PREF_SWIPE_AS_READ,
                value.name,
            ).apply()
    }

    val blockListPreference: Flow<List<String>>
        get() =
            blocklistDao
                .getGlobPatterns()
                .mapLatest { patterns ->
                    patterns.map { pattern ->
                        // Remove start and ending *
                        pattern.dropEnds(1, 1)
                    }
                }

    suspend fun removeBlocklistPattern(value: String) {
        blocklistDao.deletePattern(value)
    }

    suspend fun addBlocklistPattern(value: String) {
        if (value.isBlank()) {
            return
        }
        try {
            blocklistDao.insertSafely(value.lowercase().trim())
        } catch (e: SQLiteConstraintException) {
            // Ignore: Query style method can't define ignore on constraint failures
        }
    }

    private val _applyBlocklistToSummaries =
        MutableStateFlow(
            sp.getBoolean(PREF_BLOCKLIST_APPLY_TO_SUMMARIES, false),
        )
    val applyBlocklistToSummaries: StateFlow<Boolean> = _applyBlocklistToSummaries.asStateFlow()

    fun setApplyBlocklistToSummaries(value: Boolean) {
        _applyBlocklistToSummaries.value = value
        sp.edit().putBoolean(PREF_BLOCKLIST_APPLY_TO_SUMMARIES, value).apply()
    }

    private val _applyBlocklistToLinks =
        MutableStateFlow(
            sp.getBoolean(PREF_BLOCKLIST_APPLY_TO_LINKS, false),
        )
    val applyBlocklistToLinks: StateFlow<Boolean> = _applyBlocklistToLinks.asStateFlow()

    fun setApplyBlocklistToLinks(value: Boolean) {
        _applyBlocklistToLinks.value = value
        sp.edit().putBoolean(PREF_BLOCKLIST_APPLY_TO_LINKS, value).apply()
    }

    private val _syncFrequency by lazy {
        // Feeds are fetched when the reader asks, not on a timer. Until 0.4.9 the default was
        // every hour, and with a few dozen podcast feeds each of those runs kept the processor
        // busy for minutes -- most of a day's battery on a Kompakt. Anyone still on that old
        // default is moved to Manually once; a reader who wants a timer can set one again.
        if (!sp.getBoolean(PREF_SYNC_FREQ_MANUAL_DEFAULT, false)) {
            val editor = sp.edit()
            if (sp.getString(PREF_SYNC_FREQ, null) == "60") {
                editor.remove(PREF_SYNC_FREQ)
            }
            editor.putBoolean(PREF_SYNC_FREQ_MANUAL_DEFAULT, true).apply()
        }
        MutableStateFlow(
            syncFrequencyFromString(sp.getStringNonNull(PREF_SYNC_FREQ, "-1")),
        )
    }
    val syncFrequency = _syncFrequency.asStateFlow()

    fun setSyncFrequency(value: SyncFrequency) {
        _syncFrequency.value = value
        sp.edit().putString(PREF_SYNC_FREQ, "${value.minutes}").apply()
        schedulePeriodicRssSync(di = di, replace = true)
    }

    private val _preferredTranslationLanguage =
        MutableStateFlow(
            sp.getStringNonNull(PREF_PREFERRED_TRANSLATION_LANGUAGE, ""),
        )
    val preferredTranslationLanguage = _preferredTranslationLanguage.asStateFlow()

    fun setPreferredTranslationLanguage(value: String) {
        _preferredTranslationLanguage.value = value
        sp.edit().putString(PREF_PREFERRED_TRANSLATION_LANGUAGE, value).apply()
    }

    private val _translateArticlePreviewsByDefault = MutableStateFlow(sp.getBoolean(PREF_TRANSLATE_ARTICLE_PREVIEWS_BY_DEFAULT, false))
    val translateArticlePreviewsByDefault = _translateArticlePreviewsByDefault.asStateFlow()

    fun setTranslateArticlePreviewsByDefault(value: Boolean) {
        _translateArticlePreviewsByDefault.value = value
        sp.edit().putBoolean(PREF_TRANSLATE_ARTICLE_PREVIEWS_BY_DEFAULT, value).apply()
    }

    private val _translateArticlesByDefault = MutableStateFlow(sp.getBoolean(PREF_TRANSLATE_ARTICLES_BY_DEFAULT, false))
    val translateArticlesByDefault = _translateArticlesByDefault.asStateFlow()

    fun setTranslateArticlesByDefault(value: Boolean) {
        _translateArticlesByDefault.value = value
        sp.edit().putBoolean(PREF_TRANSLATE_ARTICLES_BY_DEFAULT, value).apply()
    }

    private val _showTitleUnreadCount = MutableStateFlow(sp.getBoolean(PREF_SHOW_TITLE_UNREAD_COUNT, false))
    val showTitleUnreadCount = _showTitleUnreadCount.asStateFlow()

    fun setShowTitleUnreadCount(value: Boolean) {
        _showTitleUnreadCount.value = value
        sp.edit().putBoolean(PREF_SHOW_TITLE_UNREAD_COUNT, value).apply()
    }

    private val _openDrawerOnFab = MutableStateFlow(sp.getBoolean(PREF_OPEN_DRAWER_ON_FAB, false))
    val openDrawerOnFab = _openDrawerOnFab.asStateFlow()

    fun setOpenDrawerOnFab(value: Boolean) {
        _openDrawerOnFab.value = value
        sp.edit().putBoolean(PREF_OPEN_DRAWER_ON_FAB, value).apply()
    }

    private val _forceSingleColumn = MutableStateFlow(sp.getBoolean(PREF_FORCE_SINGLE_COLUMN, false))
    val forceSingleColumn = _forceSingleColumn.asStateFlow()

    fun setForceSingleColumn(value: Boolean) {
        _forceSingleColumn.value = value
        sp.edit().putBoolean(PREF_FORCE_SINGLE_COLUMN, value).apply()
    }

    fun getAllSettings(): Map<String, String> {
        val all = sp.all ?: emptyMap()

        val userPrefs = UserSettings.entries.mapTo(mutableSetOf()) { it.key }

        return all
            .filterKeys { it in userPrefs }
            .mapValues { (_, value) -> value.toString() }
    }

    companion object {
//        private const val LOG_TAG = "KIRINUKI_SETTINGSSTORE"
    }
}

/**
 * Boolean indicating if Feeder News feed has been added or not
 */
// Kept so an OPML exported by Feeder still parses; the app itself has no font setting.
const val PREF_FONT = "pref_font"
const val PREF_ADDED_FEEDER_NEWS = "pref_added_feeder_news"

/**
 * These indicate which fragment to open by default
 */
const val PREF_LAST_FEED_TAG = "pref_last_feed_tag"
const val PREF_LAST_FEED_ID = "pref_last_feed_id"
const val PREF_LAST_WIDGET_FEED_TAG = "pref_widget_last_feed_tag"
const val PREF_LAST_WIDGET_FEED_ID = "pref_widget_last_feed_id"
const val PREF_LAST_ARTICLE_ID = "pref_last_article_id"
const val PREF_IS_ARTICLE_OPEN = "pref_is_article_open"

/**
 * Theme settings
 */
const val PREF_THEME = "pref_theme"

/**
 * Dark theme settings
 */
const val PREF_DARK_THEME = "pref_dark_theme"
const val PREF_DYNAMIC_THEME = "pref_dynamic_theme"

/**
 * Sort settings
 */
const val PREF_SORT = "pref_sort"

/**
 * Floating action button settings
 */
const val PREF_SHOW_FAB = "pref_show_fab"

const val PREF_FEED_ITEM_STYLE = "pref_feed_item_style"

const val PREF_SWIPE_AS_READ = "pref_swipe_as_read"

/**
 * Block list settings
 */
const val PREF_BLOCKLIST_APPLY_TO_SUMMARIES = "pref_blocklist_apply_to_summaries"
const val PREF_BLOCKLIST_APPLY_TO_LINKS = "pref_blocklist_apply_to_links"

/**
 * Sync settings
 */
const val PREF_SYNC_ONLY_CHARGING = "pref_sync_only_charging"
const val PREF_SYNC_ONLY_WIFI = "pref_sync_only_wifi"
const val PREF_EPISODES_ONLY_WIFI = "pref_episodes_only_wifi"
const val PREF_EPISODE_BUTTONS = "pref_episode_buttons"
const val PREF_PLAY_NEXT_EPISODE = "pref_play_next_episode"
const val PREF_EPISODES_PLACE = "pref_episodes_place"
const val PREF_PODCASTS_IN_ALL_FEEDS = "pref_podcasts_in_all_feeds"
const val PREF_MAIN_PAGE_SHOWS = "pref_main_page_shows"
const val PREF_PODCASTS_UNPLAYED_ONLY = "pref_podcasts_unplayed_only"
const val PREF_TURN_WITH_PHONE = "pref_turn_with_phone"
const val PREF_SYNC_FREQ = "pref_sync_freq"
const val PREF_SYNC_FREQ_MANUAL_DEFAULT = "pref_sync_freq_manual_default"
const val PREF_SYNC_ON_RESUME = "pref_sync_on_resume"

/**
 * Image settings
 */
const val PREF_IMG_ONLY_WIFI = "pref_img_only_wifi"
const val PREF_IMG_SHOW_THUMBNAILS = "pref_img_show_thumbnails"

/**
 * Reader settings
 */
const val PREF_DEFAULT_OPEN_ITEM_WITH = "pref_default_open_item_with"
const val PREF_OPEN_LINKS_WITH = "pref_open_links_with"
const val PREF_OPEN_ADJACENT = "pref_open_adjacent"
const val PREF_USE_IN_APP_AUDIO_PLAYER = "pref_use_in_app_audio_player"

const val PREF_PAGING_MODE = "pref_paging_mode"
const val PREF_ANIMATED_PAGING = "pref_animated_paging"

const val PREF_VAL_OPEN_WITH_READER = "0"
const val PREF_VAL_OPEN_WITH_WEBVIEW = "1"
const val PREF_VAL_OPEN_WITH_BROWSER = "2"
const val PREF_VAL_OPEN_WITH_CUSTOM_TAB = "3"

const val PREF_TEXT_SCALE = "pref_body_text_scale"
const val PREF_OPEN_TITLE_IN_BROWSER = "pref_open_title_in_browser"
const val PREF_REMOVE_DOWNLOADED_AFTER_DAYS = "pref_remove_downloaded_after_days"

// "pref_is_mark_as_read_on_scroll" is gone: nothing had read it since the list was rebuilt. A
// value left in a phone's preferences is never read, and an OPML carrying it is told apart as an
// unrecognised setting and skipped (see OPMLImporter.saveSetting).

const val PREF_MAX_LINES = "pref_max_lines"

const val PREFS_FILTER_SAVED = "prefs_filter_saved"
const val PREFS_FILTER_RECENTLY_READ = "prefs_filter_recently_read"
const val PREFS_FILTER_READ = "prefs_filter_read"

const val PREF_LIST_SHOW_ONLY_TITLES = "prefs_list_show_only_titles"

const val PREF_LIST_SHOW_READING_TIME = "pref_show_reading_time"

const val PREF_OPEN_DRAWER_ON_FAB = "pref_open_drawer_on_fab"

/**
 * Read Aloud Settings
 */
const val PREF_READALOUD_USE_DETECT_LANGUAGE = "pref_readaloud_detect_lang"

/**
 * Feeder's OPML names for settings this app no longer has (AI and translation services). Kept
 * only so an OPML file that carries them still reads; nothing is stored under them.
 */
const val PREF_OPENAI_KEY = "pref_openai_key"
const val PREF_OPENAI_MODEL_ID = "pref_openai_model_id"
const val PREF_OPENAI_URL = "pref_openai_url"
const val PREF_OPENAI_AZURE_VERSION = "pref_openai_azure_version"
const val PREF_OPENAI_AZURE_DEPLOYMENT_ID = "pref_openai_azure_deployment_id"
const val PREF_OPENAI_REQUEST_TIMEOUT_SECONDS = "pref_openai_request_timeout_seconds"
const val PREF_TRANSLATION_API_MODEL_ID = "pref_translation_api_model_id"
const val PREF_TRANSLATION_API_URL = "pref_translation_api_url"
const val PREF_TRANSLATION_API_AZURE_VERSION = "pref_translation_api_azure_version"
const val PREF_TRANSLATION_API_AZURE_DEPLOYMENT_ID = "pref_translation_api_azure_deployment_id"
const val PREF_TRANSLATION_API_REQUEST_TIMEOUT_SECONDS = "pref_translation_api_request_timeout_seconds"

// Keep the legacy persisted key name for preference and OPML compatibility.
const val PREF_PREFERRED_TRANSLATION_LANGUAGE = "pref_openai_translation_language"

// Keep the legacy persisted key name for preference and OPML compatibility.
const val PREF_TRANSLATE_ARTICLE_PREVIEWS_BY_DEFAULT = "pref_translate_feed_cards_by_default"
const val PREF_TRANSLATE_ARTICLES_BY_DEFAULT = "pref_translate_articles_by_default"

/**
 * Appearance settings
 */
const val PREF_SHOW_TITLE_UNREAD_COUNT = "pref_show_title_unread_count"
const val PREF_FORCE_SINGLE_COLUMN = "pref_force_single_column"

/**
 * Used for OPML Import/Export. Please add new (only) user configurable settings here
 */
enum class UserSettings(
    val key: String,
) {
    SETTING_ADDED_FEEDER_NEWS(key = PREF_ADDED_FEEDER_NEWS),
    SETTING_THEME(key = PREF_THEME),
    SETTING_DARK_THEME(key = PREF_DARK_THEME),
    SETTING_DYNAMIC_THEME(key = PREF_DYNAMIC_THEME),
    SETTING_SORT(key = PREF_SORT),
    SETTING_SHOW_FAB(key = PREF_SHOW_FAB),
    SETTING_FEED_ITEM_STYLE(key = PREF_FEED_ITEM_STYLE),
    SETTING_SWIPE_AS_READ(key = PREF_SWIPE_AS_READ),
    SETTING_SYNC_ONLY_CHARGING(key = PREF_SYNC_ONLY_CHARGING),
    SETTING_SYNC_ONLY_WIFI(key = PREF_SYNC_ONLY_WIFI),
    SETTING_EPISODES_ONLY_WIFI(key = PREF_EPISODES_ONLY_WIFI),
    SETTING_PODCASTS_IN_ALL_FEEDS(key = PREF_PODCASTS_IN_ALL_FEEDS),
    SETTING_MAIN_PAGE_SHOWS(key = PREF_MAIN_PAGE_SHOWS),
    SETTING_PODCASTS_UNPLAYED_ONLY(key = PREF_PODCASTS_UNPLAYED_ONLY),
    SETTING_SYNC_FREQ(key = PREF_SYNC_FREQ),
    SETTING_SYNC_ON_RESUME(key = PREF_SYNC_ON_RESUME),
    SETTING_IMG_ONLY_WIFI(key = PREF_IMG_ONLY_WIFI),
    SETTING_IMG_SHOW_THUMBNAILS(key = PREF_IMG_SHOW_THUMBNAILS),
    SETTING_DEFAULT_OPEN_ITEM_WITH(key = PREF_DEFAULT_OPEN_ITEM_WITH),
    SETTING_OPEN_LINKS_WITH(key = PREF_OPEN_LINKS_WITH),
    SETTING_OPEN_ADJACENT(key = PREF_OPEN_ADJACENT),
    SETTING_USE_IN_APP_AUDIO_PLAYER(key = PREF_USE_IN_APP_AUDIO_PLAYER),
    SETTING_PAGING_MODE(key = PREF_PAGING_MODE),
    SETTING_ANIMATED_PAGING(key = PREF_ANIMATED_PAGING),
    SETTING_TEXT_SCALE(key = PREF_TEXT_SCALE),
    SETTING_OPEN_TITLE_IN_BROWSER(key = PREF_OPEN_TITLE_IN_BROWSER),
    SETTING_REMOVE_DOWNLOADED_AFTER_DAYS(key = PREF_REMOVE_DOWNLOADED_AFTER_DAYS),
    SETTING_READALOUD_USE_DETECT_LANGUAGE(
        key = PREF_READALOUD_USE_DETECT_LANGUAGE,
    ),
    SETTING_MAX_LINES(key = PREF_MAX_LINES),
    SETTINGS_FILTER_SAVED(key = PREFS_FILTER_SAVED),
    SETTINGS_FILTER_RECENTLY_READ(key = PREFS_FILTER_RECENTLY_READ),
    SETTINGS_FILTER_READ(key = PREFS_FILTER_READ),
    SETTINGS_LIST_SHOW_ONLY_TITLES(key = PREF_LIST_SHOW_ONLY_TITLES),
    SETTING_FONT(key = PREF_FONT),
    SETTING_LIST_SHOW_READING_TIME(key = PREF_LIST_SHOW_READING_TIME),
    SETTING_OPEN_DRAWER_ON_FAB(key = PREF_OPEN_DRAWER_ON_FAB),
    SETTING_SHOW_TITLE_UNREAD_COUNT(key = PREF_SHOW_TITLE_UNREAD_COUNT),
    SETTING_MAX_ITEM_COUNT_PER_FEED(key = PREF_MAX_ITEM_COUNT_PER_FEED),
    SETTING_OPENAI_KEY(key = PREF_OPENAI_KEY),
    SETTING_OPENAI_MODEL_ID(key = PREF_OPENAI_MODEL_ID),
    SETTING_OPENAI_URL(key = PREF_OPENAI_URL),
    SETTING_OPENAI_AZURE_VERSION(key = PREF_OPENAI_AZURE_VERSION),
    SETTING_OPENAI_AZURE_DEPLOYMENT_ID(key = PREF_OPENAI_AZURE_DEPLOYMENT_ID),
    SETTING_OPENAI_REQUEST_TIMEOUT_SECONDS(key = PREF_OPENAI_REQUEST_TIMEOUT_SECONDS),
    SETTING_BLOCKLIST_APPLY_TO_SUMMARIES(key = PREF_BLOCKLIST_APPLY_TO_SUMMARIES),
    SETTING_BLOCKLIST_APPLY_TO_LINKS(key = PREF_BLOCKLIST_APPLY_TO_LINKS),
    SETTING_PREFERRED_TRANSLATION_LANGUAGE(key = PREF_PREFERRED_TRANSLATION_LANGUAGE),
    SETTING_TRANSLATION_API_MODEL_ID(key = PREF_TRANSLATION_API_MODEL_ID),
    SETTING_TRANSLATION_API_URL(key = PREF_TRANSLATION_API_URL),
    SETTING_TRANSLATION_API_AZURE_VERSION(key = PREF_TRANSLATION_API_AZURE_VERSION),
    SETTING_TRANSLATION_API_AZURE_DEPLOYMENT_ID(key = PREF_TRANSLATION_API_AZURE_DEPLOYMENT_ID),
    SETTING_TRANSLATION_API_REQUEST_TIMEOUT_SECONDS(key = PREF_TRANSLATION_API_REQUEST_TIMEOUT_SECONDS),
    SETTING_TRANSLATE_ARTICLE_PREVIEWS_BY_DEFAULT(key = PREF_TRANSLATE_ARTICLE_PREVIEWS_BY_DEFAULT),
    SETTING_TRANSLATE_ARTICLES_BY_DEFAULT(key = PREF_TRANSLATE_ARTICLES_BY_DEFAULT),
    SETTINGS_FORCE_SINGLE_COLUMN(key = PREF_FORCE_SINGLE_COLUMN),
    ;

    companion object {
        fun fromKey(key: String): UserSettings? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}

enum class ThemeOptions(
    @StringRes val stringId: Int,
) {
    DAY(R.string.theme_day),
    NIGHT(R.string.theme_night),
    E_INK(R.string.theme_e_ink),
    SYSTEM(R.string.theme_system),
}

enum class DarkThemePreferences(
    @StringRes val stringId: Int,
) {
    BLACK(R.string.dark_theme_preference_black),
    DARK(R.string.dark_theme_preference_dark),
}

enum class SortingOptions(
    @StringRes val stringId: Int,
) {
    NEWEST_FIRST(R.string.sort_newest_first),
    OLDEST_FIRST(R.string.sort_oldest_first),
}

enum class ItemOpener(
    @StringRes val stringId: Int,
) {
    READER(R.string.open_in_reader),
    CUSTOM_TAB(R.string.open_in_custom_tab),
    DEFAULT_BROWSER(R.string.open_in_default_browser),
}

enum class LinkOpener(
    @StringRes val stringId: Int,
) {
    CUSTOM_TAB(R.string.open_in_custom_tab),
    DEFAULT_BROWSER(R.string.open_in_default_browser),
}

enum class SyncFrequency(
    val minutes: Long,
    @StringRes val stringId: Int,
) {
    MANUAL(-1L, R.string.sync_option_manually),
    EVERY_15_MIN(15L, R.string.sync_option_every_15min),
    EVERY_30_MIN(30L, R.string.sync_option_every_30min),
    EVERY_1_HOURS(60L, R.string.sync_option_every_hour),
    EVERY_3_HOURS(180L, R.string.sync_option_every_3_hours),
    EVERY_6_HOURS(360L, R.string.sync_option_every_6_hours),
    EVERY_12_HOURS(720L, R.string.sync_option_every_12_hours),
    EVERY_DAY(1440L, R.string.sync_option_every_day),
}

enum class FeedItemStyle(
    @StringRes val stringId: Int,
) {
    CARD(R.string.feed_item_style_card),
    COMPACT_CARD(R.string.feed_item_style_compact_card),
    COMPACT(R.string.feed_item_style_compact),
    SUPER_COMPACT(R.string.feed_item_style_super_compact),
}

enum class SwipeAsRead(
    @StringRes val stringId: Int,
) {
    DISABLED(R.string.disabled),
    ONLY_FROM_END(R.string.only_from_end),
    FROM_ANYWHERE(R.string.from_anywhere),
}

fun String.dropEnds(
    starting: Int,
    ending: Int,
): String {
    require(starting >= 0) { "Requested character count $starting is less than zero." }
    require(ending >= 0) { "Requested character count $ending is less than zero." }
    return substring(
        starting.coerceAtMost(length),
        (length - ending).coerceAtLeast(0),
    )
}

fun linkOpenerFromString(value: String): LinkOpener =
    when (value) {
        PREF_VAL_OPEN_WITH_BROWSER -> LinkOpener.DEFAULT_BROWSER
        else -> LinkOpener.CUSTOM_TAB
    }

fun itemOpenerFromString(value: String) =
    when (value) {
        PREF_VAL_OPEN_WITH_BROWSER -> ItemOpener.DEFAULT_BROWSER
        PREF_VAL_OPEN_WITH_WEBVIEW,
        PREF_VAL_OPEN_WITH_CUSTOM_TAB,
        -> ItemOpener.CUSTOM_TAB

        else -> ItemOpener.READER
    }

fun sortingOptionsFromString(value: String): SortingOptions =
    try {
        SortingOptions.valueOf(value.uppercase())
    } catch (_: Exception) {
        SortingOptions.NEWEST_FIRST
    }

fun themeOptionsFromString(value: String) =
    try {
        ThemeOptions.valueOf(value.uppercase())
    } catch (_: Exception) {
        ThemeOptions.SYSTEM
    }

fun darkThemePreferenceFromString(value: String): DarkThemePreferences =
    try {
        DarkThemePreferences.valueOf(value.uppercase())
    } catch (_: Exception) {
        DarkThemePreferences.BLACK
    }

fun swipeAsReadFromString(value: String): SwipeAsRead =
    try {
        SwipeAsRead.valueOf(value.uppercase())
    } catch (_: Exception) {
        SwipeAsRead.ONLY_FROM_END
    }

fun feedItemStyleFromString(value: String) =
    try {
        FeedItemStyle.valueOf(value.uppercase())
    } catch (_: Exception) {
        FeedItemStyle.CARD
    }

fun syncFrequencyFromString(value: String) =
    SyncFrequency.entries
        .firstOrNull {
            it.minutes == value.toLongOrNull()
        }
        ?: SyncFrequency.MANUAL

data class PrefsFeedListFilter(
    override val saved: Boolean,
    override val recentlyRead: Boolean,
    override val read: Boolean,
) : FeedListFilter {
    override val unread: Boolean = true
}

