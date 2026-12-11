package com.example.aibutlerbrian.lighting

import com.example.aibutlerbrian.macros.CinemaMacroConfig
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.macros.MacroType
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
    }
}
