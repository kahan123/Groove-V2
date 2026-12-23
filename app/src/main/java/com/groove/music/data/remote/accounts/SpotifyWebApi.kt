package com.groove.music.data.remote.accounts

import com.groove.music.data.remote.importer.SpotifyTrackStub
import com.groove.music.domain.model.ImportablePlaylist
import com.groove.music.domain.model.MusicService
import com.groove.music.domain.model.PlaylistSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/** Reads the signed-in user's Spotify playlists and liked songs (Spotify Web API). */
@Singleton
class SpotifyWebApi @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val auth: SpotifyAuthManager,
) {
    suspend fun displayName(): String? {
        val me = get("$API/me")
        return me.str("display_name") ?: me.str("id")
    }

    /** Liked Songs first, then every playlist the user owns or follows. */
    suspend fun importablePlaylists(): List<ImportablePlaylist> {
        val result = mutableListOf<ImportablePlaylist>()
        val likedTotal = runCatching { get("$API/me/tracks?limit=1").int("total") }.getOrNull() ?: 0
        if (likedTotal > 0) {
            result += ImportablePlaylist(
                service = MusicService.SPOTIFY,
                id = PlaylistSource.LIKED_ID,
                name = "Liked Songs",
                trackCount = likedTotal,
                artworkUrl = null,
                owner = null,
                isLikedSongs = true,
            )
        }
        var url: String? = "$API/me/playlists?limit=50"
        while (url != null) {
            val page = get(url)
            page.arr("items").forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val id = obj.str("id") ?: return@forEach
                val total = obj.obj("tracks")?.int("total") ?: obj.obj("items")?.int("total") ?: 0
                result += ImportablePlaylist(
                    service = MusicService.SPOTIFY,
                    id = id,
                    name = obj.str("name").orEmpty().ifBlank { "Untitled playlist" },
                    trackCount = total,
                    artworkUrl = obj.arr("images").firstImageUrl(),
                    owner = obj.obj("owner")?.str("display_name"),
                )
            }
            url = page.str("next")
        }
        return result
    }

    suspend fun likedSongs(): List<SpotifyTrackStub> = collectTracks("$API/me/tracks?limit=50")

    suspend fun playlistSongs(playlistId: String): List<SpotifyTrackStub> {
        val primary = runCatching { collectTracks("$API/playlists/$playlistId/tracks?limit=50") }
        primary.getOrNull()?.let { return it }
        // Newer API versions name this endpoint /items; try it before giving up.
        return runCatching { collectTracks("$API/playlists/$playlistId/items?limit=50") }.getOrElse {
            throw primary.exceptionOrNull() ?: it
        }
    }

    suspend fun playlistMeta(playlistId: String): Pair<String, String?> {
        val obj = get("$API/playlists/$playlistId?fields=name,images")
        return obj.str("name").orEmpty().ifBlank { "Spotify playlist" } to obj.arr("images").firstImageUrl()
    }

    private suspend fun collectTracks(firstUrl: String): List<SpotifyTrackStub> {
        val out = mutableListOf<SpotifyTrackStub>()
        var url: String? = firstUrl
        while (url != null) {
            val page = get(url)
            page.arr("items").forEach { el ->
                val item = el as? JsonObject ?: return@forEach
                val track = item.obj("track") ?: item.obj("item") ?: return@forEach
                if (track.str("type") == "episode") return@forEach
                val title = track.str("name")?.takeIf { it.isNotBlank() } ?: return@forEach
                val artists = track.arr("artists").mapNotNull { (it as? JsonObject)?.str("name") }
                out += SpotifyTrackStub(
                    title = title,
                    artist = artists.joinToString(", "),
                    durationMs = track.long("duration_ms") ?: 0L,
                    artworkUrl = track.obj("album")?.arr("images").firstImageUrl(),
                )
            }
            url = page.str("next")
        }
        return out
    }

    private suspend fun get(url: String): JsonObject = withContext(Dispatchers.IO) {
        var attempt = 0
        var forceRefresh = false
        while (true) {
            val token = auth.accessToken(forceRefresh) ?: throw SpotifyNotConnected()
            val request = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
            val (code, body, retryAfter) = okHttpClient.newCall(request).execute().use { resp ->
                Triple(resp.code, resp.body.string(), resp.header("Retry-After")?.toLongOrNull())
            }
            when {
                code in 200..299 -> return@withContext json.parseToJsonElement(body) as JsonObject
                code == 401 && !forceRefresh -> forceRefresh = true
                code == 429 && attempt < 3 -> delay(((retryAfter ?: 2L).coerceIn(1L, 10L)) * 1000L)
                code in 500..599 && attempt < 2 -> delay(1_500L)
                code == 403 -> throw SpotifyApiException(code, "Spotify blocked this request. If the app is in development mode, add your Spotify account to its user list.")
                code == 404 -> throw SpotifyApiException(code, "Spotify won't share this playlist with other apps (Spotify-made playlists can't be imported).")
                else -> throw SpotifyApiException(code, "Spotify request failed ($code).")
            }
            attempt++
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private fun JsonArray?.firstImageUrl(): String? =
        this?.firstOrNull()?.let { (it as? JsonObject)?.str("url") }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private companion object {
        const val API = "https://api.spotify.com/v1"
    }
}

class SpotifyNotConnected : Exception("Connect Spotify first.")
class SpotifyApiException(val status: Int, message: String) : Exception(message)
