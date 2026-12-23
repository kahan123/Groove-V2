package com.groove.music.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.groove.music.domain.model.AmbientPalette
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AmbientPaletteExtractor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
) {
    private val imageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
        }
        .build()

    suspend fun extractFromUrl(artworkUrl: String?): AmbientPalette = withContext(Dispatchers.IO) {
        if (artworkUrl.isNullOrBlank()) return@withContext AmbientPalette.Default

        runCatching {
            val request = ImageRequest.Builder(context)
                .data(artworkUrl)
                .size(128)
                .allowHardware(false)
                .build()

            val result = imageLoader.execute(request)
            val bitmap: Bitmap = (result as? SuccessResult)?.image?.toBitmap()
                ?: return@withContext AmbientPalette.Default

            val palette = Palette.from(bitmap)
                .maximumColorCount(16)
                .generate()

            val default = AmbientPalette.Default
            val dominant = palette.getDominantColor(default.dominantArgb.toInt())
            val rawVibrant = palette.getLightVibrantColor(
                palette.getVibrantColor(default.vibrantArgb.toInt())
            )
            // Guarantee high contrast against OLED black backgrounds (#040406)
            val safeVibrant = ensureReadableAccent(rawVibrant)
            val muted = palette.getMutedColor(default.mutedArgb.toInt())
            val darkVibrant = palette.getDarkVibrantColor(
                palette.getDarkMutedColor(default.darkVibrantArgb.toInt())
            )

            AmbientPalette(
                dominantArgb = (dominant.toLong() and 0xFFFFFFFFL),
                vibrantArgb = (safeVibrant.toLong() and 0xFFFFFFFFL),
                mutedArgb = (muted.toLong() and 0xFFFFFFFFL),
                darkVibrantArgb = (darkVibrant.toLong() and 0xFFFFFFFFL),
            )
        }.getOrDefault(AmbientPalette.Default)
    }

    private fun ensureReadableAccent(colorInt: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(colorInt, hsl)
        hsl[1] = hsl[1].coerceAtLeast(0.58f)
        hsl[2] = hsl[2].coerceIn(0.56f, 0.74f)
        return ColorUtils.HSLToColor(hsl) or Color.BLACK
    }
}
