package com.groove.music.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.groove.music.MainActivity
import com.groove.music.R
import com.groove.music.data.remote.dto.CloudTrackDto
import com.groove.music.domain.model.Track
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Songs waiting to be saved. The list is kept on the phone and the work belongs to Android's own job
 * list, so it carries on when Groove is closed, and picks up again after the internet was gone.
 */
@Singleton
class DownloadQueue @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
    private val saver: PlayerCacheManager,
) {
    /** [wifi]: only over Wi-Fi (songs Groove saves by itself). [quiet]: nothing is said about it. */
    @Serializable
    private data class Waiting(val song: CloudTrackDto, val wifi: Boolean = false, val quiet: Boolean = false, val tries: Int = 0)

    data class Progress(val done: Int, val total: Int, val title: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.groove.music.Guard.handler)
    private val lock = Mutex()
    private val file = File(context.filesDir, "downloads.json")
    private var waiting: MutableList<Waiting>? = null
    private var done = 0
    private var saved = 0

    /** What Android has been asked for: nothing, to work as soon as it can, or to wait for Wi-Fi. */
    private enum class Asked { NOTHING, WORK, WIFI }
    private var asked = Asked.NOTHING

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    /** Everything that is waiting or being saved. */
    private val _pending = MutableStateFlow<Set<String>>(emptySet())
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices

    private fun list(): MutableList<Waiting> = waiting ?: runCatching { json.decodeFromString(ListSerializer(Waiting.serializer()), file.readText()) }.getOrDefault(emptyList()).toMutableList().also { waiting = it }
    private fun keep() {
        _pending.value = list().mapTo(HashSet()) { it.song.id }
        runCatching { file.writeText(json.encodeToString(ListSerializer(Waiting.serializer()), list())) }
    }

    /** Anything left from last time goes on. */
    fun resume() {
        scope.launch { lock.withLock { if (list().isNotEmpty() && asked == Asked.NOTHING) begin(ExistingWorkPolicy.KEEP) } }
    }

    fun add(songs: List<Track>, wifi: Boolean = false, quiet: Boolean = false) {
        scope.launch {
            lock.withLock {
                val l = list()
                if (l.isEmpty()) {
                    done = 0
                    saved = 0
                }
                val there = l.mapTo(HashSet()) { it.song.id }
                val more = songs.filter { !it.isLocal && it.id !in there }.distinctBy { it.id }.map { Waiting(CloudTrackDto.fromDomain(it), wifi, quiet) }
                // A song you ask for yourself comes before the ones Groove is fetching on its own.
                if (quiet) l.addAll(more) else l.addAll(l.indexOfFirst { it.quiet }.takeIf { it >= 0 } ?: l.size, more)
                keep()
                if (more.isEmpty()) return@withLock
                if (asked == Asked.NOTHING) begin(ExistingWorkPolicy.APPEND_OR_REPLACE)
                else if (asked == Asked.WIFI && !wifi) begin(ExistingWorkPolicy.REPLACE)
            }
        }
    }

    fun drop(id: String) {
        scope.launch { lock.withLock { if (list().removeAll { it.song.id == id }) keep() } }
    }

    fun stop() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        scope.launch { forget() }
    }

    /** Stopped by you: nothing is left to come back to. */
    internal suspend fun forget() {
        lock.withLock {
            list().clear()
            keep()
            asked = Asked.NOTHING
            done = 0
            saved = 0
        }
        _progress.value = null
    }

    private fun begin(policy: ExistingWorkPolicy, wifi: Boolean = false) {
        asked = if (wifi) Asked.WIFI else Asked.WORK
        val job = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, job)
    }

    private fun onWifi(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Saves one song after another until there are none left. Runs inside [DownloadWorker]. */
    internal suspend fun work(show: suspend (Progress, Int) -> Unit) {
        while (true) {
            val (next, all) = lock.withLock {
                val l = list()
                val n = l.firstOrNull { !it.wifi || onWifi() }
                if (n == null) {
                    // Decided while nobody can add a song, so none is ever left behind.
                    if (done > 0 && _progress.value != null) _notices.tryEmit(if (done == 1 && saved == 1) "Saved to Music/Groove" else if (saved == done) "Saved $saved songs to Music/Groove" else "Saved $saved of $done songs")
                    _progress.value = null
                    done = 0
                    saved = 0
                    // What's left only goes over Wi-Fi: it waits for that.
                    if (l.isNotEmpty()) begin(ExistingWorkPolicy.APPEND_OR_REPLACE, wifi = true) else asked = Asked.NOTHING
                }
                n to l.size
            }
            if (next == null) return
            val p = Progress(done, done + all, next.song.title)
            if (!next.quiet) _progress.value = p
            show(p, 0)
            var shown = 0
            val result = saver.downloadTrack(next.song.toDomain(), emitNotification = false) { pct ->
                if (pct >= shown + 10) {
                    shown = pct
                    scope.launch { runCatching { show(p, pct) } }
                }
            }
            if (result.exceptionOrNull() is CancellationException) throw result.exceptionOrNull()!!
            lock.withLock {
                val l = list()
                l.removeAll { it.song.id == next.song.id }
                if (result.isFailure && next.tries < 2) l.add(next.copy(tries = next.tries + 1)) // once more, at the end
                else {
                    done++
                    if (result.isSuccess) saved++
                    if (result.isFailure && !next.quiet) _notices.tryEmit("Couldn’t save ${next.song.title}")
                }
                keep()
            }
        }
    }

    internal companion object { const val WORK = "groove-downloads" }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts { fun downloads(): DownloadQueue }

    override suspend fun doWork(): Result {
        val queue = EntryPointAccessors.fromApplication(applicationContext, Parts::class.java).downloads()
        return try {
            queue.work { p, pct -> runCatching { setForeground(info(p, pct)) } }
            Result.success()
        } catch (e: CancellationException) {
            // "Stop" in the notification.
            if (Build.VERSION.SDK_INT >= 31 && stopReason == androidx.work.WorkInfo.STOP_REASON_CANCELLED_BY_APP) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { queue.forget() }
            throw e
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = info(DownloadQueue.Progress(0, 1, ""), 0)

    private fun info(p: DownloadQueue.Progress, pct: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Saving songs", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val open = PendingIntent.getActivity(applicationContext, 101, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle(if (p.total > 1) "Saving song ${p.done + 1} of ${p.total}" else "Saving a song")
            .setContentText(p.title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(p.total * 100, p.done * 100 + pct, false)
            .setContentIntent(open)
            .addAction(0, "Stop", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(ID, n)
    }

    private companion object {
        const val CHANNEL = "groove_downloads_channel"
        const val ID = 7991
    }
}
