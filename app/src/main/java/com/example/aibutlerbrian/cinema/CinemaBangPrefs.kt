package com.example.aibutlerbrian.cinema

import android.content.Context
import androidx.core.content.edit
import kotlin.math.roundToInt

enum class TuyaLocalProtocol(val version: String, val label: String) {
    V3_3("3.3", "3.3"),
    V3_4("3.4", "3.4"),
    V3_5("3.5", "3.5");

    companion object {
        fun fromVersion(raw: String?): TuyaLocalProtocol {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull { it.version == cleaned } ?: V3_3
        }
    }
}

data class CinemaBangConfig(
    val deviceId: String = CinemaBangPrefs.DEFAULT_DEVICE_ID,
    val localKey: String = CinemaBangPrefs.DEFAULT_LOCAL_KEY,
    val category: String = CinemaBangPrefs.DEFAULT_CATEGORY,
    val localIp: String = "",
    val protocol: TuyaLocalProtocol = TuyaLocalProtocol.V3_3,
    val useDp27MusicData: Boolean = true,
    val bassSensitivity: Float = CinemaBangPrefs.DEFAULT_SENSITIVITY,
    val baselineBrightnessPercent: Int = CinemaBangPrefs.DEFAULT_BASELINE_BRIGHTNESS_PERCENT,
    val autoStartWithCinemaMode: Boolean = false,
) {
    val safeSensitivity: Float
        get() = bassSensitivity.coerceIn(CinemaBangPrefs.MIN_SENSITIVITY, CinemaBangPrefs.MAX_SENSITIVITY)

    val safeBaselineBrightness: Int
        get() = baselineBrightnessPercent.coerceIn(1, 50)

    /**
     * Converts normalized sensitivity (0.10..1.00) into the spike-over-ambient-baseline
     * RMS multiplier. Higher sensitivity = lower multiplier (easier to trigger).
     * 0.10 -> 4.35x, 0.60 -> 2.60x, 1.00 -> 1.40x.
     */
    val spikeThresholdMultiplier: Float
        get() {
            val t = (safeSensitivity - CinemaBangPrefs.MIN_SENSITIVITY) /
                (CinemaBangPrefs.MAX_SENSITIVITY - CinemaBangPrefs.MIN_SENSITIVITY)
            return (4.35f - t * 2.95f).coerceIn(1.40f, 4.35f)
        }

    val sensitivityPercent: Int
        get() = (safeSensitivity * 100f).roundToInt().coerceIn(10, 100)

    val hasLanTarget: Boolean
        get() = deviceId.isNotBlank() && localKey.length == 16 && localIp.isNotBlank()
}

object CinemaBangPrefs {
    private const val PREFS_NAME = "ai_brian_cinema_bang"

    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_LOCAL_KEY = "local_key"
    private const val KEY_CATEGORY = "category"
    private const val KEY_LOCAL_IP = "local_ip"
    private const val KEY_PROTOCOL = "protocol_version"
    private const val KEY_USE_DP27 = "use_dp27_music_data"
    private const val KEY_SENSITIVITY = "bass_sensitivity"
    private const val KEY_BASELINE_BRIGHTNESS = "baseline_brightness_percent"
    private const val KEY_AUTO_START_CINEMA = "auto_start_with_cinema"

    // Pre-filled defaults for Little Lamp (editable in Lighting Setup)
    const val DEFAULT_DEVICE_ID = "bf992808521a462786zhuc"
    const val DEFAULT_LOCAL_KEY = "hs]o|bc{0ZiD\$HJL"
    const val DEFAULT_CATEGORY = "dj"
    const val DEFAULT_SENSITIVITY = 0.60f
    const val MIN_SENSITIVITY = 0.10f
    const val MAX_SENSITIVITY = 1.00f
    const val DEFAULT_BASELINE_BRIGHTNESS_PERCENT = 12

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(context: Context): CinemaBangConfig {
        val sp = prefs(context)
        return CinemaBangConfig(
            deviceId = sp.getString(KEY_DEVICE_ID, DEFAULT_DEVICE_ID)
                ?.trim()
                ?.ifBlank { DEFAULT_DEVICE_ID }
                ?: DEFAULT_DEVICE_ID,
            localKey = sp.getString(KEY_LOCAL_KEY, DEFAULT_LOCAL_KEY)
                ?.ifEmpty { DEFAULT_LOCAL_KEY }
                ?: DEFAULT_LOCAL_KEY,
            category = sp.getString(KEY_CATEGORY, DEFAULT_CATEGORY)
                ?.trim()
                ?.ifBlank { DEFAULT_CATEGORY }
                ?: DEFAULT_CATEGORY,
            localIp = sp.getString(KEY_LOCAL_IP, "").orEmpty().trim(),
            protocol = TuyaLocalProtocol.fromVersion(sp.getString(KEY_PROTOCOL, TuyaLocalProtocol.V3_3.version)),
            useDp27MusicData = sp.getBoolean(KEY_USE_DP27, true),
            bassSensitivity = sp.getFloat(KEY_SENSITIVITY, DEFAULT_SENSITIVITY)
                .coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY),
            baselineBrightnessPercent = sp.getInt(KEY_BASELINE_BRIGHTNESS, DEFAULT_BASELINE_BRIGHTNESS_PERCENT)
                .coerceIn(1, 50),
            autoStartWithCinemaMode = sp.getBoolean(KEY_AUTO_START_CINEMA, false),
        )
    }

    fun saveConfig(context: Context, config: CinemaBangConfig): CinemaBangConfig {
        val clean = config.copy(
            deviceId = config.deviceId.trim().ifBlank { DEFAULT_DEVICE_ID },
            localKey = config.localKey.ifEmpty { DEFAULT_LOCAL_KEY },
            category = config.category.trim().ifBlank { DEFAULT_CATEGORY },
            localIp = config.localIp.trim(),
            bassSensitivity = config.safeSensitivity,
            baselineBrightnessPercent = config.safeBaselineBrightness,
        )
        prefs(context).edit {
            putString(KEY_DEVICE_ID, clean.deviceId)
            putString(KEY_LOCAL_KEY, clean.localKey)
            putString(KEY_CATEGORY, clean.category)
            putString(KEY_LOCAL_IP, clean.localIp)
            putString(KEY_PROTOCOL, clean.protocol.version)
            putBoolean(KEY_USE_DP27, clean.useDp27MusicData)
            putFloat(KEY_SENSITIVITY, clean.bassSensitivity)
            putInt(KEY_BASELINE_BRIGHTNESS, clean.baselineBrightnessPercent)
            putBoolean(KEY_AUTO_START_CINEMA, clean.autoStartWithCinemaMode)
        }
        return clean
    }
}
