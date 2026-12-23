package com.groove.music.data.remote.importer

import com.groove.music.data.remote.innertube.InnerTubeClient
import com.groove.music.data.remote.innertube.InnerTubeParser
import com.groove.music.data.remote.stream.DownloaderImpl
import com.groove.music.domain.model.Album
import com.groove.music.domain.model.Artist
import com.groove.music.domain.model.BrowseCategory
import com.groove.music.domain.model.HomeFeed
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.SearchResult
import com.groove.music.domain.model.SearchSuggestion
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.TrackMemory
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistImporterTest {

    private fun createImporter(): PlaylistImporter {
        val okHttp = OkHttpClient()
        val json = Json { ignoreUnknownKeys = true }
        val ktor = HttpClient(OkHttp) { engine { preconfigured = okHttp } }
        val innerTubeClient = InnerTubeClient(ktor, json)
        val parser = InnerTubeParser()
        val dummyMusicRepo = object : MusicRepository {
            override suspend fun getHomeFeed(): Result<HomeFeed> = Result.failure(NotImplementedError())
            override suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> = emptyList()
            override suspend fun search(query: String, filter: SearchFilter): Result<SearchResult> = Result.failure(NotImplementedError())
            override suspend fun getBrowseCategories(): Result<List<BrowseCategory>> = Result.failure(NotImplementedError())
            override suspend fun getCategoryContent(browseId: String, params: String?): Result<List<HomeShelf>> = Result.failure(NotImplementedError())
            override suspend fun getAlbum(browseId: String): Result<Album> = Result.failure(NotImplementedError())
            override suspend fun getArtist(browseId: String): Result<Artist> = Result.failure(NotImplementedError())
            override suspend fun getPlaylist(browseId: String): Result<Playlist> = Result.failure(NotImplementedError())
            override suspend fun getUpNextRadio(videoId: String, excludeIds: Set<String>): Result<List<Track>> = Result.failure(NotImplementedError())
        }
        val dummyLibRepo = object : LibraryRepository {
            override fun observeLikedTracks(): Flow<List<Track>> = emptyFlow()
            override fun observeLikedTrackIds(): Flow<Set<String>> = emptyFlow()
            override fun observeLocalTracks(): Flow<List<Track>> = emptyFlow()
            override fun observeDownloadedTracks(): Flow<List<Track>> = emptyFlow()
            override fun observePlaylists(): Flow<List<Playlist>> = emptyFlow()
            override fun observePlaylistWithTracks(playlistId: String): Flow<Playlist?> = emptyFlow()
            override fun observeRecentHistory(limit: Int): Flow<List<Track>> = emptyFlow()
            override fun observeMostPlayedTracks(limit: Int): Flow<List<Track>> = emptyFlow()
            override fun observeSearchHistory(limit: Int): Flow<List<String>> = emptyFlow()
            override fun observeListeningStats() = emptyFlow<com.groove.music.domain.model.ListeningStats>()
            override suspend fun toggleLike(track: Track) = false
            override suspend fun isLiked(trackId: String) = false
            override suspend fun upsertTrack(track: Track) {}
            override suspend fun upsertTracks(tracks: List<Track>) {}
            override suspend fun updateTrackMetadata(trackId: String, title: String, artist: String, album: String?, artworkUrl: String?) {}
            override suspend fun recordPlay(track: Track, playedMs: Long) {}
            override suspend fun saveSearchQuery(query: String) {}
            override suspend fun deleteSearchQuery(query: String) {}
            override suspend fun clearSearchHistory() {}
            override suspend fun createPlaylist(name: String, description: String?, initialTrack: Track?) = throw NotImplementedError()
            override suspend fun saveQueueAsPlaylist(name: String, tracks: List<Track>) = throw NotImplementedError()
            override suspend fun saveImportedPlaylist(name: String, description: String?, artworkUrl: String?, tracks: List<Track>, source: com.groove.music.domain.model.PlaylistSource?) = throw NotImplementedError()
            override suspend fun renamePlaylist(playlistId: String, newName: String, newDescription: String?) {}
            override suspend fun deletePlaylist(playlistId: String) {}
            override suspend fun addTrackToPlaylist(playlistId: String, track: Track) {}
            override suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) {}
            override suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {}
            override suspend fun scanLocalAudio() = 0
            override suspend fun getTrackById(trackId: String): Track? = null
            override suspend fun markTrackDownloaded(track: Track, downloaded: Boolean, exportedUri: String?) {}
            override suspend fun getTrackMemory(trackId: String): TrackMemory? = null
            override suspend fun saveTrackMemory(memory: TrackMemory) {}
            override suspend fun deleteTrackMemory(trackId: String) {}
        }
        return PlaylistImporter(
            okHttpClient = okHttp,
            json = json,
            innerTubeClient = innerTubeClient,
            innerTubeParser = parser,
            musicRepository = dummyMusicRepo,
            libraryRepository = dummyLibRepo,
            downloader = DownloaderImpl(okHttp),
        )
    }

    @Test
    fun `parses Spotify, YouTube Music, and plain tracklist sources`() {
        val importer = createImporter()

        val spPlaylist = importer.parseInputSource("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123")
        assertEquals(ParsedSource.Spotify("playlist", "37i9dQZF1DXcBWIGoYBM5M"), spPlaylist)

        val spIntlAlbum = importer.parseInputSource("https://open.spotify.com/intl-en/album/4aawyAB9vmqN3uQ7FjRGTy")
        assertEquals(ParsedSource.Spotify("album", "4aawyAB9vmqN3uQ7FjRGTy"), spIntlAlbum)

        val ytMusic = importer.parseInputSource("https://music.youtube.com/playlist?list=PL1234567890abcdef")
        assertEquals(ParsedSource.YouTube("PL1234567890abcdef"), ytMusic)

        val plain = importer.parseInputSource("Blinding Lights - The Weeknd\nGet Lucky - Daft Punk")
        assertTrue(plain is ParsedSource.PlainTrackList)
        assertEquals(2, (plain as ParsedSource.PlainTrackList).lines.size)
    }

    @Test
    fun `parses Spotify embed NEXT_DATA html cleanly`() {
        val importer = createImporter()
        val fakeHtml = """
            <html><head></head><body>
            <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"type":"playlist","name":"Night Drive","subtitle":"Curated","visualIdentity":{"image":[{"url":"https://i.scdn.co/art640.jpg"}]},"trackList":[{"title":"Midnight City","subtitle":"M83","duration":243000},{"title":"Nightcall","subtitle":"Kavinsky","duration":258000}]}}}}}}</script>
            </body></html>
        """.trimIndent()

        val extracted = importer.parseSpotifyEmbedHtml(fakeHtml)
        assertNotNull(extracted)
        assertEquals("Night Drive", extracted?.title)
        assertEquals("https://i.scdn.co/art640.jpg", extracted?.artworkUrl)
        assertEquals(2, extracted?.tracks?.size)
        assertEquals("Midnight City", extracted?.tracks?.get(0)?.title)
        assertEquals("M83", extracted?.tracks?.get(0)?.artist)
    }

    @Test
    fun `importFromInput handles concurrent stub resolution without Flow coroutine invariant crash`() = runBlocking {
        // Closed local port causes instant connection refusal so InnerTube search fails fast without internet
        val closedPort = java.net.ServerSocket(0).use { it.localPort }
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.newBuilder()
                    .scheme("http")
                    .host("127.0.0.1")
                    .port(closedPort)
                    .build()
                chain.proceed(chain.request().newBuilder().url(url).build())
            }
            .build()
        val json = Json { ignoreUnknownKeys = true }
        val ktor = HttpClient(OkHttp) { engine { preconfigured = okHttp } }
        val importer = PlaylistImporter(
            okHttpClient = okHttp,
            json = json,
            innerTubeClient = InnerTubeClient(ktor, json),
            innerTubeParser = InnerTubeParser(),
            musicRepository = createImporter().let {
                object : MusicRepository {
                    override suspend fun getHomeFeed(): Result<HomeFeed> = Result.failure(NotImplementedError())
                    override suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> = emptyList()
                    override suspend fun search(query: String, filter: SearchFilter): Result<SearchResult> = Result.failure(NotImplementedError())
                    override suspend fun getBrowseCategories(): Result<List<BrowseCategory>> = Result.failure(NotImplementedError())
                    override suspend fun getCategoryContent(browseId: String, params: String?): Result<List<HomeShelf>> = Result.failure(NotImplementedError())
                    override suspend fun getAlbum(browseId: String): Result<Album> = Result.failure(NotImplementedError())
                    override suspend fun getArtist(browseId: String): Result<Artist> = Result.failure(NotImplementedError())
                    override suspend fun getPlaylist(browseId: String): Result<Playlist> = Result.failure(NotImplementedError())
                    override suspend fun getUpNextRadio(videoId: String, excludeIds: Set<String>): Result<List<Track>> = Result.failure(NotImplementedError())
                }
            },
            libraryRepository = object : LibraryRepository {
                override fun observeLikedTracks(): Flow<List<Track>> = emptyFlow()
                override fun observeLikedTrackIds(): Flow<Set<String>> = emptyFlow()
                override fun observeLocalTracks(): Flow<List<Track>> = emptyFlow()
                override fun observeDownloadedTracks(): Flow<List<Track>> = emptyFlow()
                override fun observePlaylists(): Flow<List<Playlist>> = emptyFlow()
                override fun observePlaylistWithTracks(playlistId: String): Flow<Playlist?> = emptyFlow()
                override fun observeRecentHistory(limit: Int): Flow<List<Track>> = emptyFlow()
                override fun observeMostPlayedTracks(limit: Int): Flow<List<Track>> = emptyFlow()
                override fun observeSearchHistory(limit: Int): Flow<List<String>> = emptyFlow()
                override fun observeListeningStats() = emptyFlow<com.groove.music.domain.model.ListeningStats>()
                override suspend fun toggleLike(track: Track) = false
                override suspend fun isLiked(trackId: String) = false
                override suspend fun upsertTrack(track: Track) {}
                override suspend fun upsertTracks(tracks: List<Track>) {}
                override suspend fun updateTrackMetadata(trackId: String, title: String, artist: String, album: String?, artworkUrl: String?) {}
                override suspend fun recordPlay(track: Track, playedMs: Long) {}
                override suspend fun saveSearchQuery(query: String) {}
                override suspend fun deleteSearchQuery(query: String) {}
                override suspend fun clearSearchHistory() {}
                override suspend fun createPlaylist(name: String, description: String?, initialTrack: Track?) = throw NotImplementedError()
                override suspend fun saveQueueAsPlaylist(name: String, tracks: List<Track>) = throw NotImplementedError()
                override suspend fun saveImportedPlaylist(name: String, description: String?, artworkUrl: String?, tracks: List<Track>, source: com.groove.music.domain.model.PlaylistSource?) = throw NotImplementedError()
                override suspend fun renamePlaylist(playlistId: String, newName: String, newDescription: String?) {}
                override suspend fun deletePlaylist(playlistId: String) {}
                override suspend fun addTrackToPlaylist(playlistId: String, track: Track) {}
                override suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) {}
                override suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {}
                override suspend fun scanLocalAudio() = 0
                override suspend fun getTrackById(trackId: String): Track? = null
                override suspend fun markTrackDownloaded(track: Track, downloaded: Boolean, exportedUri: String?) {}
                override suspend fun getTrackMemory(trackId: String): TrackMemory? = null
                override suspend fun saveTrackMemory(memory: TrackMemory) {}
                override suspend fun deleteTrackMemory(trackId: String) {}
            },
            downloader = DownloaderImpl(okHttp),
        )

        val states = importer.importFromInput(
            "Track One - Artist A\nTrack Two - Artist B\nTrack Three - Artist C\nTrack Four - Artist D"
        ).toList()

        assertTrue(states.any { it is ImportState.Resolving && it.resolvedCount >= 3 })
        assertTrue(states.last() is ImportState.Failed)
    }
}
