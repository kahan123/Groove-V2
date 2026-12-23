package com.groove.music.ui.screens.player

import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.groove.music.domain.model.Track
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.groove
import com.groove.music.ui.screens.social.SendItem
import com.groove.music.ui.shell.LocalActions
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The music video's picture. Its sound comes from the main player (same video, same timeline), so
 * this follows the player's clock and play/pause; it never makes a sound.
 */
@OptIn(UnstableApi::class)
@Composable
fun MusicVideoStage(main: MainViewModel, track: Track, position: State<Long>, isPlaying: Boolean, modifier: Modifier = Modifier) {
    val p = groove
    val context = LocalContext.current
    var url by remember(track.id) { mutableStateOf<String?>(null) }
    var failed by remember(track.id) { mutableStateOf(false) }
    var ready by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(track.id) {
        url = main.snippet.videoOnlyUrl(track.id, 360)
        if (url == null) failed = true
    }
    val player = remember(track.id) {
        main.snippet.createVideoPlayer().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) ready = true }
                override fun onPlayerError(error: PlaybackException) { failed = true }
            })
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(url) {
        val u = url ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(Uri.parse(u)))
        player.prepare()
        player.seekTo(position.value)
    }
    // Follow the main player.
    LaunchedEffect(player, isPlaying) {
        while (true) {
            if (ready) {
                val target = position.value
                if (abs(player.currentPosition - target) > 400) player.seekTo(target)
                player.playWhenReady = isPlaying
            }
            delay(500)
        }
    }
    Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(Radii.Card).background(Color.Black), contentAlignment = Alignment.Center) {
        if (!ready || failed) {
            Art(track.artworkUrl, track.id, Modifier.fillMaxSize(), Radii.Card)
            Text(
                if (failed) "The video won't load, the song keeps playing" else "Loading the video…",
                style = GrooveType.ButtonS,
                color = p.ink,
                modifier = Modifier.clay(Clay.Bar, Radii.Pill).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (!failed) {
            AndroidView(
                factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
                modifier = Modifier.fillMaxSize().then(if (ready) Modifier else Modifier.background(Color.Transparent)),
                onRelease = { player.clearVideoTextureView(it) },
            )
        }
    }
}

/** Picking lyric lines to send: shows the pick, plays it, sends it. */
@Composable
fun ClipBar(main: MainViewModel, track: Track, clip: GrooveSocial.Clip?, tooLong: Boolean) {
    val p = groove
    val actions = LocalActions.current
    Column(Modifier.padding(horizontal = 24.dp).fillMaxWidth().clay(Clay.Well, Radii.Card).padding(12.dp)) {
        if (clip == null) {
            Text("Tap the first and last line you want to send. Up to 8 lines, 45 seconds.", style = GrooveType.BodyS, color = p.inkSecondary)
        } else {
            val secs = ((clip.endMs - clip.startMs) / 1000).coerceAtLeast(1)
            Text("${clip.lines.size} ${if (clip.lines.size == 1) "line" else "lines"} · $secs s", style = GrooveType.Item, color = p.ink)
            if (tooLong) Text("Too long: 8 lines and 45 seconds at most", style = GrooveType.Small, color = p.alert)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClayButton("Preview", { main.snippet.play("lyric-preview", track, clip.startMs, clip.endMs) }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Play, enabled = !tooLong)
                ClayButton("Send to a friend", { main.snippet.stop(); actions.sendToFriend(SendItem.Clip(track, clip)) }, size = ButtonSize.Small, icon = GrooveIcons.Share, enabled = !tooLong)
            }
        }
    }
}
