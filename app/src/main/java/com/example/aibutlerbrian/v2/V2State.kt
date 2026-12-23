package com.example.aibutlerbrian.v2

import com.example.aibutlerbrian.tuya.TuyaDevice

enum class HealthStatus {
    CHECKING,
    ONLINE,
    DEGRADED,
    OFFLINE,
}

data class V2HealthSnapshot(
    val tclStatus: HealthStatus = HealthStatus.CHECKING,
    val tclDetail: String = "Checking TCL…",
    val tuyaStatus: HealthStatus = HealthStatus.CHECKING,
    val tuyaDetail: String = "Checking Tuya…",
)

enum class TrackpadFace {
    GESTURE_PAD,
    KEYPAD_0_9,
}

enum class DpadDirection(val label: String) {
    UP("Up"),
    DOWN("Down"),
    LEFT("Left"),
    RIGHT("Right"),
}

enum class RoomFilter(val label: String) {
    ALL("All"),
    LIVING_ROOM("Living Room"),
    BEDROOM("Bedroom"),
}

sealed interface QuickSheetTarget {
    data class BulbControl(val deviceId: String) : QuickSheetTarget
    data object SpotsControl : QuickSheetTarget
    data object BrothersControl : QuickSheetTarget
    data object CinemaControl : QuickSheetTarget
    data object WarmRelaxControl : QuickSheetTarget
    data object AllOffControl : QuickSheetTarget
    data object LightsPanel : QuickSheetTarget
}

data class BulbDpDescriptor(
    val colourCode: String?,
    val isColourV2: Boolean,
    val brightnessCode: String?,
    val tempCode: String?,
    val hasWorkMode: Boolean,
) {
    val supportsColour: Boolean get() = colourCode != null
    val colourDpBadge: String
        get() = when {
            colourCode == "colour_data_v2" -> "colour_data_v2 (0–1000)"
            colourCode == "colour_data" -> "colour_data (0–255)"
            else -> "White / Switch only"
        }
}

data class V2UiState(
    val health: V2HealthSnapshot = V2HealthSnapshot(),
    val tuyaDevices: List<TuyaDevice> = emptyList(),
    val bigLampDevice: TuyaDevice? = null,
    val otherSmartBulbs: List<TuyaDevice> = emptyList(),
    val roomFilter: RoomFilter = RoomFilter.ALL,
    val isLoadingTuya: Boolean = false,
    val busyTileIds: Set<String> = emptySet(),
    val warmRelaxActive: Boolean = false,
    val lastStatusMessage: String? = null,
    val lastErrorMessage: String? = null,
    val lastTvFeedback: String? = null,
    val trackpadFace: TrackpadFace = TrackpadFace.GESTURE_PAD,
    val activeSheet: QuickSheetTarget? = null,
    val showSettingsSheet: Boolean = false,
    val showFullLightingSetup: Boolean = false,
) {
    fun findBulb(deviceId: String): TuyaDevice? =
        tuyaDevices.firstOrNull { it.id == deviceId }
            ?: bigLampDevice?.takeIf { it.id == deviceId }
}

internal object V2TileIds {
    const val BIG_LAMP = "pinned_big_lamp"
    const val SPOTS = "pinned_spots"
    const val BROTHERS = "pinned_brothers"
    const val CINEMA = "pinned_cinema"
    const val WARM_RELAX = "pinned_warm_relax"
    const val ALL_OFF = "pinned_all_off"
    const val DRUM_AND_BASS = "extra_dnb"

    fun bulb(deviceId: String): String = "bulb_$deviceId"
    fun scene(sceneId: String): String = "scene_$sceneId"
}
