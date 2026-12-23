package com.groove.music.water

import com.groove.music.data.remote.dto.PublicPlaylistDto
import com.groove.music.domain.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** The app's own things, written the way the Water screens read them (desktop/electron/types.ts). */
internal const val WATER_HOME = "https://water.groove.app/"

internal fun obj(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }
internal fun <T> Iterable<T>.arr(f: (T) -> Any?) = JSONArray().also { a -> forEach { a.put(f(it) ?: JSONObject.NULL) } }
internal fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** Covers kept on the phone can't be opened by a page, so they're served to it. */
private fun art(u: String?): String? = when {
    u == null -> null
    u.startsWith("content:") || u.startsWith("file:") || u.startsWith("/") -> "${WATER_HOME}art?u=${URLEncoder.encode(u, "UTF-8")}"
    else -> u
}

internal fun Track.json(): JSONObject = obj(
    "id" to id, "title" to title, "artist" to artist, "artistId" to artistId, "album" to album, "albumId" to albumId,
    "durationMs" to durationMs, "artworkUrl" to art(artworkUrl), "sourceType" to sourceType.name, "localPath" to localUri,
    "streamQuality" to obj("codec" to streamQuality.codec, "bitrateKbps" to streamQuality.bitrateKbps, "isLossless" to streamQuality.isLossless),
    "addedAt" to addedAt, "albumAudioOf" to albumAudioOf, "musicVideoOf" to musicVideoOf, "key" to jamKey,
)

internal fun JSONObject.track(): Track {
    val a = text("artworkUrl")
    return Track(
        id = getString("id"), title = optString("title"), artist = optString("artist"), artistId = text("artistId"), album = text("album"), albumId = text("albumId"),
        durationMs = optLong("durationMs"),
        artworkUrl = if (a?.startsWith("${WATER_HOME}art?u=") == true) java.net.URLDecoder.decode(a.substringAfter("?u="), "UTF-8") else a,
        sourceType = runCatching { AudioSourceType.valueOf(optString("sourceType")) }.getOrDefault(AudioSourceType.STREAM),
        localUri = text("localPath"), addedAt = optLong("addedAt"), albumAudioOf = text("albumAudioOf"), musicVideoOf = text("musicVideoOf"), jamKey = text("key"),
    )
}
internal fun JSONArray.tracks() = objects().map { it.track() }

internal fun Playlist.json(): JSONObject = obj(
    "id" to id, "name" to name, "description" to description, "artworkUrl" to art(artworkUrl), "collageArtworkUrls" to collageArtworkUrls.arr { art(it) },
    "isLocal" to isLocal, "isEditable" to isEditable, "browseId" to browseId, "tracks" to tracks.arr { it.json() }, "createdAt" to createdAt, "updatedAt" to updatedAt,
    "sourceProvider" to source?.provider, "sourceId" to source?.id, "sourceUrl" to source?.url, "lastSyncedAt" to lastSyncedAt.takeIf { it > 0 },
)

internal fun BrowseItem.json(): JSONObject = when (this) {
    is BrowseItem.TrackItem -> obj("kind" to "track", "track" to track.json())
    is BrowseItem.AlbumItem -> obj("kind" to "album", "browseId" to album.browseId)
    is BrowseItem.ArtistItem -> obj("kind" to "artist", "browseId" to artist.browseId)
    is BrowseItem.PlaylistItem -> obj("kind" to "playlist", "browseId" to (playlist.browseId ?: playlist.id))
    is BrowseItem.MoodCategoryItem -> obj("kind" to "category", "browseId" to category.browseId, "params" to category.params)
}.put("id", id).put("title", title).put("subtitle", if (this is BrowseItem.AlbumItem) listOfNotNull(album.artist, album.year).filter { it.isNotBlank() }.joinToString(", ") else subtitle).put("artworkUrl", artworkUrl ?: JSONObject.NULL)

internal fun HomeShelf.json(): JSONObject = obj("id" to id, "title" to title, "items" to items.arr { it.json() })

