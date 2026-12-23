package com.groove.music.ui.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min

/*
 * The light in the room. One lamp, from the top left, the colour of the cover you're on: a few soft
 * copies of the picture turning slowly through each other, brighter with the bass. In the app it's a
 * pool behind the page; in the player it fills the screen. It also shifts a little as you tilt the phone.
 */

internal const val STAGE_LIGHT = """
uniform shader a;
uniform shader b;
uniform float2 size;
uniform float2 lamp;
uniform float blend;
uniform float t;
uniform float beat;
uniform float full;
uniform float day;
uniform float life;

float2 turn(float2 p, float r) { float c = cos(r); float s = sin(r); return float2(c * p.x - s * p.y, s * p.x + c * p.y); }

float3 pick(float2 p) {
  float2 q = p * 64.0;
  return mix(a.eval(q).rgb, b.eval(q).rgb, blend);
}

float3 flow(float2 p) {
  float r = length(p);
  float2 q1 = turn(p, t * 0.10 + r * 1.5) + 0.10 * float2(sin(t * 0.21 + p.y * 3.6), cos(t * 0.17 + p.x * 3.1));
  float2 q2 = turn(p - float2(0.22, 0.12), 2.2 - t * 0.07 - r * 1.1) + 0.08 * float2(cos(t * 0.13 + p.x * 2.7), sin(t * 0.19 + p.y * 4.1));
  float2 q3 = turn(p + float2(0.30, -0.20), 4.1 + t * 0.05);
  float3 c1 = pick(0.5 + q1 * 0.44);
  float3 c2 = pick(0.5 + q2 * 0.36);
  float3 c3 = pick(0.5 + q3 * 0.30);
  float m = 0.5 + 0.5 * sin(p.x * 2.6 + p.y * 2.1 + t * 0.13);
  float n = 0.5 + 0.5 * sin(p.x * 1.3 - p.y * 3.1 - t * 0.11);
  return mix(mix(c1, c2, smoothstep(0.15, 0.85, m)), c3, 0.55 * smoothstep(0.35, 1.0, n));
}

float hash(float2 p) {
  float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
  q += dot(q, q.yzx + 33.33);
  return fract((q.x + q.y) * q.z);
}

half4 main(float2 xy) {
  float2 uv = xy / size;
  float aspect = size.x / size.y;
  float2 p = (uv - 0.5) * float2(aspect, 1.0);
  float3 c = flow(p);
  float2 at = float2(0.20, -0.06) + lamp * float2(0.34, 0.16);
  float2 d = (uv - at) * float2(aspect * 1.5, 1.0);
  float pool = 0.62 * exp(-dot(d, d) * 3.0) + 0.16 * life * exp(-pow((1.02 - uv.y) * 5.0, 2.0));
  float2 e = (uv - float2(0.42, 0.34) - lamp * float2(0.22, 0.10)) * float2(aspect * 1.35, 1.0);
  float fill = (0.20 + 0.92 * exp(-dot(e, e) * 2.4)) * mix(1.0, 0.5, smoothstep(0.35, 1.05, uv.y));
  float k = mix(pool, fill, full);
  k *= 0.80 + 0.20 * life + 0.34 * beat * life;
  float3 deep = mix(c, c * c * 2.1, 0.55);
  float g = dot(deep, float3(0.299, 0.587, 0.114));
  deep = mix(float3(g), deep, 1.2);
  float grain = (hash(xy + fract(t) * 61.0) - 0.5) / 150.0;
  if (day > 0.5) {
    float w = clamp(k * 0.75, 0.0, 0.82);
    return half4(half3(clamp(mix(float3(1.0), c, 0.5), 0.0, 1.0) * w), half(w));
  }
  float y = max(0.001, dot(max(deep, float3(0.0)), float3(0.299, 0.587, 0.114)) * k);
  deep = max(deep, float3(0.0)) * inversesqrt(1.0 + (y / 0.40) * (y / 0.40)) + grain;
  k = clamp(k, 0.0, 1.0);
  return half4(half3(clamp(deep, 0.0, 1.0) * k * 0.82), half(k * mix(0.45, 0.9, full)));
}
"""

private const val SIDE = 64

/** Which way the phone is tilted: x and y from about -1 to 1, at rest wherever you were holding it. */
val LocalLamp = staticCompositionLocalOf<State<Offset>> { mutableStateOf(Offset.Zero) }

