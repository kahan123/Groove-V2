package com.groove.music.data.remote.innertube

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import javax.inject.Singleton

/** The country whose music Home and the charts show: the one you chose, or else the phone's own. */
object Region {
    @Volatile var chosen: String = ""
    @Volatile var phone: String = ""
    val now: String get() = chosen.ifBlank { phone }.ifBlank { "US" }

    fun readPhone(context: android.content.Context) {
        val tel = context.getSystemService(android.telephony.TelephonyManager::class.java)
        phone = listOf(tel?.simCountryIso, tel?.networkCountryIso, java.util.Locale.getDefault().country)
            .firstOrNull { it?.length == 2 }?.uppercase().orEmpty()
    }
}

@Singleton
class InnerTubeClient @Inject constructor(
    private val httpClient: HttpClient,
    private val json: Json,
) {
    private fun buildContext() = buildJsonObject {
        putJsonObject("client") {
            put("clientName", CLIENT_NAME)
            put("clientVersion", CLIENT_VERSION)
            put("hl", "en")
            put("gl", Region.now)
            put("platform", "DESKTOP")
        }
        putJsonObject("user") {
            put("lockedSafetyMode", false)
        }
    }

    suspend fun browse(browseId: String, params: String? = null): JsonObject {
        val body = buildJsonObject {
            put("context", buildContext())
            put("browseId", browseId)
            if (!params.isNullOrBlank()) {
                put("params", params)
            }
        }
        return postEndpoint("browse", body)
    }

    /** Next page of a browse result (long playlists come back 100 songs at a time). */
    suspend fun browseContinuation(token: String): JsonObject {
        val body = buildJsonObject {
            put("context", buildContext())
            put("continuation", token)
        }
        return postEndpoint("browse", body)
    }

    suspend fun search(query: String, params: String? = null): JsonObject {
        val body = buildJsonObject {
            put("context", buildContext())
            put("query", query)
            if (!params.isNullOrBlank()) {
                put("params", params)
            }
        }
        return postEndpoint("search", body)
    }

    suspend fun searchSuggestions(input: String): JsonObject {
        val body = buildJsonObject {
            put("context", buildContext())
            put("input", input)
        }
        return postEndpoint("music/get_search_suggestions", body)
    }

    suspend fun next(videoId: String, playlistId: String? = null): JsonObject {
        val body = buildJsonObject {
            put("context", buildContext())
            put("videoId", videoId)
            if (!playlistId.isNullOrBlank()) {
                put("playlistId", playlistId)
            }
            put("enablePersistentPlaylistPanel", true)
            put("isAudioOnly", true)
        }
        return postEndpoint("next", body)
    }

    /**
     * The YouTube (not Music) watch-next response as text, which carries the "most replayed"
     * heatmap markers for a video.
     */
    suspend fun watchNextText(videoId: String): String =
        httpClient.post("https://www.youtube.com/youtubei/v1/next?prettyPrint=false") {
            contentType(ContentType.Application.Json)
            header("Origin", "https://www.youtube.com")
            header("Referer", "https://www.youtube.com/")
            header("User-Agent", USER_AGENT)
            setBody(
                buildJsonObject {
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", "WEB")
                            put("clientVersion", "2.20261201.00.00")
                            put("hl", "en")
                            put("gl", "US")
                        }
                    }
                    put("videoId", videoId)
                }.toString()
            )
        }.body()

    private suspend fun postEndpoint(endpoint: String, payload: JsonObject): JsonObject {
        val rawText: String = httpClient.post("$BASE_URL/$endpoint?prettyPrint=false") {
            contentType(ContentType.Application.Json)
            header("X-Goog-Api-Format", "1")
            header("X-Origin", ORIGIN)
            header("Origin", ORIGIN)
            header("Referer", "$ORIGIN/")
            header("User-Agent", USER_AGENT)
            setBody(payload.toString())
        }.body()
        return json.parseToJsonElement(rawText) as JsonObject
    }

    companion object {
        private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
        private const val ORIGIN = "https://music.youtube.com"
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = "1.20261126.01.00"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
