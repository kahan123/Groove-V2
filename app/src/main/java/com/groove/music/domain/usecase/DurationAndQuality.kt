package com.groove.music.domain.usecase

import com.groove.music.domain.model.AudioQualityInfo

object DurationParser {
    fun parseToMs(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val parts = raw.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    fun formatMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    fun formatPlaylistDuration(ms: Long, compact: Boolean = false): String {
        if (ms <= 0L) return ""
        val totalSeconds = ms / 1000L
        if (totalSeconds <= 0L) return ""
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (compact) {
            when {
                hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
                hours > 0L -> "${hours}h"
                minutes > 0L -> "${minutes}m"
                else -> "${seconds}s"
            }
        } else {
            when {
                hours > 0L && minutes > 0L -> "$hours hr $minutes min"
                hours > 0L -> "$hours hr"
                minutes > 0L -> "$minutes min"
                else -> "$seconds sec"
            }
        }
    }

    fun formatCollectionSummary(
        trackCount: Int,
        totalDurationMs: Long,
        compact: Boolean = false,
    ): String {
        val trackWord = if (trackCount == 1) "track" else "tracks"
        val base = "$trackCount $trackWord"
        val dur = formatPlaylistDuration(totalDurationMs, compact = compact)
        return if (dur.isNotEmpty()) "$base • $dur" else base
    }
}

object AudioQualityFormatter {
    fun fromLocalMimeAndBitrate(mimeType: String?, bitrateBps: Int, fileName: String?): AudioQualityInfo {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val codec = when {
            ext == "flac" || mimeType?.contains("flac", ignoreCase = true) == true -> "FLAC"
            ext == "opus" || mimeType?.contains("opus", ignoreCase = true) == true -> "OPUS"
            ext == "ogg" || mimeType?.contains("ogg", ignoreCase = true) == true -> "OGG"
            ext == "m4a" || ext == "aac" || mimeType?.contains("mp4", ignoreCase = true) == true -> "M4A"
            ext == "wav" || mimeType?.contains("wav", ignoreCase = true) == true -> "WAV"
            else -> "MP3"
        }
        val lossless = codec == "FLAC" || codec == "WAV"
        val kbps = if (bitrateBps > 0) (bitrateBps / 1000) else 0
        return AudioQualityInfo(
            codec = codec,
            bitrateKbps = kbps,
            isLossless = lossless,
            sourceLabel = "Local",
        )
    }
}
