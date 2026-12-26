package com.groove.music.social

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.groove.music.Guard
import com.groove.music.data.remote.cloud.CloudSyncRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes sure you hear about it when someone writes. With Firebase that is at once. Where Firebase can't reach
 * (not set up, or a phone without Google), Groove looks by itself: every few minutes while it's running, and
 * about every quarter of an hour when it's closed, which is as often as Android allows.
 */
@Singleton
class NewsWatch @Inject constructor(
    @ApplicationContext private val context: Context,
    private val social: GrooveSocial,
    private val cloud: CloudSyncRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + Guard.handler)
    private val shelf = context.getSharedPreferences("news", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var job: Job? = null

    /** Follows who is signed in, for as long as Groove runs. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            cloud.accountState.map { if (it.isSignedIn) it.userId else null }.distinctUntilChanged().collectLatest { user ->
                if (user == null) return@collectLatest
                social.activateUser(user)
                val instant = Guard.quietly { signUp() } ?: false
                lookLater(!instant)
                if (instant) return@collectLatest
                while (true) {
                    delay(4 * 60_000L)
                    // While Groove is in front of you its screens keep up by themselves.
                    if (!GroovePush.isAppForeground) Guard.quietly { look() }
                }
            }
        }
    }

    /** Asks Firebase to reach this phone. False when it can't. */
    private suspend fun signUp(): Boolean {
        if (!GroovePush.configured) return false
        repeat(3) { i ->
            if (i > 0) delay(3_000L * i)
            val token = GroovePush.token()
            if (token != null && runCatching { social.registerPush(token) }.isSuccess) return true
        }
        return false
    }

    private fun lookLater(on: Boolean) {
        Guard.quietly {
            val work = WorkManager.getInstance(context)
            if (!on) work.cancelUniqueWork(WORK)
            else work.enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NewsWorker>(15, TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        }
    }

    /** Signed out: nobody's messages are looked for any more. */
    fun stop() {
        lookLater(false)
        GroovePush.clearAll(context)
        shelf.edit().clear().apply()
    }

    private fun told(): LinkedHashSet<String> = LinkedHashSet(shelf.getString("told", "").orEmpty().split('\n').filter { it.isNotBlank() })
    private fun keep(all: LinkedHashSet<String>) = shelf.edit().putString("told", all.toList().takeLast(200).joinToString("\n")).apply()
    private fun mark(c: GrooveSocial.Conversation) = "m${c.convId}${c.lastAt}"

    /** What's on the screens now has been seen: it isn't news when you leave. */
    suspend fun seen() = lock.withLock {
        val all = told()
        social.conversationsFlow.value.orEmpty().forEach { all.add(mark(it)) }
        social.notificationsFlow.value.orEmpty().forEach { all.add("n${it.id}") }
        keep(all)
        shelf.edit().putBoolean("known", true).apply()
    }

    /** Looks for news and says what's new. */
    suspend fun look() {
        val me = withTimeoutOrNull(8_000L) { cloud.accountState.first { it.isSignedIn } }?.userId ?: return
        social.syncNow(includePresence = false) ?: return
        if (GroovePush.isAppForeground) return
        // The very first look only learns what is there, instead of announcing old news.
        if (!shelf.getBoolean("known", false)) return seen()
        lock.withLock {
            val all = told()
            social.conversationsFlow.value.orEmpty()
                .filter { !it.muted && it.unread > 0 && it.last?.from != me && all.add(mark(it)) }
                .sortedBy { it.lastAt }
                .forEach { c ->
                    val name = c.with.username.ifBlank { "Someone" }
                    val more = if (c.unread > 1) "${c.unread} new messages" else null
                    if (c.request == "incoming") GroovePush.message(context, c.with.id, name, "wants to send you a message", c.lastAt, answerable = false)
                    else GroovePush.message(context, c.with.id, name, c.last?.preview.orEmpty().ifBlank { "New message" }, c.lastAt, note = more)
                }
            social.notificationsFlow.value.orEmpty()
                .filter { it.readAt == null && all.add("n${it.id}") }
                .take(4)
                .forEach { n -> GroovePush.show(context, n.title.ifBlank { "Groove" }, n.body, buildMap { put("type", n.type); n.fromUserId?.let { put("userId", it) }; putAll(n.data) }) }
            keep(all)
        }
    }

    internal companion object { const val WORK = "groove-news" }
}

/** The look around while Groove is closed. */
class NewsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts { fun news(): NewsWatch }

    override suspend fun doWork(): Result {
        Guard.quietly { withTimeoutOrNull(45_000L) { EntryPointAccessors.fromApplication(applicationContext, Parts::class.java).news().look() } }
        return Result.success()
    }
}
