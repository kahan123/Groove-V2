package com.groove.music.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import coil3.SingletonImageLoader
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
        recall(context)
        updateAllWidgets(
            context = context,
            title = lastTitle,
            artist = lastArtist,
            artworkUrl = lastArtworkUrl,
            isPlaying = lastIsPlaying,
            appWidgetIds = appWidgetIds,
        )
    }

    /** Resized: another layout may fit better. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
        onUpdate(context, manager, intArrayOf(id))
    }

    companion object {
        /** From this height on the cover fills the widget. */
        private const val TALL_DP = 96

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
            shelf(context).edit().putString("title", title).putString("artist", artist).putString("art", artworkUrl).apply()

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GrooveWidgetProvider::class.java))
            if (ids.isEmpty()) return

            updateAllWidgets(context, title, artist, artworkUrl, isPlaying, ids)
        }

        private fun shelf(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

        /** After a restart the widget still shows the last song instead of starting empty. */
        private fun recall(context: Context) {
            if (lastArtworkUrl != null || lastIsPlaying) return
            val s = shelf(context)
            lastTitle = s.getString("title", null) ?: return
            lastArtist = s.getString("artist", null).orEmpty()
            lastArtworkUrl = s.getString("art", null)
        }

        /** Android 12 picks the layout by the widget's size itself; before that it is chosen here. */
        private fun fitting(context: Context, manager: AppWidgetManager, id: Int, title: String, artist: String, isPlaying: Boolean, art: Bitmap?): RemoteViews {
            fun of(layout: Int) = buildBaseViews(context, layout, title, artist, isPlaying).apply { if (art != null) setImageViewBitmap(R.id.widget_artwork, art) }
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                return RemoteViews(mapOf(android.util.SizeF(150f, 40f) to of(R.layout.groove_widget), android.util.SizeF(150f, TALL_DP.toFloat()) to of(R.layout.groove_widget_tall)))
            }
            val high = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            return of(if (high >= TALL_DP) R.layout.groove_widget_tall else R.layout.groove_widget)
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
            if (artworkUrl.isNullOrBlank()) appWidgetIds.forEach { com.groove.music.Guard.quietly { manager.updateAppWidget(it, fitting(context, manager, it, title, artist, isPlaying, null)) } }

            if (!artworkUrl.isNullOrBlank()) {
                CoroutineScope(Dispatchers.IO + com.groove.music.Guard.handler).launch {
                    val bmp = loadBitmap(context, artworkUrl)
                    if (artworkUrl == lastArtworkUrl) appWidgetIds.forEach { com.groove.music.Guard.quietly { manager.updateAppWidget(it, fitting(context, manager, it, title, artist, lastIsPlaying, bmp)) } }
                }
            }
        }

        private fun buildBaseViews(
            context: Context,
            layout: Int,
            title: String,
            artist: String,
            isPlaying: Boolean,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, layout)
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
            // With nothing to carry on with, play opens Groove so you can pick something.
            views.setOnClickPendingIntent(R.id.widget_play_pause, if (isPlaying || PlayButtonReceiver.canCarryOn(context)) playPausePi(context) else launchPi)
            views.setOnClickPendingIntent(R.id.widget_next, serviceActionPi(context, PlaybackService.ACTION_WIDGET_NEXT, 12))
            views.setOnClickPendingIntent(R.id.widget_prev, serviceActionPi(context, PlaybackService.ACTION_WIDGET_PREV, 13))
            return views
        }

        /** The same as the button on headphones, so it also works when Groove is closed. */
        private fun playPausePi(context: Context): PendingIntent {
            val press = Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(context, PlayButtonReceiver::class.java))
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
            // A new loader for every song would each keep listening to the network, until Android allows no more.
            val loader = SingletonImageLoader.get(context)
            val req = ImageRequest.Builder(context)
                .data(url.replace(Regex("=w\\d+-h\\d+"), "=w420-h420"))
                .size(420)
                .allowHardware(false)
                .build()
            (loader.execute(req) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }
}