internal fun AudioFxSettings.json(): JSONObject = obj(
    "eqEnabled" to enabled, "fiveBandMode" to false, "eqPreset" to preset.name, "tenBandEq" to tenBandLevelsDb.arr { it.toDouble() },
    "bassBoostPercent" to bassBoostStrength / 10, "playbackSpeed" to playbackSpeed.toDouble(), "playbackPitch" to playbackPitch.toDouble(), "reverbPreset" to reverbPreset.name,
    "loudnessNormalize" to loudnessNormalize, "vocalReduceEnabled" to vocalReduceEnabled, "spatialOrbitEnabled" to spatialOrbitEnabled, "spatialOrbitRateHz" to spatialOrbitRateHz.toDouble(),
    "stereoWidth" to stereoWidth.toDouble(), "matchedHeadphoneName" to matchedHeadphoneName,
)
internal fun AudioFxSettings.with(j: JSONObject): AudioFxSettings = copy(
    enabled = j.optBoolean("eqEnabled", enabled),
    preset = runCatching { EqualizerPreset.valueOf(j.optString("eqPreset")) }.getOrDefault(preset),
    tenBandLevelsDb = j.optJSONArray("tenBandEq")?.let { a -> List(10) { a.optDouble(it, 0.0).toFloat() } } ?: tenBandLevelsDb,
    bassBoostStrength = (j.optDouble("bassBoostPercent", bassBoostStrength / 10.0) * 10).toInt().coerceIn(0, 1000),
    playbackSpeed = j.optDouble("playbackSpeed", playbackSpeed.toDouble()).toFloat().coerceIn(0.5f, 2f),
    playbackPitch = j.optDouble("playbackPitch", playbackPitch.toDouble()).toFloat().coerceIn(0.5f, 2f),
    reverbPreset = runCatching { ReverbPreset.valueOf(j.optString("reverbPreset")) }.getOrDefault(reverbPreset),
    loudnessNormalize = j.optBoolean("loudnessNormalize", loudnessNormalize),
    vocalReduceEnabled = j.optBoolean("vocalReduceEnabled", vocalReduceEnabled),
    spatialOrbitEnabled = j.optBoolean("spatialOrbitEnabled", spatialOrbitEnabled),
    spatialOrbitRateHz = j.optDouble("spatialOrbitRateHz", spatialOrbitRateHz.toDouble()).toFloat(),
    stereoWidth = j.optDouble("stereoWidth", stereoWidth.toDouble()).toFloat(),
    matchedHeadphoneName = null,
)

internal fun UserSettings.json(fx: AudioFxSettings): JSONObject = obj(
    "sponsorBlockEnabled" to sponsorBlockEnabled, "autoRadioEnabled" to autoRadioEnabled, "smartQueueEnabled" to smartQueueEnabled, "skipSilenceEnabled" to skipSilenceEnabled,
    "gaplessEnabled" to gaplessEnabled, "liveVisualizerEnabled" to liveVisualizerEnabled, "perTrackMemoryEnabled" to perTrackMemoryEnabled, "preferAlbumAudio" to preferAlbumAudio,
    "aiEnabled" to aiEnabled, "aiDjEnabled" to aiDjEnabled, "incognitoModeEnabled" to incognitoModeEnabled, "vinylModePreferred" to false, "autoCacheLikedWifi" to autoCacheLikedWifi,
    "autoCacheRepeatWifi" to autoCacheRepeatWifi, "qualityPreference" to qualityPreference.name, "crossfadeSeconds" to crossfadeSeconds, "sleepFadeSeconds" to sleepFadeSeconds,
    "themePack" to themePack.name, "deviceEqProfiles" to JSONObject(), "scannedFolders" to JSONArray(), "minimizeToTray" to true, "region" to region, "djMix" to djMix, "audioFx" to fx.json(),
)

/** The room as the server tells it; the screens know that shape. */
internal fun JamRoomState.json(): JSONObject = JSONObject(json ?: "{}")

internal fun AdminBroadcastMessage.json(): JSONObject = obj(
    "id" to id, "title" to title, "body" to body, "severity" to if (type == "alert") "urgent" else if (type == "update") "feature" else type,
    "active" to active, "dismissible" to dismissible, "isDirect" to isDirect, "createdAt" to createdAt,
)
internal fun SavedAlbum.json(): JSONObject = obj("id" to id, "title" to title, "artist" to artist, "artworkUrl" to artworkUrl, "year" to year, "addedAt" to addedAt)
internal fun LibraryFolder.json(): JSONObject = obj("id" to id, "name" to name, "playlistIds" to playlistIds.arr { it }, "updatedAt" to updatedAt)

internal fun PublicPlaylistDto.json(): JSONObject = obj(
    "publicId" to publicId, "playlistId" to playlistId, "name" to name, "description" to description, "ownerName" to ownerName, "artworkUrl" to artworkUrl, "previewArt" to previewArt.arr { it },
    "trackCount" to trackCount, "steals" to steals, "updatedAt" to updatedAt, "isMine" to isMine, "trophies" to trophies, "remixes" to remixes,
    "tracks" to tracks.arr { it.toDomain().json() }, "remixOf" to remixOf?.let { obj("publicId" to it.publicId, "name" to it.name, "ownerName" to it.ownerName) }, "remixList" to remixList.arr { it.json() },
)
