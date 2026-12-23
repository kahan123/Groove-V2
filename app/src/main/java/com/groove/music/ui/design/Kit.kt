package com.groove.music.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// =========================================================================== text helpers

/** A small label. */
@Composable
fun MonoLabel(text: String, modifier: Modifier = Modifier, color: Color = groove.inkSecondary, style: TextStyle = GrooveType.Mono) {
    Text(text, modifier = modifier, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = GrooveType.Section, color = groove.ink, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(
                action,
                style = GrooveType.Label.copy(fontSize = GrooveType.ItemS.fontSize),
                color = groove.bronzeInk,
                modifier = Modifier
                    .clip(Radii.Pill)
                    .clayClick(strength = 0.4f, onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 10.dp),
            )
        }
    }
}

/** Small grey group title used above settings blocks ("Playback", "Privacy"…). */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = GrooveType.Label, color = groove.inkSecondary, modifier = modifier.padding(start = 4.dp))
}

// ================================================================================= surfaces

@Composable
fun ClayCard(
    modifier: Modifier = Modifier,
    kind: Clay = Clay.Satin,
    shape: Shape = Radii.Card,
    padding: PaddingValues = PaddingValues(20.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .then(if (onClick != null) Modifier.clayClick(strength = 0.35f, onClick = onClick) else Modifier)
            .clay(kind, shape)
            .clip(shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun WellBox(modifier: Modifier = Modifier, shape: Shape = Radii.Input, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.clay(Clay.Well, shape).clip(shape), content = content)
}

@Composable
fun HairDivider(modifier: Modifier = Modifier, inset: Dp = 0.dp) {
    Box(
        modifier
            .padding(start = inset)
            .fillMaxWidth()
            .height(1.dp)
            .background(groove.divider),
    )
}

// ================================================================================== buttons

enum class ButtonSize(val height: Dp, val hPad: Dp, val text: TextStyle, val icon: Dp) {
    Large(52.dp, 22.dp, GrooveType.Button, 20.dp),
    Medium(44.dp, 18.dp, GrooveType.ButtonS.copy(fontSize = GrooveType.ItemS.fontSize), 18.dp),
    Small(36.dp, 14.dp, GrooveType.ButtonS, 16.dp),
}

/** Pill button in one of the clay finishes. Bronze = the single primary action of a view. */
@Composable
fun ClayButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: Clay = Clay.Bronze,
    size: ButtonSize = ButtonSize.Large,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val ink = inkOn(kind)
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, label = "btn_alpha")
    Row(
        modifier
            .height(size.height)
            .graphicsLayer { this.alpha = alpha }
            .clayClick(enabled = enabled && !loading, onClick = onClick)
            .clay(kind, Radii.Pill, lift = if (enabled) 1f else 0.2f)
            .padding(horizontal = size.hPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            Spinner(color = ink, size = size.icon)
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size.icon))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = size.text, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Flat icon button with a 44 dp hit area; icon buttons never get clay. */
@Composable
fun FlatIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = groove.ink,
    iconSize: Dp = 21.dp,
    box: Dp = 44.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(box)
            .clip(Radii.Pill)
            .clayClick(enabled = enabled, strength = 1.2f, label = contentDescription, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint.copy(alpha = if (enabled) tint.alpha else 0.4f), modifier = Modifier.size(iconSize))
    }
}

/** Round clay button (play buttons on tiles, FAB-like add). */
@Composable
fun ClayIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: Clay = Clay.Bronze,
    size: Dp = 40.dp,
    iconSize: Dp = 18.dp,
) {
    Box(
        modifier
            .size(size)
            .clayClick(strength = 1.2f, label = contentDescription, onClick = onClick)
            .clay(kind, Radii.Circle)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = inkOn(kind), modifier = Modifier.size(iconSize))
    }
}

// =================================================================================== chips

/**
 * Chip that changes clay when chosen: the mocha body "pours" in from the press point instead of
 * swapping colour, and the label colour follows.
 */
