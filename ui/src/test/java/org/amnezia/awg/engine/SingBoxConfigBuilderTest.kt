package org.amnezia.awg.engine

import org.amnezia.awg.config.Config
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.StringReader

class SingBoxConfigBuilderTest {
    private val sample = """
        [Interface]
        Address = 192.0.2.2/32,2001:db8:ffff:ffff:ffff:ffff:ffff:ffff/128
        DNS = 192.0.2.0
        PrivateKey = TFlmmEUC7V7VtiDYLKsbP5rySTKLIZq1yn8lMqK83wo=
        MTU = 1420
        Jc = 4
        Jmin = 10
        Jmax = 50
        S1 = 55
        S2 = 42
        S3 = 40
        S4 = 12
        H1 = 1
        H2 = 2
        H3 = 3
        H4 = 4
        I1 = dGVzdC1qdW5r
        RekeyAfterTime = 120
        MaxHandshakeAttempts = 18
        [Peer]
        AllowedIPs = 0.0.0.0/0, ::0/0
        Endpoint = 192.0.2.1:51820
        PersistentKeepalive = 25
        PublicKey = vBN7qyUTb5lJtWYJ8LhbPio1Z4RcyBPGnqFBGn6O6Qg=
    """.trimIndent()

    @Test
    fun buildsMultipleEndpointsAndSplitRules() {
        val config = Config.parse(BufferedReader(StringReader(sample)))
        val settings = RoutingSettings(
            defaultOutbound = "direct",
            rules = listOf(
                RoutingRule(type = RoutingRuleType.APP, target = "com.example.app", outbound = "work"),
                RoutingRule(type = RoutingRuleType.DOMAIN, target = "example.com", outbound = "home"),
                RoutingRule(type = RoutingRuleType.IP, target = "10.0.0.0/8", outbound = "direct"),
            ),
        )

        val json = SingBoxConfigBuilder.build(
            mapOf("home" to config, "work" to config),
            settings,
        )
        val root = JSONObject(json)

        assertEquals(2, root.getJSONArray("endpoints").length())
        assertEquals(1, root.getJSONArray("inbounds").length())
        val rules = root.getJSONObject("route").getJSONArray("rules")
        assertTrue(rules.length() >= 4) // sniff + app + domain + ip
        assertEquals("direct", root.getJSONObject("route").getString("final"))

        val endpoint = root.getJSONArray("endpoints").getJSONObject(0)
        assertEquals("wireguard", endpoint.getString("type"))
        assertEquals(4, endpoint.getInt("jc"))
        assertEquals(1, endpoint.getInt("h1"))
        assertEquals("dGVzdC1qdW5r", endpoint.getString("i1"))
        assertEquals("120", endpoint.getString("rekey_after_time"))
        assertEquals(18, endpoint.getInt("max_handshake_attempts"))

        File("build/sample-singbox.json").writeText(json)
    }

    @Test
    fun singleTunnelBecomesDefaultEvenWithCarveOutRules() {
        val config = Config.parse(BufferedReader(StringReader(sample)))
        val settings = RoutingSettings(
            defaultOutbound = "direct",
            rules = listOf(
                RoutingRule(type = RoutingRuleType.APP, target = "com.example.bank", outbound = "direct"),
                RoutingRule(type = RoutingRuleType.DOMAIN, target = "example.ru", outbound = "direct"),
            ),
        )

        val json = SingBoxConfigBuilder.build(mapOf("home" to config), settings)
        val root = JSONObject(json)

        // Carve-out rules must not turn the only tunnel into a no-op.
        assertEquals("tunnel_home", root.getJSONObject("route").getString("final"))

        val split = RoutingSettings(
            defaultOutbound = "direct",
            rules = listOf(
                RoutingRule(type = RoutingRuleType.APP, target = "com.example.app", outbound = "home"),
            ),
        )
        val splitRoot = JSONObject(SingBoxConfigBuilder.build(mapOf("home" to config), split))
        // An explicit "only this app goes through the tunnel" setup keeps the rest direct.
        assertEquals("direct", splitRoot.getJSONObject("route").getString("final"))
    }

    @Test
    fun collidingNamesUseUniqueTagsInRules() {
        val config = Config.parse(BufferedReader(StringReader(sample)))
        val settings = RoutingSettings(
            defaultOutbound = "direct",
            rules = listOf(
                RoutingRule(type = RoutingRuleType.APP, target = "com.example.app", outbound = "a_b"),
            ),
        )

        val json = SingBoxConfigBuilder.build(
            linkedMapOf("a b" to config, "a_b" to config),
            settings,
        )
        val rules = JSONObject(json).getJSONObject("route").getJSONArray("rules")

        var routedTo: String? = null
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            if (rule.optJSONArray("package_name")?.optString(0) == "com.example.app") {
                routedTo = rule.optString("outbound")
            }
        }
        // The second endpoint's tag got the "_2" suffix; its rule must follow it, not the old tag.
        assertEquals("tunnel_a_b_2", routedTo)
    }

    @Test
    fun ipv4OnlyProfileDoesNotAdvertiseIpv6() {
        val ipv4Only = sample.replace(
            "Address = 192.0.2.2/32,2001:db8:ffff:ffff:ffff:ffff:ffff:ffff/128",
            "Address = 192.0.2.2/32",
        )
        val config = Config.parse(BufferedReader(StringReader(ipv4Only)))
        val json = SingBoxConfigBuilder.build(mapOf("home" to config), RoutingSettings())
        val root = JSONObject(json)

        val tunAddresses = root.getJSONArray("inbounds").getJSONObject(0).getJSONArray("address")
        assertEquals(1, tunAddresses.length())
        assertEquals("172.19.0.1/30", tunAddresses.getString(0))

        val rules = root.getJSONObject("route").getJSONArray("rules")
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        assertEquals(6, rules.getJSONObject(1).getInt("ip_version"))
        assertEquals("reject", rules.getJSONObject(1).getString("action"))

        val allowed = root.getJSONArray("endpoints").getJSONObject(0)
            .getJSONArray("peers").getJSONObject(0).getJSONArray("allowed_ips")
        for (i in 0 until allowed.length()) {
            assertTrue(!allowed.getString(i).contains(':'))
        }
    }
}
