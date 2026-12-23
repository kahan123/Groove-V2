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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        scope.launch { runCatching { social.registerPush(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        GroovePush.start(this)
        val chatPeer = data["with"] ?: data["userId"]
        val suppressingActiveChat = GroovePush.isAppForeground &&
            data["type"] == "message" &&
            !chatPeer.isNullOrBlank() &&
            chatPeer == GroovePush.currentActiveChatUserId
        if (!suppressingActiveChat) {
            val title = data["title"].orEmpty().ifBlank { message.notification?.title.orEmpty() }.ifBlank { "Groove" }
            val body = data["body"].orEmpty().ifBlank { message.notification?.body.orEmpty() }
            if (body.isNotBlank() || title != "Groove") {
                GroovePush.show(this, title, body, data)
            }
        }
        scope.launch { runCatching { social.refreshBadges() } }
    }
}
