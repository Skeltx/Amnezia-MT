package org.amnezia.awg.engine

import org.amnezia.awg.config.Config
import org.json.JSONArray
import org.json.JSONObject
import java.util.Optional

/**
 * Converts the app's AmneziaWG configs and split-tunnelling rules into a sing-box-lx config.
 *
 * sing-box keeps one TUN and any number of WireGuard endpoints, so every active tunnel is an
 * endpoint and route rules choose the endpoint per package/domain/IP.
 */
object SingBoxConfigBuilder {
    private const val TUN_IPV4 = "172.19.0.1/30"
    private const val TUN_IPV6 = "fdfe:dcba:9876::1/126"
    private const val DNS_REMOTE = "dns-remote"

    fun build(
        active: Map<String, Config>,
        settings: RoutingSettings,
        clashPort: Int = 0,
        systemDns: String? = null,
        pluginRules: List<RoutingRule> = emptyList(),
        clashSecret: String = "",
    ): String {
        require(active.isNotEmpty()) { "no active tunnels" }

        // Sanitising alone is not injective ("a.b" and "a_b" both become "tunnel_a_b"), so make
        // the tags unique explicitly. Duplicate endpoint tags make sing-box reject the whole config.
        val usedTags = mutableSetOf<String>()
        val tags = active.keys.associateWith { name ->
            val base = tunnelTag(name)
            var candidate = base
            var suffix = 2
            while (!usedTags.add(candidate)) {
                candidate = "${base}_$suffix"
                suffix++
            }
            candidate
        }
        // A config with only IPv4 addresses cannot carry IPv6 through its WireGuard endpoint.
        // Keep such a profile IPv4-only instead of failing every AAAA connection with
        // "missing IPv6 local address".
        val hasIpv6 = active.values.any { config ->
            config.getInterface().getAddresses().any { it.getAddress() is java.net.Inet6Address }
        }

        // The old tunnel editor stores per-app include/exclude lists in the .conf file. Keep
        // those lists meaningful by turning them into routing rules, with explicit rules first.
        val configRules = active.flatMap { (name, config) ->
            val iface = config.getInterface()
            iface.getIncludedApplications().map {
                RoutingRule(type = RoutingRuleType.APP, target = it, outbound = name)
            } + iface.getExcludedApplications().map {
                RoutingRule(type = RoutingRuleType.APP, target = it, outbound = "direct")
            }
        }
        // Rules a user typed in explicitly. Plugin packs are appended afterwards: a pack must
        // not stop the only tunnel from becoming the default route, otherwise enabling a plugin
        // would silently change the whole default route.
        val userRules = settings.rules + configRules
        val allRules = userRules + pluginRules

        var defaultOutbound = when (settings.defaultOutbound) {
            "direct", "block" -> settings.defaultOutbound
            else -> if (tags.containsKey(settings.defaultOutbound)) settings.defaultOutbound else "direct"
        }
        // Turning on a single tunnel without any rules should keep the familiar "everything
        // through this tunnel" behaviour. With several tunnels and no rules we stay on direct:
        // otherwise all traffic would silently go through an arbitrary first tunnel and a dead
        // server would look like "the VPN broke the internet".
        //
        // The same applies when the only user rules *exclude* apps from the tunnel: otherwise
        // there would be no traffic routed to the tunnel at all, and the TUN would send everything
        // straight to `direct` while the UI still reports "connected" (a silent leak).
        val enabledUserRules = userRules.filter { it.enabled }
        val userAppRoutesToTunnel = enabledUserRules.any { rule ->
            rule.type == RoutingRuleType.APP &&
                rule.outbound.trim() !in setOf("direct", "block") &&
                tags.containsKey(rule.outbound.trim())
        }
        if (defaultOutbound == "direct" && active.size == 1 &&
            enabledUserRules.none { it.type != RoutingRuleType.APP } && !userAppRoutesToTunnel
        ) {
            defaultOutbound = active.keys.first()
        }

        val finalTag = when (defaultOutbound) {
            "direct", "block" -> defaultOutbound
            else -> tags[defaultOutbound] ?: "direct"
        }

        val root = JSONObject()
        root.put("log", JSONObject().apply {
            put("level", "info")
            put("timestamp", true)
        })

        // The Clash API is the only source of traffic counters and per-endpoint delay tests
        // available in libbox. It listens on localhost only, on a random port per start.
        if (clashPort > 0) {
            val clash = JSONObject().put("external_controller", "127.0.0.1:$clashPort")
            // Any app on the device can reach localhost, so protect the control API with a
            // per-session bearer token instead of exposing /connections and /proxies publicly.
            if (clashSecret.isNotBlank()) clash.put("secret", clashSecret)
            root.put("experimental", JSONObject().put("clash_api", clash))
        }

        root.put("dns", JSONObject().apply {
            put("servers", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", DNS_REMOTE)
                    when {
                        // With a direct default route DoH has no usable interface to bind to, and
                        // sing-box's `local` server cannot read Android's resolver config. Use the
                        // underlying network's resolver so lookups keep working.
                        finalTag == "direct" && systemDns != null -> {
                            put("type", "udp")
                            put("server", systemDns)
                        }
                        finalTag == "direct" -> {
                            put("type", "https")
                            put("server", "1.1.1.1")
                        }
                        else -> {
                            put("type", "https")
                            put("server", "1.1.1.1")
                            // When the default route is a tunnel, send DNS through that tunnel
                            // instead of relying on direct access to 1.1.1.1 (often blocked).
                            if (finalTag != "block") put("detour", finalTag)
                        }
                    }
                })
            })
            put("final", DNS_REMOTE)
            put("strategy", "prefer_ipv4")
        })

        val captureAll = allRules.any { it.enabled && it.type != RoutingRuleType.APP } ||
            defaultOutbound != "direct"
        val tunnelApps = linkedSetOf<String>()
        val directApps = linkedSetOf<String>()

        val routeRules = JSONArray()
        // Sniff before matching so domain rules also work for HTTPS/QUIC and plain HTTP.
        routeRules.put(JSONObject().put("action", "sniff"))
        if (!hasIpv6) {
            routeRules.put(JSONObject().apply {
                put("ip_version", 6)
                put("action", "reject")
            })
        }

        for (rule in allRules) {
            if (!rule.enabled) continue
            val target = rule.target.trim()
            if (target.isEmpty()) continue
            val outbound = rule.outbound.trim()

            when (rule.type) {
                RoutingRuleType.APP -> {
                    if (outbound == "direct") {
                        directApps += target
                        routeRules.put(routeRule(
                            JSONObject().put("package_name", JSONArray().put(target)),
                            outbound,
                        ))
                    } else {
                        tunnelApps += target
                        if (outbound == "block" || tags.containsKey(outbound)) {
                            routeRules.put(routeRule(
                                JSONObject().put("package_name", JSONArray().put(target)),
                                outbound,
                            ))
                        }
                    }
                }

                RoutingRuleType.DOMAIN -> {
                    if (outbound == "block" || outbound == "direct" ||
                        tags.containsKey(outbound)
                    ) {
                        routeRules.put(routeRule(domainMatcher(target), outbound))
                    }
                }

                RoutingRuleType.IP -> {
                    // sing-box rejects the whole config for a bare address ("1.2.3.4" is not a
                    // valid ip_cidr), so normalise it and drop obviously malformed values instead
                    // of poisoning every tunnel.
                    val cidr = normalizeCidr(target) ?: continue
                    if (outbound == "block" || outbound == "direct" ||
                        tags.containsKey(outbound)
                    ) {
                        routeRules.put(routeRule(
                            JSONObject().put("ip_cidr", JSONArray().put(cidr)),
                            outbound,
                        ))
                    }
                }
            }
        }

        val includePackages = if (captureAll) {
            emptyList()
        } else {
            tunnelApps.toList()
        }
        val excludePackages = if (captureAll) {
            (directApps - tunnelApps).toList()
        } else {
            emptyList()
        }

        val inbound = JSONObject().apply {
            put("type", "tun")
            put("tag", "tun-in")
            put("address", JSONArray().apply {
                put(TUN_IPV4)
                if (hasIpv6) put(TUN_IPV6)
            })
            put("mtu", 1500)
            put("auto_route", true)
            put("strict_route", false)
            put("stack", "gvisor")
            put("dns_mode", "hijack")
            if (includePackages.isNotEmpty()) {
                put("include_package", JSONArray(includePackages))
            }
            if (excludePackages.isNotEmpty()) {
                put("exclude_package", JSONArray(excludePackages))
            }
        }
        root.put("inbounds", JSONArray().put(inbound))

        val endpoints = JSONArray()
        for ((name, config) in active) {
            endpoints.put(endpoint(tags.getValue(name), config))
        }
        root.put("endpoints", endpoints)
        root.put("outbounds", JSONArray().apply {
            put(JSONObject().apply {
                put("type", "direct")
                put("tag", "direct")
            })
            put(JSONObject().apply {
                put("type", "block")
                put("tag", "block")
            })
        })

        root.put("route", JSONObject().apply {
            put("rules", routeRules)
            put("final", finalTag)
            put("auto_detect_interface", true)
        })

        return root.toString(2)
    }

    private fun routeRule(matcher: JSONObject, outbound: String): JSONObject {
        val rule = JSONObject(matcher.toString())
        if (outbound == "block") {
            rule.put("action", "reject")
        } else {
            rule.put("action", "route")
            rule.put("outbound", if (outbound == "direct") "direct" else tunnelTag(outbound))
        }
        return rule
    }

    private fun domainMatcher(target: String): JSONObject {
        val matcher = JSONObject()
        val value = target.lowercase()
        when {
            value.startsWith("*.") -> {
                matcher.put("domain_suffix", JSONArray().put(value.removePrefix("*")))
            }
            value.startsWith(".") -> {
                matcher.put("domain_suffix", JSONArray().put(value))
            }
            else -> {
                matcher.put("domain", JSONArray().put(value))
                matcher.put("domain_suffix", JSONArray().put(".$value"))
            }
        }
        return matcher
    }

    /**
     * Accepts an IPv4/IPv6 address or CIDR and returns a value sing-box understands.
     * Bare hosts are expanded to /32 or /128; malformed input returns null and is skipped.
     */
    private fun normalizeCidr(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val address = value.substringBefore('/')
        val isV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(address)
        val isV6 = address.contains(':') && Regex("""^[0-9a-fA-F:.]+$""").matches(address)
        if (!isV4 && !isV6) return null
        if ('/' in value) {
            val prefix = value.substringAfter('/').toIntOrNull() ?: return null
            if (prefix !in 0..(if (isV4) 32 else 128)) return null
            return value
        }
        return "$value/${if (isV4) 32 else 128}"
    }

    private fun endpoint(tag: String, config: Config): JSONObject {
        val iface = config.getInterface()
        // Each endpoint must decide for itself: a mixed setup may contain an IPv4-only profile
        // next to an IPv6 one, and a v4-only endpoint must not advertise ::/0.
        val allowIpv6 = iface.getAddresses().any { it.getAddress() is java.net.Inet6Address }
        val endpoint = JSONObject()
        endpoint.put("type", "wireguard")
        endpoint.put("tag", tag)

        val addresses = JSONArray()
        for (address in iface.getAddresses()) addresses.put(address.toString())
        endpoint.put("address", addresses)
        endpoint.put("private_key", iface.getKeyPair().getPrivateKey().toBase64())
        endpoint.put("mtu", iface.getMtu().orElse(1420))
        if (iface.getListenPort().isPresent) {
            endpoint.put("listen_port", iface.getListenPort().get())
        }

        val peers = JSONArray()
        for (peer in config.getPeers()) {
            val peerEndpoint = peer.getEndpoint()
            if (!peerEndpoint.isPresent) continue
            val socket = peerEndpoint.get()
            val json = JSONObject()
            json.put("address", socket.getHost())
            json.put("port", socket.getPort())
            json.put("public_key", peer.getPublicKey().toBase64())
            if (peer.getPreSharedKey().isPresent) {
                json.put("pre_shared_key", peer.getPreSharedKey().get().toBase64())
            }
            val allowed = peer.getAllowedIps().map { it.toString() }
                .filter { allowIpv6 || !it.contains(':') }
                .ifEmpty { if (allowIpv6) listOf("0.0.0.0/0", "::/0") else listOf("0.0.0.0/0") }
            json.put("allowed_ips", JSONArray(allowed))
            peer.getPersistentKeepalive().ifPresent { keepalive ->
                if (keepalive.contains('-')) {
                    json.put("persistent_keepalive_interval", keepalive)
                } else {
                    keepalive.toIntOrNull()?.let {
                        json.put("persistent_keepalive_interval", it)
                    }
                }
            }
            peers.put(json)
        }
        endpoint.put("peers", peers)

        // AmneziaWG 1.x / 2.0 / 3.x parameters.
        putInt(endpoint, "jc", iface.getJunkPacketCount())
        putInt(endpoint, "jmin", iface.getJunkPacketMinSize())
        putInt(endpoint, "jmax", iface.getJunkPacketMaxSize())
        putInt(endpoint, "s1", iface.getInitPacketJunkSize())
        putInt(endpoint, "s2", iface.getResponsePacketJunkSize())
        putInt(endpoint, "s3", iface.getCookieReplyPacketJunkSize())
        putInt(endpoint, "s4", iface.getTransportPacketJunkSize())
        putMagic(endpoint, "h1", iface.getInitPacketMagicHeader())
        putMagic(endpoint, "h2", iface.getResponsePacketMagicHeader())
        putMagic(endpoint, "h3", iface.getUnderloadPacketMagicHeader())
        putMagic(endpoint, "h4", iface.getTransportPacketMagicHeader())
        iface.getSpecialJunkI1().ifPresent { endpoint.put("i1", it) }
        iface.getSpecialJunkI2().ifPresent { endpoint.put("i2", it) }
        iface.getSpecialJunkI3().ifPresent { endpoint.put("i3", it) }
        iface.getSpecialJunkI4().ifPresent { endpoint.put("i4", it) }
        iface.getSpecialJunkI5().ifPresent { endpoint.put("i5", it) }
        iface.getHeaderProtectionKey().ifPresent {
            endpoint.put("header_protection_key", it.toBase64())
        }
        iface.getContentPaddingAddition().ifPresent {
            endpoint.put("content_padding_addition", it.toIntOrNull() ?: it)
        }
        iface.getRandomTrailers().ifPresent {
            endpoint.put("random_trailers", parseBool(it))
        }
        iface.getDisableCookies().ifPresent {
            endpoint.put("disable_cookies", parseBool(it))
        }
        iface.getRekeyAfterTime().ifPresent { endpoint.put("rekey_after_time", it) }
        iface.getRekeyTimeout().ifPresent { endpoint.put("rekey_timeout", it) }
        iface.getRejectAfterTime().ifPresent { endpoint.put("reject_after_time", it) }
        iface.getKeepaliveTimeout().ifPresent { endpoint.put("keepalive_timeout", it) }
        iface.getMaxHandshakeAttempts().ifPresent {
            endpoint.put("max_handshake_attempts", it.toIntOrNull() ?: it)
        }
        return endpoint
    }

    private fun putInt(json: JSONObject, key: String, value: Optional<Int>) {
        if (value.isPresent) json.put(key, value.get())
    }

    private fun putMagic(json: JSONObject, key: String, value: Optional<String>) {
        if (!value.isPresent) return
        val raw = value.get()
        val number = raw.toIntOrNull()
        if (number != null) json.put(key, number) else json.put(key, raw)
    }

    private fun parseBool(raw: String): Boolean =
        raw == "1" || raw.equals("true", ignoreCase = true) || raw.equals("yes", ignoreCase = true)

    internal fun tunnelTag(name: String): String =
        "tunnel_" + name.replace(Regex("[^A-Za-z0-9_-]"), "_")
}
