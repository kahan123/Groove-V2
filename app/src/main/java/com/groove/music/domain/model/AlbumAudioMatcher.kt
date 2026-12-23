package com.groove.music.domain.model

import java.text.Normalizer

/**
 * Finding the album version of a music video (same rules as the Windows app's albumAudio.ts).
 *
 * Lyrics are timed to the album recording, so music videos with intros and skits drift. When
 * YouTube Music has the same song as album audio, Groove plays that instead. These rules decide
 * whether a search result really is the same song; they're strict on purpose, because playing
 * the wrong song is worse than slightly-off lyrics.
 */
object AlbumAudioMatcher {
    private val NOISE = listOf(
        "official music video", "official video", "official audio", "official lyric video",
        "official lyrical video", "music video", "lyric video", "lyrical video", "video song",
        "full video song", "full video", "full song", "full audio", "audio song", "lyrics",
        "lyrical", "lyric", "official", "video", "audio", "hd", "hq", "4k",
    ).map { n -> Regex("(^|[^a-z0-9])${n.replace(" ", "\\s+")}(?=$|[^a-z0-9])") }

    /** Words that mark a different recording of a song. */
    private val VERSION_WORDS = Regex(
        "\\b(remix|mix|extended|live|acoustic|unplugged|slowed|reverb|lo-?fi|sped up|speed up|nightcore|" +
            "instrumental|karaoke|cover|mashup|reprise|8d|bass boosted|female version|male version)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Lower-case, no accents, no brackets, no "official video" noise, no featured artists. */
    fun normalizeTitle(raw: String?): String {
        var s = Normalizer.normalize(raw.orEmpty(), Normalizer.Form.NFKD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[“”\"‘’`´]"), "'")
            .replace(Regex("\\(.*?\\)|\\[.*?]|\\{.*?\\}"), " ")
            .replace(Regex("\\s(?:feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE), " ")
        for (n in NOISE) s = s.replace(n, " ")
        return s.replace(Regex("[^\\p{L}\\p{N}' ]+"), " ")
            .replace("'", "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** "Ed Sheeran - Shape of You | Divide" → whole title plus each part. */
    fun titleParts(raw: String?): Set<String> {
        val parts = raw.orEmpty()
            .split(Regex("\\s[-–—|:]\\s|\\s?\\|\\s?|\\s[-–—]\\s?"))
            .map(::normalizeTitle)
            .filter { it.length >= 2 }
        return (listOf(normalizeTitle(raw)) + parts).toSet()
    }

    fun artistNames(raw: String?): List<String> =
        raw.orEmpty()
            .split(Regex(",|&|\\bx\\b|\\band\\b|\\bfeat\\.?|\\bft\\.?|·|•|/", RegexOption.IGNORE_CASE))
            .map(::normalizeTitle)
            .filter { it.length >= 2 }

    /** Album art lives on googleusercontent; video thumbnails on i.ytimg.com. null = can't tell. */
    fun looksLikeVideoArtwork(url: String?): Boolean? = when {
        url.isNullOrBlank() -> null
        Regex("i\\.ytimg\\.com|img\\.youtube\\.com", RegexOption.IGNORE_CASE).containsMatchIn(url) -> true
        Regex("googleusercontent\\.com|ggpht\\.com", RegexOption.IGNORE_CASE).containsMatchIn(url) -> false
        else -> null
    }

    /** The album version of [video] among [candidates], or null when none is clearly the same song. */
    fun pickAlbumVersion(video: Track, candidates: List<Track>): Track? {
        val parts = titleParts(video.title)
        val videoArtists = artistNames(video.artist)
        val haystack = " ${normalizeTitle("${video.title} ${video.artist}")} "
        for (c in candidates) {
            if (c.id.isBlank() || c.id == video.id) continue
            val core = normalizeTitle(c.title)
            if (core.length < 2 || core !in parts) continue
            val cv = VERSION_WORDS.find(c.title)?.value?.lowercase()
            if (cv != null && !video.title.lowercase().contains(cv)) continue
            val cArtists = artistNames(c.artist)
            val artistOk = cArtists.isNotEmpty() && cArtists.any { it in videoArtists || haystack.contains(" $it ") }
            if (!artistOk) continue
            val v = video.durationMs
            val d = c.durationMs
            if (v > 0 && d > 0) {
                if (d > v + 60_000) continue // videos are often edits, but not a minute shorter than the song
                if (d < v * 0.55) continue // a short edit or a teaser, not the song
            }
            return c.copy(albumAudioOf = video.id, addedAt = if (video.addedAt > 0) video.addedAt else c.addedAt)
        }
        return null
    }

    /**
     * Picks the music video of [song] from video search results, or null when none is clearly the
     * same song. The inverse of [pickAlbumVersion], just as strict.
     */
    fun pickMusicVideo(song: Track, candidates: List<Track>): Track? {
        val core = normalizeTitle(song.title)
        if (core.length < 2) return null
        val songArtists = artistNames(song.artist)
        if (songArtists.isEmpty()) return null
        for (c in candidates) {
            if (c.id.isBlank() || c.id == song.id) continue
            if (core !in titleParts(c.title)) continue
            val cv = VERSION_WORDS.find(c.title)?.value?.lowercase()
            if (cv != null && !song.title.lowercase().contains(cv)) continue
            val haystack = " ${normalizeTitle("${c.title} ${c.artist}")} "
            val cArtists = artistNames(c.artist)
            if (songArtists.none { haystack.contains(" $it ") || it in cArtists }) continue
            val s = song.durationMs
            val d = c.durationMs
            if (s > 0 && d > 0 && (d < s * 0.8 || d > s + 240_000)) continue // a teaser, or a short film
            return c.copy(musicVideoOf = song.id, albumAudioOf = null, addedAt = if (song.addedAt > 0) song.addedAt else c.addedAt)
        }
        return null
    }
}
