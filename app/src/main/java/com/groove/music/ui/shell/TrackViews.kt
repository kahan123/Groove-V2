package com.groove.music.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.DislikeButton
import com.groove.music.ui.design.EqBars
import com.groove.music.ui.design.FieldLabel
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HairDivider
import com.groove.music.ui.design.HeartButton
import com.groove.music.ui.design.Mosaic
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Menu entries for a track, depending on where it was opened. */
fun trackMenuEntries(
    track: Track,
    context: MenuContext,
    actions: AppActions,
    onRemoveFromPlaylist: (() -> Unit)? = null,
): List<MenuEntry> = buildList {
    add(MenuEntry("Play next", GrooveIcons.Next) { actions.playNext(track) })
    add(MenuEntry("Add to queue", GrooveIcons.Queue) { actions.addToQueue(track) })
    if (track.sourceType == AudioSourceType.STREAM) add(MenuEntry("Start smart radio", GrooveIcons.Radio) { actions.radio(track) })
    add(MenuEntry("Add to playlist", GrooveIcons.Add) { actions.addToPlaylist(track) })
    if (track.sourceType == AudioSourceType.STREAM) add(MenuEntry("Send to a friend", GrooveIcons.Share) { actions.sendToFriend(com.groove.music.ui.screens.social.SendItem.Song(track)) })
    if (track.sourceType == AudioSourceType.STREAM) {
        add(MenuEntry(if (track.isDownloaded) "Remove download" else "Download", GrooveIcons.Download) { actions.download(track) })
    }
    if (track.isLocal) add(MenuEntry("Edit details & cover", GrooveIcons.Image) { actions.editTrack(track) })
    if (track.artistId != null) add(MenuEntry("Go to artist", GrooveIcons.User) { actions.openArtist(track.artistId) })
    if (track.albumId != null) add(MenuEntry("Go to album", GrooveIcons.Vinyl) { actions.openAlbum(track.albumId) })
    add(MenuEntry(if (track.isDisliked) "Show in Smart Queue again" else "Hide from Smart Queue", GrooveIcons.ThumbDown) { actions.dislike(track) })
    if (context is MenuContext.InPlaylist && onRemoveFromPlaylist != null) {
        add(MenuEntry("Remove from playlist", GrooveIcons.Trash, destructive = true, onClick = onRemoveFromPlaylist))
    }
}

/**
 * The track row from the system sheet: 48 art, title + meta, like, dislike, more. The playing
 * row shows live bars over its art; disliked rows fade back.
 */
