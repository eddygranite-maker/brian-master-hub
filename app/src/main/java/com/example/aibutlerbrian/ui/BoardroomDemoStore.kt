package com.example.aibutlerbrian.ui

import android.content.Context
import androidx.core.content.edit
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.BrothersShadowState
import com.example.aibutlerbrian.lighting.DynamicSpotlightSceneOption
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.lighting.SpotlightShadowState
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.tuya.LightingRoom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DemoBulb(
    val id: String,
    val name: String,
    val room: LightingRoom,
    val providerLabel: String,
    val isOn: Boolean,
    val brightnessPercent: Int,
    val colorLabel: String,
    val accentHex: Long,
    val hue: Int = 36,
    val saturation: Int = 1000,
    val isColourMode: Boolean = false,
    val supportsRgb: Boolean = true,
    val isFlashTarget: Boolean = false,
)

data class BoardroomDemoState(
    val enabled: Boolean = false,
    val activePreset: CinemaPreset? = null,
    val cinemaModeActive: Boolean = false,
    val spotlightShadow: SpotlightShadowState = SpotlightShadowState(
        activeColorKey = SpotlightPreset.WARM_WHITE.key,
        activeColorLabel = SpotlightPreset.WARM_WHITE.label,
        tuyaSceneName = "Spots Warm White",
    ),
    val brothersShadow: BrothersShadowState = BrothersShadowState(
        activeKey = BrothersPreset.DAY.key,
        activeLabel = BrothersPreset.DAY.label,
        tuyaSceneName = "Turn Brothers to Day",
    ),
    val bulbs: List<DemoBulb> = defaultDemoBulbs(),
    val lastTvStatus: String = "Living Room TV • Connected (Demo)",
    val lastBanner: String? = null,
) {
    val onBulbCount: Int get() = bulbs.count { it.isOn }
}

internal fun defaultDemoBulbs(): List<DemoBulb> = listOf(
    DemoBulb(
        id = "demo_big_lamp",
        name = "Big Lamp",
        room = LightingRoom.LIVING_ROOM,
        providerLabel = "Lepro+ RGB",
        isOn = true,
        brightnessPercent = 78,
        colorLabel = "Warm Amber",
        accentHex = 0xFFE5C07BL,
        isFlashTarget = true,
    ),
    DemoBulb(
        id = "demo_little_lamp",
        name = "Little Lamp",
        room = LightingRoom.LIVING_ROOM,
        providerLabel = "Tuya LAN",
        isOn = true,
        brightnessPercent = 45,
        colorLabel = "Warm Amber",
        accentHex = 0xFFE5C07BL,
    ),
    DemoBulb(
        id = "demo_brothers",
        name = "Brothers",
        room = LightingRoom.LIVING_ROOM,
        providerLabel = "Tuya RGB",
        isOn = true,
        brightnessPercent = 60,
        colorLabel = "Warm Amber",
        accentHex = 0xFFE5C07BL,
    ),
    DemoBulb(
        id = "demo_bedside",
        name = "Bedside Light",
        room = LightingRoom.BEDROOM,
        providerLabel = "Tuya CCT",
        isOn = false,
        brightnessPercent = 30,
        colorLabel = "Soft White",
        accentHex = 0xFFF3DDB0L,
    ),
)

internal fun defaultDemoSpotlightColors(): List<DynamicSpotlightSceneOption> = listOf(
    DynamicSpotlightSceneOption("red", "Red", 0xFFE24C4BL, "demo", "demo_spot_red", "spots red"),
    DynamicSpotlightSceneOption("blue", "Blue", 0xFF3B82F6L, "demo", "demo_spot_blue", "spots blue"),
    DynamicSpotlightSceneOption("green", "Green", 0xFF22C55EL, "demo", "demo_spot_green", "spots green"),
    DynamicSpotlightSceneOption("purple", "Purple", 0xFFA855F7L, "demo", "demo_spot_purple", "spots purple"),
    DynamicSpotlightSceneOption("orange", "Orange", 0xFFFF8A2BL, "demo", "demo_spot_orange", "spots orange"),
    DynamicSpotlightSceneOption("pink", "Pink", 0xFFEC4899L, "demo", "demo_spot_pink", "spots pink"),
    DynamicSpotlightSceneOption("warm_white", "Warm White", 0xFFFFD27DL, "demo", "demo_spot_warm", "spots warm white"),
    DynamicSpotlightSceneOption("fade", "Fade", 0xFFE5C07BL, "demo", "demo_spot_fade", "spots fade", isRainbowEffect = true),
)

internal fun defaultDemoSavedScenes(): List<SavedLightingScene> = listOf(
    SavedLightingScene(
        id = "demo_scene_evening",
        name = "Evening Lounge",
        bulbs = emptyList(),
        spotlightState = SpotlightShadowState(
            activeColorKey = SpotlightPreset.WARM_WHITE.key,
            activeColorLabel = SpotlightPreset.WARM_WHITE.label,
        ),
    ),
    SavedLightingScene(
        id = "demo_scene_reading",
        name = "Late Reading",
        bulbs = emptyList(),
        spotlightState = SpotlightShadowState(
            activeColorKey = SpotlightPreset.OFF.key,
            activeColorLabel = SpotlightPreset.OFF.label,
        ),
    ),
)

