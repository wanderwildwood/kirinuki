package com.wanderwildwood.kirinuki.ui.addfeed

import org.junit.Test
import kotlin.test.assertEquals

class RulesNoteTest {
    @Test
    fun emptyBoxesSayNothing() {
        assertEquals(RulesNote.NONE, rulesNote("", "  \n "))
    }

    @Test
    fun aGoodRuleInEitherBoxIsSet() {
        assertEquals(RulesNote.SET, rulesNote("Title=sponsored", ""))
        assertEquals(RulesNote.SET, rulesNote("", "Author=Ada"))
    }

    @Test
    fun aLineThatWillBeDroppedIsSaid() {
        assertEquals(RulesNote.LINES_IGNORED, rulesNote("Title=sponsored", "no separator"))
    }
}
