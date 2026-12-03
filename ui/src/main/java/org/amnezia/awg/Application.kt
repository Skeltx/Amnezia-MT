/*
 * Copyright © 2017-2023 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package org.amnezia.awg

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.StrictMode
import android.os.StrictMode.ThreadPolicy
import android.os.StrictMode.VmPolicy
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import org.amnezia.awg.backend.Backend
import org.amnezia.awg.configStore.FileConfigStore
import org.amnezia.awg.engine.SingBoxBackend
import org.amnezia.awg.model.TunnelManager
import org.amnezia.awg.theme.ThemeApplier
import org.amnezia.awg.theme.ThemeRepository
import org.amnezia.awg.util.NetworkState
import org.amnezia.awg.util.NetworkType
import org.amnezia.awg.util.RootShell
import org.amnezia.awg.util.ToolsInstaller
import org.amnezia.awg.util.UserKnobs
import org.amnezia.awg.util.applicationScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.lang.ref.WeakReference
import java.util.Locale

class Application : android.app.Application() {
    private val futureBackend = CompletableDeferred<Backend>()
    private val coroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, throwable ->
            Log.e(TAG, "Uncaught coroutine failure", throwable)
        },
    )
    private var backend: Backend? = null
    private lateinit var rootShell: RootShell
    private lateinit var preferencesDataStore: DataStore<Preferences>
    private lateinit var toolsInstaller: ToolsInstaller
    private lateinit var tunnelManager: TunnelManager
    private lateinit var networkState: NetworkState

    override fun attachBaseContext(context: Context) {
        super.attachBaseContext(context)
        if (BuildConfig.MIN_SDK_VERSION > Build.VERSION.SDK_INT) {
            @Suppress("UnsafeImplicitIntentLaunch")
            val intent = Intent(Intent.ACTION_MAIN)
            intent.addCategory(Intent.CATEGORY_HOME)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            System.exit(0)
        }
    }

    private fun applyThemeMode(mode: String) {
        val nightMode = when (mode) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }

    /**
     * Applies the in-app language. "system" clears the override so the app follows the device
     * locale again. AppCompat keeps the value in memory, so it has to be restored on every
     * process start from our DataStore.
     */
    private fun applyLanguage(tag: String) {
        val locales = if (tag == "system" || tag.isEmpty()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }
        if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != locales.toLanguageTags()) {
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    private fun determineBackend(): Backend = SingBoxBackend(applicationContext)

    /**
     * libbox needs its file layout before the first CommandServer is constructed. Keep it in the
     * app-private directory: sing-box writes its cache, logs and command socket there.
     */
    private fun setupLibbox() {
        val base = File(filesDir, "engine").apply { mkdirs() }
        val working = File(base, "work").apply { mkdirs() }
        val temp = File(cacheDir, "engine").apply { mkdirs() }
        Libbox.setup(SetupOptions().apply {
            basePath = base.path
            workingPath = working.path
            tempPath = temp.path
            fixAndroidStack = true
            logMaxLines = 3000
            debug = BuildConfig.DEBUG
            appVersion = BuildConfig.VERSION_NAME
        })
    }

    override fun onCreate() {
        Log.i(TAG, USER_AGENT)
        super.onCreate()
        rootShell = RootShell(applicationContext)
        toolsInstaller = ToolsInstaller(applicationContext, rootShell)
        preferencesDataStore = PreferenceDataStoreFactory.create { applicationContext.preferencesDataStoreFile("settings") }
        runBlocking {
            applyThemeMode(UserKnobs.themeMode.first())
            applyLanguage(UserKnobs.language.first())
            ThemeApplier.setActive(ThemeRepository.find(UserKnobs.themePreset.first()))
        }
        UserKnobs.themeMode.onEach { applyThemeMode(it) }.launchIn(coroutineScope)
        UserKnobs.language.onEach { applyLanguage(it) }.launchIn(coroutineScope)
        UserKnobs.themePreset.onEach { ThemeApplier.setActive(ThemeRepository.find(it)) }.launchIn(coroutineScope)
        tunnelManager = TunnelManager(FileConfigStore(applicationContext))
        tunnelManager.onCreate()

        // Initialize network state monitor for auto-reconnection
        networkState = NetworkState(applicationContext) { oldType, newType ->
            Log.i(TAG, "NetworkState callback: Network changed: $oldType -> $newType")
            onNetworkChange(oldType, newType)
        }

        coroutineScope.launch(Dispatchers.IO) {
            try {
                setupLibbox()
                backend = determineBackend()
                futureBackend.complete(backend!!)
                networkState.bindNetworkListener()
            } catch (e: Throwable) {
                Log.e(TAG, Log.getStackTraceString(e))
                futureBackend.completeExceptionally(e)
            }
        }

        if (BuildConfig.DEBUG) {
            StrictMode.setVmPolicy(VmPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setThreadPolicy(ThreadPolicy.Builder().detectAll().penaltyLog().build())
        }
    }

    override fun onTerminate() {
        networkState.unbindNetworkListener()
        coroutineScope.cancel()
        super.onTerminate()
    }

    /**
     * Called when network changes (e.g., WiFi to Mobile or vice versa).
     * Reconnects active tunnels to ensure VPN connection works on new network.
     */
    private fun onNetworkChange(oldType: NetworkType, newType: NetworkType) {
        Log.i(TAG, "onNetworkChange called: $oldType -> $newType")
        
        if (newType == NetworkType.NONE) {
            Log.i(TAG, "Network lost, waiting for new connection...")
            return
        }

        coroutineScope.launch {
            // sing-box follows the default interface itself; restarting every endpoint on a
            // network change would only drop connections and flap the UI.
            if (backend is SingBoxBackend) return@launch
            try {
                val activeTunnels = tunnelManager.getTunnels().filter { 
                    it.state == org.amnezia.awg.backend.Tunnel.State.UP 
                }

                if (activeTunnels.isEmpty()) {
                    Log.d(TAG, "No active tunnels, skipping reconnection")
                    return@launch
                }

                Log.i(TAG, "Reconnecting ${activeTunnels.size} tunnel(s) after network change: $oldType -> $newType")

                for (tunnel in activeTunnels) {
                    try {
                        Log.d(TAG, "Disconnecting tunnel: ${tunnel.name}")
                        // Toggle tunnel off and on to reconnect
                        tunnel.setStateAsync(org.amnezia.awg.backend.Tunnel.State.DOWN)
                        kotlinx.coroutines.delay(500) // Small delay for cleanup
                        Log.d(TAG, "Reconnecting tunnel: ${tunnel.name}")
                        tunnel.setStateAsync(org.amnezia.awg.backend.Tunnel.State.UP)
                        Log.i(TAG, "Successfully reconnected tunnel: ${tunnel.name}")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to reconnect tunnel ${tunnel.name}", e)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during network change handling", e)
            }
        }
    }

    companion object {
        val USER_AGENT = String.format(Locale.ENGLISH, "AmneziaWG/%s (Android %d; %s; %s; %s %s; %s)", BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, if (Build.SUPPORTED_ABIS.isNotEmpty()) Build.SUPPORTED_ABIS[0] else "unknown ABI", Build.BOARD, Build.MANUFACTURER, Build.MODEL, Build.FINGERPRINT)
        private const val TAG = "AmneziaWG/Application"
        private lateinit var weakSelf: WeakReference<Application>

        fun get(): Application {
            return weakSelf.get()!!
        }

        suspend fun getBackend() = get().futureBackend.await()

        fun getRootShell() = get().rootShell

        fun getPreferencesDataStore() = get().preferencesDataStore

        fun getToolsInstaller() = get().toolsInstaller

        fun getTunnelManager() = get().tunnelManager

        fun getCoroutineScope() = get().coroutineScope

        fun getNetworkState() = get().networkState
    }

    init {
        weakSelf = WeakReference(this)
    }
}
