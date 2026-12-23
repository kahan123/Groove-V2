package com.groove.music.data.remote.accounts

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.ImportablePlaylist
import com.groove.music.domain.model.MusicService
import com.groove.music.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google's consent screen needs an Activity. The account code asks for it here and the app shell
 * (GrooveApp) launches it and hands the result back.
 */
@Singleton
class GoogleConsentBridge @Inject constructor() {
    private val _requests = MutableSharedFlow<PendingIntent>(extraBufferCapacity = 1)
    val requests: SharedFlow<PendingIntent> = _requests.asSharedFlow()
    private var pending: CompletableDeferred<Intent?>? = null

    suspend fun launch(intent: PendingIntent): Intent? {
        pending?.cancel()
        val deferred = CompletableDeferred<Intent?>()
        pending = deferred
        _requests.emit(intent)
        return deferred.await()
    }

    fun deliver(resultCode: Int, data: Intent?) {
        pending?.complete(if (resultCode == Activity.RESULT_OK) data else null)
        pending = null
    }
}

data class YouTubeConnection(val isConnected: Boolean = false, val accountName: String? = null)

/**
 * Google sign-in for YouTube Music. Uses Google Play services' AuthorizationClient, which needs
 * no client ID in the app: Google matches the app's package name and signing key to the
 * Android OAuth client in the Google Cloud project. Access tokens last an hour and are fetched
 * again silently when needed, so nothing long-lived is stored.
 */
