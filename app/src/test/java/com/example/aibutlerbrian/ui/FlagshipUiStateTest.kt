package com.example.aibutlerbrian.ui

import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.ui.theme.AuraAmber
import com.example.aibutlerbrian.ui.theme.AuraDocsBlue
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.AuraWildlifeGreen
import com.example.aibutlerbrian.ui.theme.BrianThemePreset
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
}
