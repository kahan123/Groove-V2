package com.groove.music.ui.shell

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveLogo
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.KilnGlow
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * First-run help: "What's new" when you open a new version, "Welcome" for a new account, then one
 * guided tour of the whole app that opens each screen and points at what to tap.
 */

/** Which version's "What's new" has been seen on this device. */
object Onboarding {
    const val VERSION = "6.0.0"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("groove_onboarding", Context.MODE_PRIVATE)
    fun whatsNewSeen(ctx: Context) = prefs(ctx).getString("whats_new_seen", null) == VERSION
    fun markSeen(ctx: Context) = prefs(ctx).edit().putString("whats_new_seen", VERSION).apply()
}

enum class Intro { WhatsNew, Welcome }

@Stable
class TourController {
    /** The intro card on screen, if any. */
    var intro by mutableStateOf<Intro?>(null)
    /** The tour step on screen, or -1 when the tour isn't running. */
    var step by mutableIntStateOf(-1)
    val running get() = step >= 0
    internal val targets = mutableStateMapOf<String, Rect>()

    fun showWhatsNew() { step = -1; intro = Intro.WhatsNew }
    fun startTour() { intro = null; step = 0 }
}

val LocalTour = staticCompositionLocalOf<TourController?> { null }

/** Marks something the tour can point at. */
fun Modifier.tourTarget(key: String): Modifier = composed {
    val tour = LocalTour.current ?: return@composed this
    DisposableEffect(key) { onDispose { tour.targets.remove(key) } }
    this.onGloballyPositioned { c -> if (c.isAttached) tour.targets[key] = c.boundsInRoot() }
}

private data class TourStep(
    val route: String,
    val tab: Boolean,
    val target: String?,
    val icon: ImageVector,
    val title: String,
    val body: String,
    val isNew: Boolean = false,
)

private val Steps = listOf(
    TourStep(Routes.Home, true, "dock_home", GrooveIcons.Home, "Home", "Mixes and picks made from what you play, your recent playlists, and moods for any time of day."),
    TourStep(Routes.Explore, true, "search_field", GrooveIcons.Search, "Search", "Find songs, albums and artists, or paste a Spotify or YouTube link to bring a playlist in."),
    TourStep(Routes.Hooks, true, "dock_hooks", GrooveIcons.Bolt, "Hooks", "The best part of song after song, with music videos. Swipe up for the next one, like or dislike to tune the feed, and send one to a friend.", isNew = true),
    TourStep(Routes.Library, true, "dock_library", GrooveIcons.Library, "Library", "Liked songs, your playlists, downloads and the songs on your phone, all in one place."),
    TourStep(Routes.Home, true, "mini_player", GrooveIcons.Lyrics, "The player", "Open the player from the bar at the bottom. Switch Song / Video to watch the music video, and in Lyrics tap Clip to pick lines and send them.", isNew = true),
    TourStep(Routes.Home, true, "home_messages", GrooveIcons.Chat, "Messages", "Send songs and lyric clips, react with a long-press, start Listen together, or type @Groove for songs you'll both like.", isNew = true),
    TourStep("friends?tab=friends", false, "friends_suggest", GrooveIcons.Users, "Friends", "Add people by their Groove name, or pick from suggestions: mutual friends and people with your taste.", isNew = true),
    TourStep(Routes.Community, false, "community_tabs", GrooveIcons.Star, "Community", "Weekly charts and curator badges, playlist battles, asks, public Jam rooms, taste twins, and your music personality.", isNew = true),
    TourStep(Routes.Chat, false, "ai_composer", GrooveIcons.Sparkle, "Groove AI", "Ask for a mood, a playlist, or what a lyric means. It knows what you've been playing."),
    TourStep(Routes.Sound, false, "sound_moods", GrooveIcons.Equalizer, "Sound", "Slowed + reverb and Nightcore in one tap, plus Loudness normalize, Vocal reduce and Spatial orbit.", isNew = true),
    TourStep(Routes.Home, true, "account", GrooveIcons.User, "Your account", "Tap your picture for friends, Community, Groove AI, Sound and Settings. You can take this tour again from Settings."),
)

private data class Feature(val icon: ImageVector, val title: String, val body: String)

