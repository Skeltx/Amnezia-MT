/*
 * Copyright c 2026 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.tgws

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import org.amnezia.awg.tgws.proxy.Bytes
import org.amnezia.awg.tgws.proxy.ProxySettings

/** State and lifecycle helpers for the built-in Telegram WebSocket proxy. */
object TgWsController {
    const val PLUGIN_ID = "tgws"
    const val PORT = 1443
    private const val PREFS = "tgws_proxy"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SECRET = "secret"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun secretHex(context: Context): String {
        val p = prefs(context)
        val existing = p.getString(KEY_SECRET, null)
        if (!existing.isNullOrBlank()) return existing
        val fresh = Bytes.toHex(Bytes.random(16))
        p.edit().putString(KEY_SECRET, fresh).apply()
        return fresh
    }

    fun settings(context: Context): ProxySettings = ProxySettings(
        host = "127.0.0.1",
        port = PORT,
        secretHex = secretHex(context),
    )

    fun link(context: Context): String = settings(context).proxyLink()

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, TgWsService::class.java).setAction(TgWsService.ACTION_START),
            )
        } else {
            context.stopService(Intent(context, TgWsService::class.java))
        }
    }

    fun stop(context: Context) {
        setEnabled(context, false)
    }
}
