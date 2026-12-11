package com.example.aibutlerbrian.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordPrefsTest {

    @Test
    fun defaultSensitivity_isBoostedToHighAndMoreSensitiveThanOriginalBaseline() {
        assertEquals(0.75f, WakeWordPrefs.DEFAULT_SENSITIVITY, 0.0001f)

        val normal = WakeWordTuning.fromSensitivity(WakeWordSensitivityPreset.NORMAL.sensitivity)
        val high = WakeWordTuning.fromSensitivity(WakeWordPrefs.DEFAULT_SENSITIVITY)
        val max = WakeWordTuning.fromSensitivity(WakeWordSensitivityPreset.MAX.sensitivity)

        assertEquals("Normal", normal.levelLabel)
        assertEquals("High", high.levelLabel)
        assertEquals("Max", max.levelLabel)

        // Original baseline at 0.50: threshold 0.25, score 2.50, trailingBlanks 2
        assertEquals(0.25f, normal.keywordsThreshold, 0.001f)
        assertEquals(2.50f, normal.keywordsScore, 0.001f)
        assertEquals(2, normal.numTrailingBlanks)
        assertFalse(normal.includeNearVariants)

        // Higher sensitivity lowers threshold, boosts score, and enables faster trigger + variants
        assertTrue(high.keywordsThreshold < normal.keywordsThreshold)
        assertTrue(high.keywordsScore > normal.keywordsScore)
        assertEquals(1, high.numTrailingBlanks)
        assertTrue(high.includeNearVariants)

        assertTrue(max.keywordsThreshold < high.keywordsThreshold)
        assertTrue(max.keywordsScore > high.keywordsScore)
        assertEquals(1, max.numTrailingBlanks)
        assertTrue(max.includeNearVariants)
    }

    @Test
    fun tuning_clampsOutOfRangeValuesSafely() {
        val tooLow = WakeWordTuning.fromSensitivity(-5.0f)
        assertEquals(WakeWordPrefs.MIN_SENSITIVITY, tooLow.sensitivity, 0.0001f)
        assertEquals(30, tooLow.sensitivityPercent)

        val tooHigh = WakeWordTuning.fromSensitivity(5.0f)
        assertEquals(WakeWordPrefs.MAX_SENSITIVITY, tooHigh.sensitivity, 0.0001f)
        assertEquals(100, tooHigh.sensitivityPercent)
    }

    @Test
    fun buildKeywordsFileContent_usesDotDecimalsAndValidatesVariantsAgainstTokens() {
        val sampleTokensTxt = """
            <blk> 0
            ▁HE 10
            Y 11
            ▁B 12
            RI 13
            AN 14
            R 15
            I 16
            ▁HI 17
            ▁O 18
            K 19
        """.trimIndent()
        val validTokens = WakeWordPrefs.parseValidTokens(sampleTokensTxt)

        val normalContent = WakeWordPrefs.buildKeywordsFileContent(
            primaryTokens = BrianWakeWordService.HEY_BRIAN_TOKENS,
            tuning = WakeWordTuning.fromSensitivity(0.50f),
            validTokens = validTokens,
        )
        val normalLines = normalContent.lines().filter { it.isNotBlank() }
        assertEquals(1, normalLines.size)
        assertTrue(normalLines.first().contains(":2.50 #0.250 @HEY_BRIAN"))

        val highContent = WakeWordPrefs.buildKeywordsFileContent(
            primaryTokens = BrianWakeWordService.HEY_BRIAN_TOKENS,
            tuning = WakeWordTuning.fromSensitivity(0.75f),
            validTokens = validTokens,
        )
        val highLines = highContent.lines().filter { it.isNotBlank() }
        assertTrue(highLines.size > 1)
        assertTrue(highLines.first().startsWith("${BrianWakeWordService.HEY_BRIAN_TOKENS} :3.15 #0.155 @HEY_BRIAN"))
        // Should include valid variants from sampleTokensTxt
        assertTrue(highLines.any { it.contains("@HEY_BRYAN") })
        assertTrue(highLines.any { it.contains("@HI_BRIAN_2") })
        assertTrue(highLines.any { it.contains("@OK_BRIAN") })
        // Should NOT include variants requiring tokens missing from sampleTokensTxt (e.g., RA, IN, AY, ▁A)
        assertFalse(highLines.any { it.contains("@HEY_BRAIN") })
        assertFalse(highLines.any { it.contains("@OKAY_BRIAN") })
        assertFalse(highLines.any { it.contains("@A_BRIAN") })
    }
}
