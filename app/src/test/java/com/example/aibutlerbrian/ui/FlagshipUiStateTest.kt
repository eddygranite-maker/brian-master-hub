package com.example.aibutlerbrian.ui

import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassController
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaStatusItem
import com.example.aibutlerbrian.ui.theme.AuraAmber
import com.example.aibutlerbrian.ui.theme.AuraDocsBlue
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.AuraWildlifeGreen
import com.example.aibutlerbrian.ui.theme.BrianThemePreset
import com.example.aibutlerbrian.voice.LiveVoicePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FlagshipUiStateTest {

    @Before
    fun setUp() {
        BoardroomDemoStore.resetForTest()
    }

    @Test
    fun ambientAuraColor_mapsEachPresetAndDefaultLounge() {
        assertEquals(AuraHorrorRed, auraColorForPreset(CinemaPreset.HORROR))
        assertEquals(AuraDocsBlue, auraColorForPreset(CinemaPreset.DOCS))
        assertEquals(AuraWildlifeGreen, auraColorForPreset(CinemaPreset.WILDLIFE))
        assertEquals(AuraAmber, auraColorForPreset(null))
        assertEquals(BrianThemePreset.OBSIDIAN_AURA, BrianThemePreset.fromKey(null))
    }

    @Test
    fun mainNavigation_hasFourCleanTabs() {
        assertEquals(
            listOf("Home", "Cinema", "Lights", "System"),
            MainTab.entries.map { it.label },
        )
    }

    @Test
    fun boardroomDemoStore_simulatesPresetsLightsSpotlightsAndCinemaBangLocally() {
        val horrorSummary = BoardroomDemoStore.applyGenrePreset(CinemaPreset.HORROR)
        assertTrue(horrorSummary.contains("Horror"))
        assertEquals(CinemaPreset.HORROR, BoardroomDemoStore.state.value.activePreset)
        assertEquals(SpotlightPreset.RED.key, BoardroomDemoStore.state.value.spotlightShadow.activeColorKey)

        BoardroomDemoStore.applyGenrePreset(CinemaPreset.DOCS)
        assertEquals(CinemaPreset.DOCS, BoardroomDemoStore.state.value.activePreset)
        assertEquals(SpotlightPreset.BLUE.key, BoardroomDemoStore.state.value.spotlightShadow.activeColorKey)

        BoardroomDemoStore.applyGenrePreset(CinemaPreset.WILDLIFE)
        assertEquals(CinemaPreset.WILDLIFE, BoardroomDemoStore.state.value.activePreset)
        assertEquals(SpotlightPreset.GREEN.key, BoardroomDemoStore.state.value.spotlightShadow.activeColorKey)

        BoardroomDemoStore.setBulbBrightness("demo_big_lamp", 42)
        val bigLamp = BoardroomDemoStore.state.value.bulbs.first { it.id == "demo_big_lamp" }
        assertTrue(bigLamp.isOn)
        assertEquals(42, bigLamp.brightnessPercent)

        BoardroomDemoStore.toggleCinemaBang()
        assertTrue(BoardroomDemoStore.state.value.cinemaBangActive)
        assertTrue(BoardroomDemoStore.state.value.cinemaBangFlashCount >= 1)

        BoardroomDemoStore.applyGoodnight()
        assertNull(BoardroomDemoStore.state.value.activePreset)
        assertFalse(BoardroomDemoStore.state.value.cinemaBangActive)
        assertEquals(0, BoardroomDemoStore.state.value.onBulbCount)
    }

    @Test
    fun perBulbColorSwatches_andTuyaColourAndMusicCapabilities_workCleanly() {
        assertEquals(
            listOf("Warm White", "Red", "Orange", "Green", "Cyan", "Blue", "Purple", "Pink"),
            PER_BULB_COLOR_SWATCHES.map { it.label },
        )

        val rgbMusicBulb = TuyaDevice(
            id = "big_1",
            name = "Big Lamp",
            category = "dj",
            productName = "RGBCW Bulb",
            online = true,
            status = listOf(
                TuyaStatusItem("switch_led", true),
                TuyaStatusItem("work_mode", "white"),
                TuyaStatusItem("bright_value_v2", 505),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean", "{}"),
                TuyaDeviceFunction("work_mode", "Enum", """{"range":["white","colour","scene","music"]}"""),
                TuyaDeviceFunction("colour_data_v2", "Json", "{}"),
                TuyaDeviceFunction("scene_data_v2", "Json", "{}"),
                TuyaDeviceFunction("bright_value_v2", "Integer", """{"min":10,"max":1000}"""),
            ),
        )
        assertTrue(rgbMusicBulb.supportsMusicMode)
        assertTrue(rgbMusicBulb.supportsSceneMode)
        assertEquals("scene_data_v2", rgbMusicBulb.sceneCode)

        val colored = rgbMusicBulb.withUpdatedColourHsv(hue = 280, saturation = 1000, brightnessPercent = 60)
        assertEquals("colour", colored.workMode)
        assertEquals(280, colored.colourHsv?.h)
        assertEquals(1000, colored.colourHsv?.s)
        assertEquals(60, colored.effectiveBrightnessPercent)
    }

    @Test
    fun credentialFallbacks_resolveStoredThenBuildConfigDefaults() {
        assertEquals("stored_id", TuyaPrefs.resolveWithFallback("  stored_id  ", "default_id"))
        assertEquals("default_id", TuyaPrefs.resolveWithFallback("", "  default_id  "))
        assertEquals("default_id", TuyaPrefs.resolveWithFallback("   ", "default_id"))
        assertEquals("default_id", TuyaPrefs.resolveWithFallback(null, "default_id"))

        assertEquals("com.lepro.custom", LeproPrefs.resolveWithFallback("com.lepro.custom", "com.lepro.smart"))
        assertEquals("com.lepro.smart", LeproPrefs.resolveWithFallback("  ", "com.lepro.smart"))

        assertEquals("override_key", LiveVoicePrefs.resolveApiKey("override_key", "live_key", "legacy_key"))
        assertEquals("live_key", LiveVoicePrefs.resolveApiKey("   ", "live_key", "legacy_key"))
        assertEquals("legacy_key", LiveVoicePrefs.resolveApiKey(null, "  ", "legacy_key"))
        assertEquals("", LiveVoicePrefs.resolveApiKey(null, "", ""))
    }

    @Test
    fun drumAndBassController_definesYoutubeQueryFallbackAndDemoRaveFlow() {
        assertEquals("com.google.android.youtube", DrumAndBassController.YOUTUBE_PACKAGE)
        assertEquals("drum and bass mix 175 bpm", DrumAndBassController.DNB_SEARCH_QUERY)
        assertEquals(
            "https://www.youtube.com/results?search_query=drum+and+bass+mix",
            DrumAndBassController.DNB_FALLBACK_URL,
        )
        assertTrue(DrumAndBassController.RAVE_FRAMES.size >= 4)

        BoardroomDemoStore.setBulbColor("demo_big_lamp", 280, 1000, "Purple", 0xFFA855F7L)
        val colored = BoardroomDemoStore.state.value.bulbs.first { it.id == "demo_big_lamp" }
        assertTrue(colored.isColourMode)
        assertEquals(280, colored.hue)

        BoardroomDemoStore.setBulbBrightness("demo_big_lamp", 55)
        val dimmed = BoardroomDemoStore.state.value.bulbs.first { it.id == "demo_big_lamp" }
        assertTrue(dimmed.isColourMode)
        assertEquals(55, dimmed.brightnessPercent)

        BoardroomDemoStore.setBulbWarmWhite("demo_big_lamp")
        val warm = BoardroomDemoStore.state.value.bulbs.first { it.id == "demo_big_lamp" }
        assertFalse(warm.isColourMode)

        BoardroomDemoStore.returnToNormalLounge()
        assertFalse(BoardroomDemoStore.state.value.cinemaBangActive)
        assertEquals(SpotlightPreset.WARM_WHITE.key, BoardroomDemoStore.state.value.spotlightShadow.activeColorKey)
    }
}
