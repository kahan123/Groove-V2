package com.groove.music.ui.screens.hooks

import androidx.lifecycle.ViewModel
import com.groove.music.domain.model.Track
import com.groove.music.player.SnippetPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * Thin screen bridge over the app-scoped [HookFeedStore] so leaving the Hooks tab keeps the
 * cached queue, hook timings, taste scores, and last viewed page intact.
 */
@HiltViewModel
class HooksViewModel @Inject constructor(
    private val store: HookFeedStore,
) : ViewModel() {
    val snippet: SnippetPlayer get() = store.snippet
    val items: StateFlow<List<HookFeedStore.Item>> get() = store.items
    val loading: StateFlow<Boolean> get() = store.loading
    val needsArtists: StateFlow<Boolean> get() = store.needsArtists
    val ready: StateFlow<Boolean> get() = store.ready
    val initialPage: StateFlow<Int> get() = store.initialPage
    val popularArtists: List<String> get() = store.popularArtists

    init {
        store.ensureInitialized()
    }

    fun chooseArtists(names: List<String>) = store.chooseArtists(names)
    fun signal(track: Track, kind: String) = store.signal(track, kind)
    fun flush() = store.flush()
    fun loadMore() = store.loadMore()
    fun boost(track: Track, atIndex: Int) = store.boost(track, atIndex)
    suspend fun ensure(index: Int) = store.ensure(index)
    fun keyOf(track: Track, page: Int) = store.keyOf(track, page)
    fun warm(index: Int) = store.warm(index)
    fun setCurrentPage(page: Int) = store.setCurrentPage(page)

    companion object {
        const val VIDEO_HEIGHT = 360
    }
}
