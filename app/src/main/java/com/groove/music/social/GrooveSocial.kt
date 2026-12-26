package com.groove.music.social

import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.dto.Count
import com.groove.music.data.remote.dto.Whole
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A social failure with a message ready to show. */
class SocialException(message: String) : Exception(message)

/**
 * Friends, profiles, messages, notifications, community and followed artists on Android.
 * Cache-first + stale-while-revalidate + watermark delta sync + durable offline outbox.
 */
@Singleton
class GrooveSocial @Inject constructor(
    private val cloud: CloudSyncRepository,
    private val json: Json,
    private val cache: SocialCacheStore,
) {
    @Serializable data class Person(val id: String = "", val username: String = "", val avatarIndex: Count = 0, val avatarColorArgb: Whole = 0xFF10B981L)
    @Serializable data class NowPlaying(val trackId: String? = null, val title: String = "", val artist: String = "", val durationMs: Whole = 0, val isPlaying: Boolean = true, val updatedAt: Whole = 0)
    @Serializable data class Friend(
        val id: String = "",
        val username: String = "",
        val since: Whole = 0,
        val online: Boolean = false,
        val nowPlaying: NowPlaying? = null,
    )
    @Serializable data class Pending(val id: String = "", val username: String = "", val at: Whole = 0)
    @Serializable data class Overview(
        val friends: List<Friend> = emptyList(),
        val incoming: List<Pending> = emptyList(),
        val outgoing: List<Pending> = emptyList(),
        val blocked: List<Pending> = emptyList(),
    )
    @Serializable data class Presence(val id: String = "", val online: Boolean = false, val nowPlaying: NowPlaying? = null)
    @Serializable data class Found(val id: String = "", val username: String = "", val relation: String = "none", val mutualFriends: Count = 0)
    @Serializable data class SongCard(
        val id: String = "",
        val title: String = "",
        val artist: String = "",
        val album: String? = null,
        val artworkUrl: String? = null,
        val durationMs: Whole = 0,
    ) {
        fun toTrack() = Track(id = id, title = title, artist = artist, album = album, artworkUrl = artworkUrl, durationMs = durationMs, addedAt = System.currentTimeMillis())

        companion object {
            fun fromTrack(t: Track) = SongCard(id = t.id, title = t.title, artist = t.artist, album = t.album, artworkUrl = t.artworkUrl, durationMs = t.durationMs)
        }
    }
    @Serializable data class FeedItem(val friend: Person = Person(), val track: SongCard = SongCard(), val at: Whole = 0, val live: Boolean = false)
    @Serializable data class Privacy(val discoverable: String = "everyone", val showNowPlaying: Boolean = true, val showListening: Boolean = true)
    @Serializable data class TopArtist(val artist: String = "", val plays: Count = 0)
    @Serializable data class Listening(val totalMs: Whole = 0, val totalPlays: Count = 0, val weekMs: Whole = 0, val weekPlays: Count = 0, val topArtists: List<TopArtist> = emptyList())
    @Serializable data class Mutual(val count: Count = 0, val names: List<String> = emptyList())
    @Serializable data class ProfileUser(val id: String = "", val username: String = "", val bio: String = "", val joinedAt: Whole = 0)
    @Serializable data class RemixOf(val publicId: String = "", val name: String = "", val ownerName: String = "")
    @Serializable data class PublicCard(
        val publicId: String = "",
        val name: String = "",
        val ownerName: String = "",
        val trackCount: Count = 0,
        val steals: Count = 0,
        val artworkUrl: String? = null,
        val previewArt: List<String> = emptyList(),
        val trophies: Count = 0,
        val remixes: Count = 0,
        val remixOf: RemixOf? = null,
        val stealsThisWeek: Count = 0,
    )
    @Serializable data class Curator(val steals: Count = 0, val badge: String? = null, val bountyPoints: Count = 0)
    @Serializable data class BlendInfo(val id: String = "", val matchPercent: Count = 0, val createdAt: Whole = 0)
    @Serializable data class Artist(val id: String = "", val name: String = "", val artworkUrl: String? = null, val followedAt: Whole = 0)
    @Serializable data class Profile(
        val user: ProfileUser = ProfileUser(),
        val relation: String = "none",
        val friendCount: Count = 0,
        val mutualFriends: Mutual = Mutual(),
        val nowPlaying: NowPlaying? = null,
        val listening: Listening? = null,
        val publicPlaylists: List<PublicCard> = emptyList(),
        val blend: BlendInfo? = null,
        val followedArtists: List<Artist> = emptyList(),
        val privacy: Privacy? = null,
        val curator: Curator? = null,
    )
    @Serializable data class PlaylistCard(val name: String = "", val description: String? = null, val artworkUrl: String? = null, val tracks: List<SongCard> = emptyList())
    @Serializable data class BlendCard(
        val status: String = "",
        val blendId: String? = null,
        val name: String? = null,
        val matchPercent: Count = 0,
        val sharedArtists: List<String> = emptyList(),
        val tracks: List<SongCard> = emptyList(),
    )
    /** A part of a song: lyric lines someone picked, or a song's hook. Times are positions in the song. */
    @Serializable data class Clip(val startMs: Whole = 0, val endMs: Whole = 0, val lines: List<String> = emptyList(), val times: List<Whole>? = null)
    @Serializable data class JamRef(val roomCode: String = "", val title: String = "")
    @Serializable data class GroovePick(val tracks: List<SongCard> = emptyList())
    @Serializable data class Message(
        val id: String = "",
        val convId: String = "",
        val from: String = "",
        val to: String = "",
        val kind: String = "text",
        val text: String = "",
        val note: String = "",
        val track: SongCard? = null,
        val playlist: PlaylistCard? = null,
        val blend: BlendCard? = null,
        val clip: Clip? = null,
        val jam: JamRef? = null,
        val groove: GroovePick? = null,
        val reactions: Map<String, String> = emptyMap(),
        val createdAt: Whole = 0,
        val updatedAt: Whole = 0,
        val readAt: Whole? = null,
        val clientId: String? = null,
        @kotlinx.serialization.Transient val pending: Boolean = false,
        @kotlinx.serialization.Transient val failed: Boolean = false,
    )
    @Serializable data class Last(val from: String = "", val kind: String = "", val preview: String = "")
    @Serializable data class ConvWith(val id: String = "", val username: String = "", val online: Boolean = false, val relation: String = "friends")
    @Serializable data class Conversation(val convId: String = "", val with: ConvWith = ConvWith(), val last: Last? = null, val lastAt: Whole = 0, val unread: Count = 0, val muted: Boolean = false, val request: String? = null)
    @Serializable data class Thread(
        val with: ConvWith = ConvWith(),
        val muted: Boolean = false,
        val messages: List<Message> = emptyList(),
        val songBox: List<Message>? = null,
        val hasMore: Boolean = false,
        val delta: Boolean = false,
        val serverTime: Whole = 0,
    )
    @Serializable data class Notice(
        val id: String = "",
        val type: String = "",
        val fromUserId: String? = null,
        val fromName: String? = null,
        val title: String = "",
        val body: String = "",
        val data: Map<String, String> = emptyMap(),
        val createdAt: Whole = 0,
        val readAt: Whole? = null,
        @kotlinx.serialization.Transient val pending: Boolean = false,
        @kotlinx.serialization.Transient val failed: Boolean = false,
    )
    @Serializable data class Badges(val messages: Count = 0, val notifications: Count = 0)

    @Serializable private data class FoundList(val people: List<Found> = emptyList())
    @Serializable data class Suggestion(val id: String = "", val username: String = "", val online: Boolean = false, val mutualFriends: Count = 0, val match: Count = 0, val reason: String = "")
    @Serializable private data class SuggestionList(val people: List<Suggestion> = emptyList())
    @Serializable private data class FeedList(val items: List<FeedItem> = emptyList())
    @Serializable private data class ConvList(val conversations: List<Conversation> = emptyList(), val unchanged: Boolean = false, val syncTime: Whole = 0)
    @Serializable private data class FriendsEnvelope(
        val friends: List<Friend> = emptyList(),
        val incoming: List<Pending> = emptyList(),
        val outgoing: List<Pending> = emptyList(),
        val blocked: List<Pending> = emptyList(),
        val unchanged: Boolean = false,
        val syncTime: Whole = 0,
        val presence: List<Presence>? = null,
    )
    @Serializable private data class Sent(val message: Message? = null)
    @Serializable private data class Notices(val items: List<Notice> = emptyList(), val unread: Count = 0, val messagesUnread: Count = 0, val unchanged: Boolean = false, val syncTime: Whole = 0)
    @Serializable private data class ArtistList(val artists: List<Artist> = emptyList(), val unchanged: Boolean = false, val syncTime: Whole = 0)
    @Serializable data class ArtistStatus(val following: Boolean = false, val followers: Count = 0, val syncTime: Whole = 0)
    @Serializable private data class Rel(val relation: String = "none")
    @Serializable private data class MeSnapshot(val user: ProfileUser = ProfileUser(), val privacy: Privacy = Privacy())
    @Serializable private data class SyncEnvelope(
        val serverTime: Whole = 0,
        val sync: SocialCacheStore.SyncMarks = SocialCacheStore.SyncMarks(),
        val badges: Badges = Badges(),
        val friends: Overview? = null,
        val conversations: List<Conversation>? = null,
        val notifications: List<Notice>? = null,
        val followedArtists: List<Artist>? = null,
        val hookTaste: HookTaste? = null,
        val presence: List<Presence>? = null,
        val me: MeSnapshot? = null,
    )

    // ---------------------------------------------------------------- cache-backed reactive state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.groove.music.Guard.handler)
    @Volatile private var activeUserId: String? = null
    @Volatile private var state = SocialCacheStore.CachedSocialState()
    private val inFlight = ConcurrentHashMap<String, Deferred<Any?>>()
    private val profileMem = ConcurrentHashMap<String, Pair<Profile, Long>>()
    private val artistStatusMem = ConcurrentHashMap<String, Pair<ArtistStatus, Long>>()
    private val threadFlows = ConcurrentHashMap<String, MutableStateFlow<Thread?>>()
    private val threadMeta = ConcurrentHashMap<String, Pair<Long, Long>>() // peerId -> (lastCreatedAt, lastUpdatedAt)
    private val threadFetchedAt = ConcurrentHashMap<String, Long>()
    private val outboxLock = Any()
    private var outboxEntries: List<SocialCacheStore.OutboxEntry> = emptyList()

    private val _badges = MutableStateFlow(Badges())
    val badges: StateFlow<Badges> = _badges.asStateFlow()

    private val _friendsFlow = MutableStateFlow<Overview?>(null)
    val friendsFlow: StateFlow<Overview?> = _friendsFlow.asStateFlow()

    private val _conversationsFlow = MutableStateFlow<List<Conversation>?>(null)
    val conversationsFlow: StateFlow<List<Conversation>?> = _conversationsFlow.asStateFlow()

    private val _notificationsFlow = MutableStateFlow<List<Notice>?>(null)
    val notificationsFlow: StateFlow<List<Notice>?> = _notificationsFlow.asStateFlow()

    private val _followedArtistsFlow = MutableStateFlow<List<Artist>?>(null)
    val followedArtistsFlow: StateFlow<List<Artist>?> = _followedArtistsFlow.asStateFlow()

    private val _suggestionsFlow = MutableStateFlow<List<Suggestion>?>(null)
    val suggestionsFlow: StateFlow<List<Suggestion>?> = _suggestionsFlow.asStateFlow()

    private val _feedFlow = MutableStateFlow<List<FeedItem>?>(null)
    val feedFlow: StateFlow<List<FeedItem>?> = _feedFlow.asStateFlow()

    private val _myProfileFlow = MutableStateFlow<Profile?>(null)
    val myProfileFlow: StateFlow<Profile?> = _myProfileFlow.asStateFlow()

    private val _chartsFlow = MutableStateFlow<Charts?>(null)
    val chartsFlow: StateFlow<Charts?> = _chartsFlow.asStateFlow()

    private val _battlesFlow = MutableStateFlow<Battles?>(null)
    val battlesFlow: StateFlow<Battles?> = _battlesFlow.asStateFlow()

    private val _bountiesFlow = MutableStateFlow<Bounties?>(null)
    val bountiesFlow: StateFlow<Bounties?> = _bountiesFlow.asStateFlow()

    private val _twinsFlow = MutableStateFlow<Twins?>(null)
    val twinsFlow: StateFlow<Twins?> = _twinsFlow.asStateFlow()

    private val _hookTasteFlow = MutableStateFlow<HookTaste?>(null)
    val hookTasteFlow: StateFlow<HookTaste?> = _hookTasteFlow.asStateFlow()

    fun currentUserId(): String? = activeUserId ?: cloud.accountState.value.userId?.takeIf { it.isNotBlank() }

    /** Hydrates the active user's local cache into memory immediately (strictly partitioned by userId). */
    suspend fun activateUser(userId: String) {
        val clean = userId.trim()
        if (clean.isEmpty()) return
        if (activeUserId == clean) return
        resetMemory()
        activeUserId = clean
        val loaded = cache.loadState(clean)
        val loadedOutbox = cache.loadOutbox(clean)
        if (activeUserId != clean) return
        state = loaded
        synchronized(outboxLock) { outboxEntries = loadedOutbox }
        publishState(loaded)
    }

    /** Clears in-memory state when signing out or switching accounts (deletes disk cache only when requested). */
    suspend fun clearActiveUser(deleteDiskForUserId: String? = null) {
        activeUserId = null
        resetMemory()
        deleteDiskForUserId?.takeIf { it.isNotBlank() }?.let { cache.deleteUser(it) }
    }

    private fun resetMemory() {
        state = SocialCacheStore.CachedSocialState()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        profileMem.clear()
        artistStatusMem.clear()
        threadFlows.clear()
        threadMeta.clear()
        threadFetchedAt.clear()
        synchronized(outboxLock) { outboxEntries = emptyList() }
        _badges.value = Badges()
        _friendsFlow.value = null
        _conversationsFlow.value = null
        _notificationsFlow.value = null
        _followedArtistsFlow.value = null
        _suggestionsFlow.value = null
        _feedFlow.value = null
        _myProfileFlow.value = null
        _chartsFlow.value = null
        _battlesFlow.value = null
        _bountiesFlow.value = null
        _twinsFlow.value = null
        _hookTasteFlow.value = null
    }

    private fun publishState(s: SocialCacheStore.CachedSocialState) {
        _badges.value = s.badges
        _friendsFlow.value = s.friends
        _conversationsFlow.value = s.conversations
        _notificationsFlow.value = s.notifications
        _followedArtistsFlow.value = s.followedArtists
        _suggestionsFlow.value = s.suggestions
        _feedFlow.value = s.feed
        _myProfileFlow.value = s.myProfile
        _chartsFlow.value = s.charts
        _battlesFlow.value = s.battles
        _bountiesFlow.value = s.bounties
        _twinsFlow.value = s.twins
        _hookTasteFlow.value = s.hookTaste
    }

    private fun updateState(transform: (SocialCacheStore.CachedSocialState) -> SocialCacheStore.CachedSocialState) {
        val uid = activeUserId ?: return
        val next = transform(state)
        state = next
        publishState(next)
        scope.launch { cache.saveState(uid, next) }
    }

    private suspend fun <T> dedupe(key: String, block: suspend () -> T): T {
        @Suppress("UNCHECKED_CAST")
        val existing = inFlight[key]?.takeIf { it.isActive } as? Deferred<T>
        if (existing != null) return existing.await()
        val deferred = scope.async { block() }
        inFlight[key] = deferred
        try {
            return deferred.await()
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    private suspend inline fun <reified T> get(path: String, params: Map<String, String> = emptyMap()): T {
        val obj = cloud.social("GET", path, params).getOrElse { throw SocialException(readable(it)) }
        return json.decodeFromJsonElement(obj)
    }

    private suspend inline fun <reified T> post(path: String, body: JsonObject): T {
        val obj = cloud.social("POST", path, body = body).getOrElse { throw SocialException(readable(it)) }
        return json.decodeFromJsonElement(obj)
    }

    private fun readable(t: Throwable): String = when (t) {
        is java.net.UnknownHostException, is java.net.ConnectException -> "No internet connection."
        is java.net.SocketTimeoutException -> "Groove took too long. Try again."
        else -> t.message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Try again."
    }

    private fun isNetworkFailure(t: Throwable): Boolean =
        t is java.net.UnknownHostException || t is java.net.ConnectException || t is java.net.SocketTimeoutException ||
            t.message?.contains("No internet", ignoreCase = true) == true ||
            t.message?.contains("took too long", ignoreCase = true) == true

    private fun card(t: Track) = buildJsonObject {
        put("id", t.id)
        put("title", t.title)
        put("artist", t.artist)
        t.album?.let { put("album", it) }
        t.artworkUrl?.let { put("artworkUrl", it) }
        put("durationMs", t.durationMs)
    }

    private fun applyPresence(presence: List<Presence>) {
        if (presence.isEmpty()) return
        val byId = presence.associateBy { it.id }
        updateState { cur ->
            val nextFriends = cur.friends?.let { ov ->
                val patched = ov.friends.map { f ->
                    val pr = byId[f.id]
                    if (pr != null) f.copy(online = pr.online, nowPlaying = pr.nowPlaying) else f
                }.sortedWith(compareByDescending<Friend> { it.nowPlaying != null }.thenByDescending { it.online }.thenBy { it.username.lowercase() })
                ov.copy(friends = patched)
            }
            val nextConvs = cur.conversations?.map { c ->
                val pr = byId[c.with.id]
                if (pr != null) c.copy(with = c.with.copy(online = pr.online)) else c
            }
            cur.copy(friends = nextFriends, conversations = nextConvs)
        }
    }

    // ---------------------------------------------------------------- bootstrap & consolidated delta sync
    /** Cold-start full fetch (called once per user login / unbootstrapped cache). */
    suspend fun bootstrapIfNeeded(): Boolean {
        val uid = currentUserId() ?: return false
        if (activeUserId != uid) activateUser(uid)
        if (state.bootstrapped && state.friends != null && state.conversations != null) return true
        return runCatching {
            dedupe("bootstrap:$uid") {
                val env = get<SyncEnvelope>("/api/profile", mapOf("bootstrap" to "1"))
                val now = System.currentTimeMillis()
                updateState { cur ->
                    val mergedMe = env.me?.let { m ->
                        (cur.myProfile ?: Profile()).copy(user = m.user, privacy = m.privacy)
                    } ?: cur.myProfile
                    cur.copy(
                        bootstrapped = true,
                        sync = env.sync,
                        badges = env.badges,
                        friends = env.friends ?: cur.friends,
                        conversations = env.conversations ?: cur.conversations,
                        notifications = env.notifications ?: cur.notifications,
                        followedArtists = env.followedArtists ?: cur.followedArtists,
                        hookTaste = env.hookTaste ?: cur.hookTaste,
                        myProfile = mergedMe,
                        friendsAt = if (env.friends != null) now else cur.friendsAt,
                        inboxAt = if (env.conversations != null) now else cur.inboxAt,
                        noticesAt = if (env.notifications != null) now else cur.noticesAt,
                        artistsAt = if (env.followedArtists != null) now else cur.artistsAt,
                        hooksTasteAt = if (env.hookTaste != null) now else cur.hooksTasteAt,
                    )
                }
                true
            }
        }.getOrDefault(false)
    }

    /** Single consolidated foreground delta sync replacing separate badge/inbox/friends polling timers. */
    suspend fun syncNow(includePresence: Boolean = true): Badges? {
        val uid = currentUserId() ?: return null
        if (activeUserId != uid) activateUser(uid)
        scope.launch { flushOutbox() }
        if (!state.bootstrapped) {
            if (bootstrapIfNeeded()) return state.badges
        }
        return runCatching {
            dedupe("sync:$uid") {
                val marks = state.sync
                val params = buildMap {
                    put("sync", "1")
                    put("friendsSince", marks.friends.toString())
                    put("artistsSince", marks.artists.toString())
                    put("inboxSince", marks.inbox.toString())
                    put("noticesSince", marks.notices.toString())
                    put("hooksSince", marks.hooks.toString())
                    if (includePresence) put("includePresence", "1")
                }
                val env = get<SyncEnvelope>("/api/profile", params)
                val now = System.currentTimeMillis()
                updateState { cur ->
                    cur.copy(
                        bootstrapped = true,
                        sync = SocialCacheStore.SyncMarks(
                            friends = maxOf(cur.sync.friends, env.sync.friends),
                            artists = maxOf(cur.sync.artists, env.sync.artists),
                            inbox = maxOf(cur.sync.inbox, env.sync.inbox),
                            notices = maxOf(cur.sync.notices, env.sync.notices),
                            hooks = maxOf(cur.sync.hooks, env.sync.hooks),
                        ),
                        badges = env.badges,
                        friends = env.friends ?: cur.friends,
                        conversations = env.conversations ?: cur.conversations,
                        notifications = env.notifications ?: cur.notifications,
                        followedArtists = env.followedArtists ?: cur.followedArtists,
                        hookTaste = env.hookTaste ?: cur.hookTaste,
                        friendsAt = if (env.friends != null) now else cur.friendsAt,
                        inboxAt = if (env.conversations != null) now else cur.inboxAt,
                        noticesAt = if (env.notifications != null) now else cur.noticesAt,
                        artistsAt = if (env.followedArtists != null) now else cur.artistsAt,
                        hooksTasteAt = if (env.hookTaste != null) now else cur.hooksTasteAt,
                    )
                }
                env.presence?.let(::applyPresence)
                env.badges
            }
        }.getOrNull()
    }

    // ---------------------------------------------------------------- outbox
    private fun enqueueOutbox(entry: SocialCacheStore.OutboxEntry) {
        val uid = activeUserId ?: return
        val next = synchronized(outboxLock) {
            (outboxEntries.filterNot { it.id == entry.id } + entry).takeLast(SocialCacheStore.MAX_OUTBOX_ITEMS).also {
                outboxEntries = it
            }
        }
        scope.launch { cache.saveOutbox(uid, next) }
    }

    private fun removeOutbox(id: String) {
        val uid = activeUserId ?: return
        val next = synchronized(outboxLock) {
            outboxEntries.filterNot { it.id == id }.also { outboxEntries = it }
        }
        scope.launch { cache.saveOutbox(uid, next) }
    }

    suspend fun flushOutbox() {
        val uid = activeUserId ?: return
        val snapshot = synchronized(outboxLock) { outboxEntries.toList() }
        if (snapshot.isEmpty()) return
        for (entry in snapshot) {
            val ok = runCatching {
                when (entry.kind) {
                    "msg_send" -> {
                        val body = json.decodeFromString<JsonObject>(entry.payloadJson)
                        val sent = post<Sent>("/api/messages", body).message
                        if (sent != null && entry.targetId.isNotBlank()) mergeSentIntoThreadCache(entry.targetId, sent)
                    }
                    "hook_signals" -> {
                        val body = json.decodeFromString<JsonObject>(entry.payloadJson)
                        post<JsonObject>("/api/hooks", body)
                    }
                    "read_notices" -> {
                        post<JsonObject>("/api/notifications", buildJsonObject { put("action", "read") })
                    }
                }
            }.isSuccess
            if (ok) removeOutbox(entry.id)
            else break // Stop on first offline failure to preserve ordering.
        }
        if (activeUserId == uid && synchronized(outboxLock) { outboxEntries.isEmpty() }) {
            cache.saveOutbox(uid, emptyList())
        }
    }

    // ---------------------------------------------------------------- friends
    suspend fun friends(force: Boolean = false): Overview {
        val cached = state.friends
        val stale = cached == null || System.currentTimeMillis() - state.friendsAt > 25_000L
        if (!force && cached != null && !stale) return cached
        return dedupe("friends") {
            val params = if (!force && state.sync.friends > 0L) mapOf("since" to state.sync.friends.toString()) else emptyMap()
            val env = get<FriendsEnvelope>("/api/friends", params)
            if (env.unchanged && cached != null) {
                env.presence?.let(::applyPresence)
                updateState { it.copy(friendsAt = System.currentTimeMillis()) }
                return@dedupe state.friends ?: cached
            }
            val ov = Overview(env.friends, env.incoming, env.outgoing, env.blocked)
            updateState { cur ->
                cur.copy(
                    friends = ov,
                    sync = cur.sync.copy(friends = maxOf(cur.sync.friends, env.syncTime)),
                    friendsAt = System.currentTimeMillis(),
                )
            }
            ov
        }
    }

    suspend fun search(q: String): List<Found> = get<FoundList>("/api/friends", mapOf("q" to q)).people

    suspend fun feed(force: Boolean = false): List<FeedItem> {
        val cached = state.feed
        if (!force && cached != null && System.currentTimeMillis() - state.feedAt < 25_000L) return cached
        return dedupe("feed") {
            val items = get<FeedList>("/api/friends", mapOf("feed" to "1")).items
            updateState { it.copy(feed = items, feedAt = System.currentTimeMillis()) }
            items
        }
    }

    suspend fun suggestions(force: Boolean = false): List<Suggestion> {
        val cached = state.suggestions
        if (!force && cached != null && System.currentTimeMillis() - state.suggestionsAt < 5 * 60_000L) return cached
        return dedupe("suggestions") {
            val items = get<SuggestionList>("/api/friends", mapOf("suggest" to "1")).people
            updateState { it.copy(suggestions = items, suggestionsAt = System.currentTimeMillis()) }
            items
        }
    }

    suspend fun friendAction(action: String, userId: String, track: Track? = null): String {
        val rel = post<Rel>("/api/friends", buildJsonObject {
            put("action", action)
            put("userId", userId)
            track?.let { put("track", card(it)) }
        }).relation
        // Optimistic update on local friends snapshot so lists update immediately.
        updateState { cur ->
            val ov = cur.friends ?: return@updateState cur
            val next = when (action) {
                "accept" -> {
                    val inc = ov.incoming.firstOrNull { it.id == userId }
                    val added = inc?.let { Friend(id = it.id, username = it.username, since = System.currentTimeMillis()) }
                    ov.copy(
                        friends = if (added != null && ov.friends.none { it.id == userId }) ov.friends + added else ov.friends,
                        incoming = ov.incoming.filterNot { it.id == userId },
                    )
                }
                "decline" -> ov.copy(incoming = ov.incoming.filterNot { it.id == userId })
                "cancel" -> ov.copy(outgoing = ov.outgoing.filterNot { it.id == userId })
                "remove" -> ov.copy(friends = ov.friends.filterNot { it.id == userId })
                "block" -> {
                    val name = ov.friends.firstOrNull { it.id == userId }?.username
                        ?: ov.incoming.firstOrNull { it.id == userId }?.username
                        ?: ov.outgoing.firstOrNull { it.id == userId }?.username
                        ?: ""
                    ov.copy(
                        friends = ov.friends.filterNot { it.id == userId },
                        incoming = ov.incoming.filterNot { it.id == userId },
                        outgoing = ov.outgoing.filterNot { it.id == userId },
                        blocked = if (name.isNotBlank() && ov.blocked.none { it.id == userId }) ov.blocked + Pending(userId, name, System.currentTimeMillis()) else ov.blocked,
                    )
                }
                "unblock" -> ov.copy(blocked = ov.blocked.filterNot { it.id == userId })
                else -> ov
            }
            cur.copy(friends = next, suggestions = cur.suggestions?.filterNot { it.id == userId && action != "snatch" })
        }
        profileMem.remove(userId)
        return rel
    }

    // ---------------------------------------------------------------- profiles
    fun cachedProfile(userId: String): Profile? = profileMem[userId]?.first

    suspend fun profile(userId: String, force: Boolean = false): Profile {
        val hit = profileMem[userId]
        if (!force && hit != null && System.currentTimeMillis() - hit.second < 60_000L) return hit.first
        return dedupe("profile:$userId") {
            val fresh = get<Profile>("/api/profile", mapOf("userId" to userId))
            profileMem[userId] = fresh to System.currentTimeMillis()
            if (fresh.relation == "self") updateState { it.copy(myProfile = fresh, myProfileAt = System.currentTimeMillis()) }
            fresh
        }
    }

    suspend fun myProfile(force: Boolean = false): Profile {
        val cached = state.myProfile
        if (!force && cached != null && cached.privacy != null && System.currentTimeMillis() - state.myProfileAt < 2 * 60_000L) return cached
        return dedupe("profile:me") {
            val fresh = get<Profile>("/api/profile", mapOf("me" to "1"))
            updateState { it.copy(myProfile = fresh, myProfileAt = System.currentTimeMillis()) }
            fresh
        }
    }

    suspend fun saveProfile(bio: String? = null, privacy: Privacy? = null) {
        post<JsonObject>("/api/profile", buildJsonObject {
            bio?.let { put("bio", it) }
            privacy?.let {
                put("privacy", buildJsonObject {
                    put("discoverable", it.discoverable)
                    put("showNowPlaying", it.showNowPlaying)
                    put("showListening", it.showListening)
                })
            }
        })
        updateState { cur ->
            val mp = cur.myProfile ?: return@updateState cur
            cur.copy(
                myProfile = mp.copy(
                    user = if (bio != null) mp.user.copy(bio = bio) else mp.user,
                    privacy = privacy ?: mp.privacy,
                ),
            )
        }
    }

    // ---------------------------------------------------------------- messages (cache-first + delta polling)
    suspend fun conversations(force: Boolean = false): List<Conversation> {
        val cached = state.conversations
        if (!force && cached != null && System.currentTimeMillis() - state.inboxAt < 12_000L) return cached
        return dedupe("conversations") {
            val params = if (!force && state.sync.inbox > 0L) mapOf("since" to state.sync.inbox.toString()) else emptyMap()
            val r = get<ConvList>("/api/messages", params)
            if (r.unchanged && cached != null) {
                updateState { it.copy(inboxAt = System.currentTimeMillis()) }
                return@dedupe cached
            }
            updateState { cur ->
                cur.copy(
                    conversations = r.conversations,
                    sync = cur.sync.copy(inbox = maxOf(cur.sync.inbox, r.syncTime)),
                    inboxAt = System.currentTimeMillis(),
                )
            }
            r.conversations
        }
    }

    /** Reactive thread flow hydrated immediately from disk cache for 0ms reopen. */
    fun threadFlow(withId: String): StateFlow<Thread?> {
        val flow = threadFlows.getOrPut(withId) { MutableStateFlow(null) }
        val uid = activeUserId
        if (flow.value == null && uid != null) {
            scope.launch {
                val cached = cache.loadThread(uid, withId) ?: return@launch
                if (activeUserId != uid) return@launch
                threadMeta.putIfAbsent(withId, cached.lastCreatedAt to cached.lastUpdatedAt)
                threadFetchedAt.putIfAbsent(withId, cached.lastFetchedAt)
                if (flow.value == null) flow.value = cached.thread
            }
        }
        return flow.asStateFlow()
    }

    private fun mergeSentIntoThreadCache(withId: String, confirmed: Message) {
        val flow = threadFlows.getOrPut(withId) { MutableStateFlow(null) }
        val cur = flow.value ?: return
        val mergedMsgs = (cur.messages.filterNot { it.id == confirmed.id || (confirmed.clientId != null && it.clientId == confirmed.clientId) } + confirmed)
            .sortedBy { it.createdAt }
        val isBoxKind = confirmed.kind in SONGBOX_KINDS
        val mergedBox = if (isBoxKind && cur.songBox != null) {
            (listOf(confirmed) + cur.songBox.filterNot { it.id == confirmed.id }).take(SocialCacheStore.MAX_SONGBOX_ITEMS)
        } else {
            cur.songBox
        }
        val next = cur.copy(messages = mergedMsgs, songBox = mergedBox)
        flow.value = next
        val lastC = mergedMsgs.maxOfOrNull { it.createdAt } ?: 0L
        val lastU = mergedMsgs.maxOfOrNull { maxOf(it.updatedAt, it.createdAt) } ?: lastC
        threadMeta[withId] = lastC to lastU
        activeUserId?.let { uid -> scope.launch { cache.saveThread(uid, withId, next) } }
    }

    /** Loads a chat thread: first open gets full page + songBox; subsequent polls fetch only deltas. */
    suspend fun thread(withId: String, full: Boolean = false): Thread {
        val uid = currentUserId()
        if (uid != null && activeUserId != uid) activateUser(uid)
        val flow = threadFlows.getOrPut(withId) { MutableStateFlow(null) }
        if (flow.value == null && uid != null) {
            cache.loadThread(uid, withId)?.let { cached ->
                threadMeta.putIfAbsent(withId, cached.lastCreatedAt to cached.lastUpdatedAt)
                threadFetchedAt.putIfAbsent(withId, cached.lastFetchedAt)
                if (flow.value == null) flow.value = cached.thread
            }
        }
        val existing = flow.value
        val meta = threadMeta[withId]
        val useDelta = !full && existing != null && meta != null && (meta.first > 0L || meta.second > 0L)
        val params = if (useDelta) {
            mapOf("with" to withId, "after" to meta!!.first.toString(), "updatedAfter" to meta.second.toString())
        } else {
            mapOf("with" to withId)
        }
        val r = get<Thread>("/api/messages", params)
        val now = System.currentTimeMillis()
        val merged = if (r.delta && existing != null) {
            val byId = LinkedHashMap<String, Message>()
            existing.messages.forEach { byId[it.id] = it }
            r.messages.forEach { m ->
                // Replace by id (picks up readAt/reactions/blend status edits) or new messages.
                byId[m.id] = m
            }
            val mergedMsgs = byId.values.sortedBy { it.createdAt }
            val newBoxItems = r.messages.filter { it.kind in SONGBOX_KINDS }
            val mergedBox = if (existing.songBox != null && newBoxItems.isNotEmpty()) {
                val bmap = LinkedHashMap<String, Message>()
                newBoxItems.forEach { bmap[it.id] = it }
                existing.songBox.forEach { bmap.putIfAbsent(it.id, it) }
                bmap.values.sortedByDescending { it.createdAt }.take(SocialCacheStore.MAX_SONGBOX_ITEMS)
            } else {
                existing.songBox
            }
            Thread(with = r.with, muted = r.muted, messages = mergedMsgs, songBox = mergedBox, hasMore = existing.hasMore, serverTime = r.serverTime)
        } else {
            r.copy(songBox = r.songBox ?: existing?.songBox)
        }
        flow.value = merged
        val lastC = maxOf(merged.messages.maxOfOrNull { it.createdAt } ?: 0L, meta?.first ?: 0L)
        val lastU = maxOf(merged.messages.maxOfOrNull { maxOf(it.updatedAt, it.createdAt) } ?: 0L, meta?.second ?: 0L)
        threadMeta[withId] = lastC to lastU
        threadFetchedAt[withId] = now
        // Zero unread count locally for this peer immediately so inbox & dock badges feel instant.
        updateState { cur ->
            val oldUnread = cur.conversations?.firstOrNull { it.with.id == withId }?.unread ?: 0
            if (oldUnread <= 0) cur
            else cur.copy(
                conversations = cur.conversations?.map { if (it.with.id == withId) it.copy(unread = 0) else it },
                badges = cur.badges.copy(messages = (cur.badges.messages - oldUnread).coerceAtLeast(0)),
            )
        }
        if (uid != null && (r.messages.isNotEmpty() || !r.delta || existing == null)) {
            scope.launch { cache.saveThread(uid, withId, merged, now) }
        }
        return merged
    }

    suspend fun sendText(to: String, text: String, clientId: String? = null): Message? =
        send(to, buildJsonObject { put("kind", "text"); put("text", text) }, clientId)
    suspend fun sendSong(to: String, track: Track, note: String = "", clientId: String? = null): Message? =
        send(to, buildJsonObject { put("kind", "song"); put("note", note); put("track", card(track)) }, clientId)
    suspend fun sendPlaylist(to: String, playlist: Playlist, note: String = "", clientId: String? = null): Message? =
        send(to, buildJsonObject {
            put("kind", "playlist")
            put("note", note)
            put("playlist", buildJsonObject {
                put("name", playlist.name)
                playlist.description?.let { put("description", it) }
                playlist.artworkUrl?.let { put("artworkUrl", it) }
                put("tracks", JsonArray(playlist.tracks.filter { !it.isLocal }.take(200).map(::card)))
            })
        }, clientId)
    suspend fun askToBlend(to: String, clientId: String? = null): Message? =
        send(to, buildJsonObject { put("kind", "blend_request") }, clientId)
    suspend fun sendClip(to: String, track: Track, clip: Clip, note: String = "", clientId: String? = null): Message? =
        send(to, buildJsonObject {
            put("kind", "clip")
            put("note", note)
            put("track", card(track))
            put("clip", buildJsonObject {
                put("startMs", clip.startMs)
                put("endMs", clip.endMs)
                put("lines", JsonArray(clip.lines.map { JsonPrimitive(it) }))
                clip.times?.let { t -> put("times", JsonArray(t.map { JsonPrimitive(it) })) }
            })
        }, clientId)
    suspend fun sendJamInvite(to: String, roomCode: String, clientId: String? = null): Message? =
        send(to, buildJsonObject { put("kind", "jam_invite"); put("jam", buildJsonObject { put("roomCode", roomCode) }) }, clientId)
    suspend fun sendGroovePick(to: String, text: String, tracks: List<Track>, clientId: String? = null): Message? =
        send(to, buildJsonObject { put("kind", "groove_pick"); put("text", text); put("tracks", JsonArray(tracks.filter { !it.isLocal }.take(6).map(::card))) }, clientId)

    private suspend fun send(to: String, content: JsonObject, clientId: String?): Message? {
        val extras = buildMap<String, kotlinx.serialization.json.JsonElement> {
            put("action", JsonPrimitive("send"))
            put("to", JsonPrimitive(to))
            if (!clientId.isNullOrBlank()) put("clientId", JsonPrimitive(clientId))
        }
        val body = JsonObject(content + extras)
        return try {
            val sent = post<Sent>("/api/messages", body).message
            if (sent != null) mergeSentIntoThreadCache(to, sent)
            sent
        } catch (err: Throwable) {
            if (!clientId.isNullOrBlank() && isNetworkFailure(err)) {
                enqueueOutbox(SocialCacheStore.OutboxEntry(id = clientId, kind = "msg_send", targetId = to, payloadJson = json.encodeToString(body)))
            }
            throw err
        }
    }

    suspend fun answerBlend(messageId: String, accept: Boolean) {
        post<JsonObject>("/api/messages", buildJsonObject { put("action", if (accept) "blend_accept" else "blend_decline"); put("messageId", messageId) })
    }
    suspend fun mute(withId: String, muted: Boolean) {
        post<JsonObject>("/api/messages", buildJsonObject { put("action", "mute"); put("with", withId); put("muted", muted) })
        updateState { cur -> cur.copy(conversations = cur.conversations?.map { if (it.with.id == withId) it.copy(muted = muted) else it }) }
        threadFlows[withId]?.let { f -> f.value = f.value?.copy(muted = muted) }
    }
    suspend fun react(messageId: String, emoji: String) {
        val meId = currentUserId().orEmpty()
        if (meId.isNotEmpty()) {
            threadFlows.forEach { (_, flow) ->
                val cur = flow.value ?: return@forEach
                if (cur.messages.any { it.id == messageId }) {
                    val updated = cur.copy(messages = cur.messages.map { m ->
                        if (m.id != messageId) m else {
                            val r = m.reactions.toMutableMap()
                            if (emoji.isBlank()) r.remove(meId) else r[meId] = emoji
                            m.copy(reactions = r)
                        }
                    })
                    flow.value = updated
                }
            }
        }
        post<JsonObject>("/api/messages", buildJsonObject { put("action", "react"); put("messageId", messageId); put("emoji", emoji) })
    }
    suspend fun markRead(withId: String) {
        post<JsonObject>("/api/messages", buildJsonObject { put("action", "read"); put("with", withId) })
        updateState { cur ->
            val old = cur.conversations?.firstOrNull { it.with.id == withId }?.unread ?: 0
            if (old <= 0) cur else cur.copy(conversations = cur.conversations?.map { if (it.with.id == withId) it.copy(unread = 0) else it }, badges = cur.badges.copy(messages = (cur.badges.messages - old).coerceAtLeast(0)))
        }
    }
    suspend fun report(userId: String, reason: String, messageId: String? = null) {
        post<JsonObject>("/api/messages", buildJsonObject { put("action", "report"); put("userId", userId); put("reason", reason); messageId?.let { put("messageId", it) } })
    }

    // ---------------------------------------------------------------- notifications and badges
    suspend fun notifications(force: Boolean = false): List<Notice> {
        val cached = state.notifications
        if (!force && cached != null && System.currentTimeMillis() - state.noticesAt < 20_000L) return cached
        return dedupe("notifications") {
            val params = if (!force && state.sync.notices > 0L) mapOf("since" to state.sync.notices.toString()) else emptyMap()
            val r = get<Notices>("/api/notifications", params)
            if (r.unchanged && cached != null) {
                updateState { it.copy(badges = Badges(r.messagesUnread, r.unread), noticesAt = System.currentTimeMillis()) }
                return@dedupe cached
            }
            updateState { cur ->
                cur.copy(
                    notifications = r.items,
                    badges = Badges(r.messagesUnread, r.unread),
                    sync = cur.sync.copy(notices = maxOf(cur.sync.notices, r.syncTime)),
                    noticesAt = System.currentTimeMillis(),
                )
            }
            r.items
        }
    }

    suspend fun readNotifications() {
        val now = System.currentTimeMillis()
        updateState { cur ->
            cur.copy(
                notifications = cur.notifications?.map { if (it.readAt == null) it.copy(readAt = now) else it },
                badges = cur.badges.copy(notifications = 0),
            )
        }
        runCatching {
            post<JsonObject>("/api/notifications", buildJsonObject { put("action", "read") })
        }.onFailure { err ->
            if (isNetworkFailure(err)) enqueueOutbox(SocialCacheStore.OutboxEntry(id = "read_notices", kind = "read_notices"))
        }
    }

    suspend fun refreshBadges(): Badges? = syncNow(includePresence = true)
        ?: runCatching { get<Badges>("/api/messages", mapOf("unread" to "1")) }.getOrNull()?.also { b -> updateState { it.copy(badges = b) } }

    fun clearBadges() {
        updateState { it.copy(badges = Badges()) }
    }

    suspend fun registerPush(token: String) {
        post<JsonObject>("/api/notifications", buildJsonObject { put("action", "register"); put("token", token); put("platform", "android") })
    }
    suspend fun unregisterPush(token: String) {
        post<JsonObject>("/api/notifications", buildJsonObject { put("action", "unregister"); put("token", token) })
    }

    // ---------------------------------------------------------------- following artists
    fun isArtistFollowedCached(artistId: String): Boolean? = state.followedArtists?.any { it.id == artistId }

    suspend fun followedArtists(force: Boolean = false): List<Artist> {
        val cached = state.followedArtists
        if (!force && cached != null && System.currentTimeMillis() - state.artistsAt < 5 * 60_000L) return cached
        return dedupe("artists") {
            val params = if (!force && state.sync.artists > 0L) mapOf("since" to state.sync.artists.toString()) else emptyMap()
            val r = get<ArtistList>("/api/artists", params)
            if (r.unchanged && cached != null) {
                updateState { it.copy(artistsAt = System.currentTimeMillis()) }
                return@dedupe cached
            }
            updateState { cur ->
                cur.copy(
                    followedArtists = r.artists,
                    sync = cur.sync.copy(artists = maxOf(cur.sync.artists, r.syncTime)),
                    artistsAt = System.currentTimeMillis(),
                )
            }
            r.artists
        }
    }

    suspend fun artistStatus(artistId: String, force: Boolean = false): ArtistStatus {
        val hit = artistStatusMem[artistId]
        if (!force && hit != null && System.currentTimeMillis() - hit.second < 2 * 60_000L) return hit.first
        return dedupe("artistStatus:$artistId") {
            val st = get<ArtistStatus>("/api/artists", mapOf("artistId" to artistId))
            artistStatusMem[artistId] = st to System.currentTimeMillis()
            st
        }
    }

    suspend fun follow(artist: Artist, follow: Boolean): ArtistStatus {
        val res = post<ArtistStatus>("/api/artists", buildJsonObject {
            put("action", if (follow) "follow" else "unfollow")
            put("artist", buildJsonObject {
                put("id", artist.id)
                put("name", artist.name)
                artist.artworkUrl?.let { put("artworkUrl", it) }
            })
        })
        artistStatusMem[artist.id] = res to System.currentTimeMillis()
        updateState { cur ->
            val old = cur.followedArtists.orEmpty()
            val next = if (res.following) {
                if (old.any { it.id == artist.id }) old else listOf(artist.copy(followedAt = System.currentTimeMillis())) + old
            } else {
                old.filterNot { it.id == artist.id }
            }
            cur.copy(
                followedArtists = next,
                sync = cur.sync.copy(artists = maxOf(cur.sync.artists, res.syncTime)),
                artistsAt = System.currentTimeMillis(),
            )
        }
        return res
    }

    // ---------------------------------------------------------------- Hooks
    @Serializable data class HookTime(val startMs: Whole = 0, val endMs: Whole = 0, val source: String = "default")
    @Serializable data class HookTaste(
        val artists: Map<String, Double> = emptyMap(),
        val seen: List<String> = emptyList(),
        val kept: List<String> = emptyList(),
        val unchanged: Boolean = false,
        val syncTime: Whole = 0,
    )
    @Serializable private data class HookTimes(val hooks: Map<String, HookTime> = emptyMap())
    data class HookSignal(val trackId: String, val artist: String, val kind: String)

    suspend fun hookTimes(ids: List<String>): Map<String, HookTime> =
        if (ids.isEmpty()) emptyMap() else get<HookTimes>("/api/hooks", mapOf("ids" to ids.take(60).joinToString(","))).hooks

    suspend fun hookTaste(force: Boolean = false): HookTaste {
        val cached = state.hookTaste
        if (!force && cached != null && System.currentTimeMillis() - state.hooksTasteAt < 5 * 60_000L) return cached
        return dedupe("hookTaste") {
            val params = buildMap {
                put("taste", "1")
                if (!force && state.sync.hooks > 0L) put("since", state.sync.hooks.toString())
            }
            val r = get<HookTaste>("/api/hooks", params)
            if (r.unchanged && cached != null) {
                updateState { it.copy(hooksTasteAt = System.currentTimeMillis()) }
                return@dedupe cached
            }
            updateState { cur ->
                cur.copy(
                    hookTaste = r,
                    sync = cur.sync.copy(hooks = maxOf(cur.sync.hooks, r.syncTime)),
                    hooksTasteAt = System.currentTimeMillis(),
                )
            }
            r
        }
    }

    suspend fun saveHook(trackId: String, h: HookTime) {
        post<JsonObject>("/api/hooks", buildJsonObject { put("action", "hook"); put("trackId", trackId); put("startMs", h.startMs); put("endMs", h.endMs); put("source", h.source) })
    }

    suspend fun hookSignals(items: List<HookSignal>) {
        if (items.isEmpty()) return
        val body = buildJsonObject {
            put("action", "signals")
            put("items", JsonArray(items.map { buildJsonObject { put("trackId", it.trackId); put("artist", it.artist); put("kind", it.kind) } }))
        }
        try {
            post<JsonObject>("/api/hooks", body)
        } catch (err: Throwable) {
            if (isNetworkFailure(err)) {
                enqueueOutbox(SocialCacheStore.OutboxEntry(id = "hooks_${System.currentTimeMillis()}", kind = "hook_signals", payloadJson = json.encodeToString(body)))
            }
        }
    }

    // ---------------------------------------------------------------- community (SWR cached)
    @Serializable data class CuratorRow(val user: Person = Person(), val stealsThisWeek: Count = 0, val stealsTotal: Count = 0, val badge: String? = null)
    @Serializable data class Charts(val curators: List<CuratorRow> = emptyList(), val playlists: List<PublicCard> = emptyList())
    @Serializable data class Twin(val id: String = "", val username: String = "", val match: Count = 0, val sharedArtists: List<String> = emptyList(), val isFriend: Boolean = false)
    @Serializable data class Twins(val twins: List<Twin> = emptyList(), val needMore: Boolean = false)
    @Serializable data class Votes(val a: Count = 0, val b: Count = 0)
    @Serializable data class Battle(
        val id: String = "",
        val theme: String = "",
        val a: PublicCard? = null,
        val b: PublicCard? = null,
        val votes: Votes = Votes(),
        val endsAt: Whole = 0,
        val status: String = "active",
        val winner: String? = null,
        val myVote: String? = null,
        val startedBy: String = "",
    )
    @Serializable data class Battles(val active: List<Battle> = emptyList(), val recent: List<Battle> = emptyList())
    @Serializable data class Bounty(val id: String = "", val userId: String = "", val username: String = "", val text: String = "", val status: String = "open", val answers: Count = 0, val createdAt: Whole = 0)
    @Serializable data class BountyAnswer(val id: String = "", val userId: String = "", val username: String = "", val track: SongCard = SongCard(), val note: String = "", val picked: Boolean = false, val createdAt: Whole = 0)
    @Serializable data class Leader(val id: String = "", val username: String = "", val points: Count = 0)
    @Serializable data class Bounties(val bounties: List<Bounty> = emptyList(), val leaders: List<Leader> = emptyList())
    @Serializable data class BountyDetail(val bounty: Bounty = Bounty(), val answers: List<BountyAnswer> = emptyList(), val isMine: Boolean = false)

    suspend fun charts(force: Boolean = false): Charts {
        val cached = state.charts
        if (!force && cached != null && System.currentTimeMillis() - state.communityAt < 90_000L) return cached
        return dedupe("charts") {
            val r = get<Charts>("/api/community", mapOf("charts" to "1"))
            updateState { it.copy(charts = r, communityAt = System.currentTimeMillis()) }
            r
        }
    }
    suspend fun twins(force: Boolean = false): Twins {
        val cached = state.twins
        if (!force && cached != null && System.currentTimeMillis() - state.communityAt < 5 * 60_000L) return cached
        return dedupe("twins") {
            val r = get<Twins>("/api/community", mapOf("twins" to "1"))
            updateState { it.copy(twins = r) }
            r
        }
    }
    suspend fun battles(force: Boolean = false): Battles {
        val cached = state.battles
        if (!force && cached != null && System.currentTimeMillis() - state.communityAt < 45_000L) return cached
        return dedupe("battles") {
            val r = get<Battles>("/api/community", mapOf("battles" to "1"))
            updateState { it.copy(battles = r) }
            r
        }
    }
    suspend fun startBattle(a: String, b: String, theme: String): Battle =
        post("/api/community", buildJsonObject { put("action", "battle_start"); put("a", a); put("b", b); put("theme", theme) })
    suspend fun vote(battleId: String, side: String): Battle =
        post("/api/community", buildJsonObject { put("action", "battle_vote"); put("battleId", battleId); put("side", side) })
    suspend fun bounties(force: Boolean = false): Bounties {
        val cached = state.bounties
        if (!force && cached != null && System.currentTimeMillis() - state.communityAt < 60_000L) return cached
        return dedupe("bounties") {
            val r = get<Bounties>("/api/community", mapOf("bounties" to "1"))
            updateState { it.copy(bounties = r) }
            r
        }
    }
    suspend fun bounty(id: String): BountyDetail = get("/api/community", mapOf("bounty" to id))
    suspend fun postBounty(text: String) {
        post<JsonObject>("/api/community", buildJsonObject { put("action", "bounty_post"); put("text", text) })
    }
    suspend fun answerBounty(bountyId: String, track: Track, note: String = "") {
        post<JsonObject>("/api/community", buildJsonObject { put("action", "bounty_answer"); put("bountyId", bountyId); put("track", card(track)); put("note", note) })
    }
    suspend fun pickAnswer(answerId: String) {
        post<JsonObject>("/api/community", buildJsonObject { put("action", "bounty_pick"); put("answerId", answerId) })
    }
    suspend fun closeBounty(bountyId: String) {
        post<JsonObject>("/api/community", buildJsonObject { put("action", "bounty_close"); put("bountyId", bountyId) })
    }

    companion object {
        private val SONGBOX_KINDS = setOf("song", "playlist", "blend_ready", "clip", "groove_pick")
    }
}
