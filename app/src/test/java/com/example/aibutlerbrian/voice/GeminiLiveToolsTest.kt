package com.example.aibutlerbrian.voice

import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.RemoteKeyCode
import com.example.aibutlerbrian.androidtv.RemoteMessage
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.ui.TvRemoteManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveToolsTest {

    @Test
    fun parseBulbColor_handlesNamedColorsWhiteTempsAndHexCodes() {
        val blue = GeminiLiveTools.parseBulbColor("blue") as ParsedBulbColor.Hsv
        assertEquals(240, blue.hue)
        assertEquals(1000, blue.saturation)

        val purple = GeminiLiveTools.parseBulbColor("Purple") as ParsedBulbColor.Hsv
        assertEquals(280, purple.hue)

        val warm = GeminiLiveTools.parseBulbColor("warm white") as ParsedBulbColor.WhiteTemp
        assertEquals(15, warm.tempPercent)

        val daylight = GeminiLiveTools.parseBulbColor("daylight") as ParsedBulbColor.WhiteTemp
        assertEquals(95, daylight.tempPercent)

        val hexRed = GeminiLiveTools.parseBulbColor("#FF0000") as ParsedBulbColor.Hsv
        assertEquals("#FF0000", hexRed.displayLabel)
        assertEquals(0, hexRed.hue)
        assertEquals(1000, hexRed.saturation)
        assertEquals(100, hexRed.impliedBrightnessPercent)

        val hexShortGreen = GeminiLiveTools.parseBulbColor("#0F0") as ParsedBulbColor.Hsv
        assertEquals("#00FF00", hexShortGreen.displayLabel)
        assertEquals(120, hexShortGreen.hue)

        val hexBareCyan = GeminiLiveTools.parseBulbColor("008080") as ParsedBulbColor.Hsv
        assertEquals(180, hexBareCyan.hue)
        assertEquals(1000, hexBareCyan.saturation)
        assertEquals(50, hexBareCyan.impliedBrightnessPercent)

        assertEquals(ParsedBulbColor.KeepCurrentColor, GeminiLiveTools.parseBulbColor("keep"))
        assertNull(GeminiLiveTools.parseBulbColor("ultraviolet"))
    }

    @Test
    fun findBestTuyaSceneForColor_matchesExtendedSpotlightScenesCleanly() {
        val scenes = listOf(
            TuyaScene(id = "s1", homeId = "h1", name = "Spots to red"),
            TuyaScene(id = "s2", homeId = "h1", name = "Spots to purple"),
            TuyaScene(id = "s3", homeId = "h1", name = "Spots fade"),
            TuyaScene(id = "s4", homeId = "h1", name = "Spots on"),
            TuyaScene(id = "s5", homeId = "h1", name = "Spots off"),
            TuyaScene(id = "s6", homeId = "h1", name = "Spots orange"),
            TuyaScene(id = "s7", homeId = "h1", name = "Spots pink"),
            TuyaScene(id = "s8", homeId = "h1", name = "Kitchen neon"),
        )

        assertEquals("s1", LightingSceneStore.findBestTuyaSceneForColor("red", scenes)?.id)
        assertEquals("s2", LightingSceneStore.findBestTuyaSceneForColor("purple", scenes)?.id)
        assertEquals("s2", LightingSceneStore.findBestTuyaSceneForColor("violet", scenes)?.id)
        assertEquals("s3", LightingSceneStore.findBestTuyaSceneForColor("fade", scenes)?.id)
        assertEquals("s4", LightingSceneStore.findBestTuyaSceneForColor("on", scenes)?.id)
        assertEquals("s5", LightingSceneStore.findBestTuyaSceneForColor("off", scenes)?.id)
        assertEquals("s6", LightingSceneStore.findBestTuyaSceneForColor("orange", scenes)?.id)
        assertEquals("s7", LightingSceneStore.findBestTuyaSceneForColor("pink", scenes)?.id)
        assertNull(LightingSceneStore.findBestTuyaSceneForColor("chartreuse", scenes))
    }

    @Test
    fun findBestTvGuideTuyaScene_autoMatchesTvGuideCaseInsensitively() {
        val scenes = listOf(
            TuyaScene(id = "sp1", homeId = "h1", name = "Spots guide"),
            TuyaScene(id = "g1", homeId = "h1", name = "EPG"),
            TuyaScene(id = "g2", homeId = "h1", name = "TV Guide"),
            TuyaScene(id = "g3", homeId = "h1", name = "Live TV"),
        )
        assertEquals("g2", TvRemoteManager.findBestTvGuideTuyaScene(scenes)?.id)

        val lowerOnly = listOf(
            TuyaScene(id = "s1", homeId = "h1", name = "Spots red"),
            TuyaScene(id = "g_lower", homeId = "h1", name = "tv guide"),
        )
        assertEquals("g_lower", TvRemoteManager.findBestTvGuideTuyaScene(lowerOnly)?.id)

        val fallbackOnly = listOf(
            TuyaScene(id = "s1", homeId = "h1", name = "Spots blue"),
            TuyaScene(id = "epg1", homeId = "h1", name = "Living Room EPG"),
        )
        assertEquals("epg1", TvRemoteManager.findBestTvGuideTuyaScene(fallbackOnly)?.id)

        val noMatch = listOf(
            TuyaScene(id = "s1", homeId = "h1", name = "Spots red"),
            TuyaScene(id = "s2", homeId = "h1", name = "Goodnight"),
        )
        assertNull(TvRemoteManager.findBestTvGuideTuyaScene(noMatch))
    }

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
    fun findMatchingSavedScene_prefersExactThenClosestPartialAndTokenOverlap() {
        val scenes = listOf(
            SavedLightingScene(id = "1", name = "Evening Chill", bulbs = emptyList(), spotlightState = null),
            SavedLightingScene(id = "2", name = "Movie Night", bulbs = emptyList(), spotlightState = null),
            SavedLightingScene(id = "3", name = "Evening", bulbs = emptyList(), spotlightState = null),
            SavedLightingScene(id = "4", name = "Cosy Reading Lamp", bulbs = emptyList(), spotlightState = null),
        )

        assertEquals("3", GeminiLiveTools.findMatchingSavedScene("evening", scenes)?.id)
        assertEquals("1", GeminiLiveTools.findMatchingSavedScene("chill", scenes)?.id)
        assertEquals("2", GeminiLiveTools.findMatchingSavedScene("movie night", scenes)?.id)
        assertEquals("4", GeminiLiveTools.findMatchingSavedScene("cosy reading", scenes)?.id)
        assertNull(GeminiLiveTools.findMatchingSavedScene("disco", scenes))
    }

    @Test
    fun buildSystemPrompt_includesDynamicLightsSpotlightsAndScenes() {
        val ctx = GeminiLiveSessionContext(
            lightNames = listOf("Big Lamp", "Little Lamp", "bedroom", "all"),
            spotlightColors = listOf("red", "purple", "Spots fade"),
            savedSceneNames = listOf("Cosy Evening", "Goodnight"),
        )
        val prompt = GeminiLiveTools.buildSystemPrompt(ctx)
        assertTrue(prompt.contains("Big Lamp"))
        assertTrue(prompt.contains("Little Lamp"))
        assertTrue(prompt.contains("Spots fade"))
        assertTrue(prompt.contains("Cosy Evening"))
        assertTrue(prompt.contains("set_bulb_color"))
        assertTrue(prompt.contains("set_spotlight_color"))
        assertTrue(prompt.contains("activate_lighting_scene"))
        assertTrue(prompt.contains("tv_launch_app"))
        assertTrue(prompt.contains("tv_control"))
        assertTrue(prompt.contains("add_shopping_item"))
        assertTrue(prompt.contains("add_schedule_item"))
        assertTrue(prompt.contains("run_macro"))
        assertTrue(prompt.contains("BBC iPlayer"))
        assertTrue(prompt.contains("Paramount+"))
        assertTrue(prompt.contains("Blaze"))
        assertTrue(prompt.contains("jungle"))
        assertTrue(prompt.contains("underwater"))
        assertTrue(prompt.contains("Wildlife"))
        assertTrue(prompt.contains("Docs"))
    }

    @Test
    fun findMatchingTvApp_resolvesStreamingHubAppsAndAliases() {
        assertEquals("Netflix", GeminiLiveTools.findMatchingTvApp("netflix")?.label)
        assertEquals("BBC iPlayer", GeminiLiveTools.findMatchingTvApp("iplayer")?.label)
        assertEquals("ITVX", GeminiLiveTools.findMatchingTvApp("ITV Hub")?.label)
        assertEquals("Blaze", GeminiLiveTools.findMatchingTvApp("blaze")?.label)
        assertEquals("Paramount+", GeminiLiveTools.findMatchingTvApp("Paramount Plus")?.label)
        assertEquals("discovery+", GeminiLiveTools.findMatchingTvApp("discovery+")?.label)
        assertEquals("YouTube", GeminiLiveTools.findMatchingTvApp("YouTube")?.label)
        assertEquals("5", GeminiLiveTools.findMatchingTvApp("Channel 5")?.label)
        assertEquals("Freeview", GeminiLiveTools.findMatchingTvApp("freeview")?.label)
        assertTrue(GeminiLiveTools.findMatchingTvApp("freeview")?.phoneOnly == true)
        assertNull(GeminiLiveTools.findMatchingTvApp("nonexistent_app_xyz"))
    }

    @Test
    fun parseTvControlAction_normalizesAllSupportedActions() {
        assertEquals("power", GeminiLiveTools.parseTvControlAction("power"))
        assertEquals("volume_up", GeminiLiveTools.parseTvControlAction("volume_up"))
        assertEquals("volume_down", GeminiLiveTools.parseTvControlAction("volume down"))
        assertEquals("mute", GeminiLiveTools.parseTvControlAction("mute"))
        assertEquals("play_pause", GeminiLiveTools.parseTvControlAction("play_pause"))
        assertEquals("play_pause", GeminiLiveTools.parseTvControlAction("pause"))
        assertEquals("home", GeminiLiveTools.parseTvControlAction("home"))
        assertEquals("back", GeminiLiveTools.parseTvControlAction("back"))
        assertEquals("up", GeminiLiveTools.parseTvControlAction("up"))
        assertEquals("down", GeminiLiveTools.parseTvControlAction("down"))
        assertEquals("left", GeminiLiveTools.parseTvControlAction("left"))
        assertEquals("right", GeminiLiveTools.parseTvControlAction("right"))
        assertEquals("select", GeminiLiveTools.parseTvControlAction("select"))
        assertEquals("select", GeminiLiveTools.parseTvControlAction("ok"))
        assertEquals("guide", GeminiLiveTools.parseTvControlAction("guide"))
        assertEquals("guide", GeminiLiveTools.parseTvControlAction("epg"))
        assertEquals("guide", GeminiLiveTools.parseTvControlAction("tv guide"))
        assertEquals("live_tv", GeminiLiveTools.parseTvControlAction("live_tv"))
        assertEquals("live_tv", GeminiLiveTools.parseTvControlAction("live tv"))
        assertTrue("guide" in GeminiLiveTools.TV_CONTROL_ACTIONS)
        assertTrue("live_tv" in GeminiLiveTools.TV_CONTROL_ACTIONS)
        assertEquals(170, RemoteKeyCode.TV.wire)
        assertEquals(172, RemoteKeyCode.GUIDE.wire)
        assertEquals(RemoteKeyCode.TV, AndroidTvKey.Tv.wire)
        assertEquals(RemoteKeyCode.GUIDE, AndroidTvKey.Guide.wire)
        assertEquals(1_200L, RemoteMessage.KeyInject.TV_GUIDE_STEP_DELAY_MS)
        assertEquals(
            listOf(RemoteKeyCode.TV, RemoteKeyCode.GUIDE),
            RemoteMessage.KeyInject.openTvGuideSequence().map { it.keyCode },
        )
        assertEquals("app://com.tcl.tv/epg", RemoteMessage.AppLinkLaunchRequest.TCL_EPG_DEEP_LINK)
        assertNull(GeminiLiveTools.parseTvControlAction("teleport"))
    }

    @Test
    fun statusLabelForTool_returnsUserFriendlyLabels() {
        assertEquals("Setting bulb colour…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_SET_BULB_COLOR))
        assertEquals("Setting spotlight colour…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_SET_SPOTLIGHT_COLOR))
        assertEquals("Launching TV app…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_TV_LAUNCH_APP))
        assertEquals("Controlling TV…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_TV_CONTROL))
        assertEquals("Controlling lights…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_TOGGLE_LIGHTS))
        assertEquals("Saving Tuya Scene ID…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_SAVE_TUYA_SCENE_ID))
        assertEquals("Capturing Lighting Snapshot…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_TRIGGER_LIGHTING_SNAPSHOT))
        assertEquals("Activating lighting scene…", GeminiLiveTools.statusLabelForTool(GeminiLiveTools.TOOL_ACTIVATE_LIGHTING_SCENE))
    }
}
