package com.groove.music

import com.groove.music.data.remote.stream.DownloaderImpl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Reads real songs the way the app does. Needs the internet, so it only runs with GROOVE_PROBE=1. */
class StreamProbe {
    @Test
    fun `songs stream to the end`() {
        assumeTrue(System.getenv("GROOVE_PROBE") == "1")
        val http = OkHttpClient()
        NewPipe.init(DownloaderImpl(http), Localization.DEFAULT, ContentCountry.DEFAULT)
        for (id in listOf("TR6u3vBESI0", "NJAv_7lHUIU", "fsiPzT50ZiM")) for (host in listOf("music", "www")) {
            val line = runCatching {
                val t0 = System.currentTimeMillis()
                val info = StreamInfo.getInfo(ServiceList.YouTube, "https://$host.youtube.com/watch?v=$id")
                val a = info.audioStreams.filter { it.isUrl }.maxByOrNull { it.averageBitrate } ?: error("no audio streams")
                val client = Regex("[?&]c=([^&]+)").find(a.content)?.groupValues?.get(1)
                val whole = http.newCall(Request.Builder().url(a.content).header("Range", "bytes=0-").build()).execute().use { r -> "one read: ${r.code} ${r.body.bytes().size / 1024}K" }
                var at = 0L
                var code = 0
                while (at < 4L * 1024 * 1024) {
                    val n = http.newCall(Request.Builder().url(a.content).header("Range", "bytes=$at-${at + 1048575}").build()).execute().use { r -> code = r.code; if (r.isSuccessful) r.body.bytes().size else 0 }
                    at += n
                    if (n < 1048576) break
                }
                "${a.format} ${a.averageBitrate}k client=$client in ${System.currentTimeMillis() - t0}ms | $whole | in pieces: ${at / 1024}K last $code"
            }.getOrElse { "FAILS: ${it.javaClass.simpleName}: ${it.message?.take(140)}" }
            println("PROBE $host $id $line")
        }
    }
}
