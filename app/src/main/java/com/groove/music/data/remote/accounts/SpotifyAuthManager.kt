package com.groove.music.data.remote.accounts

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.groove.music.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

data class SpotifyConnection(val isConnected: Boolean = false, val displayName: String? = null)

/**
 * Spotify sign-in with Authorization Code + PKCE (no client secret in the app).
 *
 * The browser returns to `<applicationId>://oauth/spotify`; MainActivity hands that link to
 * [consumeRedirect]. Tokens are kept in [SecureStore] and refreshed automatically.
 */
@Singleton
class SpotifyAuthManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val secureStore: SecureStore,
) {
    enum class Purpose { SIGN_IN, CONNECT }

    data class Redirect(val code: String, val codeVerifier: String, val purpose: Purpose)

    private val _configVersion = MutableStateFlow(0)
    val configVersion: StateFlow<Int> = _configVersion.asStateFlow()

    val customClientId: String?
        get() = secureStore.getPlain(KEY_CUSTOM_CLIENT_ID)?.trim()?.takeIf { it.isNotBlank() }

    val effectiveClientId: String
        get() = customClientId
            ?: BuildConfig.SPOTIFY_CLIENT_ID.trim().takeIf { it.isNotBlank() }
            ?: secureStore.getPlain(KEY_SERVER_CLIENT_ID)?.trim().orEmpty()

    val isUsingCustomClientId: Boolean
        get() = customClientId != null

    val isConfigured: Boolean get() = effectiveClientId.isNotBlank()
    val redirectUri: String get() = "${BuildConfig.APPLICATION_ID}://oauth/spotify"

    private val _connection = MutableStateFlow(loadConnection())
    val connection: StateFlow<SpotifyConnection> = _connection.asStateFlow()

    private val refreshMutex = Mutex()

    fun setCustomClientId(clientId: String?) {
        val cleaned = clientId?.trim()?.takeIf { it.isNotBlank() }
        if (cleaned == null) {
            secureStore.remove(KEY_CUSTOM_CLIENT_ID)
        } else {
            secureStore.putPlain(KEY_CUSTOM_CLIENT_ID, cleaned)
        }
        _configVersion.value++
    }

    fun cacheServerClientId(clientId: String?) {
        val cleaned = clientId?.trim()?.takeIf { it.isNotBlank() } ?: return
        if (secureStore.getPlain(KEY_SERVER_CLIENT_ID) != cleaned) {
            secureStore.putPlain(KEY_SERVER_CLIENT_ID, cleaned)
            _configVersion.value++
        }
    }

    /** Opens Spotify's consent page in a Custom Tab. */
    fun launchAuthorization(activityContext: Context, purpose: Purpose): Result<Unit> = runCatching {
        val clientId = effectiveClientId
        check(clientId.isNotBlank()) { "Add a Spotify Client ID first to connect your Spotify account." }
        val verifier = randomUrlSafe(64)
        val state = randomUrlSafe(16)
        secureStore.putString(KEY_PENDING_VERIFIER, verifier)
        secureStore.putPlain(KEY_PENDING_STATE, state)
        secureStore.putPlain(KEY_PENDING_PURPOSE, purpose.name)
        secureStore.putPlain(KEY_PENDING_CLIENT_ID, clientId)

        val uri = Uri.parse(AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challengeFor(verifier))
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build()
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activityContext, uri)
        } catch (_: ActivityNotFoundException) {
            activityContext.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun isSpotifyRedirect(uri: Uri?): Boolean =
        uri != null && uri.scheme == BuildConfig.APPLICATION_ID && uri.host == "oauth" && uri.path == "/spotify"

    /** Validates the browser's return link and hands back the one-time code. */
    fun consumeRedirect(uri: Uri): Result<Redirect> = runCatching {
        val expectedState = secureStore.getPlain(KEY_PENDING_STATE)
        val verifier = secureStore.getString(KEY_PENDING_VERIFIER)
        val purpose = secureStore.getPlain(KEY_PENDING_PURPOSE)
            ?.let { runCatching { Purpose.valueOf(it) }.getOrNull() } ?: Purpose.CONNECT
        secureStore.remove(KEY_PENDING_STATE, KEY_PENDING_VERIFIER, KEY_PENDING_PURPOSE)

        uri.getQueryParameter("error")?.let { err ->
            error(if (err == "access_denied") "Spotify sign-in was cancelled." else "Spotify sign-in failed ($err).")
        }
        val code = uri.getQueryParameter("code") ?: error("Spotify didn't return a sign-in code.")
        if (expectedState == null || verifier == null || uri.getQueryParameter("state") != expectedState) {
            error("This Spotify sign-in link has expired. Please try again.")
        }
        Redirect(code, verifier, purpose)
    }

    /** Exchanges the code directly with Spotify (used when connecting for import or custom Client ID). */
    suspend fun exchangeCode(code: String, codeVerifier: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clientId = secureStore.getPlain(KEY_PENDING_CLIENT_ID)?.takeIf { it.isNotBlank() }
                ?: effectiveClientId
            check(clientId.isNotBlank()) { "Missing Spotify Client ID." }
            val body = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", redirectUri)
                .add("client_id", clientId)
                .add("code_verifier", codeVerifier)
                .build()
            val tokens = postToken(body)
            saveTokens(
                accessToken = tokens.string("access_token") ?: error("Spotify returned no token."),
                refreshToken = tokens.string("refresh_token"),
                expiresInSec = tokens["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L,
            )
            secureStore.putPlain(KEY_ACTIVE_CLIENT_ID, clientId)
        }
    }

    fun saveTokens(accessToken: String, refreshToken: String?, expiresInSec: Long) {
        secureStore.putString(KEY_ACCESS, accessToken)
        if (!refreshToken.isNullOrBlank()) secureStore.putString(KEY_REFRESH, refreshToken)
        secureStore.putPlain(KEY_EXPIRES_AT, (System.currentTimeMillis() + expiresInSec * 1000L).toString())
        _connection.value = _connection.value.copy(isConnected = true)
    }

    fun setDisplayName(name: String?) {
        secureStore.putPlain(KEY_NAME, name)
        _connection.value = _connection.value.copy(displayName = name)
    }

    /** A valid access token, refreshing it when it is about to expire; null when not connected. */
    suspend fun accessToken(forceRefresh: Boolean = false): String? = refreshMutex.withLock {
        val access = secureStore.getString(KEY_ACCESS)
        val expiresAt = secureStore.getPlain(KEY_EXPIRES_AT)?.toLongOrNull() ?: 0L
        if (!forceRefresh && access != null && System.currentTimeMillis() < expiresAt - 60_000L) return access

        val refresh = secureStore.getString(KEY_REFRESH) ?: return null.also {
            if (access == null) disconnect()
        }
        val outcome = withContext(Dispatchers.IO) {
            val clientId = secureStore.getPlain(KEY_ACTIVE_CLIENT_ID)?.takeIf { it.isNotBlank() }
                ?: effectiveClientId
            runCatching {
                postToken(
                    FormBody.Builder()
                        .add("grant_type", "refresh_token")
                        .add("refresh_token", refresh)
                        .add("client_id", clientId)
                        .build()
                )
            }
        }
        val tokens = outcome.getOrElse { err ->
            if (err is SpotifyTokenRejected) disconnect()
            return null
        }
        val newAccess = tokens.string("access_token") ?: return null
        saveTokens(
            accessToken = newAccess,
            refreshToken = tokens.string("refresh_token") ?: refresh,
            expiresInSec = tokens["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L,
        )
        newAccess
    }

    fun disconnect() {
        secureStore.remove(KEY_ACCESS, KEY_REFRESH, KEY_EXPIRES_AT, KEY_NAME)
        _connection.value = SpotifyConnection()
    }

    private fun postToken(body: FormBody): JsonObject {
        val request = Request.Builder().url(TOKEN_URL).post(body).build()
        okHttpClient.newCall(request).execute().use { resp ->
            val raw = resp.body.string()
            val parsed = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            if (!resp.isSuccessful || parsed == null) {
                if (parsed?.string("error") == "invalid_grant") throw SpotifyTokenRejected()
                error("Spotify sign-in failed (${resp.code}).")
            }
            return parsed
        }
    }

    private fun loadConnection(): SpotifyConnection {
        val connected = secureStore.getPlain(KEY_EXPIRES_AT) != null && secureStore.getString(KEY_REFRESH) != null
        return SpotifyConnection(isConnected = connected, displayName = if (connected) secureStore.getPlain(KEY_NAME) else null)
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content

    private class SpotifyTokenRejected : Exception("Spotify access was removed.")

    private companion object {
        const val AUTHORIZE_URL = "https://accounts.spotify.com/authorize"
        const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        const val SCOPES = "playlist-read-private playlist-read-collaborative user-library-read user-read-email user-read-private"

        const val KEY_ACCESS = "spotify_access"
        const val KEY_REFRESH = "spotify_refresh"
        const val KEY_EXPIRES_AT = "spotify_expires_at"
        const val KEY_NAME = "spotify_name"
        const val KEY_PENDING_VERIFIER = "spotify_pending_verifier"
        const val KEY_PENDING_STATE = "spotify_pending_state"
        const val KEY_PENDING_PURPOSE = "spotify_pending_purpose"
        const val KEY_CUSTOM_CLIENT_ID = "spotify_custom_client_id"
        const val KEY_SERVER_CLIENT_ID = "spotify_server_client_id"
        const val KEY_PENDING_CLIENT_ID = "spotify_pending_client_id"
        const val KEY_ACTIVE_CLIENT_ID = "spotify_active_client_id"

        private val random = SecureRandom()

        fun randomUrlSafe(bytes: Int): String {
            val buf = ByteArray(bytes).also(random::nextBytes)
            return Base64.encodeToString(buf, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }

        fun challengeFor(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }
    }
}
