package com.groove.music.lab.design

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.groove.music.R

/**
 * Quiet editorial luxury palette — immaculate clean surfaces, zero noisy bitmap textures,
 * pure alabaster primary controls, and a single muted rose-crimson emotional accent.
 */
@Immutable
data class LabPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val border: Color,
    val borderStrong: Color,
    val divider: Color,
    val ink: Color,
    val inkSub: Color,
    val inkMuted: Color,
    val lacquer: Color,
    val accent: Color,
    val coral: Color,
    val accentSoft: Color,
    val accentInk: Color,
    val brass: Color,
    val brassSoft: Color,
    val chalk: Color,
    val onChalk: Color,
    val live: Color,
    val warn: Color,
    val danger: Color,
    val scrim: Color,
    val playerBar: Color,
    val tabBar: Color,
    val ripple: Color,
    val ambientDefault: Color,
)

val VelvetNight = LabPalette(
    isDark = true,
    canvas = Color(0xFF09090B),
    surface1 = Color(0xFF131316),
    surface2 = Color(0xFF1C1C21),
    surface3 = Color(0xFF26262C),
    border = Color(0x12FFFFFF),
    borderStrong = Color(0x1FFFFFFF),
    divider = Color(0x12FFFFFF),
    ink = Color(0xFFF4F3EF),
    inkSub = Color(0xFFA0A0A8),
    inkMuted = Color(0xFF686870),
    lacquer = Color(0xFF8C2126),
    accent = Color(0xFFE5484D),
    coral = Color(0xFFE5484D),
    accentSoft = Color(0x20E5484D),
    accentInk = Color(0xFFF26D72),
    brass = Color(0xFFD6CBB8),
    brassSoft = Color(0x1AD6CBB8),
    chalk = Color(0xFFF4F3EF),
    onChalk = Color(0xFF0C0C0E),
    live = Color(0xFF34C77B),
    warn = Color(0xFFE5B84B),
    danger = Color(0xFFF05559),
    scrim = Color(0xB8000000),
    playerBar = Color(0xEB151519),
    tabBar = Color(0xFF0A0A0D),
    ripple = Color(0x12FFFFFF),
    ambientDefault = Color(0xFF232433),
)

val PaperLight = LabPalette(
    isDark = false,
    canvas = Color(0xFFFAF9F6),
    surface1 = Color(0xFFF2F0EC),
    surface2 = Color(0xFFE8E5DF),
    surface3 = Color(0xFFDBD7CF),
    border = Color(0x12000000),
    borderStrong = Color(0x1F000000),
    divider = Color(0x12000000),
    ink = Color(0xFF141416),
    inkSub = Color(0xFF5D5D64),
    inkMuted = Color(0xFF8A8A92),
    lacquer = Color(0xFFB3282D),
    accent = Color(0xFFD13438),
    coral = Color(0xFFD13438),
    accentSoft = Color(0x14D13438),
    accentInk = Color(0xFFB8282C),
    brass = Color(0xFF6B6254),
    brassSoft = Color(0x146B6254),
    chalk = Color(0xFF141416),
    onChalk = Color(0xFFFAF9F6),
    live = Color(0xFF1E9656),
    warn = Color(0xFFB07D10),
    danger = Color(0xFFC92A2F),
    scrim = Color(0x66000000),
    playerBar = Color(0xF0F4F2EE),
    tabBar = Color(0xFFF7F6F2),
    ripple = Color(0x0D000000),
    ambientDefault = Color(0xFFDCD9D0),
)

val LocalLabPalette = staticCompositionLocalOf { VelvetNight }

val lab: LabPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalLabPalette.current

@OptIn(ExperimentalTextApi::class)
val LabSans = FontFamily(
    Font(R.font.hanken_grotesk, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.hanken_grotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.hanken_grotesk, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.hanken_grotesk, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    Font(R.font.hanken_grotesk, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
)

val LabMono = FontFamily(
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

object LabType {
    val Display = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.032).em)
    val Title = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Bold, fontSize = 29.sp, lineHeight = 33.sp, letterSpacing = (-0.028).em)
    val TitleS = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-0.022).em)
    val Section = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.02).em)
    val Row = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Medium, fontSize = 15.5.sp, lineHeight = 20.sp, letterSpacing = (-0.01).em)
    val RowBold = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, lineHeight = 20.sp, letterSpacing = (-0.012).em)
    val Body = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = (-0.005).em)
    val Meta = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 17.sp)
    val Label = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 17.sp, letterSpacing = (-0.005).em)
    val Group = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 17.sp)
    val Micro = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp)
    val Time = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 15.sp, fontFeatureSettings = "tnum")
    val Stamp = TextStyle(fontFamily = LabSans, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum")
}

/**
 * Clean no-op wrapper kept so existing call sites stay spotless without any bitmap noise.
 */
@Composable
fun LabGrainBackdrop(modifier: Modifier = Modifier, strength: Float? = null) {
    // Intentionally empty: clean atmospheric surfaces outperform muddy stretched grain bitmaps.
}

@Composable
fun LabTheme(dark: Boolean, content: @Composable () -> Unit) {
    val target = if (dark) VelvetNight else PaperLight
    val canvas by animateColorAsState(target.canvas, tween(220), label = "canvas")
    val s1 by animateColorAsState(target.surface1, tween(220), label = "s1")
    val s2 by animateColorAsState(target.surface2, tween(220), label = "s2")
    val s3 by animateColorAsState(target.surface3, tween(220), label = "s3")
    val ink by animateColorAsState(target.ink, tween(220), label = "ink")
    val inkSub by animateColorAsState(target.inkSub, tween(220), label = "inkSub")
    val palette = target.copy(canvas = canvas, surface1 = s1, surface2 = s2, surface3 = s3, ink = ink, inkSub = inkSub)

    val m3 = if (dark) {
        darkColorScheme(
            background = palette.canvas,
            surface = palette.surface1,
            surfaceVariant = palette.surface2,
            primary = palette.chalk,
            onPrimary = palette.onChalk,
            onBackground = palette.ink,
            onSurface = palette.ink,
            onSurfaceVariant = palette.inkSub,
            outline = palette.borderStrong,
        )
    } else {
        lightColorScheme(
            background = palette.canvas,
            surface = palette.surface1,
            surfaceVariant = palette.surface2,
            primary = palette.chalk,
            onPrimary = palette.onChalk,
            onBackground = palette.ink,
            onSurface = palette.ink,
            onSurfaceVariant = palette.inkSub,
            outline = palette.borderStrong,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val ctrl = WindowCompat.getInsetsController(window, view)
            ctrl.isAppearanceLightStatusBars = !dark
            ctrl.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalLabPalette provides palette) {
        MaterialTheme(colorScheme = m3, content = content)
    }
}
