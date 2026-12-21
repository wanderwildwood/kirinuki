package com.wanderwildwood.kirinuki

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * When Feeds stops, the error is kept in one small file on the phone, and Settings offers to share it.
 * Nothing leaves the phone unless the person sends it themselves. Only the newest crash is kept.
 */
object CrashNote {
    private const val FILE_NAME = "last-crash.txt"
    private const val MAX_CHARS = 60_000

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    /** Keeps the next uncaught error before handing it to the handler that was there, which stops the app as before. */
    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file(appContext).writeText(describe(thread.name, error, ZonedDateTime.now()))
            } catch (_: Throwable) {
                // Keeping the note must never stand in the way of the crash itself.
            }
            previous?.uncaughtException(thread, error)
        }
    }

    internal fun describe(
        threadName: String,
        error: Throwable,
        now: ZonedDateTime,
    ): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        return buildString {
            appendLine("Feeds ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            appendLine("Thread: $threadName")
            appendLine()
            append(trace)
        }.take(MAX_CHARS)
    }

    fun exists(context: Context): Boolean = file(context).isFile

    fun shareIntent(context: Context): Intent? {
        val text = runCatching { file(context).readText() }.getOrNull() ?: return null
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Feeds crash")
                putExtra(Intent.EXTRA_TEXT, text)
            }
        return Intent.createChooser(send, null)
    }

    fun forget(context: Context) {
        file(context).delete()
    }
}
