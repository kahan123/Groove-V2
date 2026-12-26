package com.groove.music.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import java.io.File

/**
 * Play on headphones, the widget or the lock screen while Groove is closed. Android closes an app that is woken
 * up to play and then doesn't, so with nothing to carry on with Groove isn't woken at all.
 */
@OptIn(UnstableApi::class)
class PlayButtonReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean = canCarryOn(context)

    companion object {
        /** The songs that were on when Groove was last used (see PlaybackController). */
        fun leftFile(context: Context) = File(context.filesDir, "now_playing.json")

        fun canCarryOn(context: Context): Boolean = PlaybackService.hasSongs || leftFile(context).length() > 60L
    }
}