/**
 * Follows the phone's tilt. The middle drifts to however you're holding it, so lying in bed or sitting
 * up both rest at zero. Off with reduced motion, and while the app isn't on screen.
 */
@Composable
fun rememberLamp(): State<Offset> {
    val out = remember { mutableStateOf(Offset.Zero) }
    val context = LocalContext.current
    val reduced = rememberReducedMotion()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(reduced, owner) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (reduced || sm == null || sensor == null) return@DisposableEffect onDispose { }
        var rest: Offset? = null
        var now = Offset.Zero
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                val g = Offset(-e.values[0] / 9.81f, e.values[1] / 9.81f)
                val r = rest ?: g
                rest = r + (g - r) * 0.006f
                val want = Offset(((g.x - r.x) * 2.1f).coerceIn(-1f, 1f), ((g.y - r.y) * 2.1f).coerceIn(-1f, 1f))
                now += (want - now) * 0.14f
                // Redraw only for a change you could see, so a phone on a table costs nothing.
                if (abs(now.x - out.value.x) + abs(now.y - out.value.y) > 0.012f) out.value = now
            }
        }
        val watch = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) sm.registerListener(listener, sensor, 33_000)
            if (event == Lifecycle.Event.ON_PAUSE) sm.unregisterListener(listener)
        }
        owner.lifecycle.addObserver(watch)
        onDispose {
            owner.lifecycle.removeObserver(watch)
            sm.unregisterListener(listener)
        }
    }
    return out
}

/** Groove's own oxblood, for when nothing is playing. */
private fun ownSwatch(): IntArray = IntArray(SIDE * SIDE) { i ->
    val x = i % SIDE
    val y = i / SIDE
    var r = 42f; var g = 8f; var b = 5f
    fun lamp(cx: Float, cy: Float, rad: Float, cr: Int, cg: Int, cb: Int) {
        val d = kotlin.math.hypot(x - cx, y - cy) / rad
        val k = (1f - d).coerceIn(0f, 1f)
        r += (cr - r) * k; g += (cg - g) * k; b += (cb - b) * k
    }
    lamp(16f, 14f, 40f, 0xC3, 0x23, 0x1A); lamp(52f, 44f, 34f, 0x7A, 0x14, 0x0D); lamp(30f, 60f, 26f, 0xEF, 0x4A, 0x3A); lamp(58f, 6f, 22f, 0x1A, 0x14, 0x12)
    (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
}

/** Softens, enriches and, for dark covers, lifts the picture so it can light a room. Pure, so it can be tested. */
internal fun roomColours(src: IntArray, side: Int): IntArray {
    val n = side * side
    val ch = Array(3) { c -> FloatArray(n) { ((src[it] shr (16 - 8 * c)) and 0xFF) / 255f } }
    val tmp = FloatArray(n)
    val rad = 4
    // Three box blurs each way are as good as a Gaussian.
    for (c in ch) repeat(3) {
        for (y in 0 until side) for (x in 0 until side) {
            var s = 0f
            for (k in -rad..rad) s += c[y * side + (x + k).coerceIn(0, side - 1)]
            tmp[y * side + x] = s / (2 * rad + 1)
        }
        for (y in 0 until side) for (x in 0 until side) {
            var s = 0f
            for (k in -rad..rad) s += tmp[(y + k).coerceIn(0, side - 1) * side + x]
            c[y * side + x] = s / (2 * rad + 1)
        }
    }
    var lum = 0f
    for (i in 0 until n) lum += 0.3f * ch[0][i] + 0.59f * ch[1][i] + 0.11f * ch[2][i]
    lum /= n
    val lift = if (lum < 0.34f) min(3.2f, 0.34f / lum.coerceAtLeast(0.03f)) else 1f
    return IntArray(n) { i ->
        val y = 0.3f * ch[0][i] + 0.59f * ch[1][i] + 0.11f * ch[2][i]
        var out = 0xFF
        for (c in 0..2) out = (out shl 8) or (((y + (ch[c][i] - y) * 1.6f) * lift).coerceIn(0f, 1f) * 255f).toInt()
        out
    }
}

private suspend fun swatchFor(context: Context, url: String?): Bitmap = withContext(Dispatchers.Default) {
    val px = runCatching {
        if (url.isNullOrBlank() || isGrooveCover(url)) return@runCatching null
        val req = ImageRequest.Builder(context).data(url).size(160).allowHardware(false).build()
        val bmp = SingletonImageLoader.get(context).execute(req).image?.toBitmap() ?: return@runCatching null
        val small = Bitmap.createScaledBitmap(bmp, SIDE, SIDE, true)
        IntArray(SIDE * SIDE).also { small.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
    }.getOrNull()
    Bitmap.createBitmap(roomColoursOrOwn(px), SIDE, SIDE, Bitmap.Config.ARGB_8888)
}

private fun roomColoursOrOwn(px: IntArray?): IntArray = if (px == null) ownSwatch() else roomColours(px, SIDE)

/**
 * [full] lights the whole screen (the player); otherwise it's a pool behind the page.
 * [level] is how loud the bass is right now, 0..1. It's read while drawing, never while composing.
 */
@Composable
fun StageLight(url: String?, modifier: Modifier = Modifier, full: Boolean = false, playing: Boolean = false, fallback: List<Color> = emptyList(), level: () -> Float = { 0f }) {
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(STAGE_LIGHT) }.getOrNull() else null }
    if (shader == null || Build.VERSION.SDK_INT < 33) {
        KilnGlow(fallback, modifier, energy = if (playing) level() else 0f, intensity = if (full) 1.5f else 1f)
        return
    }
    Lit(shader, url, modifier, full, playing, level)
}

