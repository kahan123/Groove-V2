package com.groove.music.ui.design

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/** The five clay materials of the system sheet. */
enum class Clay {
    /** Cards: music and content (tiles, panels, album cards). */
    Satin,
    /** Floating bars: mini player, tab bar, the player's action bar. Frosted when glass is on. */
    Bar,
    /** Secondary pills, knobs, tiles. */
    Cream,
    /** Selected / chosen (cream in Mocha Night). */
    Mocha,
    /** The one primary action. */
    Bronze,
    /** Inputs, grooves, rails: carved in, no drop shadow. */
    Well,
    /** Things that open over content (menus, dialogs): the same look, but you can't see through it. */
    Sheet,
}

object Radii {
    val Thumb = RoundedCornerShape(12.dp)
    val Input = RoundedCornerShape(16.dp)
    val Tile = RoundedCornerShape(20.dp)
    val Card = RoundedCornerShape(24.dp)
    val Sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val Pill = RoundedCornerShape(percent = 50)
    val Circle = CircleShape
}

/** 145° gradient like the CSS `linear-gradient(145deg, top, bottom)`. */
@Stable
fun satinBrush(top: Color, bottom: Color, mid: Color? = null): Brush =
    Brush.linearGradient(
        colorStops = if (mid != null) arrayOf(0f to top, 0.55f to mid, 1f to bottom) else arrayOf(0f to top, 1f to bottom),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
    )

/**
 * Paints [kind] onto this node with the shadows from the design (one light, top-left).
 * [lift] scales the drop shadow (0 = flat, 1 = resting, >1 = hovering/dragged).
 */
fun Modifier.clay(kind: Clay, shape: Shape, lift: Float = 1f): Modifier = composed {
    val p = groove
    val l = lift.coerceAtLeast(0f)
    when (kind) {
        // Smoked glass. The light behind the page is already soft, so it needs no blur of its own.
        Clay.Satin -> this
            .background(Brush.verticalGradient(listOf(p.glassTop, p.glassBottom)), shape)
            .hairline(shape, p)

        Clay.Sheet -> this
            .shadowDrop(shape, 44.dp, (-10).dp, 22.dp, p.dropShadow, l)
            .background(satinBrush(p.satinTop, p.satinBottom), shape)
            .hairline(shape, p)

        Clay.Cream -> this
            .background(p.quiet, shape)
            .hairline(shape, p)

        // Glazed porcelain.
        Clay.Mocha -> this
            .shadowDrop(shape, 24.dp, (-10).dp, 9.dp, if (p.isDark) Color(0x47FFFAF4) else Color(0x61141210), l)
            .background(Brush.verticalGradient(0f to p.mochaTop, 0.46f to p.mocha, 1f to p.mochaBottom), shape)
            .innerShadow(shape, Shadow(radius = 1.dp, color = if (p.isDark) Color.White else Color(0x57FFFFFF), offset = DpOffset(0.dp, 1.dp)))
            .innerShadow(shape, Shadow(radius = 10.dp, color = if (p.isDark) Color(0x293C2819) else Color(0x66000000), offset = DpOffset(0.dp, (-5).dp)))

        // Red lacquer: wet on top, deep at the foot, and it glows on what's under it.
        Clay.Bronze -> this
            .shadowDrop(shape, 26.dp, (-10).dp, 12.dp, if (p.isDark) Color(0x8CD6281C) else Color(0x6BC8281C), l)
            .background(Brush.verticalGradient(0f to p.bronzeTop, 0.52f to p.bronze, 1f to p.bronzeBottom), shape)
            .background(Brush.verticalGradient(0f to Color(0x59FFFFFF), 0.44f to Color(0x0AFFFFFF), 0.62f to Color.Transparent), shape)
            .innerShadow(shape, Shadow(radius = 1.dp, color = Color(0x80FFFFFF), offset = DpOffset(0.dp, 1.dp)))
            .innerShadow(shape, Shadow(radius = 13.dp, color = Color(0x52460000), offset = DpOffset(0.dp, (-6).dp)))

        Clay.Bar -> {
            val haze = LocalGlass.current
            val glass = haze != null && LocalFinish.current.glassBars
            val body = if (glass) {
                // Frosted: blur what scrolls underneath, then tint it.
                this.shadowDrop(shape, 40.dp, (-16).dp, 18.dp, p.dropShadow, l).clip(shape).hazeBlur(
                    HazeInput.Sources(haze!!),
                    HazeBlurStyle {
                        blurRadius(34.dp)
                        backgroundColor(p.ground)
                        colorEffects(listOf(HazeColorEffect.tint(p.barFill)))
                        noiseFactor(0f)
                    },
                )
            } else {
                this.background(p.barFill, shape)
            }
            body.hairline(shape, p)
        }

        Clay.Well -> this
            .background(p.well, shape)
            .innerShadow(shape, Shadow(radius = 7.dp, color = p.wellShade, offset = DpOffset(0.dp, 2.dp)))
            .border(1.dp, p.wellLight, shape)
    }
}

/** The lit edge of a sheet of glass: brighter along the top. */
private fun Modifier.hairline(shape: Shape, p: GroovePalette): Modifier =
    border(1.dp, Brush.verticalGradient(0f to p.hairTop, 0.35f to p.hair, 1f to p.hair), shape)

private fun Modifier.shadowDrop(
    shape: Shape,
    blur: Dp,
    spread: Dp,
    offsetY: Dp,
    color: Color,
    lift: Float,
): Modifier {
    if (lift <= 0.01f) return this
    return dropShadow(
        shape,
        Shadow(
            radius = blur * lift.coerceIn(0.3f, 2.2f),
            color = color.copy(alpha = (color.alpha * lift.coerceAtMost(1.4f)).coerceIn(0f, 1f)),
            spread = spread,
            offset = DpOffset(0.dp, offsetY * lift),
        ),
    )
}

/** Clay picked by state: selected → [Clay.Mocha], else [Clay.Cream]. */
@Composable
fun chipClay(selected: Boolean): Clay = if (selected) Clay.Mocha else Clay.Cream

@Composable
fun inkOn(kind: Clay?): Color {
    val p = groove
    return when (kind) {
        Clay.Mocha -> p.onMocha
        Clay.Bronze -> p.onBronze
        else -> p.ink
    }
}
