package com.groove.music.player

import com.groove.music.Guard
import com.groove.music.data.remote.cloud.CloudHttpException
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.JamRoomState
import com.groove.music.domain.model.PlayerState
import com.groove.music.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs

/**
 * Keeps a Jam going from the app itself, so it carries on with the screen off (the screens sleep then).
 * The rules are in backend/api/jam.js; the Windows app does the same in engine/useEngine.ts.
 *
 * The room's queue is everyone's. The host tells the room what plays and what changed in the queue;
 * guests follow the server's clock: far off they jump, a little off they play a touch faster or slower.
 */
class JamKeeper(
    private val scope: CoroutineScope,
    private val cloud: CloudSyncRepository,
    private val states: Flow<PlayerState>,
    private val deck: Deck,
) {
    /** What it needs from the player. */
    interface Deck {
        val now: PlayerState
        val position: Long
        /** Play is pressed (it may still be loading). */
        val wantsToPlay: Boolean
        val ready: Boolean
        val speed: Float
        suspend fun start(songs: List<Track>, index: Int, positionMs: Long, play: Boolean, from: String)
        /** The same song plays on; everything around it changes. */
        fun reorder(songs: List<Track>, index: Int)
        fun setPlaying(on: Boolean)
        fun jump(ms: Long)
        /** Runs at the room's speed, a hair faster or slower while catching up. */
        fun follow(rate: Float, pitch: Float)
        fun letGo()
        fun say(line: String)
        fun tell(notice: String)
    }

    /** How far this phone's clock is from the server's: the quickest answer of the last dozen says it best. */
    private class ServerClock {
        private val samples = ArrayDeque<Pair<Long, Long>>()
        fun heard(sentAt: Long, gotAt: Long, serverNow: Long) {
            if (serverNow <= 0L) return
            val trip = (gotAt - sentAt).coerceAtLeast(0L)
            samples.addLast(trip to serverNow + trip / 2 - gotAt)
            if (samples.size > 12) samples.removeFirst()
        }
        fun now(): Long = System.currentTimeMillis() + (samples.minByOrNull { it.first }?.second ?: 0L)
    }

    private val clock = ServerClock()
    private var job: Job? = null
    private var mark = ""
    private var known: List<String> = emptyList()
    private val heard = HashSet<String>()
    /** A guest paused on their own phone (or a call came in): the room plays on without them. */
    private var held = false
    private var weArePlaying = false
    private var starting: String? = null
    private var rateNow = 1f
    private var rateAt = 0L
    private var aheadSince = 0L

    private data class Said(val id: String, val playing: Boolean, val pos: Long, val at: Long, val rate: Float)
    private var said = Said("", false, 0L, 0L, 1f)

    val room: JamRoomState? get() = cloud.jamRoom.value
    val isGuest: Boolean get() = room?.isHost == false

    // ------------------------------------------------------------------ what someone does
    suspend fun open(isPublic: Boolean, title: String?): Result<JamRoomState> = runCatching {
        val s = deck.now
        if (s.currentTrack?.isLocal == true) error("Songs from files on this phone can’t play in a Jam. Start another song first.")
        val songs = s.queue.drop(s.currentIndex.coerceAtLeast(0)).filter { it.sourceType == AudioSourceType.STREAM }.take(MAX)
        val body = buildJsonObject {
            put("queue", JsonArray(songs.map(::slim)))
            s.currentTrack?.let { put("currentId", JsonPrimitive(it.id)) }
            put("currentIndex", JsonPrimitive(0))
            put("positionMs", JsonPrimitive(deck.position))
            put("isPlaying", JsonPrimitive(s.isPlaying))
            put("isPublic", JsonPrimitive(isPublic))
            title?.takeIf { it.isNotBlank() }?.let { put("title", JsonPrimitive(it)) }
        }
        reset()
        begin(ask("POST", body = body))
    }

    suspend fun join(codeOrLink: String): Result<JamRoomState> = runCatching {
        val code = Regex("[?&]jam=([A-Za-z0-9]{4,12})").find(codeOrLink)?.groupValues?.get(1) ?: codeOrLink.trim().substringAfterLast('/')
        val got = ask("PUT", body = action(code.uppercase(), "join"))
        leaveQuietly(code.uppercase())
        reset()
        begin(got)
    }

    fun leave() {
        val code = room?.roomCode ?: return
        scope.launch { runCatching { ask("PUT", body = action(code, "leave")) } }
        over(null)
    }

    suspend fun act(name: String, extra: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()): Result<JamRoomState> {
        val code = room?.roomCode ?: return Result.failure(IllegalStateException("You’re not in a room."))
        return runCatching { enter(ask("PUT", body = JsonObject(action(code, name) + extra))) }.onFailure { if (isGone(it)) over(it.message) }
    }

    suspend fun add(track: Track): Result<JamRoomState> = act("add_track", mapOf("track" to slim(track)))

    /** The screens did something in the room themselves; this is the answer they got. */
    fun absorb(answer: JsonObject) {
        if (room != null && answer["roomCode"] != null) Guard.quietly { enter(answer) }
    }

    /** The AI DJ's line goes to everyone in the room. */
    fun share(line: String) {
        if (room?.isHost == true) scope.launch { act("say", mapOf("text" to JsonPrimitive(line))) }
    }

    fun forget() {
        if (room != null) over(null)
    }

    // ------------------------------------------------------------------ keeping it going
    private fun begin(got: JsonObject): JamRoomState {
        val first = enter(got)
        job?.cancel()
        job = scope.launch {
            launch {
                while (isActive) {
                    delay(2_000L)
                    val r = room ?: break
                    try {
                        val got = ask("GET", mapOf("code" to r.roomCode, "qrev" to r.queueRev.toString()))
                        if (room?.roomCode == r.roomCode) enter(got)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // One answer that can't be used doesn't end the music; the next one comes in two seconds.
                        if (isGone(e)) over(e.message) else if (e !is CloudHttpException) Guard.note(e)
                    }
                }
            }
            launch {
                while (isActive) {
                    delay(300L)
                    val r = room ?: break
                    Guard.quietly { if (r.isHost) tellWhere(r) else follow(r) }
                }
            }
            launch {
                states.map { it.queue }.distinctUntilChanged { a, b -> markOf(shared(a)) == markOf(shared(b)) }.collectLatest { q ->
                    val r = room
                    if (r?.isHost != true || q.isEmpty() || markOf(shared(q)) == mark) return@collectLatest
                    delay(250L)
                    tellQueue()
                }
            }
        }
        return first
    }

    private fun enter(got: JsonObject): JamRoomState {
        val before = room
        val next = cloud.jamRoomFrom(got, before)
        for (p in (got["pulses"] as? JsonArray).orEmpty()) {
            val o = p as? JsonObject ?: continue
            if (!heard.add(o.text("id") ?: continue) || before == null) continue
            val line = o.text("text")
            if ((o["dj"] as? JsonPrimitive)?.booleanOrNull == true && line != null && !next.isHost && clock.now() - (o.long("at") ?: 0L) < 12_000L) deck.say(line)
        }
        cloud.setJamRoom(next)
        // The room changed hands: the new host plays at their own speed again.
        if (before != null && !before.isHost && next.isHost) {
            deck.letGo()
            held = false
        }
        val m = markOf(next.queue)
        if (m == mark) return next
        mark = m
        known = next.queue.mapNotNull { it.jamKey }
        // Someone else changed the queue: take it over, keeping the song that's playing where it is.
        val s = deck.now
        val playing = s.currentTrack
        val at = if (playing == null) -1 else next.queue.indexOfFirst { if (playing.jamKey != null) it.jamKey == playing.jamKey else it.id == playing.id || it.id == playing.albumAudioOf }
        if (at >= 0) deck.reorder(next.queue.mapIndexed { i, t -> if (i == at) playing!!.copy(jamKey = t.jamKey) else t }, at)
        else if (next.isHost && playing != null) deck.reorder(s.queue.take(s.currentIndex + 1) + next.queue.drop(next.currentIndex + 1), s.currentIndex)
        return next
    }

    private suspend fun tellQueue() {
        val songs = shared(deck.now.queue).take(MAX)
        val current = deck.now.currentTrack
        mark = markOf(songs)
        act("queue", buildMap {
            put("queue", JsonArray(songs.map(::slim)))
            put("known", JsonArray(known.map { JsonPrimitive(it) }))
            current?.jamKey?.let { put("currentKey", JsonPrimitive(it)) }
            current?.let { put("currentId", JsonPrimitive(it.id)) }
        })
    }

    /** Host: at once when the song starts, stops or jumps, otherwise every ten seconds. */
    private suspend fun tellWhere(r: JamRoomState) {
        val s = deck.now
        val song = s.currentTrack ?: return
        val id = song.jamKey ?: song.id
        val pos = deck.position
        val at = System.currentTimeMillis()
        val rate = deck.speed
        val playing = deck.wantsToPlay
        val expected = said.pos + if (said.playing) ((at - said.at) * said.rate).toLong() else 0L
        val same = said.id == id && said.playing == playing && said.rate == rate && abs(pos - expected) < 350L
        if (same && at - said.at < 10_000L) return
        // Still loading: its place in the song isn't true yet.
        if (playing && !deck.ready && at - said.at < 4_000L) return
        said = Said(id, playing, pos, at, rate)
        act("state", buildMap {
            song.jamKey?.let { put("currentKey", JsonPrimitive(it)) }
            put("currentIndex", JsonPrimitive(r.queue.indexOfFirst { it.jamKey == song.jamKey }.takeIf { it >= 0 } ?: s.currentIndex))
            put("positionMs", JsonPrimitive(pos))
            put("isPlaying", JsonPrimitive(playing))
            put("rate", JsonPrimitive(rate))
            put("at", JsonPrimitive(clock.now()))
        })
    }

    private fun where(r: JamRoomState): Long {
        val at = r.positionMs + if (r.isPlaying) ((clock.now() - r.stateAt).coerceAtLeast(0L) * r.rate).toLong() else 0L
        val len = r.queue.getOrNull(r.currentIndex)?.durationMs ?: 0L
        return if (len > 0L) at.coerceAtMost(len) else at
    }

    /** Guest: the same song, at the same second, playing or not. */
    private suspend fun follow(r: JamRoomState) {
        val target = r.queue.getOrNull(r.currentIndex) ?: return
        val here = deck.now.currentTrack
        val same = here != null && (if (here.jamKey != null) here.jamKey == target.jamKey else here.id == target.id)
        if (!same) {
            if (starting == target.jamKey) return
            // Our song ended a moment before the host's and the next one is on already. The room says so within a
            // second or two; going back until then would start the old song over and over.
            val now = System.currentTimeMillis()
            val next = here?.jamKey != null && here.jamKey == r.queue.getOrNull(r.currentIndex + 1)?.jamKey
            if (next && r.isPlaying && target.durationMs > 0L && where(r) >= target.durationMs - 3_000L) {
                if (aheadSince == 0L) aheadSince = now
                if (now - aheadSince < 12_000L) return
            }
            aheadSince = 0L
            starting = target.jamKey
            try {
                rateNow = r.rate
                deck.follow(r.rate, pitchFor(r.rate))
                weArePlaying = r.isPlaying && !held
                val from = where(r) + 700L
                deck.start(r.queue, r.currentIndex, if (target.durationMs > 0L) from.coerceAtMost((target.durationMs - 1_500L).coerceAtLeast(0L)) else from, weArePlaying, r.title ?: "Jam ${r.roomCode}")
            } finally {
                starting = null
            }
            return
        }
        aheadSince = 0L
        if (deck.wantsToPlay) held = false
        else if (weArePlaying) {
            // Not our doing: a call, the headphones, or a finger on pause.
            held = true
            weArePlaying = false
        }
        if (held) return
        if (r.isPlaying && !deck.wantsToPlay) {
            deck.jump(where(r) + 150L)
            weArePlaying = true
            deck.setPlaying(true)
            return
        }
        if (!r.isPlaying) {
            if (deck.wantsToPlay) {
                weArePlaying = false
                deck.setPlaying(false)
                deck.jump(r.positionMs)
            }
            return
        }
        weArePlaying = true
        if (!deck.ready) return
        val off = deck.position - where(r)
        val size = abs(off)
        val now = System.currentTimeMillis()
        if (size > 900L) {
            deck.jump(where(r) + 150L)
            rateAt = now
            return
        }
        // Changing speed isn't free on a phone, so it settles for a twentieth of a second and doesn't fidget.
        val catching = abs(rateNow / r.rate - 1f) > 0.001f
        val want = if (size < (if (catching) 25L else 60L)) r.rate else r.rate * (1f - (off / 6000f).coerceIn(-0.03f, 0.03f))
        if (abs(want - rateNow) > 0.002f && now - rateAt > 1_200L) {
            rateNow = want
            rateAt = now
            deck.follow(want, pitchFor(r.rate))
        }
    }

    private fun over(why: String?) {
        job?.cancel()
        reset()
        cloud.setJamRoom(null)
        deck.letGo()
        if (!why.isNullOrBlank()) deck.tell(why)
    }

    private suspend fun leaveQuietly(exceptCode: String) {
        val old = room?.roomCode ?: return
        if (old != exceptCode) runCatching { ask("PUT", body = action(old, "leave")) }
        cloud.setJamRoom(null)
    }

    private fun reset() {
        mark = ""
        known = emptyList()
        held = false
        weArePlaying = false
        starting = null
        rateNow = 1f
        said = Said("", false, 0L, 0L, 1f)
    }

    private suspend fun ask(method: String, params: Map<String, String> = emptyMap(), body: JsonObject? = null): JsonObject {
        val sent = System.currentTimeMillis()
        val o = cloud.social(method, "/api/jam", params, body).getOrThrow()
        clock.heard(sent, System.currentTimeMillis(), o.long("serverNow") ?: 0L)
        return o
    }

    private fun isGone(e: Throwable) = (e as? CloudHttpException)?.status == 404 || e.message.orEmpty().contains("has ended") || e.message.orEmpty().contains("removed you")

    private companion object {
        const val MAX = 150
        fun pitchFor(rate: Float) = if (abs(rate - 1f) > 0.03f) rate.coerceIn(0.75f, 1.5f) else 1f
        fun shared(list: List<Track>) = list.filter { it.sourceType == AudioSourceType.STREAM }
        fun markOf(list: List<Track>) = list.joinToString("|") { it.jamKey ?: it.id }
        fun action(code: String, name: String) = buildJsonObject {
            put("roomCode", JsonPrimitive(code))
            put("action", JsonPrimitive(name))
        }
        fun slim(t: Track) = buildJsonObject {
            put("id", JsonPrimitive(t.id))
            put("title", JsonPrimitive(t.title))
            put("artist", JsonPrimitive(t.artist))
            put("album", JsonPrimitive(t.album))
            put("artworkUrl", JsonPrimitive(t.artworkUrl?.takeIf { it.startsWith("https://") }))
            put("durationMs", JsonPrimitive(t.durationMs))
            put("sourceType", JsonPrimitive(t.sourceType.name))
            t.jamKey?.let { put("key", JsonPrimitive(it)) }
        }
        fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    }
}
