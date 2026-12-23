package com.groove.music.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.groove.music.domain.model.AdminBroadcastMessage
import com.groove.music.domain.model.PlayerState
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.DealSwap
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.Grabber
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HeartButton
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.MorphPlayPause
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// =================================================================================== toasts

@Stable
class ToastState {
    data class Toast(val id: Long, val message: String, val action: String?, val onAction: (() -> Unit)?)

    var current by mutableStateOf<Toast?>(null)
        private set

    fun show(message: String, action: String? = null, onAction: (() -> Unit)? = null) {
        current = Toast(System.nanoTime(), message, action, onAction)
    }

    fun dismiss() { current = null }
}

/** Mocha toast that rises with a little tilt, waits, then sinks. */
@Composable
fun ToastHost(state: ToastState, modifier: Modifier = Modifier) {
    val toast = state.current
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(if (toast.action != null) 4200 else 2800)
            if (state.current?.id == toast.id) state.dismiss()
        }
    }
    AnimatedVisibility(
        visible = toast != null,
        modifier = modifier,
        enter = slideInVertically(spring(0.7f, 420f)) { it * 2 } + fadeIn(tween(140)),
        exit = slideOutVertically(tween(220)) { it * 2 } + fadeOut(tween(180)),
    ) {
        var shown by remember { mutableStateOf(toast) }
        if (toast != null) shown = toast
        val t = shown ?: return@AnimatedVisibility
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .height(52.dp)
                .clay(Clay.Mocha, Radii.Input)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t.message, style = GrooveType.BodyS, color = groove.onMocha, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (t.action != null && t.onAction != null) {
                Text(
                    t.action,
                    style = GrooveType.Label.copy(fontSize = GrooveType.ItemS.fontSize),
                    color = if (groove.isDark) groove.bronzeBottom else groove.bronzeTop,
                    modifier = Modifier
                        .clip(Radii.Pill)
                        .clayClick { t.onAction.invoke(); state.dismiss() }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
        }
    }
}

// ==================================================================================== dock

data class DockItem(val route: String, val label: String, val icon: ImageVector)

val DockItems = listOf(
    DockItem(Routes.Home, "Home", GrooveIcons.Home),
    DockItem(Routes.Explore, "Explore", GrooveIcons.Explore),
    DockItem(Routes.Hooks, "Hooks", GrooveIcons.Bolt),
    DockItem(Routes.Library, "Library", GrooveIcons.Library),
)

/**
 * Floating satin dock. The mocha "selected" clay is one piece of taffy: when you change tab its
 * leading edge races ahead, the trailing edge catches up, and it settles with a wobble. The new
 * tab's icon gets a little hop.
 */
@Composable
fun Dock(selectedRoute: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = groove
    val index = DockItems.indexOfFirst { it.route == selectedRoute }.coerceAtLeast(0)
    val left = remember { Animatable(index.toFloat()) }
    val right = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index) {
        val toRight = index > left.value
        launch { left.animateTo(index.toFloat(), if (toRight) spring(0.62f, 170f) else spring(0.8f, 820f)) }
        launch { right.animateTo(index.toFloat(), if (toRight) spring(0.8f, 820f) else spring(0.62f, 170f)) }
    }
    var width by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Box(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .clay(Clay.Bar, Radii.Pill)
            .padding(6.dp)
            .onSizeChanged { width = it.width },
    ) {
        if (width > 0) {
            val seg = width / DockItems.size.toFloat()
            val l = left.value * seg
            val r = (right.value + 1f) * seg
            Box(
                Modifier
                    .offset { IntOffset(l.roundToInt(), 0) }
                    .width(with(density) { (r - l).toDp() })
                    .fillMaxHeight()
                    .clay(Clay.Mocha, Radii.Pill),
            )
        }
        Row(Modifier.fillMaxSize()) {
            DockItems.forEachIndexed { i, item ->
                val selected = i == index
                val hop = remember { Animatable(0f) }
                LaunchedEffect(selected) {
                    if (selected) {
                        hop.snapTo(0f)
                        hop.animateTo(1f, tween(420))
                    }
                }
                val ink = if (selected) p.onMocha else p.inkSecondary
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .tourTarget("dock_${item.route}")
                        .clip(Radii.Pill)
                        .clayClick(strength = 0.6f, label = item.label) { onSelect(item.route) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        item.icon,
                        contentDescription = null,
                        tint = ink,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                val h = hop.value
                                translationY = -kotlin.math.sin(h * Math.PI).toFloat() * 7.dp.toPx()
                                rotationZ = kotlin.math.sin(h * Math.PI * 2).toFloat() * 8f
                            },
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(item.label, style = GrooveType.ItemS, color = ink, maxLines = 1)
                }
            }
        }
    }
}