@RequiresApi(33)
@Composable
private fun Lit(shader: RuntimeShader, url: String?, modifier: Modifier, full: Boolean, playing: Boolean, level: () -> Float) {
    val context = LocalContext.current.applicationContext
    val lamp = LocalLamp.current
    val day = if (groove.isDark) 0f else 1f
    val reduced = rememberReducedMotion()
    val life by animateFloatAsState(if (playing) 1f else 0f, spring(1f, 6f), label = "life")
    val lifeNow by rememberUpdatedState(life)
    val levelNow by rememberUpdatedState(level)
    val blend = remember { Animatable(0f) }
    var ready by remember { mutableStateOf(false) }
    var clock by remember { mutableFloatStateOf(40f) }
    var beat by remember { mutableFloatStateOf(0f) }

    fun put(name: String, bmp: Bitmap) = shader.setInputShader(
        name,
        BitmapShader(bmp, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR },
    )
    LaunchedEffect(url) {
        val bmp = swatchFor(context, url)
        if (!ready) {
            put("a", bmp); put("b", bmp)
            ready = true
        } else {
            val toB = blend.value < 0.5f
            put(if (toB) "b" else "a", bmp)
            blend.animateTo(if (toB) 1f else 0f, spring(1f, 9f))
        }
    }
    // It turns only while music plays, 30 times a second: plenty for light, easy on the battery.
    LaunchedEffect(playing, reduced) {
        if (reduced) return@LaunchedEffect
        var last = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                val dt = (now - last) / 1e9f
                if (dt >= 0.031f) {
                    last = now
                    val want = if (playing) levelNow().coerceIn(0f, 1f) else 0f
                    beat += (want - beat) * (if (want > beat) 0.5f else 0.14f)
                    clock += dt.coerceAtMost(0.1f) * lifeNow * (0.6f + beat)
                }
            }
            if (!playing && lifeNow < 0.01f) break
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopStart) {
        // Drawn small and stretched: the picture has no edges to lose, and it costs a thirty-sixth.
        val shrink = 6f
        Box(
            Modifier
                .requiredSize(maxWidth / shrink, maxHeight / shrink)
                .graphicsLayer {
                    scaleX = shrink; scaleY = shrink
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                    compositingStrategy = CompositingStrategy.Offscreen
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (!ready) return@Canvas
                shader.setFloatUniform("size", size.width, size.height)
                shader.setFloatUniform("lamp", lamp.value.x, lamp.value.y)
                shader.setFloatUniform("blend", blend.value.coerceIn(0f, 1f))
                shader.setFloatUniform("t", clock)
                shader.setFloatUniform("beat", beat)
                shader.setFloatUniform("full", if (full) 1f else 0f)
                shader.setFloatUniform("day", day)
                shader.setFloatUniform("life", life)
                drawRect(ShaderBrush(shader))
            }
        }
    }
}
