package com.groove.music.data.remote.innertube

import com.groove.music.domain.model.Album
import com.groove.music.domain.model.Artist
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.BrowseCategory
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.SearchResult
import com.groove.music.domain.model.SearchSuggestion
import com.groove.music.domain.model.ShelfLayout
import com.groove.music.domain.model.Track
import com.groove.music.domain.usecase.DurationParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InnerTubeParser @Inject constructor() {

    private val curatedMoodColors = listOf(
        0xFF1DB954L,
        0xFF7C4DFFL,
        0xFFE91E63L,
        0xFF00B0FFL,
        0xFFFF6D00L,
        0xFF00BFA5L,
        0xFFFFAB00L,
        0xFFEC407AL,
    )

    fun parseBrowseShelves(root: JsonObject): List<HomeShelf> {
        val sections = root.extractSectionListContents()
        val shelves = mutableListOf<HomeShelf>()

        sections.forEachIndexed { index, element ->
            val obj = element.asObj() ?: return@forEachIndexed
            obj.obj("musicCarouselShelfRenderer")?.let { carousel ->
                parseCarouselShelf(carousel, "carousel_$index")?.let(shelves::add)
            }
            obj.obj("musicShelfRenderer")?.let { shelf ->
                val title = shelf.obj("title")?.runsText().orEmpty().ifBlank { "Tracks" }
                val tracks = shelf.arr("contents").mapNotNull { item ->
                    item.asObj()?.obj("musicResponsiveListItemRenderer")?.let { parseResponsiveTrack(it) }
                }
                if (tracks.isNotEmpty()) {
                    shelves.add(
                        HomeShelf(
                            id = "shelf_$index",
                            title = title,
                            layout = ShelfLayout.CAROUSEL_TRACKS,
                            items = tracks.map { BrowseItem.TrackItem(it) },
                        )
                    )
                }
            }
            obj.obj("gridRenderer")?.let { grid ->
                val title = grid.obj("header")?.obj("gridHeaderRenderer")?.obj("title")?.runsText().orEmpty()
                val items = grid.arr("items").mapIndexedNotNull { idx, item ->
                    val itemObj = item.asObj() ?: return@mapIndexedNotNull null
                    itemObj.obj("musicTwoRowItemRenderer")?.let { parseTwoRowItem(it) }
                        ?: itemObj.obj("musicNavigationButtonRenderer")?.let {
                            BrowseItem.MoodCategoryItem(parseMoodButton(it, idx))
                        }
                }
                if (items.isNotEmpty()) {
                    val layout = if (items.first() is BrowseItem.MoodCategoryItem) {
                        ShelfLayout.MOOD_GRID
                    } else {
                        ShelfLayout.CAROUSEL_SQUARE
                    }
                    shelves.add(
                        HomeShelf(
                            id = "grid_$index",
                            title = title.ifBlank { "Explore" },
                            layout = layout,
                            items = items,
                        )
                    )
                }
            }
        }
        return shelves
    }

    fun parseMoodCategories(root: JsonObject): List<BrowseCategory> {
        val sections = root.extractSectionListContents()
        val categories = mutableListOf<BrowseCategory>()
        var colorCursor = 0
        sections.forEach { sec ->
            val obj = sec.asObj() ?: return@forEach
            obj.obj("gridRenderer")?.arr("items")?.forEach { item ->
                item.asObj()?.obj("musicNavigationButtonRenderer")?.let { btn ->
                    categories.add(parseMoodButton(btn, colorCursor++))
                }
            }
            obj.obj("musicCarouselShelfRenderer")?.arr("contents")?.forEach { item ->
                item.asObj()?.obj("musicNavigationButtonRenderer")?.let { btn ->
                    categories.add(parseMoodButton(btn, colorCursor++))
                }
            }
        }
        return categories
    }

    fun parseSearchSuggestions(root: JsonObject): List<SearchSuggestion> {
        val results = mutableListOf<SearchSuggestion>()
        root.arr("contents").forEach { section ->
            val contents = section.asObj()
                ?.obj("searchSuggestionsSectionRenderer")
                ?.arr("contents") ?: return@forEach

            contents.forEach { entry ->
                val entryObj = entry.asObj() ?: return@forEach
                entryObj.obj("searchSuggestionRenderer")?.let { renderer ->
                    val displayText = renderer.obj("suggestion")?.runsText().orEmpty()
                    val query = renderer.obj("navigationEndpoint")
                        ?.obj("searchEndpoint")
                        ?.str("query")
                        ?: displayText
                    if (query.isNotBlank()) {
                        results.add(SearchSuggestion(text = displayText.ifBlank { query }, query = query))
                    }
                }
                entryObj.obj("musicResponsiveListItemRenderer")?.let { itemRenderer ->
                    val title = itemRenderer.flexColumnText(0)
                    val subtitle = itemRenderer.flexColumnText(1)
                    if (!title.isNullOrBlank()) {
                        val combined = if (!subtitle.isNullOrBlank()) "$title — $subtitle" else title
                        results.add(SearchSuggestion(text = combined, query = title))
                    }
                }
            }
        }
        return results.distinctBy { it.query.lowercase() }
    }

    fun parseSearchResult(query: String, root: JsonObject): SearchResult {
        val tabs = root.obj("contents")
            ?.obj("tabbedSearchResultsRenderer")
            ?.arr("tabs") ?: JsonArray(emptyList())

        val sectionContents = tabs.firstOrNull()
            ?.asObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents") ?: JsonArray(emptyList())

        var topResult: BrowseItem? = null
        val tracks = mutableListOf<Track>()
        val albums = mutableListOf<Album>()
        val artists = mutableListOf<Artist>()
        val playlists = mutableListOf<Playlist>()

        fun consumeShelf(shelf: JsonObject) {
            val shelfTitle = shelf.obj("title")?.runsText()?.lowercase().orEmpty()
            shelf.arr("contents").forEach { row ->
                val renderer = row.asObj()?.obj("musicResponsiveListItemRenderer") ?: return@forEach
                val parsed = parseResponsiveItem(renderer, shelfTitleHint = shelfTitle) ?: return@forEach
                when (parsed) {
                    is BrowseItem.TrackItem -> tracks.add(parsed.track)
                    is BrowseItem.AlbumItem -> albums.add(parsed.album)
                    is BrowseItem.ArtistItem -> artists.add(parsed.artist)
                    is BrowseItem.PlaylistItem -> playlists.add(parsed.playlist)
                    is BrowseItem.MoodCategoryItem -> Unit
                }
            }
        }

        sectionContents.forEach { sec ->
            val obj = sec.asObj() ?: return@forEach
            obj.obj("musicCardShelfRenderer")?.let { card ->
                topResult = parseCardShelfTopResult(card)
                card.arr("contents").forEach { extra ->
                    extra.asObj()?.obj("musicResponsiveListItemRenderer")?.let { renderer ->
                        when (val item = parseResponsiveItem(renderer)) {
                            is BrowseItem.TrackItem -> tracks.add(item.track)
                            is BrowseItem.AlbumItem -> albums.add(item.album)
                            is BrowseItem.ArtistItem -> artists.add(item.artist)
                            is BrowseItem.PlaylistItem -> playlists.add(item.playlist)
                            else -> Unit
                        }
                    }
                }
            }
            obj.obj("musicShelfRenderer")?.let(::consumeShelf)
            obj.obj("itemSectionRenderer")?.arr("contents")?.forEach { inner ->
                inner.asObj()?.obj("musicShelfRenderer")?.let(::consumeShelf)
            }
        }

        return SearchResult(
            query = query,
            topResult = topResult,
            tracks = tracks.distinctBy { it.id },
            albums = albums.distinctBy { it.browseId },
            artists = artists.distinctBy { it.browseId },
            playlists = playlists.distinctBy { it.browseId ?: it.id },
        )
    }

    fun parseAlbum(browseId: String, root: JsonObject): Album {
        val header = extractDetailHeader(root)
        val albumTitle = header.title.ifBlank { "Album" }
        val albumArtist = header.subtitleParts.firstOrNull { !it.equals("Album", true) && !it.all(Char::isDigit) }
            ?: "Various Artists"
        val year = header.subtitleParts.firstOrNull { it.length == 4 && it.all(Char::isDigit) }
        val artwork = header.artworkUrl

        val tracks = mutableListOf<Track>()
        extractDetailTrackShelves(root).forEach { shelf ->
            shelf.arr("contents").forEach { row ->
                val renderer = row.asObj()?.obj("musicResponsiveListItemRenderer") ?: return@forEach
                val parsed = parseResponsiveTrack(
                    renderer = renderer,
                    fallbackArtist = albumArtist,
                    fallbackAlbum = albumTitle,
                    fallbackAlbumId = browseId,
                    fallbackArtwork = artwork,
                )
                if (parsed != null) tracks.add(parsed)
            }
        }

        return Album(
            id = browseId,
            browseId = browseId,
            title = albumTitle,
            artist = albumArtist,
            year = year,
            artworkUrl = artwork,
            trackCount = tracks.size,
            tracks = tracks,
        )
    }

    fun parsePlaylist(browseId: String, root: JsonObject): Playlist {
        val header = extractDetailHeader(root)
        val title = header.title.ifBlank { "Playlist" }
        val subtitle = header.subtitleParts.joinToString(" • ").ifBlank { null }
        val artwork = header.artworkUrl

        val tracks = mutableListOf<Track>()
        extractDetailTrackShelves(root).forEach { shelf ->
            shelf.arr("contents").forEach { row ->
                val renderer = row.asObj()?.obj("musicResponsiveListItemRenderer") ?: return@forEach
                parseResponsiveTrack(renderer, fallbackArtwork = artwork)?.let(tracks::add)
            }
        }

        return Playlist(
            id = browseId,
            name = title,
            description = header.description ?: subtitle,
            artworkUrl = artwork ?: tracks.firstOrNull()?.artworkUrl,
            isLocal = false,
            isEditable = false,
            browseId = browseId,
            trackCount = tracks.size,
            tracks = tracks,
        )
    }

    /** Token for the next page of a long playlist, or null when this page was the last. */
    fun findPlaylistContinuation(root: JsonObject): String? {
        val shelves = extractDetailTrackShelves(root)
        for (shelf in shelves) {
            continuationTokenIn(shelf)?.let { return it }
        }
        return null
    }

    /** Tracks and next-page token from a playlist continuation response (old and new response shapes). */
    fun parsePlaylistContinuation(root: JsonObject, fallbackArtwork: String?): Pair<List<Track>, String?> {
        val items = mutableListOf<JsonElement>()
        var token: String? = null
        root.arr("onResponseReceivedActions").forEach { action ->
            val append = action.asObj()?.obj("appendContinuationItemsAction") ?: return@forEach
            items.addAll(append.arr("continuationItems"))
        }
        root.obj("continuationContents")?.obj("musicPlaylistShelfContinuation")?.let { cont ->
            items.addAll(cont.arr("contents"))
            token = cont.arr("continuations").firstOrNull()?.asObj()
                ?.obj("nextContinuationData")?.str("continuation")
        }
        val tracks = mutableListOf<Track>()
        items.forEach { row ->
            val obj = row.asObj() ?: return@forEach
            obj.obj("musicResponsiveListItemRenderer")?.let { renderer ->
                parseResponsiveTrack(renderer, fallbackArtwork = fallbackArtwork)?.let(tracks::add)
            }
            obj.obj("continuationItemRenderer")?.let { token = token ?: it.continuationCommandToken() }
        }
        return tracks to token
    }

    private fun continuationTokenIn(shelf: JsonObject): String? {
        shelf.arr("contents").lastOrNull()?.asObj()?.obj("continuationItemRenderer")
            ?.continuationCommandToken()?.let { return it }
        return shelf.arr("continuations").firstOrNull()?.asObj()
            ?.obj("nextContinuationData")?.str("continuation")
    }

    private fun JsonObject.continuationCommandToken(): String? =
        obj("continuationEndpoint")?.obj("continuationCommand")?.str("token")

    fun parseArtist(browseId: String, root: JsonObject): Artist {
        val headerObj = root.obj("header")
        val immersive = headerObj?.obj("musicImmersiveHeaderRenderer")
            ?: headerObj?.obj("musicVisualHeaderRenderer")
            ?: headerObj?.obj("musicResponsiveHeaderRenderer")

        val name = immersive?.obj("title")?.runsText().orEmpty().ifBlank { "Artist" }
        val description = immersive?.obj("description")?.runsText()
        val subs = immersive?.obj("subscriptionButton")
            ?.obj("subscribeButtonRenderer")
            ?.obj("subscriberCountText")
            ?.runsText()
        val artwork = immersive?.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.extractBestThumbnail()
            ?: immersive?.obj("foregroundThumbnail")
                ?.obj("musicThumbnailRenderer")
                ?.extractBestThumbnail()

        val topTracks = mutableListOf<Track>()
        val albums = mutableListOf<Album>()

        root.extractSectionListContents().forEach { sec ->
            val obj = sec.asObj() ?: return@forEach
            obj.obj("musicShelfRenderer")?.arr("contents")?.forEach { row ->
                row.asObj()?.obj("musicResponsiveListItemRenderer")?.let {
                    parseResponsiveTrack(it, fallbackArtist = name)?.let(topTracks::add)
                }
            }
            obj.obj("musicCarouselShelfRenderer")?.arr("contents")?.forEach { item ->
                val twoRow = item.asObj()?.obj("musicTwoRowItemRenderer") ?: return@forEach
                when (val parsed = parseTwoRowItem(twoRow)) {
                    is BrowseItem.AlbumItem -> albums.add(parsed.album)
                    is BrowseItem.TrackItem -> topTracks.add(parsed.track)
                    else -> Unit
                }
            }
        }

        return Artist(
            id = browseId,
            browseId = browseId,
            name = name,
            subscriberCount = subs,
            description = description,
            artworkUrl = artwork,
            topTracks = topTracks.distinctBy { it.id },
            albums = albums.distinctBy { it.browseId },
        )
    }

    data class ParsedNextQueue(
        val tracks: List<Track>,
        val radioPlaylistId: String?,
    )

    fun parseUpNextQueue(root: JsonObject): ParsedNextQueue {
        val panel = root.obj("contents")
            ?.obj("singleColumnMusicWatchNextResultsRenderer")
            ?.obj("tabbedRenderer")
            ?.obj("watchNextTabbedResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNull()
            ?.asObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("musicQueueRenderer")
            ?.obj("content")
            ?.obj("playlistPanelRenderer")

        val playlistId = panel?.str("playlistId")
        var automixPlaylistId: String? = null
        val tracks = mutableListOf<Track>()

        panel?.arr("contents")?.forEach { entry ->
            val obj = entry.asObj() ?: return@forEach
            obj.obj("playlistPanelVideoRenderer")?.let { videoRenderer ->
                val videoId = videoRenderer.str("videoId") ?: return@forEach
                val title = videoRenderer.obj("title")?.runsText().orEmpty()
                val bylineParts = videoRenderer.obj("longBylineText")?.runsParts()
                    ?: videoRenderer.obj("shortBylineText")?.runsParts()
                    ?: emptyList()
                val artist = bylineParts.firstOrNull { !isSeparator(it) } ?: "Unknown Artist"
                val durationStr = videoRenderer.obj("lengthText")?.runsText()
                val artwork = videoRenderer.obj("thumbnail")?.extractBestThumbnail()
                if (title.isNotBlank()) {
                    tracks.add(
                        Track(
                            id = videoId,
                            title = title,
                            artist = artist,
                            durationMs = DurationParser.parseToMs(durationStr),
                            artworkUrl = artwork,
                            sourceType = AudioSourceType.STREAM,
                            streamQuality = AudioQualityInfo.DefaultStream,
                        )
                    )
                }
            }
            obj.obj("automixPreviewVideoRenderer")?.let { automix ->
                automixPlaylistId = automix.obj("content")
                    ?.obj("automixPlaylistVideoRenderer")
                    ?.obj("navigationEndpoint")
                    ?.obj("watchPlaylistEndpoint")
                    ?.str("playlistId")
            }
        }

        return ParsedNextQueue(
            tracks = tracks,
            radioPlaylistId = automixPlaylistId ?: playlistId,
        )
    }

    private fun parseCarouselShelf(carousel: JsonObject, id: String): HomeShelf? {
        val header = carousel.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
        val title = header?.obj("title")?.runsText().orEmpty().ifBlank { return null }
        val subtitle = header?.obj("strapline")?.runsText()

        val items = carousel.arr("contents").mapIndexedNotNull { idx, entry ->
            val obj = entry.asObj() ?: return@mapIndexedNotNull null
            obj.obj("musicTwoRowItemRenderer")?.let { parseTwoRowItem(it) }
                ?: obj.obj("musicResponsiveListItemRenderer")?.let { parseResponsiveItem(it) }
                ?: obj.obj("musicNavigationButtonRenderer")?.let {
                    BrowseItem.MoodCategoryItem(parseMoodButton(it, idx))
                }
        }
        if (items.isEmpty()) return null

        val layout = when {
            items.all { it is BrowseItem.TrackItem } -> ShelfLayout.CAROUSEL_TRACKS
            items.all { it is BrowseItem.MoodCategoryItem } -> ShelfLayout.MOOD_GRID
            else -> ShelfLayout.CAROUSEL_SQUARE
        }
        return HomeShelf(
            id = id,
            title = title,
            subtitle = subtitle,
            layout = layout,
            items = items,
        )
    }

    private fun parseTwoRowItem(renderer: JsonObject): BrowseItem? {
        val title = renderer.obj("title")?.runsText().orEmpty().ifBlank { return null }
        val subtitleParts = renderer.obj("subtitle")?.runsParts().orEmpty().filterNot(::isSeparator)
        val artwork = renderer.obj("thumbnailRenderer")
            ?.obj("musicThumbnailRenderer")
            ?.extractBestThumbnail()

        val nav = renderer.obj("navigationEndpoint")
        val watchEndpoint = nav?.obj("watchEndpoint")
        val browseEndpoint = nav?.obj("browseEndpoint")

        val videoId = watchEndpoint?.str("videoId")
        if (!videoId.isNullOrBlank()) {
            val artist = subtitleParts.firstOrNull { !it.equals("Song", true) && !it.equals("Video", true) }
                ?: "Unknown Artist"
            return BrowseItem.TrackItem(
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = 0L,
                    artworkUrl = artwork,
                    sourceType = AudioSourceType.STREAM,
                )
            )
        }

        val browseId = browseEndpoint?.str("browseId") ?: return null
        val pageType = browseEndpoint.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")
            .orEmpty()

        return when {
            pageType.contains("ALBUM") || browseId.startsWith("MPREb_") -> {
                val artist = subtitleParts.firstOrNull {
                    !it.equals("Album", true) && !it.equals("EP", true) && !it.equals("Single", true)
                } ?: "Unknown Artist"
                val year = subtitleParts.firstOrNull { it.length == 4 && it.all(Char::isDigit) }
                BrowseItem.AlbumItem(
                    Album(
                        id = browseId,
                        browseId = browseId,
                        title = title,
                        artist = artist,
                        year = year,
                        artworkUrl = artwork,
                    )
                )
            }
            pageType.contains("ARTIST") || browseId.startsWith("UC") -> {
                BrowseItem.ArtistItem(
                    Artist(
                        id = browseId,
                        browseId = browseId,
                        name = title,
                        subscriberCount = subtitleParts.lastOrNull(),
                        artworkUrl = artwork,
                    )
                )
            }
            else -> {
                BrowseItem.PlaylistItem(
                    Playlist(
                        id = browseId,
                        name = title,
                        description = subtitleParts.joinToString(" • ").ifBlank { null },
                        artworkUrl = artwork,
                        isLocal = false,
                        isEditable = false,
                        browseId = browseId,
                    )
                )
            }
        }
    }

    private fun parseCardShelfTopResult(card: JsonObject): BrowseItem? {
        val title = card.obj("title")?.runsText().orEmpty().ifBlank { return null }
        val subtitleParts = card.obj("subtitle")?.runsParts().orEmpty().filterNot(::isSeparator)
        val artwork = card.obj("thumbnail")?.obj("musicThumbnailRenderer")?.extractBestThumbnail()
        val onTap = card.obj("onTap")
        val videoId = onTap?.obj("watchEndpoint")?.str("videoId")
        if (!videoId.isNullOrBlank()) {
            val artist = subtitleParts.firstOrNull {
                !it.equals("Song", true) && !it.equals("Video", true) && !it.contains("views", true)
            } ?: "Unknown Artist"
            val duration = subtitleParts.lastOrNull { it.contains(":") }
            return BrowseItem.TrackItem(
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = DurationParser.parseToMs(duration),
                    artworkUrl = artwork,
                    sourceType = AudioSourceType.STREAM,
                )
            )
        }
        val browseId = onTap?.obj("browseEndpoint")?.str("browseId") ?: return null
        return when {
            browseId.startsWith("UC") -> BrowseItem.ArtistItem(
                Artist(
                    id = browseId,
                    browseId = browseId,
                    name = title,
                    subscriberCount = subtitleParts.lastOrNull(),
                    artworkUrl = artwork,
                )
            )
            browseId.startsWith("MPREb_") -> BrowseItem.AlbumItem(
                Album(
                    id = browseId,
                    browseId = browseId,
                    title = title,
                    artist = subtitleParts.getOrNull(1) ?: subtitleParts.firstOrNull().orEmpty(),
                    artworkUrl = artwork,
                )
            )
            else -> BrowseItem.PlaylistItem(
                Playlist(
                    id = browseId,
                    name = title,
                    description = subtitleParts.joinToString(" • "),
                    artworkUrl = artwork,
                    isLocal = false,
                    isEditable = false,
                    browseId = browseId,
                )
            )
        }
    }

    private fun parseResponsiveItem(renderer: JsonObject, shelfTitleHint: String = ""): BrowseItem? {
        val nav = renderer.obj("navigationEndpoint")
        val browseId = nav?.obj("browseEndpoint")?.str("browseId")
        val videoId = renderer.obj("playlistItemData")?.str("videoId")
            ?: nav?.obj("watchEndpoint")?.str("videoId")
            ?: renderer.obj("overlay")
                ?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")
                ?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")
                ?.obj("watchEndpoint")
                ?.str("videoId")

        if (!videoId.isNullOrBlank() && browseId == null) {
            return parseResponsiveTrack(renderer)?.let { BrowseItem.TrackItem(it) }
        }

        val title = renderer.flexColumnText(0) ?: return null
        val subtitleParts = renderer.flexColumnParts(1).filterNot(::isSeparator)
        val artwork = renderer.obj("thumbnail")?.obj("musicThumbnailRenderer")?.extractBestThumbnail()

        return when {
            browseId != null && (browseId.startsWith("UC") || shelfTitleHint.contains("artist")) -> {
                BrowseItem.ArtistItem(
                    Artist(
                        id = browseId,
                        browseId = browseId,
                        name = title,
                        subscriberCount = subtitleParts.lastOrNull(),
                        artworkUrl = artwork,
                    )
                )
            }
            browseId != null && (browseId.startsWith("MPREb_") || shelfTitleHint.contains("album")) -> {
                val artist = subtitleParts.firstOrNull {
                    !it.equals("Album", true) && !it.equals("EP", true) && !it.equals("Single", true)
                } ?: "Unknown Artist"
                val year = subtitleParts.firstOrNull { it.length == 4 && it.all(Char::isDigit) }
                BrowseItem.AlbumItem(
                    Album(
                        id = browseId,
                        browseId = browseId,
                        title = title,
                        artist = artist,
                        year = year,
                        artworkUrl = artwork,
                    )
                )
            }
            browseId != null -> {
                BrowseItem.PlaylistItem(
                    Playlist(
                        id = browseId,
                        name = title,
                        description = subtitleParts.joinToString(" • ").ifBlank { null },
                        artworkUrl = artwork,
                        isLocal = false,
                        isEditable = false,
                        browseId = browseId,
                    )
                )
            }
            !videoId.isNullOrBlank() -> parseResponsiveTrack(renderer)?.let { BrowseItem.TrackItem(it) }
            else -> null
        }
    }

    private fun parseResponsiveTrack(
        renderer: JsonObject,
        fallbackArtist: String? = null,
        fallbackAlbum: String? = null,
        fallbackAlbumId: String? = null,
        fallbackArtwork: String? = null,
    ): Track? {
        val videoId = renderer.obj("playlistItemData")?.str("videoId")
            ?: renderer.obj("overlay")
                ?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")
                ?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")
                ?.obj("watchEndpoint")
                ?.str("videoId")
            ?: renderer.obj("navigationEndpoint")
                ?.obj("watchEndpoint")
                ?.str("videoId")
            ?: return null

        val title = renderer.flexColumnText(0) ?: return null
        val col1Parts = renderer.flexColumnParts(1).filterNot(::isSeparator)
        val col2Parts = renderer.flexColumnParts(2).filterNot(::isSeparator)
        val fixedDuration = renderer.arr("fixedColumns").firstOrNull()
            ?.asObj()
            ?.obj("musicResponsiveListItemFixedColumnRenderer")
            ?.obj("text")
            ?.runsText()

        val durationStr = fixedDuration
            ?: col1Parts.lastOrNull { it.contains(":") }
            ?: col2Parts.lastOrNull { it.contains(":") }

        val cleanMeta = col1Parts.filterNot {
            it == durationStr ||
                it.equals("Song", true) ||
                it.equals("Video", true) ||
                it.contains("plays", true) ||
                it.contains("views", true)
        }

        val artist = cleanMeta.firstOrNull() ?: fallbackArtist ?: "Unknown Artist"
        val album = cleanMeta.getOrNull(1) ?: fallbackAlbum
        val artwork = renderer.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.extractBestThumbnail()
            ?: fallbackArtwork

        return Track(
            id = videoId,
            title = title,
            artist = artist,
            album = album,
            albumId = fallbackAlbumId,
            durationMs = DurationParser.parseToMs(durationStr),
            artworkUrl = artwork,
            sourceType = AudioSourceType.STREAM,
            streamQuality = AudioQualityInfo.DefaultStream,
        )
    }

    private fun parseMoodButton(btn: JsonObject, index: Int): BrowseCategory {
        val title = btn.obj("buttonText")?.runsText().orEmpty().ifBlank { "Mood" }
        val browseEndpoint = btn.obj("clickCommand")?.obj("browseEndpoint")
        val browseId = browseEndpoint?.str("browseId") ?: "FEmusic_moods_and_genres"
        val params = browseEndpoint?.str("params")
        val rawColor = btn.obj("solid")?.long("leftStripeColor")
            ?: curatedMoodColors[index % curatedMoodColors.size]
        val opaqueColor = rawColor or 0xFF000000L
        return BrowseCategory(
            id = "${browseId}_${params.orEmpty()}_$title",
            title = title,
            browseId = browseId,
            params = params,
            accentColorArgb = opaqueColor,
        )
    }

    private data class DetailHeader(
        val title: String = "",
        val subtitleParts: List<String> = emptyList(),
        val description: String? = null,
        val artworkUrl: String? = null,
    )

    private fun extractDetailHeader(root: JsonObject): DetailHeader {
        val twoColHeader = root.obj("contents")
            ?.obj("twoColumnBrowseResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNull()
            ?.asObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?.firstOrNull()
            ?.asObj()
            ?.obj("musicResponsiveHeaderRenderer")

        if (twoColHeader != null) {
            return DetailHeader(
                title = twoColHeader.obj("title")?.runsText().orEmpty(),
                subtitleParts = (twoColHeader.obj("subtitle")?.runsParts().orEmpty() +
                    twoColHeader.obj("straplineTextOne")?.runsParts().orEmpty())
                    .filterNot(::isSeparator),
                description = twoColHeader.obj("description")
                    ?.obj("musicDescriptionShelfRenderer")
                    ?.obj("description")
                    ?.runsText(),
                artworkUrl = twoColHeader.obj("thumbnail")
                    ?.obj("musicThumbnailRenderer")
                    ?.extractBestThumbnail(),
            )
        }

        val detailHeader = root.obj("header")?.obj("musicDetailHeaderRenderer")
        if (detailHeader != null) {
            return DetailHeader(
                title = detailHeader.obj("title")?.runsText().orEmpty(),
                subtitleParts = detailHeader.obj("subtitle")?.runsParts().orEmpty().filterNot(::isSeparator),
                description = detailHeader.obj("description")?.runsText(),
                artworkUrl = detailHeader.obj("thumbnail")
                    ?.obj("musicThumbnailRenderer")
                    ?.extractBestThumbnail(),
            )
        }

        return DetailHeader()
    }

    private fun extractDetailTrackShelves(root: JsonObject): List<JsonObject> {
        val twoCol = root.obj("contents")?.obj("twoColumnBrowseResultsRenderer")
        if (twoCol != null) {
            val secList = twoCol.obj("secondaryContents")?.obj("sectionListRenderer")?.arr("contents")
            if (secList != null) {
                return secList.mapNotNull { entry ->
                    val obj = entry.asObj() ?: return@mapNotNull null
                    obj.obj("musicPlaylistShelfRenderer") ?: obj.obj("musicShelfRenderer")
                }
            }
        }
        return root.extractSectionListContents().mapNotNull { entry ->
            val obj = entry.asObj() ?: return@mapNotNull null
            obj.obj("musicPlaylistShelfRenderer") ?: obj.obj("musicShelfRenderer")
        }
    }

    private fun JsonObject.extractSectionListContents(): JsonArray {
        return obj("contents")
            ?.obj("singleColumnBrowseResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNull()
            ?.asObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?: JsonArray(emptyList())
    }

    private fun JsonObject.flexColumnText(index: Int): String? {
        val col = arr("flexColumns").getOrNull(index)?.asObj()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?: return null
        return col.obj("text")?.runsText()?.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.flexColumnParts(index: Int): List<String> {
        val col = arr("flexColumns").getOrNull(index)?.asObj()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?: return emptyList()
        return col.obj("text")?.runsParts().orEmpty()
    }

    private fun JsonObject.extractBestThumbnail(): String? {
        val thumbs = obj("thumbnail")?.arr("thumbnails") ?: arr("thumbnails")
        val rawUrl = thumbs.lastOrNull()?.asObj()?.str("url") ?: return null
        return upgradeThumbnailUrl(rawUrl)
    }

    private fun upgradeThumbnailUrl(url: String): String {
        return when {
            url.contains("lh3.googleusercontent.com") || url.contains("yt3.googleusercontent.com") -> {
                url.replace(Regex("""=w\d+-h\d+[^&]*"""), "=w544-h544-l90-rj")
                    .replace(Regex("""=s\d+[^&]*"""), "=s544-c")
            }
            else -> url
        }
    }

    private fun isSeparator(text: String): Boolean {
        val t = text.trim()
        return t.isEmpty() || t == "•" || t == "·" || t == "/" || t == ","
    }

    private fun JsonObject.runsText(): String {
        return arr("runs").joinToString("") { run ->
            run.asObj()?.str("text").orEmpty()
        }.ifBlank { str("simpleText").orEmpty() }
    }

    private fun JsonObject.runsParts(): List<String> {
        return arr("runs").mapNotNull { run ->
            run.asObj()?.str("text")?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun JsonElement.asObj(): JsonObject? = this as? JsonObject
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
}
