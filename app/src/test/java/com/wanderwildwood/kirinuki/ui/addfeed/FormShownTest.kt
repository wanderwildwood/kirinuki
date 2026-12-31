package com.wanderwildwood.kirinuki.ui.addfeed

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormShownTest {
    @Test
    fun theFormWaitsForAnAddress() {
        assertFalse(formShown(editing = false, url = ""))
        assertFalse(formShown(editing = false, url = "  "))
        assertTrue(formShown(editing = false, url = "example.com"))
    }

    @Test
    fun aFeedBeingEditedAlwaysHasIt() {
        assertTrue(formShown(editing = true, url = ""))
    }
}
