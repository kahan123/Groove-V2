package com.groove.music.ui

import androidx.compose.ui.graphics.Color
import com.groove.music.data.remote.dto.AppVersionInfoDto
import com.groove.music.data.remote.dto.CloudActivityBatchRequestDto
import com.groove.music.data.remote.dto.CloudActivityEventDto
import com.groove.music.data.remote.dto.CloudListeningHistoryItemDto
import com.groove.music.data.remote.dto.CloudMorningAlarmDto
import com.groove.music.data.remote.dto.CloudPlayEventDto
import com.groove.music.data.remote.dto.CloudPlaybackSnapshotDto
import com.groove.music.data.remote.dto.CloudPlaylistDto
import com.groove.music.data.remote.dto.CloudSearchEntryDto
import com.groove.music.data.remote.dto.CloudSettingsDto
import com.groove.music.data.remote.dto.CloudTombstoneDto
import com.groove.music.data.remote.dto.CloudTrackDto
import com.groove.music.data.remote.dto.CloudTrackMemoryDto
import com.groove.music.data.remote.dto.CloudVaultDto
import com.groove.music.domain.model.AppIconStyle
import com.groove.music.domain.model.AppUpdateHelper
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.CloudAccountState
import com.groove.music.domain.model.JamRoomState
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.TrackMemory
import com.groove.music.player.HeadphoneCurveCatalog
import com.groove.music.player.Mp3Encoder
import com.groove.music.player.PlayerCacheManager
import com.groove.music.ui.design.palette
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.math.sin
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrooveV3CoreTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `SearchFilter defaults to Songs first with non-null InnerTube songs param`() {
        assertEquals(SearchFilter.SONGS, SearchFilter.entries.first())
        assertEquals("Songs", SearchFilter.SONGS.label)
        assertNotNull(SearchFilter.SONGS.innerTubeParams)
    }

    @Test
    fun `Clay palettes keep text readable and Mocha Night is the default`() {
        fun lum(c: Color): Double {
            fun ch(v: Float): Double = if (v <= 0.03928f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
        }
        fun contrast(a: Color, b: Color): Double {
            val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
            return (hi + 0.05) / (lo + 0.05)
        }
        for (pack in listOf(StudioThemePack.MONOCHROME_INK, StudioThemePack.DYNAMIC_ALBUM, StudioThemePack.ANALOG_GOLD)) {
            val p = pack.palette()
            assertTrue("$pack ink on ground", contrast(p.ink, p.ground) >= 7.0)
            assertTrue("$pack secondary ink on ground", contrast(p.inkSecondary, p.ground) >= 4.5)
            assertTrue("$pack ink on satin", contrast(p.ink, p.satinBottom) >= 4.5)
            assertTrue("$pack text on bronze", contrast(p.onBronze, p.bronze) >= 4.5)
            assertTrue("$pack text on mocha", contrast(p.onMocha, p.mocha) >= 4.5)
        }
        assertTrue(StudioThemePack.MONOCHROME_INK.palette().isDark)
        assertEquals(StudioThemePack.MONOCHROME_INK, com.groove.music.domain.model.UserSettings().themePack)
    }

    @Test
    fun `CloudPlaylistDto round-trip preserves track fields and lossless flags`() {
        val track = Track(
            id = "v3_track_1",
            title = "Midnight Telemetry",
            artist = "Groove Lab",
            album = "Signal",
            durationMs = 214_000L,
            artworkUrl = "https://example.com/art.jpg",
            sourceType = AudioSourceType.STREAM,
            streamQuality = AudioQualityInfo(codec = "FLAC", bitrateKbps = 980, isLossless = true),
            isLiked = true,
            addedAt = 1_700_000_000_000L,
        )
        val playlist = Playlist(
            id = "pl_1",
            name = "Late Night Test",
            description = "Cloud test",
            tracks = listOf(track),
            trackCount = 1,
        )
        val dto = CloudPlaylistDto.fromDomain(playlist)
        val encoded = json.encodeToString(dto)
        val decoded = json.decodeFromString<CloudPlaylistDto>(encoded).toDomain()

        assertEquals("Late Night Test", decoded.name)
        assertEquals(1, decoded.tracks.size)
        assertEquals("v3_track_1", decoded.tracks.first().id)
        assertTrue(decoded.tracks.first().streamQuality.isLossless)
        assertTrue(decoded.tracks.first().isLiked)
        assertEquals("FLAC", decoded.tracks.first().streamQuality.codec)
    }

    @Test
    fun `CloudAccountState separates pre-load splash from signed-out auth gate`() {
        val initial = CloudAccountState()
        assertFalse(initial.isSessionLoaded)
        assertFalse(initial.isSignedIn)

        val signedOutResolved = CloudAccountState(isSignedIn = false, isSessionLoaded = true)
        assertTrue(signedOutResolved.isSessionLoaded)
        assertFalse(signedOutResolved.isSignedIn)

        val signedInResolved = CloudAccountState(isSignedIn = true, isSessionLoaded = true, token = "jwt_abc")
        assertTrue(signedInResolved.isSessionLoaded)
        assertTrue(signedInResolved.isSignedIn)
    }

    @Test
    fun `HeadphoneCurveCatalog matches Galaxy Buds3 Sony XM5 and AirPods with 10-band curves`() {
        val buds = HeadphoneCurveCatalog.matchDevice("Kahan's Buds3 Pro")
        assertNotNull(buds)
        assertEquals(10, buds!!.tenBandDb.size)

        val sony = HeadphoneCurveCatalog.matchDevice("WH-1000XM5 Bluetooth")
        assertNotNull(sony)
        assertEquals("Sony WH-1000XM5", sony!!.modelName)

        assertTrue(HeadphoneCurveCatalog.allCurves.all { it.tenBandDb.size == 10 })
    }

    @Test
    fun `Groove v4 AudioFxSettings Ambient ThemePack and TrackMemory models have coherent defaults`() {
        val fx = AudioFxSettings()
        assertEquals(10, fx.tenBandLevelsDb.size)
        assertEquals(1.0f, fx.stereoWidth)
        assertFalse(fx.vocalReduceEnabled)
        assertFalse(fx.spatialOrbitEnabled)

        val mem = TrackMemory(
            trackId = "t_42",
            speed = 0.85f,
            pitch = 0.90f,
            eqPresetName = "LATE_NIGHT",
        )
        assertEquals(0.85f, mem.speed)
        assertEquals(5, StudioThemePack.entries.size)
        assertEquals(4, AppIconStyle.entries.size)

        val jam = JamRoomState(roomCode = "ABC123", hostName = "Kahan", isHost = true)
        assertEquals("ABC123", jam.roomCode)

        assertTrue(AppUpdateHelper.isUpdateAvailable(latestVersionCode = 9, installedVersionCode = 8))
        assertFalse(AppUpdateHelper.isUpdateAvailable(latestVersionCode = 8, installedVersionCode = 8))
        val versionDto = json.decodeFromString<AppVersionInfoDto>(
            """{"latestVersionCode":9,"latestVersionName":"4.1.0","websiteUrl":"https://groove-music-studio.vercel.app/#download","mandatory":false}"""
        )
        assertEquals("4.1.0", versionDto.latestVersionName)
        assertEquals(9, versionDto.latestVersionCode)
    }

    @Test
    fun `Mp3Encoder transcodes 16-bit PCM WAV into valid ID3-tagged MP3 file`() {
        val sampleRate = 44100
        val channels = 2
        val totalFrames = sampleRate / 4 // 0.25s tone
        val pcmBytes = ByteArray(totalFrames * channels * 2)
        for (i in 0 until totalFrames) {
            val sample = (sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 12000).toInt().toShort()
            val lo = (sample.toInt() and 0xFF).toByte()
            val hi = ((sample.toInt() ushr 8) and 0xFF).toByte()
            val base = i * 4
            pcmBytes[base] = lo; pcmBytes[base + 1] = hi
            pcmBytes[base + 2] = lo; pcmBytes[base + 3] = hi
        }
        val wavFile = File.createTempFile("groove_test_", ".wav")
        val mp3File = File.createTempFile("groove_test_", ".mp3")
        try {
            FileOutputStream(wavFile).use { fos ->
                Mp3Encoder.writeWavHeader(fos, pcmBytes.size, sampleRate, channels)
                fos.write(pcmBytes)
            }
            val encoded = Mp3Encoder.encodeWavToMp3(
                wavFile = wavFile,
                mp3File = mp3File,
                title = "Groove Test Tone 🎵",
                artist = "Groove Lab • Studio",
                album = "Diagnostics",
            )
            assertTrue(encoded)
            val header = mp3File.readBytes().take(3)
            val isId3 = header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
            val isMpegSync = (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0
            assertTrue(isId3 || isMpegSync)
        } finally {
            wavFile.delete()
            mp3File.delete()
        }
    }

    @Test
    fun `PlayerCacheManager fetchChunkedStream reassembles 206 partial content chunks accurately`() {
        val payload = ByteArray(2500) { idx -> ((idx * 31) and 0xFF).toByte() }
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = thread(start = true) {
            repeat(3) {
                runCatching {
                    server.accept().use { sock ->
                        val reader = sock.getInputStream().bufferedReader()
                        var rangeHeader = "bytes=0-999"
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) {
                                rangeHeader = line.substringAfter(':').trim()
                            }
                        }
                        val spec = rangeHeader.removePrefix("bytes=").split("-")
                        val start = spec[0].toInt()
                        val end = minOf(spec[1].toInt(), payload.lastIndex)
                        val slice = payload.copyOfRange(start, end + 1)
                        val out = sock.getOutputStream()
                        val headers = buildString {
                            append("HTTP/1.1 206 Partial Content\r\n")
                            append("Content-Length: ${slice.size}\r\n")
                            append("Content-Range: bytes $start-$end/${payload.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray())
                        out.write(slice)
                        out.flush()
                    }
                }
            }
        }

        val dest = File.createTempFile("groove_chunk_", ".tmp")
        val progressValues = mutableListOf<Float>()
        try {
            val ok = PlayerCacheManager.fetchChunkedStream(
                okHttpClient = OkHttpClient(),
                url = "http://127.0.0.1:$port/audio",
                destFile = dest,
                chunkBytes = 1000L,
                onProgress = { progressValues.add(it) },
            )
            assertTrue(ok)
            assertTrue(payload.contentEquals(dest.readBytes()))
            assertTrue(progressValues.size >= 3)
            assertEquals(1f, progressValues.last(), 0.001f)
        } finally {
            dest.delete()
            runCatching { server.close() }
            serverThread.join(1500L)
        }
    }

    @Test
    fun `CloudVaultDto and CloudActivityBatchRequestDto preserve full user telemetry fields`() {
        val sampleTrack = CloudTrackDto(
            id = "trk_01",
            title = "Midnight Telemetry",
            artist = "Groove Lab",
            durationMs = 240_000L,
            isLiked = true,
        )
        val vault = CloudVaultDto(
            playlists = listOf(
                CloudPlaylistDto(
                    id = "pl_1",
                    name = "Synth Mix",
                    tracks = listOf(sampleTrack),
                    updatedAt = 1700L,
                    sourceProvider = "spotify",
                    sourceId = "sp_pl_1",
                    sourceUrl = "https://open.spotify.com/playlist/sp_pl_1",
                    lastSyncedAt = 1690L,
                    removedTrackIds = listOf(CloudTombstoneDto(id = "trk_removed", deletedAt = 1680L)),
                )
            ),
            deletedPlaylistIds = listOf(CloudTombstoneDto(id = "pl_deleted", deletedAt = 1800L)),
            likedTracks = listOf(sampleTrack),
            unlikedTrackIds = listOf(CloudTombstoneDto(id = "trk_old", deletedAt = 1600L)),
            recentSearches = listOf(CloudSearchEntryDto(query = "cyberpunk bass", searchedAt = 1900L)),
            listeningHistory = listOf(
                CloudListeningHistoryItemDto(
                    playSessionId = "sess_1",
                    trackId = "trk_01",
                    title = "Midnight Telemetry",
                    artist = "Groove Lab",
                    durationMs = 240_000L,
                    playedAt = 2000L,
                    durationPlayedMs = 195_000L,
                )
            ),
            trackMemories = listOf(CloudTrackMemoryDto(trackId = "trk_01", speed = 0.85f, pitch = 0.90f)),
            playbackSnapshot = CloudPlaybackSnapshotDto(currentTrack = sampleTrack, currentIndex = 0, positionMs = 42_000L),
            settings = CloudSettingsDto(
                ambientSoundscape = "VINYL_CRACKLE",
                themePack = "CYBER_VIOLET",
                morningAlarm = CloudMorningAlarmDto(enabled = true, hour = 6, minute = 45),
                spatialOrbitEnabled = true,
            ),
            updatedAt = 2100L,
        )

        val encodedVault = json.encodeToString(vault)
        val decodedVault = json.decodeFromString<CloudVaultDto>(encodedVault)
        assertEquals(1, decodedVault.recentSearches.size)
        assertEquals("cyberpunk bass", decodedVault.recentSearches.first().query)
        assertEquals(195_000L, decodedVault.listeningHistory.first().durationPlayedMs)
        assertEquals(1, decodedVault.deletedPlaylistIds.size)
        assertEquals("VINYL_CRACKLE", decodedVault.settings?.ambientSoundscape)
        assertTrue(decodedVault.settings?.morningAlarm?.enabled == true)

        val legacyVault = json.decodeFromString<CloudVaultDto>("""{"playlists":[],"likedTracks":[],"updatedAt":500}""")
        assertTrue(legacyVault.recentSearches.isEmpty())
        assertTrue(legacyVault.trackMemories.isEmpty())

        val batch = CloudActivityBatchRequestDto(
            events = listOf(
                CloudActivityEventDto(
                    eventId = "ev_1",
                    type = "track_seek",
                    targetId = "trk_01",
                    numericValue = 62_000L,
                    metadata = mapOf("fromMs" to "10000", "toMs" to "62000"),
                )
            ),
            deviceId = "dev_123",
        )
        val decodedBatch = json.decodeFromString<CloudActivityBatchRequestDto>(json.encodeToString(batch))
        assertEquals("dev_123", decodedBatch.deviceId)
        assertEquals("track_seek", decodedBatch.events.first().type)
        assertEquals(62_000L, decodedBatch.events.first().numericValue)
    }

    @Test
    fun `CloudPlayEventDto encodes accurate playSessionId and durationPlayedMs`() {
        val ev = CloudPlayEventDto(
            playSessionId = "session_abc",
            trackId = "vid_1",
            title = "Nightcall",
            artist = "Kavinsky",
            durationMs = 258_000L,
            completed = true,
            sourceContext = "smart_radio",
            durationPlayedMs = 256_400L,
        )
        val decoded = json.decodeFromString<CloudPlayEventDto>(json.encodeToString(ev))
        assertEquals("session_abc", decoded.playSessionId)
        assertTrue(decoded.completed)
        assertEquals(256_400L, decoded.durationPlayedMs)
    }
}
