package com.example.aibutlerbrian.ui

import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.FireTvAdbClient
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassController
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tuya.TuyaStatusItem
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.ui.theme.AuraAmber
import com.example.aibutlerbrian.ui.theme.AuraDocsBlue
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.AuraWildlifeGreen
import com.example.aibutlerbrian.ui.theme.BrianThemePreset
import com.example.aibutlerbrian.voice.BrianVoiceCommand
import com.example.aibutlerbrian.voice.BrianVoiceCommandRouter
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
    fun boardroomDemoStore_simulatesPresetsLightsAndSpotlightsLocally() {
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

        BoardroomDemoStore.applyGoodnight()
        assertNull(BoardroomDemoStore.state.value.activePreset)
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
        assertEquals(SpotlightPreset.WARM_WHITE.key, BoardroomDemoStore.state.value.spotlightShadow.activeColorKey)
    }

    @Test
    fun spotlightsOnAndBrothersPresets_matchExpectedTuyaTapToRunScenes() {
        val scenes = listOf(
            TuyaScene("s_on", "h1", "spots on"),
            TuyaScene("s_off", "h1", "spots off"),
            TuyaScene("s_red", "h1", "spots to red"),
            TuyaScene("s_blue", "h1", "spots to blue"),
            TuyaScene("s_green", "h1", "spots to green"),
            TuyaScene("s_warm", "h1", "spots warm white"),
            TuyaScene("b_on", "h1", "turn on brothers"),
            TuyaScene("b_off", "h1", "turn off brothers"),
            TuyaScene("b_day", "h1", "turn brothers to day"),
            TuyaScene("b_night", "h1", "turn brothers to night"),
            TuyaScene("b_col", "h1", "brothers plus colour"),
        )

        assertEquals("s_on", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.ON, scenes)?.id)
        assertEquals("s_off", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.OFF, scenes)?.id)
        assertEquals("s_red", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.RED, scenes)?.id)
        assertEquals("s_blue", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.BLUE, scenes)?.id)
        assertEquals("s_green", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.GREEN, scenes)?.id)
        assertEquals("s_warm", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.WARM_WHITE, scenes)?.id)

        assertEquals("b_on", LightingSceneStore.findBestTuyaSceneForBrothersPreset(BrothersPreset.ON, scenes)?.id)
        assertEquals("b_off", LightingSceneStore.findBestTuyaSceneForBrothersPreset(BrothersPreset.OFF, scenes)?.id)
        assertEquals("b_day", LightingSceneStore.findBestTuyaSceneForBrothersPreset(BrothersPreset.DAY, scenes)?.id)
        assertEquals("b_night", LightingSceneStore.findBestTuyaSceneForBrothersPreset(BrothersPreset.NIGHT, scenes)?.id)
        assertEquals("b_col", LightingSceneStore.findBestTuyaSceneForBrothersPreset(BrothersPreset.COLOUR_PLUS, scenes)?.id)

        BoardroomDemoStore.setSpotlightPreset(SpotlightPreset.ON)
        assertTrue(BoardroomDemoStore.state.value.spotlightShadow.isOn)
        BoardroomDemoStore.setBrothersPreset(BrothersPreset.COLOUR_PLUS)
        assertEquals(BrothersPreset.COLOUR_PLUS.key, BoardroomDemoStore.state.value.brothersShadow.activeKey)
    }

    @Test
    fun fireTvAdbClient_mapsFireOsPackagesKeycodesAndLaunchCommands() {
        assertEquals("192.168.0.168", DEFAULT_BEDROOM_FIRE_TV_IP)
        assertEquals(5555, DEFAULT_BEDROOM_FIRE_TV_PORT)

        assertEquals(listOf("com.netflix.ninja"), FireTvAdbClient.resolveFireOsPackages("Netflix")?.second)
        assertEquals(
            listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv"),
            FireTvAdbClient.resolveFireOsPackages("YouTube")?.second,
        )
        assertEquals(
            "com.amazon.firebat",
            FireTvAdbClient.resolveFireOsPackages("Prime Video")?.second?.first(),
        )
        assertEquals(listOf("com.disney.disneyplus"), FireTvAdbClient.resolveFireOsPackages("Disney+")?.second)

        assertEquals(
            "monkey -p com.netflix.ninja -c android.intent.category.LEANBACK_LAUNCHER 1",
            FireTvAdbClient.buildMonkeyLaunchCommand("com.netflix.ninja"),
        )
        assertEquals(
            "am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER com.netflix.ninja",
            FireTvAdbClient.buildAmStartFallbackCommand("com.netflix.ninja"),
        )
        assertTrue(FireTvAdbClient.isMonkeyLaunchFailure("** No activities found to run, monkey aborted."))
        assertFalse(FireTvAdbClient.isMonkeyLaunchFailure("Events injected: 1"))

        assertEquals(224, FireTvAdbClient.KEYCODE_WAKEUP)
        assertEquals(223, FireTvAdbClient.KEYCODE_SLEEP)
        assertEquals(19, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.DPadUp))
        assertEquals(23, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.DPadCenter))
        assertEquals(4, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.Back))
        assertEquals(3, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.Home))
        assertEquals(85, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.MediaPlayPause))
        assertEquals(24, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.VolumeUp))
        assertEquals(25, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.VolumeDown))
        assertEquals(164, FireTvAdbClient.mapAndroidTvKeyToKeyCode(AndroidTvKey.Mute))
    }

    @Test
    fun voiceRouter_routesBedroomTvAndFirestickPhrasesAutomaticallyWithoutAffectingBedroomLights() {
        assertEquals(TvRoom.BEDROOM, BrianVoiceCommandRouter.detectExplicitTvRoom("turn on bedroom tv"))
        assertEquals(TvRoom.BEDROOM, BrianVoiceCommandRouter.detectExplicitTvRoom("open netflix on bedroom firestick"))
        assertEquals(TvRoom.BEDROOM, BrianVoiceCommandRouter.detectExplicitTvRoom("pause bedroom fire stick"))
        assertNull(BrianVoiceCommandRouter.detectExplicitTvRoom("turn on bedroom light"))

        assertEquals(
            BrianVoiceCommand.TvPower(turnOn = true),
            BrianVoiceCommandRouter.matchCommand("turn on bedroom tv"),
        )
        assertEquals(
            BrianVoiceCommand.TvPower(turnOn = false),
            BrianVoiceCommandRouter.matchCommand("turn off bedroom firestick"),
        )
        val netflixCmd = BrianVoiceCommandRouter.matchCommand("open netflix on bedroom firestick")
        assertTrue(netflixCmd is BrianVoiceCommand.TvAppLaunch && netflixCmd.appLabel == "Netflix")

        val ytCmd = BrianVoiceCommandRouter.matchCommand("launch youtube on bedroom tv")
        assertTrue(ytCmd is BrianVoiceCommand.TvAppLaunch && ytCmd.appLabel == "YouTube")

        assertEquals(
            BrianVoiceCommand.Pause,
            BrianVoiceCommandRouter.matchCommand("pause bedroom tv"),
        )
        assertEquals(
            BrianVoiceCommand.TvVolume(up = false, steps = 3),
            BrianVoiceCommandRouter.matchCommand("volume down 3 on bedroom firestick"),
        )
        assertEquals(
            BrianVoiceCommand.TvMute,
            BrianVoiceCommandRouter.matchCommand("mute bedroom tv"),
        )
        assertEquals(
            BrianVoiceCommand.TvNav(AndroidTvKey.Home, "Home"),
            BrianVoiceCommandRouter.matchCommand("bedroom firestick home"),
        )
        val bedroomLightCmd = BrianVoiceCommandRouter.matchCommand("turn on bedroom light")
        assertTrue(bedroomLightCmd is BrianVoiceCommand.LightDevice && bedroomLightCmd.turnOn)
    }

    @Test
    fun dynamicSpotlightColors_extractsCapitalisesDeduplicatesAndAutoMatchesSwatches() {
        val synced = listOf(
            TuyaScene("id_on", "h1", "spots on"),
            TuyaScene("id_off", "h1", "SPOTS OFF"),
            TuyaScene("id_red_1", "h1", "spots red"),
            TuyaScene("id_red_dup", "h1", "Spots Red"),
            TuyaScene("id_purple", "h1", "spots purple"),
            TuyaScene("id_orange", "h1", "spots orange"),
            TuyaScene("id_pink", "h1", "spots pink"),
            TuyaScene("id_warm", "h1", "spots warm white"),
            TuyaScene("id_fade", "h1", "spots fade"),
            TuyaScene("id_blue", "h1", "spots to blue"),
            TuyaScene("id_custom", "h1", "spots sunset glow"),
            TuyaScene("id_other", "h1", "tv guide"),
            TuyaScene("id_brothers", "h1", "brothers on"),
        )

        val options = LightingSceneStore.extractDynamicSpotlightColors(synced)
        assertEquals(
            listOf("Red", "Purple", "Orange", "Pink", "Warm White", "Fade", "Blue", "Sunset Glow"),
            options.map { it.label },
        )
        // First duplicate kept
        assertEquals("id_red_1", options.first { it.label == "Red" }.tuyaSceneId)
        assertEquals(0xFFA855F7L, options.first { it.label == "Purple" }.swatchHex)
        assertEquals(0xFFFF8A2BL, options.first { it.label == "Orange" }.swatchHex)
        assertEquals(0xFFEC4899L, options.first { it.label == "Pink" }.swatchHex)
        assertEquals(0xFFFFD27DL, options.first { it.label == "Warm White" }.swatchHex)
        assertTrue(options.first { it.label == "Fade" }.isRainbowEffect)
        assertEquals("id_fade", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.FADE, synced)?.id)
        assertEquals(0xFF94A3B8L, options.first { it.label == "Sunset Glow" }.swatchHex)

        val fadeOpt = options.first { it.label == "Fade" }
        BoardroomDemoStore.setDynamicSpotlightColor(fadeOpt)
        assertEquals("Fade", BoardroomDemoStore.state.value.spotlightShadow.activeColorLabel)
        assertEquals("spots fade", BoardroomDemoStore.state.value.spotlightShadow.tuyaSceneName)

        val purpleOpt = options.first { it.label == "Purple" }
        BoardroomDemoStore.setDynamicSpotlightColor(purpleOpt)
        assertEquals("Purple", BoardroomDemoStore.state.value.spotlightShadow.activeColorLabel)
        assertEquals(0xFFA855F7L, LightingSceneStore.swatchHexForShadowState(BoardroomDemoStore.state.value.spotlightShadow))
    }

    @Test
    fun voiceRouter_matchesSpotsOnOffDynamicColorsAndBrothersCommands() {
        assertEquals(BrianVoiceCommand.LightDevice("spots", true), BrianVoiceCommandRouter.matchCommand("spots on"))
        assertEquals(BrianVoiceCommand.LightDevice("spots", false), BrianVoiceCommandRouter.matchCommand("spots off"))
        assertTrue(BrianVoiceCommandRouter.isSpotlightTargetName("spots"))

        assertEquals(BrianVoiceCommand.LightDevice("brothers", true), BrianVoiceCommandRouter.matchCommand("brothers on"))
        assertEquals(BrianVoiceCommand.LightDevice("brothers", false), BrianVoiceCommandRouter.matchCommand("brothers off"))
        assertEquals(BrianVoiceCommand.LightDevice("brothers", true), BrianVoiceCommandRouter.matchCommand("turn on brothers"))
        assertEquals(BrianVoiceCommand.LightDevice("brothers", false), BrianVoiceCommandRouter.matchCommand("turn off brothers"))
        assertTrue(BrianVoiceCommandRouter.isBrothersTargetName("brothers"))

        assertEquals(
            BrianVoiceCommand.SpotlightScene("purple"),
            BrianVoiceCommandRouter.matchCommand("spots purple"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("orange"),
            BrianVoiceCommandRouter.matchCommand("spots orange"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("pink"),
            BrianVoiceCommandRouter.matchCommand("Hey Brian, spots pink please"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("warm white"),
            BrianVoiceCommandRouter.matchCommand("set spots to warm white"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("fade"),
            BrianVoiceCommandRouter.matchCommand("spots fade"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("fade"),
            BrianVoiceCommandRouter.matchCommand("fade the spots"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("fade"),
            BrianVoiceCommandRouter.matchCommand("Hey Brian, fade the spots please"),
        )
        assertEquals(
            BrianVoiceCommand.SpotlightScene("fade"),
            BrianVoiceCommandRouter.matchCommand("fade spots"),
        )

        assertEquals(
            BrianVoiceCommand.BrothersScene(BrothersPreset.DAY),
            BrianVoiceCommandRouter.matchCommand("turn brothers to day"),
        )
        assertEquals(
            BrianVoiceCommand.BrothersScene(BrothersPreset.NIGHT),
            BrianVoiceCommandRouter.matchCommand("brothers night"),
        )
        assertEquals(
            BrianVoiceCommand.BrothersScene(BrothersPreset.COLOUR_PLUS),
            BrianVoiceCommandRouter.matchCommand("brothers plus colour"),
        )
    }
}
