package com.groove.music.data.remote.importer

import com.groove.music.domain.model.Track
import java.text.Normalizer
import kotlin.math.abs

/**
 * Picks the YouTube Music result that is really the same recording as a song from another service.
 *
 * The old importer took the first search hit, which often meant a live version, a cover,
 * a lyric video or a different song with the same name. This scores every candidate on title,
 * artist and length, and skips variants (live, remix, cover, sped up...) the original didn't ask for.
 */
object TrackMatcher {
    /** Below this a match is more likely wrong than right, so the song is reported as not found. */
    const val MIN_SCORE = 0.55

    /** At or above this the songs-only search is trusted without also searching videos. */
    const val CONFIDENT_SCORE = 0.8

    private val bracketed = Regex("""\s*[(\[][^)\]]*[)\]]""")
    private val dashSuffix = Regex("""\s+[-–—]\s+.*$""")
    private val featTail = Regex("""\s+(feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val marks = Regex("""\p{M}+""")
    private val nonWord = Regex("""[^\p{L}\p{N}]+""")
    private val artistSplit = Regex("""\s*(,|&|\band\b|\bx\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|;|/)\s*""", RegexOption.IGNORE_CASE)

    private val variantWords = listOf(
        "live", "remix", "cover", "karaoke", "instrumental", "acoustic", "sped up", "speed up",
        "slowed", "nightcore", "8d", "reverb", "demo", "lofi", "lo fi", "mashup", "bass boosted",
    )

    fun normalize(text: String): String {
        val noAccents = marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")
        return nonWord.replace(noAccents.lowercase(), " ").trim()
    }

    /** Title without "(feat. X)", "[Remastered 2011]" or " - Radio Edit" decorations. */
    fun coreTitle(title: String): String {
        val stripped = featTail.replace(dashSuffix.replace(bracketed.replace(title, ""), ""), "")
        return normalize(stripped).ifBlank { normalize(title) }
    }

    fun splitArtists(artist: String): List<String> =
        artist.split(artistSplit).map(::normalize).filter { it.isNotBlank() }.distinct()

    fun score(wantTitle: String, wantArtist: String, wantDurationMs: Long, candidate: Track): Double {
        val wantCore = coreTitle(wantTitle)
        val candCore = coreTitle(candidate.title)
        val titleScore = when {
            wantCore.isEmpty() || candCore.isEmpty() -> 0.0
            wantCore == candCore -> 1.0
            minOf(wantCore.length, candCore.length) >= 4 &&
                (candCore.contains(wantCore) || wantCore.contains(candCore)) -> 0.85
            else -> overlap(tokens(wantCore), tokens(candCore))
        }

        val wanted = splitArtists(wantArtist)
        val candArtist = " ${normalize(candidate.artist)} "
        val candTitleText = " ${normalize(candidate.title)} "
        fun present(a: String) = candArtist.contains(" $a ") || candTitleText.contains(" $a ") ||
            candArtist.replace(" ", "").contains(a.replace(" ", ""))
        val artistScore = when {
            wanted.isEmpty() -> 0.5
            present(wanted.first()) -> 0.75 + 0.25 * (wanted.drop(1).count(::present).toDouble() / maxOf(1, wanted.size - 1))
            else -> 0.5 * (wanted.count(::present).toDouble() / wanted.size)
        }

        val durationScore = if (wantDurationMs <= 0L || candidate.durationMs <= 0L) {
            0.5
        } else {
            when (abs(wantDurationMs - candidate.durationMs)) {
                in 0L..3_000L -> 1.0
                in 3_001L..8_000L -> 0.75
                in 8_001L..20_000L -> 0.35
                else -> 0.0
            }
        }

        val rawWant = " ${normalize(wantTitle)} "
        val rawCand = " ${normalize(candidate.title)} "
        // A variant the original didn't ask for (live, cover, sped up...) is a different recording,
        // and so is the plain version when the original *is* a live/remix/acoustic version.
        val unwantedVariant = variantWords.count { w -> rawCand.contains(" $w ") && !rawWant.contains(" $w ") } * 0.25
        val missingVariant = variantWords.count { w -> rawWant.contains(" $w ") && !rawCand.contains(" $w ") } * 0.15
        val variantPenalty = unwantedVariant + missingVariant

        return titleScore * 0.5 + artistScore * 0.3 + durationScore * 0.2 - variantPenalty
    }

    /** Best candidate with its score, or null when nothing is close enough. */
    fun best(wantTitle: String, wantArtist: String, wantDurationMs: Long, candidates: List<Track>): Pair<Track, Double>? =
        candidates
            .map { it to score(wantTitle, wantArtist, wantDurationMs, it) }
            .maxByOrNull { it.second }
            ?.takeIf { it.second >= MIN_SCORE }

    private fun tokens(s: String): Set<String> = s.split(' ').filter { it.isNotBlank() }.toSet()

    private fun overlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return a.intersect(b).size.toDouble() / maxOf(a.size, b.size)
    }
}
