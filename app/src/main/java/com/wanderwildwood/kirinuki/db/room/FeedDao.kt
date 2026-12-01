package com.wanderwildwood.kirinuki.db.room

import android.database.Cursor
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomWarnings
import androidx.room.Update
import androidx.room.Upsert
import com.wanderwildwood.kirinuki.db.COL_CUSTOM_TITLE
import com.wanderwildwood.kirinuki.db.COL_ID
import com.wanderwildwood.kirinuki.db.COL_TAG
import com.wanderwildwood.kirinuki.db.COL_TITLE
import com.wanderwildwood.kirinuki.model.FeedUnreadCount
import kotlinx.coroutines.flow.Flow
import java.net.URL
import java.time.Instant

@Dao
interface FeedDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeed(feed: Feed): Long

    @Update
    suspend fun updateFeed(feed: Feed): Int

    @Delete
    suspend fun deleteFeed(feed: Feed): Int

    /** Articles saved with Keep outlive their feed: they stay, belonging to no feed. */
    @Query("UPDATE feed_items SET feed_id = NULL WHERE feed_id IN (:ids) AND bookmarked = 1")
    suspend fun detachKeptItems(ids: List<Long>): Int

    @Query(
        """
        UPDATE feed_items SET feed_id = NULL
        WHERE bookmarked = 1 AND feed_id IN (SELECT id FROM feeds WHERE url IS :url)
        """,
    )
    suspend fun detachKeptItemsWithUrl(url: URL): Int

    @Query("DELETE FROM feeds WHERE id IS :feedId")
    suspend fun deleteFeedWithId(feedId: Long): Int

    @Query(
        """
        DELETE FROM feeds WHERE id IN (:ids)
        """,
    )
    suspend fun deleteFeeds(ids: List<Long>): Int

    @Query("SELECT * FROM feeds WHERE id IS :feedId")
    fun loadFeedFlow(feedId: Long): Flow<Feed?>

    @Query("SELECT DISTINCT tag FROM feeds ORDER BY tag COLLATE NOCASE")
    suspend fun loadTags(): List<String>

    @Query("SELECT DISTINCT tag FROM feeds ORDER BY tag COLLATE NOCASE")
    fun loadAllTags(): Flow<List<String>>

    @Query("SELECT * FROM feeds WHERE id IS :feedId and retry_after < :retryAfter")
    suspend fun syncLoadFeed(
        feedId: Long,
        retryAfter: Instant,
    ): Feed?

    @Query("SELECT * FROM feeds WHERE id IS :feedId")
    suspend fun getFeed(feedId: Long): Feed?

    @Query("SELECT * FROM feeds WHERE tag IS :tag ORDER BY title")
    suspend fun getFeedsByTitle(tag: String): List<Feed>

    @Query(
        """
        SELECT
            id,
            COALESCE(NULLIF(custom_title, ''), title) as title,
            notify
        FROM feeds
        ORDER BY COALESCE(NULLIF(custom_title, ''), title) COLLATE NOCASE
        """,
    )
    fun loadFlowOfFeedsForSettings(): Flow<List<FeedForSettings>>

    @Query(
        "select * from feeds",
    )
    fun getAllFeeds(): List<Feed>

    @Query(
        """
       SELECT * FROM feeds
       WHERE id is :feedId
       AND last_sync < :staleTime
       AND retry_after < :retryAfter
    """,
    )
    suspend fun syncLoadFeedIfStale(
        feedId: Long,
        staleTime: Long,
        retryAfter: Instant,
    ): Feed?

    @Query("SELECT * FROM feeds WHERE tag IS :tag AND retry_after < :retryAfter ORDER BY last_sync")
    suspend fun syncLoadFeeds(
        tag: String,
        retryAfter: Instant,
    ): List<Feed>

    @Query("SELECT * FROM feeds WHERE tag IS :tag AND last_sync < :staleTime AND retry_after < :retryAfter ORDER BY last_sync")
    suspend fun syncLoadFeedsIfStale(
        tag: String,
        staleTime: Long,
        retryAfter: Instant,
    ): List<Feed>

    @Query("SELECT * FROM feeds WHERE retry_after < :retryAfter ORDER BY last_sync")
    suspend fun syncLoadFeeds(retryAfter: Instant): List<Feed>

    @Query("SELECT * FROM feeds WHERE last_sync < :staleTime AND retry_after < :retryAfter ORDER BY last_sync")
    suspend fun syncLoadFeedsIfStale(
        staleTime: Long,
        retryAfter: Instant,
    ): List<Feed>

    @Query(
        """
        SELECT $COL_ID as id, $COL_TITLE as title
        FROM feeds
        ORDER BY $COL_TITLE
    """,
    )
    fun loadFeedsForContentProvider(): Cursor

    @Query("SELECT * FROM feeds WHERE url IS :url")
    suspend fun loadFeedWithUrl(url: URL): Feed?

    @Query("SELECT id FROM feeds WHERE notify IS 1")
    suspend fun loadFeedIdsToNotify(): List<Long>

    // Suppressing sort fields
    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        """
            -- wrap in select so we can collate in order
            select * from (
                -- all items
                select $ID_ALL_FEEDS as id, '' as display_title, '' as tag, '' as image_url, coalesce(sum(unread), 0) + (select count(*) from feed_items where feed_id is null and read_time is null and block_time is null) as unread_count, 0 as expanded, 0 as sort_section, 0 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where :includePodcasts or feed_id not in ($PODCAST_FEED_IDS)
                -- starred (kept)
                union
                select $ID_SAVED_ARTICLES as id, '' as display_title, '' as tag, '' as image_url, sum(bookmarked) as unread_count, 0 as expanded, 1 as sort_section, 0 as sort_tag_or_feed
                -- from the items, not the feeds view: a kept article whose feed was removed has no feed row
                from feed_items
                where bookmarked = 1 and block_time is null
                -- podcasts, below the saved articles, and their shows under them when opened
                union
                select $ID_PODCASTS as id, '' as display_title, '' as tag, '' as image_url, sum(unread) as unread_count, '$PODCASTS_EXPANDED_KEY' in (:expandedTags) as expanded, 1 as sort_section, 1 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where feed_id in ($PODCAST_FEED_IDS)
                union
                select feed_id as id, display_title, '' as tag, image_url, sum(unread) as unread_count, 0 as expanded, 1 as sort_section, 2 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where feed_id in ($PODCAST_FEED_IDS) and '$PODCASTS_EXPANDED_KEY' in (:expandedTags)
                group by feed_id
                -- reading: the feeds in no folder, under one row of their own, opened like Podcasts
                union
                select $ID_READING as id, '' as display_title, '' as tag, '' as image_url, sum(unread) as unread_count, '$READING_EXPANDED_KEY' in (:expandedTags) as expanded, 1 as sort_section, 3 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where tag is '' and feed_id not in ($PODCAST_FEED_IDS)
                union
                select feed_id as id, display_title, '' as tag, image_url, sum(unread) as unread_count, 0 as expanded, 1 as sort_section, 4 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where tag is '' and feed_id not in ($PODCAST_FEED_IDS) and '$READING_EXPANDED_KEY' in (:expandedTags)
                group by feed_id
                -- tags
                union
                select $ID_UNSET as id, tag as display_title, tag, '' as image_url, sum(unread) as unread_count, tag in (:expandedTags) as expanded, 2 as sort_section, 0 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where tag is not '' and feed_id not in ($PODCAST_FEED_IDS)
                group by tag
                -- feeds
                union
                select feed_id as id, display_title, tag, image_url, sum(unread) as unread_count, 0 as expanded, 2 as sort_section, 1 as sort_tag_or_feed
                from feeds_with_items_for_nav_drawer
                where tag is not '' and tag in (:expandedTags) and feed_id not in ($PODCAST_FEED_IDS)
                group by feed_id
            )
            -- no podcasts, no Podcasts row: its sum over nothing is null
            where ((id is not $ID_PODCASTS and id is not $ID_READING) or unread_count is not null)
            -- Main page shows setting, the Podcasts row and its shows are section 1, sort 1 and 2
            and (:showPodcasts or not (sort_section = 1 and sort_tag_or_feed in (1, 2)))
            and (:showArticles or (sort_section = 1 and sort_tag_or_feed in (1, 2)))
            -- sort them
            order by sort_section, tag, sort_tag_or_feed, display_title collate nocase
        """,
    )
    fun getPagedNavDrawerItems(
        expandedTags: Set<String>,
        includePodcasts: Boolean,
        showPodcasts: Boolean,
        showArticles: Boolean,
    ): PagingSource<Int, FeedUnreadCount>

    @Query("UPDATE feeds SET notify = :notify WHERE id IS :id")
    suspend fun setNotify(
        id: Long,
        notify: Boolean,
    )

    @Query("UPDATE feeds SET notify = :notify WHERE tag IS :tag")
    suspend fun setNotify(
        tag: String,
        notify: Boolean,
    )

    @Query("UPDATE feeds SET tag = :newTag WHERE tag IS :oldTag")
    suspend fun renameTag(
        oldTag: String,
        newTag: String,
    )

    @Query("UPDATE feeds SET notify = :notify")
    suspend fun setAllNotify(notify: Boolean)

    @Query("SELECT $COL_ID, $COL_TITLE, $COL_CUSTOM_TITLE FROM feeds WHERE id IS :feedId")
    suspend fun getFeedTitle(feedId: Long): FeedTitle?

    @Query("SELECT $COL_ID FROM feeds where url is :url")
    suspend fun getFeedIdForUrl(url: URL): Long?

    @Query("SELECT $COL_ID, $COL_TITLE, $COL_CUSTOM_TITLE FROM feeds WHERE id IS :feedId")
    fun getFeedTitlesWithId(feedId: Long): Flow<List<FeedTitle>>

    @Query(
        """
        SELECT $COL_ID, $COL_TITLE, $COL_CUSTOM_TITLE
        FROM feeds
        WHERE $COL_TAG IS :feedTag
        ORDER BY $COL_TITLE COLLATE NOCASE
        """,
    )
    fun getFeedTitlesWithTag(feedTag: String): Flow<List<FeedTitle>>

    @Query("SELECT $COL_ID, $COL_TITLE, $COL_CUSTOM_TITLE FROM feeds ORDER BY $COL_TITLE COLLATE NOCASE")
    fun getAllFeedTitles(): Flow<List<FeedTitle>>

    /**
     * Feeds with nothing fetched yet: not one item. Whether one is a podcast is only known from its
     * items, so these are shown apart under "Podcasts only" rather than not at all. The saved
     * pages and the folders on the phone (both at a .kirinuki.invalid address) are not fetched.
     */
    @Query(
        """
        SELECT $COL_ID, $COL_TITLE, $COL_CUSTOM_TITLE
        FROM feeds
        WHERE NOT EXISTS (SELECT 1 FROM feed_items WHERE feed_items.feed_id = feeds.id)
        AND url NOT LIKE '%.kirinuki.invalid/%'
        ORDER BY $COL_TITLE COLLATE NOCASE
        """,
    )
    fun getFeedsWithNothingFetched(): Flow<List<FeedTitle>>

    // Not filtering on currently_syncing so the refresh indicator doesn't go up and down due to
    // single threaded sync.
    @Query(
        """
            SELECT MAX(last_sync)
            FROM feeds
        """,
    )
    fun getCurrentlySyncingLatestTimestamp(): Flow<Instant?>

    @Query(
        """
            UPDATE feeds
            SET currently_syncing = :syncing
            WHERE id IS :feedId
        """,
    )
    suspend fun setCurrentlySyncingOn(
        feedId: Long,
        syncing: Boolean,
    )

    @Query(
        """
            UPDATE feeds
            SET currently_syncing = :syncing, last_sync = :lastSync
            WHERE id IS :feedId
        """,
    )
    suspend fun setCurrentlySyncingOn(
        feedId: Long,
        syncing: Boolean,
        lastSync: Instant,
    )

    @Query(
        """
            SELECT *
            FROM feeds
            ORDER BY url
        """,
    )
    suspend fun getFeedsOrderedByUrl(): List<Feed>

    @Query(
        """
            SELECT *
            FROM feeds
            ORDER BY url
        """,
    )
    fun getFlowOfFeedsOrderedByUrl(): Flow<List<Feed>>

    @Query(
        """
            DELETE FROM feeds
            WHERE url is :url
        """,
    )
    suspend fun deleteFeedWithUrl(url: URL): Int

    @Upsert
    suspend fun upsert(feed: Feed): Long

    /**
     * Using HOST because we want to match server, and the possibility of username:password
     * means it's not as simple as SCHEME://HOST to build the prefix.
     */
    @Query(
        """
            UPDATE feeds
            SET retry_after = :retryAfter
            WHERE url LIKE '%' || :host || '%'
            AND retry_after < :retryAfter
        """,
    )
    suspend fun setRetryAfterForFeedsWithBaseUrl(
        host: String,
        retryAfter: Instant,
    )
}