@Composable
fun ClayChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val p = groove
    val fill by animateFloatAsState(if (selected) 1f else 0f, spring(0.8f, 380f), label = "chip_fill")
    val ink by animateColorAsState(if (selected) p.onMocha else p.ink, tween(220), label = "chip_ink")
    Box(
        modifier
            .height(height)
            .clayClick(strength = 0.8f, role = Role.Tab, onClick = onClick)
            .clay(Clay.Cream, Radii.Pill, lift = 1f - fill * 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        if (fill > 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = fill.coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * fill
                        scaleY = 0.7f + 0.3f * fill
                    }
                    .clay(Clay.Mocha, Radii.Pill),
            )
        }
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = GrooveType.ButtonS, color = ink, maxLines = 1)
        }
    }
}

/**
 * Segmented control in a carved well. The cream pill travels like taffy: its leading edge moves
 * fast and its trailing edge lags, so it stretches mid-flight and snaps back on arrival.
 */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    icons: List<ImageVector?>? = null,
) {
    val p = groove
    val density = LocalDensity.current
    var width by remember { mutableIntStateOf(0) }
    val count = options.size.coerceAtLeast(1)
    val left = remember { Animatable(selected.toFloat()) }
    val right = remember { Animatable(selected.toFloat()) }
    LaunchedEffect(selected) {
        val movingRight = selected > left.value
        // The edge in the direction of travel leads; the other lags behind (taffy stretch).
        launch { left.animateTo(selected.toFloat(), if (movingRight) spring(0.7f, 240f) else spring(0.82f, 900f)) }
        launch { right.animateTo(selected.toFloat(), if (movingRight) spring(0.82f, 900f) else spring(0.7f, 240f)) }
    }
    Box(
        modifier
            .height(height + 8.dp)
            .clay(Clay.Well, Radii.Pill)
            .padding(4.dp)
            .onSizeChanged { width = it.width },
    ) {
        if (width > 0) {
            val seg = width / count.toFloat()
            val l = left.value * seg
            val r = (right.value + 1f) * seg
            Box(
                Modifier
                    .offset { IntOffset(l.roundToInt(), 0) }
                    .width(with(density) { (r - l).coerceAtLeast(seg * 0.5f).toDp() })
                    .fillMaxHeight()
                    .clay(Clay.Mocha, Radii.Pill),
            )
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                val on = i == selected
                // The selected tab uses the "selected" colour, same as chips and the tab bar.
                val ink by animateColorAsState(if (on) p.onMocha else p.inkSecondary, tween(200), label = "seg_ink")
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(Radii.Pill)
                        .clayClick(strength = 0.5f, role = Role.Tab) { onSelect(i) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    icons?.getOrNull(i)?.let {
                        Icon(it, contentDescription = null, tint = if (it == GrooveIcons.Google) Color.Unspecified else ink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(label, style = GrooveType.ButtonS.copy(fontSize = GrooveType.ItemS.fontSize), color = ink, maxLines = 1)
                }
            }
        }
    }
}

// ================================================================================== switch

@Composable
fun ClaySwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    val h = LocalHapticFeedback.current
    val travel by animateFloatAsState(if (checked) 1f else 0f, spring(0.62f, 520f), label = "sw")
    // Knob squishes wider while travelling (peak at the midpoint).
    val squish = 1f + 0.28f * (1f - abs(travel * 2f - 1f))
    Box(
        modifier
            .width(48.dp)
            .height(28.dp)
            .clayClick(strength = 0.3f, haptic = false, role = Role.Switch, label = label) {
                h.performHapticFeedback(HapticFeedbackType.ToggleOn)
                onCheckedChange(!checked)
            }
            .semantics { if (label != null) contentDescription = label },
    ) {
        Box(Modifier.matchParentSize().clay(Clay.Well, Radii.Pill))
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = travel }
                .clay(Clay.Bronze, Radii.Pill, lift = 0f),
        )
        Box(
            Modifier
                .padding(3.dp)
                .offset(x = (20.dp * travel))
                .size(22.dp)
                .graphicsLayer {
                    scaleX = squish
                    transformOrigin = TransformOrigin(if (checked) 1f else 0f, 0.5f)
                }
                .clay(Clay.Cream, Radii.Circle),
        )
    }
}

