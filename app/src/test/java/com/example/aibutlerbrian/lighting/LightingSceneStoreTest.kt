package com.example.aibutlerbrian.lighting

import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tuya.TuyaStatusItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightingSceneStoreTest {

    @Test
    fun capturesTuyaBulbFilteredByCapabilitiesAndOnlineStatus() {
        val dimmerOnlyBulb = TuyaDevice(
            id = "tuya_dim",
            name = "Little Lamp",
            category = "dj",
            productName = "Warm Dimmer Bulb",
            online = true,
            status = listOf(
                TuyaStatusItem("switch_led", true),
                TuyaStatusItem("bright_value_v2", 505),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer"),
            ),
        )

        val dimSnap = LightingSceneStore.captureTuyaBulbSnapshot(dimmerOnlyBulb)
        assertEquals(BulbProvider.TUYA, dimSnap.provider)
        assertTrue(dimSnap.onlineAtCapture)
        assertTrue(dimSnap.isOn)
        assertEquals(51, dimSnap.brightnessPercent)
        assertNull(dimSnap.colourTempPercent)
        assertNull(dimSnap.hue)
        assertNull(dimSnap.saturation)
        assertNull(dimSnap.workMode)

        val offlineCctBulb = TuyaDevice(
            id = "tuya_cct",
            name = "Bedroom Lamp",
            category = "dj",
            productName = "CCT Bulb",
            online = false,
            status = listOf(
                TuyaStatusItem("switch_led", false),
                TuyaStatusItem("bright_value_v2", 1000),
                TuyaStatusItem("temp_value_v2", 750),
                TuyaStatusItem("work_mode", "white"),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer"),
                TuyaDeviceFunction("temp_value_v2", "Integer"),
                TuyaDeviceFunction("work_mode", "Enum"),
            ),
        )

        val cctSnap = LightingSceneStore.captureTuyaBulbSnapshot(offlineCctBulb)
        assertFalse(cctSnap.onlineAtCapture)
        assertFalse(cctSnap.isOn)
        assertEquals("white", cctSnap.workMode)
        assertEquals(100, cctSnap.brightnessPercent)
        assertEquals(75, cctSnap.colourTempPercent)
        assertNull(cctSnap.hue)
    }

    @Test
    fun capturesLeproBulbWhiteAndColourModes() {
        val colourBulb = LeproDevice(
            id = "lep_1",
            name = "Big Lamp",
            online = true,
            isOn = true,
            brightnessRaw = 300,
            isColourMode = true,
            hue = 240,
            saturation = 1000,
        )
        val snap = LightingSceneStore.captureLeproBulbSnapshot(colourBulb)
        assertEquals(BulbProvider.LEPRO, snap.provider)
        assertEquals("colour", snap.workMode)
        assertEquals(240, snap.hue)
        assertEquals(1000, snap.saturation)
        assertNull(snap.colourTempPercent)
        assertTrue(snap.isOn)
    }

    @Test
    fun autoMatchesTuyaTapToRunScenesToSpotlightPresets() {
        val scenes = listOf(
            TuyaScene(id = "s1", homeId = "h1", name = "spots to blue"),
            TuyaScene(id = "s2", homeId = "h1", name = "Spots Red"),
            TuyaScene(id = "s3", homeId = "h1", name = "Spots Warm White"),
            TuyaScene(id = "s4", homeId = "h1", name = "Spots Off"),
            TuyaScene(id = "s5", homeId = "h1", name = "Green Ambient"),
        )
        assertEquals("s1", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.BLUE, scenes)?.id)
        assertEquals("s2", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.RED, scenes)?.id)
        assertEquals("s3", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.WARM_WHITE, scenes)?.id)
        assertEquals("s4", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.OFF, scenes)?.id)
        assertEquals("s5", LightingSceneStore.findBestTuyaSceneForPreset(SpotlightPreset.GREEN, scenes)?.id)
    }

    @Test
    fun formatsSnapshotPreviewAndSceneSubtitleWithSpotlightShadowState() {
        val shadow = SpotlightShadowState(
            activeColorKey = SpotlightPreset.BLUE.key,
            activeColorLabel = SpotlightPreset.BLUE.label,
            tuyaHomeId = "h1",
            tuyaSceneId = "scene_blue",
            tuyaSceneName = "spots to blue",
        )
        val bulbs = listOf(
            BulbSnapshot(BulbProvider.TUYA, "d1", "Little Lamp", onlineAtCapture = true, isOn = true, brightnessPercent = 30),
            BulbSnapshot(BulbProvider.LEPRO, "d2", "Hall Bulb", onlineAtCapture = false, isOn = false),
        )
        val captured = CapturedLightingSnapshot(
            bulbs = bulbs,
            spotlightState = shadow,
            offlineBulbNames = listOf("Hall Bulb"),
            warnings = emptyList(),
        )
        val preview = captured.previewSummary()
        assertTrue(preview.contains("1/2 online"))
        assertTrue(preview.contains("Spotlights: Blue"))
        assertTrue(preview.contains("Offline: Hall Bulb"))

        val saved = SavedLightingScene(
            id = "sc1",
            name = "Film Night",
            bulbs = bulbs,
            spotlightState = shadow,
            offlineBulbNames = listOf("Hall Bulb"),
        )
        assertEquals("1/2 online • Spots: Blue", saved.subtitle())
    }
}
