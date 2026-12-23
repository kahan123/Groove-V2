package com.groove.music.lab

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.groove.music.lab.design.LabMotion
import com.groove.music.lab.design.lab
import kotlinx.coroutines.launch

/**
 * Silky 120 FPS GPU-composited navigation host.
 * - Zero page shrinking (scaleX == scaleY == 1.0f always).
 * - Animation progress is read ONLY inside graphicsLayer{} -> ZERO recomposition per frame.
 * - Soft feathered depth shadow + gentle 18% parallax glide.
 * - 1:1 left-edge swipe back with VelocityTracker flick support.
 */
@Stable
data class LabStackEntry(
    val key: String,
    val route: String,
) {
    val store: ViewModelStore = ViewModelStore()
}

internal enum class WipeMode { None, Push, Pop, Tab }

@Stable
class LabCurtainController(
    startRoute: String,
    private val hostActivity: ComponentActivity?,
) {
    private var seq = 0L
    val stack = mutableStateListOf(LabStackEntry("e_0", startRoute))
    val current: LabStackEntry get() = stack.last()
    val currentRoute: String get() = current.route
    val canPop: Boolean get() = stack.size > 1

    internal var departing by mutableStateOf<LabStackEntry?>(null)
    internal var wipeMode by mutableStateOf(WipeMode.None)
    internal var tabDir by mutableStateOf(1)
    internal val progress = Animatable(1f)
    internal var isDragging by mutableStateOf(false)

    private val tabStores = mutableMapOf<String, LabStackEntry>()

    private fun entryForTab(route: String): LabStackEntry =
        tabStores.getOrPut(route) { LabStackEntry("tab_${route}", route) }

    fun navigate(route: String) {
        if (route == currentRoute) return
        if (wipeMode != WipeMode.None) finishTransition()
        val prev = current
        departing = prev
        wipeMode = WipeMode.Push
        stack.add(LabStackEntry("e_${++seq}", route))
    }

    fun selectTab(route: String) {
        if (route == currentRoute && stack.size == 1) return
        if (wipeMode != WipeMode.None) finishTransition()
        val prev = current
        val oldIdx = TabOrder.indexOf(prev.route)
        val newIdx = TabOrder.indexOf(route)
        tabDir = if (oldIdx >= 0 && newIdx >= 0 && newIdx < oldIdx) -1 else 1
        while (stack.isNotEmpty()) {
            val top = stack.removeAt(stack.lastIndex)
            if (top.route !in LabRoutes.Tabs) top.store.clear()
        }
        departing = prev
        wipeMode = WipeMode.Tab
        stack.add(entryForTab(route))
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        if (wipeMode != WipeMode.None) finishTransition()
        val popped = stack.removeAt(stack.lastIndex)
        departing = popped
        wipeMode = WipeMode.Pop
        return true
    }

    fun clearAll() {
        stack.forEach { if (it.route !in LabRoutes.Tabs) it.store.clear() }
        tabStores.values.forEach { it.store.clear() }
        tabStores.clear()
    }

    internal fun finishTransition() {
        val d = departing
        if (d != null && d.route !in LabRoutes.Tabs && stack.none { it.key == d.key }) {
            d.store.clear()
        }
        departing = null
        wipeMode = WipeMode.None
        isDragging = false
    }

    internal fun ownerFor(entry: LabStackEntry): ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
        override val viewModelStore: ViewModelStore get() = entry.store
        override val defaultViewModelProviderFactory: ViewModelProvider.Factory
            get() = hostActivity?.defaultViewModelProviderFactory ?: ViewModelProvider.NewInstanceFactory()
        override val defaultViewModelCreationExtras: CreationExtras
            get() = hostActivity?.defaultViewModelCreationExtras ?: CreationExtras.Empty
    }

    private companion object {
        val TabOrder = listOf(LabRoutes.Home, LabRoutes.Search, LabRoutes.Hooks, LabRoutes.Library)
    }
}

@Composable
fun rememberLabCurtainController(startRoute: String = LabRoutes.Home): LabCurtainController {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx as? ComponentActivity }
    val ctrl = remember(activity) { LabCurtainController(startRoute, activity) }
    DisposableEffect(ctrl) { onDispose { ctrl.clearAll() } }
    return ctrl
}

