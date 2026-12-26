package com.groove.music.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.groove.music.BuildConfig
import com.groove.music.domain.repository.StreamResolver
import java.io.IOException

/**
 * Why a song didn't load, in a few words for Groove's own records ("Source error" helped nobody). Never an
 * address: the ones YouTube hands out say where you are.
 */
fun whyNot(code: String, said: String?): String {
    val words = said.orEmpty()
        .replace(Regex("https?://\\S+"), "a link")
        .replace(Regex("[\\w-]+(?:\\.[\\w-]+)*\\.(?:googlevideo|youtube|google)\\.com"), "YouTube")
        .replace(Regex("(?:\\d{1,3}\\.){3}\\d{1,3}|(?:[0-9a-fA-F]{0,4}:){3,}[0-9a-fA-F:.%\\w]*"), "an address")
        .trim()
    return (code.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ') + if (words.isEmpty()) "" else ": $words").take(180)
}

/**
 * Turns "groove://track/id" into the song's real address when its sound is needed, and copes with the two
 * ways YouTube refuses one, so the player never notices:
 *  - an address that doesn't work at all: a new one is asked for right here;
 *  - an address that won't start in the middle, because it hasn't sent the beginning yet: the song is read
 *    from its start and what's already here is skipped. A short beginning is asked for without an end,
 *    since that is what lets the same address jump around afterwards. A long one keeps its end: those
 *    come at full speed, while open-ended ones arrive about as fast as you listen.
 */
@OptIn(UnstableApi::class)
class SongSource(private val from: DataSource, private val resolver: StreamResolver) : DataSource {
    /** How much was asked for, when that is less than the whole song. */
    private var left = C.LENGTH_UNSET.toLong()

    override fun open(spec: DataSpec): Long {
        left = spec.length
        val id = spec.uri.takeIf { it.scheme == "groove" }?.lastPathSegment
        if (id == null) {
            if (spec.uri.scheme == "groove") throw IOException("Missing track id in URI: ${spec.uri}")
            return from.open(spec)
        }
        val start = SystemClock.elapsedRealtime()
        var turn = 0
        var fromStart = spec.position == 0L && spec.length <= SHORT // LENGTH_UNSET is -1: also open-ended
        while (true) {
            val at = resolver.resolveStreamBlocking(id, forceRefresh = turn > 0) ?: throw IOException(resolver.resting() ?: "No address for this song. ${resolver.whyNot(id).orEmpty()}")
            val found = SystemClock.elapsedRealtime() - start
            try {
                val real = spec.buildUpon().setUri(Uri.parse(at.url)).setKey("track_$id")
                if (fromStart) real.setPosition(0L).setLength(C.LENGTH_UNSET.toLong())
                val got = from.open(real.build())
                if (fromStart) skip(spec.position)
                say(id, spec.position, turn, if (fromStart && spec.position > 0) "ok from the start" else "ok", found, start, at.url)
                return when {
                    !fromStart -> got
                    spec.length != C.LENGTH_UNSET.toLong() -> spec.length
                    got != C.LENGTH_UNSET.toLong() -> got - spec.position
                    else -> got
                }
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                say(id, spec.position, turn, "refused ${e.responseCode}", found, start, at.url)
                runCatching { from.close() }
                if (e.responseCode !in REFUSED || ++turn >= TURNS) throw e
                fromStart = true
            }
        }
    }

    private fun skip(bytes: Long) {
        val bin = ByteArray(64 * 1024)
        var left = bytes
        while (left > 0) {
            val n = from.read(bin, 0, minOf(left, bin.size.toLong()).toInt())
            if (n == C.RESULT_END_OF_INPUT) throw IOException("The song ended early")
            left -= n
        }
    }

    private fun say(id: String, first: Long, turn: Int, what: String, found: Long, start: Long, url: String) {
        if (!BuildConfig.DEBUG) return
        val u = Uri.parse(url)
        Log.d("SongSource", "$id from $first turn $turn $what, address after $found ms, answer after ${SystemClock.elapsedRealtime() - start} ms, client ${u.getQueryParameter("c")}, itag ${u.getQueryParameter("itag")}, host ${u.host}")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (left == C.LENGTH_UNSET.toLong()) return from.read(buffer, offset, length)
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val n = from.read(buffer, offset, minOf(left, length.toLong()).toInt())
        if (n > 0) left -= n
        return n
    }
    override fun getUri(): Uri? = from.uri
    override fun getResponseHeaders(): Map<String, List<String>> = from.responseHeaders
    override fun addTransferListener(l: TransferListener) = from.addTransferListener(l)
    override fun close() = from.close()

    private companion object {
        val REFUSED = setOf(403, 404, 410)
        const val TURNS = 5
        const val SHORT = 512_000L
    }
}
