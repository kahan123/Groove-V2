package com.groove.music.ui.screens.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groove.music.data.remote.ai.GrooveAi
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Groove AI chat on Android. History lives on Groove's server per account (shared with Windows).
 * Replies' songs become playable cards; a playlist the AI designs is saved to the library.
 */
@HiltViewModel
class AiChatViewModel @Inject constructor(
    val ai: GrooveAi,
    private val libraryRepository: LibraryRepository,
    private val cloudSyncRepository: CloudSyncRepository,
) : ViewModel() {
    val messages = mutableStateListOf<GrooveAi.ChatMessage>()
    var loading by mutableStateOf(true)
        private set
    var busy by mutableStateOf(false)
        private set
    /** Short messages for the screen to show (errors, "saved"). */
    var notice by mutableStateOf<String?>(null)

    /** The reply being written: the text shown so far, and whether songs or a playlist are coming. */
    data class Streaming(val shown: String = "", val cards: String? = null)
    var streaming by mutableStateOf<Streaming?>(null)
        private set
    /** Replies whose songs are being found (their cards show placeholders until then). */
    val finding = mutableStateListOf<String>()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            runCatching { ai.chatHistory() }
                .onSuccess { messages.clear(); messages.addAll(it) }
                .onFailure { notice = it.message }
            loading = false
        }
    }

    fun send(text: String, onRestore: (String) -> Unit = {}) {
        val clean = text.trim()
        if (clean.isEmpty() || busy) return
        val local = GrooveAi.ChatMessage(id = "local_${System.currentTimeMillis()}", role = "user", text = clean, createdAt = System.currentTimeMillis())
        messages.add(local)
        viewModelScope.launch {
            busy = true
            streaming = Streaming()
            // Text arrives in bursts; it's shown at a steady pace (faster when far behind) so it reads like writing.
            var target = ""
            val reveal = launch {
                while (true) {
                    val cur = streaming ?: break
                    val left = target.length - cur.shown.length
                    if (left > 0) {
                        val step = maxOf(2, left / 20)
                        streaming = cur.copy(shown = target.substring(0, cur.shown.length + minOf(step, left)))
                    }
                    delay(16)
                }
            }
            try {
                var done: GrooveAi.ChatSent? = null
                ai.chatStream(clean).collect { e ->
                    when (e) {
                        is GrooveAi.ChatEvent.Text -> target += e.text
                        is GrooveAi.ChatEvent.Cards -> streaming = streaming?.copy(cards = e.kind)
                        GrooveAi.ChatEvent.Reset -> {
                            target = ""
                            streaming = Streaming()
                        }
                        is GrooveAi.ChatEvent.Done -> done = e.sent
                    }
                }
                val r = done ?: throw IllegalStateException("Groove AI didn't finish. Try again.")
                // Let the words finish appearing before the reply settles into the chat.
                if (target.isEmpty()) target = r.message.text
                val until = System.currentTimeMillis() + 2_500
                while ((streaming?.shown?.length ?: target.length) < target.length && System.currentTimeMillis() < until) delay(16)
                reveal.cancel()
                messages.remove(local)
                messages.add(r.userMessage)
                messages.add(r.message)
                streaming = null
                busy = false
                // Finding the real songs happens after; their cards show placeholders meanwhile.
                viewModelScope.launch { runCatching { settle(r.message) } }
            } catch (t: Throwable) {
                reveal.cancel()
                messages.remove(local)
                onRestore(clean)
                notice = t.message ?: "Groove AI hit a problem"
            } finally {
                reveal.cancel()
                streaming = null
                busy = false
            }
        }
    }

    fun clear() {
        viewModelScope.launch {
            runCatching { ai.chatClear() }
            messages.clear()
        }
    }

    private fun replace(id: String, fn: (GrooveAi.ChatMessage) -> GrooveAi.ChatMessage) {
        val i = messages.indexOfFirst { it.id == id }
        if (i >= 0) messages[i] = fn(messages[i])
    }

    private fun Track.chatTrack() = GrooveAi.ChatTrack(id, title, artist, album, artworkUrl, durationMs)

    /** Finds the real songs, saves the designed playlist if asked, and remembers both with the message. */
    private suspend fun settle(m: GrooveAi.ChatMessage) {
        if (m.songs.isEmpty() && m.playlist?.songs.isNullOrEmpty()) return
        finding.add(m.id)
        try {
            settleSongs(m)
        } finally {
            finding.remove(m.id)
        }
    }

    private suspend fun settleSongs(m: GrooveAi.ChatMessage) {
        var tracks: List<Track> = emptyList()
        if (m.songs.isNotEmpty()) {
            tracks = ai.resolve(m.songs.map { it.title to it.artist })
            replace(m.id) { it.copy(tracks = tracks.map { t -> t.chatTrack() }) }
        }
        var savedId: String? = null
        val pl = m.playlist
        if (pl != null && pl.songs.isNotEmpty()) {
            val plTracks = ai.resolve(pl.songs.map { it.title to it.artist })
            if (pl.save && plTracks.isNotEmpty()) {
                val saved = libraryRepository.saveQueueAsPlaylist(pl.name, plTracks)
                libraryRepository.renamePlaylist(saved.id, pl.name, pl.description)
                if (pl.cover.isNotBlank()) libraryRepository.setPlaylistCover(saved.id, pl.cover)
                cloudSyncRepository.trackAction("playlist_create_ai_chat", targetId = saved.id, targetTitle = pl.name, triggerVaultSync = true)
                savedId = saved.id
                notice = "Saved “${pl.name}” to your library"
            }
            if (tracks.isEmpty()) tracks = plTracks
            replace(m.id) { cur ->
                cur.copy(
                    tracks = cur.tracks.ifEmpty { plTracks.map { t -> t.chatTrack() } },
                    playlist = cur.playlist?.copy(savedPlaylistId = savedId),
                )
            }
        }
        if (tracks.isNotEmpty() || savedId != null) runCatching { ai.chatAttach(m.id, tracks, savedId) }
    }
}
