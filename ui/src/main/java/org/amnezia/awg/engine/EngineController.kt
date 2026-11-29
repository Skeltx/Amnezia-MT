package org.amnezia.awg.engine

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Small facade around the foreground [SingBoxService]. The backend writes the generated config
 * first and then asks the service to (re)load it, so the service never needs a Binder API.
 */
object EngineController {
    private const val TAG = "AmneziaWG/Engine"

    const val ACTION_START = "org.amnezia.awg.engine.action.START"
    const val ACTION_STOP = "org.amnezia.awg.engine.action.STOP"
    const val ACTION_RELOAD = "org.amnezia.awg.engine.action.RELOAD"
    const val CONFIG_FILE = "config.json"

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var lastError: String? = null
        private set

    fun start(context: Context, config: String) {
        val dir = File(context.filesDir, "engine").apply { mkdirs() }
        writeAtomically(File(dir, CONFIG_FILE), config)
        lastError = null
        send(context, ACTION_START)
    }

    /**
     * The service reads the config on its own worker thread while this method may be writing the
     * next revision, and the process can be killed mid-write. Writing in place produced truncated
     * or doubled JSON ("invalid character after top-level value"), which left the engine dead and
     * the UI stuck on "Connecting". Write a sibling file and rename it so readers only ever see a
     * complete config.
     */
    private fun writeAtomically(file: File, content: String) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(content)
        if (temp.renameTo(file)) return
        // renameTo does not replace an existing file on every filesystem.
        if (file.delete() && temp.renameTo(file)) return
        file.writeText(content)
        temp.delete()
    }

    fun reload(context: Context) = send(context, ACTION_RELOAD)

    fun stop(context: Context) {
        // A VpnService can stay alive while the system holds the VPN binding, so ask the
        // service to close the command server and the TUN itself. Fall back to stopService if
        // a foreground-service start is not allowed in the current process state.
        val intent = Intent(context, SingBoxService::class.java).setAction(ACTION_STOP)
        runCatching { ContextCompat.startForegroundService(context, intent) }
            .onFailure {
                Log.w(TAG, "cannot start stop command, stopping service", it)
                runCatching { context.stopService(intent) }
            }
    }

    fun onStarted() {
        running = true
        lastError = null
    }

    fun onStopped() {
        running = false
    }

    fun onError(error: Throwable) {
        running = false
        lastError = error.message ?: error.javaClass.simpleName
        Log.e(TAG, "engine error", error)
    }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, SingBoxService::class.java).setAction(action)
        runCatching { ContextCompat.startForegroundService(context, intent) }
            .onFailure { Log.e(TAG, "cannot send $action", it) }
    }
}
