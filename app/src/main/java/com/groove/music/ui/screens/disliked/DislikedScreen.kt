package com.groove.music.ui.screens.disliked

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import com.groove.music.ui.shell.relativeTime

@Composable
fun DislikedScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val disliked by main.dislikedTracks.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = disliked.filter { filter.isBlank() || it.title.contains(filter, true) || it.artist.contains(filter, true) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") {
            ScreenHeader("Disliked", actions::back) {
                if (disliked.isNotEmpty()) Text("${disliked.size}", style = GrooveType.MonoNum, color = p.inkSecondary, modifier = Modifier.padding(end = 14.dp))
            }
        }
        item("intro") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Kept out of Smart Queue, radio and picks. Tastes change — bring any song back.", style = GrooveType.BodyS, color = p.inkSecondary)
                if (disliked.size > 6) {
                    Spacer(Modifier.height(14.dp))
                    WellField(filter, { filter = it }, "Filter", Modifier.fillMaxWidth(), leading = GrooveIcons.Search, height = 46.dp)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        if (disliked.isEmpty()) {
            item("empty") { EmptyState(GrooveIcons.ThumbDown, "Nothing disliked", "Songs you thumb down are hidden from Smart Queue and radio. They'll show up here.") }
        }
        itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
            Row(
                Modifier.animateItem().padding(horizontal = 20.dp).fillMaxWidth().height(68.dp).riseIn(i, "dis_${t.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Art(t.artworkUrl, t.title, Modifier.size(48.dp), Radii.Thumb)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val ago = t.addedAt.takeIf { it > 0 }?.let { " · " + relativeTime(it) }.orEmpty()
                    Text(t.artist + ago, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "Restore",
                    style = GrooveType.Label,
                    color = p.ink,
                    modifier = Modifier
                        .clayClick(strength = 0.5f) {
                            main.toggleDislike(t)
                            actions.toast("${t.title} is back", action = "Undo") { main.toggleDislike(t) }
                        }
                        .clay(Clay.Cream, Radii.Pill)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        if (disliked.size > 1) {
            item("all") {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClayButton("Restore all", {
                        val all = disliked.toList()
                        all.forEach(main::toggleDislike)
                        actions.toast("Restored ${all.size} songs", action = "Undo") { all.forEach(main::toggleDislike) }
                    }, Modifier.weight(1f), kind = Clay.Cream, size = ButtonSize.Medium)
                    ClayButton("Done", actions::back, Modifier.weight(1f), size = ButtonSize.Medium)
                }
            }
        }
        item("pad") { Box(Modifier.height(8.dp)) }
    }
}
