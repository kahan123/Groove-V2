package com.groove.music.lab.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Crisp native motion curves — responsive start, smooth settle, zero sluggish EaseIn pops.
 */
object LabMotion {
    // Matches native UINavigationController / Android emphasized decelerate.
    val SilkEase = CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)
    val NavEase = CubicBezierEasing(0.20f, 0.0f, 0.0f, 1.0f)
    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseIn = CubicBezierEasing(0.4f, 0.0f, 1f, 1f)
    fun <T> crisp() = spring<T>(dampingRatio = 0.92f, stiffness = 520f)
    fun <T> fluid() = spring<T>(dampingRatio = 0.90f, stiffness = 340f)
    fun <T> gentle() = spring<T>(dampingRatio = 0.94f, stiffness = 240f)
    const val RouteMs = 280
    const val PopMs = 250
    const val TabMs = 120
    const val TapScale = 0.97f
}

/**
 * Restrained music-app radii: crisp album sleeves (6–8dp), clean grouped containers (12dp).
 */
object LabRadii {
    val Micro = RoundedCornerShape(4.dp)
    val Thumb = RoundedCornerShape(6.dp)
    val Art = RoundedCornerShape(8.dp)
    val Control = RoundedCornerShape(10.dp)
    val Card = RoundedCornerShape(10.dp)
    val Panel = RoundedCornerShape(12.dp)
    val Sheet = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val Pill = RoundedCornerShape(percent = 50)
}

/**
 * Borderless tonal surface by default — eliminates stacked wireframe card clutter.
 */
fun Modifier.labSurface(
    shape: Shape = LabRadii.Panel,
    color: Color? = null,
    elevated: Boolean = false,
    bordered: Boolean = false,
    borderWidth: Dp = 0.5.dp,
): Modifier = composed {
    val p = lab
    val fill = color ?: if (elevated) p.surface2 else p.surface1
    var m = this.clip(shape).background(fill, shape)
    if (bordered) {
        m = m.border(BorderStroke(borderWidth, p.border), shape)
    }
    m
}

/**
 * Compact press feedback for buttons, artwork cards, and pills.
 */
fun Modifier.labPress(
    enabled: Boolean = true,
    scaleTo: Float = LabMotion.TapScale,
    haptic: Boolean = false,
    role: Role = Role.Button,
    label: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) scaleTo else 1f,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessMediumLow),
        label = "pressScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.72f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 55 else 140),
        label = "pressAlpha",
    )
    val haptics = LocalHapticFeedback.current
    val currentClick = remember { mutableStateOf(onClick, referentialEqualityPolicy()) }
    currentClick.value = onClick
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = label,
        ) {
            if (haptic) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            currentClick.value()
        }
}

/**
 * Native highlight press feedback for full-width list rows and icon controls.
 * Never shrinks full-width rows inward.
 */
fun Modifier.labRowPress(
    enabled: Boolean = true,
    haptic: Boolean = false,
    role: Role = Role.Button,
    label: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val p = lab
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val bg by animateColorAsState(
        targetValue = if (pressed && enabled) p.ripple else Color.Transparent,
        animationSpec = tween(durationMillis = if (pressed) 40 else 180),
        label = "rowHighlight",
    )
    val haptics = LocalHapticFeedback.current
    val currentClick = remember { mutableStateOf(onClick, referentialEqualityPolicy()) }
    currentClick.value = onClick
    this
        .background(bg)
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = label,
        ) {
            if (haptic) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            currentClick.value()
        }
}
