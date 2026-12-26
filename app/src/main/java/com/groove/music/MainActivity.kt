package com.groove.music

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Track
import com.groove.music.ui.MainViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            results[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        if (audioGranted) {
            mainViewModel.scanLocalAudio()
        }
    }

    @Inject
    lateinit var accountImportRepository: com.groove.music.data.remote.accounts.AccountImportRepository

    /** Made before the activity starts, so it can ask for permissions and files. */
    private var water: com.groove.music.water.WaterScreen? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.IS_LAB_UI) water = com.groove.music.water.WaterScreen(this, mainViewModel)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        window.decorView.setBackgroundColor(if (BuildConfig.IS_LAB_UI) 0xFF09090B.toInt() else 0xFF05060A.toInt())
        requestEssentialPermissions()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
            mainViewModel.recordAppOpened(intent?.action)
        }

        if (BuildConfig.IS_LAB_UI) {
            setContent { com.groove.music.lab.GrooveLabApp(mainViewModel = mainViewModel) }
        } else {
            water!!.show(again = savedInstanceState != null)
        }
    }

    override fun onResume() {
        super.onResume()
        mainViewModel.checkForAppUpdates(silent = true)
        mainViewModel.onAppForeground()
    }

    override fun onStop() {
        super.onStop()
        mainViewModel.onAppBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun requestEssentialPermissions() {
        val toRequest = mutableListOf<String>()
        val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        // Your own music files: asked for when you open them in the library, not before.
        if (ContextCompat.checkSelfPermission(this, audioPerm) == PackageManager.PERMISSION_GRANTED) mainViewModel.scanLocalAudio()
        // Android 8–9 need it to save downloads and added songs into Music/Groove.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            toRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        // Notifications are about friends and messages, so the question comes once you're signed in.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            lifecycleScope.launch(Guard.handler) {
                mainViewModel.cloudAccount.first { it.isSignedIn }
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            toRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        if (toRequest.isNotEmpty()) {
            permissionLauncher.launch(toRequest.toTypedArray())
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return

        // A tapped notification: open the chat, request or profile it's about.
        intent.getStringExtra(com.groove.music.social.GroovePush.EXTRA_OPEN)?.let { route ->
            mainViewModel.openRoute(route)
            intent.removeExtra(com.groove.music.social.GroovePush.EXTRA_OPEN)
            return
        }

        // Handle voice search / Android Auto ("Play <query> on Groove")
        if (intent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            mainViewModel.playVoiceRequest(
                com.groove.music.player.VoiceRequest.from(intent.getStringExtra(SearchManager.QUERY), intent.extras)
            )
            // Handled once; don't replay it when the screen rotates or the app returns.
            intent.action = null
            return
        }

        // Handle Share-to-Groove (`ACTION_SEND` text/plain) or HTTP deep links
        val sharedText = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            Intent.ACTION_VIEW -> {
                val uri = intent.data
                if (uri != null && (uri.scheme == "http" || uri.scheme == "https" || uri.scheme == "groove")) {
                    uri.toString()
                } else {
                    null
                }
            }
            else -> null
        }

        if (!sharedText.isNullOrBlank()) {
            // A room or a friend: the screens know what to do with those.
            if (sharedText.startsWith("groove://jam/") || sharedText.startsWith("groove://friend/")) return mainViewModel.submitIncomingImportUrl(sharedText)
            if (sharedText.startsWith("groove://share/")) return mainViewModel.submitIncomingImportUrl(sharedText)
            val urlRegex = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)
            val url = urlRegex.find(sharedText)?.value ?: sharedText
            val parsedHost = runCatching { android.net.Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
            val isGrooveHost = parsedHost in setOf(
                "groove-core-api.vercel.app",
                "groove-studio-app.vercel.app",
                "groove-v3-api.vercel.app",
                "groove-music-studio.vercel.app",
            )
            val isSpotifyHost = parsedHost in setOf("open.spotify.com", "spotify.link", "spoti.fi")
            val isYoutubeHost = parsedHost in setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
            when {
                isGrooveHost && (url.contains("jam=") || url.contains("friend=") || url.contains("code=")) -> {
                    mainViewModel.submitIncomingImportUrl(url)
                }
                com.groove.music.data.remote.importer.ForeignPlaylists.isAppleMusic(url) || com.groove.music.data.remote.importer.ForeignPlaylists.isJioSaavn(url) -> {
                    mainViewModel.submitIncomingImportUrl(url)
                }
                isGrooveHost && (url.contains("/downloads/", ignoreCase = true) || url.endsWith("#download")) -> {
                    com.groove.music.ui.screens.update.openExternalBrowserUrl(this, url)
                }
                (isSpotifyHost && (url.contains("/playlist") || url.contains("/album") || parsedHost != "open.spotify.com")) ||
                    (isYoutubeHost && url.contains("list=")) -> {
                    mainViewModel.submitIncomingImportUrl(url)
                }
                else -> {
                    val ytId = if (isYoutubeHost) extractYoutubeVideoId(url) else null
                    if (ytId != null) {
                        mainViewModel.playIncomingSharedVideoId(ytId)
                    } else if (isSpotifyHost && url.contains("/track")) {
                        mainViewModel.submitIncomingImportUrl(url)
                    }
                }
            }
            return
        }

        // Local audio file opener
        if (intent.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            if (uri.scheme?.lowercase() !in setOf("content", "file")) return
            val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Local Audio"
            val track = Track(
                id = "local_intent_${uri.toString().hashCode()}",
                title = fileName.substringBeforeLast('.'),
                artist = "Local File",
                durationMs = 0L,
                sourceType = AudioSourceType.LOCAL,
                localUri = uri.toString(),
                streamQuality = AudioQualityInfo(codec = "AUDIO", bitrateKbps = 0, sourceLabel = "Local"),
            )
            mainViewModel.playbackController.playTrack(track)
        }
    }

    private fun extractYoutubeVideoId(url: String): String? {
        val patterns = listOf(
            Regex("""(?:v=|/)([a-zA-Z0-9_-]{11})(?:[?&/]|$)"""),
            Regex("""youtu\.be/([a-zA-Z0-9_-]{11})"""),
        )
        for (p in patterns) {
            val match = p.find(url)
            if (match != null) return match.groupValues[1]
        }
        return null
    }
}
