package com.example.aibutlerbrian.v2

import com.example.aibutlerbrian.tuya.TuyaApiException
import com.example.aibutlerbrian.tuya.TuyaCommand
import com.example.aibutlerbrian.tuya.TuyaDevice
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * Pure Tuya DP inspection and command builder for the V2 bulb chevron sheet.
 *
 * Guarantees:
 * - Reads each bulb's real DP schema (`colour_data_v2` 0..1000 vs `colour_data` 0..255).
 * - Switches `work_mode = "colour"` when sending colour/HSV updates.
 * - NEVER bundles `bright_value` / `bright_value_v2` with `colour_data` / `colour_data_v2`
 *   (which Tuya bulbs reject or ignore when switching into colour mode).
 */
internal object TuyaBulbDpHelper {
    fun describe(device: TuyaDevice): BulbDpDescriptor {
        val colourCode = device.colourCode
        return BulbDpDescriptor(
            colourCode = colourCode,
            isColourV2 = colourCode == "colour_data_v2",
            brightnessCode = device.brightnessCode,
            tempCode = device.tempCode,
            hasWorkMode = device.hasWorkMode,
        )
    }

    /**
     * Builds the exact DP command payload to switch a smart bulb to a colour.
     * Switches `work_mode = "colour"` and writes ONLY `colour_data_v2` (0..1000) or
     * `colour_data` (0..255) — never bundling `bright_value` / `bright_value_v2`.
     */
    fun buildColourCommands(
        device: TuyaDevice,
        hue: Int,
        saturationPercent: Int = 100,
        brightnessPercent: Int = 100,
        turnOn: Boolean = true,
    ): List<TuyaCommand> {
        val colourCode = device.colourCode ?: return emptyList()
        val clampedHue = hue.coerceIn(0, 360)
        val clampedSatPct = saturationPercent.coerceIn(0, 100)
        val clampedBrightPct = brightnessPercent.coerceIn(1, 100)
        val switchCode = device.switchCode

        return buildList {
            if (turnOn && !switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            if (device.hasWorkMode) {
                add(TuyaCommand(code = "work_mode", value = "colour"))
            }
            if (colourCode == "colour_data_v2") {
                val s1000 = (clampedSatPct * 10).coerceIn(0, 1000)
                val v1000 = (10 + ((clampedBrightPct - 1) * 990.0 / 99.0))
                    .roundToInt()
                    .coerceIn(10, 1000)
                add(
                    TuyaCommand(
                        code = "colour_data_v2",
                        value = JSONObject()
                            .put("h", clampedHue)
                            .put("s", s1000)
                            .put("v", v1000),
                    )
                )
            } else {
                val s255 = (clampedSatPct * 255.0 / 100.0).roundToInt().coerceIn(0, 255)
                val v255 = (25 + ((clampedBrightPct - 1) * 230.0 / 99.0))
                    .roundToInt()
                    .coerceIn(25, 255)
                add(
                    TuyaCommand(
                        code = "colour_data",
                        value = JSONObject()
                            .put("h", clampedHue)
                            .put("s", s255)
                            .put("v", v255),
                    )
                )
            }
        }
    }

    /**
     * Builds brightness commands respecting the bulb's current mode:
     * - In `colour` mode (when a colour DP exists): updates `v` in `colour_data_v2`/`colour_data`
     *   without sending `bright_value`.
     * - Otherwise (white mode): sends `bright_value_v2`/`bright_value`.
     */
    fun buildBrightnessCommands(
        device: TuyaDevice,
        brightnessPercent: Int,
        turnOn: Boolean = true,
    ): List<TuyaCommand> {
        val clampedPct = brightnessPercent.coerceIn(1, 100)
        val inColourMode = device.workMode.equals("colour", ignoreCase = true)
        if (inColourMode && device.colourCode != null) {
            val currentHsv = device.colourHsv
            val hue = currentHsv?.h ?: 30
            val satPct = ((currentHsv?.s ?: 1000) / 10.0).roundToInt().coerceIn(0, 100)
            return buildColourCommands(
                device = device,
                hue = hue,
                saturationPercent = satPct,
                brightnessPercent = clampedPct,
                turnOn = turnOn,
            )
        }

        val bCode = device.brightnessCode ?: return emptyList()
        val switchCode = device.switchCode
        return buildList {
            if (turnOn && !switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            add(TuyaCommand(code = bCode, value = device.percentToRawBrightness(clampedPct)))
        }
    }

    fun formatTuyaRejection(deviceName: String, action: String, error: Throwable): String {
        val detail = when (error) {
            is TuyaApiException -> {
                val codePrefix = error.code?.let { "[$it] " }.orEmpty()
                "$codePrefix${error.tuyaMessage ?: error.message ?: "rejected"}"
            }
            else -> error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        }
        return "$deviceName $action failed: ${detail.take(90)}"
    }
}
