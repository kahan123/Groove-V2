package com.groove.music.data.mediastore

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class AudioImportResult(val added: Int, val alreadyThere: Int, val failed: Int)

/** "Add from files": copies songs people already have into Groove's folder so they play offline. */
@Singleton
class LocalAudioImporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    suspend fun import(uris: List<Uri>): AudioImportResult = withContext(Dispatchers.IO) {
        var added = 0
        var already = 0
        var failed = 0
        for (uri in uris.distinct()) {
            val ok = runCatching {
                val name = displayName(uri)?.replace(Regex("""[\\/:*?"<>|]"""), " ")?.trim()?.takeIf { it.isNotBlank() }
                    ?: "Song ${System.currentTimeMillis()}"
                val ext = name.substringAfterLast('.', "").lowercase()
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.takeIf { it.startsWith("audio/") }
                    ?: context.contentResolver.getType(uri)?.takeIf { it.startsWith("audio/") }
                    ?: error("Not an audio file")
                if (GrooveMusicFolder.contains(context, name)) {
                    already++
                    return@runCatching
                }
                context.contentResolver.openInputStream(uri)?.use { input ->
                    GrooveMusicFolder.write(context, name, mime) { out -> input.copyTo(out) }
                } ?: error("Couldn't open the file")
                added++
            }.isSuccess
            if (!ok) failed++
        }
        AudioImportResult(added, already, failed)
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}
