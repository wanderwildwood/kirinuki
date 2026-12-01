package com.wanderwildwood.kirinuki.model.opml

import android.util.Log
import com.wanderwildwood.kirinuki.archmodel.SettingsStore
import com.wanderwildwood.kirinuki.archmodel.UserSettings
import com.wanderwildwood.kirinuki.archmodel.darkThemePreferenceFromString
import com.wanderwildwood.kirinuki.archmodel.feedItemStyleFromString
import com.wanderwildwood.kirinuki.archmodel.itemOpenerFromString
import com.wanderwildwood.kirinuki.archmodel.linkOpenerFromString
import com.wanderwildwood.kirinuki.archmodel.mainPageShowsFromString
import com.wanderwildwood.kirinuki.archmodel.sortingOptionsFromString
import com.wanderwildwood.kirinuki.archmodel.swipeAsReadFromString
import com.wanderwildwood.kirinuki.archmodel.syncFrequencyFromString
import com.wanderwildwood.kirinuki.archmodel.themeOptionsFromString
import com.wanderwildwood.kirinuki.db.room.Feed
import com.wanderwildwood.kirinuki.db.room.FeedDao
import com.wanderwildwood.kirinuki.model.DownloadedArticles
import com.wanderwildwood.kirinuki.model.OPMLParserHandler
import com.wanderwildwood.kirinuki.util.FilePathProvider
import kotlinx.coroutines.flow.first
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import com.wanderwildwood.kirinuki.net.sameFeedAddresses
import java.net.MalformedURLException
import java.net.URL

