package com.groove.music

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File

/**
 * Remembers why Groove stopped, so the next start can report it (see reportCrash on the page) and avoid it.
 * Kotlin errors are written down as they happen. The rest (a graphics driver that falls over, a screen that
 * froze) leaves nothing behind in the app, so Android is asked about those.
 */
object LastCrash {
    private fun file(c: Context) = File(c.filesDir, "last-crash.txt")
    private fun shelf(c: Context) = c.getSharedPreferences("last_crash", Context.MODE_PRIVATE)

    /** Writes the reason down, then lets Android close the app as it always does. */
    fun watch(c: Context) {
        val app = c.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            keep(app, e.stackTraceToString())
            before?.uncaughtException(t, e)
        }
        if (Build.VERSION.SDK_INT >= 30) runCatching { askAndroid(app) }
        countDrawing(app)
    }

    fun keep(c: Context, why: String) {
        runCatching { file(c).writeText(withPhone(why).take(4000)) }
    }

    /** Some faults only show on some phones, so a report says which one: right after what happened. */
    fun withPhone(why: String): String = why.substringBefore('\n') + "\n${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n" + why.substringAfter('\n', "")

    /** What happened, once. */
    fun take(c: Context): String? = runCatching { file(c).takeIf { it.exists() }?.let { f -> f.readText().also { f.delete() } } }.getOrNull()

    // ------------------------------------------------------------------ what Android saw
    @RequiresApi(30)
    private fun askAndroid(c: Context) {
        val seen = shelf(c).getLong("seen", 0L)
        val ends = c.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(c.packageName, 0, 8).orEmpty()
            .filter { it.processName == c.packageName && it.timestamp > seen }
        val newest = ends.maxOfOrNull { it.timestamp } ?: return
        shelf(c).edit().putLong("seen", newest).apply()
        if (seen == 0L) return // the first look: whatever happened before this version is old news
        val last = ends.maxBy { it.timestamp }
        // Swiped away, updated, or closed for memory: that the first pictures weren't finished means nothing then.
        if (last.reason != ApplicationExitInfo.REASON_CRASH_NATIVE && last.reason != ApplicationExitInfo.REASON_ANR) shelf(c).edit().remove("drawing").apply()
        val why = when (last.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash: ${last.description.orEmpty()}\n${native(last)}"
            ApplicationExitInfo.REASON_ANR -> "Froze: ${last.description.orEmpty()}\n${frozen(last)}"
            // In front of someone, and gone: they saw that as a crash too.
            ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE ->
                if (last.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) "Closed by Android (${last.reason}): ${last.description.orEmpty()}, ${last.pss / 1024} MB" else null
            else -> null
        } ?: return
        if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && Regex("GLES|libGL|mali|adreno|vulkan|powervr|IMGegl|RenderThread|gpu", RegexOption.IGNORE_CASE).containsMatchIn(why)) {
            shelf(c).edit().putInt("graphics", shelf(c).getInt("graphics", 0) + 1).apply()
        }
        if (!file(c).exists()) keep(c, why)
    }

    /** The readable parts of a native crash record: which signal, which libraries. */
    @RequiresApi(30)
    private fun native(e: ApplicationExitInfo): String = runCatching {
        val raw = e.traceInputStream?.use { it.readBytes() } ?: return ""
        Regex("[\\x20-\\x7e]{5,160}").findAll(String(raw, Charsets.ISO_8859_1)).map { it.value.trim() }
            .filter { ".so" in it || it.startsWith("SIG") || "abort" in it.lowercase() || it == "RenderThread" }.distinct().take(40).joinToString("\n")
    }.getOrDefault("")

    /** What the screen's own thread was doing when it froze. */
    @RequiresApi(30)
    private fun frozen(e: ApplicationExitInfo): String = runCatching {
        val text = e.traceInputStream?.use { it.readBytes().decodeToString() } ?: return ""
        text.substring(text.indexOf("\"main\"").coerceAtLeast(0)).lineSequence().filter { it.trimStart().startsWith("at ") || it.startsWith("\"main\"") }.take(45).joinToString("\n")
    }.getOrDefault("")

    // ------------------------------------------------------------------ phones whose graphics can't take the water
    /** The page is about to draw water, or has been drawing it for a while without trouble. */
    fun drawing(c: Context, safe: Boolean) {
        shelf(c).edit().apply { if (safe) remove("drawing").remove("unfinished") else putBoolean("drawing", true) }.apply()
    }

    /** The last start ended in the middle of the first pictures. Once is chance; twice in a row isn't. */
    private fun countDrawing(c: Context) {
        val s = shelf(c)
        if (!s.getBoolean("drawing", false)) return
        s.edit().remove("drawing").putInt("unfinished", s.getInt("unfinished", 0) + 1).apply()
    }

    /** This phone has shown it can't draw the water without falling over: it gets the plain picture instead. */
    fun plainPictures(c: Context): Boolean = shelf(c).run { getInt("graphics", 0) >= 2 || getInt("unfinished", 0) >= 2 || getBoolean("plain", false) }

    /** You asked for the water back, or to go without. */
    fun setPlain(c: Context, on: Boolean) = shelf(c).edit().putBoolean("plain", on).putInt("graphics", 0).remove("unfinished").remove("drawing").apply()
}
