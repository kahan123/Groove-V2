package com.groove.music.data.repository

import com.groove.music.data.local.db.GrooveDao
import com.groove.music.data.remote.innertube.InnerTubeClient
import com.groove.music.data.remote.innertube.InnerTubeParser
import com.groove.music.domain.model.Album
import com.groove.music.domain.model.Artist
import com.groove.music.domain.model.BrowseCategory
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.HomeFeed
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.SearchResult
import com.groove.music.domain.model.SearchSuggestion
import com.groove.music.domain.model.ShelfLayout
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.domain.usecase.HomeFeedRanker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepositoryImpl @Inject constructor(
    private val innerTubeClient: InnerTubeClient,
    private val parser: InnerTubeParser,
    private val grooveDao: GrooveDao,
) : MusicRepository {

    override suspend fun getHomeFeed(): Result<HomeFeed> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val homeDeferred = async { runCatching { innerTubeClient.browse("FEmusic_home") }.getOrNull() }
                val exploreDeferred = async { runCatching { innerTubeClient.browse("FEmusic_explore") }.getOrNull() }
                val moodsDeferred = async { runCatching { innerTubeClient.browse("FEmusic_moods_and_genres") }.getOrNull() }

                val recentHistory = grooveDao.getRecentHistoryTracksOnce(25).map { it.toDomain() }
                val likedTracks = grooveDao.observeLikedTracks().first().map { it.toDomain() }
                val dislikedIds = grooveDao.getDislikedTrackIdsOnce().toHashSet()
                val seeds = HomeFeedRanker.buildRecommendationSeeds(recentHistory, likedTracks, limit = 2)

                val personalizedDeferred = async {
                    if (seeds.isNotEmpty()) {
                        val seedQuery = "${seeds.first()} mix"
                        runCatching {
                            val json = innerTubeClient.search(seedQuery, SearchFilter.SONGS.innerTubeParams)
                            parser.parseSearchResult(seedQuery, json).tracks
                                .filterNot { it.id in dislikedIds }
                                .take(12)
                        }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                }

                // Nothing came through at all: say so, or an empty Home would take the place of the last good one.
                if (homeDeferred.await() == null && exploreDeferred.await() == null) throw java.io.IOException("No connection to the music catalogue")
                val homeShelves = homeDeferred.await()?.let(parser::parseBrowseShelves).orEmpty()
                val exploreShelves = exploreDeferred.await()?.let(parser::parseBrowseShelves).orEmpty()
                val moods = moodsDeferred.await()?.let(parser::parseMoodCategories).orEmpty()
                val personalizedTracks = personalizedDeferred.await()

                val allShelves = mutableListOf<HomeShelf>()
                if (personalizedTracks.isNotEmpty()) {
                    allShelves.add(
                        HomeShelf(
                            id = "personalized_for_you",
                            title = "Recommended For You",
                            subtitle = "Based on ${seeds.first()}",
                            layout = ShelfLayout.CAROUSEL_TRACKS,
                            items = personalizedTracks.map { BrowseItem.TrackItem(it) },
                        )
                    )
                }

                // Merge home shelves + explore shelves cleanly
                allShelves.addAll(homeShelves)
                exploreShelves.forEach { shelf ->
                    if (allShelves.none { it.title.equals(shelf.title, ignoreCase = true) }) {
                        allShelves.add(shelf)
                    }
                }

                val trendingTracks = allShelves
                    .firstOrNull { it.title.contains("Trending", ignoreCase = true) }
                    ?.items
                    ?.filterIsInstance<BrowseItem.TrackItem>()
                    ?.map { it.track }
                    .orEmpty()
                    .ifEmpty {
                        allShelves
                            .flatMap { it.items }
                            .filterIsInstance<BrowseItem.TrackItem>()
                            .map { it.track }
                            .take(15)
                    }

                val quickPicks = HomeFeedRanker.deduplicateTracks(
                    personalizedTracks + trendingTracks
                ).take(16)

                HomeFeed(
                    shelves = allShelves.filterNot { it.layout == ShelfLayout.MOOD_GRID && moods.isNotEmpty() },
                    quickPicks = quickPicks,
                    trendingTracks = trendingTracks,
                    moodCategories = moods.take(18),
                )
            }
        }
    }

    override suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        runCatching {
            val json = innerTubeClient.searchSuggestions(query)
            parser.parseSearchSuggestions(json)
        }.getOrDefault(emptyList())
    }

    override suspend fun search(query: String, filter: SearchFilter): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val json = innerTubeClient.search(query, filter.innerTubeParams)
            val likedIds = grooveDao.observeLikedTrackIds().first().toHashSet()
            val dislikedIds = grooveDao.getDislikedTrackIdsOnce().toHashSet()
            val result = parser.parseSearchResult(query, json)
            result.copy(
                tracks = result.tracks.map {
                    it.copy(isLiked = it.id in likedIds, isDisliked = it.id in dislikedIds)
                },
            )
        }
    }

    override suspend fun getBrowseCategories(): Result<List<BrowseCategory>> = withContext(Dispatchers.IO) {
        runCatching {
            val json = innerTubeClient.browse("FEmusic_moods_and_genres")
            parser.parseMoodCategories(json)
        }
    }

    override suspend fun getCategoryContent(browseId: String, params: String?): Result<List<HomeShelf>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = innerTubeClient.browse(browseId, params)
                parser.parseBrowseShelves(json)
            }
        }

    override suspend fun getAlbum(browseId: String): Result<Album> = withContext(Dispatchers.IO) {
        runCatching {
            val json = innerTubeClient.browse(browseId)
            val likedIds = grooveDao.observeLikedTrackIds().first().toHashSet()
            val dislikedIds = grooveDao.getDislikedTrackIdsOnce().toHashSet()
            val album = parser.parseAlbum(browseId, json)
            album.copy(
                tracks = album.tracks.map {
                    it.copy(isLiked = it.id in likedIds, isDisliked = it.id in dislikedIds)
                }
            )
        }
    }

    override suspend fun getArtist(browseId: String): Result<Artist> = withContext(Dispatchers.IO) {
        runCatching {
            val json = innerTubeClient.browse(browseId)
            val likedIds = grooveDao.observeLikedTrackIds().first().toHashSet()
            val dislikedIds = grooveDao.getDislikedTrackIdsOnce().toHashSet()
            val artist = parser.parseArtist(browseId, json)
            artist.copy(
                topTracks = artist.topTracks.map {
                    it.copy(isLiked = it.id in likedIds, isDisliked = it.id in dislikedIds)
                }
            )
        }
    }

    override suspend fun getPlaylist(browseId: String): Result<Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val json = innerTubeClient.browse(browseId)
            val likedIds = grooveDao.observeLikedTrackIds().first().toHashSet()
            val dislikedIds = grooveDao.getDislikedTrackIdsOnce().toHashSet()
            val firstPage = parser.parsePlaylist(browseId, json)
            // YouTube Music returns ~100 songs per page; follow continuations so long playlists come in whole.
            val all = firstPage.tracks.toMutableList()
            var token = parser.findPlaylistContinuation(json)
            var pages = 0
            val seenTokens = HashSet<String>()
            while (token != null && pages < MAX_PLAYLIST_PAGES && seenTokens.add(token)) {
                val page = runCatching { innerTubeClient.browseContinuation(token) }.getOrNull() ?: break
                val (more, next) = parser.parsePlaylistContinuation(page, firstPage.artworkUrl)
                if (more.isEmpty()) break
                all += more
                token = next
                pages++
            }
            firstPage.copy(
                trackCount = all.size,
                tracks = all.map { it.copy(isLiked = it.id in likedIds, isDisliked = it.id in dislikedIds) },
            )
        }
    }

    override suspend fun getUpNextRadio(videoId: String, excludeIds: Set<String>): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val initialJson = innerTubeClient.next(videoId = videoId, playlistId = "RDAMVM$videoId")
                val parsed = parser.parseUpNextQueue(initialJson)
                val radioTracks = if (parsed.tracks.size <= 1 && !parsed.radioPlaylistId.isNullOrBlank()) {
                    val radioJson = innerTubeClient.next(videoId = videoId, playlistId = parsed.radioPlaylistId)
                    parser.parseUpNextQueue(radioJson).tracks
                } else {
                    parsed.tracks
                }
                val likedIds = grooveDao.observeLikedTrackIds().first().toHashSet()
                val dislikedIds = grooveDao.getDislikedTrackIdsOnce().toHashSet()
                radioTracks
                    .filterNot { it.id == videoId || it.id in excludeIds || it.id in dislikedIds }
                    .distinctBy { it.id }
                    .map { it.copy(isLiked = it.id in likedIds, isDisliked = false) }
            }
        }

    private companion object {
        /** 50 pages ≈ 5,000 songs: enough for any real playlist, bounded so a bad token can't loop forever. */
        const val MAX_PLAYLIST_PAGES = 50
    }
}
