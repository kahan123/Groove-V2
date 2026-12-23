package com.groove.music.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/*
 * Porcelain playlist covers. A cover is a tiny recipe, "groove-cover:<motif>:<tone>:<seed>", saved
 * as the playlist's artwork and drawn the same way as on Windows (src/ui/cover.tsx): a glazed
 * ground with a motif painted in one tone.
 */

fun isGrooveCover(url: String?): Boolean = url?.startsWith("groove-cover:") == true

private class Tone(val ground: Color, val paint: Color, val wash: Color)

private val TONES = mapOf(
    "rose" to Tone(Color(0xFFF6EFEA), Color(0xFFB4232C), Color(0xFFEBC3BE)),
    "ember" to Tone(Color(0xFFF6ECE3), Color(0xFFC2410C), Color(0xFFF0C9A6)),
    "gold" to Tone(Color(0xFFF6F0E2), Color(0xFF9A5B07), Color(0xFFE8D29A)),
    "sage" to Tone(Color(0xFFEEF1EA), Color(0xFF3F6045), Color(0xFFBFD0B6)),
    "sea" to Tone(Color(0xFFECF1F3), Color(0xFF1F4E6B), Color(0xFFAFC9D8)),
    "dusk" to Tone(Color(0xFFF0ECF2), Color(0xFF57367A), Color(0xFFD0BEDF)),
    "ink" to Tone(Color(0xFFF3F1EE), Color(0xFF1F1D1B), Color(0xFFC4BEB6)),
)

val COVER_MOTIFS = listOf("waves", "sun", "moon", "rain", "stars", "petals", "rings", "hills", "grid", "flame")
val COVER_TONE_NAMES = TONES.keys.toList()

/** A cover recipe picked from some text (for AI playlists saved without asking). */
fun coverFor(text: String): String {
    var h = 2166136261L.toInt()
    for (ch in text) h = (h xor ch.code) * 16777619
    val u = h.toLong() and 0xffffffffL
    return "groove-cover:${COVER_MOTIFS[(u % COVER_MOTIFS.size).toInt()]}:${COVER_TONE_NAMES[((u ushr 8) % COVER_TONE_NAMES.size).toInt()]}:${1 + (u % 9999)}"
}

/** Same sequence as the Windows app's generator (mulberry32). */
internal class CoverRng(seed: Int) {
    private var a = if (seed == 0) 1 else seed
    fun next(): Float {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL).toFloat() / 4294967296f
    }
}

@Composable
fun PorcelainCover(recipe: String, modifier: Modifier = Modifier) {
    val parts = recipe.split(':')
    val motif = parts.getOrNull(1) ?: "rings"
    val tone = TONES[parts.getOrNull(2)] ?: TONES.getValue("rose")
    val seed = parts.getOrNull(3)?.toIntOrNull() ?: 1
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(tone.ground)
            val s = max(size.width, size.height) / 100f
            withTransform({
                translate((size.width - 100f * s) / 2f, (size.height - 100f * s) / 2f)
                scale(s, s, Offset.Zero)
            }) {
                drawMotif(motif, CoverRng(seed), tone)
                drawRoundRect(tone.paint.copy(alpha = 0.55f), Offset(3f, 3f), Size(94f, 94f), CornerRadius(6f), style = Stroke(0.8f))
            }
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(size.width * 0.22f, size.height * 0.12f),
                    radius = max(size.width, size.height) * 0.75f,
                ),
            )
        }
    }
}

