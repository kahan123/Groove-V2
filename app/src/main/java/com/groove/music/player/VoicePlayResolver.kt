package com.groove.music.player

import android.app.SearchManager
import android.os.Bundle
import android.provider.MediaStore
import com.groove.music.domain.model.AlbumAudioMatcher
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** A spoken request such as "Hey Google, play Kesariya on Groove", with whatever details Assistant sent. */
data class VoiceRequest(
    val query: String = "",
    val focus: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val playlist: String? = null,
) {
    companion object {
        /** Reads Assistant's extras, from the play-from-search intent or the media session. */
        fun from(query: String?, extras: Bundle?): VoiceRequest = VoiceRequest(
            query = query?.trim().orEmpty().ifBlank { extras?.getString(SearchManager.QUERY)?.trim().orEmpty() },
            focus = extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS),
            title = extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)?.takeIf { it.isNotBlank() },
            artist = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)?.takeIf { it.isNotBlank() },
            album = extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM)?.takeIf { it.isNotBlank() },
            playlist = extras?.getString(MediaStore.EXTRA_MEDIA_PLAYLIST)?.takeIf { it.isNotBlank() },
        )
    }
}

/** What a voice request turns into. */
sealed interface VoicePlan {
    /** "Play music on Groove" with something already loaded: carry on. */
    data object Resume : VoicePlan
    /** One song, followed by radio. */
    data class Song(val track: Track) : VoicePlan
    data class Queue(val tracks: List<Track>, val shuffle: Boolean = false) : VoicePlan
    data class Nothing(val message: String) : VoicePlan
}

/**
 * Turns a spoken request into something to play: your liked songs, downloads or one of your
 * playlists by name, an artist's songs, or the best match for a song — falling back to what's
 * saved on the phone when there's no connection.
 */
@Singleton
class VoicePlayResolver @Inject constructor(
    private val musicRepository: MusicRepository,
    private val libraryRepository: LibraryRepository,
) {
    suspend fun resolve(request: VoiceRequest, somethingLoaded: Boolean): VoicePlan {
        val q = cleanQuery(request.query)
        val hasDetails = request.title != null || request.artist != null || request.album != null || request.playlist != null
        if (q.isBlank() && !hasDetails) {
            if (somethingLoaded) return VoicePlan.Resume
            val pick = libraryRepository.observeMostPlayedTracks(25).first()
                .ifEmpty { libraryRepository.observeLikedTracks().first() }
            return if (pick.isNotEmpty()) VoicePlan.Queue(pick, shuffle = true)
            else VoicePlan.Nothing("Search Groove for a song or artist to start playing")
        }

        // Your own collections, by name.
        val wanted = request.playlist ?: q
        when {
            LIKED.matches(wanted) -> libraryRepository.observeLikedTracks().first().takeIf { it.isNotEmpty() }
                ?.let { return VoicePlan.Queue(it, shuffle = true) }
            DOWNLOADS.matches(wanted) -> libraryRepository.observeDownloadedTracks().first().takeIf { it.isNotEmpty() }
                ?.let { return VoicePlan.Queue(it, shuffle = true) }
        }
        val playlistName = AlbumAudioMatcher.normalizeTitle(wanted)
        libraryRepository.observePlaylists().first()
            .firstOrNull { playlistName.isNotBlank() && AlbumAudioMatcher.normalizeTitle(it.name) == playlistName }
            ?.let { pl ->
                val tracks = libraryRepository.observePlaylistWithTracks(pl.id).first()?.tracks.orEmpty()
                if (tracks.isNotEmpty()) return VoicePlan.Queue(tracks)
            }

        // An artist: their songs.
        if (request.focus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE || (request.artist != null && request.title == null && request.album == null)) {
            val name = request.artist ?: q
            val found = search(name)
            if (found != null) {
                val key = AlbumAudioMatcher.normalizeTitle(name)
                val theirs = found.filter { AlbumAudioMatcher.normalizeTitle(it.artist).contains(key) }
                val list = theirs.ifEmpty { found }.take(25)
                if (list.isNotEmpty()) return VoicePlan.Queue(list)
            }
        }

        // A song (title and artist when Assistant split them out).
        val songQuery = listOfNotNull(request.title, request.artist).joinToString(" ").ifBlank {
            listOfNotNull(request.album, request.artist).joinToString(" ").ifBlank { q }
        }
        val results = search(songQuery)
        results?.firstOrNull()?.let { return VoicePlan.Song(it) }

        // No connection (or nothing found online): look in what's saved on the phone.
        saved(songQuery)?.let { return VoicePlan.Song(it) }
        return VoicePlan.Nothing(
            if (results == null) "Couldn't reach Groove to find \"$songQuery\"" else "No songs found for \"$songQuery\""
        )
    }

    /** Null when the search itself failed (offline), empty when it found nothing. */
    private suspend fun search(query: String): List<Track>? =
        musicRepository.search(query, SearchFilter.SONGS).getOrNull()?.tracks

    private suspend fun saved(query: String): Track? {
        val key = AlbumAudioMatcher.normalizeTitle(query)
        if (key.isBlank()) return null
        val pool = (libraryRepository.observeDownloadedTracks().first() + libraryRepository.observeLocalTracks().first()).distinctBy { it.id }
        return pool.firstOrNull { AlbumAudioMatcher.normalizeTitle(it.title) == key }
            ?: pool.firstOrNull { key.contains(AlbumAudioMatcher.normalizeTitle(it.title)) && AlbumAudioMatcher.normalizeTitle(it.title).length >= 3 }
            ?: pool.firstOrNull { AlbumAudioMatcher.normalizeTitle("${it.title} ${it.artist}").contains(key) }
    }

    companion object {
        private val LIKED = Regex("""^\s*(my\s+)?(liked|favou?rites?|loved|saved)(\s+(songs|tracks|music))?\s*$""", RegexOption.IGNORE_CASE)
        private val DOWNLOADS = Regex("""^\s*(my\s+)?(downloads|downloaded(\s+(songs|music))?|offline(\s+(songs|music))?)\s*$""", RegexOption.IGNORE_CASE)
        private val APP_NAME = Regex("""\s+(on|in|with|using)\s+groove(\s+music)?\s*$""", RegexOption.IGNORE_CASE)
        private val PLAY_WORD = Regex("""^\s*(play|listen\s+to|put\s+on)\s+""", RegexOption.IGNORE_CASE)

        /** Assistant usually strips these, but not always. */
        fun cleanQuery(raw: String): String = raw.replace(APP_NAME, "").replace(PLAY_WORD, "").trim()

        fun isLibraryRequest(raw: String): Boolean = LIKED.matches(raw) || DOWNLOADS.matches(raw)
    }
}
