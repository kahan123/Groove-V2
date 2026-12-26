package com.groove.music.social

import android.content.Context
import com.groove.music.data.remote.dto.Whole
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent, per-account cache for Groove's social data, chat threads, Hooks queue, and offline
 * outbox. Lives in `filesDir/groove_social_cache/` (not `cacheDir`) so "Clear audio cache" only
 * removes cached songs.
 */
@Singleton
class SocialCacheStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
) {
    @Serializable
    data class SyncMarks(
        val friends: Whole = 0L,
        val artists: Whole = 0L,
        val inbox: Whole = 0L,
        val notices: Whole = 0L,
        val hooks: Whole = 0L,
    )

    @Serializable
    data class CachedSocialState(
        val schemaVersion: Int = SCHEMA_VERSION,
        val bootstrapped: Boolean = false,
        val sync: SyncMarks = SyncMarks(),
        val badges: GrooveSocial.Badges = GrooveSocial.Badges(),
        val friends: GrooveSocial.Overview? = null,
        val conversations: List<GrooveSocial.Conversation>? = null,
        val notifications: List<GrooveSocial.Notice>? = null,
        val followedArtists: List<GrooveSocial.Artist>? = null,
        val hookTaste: GrooveSocial.HookTaste? = null,
        val myProfile: GrooveSocial.Profile? = null,
        val suggestions: List<GrooveSocial.Suggestion>? = null,
        val feed: List<GrooveSocial.FeedItem>? = null,
        val charts: GrooveSocial.Charts? = null,
        val battles: GrooveSocial.Battles? = null,
        val bounties: GrooveSocial.Bounties? = null,
        val twins: GrooveSocial.Twins? = null,
        val friendsAt: Long = 0L,
        val artistsAt: Long = 0L,
        val inboxAt: Long = 0L,
        val noticesAt: Long = 0L,
        val hooksTasteAt: Long = 0L,
        val feedAt: Long = 0L,
        val suggestionsAt: Long = 0L,
        val communityAt: Long = 0L,
        val myProfileAt: Long = 0L,
    )

    @Serializable
    data class CachedThread(
        val schemaVersion: Int = SCHEMA_VERSION,
        val thread: GrooveSocial.Thread = GrooveSocial.Thread(),
        val lastFetchedAt: Long = 0L,
        val lastCreatedAt: Long = 0L,
        val lastUpdatedAt: Long = 0L,
    )

    @Serializable
    data class CachedHookItem(
        val track: GrooveSocial.SongCard = GrooveSocial.SongCard(),
        val reason: String = "New for you",
        val play: GrooveSocial.SongCard? = null,
        val video: Boolean = false,
        val hook: GrooveSocial.HookTime? = null,
    )

    @Serializable
    data class CachedHooks(
        val schemaVersion: Int = SCHEMA_VERSION,
        val items: List<CachedHookItem> = emptyList(),
        val hookTimes: Map<String, GrooveSocial.HookTime> = emptyMap(),
        val lastPage: Int = 0,
        val savedAt: Long = 0L,
    )

    @Serializable
    data class OutboxEntry(
        val id: String,
        val kind: String,
        val targetId: String = "",
        val payloadJson: String = "",
        val createdAt: Long = System.currentTimeMillis(),
    )

    private val mutex = Mutex()
    private val rootDir = File(context.filesDir, "groove_social_cache")

    private fun safeKey(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "anon"
        val digest = MessageDigest.getInstance("SHA-256").digest(clean.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun userDir(userId: String): File = File(rootDir, safeKey(userId))
    private fun threadsDir(userId: String): File = File(userDir(userId), "threads")
    private fun stateFile(userId: String): File = File(userDir(userId), "state.json")
    private fun hooksFile(userId: String): File = File(userDir(userId), "hooks.json")
    private fun outboxFile(userId: String): File = File(userDir(userId), "outbox.json")
    private fun threadFile(userId: String, peerId: String): File = File(threadsDir(userId), "${safeKey(peerId)}.json")

    private inline fun <reified T> readJson(file: File): T? {
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<T>(file.readText()) }.getOrNull()
    }

    private inline fun <reified T> writeAtomic(file: File, value: T) {
        val parent = file.parentFile ?: return
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${file.name}.tmp")
        val text = json.encodeToString(value)
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }
    }

    suspend fun loadState(userId: String): CachedSocialState = withContext(Dispatchers.IO) {
        mutex.withLock {
            val loaded = readJson<CachedSocialState>(stateFile(userId))
            if (loaded != null && loaded.schemaVersion == SCHEMA_VERSION) loaded else CachedSocialState()
        }
    }

    suspend fun saveState(userId: String, state: CachedSocialState) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { writeAtomic(stateFile(userId), state.copy(schemaVersion = SCHEMA_VERSION)) }
        }
    }

    suspend fun loadThread(userId: String, peerId: String): CachedThread? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val loaded = readJson<CachedThread>(threadFile(userId, peerId))
            if (loaded != null && loaded.schemaVersion == SCHEMA_VERSION) loaded else null
        }
    }

    suspend fun saveThread(userId: String, peerId: String, thread: GrooveSocial.Thread, fetchedAt: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val trimmedMsgs = thread.messages.sortedBy { it.createdAt }.takeLast(MAX_MESSAGES_PER_THREAD)
                val trimmedBox = thread.songBox?.take(MAX_SONGBOX_ITEMS)
                val lastCreated = trimmedMsgs.maxOfOrNull { it.createdAt } ?: 0L
                val lastUpdated = trimmedMsgs.maxOfOrNull { maxOf(it.updatedAt, it.createdAt) } ?: lastCreated
                val cached = CachedThread(
                    schemaVersion = SCHEMA_VERSION,
                    thread = thread.copy(messages = trimmedMsgs, songBox = trimmedBox),
                    lastFetchedAt = fetchedAt,
                    lastCreatedAt = lastCreated,
                    lastUpdatedAt = lastUpdated,
                )
                runCatching {
                    writeAtomic(threadFile(userId, peerId), cached)
                    pruneThreadsLocked(userId)
                }
            }
        }

    private fun pruneThreadsLocked(userId: String) {
        val dir = threadsDir(userId)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_CACHED_THREADS) return
        files.sortedByDescending { it.lastModified() }.drop(MAX_CACHED_THREADS).forEach { it.delete() }
    }

    suspend fun loadHooks(userId: String): CachedHooks? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val loaded = readJson<CachedHooks>(hooksFile(userId))
            if (loaded != null && loaded.schemaVersion == SCHEMA_VERSION) loaded else null
        }
    }

    suspend fun saveHooks(userId: String, hooks: CachedHooks) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val trimmedTimes = if (hooks.hookTimes.size > MAX_HOOK_TIMES) {
                hooks.hookTimes.entries.toList().takeLast(MAX_HOOK_TIMES).associate { it.key to it.value }
            } else {
                hooks.hookTimes
            }
            runCatching {
                writeAtomic(
                    hooksFile(userId),
                    hooks.copy(
                        schemaVersion = SCHEMA_VERSION,
                        items = hooks.items.take(MAX_HOOK_ITEMS),
                        hookTimes = trimmedTimes,
                    ),
                )
            }
        }
    }

    suspend fun loadOutbox(userId: String): List<OutboxEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readJson<List<OutboxEntry>>(outboxFile(userId)) ?: emptyList()
        }
    }

    suspend fun saveOutbox(userId: String, entries: List<OutboxEntry>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { writeAtomic(outboxFile(userId), entries.takeLast(MAX_OUTBOX_ITEMS)) }
        }
    }

    suspend fun deleteUser(userId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { userDir(userId).deleteRecursively() }
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val MAX_MESSAGES_PER_THREAD = 200
        const val MAX_SONGBOX_ITEMS = 60
        const val MAX_CACHED_THREADS = 40
        const val MAX_HOOK_ITEMS = 40
        const val MAX_HOOK_TIMES = 400
        const val MAX_OUTBOX_ITEMS = 100
    }
}
