package com.groove.music.ui.screens.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.BuildConfig
import com.groove.music.domain.model.AppUpdateInfo
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.groove

private const val Fallback = "https://groove-studio-app.vercel.app/"

internal fun openExternalBrowserUrl(context: Context, url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val pm = context.packageManager
    val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
    val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(probeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
    }
    val defaultResolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.resolveActivity(probeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.resolveActivity(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
    }
    val browserPkg = defaultResolved?.activityInfo?.packageName
        ?.takeIf { it != context.packageName && !it.contains("resolver", ignoreCase = true) }
        ?: candidates.firstOrNull { it.activityInfo?.packageName != context.packageName }?.activityInfo?.packageName

    val launchIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!browserPkg.isNullOrBlank()) setPackage(browserPkg)
    }
    if (runCatching { context.startActivity(launchIntent) }.isSuccess) return true

    val selector = Intent(Intent.ACTION_VIEW, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        selector = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
    }
    return runCatching { context.startActivity(selector) }.isSuccess
}

@Composable
fun UpdateDialog(update: AppUpdateInfo, main: MainViewModel) {
    val p = groove
    val context = LocalContext.current
    val player by main.playerState.collectAsStateWithLifecycle()
    var openError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(update.latestVersionCode, player.isPlaying) {
        if (update.mandatory && player.isPlaying) main.playbackController.pause()
    }
    val pop = remember { Animatable(0.8f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.5f, 300f)) }
    fun open() {
        openError = null
        val raw = update.directApkUrl.takeIf { it.startsWith("https://") }
            ?: update.websiteUrl.takeIf { it.startsWith("https://") }
            ?: Fallback
        if (!openExternalBrowserUrl(context, raw)) {
            openExternalBrowserUrl(context, Fallback)
            openError = "Open $raw in your browser"
            Toast.makeText(context, "Could not open browser. Visit groove-studio-app.vercel.app", Toast.LENGTH_LONG).show()
        }
    }
    Dialog(
        onDismissRequest = { if (!update.mandatory) main.dismissAppUpdateDialog() },
        properties = DialogProperties(dismissOnBackPress = !update.mandatory, dismissOnClickOutside = !update.mandatory, usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.8f) / 0.2f).coerceIn(0f, 1f) }
                .clay(Clay.Sheet, Radii.Card)
                .padding(24.dp),
        ) {
            Box(Modifier.size(56.dp).clay(Clay.Bronze, Radii.Tile), contentAlignment = Alignment.Center) {
                Icon(GrooveIcons.Download, contentDescription = null, tint = p.onBronze, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(16.dp))
            MonoLabel(if (update.mandatory) "Required update" else "Update available", color = if (update.mandatory) p.alert else p.bronzeInk)
            Spacer(Modifier.height(6.dp))
            Text("Groove ${update.latestVersionName} is ready", style = GrooveType.TitleS, color = p.ink)
            Spacer(Modifier.height(8.dp))
            Text(
                if (update.mandatory) "Version ${BuildConfig.VERSION_NAME} can no longer sync with Groove Cloud. Install this update to keep your library and playlists in sync."
                else update.releaseNotes.ifBlank { "Fresh fixes and polish. Your library and settings stay as they are." },
                style = GrooveType.BodyS,
                color = p.inkSecondary,
            )
            if (update.mandatory && update.releaseNotes.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(update.releaseNotes, style = GrooveType.Small, color = p.inkSecondary, maxLines = 6)
            }
            if (!openError.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(openError!!, style = GrooveType.Small, color = p.alert)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ClayButton("Download & install", { open() }, Modifier.weight(1.5f), icon = GrooveIcons.Download)
                ClayButton(if (update.mandatory) "Quit" else "Later", {
                    if (update.mandatory) (context as? Activity)?.finishAffinity() else main.dismissAppUpdateDialog()
                }, Modifier.weight(1f), kind = Clay.Cream)
            }
            Spacer(Modifier.height(10.dp))
            Text("Downloads the APK from the Groove website", style = GrooveType.Small, color = p.inkMuted, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
