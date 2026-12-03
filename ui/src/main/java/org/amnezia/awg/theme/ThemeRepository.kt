/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.theme

import org.amnezia.awg.Application
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Built-in presets plus the themes the user installed from GitHub. Installed themes live as
 * one JSON file per theme in `filesDir/themes`, so they survive app updates and can be removed
 * without touching the rest of the settings.
 */
object ThemeRepository {
    private val idPattern = Regex("[A-Za-z0-9._-]{1,64}")

    private fun themesDir(): File = File(Application.get().filesDir, "themes").apply { mkdirs() }

    fun builtIns(): List<ThemePreset> = ThemePreset.BUILT_INS

    fun installed(): List<ThemePreset> =
        themesDir().listFiles { file -> file.isFile && file.extension.equals("json", true) }
            ?.mapNotNull { file ->
                runCatching { ThemePreset.fromJson(JSONObject(file.readText()), builtIn = false) }.getOrNull()
            }
            ?.filter { idPattern.matches(it.id) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()

    fun all(): List<ThemePreset> = builtIns() + installed()

    fun find(id: String): ThemePreset = all().firstOrNull { it.id == id } ?: ThemePreset.DEFAULT

    fun isBuiltIn(id: String): Boolean = ThemePreset.BUILT_INS.any { it.id == id }

    /** Stores a validated theme. Throws [IllegalArgumentException] for bad ids and duplicates. */
    fun install(preset: ThemePreset): ThemePreset {
        require(idPattern.matches(preset.id)) { "invalid theme id" }
        require(!isBuiltIn(preset.id)) { "theme id is reserved" }
        writeAtomically(File(themesDir(), "${preset.id}.json"), preset.toJson().toString(2))
        return preset
    }

    private fun writeAtomically(target: File, content: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(content)
        Files.move(
            temp.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
    }

    fun remove(id: String): Boolean {
        if (isBuiltIn(id)) return false
        if (!idPattern.matches(id)) return false
        return File(themesDir(), "$id.json").delete()
    }
}
