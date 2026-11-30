package com.wanderwildwood.kirinuki.ui.feeds

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueArrivedTest {
    @Test
    fun continueArrivingAboveTheTopOfTheListBringsTheListBackToItsTop() {
        assertTrue(continueArrivedAtTop(had = false, has = true, atTop = true))
    }

    @Test
    fun aReaderWhoHasPagedOnKeepsTheirPlace() {
        assertFalse(continueArrivedAtTop(had = false, has = true, atTop = false))
    }

    @Test
    fun continueAlreadyThereOrGoingAwayMovesNothing() {
        assertFalse(continueArrivedAtTop(had = true, has = true, atTop = true))
        assertFalse(continueArrivedAtTop(had = true, has = false, atTop = true))
        assertFalse(continueArrivedAtTop(had = false, has = false, atTop = true))
    }
}
