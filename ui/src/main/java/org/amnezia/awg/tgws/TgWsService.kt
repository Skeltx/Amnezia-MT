/*
 * Copyright c 2026 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.tgws

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.amnezia.awg.R
import org.amnezia.awg.activity.PluginsActivity
import org.amnezia.awg.tgws.proxy.ProxyLog
import org.amnezia.awg.tgws.proxy.ProxyServer
import org.amnezia.awg.tgws.proxy.ProxySettings

/** Foreground host for the built-in Telegram MTProto-over-WebSocket proxy. */
class TgWsService : Service() {
    private val lock = Any()
    private var proxy: ProxyServer? = null
    @Volatile private var starting = false
    @Volatile private var stopping = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ProxyLog.sink = { level, msg ->
            when (level) {
                ProxyLog.Level.ERROR -> Log.e(TAG, msg)
                ProxyLog.Level.WARN -> Log.w(TAG, msg)
                else -> Log.d(TAG, msg)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !TgWsController.isEnabled(this)) {
            stopProxy()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(getString(R.string.tgws_notification_starting))
        synchronized(lock) {
            if (proxy != null || starting) return START_STICKY
            starting = true
            stopping = false
            Thread({
                try {
                    val settings: ProxySettings = TgWsController.settings(this)
                    val server = ProxyServer(settings)
                    server.start()
                    synchronized(lock) {
                        starting = false
                        if (stopping || !TgWsController.isEnabled(this)) {
                            runCatching { server.stop() }
                        } else {
                            proxy = server
                            running = true
                            updateNotification(getString(R.string.tgws_notification_running))
                        }
                    }
                } catch (e: Throwable) {
                    Log.e(TAG, "Telegram WS proxy failed to start", e)
                    starting = false
                    running = false
                    TgWsController.setEnabled(this, false)
                    stopForegroundCompat()
                    stopSelf()
                }
            }, "tgws-start").start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopProxy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopProxy() {
        val server: ProxyServer?
        synchronized(lock) {
            stopping = true
            server = proxy
            proxy = null
        }
        running = false
        if (server != null) runCatching { server.stop() }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.tgws_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification(text: String): Notification {
        val intent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, PluginsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(getString(R.string.tgws_title))
            .setContentText(text)
            .setContentIntent(intent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun startForegroundCompat(text: String) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(text), type)
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    companion object {
        private const val TAG = "AmneziaWG/TgWs"
        private const val CHANNEL_ID = "amnezia-tgws"
        private const val NOTIFICATION_ID = 4242
        const val ACTION_START = "org.amnezia.awg.action.TGWS_START"
        const val ACTION_STOP = "org.amnezia.awg.action.TGWS_STOP"

        @Volatile var running: Boolean = false
            private set
    }
}
