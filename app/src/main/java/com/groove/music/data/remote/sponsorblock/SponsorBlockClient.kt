package com.groove.music.data.remote.sponsorblock

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class SponsorSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String,
)

@Singleton
class SponsorBlockClient @Inject constructor(
    private val httpClient: HttpClient,
    private val json: Json,
) {
    private val segmentCache = ConcurrentHashMap<String, List<SponsorSegment>>()

    suspend fun getSkipSegments(videoId: String): List<SponsorSegment> = withContext(Dispatchers.IO) {
        if (videoId.isBlank() || videoId.startsWith("local_")) return@withContext emptyList()
        segmentCache[videoId]?.let { return@withContext it }

        val fetched = runCatching {
            val encodedId = URLEncoder.encode(videoId, "UTF-8")
            val encodedCats = URLEncoder.encode("""["sponsor","intro","outro","music_offtopic"]""", "UTF-8")
            val url =
                "https://sponsor.ajay.app/api/skipSegments?videoID=$encodedId&categories=$encodedCats"
            val raw: String = httpClient.get(url).body()
            val arr = json.parseToJsonElement(raw) as? JsonArray ?: JsonArray(emptyList())
            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val seg = obj["segment"]?.jsonArray ?: return@mapNotNull null
                val startSec = seg.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val endSec = seg.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val cat = obj["category"]?.jsonPrimitive?.contentOrNull ?: "non-music"
                if (endSec > startSec + 1.0) {
                    SponsorSegment(
                        startMs = (startSec * 1000.0).toLong(),
                        endMs = (endSec * 1000.0).toLong(),
                        category = cat,
                    )
                } else {
                    null
                }
            }
        }.getOrDefault(emptyList())

        if (segmentCache.size >= 300) {
            segmentCache.clear()
        }
        segmentCache[videoId] = fetched
        fetched
    }
}