// ============================================================================== mini player

/**
 * Satin mini player above the dock. Swipe sideways to change song (the art deals like a sleeve
 * and the card rubber-bands), swipe up or tap to open the player.
 */
@Composable
fun MiniPlayer(
    state: PlayerState,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    val p = groove
    val dragX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var lastDir by remember { mutableIntStateOf(1) }
    val progress = if (state.durationMs > 0) state.positionMs / state.durationMs.toFloat() else 0f
    val density = LocalDensity.current
    val threshold = with(density) { 72.dp.toPx() }
    Box(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .graphicsLayer {
                translationX = dragX.value
                translationY = dragY.value.coerceAtMost(0f) * 0.5f
                rotationZ = dragX.value / 60f
                val s = 1f - abs(dragX.value) / 4000f
                scaleX = s; scaleY = s
            }
            .pointerInput(track.id) {
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            when {
                                dragY.value < -threshold -> onOpen()
                                dragX.value < -threshold -> { lastDir = 1; onNext() }
                                dragX.value > threshold -> { lastDir = -1; onPrevious() }
                            }
                            launch { dragX.animateTo(0f, spring(0.5f, 380f)) }
                            dragY.animateTo(0f, spring(0.7f, 400f))
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    scope.launch {
                        // Rubber band: resistance grows with distance.
                        val nx = dragX.value + amount.x * (1f - (abs(dragX.value) / (threshold * 3f)).coerceIn(0f, 0.8f))
                        dragX.snapTo(nx)
                        dragY.snapTo((dragY.value + amount.y).coerceIn(-threshold * 2f, 0f))
                    }
                }
            }
            .clayClick(strength = 0.25f, label = "Open player", onClick = onOpen)
            .clay(Clay.Bar, androidx.compose.foundation.shape.RoundedCornerShape(22.dp)),
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DealSwap(key = track.id, direction = lastDir, modifier = Modifier.size(44.dp)) {
                Art(track.artworkUrl, track.title, Modifier.fillMaxSize(), Radii.Thumb)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = GrooveType.Small, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HeartButton(liked = track.isLiked, onToggle = onLike, box = 40.dp, iconSize = 20.dp)
            MorphPlayPause(state.isPlaying, onToggle, size = 40.dp, kind = Clay.Mocha, iconScale = 0.45f)
            FlatIcon(GrooveIcons.Next, "Next", onNext, box = 40.dp, iconSize = 20.dp)
        }
        // Progress hairline along the bottom edge.
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .height(2.dp)
                .background(p.divider, Radii.Pill),
        ) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(p.bronzeInk, Radii.Pill))
        }
    }
}

// ========================================================================= broadcast banner

/** Admin message card from the design ("Important · 12 min · pinned"). */
@Composable
fun BroadcastBanner(message: AdminBroadcastMessage, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val p = groove
    val (toneColor, toneLabel) = when (message.type.lowercase()) {
        "alert" -> p.alert to "Important"
        "update" -> p.bronzeInk to "Feature update"
        "warning" -> p.bronzeInk to "Heads up"
        else -> p.sage to "Info"
    }
    val ago = remember(message.createdAt) { relativeTime(message.createdAt) }
    Column(
        modifier
            .fillMaxWidth()
            .clay(Clay.Satin, Radii.Tile)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(toneColor, Radii.Circle))
            Spacer(Modifier.width(8.dp))
            MonoLabel(toneLabel, color = toneColor)
            if (!message.dismissible) {
                Spacer(Modifier.width(6.dp))
                Icon(GrooveIcons.Pin, contentDescription = "Pinned", tint = p.inkSecondary, modifier = Modifier.size(13.dp))
            }
            Spacer(Modifier.weight(1f))
            MonoLabel(ago)
            if (message.dismissible) FlatIcon(GrooveIcons.Close, "Dismiss", onDismiss, box = 32.dp, iconSize = 16.dp, tint = p.inkSecondary)
            else Spacer(Modifier.width(10.dp))
        }
        if (message.title.isNotBlank()) Text(message.title, style = GrooveType.Item, color = p.ink, modifier = Modifier.padding(end = 10.dp))
        if (message.body.isNotBlank()) Text(message.body, style = GrooveType.Meta.copy(fontSize = GrooveType.BodyS.fontSize), color = p.inkSecondary, modifier = Modifier.padding(top = 2.dp, end = 10.dp))
    }
}