private val WhatsNew = listOf(
    Feature(GrooveIcons.Image, "A whole new look", "Porcelain, red lacquer and glass, lit by the cover of whatever you're playing."),
    Feature(GrooveIcons.Sparkle, "Light that moves with you", "Tilt your phone: the light in the room and the shine on the covers follow."),
    Feature(GrooveIcons.Queue, "Covers you can throw", "In the player, throw the cover left for the next song or right for the last one. Tap it twice to like."),
    Feature(GrooveIcons.Vinyl, "Start from Home", "The song you're on is right there on Home, record and all."),
    Feature(GrooveIcons.Lyrics, "Bigger lyrics", "Words you can read from across the room."),
)

private val Welcome = listOf(
    Feature(GrooveIcons.Home, "Made for you", "Home fills with mixes from what you play and like."),
    Feature(GrooveIcons.Bolt, "Hooks", "The best part of song after song, with music videos."),
    Feature(GrooveIcons.Search, "Search anything", "Songs, albums, artists, or paste a playlist link."),
    Feature(GrooveIcons.Users, "Friends and messages", "Send songs and clips, and listen together."),
    Feature(GrooveIcons.Star, "Community", "Charts, battles, asks and public Jam rooms."),
    Feature(GrooveIcons.Sparkle, "Groove AI", "Playlists for any mood, and what a lyric means."),
)

/** The intro card and the tour, drawn over the whole app. */
@Composable
fun OnboardingLayer(tour: TourController, actions: AppActions, userName: String?) {
    val ctx = LocalContext.current
    AnimatedVisibility(
        tour.intro != null,
        enter = fadeIn(tween(380)) + scaleIn(tween(520, easing = FastOutSlowInEasing), initialScale = 1.04f),
        exit = fadeOut(tween(260)),
    ) {
        val kind = tour.intro ?: Intro.WhatsNew
        IntroScreen(
            kind,
            userName,
            onTour = {
                Onboarding.markSeen(ctx)
                tour.startTour()
            },
            onLater = {
                Onboarding.markSeen(ctx)
                tour.intro = null
            },
        )
    }
    if (tour.running) TourOverlay(tour, actions)
}

