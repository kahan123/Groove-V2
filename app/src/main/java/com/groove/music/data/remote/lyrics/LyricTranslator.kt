package com.groove.music.data.remote.lyrics

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class TranslatedLyricsResult(
    val lineTranslations: Map<Int, String> = emptyMap(),
    val romanizedLines: Map<Int, String> = emptyMap(),
)

@Singleton
class LyricTranslator @Inject constructor(
    private val httpClient: HttpClient,
    private val json: Json,
) {
    private val cache = ConcurrentHashMap<String, TranslatedLyricsResult>()

    suspend fun translateLines(
        cacheKey: String,
        lines: List<String>,
        targetLang: String = "en",
    ): TranslatedLyricsResult = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext TranslatedLyricsResult()
        cache["$cacheKey:$targetLang"]?.let { return@withContext it }

        val result = runCatching {
            val joined = lines.take(80).joinToString("\n")
            val encoded = URLEncoder.encode(joined, "UTF-8")
            val encodedLang = URLEncoder.encode(targetLang, "UTF-8")
            val url =
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$encodedLang&dt=t&dt=rm&q=$encoded"
            val raw: String = httpClient.get(url).body()
            val root = json.parseToJsonElement(raw) as? JsonArray ?: return@runCatching TranslatedLyricsResult()
            val segments = root.getOrNull(0) as? JsonArray ?: return@runCatching TranslatedLyricsResult()

            val combinedTranslation = StringBuilder()
            val combinedRomanized = StringBuilder()
            segments.forEach { segElem ->
                val segArr = segElem as? JsonArray ?: return@forEach
                val tPart = segArr.getOrNull(0)?.jsonPrimitive?.contentOrNull
                val origPart = segArr.getOrNull(1)?.jsonPrimitive?.contentOrNull
                val rmPart = segArr.getOrNull(3)?.jsonPrimitive?.contentOrNull
                    ?: segArr.getOrNull(2)?.jsonPrimitive?.contentOrNull
                if (!tPart.isNullOrEmpty() && !origPart.isNullOrEmpty()) {
                    combinedTranslation.append(tPart)
                } else if (!rmPart.isNullOrEmpty()) {
                    combinedRomanized.append(rmPart)
                }
            }

            val transLines = combinedTranslation.toString().split('\n')
            val rmLines = combinedRomanized.toString().split('\n')
            val tMap = mutableMapOf<Int, String>()
            val rMap = mutableMapOf<Int, String>()

            lines.take(80).forEachIndexed { idx, original ->
                val tr = transLines.getOrNull(idx)?.trim()
                if (!tr.isNullOrBlank() && !tr.equals(original.trim(), ignoreCase = true)) {
                    tMap[idx] = tr
                }
                val rm = rmLines.getOrNull(idx)?.trim()
                if (!rm.isNullOrBlank() && !rm.equals(original.trim(), ignoreCase = true)) {
                    rMap[idx] = rm
                }
            }
            TranslatedLyricsResult(lineTranslations = tMap, romanizedLines = rMap)
        }.getOrDefault(TranslatedLyricsResult())

        if (result.lineTranslations.isNotEmpty() || result.romanizedLines.isNotEmpty()) {
            if (cache.size >= 200) {
                cache.clear()
            }
            cache["$cacheKey:$targetLang"] = result
        }
        result
    }
}
