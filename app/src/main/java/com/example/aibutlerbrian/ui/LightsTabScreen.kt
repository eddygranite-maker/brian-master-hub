package com.example.aibutlerbrian.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.BrothersShadowState
import com.example.aibutlerbrian.lighting.DynamicSpotlightSceneOption
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.lighting.SpotlightSceneMapping
import com.example.aibutlerbrian.lighting.SpotlightShadowState
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import kotlin.math.roundToInt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class BulbColorSwatch(
    val id: String,
    val label: String,
    val isWarmWhite: Boolean,
    val hue: Int,
    val saturation: Int,
    val colorHex: Long,
)

internal val PER_BULB_COLOR_SWATCHES = listOf(
    BulbColorSwatch("warm_white", "Warm White", isWarmWhite = true, hue = 36, saturation = 280, colorHex = 0xFFFFD27DL),
    BulbColorSwatch("red", "Red", isWarmWhite = false, hue = 0, saturation = 1000, colorHex = 0xFFE24C4BL),
    BulbColorSwatch("orange", "Orange", isWarmWhite = false, hue = 28, saturation = 1000, colorHex = 0xFFFF8A2BL),
    BulbColorSwatch("green", "Green", isWarmWhite = false, hue = 120, saturation = 1000, colorHex = 0xFF22C55EL),
    BulbColorSwatch("cyan", "Cyan", isWarmWhite = false, hue = 185, saturation = 1000, colorHex = 0xFF06B6D4L),
    BulbColorSwatch("blue", "Blue", isWarmWhite = false, hue = 240, saturation = 1000, colorHex = 0xFF3B82F6L),
    BulbColorSwatch("purple", "Purple", isWarmWhite = false, hue = 280, saturation = 1000, colorHex = 0xFFA855F7L),
    BulbColorSwatch("pink", "Pink", isWarmWhite = false, hue = 330, saturation = 1000, colorHex = 0xFFEC4899L),
)

private fun hsvToComposeColor(hue: Int, saturation1000: Int): Color {
    val h = hue.coerceIn(0, 360).toFloat()
    val s = (saturation1000.coerceIn(0, 1000) / 1000f)
    return Color.hsv(hue = h, saturation = s, value = 1f)
}

/**
 * Tab 3: Lights — Flagship Room & Bulb Control Deck.
 * - Room filter chips (All, Living Room, Bedroom) with spring animations
 * - Single compact IR Spotlights control strip with Shadow State tracking
 * - Tactile bulb cards with inline brightness sliders + 8 quick colour swatches + expandable HSV sliders
 * - Brightness adjustments preserve colour mode (never silently resetting RGB bulbs to white)
 * - Custom Saved Scenes grid (excluding Horror/Docs/Wildlife/jungle/underwater duplicates)
 */
