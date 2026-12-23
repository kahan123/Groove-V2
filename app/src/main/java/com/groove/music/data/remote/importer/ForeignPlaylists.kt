package com.groove.music.data.remote.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Reads playlists from Apple Music, JioSaavn, a CSV file or a pasted list into plain song names.
 * The same rules as the Windows app (desktop/electron/importers.ts).
 */
object ForeignPlaylists {
    fun isAppleMusic(url: String) = Regex("""music\.apple\.com/[a-z]{2}/(playlist|album)/""", RegexOption.IGNORE_CASE).containsMatchIn(url)
    fun isJioSaavn(url: String) = Regex("""jiosaavn\.com/(?:s/)?(playlist|featured|album|song)/""", RegexOption.IGNORE_CASE).containsMatchIn(url)

    private val lenient = Json { isLenient = true; ignoreUnknownKeys = true }
    private fun parse(s: String): JsonElement? = runCatching { lenient.parseToJsonElement(s) }.getOrNull()
    private fun clean(s: String?) = s.orEmpty().replace("&quot;", "\"").replace(Regex("&#0?39;|&apos;"), "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()
    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.number(k: String) = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
    private fun JsonObject.objects(k: String) = (this[k] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    /** Every object that passes a test, in order: survives a page changing how it is nested. */
    private fun dig(node: JsonElement?, out: MutableList<JsonObject>, depth: Int = 0, test: (JsonObject) -> Boolean) {
        if (depth > 24) return
        when (node) {
            is JsonObject -> {
                if (test(node)) out.add(node)
                node.values.forEach { dig(it, out, depth + 1, test) }
            }
            is JsonArray -> node.forEach { dig(it, out, depth + 1, test) }
            else -> Unit
        }
    }

    /** Apple's public page carries its song list as data inside the page. */
    fun readAppleMusic(html: String): SpotifyExtractedPlaylist? {
        fun meta(p: String) = clean(Regex("""<meta[^>]+property="$p"[^>]+content="([^"]*)"""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1))
        val blocks = Regex("""<script[^>]*(?:id="?serialized-server-data"?|type="application/(?:ld\+)?json")[^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { parse(it.groupValues[1]) }.toList()
        val songs = LinkedHashMap<String, SpotifyTrackStub>()
        fun add(title: String?, artist: String, ms: Long) {
            val t = clean(title)
            if (t.isNotBlank()) songs.putIfAbsent("$t|$artist".lowercase(), SpotifyTrackStub(t, clean(artist), ms))
        }
        for (b in blocks) {
            val rows = ArrayList<JsonObject>()
            dig(b, rows) { it.text("title") != null && (it.text("artistName") != null || it["subtitleLinks"] is JsonArray) && (it.number("duration") ?: 0.0) > 1000 }
            rows.forEach { r -> add(r.text("title"), r.text("artistName") ?: r.objects("subtitleLinks").mapNotNull { it.text("title") }.joinToString(", "), r.number("duration")!!.toLong()) }
        }
        if (songs.isEmpty()) for (b in blocks) {
            val rows = ArrayList<JsonObject>()
            dig(b, rows) { it.text("@type") == "MusicRecording" && it.text("name") != null }
            rows.forEach { r -> add(r.text("name"), (r["byArtist"] as? JsonObject)?.text("name") ?: r.objects("byArtist").mapNotNull { it.text("name") }.joinToString(", "), 0L) }
        }
        if (songs.isEmpty()) return null
        val name = meta("og:title").replace(Regex("""\s+(by .+ )?on Apple\s?Music$""", RegexOption.IGNORE_CASE), "").trim().ifBlank { "From Apple Music" }
        return SpotifyExtractedPlaylist(name, "From Apple Music", meta("og:image").ifBlank { null }, songs.values.toList())
    }

    /** [get] fetches an address as text. */
    fun readJioSaavn(url: String, get: (String) -> String?): SpotifyExtractedPlaylist? {
        val path = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val token = java.net.URLEncoder.encode(path.substringAfterLast('/'), "UTF-8")
        val type = if (path.contains("/album/", true)) "album" else if (path.contains("/song/", true)) "song" else "playlist"
        val songs = LinkedHashMap<String, SpotifyTrackStub>()
        var name = ""
        var art: String? = null
        for (page in 1..20) {
            val text = get("https://www.jiosaavn.com/api.php?__call=webapi.get&token=$token&type=$type&p=$page&n=50&includeMetaTags=0&ctx=web6dot0&api_version=4&_format=json&_marker=0") ?: break
            val d = parse(text.substring(text.indexOf('{').coerceAtLeast(0))) as? JsonObject ?: break
            if (name.isEmpty()) name = clean(d.text("title") ?: d.text("name"))
            if (art == null) art = d.text("image")?.replace(Regex("""\b(50x50|150x150)\b"""), "500x500")
            val before = songs.size
            for (s in d.objects("list").ifEmpty { d.objects("songs") }) {
                val more = s["more_info"] as? JsonObject ?: JsonObject(emptyMap())
                val title = clean(s.text("title") ?: s.text("song"))
                val artist = (more["artistMap"] as? JsonObject)?.objects("primary_artists")?.mapNotNull { a -> a.text("name")?.let(::clean) }?.takeIf { it.isNotEmpty() }?.joinToString(", ")
                    ?: clean(more.text("music") ?: s.text("subtitle") ?: s.text("primary_artists")).substringBefore(" - ")
                val seconds = more.number("duration") ?: s.number("duration") ?: 0.0
                if (title.isNotBlank()) songs.putIfAbsent("$title|$artist".lowercase(), SpotifyTrackStub(title, artist, (seconds * 1000).toLong()))
            }
            val total = (d.number("list_count") ?: (d["more_info"] as? JsonObject)?.number("song_count") ?: 0.0).toInt()
            if (type != "playlist" || songs.size == before || (total > 0 && songs.size >= total)) break
        }
        return if (songs.isEmpty()) null else SpotifyExtractedPlaylist(name.ifBlank { "From JioSaavn" }, "From JioSaavn", art, songs.values.toList())
    }

    /** One line of a CSV file, with quoted commas. */
    fun csvRow(line: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (quoted) {
                if (c == '"' && i + 1 < line.length && line[i + 1] == '"') {
                    cur.append('"')
                    i++
                } else if (c == '"') quoted = false else cur.append(c)
            } else if (c == '"') quoted = true
            else if (c == ',') {
                out.add(cur.toString().trim())
                cur.clear()
            } else cur.append(c)
            i++
        }
        out.add(cur.toString().trim())
        return out
    }

    /** "Title - Artist" on each line, or a CSV with a header (Exportify, TuneMyMusic, Soundiiz…). */
    fun readList(text: String): List<SpotifyTrackStub> {
        val lines = text.removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotBlank() }.take(3000)
        if (lines.isEmpty()) return emptyList()
        val head = csvRow(lines[0]).map { it.lowercase() }
        val titleAt = head.indexOfFirst { Regex("""^(track|song)?\s*(name|title)$|^track$|^song$""").matches(it) }
        val artistAt = head.indexOfFirst { it.startsWith("artist") }
        if (titleAt >= 0 && artistAt >= 0) {
            val lengthAt = head.indexOfFirst { it.contains("duration") || it.contains("length") }
            return lines.drop(1).map(::csvRow).filter { it.getOrNull(titleAt).orEmpty().isNotBlank() }.map { r ->
                val n = r.getOrNull(lengthAt)?.toDoubleOrNull() ?: 0.0
                SpotifyTrackStub(r[titleAt], r.getOrNull(artistAt).orEmpty().replace(";", ", "), if (n > 10_000) n.toLong() else if (n > 10) (n * 1000).toLong() else 0L)
            }
        }
        return lines.filter { !it.startsWith("http", ignoreCase = true) }.map { l ->
            val one = l.replace(Regex("""^\s*\d+[.)]\s+"""), "")
            val m = Regex("""^(.+?)\s+[-–—]\s+(.+)$""").find(one)
            if (m != null) SpotifyTrackStub(m.groupValues[1].trim(), m.groupValues[2].trim(), 0L) else SpotifyTrackStub(one, "", 0L)
        }
    }
}
