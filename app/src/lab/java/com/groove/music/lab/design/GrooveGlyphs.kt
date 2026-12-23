package com.groove.music.lab.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Bespoke 24x24 icon family crafted for Groove Pressing:
 * uniform rounded monoline strokes echoing vinyl grooves, tonearms, crates, and acoustic bars.
 */
object GrooveGlyphs {
    private val ink = SolidColor(Color.Black)

    private fun glyph(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.strokePath(
        width: Float = 1.75f,
        alpha: Float = 1f,
        body: PathBuilder.() -> Unit,
    ) {
        path(
            stroke = ink,
            strokeAlpha = alpha,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = body,
        )
    }

    private fun ImageVector.Builder.fillPath(
        alpha: Float = 1f,
        body: PathBuilder.() -> Unit,
    ) {
        path(fill = ink, fillAlpha = alpha, pathBuilder = body)
    }

    // ------------------------------------------------------------------ Navigation Dock
    val HomeIdle: ImageVector by lazy {
        glyph("g_home_idle") {
            strokePath {
                moveTo(3.8f, 10.6f)
                lineTo(12f, 3.8f)
                lineTo(20.2f, 10.6f)
            }
            strokePath {
                moveTo(6.2f, 9.8f)
                verticalLineTo(19.4f)
                curveTo(6.2f, 20.0f, 6.7f, 20.5f, 7.3f, 20.5f)
                horizontalLineTo(16.7f)
                curveTo(17.3f, 20.5f, 17.8f, 20.0f, 17.8f, 19.4f)
                verticalLineTo(9.8f)
            }
            // Turntable spindle center dot
            fillPath {
                moveTo(12f, 14.2f)
                moveToRelative(-1.3f, 0f)
                arcToRelative(1.3f, 1.3f, 0f, true, true, 2.6f, 0f)
                arcToRelative(1.3f, 1.3f, 0f, true, true, -2.6f, 0f)
            }
            strokePath(width = 1.5f) {
                moveTo(12f, 15.5f)
                verticalLineTo(20.2f)
            }
        }
    }

    val HomeActive: ImageVector by lazy {
        glyph("g_home_active") {
            fillPath(alpha = 0.22f) {
                moveTo(12f, 3.8f)
                lineTo(19.2f, 9.8f)
                verticalLineTo(19.4f)
                curveTo(19.2f, 20.0f, 18.7f, 20.5f, 18.1f, 20.5f)
                horizontalLineTo(5.9f)
                curveTo(5.3f, 20.5f, 4.8f, 20.0f, 4.8f, 19.4f)
                verticalLineTo(9.8f)
                close()
            }
            strokePath(width = 1.9f) {
                moveTo(3.5f, 10.6f)
                lineTo(12f, 3.6f)
                lineTo(20.5f, 10.6f)
            }
            strokePath(width = 1.9f) {
                moveTo(6.0f, 9.6f)
                verticalLineTo(19.4f)
                curveTo(6.0f, 20.0f, 6.5f, 20.5f, 7.1f, 20.5f)
                horizontalLineTo(16.9f)
                curveTo(17.5f, 20.5f, 18.0f, 20.0f, 18.0f, 19.4f)
                verticalLineTo(9.6f)
            }
            fillPath {
                moveTo(12f, 14.0f)
                moveToRelative(-1.9f, 0f)
                arcToRelative(1.9f, 1.9f, 0f, true, true, 3.8f, 0f)
                arcToRelative(1.9f, 1.9f, 0f, true, true, -3.8f, 0f)
            }
            strokePath(width = 1.9f) {
                moveTo(12f, 15.8f)
                verticalLineTo(20.4f)
            }
        }
    }

    val SearchIdle: ImageVector by lazy {
        glyph("g_search_idle") {
            strokePath {
                moveTo(10.8f, 4.0f)
                arcToRelative(6.8f, 6.8f, 0f, true, true, -0.01f, 0f)
                close()
            }
            // Inner vinyl groove arc
            strokePath(width = 1.25f, alpha = 0.65f) {
                moveTo(7.8f, 9.5f)
                arcToRelative(3.4f, 3.4f, 0f, false, true, 3.0f, -2.5f)
            }
            strokePath(width = 1.9f) {
                moveTo(15.9f, 15.9f)
                lineTo(20.2f, 20.2f)
            }
        }
    }

    val SearchActive: ImageVector by lazy {
        glyph("g_search_active") {
            fillPath(alpha = 0.22f) {
                moveTo(10.8f, 4.0f)
                arcToRelative(6.8f, 6.8f, 0f, true, true, -0.01f, 0f)
                close()
            }
            strokePath(width = 2.0f) {
                moveTo(10.8f, 4.0f)
                arcToRelative(6.8f, 6.8f, 0f, true, true, -0.01f, 0f)
                close()
            }
            fillPath {
                moveTo(10.8f, 10.8f)
                moveToRelative(-1.5f, 0f)
                arcToRelative(1.5f, 1.5f, 0f, true, true, 3.0f, 0f)
                arcToRelative(1.5f, 1.5f, 0f, true, true, -3.0f, 0f)
            }
            strokePath(width = 2.2f) {
                moveTo(15.8f, 15.8f)
                lineTo(20.4f, 20.4f)
            }
        }
    }

    // Hooks: vertical reel frame with centered play wedge & upper/lower film notches
    val HooksIdle: ImageVector by lazy {
        glyph("g_hooks_idle") {
            strokePath {
                moveTo(6.2f, 4.2f)
                horizontalLineTo(17.8f)
                curveTo(18.9f, 4.2f, 19.6f, 4.9f, 19.6f, 6.0f)
                verticalLineTo(18.0f)
                curveTo(19.6f, 19.1f, 18.9f, 19.8f, 17.8f, 19.8f)
                horizontalLineTo(6.2f)
                curveTo(5.1f, 19.8f, 4.4f, 19.1f, 4.4f, 18.0f)
                verticalLineTo(6.0f)
                curveTo(4.4f, 4.9f, 5.1f, 4.2f, 6.2f, 4.2f)
                close()
            }
            strokePath(width = 1.5f) {
                moveTo(10.2f, 9.2f)
                lineTo(15.2f, 12.0f)
                lineTo(10.2f, 14.8f)
                close()
            }
            strokePath(width = 1.4f, alpha = 0.65f) {
                moveTo(8.0f, 17.0f)
                horizontalLineTo(16.0f)
            }
        }
    }

    val HooksActive: ImageVector by lazy {
        glyph("g_hooks_active") {
            fillPath(alpha = 0.22f) {
                moveTo(6.2f, 4.2f)
                horizontalLineTo(17.8f)
                curveTo(18.9f, 4.2f, 19.6f, 4.9f, 19.6f, 6.0f)
                verticalLineTo(18.0f)
                curveTo(19.6f, 19.1f, 18.9f, 19.8f, 17.8f, 19.8f)
                horizontalLineTo(6.2f)
                curveTo(5.1f, 19.8f, 4.4f, 19.1f, 4.4f, 18.0f)
                verticalLineTo(6.0f)
                curveTo(4.4f, 4.9f, 5.1f, 4.2f, 6.2f, 4.2f)
                close()
            }
            strokePath(width = 1.95f) {
                moveTo(6.2f, 4.2f)
                horizontalLineTo(17.8f)
                curveTo(18.9f, 4.2f, 19.6f, 4.9f, 19.6f, 6.0f)
                verticalLineTo(18.0f)
                curveTo(19.6f, 19.1f, 18.9f, 19.8f, 17.8f, 19.8f)
                horizontalLineTo(6.2f)
                curveTo(5.1f, 19.8f, 4.4f, 19.1f, 4.4f, 18.0f)
                verticalLineTo(6.0f)
                curveTo(4.4f, 4.9f, 5.1f, 4.2f, 6.2f, 4.2f)
                close()
            }
            fillPath {
                moveTo(10.0f, 8.6f)
                lineTo(15.6f, 12.0f)
                lineTo(10.0f, 15.4f)
                close()
            }
        }
    }

    // Library: leaning vinyl record spines in a crate
    val CrateIdle: ImageVector by lazy {
        glyph("g_crate_idle") {
            strokePath {
                moveTo(4.6f, 5.0f)
                verticalLineTo(19.2f)
                moveTo(8.9f, 5.0f)
                verticalLineTo(19.2f)
                moveTo(13.2f, 5.8f)
                lineTo(16.6f, 19.0f)
                moveTo(17.6f, 5.0f)
                lineTo(20.6f, 18.8f)
            }
            strokePath(width = 1.4f, alpha = 0.6f) {
                moveTo(3.4f, 20.6f)
                horizontalLineTo(21.0f)
            }
        }
    }

    val CrateActive: ImageVector by lazy {
        glyph("g_crate_active") {
            fillPath(alpha = 0.25f) {
                moveTo(4.4f, 4.8f)
                horizontalLineTo(8.6f)
                verticalLineTo(19.2f)
                horizontalLineTo(4.4f)
                close()
            }
            strokePath(width = 2.0f) {
                moveTo(4.6f, 4.8f)
                verticalLineTo(19.2f)
                moveTo(8.9f, 4.8f)
                verticalLineTo(19.2f)
                moveTo(13.0f, 5.6f)
                lineTo(16.4f, 19.0f)
                moveTo(17.4f, 4.8f)
                lineTo(20.5f, 18.8f)
            }
            strokePath(width = 1.85f) {
                moveTo(3.4f, 20.6f)
                horizontalLineTo(21.0f)
            }
        }
    }

    // ------------------------------------------------------------------ Signature Back Tonearm Arrow
    val TonearmBack: ImageVector by lazy {
        glyph("g_tonearm_back") {
            strokePath(width = 1.65f) {
                moveTo(14.6f, 5.4f)
                lineTo(8.0f, 12.0f)
                lineTo(14.6f, 18.6f)
            }
        }
    }

    // ------------------------------------------------------------------ Transport
    val Play: ImageVector by lazy {
        glyph("g_play") {
            fillPath {
                moveTo(7.4f, 5.2f)
                curveTo(7.4f, 4.3f, 8.4f, 3.8f, 9.1f, 4.2f)
                lineTo(19.4f, 10.9f)
                curveTo(20.1f, 11.4f, 20.1f, 12.6f, 19.4f, 13.1f)
                lineTo(9.1f, 19.8f)
                curveTo(8.4f, 20.2f, 7.4f, 19.7f, 7.4f, 18.8f)
                close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        glyph("g_pause") {
            fillPath {
                moveTo(6.6f, 4.8f)
                horizontalLineTo(10.0f)
                curveTo(10.5f, 4.8f, 10.9f, 5.2f, 10.9f, 5.7f)
                verticalLineTo(18.3f)
                curveTo(10.9f, 18.8f, 10.5f, 19.2f, 10.0f, 19.2f)
                horizontalLineTo(6.6f)
                curveTo(6.1f, 19.2f, 5.7f, 18.8f, 5.7f, 18.3f)
                verticalLineTo(5.7f)
                curveTo(5.7f, 5.2f, 6.1f, 4.8f, 6.6f, 4.8f)
                close()
                moveTo(14.0f, 4.8f)
                horizontalLineTo(17.4f)
                curveTo(17.9f, 4.8f, 18.3f, 5.2f, 18.3f, 5.7f)
                verticalLineTo(18.3f)
                curveTo(18.3f, 18.8f, 17.9f, 19.2f, 17.4f, 19.2f)
                horizontalLineTo(14.0f)
                curveTo(13.5f, 19.2f, 13.1f, 18.8f, 13.1f, 18.3f)
                verticalLineTo(5.7f)
                curveTo(13.1f, 5.2f, 13.5f, 4.8f, 14.0f, 4.8f)
                close()
            }
        }
    }

    val Next: ImageVector by lazy {
        glyph("g_next") {
            fillPath {
                moveTo(5.4f, 6.2f)
                lineTo(14.6f, 12.0f)
                lineTo(5.4f, 17.8f)
                close()
            }
            strokePath(width = 2.0f) {
                moveTo(17.8f, 6.2f)
                verticalLineTo(17.8f)
            }
        }
    }

    val Prev: ImageVector by lazy {
        glyph("g_prev") {
            fillPath {
                moveTo(18.6f, 6.2f)
                lineTo(9.4f, 12.0f)
                lineTo(18.6f, 17.8f)
                close()
            }
            strokePath(width = 2.0f) {
                moveTo(6.2f, 6.2f)
                verticalLineTo(17.8f)
            }
        }
    }

    val Shuffle: ImageVector by lazy {
        glyph("g_shuffle") {
            strokePath(width = 1.7f) {
                moveTo(3.8f, 7.2f)
                horizontalLineTo(7.4f)
                lineTo(15.6f, 16.8f)
                horizontalLineTo(20.0f)
            }
            strokePath(width = 1.7f) {
                moveTo(3.8f, 16.8f)
                horizontalLineTo(7.4f)
                lineTo(10.0f, 13.8f)
                moveTo(13.8f, 9.5f)
                lineTo(15.6f, 7.2f)
                horizontalLineTo(20.0f)
            }
            strokePath(width = 1.7f) {
                moveTo(18.0f, 5.2f)
                lineTo(20.2f, 7.2f)
                lineTo(18.0f, 9.2f)
                moveTo(18.0f, 14.8f)
                lineTo(20.2f, 16.8f)
                lineTo(18.0f, 18.8f)
            }
        }
    }

    val Repeat: ImageVector by lazy {
        glyph("g_repeat") {
            strokePath(width = 1.7f) {
                moveTo(17.4f, 4.4f)
                lineTo(19.8f, 6.8f)
                lineTo(17.4f, 9.2f)
            }
            strokePath(width = 1.7f) {
                moveTo(4.2f, 11.4f)
                verticalLineTo(9.4f)
                curveTo(4.2f, 7.9f, 5.4f, 6.8f, 6.8f, 6.8f)
                horizontalLineTo(19.4f)
            }
            strokePath(width = 1.7f) {
                moveTo(6.6f, 19.6f)
                lineTo(4.2f, 17.2f)
                lineTo(6.6f, 14.8f)
            }
            strokePath(width = 1.7f) {
                moveTo(19.8f, 12.6f)
                verticalLineTo(14.6f)
                curveTo(19.8f, 16.1f, 18.6f, 17.2f, 17.2f, 17.2f)
                horizontalLineTo(4.6f)
            }
        }
    }

    val RepeatOne: ImageVector by lazy {
        glyph("g_repeat_one") {
            strokePath(width = 1.7f) {
                moveTo(17.4f, 4.4f)
                lineTo(19.8f, 6.8f)
                lineTo(17.4f, 9.2f)
                moveTo(4.2f, 11.2f)
                verticalLineTo(9.4f)
                curveTo(4.2f, 7.9f, 5.4f, 6.8f, 6.8f, 6.8f)
                horizontalLineTo(19.4f)
                moveTo(6.6f, 19.6f)
                lineTo(4.2f, 17.2f)
                lineTo(6.6f, 14.8f)
                moveTo(19.8f, 12.8f)
                verticalLineTo(14.6f)
                curveTo(19.8f, 16.1f, 18.6f, 17.2f, 17.2f, 17.2f)
                horizontalLineTo(4.6f)
            }
            strokePath(width = 1.8f) {
                moveTo(11.3f, 10.6f)
                lineTo(12.5f, 9.6f)
                verticalLineTo(14.6f)
            }
        }
    }

    // ------------------------------------------------------------------ Actions & Utility
    val HeartIdle: ImageVector by lazy {
        glyph("g_heart_idle") {
            strokePath(width = 1.7f) {
                moveTo(12f, 19.4f)
                curveTo(12f, 19.4f, 4.0f, 14.6f, 4.0f, 9.0f)
                curveTo(4.0f, 6.3f, 6.1f, 4.4f, 8.6f, 4.4f)
                curveTo(10.2f, 4.4f, 11.3f, 5.2f, 12.0f, 6.3f)
                curveTo(12.7f, 5.2f, 13.8f, 4.4f, 15.4f, 4.4f)
                curveTo(17.9f, 4.4f, 20.0f, 6.3f, 20.0f, 9.0f)
                curveTo(20.0f, 14.6f, 12.0f, 19.4f, 12.0f, 19.4f)
                close()
            }
        }
    }

    val HeartActive: ImageVector by lazy {
        glyph("g_heart_active") {
            fillPath {
                moveTo(12f, 19.6f)
                curveTo(12f, 19.6f, 3.8f, 14.7f, 3.8f, 8.9f)
                curveTo(3.8f, 6.2f, 6.0f, 4.2f, 8.6f, 4.2f)
                curveTo(10.2f, 4.2f, 11.4f, 5.0f, 12.0f, 6.2f)
                curveTo(12.6f, 5.0f, 13.8f, 4.2f, 15.4f, 4.2f)
                curveTo(18.0f, 4.2f, 20.2f, 6.2f, 20.2f, 8.9f)
                curveTo(20.2f, 14.7f, 12.0f, 19.6f, 12.0f, 19.6f)
                close()
            }
        }
    }

    // Sound Deck: 3 unequal vertical acoustic bars directly matching groove_logo.xml
    val AcousticBars: ImageVector by lazy {
        glyph("g_acoustic_bars") {
            strokePath(width = 2.3f) {
                moveTo(6.4f, 9.6f)
                verticalLineTo(17.8f)
            }
            strokePath(width = 2.3f) {
                moveTo(12.0f, 4.4f)
                verticalLineTo(19.6f)
            }
            strokePath(width = 2.3f) {
                moveTo(17.6f, 7.6f)
                verticalLineTo(18.4f)
            }
        }
    }

    val Lyrics: ImageVector by lazy {
        glyph("g_lyrics") {
            fillPath {
                moveTo(5.6f, 7.2f)
                moveToRelative(-1.5f, 0f)
                arcToRelative(1.5f, 1.5f, 0f, true, true, 3.0f, 0f)
                arcToRelative(1.5f, 1.5f, 0f, true, true, -3.0f, 0f)
            }
            strokePath(width = 1.9f) {
                moveTo(10.0f, 7.2f)
                horizontalLineTo(19.2f)
            }
            strokePath(width = 1.6f, alpha = 0.72f) {
                moveTo(5.4f, 12.2f)
                horizontalLineTo(17.2f)
                moveTo(5.4f, 17.0f)
                horizontalLineTo(13.8f)
            }
        }
    }

    val Queue: ImageVector by lazy {
        glyph("g_queue") {
            strokePath(width = 1.75f) {
                moveTo(4.2f, 6.8f)
                horizontalLineTo(19.8f)
                moveTo(4.2f, 12.0f)
                horizontalLineTo(14.8f)
                moveTo(4.2f, 17.2f)
                horizontalLineTo(12.2f)
            }
            fillPath {
                moveTo(16.8f, 13.0f)
                lineTo(20.6f, 15.6f)
                lineTo(16.8f, 18.2f)
                close()
            }
        }
    }

    // Send: crisp angled vinyl sleeve dart
    val Send: ImageVector by lazy {
        glyph("g_send") {
            strokePath(width = 1.75f) {
                moveTo(20.4f, 4.4f)
                lineTo(3.6f, 10.6f)
                lineTo(10.4f, 13.2f)
                lineTo(13.0f, 20.0f)
                close()
            }
            strokePath(width = 1.5f) {
                moveTo(10.4f, 13.2f)
                lineTo(19.6f, 5.2f)
            }
        }
    }

    val Inbox: ImageVector by lazy {
        glyph("g_inbox") {
            strokePath(width = 1.7f) {
                moveTo(18.0f, 14.8f)
                verticalLineTo(10.4f)
                curveTo(18.0f, 7.1f, 15.3f, 4.4f, 12.0f, 4.4f)
                curveTo(8.7f, 4.4f, 6.0f, 7.1f, 6.0f, 10.4f)
                verticalLineTo(14.8f)
                lineTo(4.2f, 17.2f)
                horizontalLineTo(19.8f)
                close()
            }
            strokePath(width = 1.7f) {
                moveTo(10.2f, 19.6f)
                curveTo(10.6f, 20.4f, 11.2f, 20.8f, 12.0f, 20.8f)
                curveTo(12.8f, 20.8f, 13.4f, 20.4f, 13.8f, 19.6f)
            }
        }
    }

    val Download: ImageVector by lazy {
        glyph("g_download") {
            strokePath(width = 1.75f) {
                moveTo(12f, 4.2f)
                verticalLineTo(15.2f)
                moveTo(7.4f, 11.0f)
                lineTo(12f, 15.6f)
                lineTo(16.6f, 11.0f)
            }
            strokePath(width = 1.75f) {
                moveTo(4.8f, 19.4f)
                horizontalLineTo(19.2f)
            }
        }
    }

    val Downloaded: ImageVector by lazy {
        glyph("g_downloaded") {
            strokePath(width = 1.7f) {
                moveTo(12f, 3.8f)
                arcToRelative(8.2f, 8.2f, 0f, true, true, -0.01f, 0f)
                close()
            }
            strokePath(width = 1.85f) {
                moveTo(8.3f, 12.2f)
                lineTo(10.9f, 14.8f)
                lineTo(15.9f, 9.4f)
            }
        }
    }

    val Spark: ImageVector by lazy {
        glyph("g_spark") {
            fillPath {
                moveTo(12f, 3.0f)
                curveTo(12.7f, 8.2f, 15.8f, 11.3f, 21.0f, 12.0f)
                curveTo(15.8f, 12.7f, 12.7f, 15.8f, 12.0f, 21.0f)
                curveTo(11.3f, 15.8f, 8.2f, 12.7f, 3.0f, 12.0f)
                curveTo(8.2f, 11.3f, 11.3f, 8.2f, 12.0f, 3.0f)
                close()
            }
        }
    }

    val More: ImageVector by lazy {
        glyph("g_more") {
            fillPath {
                moveTo(6.2f, 12.0f); moveToRelative(-1.45f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, 2.9f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, -2.9f, 0f)
                moveTo(12.0f, 12.0f); moveToRelative(-1.45f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, 2.9f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, -2.9f, 0f)
                moveTo(17.8f, 12.0f); moveToRelative(-1.45f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, 2.9f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, -2.9f, 0f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        glyph("g_plus") {
            strokePath(width = 1.9f) {
                moveTo(12f, 5.2f); verticalLineTo(18.8f)
                moveTo(5.2f, 12f); horizontalLineTo(18.8f)
            }
        }
    }

    val Link: ImageVector by lazy {
        glyph("g_link") {
            strokePath(width = 1.7f) {
                moveTo(10.0f, 14.0f)
                lineTo(14.0f, 10.0f)
                moveTo(13.2f, 7.6f)
                lineTo(14.8f, 6.0f)
                curveTo(16.2f, 4.6f, 18.4f, 4.6f, 19.6f, 5.8f)
                curveTo(20.8f, 7.0f, 20.8f, 9.2f, 19.4f, 10.6f)
                lineTo(17.8f, 12.2f)
                moveTo(10.8f, 16.4f)
                lineTo(9.2f, 18.0f)
                curveTo(7.8f, 19.4f, 5.6f, 19.4f, 4.4f, 18.2f)
                curveTo(3.2f, 17.0f, 3.2f, 14.8f, 4.6f, 13.4f)
                lineTo(6.2f, 11.8f)
            }
        }
    }

    val DownChevron: ImageVector by lazy {
        glyph("g_down") {
            strokePath(width = 1.9f) {
                moveTo(6.0f, 9.2f)
                lineTo(12.0f, 15.2f)
                lineTo(18.0f, 9.2f)
            }
        }
    }

    val Close: ImageVector by lazy {
        glyph("g_close") {
            strokePath(width = 1.8f) {
                moveTo(6.4f, 6.4f); lineTo(17.6f, 17.6f)
                moveTo(17.6f, 6.4f); lineTo(6.4f, 17.6f)
            }
        }
    }

    val DialGear: ImageVector by lazy {
        glyph("g_gear") {
            strokePath(width = 1.7f) {
                moveTo(12f, 8.6f)
                arcToRelative(3.4f, 3.4f, 0f, true, true, -0.01f, 0f)
                close()
            }
            strokePath(width = 1.7f) {
                moveTo(12f, 3.4f); verticalLineTo(5.6f)
                moveTo(12f, 18.4f); verticalLineTo(20.6f)
                moveTo(3.4f, 12f); horizontalLineTo(5.6f)
                moveTo(18.4f, 12f); horizontalLineTo(20.6f)
                moveTo(5.9f, 5.9f); lineTo(7.5f, 7.5f)
                moveTo(16.5f, 16.5f); lineTo(18.1f, 18.1f)
                moveTo(18.1f, 5.9f); lineTo(16.5f, 7.5f)
                moveTo(7.5f, 16.5f); lineTo(5.9f, 18.1f)
            }
        }
    }

    val Community: ImageVector by lazy {
        glyph("g_community") {
            strokePath(width = 1.65f) {
                moveTo(9.2f, 4.8f)
                arcToRelative(7.2f, 7.2f, 0f, true, true, -0.01f, 0f)
                close()
                moveTo(14.8f, 4.8f)
                arcToRelative(7.2f, 7.2f, 0f, true, true, -0.01f, 0f)
                close()
            }
            fillPath {
                moveTo(12.0f, 12.0f); moveToRelative(-1.4f, 0f)
                arcToRelative(1.4f, 1.4f, 0f, true, true, 2.8f, 0f)
                arcToRelative(1.4f, 1.4f, 0f, true, true, -2.8f, 0f)
            }
        }
    }

    val Radio: ImageVector by lazy {
        glyph("g_radio") {
            fillPath {
                moveTo(12f, 12f); moveToRelative(-1.7f, 0f)
                arcToRelative(1.7f, 1.7f, 0f, true, true, 3.4f, 0f)
                arcToRelative(1.7f, 1.7f, 0f, true, true, -3.4f, 0f)
            }
            strokePath(width = 1.65f) {
                moveTo(8.3f, 8.3f)
                curveTo(6.3f, 10.3f, 6.3f, 13.7f, 8.3f, 15.7f)
                moveTo(15.7f, 8.3f)
                curveTo(17.7f, 10.3f, 17.7f, 13.7f, 15.7f, 15.7f)
                moveTo(5.6f, 5.6f)
                curveTo(2.1f, 9.1f, 2.1f, 14.9f, 5.6f, 18.4f)
                moveTo(18.4f, 5.6f)
                curveTo(21.9f, 9.1f, 21.9f, 14.9f, 18.4f, 18.4f)
            }
        }
    }

    val Replay: ImageVector by lazy {
        glyph("g_replay") {
            strokePath(width = 1.75f) {
                moveTo(5.4f, 12.0f)
                arcToRelative(6.6f, 6.6f, 0f, true, true, 1.9f, 4.7f)
            }
            strokePath(width = 1.75f) {
                moveTo(3.6f, 8.8f)
                lineTo(5.4f, 12.2f)
                lineTo(8.6f, 10.6f)
            }
        }
    }

    val Dislike: ImageVector by lazy {
        glyph("g_dislike") {
            strokePath(width = 1.65f) {
                moveTo(10.0f, 14.0f)
                lineTo(9.0f, 19.0f)
                curveTo(8.9f, 19.7f, 9.4f, 20.3f, 10.1f, 20.3f)
                curveTo(10.7f, 20.3f, 11.2f, 20.0f, 11.5f, 19.5f)
                lineTo(15.2f, 13.8f)
                verticalLineTo(5.6f)
                horizontalLineTo(7.4f)
                curveTo(6.3f, 5.6f, 5.4f, 6.4f, 5.2f, 7.5f)
                lineTo(4.4f, 11.6f)
                curveTo(4.1f, 12.9f, 5.1f, 14.0f, 6.4f, 14.0f)
                close()
            }
            strokePath(width = 1.65f) {
                moveTo(15.2f, 5.6f)
                horizontalLineTo(18.2f)
                curveTo(19.0f, 5.6f, 19.6f, 6.2f, 19.6f, 7.0f)
                verticalLineTo(12.4f)
                curveTo(19.6f, 13.2f, 19.0f, 13.8f, 18.2f, 13.8f)
                horizontalLineTo(15.2f)
            }
        }
    }

    val Stats: ImageVector by lazy {
        glyph("g_stats") {
            strokePath(width = 2.0f) {
                moveTo(5.8f, 14.2f); verticalLineTo(19.2f)
                moveTo(12.0f, 8.8f); verticalLineTo(19.2f)
                moveTo(18.2f, 4.8f); verticalLineTo(19.2f)
            }
        }
    }
}
