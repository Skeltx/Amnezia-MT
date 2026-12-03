/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.plugin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads routing plugin packs from GitHub.
 *
 * A pack repository is a single `plugins.json` file in the repository root:
 *
 * ```json
 * { "plugins": [ { "id": "russian-domains", "name": "Russian Domens", "rules": [ ... ] } ] }
 * ```
 *
 * Supported sources: `owner/repo`, `https://github.com/owner/repo`,
 * `https://raw.githubusercontent.com/.../plugins.json` and any other direct `.json` URL.
 */
object PluginInstaller {
    private const val TIMEOUT_MS = 15_000

    /**
     * Official catalog lives in the main project under `plugins/plugins.json`. The app downloads
     * it once on first launch, so no rule packs are bundled in the APK.
     */
    const val OFFICIAL_CATALOG_URL =
        "https://raw.githubusercontent.com/Skeltx/Amnezia-MT/HEAD/plugins/plugins.json"

    /** Version of the official packs in [OFFICIAL_CATALOG_URL]; used to refresh old installs. */
    const val OFFICIAL_CATALOG_PACK_VERSION = 2

    suspend fun install(source: String): List<RoutingPlugin> = withContext(Dispatchers.IO) {
        val url = resolve(source) ?: throw IllegalArgumentException("unsupported source")
        val body = fetch(url)
        val plugins = parse(body)
        require(plugins.isNotEmpty()) { "no plugins found" }
        plugins.forEach { PluginRepository.install(it.copy(enabled = true)) }
        plugins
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
                    return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/HEAD/plugins.json"
                }
            }
            return null
        }
        if (Regex("^[\\w.-]+/[\\w.-]+$").matches(value)) {
            return "https://raw.githubusercontent.com/$value/HEAD/plugins.json"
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

    private fun parse(body: String): List<RoutingPlugin> {
        val trimmed = body.trim()
        val array: JSONArray? = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.optJSONArray("plugins")
                ?: root.optJSONObject("plugin")?.let { JSONArray().put(it) }
        }
        if (array != null) {
            return (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { RoutingPlugin.fromJson(it) }
            }
        }
        return listOfNotNull(RoutingPlugin.fromJson(JSONObject(trimmed)))
    }
}