@Composable
private fun IntroScreen(kind: Intro, userName: String?, onTour: () -> Unit, onLater: () -> Unit) {
    val p = groove
    BackHandler(onBack = onLater)
    val list = if (kind == Intro.WhatsNew) WhatsNew else Welcome
    val logo = remember { Animatable(0f) }
    LaunchedEffect(Unit) { logo.animateTo(1f, spring(0.55f, Spring.StiffnessLow)) }
    val t = rememberInfiniteTransition(label = "intro")
    val float by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "float")
    Box(
        Modifier.fillMaxSize().background(p.ground)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        KilnGlow(listOf(p.bronze, p.bronzeBottom, p.mocha), Modifier.fillMaxSize(), energy = 0.25f, intensity = 1f)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 22.dp).padding(top = 28.dp, bottom = 170.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GrooveLogo(
                    size = 64.dp,
                    modifier = Modifier.graphicsLayer {
                        scaleX = 0.6f + 0.4f * logo.value
                        scaleY = scaleX
                        alpha = logo.value
                        translationY = float.dp.toPx()
                        rotationZ = (1f - logo.value) * -20f
                    },
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.riseIn(0, "intro_head")) {
                    MonoLabel(if (kind == Intro.WhatsNew) "VERSION ${Onboarding.VERSION}" else "YOUR ACCOUNT IS READY", color = p.bronzeInk)
                    Text("Groove", style = GrooveType.TitleS, color = p.ink)
                }
            }
            Spacer(Modifier.height(22.dp))
            Text(
                if (kind == Intro.WhatsNew) "What's new" else "Welcome${userName?.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}",
                style = GrooveType.Title,
                color = p.ink,
                modifier = Modifier.riseIn(1, "intro_title"),
            )
            Text(
                if (kind == Intro.WhatsNew) "The biggest Groove update yet. Here's what changed, then a quick tour to see it all."
                else "Here's what you can do. Take a one-minute tour and we'll show you where everything is.",
                style = GrooveType.Body,
                color = p.inkSecondary,
                modifier = Modifier.padding(top = 6.dp).riseIn(2, "intro_sub"),
            )
            Spacer(Modifier.height(20.dp))
            list.forEachIndexed { i, f ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).riseIn(i + 3, "intro_${kind}_$i", baseDelayMs = 120)
                        .clay(Clay.Satin, Radii.Tile).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp).clay(if (i == 0) Clay.Bronze else Clay.Mocha, Radii.Circle), contentAlignment = Alignment.Center) {
                        Icon(f.icon, contentDescription = null, tint = if (i == 0) p.onBronze else p.onMocha, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.title, style = GrooveType.Item, color = p.ink)
                        Text(f.body, style = GrooveType.BodyS, color = p.inkSecondary)
                    }
                }
            }
        }
        // Actions stay at the bottom over a fade.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, p.ground.copy(alpha = 0.92f), p.ground)))
                .navigationBarsPadding().padding(horizontal = 22.dp).padding(top = 36.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ClayButton("Show me around", onTour, Modifier.fillMaxWidth(), icon = GrooveIcons.ChevronRight)
            Spacer(Modifier.height(10.dp))
            Text(
                if (kind == Intro.WhatsNew) "Maybe later" else "Skip the tour",
                style = GrooveType.ButtonS,
                color = p.inkSecondary,
                modifier = Modifier.clip(Radii.Pill).clayClick(strength = 0.3f, onClick = onLater).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun TourOverlay(tour: TourController, actions: AppActions) {
    val p = groove
    val density = LocalDensity.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val index = tour.step.coerceIn(0, Steps.lastIndex)
    val step = Steps[index]

    fun finish() {
        tour.step = -1
        actions.popToHome()
    }
    fun go(i: Int) { if (i > Steps.lastIndex) finish() else tour.step = i.coerceAtLeast(0) }
    BackHandler { if (index == 0) finish() else go(index - 1) }

    // Open the step's screen.
    LaunchedEffect(index) {
        if (step.tab && index == Steps.lastIndex) actions.popToHome()
        else if (step.tab) actions.tab(step.route)
        else actions.open(step.route)
    }

    // The spotlight follows its target (it may slide in with the screen).
    val target = step.target?.let { tour.targets[it] }
    val l = remember { Animatable(0f) }
    val tp = remember { Animatable(0f) }
    val r = remember { Animatable(0f) }
    val b = remember { Animatable(0f) }
    val hole = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        val pad = with(density) { 8.dp.toPx() }
        if (target == null || target.width < 2f) {
            hole.animateTo(0f, tween(200))
            return@LaunchedEffect
        }
        val goal = target.inflate(pad)
        if (!placed || hole.value < 0.05f) {
            l.snapTo(goal.left); tp.snapTo(goal.top); r.snapTo(goal.right); b.snapTo(goal.bottom)
            placed = true
        } else {
            val s = spring<Float>(0.82f, 320f)
            launch { l.animateTo(goal.left, s) }
            launch { tp.animateTo(goal.top, s) }
            launch { r.animateTo(goal.right, s) }
            launch { b.animateTo(goal.bottom, s) }
        }
        hole.animateTo(1f, tween(320))
    }
    // A target that never shows (nothing playing, AI off) just gets the card in the middle.
    var waited by remember(index) { mutableStateOf(false) }
    LaunchedEffect(index) { delay(900); waited = true }

    val t = rememberInfiniteTransition(label = "tour")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing)), label = "pulse")
    val ringColor = p.bronze

    BoxWithConstraints(
        Modifier.fillMaxSize()
            // The app underneath doesn't take taps during the tour.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
    ) {
        val hv = hole.value
        val rect = Rect(l.value, tp.value, r.value, b.value)
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            drawRect(Color.Black.copy(alpha = 0.74f))
            if (hv > 0.01f) {
                val c = rect.center
                val w = rect.width * (0.6f + 0.4f * hv)
                val h = rect.height * (0.6f + 0.4f * hv)
                val radius = CornerRadius(minOf(22.dp.toPx(), h / 2f))
                drawRoundRect(Color.Black, Offset(c.x - w / 2, c.y - h / 2), Size(w, h), radius, blendMode = BlendMode.Clear, alpha = hv)
                val grow = 10.dp.toPx() * pulse
                drawRoundRect(
                    ringColor.copy(alpha = (1f - pulse) * 0.9f * hv),
                    Offset(c.x - w / 2 - grow, c.y - h / 2 - grow),
                    Size(w + grow * 2, h + grow * 2),
                    CornerRadius(radius.x + grow),
                    style = Stroke(2.5.dp.toPx()),
                )
                drawRoundRect(ringColor.copy(alpha = 0.95f * hv), Offset(c.x - w / 2, c.y - h / 2), Size(w, h), radius, style = Stroke(2.dp.toPx()))
            }
        }

        val screenH = with(density) { maxHeight.toPx() }
        val gap = with(density) { 18.dp.toPx() }
        val hasHole = hv > 0.5f
        val below = !hasHole || rect.center.y < screenH * 0.5f
        val show = hasHole || waited || step.target == null
        AnimatedVisibility(show, enter = fadeIn(tween(220)), exit = fadeOut(tween(120))) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .layout { m, c ->
                        val pl = m.measure(c)
                        layout(c.maxWidth, c.maxHeight.coerceAtLeast(pl.height)) {
                            val y = when {
                                !hasHole -> (screenH - pl.height) / 2f
                                below -> (rect.bottom + gap).coerceAtMost(screenH - pl.height - gap * 2)
                                else -> (rect.top - gap - pl.height).coerceAtLeast(gap * 2)
                            }
                            pl.place(0, y.toInt())
                        }
                    },
            ) {
                AnimatedContent(
                    index,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(260, delayMillis = 60)) + slideInVertically(tween(320)) { it / 6 * dir }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 8 * dir })
                    },
                    label = "tourCard",
                ) { i ->
                    TourCard(Steps[i], i, onBack = { go(i - 1) }, onNext = { go(i + 1) }, onSkip = { scope.launch { finish() } })
                }
            }
        }
    }
}

