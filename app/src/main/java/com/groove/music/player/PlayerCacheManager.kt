package com.groove.music.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.StreamResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class PlayerCacheManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val streamResolver: StreamResolver,
    private val libraryRepository: LibraryRepository,
    private val mp3DownloadExporter: Mp3DownloadExporter,
    private val downloadNotificationHelper: DownloadNotificationHelper,
) {
    private val cacheDirectory = File(context.cacheDir, "groove_media_cache")

    val simpleCache: SimpleCache by lazy {
        val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
        val databaseProvider = StandaloneDatabaseProvider(context)
        SimpleCache(cacheDirectory, evictor, databaseProvider)
    }

    private val _downloadingTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingTrackIds: StateFlow<Set<String>> = _downloadingTrackIds.asStateFlow()

    fun createCacheDataSourceFactory(): DataSource.Factory {
        val okHttpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(USER_AGENT)

        val defaultUpstreamFactory = DefaultDataSource.Factory(context, okHttpFactory)

        val resolvingFactory = ResolvingDataSource.Factory(
            defaultUpstreamFactory,
            object : ResolvingDataSource.Resolver {
                override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                    val uri = dataSpec.uri
                    if (uri.scheme == "groove") {
                        val videoId = uri.lastPathSegment
                            ?: throw IOException("Missing track id in URI: $uri")
                        val resolved = streamResolver.resolveStreamBlocking(videoId)
                            ?: throw IOException("Unable to resolve stream URL for $videoId")
                        return dataSpec.buildUpon()
                            .setUri(Uri.parse(resolved.url))
                            .setKey("track_$videoId")
                            .build()
                    }
                    return dataSpec
                }
            },
        )

        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(resolvingFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** OkHttp HTTP data source with Chrome User-Agent (for direct media/video streams). */
    fun createHttpDataSourceFactory(): DataSource.Factory =
        OkHttpDataSource.Factory(okHttpClient).setUserAgent(USER_AGENT)

    /** Cached data source for music-video-only streams used by Hooks & Player video switch. */
    fun createVideoCacheDataSourceFactory(): DataSource.Factory {
        val upstream = DefaultDataSource.Factory(context, createHttpDataSourceFactory())
        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    suspend fun downloadTrack(
        track: Track,
        emitNotification: Boolean = true,
        onProgress: (Int) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (track.isLocal) {
            libraryRepository.markTrackDownloaded(track, true)
            onProgress(100)
            return@withContext Result.success(Unit)
        }
        if (track.id in _downloadingTrackIds.value) {
            return@withContext Result.success(Unit)
        }
        _downloadingTrackIds.update { it + track.id }
        val rawTemp = File(context.cacheDir, "dl_raw_${track.id}.tmp")
        var lastNotifiedPct = -1
        fun reportStage(pct: Int, stage: String) {
            val clamped = pct.coerceIn(0, 100)
            onProgress(clamped)
            if (emitNotification && clamped != lastNotifiedPct) {
                lastNotifiedPct = clamped
                downloadNotificationHelper.notifySongProgress(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    percent = clamped,
                    stage = stage,
                )
            }
        }
        try {
            if (emitNotification) {
                downloadNotificationHelper.notifySongStarting(track.id, track.title, track.artist)
            }
            onProgress(0)

            var resolved = streamResolver.resolveDownloadStream(track.id, forceRefresh = false).getOrThrow()
            var downloadedOk = fetchStreamToFile(resolved.url, rawTemp) { frac ->
                reportStage(5 + (frac * 55f).toInt(), "Downloading stream")
            }
            if (!downloadedOk) {
                streamResolver.invalidate(track.id)
                resolved = streamResolver.resolveDownloadStream(track.id, forceRefresh = true).getOrThrow()
                downloadedOk = fetchStreamToFile(resolved.url, rawTemp) { frac ->
                    reportStage(5 + (frac * 55f).toInt(), "Downloading stream")
                }
            }
            if (!downloadedOk || !rawTemp.exists() || rawTemp.length() < 1024L) {
                error("Failed to download audio stream")
            }

            // As it came, in a file every player understands. (Converting it to MP3 only made it worse.)
            val file = File(context.cacheDir, "dl_done_${track.id}.tmp")
            val exportedUri = try {
                val cover = track.artworkUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                    runCatching { okHttpClient.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body.bytes().takeIf { it.size < 3_000_000 && (it.firstOrNull() == 0xFF.toByte() || it.firstOrNull() == 0x89.toByte()) } else null } }.getOrNull()
                }
                reportStage(80, "Saving")
                val made = AudioSaver.save(rawTemp, file, SongTags(track.title, track.artist, track.album, cover))
                val name = "${track.title.trim()} - ${track.artist.trim()}".replace(Regex("""[\\/:*?"<>|]"""), "_").replace(Regex("""\s+"""), " ").trim().take(86).ifBlank { "groove_${track.id}" }
                com.groove.music.data.mediastore.GrooveMusicFolder.write(context, "$name.${made.extension}", made.mime) { out -> file.inputStream().use { it.copyTo(out) } }
            } finally {
                file.delete()
            }

            libraryRepository.markTrackDownloaded(
                track = track.copy(localUri = exportedUri.toString(), streamQuality = resolved.quality.copy(sourceLabel = "Saved")),
                downloaded = true,
                exportedUri = exportedUri.toString(),
            )
            onProgress(100)
            if (emitNotification) {
                downloadNotificationHelper.notifySongCompleted(track.id, track.title, track.artist)
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            if (emitNotification) {
                downloadNotificationHelper.notifySongFailed(
                    trackId = track.id,
                    title = track.title,
                    reason = t.message ?: "Unable to fetch audio",
                )
            }
            Result.failure(t)
        } finally {
            runCatching { rawTemp.delete() }
            _downloadingTrackIds.update { it - track.id }
        }
    }

    internal fun fetchStreamToFile(
        url: String,
        destFile: File,
        onProgress: (Float) -> Unit = {},
    ): Boolean =
        fetchChunkedStream(okHttpClient, url, destFile, onProgress = onProgress)

    suspend fun removeDownloadedTrack(track: Track) = withContext(Dispatchers.IO) {
        if (!track.isLocal) {
            runCatching { simpleCache.removeResource(track.cacheKey) }
            // The library knows where the file is; a song from a list may not.
            val storedUri = libraryRepository.getTrackById(track.id)?.localUri ?: track.localUri
            mp3DownloadExporter.deleteExportedMp3(context, storedUri)
            libraryRepository.markTrackDownloaded(track, false)
        }
    }

    fun getCacheSizeBytes(): Long = runCatching { simpleCache.cacheSpace }.getOrDefault(0L)

    /** How much room the saved songs take, from the files themselves. */
    fun getDownloadsBytes(songs: List<Track>): Long = songs.sumOf { t ->
        val uri = t.localUri?.let(Uri::parse) ?: return@sumOf 0L
        runCatching {
            if (uri.scheme == "file") File(uri.path!!).length()
            else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
        }.getOrDefault(0L)
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        runCatching {
            simpleCache.keys.toList().forEach { key ->
                simpleCache.removeResource(key)
            }
        }
    }

    companion object {
        private const val MAX_CACHE_BYTES = 512L * 1024L * 1024L // 512 MB LRU cache
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        internal fun fetchChunkedStream(
            okHttpClient: OkHttpClient,
            url: String,
            destFile: File,
            chunkBytes: Long = 512L * 1024L,
            onProgress: (Float) -> Unit = {},
        ): Boolean {
            return runCatching {
                if (destFile.exists()) destFile.delete()
                var offset = 0L
                var totalLength = -1L
                var lastProgressPct = -1

                FileOutputStream(destFile).use { out ->
                    while (totalLength < 0L || offset < totalLength) {
                        val rangeEnd = if (totalLength > 0L) {
                            minOf(offset + chunkBytes - 1L, totalLength - 1L)
                        } else {
                            offset + chunkBytes - 1L
                        }
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", USER_AGENT)
                            .header("Range", "bytes=$offset-$rangeEnd")
                            .build()

                        okHttpClient.newCall(req).execute().use { resp ->
                            if (resp.code == 416) {
                                totalLength = offset
                                return@use
                            }
                            if (!resp.isSuccessful) return false

                            val contentRange = resp.header("Content-Range")
                            if (resp.code == 206 && contentRange != null && contentRange.contains('/')) {
                                val parsedTotal = contentRange.substringAfter('/').trim().toLongOrNull()
                                if (parsedTotal != null && parsedTotal > 0L) {
                                    totalLength = parsedTotal
                                }
                                val written = resp.body.byteStream().copyTo(out)
                                if (written <= 0L) return false
                                offset += written
                                if (totalLength > 0L) {
                                    val step = ((offset * 100L) / totalLength).toInt().coerceIn(0, 100)
                                    if (step != lastProgressPct) {
                                        lastProgressPct = step
                                        onProgress(step / 100f)
                                    }
                                }
                            } else {
                                val written = resp.body.byteStream().copyTo(out)
                                if (written <= 0L) return false
                                offset += written
                                totalLength = offset
                                onProgress(1f)
                            }
                        }
                    }
                }
                destFile.exists() && destFile.length() > 1024L
            }.getOrDefault(false)
        }
    }
}
