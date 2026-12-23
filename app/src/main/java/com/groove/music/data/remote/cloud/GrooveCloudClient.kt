package com.groove.music.data.remote.cloud

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import com.groove.music.BuildConfig
import com.groove.music.data.remote.dto.AdminBroadcastMessageDto
import com.groove.music.data.remote.dto.AdminMessageCreateRequestDto
import com.groove.music.data.remote.dto.AdminMessageMutationResponseDto
import com.groove.music.data.remote.dto.AdminMessageToggleRequestDto
import com.groove.music.data.remote.dto.AdminOverviewResponseDto
import com.groove.music.data.remote.dto.AdminUserDetailResponseDto
import com.groove.music.data.remote.dto.ApiErrorDto
import com.groove.music.data.remote.dto.AppVersionInfoDto
import com.groove.music.data.remote.dto.AuthResponseDto
import com.groove.music.data.remote.dto.CloudActivityBatchRequestDto
import com.groove.music.data.remote.dto.CloudActivityBatchResponseDto
import com.groove.music.data.remote.dto.CloudActivityEventDto
import com.groove.music.data.remote.dto.CloudHistoryStatsDto
import com.groove.music.data.remote.dto.CloudPlayEventDto
import com.groove.music.data.remote.dto.CloudTrackDto
import com.groove.music.data.remote.dto.CloudVaultDto
import com.groove.music.data.remote.dto.CollaborativeAddTrackDto
import com.groove.music.data.remote.dto.LoginRequestDto
import com.groove.music.data.remote.dto.MeResponseDto
import com.groove.music.data.remote.dto.OAuthSignInRequestDto
import com.groove.music.data.remote.dto.OAuthSignInResponseDto
import com.groove.music.data.remote.dto.RegisterRequestDto
import com.groove.music.data.remote.dto.SharePlaylistRequestDto
import com.groove.music.data.remote.dto.SharePlaylistResponseDto
import com.groove.music.data.remote.dto.SharedPlaylistDocDto
import com.groove.music.data.remote.dto.SonicBlendRequestDto
import com.groove.music.data.remote.dto.SonicBlendResponseDto
import com.groove.music.data.remote.dto.SyncPutResponseDto
import com.groove.music.data.remote.dto.UpdateAccountRequestDto
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GrooveCloudClient @Inject constructor(
    private val httpClient: HttpClient,
    private val json: Json,
    private val okHttpClient: okhttp3.OkHttpClient,
) {
    /** Groove AI answers can take up to a minute on the server. */
    private val aiHttp: HttpClient by lazy {
        HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
            engine {
                preconfigured = okHttpClient.newBuilder()
                    .readTimeout(75, java.util.concurrent.TimeUnit.SECONDS)
                    .callTimeout(80, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            }
        }
    }

    /** Friends, profiles, messages, notifications and followed artists (the social service, via the main API). */
    suspend fun social(
        token: String,
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: kotlinx.serialization.json.JsonObject? = null,
        deviceId: String? = null,
    ): Result<kotlinx.serialization.json.JsonObject> = withContext(Dispatchers.IO) {
        runCatching {
            require(Regex("^/api/(friends|profile|messages|notifications|artists|hooks|community|blend|jam|history|lyrics|activity|admin|share/playlist|auth/reset|auth/me)$").matches(path)) { "Unknown request" }
            val resp = if (method == "GET") {
                httpClient.get("$baseUrl$path") {
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                    params.forEach { (k, v) -> parameter(k, v) }
                }
            } else {
                httpClient.request("$baseUrl$path") {
                    this.method = io.ktor.http.HttpMethod.parse(method)
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                    params.forEach { (k, v) -> parameter(k, v) }
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body ?: kotlinx.serialization.json.JsonObject(emptyMap())))
                }
            }
            parseOrThrow<kotlinx.serialization.json.JsonObject>(resp)
        }
    }

    /** Reads Groove AI state (credits, chat history). */
    suspend fun aiGet(token: String, task: String, deviceId: String? = null): Result<kotlinx.serialization.json.JsonObject> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = aiHttp.get("$baseUrl/api/ai") {
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                    parameter("task", task)
                }
                parseOrThrow<kotlinx.serialization.json.JsonObject>(resp)
            }
        }

    // ---------------------------------------------------------------- public playlists and steals
    suspend fun publicPlaylists(token: String?, q: String, sort: String): Result<com.groove.music.data.remote.dto.PublicPlaylistListDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.get("$baseUrl/api/share/playlist") {
                    applyGrooveHeaders(token = token, deviceId = null)
                    parameter("public", "1")
                    parameter("q", q)
                    parameter("sort", sort)
                }
                parseOrThrow<com.groove.music.data.remote.dto.PublicPlaylistListDto>(resp)
            }
        }

    suspend fun publicPlaylist(token: String?, publicId: String): Result<com.groove.music.data.remote.dto.PublicPlaylistDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.get("$baseUrl/api/share/playlist") {
                    applyGrooveHeaders(token = token, deviceId = null)
                    parameter("publicId", publicId)
                }
                parseOrThrow<com.groove.music.data.remote.dto.PublicPlaylistDto>(resp)
            }
        }

    suspend fun myPublicPlaylists(token: String): Result<com.groove.music.data.remote.dto.PublicPlaylistListDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.get("$baseUrl/api/share/playlist") {
                    applyGrooveHeaders(token = token, deviceId = null)
                    parameter("mine", "1")
                }
                parseOrThrow<com.groove.music.data.remote.dto.PublicPlaylistListDto>(resp)
            }
        }

    /** publish / unpublish / steal. */
    suspend fun publicAction(token: String, body: kotlinx.serialization.json.JsonObject): Result<com.groove.music.data.remote.dto.PublicPlaylistDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.post("$baseUrl/api/share/playlist") {
                    applyGrooveHeaders(token = token, deviceId = null)
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body))
                }
                parseOrThrow<com.groove.music.data.remote.dto.PublicPlaylistDto>(resp)
            }
        }

    private val aiStreamHttp: okhttp3.OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .readTimeout(75, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /**
     * Groove AI chat, streamed: one JSON event per line while the reply is being written. A server
     * without streaming answers with one JSON reply; that comes through as a single "done" event.
     */
    fun aiChatStream(token: String, message: String, deviceId: String?): kotlinx.coroutines.flow.Flow<kotlinx.serialization.json.JsonObject> =
        kotlinx.coroutines.flow.flow {
            val payload = kotlinx.serialization.json.buildJsonObject {
                put("task", kotlinx.serialization.json.JsonPrimitive("chat"))
                put("message", kotlinx.serialization.json.JsonPrimitive(message))
                put("stream", kotlinx.serialization.json.JsonPrimitive(true))
            }
            val req = okhttp3.Request.Builder()
                .url("$baseUrl/api/ai?task=chat&stream=1")
                .post(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), payload).toRequestBody("application/json".toMediaType()))
                .header(HEADER_VERSION_CODE, BuildConfig.VERSION_CODE.toString())
                .header(HEADER_VERSION_NAME, BuildConfig.VERSION_NAME)
                .header("X-Groove-Platform", "android")
                .header("Accept", "application/x-ndjson")
                .header("Authorization", "Bearer $token")
                .apply { if (!deviceId.isNullOrBlank()) header(HEADER_DEVICE_ID, deviceId) }
                .build()
            val call = aiStreamHttp.newCall(req)
            try {
                call.execute().use { resp ->
                    val body = resp.body ?: error("Groove AI sent nothing")
                    if (!resp.isSuccessful) {
                        val raw = body.string()
                        error(runCatching { json.decodeFromString<ApiErrorDto>(raw).error }.getOrNull() ?: "Request failed (${resp.code})")
                    }
                    if (!resp.header("Content-Type").orEmpty().contains("ndjson")) {
                        val obj = json.parseToJsonElement(body.string()) as kotlinx.serialization.json.JsonObject
                        emit(kotlinx.serialization.json.JsonObject(obj + ("t" to kotlinx.serialization.json.JsonPrimitive("done"))))
                        return@use
                    }
                    val src = body.source()
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val line = src.readUtf8Line() ?: break
                        if (line.isBlank()) continue
                        val evt = runCatching { json.parseToJsonElement(line) as kotlinx.serialization.json.JsonObject }.getOrNull() ?: continue
                        emit(evt)
                    }
                }
            } finally {
                call.cancel()
            }
        }.flowOn(Dispatchers.IO)

    /** Runs a Groove AI task (Gemma on the server) and returns its JSON reply. */
    suspend fun ai(token: String, body: kotlinx.serialization.json.JsonObject, deviceId: String? = null): Result<kotlinx.serialization.json.JsonObject> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = aiHttp.post("$baseUrl/api/ai") {
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body))
                }
                parseOrThrow<kotlinx.serialization.json.JsonObject>(resp)
            }
        }

    private val baseUrl: String get() = ServerConfig.apiBase

    @kotlinx.serialization.Serializable
    private data class ServerConfigDto(val api: String? = null)

    /** Reads the website's config file; returns the server address it names, if any. */
    suspend fun fetchServerConfig(): String? = withContext(Dispatchers.IO) {
        for (url in ServerConfig.CONFIG_URLS) {
            val api = runCatching {
                json.decodeFromString<ServerConfigDto>(httpClient.get(url) { header("Cache-Control", "no-cache") }.bodyAsText()).api
            }.getOrNull()
            if (api != null && Regex("^https://[^\\s/]+").containsMatchIn(api)) return@withContext api.trimEnd('/')
        }
        null
    }

    private fun HttpRequestBuilder.applyGrooveHeaders(token: String?, deviceId: String?) {
        header(HEADER_VERSION_CODE, BuildConfig.VERSION_CODE.toString())
        header(HEADER_VERSION_NAME, BuildConfig.VERSION_NAME)
        header("X-Groove-Platform", "android")
        if (!deviceId.isNullOrBlank()) {
            header(HEADER_DEVICE_ID, deviceId)
        }
        if (!token.isNullOrBlank()) {
            header("Authorization", "Bearer $token")
        }
    }

    private suspend inline fun <reified T> parseOrThrow(response: HttpResponse): T {
        val raw = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val errMsg = runCatching { json.decodeFromString<ApiErrorDto>(raw).error }.getOrNull()
                ?: "Request failed (${response.status.value})"
            throw CloudHttpException(response.status.value, errMsg)
        }
        return json.decodeFromString<T>(raw)
    }

    suspend fun register(
        email: String,
        password: String,
        username: String,
        avatarIndex: Int,
        avatarColorArgb: Long,
        deviceId: String? = null,
    ): Result<AuthResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/auth/register") {
                applyGrooveHeaders(token = null, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(RegisterRequestDto(email, password, username, avatarIndex, avatarColorArgb, deviceId)))
            }
            parseOrThrow<AuthResponseDto>(resp)
        }
    }

    suspend fun login(
        email: String,
        password: String,
        deviceId: String? = null,
    ): Result<AuthResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/auth/login") {
                applyGrooveHeaders(token = null, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(LoginRequestDto(email, password, deviceId)))
            }
            parseOrThrow<AuthResponseDto>(resp)
        }
    }

    /**
     * Sign in (or, with [sessionToken], link) using Spotify or Google. Failures carry the HTTP status
     * in [CloudHttpException] so callers can tell "server not set up" from "rejected".
     */
    suspend fun oauthSignIn(
        request: OAuthSignInRequestDto,
        sessionToken: String? = null,
    ): Result<OAuthSignInResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/auth/oauth") {
                applyGrooveHeaders(token = sessionToken, deviceId = request.deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(request))
            }
            val raw = resp.bodyAsText()
            if (!resp.status.isSuccess()) {
                val msg = runCatching { json.decodeFromString<ApiErrorDto>(raw).error }.getOrNull()
                    ?: "Sign-in failed (${resp.status.value})"
                throw CloudHttpException(resp.status.value, msg)
            }
            json.decodeFromString<OAuthSignInResponseDto>(raw)
        }
    }

    /** Password reset: action "request" emails a 6-digit code, "confirm" sets the new password. */
    suspend fun passwordReset(request: com.groove.music.data.remote.dto.PasswordResetRequestDto): Result<com.groove.music.data.remote.dto.PasswordResetResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.post("$baseUrl/api/auth/reset") {
                    applyGrooveHeaders(token = null, deviceId = null)
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(request))
                }
                parseOrThrow<com.groove.music.data.remote.dto.PasswordResetResponseDto>(resp)
            }
        }

    suspend fun getMe(token: String, deviceId: String? = null): Result<MeResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.get("$baseUrl/api/auth/me") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
            }
            parseOrThrow<MeResponseDto>(resp)
        }
    }

    suspend fun updateAccount(
        token: String,
        username: String,
        avatarIndex: Int,
        avatarColorArgb: Long,
        deviceId: String? = null,
    ): Result<AuthResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.put("$baseUrl/api/auth/me") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(UpdateAccountRequestDto(username, avatarIndex, avatarColorArgb)))
            }
            val parsed = parseOrThrow<MeResponseDto>(resp)
            AuthResponseDto(token = token, user = parsed.user)
        }
    }

    suspend fun deleteAccount(token: String, deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.delete("$baseUrl/api/auth/me") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
            }
            if (!resp.status.isSuccess()) {
                val raw = resp.bodyAsText()
                error(runCatching { json.decodeFromString<ApiErrorDto>(raw).error }.getOrNull() ?: "Delete failed")
            }
        }
    }

    suspend fun pullVault(token: String?, deviceId: String? = null, since: Long = 0L): Result<CloudVaultDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.get("$baseUrl/api/sync/state" + if (since > 0) "?since=$since" else "") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
            }
            parseOrThrow<CloudVaultDto>(resp)
        }
    }

    suspend fun pushVault(
        token: String?,
        vault: String,
        deviceId: String? = null,
    ): Result<SyncPutResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.put("$baseUrl/api/sync/state") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(vault)
            }
            parseOrThrow<SyncPutResponseDto>(resp)
        }
    }

    /** Lyrics timing other listeners agreed on (offsetMs null until they agree). */
    suspend fun getLyricsOffset(token: String?, videoId: String, deviceId: String? = null): Result<com.groove.music.data.remote.dto.LyricsOffsetResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.get("$baseUrl/api/lyrics") {
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                    parameter("videoId", videoId)
                }
                parseOrThrow<com.groove.music.data.remote.dto.LyricsOffsetResponseDto>(resp)
            }
        }

    /** Shares your timing fix for a song (null withdraws it). */
    suspend fun submitLyricsOffset(token: String, videoId: String, offsetMs: Long?, deviceId: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.post("$baseUrl/api/lyrics") {
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(com.groove.music.data.remote.dto.LyricsOffsetRequestDto(videoId, offsetMs)))
                }
                if (!resp.status.isSuccess()) error("Lyrics timing not saved (${resp.status.value})")
            }
        }

    suspend fun logPlayEvent(
        token: String?,
        event: CloudPlayEventDto,
        deviceId: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/history") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(event))
            }
            if (!resp.status.isSuccess()) {
                error("History sync failed (${resp.status.value})")
            }
        }
    }

    suspend fun sendActivityBatch(
        token: String?,
        deviceId: String?,
        events: List<CloudActivityEventDto>,
    ): Result<CloudActivityBatchResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/activity") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(CloudActivityBatchRequestDto(events = events, deviceId = deviceId)))
            }
            parseOrThrow<CloudActivityBatchResponseDto>(resp)
        }
    }

    suspend fun fetchWrappedStats(token: String?, deviceId: String? = null): Result<CloudHistoryStatsDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = httpClient.get("$baseUrl/api/history") {
                    applyGrooveHeaders(token = token, deviceId = deviceId)
                }
                parseOrThrow<CloudHistoryStatsDto>(resp)
            }
        }

    suspend fun createShareLink(
        token: String?,
        playlist: Playlist,
        ownerName: String,
        deviceId: String? = null,
    ): Result<SharePlaylistResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/share/playlist") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        SharePlaylistRequestDto(
                            name = playlist.name,
                            description = playlist.description,
                            ownerName = ownerName,
                            artworkUrl = playlist.artworkUrl,
                            tracks = playlist.tracks.map { CloudTrackDto.fromDomain(it) },
                        )
                    )
                )
            }
            parseOrThrow<SharePlaylistResponseDto>(resp)
        }
    }

    suspend fun fetchSharedPlaylist(shareCode: String): Result<SharedPlaylistDocDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = java.net.URLEncoder.encode(shareCode.trim(), "UTF-8")
                val resp = httpClient.get("$baseUrl/api/share/playlist?code=$encoded")
                parseOrThrow<SharedPlaylistDocDto>(resp)
            }
        }

    suspend fun contributeToSharedPlaylist(
        token: String?,
        shareCode: String,
        track: Track,
        contributorName: String,
        deviceId: String? = null,
    ): Result<SharedPlaylistDocDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.put("$baseUrl/api/share/playlist") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        CollaborativeAddTrackDto(
                            code = shareCode.trim(),
                            track = CloudTrackDto.fromDomain(track),
                            contributorName = contributorName,
                        )
                    )
                )
            }
            parseOrThrow<SharedPlaylistDocDto>(resp)
        }
    }

    suspend fun generateSonicBlend(
        token: String,
        friendIdentifier: String,
        deviceId: String? = null,
    ): Result<SonicBlendResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/blend") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(SonicBlendRequestDto(friendIdentifier.trim())))
            }
            parseOrThrow<SonicBlendResponseDto>(resp)
        }
    }

    suspend fun fetchAdminOverview(
        token: String,
        deviceId: String? = null,
    ): Result<AdminOverviewResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.get("$baseUrl/api/admin") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                header("Cache-Control", "no-cache")
            }
            parseOrThrow<AdminOverviewResponseDto>(resp)
        }
    }

    suspend fun fetchAdminUserDetail(
        token: String,
        targetUserId: String,
        deviceId: String? = null,
    ): Result<AdminUserDetailResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = java.net.URLEncoder.encode(targetUserId, "UTF-8")
            val resp = httpClient.get("$baseUrl/api/admin?userId=$encoded") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                header("Cache-Control", "no-cache")
            }
            parseOrThrow<AdminUserDetailResponseDto>(resp)
        }
    }

    suspend fun createAdminMessage(
        token: String,
        title: String,
        body: String,
        type: String = "info",
        active: Boolean = true,
        dismissible: Boolean = true,
        targetUserId: String? = null,
        targetEmail: String? = null,
        targetHandle: String? = null,
        deviceId: String? = null,
    ): Result<List<AdminBroadcastMessageDto>> = withContext(Dispatchers.IO) {
        runCatching {
            val sev = when (type.lowercase()) {
                "alert", "urgent" -> "urgent"
                "update", "feature" -> "feature"
                "warning" -> "warning"
                else -> "info"
            }
            val resp = httpClient.post("$baseUrl/api/admin") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        AdminMessageCreateRequestDto(
                            title = title,
                            body = body,
                            type = type,
                            severity = sev,
                            active = active,
                            dismissible = dismissible,
                            targetUserId = targetUserId?.trim()?.takeIf { it.isNotBlank() },
                            targetEmail = targetEmail?.trim()?.takeIf { it.isNotBlank() },
                            targetHandle = targetHandle?.trim()?.takeIf { it.isNotBlank() },
                        )
                    )
                )
            }
            parseOrThrow<AdminMessageMutationResponseDto>(resp).messages
        }
    }

    suspend fun toggleAdminMessage(
        token: String,
        messageId: String,
        active: Boolean,
        deviceId: String? = null,
    ): Result<List<AdminBroadcastMessageDto>> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.post("$baseUrl/api/admin") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(AdminMessageToggleRequestDto(messageId = messageId, id = messageId, active = active)))
            }
            parseOrThrow<AdminMessageMutationResponseDto>(resp).messages
        }
    }

    suspend fun deleteAdminMessage(
        token: String,
        messageId: String,
        deviceId: String? = null,
    ): Result<List<AdminBroadcastMessageDto>> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = java.net.URLEncoder.encode(messageId.trim(), "UTF-8")
            val resp = httpClient.delete("$baseUrl/api/admin?messageId=$encoded") {
                applyGrooveHeaders(token = token, deviceId = deviceId)
            }
            parseOrThrow<AdminMessageMutationResponseDto>(resp).messages
        }
    }

    suspend fun fetchOAuthConfig(): Result<com.groove.music.data.remote.dto.CloudOAuthConfigDto> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = httpClient.get("$baseUrl/api/auth/oauth") {
                applyGrooveHeaders(token = null, deviceId = null)
            }
            parseOrThrow<com.groove.music.data.remote.dto.CloudOAuthConfigDto>(resp)
        }
    }

    suspend fun fetchLatestAppVersion(
        token: String? = null,
        deviceId: String? = null,
    ): Result<AppVersionInfoDto> = withContext(Dispatchers.IO) {
        runCatching {
            val ts = System.currentTimeMillis()
            val apiResult = runCatching {
                parseOrThrow<AppVersionInfoDto>(
                    httpClient.get("$baseUrl/api/version?t=$ts") {
                        applyGrooveHeaders(token = token, deviceId = deviceId)
                        header("Cache-Control", "no-cache")
                    }
                )
            }.getOrNull()

            val webResult = runCatching {
                parseOrThrow<AppVersionInfoDto>(
                    httpClient.get("${ServerConfig.WEBSITE}/api/version?t=$ts") {
                        applyGrooveHeaders(token = null, deviceId = deviceId)
                        header("Cache-Control", "no-cache")
                    }
                )
            }.getOrNull()

            val best = listOfNotNull(apiResult, webResult)
                .maxByOrNull { it.latestVersionCode }
                ?: error("Unable to reach update server")
            best.copy(activeMessages = apiResult?.activeMessages ?: best.activeMessages)
        }
    }

    private companion object {
        const val HEADER_VERSION_CODE = "X-Groove-Version-Code"
        const val HEADER_VERSION_NAME = "X-Groove-Version-Name"
        const val HEADER_DEVICE_ID = "X-Groove-Device-Id"
    }
}

/** A Groove server error with its HTTP status. */
class CloudHttpException(val status: Int, message: String) : Exception(message)
