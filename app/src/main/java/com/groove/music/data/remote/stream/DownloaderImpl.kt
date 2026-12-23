package com.groove.music.data.remote.stream

import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloaderImpl @Inject constructor(
    private val okHttpClient: OkHttpClient,
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val url = request.url()
        val headersMap = request.headers()
        val dataToSend = request.dataToSend()

        val headerBuilder = okhttp3.Headers.Builder()
        headerBuilder["User-Agent"] = USER_AGENT
        headersMap.forEach { (key, values) ->
            headerBuilder.removeAll(key)
            values.forEach { value ->
                headerBuilder.add(key, value)
            }
        }

        val requestBody = when {
            dataToSend != null -> {
                val contentType = headersMap.entries
                    .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                    ?.value
                    ?.firstOrNull()
                    ?.toMediaTypeOrNull()
                    ?: "application/json; charset=utf-8".toMediaTypeOrNull()
                dataToSend.toRequestBody(contentType)
            }
            method.equals("POST", ignoreCase = true) -> {
                ByteArray(0).toRequestBody(null)
            }
            else -> null
        }

        val okRequest = okhttp3.Request.Builder()
            .url(url)
            .headers(headerBuilder.build())
            .method(method, requestBody)
            .build()

        okHttpClient.newCall(okRequest).execute().use { okResponse ->
            if (okResponse.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }
            val bodyString = okResponse.body.string()
            val latestUrl = okResponse.request.url.toString()
            return Response(
                okResponse.code,
                okResponse.message,
                okResponse.headers.toMultimap(),
                bodyString,
                latestUrl,
            )
        }
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
