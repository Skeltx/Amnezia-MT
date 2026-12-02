/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.theme

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads theme packs from GitHub.
 *
 * A pack is a single `themes.json` file either in the repository root or anywhere reachable by a
 * direct raw link. The file is either an object with a `themes` array or a single theme object:
 *
 * ```json
 * { "themes": [ { "id": "sunset", "name": "Sunset", "author": "nick", "seed": "#FF6B35" } ] }
 * ```
 *
 * Supported sources: `owner/repo`, `https://github.com/owner/repo`,
 * `https://raw.githubusercontent.com/.../themes.json` and any other direct `.json` URL.
 */
object ThemeInstaller {
    private const val TIMEOUT_MS = 15_000

    suspend fun install(source: String): List<ThemePreset> = withContext(Dispatchers.IO) {
        val url = resolve(source) ?: throw IllegalArgumentException("unsupported source")
        val body = fetch(url)
        val presets = parse(body)
        require(presets.isNotEmpty()) { "no themes found" }
        presets.forEach { ThemeRepository.install(it) }
        presets
    }

    fun resolve(source: String): String? {
        val value = source.trim()
        if (value.isEmpty()) return null
        if (value.startsWith("http://") || value.startsWith("https://")) {
            if (value.endsWith(".json", ignoreCase = true)) return value
            val cleaned = value.removeSuffix("/")
            val githubPrefix = "https://github.com/"
            if (cleaned.startsWith(githubPrefix)) {
                val parts = cleaned.removePrefix(githubPrefix).split('/').filter { it.isNotEmpty() }
                if (parts.size >= 2) {
                    return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/HEAD/themes.json"
                }
            }
            return null
        }
        if (Regex("^[\\w.-]+/[\\w.-]+$").matches(value)) {
            return "https://raw.githubusercontent.com/$value/HEAD/themes.json"
        }
        return null
    }

    private fun fetch(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AmneziaMT")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(body: String): List<ThemePreset> {
        val root = JSONObject(body)
        val array: JSONArray? = root.optJSONArray("themes")
        return if (array != null) {
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { ThemePreset.fromJson(it) }
            }
        } else {
            listOfNotNull(ThemePreset.fromJson(root))
        }
    }
}
