package com.groove.music.data.remote.cloud

import com.groove.music.BuildConfig

/**
 * Where Groove's server is. The built-in address can be overridden by a small config file on the
 * website ({"api": "https://…"}), so the server can move without an app update; the last good
 * address is remembered between launches.
 */
object ServerConfig {
    const val DEFAULT_API = "https://groove-core-api.vercel.app"
    const val WEBSITE = "https://groove-studio-app.vercel.app"

    /** A server on the developer's PC. Always empty in release builds. */
    private val testApi: String = if (BuildConfig.DEBUG) BuildConfig.TEST_API else ""
    val CONFIG_URLS = if (testApi.isEmpty()) listOf("$WEBSITE/groove-config.json") else emptyList()

    @Volatile
    var apiBase: String = testApi.ifEmpty { DEFAULT_API }
        set(value) { if (testApi.isEmpty()) field = value }
}
