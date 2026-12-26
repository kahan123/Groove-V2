package com.groove.music.social

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Receives instant push from Groove's server and shows it as a notification. */
@AndroidEntryPoint
class GrooveMessagingService : FirebaseMessagingService() {
    @Inject lateinit var social: GrooveSocial
    @Inject lateinit var news: NewsWatch

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.groove.music.Guard.handler)

    override fun onNewToken(token: String) {
        scope.launch { runCatching { social.registerPush(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        GroovePush.start(this)
        // Groove is open: its own screens show what came in, right where you are.
        if (GroovePush.isAppForeground) {
            GroovePush.tellScreens()
            return
        }
        val title = data["title"].orEmpty().ifBlank { message.notification?.title.orEmpty() }.ifBlank { "Groove" }
        val body = data["body"].orEmpty().ifBlank { message.notification?.body.orEmpty() }
        val with = data["with"]
        if (data["type"] == "message" && !with.isNullOrBlank()) {
            GroovePush.message(this, with, data["name"].orEmpty().ifBlank { title }, body.ifBlank { "New message" }, data["at"]?.toLongOrNull() ?: System.currentTimeMillis(), answerable = data["waiting"].isNullOrBlank())
        } else if (body.isNotBlank() || title != "Groove") GroovePush.show(this, title, body, data)
        // Kept up to date, and not announced a second time by Groove's own look.
        scope.launch { com.groove.music.Guard.quietly { social.syncNow(includePresence = false); news.seen() } }
    }
}
