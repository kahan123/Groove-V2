package com.groove.music.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.domain.model.BrowseCategory
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.SearchResult
import com.groove.music.domain.model.SearchSuggestion
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val isSearchActive: Boolean = false,
    val selectedFilter: SearchFilter = SearchFilter.SONGS,
    val isLoading: Boolean = false,
    val isCategoriesLoading: Boolean = true,
    val suggestions: List<SearchSuggestion> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val browseCategories: List<BrowseCategory> = emptyList(),
    val searchResult: SearchResult? = null,
    val errorMessage: String? = null,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val libraryRepository: LibraryRepository,
    private val cloudSyncRepository: CloudSyncRepository,
) : ViewModel() {

    private val queryFlow = MutableStateFlow("")
    private val searchActiveFlow = MutableStateFlow(false)
    private val filterFlow = MutableStateFlow(SearchFilter.SONGS)
    private val loadingFlow = MutableStateFlow(false)
    private val categoriesLoadingFlow = MutableStateFlow(true)
    private val suggestionsFlow = MutableStateFlow<List<SearchSuggestion>>(emptyList())
    private val categoriesFlow = MutableStateFlow<List<BrowseCategory>>(emptyList())
    private val resultFlow = MutableStateFlow<SearchResult?>(null)
    private val errorFlow = MutableStateFlow<String?>(null)
    private var searchJob: Job? = null

    private val trackFlagsFlow = combine(
        libraryRepository.observeLikedTrackIds(),
        libraryRepository.observeDislikedTrackIds(),
        libraryRepository.observeDownloadedTracks(),
    ) { likedIds, dislikedIds, downloaded ->
        Triple(likedIds, dislikedIds, downloaded.map { it.id }.toSet())
    }

    val uiState: StateFlow<SearchUiState> = combine(
        queryFlow,
        searchActiveFlow,
        filterFlow,
        loadingFlow,
        categoriesLoadingFlow,
        suggestionsFlow,
        libraryRepository.observeSearchHistory(12),
        categoriesFlow,
        resultFlow,
        errorFlow,
        trackFlagsFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val flagsTriple = values[10] as Triple<Set<String>, Set<String>, Set<String>>
        val (likedIds, dislikedIds, downloadedIds) = flagsTriple
        val rawRes = values[8] as SearchResult?
        val hydratedRes = rawRes?.copy(
            tracks = rawRes.tracks.map { t ->
                t.copy(
                    isLiked = t.id in likedIds,
                    isDisliked = t.id in dislikedIds,
                    isDownloaded = t.id in downloadedIds,
                )
            }
        )
        @Suppress("UNCHECKED_CAST")
        SearchUiState(
            query = values[0] as String,
            isSearchActive = values[1] as Boolean,
            selectedFilter = values[2] as SearchFilter,
            isLoading = values[3] as Boolean,
            isCategoriesLoading = values[4] as Boolean,
            suggestions = values[5] as List<SearchSuggestion>,
            recentSearches = values[6] as List<String>,
            browseCategories = values[7] as List<BrowseCategory>,
            searchResult = hydratedRes,
            errorMessage = values[9] as String?,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    init {
        loadCategories()
        observeLiveSuggestions()
    }

    private fun loadCategories() {
        viewModelScope.launch {
            categoriesLoadingFlow.value = true
            musicRepository.getBrowseCategories()
                .onSuccess { list ->
                    categoriesFlow.value = list
                }
            categoriesLoadingFlow.value = false
        }
    }

    private fun observeLiveSuggestions() {
        viewModelScope.launch {
            queryFlow
                .debounce(220L)
                .distinctUntilChanged()
                .collectLatest { q ->
                    if (q.isBlank()) {
                        suggestionsFlow.value = emptyList()
                    } else if (resultFlow.value?.query != q) {
                        suggestionsFlow.value = musicRepository.getSearchSuggestions(q)
                    }
                }
        }
    }

    fun onQueryChanged(newQuery: String) {
        queryFlow.value = newQuery
        if (newQuery.isBlank()) {
            resultFlow.value = null
            suggestionsFlow.value = emptyList()
        }
    }

    fun setSearchActive(active: Boolean) {
        searchActiveFlow.value = active
        if (!active && queryFlow.value.isBlank()) {
            resultFlow.value = null
        }
    }

    fun selectFilter(filter: SearchFilter) {
        filterFlow.value = filter
        cloudSyncRepository.trackAction(
            type = "search_filter_change",
            targetId = filter.name,
            targetTitle = filter.label,
        )
        val q = queryFlow.value.trim()
        if (q.isNotBlank()) {
            executeSearch(q, filter)
        }
    }

    fun submitSearch(query: String = queryFlow.value) {
        val clean = query.trim()
        if (clean.isBlank()) return
        queryFlow.value = clean
        searchActiveFlow.value = true
        suggestionsFlow.value = emptyList()
        executeSearch(clean, filterFlow.value)
    }

    private fun executeSearch(query: String, filter: SearchFilter) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            loadingFlow.value = true
            errorFlow.value = null
            libraryRepository.saveSearchQuery(query)
            cloudSyncRepository.trackAction(
                type = "search_submit",
                targetTitle = query,
                metadata = mapOf("filter" to filter.name),
                triggerVaultSync = true,
            )

            musicRepository.search(query, filter)
                .onSuccess { res ->
                    resultFlow.value = res
                }
                .onFailure { err ->
                    errorFlow.value = err.localizedMessage ?: "Search failed"
                }
            loadingFlow.value = false
        }
    }

    fun removeSearchHistory(query: String) {
        viewModelScope.launch {
            libraryRepository.deleteSearchQuery(query)
            cloudSyncRepository.trackAction(
                type = "search_history_remove",
                targetTitle = query,
                triggerVaultSync = true,
            )
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            libraryRepository.clearSearchHistory()
            cloudSyncRepository.trackAction(
                type = "search_history_clear",
                triggerVaultSync = true,
            )
        }
    }
}