/** Row with title, optional note and a switch (settings lists). */
@Composable
fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, note: String? = null, icon: ImageVector? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .clayClick(strength = 0.15f, haptic = false) { onCheckedChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = groove.inkSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = GrooveType.Item.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = groove.ink)
            if (note != null) Text(note, style = GrooveType.Small, color = groove.inkSecondary)
        }
        Spacer(Modifier.width(12.dp))
        ClaySwitch(checked, onCheckedChange, label = title)
    }
}

// ================================================================================== slider

/**
 * Carved rail, bronze-ink fill, cream knob. The knob swells while held and the fill trails the
 * finger slightly, like dragging something with a little weight.
 */
@Composable
fun ClaySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    label: String? = null,
    fill: Color = groove.bronzeInk,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableStateOf(false) }
    val knob by animateDpAsState(if (dragging) 30.dp else 24.dp, spring(0.55f, 600f), label = "knob")
    val frac = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    val shown by animateFloatAsState(frac, spring(0.9f, if (dragging) 2200f else 500f), label = "slider_frac")
    fun setFrom(x: Float) {
        val f = (x / widthPx).coerceIn(0f, 1f)
        onValueChange(range.start + f * (range.endInclusive - range.start))
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics { if (label != null) contentDescription = label }
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(range) {
                detectTapGestures { setFrom(it.x); onValueChangeFinished?.invoke() }
            }
            .pointerInput(range) {
                detectDragGestures(
                    onDragStart = { dragging = true; setFrom(it.x) },
                    onDragEnd = { dragging = false; onValueChangeFinished?.invoke() },
                    onDragCancel = { dragging = false },
                ) { change, _ -> setFrom(change.position.x) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(10.dp).clay(Clay.Well, Radii.Pill)) {
            Box(Modifier.fillMaxWidth(shown).fillMaxHeight().background(fill, Radii.Pill))
        }
        val density = LocalDensity.current
        Box(
            Modifier
                .offset { IntOffset((shown * widthPx - with(density) { knob.toPx() } / 2f).roundToInt().coerceIn(0, (widthPx - with(density) { knob.toPx() }).roundToInt().coerceAtLeast(0)), 0) }
                .size(knob)
                .clay(Clay.Cream, Radii.Circle, lift = if (dragging) 1.6f else 1f),
        )
    }
}

// ================================================================================== inputs

@Composable
fun WellField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    singleLine: Boolean = true,
    height: Dp = 52.dp,
    textStyle: TextStyle = GrooveType.Body,
    focused: Boolean = false,
) {
    val p = groove
    Row(
        modifier
            .height(height)
            .clay(Clay.Well, Radii.Input)
            .then(if (focused) Modifier.drawBehind {
                drawRoundRect(p.bronzeInk, cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(2.dp.toPx()))
            } else Modifier)
            .padding(start = 16.dp, end = if (trailing != null) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = textStyle.copy(color = p.ink),
            cursorBrush = SolidColor(p.bronzeInk),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = textStyle, color = p.inkMuted, maxLines = 1)
                    inner()
                }
            },
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        trailing?.invoke()
    }
}

@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = GrooveType.Label, color = groove.ink, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

// ============================================================================ avatars, tags

