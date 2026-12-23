package com.groove.music.domain.usecase

import com.groove.music.domain.model.SyncedLyricLine

object LrcParser {
    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(lrcContent: String?): List<SyncedLyricLine> {
        if (lrcContent.isNullOrBlank()) return emptyList()

        val result = mutableListOf<SyncedLyricLine>()
        lrcContent.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach

            val lastMatchEnd = matches.last().range.last + 1
            val lyricText = trimmed.substring(lastMatchEnd).trim()
            val displayText = if (lyricText.isEmpty()) "♪" else lyricText

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fractionStr = match.groupValues[3]
                val fractionMs = when (fractionStr.length) {
                    0 -> 0L
                    1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
                    else -> fractionStr.take(3).toLongOrNull() ?: 0L
                }
                val timestampMs = (minutes * 60_000L) + (seconds * 1_000L) + fractionMs
                result.add(SyncedLyricLine(timestampMs = timestampMs, text = displayText))
            }
        }

        return result.sortedBy { it.timestampMs }
    }

    fun findActiveLineIndex(lines: List<SyncedLyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines.first().timestampMs) return -1

        var low = 0
        var high = lines.lastIndex
        var active = 0

        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timestampMs <= positionMs) {
                active = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return active
    }
}
