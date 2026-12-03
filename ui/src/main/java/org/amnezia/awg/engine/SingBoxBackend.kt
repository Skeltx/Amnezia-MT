package org.amnezia.awg.engine

import org.amnezia.awg.BuildConfig
import org.amnezia.awg.backend.Backend
import org.amnezia.awg.backend.Statistics
import org.amnezia.awg.backend.StatusCallback
import org.amnezia.awg.backend.Tunnel
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import org.amnezia.awg.config.Config
import org.amnezia.awg.plugin.PluginRepository
import java.net.Inet4Address
import java.util.LinkedHashMap
import java.util.UUID

/**
 * [Backend] implementation backed by sing-box-lx. Unlike the old wg-go backend it can keep
 * several tunnels (endpoints) up at the same time; routing rules decide which endpoint a
 * package/domain/IP uses.
 */
class SingBoxBackend(private val context: android.content.Context) : Backend {
    private val active = LinkedHashMap<String, Config>()
    private val rulesStore = RoutingRulesStore(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var statusCallback: StatusCallback? = null

    /**
     * Localhost port of the engine's Clash API. Allocated once per process so the engine can
     * keep the same config on reloads; 0 means the API is unavailable.
     */
    private var clashPort = 0

    /** Random bearer token protecting the localhost Clash API from other apps. */
    private val clashSecret: String = UUID.randomUUID().toString().replace("-", "")

    @Synchronized
    override fun getRunningTunnelNames(): Set<String> = active.keys.toSet()

    @Synchronized
    override fun getState(tunnel: Tunnel): Tunnel.State =
        if (active.containsKey(tunnel.getName())) Tunnel.State.UP else Tunnel.State.DOWN

    @Synchronized
    override fun getLastHandshake(tunnel: Tunnel): Long =
        if (active.containsKey(tunnel.getName())) 0L else -3L

    @Synchronized
    override fun getStatistics(tunnel: Tunnel): Statistics {
        val statistics = Statistics()
        val config = active[tunnel.getName()] ?: return statistics
        val tag = SingBoxConfigBuilder.tunnelTag(tunnel.getName())
        val traffic = ClashApi.trafficFor(tag) ?: return statistics
        if (traffic.first == 0L && traffic.second == 0L) return statistics
        // The Clash API reports aggregate bytes per endpoint, not per WireGuard peer. Attach the
        // total to the first peer once so the UI's sum is right instead of multiplying it by the
        // number of peers.
        val peer = config.peers.firstOrNull() ?: return statistics
        statistics.addPeer(peer.publicKey, traffic.first, traffic.second, 0L)
        return statistics
    }

    override fun getVersion(): String = "sing-box-lx ${BuildConfig.SINGBOX_VERSION}"

    @Synchronized
    override fun setState(tunnel: Tunnel, state: Tunnel.State, config: Config?): Tunnel.State {
        val name = tunnel.getName()
        val previous = LinkedHashMap(active)
        try {
            when (state) {
                Tunnel.State.UP -> {
                    val cfg = config ?: throw IllegalArgumentException("missing config for $name")
                    active[name] = cfg
                }
                Tunnel.State.DOWN -> active.remove(name)
                Tunnel.State.TOGGLE -> {
                    if (active.containsKey(name)) {
                        active.remove(name)
                    } else {
                        val cfg = config ?: throw IllegalArgumentException("missing config for $name")
                        active[name] = cfg
                    }
                }
            }
            applyConfig()
        } catch (e: Throwable) {
            active.clear()
            active.putAll(previous)
            throw e
        }
        return if (active.containsKey(name)) Tunnel.State.UP else Tunnel.State.DOWN
    }

    override fun setStatusCallback(callback: StatusCallback?) {
        statusCallback = callback
        if (callback != null && EngineController.running) notifyStatus(true)
    }

    /** Re-applies the current rules without touching the set of active tunnels. */
    @Synchronized
    fun reloadRouting() {
        if (active.isNotEmpty()) applyConfig()
    }

    /**
     * Rebuilds the sing-box config from the active tunnels and current rules, then asks the
     * service to start or hot-reload. Called on the backend's IO coroutine.
     */
    @Synchronized
    private fun applyConfig() {
        if (active.isEmpty()) {
            EngineController.stop(context)
            notifyStatus(false)
            return
        }
        val settings = rulesStore.load()
        val pluginRules = runCatching {
            PluginRepository.enabled().flatMap { it.toRoutingRules() }
        }.getOrDefault(emptyList())
        val json = SingBoxConfigBuilder.build(
            active,
            settings,
            ensureClashPort(),
            systemDnsServer(),
            pluginRules,
            clashSecret,
        )
        EngineController.start(context, json)
        notifyStatus(true)
    }

    /** Picks a free localhost port once; the engine binds the Clash API to it. */
    private fun ensureClashPort(): Int {
        if (clashPort == 0) {
            clashPort = runCatching { java.net.ServerSocket(0).use { it.localPort } }.getOrDefault(0)
            ClashApi.port = clashPort
            ClashApi.secret = clashSecret
        }
        return clashPort
    }

    /**
     * Resolver of the underlying (non-VPN) network. sing-box's built-in `local` server cannot
     * read Android's resolver configuration, so when the default route is direct we point DNS at
     * the real network's DNS server instead of letting every lookup fail.
     */
    private fun systemDnsServer(): String? {
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val candidates = cm.allNetworks.filter { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@filter false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
            // Prefer the network Android currently uses; while the VPN is up that is our own TUN,
            // so fall back to any real network instead of taking a random inactive one.
            val network = cm.activeNetwork?.takeIf { it in candidates } ?: candidates.firstOrNull()
            network?.let { cm.getLinkProperties(it) }
                ?.dnsServers
                ?.filterIsInstance<Inet4Address>()
                ?.firstOrNull()
                ?.hostAddress
        }.getOrNull()
    }

    /**
     * The UI updates the tunnel state after [setState] returns, so report status on the next
     * main-loop turn instead of synchronously (the tunnel would still be DOWN at that point).
     *
     * Starting the foreground service is asynchronous: when the first callback fires the engine
     * may not have reported itself as running yet. Retry for a few seconds instead of dropping
     * the only status update, otherwise every tunnel stays on "Connecting" after a restart.
     */
    private fun notifyStatus(connected: Boolean, attempt: Int = 0) {
        mainHandler.postDelayed({
            if (connected) {
                if (!EngineController.running) {
                    // Give the service a few seconds to come up, then fall back to "disconnected"
                    // instead of leaving the card on "Connecting" forever.
                    if (attempt < 20) notifyStatus(true, attempt + 1)
                    else statusCallback?.onStatusChanged(false)
                    return@postDelayed
                }
                statusCallback?.onStatusChanged(true)
            } else {
                statusCallback?.onStatusChanged(false)
            }
        }, if (connected) 300L else 0L)
    }
}
