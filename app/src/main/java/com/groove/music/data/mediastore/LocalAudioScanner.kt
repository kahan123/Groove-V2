@file:Suppress("DEPRECATION")

package com.groove.music.data.mediastore

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Track
import com.groove.music.domain.usecase.AudioQualityFormatter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalAudioScanner @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /**
     * Songs in Groove's folder (Music/Groove, plus where older versions saved downloads) — not the
     * rest of the phone's audio. Files whose media id or path is in [skipIds]/[skipPaths] (Groove's
     * own downloads, already listed under Downloads) are left out. Null if the phone wouldn't answer.
     */
    suspend fun scanDeviceAudio(skipIds: Set<Long> = emptySet(), skipPaths: Set<String> = emptySet()): List<Track>? = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.DATE_ADDED)
            @Suppress("DEPRECATION") add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
            }
        }.toTypedArray()

        val (selection, args) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to
                arrayOf("${GrooveMusicFolder.RELATIVE_PATH}%", "${GrooveMusicFolder.LEGACY_RELATIVE_PATH}%")
        } else {
            "${MediaStore.Audio.Media.DATA} LIKE ? OR ${MediaStore.Audio.Media.DATA} LIKE ?" to
                arrayOf("%/${GrooveMusicFolder.RELATIVE_PATH}%", "%/${GrooveMusicFolder.LEGACY_RELATIVE_PATH}%")
        }
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        val scanned = runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                args,
                sortOrder,
            )?.use { cursor ->
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }

                val albumArtBaseUri = Uri.parse("content://media/external/audio/albumart")

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val durationMs = cursor.getLong(durationCol)
                    // 0 = length not read yet (a file just added); only skip real short clips.
                    if (durationMs in 1L until 5_000L) continue
                    if (id in skipIds) continue
                    if (dataCol >= 0 && cursor.getString(dataCol)?.let { it in skipPaths } == true) continue

                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(nameCol)?.substringBeforeLast('.')
                        ?: "Unknown Track"
                    val rawArtist = cursor.getString(artistCol)
                    val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") {
                        "Unknown Artist"
                    } else {
                        rawArtist
                    }
                    val album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val albumId = cursor.getLong(albumIdCol)
                    val mimeType = cursor.getString(mimeCol)
                    val fileName = cursor.getString(nameCol)
                    val bitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0
                    val addedSec = cursor.getLong(addedCol)

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id,
                    ).toString()

                    val artUri = if (albumId > 0) {
                        ContentUris.withAppendedId(albumArtBaseUri, albumId).toString()
                    } else {
                        null
                    }

                    tracks.add(
                        Track(
                            id = "local_$id",
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = albumId.takeIf { it > 0 }?.toString(),
                            durationMs = durationMs,
                            artworkUrl = artUri,
                            sourceType = AudioSourceType.LOCAL,
                            localUri = contentUri,
                            streamQuality = AudioQualityFormatter.fromLocalMimeAndBitrate(
                                mimeType = mimeType,
                                bitrateBps = bitrateBps,
                                fileName = fileName,
                            ),
                            isDownloaded = true,
                            addedAt = addedSec * 1000L,
                        )
                    )
                }
            }
        }.isSuccess

        if (scanned) tracks else null
    }
}
