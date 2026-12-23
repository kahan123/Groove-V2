package com.groove.music.data.remote.importer

import com.groove.music.data.remote.innertube.InnerTubeClient
import com.groove.music.data.remote.innertube.InnerTubeParser
import com.groove.music.data.remote.stream.DownloaderImpl
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.PlaylistSource
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ImportState {
    data object Idle : ImportState
    data class Parsing(val message: String) : ImportState
    data class Resolving(
        val playlistName: String,
        val resolvedCount: Int,
        val totalCount: Int,
    ) : ImportState

    data class Completed(
        val playlist: Playlist,
        val matchedCount: Int,
        val totalCount: Int,
        /** "Title — Artist" for songs that had no good match on YouTube Music. */
        val unmatched: List<String> = emptyList(),
        val note: String? = null,
    ) : ImportState

    data class Failed(val errorMessage: String) : ImportState
}

sealed interface ParsedSource {
    data class Spotify(val kind: String, val id: String) : ParsedSource
    data class YouTube(val listId: String) : ParsedSource
    data class PlainTrackList(val lines: List<Pair<String, String>>, val songs: List<SpotifyTrackStub> = lines.map { SpotifyTrackStub(it.first, it.second, 0L) }) : ParsedSource
    /** Apple Music or JioSaavn. */
    data class Page(val provider: String, val url: String) : ParsedSource
}

data class SpotifyExtractedPlaylist(
    val title: String,
    val description: String?,
    val artworkUrl: String?,
    val tracks: List<SpotifyTrackStub>,
)

data class SpotifyTrackStub(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String? = null,
)

/** Result of matching one playlist from another service against YouTube Music. */
data class ImportOutcome(
    val playlist: Playlist,
    val matchedCount: Int,
    val totalCount: Int,
    val unmatched: List<String>,
)

