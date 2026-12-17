package com.example.aibutlerbrian.lighting

import com.example.aibutlerbrian.cinema.CinemaBangConfig
import com.example.aibutlerbrian.macros.CinemaMacroConfig
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.CinemaPresetLightTarget
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.macros.MacroType
import com.example.aibutlerbrian.tuya.TuyaScene
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTriggerAndMacroTest {

    @Test
    fun macroTypeFromName_parsesCinemaAndGoodnightVariants() {
        assertEquals(MacroType.CINEMA, MacroType.fromName("cinema"))
        assertEquals(MacroType.CINEMA, MacroType.fromName("Cinema Mode"))
        assertEquals(MacroType.CINEMA, MacroType.fromName("movie mode"))
        assertEquals(MacroType.GOODNIGHT, MacroType.fromName("goodnight"))
        assertEquals(MacroType.GOODNIGHT, MacroType.fromName("Good Night"))
        assertEquals(MacroType.GOODNIGHT, MacroType.fromName("bedtime"))
        assertNull(MacroType.fromName("party"))
    }

    @Test
    fun computeNextSunsetTrigger_fires20MinutesBeforeNextUpcomingSunset() {
        val zone = ZoneId.of("Europe/London")
        val sunsets = listOf(
            ZonedDateTime.of(2026, 12, 8, 16, 0, 0, 0, zone),
            ZonedDateTime.of(2026, 12, 9, 15, 59, 0, 0, zone),
        )

        val afternoon = ZonedDateTime.of(2026, 12, 8, 14, 0, 0, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 8, 15, 40, 0, 0, zone),
            SmartTriggerManager.computeNextSunsetTrigger(sunsets, afternoon, 20),
        )

        val afterTodayTrigger = ZonedDateTime.of(2026, 12, 8, 15, 45, 0, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 9, 15, 39, 0, 0, zone),
            SmartTriggerManager.computeNextSunsetTrigger(sunsets, afterTodayTrigger, 20),
        )
    }

    @Test
    fun normalizeSsid_stripsQuotesAndUnknownPlaceholders() {
        assertEquals("BT-HomeHub", SmartTriggerManager.normalizeSsid("\"BT-HomeHub\""))
        assertEquals("", SmartTriggerManager.normalizeSsid("<unknown ssid>"))
        assertEquals("", SmartTriggerManager.normalizeSsid("  "))
    }

    @Test
    fun shouldTriggerWelcomeHome_enforcesAwayDurationSsidAndAfterSunsetWindow() {
        val zone = ZoneId.of("Europe/London")
        val todaySunset = ZonedDateTime.of(2026, 12, 8, 16, 0, 0, 0, zone)
        val eveningNow = ZonedDateTime.of(2026, 12, 8, 18, 0, 0, 0, zone)
        val eveningMs = eveningNow.toInstant().toEpochMilli()

        val validConfig = SmartTriggerConfig(
            welcomeHomeEnabled = true,
            homeWifiSsid = "MyHomeWiFi",
            welcomeOnlyAfterSunset = true,
            minAwayMinutes = 15,
            wasOnHomeWifi = false,
            lastAwayAtMillis = eveningMs - 25 * 60_000L,
            lastWelcomeRunMillis = 0L,
        )
        assertTrue(SmartTriggerManager.shouldTriggerWelcomeHome(validConfig, eveningNow, "\"MyHomeWiFi\"", todaySunset))

        // Too brief away (< 15 min)
        val briefAway = validConfig.copy(lastAwayAtMillis = eveningMs - 5 * 60_000L)
        assertFalse(SmartTriggerManager.shouldTriggerWelcomeHome(briefAway, eveningNow, "MyHomeWiFi", todaySunset))

        // Wrong SSID
        assertFalse(SmartTriggerManager.shouldTriggerWelcomeHome(validConfig, eveningNow, "CoffeeShopWiFi", todaySunset))

        // Before sunset (midday)
        val middayNow = ZonedDateTime.of(2026, 12, 8, 12, 0, 0, 0, zone)
        val middayConfig = validConfig.copy(lastAwayAtMillis = middayNow.toInstant().toEpochMilli() - 30 * 60_000L)
        assertFalse(SmartTriggerManager.shouldTriggerWelcomeHome(middayConfig, middayNow, "MyHomeWiFi", todaySunset))

        // Already triggered within cooldown
        val recentRun = validConfig.copy(lastWelcomeRunMillis = eveningMs - 10 * 60_000L)
        assertFalse(SmartTriggerManager.shouldTriggerWelcomeHome(recentRun, eveningNow, "MyHomeWiFi", todaySunset))
    }

    @Test
    fun cinemaMacroConfig_defaultsOpenLeproAppToTrue_andSelectsLeproPackage() {
        assertTrue(CinemaMacroConfig().openLeproApp)

        val exactMatch = listOf(
            "com.example.other" to "Settings",
            "com.lepro.plus" to "Lepro+",
            "com.lepro.custom" to "Lepro",
        )
        assertEquals("com.lepro.custom", MacroRunner.selectLeproPackage(exactMatch))

        val plusFallback = listOf(
            "com.example.other" to "Clock",
            "com.lepro.light" to "Lepro+",
        )
        assertEquals("com.lepro.light", MacroRunner.selectLeproPackage(plusFallback))

        val packageFallback = listOf(
            "com.example.other" to "Clock",
            "com.lepro.lampux" to "Smart Bulbs",
        )
        assertEquals("com.lepro.lampux", MacroRunner.selectLeproPackage(packageFallback))

        assertNull(MacroRunner.selectLeproPackage(listOf("com.netflix.mediaclient" to "Netflix")))

        val candidates = MacroRunner.buildLeproPackageCandidates(
            configuredPackage = "com.custom.lepro",
            resolvedPackage = "com.lepro.plus",
        )
        assertEquals("com.custom.lepro", candidates.first())
        assertEquals("com.lepro.plus", candidates[1])
        assertTrue(candidates.contains("com.lepro.smart"))
    }

    @Test
    fun cinemaPresets_defineHorrorDocsWildlifeColorsAndBigLampFlashTarget() {
        assertEquals("Red", CinemaPreset.HORROR.colorName)
        assertEquals(Triple(0, 1000, 1000), CinemaPreset.HORROR.hsv)
        assertEquals(SpotlightPreset.RED, CinemaPreset.HORROR.spotlightPreset)

        assertEquals("Blue", CinemaPreset.DOCS.colorName)
        assertEquals(Triple(240, 1000, 1000), CinemaPreset.DOCS.hsv)
        assertEquals(SpotlightPreset.BLUE, CinemaPreset.DOCS.spotlightPreset)

        assertEquals("Green", CinemaPreset.WILDLIFE.colorName)
        assertEquals(Triple(120, 1000, 1000), CinemaPreset.WILDLIFE.hsv)
        assertEquals(SpotlightPreset.GREEN, CinemaPreset.WILDLIFE.spotlightPreset)

        CinemaPreset.entries.forEach { preset ->
            assertEquals("big_lamp", preset.flashTarget)
            assertTrue(preset.bigLampFlashEnabled)
            assertFalse(preset.littleLampFlashAutoStart)
        }
        assertFalse(CinemaBangConfig().autoStartWithCinemaMode)
    }

    @Test
    fun cinemaPresetTargets_matchBigLittleAndBrothersAndBrothersScenes() {
        assertEquals(CinemaPresetLightTarget.BIG, MacroRunner.matchesCinemaPresetTarget("Big Lamp"))
        assertEquals(CinemaPresetLightTarget.LITTLE, MacroRunner.matchesCinemaPresetTarget("Little Lamp"))
        assertEquals(CinemaPresetLightTarget.BROTHERS, MacroRunner.matchesCinemaPresetTarget("Brothers"))
        assertNull(MacroRunner.matchesCinemaPresetTarget("Bedside Light"))

        val scenes = listOf(
            TuyaScene(id = "s1", homeId = "h1", name = "Spots to red"),
            TuyaScene(id = "b1", homeId = "h1", name = "Brothers Red"),
            TuyaScene(id = "b2", homeId = "h1", name = "Brothers Blue"),
            TuyaScene(id = "b3", homeId = "h1", name = "Brothers Green"),
        )
        assertEquals("b1", MacroRunner.findBrothersTuyaScene(CinemaPreset.HORROR, scenes)?.id)
        assertEquals("b2", MacroRunner.findBrothersTuyaScene(CinemaPreset.DOCS, scenes)?.id)
        assertEquals("b3", MacroRunner.findBrothersTuyaScene(CinemaPreset.WILDLIFE, scenes)?.id)
    }

    @Test
    fun cinemaPresetAliases_mapJungleToWildlifeAndUnderwaterToDocs_andIdentifyDuplicateSavedScenes() {
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromName("jungle"))
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromName("jungle lighting"))
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromName("Wildlife"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromName("underwater"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromName("underwater lighting"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromName("under water"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromName("Docs"))
        assertEquals(CinemaPreset.HORROR, CinemaPreset.fromName("Horror"))
        assertNull(CinemaPreset.fromName("doctor appointment"))

        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromVoiceSceneAlias("jungle"))
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromVoiceSceneAlias("jungle lighting"))
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromVoiceSceneAlias("turn on jungle lighting"))
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromVoiceSceneAlias("turn jungle lighting on"))
        assertEquals(CinemaPreset.WILDLIFE, CinemaPreset.fromVoiceSceneAlias("wildlife mode"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromVoiceSceneAlias("underwater"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromVoiceSceneAlias("underwater lighting"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromVoiceSceneAlias("activate underwater mode"))
        assertEquals(CinemaPreset.DOCS, CinemaPreset.fromVoiceSceneAlias("docs"))
        assertEquals(CinemaPreset.HORROR, CinemaPreset.fromVoiceSceneAlias("horror"))
        assertEquals(CinemaPreset.HORROR, CinemaPreset.fromVoiceSceneAlias("horror lighting"))
        assertNull(CinemaPreset.fromVoiceSceneAlias("turn off jungle lighting"))
        assertNull(CinemaPreset.fromVoiceSceneAlias("red"))
        assertNull(CinemaPreset.fromVoiceSceneAlias("blue"))
        assertNull(CinemaPreset.fromVoiceSceneAlias("green"))

        assertTrue(CinemaPreset.isDuplicateSavedSceneName("horror"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("Horror"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("jungle"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("Jungle Lighting"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("underwater"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("Underwater"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("Docs"))
        assertTrue(CinemaPreset.isDuplicateSavedSceneName("Wildlife"))
        assertFalse(CinemaPreset.isDuplicateSavedSceneName("Cosy Evening"))
        assertFalse(CinemaPreset.isDuplicateSavedSceneName("Movie Night"))
        assertFalse(CinemaPreset.isDuplicateSavedSceneName("Evening"))
        assertFalse(CinemaPreset.isDuplicateSavedSceneName("Reading"))
    }
}
