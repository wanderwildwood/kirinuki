package com.wanderwildwood.kirinuki.podcast

import com.wanderwildwood.kirinuki.model.ContinueEpisode
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StartedEpisodesTest {
    private val prefs =
        mapOf<String, Any?>(
            "position_1" to 60_000L,
            "positionat_1" to 1_000L,
            "duration_1" to 600_000L,
            "position_2" to 30_000L,
            "positionat_2" to 3_000L,
            // Heard to the end: no place, and the flag says so.
            "finished_3" to true,
            "position_4" to 0L,
            "position_5" to 5_000L,
            "finished_5" to true,
            // Saved before the time was written down.
            "position_6" to 9_000L,
            "speed" to 1.5f,
            "last" to 2L,
            "download_2" to 77L,
        )

    @Test
    fun startedMeansAPlaceAndNotFinished() {
        val ids = startedEpisodes(prefs).map { it.itemId }
        assertEquals(listOf(2L, 1L, 6L), ids)
    }

    @Test
    fun newestStoppedFirstAndUndatedLast() {
        val started = startedEpisodes(prefs)
        assertEquals(3_000L, started.first().savedAt)
        assertEquals(0L, started.last().savedAt)
    }

    @Test
    fun theDurationIsReadWhenKnownAndZeroWhenNot() {
        val byId = startedEpisodes(prefs).associateBy { it.itemId }
        assertEquals(600_000L, byId.getValue(1L).durationMs)
        assertEquals(0L, byId.getValue(2L).durationMs)
        assertEquals(60_000L, byId.getValue(1L).positionMs)
    }

    @Test
    fun nothingStoredMeansNothingStarted() {
        assertTrue(startedEpisodes(emptyMap<String, Any?>()).isEmpty())
        assertTrue(startedEpisodes(mapOf("speed" to 2f, "positionat_9" to 5L)).isEmpty())
    }

    @Test
    fun undatedPlacesGoNewestItemFirst() {
        val ids =
            startedEpisodes(mapOf<String, Any?>("position_3" to 1L, "position_8" to 1L, "position_5" to 1L))
                .map { it.itemId }
        assertEquals(listOf(8L, 5L, 3L), ids)
    }

    @Test
    fun anEpisodeThePlayedOrGoneDropsOutAndTheOrderIsKept() {
        val started = startedEpisodes(prefs)
        // 2 was marked played, so the database no longer returns it.
        val rows =
            listOf(
                ContinueEpisode(id = 6L, title = "Second night", feedTitle = "Ada Whitlock Hour"),
                ContinueEpisode(id = 1L, title = "First night", feedTitle = "Ada Whitlock Hour"),
            )
        val items = continueItems(started, rows)
        assertEquals(listOf(1L, 6L), items.map { it.itemId })
        assertEquals("First night", items.first().title)
        assertEquals(60_000L, items.first().positionMs)
        assertEquals(600_000L, items.first().durationMs)
    }

    @Test
    fun clocksReadMinutesAndHours() {
        assertEquals("0:00", clockText(0))
        assertEquals("1:05", clockText(65_000))
        assertEquals("12:30", clockText(750_000))
        assertEquals("1:02:05", clockText(3_725_000))
        assertEquals("0:00", clockText(-5))
    }
}