private fun DrawScope.drawMotif(motif: String, r: CoverRng, t: Tone) {
    val paint = t.paint
    val wash = t.wash
    fun stroke(w: Float) = Stroke(w, cap = StrokeCap.Round)
    when (motif) {
        "waves" -> {
            val rad = 9 + r.next() * 4
            var row = 0
            while (row * rad * 0.9f < 120) {
                val y = 100 - row * rad * 0.9f
                val off = if (row % 2 == 1) rad else 0f
                var x = -rad + off
                while (x < 112) {
                    for (k in 0 until 3) {
                        val rr = rad - k * 3
                        if (rr <= 0) continue
                        val tl = Offset(x - rr, y - rr)
                        if (k == 0) drawArc(wash, 180f, 180f, true, tl, Size(rr * 2, rr * 2))
                        drawArc(paint, 180f, 180f, false, tl, Size(rr * 2, rr * 2), style = stroke(1.2f))
                    }
                    x += rad * 2
                }
                row++
            }
        }
        "sun" -> {
            val cx = 50 + (r.next() - 0.5f) * 16
            val cy = 56 + (r.next() - 0.5f) * 16
            val rays = 16 + floor(r.next() * 10).toInt()
            for (i in 0 until rays) {
                val a = (i.toFloat() / rays) * Math.PI.toFloat() * 2
                val outer = 32f + (i % 2) * 8
                drawLine(paint, Offset(cx + cos(a) * 22, cy + sin(a) * 22), Offset(cx + cos(a) * outer, cy + sin(a) * outer), 1.6f, StrokeCap.Round)
            }
            drawCircle(wash, 18f, Offset(cx, cy))
            drawCircle(paint, 18f, Offset(cx, cy), style = stroke(1.6f))
            drawCircle(paint, 11f, Offset(cx, cy), style = stroke(1.2f))
        }
        "moon" -> {
            val cx = 46 + r.next() * 12
            drawCircle(paint, 22f, Offset(cx, 44f))
            drawCircle(t.ground, 20f, Offset(cx + 9, 38f))
            repeat(14) {
                val sx = r.next() * 100
                val sy = 60 + r.next() * 38
                val sr = 0.6f + r.next() * 1.3f
                val op = 0.5f + r.next() * 0.5f
                drawCircle(paint.copy(alpha = op), sr, Offset(sx, sy))
            }
            for (i in 0 until 3) {
                val base = 82f + i * 6
                val path = Path().apply {
                    moveTo(0f, base)
                    quadraticTo(50f, 74f + i * 6 + r.next() * 6, 100f, base)
                }
                drawPath(path, paint.copy(alpha = 0.7f), style = stroke(1f))
            }
        }
        "rain" -> {
            val n = 46 + floor(r.next() * 20).toInt()
            repeat(n) {
                val x = r.next() * 110 - 5
                val y = r.next() * 100
                val len = 6 + r.next() * 10
                val op = 0.45f + r.next() * 0.55f
                drawLine(paint.copy(alpha = op), Offset(x, y), Offset(x - len * 0.3f, y + len), 1.1f, StrokeCap.Round)
            }
            for (i in 0 until 4) {
                val cx = 15 + r.next() * 70
                val cy = 86 + r.next() * 10
                val rx = 6f + i * 3
                val ry = 1.6f + i * 0.6f
                drawOval(paint, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), style = stroke(0.9f))
            }
        }
        "stars" -> {
            val n = 10 + floor(r.next() * 8).toInt()
            for (i in 0 until n) {
                val x = 8 + r.next() * 84
                val y = 8 + r.next() * 84
                val k = 2.5f + r.next() * 6
                val path = Path().apply {
                    moveTo(x, y - k)
                    quadraticTo(x, y, x + k, y)
                    quadraticTo(x, y, x, y + k)
                    quadraticTo(x, y, x - k, y)
                    quadraticTo(x, y, x, y - k)
                    close()
                }
                drawPath(path, if (i % 3 != 0) paint else wash)
                drawPath(path, paint, style = stroke(0.6f))
            }
        }
        "petals" -> {
            val cx = 50f
            val cy = 52f
            val n = 6 + floor(r.next() * 5).toInt()
            for (ring in 0 until 2) {
                for (i in 0 until n) {
                    val a = (i.toFloat() / n) * 360f + ring * (180f / n)
                    val len = if (ring == 1) 22f else 34f
                    rotate(a, Offset(cx, cy)) {
                        val tl = Offset(cx - len / 4, cy - len / 2 - 4 - len / 2)
                        val sz = Size(len / 2, len)
                        drawOval(if (ring == 1) paint.copy(alpha = 0.85f) else wash, tl, sz)
                        drawOval(paint, tl, sz, style = stroke(1.1f))
                    }
                }
            }
            drawCircle(t.ground, 5f, Offset(cx, cy))
            drawCircle(paint, 5f, Offset(cx, cy), style = stroke(1.2f))
        }
        "hills" -> {
            for (i in 0 until 6) {
                val y = 40f + i * 11
                val a = 8 + r.next() * 10
                val path = Path().apply {
                    moveTo(-5f, y)
                    cubicTo(25f, y - a, 45f, y + a, 70f, y - a / 2)
                    cubicTo(95f, y - 2 * a, 105f, y, 105f, y)
                    lineTo(105f, 105f)
                    lineTo(-5f, 105f)
                    close()
                }
                drawPath(path, if (i % 2 == 1) wash else t.ground)
                drawPath(path, paint, style = stroke(1.2f))
            }
            drawCircle(paint, 8f, Offset(70 + r.next() * 15, 24f))
        }
        "grid" -> {
            val step = 12 + floor(r.next() * 5).toInt()
            var y = step / 2f
            while (y < 104) {
                var x = step / 2f
                while (x < 104) {
                    val k = step * 0.36f
                    val path = Path().apply {
                        moveTo(x, y - k)
                        lineTo(x + k, y)
                        lineTo(x, y + k)
                        lineTo(x - k, y)
                        close()
                    }
                    if ((x + y) % (step * 2f) < step) drawPath(path, wash)
                    drawPath(path, paint, style = stroke(1f))
                    x += step
                }
                y += step
            }
        }
        "flame" -> {
            for (i in 0 until 5) {
                val x = 18f + i * 16 + (r.next() - 0.5f) * 6
                val h = 30 + r.next() * 34
                val path = Path().apply {
                    moveTo(x, 92f)
                    cubicTo(x - 12, 92 - h * 0.4f, x - 4, 92 - h * 0.7f, x, 92 - h)
                    cubicTo(x + 6, 92 - h * 0.65f, x + 12, 92 - h * 0.4f, x, 92f)
                    close()
                }
                drawPath(path, if (i % 2 == 1) paint else wash)
                drawPath(path, paint, style = stroke(1.2f))
            }
        }
        else -> {
            val cx = 35 + r.next() * 30
            val cy = 35 + r.next() * 30
            for (i in 0 until 9) {
                val rad = 6f + i * 7
                if (i == 0) drawCircle(paint, rad, Offset(cx, cy))
                drawCircle(paint, rad, Offset(cx, cy), style = stroke(if (i % 3 == 0) 2.2f else 1f))
            }
        }
    }
}
