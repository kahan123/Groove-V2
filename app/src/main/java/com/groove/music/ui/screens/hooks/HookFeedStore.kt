package com.groove.music.ui.screens.hooks

import android.content.Context
import com.groove.music.data.remote.innertube.AlbumAudioFinder
import com.groove.music.data.remote.innertube.InnerTubeClient
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.LyricsRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.hooks.HookFinder
import com.groove.music.player.SnippetPlayer
import com.groove.music.social.GrooveSocial
import com.groove.music.social.SocialCacheStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln
import kotlin.math.min

/**
 * App-scoped Hooks store: persists the queued feed, resolved hook timings, taste scores, and
 * last viewed page per account so reopening Hooks is instantaneous and startup preloads the
 * first 2–3 hooks on any network (Wi-Fi or mobile data).
 */
@Singleton
class HookFeedStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val music: MusicRepository,
    private val library: LibraryRepository,
    private val lyrics: LyricsRepository,
    private val social: GrooveSocial,
    private val cache: SocialCacheStore,
    private val videos: AlbumAudioFinder,
    private val innerTube: InnerTubeClient,
    val snippet: SnippetPlayer,
) {
    data class Item(
        val track: Track,
        val reason: String,
        val play: Track? = null,
        val video: Boolean = false,
        val hook: HookFinder.Hook? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.groove.music.Guard.handler)
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _needsArtists = MutableStateFlow(false)
    val needsArtists: StateFlow<Boolean> = _needsArtists.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _initialPage = MutableStateFlow(0)
    val initialPage: StateFlow<Int> = _initialPage.asStateFlow()

    private val prefs = context.getSharedPreferences("groove_hooks", Context.MODE_PRIVATE)
    private val hookAffinity = HashMap<String, Double>()
    private val seen = HashSet<String>()
    private val kept = ArrayDeque<Track>()
    private val pending = mutableListOf<GrooveSocial.HookSignal>()
    private val inFlight = ConcurrentHashMap<String, Deferred<Item?>>()
    private val prefetchedHooks = ConcurrentHashMap<String, GrooveSocial.HookTime>()
    private var homeTracks: List<Track>? = null
    private var activeUserId: String? = null
    private var startupWarmedForUser: String? = null
    @Volatile private var busy = false
    @Volatile private var currentPage = 0

    val popularArtists = listOf(
        "Arijit Singh", "Taylor Swift", "The Weeknd", "AP Dhillon", "Billie Eilish", "Drake",
        "Diljit Dosanjh", "Dua Lipa", "BTS", "Bad Bunny", "Ed Sheeran", "Shreya Ghoshal",
        "Kendrick Lamar", "Karan Aujla", "Olivia Rodrigo", "Anirudh Ravichander",
    )

    private fun seeds(): List<String> = prefs.getString("artists", "").orEmpty().split('|').filter { it.isNotBlank() }

    private fun Item.toCached(): SocialCacheStore.CachedHookItem = SocialCacheStore.CachedHookItem(
        track = GrooveSocial.SongCard.fromTrack(track),
        reason = reason,
        play = play?.let { GrooveSocial.SongCard.fromTrack(it) },
        video = video,
        hook = hook?.let { GrooveSocial.HookTime(it.startMs, it.endMs, it.source) },
    )

    private fun SocialCacheStore.CachedHookItem.toItem(): Item = Item(
        track = track.toTrack(),
        reason = reason,
        play = play?.toTrack(),
        video = video,
        hook = hook?.let { HookFinder.Hook(it.startMs, it.endMs, it.source) },
    )

    private fun persistSoon() {
        val uid = activeUserId ?: return
        val itemsSnapshot = _items.value.drop(currentPage.coerceAtLeast(0).coerceAtMost((_items.value.size - 1).coerceAtLeast(0)))
            .take(SocialCacheStore.MAX_HOOK_ITEMS)
        val keepPage = if (itemsSnapshot.isEmpty()) 0 else 0
        val timesSnapshot = HashMap(prefetchedHooks)
        scope.launch {
            cache.saveHooks(
                uid,
                SocialCacheStore.CachedHooks(
                    items = _items.value.take(SocialCacheStore.MAX_HOOK_ITEMS).map { it.toCached() },
                    hookTimes = timesSnapshot,
                    lastPage = currentPage.coerceAtLeast(keepPage),
                    savedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun setCurrentPage(page: Int) {
        if (page < 0 || page == currentPage) return
        currentPage = page
        _initialPage.value = page
        persistSoon()
    }

    suspend fun activateUser(userId: String) {
        val clean = userId.trim()
        if (clean.isEmpty() || activeUserId == clean) return
        reset()
        activeUserId = clean
        val cached = cache.loadHooks(clean)
        if (activeUserId != clean) return
        if (cached != null) {
            prefetchedHooks.putAll(cached.hookTimes)
            val restored = cached.items.filter { it.track.id.isNotBlank() }.map { it.toItem() }
            if (restored.isNotEmpty()) {
                _items.value = restored
                currentPage = cached.lastPage.coerceIn(0, (restored.size - 1).coerceAtLeast(0))
                _initialPage.value = currentPage
                _ready.value = true
                _needsArtists.value = false
            }
        }
        social.hookTasteFlow.value?.let { t ->
            hookAffinity.putAll(t.artists)
            seen.addAll(t.seen)
        }
    }

    fun clearForAccountSwitch() {
        flush()
        snippet.stop()
        activeUserId = null
        startupWarmedForUser = null
        reset()
    }

    private fun reset() {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        prefetchedHooks.clear()
        hookAffinity.clear()
        seen.clear()
        kept.clear()
        pending.clear()
        homeTracks = null
        currentPage = 0
        _initialPage.value = 0
        _items.value = emptyList()
        _needsArtists.value = false
        _ready.value = false
        _loading.value = false
        busy = false
    }

    /** Ensures taste + initial queue are hydrated immediately (called when entering Hooks or during startup). */
    fun ensureInitialized() {
        val uid = social.currentUserId()
        scope.launch {
            if (!uid.isNullOrBlank() && activeUserId != uid) activateUser(uid)
            runCatching { social.hookTaste() }.getOrNull()?.let { t ->
                hookAffinity.putAll(t.artists)
                seen.addAll(t.seen)
            }
            if (_items.value.isNotEmpty()) {
                _ready.value = true
                _needsArtists.value = false
                if (_items.value.size - currentPage < 6) loadMore()
                return@launch
            }
            val liked = library.observeLikedTracks().first()
            val history = library.observeRecentHistory(60).first()
            _ready.value = true
            if (liked.isEmpty() && history.isEmpty() && hookAffinity.isEmpty() && seeds().isEmpty()) {
                _needsArtists.value = true
            } else {
                loadMore()
            }
        }
    }

    /**
     * Startup preloading (runs on ANY network — Wi-Fi or mobile data): hydrates the queue, ensures
     * at least 3 hooks exist, resolves their video + hook timings, and warms bounded prefixes for
     * the first 2–3 hooks once the app has settled past first frame.
     */
    fun warmOnStartup(userId: String, isMainPlayerBuffering: () -> Boolean) {
        if (startupWarmedForUser == userId) return
        startupWarmedForUser = userId
        scope.launch {
            activateUser(userId)
            delay(2_200L)
            if (activeUserId != userId) return@launch
            runCatching { social.hookTaste() }.getOrNull()?.let { t ->
                hookAffinity.putAll(t.artists)
                seen.addAll(t.seen)
            }
            if (_items.value.size < 3) {
                val liked = library.observeLikedTracks().first()
                val history = library.observeRecentHistory(60).first()
                _ready.value = true
                if (liked.isEmpty() && history.isEmpty() && hookAffinity.isEmpty() && seeds().isEmpty()) {
                    _needsArtists.value = true
                    return@launch
                }
                loadMoreSync()
            }
            val base = currentPage.coerceIn(0, (_items.value.size - 1).coerceAtLeast(0))
            val indices = (base until (base + 3)).filter { it in _items.value.indices }
            for ((offset, idx) in indices.withIndex()) {
                if (activeUserId != userId) return@launch
                val it = ensure(idx) ?: continue
                val play = it.play ?: continue
                val endMs = it.hook?.endMs ?: 90_000L
                // Avoid fighting an actively buffering main song; otherwise warm bounded bytes on any network.
                if (!isMainPlayerBuffering()) {
                    snippet.prefetch(
                        track = play,
                        videoHeight = if (it.video) HooksViewModel.VIDEO_HEIGHT else null,
                        endMs = endMs,
                        warmVideoPrefix = offset == 0 && it.video,
                    )
                }
                delay(350L)
            }
        }
    }

    fun chooseArtists(names: List<String>) {
        prefs.edit().putString("artists", names.take(6).joinToString("|")).apply()
        _needsArtists.value = false
        loadMore()
    }

    fun signal(track: Track, kind: String) {
        val a = HookFinder.artistKey(track.artist)
        hookAffinity[a] = (hookAffinity[a] ?: 0.0) + (HookFinder.SIGNAL_WEIGHTS[kind] ?: 0.0)
        if ((kind == "keep" || kind == "send" || kind == "replay") && kept.none { it.id == track.id }) kept.addFirst(track)
        synchronized(pending) {
            pending.add(GrooveSocial.HookSignal(track.id, a, kind))
            if (pending.size >= 8) flush()
        }
    }

    fun flush() {
        val batch = synchronized(pending) {
            val copy = pending.toList()
            pending.clear()
            copy
        }
        if (batch.isNotEmpty()) scope.launch { runCatching { social.hookSignals(batch) } }
    }

    private suspend fun affinity(): Map<String, Double> {
        val out = HashMap<String, Double>()
        val plays = HashMap<String, Int>()
        (library.observeMostPlayedTracks(25).first() + library.observeRecentHistory(60).first()).forEach { t ->
            HookFinder.artistKey(t.artist).let { plays[it] = (plays[it] ?: 0) + 1 }
        }
        plays.forEach { (a, n) -> out[a] = min(4.0, ln(1.0 + n) / ln(2.0)) }
        library.observeLikedTracks().first().groupingBy { HookFinder.artistKey(it.artist) }.eachCount().forEach { (a, n) ->
            out[a] = (out[a] ?: 0.0) + min(1.5, n * 0.5)
        }
        social.followedArtistsFlow.value.orEmpty().forEach { f -> HookFinder.artistKey(f.name).let { out[it] = (out[it] ?: 0.0) + 1.5 } }
        hookAffinity.forEach { (a, w) -> out[a] = (out[a] ?: 0.0) + w }
        return out
    }

    fun loadMore() {
        if (busy) return
        scope.launch { loadMoreSync() }
    }

    private suspend fun loadMoreSync() {
        if (busy) return
        busy = true
        _loading.value = true
        try {
            val followed = social.followedArtistsFlow.value ?: runCatching { social.followedArtists() }.getOrDefault(emptyList())
            val liked = library.observeLikedTracks().first().filter { it.sourceType == AudioSourceType.STREAM }
            val most = library.observeMostPlayedTracks(25).first().filter { it.sourceType == AudioSourceType.STREAM }
            val inLibrary = (liked + library.observePlaylists().first().flatMap { it.tracks } + most.take(10)).map { it.id }.toSet()
            val disliked = library.observeDislikedTrackIds().first()
            _items.value.forEach { seen.add(it.track.id) }

            val jobs = mutableListOf<suspend () -> Pair<List<Track>, String>>()
            fun radio(t: Track, reason: String, n: Int = 20) = jobs.add { music.getUpNextRadio(t.id).getOrDefault(emptyList()).take(n) to reason }
            kept.take(3).forEach { radio(it, "Because you liked ${it.title}") }
            most.shuffled().take(if (kept.isEmpty()) 2 else 1).forEach { radio(it, "Because you play ${it.title}") }
            followed.shuffled().firstOrNull()?.let { a -> jobs.add { music.getArtist(a.id).getOrNull()?.topTracks.orEmpty().take(10) to "${a.name}, who you follow" } }
            liked.shuffled().firstOrNull()?.let { radio(it, "Because you liked ${it.title}", 12) }
            seeds().shuffled().take(if (liked.isEmpty() && most.isEmpty()) 3 else 1).forEach { name ->
                jobs.add { music.search(name, SearchFilter.SONGS).getOrNull()?.tracks.orEmpty().take(10) to "Because you picked $name" }
            }
            if (homeTracks == null) {
                homeTracks = music.getHomeFeed().getOrNull()?.let { f ->
                    f.quickPicks + f.shelves.flatMap { s -> s.items.mapNotNull { (it as? BrowseItem.TrackItem)?.track } }
                }.orEmpty().filter { it.sourceType == AudioSourceType.STREAM }
            }
            jobs.add { homeTracks.orEmpty().shuffled().take(8) to "New for you" }

            val results = scope.async { jobs.map { job -> async { runCatching { job() }.getOrNull() } }.awaitAll() }.await().filterNotNull()
            val reasonOf = HashMap<String, String>()
            val cands = mutableListOf<Track>()
            results.forEach { (tracks, reason) ->
                tracks.filter { it.sourceType == AudioSourceType.STREAM && (it.durationMs == 0L || it.durationMs >= 40_000) }.forEach { t ->
                    reasonOf.putIfAbsent(t.id, reason)
                    cands.add(t)
                }
            }
            val ctx = HookFinder.Context(affinity(), seen, disliked, inLibrary, _items.value.takeLast(4).map { it.track.artist })
            val picked = HookFinder.rank(cands, { it.id }, { it.artist }, ctx, 12)
            if (picked.isNotEmpty()) {
                _items.update { old -> old + picked.map { Item(it, reasonOf[it.id] ?: "New for you") } }
                persistSoon()
                scope.launch {
                    val missing = picked.map { it.id }.filterNot { prefetchedHooks.containsKey(it) }
                    if (missing.isNotEmpty()) {
                        runCatching { social.hookTimes(missing) }.getOrNull()?.let {
                            prefetchedHooks.putAll(it)
                            persistSoon()
                        }
                    }
                }
            }
        } finally {
            busy = false
            _loading.value = false
        }
    }

    fun boost(track: Track, atIndex: Int) {
        scope.launch {
            val tracks = music.getUpNextRadio(track.id).getOrDefault(emptyList()).filter { it.sourceType == AudioSourceType.STREAM }
            _items.value.forEach { seen.add(it.track.id) }
            val ctx = HookFinder.Context(affinity(), seen, library.observeDislikedTrackIds().first(), emptySet(), _items.value.drop((atIndex - 2).coerceAtLeast(0)).take(4).map { it.track.artist })
            val add = HookFinder.rank(tracks, { it.id }, { it.artist }, ctx, 3).map { Item(it, "Because you liked ${track.title}") }
            if (add.isEmpty()) return@launch
            _items.update { old -> old.take(atIndex + 2) + add + old.drop(atIndex + 2) }
            persistSoon()
        }
    }

    suspend fun ensure(index: Int): Item? {
        val it = _items.value.getOrNull(index) ?: return null
        if (it.hook != null && it.play != null) return it
        val key = "${it.track.id}:$index"
        val job = inFlight[key]?.takeIf { j -> j.isActive } ?: scope.async { find(index, it) }.also { j -> inFlight[key] = j }
        return runCatching { job.await() }.getOrNull().also { inFlight.remove(key) }
    }

    private suspend fun find(index: Int, it: Item): Item? {
        val vid = withTimeoutOrNull(3_500L) { videos.musicVideo(it.track) }
        val play = vid ?: it.track
        var dur = if (play.durationMs > 0) play.durationMs else if (it.track.durationMs > 0) it.track.durationMs else 200_000L
        val known = prefetchedHooks[play.id] ?: runCatching { social.hookTimes(listOf(play.id))[play.id] }.getOrNull()?.also { k -> prefetchedHooks[play.id] = k }
        var hook = known?.let { k -> HookFinder.Hook(k.startMs, k.endMs, k.source) }
        if (hook == null) {
            val markers = runCatching { HookFinder.parseHeatmap(innerTube.watchNextText(play.id)) }.getOrDefault(emptyList())
            val real = markers.maxOfOrNull { m -> m.startMs + m.durationMs } ?: 0L
            if (real > 30_000) dur = real
            val heat = HookFinder.fromHeatmap(markers, dur)
            val chorus = if (heat != null || vid != null) null else runCatching {
                HookFinder.fromLyrics(lyrics.getLyrics(it.track).getOrNull()?.syncedLines.orEmpty().map { l -> HookFinder.Line(l.timestampMs, l.text) }, dur)
            }.getOrNull()
            val found = heat ?: chorus
            hook = found ?: HookFinder.default(dur)
            prefetchedHooks[play.id] = GrooveSocial.HookTime(hook.startMs, hook.endMs, hook.source)
            if (found != null) scope.launch { runCatching { social.saveHook(play.id, GrooveSocial.HookTime(found.startMs, found.endMs, found.source)) } }
        }
        val next = it.copy(play = play, video = vid != null, hook = hook)
        _items.update { list -> list.mapIndexed { i, x -> if (i == index && x.track.id == it.track.id) next else x } }
        persistSoon()
        return next
    }

    fun keyOf(track: Track, page: Int) = "hook:${track.id}:$page"

    fun warm(index: Int) {
        scope.launch {
            val next = async { ensure(index + 1) }
            val after = async { ensure(index + 2) }
            launch { ensure(index + 3) }
            next.await()?.let { nx ->
                val h = nx.hook
                val play = nx.play
                if (h != null && play != null) snippet.preload(keyOf(nx.track, index + 1), play, h.startMs, h.endMs, if (nx.video) HooksViewModel.VIDEO_HEIGHT else null)
            }
            after.await()?.let { nx -> nx.play?.let { snippet.prefetch(it, if (nx.video) HooksViewModel.VIDEO_HEIGHT else null, nx.hook?.endMs ?: 90_000L) } }
            if (_items.value.size - index < 6) loadMore()
        }
    }
}
