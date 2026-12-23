package com.groove.music.player

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.groove.music.MainActivity
import com.groove.music.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadNotificationHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val manager: NotificationManager?
        get() = context.getSystemService(NotificationManager::class.java)

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return true
    }

    private fun ensureChannel() {
        val mgr = manager ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline MP3 Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows progress for single song and playlist MP3 downloads"
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun launchIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            101,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun notifIdForTrack(trackId: String): Int =
        7100 + (trackId.hashCode() and 0x0FFF)

    fun notifySongStarting(trackId: String, title: String, artist: String) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("Starting download: $title")
            .setContentText("$artist • Preparing MP3")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, 0, true)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(notifIdForTrack(trackId), n) }
    }

    fun notifySongProgress(trackId: String, title: String, artist: String, percent: Int, stage: String) {
        if (!canNotify()) return
        ensureChannel()
        val p = percent.coerceIn(0, 100)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("$stage • $p%")
            .setContentText("$title — $artist")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, p, false)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(notifIdForTrack(trackId), n) }
    }

    fun notifySongCompleted(trackId: String, title: String, artist: String) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("MP3 Saved to Downloads")
            .setContentText("$title - $artist.mp3")
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(notifIdForTrack(trackId), n) }
    }

    fun notifySongFailed(trackId: String, title: String, reason: String) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("Download failed: $title")
            .setContentText(reason)
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(notifIdForTrack(trackId), n) }
    }

    fun notifyPlaylistStarting(totalCount: Int) {
        if (!canNotify() || totalCount <= 0) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("Starting Playlist Download ($totalCount songs)")
            .setContentText("Saving MP3 files to Music/Groove...")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(totalCount * 100, 0, true)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(PLAYLIST_NOTIF_ID, n) }
    }

    fun notifyPlaylistProgress(
        completedCount: Int,
        totalCount: Int,
        currentTrackTitle: String,
        currentTrackPercent: Int,
    ) {
        if (!canNotify() || totalCount <= 0) return
        ensureChannel()
        val maxScale = totalCount * 100
        val currentUnits = (completedCount * 100 + currentTrackPercent.coerceIn(0, 100)).coerceIn(0, maxScale)
        val overallPercent = (currentUnits * 100 / maxScale).coerceIn(0, 100)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("Downloading Playlist ($completedCount/$totalCount) • $overallPercent%")
            .setContentText("Saving: $currentTrackTitle")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(maxScale, currentUnits, false)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(PLAYLIST_NOTIF_ID, n) }
    }

    fun notifyPlaylistCompleted(succeededCount: Int, totalCount: Int) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle("Playlist Saved as MP3 ($succeededCount/$totalCount)")
            .setContentText("Saved in Music/Groove")
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setContentIntent(launchIntent())
            .build()
        runCatching { manager?.notify(PLAYLIST_NOTIF_ID, n) }
    }

    companion object {
        private const val CHANNEL_ID = "groove_downloads_channel"
        private const val PLAYLIST_NOTIF_ID = 7990
    }
}
