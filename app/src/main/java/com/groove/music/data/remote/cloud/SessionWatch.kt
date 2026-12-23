package com.groove.music.data.remote.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Watches every answer from Groove's server for two things: a fresh sign-in (so nobody is signed out
 * just because time passed), and word that this sign-in no longer counts.
 */
object SessionWatch : Interceptor {
    /** (the sign-in that was used, the fresh one) */
    @Volatile var onRenewed: ((String, String) -> Unit)? = null

    /** (the sign-in that was used, what to tell the listener) */
    @Volatile var onEnded: ((String, String) -> Unit)? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val used = request.header("Authorization")?.removePrefix("Bearer ")?.takeIf { it.isNotBlank() } ?: return response
        if (!request.url.toString().startsWith(ServerConfig.apiBase)) return response
        response.header("X-Groove-Token")?.takeIf { it.isNotBlank() && it != used }?.let { onRenewed?.invoke(used, it) }
        if (response.code == 401 || response.code == 403) {
            val body = runCatching { Json.parseToJsonElement(response.peekBody(4096).string()) as? JsonObject }.getOrNull()
            when ((body?.get("reason") as? JsonPrimitive)?.contentOrNull) {
                "invalid", "ended" -> onEnded?.invoke(used, "You were signed out. Sign in again and everything is back.")
                "banned" -> onEnded?.invoke(used, (body["error"] as? JsonPrimitive)?.contentOrNull ?: "This account is suspended.")
            }
        }
        return response
    }
}
