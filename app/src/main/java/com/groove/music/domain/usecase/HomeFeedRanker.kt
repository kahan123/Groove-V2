package com.groove.music.domain.usecase

import com.groove.music.domain.model.Track

object HomeFeedRanker {
    /**
     * Picks up to [limit] seed queries from the user's recent listening history and liked tracks
     * to personalize Home feed recommendations without needing any backend account.
     */
    fun buildRecommendationSeeds(
        recentHistory: List<Track>,
        likedTracks: List<Track>,
        limit: Int = 4,
    ): List<String> {
        val artistFreq = linkedMapOf<String, Int>()
        recentHistory.take(25).forEach { track ->
            val artist = track.artist.substringBefore(",").substringBefore("&").trim()
            if (artist.isNotBlank() && !artist.equals("Unknown Artist", ignoreCase = true)) {
                artistFreq[artist] = (artistFreq[artist] ?: 0) + 2
            }
        }
        likedTracks.take(20).forEach { track ->
            val artist = track.artist.substringBefore(",").substringBefore("&").trim()
            if (artist.isNotBlank() && !artist.equals("Unknown Artist", ignoreCase = true)) {
                artistFreq[artist] = (artistFreq[artist] ?: 0) + 1
            }
        }
        return artistFreq.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    fun deduplicateTracks(tracks: List<Track>): List<Track> {
        val seen = HashSet<String>(tracks.size)
        return tracks.filter { seen.add(it.id) }
    }
}