/**
 * Boardroom Demo Mode state controller.
 * When enabled from System, simulates instant local lighting, IR spotlight,
 * Brothers, and TV/Concierge state changes without network errors.
 */
object BoardroomDemoStore {
    private const val PREFS_NAME = "ai_brian_boardroom_demo"
    private const val KEY_ENABLED = "boardroom_demo_enabled"

    private val _state = MutableStateFlow(BoardroomDemoState())
    val state: StateFlow<BoardroomDemoState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val enabled = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
        _state.update { it.copy(enabled = enabled) }
        loaded = true
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_ENABLED, enabled)
            }
        _state.update { current ->
            if (enabled) {
                current.copy(
                    enabled = true,
                    lastTvStatus = "Living Room TV • Connected (Demo)",
                    lastBanner = "Boardroom Demo Mode active — instant local simulation enabled.",
                )
            } else {
                current.copy(
                    enabled = false,
                    lastBanner = null,
                )
            }
        }
    }

    fun applyGenrePreset(preset: CinemaPreset): String {
        val spot = preset.spotlightPreset
        _state.update { st ->
            st.copy(
                activePreset = preset,
                cinemaModeActive = true,
                bulbs = st.bulbs.map { bulb ->
                    if (bulb.room == LightingRoom.LIVING_ROOM) {
                        bulb.copy(
                            isOn = true,
                            brightnessPercent = 100,
                            colorLabel = preset.colorName,
                            accentHex = preset.swatchHex,
                        )
                    } else {
                        bulb
                    }
                },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = spot.key,
                    activeColorLabel = spot.label,
                    tuyaSceneName = "Spots ${spot.label}",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = "${preset.label} (${preset.colorName}) — Big, Little (static), Spots & Brothers • Flash: Big Lamp",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun applyCinemaMode(): String {
        _state.update { st ->
            st.copy(
                cinemaModeActive = true,
                bulbs = st.bulbs.map { bulb ->
                    if (bulb.room == LightingRoom.LIVING_ROOM) {
                        bulb.copy(
                            isOn = true,
                            brightnessPercent = 18,
                            colorLabel = "Cinema Dim",
                            accentHex = 0xFFE5C07BL,
                        )
                    } else {
                        bulb
                    }
                },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = SpotlightPreset.OFF.key,
                    activeColorLabel = SpotlightPreset.OFF.label,
                    tuyaSceneName = "Spots Off",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastTvStatus = "Living Room TV • Cinema Mode Active (Demo)",
                lastBanner = "Cinema Mode active — Living Room dimmed to 18% • TV awake.",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun applyGoodnight(): String {
        _state.update { st ->
            st.copy(
                activePreset = null,
                cinemaModeActive = false,
                bulbs = st.bulbs.map { it.copy(isOn = false) },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = SpotlightPreset.OFF.key,
                    activeColorLabel = SpotlightPreset.OFF.label,
                    tuyaSceneName = "Spots Off",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                brothersShadow = BrothersShadowState(
                    activeKey = BrothersPreset.OFF.key,
                    activeLabel = BrothersPreset.OFF.label,
                    tuyaSceneName = "Brothers Off",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastTvStatus = "Living Room TV • Standby (Demo)",
                lastBanner = "Goodnight — All lights & spots off • TV off.",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun setAllLightsPower(turnOn: Boolean): String {
        val spot = if (turnOn) SpotlightPreset.WARM_WHITE else SpotlightPreset.OFF
        _state.update { st ->
            st.copy(
                activePreset = if (turnOn) st.activePreset else null,
                bulbs = st.bulbs.map { bulb ->
                    bulb.copy(
                        isOn = turnOn,
                        brightnessPercent = if (turnOn && bulb.brightnessPercent < 20) 75 else bulb.brightnessPercent,
                    )
                },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = spot.key,
                    activeColorLabel = spot.label,
                    tuyaSceneName = "Spots ${spot.label}",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = if (turnOn) {
                    "Demo: All lights on (${st.bulbs.size}/${st.bulbs.size}) • Spots Warm White."
                } else {
                    "Demo: All lights & spots off."
                },
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun toggleBulb(bulbId: String, turnOn: Boolean) {
        _state.update { st ->
            st.copy(
                bulbs = st.bulbs.map { if (it.id == bulbId) it.copy(isOn = turnOn) else it },
            )
        }
    }

    fun setBulbBrightness(bulbId: String, brightnessPercent: Int) {
        val clamped = brightnessPercent.coerceIn(1, 100)
        _state.update { st ->
            st.copy(
                bulbs = st.bulbs.map {
                    if (it.id == bulbId) it.copy(isOn = true, brightnessPercent = clamped) else it
                },
            )
        }
    }

    fun setBulbColor(bulbId: String, hue: Int, saturation: Int, colorLabel: String, accentHex: Long) {
        val clampedHue = hue.coerceIn(0, 360)
        val clampedSat = saturation.coerceIn(0, 1000)
        _state.update { st ->
            st.copy(
                bulbs = st.bulbs.map { bulb ->
                    if (bulb.id == bulbId) {
                        bulb.copy(
                            isOn = true,
                            isColourMode = true,
                            hue = clampedHue,
                            saturation = clampedSat,
                            colorLabel = colorLabel,
                            accentHex = accentHex,
                        )
                    } else {
                        bulb
                    }
                },
            )
        }
    }

    fun setBulbWarmWhite(bulbId: String) {
        _state.update { st ->
            st.copy(
                bulbs = st.bulbs.map { bulb ->
                    if (bulb.id == bulbId) {
                        bulb.copy(
                            isOn = true,
                            isColourMode = false,
                            colorLabel = "Warm White",
                            accentHex = 0xFFFFD27DL,
                        )
                    } else {
                        bulb
                    }
                },
            )
        }
    }

    fun applyRaveStep(hue: Int, colorLabel: String, accentHex: Long, spotPreset: SpotlightPreset) {
        _state.update { st ->
            st.copy(
                bulbs = st.bulbs.map { bulb ->
                    if (bulb.room == LightingRoom.LIVING_ROOM) {
                        bulb.copy(
                            isOn = true,
                            isColourMode = true,
                            hue = hue.coerceIn(0, 360),
                            saturation = 1000,
                            brightnessPercent = 100,
                            colorLabel = "DnB $colorLabel",
                            accentHex = accentHex,
                        )
                    } else {
                        bulb
                    }
                },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = spotPreset.key,
                    activeColorLabel = spotPreset.label,
                    tuyaSceneName = "Spots ${spotPreset.label}",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun returnToNormalLounge(): String {
        _state.update { st ->
            st.copy(
                activePreset = null,
                bulbs = st.bulbs.map { bulb ->
                    if (bulb.room == LightingRoom.LIVING_ROOM) {
                        bulb.copy(
                            isOn = true,
                            isColourMode = false,
                            brightnessPercent = 70,
                            colorLabel = "Warm White",
                            accentHex = 0xFFE5C07BL,
                        )
                    } else {
                        bulb
                    }
                },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = SpotlightPreset.WARM_WHITE.key,
                    activeColorLabel = SpotlightPreset.WARM_WHITE.label,
                    tuyaSceneName = "Spots Warm White",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = "Returned to Lounge Warm White.",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun setSpotlightPreset(preset: SpotlightPreset): String {
        val sceneName = if (preset == SpotlightPreset.FADE) "spots fade" else "Spots ${preset.label}"
        _state.update { st ->
            st.copy(
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = preset.key,
                    activeColorLabel = preset.label,
                    tuyaSceneName = sceneName,
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = "Demo: Spotlights → ${preset.label} ($sceneName).",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun setDynamicSpotlightColor(option: DynamicSpotlightSceneOption): String {
        _state.update { st ->
            st.copy(
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = option.colorKey,
                    activeColorLabel = option.label,
                    tuyaHomeId = option.tuyaHomeId,
                    tuyaSceneId = option.tuyaSceneId,
                    tuyaSceneName = option.tuyaSceneName,
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = "Demo: Spotlights → ${option.label}.",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun setBrothersPreset(preset: BrothersPreset): String {
        _state.update { st ->
            st.copy(
                brothersShadow = BrothersShadowState(
                    activeKey = preset.key,
                    activeLabel = preset.label,
                    tuyaSceneName = "Brothers ${preset.label}",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = "Demo: Brothers → ${preset.label}.",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun activateSavedScene(scene: SavedLightingScene): String {
        val spotPreset = SpotlightPreset.fromKey(scene.spotlightState?.activeColorKey) ?: SpotlightPreset.WARM_WHITE
        _state.update { st ->
            st.copy(
                activePreset = null,
                bulbs = st.bulbs.map { bulb ->
                    if (scene.name.contains("Reading", ignoreCase = true)) {
                        bulb.copy(
                            isOn = bulb.room == LightingRoom.BEDROOM || bulb.name.contains("Little", ignoreCase = true),
                            brightnessPercent = 35,
                            colorLabel = "Warm White",
                            accentHex = 0xFFE5C07BL,
                        )
                    } else {
                        bulb.copy(
                            isOn = bulb.room == LightingRoom.LIVING_ROOM,
                            brightnessPercent = 65,
                            colorLabel = "Warm Amber",
                            accentHex = 0xFFE5C07BL,
                        )
                    }
                },
                spotlightShadow = SpotlightShadowState(
                    activeColorKey = spotPreset.key,
                    activeColorLabel = spotPreset.label,
                    tuyaSceneName = "Spots ${spotPreset.label}",
                    updatedAtMillis = System.currentTimeMillis(),
                ),
                lastBanner = "Demo: Activated '${scene.name}' (Spots → ${spotPreset.label}).",
            )
        }
        return _state.value.lastBanner.orEmpty()
    }

    fun recordTvAction(summary: String): String {
        _state.update { st ->
            st.copy(
                lastTvStatus = summary,
                lastBanner = summary,
            )
        }
        return summary
    }

    fun resetForTest() {
        _state.value = BoardroomDemoState()
        loaded = false
    }
}
