package com.groove.music.data.remote.ai

import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.dto.Count
import com.groove.music.data.remote.dto.Whole
import com.groove.music.data.remote.lyrics.TranslatedLyricsResult
import com.groove.music.domain.model.AlbumAudioMatcher
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.LyricsRepository
import com.groove.music.domain.repository.MusicRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/** A Groove AI failure, with a message ready to show. */
class AiException(message: String) : Exception(message)

/**
 * Groove AI on Android (Gemma on Groove's server). The keys never reach the phone; only song
 * details, lyrics and play counts are sent.
 */
@Singleton
class GrooveAi @Inject constructor(
    private val cloud: CloudSyncRepository,
    private val musicRepository: MusicRepository,
    private val libraryRepository: LibraryRepository,
    private val lyricsRepository: LyricsRepository,
    private val json: Json,
) {
    @Serializable data class Song(val title: String = "", val artist: String = "", val energy: Double? = null)
    @Serializable data class Described(val title: String = "", val description: String = "", val songs: List<Song> = emptyList())
    @Serializable data class Tuned(val keep: List<Count> = emptyList(), val add: List<Song> = emptyList(), val note: String = "")
    @Serializable data class DjLine(val line: String = "")
    @Serializable data class Match(val title: String = "", val artist: String = "", val confidence: Double = 0.5)
    @Serializable data class Found(val matches: List<Match> = emptyList())
    @Serializable data class About(val about: String = "", val mood: String = "", val themes: List<String> = emptyList())
    @Serializable data class Word(val word: String = "", val meaning: String = "")
    @Serializable data class LineMeaning(val meaning: String = "", val words: List<Word> = emptyList())
    @Serializable data class Translated(val translations: List<String?> = emptyList(), val romanized: List<String?>? = null)
    @Serializable data class DiaryDay(val day: String = "", val line: String = "")
    @Serializable data class Diary(val headline: String = "", val days: List<DiaryDay> = emptyList(), val closing: String = "")
    @Serializable data class BlendStory(val why: String = "", val name: String = "", val description: String = "")
    @Serializable data class PlaylistIdea(val name: String = "", val description: String = "", val cover: String = "")
    @Serializable data class QuizQuestion(
        val song: Count = 0,
        val title: String = "",
        val artist: String = "",
        val start: String = "",
        val options: List<String> = emptyList(),
        val answer: Count = 0,
    )
    @Serializable data class Quiz(val questions: List<QuizQuestion> = emptyList(), val madeWithoutAi: Boolean = false)

    // ---------------------------------------------------------------- AI credits (daily quota)
    @Serializable data class Quota(
        val used: Count = 0,
        val limit: Count = 150,
        val remaining: Count? = null,
        val unlimited: Boolean = false,
        val resetsAt: Whole = 0L,
    )

    private val _quota = kotlinx.coroutines.flow.MutableStateFlow<Quota?>(null)
    /** Today's AI credits; every AI answer updates them. */
    val quota: kotlinx.coroutines.flow.StateFlow<Quota?> = _quota

    private fun takeQuota(obj: JsonObject) {
        obj["quota"]?.let { q -> runCatching { json.decodeFromJsonElement<Quota>(q) }.getOrNull()?.let { _quota.value = it } }
    }

    suspend fun refreshQuota() {
        cloud.aiGet("status").getOrNull()?.let(::takeQuota)
    }

    fun clearQuota() {
        _quota.value = null
    }

    private suspend inline fun <reified T> call(task: String, input: JsonObject): T {
        val obj = cloud.aiRequest(task, input).getOrElse {
            val msg = readable(it)
            if (msg.contains("allowance", ignoreCase = true)) runCatching { refreshQuota() }
            throw AiException(msg)
        }
        takeQuota(obj)
        return json.decodeFromJsonElement(obj)
    }

    // ---------------------------------------------------------------- AI chat
    @Serializable data class ChatSong(val title: String = "", val artist: String = "", val why: String = "")
    @Serializable data class ChatTrack(
        val id: String = "",
        val title: String = "",
        val artist: String = "",
        val album: String? = null,
        val artworkUrl: String? = null,
        val durationMs: Whole = 0L,
    ) {
        fun toTrack() = Track(id = id, title = title, artist = artist, album = album, artworkUrl = artworkUrl, durationMs = durationMs, addedAt = System.currentTimeMillis())
    }
    @Serializable data class ChatPlaylist(
        val name: String = "",
        val description: String = "",
        val cover: String = "",
        val songs: List<ChatSong> = emptyList(),
        val save: Boolean = false,
        val savedPlaylistId: String? = null,
    )
    @Serializable data class ChatMessage(
        val id: String = "",
        val role: String = "assistant",
        val text: String = "",
        val songs: List<ChatSong> = emptyList(),
        val tracks: List<ChatTrack> = emptyList(),
        val playlist: ChatPlaylist? = null,
        val followups: List<String> = emptyList(),
        val createdAt: Whole = 0L,
    )
    @Serializable data class ChatSent(val userMessage: ChatMessage = ChatMessage(), val message: ChatMessage = ChatMessage())
    @Serializable private data class ChatHistory(val messages: List<ChatMessage> = emptyList())

    suspend fun chatHistory(): List<ChatMessage> {
        val obj = cloud.aiGet("chat_history").getOrElse { throw AiException(readable(it)) }
        return json.decodeFromJsonElement<ChatHistory>(obj).messages
    }

    suspend fun chatSend(message: String): ChatSent = call("chat", buildJsonObject { put("message", message) })

    /** What arrives while Groove AI answers: new reply text, songs on the way, the finished messages. */
    sealed interface ChatEvent {
        data class Text(val text: String) : ChatEvent
        data class Cards(val kind: String) : ChatEvent
        /** Another model took over part-way: clear what was shown so far. */
        data object Reset : ChatEvent
        data class Done(val sent: ChatSent) : ChatEvent
    }

    /** Sends a chat message and streams the reply as it's written. */
    fun chatStream(message: String): kotlinx.coroutines.flow.Flow<ChatEvent> =
        kotlinx.coroutines.flow.flow {
            cloud.aiChatStream(message).collect { obj ->
                when ((obj["t"] as? kotlinx.serialization.json.JsonPrimitive)?.content) {
                    "delta" -> emit(ChatEvent.Text((obj["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()))
                    "reset" -> emit(ChatEvent.Reset)
                    "cards" -> emit(ChatEvent.Cards((obj["kind"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "songs"))
                    "done" -> {
                        takeQuota(obj)
                        emit(ChatEvent.Done(json.decodeFromJsonElement<ChatSent>(obj)))
                    }
                    "error" -> throw AiException((obj["error"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "Groove AI hit a problem. Try again.")
                }
            }
        }.asAiErrors()

    private fun kotlinx.coroutines.flow.Flow<ChatEvent>.asAiErrors() = kotlinx.coroutines.flow.flow {
        try {
            this@asAiErrors.collect { emit(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: AiException) {
            if (e.message.orEmpty().contains("allowance", ignoreCase = true)) runCatching { refreshQuota() }
            throw e
        } catch (e: Throwable) {
            val msg = readable(e)
            if (msg.contains("allowance", ignoreCase = true)) runCatching { refreshQuota() }
            throw AiException(msg)
        }
    }

    suspend fun chatClear() {
        call<JsonObject>("chat_clear", buildJsonObject {})
    }

    /** Remembers the real songs (and saved playlist) for a reply, so history shows playable cards. */
    suspend fun chatAttach(messageId: String, tracks: List<Track>, savedPlaylistId: String?) {
        call<JsonObject>("chat_tracks", buildJsonObject {
            put("messageId", messageId)
            put("tracks", JsonArray(tracks.map { t ->
                buildJsonObject {
                    put("id", t.id)
                    put("title", t.title)
                    put("artist", t.artist)
                    t.album?.let { put("album", it) }
                    t.artworkUrl?.let { put("artworkUrl", it) }
                    put("durationMs", t.durationMs)
                }
            }))
            savedPlaylistId?.let { put("savedPlaylistId", it) }
        })
    }

    private fun readable(t: Throwable): String {
        val msg = t.message.orEmpty()
        return when {
            t is java.net.UnknownHostException || t is java.net.ConnectException -> "Groove AI needs an internet connection."
            t is java.net.SocketTimeoutException || t is java.io.InterruptedIOException -> "Groove AI took too long. Try again."
            msg.isNotBlank() -> msg
            else -> "Groove AI hit a problem. Try again."
        }
    }

    /** Only what a song is — no account details. */
    private fun songJson(t: Track) = buildJsonObject {
        put("id", t.id)
        put("title", t.title)
        put("artist", t.artist)
        t.album?.let { put("album", it) }
    }

    private fun songsJson(list: List<Track>) = JsonArray(list.map(::songJson))
    private fun linesJson(lines: List<String>) = JsonArray(lines.map(::JsonPrimitive))

    suspend fun describe(prompt: String, curve: List<Float>?, count: Int = 20): Described = call("describe", buildJsonObject {
        put("prompt", prompt)
        put("count", count)
        if (curve != null) put("curve", buildJsonArray { curve.forEach { add(JsonPrimitive(it)) } })
    })

    suspend fun tune(instruction: String, current: Track?, upcoming: List<Track>): Tuned = call("tune", buildJsonObject {
        put("instruction", instruction)
        current?.let { put("current", songJson(it)) }
        put("upcoming", songsJson(upcoming.take(40)))
    })

    suspend fun dj(next: Track, prev: Track?): String = call<DjLine>("dj", buildJsonObject {
        put("next", songJson(next))
        prev?.let { put("prev", songJson(it)) }
    }).line

    suspend fun findLyric(snippet: String): List<Match> = call<Found>("find_lyric", buildJsonObject { put("snippet", snippet) }).matches

    suspend fun about(track: Track, lines: List<String>): About = call("meaning", buildJsonObject {
        put("mode", "about")
        put("track", songJson(track))
        put("lines", linesJson(lines.take(120)))
    })

    suspend fun lineMeaning(track: Track, lines: List<String>, index: Int): LineMeaning = call("meaning", buildJsonObject {
        put("mode", "line")
        put("track", songJson(track))
        put("lines", linesJson(lines.take(120)))
        put("lineIndex", index.coerceAtMost(119))
    })

    /** Translation that keeps the feel, with casual romanization, in the shape the lyrics screen uses. */
    suspend fun translate(track: Track, lines: List<String>): TranslatedLyricsResult {
        val r = call<Translated>("translate", buildJsonObject {
            put("track", songJson(track))
            put("lines", linesJson(lines))
            put("romanize", true)
        })
        return TranslatedLyricsResult(
            lineTranslations = r.translations.mapIndexedNotNull { i, t -> t?.takeIf { it.isNotBlank() }?.let { i to it } }.toMap(),
            romanizedLines = r.romanized.orEmpty().mapIndexedNotNull { i, t -> t?.takeIf { it.isNotBlank() }?.let { i to it } }.toMap(),
        )
    }

    /** This week's listening diary, from the plays on this phone. */
    suspend fun diary(): Diary {
        val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val since = System.currentTimeMillis() - 7 * 86_400_000L
        val cal = Calendar.getInstance()
        val week = libraryRepository.getRecentPlayRecords(500).filter { it.playedAt >= since }
        if (week.isEmpty()) throw AiException("Listen to a few songs this week first.")
        val byDay = week.groupBy { cal.timeInMillis = it.playedAt; names[cal.get(Calendar.DAY_OF_WEEK) - 1] }
        val order = (6 downTo 0).map { back -> cal.timeInMillis = System.currentTimeMillis() - back * 86_400_000L; names[cal.get(Calendar.DAY_OF_WEEK) - 1] }
        return call("diary", buildJsonObject {
            put("days", buildJsonArray {
                order.filter { it in byDay }.forEach { day ->
                    add(buildJsonObject {
                        put("day", day)
                        put("songs", buildJsonArray {
                            byDay.getValue(day).groupBy { it.track.id }.values.sortedByDescending { it.size }.take(12).forEach { plays ->
                                add(JsonObject(songJson(plays.first().track) + ("plays" to JsonPrimitive(plays.size))))
                            }
                        })
                    })
                }
            })
        })
    }

    suspend fun blend(matchPercent: Int, sharedArtists: List<String>, tracks: List<Track>): BlendStory = call("blend", buildJsonObject {
        put("matchPercent", matchPercent)
        put("sharedArtists", JsonArray(sharedArtists.take(10).map(::JsonPrimitive)))
        put("tracks", songsJson(tracks.take(25)))
    })

    suspend fun playlist(tracks: List<Track>): PlaylistIdea = call("playlist", buildJsonObject { put("tracks", songsJson(tracks.take(40))) })

    /** A "finish the line" quiz from songs that have lyrics. */
    suspend fun quiz(tracks: List<Track>, count: Int = 8): Quiz {
        val withLyrics = coroutineScope {
            tracks.take(10).map { t -> async { t to lyricLines(t) } }.map { it.await() }
        }.filter { it.second.size >= 3 }.take(8)
        if (withLyrics.isEmpty()) throw AiException("None of the songs in this room have lyrics for a quiz yet.")
        return call("quiz", buildJsonObject {
            put("count", count)
            put("tracks", JsonArray(withLyrics.map { (t, lines) -> JsonObject(songJson(t) + ("lines" to linesJson(lines))) }))
        })
    }

    private suspend fun lyricLines(track: Track): List<String> {
        val l = lyricsRepository.getLyrics(track).getOrNull() ?: return emptyList()
        val lines = if (l.hasSyncedLyrics) l.syncedLines.map { it.text } else l.plainText.orEmpty().lines()
        return lines.map { it.trim() }.filter { it.isNotEmpty() && it != "♪" }.distinct().take(40)
    }

    /** The real YouTube Music song for a suggestion, preferring a matching title and artist. */
    suspend fun findSong(title: String, artist: String): Track? {
        val list = musicRepository.search("$title $artist", SearchFilter.SONGS).getOrNull()?.tracks.orEmpty()
        val t = AlbumAudioMatcher.normalizeTitle(title)
        val a = AlbumAudioMatcher.normalizeTitle(artist).substringBefore(' ')
        return list.firstOrNull { AlbumAudioMatcher.normalizeTitle(it.title).contains(t) && AlbumAudioMatcher.normalizeTitle(it.artist).contains(a) }
            ?: list.firstOrNull { AlbumAudioMatcher.normalizeTitle(it.title).contains(t) }
            ?: list.firstOrNull()
    }

    // ---------------------------------------------------------------- personality card and @Groove
    @Serializable data class Personality(val title: String = "", val tagline: String = "", val traits: List<String> = emptyList(), val cover: String = "")
    @Serializable data class DuoSong(val title: String = "", val artist: String = "", val why: String = "")
    @Serializable data class Duo(val reply: String = "", val songs: List<DuoSong> = emptyList())

    /** Your music personality, or a friend's who shares their listening. Cached for a week on the server. */
    suspend fun personality(userId: String? = null): Personality = call("personality", buildJsonObject { userId?.let { put("userId", it) } })

    /** @Groove in a chat: songs for you and a friend. */
    suspend fun duo(friendId: String, prompt: String = ""): Duo = call("duo", buildJsonObject { put("friendId", friendId); put("prompt", prompt) })

    /** Real songs for a list of suggestions, in order, skipping any that can't be found. */
    suspend fun resolve(songs: List<Pair<String, String>>): List<Track> = coroutineScope {
        val gate = Semaphore(4)
        songs.map { (title, artist) -> async { gate.withPermit { runCatching { findSong(title, artist) }.getOrNull() } } }
            .map { it.await() }
            .filterNotNull()
            .distinctBy { it.id }
    }
}