open class OPMLImporter(
    override val di: DI,
) : OPMLParserHandler,
    DIAware {
    private val feedDao: FeedDao by instance()
    private val settingsStore: SettingsStore by instance()
    private val filePathProvider: FilePathProvider by instance()

    override suspend fun saveFeed(feed: Feed) {
        // http or https, a slash at the end or not: the same feed, not a second one.
        val existing = feedDao.loadFeedWithSameAddress(feed.url)
        // Don't want to remove existing feed on OPML imports
        if (existing != null) {
            // It keeps the address it was followed at, and when it was last fetched: an import
            // that only repeats a feed is not a reason to fetch it again.
            feedDao.updateFeed(feed.copy(id = existing.id, url = existing.url, lastSync = existing.lastSync))
        } else {
            feedDao.insertFeed(feed)
        }
    }

    override suspend fun saveSetting(
        key: String,
        value: String,
    ) {
        when (UserSettings.fromKey(key)) {
            null -> Log.w(LOG_TAG, "Unrecognized setting during import: $key")
            UserSettings.SETTING_ADDED_FEEDER_NEWS -> settingsStore.setAddedFeederNews(value.toBoolean())
            UserSettings.SETTING_THEME ->
                settingsStore.setCurrentTheme(
                    themeOptionsFromString(value),
                )
            UserSettings.SETTING_DARK_THEME ->
                settingsStore.setDarkThemePreference(
                    darkThemePreferenceFromString(value),
                )
            UserSettings.SETTING_DYNAMIC_THEME -> settingsStore.setUseDynamicTheme(value.toBoolean())
            UserSettings.SETTING_SORT ->
                settingsStore.setCurrentSorting(
                    sortingOptionsFromString(value),
                )
            UserSettings.SETTING_SHOW_FAB -> settingsStore.setShowFab(value.toBoolean())
            UserSettings.SETTING_FEED_ITEM_STYLE ->
                settingsStore.setFeedItemStyle(
                    feedItemStyleFromString(value),
                )
            UserSettings.SETTING_SWIPE_AS_READ ->
                settingsStore.setSwipeAsRead(
                    swipeAsReadFromString(value),
                )
            UserSettings.SETTING_SYNC_ONLY_CHARGING -> settingsStore.setSyncOnlyWhenCharging(value.toBoolean())
            UserSettings.SETTING_SYNC_ONLY_WIFI -> settingsStore.setSyncOnlyOnWifi(value.toBoolean())
            UserSettings.SETTING_EPISODES_ONLY_WIFI -> settingsStore.setEpisodesOnlyOnWifi(value.toBoolean())
            UserSettings.SETTING_PODCASTS_IN_ALL_FEEDS -> settingsStore.setPodcastsInAllFeeds(value.toBoolean())
            UserSettings.SETTING_MAIN_PAGE_SHOWS -> settingsStore.setMainPageShows(mainPageShowsFromString(value))
            UserSettings.SETTING_PODCASTS_UNPLAYED_ONLY -> settingsStore.setPodcastsUnplayedOnly(value.toBoolean())
            UserSettings.SETTING_SYNC_FREQ ->
                settingsStore.setSyncFrequency(
                    syncFrequencyFromString(value),
                )
            UserSettings.SETTING_SYNC_ON_RESUME -> settingsStore.setSyncOnResume(value.toBoolean())
            UserSettings.SETTING_IMG_ONLY_WIFI -> settingsStore.setLoadImageOnlyOnWifi(value.toBoolean())
            UserSettings.SETTING_IMG_SHOW_THUMBNAILS -> settingsStore.setShowThumbnails(value.toBoolean())
            UserSettings.SETTING_DEFAULT_OPEN_ITEM_WITH ->
                settingsStore.setItemOpener(
                    itemOpenerFromString(value),
                )
            UserSettings.SETTING_OPEN_LINKS_WITH ->
                settingsStore.setLinkOpener(
                    linkOpenerFromString(value),
                )
            UserSettings.SETTING_TEXT_SCALE -> settingsStore.setTextScale(value.toFloatOrNull() ?: 1.0f)
            UserSettings.SETTING_OPEN_TITLE_IN_BROWSER -> settingsStore.setOpenTitleInBrowser(value.toBoolean())
            UserSettings.SETTING_REMOVE_DOWNLOADED_AFTER_DAYS ->
                value.toIntOrNull()?.takeIf { it in DownloadedArticles.REMOVE_AFTER_DAYS }?.let {
                    settingsStore.setRemoveDownloadedAfterDays(it)
                }
            UserSettings.SETTING_READALOUD_USE_DETECT_LANGUAGE -> settingsStore.setUseDetectLanguage(value.toBoolean())
            UserSettings.SETTING_MAX_LINES -> settingsStore.setMaxLines((value.toIntOrNull() ?: 1).coerceAtLeast(1))
            UserSettings.SETTINGS_FILTER_SAVED -> settingsStore.setFeedListFilterSaved(value.toBoolean())
            UserSettings.SETTINGS_FILTER_RECENTLY_READ -> settingsStore.setFeedListFilterRecentlyRead(value.toBoolean())
            UserSettings.SETTINGS_FILTER_READ -> settingsStore.setFeedListFilterRead(value.toBoolean())
            UserSettings.SETTINGS_LIST_SHOW_ONLY_TITLES -> settingsStore.setShowOnlyTitles(value.toBoolean())
            UserSettings.SETTING_OPEN_ADJACENT -> settingsStore.setOpenAdjacent(value.toBoolean())
            UserSettings.SETTING_USE_IN_APP_AUDIO_PLAYER -> settingsStore.setUseInAppAudioPlayer(value.toBoolean())
            UserSettings.SETTING_PAGING_MODE -> settingsStore.setIsPagingMode(value.toBoolean())
            UserSettings.SETTING_ANIMATED_PAGING -> settingsStore.setIsAnimatedPaging(value.toBoolean())
            // The app ships no fonts and cannot add them, so an exported font choice
            // from Feeder is read and ignored rather than refused.
            UserSettings.SETTING_FONT -> Unit
            UserSettings.SETTING_LIST_SHOW_READING_TIME -> settingsStore.setShowReadingTime(value.toBoolean())
            UserSettings.SETTING_OPEN_DRAWER_ON_FAB -> settingsStore.setOpenDrawerOnFab(value.toBoolean())
            UserSettings.SETTING_SHOW_TITLE_UNREAD_COUNT -> settingsStore.setShowTitleUnreadCount(value.toBoolean())
            UserSettings.SETTINGS_FORCE_SINGLE_COLUMN -> settingsStore.setForceSingleColumn(value.toBoolean())
            UserSettings.SETTING_MAX_ITEM_COUNT_PER_FEED -> settingsStore.setMaxCountPerFeed(value.toIntOrNull() ?: 100)
            UserSettings.SETTING_TRANSLATE_ARTICLE_PREVIEWS_BY_DEFAULT -> settingsStore.setTranslateArticlePreviewsByDefault(value.toBoolean())
            UserSettings.SETTING_TRANSLATE_ARTICLES_BY_DEFAULT -> settingsStore.setTranslateArticlesByDefault(value.toBoolean())

            // Feeder's AI and translation-service settings (keys, addresses): this app has no
            // such service, so they are read and dropped rather than stored.
            UserSettings.SETTING_OPENAI_KEY,
            UserSettings.SETTING_OPENAI_MODEL_ID,
            UserSettings.SETTING_OPENAI_URL,
            UserSettings.SETTING_OPENAI_AZURE_VERSION,
            UserSettings.SETTING_OPENAI_AZURE_DEPLOYMENT_ID,
            UserSettings.SETTING_OPENAI_REQUEST_TIMEOUT_SECONDS,
            UserSettings.SETTING_TRANSLATION_API_MODEL_ID,
            UserSettings.SETTING_TRANSLATION_API_URL,
            UserSettings.SETTING_TRANSLATION_API_AZURE_VERSION,
            UserSettings.SETTING_TRANSLATION_API_AZURE_DEPLOYMENT_ID,
            UserSettings.SETTING_TRANSLATION_API_REQUEST_TIMEOUT_SECONDS,
            -> Unit

            UserSettings.SETTING_PREFERRED_TRANSLATION_LANGUAGE ->
                settingsStore.setPreferredTranslationLanguage(value)

            UserSettings.SETTING_BLOCKLIST_APPLY_TO_SUMMARIES -> settingsStore.setApplyBlocklistToSummaries(value.toBoolean())
            UserSettings.SETTING_BLOCKLIST_APPLY_TO_LINKS -> settingsStore.setApplyBlocklistToLinks(value.toBoolean())
        }
    }

    override suspend fun saveBlocklistPatterns(patterns: Iterable<String>) {
        val existingPatterns = settingsStore.blockListPreference.first()

        patterns
            .asSequence()
            .filterNot { it.isBlank() }
            .filterNot { it in existingPatterns }
            .distinct()
            .forEach {
                settingsStore.addBlocklistPattern(it)
            }
    }
}

/** The feed followed at [url] or at the same address written another way ([sameFeedAddresses]), if any. */
suspend fun FeedDao.loadFeedWithSameAddress(url: URL): Feed? {
    loadFeedWithUrl(url)?.let { return it }
    for (other in sameFeedAddresses(url.toString()).drop(1)) {
        val otherUrl =
            try {
                URL(other)
            } catch (e: MalformedURLException) {
                continue
            }
        loadFeedWithUrl(otherUrl)?.let { return it }
    }
    return null
}

private const val LOG_TAG = "KIRINUKI_OMPLIMPORT"
