package com.groove.music.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.groove.music.R
import com.groove.music.domain.model.StudioThemePack

/**
 * Porcelain & Red. Three materials and one light: glazed porcelain for whatever is selected, wet red
 * lacquer for the one main action, and smoked glass for everything that holds something, thin enough
 * that the light behind the page ([StageLight], the colour of the cover you're on) comes through it.
 * Naming is historical: "mocha" is the porcelain, "bronze" the lacquer, "cream" quiet buttons, "bar"
 * the floating bars, "satin" the glass (its colours here are for opaque sheets).
 *
 * Dark is the default.
 */
@Immutable
data class GroovePalette(
    val isDark: Boolean,
    val ground: Color,
    val groundDeep: Color,
    val satinTop: Color,
    val satinBottom: Color,
    /** Buttons and bars (mini player, tab bar, action bar) share this colour. */
    val barTop: Color,
    val barBottom: Color,
    val creamTop: Color,
    val creamBottom: Color,
    val well: Color,
    val wellShade: Color,
    val wellLight: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val mochaTop: Color,
    val mocha: Color,
    val mochaBottom: Color,
    val onMocha: Color,
    val bronzeTop: Color,
    val bronze: Color,
    val bronzeBottom: Color,
    val onBronze: Color,
    val bronzeInk: Color,
    val mist: Color,
    val mistInk: Color,
    val sage: Color,
    val alert: Color,
    val rimLight: Color,
    val rimShade: Color,
    val dropShadow: Color,
    val contactShadow: Color,
    val divider: Color,
    val scrim: Color,
    /** Muted fills used for placeholder artwork. */
    val artTones: List<Color>,
    /** Smoked glass from its lit top edge down, its hairline edge, quiet buttons and floating bars. */
    val glassTop: Color = satinTop,
    val glassBottom: Color = satinBottom,
    val hair: Color = divider,
    val hairTop: Color = rimLight,
    val quiet: Color = creamTop,
    val barFill: Color = barTop,
)

val PorcelainNight = GroovePalette(
    isDark = true,
    ground = Color(0xFF000000),
    groundDeep = Color(0xFF000000),
    satinTop = Color(0xFF242427),
    satinBottom = Color(0xFF17171A),
    barTop = Color(0xFF141416),
    barBottom = Color(0xFF0D0D0F),
    creamTop = Color(0xFF2A2A2D),
    creamBottom = Color(0xFF202023),
    well = Color(0x5C000000),
    wellShade = Color(0x6B000000),
    wellLight = Color(0x14FFFFFF),
    ink = Color(0xFFF7F6F4),
    inkSecondary = Color(0xA8F7F6F4),
    inkMuted = Color(0x70F7F6F4),
    mochaTop = Color(0xFFFFFFFF),
    mocha = Color(0xFFF4F2ED),
    mochaBottom = Color(0xFFDEDBD3),
    onMocha = Color(0xFF101012),
    bronzeTop = Color(0xFFEF4A3A),
    bronze = Color(0xFFC3231A),
    bronzeBottom = Color(0xFF8F130C),
    onBronze = Color(0xFFFFFFFF),
    bronzeInk = Color(0xFFFF6B5C),
    mist = Color(0x29FF5442),
    mistInk = Color(0xFFFF8A7D),
    sage = Color(0xFF5FD58A),
    alert = Color(0xFFFF6B5C),
    rimLight = Color(0x1FFFFFFF),
    rimShade = Color(0x38000000),
    dropShadow = Color(0xBF000000),
    contactShadow = Color(0x59000000),
    divider = Color(0x16FFFFFF),
    scrim = Color(0x99000000),
    artTones = listOf(Color(0xFF29292C), Color(0xFFC3231A), Color(0xFF1A1A1C), Color(0xFF5A5A5C), Color(0xFF4A0C08), Color(0xFFA8A6A2)),
    glassTop = Color(0x1BFFFFFF),
    glassBottom = Color(0x0CFFFFFF),
    hair = Color(0x13FFFFFF),
    hairTop = Color(0x2EFFFFFF),
    quiet = Color(0x18FFFFFF),
    barFill = Color(0x94111113),
)