@Composable
fun LabCurtainHost(
    controller: LabCurtainController,
    modifier: Modifier = Modifier,
    content: @Composable (route: String) -> Unit,
) {
    val p = lab
    val holder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val edgeWidthPx = with(density) { 28.dp.toPx() }
    val shadowWidthPx = with(density) { 28.dp.toPx() }
    var hostWidthPx by remember { mutableIntStateOf(1) }

    val active = controller.current
    val departing = controller.departing
    val mode = controller.wipeMode

    LaunchedEffect(active.key, mode) {
        if (mode == WipeMode.None || controller.isDragging) return@LaunchedEffect
        controller.progress.snapTo(0f)
        when (mode) {
            WipeMode.Push -> controller.progress.animateTo(1f, tween(340, easing = LabMotion.SilkEase))
            WipeMode.Pop -> controller.progress.animateTo(1f, tween(300, easing = LabMotion.SilkEase))
            WipeMode.Tab -> controller.progress.animateTo(1f, tween(150, easing = LabMotion.EaseOut))
            WipeMode.None -> {}
        }
        controller.finishTransition()
    }

    BackHandler(enabled = controller.canPop) {
        controller.pop()
    }

    Box(
        modifier
            .fillMaxSize()
            .background(p.canvas)
            .onSizeChanged { hostWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(controller.canPop) {
                if (!controller.canPop) return@pointerInput
                var startedFromEdge = false
                var dragPx = 0f
                val vt = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (offset.x <= edgeWidthPx && controller.canPop && controller.wipeMode == WipeMode.None) {
                            startedFromEdge = true
                            dragPx = 0f
                            vt.resetTracking()
                            val top = controller.stack.lastOrNull() ?: return@detectHorizontalDragGestures
                            controller.isDragging = true
                            controller.departing = top
                            controller.wipeMode = WipeMode.Pop
                            scope.launch { controller.progress.snapTo(0f) }
                        }
                    },
                    onDragEnd = {
                        if (!startedFromEdge) return@detectHorizontalDragGestures
                        startedFromEdge = false
                        val fraction = (dragPx / hostWidthPx.toFloat()).coerceIn(0f, 1f)
                        val vx = vt.calculateVelocity().x
                        val shouldPop = fraction > 0.28f || vx > 700f
                        scope.launch {
                            val spec = spring<Float>(dampingRatio = 0.94f, stiffness = Spring.StiffnessMediumLow)
                            if (shouldPop) {
                                controller.progress.animateTo(1f, spec)
                                if (controller.stack.size > 1) {
                                    val popped = controller.stack.removeAt(controller.stack.lastIndex)
                                    popped.store.clear()
                                }
                            } else {
                                controller.progress.animateTo(0f, spec)
                            }
                            controller.finishTransition()
                        }
                    },
                    onDragCancel = {
                        if (!startedFromEdge) return@detectHorizontalDragGestures
                        startedFromEdge = false
                        scope.launch {
                            controller.progress.animateTo(0f, tween(200, easing = LabMotion.SilkEase))
                            controller.finishTransition()
                        }
                    },
                ) { change, amt ->
                    if (!startedFromEdge) return@detectHorizontalDragGestures
                    change.consume()
                    vt.addPosition(change.uptimeMillis, change.position)
                    dragPx = (dragPx + amt).coerceIn(0f, hostWidthPx.toFloat())
                    scope.launch { controller.progress.snapTo(dragPx / hostWidthPx.toFloat()) }
                }
            },
    ) {
        val underneathEntry: LabStackEntry? = when {
            controller.isDragging && controller.stack.size >= 2 -> controller.stack[controller.stack.lastIndex - 1]
            mode == WipeMode.Push -> departing
            mode == WipeMode.Pop -> active
            mode == WipeMode.Tab -> departing
            else -> null
        }
        val topEntry: LabStackEntry = if (controller.isDragging) departing ?: active else when (mode) {
            WipeMode.Push -> active
            WipeMode.Pop -> departing ?: active
            WipeMode.Tab -> active
            WipeMode.None -> active
        }

        // Underlying screen — animated strictly inside graphicsLayer{} (zero recomposition!)
        if (underneathEntry != null && mode != WipeMode.None) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val t = controller.progress.value
                        translationX = when (mode) {
                            WipeMode.Push -> -hostWidthPx * 0.20f * t
                            WipeMode.Pop -> -hostWidthPx * 0.20f * (1f - t)
                            else -> 0f
                        }
                        alpha = if (mode == WipeMode.Tab) (1f - t) else 1f
                    },
            ) {
                RenderEntry(controller, holder, underneathEntry, content)
                if (mode == WipeMode.Push || mode == WipeMode.Pop) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val t = controller.progress.value
                                alpha = if (mode == WipeMode.Push) 0.34f * t else 0.34f * (1f - t)
                            }
                            .background(Color.Black),
                    )
                }
            }
        }

        // Top screen — full scale always, smooth feathered left shadow, zero recomposition!
        val showSlideShadow = (mode == WipeMode.Push || mode == WipeMode.Pop) && departing != null
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val t = controller.progress.value
                    translationX = when (mode) {
                        WipeMode.Push -> hostWidthPx * (1f - t)
                        WipeMode.Pop -> hostWidthPx * t
                        else -> 0f
                    }
                    alpha = if (mode == WipeMode.Tab) t else 1f
                }
                .drawWithContent {
                    if (showSlideShadow) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.28f),
                                startX = -shadowWidthPx,
                                endX = 0f,
                            ),
                            topLeft = Offset(-shadowWidthPx, 0f),
                            size = Size(shadowWidthPx, size.height),
                        )
                    }
                    drawContent()
                },
        ) {
            RenderEntry(controller, holder, topEntry, content)
        }
    }
}

@Composable
private fun RenderEntry(
    controller: LabCurtainController,
    holder: androidx.compose.runtime.saveable.SaveableStateHolder,
    entry: LabStackEntry,
    content: @Composable (String) -> Unit,
) {
    val owner = remember(entry.key) { controller.ownerFor(entry) }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        holder.SaveableStateProvider(entry.key) {
            content(entry.route)
        }
    }
}
