/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.plugin

import org.amnezia.awg.engine.RoutingRule
import org.amnezia.awg.engine.RoutingRuleType
import org.json.JSONArray
import org.json.JSONObject

/**
 * A single routing rule inside a plugin pack.
 *
 * Plugins do not carry tunnel names: a pack should work on any device. Therefore the only
 * supported actions are `direct` (bypass the VPN) and `block`. A plugin that needs a specific
 * tunnel can still be written, but it will only work when a tunnel with that exact name is
 * active.
 */
data class PluginRule(
    val type: RoutingRuleType,
    val target: String,
    val outbound: String = DIRECT,
) {
    companion object {
        const val DIRECT = "direct"

        fun fromJson(json: JSONObject): PluginRule? {
            val type = when (json.optString("type").lowercase()) {
                "app", "application", "package" -> RoutingRuleType.APP
                "domain", "host" -> RoutingRuleType.DOMAIN
                "ip", "cidr", "network" -> RoutingRuleType.IP
                else -> return null
            }
            val target = json.optString("value").ifBlank { json.optString("target") }.trim()
            if (target.isEmpty()) return null
            if (type == RoutingRuleType.IP && target.any { it.isWhitespace() }) return null
            val outbound = json.optString("action")
                .ifBlank { json.optString("outbound") }
                .ifBlank { DIRECT }
                .trim()
            return PluginRule(type, target, outbound)
        }
    }
}

/**
 * A downloadable rule pack. The format is intentionally close to the routing screen so packs
 * are easy to write by hand:
 *
 * ```json
 * {
 *   "id": "russian-domains",
 *   "name": "Russian Domens",
 *   "description": "Bypass Russian sites and apps",
 *   "author": "Skeltx",
 *   "version": 1,
 *   "rules": [
 *     { "type": "domain", "value": "*.ru" },
 *     { "type": "app", "value": "ru.sberbankmobile" }
 *   ]
 * }
 * ```
 */
data class RoutingPlugin(
    val id: String,
    val name: String,
    val description: String = "",
    val author: String = "",
    val version: Int = 1,
    val tags: List<String> = emptyList(),
    val rules: List<PluginRule>,
    val enabled: Boolean = true,
) {
    /** Tags are free-form, so compare case-insensitively and treat «Домен»/«Domain» as one tag. */
    fun hasTag(tag: String): Boolean = tags.any {
        it.equals(tag, ignoreCase = true) || (isDomainTag(tag) && isDomainTag(it))
    }

    private fun isDomainTag(tag: String): Boolean =
        tag.equals("Домен", ignoreCase = true) || tag.equals("Domain", ignoreCase = true)

    fun domainRules(): List<PluginRule> =
        rules.filter { it.type == RoutingRuleType.DOMAIN }

    fun toRoutingRules(): List<RoutingRule> = rules.mapIndexed { index, rule ->
        RoutingRule(
            id = "plugin:$id:$index",
            type = rule.type,
            target = rule.target,
            outbound = rule.outbound,
            enabled = enabled,
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        if (description.isNotEmpty()) put("description", description)
        if (author.isNotEmpty()) put("author", author)
        put("version", version)
        put("enabled", enabled)
        if (tags.isNotEmpty()) put("tags", JSONArray().apply { tags.forEach { put(it) } })
        put("rules", JSONArray().apply {
            rules.forEach { rule ->
                put(JSONObject().apply {
                    put("type", when (rule.type) {
                        RoutingRuleType.APP -> "app"
                        RoutingRuleType.DOMAIN -> "domain"
                        RoutingRuleType.IP -> "ip"
                    })
                    put("value", rule.target)
                    put("action", rule.outbound)
                })
            }
        })
    }

    companion object {
        fun fromJson(json: JSONObject, enabledDefault: Boolean = true): RoutingPlugin? {
            val id = json.optString("id").trim()
            val name = json.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) return null
            val array = json.optJSONArray("rules") ?: return null
            val rules = (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { PluginRule.fromJson(it) }
            }
            if (rules.isEmpty()) return null
            return RoutingPlugin(
                id = id,
                name = name,
                description = json.optString("description").trim(),
                author = json.optString("author").trim(),
                version = json.optInt("version", 1).coerceAtLeast(1),
                tags = parseTags(json),
                rules = rules,
                enabled = json.optBoolean("enabled", enabledDefault),
            )
        }

        /** Accepts both `"tags": ["Домен", "Россия"]` and a legacy comma-separated string. */
        private fun parseTags(json: JSONObject): List<String> {
            val values = mutableListOf<String>()
            val array = json.optJSONArray("tags")
            if (array != null) {
                for (index in 0 until array.length()) {
                    values += array.optString(index)
                }
            } else {
                values += json.optString("tags").split(',')
            }
            return values
                .asSequence()
                .map { it.trim().take(32) }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .take(12)
                .toList()
        }
    }
}
