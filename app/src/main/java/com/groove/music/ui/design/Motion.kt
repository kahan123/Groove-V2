package com.groove.music.ui.design

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object GrooveMotion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    /** Soft clay settle: a touch of overshoot, never bouncy-cartoon. */
    fun <T> settle() = spring<T>(dampingRatio = 0.78f, stiffness = 280f)
    fun <T> snappy() = spring<T>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
    /** Jelly release used after a squash. */
    fun <T> jelly() = spring<T>(dampingRatio = 0.34f, stiffness = 560f)
    const val Short = 180
    const val Medium = 320
    const val Long = 520
}

/** True when the user turned animations off in system settings. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Clay squash: pressing flattens the body toward the "table" (wider, shorter), releasing
 * springs it back with a small jelly wobble. Replaces the flat 0.97 scale of the web design.
 */
fun Modifier.squash(source: InteractionSource, strength: Float = 1f): Modifier = composed {
    val reduced = rememberReducedMotion()
    val pressed by source.collectIsPressedAsState()
    val sx = remember { Animatable(1f) }
    val sy = remember { Animatable(1f) }
    LaunchedEffect(pressed, reduced) {
        if (reduced) {
            sx.snapTo(1f); sy.snapTo(if (pressed) 0.97f else 1f); return@LaunchedEffect
        }
        if (pressed) {
            launch { sx.animateTo(1f + 0.04f * strength, spring(0.7f, 1400f)) }
            launch { sy.animateTo(1f - 0.08f * strength, spring(0.7f, 1400f)) }
        } else {
            launch { sx.animateTo(1f, GrooveMotion.jelly()) }
            launch { sy.animateTo(1f, GrooveMotion.jelly()) }
        }
    }
    graphicsLayer {
        scaleX = sx.value
        scaleY = sy.value
        transformOrigin = TransformOrigin(0.5f, 0.9f)
    }
}

/** Clickable with clay squash and a light tick of haptics; no ripple (clay doesn't ripple). */
fun Modifier.clayClick(
    enabled: Boolean = true,
    strength: Float = 1f,
    haptic: Boolean = true,
    role: Role = Role.Button,
    label: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val h = LocalHapticFeedback.current
    // Referential equality avoids skipping updates when Kotlin local function references (::fn)
    // share identical equals() across captured state changes.
    val currentOnClickState = remember { mutableStateOf(onClick, referentialEqualityPolicy()) }
    currentOnClickState.value = onClick
    this
        .squash(source, if (enabled) strength else 0f)
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = label,
        ) {
            if (haptic) h.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            currentOnClickState.value()
        }
}

/**
 * "Rises out of the clay": items lift from slightly below, tilted back, and settle with a
 * staggered spring. Plays once per [key] (survives scrolling and rotation).
 */
fun Modifier.riseIn(index: Int, key: Any = Unit, baseDelayMs: Long = 0L): Modifier = composed {
    val reduced = rememberReducedMotion()
    var shown by rememberSaveable(key) { mutableStateOf(false) }
    val t = remember(key) { Animatable(if (shown || reduced) 1f else 0f) }
    LaunchedEffect(key) {
        if (t.value < 1f) {
            delay(baseDelayMs + index.coerceIn(0, 12) * 42L)
            t.animateTo(1f, spring(dampingRatio = 0.74f, stiffness = 240f))
            shown = true
        }
    }
    graphicsLayer {
        val v = t.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * 34.dp.toPx()
        rotationX = (1f - v) * 16f
        val s = 0.94f + 0.06f * v
        scaleX = s
        scaleY = s
        cameraDistance = 14f * density
        transformOrigin = TransformOrigin(0.5f, 1f)
    }
}
