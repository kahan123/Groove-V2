package com.groove.music.data.mediastore

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Groove's own folder on the phone, Music/Groove. Downloads are saved here, songs added from files
 * are copied here, and "Local files" only lists what is in it — never the rest of the phone's audio
 * (call recordings, voice notes, ringtones).
 */
object GrooveMusicFolder {
    /** What people see in their file manager. */
    const val LABEL = "Music/Groove"

    /** MediaStore relative path (Android 10+). */
    val RELATIVE_PATH = "${Environment.DIRECTORY_MUSIC}/Groove/"

    /** Where versions before 4.5 saved downloads; still listed so nothing goes missing. */
    val LEGACY_RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/Groove Music/"

    @Suppress("DEPRECATION")
    fun legacyFileDir(): File = File(Environment.getExternalStorageDirectory(), LEGACY_RELATIVE_PATH)

    @Suppress("DEPRECATION")
    fun fileDir(): File = File(Environment.getExternalStorageDirectory(), RELATIVE_PATH)

    /** True if a song with this file name is already in the folder. */
    fun contains(context: Context, displayName: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return runCatching {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                    arrayOf(RELATIVE_PATH, displayName),
                    null,
                )?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
        }
        return File(fileDir(), displayName).exists()
    }

    /**
     * Writes a new audio file into the folder and returns its address. The phone reads its tags
     * (title, artist, length) once the write finishes.
     */
    fun write(context: Context, displayName: String, mimeType: String, writeTo: (OutputStream) -> Unit): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Couldn't create $displayName in $LABEL")
            try {
                resolver.openOutputStream(itemUri, "w")?.use(writeTo) ?: error("Couldn't write to $LABEL")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                return itemUri
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw t
            }
        }
        val dir = fileDir()
        if (!dir.exists() && !dir.mkdirs()) error("Storage permission is needed to save into $LABEL")
        var dest = File(dir, displayName)
        if (dest.exists()) {
            dest = File(dir, "${displayName.substringBeforeLast('.')}_${System.currentTimeMillis() % 10000}.${displayName.substringAfterLast('.', "mp3")}")
        }
        FileOutputStream(dest).use(writeTo)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
        return Uri.fromFile(dest)
    }
}