@Singleton
class PlaylistImporter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val innerTubeClient: InnerTubeClient,
    private val innerTubeParser: InnerTubeParser,
    private val musicRepository: MusicRepository,
    private val libraryRepository: LibraryRepository,
    private val downloader: DownloaderImpl,
) {
    fun importFromInput(rawInput: String, customName: String? = null): Flow<ImportState> = channelFlow {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            send(ImportState.Failed("Paste a link to a playlist first."))
            return@channelFlow
        }

        send(ImportState.Parsing("Analyzing link..."))

        val shortUrl = SHORT_SPOTIFY_LINK_REGEX.find(trimmed)?.value
        val expandedInput = if (shortUrl != null) {
            resolveRedirectUrl(shortUrl) ?: trimmed
        } else {
            trimmed
        }

        when (val source = parseInputSource(expandedInput)) {
            is ParsedSource.YouTube -> {
                send(ImportState.Parsing("Fetching YouTube Music playlist..."))
                val ytPlaylist = fetchYouTubePlaylist(source.listId)
                if (ytPlaylist == null || ytPlaylist.tracks.isEmpty()) {
                    send(ImportState.Failed("Could not find public tracks in this YouTube playlist."))
                    return@channelFlow
                }
                val finalName = customName?.takeIf { it.isNotBlank() } ?: ytPlaylist.name
                val cleanId = source.listId.removePrefix("VL")
                val saved = libraryRepository.saveImportedPlaylist(
                    name = finalName,
                    description = ytPlaylist.description ?: "Imported from YouTube Music",
                    artworkUrl = ytPlaylist.artworkUrl,
                    tracks = ytPlaylist.tracks,
                    source = PlaylistSource(
                        provider = PlaylistSource.YOUTUBE,
                        id = cleanId,
                        url = "https://music.youtube.com/playlist?list=$cleanId",
                    ),
                )
                send(
                    ImportState.Completed(
                        playlist = saved,
                        matchedCount = ytPlaylist.tracks.size,
                        totalCount = ytPlaylist.tracks.size,
                    )
                )
            }

            is ParsedSource.Spotify -> {
                send(ImportState.Parsing("Reading Spotify playlist metadata..."))
                val spotifyData = fetchSpotifyEmbed(source.kind, source.id)
                if (spotifyData == null || spotifyData.tracks.isEmpty()) {
                    send(ImportState.Failed("Could not load Spotify playlist. Make sure it is public."))
                    return@channelFlow
                }

                val total = spotifyData.tracks.size
                val playlistName = customName?.takeIf { it.isNotBlank() } ?: spotifyData.title
                send(ImportState.Resolving(playlistName, 0, total))

                val matches = resolveStubsToTracks(
                    stubs = spotifyData.tracks,
                    fallbackArt = spotifyData.artworkUrl,
                ) { done ->
                    send(ImportState.Resolving(playlistName, done, total))
                }
                val matchedTracks = matches.filterNotNull()

                if (matchedTracks.isEmpty()) {
                    send(ImportState.Failed("Could not match tracks on YouTube Music."))
                    return@channelFlow
                }
                // A Spotify link only shows the first 100 songs. When updating a playlist that already
                // has more, keep the rest instead of cutting it down to 100.
                val isPartial = source.kind == "playlist" && total >= SPOTIFY_EMBED_LIMIT
                val resolvedTracks = if (isPartial) {
                    val earlier = libraryRepository.findPlaylistBySource(PlaylistSource.SPOTIFY, source.id)?.tracks.orEmpty()
                    (matchedTracks + earlier).distinctBy { it.id }
                } else {
                    matchedTracks
                }

                val saved = libraryRepository.saveImportedPlaylist(
                    name = playlistName,
                    description = spotifyData.description ?: "Imported from Spotify",
                    artworkUrl = spotifyData.artworkUrl ?: resolvedTracks.firstOrNull()?.artworkUrl,
                    tracks = resolvedTracks,
                    source = PlaylistSource(
                        provider = PlaylistSource.SPOTIFY,
                        id = source.id,
                        url = "https://open.spotify.com/${source.kind}/${source.id}",
                    ),
                )
                send(
                    ImportState.Completed(
                        playlist = saved,
                        matchedCount = matchedTracks.size,
                        totalCount = total,
                        unmatched = unmatchedLabels(spotifyData.tracks, matches),
                        note = if (source.kind == "playlist" && total >= SPOTIFY_EMBED_LIMIT) {
                            "Spotify only shows the first $SPOTIFY_EMBED_LIMIT songs of a link. For the rest, use a CSV file."
                        } else {
                            null
                        },
                    )
                )
            }

            is ParsedSource.Page -> {
                val apple = source.provider == "apple"
                val found = if (apple) fetchText(source.url)?.let(ForeignPlaylists::readAppleMusic) else ForeignPlaylists.readJioSaavn(source.url, ::fetchText)
                if (found == null) {
                    send(ImportState.Failed(if (apple) "Couldn’t read that Apple Music page. Make sure the playlist is shared publicly." else "Couldn’t read that JioSaavn link. Make sure it’s public."))
                    return@channelFlow
                }
                val name = customName?.takeIf { it.isNotBlank() } ?: found.title
                send(ImportState.Resolving(name, 0, found.tracks.size))
                val matches = resolveStubsToTracks(found.tracks, found.artworkUrl) { done -> send(ImportState.Resolving(name, done, found.tracks.size)) }
                val songs = matches.filterNotNull()
                if (songs.isEmpty()) {
                    send(ImportState.Failed("None of those songs could be found."))
                    return@channelFlow
                }
                val saved = libraryRepository.saveImportedPlaylist(
                    name = name,
                    description = found.description,
                    artworkUrl = found.artworkUrl ?: songs.firstOrNull()?.artworkUrl,
                    tracks = songs,
                    source = PlaylistSource(provider = source.provider, id = source.url.substringBefore('?').trimEnd('/').substringAfterLast('/'), url = source.url),
                )
                send(ImportState.Completed(saved, songs.size, found.tracks.size, unmatchedLabels(found.tracks, matches)))
            }

            is ParsedSource.PlainTrackList -> {
                val stubs = source.songs
                if (stubs.isEmpty()) {
                    send(ImportState.Failed("Unrecognized URL. Paste a Spotify or YouTube Music playlist link."))
                    return@channelFlow
                }
                val playlistName = customName?.takeIf { it.isNotBlank() } ?: "Imported songs"
                send(ImportState.Resolving(playlistName, 0, stubs.size))
                val matches = resolveStubsToTracks(stubs, null) { done ->
                    send(ImportState.Resolving(playlistName, done, stubs.size))
                }
                val resolvedTracks = matches.filterNotNull()
                if (resolvedTracks.isEmpty()) {
                    send(ImportState.Failed("No tracks matched your list."))
                    return@channelFlow
                }
                val saved = libraryRepository.saveImportedPlaylist(
                    name = playlistName,
                    description = "Imported song list",
                    artworkUrl = resolvedTracks.firstOrNull()?.artworkUrl,
                    tracks = resolvedTracks,
                )
                send(
                    ImportState.Completed(
                        playlist = saved,
                        matchedCount = resolvedTracks.size,
                        totalCount = stubs.size,
                        unmatched = unmatchedLabels(stubs, matches),
                    )
                )
            }

            null -> {
                send(ImportState.Failed("Groove doesn’t know that link. Playlists from Spotify, YouTube, Apple Music and JioSaavn work."))
            }
        }
    }.catch { err ->
        if (err is CancellationException) throw err
        emit(ImportState.Failed(err.message ?: "Failed to import playlist. Check your link and connection."))
    }.flowOn(Dispatchers.IO)

    private suspend fun fetchYouTubePlaylist(listId: String): Playlist? {
        val browseId = if (listId.startsWith("VL")) listId else "VL$listId"
        val innerTubePl = musicRepository.getPlaylist(browseId).getOrNull()
        if (innerTubePl != null && innerTubePl.tracks.isNotEmpty()) {
            return innerTubePl
        }

        // Fallback via NewPipeExtractor for standard YouTube playlists
        return try {
            synchronized(newPipeInitLock) {
                runCatching { NewPipe.getDownloader() }.getOrElse {
                    NewPipe.init(downloader, Localization.DEFAULT, ContentCountry.DEFAULT)
                }
            }
            val cleanId = listId.removePrefix("VL")
            val playlistUrl = "https://www.youtube.com/playlist?list=$cleanId"
            val info = PlaylistInfo.getInfo(ServiceList.YouTube, playlistUrl)
            val items = info.relatedItems.toMutableList()
            var page = info.nextPage
            var pages = 0
            while (org.schabi.newpipe.extractor.Page.isValid(page) && pages < 50) {
                val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, playlistUrl, page)
                items += more.items
                page = more.nextPage
                pages++
            }
            val tracks = items.mapNotNull { item ->
                val vidId = extractYouTubeVideoId(item.url) ?: return@mapNotNull null
                Track(
                    id = vidId,
                    title = item.name.orEmpty().ifBlank { return@mapNotNull null },
                    artist = item.uploaderName.orEmpty().ifBlank { "YouTube" },
                    durationMs = (item.duration.takeIf { it > 0L } ?: 0L) * 1000L,
                    artworkUrl = item.thumbnails.lastOrNull()?.url,
                    sourceType = AudioSourceType.STREAM,
                    streamQuality = AudioQualityInfo.DefaultStream,
                )
            }
            Playlist(
                id = cleanId,
                name = info.name.orEmpty().ifBlank { "YouTube Playlist" },
                description = "Imported from YouTube",
                artworkUrl = info.thumbnails.lastOrNull()?.url ?: tracks.firstOrNull()?.artworkUrl,
                trackCount = tracks.size,
                tracks = tracks,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            null
        }
    }

    private fun fetchText(url: String): String? = runCatching {
        okHttpClient.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept-Language", "en").get().build()).execute().use { if (it.isSuccessful) it.body.string() else null }
    }.getOrNull()

    private fun fetchSpotifyEmbed(kind: String, id: String): SpotifyExtractedPlaylist? {
        val url = "https://open.spotify.com/embed/$kind/$id"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        val html = runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body.string()
            }
        }.getOrNull() ?: return null

        return parseSpotifyEmbedHtml(html)
    }

    internal fun parseSpotifyEmbedHtml(html: String): SpotifyExtractedPlaylist? {
        val match = NEXT_DATA_REGEX.find(html) ?: return null
        val jsonStr = match.groupValues.getOrNull(1) ?: return null
        val root = runCatching { json.parseToJsonElement(jsonStr) as? JsonObject }.getOrNull() ?: return null

        val entity = root.obj("props")
            ?.obj("pageProps")
            ?.obj("state")
            ?.obj("data")
            ?.obj("entity")
            ?: return null

        val name = entity.str("name") ?: entity.str("title") ?: "Spotify Import"
        val subtitle = entity.str("subtitle")
        val coverUrl = entity.obj("visualIdentity")
            ?.arr("image")
            ?.lastOrNull()
            ?.let { it as? JsonObject }
            ?.str("url")
            ?: entity.obj("coverArt")
                ?.arr("sources")
                ?.firstOrNull()
                ?.let { it as? JsonObject }
                ?.str("url")

        val trackList = entity.arr("trackList")
        val stubs = if (trackList.isNotEmpty()) {
            trackList.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                val title = obj.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artist = obj.str("subtitle").orEmpty().ifBlank { subtitle.orEmpty() }
                val dur = obj.long("duration") ?: 0L
                SpotifyTrackStub(title = title, artist = artist, durationMs = dur)
            }
        } else if (entity.str("type") == "track") {
            val title = entity.str("title") ?: name
            listOf(SpotifyTrackStub(title = title, artist = subtitle.orEmpty(), durationMs = entity.long("duration") ?: 0L))
        } else {
            emptyList()
        }

        return SpotifyExtractedPlaylist(
            title = name,
            description = subtitle?.takeIf { it.isNotBlank() }?.let { "Imported from Spotify • $it" },
            artworkUrl = coverUrl,
            tracks = stubs,
        )
    }

    /**
     * Matches songs from another service (Spotify account import) against YouTube Music and saves
     * them as one playlist. Re-importing the same [source] updates that playlist in place.
     */
    suspend fun importTrackStubs(
        name: String,
        description: String?,
        artworkUrl: String?,
        stubs: List<SpotifyTrackStub>,
        source: PlaylistSource?,
        onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ImportOutcome {
        val matches = resolveStubsToTracks(stubs, artworkUrl) { done -> onProgress(done, stubs.size) }
        val tracks = matches.filterNotNull()
        val saved = libraryRepository.saveImportedPlaylist(
            name = name,
            description = description,
            artworkUrl = artworkUrl ?: tracks.firstOrNull()?.artworkUrl,
            tracks = tracks,
            source = source,
        )
        return ImportOutcome(saved, tracks.size, stubs.size, unmatchedLabels(stubs, matches))
    }

    /** Saves songs that already are YouTube videos (YouTube Music account import); no matching needed. */
    suspend fun saveYouTubeTracks(
        name: String,
        description: String?,
        artworkUrl: String?,
        tracks: List<Track>,
        source: PlaylistSource?,
    ): ImportOutcome {
        val saved = libraryRepository.saveImportedPlaylist(
            name = name,
            description = description,
            artworkUrl = artworkUrl ?: tracks.firstOrNull()?.artworkUrl,
            tracks = tracks,
            source = source,
        )
        return ImportOutcome(saved, tracks.size, tracks.size, emptyList())
    }

    /** Public YouTube / YouTube Music playlist by id, all pages. */
    suspend fun fetchPublicYouTubePlaylist(listId: String): Playlist? = fetchYouTubePlaylist(listId)

    private fun unmatchedLabels(stubs: List<SpotifyTrackStub>, matches: List<Track?>): List<String> =
        stubs.zip(matches).filter { it.second == null }.map { (stub, _) ->
            if (stub.artist.isBlank()) stub.title else "${stub.title} — ${stub.artist}"
        }

    /** One entry per stub, in order; null where no YouTube Music song was a good enough match. */
    private suspend fun resolveStubsToTracks(
        stubs: List<SpotifyTrackStub>,
        fallbackArt: String?,
        onProgress: suspend (Int) -> Unit,
    ): List<Track?> = coroutineScope {
        val semaphore = Semaphore(4)
        var completed = 0
        val lock = Any()

        val deferred = stubs.map { stub ->
            async {
                semaphore.withPermit {
                    val matched = runCatching { findBestMatch(stub) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()

                    val progressNow = synchronized(lock) {
                        completed += 1
                        completed
                    }
                    if (progressNow % 3 == 0 || progressNow == stubs.size) {
                        onProgress(progressNow)
                    }

                    matched?.let { track ->
                        track.copy(
                            artworkUrl = track.artworkUrl?.takeIf { it.isNotBlank() }
                                ?: stub.artworkUrl ?: fallbackArt,
                            durationMs = if (track.durationMs <= 0L && stub.durationMs > 0L) {
                                stub.durationMs
                            } else {
                                track.durationMs
                            },
                        )
                    }
                }
            }
        }
        deferred.awaitAll()
    }

    private suspend fun findBestMatch(stub: SpotifyTrackStub): Track? {
        val query = "${stub.title} ${stub.artist}".trim()
        val songs = innerTubeClient.search(query, SearchFilter.SONGS.innerTubeParams)
            .let { innerTubeParser.parseSearchResult(query, it).tracks.take(MATCH_CANDIDATES) }
        val bestSong = TrackMatcher.best(stub.title, stub.artist, stub.durationMs, songs)
        if (bestSong != null && bestSong.second >= TrackMatcher.CONFIDENT_SCORE) return bestSong.first

        // Not sure yet: some songs only exist as videos (uploads, older releases). Compare both lists.
        val anything = runCatching {
            innerTubeClient.search(query, null)
                .let { innerTubeParser.parseSearchResult(query, it).tracks.take(MATCH_CANDIDATES) }
        }.getOrDefault(emptyList())
        val bestAny = TrackMatcher.best(stub.title, stub.artist, stub.durationMs, anything)
        return listOfNotNull(bestSong, bestAny).maxByOrNull { it.second }?.first
    }

    private fun resolveRedirectUrl(url: String): String? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            resp.request.url.toString()
        }
    }.getOrNull()

    fun parseInputSource(raw: String): ParsedSource? {
        val clean = raw.trim()
        Regex("""https?://\S+""").find(clean)?.value?.let { url ->
            if (ForeignPlaylists.isAppleMusic(url)) return ParsedSource.Page("apple", url)
            if (ForeignPlaylists.isJioSaavn(url)) return ParsedSource.Page("jiosaavn", url)
        }
        // Spotify URI e.g. spotify:playlist:37i9dQZF1DXcBWIGoYBM5M
        SPOTIFY_URI_REGEX.find(clean)?.let { match ->
            return ParsedSource.Spotify(kind = match.groupValues[1], id = match.groupValues[2])
        }
        // Spotify URL e.g. https://open.spotify.com/playlist/ID or /intl-en/album/ID
        SPOTIFY_URL_REGEX.find(clean)?.let { match ->
            return ParsedSource.Spotify(kind = match.groupValues[1], id = match.groupValues[2])
        }
        // YouTube / YouTube Music playlist URL
        YT_LIST_PARAM_REGEX.find(clean)?.let { match ->
            return ParsedSource.YouTube(listId = match.groupValues[1])
        }
        // Raw YouTube playlist ID
        if (clean.matches(Regex("""^(VL|PL|OLAK5uy_|RDCLAK5uy_|UU)[A-Za-z0-9_-]{8,}$"""))) {
            return ParsedSource.YouTube(listId = clean)
        }
        // Multi-line "Title - Artist" paste fallback
        if (!clean.startsWith("http")) {
            val songs = ForeignPlaylists.readList(clean)
            if (songs.isNotEmpty()) return ParsedSource.PlainTrackList(songs.map { it.title to it.artist }, songs)
        }
        return null
    }

    private fun extractYouTubeVideoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val uri = URI(url)
            val query = uri.query.orEmpty()
            query.split("&")
                .firstOrNull { it.startsWith("v=") }
                ?.removePrefix("v=")
                ?: uri.path?.substringAfterLast('/')?.takeIf { it.length == 11 }
        }.getOrNull()
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    companion object {
        /** Spotify's public embed page lists at most this many songs. */
        const val SPOTIFY_EMBED_LIMIT = 100
        private const val MATCH_CANDIDATES = 6
        private val newPipeInitLock = Any()
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val NEXT_DATA_REGEX = Regex(
            """<script[^>]*id=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL),
        )
        private val SHORT_SPOTIFY_LINK_REGEX = Regex("""https?://(?:spotify\.link|spoti\.fi)/[^\s]+""", RegexOption.IGNORE_CASE)
        private val SPOTIFY_URL_REGEX = Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track)/([A-Za-z0-9]+)""")
        private val SPOTIFY_URI_REGEX = Regex("""spotify:(playlist|album|track):([A-Za-z0-9]+)""")
        private val YT_LIST_PARAM_REGEX = Regex("""[?&]list=([A-Za-z0-9_-]+)""")
    }
}
