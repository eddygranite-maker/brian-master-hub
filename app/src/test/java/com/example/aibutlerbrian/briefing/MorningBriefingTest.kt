package com.example.aibutlerbrian.briefing

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningBriefingTest {

    @Test
    fun defaultConfig_targetsPetersfieldAt0930() {
        val cfg = MorningBriefingConfig()
        assertTrue(cfg.enabled)
        assertEquals("09:30", cfg.formattedTime)
        assertEquals("Petersfield", cfg.locationName)
        assertEquals(51.0037, cfg.latitude, 0.0001)
        assertEquals(-0.9356, cfg.longitude, 0.0001)
    }

    @Test
    fun computeNextTriggerTime_schedulesTodayBeforeCutoffAndTomorrowAfter() {
        val zone = ZoneId.of("Europe/London")
        val before = ZonedDateTime.of(2026, 12, 8, 8, 15, 0, 0, zone)
        val nextBefore = MorningBriefingScheduler.computeNextTriggerTime(before, 9, 30)
        assertEquals(ZonedDateTime.of(2026, 12, 8, 9, 30, 0, 0, zone), nextBefore)

        val after = ZonedDateTime.of(2026, 12, 8, 9, 30, 0, 0, zone)
        val nextAfter = MorningBriefingScheduler.computeNextTriggerTime(after, 9, 30)
        assertEquals(ZonedDateTime.of(2026, 12, 9, 9, 30, 0, 0, zone), nextAfter)
    }

    @Test
    fun buildCoatAdvice_and_fallbackScript_includeWeatherAndSchedule() {
        val rainyCold = WeatherForecast(
            locationName = "Petersfield",
            currentTempC = 7,
            highTempC = 10,
            lowTempC = 4,
            rainChancePercent = 80,
            condition = "rainy",
        )
        assertTrue(MorningBriefingBuilder.buildCoatAdvice(rainyCold).contains("waterproof", ignoreCase = true))

        val data = BriefingData(
            dateText = "Tuesday 8 December 2026",
            timeText = "9:30 am",
            weather = rainyCold,
            appointments = listOf("Dentist at 2:00 pm"),
            todayTasks = listOf("Order coffee beans", "Water plants"),
            weeklyTasks = listOf("Book MOT"),
            overdueTasks = emptyList(),
        )
        val script = MorningBriefingBuilder.buildFallbackScript(data)
        assertTrue(script.contains("Petersfield"))
        assertTrue(script.contains("Dentist at 2:00 pm"))
        assertTrue(script.contains("Order coffee beans"))
        assertTrue(script.contains("waterproof", ignoreCase = true))

        val prompt = MorningBriefingBuilder.buildGeminiPrompt(data)
        assertTrue(prompt.contains("Petersfield"))
        assertTrue(prompt.contains("25 to 35 seconds"))
    }

    @Test
    fun sanitizeForSpeech_stripsMarkdownFormatting() {
        val cleaned = MorningBriefingBuilder.sanitizeForSpeech("**Good morning Ed!**   Grab a _coat_.")
        assertEquals("Good morning Ed! Grab a coat.", cleaned)
        assertFalse(cleaned.contains("*"))
    }
}
