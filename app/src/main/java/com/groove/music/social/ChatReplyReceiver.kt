package com.groove.music.social

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.groove.music.Guard
import com.groove.music.data.remote.cloud.CloudSyncRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** "Reply" and "Mark as read" on a message notification, also when Groove is closed. */
@AndroidEntryPoint
class ChatReplyReceiver : BroadcastReceiver() {
    @Inject lateinit var social: GrooveSocial
    @Inject lateinit var cloud: CloudSyncRepository

    override fun onReceive(context: Context, intent: Intent) {
        val with = intent.getStringExtra("with") ?: return
        val name = intent.getStringExtra("name").orEmpty().ifBlank { "Your friend" }
        val said = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(GroovePush.KEY_REPLY)?.toString()?.trim().orEmpty()
        if (intent.action == READ) GroovePush.clear(context, with)
        else if (said.isEmpty()) return
        val app = context.applicationContext
        val wait = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO + Guard.handler).launch {
            try {
                // Android gives this about ten seconds.
                val done = withTimeoutOrNull(9_000L) {
                    cloud.accountState.first { it.isSignedIn }
                    if (intent.action == READ) {
                        Guard.quietly { social.markRead(with) }
                        return@withTimeoutOrNull true
                    }
                    val at = System.currentTimeMillis()
                    val sent = runCatching { social.sendText(with, said, "note_$at") }
                    GroovePush.message(app, with, name, said, at, mine = true, note = if (sent.isSuccess) null else if (sent.exceptionOrNull().let { it is java.io.IOException }) "Goes out when you’re online" else "Didn’t send. Open the chat to try again")
                    if (sent.isSuccess) Guard.quietly { social.markRead(with) }
                    true
                }
                if (done == null && intent.action == REPLY) GroovePush.message(app, with, name, said, mine = true, note = "Didn’t send. Open the chat to try again")
            } finally {
                wait.finish()
            }
        }
    }

    companion object {
        const val REPLY = "com.groove.music.CHAT_REPLY"
        const val READ = "com.groove.music.CHAT_READ"
    }
}
