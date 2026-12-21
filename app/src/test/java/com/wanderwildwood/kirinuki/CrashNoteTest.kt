package com.wanderwildwood.kirinuki

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class CrashNoteTest {
    private val now = ZonedDateTime.of(2026, 12, 21, 11, 16, 0, 0, ZoneOffset.ofHours(-5))

    @Test
    fun noteNamesVersionThreadAndTheError() {
        val error = IllegalStateException("sync went wrong", RuntimeException("underneath"))
        val note = CrashNote.describe("DefaultDispatcher-worker-3", error, now)

        assertTrue(note.startsWith("Feeds ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"))
        assertTrue(note.contains("2026-12-21T11:16:00-05:00"))
        assertTrue(note.contains("Thread: DefaultDispatcher-worker-3"))
        assertTrue(note.contains("java.lang.IllegalStateException: sync went wrong"))
        assertTrue(note.contains("Caused by: java.lang.RuntimeException: underneath"))
        assertTrue(note.contains("CrashNoteTest.noteNamesVersionThreadAndTheError"))
    }

    @Test
    fun aVeryDeepTraceIsCut() {
        fun deep(n: Int): Nothing = if (n == 0) throw StackOverflowError("deep") else deep(n - 1)
        val error = runCatching { deep(5_000) }.exceptionOrNull()!!
        val note = CrashNote.describe("main", error, now)

        assertTrue(note.length <= 60_000)
    }
}
