package com.groove.music.domain.model

enum class AudioSourceType {
    STREAM,
    LOCAL,
}

data class AudioQualityInfo(
    val codec: String,
    val bitrateKbps: Int,
    val isLossless: Boolean = false,
    val sourceLabel: String = "",
) {
    val badgeText: String
        get() = buildString {
            append(codec.uppercase())
            if (bitrateKbps > 0) {
                append(" ")
                append(bitrateKbps)
                append("kbps")
            }
            if (sourceLabel.isNotBlank()) {
                append(" ")
                append(sourceLabel)
            }
        }.trim()

    companion object {
        val DefaultStream = AudioQualityInfo(
            codec = "OPUS",
            bitrateKbps = 160,
            isLossless = false,
        )
    }
}

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationMs: Long,
    val artworkUrl: String? = null,
    val sourceType: AudioSourceType = AudioSourceType.STREAM,
    val localUri: String? = null,
    val streamQuality: AudioQualityInfo = AudioQualityInfo.DefaultStream,
    val isLiked: Boolean = false,
    val isDisliked: Boolean = false,
    val isDownloaded: Boolean = false,
    val addedAt: Long = 0L,
    /** Set when this is the album-audio version Groove plays instead of a music video (that video's id). */
    val albumAudioOf: String? = null,
    /** Set when this is the music video Groove is showing for a song (that song's id). */
    val musicVideoOf: String? = null,
    /** Which entry of a Jam room's queue this is (the same song can be in there twice). */
    val jamKey: String? = null,
) {
    val isLocal: Boolean
        get() = sourceType == AudioSourceType.LOCAL

    val playbackUri: String
        get() = if ((sourceType == AudioSourceType.LOCAL || isDownloaded) && !localUri.isNullOrBlank()) {
            localUri
        } else {
            "groove://track/$id"
        }

    val cacheKey: String
        get() = "track_$id"
}
