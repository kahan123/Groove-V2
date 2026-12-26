package com.groove.music.social

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.groove.music.BuildConfig
import com.groove.music.Guard
import com.groove.music.MainActivity
import com.groove.music.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * What Groove says in the notification shade, and the line to Firebase that brings news at once. Firebase is
 * started from the values in google-services.json (read at build time). Without that file Groove looks for news
 * by itself (see NewsWatch).
 */
object GroovePush {
    private const val MESSAGES = "groove_messages"
    private const val PEOPLE = "groove_social"
    const val EXTRA_OPEN = "groove_open"
    const val KEY_REPLY = "reply"

    @Volatile var currentActiveChatUserId: String? = null
    @Volatile var isAppForeground: Boolean = false

    private val _arrived = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Something came in while the screens are up: they fetch it and show it themselves. */
    val arrived: SharedFlow<Unit> = _arrived
    fun tellScreens() = _arrived.tryEmit(Unit)

    val configured: Boolean
        get() = BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.FIREBASE_API_KEY.isNotBlank()

    fun isPermitted(context: Context): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun start(context: Context) {
        createChannels(context)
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
                    if (cont.isActive) cont.resume(if (task.isSuccessful) task.result else null)
                }
            }
        }.getOrNull()
    }

    /** Two kinds, so either can be silenced in Android's settings without the other. */
    private fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH).apply { description = "When someone writes to you" })
        nm.createNotificationChannel(NotificationChannel(PEOPLE, "Friends and playlists", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Friend requests, Blends and people taking your playlists" })
    }

    /** Where a tap should go: "chat/<userId>", "friends?tab=requests", "notifications"… */
    fun routeFor(data: Map<String, String>): String = when (data["type"]) {
        "message", "blend_request", "blend_accepted" -> data["with"]?.let { "chat/$it" } ?: data["userId"]?.let { "chat/$it" } ?: "messages"
        "friend_request" -> "friends?tab=requests"
        "friend_accepted" -> data["userId"]?.let { "profile/$it" } ?: "friends"
        "steal" -> data["publicId"]?.takeIf { it.isNotBlank() }?.let { "public/$it" } ?: "notifications"
        "bounty_answer", "bounty_pick" -> "community?tab=bounties"
        "battle_result", "battle_start" -> "community?tab=battles"
        "message_request" -> data["with"]?.let { "chat/$it" } ?: "messages"
        "admin_notice" -> "home"
        else -> "notifications"
    }

    private fun opening(context: Context, route: String): Intent = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(EXTRA_OPEN, route)

    private fun tap(context: Context, route: String) =
        PendingIntent.getActivity(context, route.hashCode(), opening(context, route), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Everything that isn't a chat: a request, a Blend, a stolen playlist. */
    fun show(context: Context, title: String, body: String, data: Map<String, String>) {
        if (!isPermitted(context)) return
        createChannels(context)
        val route = routeFor(data)
        val n = NotificationCompat.Builder(context, PEOPLE)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setContentIntent(tap(context, route))
            .build()
        // Each its own, so two friend requests are two notifications.
        post(context, (route + data["userId"].orEmpty() + title).hashCode(), n)
    }

    // ------------------------------------------------------------------ chats
    private fun chatId(with: String) = "chat/$with".hashCode()

    /**
     * Someone wrote. What they said before stands above it, and you can answer right here. [mine] is your own answer,
     * added without a sound.
     */
    fun message(context: Context, with: String, name: String, text: String, at: Long = System.currentTimeMillis(), mine: Boolean = false, note: String? = null, answerable: Boolean = true) {
        if (!isPermitted(context)) return
        createChannels(context)
        val id = chatId(with)
        val before = runCatching { context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id }?.notification }.getOrNull()
        val style = before?.let { runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }.getOrNull() }
            ?: NotificationCompat.MessagingStyle(Person.Builder().setName("You").setKey("you").build())
        val them = Person.Builder().setName(name).setKey(with).setIcon(IconCompat.createWithBitmap(face(name))).setImportant(true).build()
        // The same message can come by Firebase and by Groove's own look; it's shown once.
        if (text.isNotBlank() && style.messages.none { it.timestamp == at && it.text?.toString() == text }) style.addMessage(text, at, if (mine) null else them)
        remember(context, with, name)
        val n = NotificationCompat.Builder(context, MESSAGES)
            .setSmallIcon(R.drawable.ic_groove_notification)
            .setStyle(style)
            .setShortcutId("chat_$with")
            .setSubText(note)
            .setAutoCancel(true)
            .setWhen(at)
            .setSilent(mine)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(tap(context, "chat/$with"))
        if (answerable) n.addAction(
            NotificationCompat.Action.Builder(0, "Reply", act(context, ChatReplyReceiver.REPLY, with, name))
                .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Message $name").build())
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setAllowGeneratedReplies(true)
                .setShowsUserInterface(false)
                .build(),
        ).addAction(
            NotificationCompat.Action.Builder(0, "Mark as read", act(context, ChatReplyReceiver.READ, with, name))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build(),
        )
        post(context, id, n.build())
    }

    private fun act(context: Context, action: String, with: String, name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        "$action$with".hashCode(),
        Intent(context, ChatReplyReceiver::class.java).setAction(action).putExtra("with", with).putExtra("name", name),
        // The typed answer is written into it, so Android has to be able to change this one.
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
    )

    /** You're looking at this chat now. */
    fun clear(context: Context, with: String) = NotificationManagerCompat.from(context).cancel(chatId(with))

    /** Signed out: nothing of the last account stays, in the shade or under the icon. */
    fun clearAll(context: Context) {
        Guard.quietly {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.activeNotifications.filter { it.notification.channelId == MESSAGES || it.notification.channelId == PEOPLE }.forEach { nm.cancel(it.tag, it.id) }
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        }
    }

    /** The people you talk to most lately are one long press on Groove's icon away. */
    fun remember(context: Context, with: String, name: String) {
        Guard.quietly {
            val picture = IconCompat.createWithBitmap(face(name))
            ShortcutManagerCompat.pushDynamicShortcut(
                context,
                ShortcutInfoCompat.Builder(context, "chat_$with")
                    .setShortLabel(name)
                    .setLongLived(true)
                    .setPerson(Person.Builder().setName(name).setKey(with).setIcon(picture).build())
                    .setIcon(picture)
                    .setIntent(opening(context, "chat/$with"))
                    .build(),
            )
        }
    }

    private fun post(context: Context, id: Int, n: Notification) {
        Guard.quietly { @Suppress("MissingPermission") NotificationManagerCompat.from(context).notify(id, n) }
    }

    /** A round picture with someone's first letter, in the same colours as in the app. */
    private fun face(name: String): Bitmap {
        val side = 192
        val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        var h = 0
        for (ch in name) h = h * 31 + ch.code
        val hue = Math.floorMod(h, 360).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, side.toFloat(), side.toFloat(), Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.86f)), Color.HSVToColor(floatArrayOf((hue + 26) % 360, 0.68f, 0.58f)), android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(side / 2f, side / 2f, side / 2f, p)
        p.shader = null
        p.color = Color.WHITE
        p.textSize = side * 0.46f
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        c.drawText(name.trim().take(1).uppercase().ifBlank { "G" }, side / 2f, side / 2f - (p.ascent() + p.descent()) / 2f, p)
        return b
    }
}
