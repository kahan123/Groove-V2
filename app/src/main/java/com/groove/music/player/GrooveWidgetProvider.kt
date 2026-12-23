package com.groove.music.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.groove.music.MainActivity
import com.groove.music.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GrooveWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(
            context = context,
            title = lastTitle,
            artist = lastArtist,
            artworkUrl = lastArtworkUrl,
            isPlaying = lastIsPlaying,
            appWidgetIds = appWidgetIds,
        )
    }

    companion object {
        private var lastTitle: String = "Groove"
        private var lastArtist: String = "Tap to pick a song"
        private var lastArtworkUrl: String? = null
        private var lastIsPlaying: Boolean = false

        fun updateFromPlayback(
            context: Context,
            title: String,
            artist: String,
            artworkUrl: String?,
            isPlaying: Boolean,
        ) {
            lastTitle = title
            lastArtist = artist
            lastArtworkUrl = artworkUrl
            lastIsPlaying = isPlaying

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GrooveWidgetProvider::class.java))
            if (ids.isEmpty()) return

            updateAllWidgets(context, title, artist, artworkUrl, isPlaying, ids)
        }

        private fun updateAllWidgets(
            context: Context,
            title: String,
            artist: String,
            artworkUrl: String?,
            isPlaying: Boolean,
            appWidgetIds: IntArray,
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val views = buildBaseViews(context, title, artist, isPlaying)
            appWidgetIds.forEach { manager.updateAppWidget(it, views) }

            if (!artworkUrl.isNullOrBlank()) {
                CoroutineScope(Dispatchers.IO).launch {
                    val bmp = loadBitmap(context, artworkUrl)
                    if (bmp != null && artworkUrl == lastArtworkUrl) {
                        val updated = buildBaseViews(context, title, artist, isPlaying)
                        updated.setImageViewBitmap(R.id.widget_artwork, bmp)
                        appWidgetIds.forEach { manager.updateAppWidget(it, updated) }
                    }
                }
            }
        }

        private fun buildBaseViews(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.groove_widget)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )

            val launchIntent = Intent(context, MainActivity::class.java)
            val launchPi = PendingIntent.getActivity(
                context,
                10,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widget_root, launchPi)
            views.setOnClickPendingIntent(R.id.widget_play_pause, playPausePi(context))
            views.setOnClickPendingIntent(R.id.widget_next, serviceActionPi(context, PlaybackService.ACTION_WIDGET_NEXT, 12))
            views.setOnClickPendingIntent(R.id.widget_prev, serviceActionPi(context, PlaybackService.ACTION_WIDGET_PREV, 13))
            return views
        }

        /** The same as the button on headphones, so it also works when Groove is closed. */
        private fun playPausePi(context: Context): PendingIntent {
            val press = Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(context, androidx.media3.session.MediaButtonReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            return PendingIntent.getBroadcast(context, 11, press, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun serviceActionPi(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, PlaybackService::class.java).apply { this.action = action }
            return PendingIntent.getService(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        private suspend fun loadBitmap(context: Context, url: String): Bitmap? = runCatching {
            val loader = ImageLoader.Builder(context).build()
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(192)
                .allowHardware(false)
                .build()
            (loader.execute(req) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }
}
