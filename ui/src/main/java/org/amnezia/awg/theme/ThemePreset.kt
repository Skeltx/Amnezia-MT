/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.theme

import android.content.Context
import org.amnezia.awg.R
import org.json.JSONObject
import java.util.Locale

/**
 * A colour scheme. Built-in presets use a seed colour that Material's dynamic colour engine
 * expands into a full palette (Android 12+). Themes downloaded from GitHub are stored as JSON
 * files in the app-private directory and behave exactly like the built-in ones.
 */
data class ThemePreset(
    val id: String,
    val name: String,
    val author: String? = null,
    val seed: Int? = null,
    val builtIn: Boolean = true,
) {
    /** Localised name for the built-in presets, the file name for downloaded ones. */
    fun title(context: Context): String = when (id) {
        ID_DEFAULT -> context.getString(R.string.theme_default)
        ID_DYNAMIC -> context.getString(R.string.theme_dynamic)
        ID_OCEAN -> context.getString(R.string.theme_ocean)
        ID_EMERALD -> context.getString(R.string.theme_emerald)
        ID_VIOLET -> context.getString(R.string.theme_violet)
        ID_AMBER -> context.getString(R.string.theme_amber)
        ID_ROSE -> context.getString(R.string.theme_rose)
        ID_GRAPHITE -> context.getString(R.string.theme_graphite)
        else -> name
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        author?.let { put("author", it) }
        seed?.let { put("seed", String.format(Locale.US, "#%06X", it and 0xFFFFFF)) }
    }

    companion object {
        const val ID_DEFAULT = "default"
        const val ID_DYNAMIC = "dynamic"
        const val ID_OCEAN = "ocean"
        const val ID_EMERALD = "emerald"
        const val ID_VIOLET = "violet"
        const val ID_AMBER = "amber"
        const val ID_ROSE = "rose"
        const val ID_GRAPHITE = "graphite"

        val DEFAULT = ThemePreset(ID_DEFAULT, "Amnezia")
        val DYNAMIC = ThemePreset(ID_DYNAMIC, "Dynamic")

        val BUILT_INS: List<ThemePreset> = listOf(
            DEFAULT,
            DYNAMIC,
            ThemePreset(ID_OCEAN, "Ocean", seed = 0xFF1A73E8.toInt()),
            ThemePreset(ID_EMERALD, "Emerald", seed = 0xFF00875A.toInt()),
            ThemePreset(ID_VIOLET, "Violet", seed = 0xFF7C4DFF.toInt()),
            ThemePreset(ID_AMBER, "Amber", seed = 0xFFE08A00.toInt()),
            ThemePreset(ID_ROSE, "Rose", seed = 0xFFC2185B.toInt()),
            ThemePreset(ID_GRAPHITE, "Graphite", seed = 0xFF4F5B66.toInt()),
        )

        fun fromJson(obj: JSONObject, builtIn: Boolean = false): ThemePreset? {
            val id = obj.optString("id").trim()
            val name = obj.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) return null
            val author = obj.optString("author").trim().takeIf { it.isNotEmpty() }
            return ThemePreset(id, name, author, parseColor(obj.opt("seed")), builtIn)
        }

        fun parseColor(value: Any?): Int? = when (value) {
            is Number -> value.toInt()
            is String -> {
                val hex = value.trim().removePrefix("#")
                when (hex.length) {
                    6 -> hex.toLongOrNull(16)?.toInt()?.or(0xFF000000.toInt())
                    8 -> hex.toLongOrNull(16)?.toInt()
                    else -> null
                }
            }
            else -> null
        }
    }
}
