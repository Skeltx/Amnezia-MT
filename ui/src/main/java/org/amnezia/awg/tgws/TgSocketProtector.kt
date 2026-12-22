/*
 * Copyright c 2026 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.tgws

import java.net.Socket

/**
 * Lets the Telegram WS proxy bypass the app's own VPN TUN. Without this, WSS traffic from the
 * proxy would be captured by sing-box and sent through the default route (possibly a tunnel),
 * defeating the point of a direct Telegram bypass.
 */
object TgSocketProtector {
    @Volatile private var owner: Any? = null
    @Volatile private var protector: ((Socket) -> Boolean)? = null

    fun install(owner: Any, protect: (Socket) -> Boolean) {
        this.owner = owner
        this.protector = protect
    }

    fun remove(owner: Any) {
        if (this.owner === owner) {
            protector = null
            this.owner = null
        }
    }

    fun protect(socket: Socket) {
        try {
            protector?.invoke(socket)
        } catch (_: Throwable) {
        }
    }
}
