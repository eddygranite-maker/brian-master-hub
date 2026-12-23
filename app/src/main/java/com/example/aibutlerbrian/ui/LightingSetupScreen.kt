package com.example.aibutlerbrian.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.cinema.CinemaModeCard
import com.example.aibutlerbrian.lepro.LeproCredentials
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.AutomationTargetScope
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.BrothersShadowState
import com.example.aibutlerbrian.lighting.CapturedLightingSnapshot
import com.example.aibutlerbrian.lighting.DynamicSpotlightSceneOption
import com.example.aibutlerbrian.lighting.LightingAutomation
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SmartTriggerConfig
import com.example.aibutlerbrian.lighting.SmartTriggerManager
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.lighting.SpotlightSceneMapping
import com.example.aibutlerbrian.lighting.SpotlightShadowState
import com.example.aibutlerbrian.macros.CinemaMacroConfig
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.CinemaSpotlightMode
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCredentials
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.voice.GeminiLiveTools
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class RgbQuickSwatch(
    val label: String,
    val hue: Int,
    val color: Color,
)

private val rgbQuickSwatches = listOf(
    RgbQuickSwatch("Red", 0, Color(0xFFE24C4B)),
    RgbQuickSwatch("Amber", 32, Color(0xFFFFA726)),
    RgbQuickSwatch("Green", 120, Color(0xFF22C55E)),
    RgbQuickSwatch("Cyan", 185, Color(0xFF06B6D4)),
    RgbQuickSwatch("Blue", 240, Color(0xFF3B82F6)),
    RgbQuickSwatch("Purple", 280, Color(0xFFA855F7)),
    RgbQuickSwatch("Pink", 325, Color(0xFFEC4899)),
)

/**
 * Page 3: Lighting Setup (Full Control & Scene Builder).
 * - Live Manual Controls (power, brightness, colour temp, RGB) for all smart bulbs.
 * - Tuya IR Spotlight Controls with local Shadow State.
 * - "Snapshot Current Lights" Builder (capability-filtered smart bulb state + offline flags + IR shadow state).
 * - Scene Management (Run, Rename, Update/Overwrite, Delete).
 * - Tuya Scene ID Mapping & Future Lighting/Automation Config Area.
 */
