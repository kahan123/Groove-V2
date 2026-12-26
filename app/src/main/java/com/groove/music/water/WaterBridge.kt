package com.groove.music.water

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.groove.music.data.remote.accounts.AccountImportRepository
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.importer.ImportState
import com.groove.music.data.remote.importer.PlaylistImporter
import com.groove.music.data.remote.innertube.AlbumAudioFinder
import com.groove.music.data.remote.innertube.InnerTubeClient
import com.groove.music.domain.model.*
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.LyricsRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.hooks.HookFinder
import com.groove.music.player.SnippetPlayer
import com.groove.music.ui.MainViewModel
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Between the Water screens (web pages in assets/water) and the app that plays, stores and downloads.
 * The page asks with [call]; answers and everything that changes by itself wait in a line that the page
 * empties with [next]. Nothing but the app's own pages is ever loaded beside it.
 */
@OptIn(FlowPreview::class)
class WaterBridge(
    private val web: WebView,
    parent: CoroutineScope,
    private val vm: MainViewModel,
    private val app: Parts,
    private val host: Host,
) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts {
        fun music(): MusicRepository
        fun library(): LibraryRepository
        fun lyrics(): LyricsRepository
        fun cloud(): CloudSyncRepository
        fun accounts(): AccountImportRepository
        fun snippets(): SnippetPlayer
        fun importer(): PlaylistImporter
        fun albums(): AlbumAudioFinder
        fun tube(): InnerTubeClient
        fun json(): Json
        fun http(): okhttp3.OkHttpClient
        fun prefs(): com.groove.music.data.local.prefs.UserPreferencesDataStore
        fun files(): com.groove.music.data.mediastore.LocalAudioImporter
    }

    /** What only the activity can do. */
    interface Host {
        suspend fun pickAudioPermission(): Boolean
        suspend fun saveFile(name: String): android.net.Uri?
        suspend fun openFile(): android.net.Uri?
        suspend fun openMusic(): List<android.net.Uri>
        suspend fun hear(): String?
        /** Whether Groove may notify you; asks when it may not. */
        suspend fun allowAlerts(): Boolean
        /** Brings the keyboard up for the box the cursor is in. */
        fun keys()
        fun open(url: String)
        fun look(day: Boolean)
    }

    private val life = kotlinx.coroutines.SupervisorJob(parent.coroutineContext[kotlinx.coroutines.Job])
    private val scope = CoroutineScope(parent.coroutineContext + life + com.groove.music.Guard.handler)

    /** Writing out a big library takes a while on a slow phone, so it happens beside the screen, one thing at a time and in order. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val desk = Dispatchers.Default.limitedParallelism(1)

    /** The page is gone: nothing here may go on listening, or take messages meant for the new one. */
    fun close() {
        life.cancel()
        line.clear()
    }

    private val line = ConcurrentLinkedQueue<String>()
    private val player get() = vm.playbackController
    private val library = app.library()
    private val cloud = app.cloud()
    private var started = false

    /** While the app is off screen only the latest of each thing is kept, for when it comes back. */
    private val latest = LinkedHashMap<String, String>()
    private val passing = setOf("player", "queue", "lyrics", "snippet", "settings", "jam", "video", "saving", "liked", "disliked", "downloads", "local", "history", "memories", "searches", "account", "albums", "folders", "messages")
    @Volatile var away = false
        set(v) {
            field = v
            if (v) return
            synchronized(latest) {
                line.addAll(latest.values)
                latest.clear()
            }
            web.evaluateJavascript("window.grooveWake&&grooveWake()", null)
        }

    private fun push(o: JSONObject) {
        val t = o.optString("t")
        if (away && t in passing) return synchronized(latest) { latest[t] = o.toString() }
        line.add(o.toString())
        web.post { web.evaluateJavascript("window.grooveWake&&grooveWake()", null) }
    }
    private fun push(type: String, v: Any?) = push(obj("t" to type, "v" to v))

    // ------------------------------------------------------------------ what the page can call
    @JavascriptInterface fun next(): String? = line.poll()

    @JavascriptInterface fun tick(strong: Boolean) {
        web.post { web.performHapticFeedback(if (strong && Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY) }
    }

    private var clock = Triple(0L, 0L, false)
    /** Position, length, whether it's playing, then how loud each band is. Read once a frame. */
    @JavascriptInterface fun frame(): String {
        val s = vm.playerState.value
        val now = System.nanoTime() / 1_000_000
        // The player reports a few times a second; between reports time runs at the song's speed.
        if (clock.first != s.positionMs || !s.isPlaying) clock = Triple(s.positionMs, now, s.isPlaying)
        val pos = if (s.isPlaying && !s.isBuffering) s.positionMs + ((now - clock.second).coerceAtMost(1500) * s.audioFx.playbackSpeed).toLong() else s.positionMs
        val b = if (s.isPlaying) SoundMeter.read(pos) else null
        val out = StringBuilder(260).append(pos).append('|').append(s.durationMs).append('|').append(if (s.isPlaying) 1 else 0).append('|')
        if (b != null) for (v in b) out.append((v * 99).toInt()).append(',')
        return out.toString()
    }

    @JavascriptInterface fun call(id: Int, name: String, args: String) {
        scope.launch {
            val a = withContext(desk) { runCatching { JSONArray(args) }.getOrDefault(JSONArray()) }
            runCatching { run(name, a) }
                .onSuccess { push(obj("t" to "reply", "id" to id, "v" to (if (it is Unit) null else it))) }
                .onFailure { push(obj("t" to "reply", "id" to id, "error" to (it.message ?: "That didn’t work. Try again."))) }
        }
    }

    // ------------------------------------------------------------------ what changes by itself
    private fun <T> watch(f: Flow<T>, wait: Long = 0, use: suspend (T) -> Unit) {
        scope.launch(desk) { (if (wait > 0) f.debounce(wait) else f).collect { com.groove.music.Guard.quietly { use(it) } } }
    }
    private val sent = HashMap<String, Long>()

    @Synchronized private fun playlists(all: List<Playlist>) {
        // Only the ones that changed travel; a big library stays quick.
        val changed = all.filter { p ->
            val sum = p.updatedAt * 31 + p.tracks.size * 7L + p.name.hashCode() + (p.artworkUrl?.hashCode() ?: 0) + p.tracks.fold(0L) { h, t -> h * 31 + t.id.hashCode() }
            (sent.put(p.id, sum) != sum)
        }
        push("playlists", obj("order" to all.arr { it.id }, "changed" to changed.arr { it.json() }))
    }
    private suspend fun fresh(vararg what: String) = withContext(desk) {
        for (w in what) when (w) {
            "liked" -> push("liked", library.observeLikedTracks().first().arr { it.json() })
            "disliked" -> push("disliked", library.observeDislikedTracks().first().arr { it.json() })
            "downloads" -> push("downloads", library.observeDownloadedTracks().first().arr { it.json() })
            "local" -> push("local", library.observeLocalTracks().first().arr { it.json() })
            "playlists" -> playlists(library.observePlaylists().first())
            "searches" -> push("searches", library.getSearchHistoryRecords(20).arr { obj("query" to it.query, "searchedAt" to it.searchedAt) })
            "history" -> push("history", library.getRecentPlayRecords(900).arr { h ->
                obj("playSessionId" to "${h.playedAt}", "trackId" to h.track.id, "title" to h.track.title, "artist" to h.track.artist, "album" to h.track.album, "artworkUrl" to h.track.artworkUrl, "durationMs" to h.track.durationMs, "sourceType" to h.track.sourceType.name, "playedAt" to h.playedAt, "durationPlayedMs" to h.durationPlayedMs)
            })
            "memories" -> push("memories", JSONObject().also { o -> library.getAllTrackMemories().forEach { m -> o.put(m.trackId, obj("trackId" to m.trackId, "speed" to m.speed.toDouble(), "pitch" to m.pitch.toDouble(), "updatedAt" to m.updatedAt)) } })
            "account" -> account()
            "albums" -> push("albums", app.prefs().savedAlbums.first().arr { it.json() })
            "folders" -> push("folders", app.prefs().folders.first().arr { it.json() })
        }
    }

    /** Something in the library changed here: show it, and let the other devices have it soon. */
    private suspend fun changed(vararg what: String) {
        cloud.scheduleVaultSync()
        fresh(*what)
    }
    private fun account() {
        val a = vm.cloudAccount.value
        push("account", obj(
            "loaded" to a.isSessionLoaded, "signedIn" to a.isSignedIn, "lastSyncedAt" to a.lastSyncAtMs, "why" to a.signedOutBecause,
            "user" to if (a.isSignedIn) obj("id" to a.userId, "email" to (a.email ?: ""), "username" to (a.username ?: ""), "avatarIndex" to a.avatarIndex, "avatarColorArgb" to a.avatarColorArgb, "isAdmin" to a.isAdmin, "emailVerified" to a.emailVerified, "adminPending" to a.adminPending) else null,
            "saved" to vm.savedAccounts.value.arr { obj("id" to it.userId, "email" to it.email, "username" to it.username, "avatarIndex" to it.avatarIndex, "avatarColorArgb" to it.avatarColorArgb) },
        ))
    }

    private data class Bits(val i: Int, val playing: Boolean, val waiting: Boolean, val length: Long, val shuffle: Boolean, val repeat: RepeatMode, val sleep: Long?, val out: String, val smart: Set<String>, val mix: String?)

    private fun start() {
        if (started) return
        started = true
        watch(vm.cloudAccount) { account() }
        watch(vm.savedAccounts) { account() }
        watch(vm.likedTracks) { l -> push("liked", l.arr { it.json() }) }
        watch(vm.dislikedTracks) { l -> push("disliked", l.arr { it.json() }) }
        watch(library.observeDownloadedTracks()) { l -> push("downloads", l.arr { it.json() }) }
        watch(library.observeLocalTracks()) { l -> push("local", l.arr { it.json() }) }
        watch(library.observePlaylists(), 60) { playlists(it) }
        watch(library.observeSearchHistory(20)) { fresh("searches") }
        watch(app.prefs().savedAlbums.distinctUntilChanged()) { l -> push("albums", l.arr { it.json() }) }
        watch(app.prefs().folders.distinctUntilChanged()) { l -> push("folders", l.arr { it.json() }) }
        watch(cloud.activeMessages) { l -> push("messages", l.arr { it.json() }) }
        watch(combine(vm.userSettings, vm.playerState.map { it.audioFx }.distinctUntilChanged()) { s, fx -> s to fx }) { (s, fx) ->
            push("settings", s.json(fx))
            withContext(Dispatchers.Main) { host.look(s.themePack == StudioThemePack.DYNAMIC_ALBUM || s.themePack == StudioThemePack.ANALOG_GOLD) }
        }
        watch(vm.playerState.map { it.queue }.distinctUntilChanged { a, b -> a === b || a == b }) { q -> push("queue", obj("songs" to q.arr { it.json() }, "i" to vm.playerState.value.currentIndex)) }
        watch(vm.playerState.map { Bits(it.currentIndex, it.isPlaying, it.isBuffering, it.durationMs, it.shuffleEnabled, it.repeatMode, it.sleepTimerRemainingMs?.let { ms -> ms / 1000 }, it.activeOutputDeviceName, it.userAddedTrackIds, it.mixNote) }.distinctUntilChanged()) { b ->
            push("player", obj("i" to b.i, "playing" to b.playing, "waiting" to b.waiting, "length" to b.length, "shuffle" to b.shuffle, "repeat" to b.repeat.name, "sleepMs" to b.sleep?.let { it * 1000 }, "device" to b.out, "mine" to b.smart.arr { it }, "mix" to b.mix))
        }
        watch(vm.playerState.map { it.currentTrack?.id }.distinctUntilChanged(), 2500) { fresh("history", "memories") }
        watch(combine(vm.lyrics, vm.isLyricsLoading, vm.lyricsTiming, vm.translatedLyrics, vm.isTranslatingLyrics) { l, busy, t, tr, tb ->
            obj(
                "loading" to busy, "offsetMs" to t.offsetMs, "source" to t.source?.name?.lowercase(), "translating" to tb,
                "lyrics" to l?.let { d -> obj("trackId" to d.trackId, "plainText" to d.plainText, "isInstrumental" to d.isInstrumental, "source" to d.source, "sourceDurationMs" to d.sourceDurationMs, "syncedLines" to d.syncedLines.arr { obj("timeMs" to it.timestampMs, "text" to it.text) }) },
                "said" to tr?.lineTranslations?.let { m -> JSONObject().also { o -> m.forEach { (k, v) -> o.put("$k", v) } } },
                "letters" to tr?.romanizedLines?.let { m -> JSONObject().also { o -> m.forEach { (k, v) -> o.put("$k", v) } } },
            )
        }) { push("lyrics", it) }
        watch(vm.jamRoom) { r -> push("jam", r?.json()) }
        watch(com.groove.music.Guard.notes) { push("oops", it) }
        watch(com.groove.music.social.GroovePush.arrived) { push("news", null) }
        watch(vm.videoMode) { push("video", it) }
        watch(vm.downloads.progress) { p -> push("saving", p?.takeIf { it.total > 1 }?.let { obj("done" to it.done, "total" to it.total, "title" to it.title) }) }
        watch(vm.transientNotice.filterNotNull()) { if (it.isNotBlank()) push("notice", it); vm.dismissTransientNotice() }
        watch(vm.playerState.map { it.errorMessage }.distinctUntilChanged().filterNotNull()) { if (it.isNotBlank()) push("notice", it); player.dismissError() }
        watch(vm.playerState.map { it.skippedSponsorNotice }.distinctUntilChanged().filterNotNull()) { if (it.isNotBlank()) push("notice", it); player.dismissSponsorNotice() }
        watch(app.accounts().notices) { if (it.isNotBlank()) push("notice", it) }
        watch(vm.pendingImportUrl.filterNotNull()) { push("import", it); vm.consumePendingImportUrl() }
        watch(vm.pendingRoute.filterNotNull()) { push("route", it); vm.consumeRoute() }
        watch(vm.newAccountId.filterNotNull()) { push("newAccount", it); vm.consumeNewAccount() }
        watch(vm.availableUpdate) { u -> push("update", u?.let { update(it) }) }
        watch(app.accounts().connectedAccounts) { push("accounts", connections(it)) }
        watch(app.accounts().state.map { it.progress }.distinctUntilChanged()) { p ->
            push("importing", p?.let { obj("service" to "youtube", "playlistIndex" to it.playlistIndex, "playlistCount" to it.playlistCount, "currentName" to it.currentName, "songsDone" to it.songsDone, "songsTotal" to it.songsTotal) })
        }
        watch(app.snippets().state) { s -> push("snippet", obj("key" to s.key, "startMs" to s.startMs, "endMs" to s.endMs, "positionMs" to s.positionMs, "playing" to s.playing, "loading" to s.loading, "finishedKey" to s.finishedKey, "error" to s.error)) }
    }
    private fun connections(c: ConnectedAccounts) = obj("youtube" to obj("isConnected" to c.youtube.isConnected, "accountName" to c.youtube.accountName), "google" to obj("isConnected" to c.youtube.isConnected), "spotify" to obj("isConnected" to false))
    private fun update(u: AppUpdateInfo) = obj("platform" to "android", "latestVersionCode" to u.latestVersionCode, "latestVersionName" to u.latestVersionName, "websiteUrl" to u.websiteUrl, "directApkUrl" to u.directApkUrl, "releaseNotes" to u.releaseNotes, "mandatory" to u.mandatory, "updateRequired" to true, "installedVersionCode" to com.groove.music.BuildConfig.VERSION_CODE)

    // ------------------------------------------------------------------ everything the page can ask for
    private fun kotlinJson(o: JSONObject?): JsonObject = app.json().parseToJsonElement((o ?: JSONObject()).toString()) as JsonObject
    private suspend fun <T> io(f: suspend () -> T): T = withContext(Dispatchers.IO) { f() }

    private suspend fun run(name: String, a: JSONArray): Any? {
        fun s(i: Int) = if (a.isNull(i)) "" else a.optString(i)
        fun o(i: Int) = a.optJSONObject(i)
        fun list(i: Int) = a.optJSONArray(i)?.tracks().orEmpty()
        return when (name) {
            "ready" -> start().let { push("ready", true) }
            // playing
            "play" -> player.playTrack(a.getJSONObject(0).track(), list(1).ifEmpty { listOf(a.getJSONObject(0).track()) }, a.optLong(2))
            "playAll" -> player.playQueue(list(0), a.optInt(1), a.optBoolean(2))
            "toggle" -> player.togglePlayPause()
            "pause" -> player.pause()
            "nextSong" -> player.skipToNext()
            "previousSong" -> player.skipToPrevious()
            "seek" -> player.seekTo(a.optLong(0))
            "shuffle" -> player.toggleShuffle()
            "repeat" -> player.cycleRepeatMode()
            "playNext" -> player.playNext(a.getJSONObject(0).track())
            "addToQueue" -> player.addToQueue(a.getJSONObject(0).track())
            "takeOut" -> player.removeQueueItem(a.optInt(0))
            "move" -> player.moveQueueItem(a.optInt(0), a.optInt(1))
            "jump" -> player.jumpToQueueIndex(a.optInt(0))
            "clearNext" -> player.clearUpcomingQueue()
            "replaceNext" -> player.replaceUpcoming(list(0))
            "otherSongs" -> player.rebuildSmartRadioTail()
            "radio" -> player.startTrackRadio(a.getJSONObject(0).track())
            "sleep" -> if (!a.isNull(0) && a.optLong(0) < 0) player.setSleepAtSongEnd() else player.setSleepTimerMillis(if (a.isNull(0)) null else a.optLong(0))
            "video" -> player.setVideoMode(a.optBoolean(0))
            "fx" -> player.updateAudioFx { it.with(a.getJSONObject(0)) }
            "translate" -> if (!vm.showLyricTranslation.value) vm.toggleTranslateLyrics() else Unit
            "lyricsOffset" -> vm.setLyricsOffset(if (a.isNull(0)) null else a.optLong(0))
            // library
            "like" -> {
                val t = a.getJSONObject(0).track()
                val was = library.isLiked(t.id)
                vm.toggleLike(t)
                repeat(40) { if (library.isLiked(t.id) == was) delay(20) }
                fresh("liked", "disliked")
            }
            "dislike" -> {
                val t = a.getJSONObject(0).track()
                val was = library.isDisliked(t.id)
                vm.toggleDislike(t)
                repeat(40) { if (library.isDisliked(t.id) == was) delay(20) }
                fresh("liked", "disliked")
            }
            "download" -> vm.toggleSaved(a.getJSONObject(0).track(), wifi = a.optBoolean(1)).also { fresh("downloads") }
            "stopDownloads" -> vm.downloads.stop()
            "downloadAll" -> vm.downloadPlaylistBulk(list(0))
            "createPlaylist" -> library.createPlaylist(s(0), s(1).ifBlank { null }).also { changed("playlists") }.id
            "renamePlaylist" -> library.renamePlaylist(s(0), s(1), s(2).ifBlank { null }).also { changed("playlists") }
            "coverPlaylist" -> library.setPlaylistCover(s(0), s(1).ifBlank { null }).also { changed("playlists") }
            "deletePlaylist" -> library.deletePlaylist(s(0)).also { changed("playlists") }
            "addToPlaylist" -> library.addTrackToPlaylist(s(0), a.getJSONObject(1).track()).also { changed("playlists") }
            "addAllToPlaylist" -> library.addTracksToPlaylist(s(0), list(1)).also { changed("playlists") }
            "setPlaylistSongs" -> library.setPlaylistTracks(s(0), list(1)).also { changed("playlists") }
            "linkPlaylist" -> library.setPlaylistSource(s(0), com.groove.music.domain.model.PlaylistSource(s(1), s(2), null)).also { changed("playlists") }
            "takeFromPlaylist" -> library.removeTrackFromPlaylist(s(0), s(1)).also { changed("playlists") }
            "movePlaylist" -> library.reorderPlaylistTrack(s(0), a.optInt(1), a.optInt(2)).also { changed("playlists") }
            "tidyPlaylist" -> library.removeDuplicateTracksFromPlaylist(s(0)).also { changed("playlists") }
            "savePlaylist" -> library.saveQueueAsPlaylist(s(0), list(1)).id.also { changed("playlists") }
            "saveAlbum" -> o(0)!!.let { x -> app.prefs().saveAlbum(com.groove.music.domain.model.SavedAlbum(x.getString("id"), x.optString("title"), x.optString("artist"), x.text("artworkUrl"), x.text("year")), a.optBoolean(1)) }.also { changed("albums") }
            "saveFolder" -> o(0)!!.let { x -> app.prefs().saveFolder(com.groove.music.domain.model.LibraryFolder(x.getString("id"), x.optString("name"), (x.optJSONArray("playlistIds") ?: JSONArray()).let { l -> List(l.length()) { l.optString(it) } })) }.also { changed("folders") }
            "deleteFolder" -> app.prefs().deleteFolder(s(0)).also { changed("folders") }
            "sync" -> cloud.syncBidirectional().getOrThrow().also { fresh("playlists", "liked", "disliked", "history") }
            "synced" -> cloud.scheduleVaultSync()
            "searched" -> if (!vm.userSettings.value.incognitoModeEnabled) library.saveSearchQuery(s(0)).also { fresh("searches") } else Unit
            "forgetSearch" -> library.deleteSearchQuery(s(0)).also { changed("searches") }
            // The server keeps a list of its own; this clears that too.
            "forgetSearches" -> library.clearSearchHistory().also { cloud.trackAction("search_history_clear"); changed("searches") }
            "remember" -> o(0)!!.let { m -> library.saveTrackMemory(TrackMemory(trackId = m.getString("trackId"), speed = m.optDouble("speed", 1.0).toFloat(), pitch = m.optDouble("pitch", 1.0).toFloat(), updatedAt = System.currentTimeMillis())) }.also { fresh("memories") }
            "forget" -> library.deleteTrackMemory(s(0)).also { changed("memories") }
            "editSong" -> o(1)!!.let { p -> vm.saveEditedTrackMetadata(s(0), p.optString("title"), p.optString("artist"), p.text("album"), p.text("artworkUrl")) }
            "lookUpSong" -> vm.autoFetchTrackMetadata(Track(id = "x", title = s(0), artist = s(1), durationMs = 0)).getOrThrow().let { obj("title" to it.title, "artist" to it.artist, "album" to it.album, "artworkUrl" to it.artworkUrl) }
            "addFiles" -> {
                val picked = host.openMusic()
                if (picked.isNotEmpty()) {
                    val r = app.files().import(picked)
                    library.scanLocalAudio()
                    fresh("local")
                    push("notice", if (r.added > 0) "Added ${r.added} ${if (r.added == 1) "song" else "songs"}${if (r.failed > 0) ". ${r.failed} couldn’t be read" else ""}" else if (r.alreadyThere > 0) "Already in Groove" else "Couldn’t read those files")
                } else Unit
            }
            "scan" -> if (host.pickAudioPermission()) library.scanLocalAudio().also { fresh("local") } else error("Groove needs permission to see your music files")
            "settings" -> settings(o(0)!!)
            // the catalogue
            "home" -> app.music().getHomeFeed().getOrThrow().shelves.arr { it.json() }
            "moods" -> app.music().getBrowseCategories().getOrThrow().arr { obj("id" to it.id, "title" to it.title, "browseId" to it.browseId, "params" to it.params, "accentColor" to "") }
            "search" -> app.music().search(s(0), runCatching { SearchFilter.valueOf(s(1)) }.getOrDefault(SearchFilter.SONGS)).getOrThrow().let { r ->
                obj(
                    "topResult" to r.topResult?.json(), "songs" to r.tracks.arr { it.json() },
                    "albums" to r.albums.arr { BrowseItem.AlbumItem(it).json() }, "artists" to r.artists.arr { BrowseItem.ArtistItem(it).json() }, "playlists" to r.playlists.arr { BrowseItem.PlaylistItem(it).json() },
                )
            }
            "suggest" -> app.music().getSearchSuggestions(s(0)).filter { !it.isHistory }.arr { it.text }
            "similar" -> app.music().getUpNextRadio(s(0)).getOrThrow().arr { it.json() }
            "artist" -> app.music().getArtist(s(0)).getOrThrow().let { r -> obj("id" to r.id, "browseId" to r.browseId, "name" to r.name, "subscriberCount" to r.subscriberCount, "description" to r.description, "artworkUrl" to r.artworkUrl, "topTracks" to r.topTracks.arr { it.json() }, "albums" to r.albums.arr { BrowseItem.AlbumItem(it).json() }) }
            "collection" -> if (s(0).startsWith("MPRE")) app.music().getAlbum(s(0)).getOrThrow().let { obj("title" to it.title, "subtitle" to listOfNotNull(it.artist, it.year).joinToString(", "), "artworkUrl" to it.artworkUrl, "tracks" to it.tracks.arr { t -> t.json() }) }
                else app.music().getPlaylist(s(0)).getOrThrow().let { obj("title" to it.name, "subtitle" to (it.description ?: ""), "artworkUrl" to it.artworkUrl, "tracks" to it.tracks.arr { t -> t.json() }) }
            "mood" -> app.music().getCategoryContent(s(0), s(1).ifBlank { null }).getOrThrow().let { l -> obj("title" to s(2), "browseId" to s(0), "shelves" to l.arr { it.json() }) }
            "musicVideo" -> app.albums().musicVideo(a.getJSONObject(0).track())?.json()
            "videoUrl" -> app.snippets().videoOnlyUrl(s(0), a.optInt(1, 360)) ?: error("No video")
            "bestPart" -> io { HookFinder.parseHeatmap(app.tube().watchNextText(s(0))) }.let { m -> HookFinder.fromHeatmap(m, a.optLong(1)) }?.let { obj("startMs" to it.startMs, "endMs" to it.endMs, "source" to it.source) }
            "words" -> app.lyrics().getLyrics(a.getJSONObject(0).track()).getOrNull()?.let { l -> obj("trackId" to l.trackId, "plainText" to l.plainText, "isInstrumental" to l.isInstrumental, "syncedLines" to l.syncedLines.arr { obj("timeMs" to it.timestampMs, "text" to it.text) }) }
            "bringIn" -> {
                val link = s(0).trim()
                if (link.startsWith("groove://share/", ignoreCase = true) || (link.contains("groove-", ignoreCase = true) && link.contains("code=")))
                    cloud.importFromShareCode(link).getOrThrow().let { p -> changed("playlists"); obj("playlist" to p.json(), "unmatched" to JSONArray(), "total" to p.trackCount, "note" to null) }
                else {
                    var end: ImportState? = null
                    app.importer().importFromInput(link, s(1).ifBlank { null }).collect { st ->
                        if (st is ImportState.Resolving) push("importStep", obj("done" to st.resolvedCount, "total" to st.totalCount))
                        end = st
                    }
                    when (val r = end) {
                        is ImportState.Completed -> { changed("playlists"); obj("playlist" to r.playlist.json(), "unmatched" to r.unmatched.arr { it }, "total" to r.totalCount, "note" to r.note) }
                        is ImportState.Failed -> error(r.errorMessage)
                        else -> error("That didn’t finish. Try again.")
                    }
                }
            }
            "pickList" -> host.openFile()?.let { uri ->
                io {
                    val name = web.context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }.orEmpty()
                    val text = web.context.contentResolver.openInputStream(uri)?.use { it.readNBytesUpTo(2_000_000) }?.decodeToString() ?: error("Couldn’t open that file")
                    obj("name" to name.replace(Regex("\\.(csv|txt)$", RegexOption.IGNORE_CASE), "").replace('_', ' '), "text" to text)
                }
            }
            "cache" -> vm.refreshCacheSize().let { obj("cacheBytes" to vm.cacheSizeBytes.value, "downloadsBytes" to vm.savedSongsBytes()) }
            "clearCache" -> { vm.clearCache(); delay(400); obj("cacheBytes" to vm.cacheSizeBytes.value, "downloadsBytes" to vm.savedSongsBytes()) }
            "savePicture" -> savePicture(s(0), s(1))
            // parts of songs
            "part" -> app.snippets().play(s(0), a.getJSONObject(1).track(), a.optLong(2), a.optLong(3))
            "partReady" -> app.snippets().preload(s(0), a.getJSONObject(1).track(), a.optLong(2), a.optLong(3))
            "partWarm" -> app.snippets().prefetch(a.getJSONObject(0).track(), null, a.optLong(1, 90_000))
            "soon" -> app.snippets().begin(s(0))
            "partPause" -> app.snippets().pause()
            "partResume" -> app.snippets().resume()
            "partAgain" -> app.snippets().replay()
            "partStop" -> app.snippets().stop()
            // account
            "register" -> vm.enterAccount { cloud.register(s(0), s(1), s(2)) }.getOrThrow().also { fresh("account", "playlists", "liked") }
            "login" -> vm.enterAccount { cloud.login(s(0), s(1)) }.getOrThrow().also { fresh("account", "playlists", "liked") }
            "logout" -> vm.leaveAccount().also { fresh("account", "playlists", "liked", "disliked") }
            "deleteAccount" -> vm.eraseAccount().getOrThrow().also { fresh("account") }
            "switchAccount" -> vm.switchSavedAccount(s(0)).also { withTimeoutOrNull(20_000) { vm.cloudAccount.first { it.userId == s(0) } }; fresh("account", "playlists", "liked", "disliked", "history") }
            "profile" -> o(0)!!.let { p ->
                val now = vm.cloudAccount.value
                cloud.syncProfileMetadata(p.text("username") ?: now.username.orEmpty(), if (p.has("avatarIndex")) p.optInt("avatarIndex") else now.avatarIndex, if (p.has("avatarColorArgb")) p.optLong("avatarColorArgb") else now.avatarColorArgb).getOrThrow()
            }.also { fresh("account") }
            "dismissMessage" -> cloud.dismissBroadcastMessage(s(0))
            "inChat" -> {
                val with = s(0).ifBlank { null }
                com.groove.music.social.GroovePush.currentActiveChatUserId = with
                if (with != null) {
                    com.groove.music.social.GroovePush.clear(web.context, with)
                    if (s(1).isNotBlank()) withContext(desk) { com.groove.music.social.GroovePush.remember(web.context, with, s(1)) }
                }
                Unit
            }
            "alerts" -> com.groove.music.social.GroovePush.isPermitted(web.context)
            "allowAlerts" -> host.allowAlerts()
            "keys" -> host.keys()
            "removeAccount" -> cloud.removeSavedAccount(s(0)).also { fresh("account") }
            "resetPassword" -> obj("sent" to true, "message" to cloud.requestPasswordReset(s(0)).getOrThrow())
            "newPassword" -> obj("reset" to true, "message" to cloud.confirmPasswordReset(s(0), s(1), s(2)).getOrThrow())
            "google" -> {
                val r = app.accounts()
                if (a.optBoolean(0)) r.signInWithGoogle() else r.connectYouTube()
                withTimeoutOrNull(1500) { r.busy.first { it != null } }
                r.busy.first { it == null }
                if (a.optBoolean(0) && !vm.cloudAccount.first().isSignedIn) error("Google sign-in didn’t finish.")
                if (!a.optBoolean(0) && !r.connectedAccounts.value.youtube.isConnected) error("Sign-in didn’t finish.")
                fresh("account", "playlists", "liked")
                connections(r.connectedAccounts.value)
            }
            "connections" -> connections(app.accounts().connectedAccounts.value)
            "disconnect" -> app.accounts().disconnect(MusicService.YOUTUBE).also { delay(300) }.let { connections(app.accounts().connectedAccounts.value) }
            "theirPlaylists" -> {
                val r = app.accounts()
                r.loadPlaylists(MusicService.YOUTUBE)
                withTimeoutOrNull(1000) { r.state.first { it.isLoadingPlaylists } }
                val st = r.state.first { !it.isLoadingPlaylists }
                st.error?.let { error(it) }
                st.playlists.arr { obj("service" to "youtube", "id" to it.id, "name" to it.name, "trackCount" to it.trackCount, "artworkUrl" to it.artworkUrl, "owner" to it.owner, "isLikedSongs" to it.isLikedSongs, "alreadyImported" to it.alreadyImported) }
            }
            "importTheirs" -> {
                val r = app.accounts()
                val want = a.getJSONArray(0).objects().map { it.getString("id") }.toSet()
                r.importPlaylists(MusicService.YOUTUBE, r.state.value.playlists.filter { it.id in want })
                withTimeoutOrNull(3000) { r.state.first { it.isImporting } }
                val st = r.state.first { !it.isImporting }
                fresh("playlists")
                st.results.arr { obj("name" to it.name, "playlistId" to it.playlistId, "matched" to it.matched, "total" to it.total, "unmatched" to it.unmatched.arr { u -> u }, "error" to it.error) }
            }
            "stopImport" -> app.accounts().cancelImport()
            "refreshTheirs" -> {
                val p = library.observePlaylistWithTracks(s(0)).first() ?: error("That playlist is gone")
                app.accounts().refreshPlaylist(p)
                withTimeoutOrNull(1500) { app.accounts().refreshing.first { p.id in it } }
                app.accounts().refreshing.first { p.id !in it }
                fresh("playlists")
                val n = library.observePlaylistWithTracks(s(0)).first()?.tracks?.size ?: 0
                obj("name" to p.name, "playlistId" to p.id, "matched" to n, "total" to n, "unmatched" to JSONArray())
            }
            // Groove's server
            "social" -> {
                val u = android.net.Uri.parse("https://x${s(1)}")
                val got = cloud.social(s(0), u.path.orEmpty(), u.queryParameterNames.associateWith { u.getQueryParameter(it).orEmpty() }, o(2)?.let { kotlinJson(it) }).getOrThrow()
                if (u.path == "/api/jam" && s(0) == "PUT") player.jam.absorb(got)
                JSONObject(got.toString())
            }
            "ai" -> JSONObject((if (s(0) == "status" || s(0) == "chat_history") cloud.aiGet(s(0)) else cloud.aiRequest(s(0), kotlinJson(o(1)))).getOrThrow().toString())
            "chat" -> cloud.aiChatStream(s(1)).collect { e -> push(obj("t" to "chat", "id" to s(0), "v" to JSONObject(e.toString()))) }
            "publicPlaylists" -> cloud.publicPlaylists(s(0), s(1).ifBlank { "steals" }).getOrThrow().arr { it.json() }
            "publicPlaylist" -> cloud.publicPlaylist(s(0)).getOrThrow().json()
            "myPublic" -> cloud.myPublicPlaylists().getOrThrow().arr { it.json() }
            "publish" -> cloud.publishPlaylist(s(0)).getOrThrow().json()
            "unpublish" -> cloud.unpublishPlaylist(s(0)).getOrThrow()
            "steal" -> cloud.stealPlaylist(s(0)).getOrThrow().let { (id, n) -> fresh("playlists"); obj("playlistId" to id, "steals" to n, "counted" to true) }
            "share" -> cloud.sharePlaylistPublic(library.observePlaylistWithTracks(s(0)).first() ?: error("That playlist is gone")).getOrThrow().let { obj("shareCode" to it.shareCode, "shareUrl" to it.shareUrl) }
            "version" -> cloud.checkForUpdate(com.groove.music.BuildConfig.VERSION_CODE).getOrThrow()?.let { update(it) } ?: obj("latestVersionCode" to com.groove.music.BuildConfig.VERSION_CODE, "installedVersionCode" to com.groove.music.BuildConfig.VERSION_CODE, "latestVersionName" to com.groove.music.BuildConfig.VERSION_NAME)
            "jamStart" -> player.createJamRoom(o(0)?.optBoolean("isPublic") == true, o(0)?.text("title")).getOrThrow().json()
            "jamJoin" -> player.joinJamRoom(s(0)).getOrThrow().json()
            "jamLeave" -> player.leaveJamRoom()
            // the phone itself
            "exportBackup" -> host.saveFile("groove-backup.json")?.let { vm.exportVaultBackup(it); true }
            "importBackup" -> host.openFile()?.let { vm.importVaultBackup(it); true }
            "copy" -> (web.context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Groove", s(0)))
            "paste" -> (web.context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(web.context)?.toString()
            "lastCrash" -> com.groove.music.LastCrash.take(web.context)
            "drawing" -> com.groove.music.LastCrash.drawing(web.context, a.optBoolean(0))
            "plain" -> com.groove.music.LastCrash.setPlain(web.context, a.optBoolean(0))
            "openLink" -> host.open(s(0))
            "hear" -> host.hear()
            "refreshSession" -> cloud.refreshSession().let { fresh("account") }
            else -> error("Groove doesn’t know how to do that yet ($name)")
        }
    }

    private fun settings(p: JSONObject) {
        for (k in p.keys()) when (k) {
            "themePack" -> runCatching { StudioThemePack.valueOf(p.getString(k)) }.getOrNull()?.let(vm::setThemePack)
            "crossfadeSeconds" -> vm.updateCrossfadeSeconds(p.optInt(k))
            "qualityPreference" -> runCatching { AudioQualityPreference.valueOf(p.getString(k)) }.getOrNull()?.let(vm::updateQualityPreference)
            "autoRadioEnabled" -> vm.updateAutoRadioEnabled(p.optBoolean(k))
            "smartQueueEnabled" -> vm.updateSmartQueueEnabled(p.optBoolean(k))
            "preferAlbumAudio" -> vm.updatePreferAlbumAudio(p.optBoolean(k))
            "sponsorBlockEnabled" -> vm.updateSponsorBlockEnabled(p.optBoolean(k))
            "skipSilenceEnabled" -> vm.updateSkipSilenceEnabled(p.optBoolean(k))
            "autoCacheLikedWifi" -> vm.updateAutoCacheLikedWifi(p.optBoolean(k))
            "incognitoModeEnabled" -> vm.toggleIncognitoMode(p.optBoolean(k))
            "perTrackMemoryEnabled" -> vm.updatePerTrackMemoryEnabled(p.optBoolean(k))
            "sleepFadeSeconds" -> vm.updateSleepFadeSeconds(p.optInt(k))
            "aiEnabled" -> vm.updateAiEnabled(p.optBoolean(k))
            "aiDjEnabled" -> vm.updateAiDjEnabled(p.optBoolean(k))
            "region" -> scope.launch { app.prefs().updateRegion(p.optString(k)); com.groove.music.data.remote.innertube.Region.chosen = p.optString(k); cloud.scheduleVaultSync() }
            "djMix" -> scope.launch { app.prefs().updateDjMix(p.optBoolean(k)) }
            "audioFx" -> player.updateAudioFx { it.with(p.getJSONObject(k)) }
        }
    }

    private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private suspend fun savePicture(data: String, name: String): String = io {
        val bytes = Base64.decode(data.substringAfter(","), Base64.DEFAULT)
        val r = web.context.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Groove")
        }
        val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: error("Couldn’t save the picture")
        r.openOutputStream(uri)!!.use { it.write(bytes) }
        withContext(Dispatchers.Main) {
            runCatching { web.context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
        }
        uri.toString()
    }
}