@Composable
fun LetterAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    kind: Clay = Clay.Bronze,
    online: Boolean = false,
) {
    val letter = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "G"
    Box(modifier.size(size)) {
        Box(Modifier.matchParentSize().clay(kind, Radii.Circle), contentAlignment = Alignment.Center) {
            Text(letter, style = GrooveType.TitleS.copy(fontSize = (size.value * 0.41f).let { androidx.compose.ui.unit.TextUnit(it, androidx.compose.ui.unit.TextUnitType.Sp) }), color = inkOn(kind))
        }
        if (online) {
            val sage = groove.sage
            val ringColor = groove.ground
            val pulse = rememberInfiniteTransition(label = "online")
            val ring by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "ring")
            val dot = (size.value * 0.3f).coerceIn(10f, 14f).dp
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(dot)
                    .drawBehind {
                        // Sonar ring: cloud sync is live.
                        drawCircle(sage, radius = this.size.minDimension / 2f * (1f + ring * 1.1f), alpha = (1f - ring) * 0.55f)
                        drawCircle(ringColor, radius = this.size.minDimension / 2f)
                        drawCircle(sage, radius = this.size.minDimension / 2f - 2.5.dp.toPx())
                    },
            )
        }
    }
}

enum class TagTone { Well, Mist, Live, Ink, Synced, Alert }

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, tone: TagTone = TagTone.Well) {
    val p = groove
    val (bg, ink) = when (tone) {
        TagTone.Well -> p.well to p.ink
        TagTone.Mist -> p.mist to p.mistInk
        TagTone.Live -> (if (p.isDark) Color(0xFF4A3727) else Color(0xFFE2C9AB)) to p.ink
        TagTone.Ink -> p.ink to p.ground
        TagTone.Synced -> p.well to p.ink
        TagTone.Alert -> p.alert.copy(alpha = 0.16f) to p.alert
    }
    Row(
        modifier.height(24.dp).background(bg, Radii.Pill).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tone == TagTone.Live || tone == TagTone.Synced) {
            Box(Modifier.size(6.dp).background(if (tone == TagTone.Synced) p.sage else p.ink, Radii.Circle))
            Spacer(Modifier.width(6.dp))
        }
        MonoLabel(text, color = ink)
    }
}

// ================================================================================ artwork

/**
 * Album art with a generated clay placeholder (concentric rings / sun / horizon, picked from the
 * title) so empty art never looks like a grey box. Real art fades in over it.
 */
