/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.plugin

import org.amnezia.awg.Application
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Installed plugin packs, one JSON file per plugin in `filesDir/plugins`. Nothing is bundled
 * with the APK: the list starts empty and is filled from GitHub by the user.
 */
object PluginRepository {
    private val idPattern = Regex("[A-Za-z0-9._-]{1,64}")

    private fun pluginsDir(): File = File(Application.get().filesDir, "plugins").apply { mkdirs() }

    fun installed(): List<RoutingPlugin> =
        pluginsDir().listFiles { file -> file.isFile && file.extension.equals("json", true) }
            ?.mapNotNull { file ->
                runCatching {
                    RoutingPlugin.fromJson(JSONObject(file.readText()))
                }.getOrNull()
            }
            ?.filter { idPattern.matches(it.id) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()

    fun enabled(): List<RoutingPlugin> = installed().filter { it.enabled }

    fun setEnabled(id: String, enabled: Boolean): Boolean {
        if (!idPattern.matches(id)) return false
        val plugin = installed().firstOrNull { it.id == id } ?: return false
        write(plugin.copy(enabled = enabled))
        return true
    }

    /** Stores a validated plugin. Reinstalling a pack keeps its current on/off state. */
    fun install(plugin: RoutingPlugin): RoutingPlugin {
        require(idPattern.matches(plugin.id)) { "invalid plugin id" }
        require(plugin.rules.isNotEmpty()) { "plugin has no rules" }
        val existing = installed().firstOrNull { it.id == plugin.id }
        val stored = if (existing == null) plugin else plugin.copy(enabled = existing.enabled)
        write(stored)
        return stored
    }

    fun remove(id: String): Boolean {
        if (!idPattern.matches(id)) return false
        return File(pluginsDir(), "$id.json").delete()
    }

    private fun write(plugin: RoutingPlugin) {
        val target = File(pluginsDir(), "${plugin.id}.json")
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(plugin.toJson().toString(2))
        Files.move(
            temp.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
    }
}
