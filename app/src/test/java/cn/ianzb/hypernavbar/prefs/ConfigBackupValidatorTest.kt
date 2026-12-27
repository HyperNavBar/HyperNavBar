package cn.ianzb.hypernavbar.prefs

import cn.ianzb.hypernavbar.hook.prefs.HookKeys
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupValidatorTest {

    private val spec = OptionSpec(key = "test_apps", titleRes = 0, type = OptionType.PACKAGE_LIST)
    private val specs = mapOf(spec.key to spec)

    @Test
    fun `versioned backup validates app settings rules and optional safe mode`() {
        val json = """
            {
              "backupVersion": 1,
              "appSettings": {
                "themeMode": "Dark",
                "bottomBarStyle": 2,
                "railStyle": 2,
                "isBlurEnabled": false,
                "applyIntervalMinutes": 15,
                "autoApplyAfterEdit": false,
                "checkUpdateOnLaunch": false,
                "language": "en",
                "forcedMode": "4.0",
                "hideLauncherIcon": true,
                "rulesConfigs": [
                  {
                    "id": "r1",
                    "type": "CLOUD",
                    "url": "https://example.invalid/rules.json",
                    "jsonContent": "",
                    "cachedContent": "{\"apps\":[]}",
                    "name": "Test",
                    "priority": 0,
                    "lastRefreshTime": 123,
                    "refreshIntervalMs": 60000,
                    "appCount": 2,
                    "enabled": true,
                    "unknown": "ignored"
                  }
                ]
              },
              "featureSettings": {
                "test_apps": "com.example.one\ncom.example.two"
              }
            }
        """.trimIndent()
        val validated = ConfigBackup.parseJson(json, specs)
        assertNotNull(validated)
        validated!!
        assertTrue(validated.versioned)
        assertNull(validated.safeModePackages)
        val settings = validated.appSettings!!
        assertEquals("Dark", settings.themeMode)
        assertEquals(2, settings.bottomBarStyle)
        assertEquals(15, settings.applyIntervalMinutes)
        assertEquals(false, settings.autoApplyAfterEdit)
        assertEquals("4.0", settings.forcedMode)
        val rules = settings.rulesConfigs!!
        assertEquals(listOf("r1"), rules.map { it.id })
        assertEquals("Test", rules.single().name)
        assertEquals("com.example.one\ncom.example.two", validated.features[spec.key])
    }

    @Test
    fun `missing and empty rules configs keep distinct meanings`() {
        val missing = ConfigBackup.parseJson(
            """{"backupVersion":1,"appSettings":{},"featureSettings":{}}""",
            specs,
        )
        assertNotNull(missing)
        val missingSettings = missing!!.appSettings!!
        assertNull(missingSettings.rulesConfigs)
        assertEquals(1, missingSettings.applyIntervalMinutes)
        assertEquals("auto", missingSettings.forcedMode)

        val empty = ConfigBackup.parseJson(
            """{"backupVersion":1,"appSettings":{"rulesConfigs":[]},"featureSettings":{}}""",
            specs,
        )
        assertNotNull(empty)
        assertEquals(emptyList<Any>(), empty!!.appSettings!!.rulesConfigs)
    }

    @Test
    fun `malformed rules and safe mode packages reject the backup`() {
        assertNull(
            ConfigBackup.parseJson(
                """{"backupVersion":1,"appSettings":{"rulesConfigs":"bad"},"featureSettings":{}}""",
                specs,
            ),
        )
        assertNull(
            ConfigBackup.parseJson(
                """{"backupVersion":1,"appSettings":{"rulesConfigs":[{"type":"BAD"}]},"featureSettings":{}}""",
                specs,
            ),
        )
        assertNull(
            ConfigBackup.parseJson(
                """{"backupVersion":1,"appSettings":{},"featureSettings":{},"safeModePackages":"bad"}""",
                specs,
            ),
        )
    }

    @Test
    fun `large derived rule payloads and runtime sets survive validation`() {
        val payloadKey = HookKeys.payloadKey("com.example.big")
        val largePayload = "{\"" + "key".repeat(1500) + "\":1}"
        val visibilityRules = "{" + (0 until 150).joinToString(",") {
            "\"com.example.vis$it\":\"alwaysHide\""
        } + "}"
        val excluded = List(ConfigBackupValidator.MAX_LIST_ITEMS + 100) { "com.example.app$it" }
        val requested = List(100) { "com.example.req$it" }
        assertTrue(largePayload.length > ConfigBackupValidator.MAX_STRING_LENGTH)
        assertTrue(visibilityRules.length > ConfigBackupValidator.MAX_STRING_LENGTH)
        assertTrue(excluded.size > ConfigBackupValidator.MAX_LIST_ITEMS)

        val features = JSONObject()
            .put(payloadKey, largePayload)
            .put(DerivedPrefKeys.RULE_PAYLOAD_COUNT, 1)
            .put(DerivedPrefKeys.RULE_EXCLUDED_PACKAGES, JSONArray(excluded))
            .put(DerivedPrefKeys.GESTURE_VISIBILITY_RULES, visibilityRules)
            .put(DerivedPrefKeys.SCOPE_REQUESTED_PACKAGES, JSONArray(requested))
        val backup = JSONObject()
            .put("backupVersion", 1)
            .put("appSettings", JSONObject())
            .put("featureSettings", features)

        val validated = ConfigBackup.parseJson(backup.toString(), specs)

        assertNotNull(validated)
        assertEquals(largePayload, validated!!.features[payloadKey])
        assertEquals(1, validated.features[DerivedPrefKeys.RULE_PAYLOAD_COUNT])
        assertEquals(excluded.toSet(), validated.features[DerivedPrefKeys.RULE_EXCLUDED_PACKAGES])
        assertEquals(visibilityRules, validated.features[DerivedPrefKeys.GESTURE_VISIBILITY_RULES])
        assertEquals(requested.toSet(), validated.features[DerivedPrefKeys.SCOPE_REQUESTED_PACKAGES])
    }

    @Test
    fun `derived preferences still require their declared types`() {
        val backup = JSONObject()
            .put("backupVersion", 1)
            .put("appSettings", JSONObject())
            .put(
                "featureSettings",
                JSONObject()
                    .put(DerivedPrefKeys.RULE_PAYLOAD_COUNT, "not a number")
                    .put(DerivedPrefKeys.RULE_EXCLUDED_PACKAGES, mapOf("bad" to 1)),
            )
        assertNull(ConfigBackup.parseJson(backup.toString(), specs))
    }
}
