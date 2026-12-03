package com.wanderwildwood.kirinuki.podcast

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeStorageTest {
    @Test
    fun theDeclaredLengthIsWhatIsNeededWhenThereIsOne() {
        assertEquals(5L, spaceNeeded(5L))
    }

    @Test
    fun anUnknownLengthNeedsTheMinimum() {
        assertEquals(UNKNOWN_EPISODE_BYTES, spaceNeeded(null))
        assertEquals(UNKNOWN_EPISODE_BYTES, spaceNeeded(0L))
        assertEquals(UNKNOWN_EPISODE_BYTES, spaceNeeded(-1L))
    }

    @Test
    fun roomIsChecked() {
        assertTrue(hasRoomFor(UNKNOWN_EPISODE_BYTES, null))
        assertFalse(hasRoomFor(UNKNOWN_EPISODE_BYTES - 1, null))
        assertTrue(hasRoomFor(1_000L, 1_000L))
        assertFalse(hasRoomFor(999L, 1_000L))
    }

    @Test
    fun theCardIsTheSecondVolumeThatIsUsable() {
        val phone = File("/phone")
        val card = File("/card")
        assertEquals(card, cardFolder(listOf(phone, card)) { it == card })
        assertNull(cardFolder(listOf(phone, null)) { true })
        assertNull(cardFolder(listOf(phone)) { true })
        assertNull(cardFolder(listOf(phone, card)) { false })
        // The phone's own volume is never taken for the card.
        assertNull(cardFolder(listOf(phone, null)) { it == phone })
    }

    @Test
    fun placeDefaultsToThePhone() {
        assertEquals(EpisodePlace.PHONE, episodePlaceFromString(null))
        assertEquals(EpisodePlace.PHONE, episodePlaceFromString("nonsense"))
        assertEquals(EpisodePlace.CARD, episodePlaceFromString("card"))
    }

    @Test
    fun nextToPlaySkipsPlayedAndStopsAtTheEnd() {
        val shown = listOf(5L, 4L, 3L, 2L, 1L)
        assertEquals(4L, nextToPlayId(shown, 5L) { false })
        assertEquals(2L, nextToPlayId(shown, 5L) { it == 4L || it == 3L })
        assertNull(nextToPlayId(shown, 1L) { false })
        assertNull(nextToPlayId(shown, 3L) { it == 2L || it == 1L })
        // Played ones above the current one do not matter; only what follows it.
        assertEquals(2L, nextToPlayId(shown, 3L) { it == 5L })
        assertNull(nextToPlayId(shown, 99L) { false })
    }

    @Test
    fun nextToPlayFollowsAReversedList() {
        assertEquals(2L, nextToPlayId(listOf(1L, 2L, 3L), 1L) { false })
    }
}
