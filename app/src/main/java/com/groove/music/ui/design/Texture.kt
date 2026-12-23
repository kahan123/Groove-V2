package com.groove.music.ui.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.groove.music.R
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Surface textures, as chosen in the colour lab. Each group of surfaces carries its own material
 * and strength; tiles are neutral (white specks = raised, dark = recessed) so they take the
 * palette's colour. Nothing animates and tiles are decoded once, so the cost is one extra bitmap
 * fill per surface.
 */
enum class Surface { Ground, Card, Art, Button, Bar }

/** How a material tile is drawn on one group of surfaces. */
@Immutable
class SurfaceTexture(val brush: ShaderBrush, val alpha: Float)

@Immutable
class GrooveFinish(private val layers: Map<Surface, SurfaceTexture>, val glassBars: Boolean) {
    operator fun get(surface: Surface): SurfaceTexture? = layers[surface]

    companion object {
        val None = GrooveFinish(emptyMap(), glassBars = false)
    }
}

val LocalFinish = staticCompositionLocalOf { GrooveFinish.None }

/** Set around the floating bars (mini player, tab bar) when they should frost what scrolls under them. */
val LocalGlass = staticCompositionLocalOf<HazeState?> { null }

/** A seamless tile, scaled so one tile covers [tileDp] on screen. */
private class TileBrush(private val bitmap: Bitmap, private val scale: Float) : ShaderBrush() {
    override fun createShader(size: Size): Shader =
        BitmapShader(bitmap, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        }
}

/**
 * One group's material. [strength] is the lab's 0..1 slider; [scanned] materials are toned down a
 * little at night like the lab does. Tile sizes are the lab's CSS pixels × 1.38 (its phone frame
 * is 282 px wide, a phone is about 390 dp).
 */
private data class Material(
    @param:DrawableRes val dark: Int,
    @param:DrawableRes val light: Int,
    val tileDp: Float,
    val strength: Float,
    val scanned: Boolean,
)

/**
 * The user's pick (2026-12-13): stoneware background, fine leather 9 % on cards, linen 100 % on
 * buttons, film grain 9 % on bars, frosted glass. The background was 68 % in the lab; the user
 * then asked for it subtle (25 %), then a bit more subtle again, so it sits at 12 %.
 */
private object Pick {
    val ground = Material(R.drawable.tex_stoneware_dark, R.drawable.tex_stoneware_light, 304f, 0.12f, scanned = false)
    val card = Material(R.drawable.tex_leather, R.drawable.tex_leather, 277f, 0.09f, scanned = true)
    val button = Material(R.drawable.tex_linen, R.drawable.tex_linen, 180f, 1.00f, scanned = true)
    val bar = Material(R.drawable.tex_grain_dark, R.drawable.tex_grain_light, 304f, 0.09f, scanned = false)
    const val glassBars = true
}

/** Same curve as the lab: a floor, then linear in strength, then a per-surface weight. */
private fun opacity(m: Material, dark: Boolean, weight: Float): Float {
    if (m.strength <= 0f) return 0f
    val night = if (m.scanned) (if (dark) 0.9f else 0.75f) else 1f
    return ((0.05f + 0.7f * m.strength) * night * weight).coerceIn(0f, 1f)
}

/** Loads the chosen tiles off the main thread; until they arrive surfaces are drawn plain. */
@Composable
fun rememberGrooveFinish(dark: Boolean): GrooveFinish {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val finish by produceState(GrooveFinish.None, dark, density) {
        value = withContext(Dispatchers.IO) {
            // Porcelain, lacquer and glass are smooth: no tiles. Set strengths in [Pick] to bring one back.
            val layers = emptyMap<Surface, SurfaceTexture>()
            GrooveFinish(layers, Pick.glassBars)
        }
    }
    return finish
}

/** Paints this group's texture over the node's background, under its content. */
fun Modifier.texture(surface: Surface, shape: Shape): Modifier = composed {
    val t = LocalFinish.current[surface] ?: return@composed this
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { drawOutline(outline, t.brush, alpha = t.alpha) }
    }
}

/** Paints this group's texture on top of the node's content (album art: a printed-sleeve feel). */
fun Modifier.textureOver(surface: Surface, shape: Shape): Modifier = composed {
    val t = LocalFinish.current[surface] ?: return@composed this
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawWithContent {
            drawContent()
            drawOutline(outline, t.brush, alpha = t.alpha)
        }
    }
}