@Composable
internal fun LightsTabScreen(
    onOpenSystem: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val demoState by BoardroomDemoStore.state.collectAsState()
    val livePreset by MacroPrefs.activePreset.collectAsState()
    val savedScenes by LightingSceneStore.scenes.collectAsState()
    val liveSpotShadow by LightingSceneStore.spotlightShadowState.collectAsState()
    val liveBrothersShadow by LightingSceneStore.brothersShadowState.collectAsState()
    val brothersMappings by LightingSceneStore.brothersMappings.collectAsState()
    val syncedTuyaScenes by LightingSceneStore.syncedTuyaScenes.collectAsState()

    val activePreset = if (demoState.enabled) demoState.activePreset else livePreset
    val spotShadow = if (demoState.enabled) demoState.spotlightShadow else liveSpotShadow
    val brothersShadow = if (demoState.enabled) demoState.brothersShadow else liveBrothersShadow
    val auraColor = rememberAnimatedAuraColor(activePreset)

    val dynamicSpotlightColors = remember(syncedTuyaScenes, demoState.enabled) {
        if (demoState.enabled) {
            defaultDemoSpotlightColors()
        } else {
            LightingSceneStore.extractDynamicSpotlightColors(syncedTuyaScenes)
        }
    }

    val customSavedScenes = remember(savedScenes, demoState.enabled) {
        val filtered = savedScenes.filterNot { CinemaPreset.isDuplicateSavedSceneName(it.name) }
        if (demoState.enabled && filtered.isEmpty()) defaultDemoSavedScenes() else filtered
    }

    var roomFilterKey by rememberSaveable { mutableStateOf("all") }
    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var tuyaRoomAssignments by remember { mutableStateOf(TuyaPrefs.loadRoomAssignments(context)) }
    var leproRoomAssignments by remember { mutableStateOf(LeproPrefs.loadRoomAssignments(context)) }

    var tuyaBulbs by remember { mutableStateOf<List<TuyaDevice>>(emptyList()) }
    var leproBulbs by remember { mutableStateOf<List<LeproDevice>>(emptyList()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isSyncingScenes by remember { mutableStateOf(false) }
    var busyBulbIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busySpotKey by remember { mutableStateOf<String?>(null) }
    var busyBrothersKey by remember { mutableStateOf<String?>(null) }
    var editingBrothersPreset by remember { mutableStateOf<BrothersPreset?>(null) }
    var activatingSceneId by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    val anyConfigured = tuyaCredentials.isConfigured || leproCredentials.isConfigured
    val smartTuyaBulbs = remember(tuyaBulbs) {
        tuyaBulbs.filter { !it.usesInfraredApi && !it.isIrLightDevice }
    }

    val roomFilter = LightingRoom.fromKey(roomFilterKey)

    val filteredDemoBulbs = remember(demoState.bulbs, roomFilter) {
        if (roomFilter == null) demoState.bulbs else demoState.bulbs.filter { it.room == roomFilter }
    }

    val filteredTuyaBulbs = remember(smartTuyaBulbs, tuyaRoomAssignments, roomFilter) {
        if (roomFilter == null) {
            smartTuyaBulbs
        } else {
            smartTuyaBulbs.filter { dev ->
                TuyaPrefs.resolveRoom(
                    assignments = tuyaRoomAssignments,
                    itemKey = TuyaPrefs.bulbAssignmentKey(dev.id),
                    itemName = dev.name,
                ) == roomFilter
            }
        }
    }

    val filteredLeproBulbs = remember(leproBulbs, leproRoomAssignments, roomFilter) {
        if (roomFilter == null) {
            leproBulbs
        } else {
            leproBulbs.filter { dev ->
                LeproPrefs.resolveRoom(
                    assignments = leproRoomAssignments,
                    itemKey = LeproPrefs.bulbAssignmentKey(dev.id),
                    itemName = dev.name,
                ) == roomFilter
            }
        }
    }

    fun refreshLights() {
        tuyaCredentials = TuyaPrefs.loadCredentials(context)
        leproCredentials = LeproPrefs.loadCredentials(context)
        tuyaRoomAssignments = TuyaPrefs.loadRoomAssignments(context)
        leproRoomAssignments = LeproPrefs.loadRoomAssignments(context)

        if (demoState.enabled) {
            statusBanner = "Demo lights synced (${demoState.onBulbCount}/${demoState.bulbs.size} active)."
            return
        }
        if (!tuyaCredentials.isConfigured && !leproCredentials.isConfigured) {
            tuyaBulbs = emptyList()
            leproBulbs = emptyList()
            return
        }
        scope.launch {
            isRefreshing = true
            inlineError = null
            try {
                val (tuyaRes, leproRes, scenesRes) = coroutineScope {
                    val tDef: Deferred<Result<List<TuyaDevice>>>? = if (tuyaCredentials.isConfigured) {
                        async {
                            runCatching {
                                sharedTuyaClient.getUserDevices(
                                    credentials = tuyaCredentials,
                                    refreshStatuses = true,
                                    fetchFunctions = true,
                                )
                            }
                        }
                    } else null
                    val lDef: Deferred<Result<List<LeproDevice>>>? = if (leproCredentials.isConfigured) {
                        async {
                            runCatching {
                                sharedLeproClient.getDevices(
                                    context = context,
                                    credentials = leproCredentials,
                                    queryLiveStates = true,
                                )
                            }
                        }
                    } else null
                    val sDef: Deferred<Result<List<TuyaScene>>>? = if (tuyaCredentials.isConfigured) {
                        async {
                            runCatching { sharedTuyaClient.getUserScenes(tuyaCredentials) }
                        }
                    } else null
                    Triple(tDef?.await(), lDef?.await(), sDef?.await())
                }
                val errs = mutableListOf<String>()
                tuyaRes?.onSuccess { list -> tuyaBulbs = list.filter { it.isControllableLight } }
                    ?.onFailure { errs.add(formatTuyaError("Tuya", it)) }
                leproRes?.onSuccess { list -> leproBulbs = list }
                    ?.onFailure { errs.add(formatLeproError("Lepro+", it)) }
                scenesRes?.onSuccess { scenes ->
                    LightingSceneStore.updateSyncedTuyaScenes(context, scenes)
                    LightingSceneStore.autoMatchSpotlightScenes(context, scenes, overwriteExisting = false)
                    LightingSceneStore.autoMatchBrothersScenes(context, scenes, overwriteExisting = false)
                }
                if (errs.isNotEmpty()) {
                    inlineError = errs.joinToString("\n\n")
                }
            } finally {
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(demoState.enabled) {
        LightingSceneStore.ensureLoaded(context)
        if (!demoState.enabled) {
            refreshLights()
        }
    }

    fun syncScenesForMapping() {
        if (!tuyaCredentials.isConfigured || isSyncingScenes) return
        scope.launch {
            isSyncingScenes = true
            inlineError = null
            try {
                val scenes = sharedTuyaClient.getUserScenes(tuyaCredentials)
                LightingSceneStore.updateSyncedTuyaScenes(context, scenes)
                LightingSceneStore.autoMatchSpotlightScenes(context, scenes, overwriteExisting = false)
                LightingSceneStore.autoMatchBrothersScenes(context, scenes, overwriteExisting = false)
                statusBanner = "Synced ${scenes.size} Tuya Tap-to-Run scenes."
            } catch (e: Exception) {
                inlineError = formatTuyaError("Sync Tuya Scenes", e)
            } finally {
                isSyncingScenes = false
            }
        }
    }

    fun triggerSpotlight(preset: SpotlightPreset) {
        if (busySpotKey != null) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        if (demoState.enabled) {
            statusBanner = BoardroomDemoStore.setSpotlightPreset(preset)
            return
        }
        scope.launch {
            busySpotKey = preset.key
            try {
                val res = LightingSceneStore.triggerSpotlightPreset(
                    context = context,
                    preset = preset,
                    preloadedScenes = syncedTuyaScenes.takeIf { it.isNotEmpty() },
                )
                res.onSuccess { statusBanner = it }
                    .onFailure { inlineError = it.message ?: "Spotlight command failed." }
            } finally {
                busySpotKey = null
            }
        }
    }

    fun triggerDynamicSpotlight(option: DynamicSpotlightSceneOption) {
        if (busySpotKey != null) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        if (demoState.enabled) {
            statusBanner = BoardroomDemoStore.setDynamicSpotlightColor(option)
            return
        }
        scope.launch {
            busySpotKey = option.tuyaSceneId
            try {
                val res = LightingSceneStore.triggerDynamicSpotlightScene(context, option)
                res.onSuccess { statusBanner = it }
                    .onFailure { inlineError = it.message ?: "Spotlight command failed." }
            } finally {
                busySpotKey = null
            }
        }
    }

    fun triggerBrothers(preset: BrothersPreset) {
        if (busyBrothersKey != null) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        if (demoState.enabled) {
            statusBanner = BoardroomDemoStore.setBrothersPreset(preset)
            return
        }
        scope.launch {
            busyBrothersKey = preset.key
            try {
                val res = LightingSceneStore.triggerBrothersPreset(
                    context = context,
                    preset = preset,
                    preloadedScenes = syncedTuyaScenes.takeIf { it.isNotEmpty() },
                )
                res.onSuccess { statusBanner = it }
                    .onFailure { inlineError = it.message ?: "Brothers command failed." }
            } finally {
                busyBrothersKey = null
            }
        }
    }

    fun toggleTuya(device: TuyaDevice, turnOn: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.toggleDevicePower(tuyaCredentials, device, turnOn)
                tuyaBulbs = tuyaBulbs.map { if (it.id == device.id) it.withUpdatedPowerState(turnOn) else it }
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun commitTuyaBrightness(device: TuyaDevice, percent: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                if (device.workMode.equals("colour", ignoreCase = true) && device.colourCode != null) {
                    val hsv = device.colourHsv
                    val h = hsv?.h ?: 240
                    val s = hsv?.s ?: 1000
                    sharedTuyaClient.setDeviceColor(
                        credentials = tuyaCredentials,
                        device = device,
                        hue = h,
                        saturation = s,
                        brightnessPercent = percent,
                        turnOn = true,
                    )
                    tuyaBulbs = tuyaBulbs.map { item ->
                        if (item.id == device.id) item.withUpdatedColourHsv(h, s, percent) else item
                    }
                } else {
                    val code = device.brightnessCode ?: return@launch
                    val raw = device.percentToRawBrightness(percent)
                    val turnOnSwitch = if (!device.isOn) device.switchCode else null
                    sharedTuyaClient.setDeviceBrightness(
                        credentials = tuyaCredentials,
                        deviceId = device.id,
                        brightnessCode = code,
                        brightnessValue = raw,
                        turnOnSwitchCode = turnOnSwitch,
                    )
                    tuyaBulbs = tuyaBulbs.map { item ->
                        if (item.id == device.id) {
                            var updated = item.withUpdatedStatus(code, raw)
                            if (turnOnSwitch != null) updated = updated.withUpdatedStatus(turnOnSwitch, true)
                            updated
                        } else item
                    }
                }
                statusBanner = "${device.name} → $percent%"
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun commitTuyaColor(device: TuyaDevice, hue: Int, saturation: Int, brightnessPercent: Int, label: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.setDeviceColor(
                    credentials = tuyaCredentials,
                    device = device,
                    hue = hue,
                    saturation = saturation,
                    brightnessPercent = brightnessPercent,
                    colorName = label,
                    turnOn = true,
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) item.withUpdatedColourHsv(hue, saturation, brightnessPercent) else item
                }
                statusBanner = "${device.name} → $label ($brightnessPercent%)"
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun commitTuyaWarmWhite(device: TuyaDevice, brightnessPercent: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.setDeviceWarmWhite(
                    credentials = tuyaCredentials,
                    device = device,
                    brightnessPercent = brightnessPercent,
                    turnOn = true,
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) {
                        var updated = item.withUpdatedPowerState(true)
                        if (item.hasWorkMode) updated = updated.withUpdatedStatus("work_mode", "white")
                        item.tempCode?.let { tCode ->
                            updated = updated.withUpdatedStatus(tCode, item.percentToRawTemp(15))
                        }
                        item.brightnessCode?.let { bCode ->
                            updated = updated.withUpdatedStatus(bCode, item.percentToRawBrightness(brightnessPercent))
                        }
                        updated
                    } else item
                }
                statusBanner = "${device.name} → Warm White ($brightnessPercent%)"
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun toggleLepro(device: LeproDevice, turnOn: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDevicePower(context, leproCredentials, device.id, turnOn)
                leproBulbs = leproBulbs.map { if (it.id == device.id) it.copy(isOn = turnOn, online = true) else it }
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun commitLeproBrightness(device: LeproDevice, percent: Int) {
        val raw = LeproDevice.percentToRawBrightness(percent)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                if (device.isColourMode) {
                    sharedLeproClient.setDeviceColor(
                        context = context,
                        credentials = leproCredentials,
                        deviceId = device.id,
                        hue = device.hue,
                        saturation = device.saturation,
                        brightnessPercent = percent,
                        turnOn = true,
                    )
                    leproBulbs = leproBulbs.map {
                        if (it.id == device.id) {
                            it.copy(isOn = true, isColourMode = true, brightnessRaw = raw, online = true)
                        } else it
                    }
                } else {
                    sharedLeproClient.setDeviceBrightness(context, leproCredentials, device.id, percent, turnOn = true)
                    leproBulbs = leproBulbs.map {
                        if (it.id == device.id) {
                            it.copy(isOn = true, isColourMode = false, brightnessRaw = raw, online = true)
                        } else it
                    }
                }
                statusBanner = "${device.name} → $percent%"
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun commitLeproColor(device: LeproDevice, hue: Int, saturation: Int, brightnessPercent: Int, label: String) {
        val raw = LeproDevice.percentToRawBrightness(brightnessPercent)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDeviceColor(
                    context = context,
                    credentials = leproCredentials,
                    deviceId = device.id,
                    hue = hue,
                    saturation = saturation,
                    brightnessPercent = brightnessPercent,
                    turnOn = true,
                )
                leproBulbs = leproBulbs.map {
                    if (it.id == device.id) {
                        it.copy(
                            isOn = true,
                            isColourMode = true,
                            hue = hue,
                            saturation = saturation,
                            brightnessRaw = raw,
                            online = true,
                        )
                    } else it
                }
                statusBanner = "${device.name} → $label ($brightnessPercent%)"
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun commitLeproWarmWhite(device: LeproDevice, brightnessPercent: Int) {
        val rawTemp = LeproDevice.percentToRawColourTemp(15)
        val rawBright = LeproDevice.percentToRawBrightness(brightnessPercent)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            busyBulbIds = busyBulbIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDeviceColourTemp(
                    context = context,
                    credentials = leproCredentials,
                    deviceId = device.id,
                    tempPercent = 15,
                    brightnessPercent = brightnessPercent,
                    turnOn = true,
                )
                leproBulbs = leproBulbs.map {
                    if (it.id == device.id) {
                        it.copy(
                            isOn = true,
                            isColourMode = false,
                            colourTempRaw = rawTemp,
                            brightnessRaw = rawBright,
                            online = true,
                        )
                    } else it
                }
                statusBanner = "${device.name} → Warm White ($brightnessPercent%)"
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyBulbIds = busyBulbIds - device.id
            }
        }
    }

    fun activateCustomScene(scene: SavedLightingScene) {
        if (activatingSceneId != null) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        if (demoState.enabled) {
            statusBanner = BoardroomDemoStore.activateSavedScene(scene)
            return
        }
        scope.launch {
            activatingSceneId = scene.id
            try {
                val outcome = LightingSceneStore.activateScene(context, scene)
                if (outcome.success) {
                    statusBanner = outcome.summary
                    refreshLights()
                } else {
                    inlineError = outcome.summary
                }
            } finally {
                activatingSceneId = null
            }
        }
    }

    val visibleBulbCount = if (demoState.enabled) {
        filteredDemoBulbs.size
    } else {
        filteredTuyaBulbs.size + filteredLeproBulbs.size
    }

    val headerSubtitle = when {
        demoState.enabled -> "${demoState.onBulbCount}/${demoState.bulbs.size} bulbs active • ${customSavedScenes.size} custom scenes"
        isRefreshing -> "Syncing Tuya & Lepro+ bulbs…"
        !anyConfigured -> "Connect Tuya / Lepro+ or enable Demo Mode in System"
        else -> "$visibleBulbCount ${if (visibleBulbCount == 1) "bulb" else "bulbs"} • ${customSavedScenes.size} custom ${if (customSavedScenes.size == 1) "scene" else "scenes"}"
    }

    Column(modifier = modifier.fillMaxSize()) {
        AmbientAuraHeader(
            title = "Lights",
            subtitle = headerSubtitle,
            activePreset = activePreset,
            isDemoMode = demoState.enabled,
            trailing = {
                OutlinedButton(
                    onClick = { refreshLights() },
                    enabled = (anyConfigured || demoState.enabled) && !isRefreshing,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ObsidianHairline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = ChampagneGold,
                        )
                    } else {
                        Text(
                            text = "↻ Sync",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ChampagneGold,
                            softWrap = false,
                            maxLines = 1,
                        )
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!inlineError.isNullOrBlank()) {
                item(key = "lights_error") {
                    InlineErrorCard(
                        title = "Lighting Notice",
                        message = inlineError.orEmpty(),
                        onDismiss = { inlineError = null },
                        onRetry = if (anyConfigured && !demoState.enabled) ({ refreshLights() }) else null,
                    )
                }
            }

            if (!statusBanner.isNullOrBlank()) {
                item(key = "lights_banner") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurfaceElevated,
                        border = BorderStroke(1.dp, auraColor.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = statusBanner.orEmpty(),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            TextButton(
                                onClick = { statusBanner = null },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text("OK", fontSize = 12.sp, color = ChampagneGold)
                            }
                        }
                    }
                }
            }

            // 1. Room Filter Chips (All | Living Room | Bedroom)
            item(key = "room_filter_chips") {
                val tabs = listOf(
                    "all" to "All",
                    LightingRoom.LIVING_ROOM.key to "Living Room",
                    LightingRoom.BEDROOM.key to "Bedroom",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tabs.forEach { (key, label) ->
                        val selected = roomFilterKey == key
                        val chipBg by animateColorAsState(
                            targetValue = if (selected) ChampagneGold else ObsidianSurface,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "roomChipBg_$key",
                        )
                        val chipBorder by animateColorAsState(
                            targetValue = if (selected) ChampagneGold else ObsidianHairline,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "roomChipBorder_$key",
                        )
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    roomFilterKey = key
                                },
                            shape = RoundedCornerShape(999.dp),
                            color = chipBg,
                            border = BorderStroke(1.dp, chipBorder),
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurfaceVariant,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Tuya IR Spotlights Card (Power ON / Power OFF + Dynamic Synced Colour Pills)
            item(key = "compact_ir_spotlights_strip") {
                CompactSpotlightStripCard(
                    shadowState = spotShadow,
                    dynamicColors = dynamicSpotlightColors,
                    busyKey = busySpotKey,
                    onSelectPreset = ::triggerSpotlight,
                    onSelectDynamicColor = ::triggerDynamicSpotlight,
                )
            }

            // 2b. Brothers Card (Power ON / Power OFF + Day / Night / Colour+ + Map)
            item(key = "compact_brothers_strip") {
                CompactBrothersStripCard(
                    shadowState = brothersShadow,
                    mappings = brothersMappings,
                    busyPresetKey = busyBrothersKey,
                    onSelectPreset = ::triggerBrothers,
                    onEditMapping = { editingBrothersPreset = it },
                )
            }

            // 3. Tactile Bulb Cards with Inline Brightness Sliders + Per-Bulb Colour Picker
            item(key = "bulbs_section_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Smart Bulbs",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "$visibleBulbCount shown",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (demoState.enabled) {
                items(filteredDemoBulbs, key = { it.id }) { bulb ->
                    TactileBulbSliderCard(
                        bulbKey = bulb.id,
                        name = bulb.name,
                        subtitle = "${bulb.room.label} • ${bulb.providerLabel} • ${bulb.colorLabel}",
                        isOn = bulb.isOn,
                        isOnline = true,
                        isBusy = false,
                        supportsBrightness = true,
                        supportsRgb = bulb.supportsRgb,
                        brightnessPercent = bulb.brightnessPercent,
                        isColourMode = bulb.isColourMode,
                        currentHue = bulb.hue,
                        currentSaturation = bulb.saturation,
                        accentColor = Color(bulb.accentHex),
                        onToggle = { checked ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            BoardroomDemoStore.toggleBulb(bulb.id, checked)
                        },
                        onBrightnessCommit = { pct ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            BoardroomDemoStore.setBulbBrightness(bulb.id, pct)
                        },
                        onWarmWhiteClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            BoardroomDemoStore.setBulbWarmWhite(bulb.id)
                            statusBanner = "${bulb.name} → Warm White"
                        },
                        onColorCommit = { hue, sat, label, hex ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            BoardroomDemoStore.setBulbColor(bulb.id, hue, sat, label, hex)
                            statusBanner = "${bulb.name} → $label"
                        },
                    )
                }
            } else if (filteredTuyaBulbs.isEmpty() && filteredLeproBulbs.isEmpty()) {
                item(key = "bulbs_empty_card") {
                    Surface(
                        onClick = onOpenSystem,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianHairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (!anyConfigured) "No lighting clouds connected" else "No bulbs in this room filter",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (!anyConfigured) {
                                    "Open System to configure Tuya / Lepro+ or enable Boardroom Demo Mode."
                                } else {
                                    "Tap Sync above or switch room filter chips."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(filteredTuyaBulbs, key = { "lights_tuya_${it.id}" }) { device ->
                    val room = TuyaPrefs.resolveRoom(
                        assignments = tuyaRoomAssignments,
                        itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                        itemName = device.name,
                    )
                    val isColour = device.workMode.equals("colour", ignoreCase = true) && device.colourCode != null
                    val hsv = device.colourHsv
                    val displayAccent = if (isColour && hsv != null) {
                        hsvToComposeColor(hsv.h, hsv.s)
                    } else {
                        ChampagneGold
                    }
                    TactileBulbSliderCard(
                        bulbKey = "tuya_${device.id}",
                        name = device.name,
                        subtitle = "${room.label} • Tuya${if (isColour) " • Colour" else ""}${if (!device.online) " • Offline" else ""}",
                        isOn = device.isOn,
                        isOnline = device.online,
                        isBusy = device.id in busyBulbIds,
                        supportsBrightness = device.brightnessCode != null || device.colourCode != null,
                        supportsRgb = device.colourCode != null,
                        brightnessPercent = device.effectiveBrightnessPercent,
                        isColourMode = isColour,
                        currentHue = hsv?.h ?: 240,
                        currentSaturation = hsv?.s ?: 1000,
                        accentColor = displayAccent,
                        onToggle = { toggleTuya(device, it) },
                        onBrightnessCommit = { commitTuyaBrightness(device, it) },
                        onWarmWhiteClick = { pct -> commitTuyaWarmWhite(device, pct) },
                        onColorCommit = { hue, sat, label, _ ->
                            commitTuyaColor(device, hue, sat, device.effectiveBrightnessPercent, label)
                        },
                    )
                }

                items(filteredLeproBulbs, key = { "lights_lepro_${it.id}" }) { device ->
                    val room = LeproPrefs.resolveRoom(
                        assignments = leproRoomAssignments,
                        itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                        itemName = device.name,
                    )
                    val displayAccent = if (device.isColourMode) {
                        hsvToComposeColor(device.hue, device.saturation)
                    } else {
                        ChampagneGold
                    }
                    TactileBulbSliderCard(
                        bulbKey = "lepro_${device.id}",
                        name = device.name,
                        subtitle = "${room.label} • Lepro+${if (device.isColourMode) " • Colour" else ""}${if (!device.online) " • Offline" else ""}",
                        isOn = device.isOn,
                        isOnline = device.online,
                        isBusy = device.id in busyBulbIds,
                        supportsBrightness = true,
                        supportsRgb = true,
                        brightnessPercent = device.brightnessPercent,
                        isColourMode = device.isColourMode,
                        currentHue = device.hue,
                        currentSaturation = device.saturation,
                        accentColor = displayAccent,
                        onToggle = { toggleLepro(device, it) },
                        onBrightnessCommit = { commitLeproBrightness(device, it) },
                        onWarmWhiteClick = { pct -> commitLeproWarmWhite(device, pct) },
                        onColorCommit = { hue, sat, label, _ ->
                            commitLeproColor(device, hue, sat, device.brightnessPercent, label)
                        },
                    )
                }
            }

            // 4. Custom Saved Scenes (duplicates of Horror/Docs/Wildlife excluded)
            item(key = "custom_scenes_header") {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Saved Scenes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    TextButton(
                        onClick = onOpenSystem,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Manage in System →", fontSize = 12.sp, color = ChampagneGold)
                    }
                }
            }

            if (customSavedScenes.isEmpty()) {
                item(key = "custom_scenes_empty") {
                    Surface(
                        onClick = onOpenSystem,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianHairline),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "No custom snapshots yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Open System → Snapshot Current Lights to capture a custom room look.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("›", style = MaterialTheme.typography.headlineSmall, color = ChampagneGold)
                        }
                    }
                }
            } else {
                val sceneRows = customSavedScenes.chunked(2)
                items(sceneRows, key = { row -> row.joinToString("_") { it.id } }) { rowScenes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowScenes.forEach { scene ->
                            val spotPreset = SpotlightPreset.fromKey(scene.spotlightState?.activeColorKey)
                            val accent = spotPreset?.let { Color(it.swatchHex) } ?: ChampagneGold
                            val isActivating = activatingSceneId == scene.id
                            Surface(
                                onClick = { activateCustomScene(scene) },
                                enabled = activatingSceneId == null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(18.dp),
                                color = ObsidianSurface,
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(11.dp)
                                                .clip(CircleShape)
                                                .background(accent),
                                        )
                                        if (isActivating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = accent,
                                            )
                                        } else {
                                            Text("▶", fontSize = 11.sp, color = accent)
                                        }
                                    }
                                    Text(
                                        text = scene.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = scene.subtitle(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (rowScenes.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    editingBrothersPreset?.let { preset ->
        val currentMapping = brothersMappings[preset.key]
        TuyaSceneMappingEditorDialog(
            title = "Map Brothers ${preset.label}",
            namePlaceholder = preset.sceneHint,
            initialHomeId = currentMapping?.tuyaHomeId.orEmpty(),
            initialSceneId = currentMapping?.tuyaSceneId.orEmpty(),
            initialSceneName = currentMapping?.tuyaSceneName.orEmpty(),
            isCurrentlyMapped = currentMapping?.isMapped == true,
            discoveredScenes = syncedTuyaScenes,
            isSyncingScenes = isSyncingScenes,
            onSyncScenes = ::syncScenesForMapping,
            onDismiss = { editingBrothersPreset = null },
            onSave = { homeId, sceneId, sceneName ->
                LightingSceneStore.saveBrothersMapping(context, preset, homeId, sceneId, sceneName)
                statusBanner = if (sceneId.isBlank()) {
                    "Cleared mapping for Brothers ${preset.label}."
                } else {
                    "Mapped Brothers ${preset.label} → ${sceneName.ifBlank { sceneId }}."
                }
                editingBrothersPreset = null
            },
        )
    }
}

internal val RainbowFadeBrush = Brush.sweepGradient(
    colors = listOf(
        Color(0xFFE24C4B),
        Color(0xFFFF8A2B),
        Color(0xFFFACC15),
        Color(0xFF22C55E),
        Color(0xFF06B6D4),
        Color(0xFF3B82F6),
        Color(0xFFA855F7),
        Color(0xFFEC4899),
        Color(0xFFE24C4B),
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactSpotlightStripCard(
    shadowState: SpotlightShadowState,
    dynamicColors: List<DynamicSpotlightSceneOption>,
    busyKey: String?,
    onSelectPreset: (SpotlightPreset) -> Unit,
    onSelectDynamicColor: (DynamicSpotlightSceneOption) -> Unit,
) {
    val activeSwatch = Color(LightingSceneStore.swatchHexForShadowState(shadowState))
    val isFadeShadow = shadowState.activeColorKey == SpotlightPreset.FADE.key
    val shadowText = if (shadowState.tuyaSceneName.isNotBlank()) {
        "${shadowState.activeColorLabel} (${shadowState.tuyaSceneName})"
    } else {
        shadowState.activeColorLabel
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, activeSwatch.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Tuya IR Spotlights",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .then(
                                if (isFadeShadow) Modifier.background(RainbowFadeBrush)
                                else Modifier.background(activeSwatch)
                            ),
                    )
                    Text(
                        text = shadowText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = activeSwatch,
                        softWrap = false,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Prominent full-width Power ON (spots on) / Power OFF (spots off) row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(SpotlightPreset.ON, SpotlightPreset.OFF).forEach { preset ->
                    val isOnBtn = preset == SpotlightPreset.ON
                    val selected = if (isOnBtn) shadowState.isOn else !shadowState.isOn
                    val busy = busyKey == preset.key
                    val pillBg by animateColorAsState(
                        targetValue = when {
                            isOnBtn && selected -> ChampagneGold
                            !isOnBtn && selected -> Color(0xFF331B1C)
                            else -> ObsidianSurfaceElevated
                        },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "spotPowerBg_${preset.key}",
                    )
                    val pillBorder by animateColorAsState(
                        targetValue = when {
                            isOnBtn && selected -> ChampagneGold
                            !isOnBtn && selected -> Color(0xFFE24C4B)
                            else -> ObsidianHairline
                        },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "spotPowerBorder_${preset.key}",
                    )
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .clickable(enabled = busyKey == null) { onSelectPreset(preset) },
                        shape = RoundedCornerShape(13.dp),
                        color = pillBg,
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, pillBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 11.dp, horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = if (isOnBtn && selected) ObsidianBg else ChampagneGold,
                                )
                            } else {
                                Text(
                                    text = if (isOnBtn) "⏻ Power ON" else "☾ Power OFF",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isOnBtn && selected -> ObsidianBg
                                        !isOnBtn && selected -> Color(0xFFFFB4AB)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Dynamic Wrapping FlowRow of all synced `spots <colour>` scenes (no truncation)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (dynamicColors.isNotEmpty()) {
                    dynamicColors.forEach { option ->
                        val swatch = Color(option.swatchHex)
                        val selected = shadowState.tuyaSceneId == option.tuyaSceneId ||
                            (shadowState.activeColorKey == option.colorKey && shadowState.activeColorLabel.equals(option.label, ignoreCase = true))
                        val busy = busyKey == option.tuyaSceneId
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) swatch.copy(alpha = 0.24f) else ObsidianSurfaceElevated,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "dynSpotBg_${option.tuyaSceneId}",
                        )
                        val pillBorder by animateColorAsState(
                            targetValue = if (selected) swatch else ObsidianHairline,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "dynSpotBorder_${option.tuyaSceneId}",
                        )

                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = busyKey == null) { onSelectDynamicColor(option) },
                            shape = RoundedCornerShape(999.dp),
                            color = pillBg,
                            border = BorderStroke(if (selected) 1.5.dp else 1.dp, pillBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        strokeWidth = 1.8.dp,
                                        color = swatch,
                                    )
                                } else if (option.isRainbowEffect) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(RainbowFadeBrush),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                    )
                                }
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                } else {
                    SpotlightPreset.COLOR_PRESETS.forEach { preset ->
                        val swatch = Color(preset.swatchHex)
                        val selected = shadowState.activeColorKey == preset.key
                        val busy = busyKey == preset.key
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) swatch.copy(alpha = 0.24f) else ObsidianSurfaceElevated,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "spotBg_${preset.key}",
                        )
                        val pillBorder by animateColorAsState(
                            targetValue = if (selected) swatch else ObsidianHairline,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "spotBorder_${preset.key}",
                        )

                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = busyKey == null) { onSelectPreset(preset) },
                            shape = RoundedCornerShape(999.dp),
                            color = pillBg,
                            border = BorderStroke(if (selected) 1.5.dp else 1.dp, pillBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        strokeWidth = 1.8.dp,
                                        color = swatch,
                                    )
                                } else if (preset.isRainbowEffect) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(RainbowFadeBrush),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                    )
                                }
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactBrothersStripCard(
    shadowState: BrothersShadowState,
    mappings: Map<String, SpotlightSceneMapping>,
    busyPresetKey: String?,
    onSelectPreset: (BrothersPreset) -> Unit,
    onEditMapping: (BrothersPreset) -> Unit,
) {
    var showMapping by rememberSaveable { mutableStateOf(false) }
    val mappedCount = BrothersPreset.entries.count { mappings[it.key]?.isMapped == true }
    val activeSwatch = BrothersPreset.fromKey(shadowState.activeKey)
        ?.let { Color(it.swatchHex) }
        ?: ChampagneGold

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, activeSwatch.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Brothers",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(activeSwatch),
                        )
                        Text(
                            text = shadowState.activeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = activeSwatch,
                            softWrap = false,
                            maxLines = 1,
                        )
                    }
                }

                Surface(
                    onClick = { showMapping = !showMapping },
                    shape = RoundedCornerShape(999.dp),
                    color = if (showMapping) ChampagneGold else ObsidianSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (showMapping) ChampagneGold else ChampagneGold.copy(alpha = 0.5f),
                    ),
                ) {
                    Text(
                        text = if (showMapping) "Hide Map" else "Map ($mappedCount/${BrothersPreset.entries.size})",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (showMapping) ObsidianBg else ChampagneGold,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }

            // Prominent full-width Power ON / Power OFF row matching Spotlights
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(BrothersPreset.ON, BrothersPreset.OFF).forEach { preset ->
                    val isOnBtn = preset == BrothersPreset.ON
                    val selected = if (isOnBtn) shadowState.isOn else !shadowState.isOn
                    val busy = busyPresetKey == preset.key
                    val pillBg by animateColorAsState(
                        targetValue = when {
                            isOnBtn && selected -> ChampagneGold
                            !isOnBtn && selected -> Color(0xFF331B1C)
                            else -> ObsidianSurfaceElevated
                        },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "brothersPowerBg_${preset.key}",
                    )
                    val pillBorder by animateColorAsState(
                        targetValue = when {
                            isOnBtn && selected -> ChampagneGold
                            !isOnBtn && selected -> Color(0xFFE24C4B)
                            else -> ObsidianHairline
                        },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "brothersPowerBorder_${preset.key}",
                    )
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .clickable(enabled = busyPresetKey == null) { onSelectPreset(preset) },
                        shape = RoundedCornerShape(13.dp),
                        color = pillBg,
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, pillBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 11.dp, horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = if (isOnBtn && selected) ObsidianBg else ChampagneGold,
                                )
                            } else {
                                Text(
                                    text = if (isOnBtn) "⏻ Power ON" else "☾ Power OFF",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isOnBtn && selected -> ObsidianBg
                                        !isOnBtn && selected -> Color(0xFFFFB4AB)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Secondary controls row: Day | Night | Colour+
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrothersPreset.MODE_PRESETS.forEach { preset ->
                    val swatch = Color(preset.swatchHex)
                    val selected = shadowState.activeKey == preset.key
                    val busy = busyPresetKey == preset.key
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) swatch.copy(alpha = 0.24f) else ObsidianSurfaceElevated,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "brothersModeBg_${preset.key}",
                    )
                    val pillBorder by animateColorAsState(
                        targetValue = if (selected) swatch else ObsidianHairline,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "brothersModeBorder_${preset.key}",
                    )
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = busyPresetKey == null) { onSelectPreset(preset) },
                        shape = RoundedCornerShape(12.dp),
                        color = pillBg,
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, pillBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp, horizontal = 6.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.8.dp,
                                    color = swatch,
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(swatch),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = preset.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showMapping) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = ObsidianHairline)
                    BrothersPreset.entries.forEach { preset ->
                        val mapping = mappings[preset.key]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onEditMapping(preset) }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.swatchHex)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Brothers ${preset.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (mapping != null && mapping.isMapped) {
                                        val label = mapping.tuyaSceneName.ifBlank { mapping.tuyaSceneId }
                                        "$label (${mapping.tuyaSceneId.take(12)})"
                                    } else {
                                        "Not mapped — tap to assign"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (mapping?.isMapped == true) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Edit ›",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChampagneGold,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TactileBulbSliderCard(
    bulbKey: String,
    name: String,
    subtitle: String,
    isOn: Boolean,
    isOnline: Boolean,
    isBusy: Boolean,
    supportsBrightness: Boolean,
    supportsRgb: Boolean,
    brightnessPercent: Int,
    isColourMode: Boolean,
    currentHue: Int,
    currentSaturation: Int,
    accentColor: Color,
    onToggle: (Boolean) -> Unit,
    onBrightnessCommit: (Int) -> Unit,
    onWarmWhiteClick: (brightnessPercent: Int) -> Unit,
    onColorCommit: (hue: Int, saturation: Int, label: String, colorHex: Long) -> Unit,
) {
    var sliderVal by remember(bulbKey, brightnessPercent) {
        mutableFloatStateOf(brightnessPercent.coerceIn(1, 100).toFloat())
    }
    var hueSlider by remember(bulbKey, currentHue) {
        mutableFloatStateOf(currentHue.coerceIn(0, 360).toFloat())
    }
    var satSlider by remember(bulbKey, currentSaturation) {
        mutableFloatStateOf((currentSaturation.coerceIn(0, 1000) / 10f))
    }
    var hsvExpanded by rememberSaveable(bulbKey) { mutableStateOf(false) }

    val displayPct = sliderVal.roundToInt().coerceIn(1, 100)
    val displayHue = hueSlider.roundToInt().coerceIn(0, 360)
    val displaySatPct = satSlider.roundToInt().coerceIn(0, 100)
    val liveHsvColor = remember(displayHue, displaySatPct) {
        hsvToComposeColor(displayHue, displaySatPct * 10)
    }

    val effectiveAccent = if (hsvExpanded) liveHsvColor else accentColor

    val borderColor by animateColorAsState(
        targetValue = if (isOn) effectiveAccent.copy(alpha = 0.58f) else ObsidianHairline,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "bulbBorder_$bulbKey",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isOn) 1.4.dp else 1.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "bulbBorderW_$bulbKey",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isOn) effectiveAccent.copy(alpha = 0.22f) else ObsidianSurfaceElevated
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isOn) "☀" else "☾",
                        fontSize = 16.sp,
                        color = if (isOn) effectiveAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isOnline) OnlineGreen else OfflineMuted),
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = ChampagneGold,
                    )
                } else {
                    Switch(
                        checked = isOn,
                        onCheckedChange = onToggle,
                    )
                }
            }

            if (supportsBrightness) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Slider(
                        value = sliderVal,
                        onValueChange = { sliderVal = it },
                        onValueChangeFinished = { onBrightnessCommit(displayPct) },
                        valueRange = 1f..100f,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = if (isOn) effectiveAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            activeTrackColor = if (isOn) effectiveAccent else MaterialTheme.colorScheme.outline,
                            inactiveTrackColor = ObsidianSurfaceElevated,
                        ),
                    )
                    Text(
                        text = "$displayPct%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isOn) effectiveAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }

            // Per-bulb compact colour swatches (Warm White, Red, Orange, Green, Cyan, Blue, Purple, Pink) + HSV toggle
            if (supportsRgb) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PER_BULB_COLOR_SWATCHES.forEach { swatch ->
                            val swatchColor = Color(swatch.colorHex)
                            val isSelected = if (swatch.isWarmWhite) {
                                isOn && !isColourMode
                            } else {
                                isOn && isColourMode && kotlin.math.abs(displayHue - swatch.hue) <= 14
                            }
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (isSelected) 2.2.dp else 1.dp,
                                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.18f),
                                        shape = CircleShape,
                                    )
                                    .clickable(enabled = !isBusy) {
                                        if (swatch.isWarmWhite) {
                                            onWarmWhiteClick(displayPct)
                                        } else {
                                            hueSlider = swatch.hue.toFloat()
                                            satSlider = (swatch.saturation / 10f)
                                            onColorCommit(
                                                swatch.hue,
                                                swatch.saturation,
                                                swatch.label,
                                                swatch.colorHex,
                                            )
                                        }
                                    },
                            )
                        }
                    }

                    Surface(
                        onClick = { hsvExpanded = !hsvExpanded },
                        shape = RoundedCornerShape(999.dp),
                        color = if (hsvExpanded) effectiveAccent.copy(alpha = 0.2f) else ObsidianSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (hsvExpanded) effectiveAccent else ObsidianHairline,
                        ),
                    ) {
                        Text(
                            text = if (hsvExpanded) "HSV ▴" else "HSV ▾",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (hsvExpanded) effectiveAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            softWrap = false,
                            maxLines = 1,
                        )
                    }
                }

                AnimatedVisibility(visible = hsvExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HorizontalDivider(color = ObsidianHairline)

                        // Hue Spectrum Bar + Slider
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(liveHsvColor)
                                        .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                                )
                                Text(
                                    text = "Hue",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "$displayHue°",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = liveHsvColor,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xFFFF0000),
                                            Color(0xFFFFFF00),
                                            Color(0xFF00FF00),
                                            Color(0xFF00FFFF),
                                            Color(0xFF0000FF),
                                            Color(0xFFFF00FF),
                                            Color(0xFFFF0000),
                                        )
                                    )
                                ),
                        )
                        Slider(
                            value = hueSlider,
                            onValueChange = { hueSlider = it },
                            onValueChangeFinished = {
                                val sat1000 = (displaySatPct * 10).coerceIn(0, 1000)
                                val argb = liveHsvColor.toArgb().toLong() and 0xFFFFFFFFL
                                onColorCommit(displayHue, sat1000, "Hue $displayHue°", argb)
                            },
                            valueRange = 0f..360f,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = SliderDefaults.colors(
                                thumbColor = liveHsvColor,
                                activeTrackColor = liveHsvColor,
                                inactiveTrackColor = ObsidianSurfaceElevated,
                            ),
                        )

                        // Saturation Slider
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Saturation",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "$displaySatPct%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = liveHsvColor,
                            )
                        }
                        Slider(
                            value = satSlider,
                            onValueChange = { satSlider = it },
                            onValueChangeFinished = {
                                val sat1000 = (displaySatPct * 10).coerceIn(0, 1000)
                                val argb = liveHsvColor.toArgb().toLong() and 0xFFFFFFFFL
                                onColorCommit(displayHue, sat1000, "Hue $displayHue° ($displaySatPct%)", argb)
                            },
                            valueRange = 0f..100f,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = SliderDefaults.colors(
                                thumbColor = liveHsvColor,
                                activeTrackColor = liveHsvColor,
                                inactiveTrackColor = ObsidianSurfaceElevated,
                            ),
                        )
                    }
                }
            }
        }
    }
}
