package com.groove.music.domain.model

data class Album(
    val id: String,
    val browseId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val year: String? = null,
    val artworkUrl: String? = null,
    val trackCount: Int = 0,
    val tracks: List<Track> = emptyList(),
)

data class Artist(
    val id: String,
    val browseId: String,
    val name: String,
    val subscriberCount: String? = null,
    val description: String? = null,
    val artworkUrl: String? = null,
    val topTracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
)

data class Playlist(
    val id: String,
    val name: String,
    val description: String? = null,
    val artworkUrl: String? = null,
    val collageArtworkUrls: List<String> = emptyList(),
    val isLocal: Boolean = true,
    val isEditable: Boolean = true,
    val browseId: String? = null,
    val trackCount: Int = 0,
    val tracks: List<Track> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Where this playlist was imported from (Spotify, YouTube, a link), so it can be refreshed. */
    val source: PlaylistSource? = null,
    val lastSyncedAt: Long = 0L,
) {
    val totalDurationMs: Long
        get() = tracks.sumOf { it.durationMs.coerceAtLeast(0L) }
}

/**
 * The origin of an imported playlist. [id] is the provider's own playlist id
 * (Spotify playlist id, YouTube playlist id, or "liked" for a liked-songs collection).
 */
data class PlaylistSource(
    val provider: String,
    val id: String,
    val url: String? = null,
) {
    companion object {
        const val SPOTIFY = "spotify"
        const val YOUTUBE = "youtube"
        const val LINK = "link"
        const val LIKED_ID = "liked"
    }
}

enum class ShelfLayout {
    CAROUSEL_SQUARE,
    CAROUSEL_TRACKS,
    MOOD_GRID,
}

sealed interface BrowseItem {
    val id: String
    val title: String
    val subtitle: String
    val artworkUrl: String?

    data class TrackItem(val track: Track) : BrowseItem {
        override val id: String = track.id
        override val title: String = track.title
        override val subtitle: String = track.artist
        override val artworkUrl: String? = track.artworkUrl
    }

    data class AlbumItem(val album: Album) : BrowseItem {
        override val id: String = album.browseId
        override val title: String = album.title
        override val subtitle: String = listOfNotNull(album.artist, album.year).joinToString(" • ")
        override val artworkUrl: String? = album.artworkUrl
    }

    data class ArtistItem(val artist: Artist) : BrowseItem {
        override val id: String = artist.browseId
        override val title: String = artist.name
        override val subtitle: String = artist.subscriberCount ?: "Artist"
        override val artworkUrl: String? = artist.artworkUrl
    }

    data class PlaylistItem(val playlist: Playlist) : BrowseItem {
        override val id: String = playlist.browseId ?: playlist.id
        override val title: String = playlist.name
        override val subtitle: String = playlist.description ?: "Playlist"
        override val artworkUrl: String? = playlist.artworkUrl
    }

    data class MoodCategoryItem(val category: BrowseCategory) : BrowseItem {
        override val id: String = category.id
        override val title: String = category.title
        override val subtitle: String = "Mood & Genre"
        override val artworkUrl: String? = null
    }
}

data class HomeShelf(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val layout: ShelfLayout = ShelfLayout.CAROUSEL_SQUARE,
    val items: List<BrowseItem> = emptyList(),
)

data class BrowseCategory(
    val id: String,
    val title: String,
    val browseId: String,
    val params: String? = null,
    val accentColorArgb: Long,
)

data class HomeFeed(
    val shelves: List<HomeShelf> = emptyList(),
    val quickPicks: List<Track> = emptyList(),
    val trendingTracks: List<Track> = emptyList(),
    val moodCategories: List<BrowseCategory> = emptyList(),
)

enum class SearchFilter(val label: String, val innerTubeParams: String?) {
    SONGS("Songs", "EgWKAQIIAWoKEAkQBRAKEAMQBQ%3D%3D"),
    ALL("All", null),
    ALBUMS("Albums", "EgWKAQIYAWoKEAkQBRAKEAMQBQ%3D%3D"),
    ARTISTS("Artists", "EgWKAQIgAWoKEAkQBRAKEAMQBQ%3D%3D"),
    PLAYLISTS("Playlists", "EgWKAQIoAWoKEAkQBRAKEAMQBQ%3D%3D"),
    /** Music videos (not shown as a search chip; used to find a song's video). */
    VIDEOS("Videos", "EgWKAQIQAWoKEAkQBRAKEAMQBQ%3D%3D"),
}

data class SearchSuggestion(
    val text: String,
    val query: String,
    val isHistory: Boolean = false,
)

data class SearchResult(
    val query: String,
    val topResult: BrowseItem? = null,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
)
