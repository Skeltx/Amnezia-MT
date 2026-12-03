package org.amnezia.awg.plugin

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPluginTest {
    @Test
    fun tagsAreParsedAndSerialized() {
        val json = JSONObject(
            """
            {
              "id": "domens",
              "name": "Domens",
              "tags": ["Домен", "Россия", "домен", " "],
              "rules": [
                { "type": "domain", "value": "example.ru" },
                { "type": "app", "value": "ru.example.app" },
                { "type": "domain", "value": "example.su" }
              ]
            }
            """.trimIndent(),
        )

        val plugin = RoutingPlugin.fromJson(json)!!
        assertEquals(listOf("Домен", "Россия"), plugin.tags)
        assertTrue(plugin.hasTag("домен"))
        assertTrue(plugin.hasTag("Domain"))
        assertEquals(2, plugin.domainRules().size)

        val restored = RoutingPlugin.fromJson(plugin.toJson())!!
        assertEquals(listOf("Домен", "Россия"), restored.tags)
    }

    @Test
    fun legacyCommaSeparatedTagsStillWork() {
        val plugin = RoutingPlugin.fromJson(
            JSONObject(
                """
                {
                  "id": "legacy",
                  "name": "Legacy",
                  "tags": "Домен, Россия",
                  "rules": [{ "type": "domain", "value": "example.org" }]
                }
                """.trimIndent(),
            ),
        )!!

        assertEquals(listOf("Домен", "Россия"), plugin.tags)
    }

    @Test
    fun pluginWithoutTagsKeepsWorking() {
        val plugin = RoutingPlugin.fromJson(
            JSONObject(
                """
                {
                  "id": "plain",
                  "name": "Plain",
                  "rules": [{ "type": "ip", "value": "10.0.0.0/8" }]
                }
                """.trimIndent(),
            ),
        )!!

        assertTrue(plugin.tags.isEmpty())
        assertFalse(plugin.hasTag("Домен"))
    }
}