@Composable
fun TrackRow(
    track: Track,
    queue: List<Track>,
    modifier: Modifier = Modifier,
    currentId: String? = null,
    isPlaying: Boolean = false,
    context: MenuContext = MenuContext.General,
    meta: String? = null,
    showDislike: Boolean = true,
    showLike: Boolean = true,
    leadingIndex: Int? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = groove
    val actions = LocalActions.current
    val current = currentId == track.id
    val dim by animateFloatAsState(if (track.isDisliked) 0.5f else 1f, tween(300), label = "dim")
    val titleInk by animateColorAsState(if (current) p.bronzeInk else p.ink, tween(240), label = "title_ink")
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .clayClick(strength = 0.18f, haptic = false) { onClick?.invoke() ?: actions.play(track, queue) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIndex != null) {
            Text("$leadingIndex", style = GrooveType.Numeric.copy(fontSize = GrooveType.TitleS.fontSize), color = p.inkSecondary, modifier = Modifier.width(30.dp))
        }
        Box(Modifier.size(48.dp).graphicsLayer { alpha = dim }) {
            Art(track.artworkUrl, track.title, Modifier.size(48.dp), Radii.Thumb)
            if (current) {
                Box(Modifier.size(48.dp).background(p.scrim.copy(alpha = 0.45f), Radii.Thumb), contentAlignment = Alignment.Center) {
                    EqBars(isPlaying, color = p.bronzeTop)
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).graphicsLayer { alpha = dim }) {
            Text(track.title, style = GrooveType.Item, color = titleInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.isDownloaded) {
                    Icon(GrooveIcons.Download, contentDescription = "Downloaded", tint = p.bronzeInk, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                }
                val badge = track.streamQuality.badgeText.takeIf { it.isNotBlank() && track.streamQuality.isLossless }
                Text(
                    meta ?: listOfNotNull(track.artist, badge).joinToString(" · "),
                    style = GrooveType.Meta,
                    color = p.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showLike) HeartButton(track.isLiked, { actions.like(track) }, box = 40.dp, iconSize = 20.dp)
        if (showDislike) DislikeButton(track.isDisliked, { actions.dislike(track) }, box = 36.dp, iconSize = 18.dp)
        MoreButton(trackMenuEntries(track, context, actions, onRemoveFromPlaylist), "More actions for ${track.title}", box = 36.dp)
    }
}

// =========================================================================== add to playlist

@Composable
fun AddToPlaylistSheet(track: Track, playlists: List<Playlist>, onDismiss: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    var newName by remember { mutableStateOf("") }
    ClaySheet(onDismiss) {
        SheetHeader("Add to playlist", onDismiss)
        Text("${track.title} · ${track.artist}", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            WellField(
                newName, { newName = it }, "New playlist name",
                modifier = Modifier.weight(1f),
                leading = GrooveIcons.Add,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (newName.isNotBlank()) { actions.main.createPlaylistWithTrack(newName.trim(), track); onDismiss() }
                }),
            )
            Spacer(Modifier.width(10.dp))
            ClayButton("Create", { actions.main.createPlaylistWithTrack(newName.trim(), track); onDismiss() }, size = ButtonSize.Medium, enabled = newName.isNotBlank())
        }
        Spacer(Modifier.height(12.dp))
        val editable = playlists.filter { it.isEditable }
        if (editable.isEmpty()) {
            Text("No playlists yet. Name one above.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(vertical = 16.dp))
        } else {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(editable, key = { it.id }) { pl ->
                    val has = pl.tracks.any { it.id == track.id }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clayClick(strength = 0.15f, enabled = !has) { actions.main.addTrackToPlaylist(pl.id, track); onDismiss() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Mosaic(pl.collageArtworkUrls.ifEmpty { listOfNotNull(pl.artworkUrl) }, pl.name, Modifier.size(48.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.trackCount} songs", style = GrooveType.Meta, color = p.inkSecondary)
                        }
                        if (has) Icon(GrooveIcons.Check, contentDescription = "Already added", tint = p.bronzeInk, modifier = Modifier.size(20.dp))
                    }
                    HairDivider()
                }
            }
        }
    }
}

// ============================================================================== edit details

@Composable
fun EditTrackSheet(track: Track, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(track.artist) }
    var album by remember { mutableStateOf(track.album.orEmpty()) }
    var cover by remember { mutableStateOf(track.artworkUrl.orEmpty()) }
    ClaySheet(onDismiss) {
        SheetHeader("Edit details", onDismiss)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art(cover.ifBlank { null }, title, Modifier.size(72.dp), Radii.Tile)
            Spacer(Modifier.width(14.dp))
            Text("Local file · changes stay on this device and sync to your other devices.", style = GrooveType.Meta, color = groove.inkSecondary)
        }
        Spacer(Modifier.height(16.dp))
        FieldLabel("Title"); WellField(title, { title = it }, "Title", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        FieldLabel("Artist"); WellField(artist, { artist = it }, "Artist", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        FieldLabel("Album"); WellField(album, { album = it }, "Album (optional)", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        FieldLabel("Cover image link"); WellField(cover, { cover = it }, "https://… (optional)", Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
        ClayButton(
            "Save",
            {
                actions.main.saveEditedTrackMetadata(track.id, title.trim(), artist.trim(), album.trim().ifBlank { null }, cover.trim().ifBlank { null })
                onDismiss()
            },
            Modifier.fillMaxWidth(),
            enabled = title.isNotBlank(),
        )
    }
}

@Composable
fun PlaylistMosaicTile(playlist: Playlist, modifier: Modifier = Modifier) {
    if (com.groove.music.ui.design.isGrooveCover(playlist.artworkUrl)) {
        com.groove.music.ui.design.Art(playlist.artworkUrl, playlist.name, modifier, Radii.Tile)
        return
    }
    Mosaic(
        playlist.collageArtworkUrls.ifEmpty { playlist.tracks.mapNotNull { it.artworkUrl }.distinct().take(4) }.ifEmpty { listOfNotNull(playlist.artworkUrl) },
        playlist.name,
        modifier,
        Radii.Tile,
    )
}