@Composable
private fun TourCard(step: TourStep, index: Int, onBack: () -> Unit, onNext: () -> Unit, onSkip: () -> Unit) {
    val p = groove
    val last = index == Steps.lastIndex
    Column(Modifier.fillMaxWidth().clay(Clay.Sheet, Radii.Card).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clay(Clay.Bronze, Radii.Circle), contentAlignment = Alignment.Center) {
                Icon(step.icon, contentDescription = null, tint = p.onBronze, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(step.title, style = GrooveType.TitleS, color = p.ink)
                    if (step.isNew) {
                        Spacer(Modifier.width(8.dp))
                        Tag("New", tone = TagTone.Live)
                    }
                }
                MonoLabel("${index + 1} OF ${Steps.size}")
            }
            Text("Skip", style = GrooveType.ButtonS, color = p.inkSecondary, modifier = Modifier.clip(Radii.Pill).clayClick(strength = 0.3f, onClick = onSkip).padding(horizontal = 12.dp, vertical = 8.dp))
        }
        Text(step.body, style = GrooveType.Body, color = p.ink, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(top = 14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Progress: one dot per step, the current one stretched.
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Steps.indices.forEach { i ->
                    val w by androidx.compose.animation.core.animateDpAsState(if (i == index) 18.dp else 6.dp, tween(260), label = "dot")
                    Box(Modifier.height(6.dp).width(w).clip(Radii.Pill).background(if (i <= index) p.bronze else p.inkMuted.copy(alpha = 0.4f)))
                }
            }
            if (index > 0) {
                ClayButton("Back", onBack, kind = Clay.Cream, size = ButtonSize.Small)
                Spacer(Modifier.width(8.dp))
            }
            ClayButton(if (last) "Done" else "Next", onNext, size = ButtonSize.Small, icon = if (last) GrooveIcons.Check else null)
        }
    }
}

/** Puts the tour controller where screens can mark targets and Settings can replay it. */
@Composable
fun ProvideTour(tour: TourController, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTour provides tour, content = content)
}

/** Decides what to show when you arrive in the app: Welcome for a new account, else What's new once. */
@Composable
fun rememberStartupIntro(tour: TourController, userId: String?, newAccountId: String?, onConsumedNewAccount: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(userId, newAccountId) {
        if (userId == null) return@LaunchedEffect
        delay(700)
        when {
            newAccountId != null && newAccountId == userId -> {
                onConsumedNewAccount()
                Onboarding.markSeen(ctx)
                tour.intro = Intro.Welcome
            }
            !Onboarding.whatsNewSeen(ctx) && tour.intro == null && !tour.running -> tour.intro = Intro.WhatsNew
        }
    }
}