val PorcelainDay = GroovePalette(
    isDark = false,
    ground = Color(0xFFF3F2EF),
    groundDeep = Color(0xFFE9E8E4),
    satinTop = Color(0xFFFFFFFF),
    satinBottom = Color(0xFFFAFAF8),
    barTop = Color(0xFFFFFFFF),
    barBottom = Color(0xFFFAFAF8),
    creamTop = Color(0xFFFFFFFF),
    creamBottom = Color(0xFFFCFCFB),
    well = Color(0x1328201A),
    wellShade = Color(0x1A1E1814),
    wellLight = Color(0xB3FFFFFF),
    ink = Color(0xFF131214),
    inkSecondary = Color(0xA8131214),
    inkMuted = Color(0x7A131214),
    mochaTop = Color(0xFF3A393C),
    mocha = Color(0xFF1A191B),
    mochaBottom = Color(0xFF0E0D0F),
    onMocha = Color(0xFFFAF8F4),
    bronzeTop = Color(0xFFF4604F),
    bronze = Color(0xFFD52C20),
    bronzeBottom = Color(0xFFB01C12),
    onBronze = Color(0xFFFFFFFF),
    bronzeInk = Color(0xFFC7261A),
    mist = Color(0x1CD52C20),
    mistInk = Color(0xFFB81F14),
    sage = Color(0xFF1F8A4A),
    alert = Color(0xFFB3261B),
    rimLight = Color(0xF2FFFFFF),
    rimShade = Color(0x0D1E1814),
    dropShadow = Color(0x4D32261C),
    contactShadow = Color(0x1232261C),
    divider = Color(0x171E1814),
    scrim = Color(0x6128221E),
    artTones = listOf(Color(0xFFE6E4DF), Color(0xFFD52C20), Color(0xFFCFCDC8), Color(0xFF1A191B), Color(0xFFF4C4BD), Color(0xFF9A9894)),
    glassTop = Color(0xE6FFFFFF),
    glassBottom = Color(0xA8FFFFFF),
    hair = Color(0x0F1E1814),
    hairTop = Color(0xFFFFFFFF),
    quiet = Color(0xD1FFFFFF),
    barFill = Color(0xADFFFFFF),
)

/** Dark (the default) and Light. Older saved packs fall back to the nearest of the two. */
fun StudioThemePack.palette(): GroovePalette = when (this) {
    StudioThemePack.DYNAMIC_ALBUM, StudioThemePack.ANALOG_GOLD -> PorcelainDay
    else -> PorcelainNight
}

// --------------------------------------------------------------------------------------- type

private fun hanken(weight: Int) = Font(
    R.font.hanken_grotesk,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val HankenGrotesk = FontFamily(hanken(400), hanken(500), hanken(600), hanken(700), hanken(800))

val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

private val trimmed = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

/** Text roles from the system sheet (Display 72 … Mono 10.5). Colours come from the palette. */
object GrooveType {
    val Display = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 72.sp, lineHeight = 68.sp, letterSpacing = (-0.035).em, lineHeightStyle = trimmed)
    val Hero = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 42.sp, lineHeight = 43.sp, letterSpacing = (-0.04).em)
    val Title = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = (-0.035).em)
    val TitleM = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 29.sp, letterSpacing = (-0.03).em)
    val TitleS = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.03).em)
    val Section = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-0.025).em)
    val Item = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val ItemS = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp)
    val Body = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp)
    val BodyS = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp)
    val Meta = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val Small = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 17.sp)
    val Label = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
    val Button = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp)
    val ButtonS = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 18.sp)
    val Lyric = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.03).em)
    /** Small labels and readings. The name is historical: it's the same face as everything else. */
    val Mono = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
    val MonoNum = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
    val Numeric = TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = (-0.035).em, fontFeatureSettings = "tnum")
}

// -------------------------------------------------------------------------------------- theme

val LocalGroove = staticCompositionLocalOf { PorcelainNight }

/** Current palette. */
val groove: GroovePalette
    @Composable get() = LocalGroove.current

@Composable
fun GrooveTheme(pack: StudioThemePack, content: @Composable () -> Unit) {
    val target = pack.palette()
    // Theme switches cross-fade the ground instead of snapping.
    val ground by animateColorAsState(target.ground, tween(420), label = "ground")
    val palette = target.copy(ground = ground)
    val scheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.bronze, onPrimary = palette.onBronze,
            background = palette.ground, onBackground = palette.ink,
            surface = palette.satinBottom, onSurface = palette.ink,
            surfaceVariant = palette.well, onSurfaceVariant = palette.inkSecondary,
            error = palette.alert, outline = palette.divider,
        )
    } else {
        lightColorScheme(
            primary = palette.bronze, onPrimary = palette.onBronze,
            background = palette.ground, onBackground = palette.ink,
            surface = palette.satinTop, onSurface = palette.ink,
            surfaceVariant = palette.well, onSurfaceVariant = palette.inkSecondary,
            error = palette.alert, outline = palette.divider,
        )
    }
    val finish = rememberGrooveFinish(palette.isDark)
    CompositionLocalProvider(LocalGroove provides palette, LocalFinish provides finish) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
