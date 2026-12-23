package com.groove.music.data.remote.lyrics

import com.groove.music.data.local.db.CachedLyricsEntity
import com.groove.music.data.local.db.GrooveDao
import com.groove.music.domain.model.LyricsData
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LyricsRepository
import com.groove.music.domain.usecase.LrcParser
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Serializable
data class LrcLibRecordDto(
    val id: Long = 0,
    val name: String? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

@Singleton
class LrcLibClient @Inject constructor(
    private val httpClient: HttpClient,
    private val grooveDao: GrooveDao,
) : LyricsRepository {

    override suspend fun getLyrics(track: Track): Result<LyricsData> = withContext(Dispatchers.IO) {
        val cached = grooveDao.getCachedLyrics(track.id)
        if (cached != null) {
            return@withContext Result.success(
                LyricsData(
                    trackId = track.id,
                    syncedLines = LrcParser.parse(cached.syncedLrc),
                    plainText = cached.plainLyrics,
                    isInstrumental = cached.isInstrumental,
                    source = cached.source,
                    sourceDurationMs = cached.sourceDurationMs,
                )
            )
        }

        val cleanTitle = sanitizeTitle(track.title)
        val cleanArtist = sanitizeArtist(track.artist)
        val durationSec = (track.durationMs / 1000L).takeIf { it > 0L }

        runCatching {
            val exactRecord = fetchExact(
                title = cleanTitle,
                artist = cleanArtist,
                album = track.album,
                durationSec = durationSec,
            )

            val chosen = exactRecord ?: fetchBestFromSearch(
                title = cleanTitle,
                artist = cleanArtist,
                durationSec = durationSec,
            )

            if (chosen == null) {
                LyricsData(trackId = track.id)
            } else {
                val synced = LrcParser.parse(chosen.syncedLyrics)
                val data = LyricsData(
                    trackId = track.id,
                    syncedLines = synced,
                    plainText = chosen.plainLyrics?.takeIf { it.isNotBlank() },
                    isInstrumental = chosen.instrumental,
                    source = "LRCLIB",
                    sourceDurationMs = chosen.duration?.takeIf { it > 0 }?.let { (it * 1000).toLong() },
                )
                grooveDao.saveCachedLyrics(
                    CachedLyricsEntity(
                        trackId = track.id,
                        syncedLrc = chosen.syncedLyrics,
                        plainLyrics = chosen.plainLyrics,
                        isInstrumental = chosen.instrumental,
                        source = "LRCLIB",
                        sourceDurationMs = data.sourceDurationMs,
                    )
                )
                data
            }
        }
    }

    private suspend fun fetchExact(
        title: String,
        artist: String,
        album: String?,
        durationSec: Long?,
    ): LrcLibRecordDto? {
        val response = runCatching {
            httpClient.get("https://lrclib.net/api/get") {
                header("User-Agent", USER_AGENT)
                parameter("track_name", title)
                parameter("artist_name", artist)
                if (!album.isNullOrBlank()) parameter("album_name", album)
                if (durationSec != null) parameter("duration", durationSec)
            }
        }.getOrNull() ?: return null

        if (!response.status.isSuccess()) return null
        return runCatching { response.body<LrcLibRecordDto>() }.getOrNull()
    }

    private suspend fun fetchBestFromSearch(
        title: String,
        artist: String,
        durationSec: Long?,
    ): LrcLibRecordDto? {
        val response = runCatching {
            httpClient.get("https://lrclib.net/api/search") {
                header("User-Agent", USER_AGENT)
                parameter("track_name", title)
                parameter("artist_name", artist)
            }
        }.getOrNull()

        val candidates = if (response != null && response.status.isSuccess()) {
            runCatching { response.body<List<LrcLibRecordDto>>() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }.ifEmpty {
            val fallbackResp = runCatching {
                httpClient.get("https://lrclib.net/api/search") {
                    header("User-Agent", USER_AGENT)
                    parameter("q", "$title $artist".trim())
                }
            }.getOrNull()
            if (fallbackResp != null && fallbackResp.status.isSuccess()) {
                runCatching { fallbackResp.body<List<LrcLibRecordDto>>() }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }

        if (candidates.isEmpty()) return null

        return candidates.maxByOrNull { dto ->
            var score = 0
            if (!dto.syncedLyrics.isNullOrBlank()) score += 100
            if (!dto.plainLyrics.isNullOrBlank()) score += 30
            if (durationSec != null && dto.duration != null) {
                val diff = abs(durationSec - dto.duration.toLong())
                score += when {
                    diff <= 2 -> 40
                    diff <= 6 -> 20
                    else -> 0
                }
            }
            if (dto.artistName.orEmpty().contains(artist, ignoreCase = true)) score += 20
            score
        }
    }

    private fun sanitizeTitle(raw: String): String {
        return raw
            .replace(Regex("""\((official|lyric|music|audio|video|hd|4k|live).*?\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\[(official|lyric|music|audio|video|hd|4k).*?]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(feat\.|ft\.|with)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { raw }
    }

    private fun sanitizeArtist(raw: String): String {
        return raw
            .substringBefore(",")
            .substringBefore("&")
            .substringBefore("feat.")
            .substringBefore("ft.")
            .trim()
            .ifBlank { raw }
    }

    companion object {
        private const val USER_AGENT = "GrooveMusic/2.0 (Android; https://github.com/groove-music)"
    }
}
