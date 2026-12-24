package com.groove.music

import android.content.Context
import java.io.File

/** Remembers why Groove stopped, so the next start can report it (see reportCrash on the page). */
object LastCrash {
    private fun file(c: Context) = File(c.filesDir, "last-crash.txt")

    /** Writes the reason down, then lets Android close the app as it always does. */
    fun watch(c: Context) {
        val app = c.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            keep(app, e.stackTraceToString())
            before?.uncaughtException(t, e)
        }
    }

    fun keep(c: Context, why: String) {
        runCatching { file(c).writeText(why.take(4000)) }
    }

    /** What happened, once. */
    fun take(c: Context): String? = runCatching { file(c).takeIf { it.exists() }?.let { f -> f.readText().also { f.delete() } } }.getOrNull()
}
