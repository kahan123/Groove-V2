package com.groove.music.player

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What a saved song says about itself, so every other player shows it properly too. */
data class SongTags(val title: String, val artist: String, val album: String?, val cover: ByteArray?)

/**
 * Turns the sound as it came from YouTube into an ordinary file with a name, an artist and a cover.
 * Nothing is converted, so nothing is lost and it takes a second: AAC goes into .m4a, Opus into .ogg.
 */
object AudioSaver {
    data class Saved(val extension: String, val mime: String)

    fun save(raw: File, to: File, tags: SongTags): Saved {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(raw.absolutePath)
            val index = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: error("There’s no sound in this song")
            val format = ex.getTrackFormat(index)
            ex.selectTrack(index)
            return when (val mime = format.getString(MediaFormat.KEY_MIME)) {
                "audio/opus" -> Saved("ogg", "audio/ogg").also { to.outputStream().buffered().use { out -> opus(ex, format, out, tags) } }
                "audio/mp4a-latm" -> Saved("m4a", "audio/mp4").also { m4a(ex, format, to); tagM4a(to, tags) }
                else -> error("Groove can’t save this kind of sound ($mime)")
            }
        } finally {
            ex.release()
        }
    }

    // ------------------------------------------------------------------ AAC in .m4a
    private fun m4a(ex: MediaExtractor, format: MediaFormat, to: File) {
        to.delete()
        val mux = MediaMuxer(to.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track = mux.addTrack(format)
            mux.start()
            val buf = ByteBuffer.allocateDirect(maxOf(256 * 1024, if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0))
            val info = MediaCodec.BufferInfo()
            while (true) {
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                info.set(0, n, ex.sampleTime.coerceAtLeast(0L), MediaCodec.BUFFER_FLAG_KEY_FRAME)
                mux.writeSampleData(track, buf, info)
                ex.advance()
            }
            mux.stop()
        } finally {
            mux.release()
        }
    }

    /**
     * Adds the names and cover. The file's index ("moov") is written again at the end with them in it,
     * and the old one is marked unused; the sound itself doesn't move, so every address in it stays right.
     */
    private fun tagM4a(file: File, tags: SongTags) = RandomAccessFile(file, "rw").use { f ->
        var at = 0L
        var moovAt = -1L
        var moovSize = 0L
        while (at + 8 <= f.length()) {
            f.seek(at)
            var size = f.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also { f.readFully(it) }.decodeToString()
            if (size == 1L) size = f.readLong()
            if (size == 0L) size = f.length() - at
            if (size < 8) return@use
            if (type == "moov") {
                moovAt = at
                moovSize = size
            }
            at += size
        }
        if (moovAt < 0 || moovSize > 64L * 1024 * 1024) return@use
        val body = ByteArray((moovSize - 8).toInt())
        f.seek(moovAt + 8)
        f.readFully(body)
        fun box(type: String, vararg parts: ByteArray): ByteArray {
            val n = 8 + parts.sumOf { it.size }
            return ByteBuffer.allocate(n).putInt(n).put(type.toByteArray(Charsets.ISO_8859_1)).also { b -> parts.forEach { b.put(it) } }.array()
        }
        fun ints(vararg v: Int) = ByteBuffer.allocate(v.size * 4).also { b -> v.forEach { b.putInt(it) } }.array()
        fun text(type: String, s: String) = box(type, box("data", ints(1, 0), s.toByteArray()))
        val items = ArrayList<ByteArray>()
        items += text("\u00A9nam", tags.title)
        items += text("\u00A9ART", tags.artist)
        tags.album?.takeIf { it.isNotBlank() }?.let { items += text("\u00A9alb", it) }
        tags.cover?.let { items += box("covr", box("data", ints(if (isPng(it)) 14 else 13, 0), it)) }
        val handler = box("hdlr", ints(0, 0), "mdirappl".toByteArray(), ints(0, 0), byteArrayOf(0))
        val udta = box("udta", box("meta", ints(0), handler, box("ilst", *items.toTypedArray())))
        val fresh = box("moov", body, udta)
        f.seek(moovAt + 4)
        f.write("free".toByteArray())
        f.seek(f.length())
        f.write(fresh)
    }

    // ------------------------------------------------------------------ Opus in .ogg
    private fun opus(ex: MediaExtractor, format: MediaFormat, out: OutputStream, tags: SongTags) {
        val ogg = OggPages(out)
        val given = format.getByteBuffer("csd-0")?.let { b -> ByteArray(b.remaining()).also { b.duplicate().get(it) } }
        val head = given?.takeIf { it.size >= 19 && it.decodeToString(0, 8) == "OpusHead" } ?: ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray()).put(1).put(format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).toByte()).putShort(312).putInt(48_000).putShort(0).put(0).array()
        val preSkip = (head[10].toInt() and 0xFF) or ((head[11].toInt() and 0xFF) shl 8)
        ogg.packet(head, 0L, flush = true)
        ogg.packet(opusTags(tags), 0L, flush = true)
        val buf = ByteBuffer.allocateDirect(256 * 1024)
        var time = preSkip.toLong()
        var waiting: ByteArray? = null
        while (true) {
            buf.clear()
            val n = ex.readSampleData(buf, 0)
            if (n < 0) break
            val p = ByteArray(n).also { buf.position(0); buf.get(it) }
            waiting?.let {
                time += samples(it)
                ogg.packet(it, time)
            }
            waiting = p
            ex.advance()
        }
        waiting?.let {
            time += samples(it)
            ogg.packet(it, time, last = true)
        } ?: error("There’s no sound in this song")
        out.flush()
    }

    /** How long a packet lasts at 48 kHz: its first byte says (RFC 6716, section 3.1). */
    private fun samples(p: ByteArray): Int {
        if (p.isEmpty()) return 0
        val toc = p[0].toInt() and 0xFF
        val config = toc shr 3
        val frame = when {
            config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]
            config < 16 -> if (config and 1 == 0) 480 else 960
            else -> 120 shl (config and 3)
        }
        return frame * when (toc and 3) {
            0 -> 1
            3 -> if (p.size > 1) p[1].toInt() and 0x3F else 0
            else -> 2
        }
    }

    private fun opusTags(tags: SongTags): ByteArray {
        val notes = buildList {
            add("TITLE=${tags.title}")
            add("ARTIST=${tags.artist}")
            tags.album?.takeIf { it.isNotBlank() }?.let { add("ALBUM=$it") }
            tags.cover?.let { add("METADATA_BLOCK_PICTURE=" + Base64.encodeToString(picture(it), Base64.NO_WRAP)) }
        }.map { it.toByteArray() }
        val vendor = "Groove".toByteArray()
        return ByteBuffer.allocate(8 + 4 + vendor.size + 4 + notes.sumOf { it.size + 4 }).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusTags".toByteArray())
            putInt(vendor.size).put(vendor)
            putInt(notes.size)
            notes.forEach { putInt(it.size).put(it) }
        }.array()
    }

    /** A front cover the way FLAC writes it, which is what Ogg files use. */
    private fun picture(image: ByteArray): ByteArray {
        val mime = (if (isPng(image)) "image/png" else "image/jpeg").toByteArray()
        return ByteBuffer.allocate(32 + mime.size + image.size).apply {
            putInt(3)
            putInt(mime.size).put(mime)
            putInt(0)
            putInt(0).putInt(0).putInt(24).putInt(0)
            putInt(image.size).put(image)
        }.array()
    }

    private fun isPng(b: ByteArray) = b.size > 4 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()

    /** Writes packets into Ogg pages (RFC 3533). */
    private class OggPages(private val out: OutputStream) {
        private var sequence = 0
        private val sizes = ByteArrayOutputStream()
        private val body = ByteArrayOutputStream()
        private var position = -1L
        private var continued = false

        fun packet(p: ByteArray, granule: Long, flush: Boolean = false, last: Boolean = false) {
            var at = 0
            while (true) {
                if (sizes.size() == 255) page(continuesAfter = at > 0)
                val n = minOf(255, p.size - at)
                sizes.write(n)
                body.write(p, at, n)
                at += n
                // A piece shorter than 255 says the packet is over (an empty one, if it came out even).
                if (n < 255) break
            }
            position = granule
            if (flush || last || body.size() > 32_000) page(continuesAfter = false, last = last)
        }

        private fun page(continuesAfter: Boolean, last: Boolean = false) {
            val table = sizes.toByteArray()
            val data = body.toByteArray()
            val b = ByteBuffer.allocate(27 + table.size + data.size).order(ByteOrder.LITTLE_ENDIAN)
            b.put("OggS".toByteArray()).put(0)
            b.put(((if (continued) 1 else 0) or (if (sequence == 0) 2 else 0) or (if (last) 4 else 0)).toByte())
            b.putLong(position).putInt(SERIAL).putInt(sequence++).putInt(0)
            b.put(table.size.toByte()).put(table).put(data)
            val bytes = b.array()
            var crc = 0
            for (x in bytes) crc = (crc shl 8) xor CRC[((crc ushr 24) xor x.toInt()) and 0xFF]
            b.putInt(22, crc)
            out.write(bytes)
            sizes.reset()
            body.reset()
            continued = continuesAfter
            position = -1L
        }

        private companion object {
            const val SERIAL = 0x47524F56
            val CRC = IntArray(256) { i ->
                var r = i shl 24
                repeat(8) { r = if (r < 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
                r
            }
        }
    }
}
