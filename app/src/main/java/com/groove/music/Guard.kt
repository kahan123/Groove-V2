package com.groove.music

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps Groove open when something behind the scenes goes wrong. An answer that can't be read or a play that
 * can't be counted isn't worth closing the app for: it's written down, reported once, and the music plays on.
 */
object Guard {
    private val said: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val _notes = MutableSharedFlow<String>(replay = 8, extraBufferCapacity = 8)

    /** What went wrong since the app opened, for the page to report (see phone/native.ts). */
    val notes: SharedFlow<String> = _notes

    /** For every scope that outlives one tap. */
    val handler = CoroutineExceptionHandler { _, e -> note(e) }

    fun note(e: Throwable) {
        if (e is CancellationException) return
        Log.w("Groove", "Carried on after an error", e)
        // No connection is ordinary life, not a fault.
        if (e is java.io.IOException && e !is java.io.FileNotFoundException) return
        if (said.size < 20 && said.add("${e.javaClass.name}: ${e.message?.take(80)}")) _notes.tryEmit(LastCrash.withPhone(e.stackTraceToString()).take(4000))
    }

    /** Runs something that may fail without anyone being the worse for it. */
    inline fun <T> quietly(work: () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        note(e)
        null
    }
}
