package com.groove.music.player

import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-JVM MP3 encoder wrapper backed by LAME (jump3r) writing ID3v2 metadata tags cleanly.
 */
object Mp3Encoder {

    fun writeWavHeader(
        out: OutputStream,
        pcmDataBytes: Int,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int = 16,
    ) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8)
        val totalDataLen = pcmDataBytes + 36
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        writeIntLE(header, 4, totalDataLen)
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        writeIntLE(header, 16, 16)
        writeShortLE(header, 20, 1)
        writeShortLE(header, 22, channels)
        writeIntLE(header, 24, sampleRate)
        writeIntLE(header, 28, byteRate)
        writeShortLE(header, 32, blockAlign)
        writeShortLE(header, 34, bitsPerSample)
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        writeIntLE(header, 40, pcmDataBytes)
        out.write(header, 0, 44)
    }

    fun patchWavHeaderSizes(wavFile: File, pcmDataBytes: Long, sampleRate: Int, channels: Int) {
        RandomAccessFile(wavFile, "rw").use { raf ->
            val byteRate = sampleRate * channels * 2
            val blockAlign = channels * 2
            raf.seek(0)
            val header = ByteArray(44)
            header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
            writeIntLE(header, 4, (pcmDataBytes + 36L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
            header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
            writeIntLE(header, 16, 16)
            writeShortLE(header, 20, 1)
            writeShortLE(header, 22, channels)
            writeIntLE(header, 24, sampleRate)
            writeIntLE(header, 28, byteRate)
            writeShortLE(header, 32, blockAlign)
            writeShortLE(header, 34, 16)
            header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
            writeIntLE(header, 40, pcmDataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            raf.write(header)
        }
    }

    fun encodeWavToMp3(
        wavFile: File,
        mp3File: File,
        title: String,
        artist: String,
        album: String?,
    ): Boolean {
        val safeTitle = title.ifBlank { "Groove Audio" }.take(60)
        val safeArtist = artist.ifBlank { "Unknown Artist" }.take(60)
        val asciiTitle = safeTitle.replace(Regex("""[^\x20-\x7E]"""), " ").replace(Regex("""\s+"""), " ").trim().ifBlank { "Groove Audio" }
        val asciiArtist = safeArtist.replace(Regex("""[^\x20-\x7E]"""), " ").replace(Regex("""\s+"""), " ").trim().ifBlank { "Groove Artist" }

        fun runEncode(t: String, a: String, alb: String?): Boolean {
            if (mp3File.exists()) mp3File.delete()
            val args = buildList {
                add("--silent")
                add("-q"); add("2")
                add("-b"); add("192")
                add("--add-id3v2")
                add("--tt"); add(t)
                add("--ta"); add(a)
                if (!alb.isNullOrBlank()) {
                    add("--tl"); add(alb.take(60))
                }
                add(wavFile.absolutePath)
                add(mp3File.absolutePath)
            }.toTypedArray()
            runCatching { de.sciss.jump3r.Main().run(args) }
            return mp3File.exists() && mp3File.length() > 512L
        }

        if (runEncode(safeTitle, safeArtist, album)) return true
        return runEncode(asciiTitle, asciiArtist, album?.replace(Regex("""[^\x20-\x7E]"""), "")?.takeIf { it.isNotBlank() })
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }
}

/**
 * Decodes downloaded audio containers (Opus/WebM, AAC/M4A, Vorbis, etc.) via Android MediaCodec
 * into standard ID3-tagged MP3 files saved in Groove's own folder, Music/Groove.
 */
@Singleton
class Mp3DownloadExporter @Inject constructor() {

    fun transcodeAndExportToPublicDownloads(
        context: Context,
        rawAudioFile: File,
        workDir: File,
        trackId: String,
        title: String,
        artist: String,
        album: String?,
        onStageProgress: (Int, String) -> Unit = { _, _ -> },
    ): Uri {
        val wavFile = File(workDir, "dl_wav_$trackId.wav")
        val mp3TempFile = File(workDir, "dl_mp3_$trackId.mp3")
        try {
            onStageProgress(65, "Decoding audio")
            decodeAudioToWav(rawAudioFile, wavFile)
            onStageProgress(80, "Converting to MP3")
            val ok = Mp3Encoder.encodeWavToMp3(
                wavFile = wavFile,
                mp3File = mp3TempFile,
                title = title,
                artist = artist,
                album = album,
            )
            if (!ok) {
                error("Failed to encode MP3 audio")
            }

            val baseName = "${title.trim()} - ${artist.trim()}"
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(86)
                .ifBlank { "groove_$trackId" }
            val displayName = "$baseName.mp3"

            onStageProgress(95, "Saving to Downloads")
            return writeMp3ToDownloadsFolder(context, mp3TempFile, displayName)
        } finally {
            runCatching { wavFile.delete() }
            runCatching { mp3TempFile.delete() }
        }
    }

    fun deleteExportedMp3(context: Context, uriString: String?) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null)
            } else if (uri.scheme == "file" || uri.path != null) {
                uri.path?.let { File(it).delete() }
            }
        }
    }

    private fun decodeAudioToWav(inputFile: File, wavOutFile: File) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || inputFormat == null) {
                error("No audio track found in downloaded stream")
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            extractor.selectTrack(audioTrackIdx)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var pcmEncoding = inputFormat.getIntegerOrDefault(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            var totalPcmBytes = 0L

            FileOutputStream(wavOutFile).use { fos ->
                fos.write(ByteArray(44))
                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false
                var idleAfterEos = 0

                while (!sawOutputEos && idleAfterEos < 800) {
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx >= 0 -> {
                            idleAfterEos = 0
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val floatCount = bufferInfo.size / 4
                                    val pcm16 = ByteArray(floatCount * 2)
                                    val fb = outBuf.order(ByteOrder.nativeOrder()).asFloatBuffer()
                                    for (i in 0 until floatCount) {
                                        val s = (fb.get(i).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                        pcm16[i * 2] = (s.toInt() and 0xFF).toByte()
                                        pcm16[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
                                    }
                                    fos.write(pcm16)
                                    totalPcmBytes += pcm16.size
                                } else {
                                    val chunk = ByteArray(bufferInfo.size)
                                    outBuf.get(chunk)
                                    // Ensure little-endian 16-bit PCM bytes cleanly
                                    if (ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN) {
                                        for (i in 0 until chunk.size - 1 step 2) {
                                            val b = chunk[i]
                                            chunk[i] = chunk[i + 1]
                                            chunk[i + 1] = b
                                        }
                                    }
                                    fos.write(chunk)
                                    totalPcmBytes += chunk.size
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            idleAfterEos = 0
                            val outFmt = codec.outputFormat
                            sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                            pcmEncoding = outFmt.getIntegerOrDefault(MediaFormat.KEY_PCM_ENCODING, pcmEncoding)
                        }
                        else -> if (sawInputEos) {
                            idleAfterEos++
                        }
                    }
                }
            }

            if (totalPcmBytes == 0L) error("Decoded PCM audio was empty")
            Mp3Encoder.patchWavHeaderSizes(wavOutFile, totalPcmBytes, sampleRate, channels)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Saves the finished MP3 into Groove's own folder (Music/Groove). */
    private fun writeMp3ToDownloadsFolder(
        context: Context,
        mp3TempFile: File,
        displayName: String,
    ): Uri = com.groove.music.data.mediastore.GrooveMusicFolder.write(context, displayName, "audio/mpeg") { out ->
        mp3TempFile.inputStream().use { input -> input.copyTo(out) }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(default) else default
}
