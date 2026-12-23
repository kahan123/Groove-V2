package com.groove.music.data.remote.innertube

import com.groove.music.domain.model.AlbumAudioMatcher
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.MusicRepository
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds the album-audio version of a music video on YouTube Music (see [AlbumAudioMatcher]).
 * Results are cached for the session; network trouble just means "play what was asked".
 */
@Singleton
class AlbumAudioFinder @Inject constructor(
    private val innerTube: InnerTubeClient,
    private val musicRepository: MusicRepository,
) {
    private object NoMatch
    private val cache = ConcurrentHashMap<String, Any>()

    suspend fun albumVersion(track: Track): Track? {
        if (track.id.isBlank() || track.sourceType != AudioSourceType.STREAM || track.albumAudioOf != null) return null
        cache[track.id]?.let { return it as? Track }
        val result = runCatching { find(track) }.getOrElse { return null } // don't cache failures
        if (cache.size > 500) cache.clear()
        cache[track.id] = result ?: NoMatch
        return result
    }

    private suspend fun find(track: Track): Track? {
        if (AlbumAudioMatcher.looksLikeVideoArtwork(track.artworkUrl) == false) return null // album art: already album audio
        val info = videoInfo(track.id)
        if (info?.type == "MUSIC_VIDEO_TYPE_ATV") return null
        // Fill in what the queue item may lack (some sources give no artist or length).
        val video = track.copy(
            title = track.title.ifBlank { info?.title.orEmpty() },
            artist = track.artist.ifBlank { info?.artist.orEmpty() },
            durationMs = if (track.durationMs > 0) track.durationMs else info?.durationMs ?: 0L,
        )
        val primaryArtist = video.artist.split(Regex(",|&|\\bfeat\\.?|\\bft\\.?", RegexOption.IGNORE_CASE)).first().trim()
        val query = "${video.title.replace(Regex("\\(.*?\\)|\\[.*?]"), " ")} $primaryArtist".replace(Regex("\\s+"), " ").trim()
        val candidates = musicRepository.search(query, SearchFilter.SONGS).getOrNull()?.tracks.orEmpty().take(8)
        return AlbumAudioMatcher.pickAlbumVersion(video, candidates)
    }

    private val videoCache = ConcurrentHashMap<String, Any>()

    /**
     * The music video for a song: the track itself when it already is a video, the original video
     * when Groove swapped it for album audio, otherwise a strict search match. Null when there's none.
     */
    suspend fun musicVideo(track: Track): Track? {
        if (track.id.isBlank() || track.sourceType != AudioSourceType.STREAM) return null
        if (track.musicVideoOf != null) return track
        track.albumAudioOf?.let { vid ->
            return track.copy(id = vid, albumAudioOf = null, musicVideoOf = track.id, artworkUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg")
        }
        videoCache[track.id]?.let { return it as? Track }
        val result = runCatching {
            val type = videoInfo(track.id)?.type
            if (type == "MUSIC_VIDEO_TYPE_OMV" || type == "MUSIC_VIDEO_TYPE_UGC") {
                track.copy(musicVideoOf = track.id)
            } else {
                val primaryArtist = track.artist.split(Regex(",|&|\\bfeat\\.?|\\bft\\.?", RegexOption.IGNORE_CASE)).first().trim()
                val query = "${track.title.replace(Regex("\\(.*?\\)|\\[.*?]"), " ")} $primaryArtist".replace(Regex("\\s+"), " ").trim()
                val candidates = musicRepository.search(query, SearchFilter.VIDEOS).getOrNull()?.tracks.orEmpty().take(8)
                AlbumAudioMatcher.pickMusicVideo(track, candidates)
            }
        }.getOrElse { return null }
        if (videoCache.size > 500) videoCache.clear()
        videoCache[track.id] = result ?: NoMatch
        return result
    }

    private data class VideoInfo(val type: String?, val title: String?, val artist: String?, val durationMs: Long?)

    /** YouTube Music labels each video: _ATV album audio, _OMV official video, _UGC upload… */
    private suspend fun videoInfo(videoId: String): VideoInfo? {
        val root = innerTube.next(videoId)
        var mine: JsonObject? = null
        var first: JsonObject? = null
        fun walk(e: JsonElement) {
            if (mine != null) return
            when (e) {
                is JsonObject -> {
                    (e["playlistPanelVideoRenderer"] as? JsonObject)?.let { r ->
                        if (str(r["videoId"]) == videoId) mine = r else if (first == null) first = r
                    }
                    e.values.forEach(::walk)
                }
                is JsonArray -> e.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        val r = mine ?: first ?: return null
        val type = path(r, "navigationEndpoint", "watchEndpoint", "watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig", "musicVideoType")
        return VideoInfo(
            type = str(type),
            title = runs(r["title"]),
            artist = runs(r["longBylineText"])?.split(" • ")?.firstOrNull(),
            durationMs = runs(r["lengthText"])?.let(::parseClock),
        )
    }

    private fun path(o: JsonObject, vararg keys: String): JsonElement? {
        var cur: JsonElement? = o
        for (k in keys) cur = (cur as? JsonObject)?.get(k) ?: return null
        return cur
    }

    private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull

    private fun runs(e: JsonElement?): String? =
        ((e as? JsonObject)?.get("runs") as? JsonArray)
            ?.mapNotNull { str((it as? JsonObject)?.get("text")) }
            ?.joinToString("")
            ?.takeIf { it.isNotBlank() }

    private fun parseClock(text: String): Long? {
        val parts = text.trim().split(":").map { it.toLongOrNull() ?: return null }
        return parts.fold(0L) { acc, p -> acc * 60 + p } * 1000
    }
}
