package com.example.aibutlerbrian.voice

import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveToolsTest {

    @Test
    fun parseSpotlightPreset_acceptsCommonVoiceVariants() {
        assertEquals(SpotlightPreset.RED, GeminiLiveTools.parseSpotlightPreset("red"))
        assertEquals(SpotlightPreset.BLUE, GeminiLiveTools.parseSpotlightPreset("Blue"))
        assertEquals(SpotlightPreset.GREEN, GeminiLiveTools.parseSpotlightPreset("GREEN"))
        assertEquals(SpotlightPreset.WARM_WHITE, GeminiLiveTools.parseSpotlightPreset("warm white"))
        assertEquals(SpotlightPreset.WARM_WHITE, GeminiLiveTools.parseSpotlightPreset("warm-white"))
        assertEquals(SpotlightPreset.WARM_WHITE, GeminiLiveTools.parseSpotlightPreset("warm_white"))
        assertEquals(SpotlightPreset.WARM_WHITE, GeminiLiveTools.parseSpotlightPreset("white"))
        assertEquals(SpotlightPreset.OFF, GeminiLiveTools.parseSpotlightPreset("off"))
        assertNull(GeminiLiveTools.parseSpotlightPreset("ultraviolet"))
    }

    @Test
    fun isAutoSyncPreset_detectsSyncAliases() {
        assertTrue(GeminiLiveTools.isAutoSyncPreset("auto_sync"))
        assertTrue(GeminiLiveTools.isAutoSyncPreset("auto sync"))
        assertTrue(GeminiLiveTools.isAutoSyncPreset("sync"))
        assertFalse(GeminiLiveTools.isAutoSyncPreset("blue"))
    }

    @Test
    fun isSpotlightTarget_and_isAllLightsTarget_classifyCleanly() {
        assertTrue(GeminiLiveTools.isSpotlightTarget("spotlights"))
        assertTrue(GeminiLiveTools.isSpotlightTarget("spots"))
        assertTrue(GeminiLiveTools.isSpotlightTarget("IR Spotlights"))
        assertFalse(GeminiLiveTools.isSpotlightTarget("big lamp"))

        assertTrue(GeminiLiveTools.isAllLightsTarget("all"))
        assertTrue(GeminiLiveTools.isAllLightsTarget("all lights"))
        assertTrue(GeminiLiveTools.isAllLightsTarget("lights"))
        assertFalse(GeminiLiveTools.isAllLightsTarget("bedside light"))
    }

    @Test
    fun findMatchingSavedScene_prefersExactThenPartialCaseInsensitive() {
        val scenes = listOf(
            SavedLightingScene(id = "1", name = "Evening Chill", bulbs = emptyList(), spotlightState = null),
            SavedLightingScene(id = "2", name = "Movie Night", bulbs = emptyList(), spotlightState = null),
            SavedLightingScene(id = "3", name = "Evening", bulbs = emptyList(), spotlightState = null),
        )

        assertEquals("3", GeminiLiveTools.findMatchingSavedScene("evening", scenes)?.id)
        assertEquals("1", GeminiLiveTools.findMatchingSavedScene("chill", scenes)?.id)
        assertEquals("2", GeminiLiveTools.findMatchingSavedScene("movie night", scenes)?.id)
        assertNull(GeminiLiveTools.findMatchingSavedScene("disco", scenes))
    }

    @Test
    fun statusLabelForTool_returnsUserFriendlyLabels() {
        assertEquals("Controlling lights…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_TOGGLE_LIGHTS))
        assertEquals("Saving Tuya Scene ID…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_SAVE_TUYA_SCENE_ID))
        assertEquals("Capturing Lighting Snapshot…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_TRIGGER_LIGHTING_SNAPSHOT))
        assertEquals("Activating lighting scene…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_ACTIVATE_LIGHTING_SCENE))
    }
}
