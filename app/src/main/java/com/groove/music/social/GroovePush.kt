package com.groove.music.social

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.groove.music.BuildConfig
import com.groove.music.MainActivity
import com.groove.music.R
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Instant push through Firebase. Firebase is started from the values in google-services.json (read
 * at build time). Without that file, push stays off and the app checks for news while active.
 */
object GroovePush {
    const val CHANNEL = "groove_social"
    const val EXTRA_OPEN = "groove_open"

    @Volatile var currentActiveChatUserId: String? = null
    @Volatile var isAppForeground: Boolean = true

    val configured: Boolean
        get() = BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.FIREBASE_API_KEY.isNotBlank()

    fun isPermitted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context) {
        createChannel(context)
        if (!configured) return
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(
                    context,
                    FirebaseOptions.Builder()
                        .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                        .setApiKey(BuildConfig.FIREBASE_API_KEY)
                        .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                        .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                        .build(),
                )
            }
        }
    }

    /** This device's push token, or null when push isn't set up. */
    suspend fun token(): String? {
        if (!configured) return null
        return runCatching {
            suspendCancellableCoroutine { cont ->
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    cont.resume(if (task.isSuccessful) task.result else null)
                }
            }
        }.getOrNull()
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Messages and friends", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Messages, friend requests and Blend requests"
            },
        )
    }

    /** Where a tap should go: "chat/<userId>", "friends?tab=requests", "notifications"… */
    fun routeFor(data: Map<String, String>): String = when (data["type"]) {
        "message", "blend_request", "blend_accepted" -> data["with"]?.let { "chat/$it" } ?: data["userId"]?.let { "chat/$it" } ?: "messages"
        "friend_request" -> "friends?tab=requests"
        "friend_accepted" -> data["userId"]?.let { "profile/$it" } ?: "friends"
        "steal" -> data["publicId"]?.takeIf { it.isNotBlank() }?.let { "public/$it" } ?: "notifications"
        "bounty_answer", "bounty_pick" -> "community?tab=bounties"
        "battle_result" -> "community?tab=battles"
        "message_request" -> data["with"]?.let { "chat/$it" } ?: "messages"
        "admin_notice" -> "home"
        else -> "notifications"
    }

    fun show(context: Context, title: String, body: String, data: Map<String, String>) {
        if (!isPermitted(context)) return
        createChannel(context)
        val route = routeFor(data)
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN, route)
        val pending = PendingIntent.getActivity(context, route.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(route.hashCode(), n) }
    }
}