@Composable
fun Art(
    url: String?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = Radii.Thumb,
    contentDescription: String? = null,
) {
    if (isGrooveCover(url)) {
        PorcelainCover(url!!, modifier.clip(shape).textureOver(Surface.Art, shape))
        return
    }
    Box(modifier.clip(shape).textureOver(Surface.Art, shape)) {
        PlaceholderArt(seed, Modifier.matchParentSize())
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
fun PlaceholderArt(seed: String, modifier: Modifier = Modifier) {
    val tones = groove.artTones
    val h = remember(seed) { seed.hashCode().let { if (it == Int.MIN_VALUE) 0 else abs(it) } }
    val base = tones[h % tones.size]
    val a = tones[(h / 7) % tones.size]
    val b = tones[(h / 13 + 2) % tones.size]
    val style = (h / 31) % 4
    Canvas(modifier.background(base)) {
        val w = size.width
        val ht = size.height
        when (style) {
            0 -> { // sun over horizon
                drawCircle(a, radius = w * 0.27f, center = Offset(w * 0.62f, ht * 0.4f))
                drawCircle(b, radius = w * 0.36f, center = Offset(w * 0.3f, ht * 1.0f))
            }
            1 -> { // record grooves
                for (i in 0..5) drawCircle(if (i % 2 == 0) a else b, radius = w * (0.48f - i * 0.07f), center = center, style = Stroke(w * 0.025f))
                drawCircle(a, radius = w * 0.08f)
            }
            2 -> { // split field
                drawRect(a, size = Size(w * 0.5f, ht))
                drawCircle(b, radius = w * 0.1f, center = Offset(w * 0.74f, ht * 0.5f))
            }
            else -> { // diagonal hatch
                var x = -ht
                while (x < w) {
                    drawLine(a, Offset(x, ht), Offset(x + ht, 0f), strokeWidth = w * 0.02f)
                    x += w * 0.12f
                }
            }
        }
    }
}

/** 2×2 artwork mosaic for playlists. Falls back to one image or the placeholder. */
@Composable
fun Mosaic(urls: List<String>, seed: String, modifier: Modifier = Modifier, shape: Shape = Radii.Thumb) {
    val clean = urls.filter { it.isNotBlank() }.distinct()
    if (clean.size < 4) {
        Art(clean.firstOrNull(), seed, modifier, shape)
        return
    }
    Column(modifier.clip(shape)) {
        Row(Modifier.weight(1f)) {
            Art(clean[0], seed + 0, Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            Art(clean[1], seed + 1, Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
        }
        Row(Modifier.weight(1f)) {
            Art(clean[2], seed + 2, Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            Art(clean[3], seed + 3, Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
        }
    }
}

// ============================================================================= little motion

/** Three bouncing bars shown on the playing row. Freezes when paused. */
@Composable
fun EqBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = groove.bronzeInk, height: Dp = 16.dp) {
    val t = rememberInfiniteTransition(label = "eq")
    val phases = listOf(0, 180, 360)
    Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(2.5.dp), verticalAlignment = Alignment.Bottom) {
        phases.forEach { delay ->
            val v by t.animateFloat(
                0.3f, 1f,
                infiniteRepeatable(tween(520, delayMillis = delay, easing = GrooveMotion.Emphasized), RepeatMode.Reverse),
                label = "bar",
            )
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight(if (playing) v else 0.35f)
                    .background(color, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
fun Spinner(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "spin")
    val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "a")
    Canvas(modifier.size(size).graphicsLayer { rotationZ = a }) {
        drawArc(color, 0f, 270f, false, style = Stroke(size.toPx() * 0.13f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

/** Determinate progress in a carved track with a bronze fill (downloads, imports). */
@Composable
fun ClayProgress(progress: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), spring(0.9f, 200f), label = "prog")
    Box(modifier.fillMaxWidth().height(height).clay(Clay.Well, Radii.Pill)) {
        if (shown > 0.005f) Box(Modifier.fillMaxWidth(shown).fillMaxHeight().clay(Clay.Bronze, Radii.Pill, lift = 0f))
    }
}

/** Circular ring progress (bulk downloads, import result). */
@Composable
fun RingProgress(progress: Float, modifier: Modifier = Modifier, size: Dp = 32.dp, stroke: Dp = 3.dp, center: (@Composable () -> Unit)? = null) {
    val p = groove
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), spring(0.9f, 200f), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val s = stroke.toPx()
            drawArc(p.well, 0f, 360f, false, topLeft = Offset(s / 2, s / 2), size = Size(this.size.width - s, this.size.height - s), style = Stroke(s))
            drawArc(
                Brush.sweepGradient(listOf(p.bronzeTop, p.bronze, p.bronzeBottom, p.bronzeTop)),
                -90f, 360f * shown, false,
                topLeft = Offset(s / 2, s / 2), size = Size(this.size.width - s, this.size.height - s),
                style = Stroke(s, cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
        }
        center?.invoke()
    }
}

// ================================================================================== states

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clay(Clay.Well, Radii.Circle), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = groove.inkSecondary, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = GrooveType.TitleS, color = groove.ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = GrooveType.BodyS, color = groove.inkSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            ClayButton(action, onAction, kind = Clay.Cream, size = ButtonSize.Medium)
        }
    }
}

/** A loading placeholder; see Skeletons.kt for the shared sweep and ready-made layouts. */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = Radii.Thumb) = Bone(modifier, shape)

@Composable
fun Grabber(modifier: Modifier = Modifier) {
    Box(modifier.width(40.dp).height(5.dp).clay(Clay.Well, Radii.Pill))
}

@Composable
fun AnimatedPop(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(160)) + scaleIn(spring(0.6f, 500f), initialScale = 0.7f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
    ) { content() }
}

@Composable
fun RowScope.Weight(content: @Composable () -> Unit) = Box(Modifier.weight(1f)) { content() }
