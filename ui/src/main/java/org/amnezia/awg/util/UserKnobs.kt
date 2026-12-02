/*
 * Copyright © 2017-2023 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package org.amnezia.awg.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import org.amnezia.awg.Application
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

object UserKnobs {
    private val ENABLE_KERNEL_MODULE = booleanPreferencesKey("enable_kernel_module")
    val enableKernelModule: Flow<Boolean>
        get() = Application.getPreferencesDataStore().data.map {
            it[ENABLE_KERNEL_MODULE] ?: false
        }

    suspend fun setEnableKernelModule(enable: Boolean?) {
        Application.getPreferencesDataStore().edit {
            if (enable == null)
                it.remove(ENABLE_KERNEL_MODULE)
            else
                it[ENABLE_KERNEL_MODULE] = enable
        }
    }

    private val MULTIPLE_TUNNELS = booleanPreferencesKey("multiple_tunnels")
    val multipleTunnels: Flow<Boolean>
        get() = Application.getPreferencesDataStore().data.map {
            it[MULTIPLE_TUNNELS] ?: false
        }

    private val DARK_THEME = booleanPreferencesKey("dark_theme")
    val darkTheme: Flow<Boolean>
        get() = Application.getPreferencesDataStore().data.map {
            it[DARK_THEME] ?: false
        }

    suspend fun setDarkTheme(on: Boolean) {
        Application.getPreferencesDataStore().edit {
            it[DARK_THEME] = on
        }
    }

    private val THEME_MODE = stringPreferencesKey("theme_mode")
    val themeMode: Flow<String>
        get() = Application.getPreferencesDataStore().data.map {
            it[THEME_MODE] ?: "system"
        }

    suspend fun setThemeMode(mode: String) {
        Application.getPreferencesDataStore().edit {
            it[THEME_MODE] = mode
        }
    }

    private val THEME_PRESET = stringPreferencesKey("theme_preset")
    val themePreset: Flow<String>
        get() = Application.getPreferencesDataStore().data.map {
            it[THEME_PRESET] ?: "default"
        }

    suspend fun setThemePreset(id: String) {
        Application.getPreferencesDataStore().edit {
            it[THEME_PRESET] = id
        }
    }

    private val LANGUAGE = stringPreferencesKey("language")
    val language: Flow<String>
        get() = Application.getPreferencesDataStore().data.map {
            it[LANGUAGE] ?: "system"
        }

    suspend fun setLanguage(tag: String) {
        Application.getPreferencesDataStore().edit {
            it[LANGUAGE] = tag
        }
    }

    private val ALLOW_REMOTE_CONTROL_INTENTS = booleanPreferencesKey("allow_remote_control_intents")
    val allowRemoteControlIntents: Flow<Boolean>
        get() = Application.getPreferencesDataStore().data.map {
            it[ALLOW_REMOTE_CONTROL_INTENTS] ?: false
        }

    private val RESTORE_ON_BOOT = booleanPreferencesKey("restore_on_boot")
    val restoreOnBoot: Flow<Boolean>
        get() = Application.getPreferencesDataStore().data.map {
            it[RESTORE_ON_BOOT] ?: false
        }

    private val LAST_USED_TUNNEL = stringPreferencesKey("last_used_tunnel")
    val lastUsedTunnel: Flow<String?>
        get() = Application.getPreferencesDataStore().data.map {
            it[LAST_USED_TUNNEL]
        }

    suspend fun setLastUsedTunnel(lastUsedTunnel: String?) {
        Application.getPreferencesDataStore().edit {
            if (lastUsedTunnel == null)
                it.remove(LAST_USED_TUNNEL)
            else
                it[LAST_USED_TUNNEL] = lastUsedTunnel
        }
    }

    private val RUNNING_TUNNELS = stringSetPreferencesKey("enabled_configs")
    val runningTunnels: Flow<Set<String>>
        get() = Application.getPreferencesDataStore().data.map {
            it[RUNNING_TUNNELS] ?: emptySet()
        }

    suspend fun setRunningTunnels(runningTunnels: Set<String>) {
        Application.getPreferencesDataStore().edit {
            if (runningTunnels.isEmpty())
                it.remove(RUNNING_TUNNELS)
            else
                it[RUNNING_TUNNELS] = runningTunnels
        }
    }

    private val PLUGINS_SEEDED = booleanPreferencesKey("plugins_seeded")
    val pluginsSeeded: Flow<Boolean>
        get() = Application.getPreferencesDataStore().data.map {
            it[PLUGINS_SEEDED] ?: false
        }

    suspend fun setPluginsSeeded(seeded: Boolean) {
        Application.getPreferencesDataStore().edit {
            it[PLUGINS_SEEDED] = seeded
        }
    }
}
