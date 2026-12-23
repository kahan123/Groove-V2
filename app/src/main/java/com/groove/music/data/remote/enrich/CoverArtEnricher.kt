package com.groove.music.data.remote.enrich

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class EnrichedTrackMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val artworkUrl: String? = null,
)

@Singleton
class CoverArtEnricher @Inject constructor(
    private val httpClient: HttpClient,
    private val json: Json,
) {
    suspend fun lookupMetadata(title: String, artist: String): Result<EnrichedTrackMetadata> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = "$title $artist".replace("_", " ").trim()
                val encoded = URLEncoder.encode(query, "UTF-8")
                val raw: String = httpClient
                    .get("https://itunes.apple.com/search?term=$encoded&entity=song&limit=3")
                    .body()
                val root = json.parseToJsonElement(raw).jsonObject
                val first = root["results"]?.jsonArray?.firstOrNull() as? JsonObject
                    ?: error("No artwork match found for \"$query\"")
                val art100 = first["artworkUrl100"]?.jsonPrimitive?.contentOrNull
                val highRes = art100?.replace("100x100bb", "600x600bb")
                EnrichedTrackMetadata(
                    title = first["trackName"]?.jsonPrimitive?.contentOrNull,
                    artist = first["artistName"]?.jsonPrimitive?.contentOrNull,
                    album = first["collectionName"]?.jsonPrimitive?.contentOrNull,
                    artworkUrl = highRes,
                )
            }
        }
}