fun relativeTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val diff = (System.currentTimeMillis() - epochMs).coerceAtLeast(0L) / 1000L
    return when {
        diff < 60 -> "now"
        diff < 3600 -> "${diff / 60} min"
        diff < 86_400 -> "${diff / 3600} h"
        else -> "${diff / 86_400} d"
    }
}

// =================================================================================== sheets

/** Bottom sheet in the off-white/mocha ground with the carved grabber from the design. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClaySheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartial: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = groove
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartial),
        containerColor = p.ground,
        contentColor = p.ink,
        scrimColor = p.scrim,
        shape = Radii.Sheet,
        dragHandle = { Grabber(Modifier.padding(top = 10.dp, bottom = 4.dp)) },
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), content = content)
    }
}

/** Title row used at the top of sheets and full-screen routes. */
@Composable
fun SheetHeader(title: String, onClose: (() -> Unit)?, modifier: Modifier = Modifier, closeIcon: ImageVector = GrooveIcons.Close, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = GrooveType.TitleS, color = groove.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
        if (onClose != null) FlatIcon(closeIcon, "Close", onClose, modifier = Modifier.offset(x = 10.dp))
    }
}

/** Header for pushed screens: back chevron, title, optional actions. */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlatIcon(GrooveIcons.ChevronLeft, "Back", onBack)
        Spacer(Modifier.width(4.dp))
        Text(title, style = GrooveType.TitleS, color = groove.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

// ===================================================================================== menu

data class MenuEntry(val label: String, val icon: ImageVector, val destructive: Boolean = false, val onClick: () -> Unit)

/**
 * Clay pop-up menu anchored to its parent's top-end corner. It grows out of the corner it was
 * opened from and its rows ripple in one after another.
 */
@Composable
fun ClayMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    entries: List<MenuEntry>,
    modifier: Modifier = Modifier,
    width: Dp = 252.dp,
    yOffset: Dp = 44.dp,
) {
    if (!expanded) return
    val p = groove
    val density = LocalDensity.current
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(0.72f, 520f)) }
    Popup(
        alignment = Alignment.TopEnd,
        offset = with(density) { IntOffset(0, yOffset.roundToPx()) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier
                .padding(8.dp)
                .widthIn(min = 200.dp)
                .width(width)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(1f, 0f)
                    val g = grow.value
                    scaleX = 0.6f + 0.4f * g
                    scaleY = 0.4f + 0.6f * g
                    alpha = g.coerceIn(0f, 1f)
                }
                .clay(Clay.Sheet, Radii.Tile)
                .padding(6.dp),
        ) {
            entries.forEachIndexed { i, e ->
                if (e.destructive && i > 0) Box(Modifier.padding(vertical = 4.dp, horizontal = 8.dp).fillMaxWidth().height(1.dp).background(p.divider))
                val rowIn = ((grow.value * 1.6f) - i * 0.12f).coerceIn(0f, 1f)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .graphicsLayer { alpha = rowIn; translationY = (1f - rowIn) * -8.dp.toPx() }
                        .clip(Radii.Thumb)
                        .clayClick(strength = 0.2f) { onDismiss(); e.onClick() }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ink = if (e.destructive) p.alert else p.ink
                    Icon(e.icon, contentDescription = null, tint = if (e.destructive) p.alert else p.inkSecondary, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(e.label, style = GrooveType.BodyS.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = ink)
                }
            }
        }
    }
}

/** A "more" button that owns its [ClayMenu]. */
@Composable
fun MoreButton(entries: List<MenuEntry>, contentDescription: String, modifier: Modifier = Modifier, box: Dp = 44.dp, tint: Color = groove.ink) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FlatIcon(GrooveIcons.More, contentDescription, { open = true }, box = box, tint = tint)
        ClayMenu(open, { open = false }, entries, yOffset = box)
    }
}

// ================================================================================== dialogs

/** Clay confirm dialog for destructive or important actions. */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    val p = groove
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        val pop = remember { Animatable(0.85f) }
        LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.6f, 420f)) }
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.85f) / 0.15f).coerceIn(0f, 1f) }
                .clay(Clay.Sheet, Radii.Card)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = GrooveType.TitleS, color = p.ink)
            Text(body, style = GrooveType.BodyS, color = p.inkSecondary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.groove.music.ui.design.ClayButton("Cancel", onDismiss, Modifier.weight(1f), kind = Clay.Cream, size = com.groove.music.ui.design.ButtonSize.Medium)
                Row(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clayClick { onConfirm(); onDismiss() }
                        .clay(if (destructive) Clay.Mocha else Clay.Bronze, Radii.Pill),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(confirmLabel, style = GrooveType.ButtonS, color = if (destructive) p.bronze else p.onBronze)
                }
            }
        }
    }
}
