package com.groove.music.ui.screens.accounts

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import com.groove.music.data.remote.accounts.AccountImportRepository
import com.groove.music.data.remote.accounts.GoogleConsentBridge
import com.groove.music.domain.model.ImportablePlaylist
import com.groove.music.domain.model.MusicService
import com.groove.music.domain.model.Playlist
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** UI access to Google / YouTube Music sign-in, connected accounts and account imports. */
@HiltViewModel
class AccountsViewModel @Inject constructor(
    private val repository: AccountImportRepository,
    private val consentBridge: GoogleConsentBridge,
) : ViewModel() {
    val connectedAccounts = repository.connectedAccounts
    val importState = repository.state
    val busy = repository.busy
    val refreshingPlaylistIds = repository.refreshing
    val pickerRequest = repository.pickerRequest
    val notices = repository.notices
    val googleConsentRequests = consentBridge.requests

    fun signInWithGoogle() = repository.signInWithGoogle()

    fun connectYouTube() = repository.connectYouTube()

    fun disconnect(service: MusicService) = repository.disconnect(service)

    fun loadPlaylists(service: MusicService) = repository.loadPlaylists(service)

    fun importPlaylists(service: MusicService, selection: List<ImportablePlaylist>) =
        repository.importPlaylists(service, selection)

    fun cancelImport() = repository.cancelImport()

    fun clearResults() = repository.clearResults()

    fun consumePickerRequest() = repository.consumePickerRequest()

    fun refreshPlaylist(playlist: Playlist) = repository.refreshPlaylist(playlist)

    fun onGoogleConsentResult(resultCode: Int, data: Intent?) = consentBridge.deliver(resultCode, data)
}
