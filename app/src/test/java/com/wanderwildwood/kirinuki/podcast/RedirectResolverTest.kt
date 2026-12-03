package com.wanderwildwood.kirinuki.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RedirectResolverTest {
    private fun chain(vararg pairs: Pair<String, Hop>) = pairs.toMap()

    @Test
    fun followsAChainToTheEnd() {
        val map =
            chain(
                "https://a.example/ep.mp3" to Hop(302, "https://b.example/x"),
                "https://b.example/x" to Hop(301, "/y"),
                "https://b.example/y" to Hop(200, null),
            )
        assertEquals("https://b.example/y", resolveRedirects("https://a.example/ep.mp3") { map.getValue(it.toString()) })
    }

    @Test
    fun noRedirectReturnsTheSame() {
        assertEquals("https://a.example/ep.mp3", resolveRedirects("https://a.example/ep.mp3") { Hop(200, null) })
    }

    @Test
    fun aLoopGivesNull() {
        assertNull(resolveRedirects("https://a.example/") { Hop(302, "https://a.example/") })
    }

    @Test
    fun tooLongGivesNull() {
        var n = 0
        assertNull(resolveRedirects("https://a.example/0") { Hop(302, "https://a.example/${++n}") })
    }

    @Test
    fun missingLocationAndBadStartGiveNull() {
        assertNull(resolveRedirects("https://a.example/") { Hop(302, null) })
        assertNull(resolveRedirects("content://x") { Hop(200, null) })
    }
}