@Composable
internal fun LightingSetupScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenStreaming: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedScenes by LightingSceneStore.scenes.collectAsState()
    val spotlightShadow by LightingSceneStore.spotlightShadowState.collectAsState()
    val spotlightMappings by LightingSceneStore.spotlightMappings.collectAsState()
    val brothersShadow by LightingSceneStore.brothersShadowState.collectAsState()
    val brothersMappings by LightingSceneStore.brothersMappings.collectAsState()
    val syncedTuyaScenes by LightingSceneStore.syncedTuyaScenes.collectAsState()

    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var tuyaRoomAssignments by remember { mutableStateOf(TuyaPrefs.loadRoomAssignments(context)) }
    var leproRoomAssignments by remember { mutableStateOf(LeproPrefs.loadRoomAssignments(context)) }

    var roomFilterKey by rememberSaveable { mutableStateOf("all") }
    var tuyaBulbs by remember { mutableStateOf<List<TuyaDevice>>(emptyList()) }
    var leproBulbs by remember { mutableStateOf<List<LeproDevice>>(emptyList()) }
    val discoveredTuyaScenes = syncedTuyaScenes
    val dynamicSpotlightColors = remember(discoveredTuyaScenes) {
        LightingSceneStore.extractDynamicSpotlightColors(discoveredTuyaScenes)
    }

    var isRefreshing by remember { mutableStateOf(false) }
    var isSyncingTuyaScenes by remember { mutableStateOf(false) }
    var isSnapshotting by remember { mutableStateOf(false) }
    var busyTuyaDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busyLeproDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busySpotlightPresetKey by remember { mutableStateOf<String?>(null) }
    var busyBrothersPresetKey by remember { mutableStateOf<String?>(null) }
    var busySceneId by remember { mutableStateOf<String?>(null) }

    var pendingSnapshot by remember { mutableStateOf<CapturedLightingSnapshot?>(null) }
    var sceneNameInput by remember { mutableStateOf("") }
    var renamingScene by remember { mutableStateOf<SavedLightingScene?>(null) }
    var editingMappingPreset by remember { mutableStateOf<SpotlightPreset?>(null) }
    var editingBrothersPreset by remember { mutableStateOf<BrothersPreset?>(null) }
    var tvGuideMapping by remember { mutableStateOf(loadTvGuideSceneMapping(context)) }
    var editingTvGuideMapping by remember { mutableStateOf(false) }

    var showTuyaSettingsDialog by remember { mutableStateOf(false) }
    var showLeproSettingsDialog by remember { mutableStateOf(false) }

    var automations by remember { mutableStateOf(LightingAutomationManager.loadAutomations(context)) }
    var editingAutomation by remember { mutableStateOf<LightingAutomation?>(null) }
    var isCreatingNewAutomation by remember { mutableStateOf(false) }
    var runningAutomationId by remember { mutableStateOf<String?>(null) }
    var cinemaMacroConfig by remember { mutableStateOf(MacroPrefs.loadCinemaConfig(context)) }
    var smartTriggerConfig by remember { mutableStateOf(SmartTriggerManager.loadConfig(context)) }
    var runningSmartTrigger by remember { mutableStateOf<String?>(null) }

    var inlineError by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val anyConfigured = tuyaCredentials.isConfigured || leproCredentials.isConfigured
    val smartTuyaBulbs = remember(tuyaBulbs) {
        tuyaBulbs.filter { !it.usesInfraredApi && !it.isIrLightDevice }
    }

    val filteredTuyaBulbs = remember(smartTuyaBulbs, tuyaRoomAssignments, roomFilterKey) {
        val roomFilter = LightingRoom.fromKey(roomFilterKey)
        if (roomFilter == null) {
            smartTuyaBulbs
        } else {
            smartTuyaBulbs.filter { device ->
                TuyaPrefs.resolveRoom(
                    assignments = tuyaRoomAssignments,
                    itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                    itemName = device.name,
                ) == roomFilter
            }
        }
    }

    val filteredLeproBulbs = remember(leproBulbs, leproRoomAssignments, roomFilterKey) {
        val roomFilter = LightingRoom.fromKey(roomFilterKey)
        if (roomFilter == null) {
            leproBulbs
        } else {
            leproBulbs.filter { device ->
                LeproPrefs.resolveRoom(
                    assignments = leproRoomAssignments,
                    itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                    itemName = device.name,
                ) == roomFilter
            }
        }
    }

    fun refreshAll(
        tuyaCreds: TuyaCredentials = tuyaCredentials,
        leproCreds: LeproCredentials = leproCredentials,
    ) {
        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            tuyaBulbs = emptyList()
            leproBulbs = emptyList()
            return
        }
        scope.launch {
            isRefreshing = true
            inlineError = null
            try {
                val (tuyaResult, leproResult, scenesResult) = coroutineScope {
                    val tuyaDeferred: Deferred<Result<List<TuyaDevice>>>? = if (tuyaCreds.isConfigured) {
                        async<Result<List<TuyaDevice>>> {
                            runCatching {
                                sharedTuyaClient.getUserDevices(
                                    credentials = tuyaCreds,
                                    refreshStatuses = true,
                                    fetchFunctions = true,
                                )
                            }
                        }
                    } else {
                        null
                    }
                    val leproDeferred: Deferred<Result<List<LeproDevice>>>? = if (leproCreds.isConfigured) {
                        async<Result<List<LeproDevice>>> {
                            runCatching {
                                sharedLeproClient.getDevices(
                                    context = context,
                                    credentials = leproCreds,
                                    queryLiveStates = true,
                                )
                            }
                        }
                    } else {
                        null
                    }
                    val tuyaScenesDeferred: Deferred<Result<List<TuyaScene>>>? = if (tuyaCreds.isConfigured) {
                        async<Result<List<TuyaScene>>> {
                            runCatching { sharedTuyaClient.getUserScenes(tuyaCreds) }
                        }
                    } else {
                        null
                    }
                    Triple(
                        tuyaDeferred?.await(),
                        leproDeferred?.await(),
                        tuyaScenesDeferred?.await(),
                    )
                }

                val errors = mutableListOf<String>()
                tuyaResult?.onSuccess { all ->
                    tuyaBulbs = all.filter { it.isControllableLight }
                }?.onFailure { errors.add(formatTuyaError("Tuya", it)) }

                leproResult?.onSuccess { list ->
                    leproBulbs = list
                }?.onFailure { errors.add(formatLeproError("Lepro+", it)) }

                scenesResult?.onSuccess { scenes ->
                    LightingSceneStore.updateSyncedTuyaScenes(context, scenes)
                    LightingSceneStore.autoMatchSpotlightScenes(context, scenes, overwriteExisting = false)
                    LightingSceneStore.autoMatchBrothersScenes(context, scenes, overwriteExisting = false)
                    TvRemoteManager.autoMatchTvGuideScene(context, scenes, overwriteExisting = false)
                    tvGuideMapping = loadTvGuideSceneMapping(context)
                }

                if (errors.isNotEmpty()) {
                    inlineError = errors.joinToString("\n\n")
                }
            } finally {
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        LightingSceneStore.ensureLoaded(context)
        LightingAutomationManager.syncAllSchedules(context)
        refreshAll()
    }

    fun syncTuyaTapToRunScenes(overwriteExisting: Boolean = false) {
        if (!tuyaCredentials.isConfigured) {
            showTuyaSettingsDialog = true
            return
        }
        scope.launch {
            isSyncingTuyaScenes = true
            inlineError = null
            try {
                val scenes = sharedTuyaClient.getUserScenes(tuyaCredentials)
                LightingSceneStore.updateSyncedTuyaScenes(context, scenes)
                val matched = LightingSceneStore.autoMatchSpotlightScenes(
                    context = context,
                    discoveredScenes = scenes,
                    overwriteExisting = overwriteExisting,
                )
                val matchedBrothers = LightingSceneStore.autoMatchBrothersScenes(
                    context = context,
                    discoveredScenes = scenes,
                    overwriteExisting = overwriteExisting,
                )
                val matchedTvGuide = TvRemoteManager.autoMatchTvGuideScene(
                    context = context,
                    discoveredScenes = scenes,
                    overwriteExisting = overwriteExisting,
                )
                tvGuideMapping = loadTvGuideSceneMapping(context)
                val tvGuideSuffix = if (matchedTvGuide?.isMapped == true) {
                    ", TV Guide → ${matchedTvGuide.tuyaSceneName.ifBlank { matchedTvGuide.tuyaSceneId }}"
                } else {
                    ""
                }
                statusBanner = "Synced ${scenes.size} Tuya Tap-to-Run scenes ($matched spot, $matchedBrothers Brothers auto-mapped$tvGuideSuffix)."
            } catch (e: Exception) {
                inlineError = formatTuyaError("Sync Tuya Scenes", e)
            } finally {
                isSyncingTuyaScenes = false
            }
        }
    }

    fun triggerSpotlightPreset(preset: SpotlightPreset) {
        if (busySpotlightPresetKey != null) return
        scope.launch {
            busySpotlightPresetKey = preset.key
            inlineError = null
            statusBanner = null
            try {
                val res = LightingSceneStore.triggerSpotlightPreset(
                    context = context,
                    preset = preset,
                    preloadedScenes = discoveredTuyaScenes,
                )
                res.onSuccess { msg ->
                    statusBanner = msg
                }.onFailure { err ->
                    inlineError = err.message ?: "Could not trigger spotlight Tap-to-Run scene."
                    if (spotlightMappings[preset.key]?.isMapped != true) {
                        editingMappingPreset = preset
                    }
                }
            } finally {
                busySpotlightPresetKey = null
            }
        }
    }

    fun triggerDynamicSpotlightScene(option: DynamicSpotlightSceneOption) {
        if (busySpotlightPresetKey != null) return
        scope.launch {
            busySpotlightPresetKey = option.tuyaSceneId
            inlineError = null
            statusBanner = null
            try {
                val res = LightingSceneStore.triggerDynamicSpotlightScene(context, option)
                res.onSuccess { msg -> statusBanner = msg }
                    .onFailure { err -> inlineError = err.message ?: "Could not trigger spotlight scene." }
            } finally {
                busySpotlightPresetKey = null
            }
        }
    }

    fun triggerBrothersPreset(preset: BrothersPreset) {
        if (busyBrothersPresetKey != null) return
        scope.launch {
            busyBrothersPresetKey = preset.key
            inlineError = null
            statusBanner = null
            try {
                val res = LightingSceneStore.triggerBrothersPreset(
                    context = context,
                    preset = preset,
                    preloadedScenes = discoveredTuyaScenes,
                )
                res.onSuccess { msg ->
                    statusBanner = msg
                }.onFailure { err ->
                    inlineError = err.message ?: "Could not trigger Brothers Tap-to-Run scene."
                    if (brothersMappings[preset.key]?.isMapped != true) {
                        editingBrothersPreset = preset
                    }
                }
            } finally {
                busyBrothersPresetKey = null
            }
        }
    }

    fun captureSnapshotNow() {
        if (isSnapshotting) return
        scope.launch {
            isSnapshotting = true
            inlineError = null
            statusBanner = null
            try {
                val snapshot = LightingSceneStore.captureLiveSnapshot(context)
                pendingSnapshot = snapshot
                statusBanner = snapshot.previewSummary()
                if (snapshot.warnings.isNotEmpty()) {
                    inlineError = snapshot.warnings.joinToString("\n")
                }
            } finally {
                isSnapshotting = false
            }
        }
    }

    fun savePendingOrCaptureScene() {
        val cleanedName = sceneNameInput.trim()
        if (cleanedName.isEmpty()) {
            inlineError = "Enter a scene name before saving."
            return
        }
        scope.launch {
            isSnapshotting = true
            inlineError = null
            try {
                val snapshot = pendingSnapshot ?: LightingSceneStore.captureLiveSnapshot(context)
                val saved = LightingSceneStore.saveSceneFromSnapshot(
                    context = context,
                    name = cleanedName,
                    snapshot = snapshot,
                )
                pendingSnapshot = null
                sceneNameInput = ""
                statusBanner = "Saved scene '${saved.name}' — now available on the Lighting page."
            } finally {
                isSnapshotting = false
            }
        }
    }

    fun overwriteSceneWithCurrentLights(scene: SavedLightingScene) {
        if (busySceneId != null) return
        scope.launch {
            busySceneId = scene.id
            inlineError = null
            try {
                val snapshot = LightingSceneStore.captureLiveSnapshot(context)
                LightingSceneStore.saveSceneFromSnapshot(
                    context = context,
                    name = scene.name,
                    snapshot = snapshot,
                    existingId = scene.id,
                )
                statusBanner = "Updated '${scene.name}' — ${snapshot.previewSummary()}"
            } finally {
                busySceneId = null
            }
        }
    }

    fun runSavedScene(scene: SavedLightingScene) {
        if (busySceneId != null) return
        scope.launch {
            busySceneId = scene.id
            inlineError = null
            try {
                val outcome = LightingSceneStore.activateScene(context, scene)
                if (outcome.success) {
                    statusBanner = outcome.summary
                    refreshAll()
                } else {
                    inlineError = outcome.summary
                }
            } finally {
                busySceneId = null
            }
        }
    }

    // ---- Tuya manual controls ----
    fun toggleTuyaBulb(device: TuyaDevice, turnOn: Boolean) {
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.toggleDevicePower(tuyaCredentials, device, turnOn)
                tuyaBulbs = tuyaBulbs.map { if (it.id == device.id) it.withUpdatedPowerState(turnOn) else it }
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyTuyaDeviceIds = busyTuyaDeviceIds - device.id
            }
        }
    }

    fun setTuyaBrightness(device: TuyaDevice, percent: Int) {
        val code = device.brightnessCode ?: return
        val raw = device.percentToRawBrightness(percent)
        val turnOnSwitch = if (!device.isOn) device.switchCode else null
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            try {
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
                    } else {
                        item
                    }
                }
                statusBanner = "${device.name} brightness → $percent%."
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyTuyaDeviceIds = busyTuyaDeviceIds - device.id
            }
        }
    }

    fun setTuyaColourTemp(device: TuyaDevice, tempPercent: Int) {
        val code = device.tempCode ?: return
        val raw = device.percentToRawTemp(tempPercent)
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.setDeviceColourTemp(
                    credentials = tuyaCredentials,
                    device = device,
                    tempPercent = tempPercent,
                    turnOn = true,
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) {
                        var updated = item.withUpdatedStatus(code, raw).withUpdatedPowerState(true)
                        if (item.hasWorkMode) updated = updated.withUpdatedStatus("work_mode", "white")
                        updated
                    } else {
                        item
                    }
                }
                statusBanner = "${device.name} colour temp → $tempPercent%."
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyTuyaDeviceIds = busyTuyaDeviceIds - device.id
            }
        }
    }

    fun setTuyaRgb(device: TuyaDevice, hue: Int, brightnessPercent: Int) {
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.setDeviceColor(
                    credentials = tuyaCredentials,
                    device = device,
                    hue = hue,
                    saturation = 1000,
                    brightnessPercent = brightnessPercent,
                    turnOn = true,
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) {
                        var updated = item.withUpdatedPowerState(true)
                        if (item.hasWorkMode) updated = updated.withUpdatedStatus("work_mode", "colour")
                        updated
                    } else {
                        item
                    }
                }
                statusBanner = "${device.name} colour → hue $hue° ($brightnessPercent%)."
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyTuyaDeviceIds = busyTuyaDeviceIds - device.id
            }
        }
    }

    // ---- Lepro+ manual controls ----
    fun toggleLeproBulb(device: LeproDevice, turnOn: Boolean) {
        scope.launch {
            busyLeproDeviceIds = busyLeproDeviceIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDevicePower(context, leproCredentials, device.id, turnOn)
                leproBulbs = leproBulbs.map { if (it.id == device.id) it.copy(isOn = turnOn, online = true) else it }
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    fun setLeproBrightness(device: LeproDevice, percent: Int) {
        val raw = LeproDevice.percentToRawBrightness(percent)
        scope.launch {
            busyLeproDeviceIds = busyLeproDeviceIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDeviceBrightness(context, leproCredentials, device.id, percent, turnOn = true)
                leproBulbs = leproBulbs.map {
                    if (it.id == device.id) it.copy(isOn = true, isColourMode = false, brightnessRaw = raw, online = true) else it
                }
                statusBanner = "${device.name} brightness → $percent%."
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    fun setLeproColourTemp(device: LeproDevice, tempPercent: Int) {
        val rawTemp = LeproDevice.percentToRawColourTemp(tempPercent)
        scope.launch {
            busyLeproDeviceIds = busyLeproDeviceIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDeviceColourTemp(
                    context = context,
                    credentials = leproCredentials,
                    deviceId = device.id,
                    tempPercent = tempPercent,
                    brightnessPercent = device.brightnessPercent,
                    turnOn = true,
                )
                leproBulbs = leproBulbs.map {
                    if (it.id == device.id) it.copy(isOn = true, isColourMode = false, colourTempRaw = rawTemp, online = true) else it
                }
                statusBanner = "${device.name} colour temp → $tempPercent%."
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    fun setLeproRgb(device: LeproDevice, hue: Int, brightnessPercent: Int) {
        val rawBright = LeproDevice.percentToRawBrightness(brightnessPercent)
        scope.launch {
            busyLeproDeviceIds = busyLeproDeviceIds + device.id
            inlineError = null
            try {
                sharedLeproClient.setDeviceColor(
                    context = context,
                    credentials = leproCredentials,
                    deviceId = device.id,
                    hue = hue,
                    saturation = 1000,
                    brightnessPercent = brightnessPercent,
                    turnOn = true,
                )
                leproBulbs = leproBulbs.map {
                    if (it.id == device.id) {
                        it.copy(
                            isOn = true,
                            isColourMode = true,
                            hue = hue,
                            saturation = 1000,
                            brightnessRaw = rawBright,
                            online = true,
                        )
                    } else {
                        it
                    }
                }
                statusBanner = "${device.name} colour → hue $hue° ($brightnessPercent%)."
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("← Back", fontSize = 12.sp, softWrap = false, maxLines = 1)
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lighting Setup",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Manual control, IR shadow state & scenes",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = { refreshAll() },
                enabled = anyConfigured && !isRefreshing,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("↻", fontSize = 16.sp)
                }
            }
        }

        if (!inlineError.isNullOrBlank()) {
            InlineErrorCard(
                title = "Setup Notice",
                message = inlineError.orEmpty(),
                onDismiss = { inlineError = null },
                onRetry = if (anyConfigured) {
                    { refreshAll() }
                } else {
                    null
                },
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (!statusBanner.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SuccessBgDark,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
                        color = SuccessTextLight,
                    )
                    TextButton(
                        onClick = { statusBanner = null },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("OK", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Tuya IR Spotlight Controls (Power ON/OFF, Dynamic Synced Colour Pills & Collapsible Scene ID Mapping)
            item(key = "spotlight_shadow_card") {
                SpotlightShadowControlCard(
                    shadowState = spotlightShadow,
                    mappings = spotlightMappings,
                    dynamicColors = dynamicSpotlightColors,
                    tvGuideMapping = tvGuideMapping,
                    discoveredSceneCount = discoveredTuyaScenes.size,
                    isSyncingScenes = isSyncingTuyaScenes,
                    busyPresetKey = busySpotlightPresetKey,
                    onPressPreset = ::triggerSpotlightPreset,
                    onPressDynamicColor = ::triggerDynamicSpotlightScene,
                    onSyncScenes = { syncTuyaTapToRunScenes(overwriteExisting = false) },
                    onEditPreset = { editingMappingPreset = it },
                    onEditTvGuide = { editingTvGuideMapping = true },
                )
            }

            // 1b. Brothers Card (Power ON/OFF + Day / Night / Colour+ + Collapsible Scene ID Mapping)
            item(key = "brothers_shadow_card") {
                BrothersSetupControlCard(
                    shadowState = brothersShadow,
                    mappings = brothersMappings,
                    discoveredSceneCount = discoveredTuyaScenes.size,
                    busyPresetKey = busyBrothersPresetKey,
                    onPressPreset = ::triggerBrothersPreset,
                    onEditPreset = { editingBrothersPreset = it },
                )
            }

            // 2. "Snapshot Current Lights" Builder
            item(key = "snapshot_builder_card") {
                SnapshotSceneBuilderCard(
                    sceneName = sceneNameInput,
                    onSceneNameChange = { sceneNameInput = it },
                    pendingSnapshot = pendingSnapshot,
                    spotlightShadow = spotlightShadow,
                    isSnapshotting = isSnapshotting,
                    onCaptureSnapshot = ::captureSnapshotNow,
                    onSaveScene = ::savePendingOrCaptureScene,
                )
            }

            // 3. Saved Scene Management (Rename, Update/Overwrite, Delete)
            item(key = "scene_management_card") {
                SceneManagementCard(
                    scenes = savedScenes,
                    busySceneId = busySceneId,
                    onRun = ::runSavedScene,
                    onRename = { renamingScene = it },
                    onOverwrite = ::overwriteSceneWithCurrentLights,
                    onDelete = { scene ->
                        LightingSceneStore.deleteScene(context, scene.id)
                        statusBanner = "Deleted scene '${scene.name}'."
                    },
                )
            }

            // 4. Live Manual Controls (Smart Bulbs — Power, Brightness, Colour Temp, RGB)
            item(key = "manual_controls_header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Live Smart Bulb Controls",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${filteredTuyaBulbs.size + filteredLeproBulbs.size} bulbs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val tabs = listOf("all" to "All", LightingRoom.LIVING_ROOM.key to "Living Room", LightingRoom.BEDROOM.key to "Bedroom")
                        tabs.forEach { (key, label) ->
                            val selected = roomFilterKey == key
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { roomFilterKey = key },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filteredTuyaBulbs.isEmpty() && filteredLeproBulbs.isEmpty()) {
                item(key = "manual_bulbs_empty") {
                    EmptySectionCard(
                        text = if (!anyConfigured) {
                            "Connect Tuya or Lepro+ below to control your smart bulbs."
                        } else {
                            "No smart bulbs in this filter. Tap ↻ above to sync live states."
                        },
                    )
                }
            } else {
                items(filteredTuyaBulbs, key = { "setup_tuya_${it.id}" }) { device ->
                    val room = TuyaPrefs.resolveRoom(
                        assignments = tuyaRoomAssignments,
                        itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                        itemName = device.name,
                    )
                    FullTuyaBulbControlCard(
                        device = device,
                        assignedRoom = room,
                        isBusy = device.id in busyTuyaDeviceIds,
                        onToggle = { toggleTuyaBulb(device, it) },
                        onBrightnessCommit = { setTuyaBrightness(device, it) },
                        onColourTempCommit = { setTuyaColourTemp(device, it) },
                        onRgbCommit = { hue, bright -> setTuyaRgb(device, hue, bright) },
                        onAssignRoom = { targetRoom ->
                            tuyaRoomAssignments = TuyaPrefs.setRoomAssignment(
                                context = context,
                                itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                                room = targetRoom,
                            )
                        },
                    )
                }

                items(filteredLeproBulbs, key = { "setup_lepro_${it.id}" }) { device ->
                    val room = LeproPrefs.resolveRoom(
                        assignments = leproRoomAssignments,
                        itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                        itemName = device.name,
                    )
                    FullLeproBulbControlCard(
                        device = device,
                        assignedRoom = room,
                        isBusy = device.id in busyLeproDeviceIds,
                        onToggle = { toggleLeproBulb(device, it) },
                        onBrightnessCommit = { setLeproBrightness(device, it) },
                        onColourTempCommit = { setLeproColourTemp(device, it) },
                        onRgbCommit = { hue, bright -> setLeproRgb(device, hue, bright) },
                        onAssignRoom = { targetRoom ->
                            leproRoomAssignments = LeproPrefs.setRoomAssignment(
                                context = context,
                                itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                                room = targetRoom,
                            )
                        },
                    )
                }
            }

            // 5. Lighting Config & Automations (Cinema Mode, Smart Triggers, Schedules, Cloud Creds)
            item(key = "config_area_header") {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Lighting Config & Automations",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            item(key = "setup_cinema_macro_card") {
                CinemaMacroSetupCard(
                    config = cinemaMacroConfig,
                    savedScenes = savedScenes,
                    onUpdateConfig = { updated ->
                        cinemaMacroConfig = MacroPrefs.saveCinemaConfig(context, updated)
                        statusBanner = "Saved Cinema Mode macro settings."
                    },
                )
            }

            item(key = "setup_smart_triggers_card") {
                SmartTriggersAutomationsCard(
                    config = smartTriggerConfig,
                    savedScenes = savedScenes,
                    runningTrigger = runningSmartTrigger,
                    onUpdateConfig = { updated ->
                        smartTriggerConfig = SmartTriggerManager.saveConfig(context, updated)
                        statusBanner = "Saved Sunset & Welcome Home automation settings."
                    },
                    onDetectCurrentWifi = {
                        val detected = SmartTriggerManager.readConnectedWifiSsid(context)
                        if (detected.isNotBlank()) {
                            smartTriggerConfig = SmartTriggerManager.saveConfig(
                                context,
                                smartTriggerConfig.copy(homeWifiSsid = detected),
                            )
                            statusBanner = "Set Home Wi-Fi SSID to '$detected'."
                        } else {
                            statusBanner = "Could not read Wi-Fi SSID automatically — type your home Wi-Fi name manually."
                        }
                    },
                    onTestSunset = {
                        if (runningSmartTrigger != null) return@SmartTriggersAutomationsCard
                        scope.launch {
                            runningSmartTrigger = "sunset"
                            inlineError = null
                            try {
                                SmartTriggerManager.refreshSunsetAndSchedule(context)
                                val summary = SmartTriggerManager.executeSunsetTrigger(context)
                                smartTriggerConfig = SmartTriggerManager.loadConfig(context)
                                statusBanner = "Sunset test: $summary"
                                refreshAll()
                            } catch (e: Exception) {
                                inlineError = e.message ?: "Sunset trigger failed."
                            } finally {
                                runningSmartTrigger = null
                            }
                        }
                    },
                    onTestWelcomeHome = {
                        if (runningSmartTrigger != null) return@SmartTriggersAutomationsCard
                        scope.launch {
                            runningSmartTrigger = "welcome"
                            inlineError = null
                            try {
                                val summary = SmartTriggerManager.executeWelcomeHomeNow(context)
                                smartTriggerConfig = SmartTriggerManager.loadConfig(context)
                                statusBanner = "Welcome Home test: $summary"
                                refreshAll()
                            } catch (e: Exception) {
                                inlineError = e.message ?: "Welcome Home trigger failed."
                            } finally {
                                runningSmartTrigger = null
                            }
                        }
                    },
                )
            }

            item(key = "setup_cinema_mode_card") {
                CinemaModeCard(
                    onOpenStreaming = onOpenStreaming,
                    onLightsChanged = { if (anyConfigured) refreshAll() },
                )
            }

            item(key = "setup_automations_card") {
                LightingAutomationsCard(
                    automations = automations,
                    runningAutomationId = runningAutomationId,
                    onToggleEnabled = { automation, enabled ->
                        automations = LightingAutomationManager.setAutomationEnabled(context, automation.id, enabled)
                        statusBanner = if (enabled) {
                            "Scheduled '${automation.name}' daily at ${automation.formattedTime()}."
                        } else {
                            "Disabled '${automation.name}'."
                        }
                    },
                    onEdit = { automation ->
                        isCreatingNewAutomation = false
                        editingAutomation = automation
                    },
                    onRunNow = { automation ->
                        if (runningAutomationId != null) return@LightingAutomationsCard
                        scope.launch {
                            runningAutomationId = automation.id
                            inlineError = null
                            try {
                                val res = LightingAutomationManager.executeAutomation(context, automation)
                                LightingAutomationManager.recordLastRunSummary(context, automation.id, res.summary)
                                automations = LightingAutomationManager.loadAutomations(context)
                                if (res.success) {
                                    statusBanner = res.summary
                                    refreshAll()
                                } else {
                                    inlineError = res.summary
                                }
                            } finally {
                                runningAutomationId = null
                            }
                        }
                    },
                    onAddNew = {
                        isCreatingNewAutomation = true
                        editingAutomation = LightingAutomation(
                            id = LightingAutomationManager.newAutomationId(),
                            name = "Evening Lights On",
                            enabled = true,
                            hour = 19,
                            minute = 30,
                            turnOn = true,
                            targetScope = AutomationTargetScope.ALL_LIGHTS,
                        )
                    },
                )
            }

            item(key = "cloud_connections_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Cloud Connections",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showTuyaSettingsDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(
                                    text = if (tuyaCredentials.isConfigured) "Tuya ✓" else "⚙ Tuya Cloud",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            OutlinedButton(
                                onClick = { showLeproSettingsDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(
                                    text = if (leproCredentials.isConfigured) "Lepro+ ✓" else "💡 Lepro+",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Dialogs ----
    renamingScene?.let { scene ->
        var draftName by remember(scene.id) { mutableStateOf(scene.name) }
        AlertDialog(
            onDismissRequest = { renamingScene = null },
            title = { Text("Rename Scene", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("Scene Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        LightingSceneStore.renameScene(context, scene.id, draftName)
                        statusBanner = "Renamed scene to '${draftName.trim()}'."
                        renamingScene = null
                    },
                    enabled = draftName.trim().isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingScene = null }) { Text("Cancel") }
            },
        )
    }

    editingMappingPreset?.let { preset ->
        SpotlightMappingEditorDialog(
            preset = preset,
            currentMapping = spotlightMappings[preset.key],
            discoveredScenes = discoveredTuyaScenes,
            isSyncingScenes = isSyncingTuyaScenes,
            onSyncScenes = { syncTuyaTapToRunScenes(overwriteExisting = false) },
            onDismiss = { editingMappingPreset = null },
            onSave = { homeId, sceneId, sceneName ->
                LightingSceneStore.saveSpotlightMapping(context, preset, homeId, sceneId, sceneName)
                statusBanner = if (sceneId.isBlank()) {
                    "Cleared Tuya Scene mapping for Spotlights ${preset.label}."
                } else {
                    "Mapped Spotlights ${preset.label} → ${sceneName.ifBlank { sceneId }}."
                }
                editingMappingPreset = null
            },
        )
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
            discoveredScenes = discoveredTuyaScenes,
            isSyncingScenes = isSyncingTuyaScenes,
            onSyncScenes = { syncTuyaTapToRunScenes(overwriteExisting = false) },
            onDismiss = { editingBrothersPreset = null },
            onSave = { homeId, sceneId, sceneName ->
                LightingSceneStore.saveBrothersMapping(context, preset, homeId, sceneId, sceneName)
                statusBanner = if (sceneId.isBlank()) {
                    "Cleared Tuya Scene mapping for Brothers ${preset.label}."
                } else {
                    "Mapped Brothers ${preset.label} → ${sceneName.ifBlank { sceneId }}."
                }
                editingBrothersPreset = null
            },
        )
    }

    if (editingTvGuideMapping) {
        TuyaSceneMappingEditorDialog(
            title = "Map TV Guide (Remote & Voice)",
            namePlaceholder = "e.g. tv guide",
            initialHomeId = tvGuideMapping.tuyaHomeId,
            initialSceneId = tvGuideMapping.tuyaSceneId,
            initialSceneName = tvGuideMapping.tuyaSceneName,
            isCurrentlyMapped = tvGuideMapping.isMapped,
            discoveredScenes = discoveredTuyaScenes,
            isSyncingScenes = isSyncingTuyaScenes,
            onSyncScenes = { syncTuyaTapToRunScenes(overwriteExisting = false) },
            onDismiss = { editingTvGuideMapping = false },
            onSave = { homeId, sceneId, sceneName ->
                tvGuideMapping = saveTvGuideSceneMapping(context, homeId, sceneId, sceneName)
                statusBanner = if (sceneId.isBlank()) {
                    "Cleared Tuya Scene mapping for TV Guide."
                } else {
                    "Mapped TV Guide → ${sceneName.ifBlank { sceneId }}."
                }
                editingTvGuideMapping = false
            },
        )
    }

    if (showTuyaSettingsDialog) {
        TuyaSettingsDialog(
            initialCredentials = tuyaCredentials,
            onDismiss = { showTuyaSettingsDialog = false },
            onSave = { accessId, accessSecret, userUid ->
                val saved = TuyaPrefs.saveCredentials(context, accessId, accessSecret, userUid)
                sharedTuyaClient.invalidateToken()
                tuyaCredentials = saved
                showTuyaSettingsDialog = false
                if (saved.isConfigured) {
                    refreshAll(tuyaCreds = saved, leproCreds = leproCredentials)
                }
            },
        )
    }

    if (showLeproSettingsDialog) {
        LeproSettingsDialog(
            initialCredentials = leproCredentials,
            onDismiss = { showLeproSettingsDialog = false },
            onSaveAndConnected = { savedCreds, discoveredDevices ->
                leproCredentials = savedCreds
                leproBulbs = discoveredDevices
                statusBanner = "Connected to Lepro+ (${discoveredDevices.size} bulb(s))."
                showLeproSettingsDialog = false
            },
        )
    }

    editingAutomation?.let { draft ->
        LightingAutomationEditorDialog(
            initialAutomation = draft,
            isNew = isCreatingNewAutomation,
            tuyaBulbs = tuyaBulbs,
            leproBulbs = leproBulbs,
            onDismiss = {
                editingAutomation = null
                isCreatingNewAutomation = false
            },
            onSave = { updated ->
                automations = LightingAutomationManager.upsertAutomation(context, updated)
                statusBanner = "Saved schedule '${updated.name}' (${updated.formattedTime()})."
                editingAutomation = null
                isCreatingNewAutomation = false
            },
            onDelete = if (!isCreatingNewAutomation) {
                {
                    automations = LightingAutomationManager.deleteAutomation(context, draft.id)
                    statusBanner = "Deleted schedule '${draft.name}'."
                    editingAutomation = null
                    isCreatingNewAutomation = false
                }
            } else {
                null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpotlightShadowControlCard(
    shadowState: SpotlightShadowState,
    mappings: Map<String, SpotlightSceneMapping>,
    dynamicColors: List<DynamicSpotlightSceneOption>,
    tvGuideMapping: TvGuideSceneMapping,
    discoveredSceneCount: Int,
    isSyncingScenes: Boolean,
    busyPresetKey: String?,
    onPressPreset: (SpotlightPreset) -> Unit,
    onPressDynamicColor: (DynamicSpotlightSceneOption) -> Unit,
    onSyncScenes: () -> Unit,
    onEditPreset: (SpotlightPreset) -> Unit,
    onEditTvGuide: () -> Unit,
) {
    var showInlineMapping by rememberSaveable { mutableStateOf(false) }
    val mappedCount = SpotlightPreset.entries.count { mappings[it.key]?.isMapped == true }
    val activeSwatchColor = Color(LightingSceneStore.swatchHexForShadowState(shadowState))
    val isFadeShadow = shadowState.activeColorKey == SpotlightPreset.FADE.key

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.2.dp, activeSwatchColor.copy(alpha = 0.65f)),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tuya IR Spotlights",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append("Shadow State: ${shadowState.activeColorLabel}")
                            if (shadowState.tuyaSceneName.isNotBlank()) {
                                append(" (${shadowState.tuyaSceneName})")
                            } else if (shadowState.tuyaSceneId.isNotBlank()) {
                                append(" (ID: ${shadowState.tuyaSceneId.take(10)})")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = activeSwatchColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .then(
                            if (isFadeShadow) Modifier.background(RainbowFadeBrush)
                            else Modifier.background(activeSwatchColor)
                        ),
                )
            }

            // Prominent full-width Power ON (spots on) / Power OFF (spots off) row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(SpotlightPreset.ON, SpotlightPreset.OFF).forEach { preset ->
                    val isOnBtn = preset == SpotlightPreset.ON
                    val isSelected = if (isOnBtn) shadowState.isOn else !shadowState.isOn
                    val isBusy = busyPresetKey == preset.key
                    val accent = if (isOnBtn) BulbOnGold else Color(0xFFE24C4B)
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = busyPresetKey == null) { onPressPreset(preset) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) accent.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = accent,
                                )
                            } else {
                                Text(
                                    text = if (isOnBtn) "⏻ Power ON" else "☾ Power OFF",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Wrapping FlowRow of all dynamically detected `spots <colour>` synced Tuya scenes (no truncation)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (dynamicColors.isNotEmpty()) {
                    dynamicColors.forEach { option ->
                        val isSelected = shadowState.tuyaSceneId == option.tuyaSceneId ||
                            (shadowState.activeColorKey == option.colorKey && shadowState.activeColorLabel.equals(option.label, ignoreCase = true))
                        val isBusy = busyPresetKey == option.tuyaSceneId
                        val swatchColor = Color(option.swatchHex)
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = busyPresetKey == null) { onPressDynamicColor(option) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSelected) {
                                swatchColor.copy(alpha = 0.24f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) swatchColor else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = swatchColor,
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
                                            .background(swatchColor),
                                    )
                                }
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                } else {
                    SpotlightPreset.COLOR_PRESETS.forEach { preset ->
                        val isSelected = shadowState.activeColorKey == preset.key
                        val isBusy = busyPresetKey == preset.key
                        val isMapped = mappings[preset.key]?.isMapped == true
                        val swatchColor = Color(preset.swatchHex)
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = busyPresetKey == null) { onPressPreset(preset) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSelected) {
                                swatchColor.copy(alpha = 0.24f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) swatchColor else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = swatchColor,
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
                                            .background(swatchColor),
                                    )
                                }
                                Text(
                                    text = if (isMapped) "${preset.label} ✓" else preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Sync Tuya Tap-to-Run Scenes + quick mapping toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSyncScenes,
                    enabled = !isSyncingScenes,
                    modifier = Modifier.weight(1.25f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    if (isSyncingScenes) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing…", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            text = if (discoveredSceneCount > 0) {
                                "Sync Tuya Scenes ($discoveredSceneCount)"
                            } else {
                                "Sync Tuya Scenes"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(
                    onClick = { showInlineMapping = !showInlineMapping },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (showInlineMapping) "Hide Map" else "Map ($mappedCount/${SpotlightPreset.entries.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            AnimatedVisibility(visible = showInlineMapping) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Tuya Spotlight Scene ID Mapping",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (discoveredSceneCount > 0) {
                                "$discoveredSceneCount Tuya Tap-to-Run scenes loaded • Tap a row to edit"
                            } else {
                                "Map each spotlight colour button to its Tuya Tap-to-Run Scene ID"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    SpotlightPreset.entries.forEach { preset ->
                        val mapping = mappings[preset.key]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onEditPreset(preset) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.swatchHex)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (mapping != null && mapping.isMapped) {
                                        val label = mapping.tuyaSceneName.ifBlank { mapping.tuyaSceneId }
                                        "$label (${mapping.tuyaSceneId.take(12)})"
                                    } else {
                                        "Not mapped — tap to pick or enter Scene ID"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (mapping?.isMapped == true) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Edit ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onEditTvGuide)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "📺",
                            fontSize = 14.sp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "TV Guide (Remote & Voice)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (tvGuideMapping.isMapped) {
                                    val label = tvGuideMapping.tuyaSceneName.ifBlank { tvGuideMapping.tuyaSceneId }
                                    "$label (${tvGuideMapping.tuyaSceneId.take(12)})"
                                } else {
                                    "Auto-matches 'tv guide' — tap to pick scene"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tvGuideMapping.isMapped) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "Edit ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrothersSetupControlCard(
    shadowState: BrothersShadowState,
    mappings: Map<String, SpotlightSceneMapping>,
    discoveredSceneCount: Int,
    busyPresetKey: String?,
    onPressPreset: (BrothersPreset) -> Unit,
    onEditPreset: (BrothersPreset) -> Unit,
) {
    var showInlineMapping by rememberSaveable { mutableStateOf(false) }
    val mappedCount = BrothersPreset.entries.count { mappings[it.key]?.isMapped == true }
    val activeSwatchColor = BrothersPreset.fromKey(shadowState.activeKey)
        ?.let { Color(it.swatchHex) }
        ?: BulbOnGold

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.2.dp, activeSwatchColor.copy(alpha = 0.65f)),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Brothers",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append("Shadow State: ${shadowState.activeLabel}")
                            if (shadowState.tuyaSceneName.isNotBlank()) {
                                append(" (${shadowState.tuyaSceneName})")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = activeSwatchColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = { showInlineMapping = !showInlineMapping },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (showInlineMapping) "Hide Map" else "Map ($mappedCount/${BrothersPreset.entries.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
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
                    val isSelected = if (isOnBtn) shadowState.isOn else !shadowState.isOn
                    val isBusy = busyPresetKey == preset.key
                    val accent = if (isOnBtn) BulbOnGold else Color(0xFFE24C4B)
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = busyPresetKey == null) { onPressPreset(preset) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) accent.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = accent,
                                )
                            } else {
                                Text(
                                    text = if (isOnBtn) "⏻ Power ON" else "☾ Power OFF",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Secondary row: Day | Night | Colour+
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrothersPreset.MODE_PRESETS.forEach { preset ->
                    val isSelected = shadowState.activeKey == preset.key
                    val isBusy = busyPresetKey == preset.key
                    val swatchColor = Color(preset.swatchHex)
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = busyPresetKey == null) { onPressPreset(preset) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) swatchColor.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) swatchColor else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 2.dp,
                                    color = swatchColor,
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(swatchColor),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showInlineMapping) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = if (discoveredSceneCount > 0) {
                            "$discoveredSceneCount Tuya Tap-to-Run scenes loaded • Tap a row to assign"
                        } else {
                            "Assign Tuya Tap-to-Run Scene IDs for Brothers"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BrothersPreset.entries.forEach { preset ->
                        val mapping = mappings[preset.key]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onEditPreset(preset) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.swatchHex)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Brothers ${preset.label}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (mapping != null && mapping.isMapped) {
                                        val label = mapping.tuyaSceneName.ifBlank { mapping.tuyaSceneId }
                                        "$label (${mapping.tuyaSceneId.take(12)})"
                                    } else {
                                        "Not mapped — ${preset.sceneHint}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (mapping?.isMapped == true) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Edit ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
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
private fun SnapshotSceneBuilderCard(
    sceneName: String,
    onSceneNameChange: (String) -> Unit,
    pendingSnapshot: CapturedLightingSnapshot?,
    spotlightShadow: SpotlightShadowState,
    isSnapshotting: Boolean,
    onCaptureSnapshot: () -> Unit,
    onSaveScene: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, BulbOnGold.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "📸 Snapshot Current Lights",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Captures live smart bulb states (filtered by each bulb's capabilities, flagging offline bulbs) plus the IR Spotlights shadow state (${spotlightShadow.activeColorLabel}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onCaptureSnapshot,
                enabled = !isSnapshotting,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 11.dp),
            ) {
                if (isSnapshotting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Reading Live Light States…", fontWeight = FontWeight.SemiBold)
                } else {
                    Text("📸 Snapshot Current Lights", fontWeight = FontWeight.SemiBold)
                }
            }

            pendingSnapshot?.let { snap ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (snap.offlineBulbNames.isEmpty()) SuccessBgDark else ErrorBgDark,
                    border = BorderStroke(
                        1.dp,
                        if (snap.offlineBulbNames.isEmpty()) MaterialTheme.colorScheme.outline else ErrorBorderRed,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = snap.previewSummary(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (snap.offlineBulbNames.isEmpty()) SuccessTextLight else ErrorTextLight,
                        )
                        if (snap.offlineBulbNames.isNotEmpty()) {
                            Text(
                                text = "Offline bulbs were flagged and will be skipped if unreachable on activation.",
                                style = MaterialTheme.typography.labelSmall,
                                color = ErrorTextLight,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = sceneName,
                    onValueChange = onSceneNameChange,
                    modifier = Modifier.weight(1f),
                    label = { Text("Scene Name") },
                    placeholder = { Text("e.g. Cosy Evening, Films") },
                    singleLine = true,
                )
                Button(
                    onClick = onSaveScene,
                    enabled = sceneName.trim().isNotBlank() && !isSnapshotting,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SceneManagementCard(
    scenes: List<SavedLightingScene>,
    busySceneId: String?,
    onRun: (SavedLightingScene) -> Unit,
    onRename: (SavedLightingScene) -> Unit,
    onOverwrite: (SavedLightingScene) -> Unit,
    onDelete: (SavedLightingScene) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                    text = "Saved Scenes (${scenes.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Shown on Lighting page",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (scenes.isEmpty()) {
                Text(
                    text = "No scenes saved yet. Use Snapshot Current Lights above to create one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                scenes.forEachIndexed { index, scene ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val isBusy = busySceneId == scene.id
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = scene.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = scene.subtitle(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (CinemaPreset.isDuplicateSavedSceneName(scene.name)) {
                                    Text(
                                        text = "Hidden on Lighting page (covered by Cinema Genre Presets)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (scene.offlineBulbNames.isNotEmpty()) {
                                    Text(
                                        text = "Flagged offline: ${scene.offlineBulbNames.joinToString()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ErrorTextLight,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onRun(scene) },
                                enabled = busySceneId == null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            ) { Text("Run", fontSize = 11.sp, maxLines = 1) }

                            OutlinedButton(
                                onClick = { onRename(scene) },
                                enabled = busySceneId == null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            ) { Text("Rename", fontSize = 11.sp, maxLines = 1) }

                            OutlinedButton(
                                onClick = { onOverwrite(scene) },
                                enabled = busySceneId == null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            ) { Text("Update", fontSize = 11.sp, maxLines = 1) }

                            OutlinedButton(
                                onClick = { onDelete(scene) },
                                enabled = busySceneId == null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, ErrorBorderRed.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            ) { Text("Delete", fontSize = 11.sp, color = ErrorTextLight, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullTuyaBulbControlCard(
    device: TuyaDevice,
    assignedRoom: LightingRoom,
    isBusy: Boolean,
    onToggle: (Boolean) -> Unit,
    onBrightnessCommit: (Int) -> Unit,
    onColourTempCommit: (Int) -> Unit,
    onRgbCommit: (hue: Int, brightnessPercent: Int) -> Unit,
    onAssignRoom: (LightingRoom) -> Unit,
) {
    var brightSlider by remember(device.id, device.brightnessPercent) {
        mutableFloatStateOf(device.brightnessPercent.toFloat())
    }
    var tempSlider by remember(device.id, device.tempPercent) {
        mutableFloatStateOf(device.tempPercent.toFloat())
    }
    var hueSlider by remember(device.id, device.colourHsv?.h) {
        mutableFloatStateOf((device.colourHsv?.h ?: 240).toFloat())
    }
    val displayBright = brightSlider.roundToInt().coerceIn(1, 100)
    val displayTemp = tempSlider.roundToInt().coerceIn(0, 100)
    val displayHue = hueSlider.roundToInt().coerceIn(0, 360)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (device.isOn) BulbOnGold.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (device.online) OnlineGreen else OfflineMuted),
                        )
                        val caps = buildList {
                            if (device.brightnessCode != null) add("Dim")
                            if (device.tempCode != null) add("CCT")
                            if (device.colourCode != null) add("RGB")
                        }.joinToString("/")
                        Text(
                            text = "${if (device.online) "Online" else "Offline"} • Tuya${if (caps.isNotEmpty()) " ($caps)" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Switch(
                        checked = device.isOn,
                        onCheckedChange = onToggle,
                        enabled = device.canTogglePower,
                    )
                }
            }

            if (device.brightnessCode != null) {
                LabeledControlSlider(
                    label = "Brightness",
                    valueText = "$displayBright%",
                    value = brightSlider,
                    valueRange = 1f..100f,
                    enabled = !isBusy,
                    onValueChange = { brightSlider = it },
                    onValueChangeFinished = { onBrightnessCommit(displayBright) },
                )
            }

            if (device.tempCode != null) {
                LabeledControlSlider(
                    label = "Colour Temp (Warm ↔ Cool)",
                    valueText = "$displayTemp%",
                    value = tempSlider,
                    valueRange = 0f..100f,
                    enabled = !isBusy,
                    onValueChange = { tempSlider = it },
                    onValueChangeFinished = { onColourTempCommit(displayTemp) },
                )
            }

            if (device.colourCode != null) {
                RgbColorControlSection(
                    hueSlider = hueSlider,
                    displayHue = displayHue,
                    enabled = !isBusy,
                    onHueChange = { hueSlider = it },
                    onHueCommit = { h -> onRgbCommit(h, displayBright) },
                )
            }

            RoomAssignmentRow(assignedRoom = assignedRoom, onAssignRoom = onAssignRoom)
        }
    }
}

@Composable
private fun FullLeproBulbControlCard(
    device: LeproDevice,
    assignedRoom: LightingRoom,
    isBusy: Boolean,
    onToggle: (Boolean) -> Unit,
    onBrightnessCommit: (Int) -> Unit,
    onColourTempCommit: (Int) -> Unit,
    onRgbCommit: (hue: Int, brightnessPercent: Int) -> Unit,
    onAssignRoom: (LightingRoom) -> Unit,
) {
    var brightSlider by remember(device.id, device.brightnessPercent) {
        mutableFloatStateOf(device.brightnessPercent.toFloat())
    }
    var tempSlider by remember(device.id, device.colourTempPercent) {
        mutableFloatStateOf(device.colourTempPercent.toFloat())
    }
    var hueSlider by remember(device.id, device.hue) {
        mutableFloatStateOf(device.hue.toFloat())
    }
    val displayBright = brightSlider.roundToInt().coerceIn(1, 100)
    val displayTemp = tempSlider.roundToInt().coerceIn(0, 100)
    val displayHue = hueSlider.roundToInt().coerceIn(0, 360)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (device.isOn) BulbOnGold.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (device.online) OnlineGreen else OfflineMuted),
                        )
                        Text(
                            text = "${if (device.online) "Online" else "Offline"} • Lepro+ (Dim/CCT/RGB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Switch(checked = device.isOn, onCheckedChange = onToggle)
                }
            }

            LabeledControlSlider(
                label = "Brightness",
                valueText = "$displayBright%",
                value = brightSlider,
                valueRange = 1f..100f,
                enabled = !isBusy,
                onValueChange = { brightSlider = it },
                onValueChangeFinished = { onBrightnessCommit(displayBright) },
            )

            LabeledControlSlider(
                label = "Colour Temp (Warm ↔ Cool)",
                valueText = "$displayTemp%",
                value = tempSlider,
                valueRange = 0f..100f,
                enabled = !isBusy,
                onValueChange = { tempSlider = it },
                onValueChangeFinished = { onColourTempCommit(displayTemp) },
            )

            RgbColorControlSection(
                hueSlider = hueSlider,
                displayHue = displayHue,
                enabled = !isBusy,
                onHueChange = { hueSlider = it },
                onHueCommit = { h -> onRgbCommit(h, displayBright) },
            )

            RoomAssignmentRow(assignedRoom = assignedRoom, onAssignRoom = onAssignRoom)
        }
    }
}

@Composable
private fun LabeledControlSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = BulbOnGold,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RgbColorControlSection(
    hueSlider: Float,
    displayHue: Int,
    enabled: Boolean,
    onHueChange: (Float) -> Unit,
    onHueCommit: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "RGB Colour",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Hue $displayHue°",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = BulbOnGold,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            rgbQuickSwatches.forEach { swatch ->
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(swatch.color)
                        .clickable(enabled = enabled) {
                            onHueChange(swatch.hue.toFloat())
                            onHueCommit(swatch.hue)
                        },
                )
            }
        }

        Slider(
            value = hueSlider,
            onValueChange = onHueChange,
            onValueChangeFinished = { onHueCommit(displayHue) },
            valueRange = 0f..360f,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SpotlightMappingEditorDialog(
    preset: SpotlightPreset,
    currentMapping: SpotlightSceneMapping?,
    discoveredScenes: List<TuyaScene>,
    isSyncingScenes: Boolean,
    onSyncScenes: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (homeId: String, sceneId: String, sceneName: String) -> Unit,
) {
    TuyaSceneMappingEditorDialog(
        title = "Map Spotlights: ${preset.label}",
        namePlaceholder = "e.g. spots to ${preset.label.lowercase(Locale.UK)}",
        initialHomeId = currentMapping?.tuyaHomeId.orEmpty(),
        initialSceneId = currentMapping?.tuyaSceneId.orEmpty(),
        initialSceneName = currentMapping?.tuyaSceneName.orEmpty(),
        isCurrentlyMapped = currentMapping?.isMapped == true,
        discoveredScenes = discoveredScenes,
        isSyncingScenes = isSyncingScenes,
        onSyncScenes = onSyncScenes,
        onDismiss = onDismiss,
        onSave = onSave,
    )
}

@Composable
internal fun TuyaSceneMappingEditorDialog(
    title: String,
    namePlaceholder: String,
    initialHomeId: String,
    initialSceneId: String,
    initialSceneName: String,
    isCurrentlyMapped: Boolean,
    discoveredScenes: List<TuyaScene>,
    isSyncingScenes: Boolean,
    onSyncScenes: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (homeId: String, sceneId: String, sceneName: String) -> Unit,
) {
    var homeId by remember(title, initialHomeId) { mutableStateOf(initialHomeId) }
    var sceneId by remember(title, initialSceneId) { mutableStateOf(initialSceneId) }
    var sceneName by remember(title, initialSceneName) { mutableStateOf(initialSceneName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (discoveredScenes.isEmpty()) {
                    OutlinedButton(
                        onClick = onSyncScenes,
                        enabled = !isSyncingScenes,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        if (isSyncingScenes) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Syncing Tuya Scenes…", fontSize = 12.sp)
                        } else {
                            Text("Sync Tuya Scenes", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Text(
                        text = "Pick a synced Tuya Tap-to-Run scene:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    discoveredScenes.forEach { tuyaScene ->
                        val selected = tuyaScene.id == sceneId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    homeId = tuyaScene.homeId
                                    sceneId = tuyaScene.id
                                    sceneName = tuyaScene.name
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = tuyaScene.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Scene: ${tuyaScene.id} • Home: ${tuyaScene.homeId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                OutlinedTextField(
                    value = sceneName,
                    onValueChange = { sceneName = it },
                    label = { Text("Scene Label (optional)") },
                    placeholder = { Text(namePlaceholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = homeId,
                    onValueChange = { homeId = it },
                    label = { Text("Tuya Home ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sceneId,
                    onValueChange = { sceneId = it },
                    label = { Text("Tuya Tap-to-Run Scene ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(homeId, sceneId, sceneName) }) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isCurrentlyMapped) {
                    TextButton(onClick = { onSave("", "", "") }) {
                        Text("Clear", color = ErrorTextLight)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
internal fun CinemaMacroSetupCard(
    config: CinemaMacroConfig,
    savedScenes: List<SavedLightingScene>,
    onUpdateConfig: (CinemaMacroConfig) -> Unit,
) {
    val selectedSceneLabel = savedScenes.firstOrNull { it.id == config.savedSceneId }?.name
        ?: "Dim Living Room Bulbs (default)"
    val sceneOptions = listOf("" to "Dim Living Room Bulbs (default)") +
        savedScenes.map { it.id to it.name }
    val appOptions = listOf("" to "Wake TV Only (no app)") +
        GeminiLiveTools.TV_LAUNCHABLE_APP_NAMES.map { it to it }
    val selectedAppLabel = config.launchAppName.ifBlank { "Wake TV Only (no app)" }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "🎬 Cinema Mode Macro Setup",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Choose which Lighting scene, IR spotlight preset, streaming app, and TV volume step Cinema Mode runs.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            DropdownSelectorRow(
                label = "Lighting Scene",
                selectedText = selectedSceneLabel,
                options = sceneOptions,
                onSelect = { id -> onUpdateConfig(config.copy(savedSceneId = id)) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "IR Spotlights",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSpotlightMode.entries.forEach { mode ->
                        val selected = config.spotlightMode == mode
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onUpdateConfig(config.copy(spotlightMode = mode)) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Text(
                                text = mode.label,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            DropdownSelectorRow(
                label = "TV Streaming App",
                selectedText = selectedAppLabel,
                options = appOptions,
                onSelect = { appName -> onUpdateConfig(config.copy(launchAppName = appName)) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "TV Volume Adjust",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            onUpdateConfig(config.copy(volumeStepAdjust = (config.safeVolumeAdjust - 1).coerceAtLeast(-10)))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                    ) { Text("−", fontWeight = FontWeight.Bold) }
                    Text(
                        text = when {
                            config.safeVolumeAdjust > 0 -> "+${config.safeVolumeAdjust}"
                            config.safeVolumeAdjust < 0 -> "${config.safeVolumeAdjust}"
                            else -> "None"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(
                        onClick = {
                            onUpdateConfig(config.copy(volumeStepAdjust = (config.safeVolumeAdjust + 1).coerceAtMost(10)))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                    ) { Text("+", fontWeight = FontWeight.Bold) }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            val context = LocalContext.current
            var leproPackageDraft by remember { mutableStateOf(LeproPrefs.loadLaunchPackageName(context)) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Open Lepro app on Cinema Mode",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Launches Lepro after Cinema Mode or Horror/Docs/Wildlife presets finish (never on Goodnight).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.openLeproApp,
                    onCheckedChange = { enabled ->
                        onUpdateConfig(config.copy(openLeproApp = enabled))
                    },
                )
            }

            OutlinedTextField(
                value = leproPackageDraft,
                onValueChange = { updated ->
                    leproPackageDraft = updated
                    LeproPrefs.saveLaunchPackageName(context, updated)
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Lepro App Package") },
                placeholder = { Text("e.g. com.lepro.smart (auto-detect if blank)") },
                singleLine = true,
            )
        }
    }
}

@Composable
private fun SmartTriggersAutomationsCard(
    config: SmartTriggerConfig,
    savedScenes: List<SavedLightingScene>,
    runningTrigger: String?,
    onUpdateConfig: (SmartTriggerConfig) -> Unit,
    onDetectCurrentWifi: () -> Unit,
    onTestSunset: () -> Unit,
    onTestWelcomeHome: () -> Unit,
) {
    var wifiDraft by remember(config.homeWifiSsid) { mutableStateOf(config.homeWifiSsid) }
    val sceneOptions = listOf("" to "Living Room Lights On (default)") +
        savedScenes.map { it.id to it.name }
    val sunsetSceneName = savedScenes.firstOrNull { it.id == config.sunsetSceneId }?.name
        ?: "Living Room Lights On (default)"
    val welcomeSceneName = savedScenes.firstOrNull { it.id == config.welcomeHomeSceneId }?.name
        ?: "Living Room Lights On (default)"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Automations (Sunset & Welcome Home)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )

            // 1. Sunset Trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🌅 Sunset Trigger (−${config.sunsetOffsetMinutes} min)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = buildString {
                            append("Open-Meteo daily sunset")
                            if (config.formattedLastSunset.isNotBlank()) {
                                append(" • Today: ${config.formattedLastSunset}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.sunsetEnabled,
                    onCheckedChange = { enabled -> onUpdateConfig(config.copy(sunsetEnabled = enabled)) },
                )
            }

            DropdownSelectorRow(
                label = "Sunset Scene",
                selectedText = sunsetSceneName,
                options = sceneOptions,
                onSelect = { id -> onUpdateConfig(config.copy(sunsetSceneId = id)) },
            )

            if (config.lastSunsetRunSummary.isNotBlank()) {
                Text(
                    text = "Last run: ${config.lastSunsetRunSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = onTestSunset,
                enabled = runningTrigger == null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                if (runningTrigger == "sunset") {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text("Test Sunset Scene Now", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 2. Wi-Fi Welcome Home Trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "📶 Wi-Fi “Welcome Home”",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Fires after ≥${config.minAwayMinutes}m away, after sunset / evening",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.welcomeHomeEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateConfig(
                            config.copy(
                                welcomeHomeEnabled = enabled,
                                homeWifiSsid = wifiDraft.trim(),
                            )
                        )
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = wifiDraft,
                    onValueChange = { wifiDraft = it },
                    label = { Text("Home Wi-Fi Name (SSID)") },
                    placeholder = { Text("e.g. BT-HomeHub") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            onUpdateConfig(config.copy(homeWifiSsid = wifiDraft.trim()))
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("Save", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                        onClick = onDetectCurrentWifi,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("Detect", fontSize = 11.sp)
                    }
                }
            }

            DropdownSelectorRow(
                label = "Welcome Home Scene",
                selectedText = welcomeSceneName,
                options = sceneOptions,
                onSelect = { id -> onUpdateConfig(config.copy(welcomeHomeSceneId = id)) },
            )

            if (config.lastWelcomeRunSummary.isNotBlank()) {
                Text(
                    text = "Last run: ${config.lastWelcomeRunSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = onTestWelcomeHome,
                enabled = runningTrigger == null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                if (runningTrigger == "welcome") {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text("Test Welcome Home Scene Now", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun DropdownSelectorRow(
    label: String,
    selectedText: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
        Box {
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = true },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = "$selectedText ▾",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { (value, display) ->
                    DropdownMenuItem(
                        text = { Text(display, style = MaterialTheme.typography.bodySmall) },
                        onClick = {
                            expanded = false
                            onSelect(value)
                        },
                    )
                }
            }
        }
    }
}
