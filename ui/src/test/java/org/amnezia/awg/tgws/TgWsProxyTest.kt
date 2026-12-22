package org.amnezia.awg.tgws

import org.amnezia.awg.tgws.proxy.ProxyServer
import org.amnezia.awg.tgws.proxy.ProxySettings
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

class TgWsProxyTest {
    @Test
    fun proxyBindsAndStops() {
        val port = ServerSocket(0).use { it.localPort }
        val settings = ProxySettings(
            host = "127.0.0.1",
            port = port,
            secretHex = "00112233445566778899aabbccddeeff",
            fallbackCfproxy = false,
            cfproxyH2Media = false,
            poolSize = 0,
        )
        assertTrue(settings.proxyLink().startsWith("tg://proxy?server=127.0.0.1&port=$port&secret=dd"))
        val server = ProxyServer(settings)
        server.start()
        try {
            Socket().use {
                it.connect(InetSocketAddress("127.0.0.1", port), 2000)
                assertTrue(it.isConnected)
            }
        } finally {
            server.stop()
        }
    }
}
