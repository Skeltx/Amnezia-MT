package org.amnezia.awg.engine

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Minimal client for the sing-box Clash API.
 *
 * The shipped libbox has no native statistics API, so the engine is started with
 * `experimental.clash_api` bound to localhost. Through it we can run a real delay test
 * through a specific endpoint (proves the WireGuard handshake and data path) and read
 * traffic counters.
 *
 * The API is only reachable from this process: the listener is bound to 127.0.0.1 and the
 * port is random per engine start.
 */
object ClashApi {
    @Volatile
    var port: Int = 0

    /** Bearer token emitted into the sing-box config; guards the API from other local apps. */
    @Volatile
    var secret: String = ""

    private const val HOST = "127.0.0.1"

    /**
     * Endpoints used for the delay test, in order. Only HTTPS URLs are allowed: sing-box
     * silently replaces plain-HTTP test URLs with its own default.
     */
    private val TEST_URLS = listOf(
        "https://www.gstatic.com/generate_204",
        "https://cp.cloudflare.com/generate_204",
    )

    /**
     * Runs a delay test through [tag]; returns milliseconds or null when every URL failed.
     * The tunnel may still be handshaking on the first call, so callers retry.
     */
    fun delay(tag: String, timeoutMs: Int = 3000, urls: List<String> = TEST_URLS): Int? {
        for (url in urls) {
            val body = get(
                "/proxies/${encode(tag)}/delay?url=${encode(url)}&timeout=$timeoutMs",
                timeoutMs + 1500L,
            ) ?: continue
            val delay = runCatching {
                JSONObject(body).optInt("delay", -1).takeIf { it > 0 }
            }.getOrNull()
            if (delay != null) return delay
        }
        return null
    }

    /** Total traffic of the whole engine since it started: (rx, tx) in bytes. */
    fun totals(): Pair<Long, Long>? {
        val body = get("/connections", 2000L) ?: return null
        return runCatching {
            val json = JSONObject(body)
            json.optLong("downloadTotal", -1L).takeIf { it >= 0 }?.let { down ->
                json.optLong("uploadTotal", -1L).takeIf { it >= 0 }?.let { up -> down to up }
            }
        }.getOrNull()
    }

    /**
     * Traffic of the active connections that went through [tag]: (rx, tx) in bytes.
     * Connections that are already closed are not part of the Clash API response.
     */
    fun trafficFor(tag: String): Pair<Long, Long>? {
        val body = get("/connections", 2000L) ?: return null
        return runCatching {
            val connections = JSONObject(body).optJSONArray("connections") ?: return null
            var rx = 0L
            var tx = 0L
            for (i in 0 until connections.length()) {
                val connection = connections.optJSONObject(i) ?: continue
                val chains = connection.optJSONArray("chains") ?: continue
                val matches = (0 until chains.length()).any { chains.optString(it) == tag }
                if (!matches) continue
                rx += connection.optLong("download", 0L)
                tx += connection.optLong("upload", 0L)
            }
            rx to tx
        }.getOrNull()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun get(path: String, timeoutMs: Long): String? {
        val currentPort = port
        if (currentPort == 0) return null
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL("http://$HOST:$currentPort$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs.toInt()
                readTimeout = timeoutMs.toInt()
                useCaches = false
                if (secret.isNotBlank()) setRequestProperty("Authorization", "Bearer $secret")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
