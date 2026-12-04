package com.wanderwildwood.kirinuki.ui.article

import org.junit.Test
import kotlin.test.assertEquals

class SeekBarTest {
    @Test
    fun middleOfTheBarIsHalfway() = assertEquals(1_800_000L, seekMsAt(500f, 1000f, 3_600_000L))

    @Test
    fun roundsDownToWholeSeconds() = assertEquals(1_000L, seekMsAt(1f, 1000f, 1_999_000L))

    @Test
    fun pastTheEndsStaysInside() {
        assertEquals(0L, seekMsAt(-40f, 1000f, 3_600_000L))
        assertEquals(3_600_000L, seekMsAt(1400f, 1000f, 3_600_000L))
    }

    @Test
    fun unknownLengthOrNoWidthGivesStart() {
        assertEquals(0L, seekMsAt(500f, 1000f, 0L))
        assertEquals(0L, seekMsAt(500f, 0f, 3_600_000L))
    }
}
