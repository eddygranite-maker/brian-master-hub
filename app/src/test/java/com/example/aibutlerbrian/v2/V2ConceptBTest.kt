package com.example.aibutlerbrian.v2

import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import com.example.aibutlerbrian.tuya.TuyaStatusItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2ConceptBTest {

    private fun sampleBulb(
        colourCode: String = "colour_data_v2",
        brightnessCode: String = "bright_value_v2",
        workMode: String = "white",
        online: Boolean = true,
    ): TuyaDevice = TuyaDevice(
        id = "bulb_1",
        name = "Big Lamp",
        category = "dj",
        productName = "RGB Bulb",
        online = online,
        status = listOf(
            TuyaStatusItem("switch_led", true),
            TuyaStatusItem("work_mode", workMode),
            TuyaStatusItem(brightnessCode, if (brightnessCode == "bright_value_v2") 500 else 128),
            TuyaStatusItem(
                colourCode,
                if (colourCode == "colour_data_v2") {
                    """{"h":240,"s":1000,"v":800}"""
                } else {
                    """{"h":240,"s":255,"v":200}"""
                },
            ),
        ),
        functions = listOf(
            TuyaDeviceFunction("switch_led", "Boolean", "{}"),
            TuyaDeviceFunction("work_mode", "Enum", """{"range":["white","colour","scene"]}"""),
            TuyaDeviceFunction(brightnessCode, "Integer", "{}"),
            TuyaDeviceFunction(colourCode, "Json", "{}"),
        ),
    )

    @Test
    fun colourDataV2SwitchesWorkModeWithoutBundlingBrightValue() {
        val bulb = sampleBulb(colourCode = "colour_data_v2", brightnessCode = "bright_value_v2")
        val cmds = TuyaBulbDpHelper.buildColourCommands(
            device = bulb,
            hue = 120,
            saturationPercent = 100,
            brightnessPercent = 80,
            turnOn = true,
        )

        val codes = cmds.map { it.code }
        assertTrue("work_mode" in codes)
        assertTrue("colour_data_v2" in codes)
        assertFalse("bright_value" in codes)
        assertFalse("bright_value_v2" in codes)

        val workModeCmd = cmds.first { it.code == "work_mode" }
        assertEquals("colour", workModeCmd.value)

        val payload = cmds.first { it.code == "colour_data_v2" }.value as JSONObject
        assertEquals(120, payload.getInt("h"))
        assertEquals(1000, payload.getInt("s"))
        assertTrue(payload.getInt("v") in 790..810)
    }

    @Test
    fun colourDataV1Uses0To255RangeWithoutBundlingBrightValue() {
        val bulb = sampleBulb(colourCode = "colour_data", brightnessCode = "bright_value")
        val cmds = TuyaBulbDpHelper.buildColourCommands(
            device = bulb,
            hue = 0,
            saturationPercent = 100,
            brightnessPercent = 100,
            turnOn = true,
        )

        val codes = cmds.map { it.code }
        assertTrue("colour_data" in codes)
        assertFalse("colour_data_v2" in codes)
        assertFalse("bright_value" in codes)
        assertFalse("bright_value_v2" in codes)

        val payload = cmds.first { it.code == "colour_data" }.value as JSONObject
        assertEquals(0, payload.getInt("h"))
        assertEquals(255, payload.getInt("s"))
        assertEquals(255, payload.getInt("v"))
    }

    @Test
    fun brightnessInColourModeUpdatesColourDataWithoutBrightValue() {
        val bulb = sampleBulb(
            colourCode = "colour_data_v2",
            brightnessCode = "bright_value_v2",
            workMode = "colour",
        )
        val cmds = TuyaBulbDpHelper.buildBrightnessCommands(bulb, brightnessPercent = 50)
        val codes = cmds.map { it.code }
        assertTrue("colour_data_v2" in codes)
        assertFalse("bright_value" in codes)
        assertFalse("bright_value_v2" in codes)
    }

    @Test
    fun brightnessInWhiteModeUsesBrightValueV2() {
        val bulb = sampleBulb(
            colourCode = "colour_data_v2",
            brightnessCode = "bright_value_v2",
            workMode = "white",
        )
        val cmds = TuyaBulbDpHelper.buildBrightnessCommands(bulb, brightnessPercent = 50)
        val codes = cmds.map { it.code }
        assertTrue("bright_value_v2" in codes)
        assertFalse("colour_data_v2" in codes)
    }

    @Test
    fun trackpadDpadQuantizationRespectsThresholdAndDominantAxis() {
        val below = TrackpadGestureMath.consumeDpadStep(20f, 15f, stepThresholdPx = 44f)
        assertNull(below.direction)
        assertEquals(20f, below.remainingX, 0.01f)

        val right = TrackpadGestureMath.consumeDpadStep(50f, 12f, stepThresholdPx = 44f)
        assertEquals(DpadDirection.RIGHT, right.direction)
        assertEquals(0f, right.remainingX, 0.01f)
        assertEquals(0f, right.remainingY, 0.01f)

        val up = TrackpadGestureMath.consumeDpadStep(-10f, -48f, stepThresholdPx = 44f)
        assertEquals(DpadDirection.UP, up.direction)
    }

    @Test
    fun volumeRailDraggingUpEmitsPositiveStepsAndPreservesRemainder() {
        val up = TrackpadGestureMath.consumeVolumeSteps(accumulatedDy = -62f, stepThresholdPx = 28f)
        assertEquals(2, up.steps)
        assertEquals(-6f, up.remainingDy, 0.01f)

        val down = TrackpadGestureMath.consumeVolumeSteps(accumulatedDy = 35f, stepThresholdPx = 28f)
        assertEquals(-1, down.steps)
        assertEquals(7f, down.remainingDy, 0.01f)
    }

    @Test
    fun tclAdbKeyCodeMappingCoversDigitsAndDpad() {
        assertEquals(7, TclAdbKeyCodes.forDigit(0))
        assertEquals(16, TclAdbKeyCodes.forDigit(9))
        assertEquals(19, TclAdbKeyCodes.forDpad(DpadDirection.UP))
        assertEquals(22, TclAdbKeyCodes.forDpad(DpadDirection.RIGHT))
    }

    @Test
    fun healthClassifierHandlesOnlineDegradedAndOffline() {
        val (tclAuth, _) = V2HealthClassifier.classifyTclProbe(
            Result.failure(IllegalStateException("Allow ADB prompt on TCL")),
            "192.168.0.234:5555",
        )
        assertEquals(HealthStatus.DEGRADED, tclAuth)

        val (tuyaPartial, _) = V2HealthClassifier.classifyTuyaState(
            isConfigured = true,
            smartBulbs = listOf(sampleBulb(online = true), sampleBulb(online = false)),
            lastError = null,
        )
        assertEquals(HealthStatus.DEGRADED, tuyaPartial)

        val (tuyaAllOnline, _) = V2HealthClassifier.classifyTuyaState(
            isConfigured = true,
            smartBulbs = listOf(sampleBulb(online = true)),
            lastError = null,
        )
        assertEquals(HealthStatus.ONLINE, tuyaAllOnline)
    }
}