@Singleton
class YouTubeAccountManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val secureStore: SecureStore,
    private val consentBridge: GoogleConsentBridge,
) {
    private val _connection = MutableStateFlow(
        YouTubeConnection(
            isConnected = secureStore.getPlain(KEY_CONNECTED) == "1",
            accountName = secureStore.getPlain(KEY_NAME),
        )
    )
    val connection: StateFlow<YouTubeConnection> = _connection.asStateFlow()

    private val authorizationClient by lazy { Identity.getAuthorizationClient(context) }

    /**
     * Access token for YouTube. With [interactive] the Google consent screen is shown when needed;
     * without it, fails with [YouTubeNotConnected] instead.
     */
    suspend fun accessToken(interactive: Boolean): String {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(SCOPES.map(::Scope))
            .build()
        val first = try {
            authorizationClient.authorize(request).await()
        } catch (e: ApiException) {
            throw friendlyError(e)
        }
        val result: AuthorizationResult = if (first.hasResolution()) {
            if (!interactive) throw YouTubeNotConnected()
            val pending = first.pendingIntent ?: throw YouTubeNotConnected()
            val data = consentBridge.launch(pending) ?: throw YouTubeSignInCancelled()
            try {
                authorizationClient.getAuthorizationResultFromIntent(data)
            } catch (e: ApiException) {
                throw if (e.statusCode == CommonStatusCodes.CANCELED) YouTubeSignInCancelled() else friendlyError(e)
            }
        } else {
            first
        }
        val token = result.accessToken ?: throw YouTubeSignInCancelled()
        if (!_connection.value.isConnected) markConnected(_connection.value.accountName)
        return token
    }

    fun markConnected(name: String?) {
        secureStore.putPlain(KEY_CONNECTED, "1")
        if (name != null) secureStore.putPlain(KEY_NAME, name)
        _connection.value = YouTubeConnection(true, name ?: _connection.value.accountName)
    }

    /** Signs out of YouTube in Groove and revokes Groove's access at Google. */
    suspend fun disconnect() {
        runCatching {
            val token = accessToken(interactive = false)
            withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("https://oauth2.googleapis.com/revoke")
                    .post(FormBody.Builder().add("token", token).build())
                    .build()
                okHttpClient.newCall(req).execute().close()
            }
        }
        secureStore.remove(KEY_CONNECTED, KEY_NAME)
        _connection.value = YouTubeConnection()
    }

    suspend fun accountName(token: String): String? = runCatching {
        val channel = get(token, "$API/channels?part=snippet&mine=true").arr("items").firstOrNull() as? JsonObject
        channel?.obj("snippet")?.str("title")
            ?: get(token, "https://www.googleapis.com/oauth2/v3/userinfo").let { it.str("name") ?: it.str("email") }
    }.getOrNull()

    suspend fun importablePlaylists(token: String): List<ImportablePlaylist> {
        val out = mutableListOf<ImportablePlaylist>()
        val liked = runCatching {
            get(token, "$API/playlists?part=contentDetails&id=$LIKED_PLAYLIST_ID")
                .arr("items").firstOrNull()?.let { it as? JsonObject }
                ?.obj("contentDetails")?.int("itemCount")
        }.getOrNull()
        out += ImportablePlaylist(
            service = MusicService.YOUTUBE,
            id = LIKED_PLAYLIST_ID,
            name = "Liked videos & songs",
            trackCount = liked ?: 0,
            artworkUrl = null,
            owner = null,
            isLikedSongs = true,
        )
        var pageToken: String? = null
        do {
            val url = "$API/playlists?part=snippet,contentDetails&mine=true&maxResults=50" +
                (pageToken?.let { "&pageToken=$it" } ?: "")
            val page = get(token, url)
            page.arr("items").forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val id = obj.str("id") ?: return@forEach
                val snippet = obj.obj("snippet")
                out += ImportablePlaylist(
                    service = MusicService.YOUTUBE,
                    id = id,
                    name = snippet?.str("title").orEmpty().ifBlank { "Untitled playlist" },
                    trackCount = obj.obj("contentDetails")?.int("itemCount") ?: 0,
                    artworkUrl = snippet?.obj("thumbnails")?.bestThumbnail(),
                    owner = snippet?.str("channelTitle"),
                )
            }
            pageToken = page.str("nextPageToken")
        } while (pageToken != null)
        return out
    }

    /** Every playable video in a playlist, as Groove tracks (YouTube ids play directly). */
    suspend fun playlistTracks(token: String, playlistId: String): List<Track> {
        val tracks = mutableListOf<Track>()
        var pageToken: String? = null
        do {
            val url = "$API/playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=$playlistId" +
                (pageToken?.let { "&pageToken=$it" } ?: "")
            val page = get(token, url)
            page.arr("items").forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val snippet = obj.obj("snippet") ?: return@forEach
                val videoId = obj.obj("contentDetails")?.str("videoId")
                    ?: snippet.obj("resourceId")?.str("videoId") ?: return@forEach
                // Deleted and private videos have no owner channel; skip them.
                val owner = snippet.str("videoOwnerChannelTitle") ?: return@forEach
                val (title, artist) = cleanTitleAndArtist(snippet.str("title").orEmpty(), owner)
                tracks += Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = 0L,
                    artworkUrl = snippet.obj("thumbnails")?.bestThumbnail(),
                    sourceType = AudioSourceType.STREAM,
                    streamQuality = AudioQualityInfo.DefaultStream,
                )
            }
            pageToken = page.str("nextPageToken")
        } while (pageToken != null)
        return withDurations(token, tracks)
    }

    suspend fun playlistTitle(token: String, playlistId: String): Pair<String, String?>? = runCatching {
        val item = get(token, "$API/playlists?part=snippet&id=$playlistId").arr("items").firstOrNull() as? JsonObject
        val snippet = item?.obj("snippet") ?: return@runCatching null
        snippet.str("title").orEmpty() to snippet.obj("thumbnails")?.bestThumbnail()
    }.getOrNull()

    private suspend fun withDurations(token: String, tracks: List<Track>): List<Track> {
        val durations = HashMap<String, Long>()
        tracks.map { it.id }.distinct().chunked(50).forEach { ids ->
            runCatching {
                get(token, "$API/videos?part=contentDetails&id=${ids.joinToString(",")}").arr("items").forEach { el ->
                    val obj = el as? JsonObject ?: return@forEach
                    val id = obj.str("id") ?: return@forEach
                    obj.obj("contentDetails")?.str("duration")?.let { durations[id] = parseIsoDuration(it) }
                }
            }
        }
        return tracks.map { t -> durations[t.id]?.let { t.copy(durationMs = it) } ?: t }
    }

    private suspend fun get(token: String, url: String): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url.toHttpUrl()).header("Authorization", "Bearer $token").get().build()
        okHttpClient.newCall(request).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) {
                val reason = runCatching {
                    ((json.parseToJsonElement(raw) as JsonObject).obj("error")?.arr("errors")?.firstOrNull() as? JsonObject)?.str("reason")
                }.getOrNull()
                throw YouTubeApiException(
                    resp.code,
                    when {
                        reason == "quotaExceeded" -> "YouTube's daily import limit was reached. Try again tomorrow."
                        reason == "youtubeSignupRequired" || reason == "channelNotFound" -> "This Google account has no YouTube channel yet."
                        resp.code == 401 -> "Your Google sign-in expired. Please connect again."
                        resp.code == 403 -> "Google blocked this request. Check that YouTube Data API is turned on for the app."
                        resp.code == 404 -> "This playlist isn't available."
                        else -> "YouTube request failed (${resp.code})."
                    },
                )
            }
            json.parseToJsonElement(raw) as JsonObject
        }
    }

    private fun friendlyError(e: ApiException): Exception = when (e.statusCode) {
        CommonStatusCodes.DEVELOPER_ERROR -> YouTubeApiException(
            e.statusCode,
            "Google sign-in isn't set up for this build yet (the app's package name and signing key must be added in Google Cloud).",
        )
        CommonStatusCodes.NETWORK_ERROR -> YouTubeApiException(e.statusCode, "No connection. Check your internet and try again.")
        CommonStatusCodes.CANCELED -> YouTubeSignInCancelled()
        else -> YouTubeApiException(e.statusCode, "Google sign-in failed (${e.statusCode}).")
    }

    private fun JsonObject.bestThumbnail(): String? =
        listOf("maxres", "standard", "high", "medium", "default")
            .firstNotNullOfOrNull { obj(it)?.str("url") }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    companion object {
        /** YouTube's built-in "Liked videos" playlist (includes songs liked in YouTube Music). */
        const val LIKED_PLAYLIST_ID = "LL"

        private const val API = "https://www.googleapis.com/youtube/v3"
        private const val KEY_CONNECTED = "youtube_connected"
        private const val KEY_NAME = "youtube_name"
        private val SCOPES = listOf(
            "openid",
            "email",
            "profile",
            "https://www.googleapis.com/auth/youtube.readonly",
        )

        private val officialNoise = Regex(
            """\s*[(\[](official|lyric|lyrics|audio|video|music video|visualizer|hd|4k|mv)[^)\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )

        /** "Artist - Topic" channels and "Artist - Song (Official Video)" titles → clean title and artist. */
        fun cleanTitleAndArtist(rawTitle: String, owner: String): Pair<String, String> {
            val channel = owner.removeSuffix(" - Topic").removeSuffix("VEVO").trim()
            val title = officialNoise.replace(rawTitle, "").trim()
            if (owner.endsWith(" - Topic")) return title to channel
            val dash = title.indexOf(" - ")
            if (dash > 0) {
                val left = title.substring(0, dash).trim()
                val right = title.substring(dash + 3).trim()
                if (right.isNotBlank()) return right to left
            }
            return title.ifBlank { rawTitle } to channel
        }

        /** ISO-8601 duration like PT1H2M3S → milliseconds. */
        fun parseIsoDuration(value: String): Long {
            val m = Regex("""P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""").find(value) ?: return 0L
            val (d, h, min, s) = m.destructured
            return (((d.toLongOrNull() ?: 0) * 24 + (h.toLongOrNull() ?: 0)) * 3600 +
                (min.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)) * 1000L
        }
    }
}

class YouTubeNotConnected : Exception("Connect YouTube Music first.")
class YouTubeSignInCancelled : Exception("Google sign-in was cancelled.")
class YouTubeApiException(val status: Int, message: String) : Exception(message)

/** Awaits a Play services [Task] without the extra coroutines-play-services dependency. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
