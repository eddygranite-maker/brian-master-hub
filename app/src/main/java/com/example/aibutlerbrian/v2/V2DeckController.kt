package com.example.aibutlerbrian.v2

import android.content.Context
import com.example.aibutlerbrian.androidtv.FireTvAdbClient
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.DynamicSpotlightSceneOption
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassController
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.macros.MacroType
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import com.example.aibutlerbrian.tuya.TuyaHsvColor
import com.example.aibutlerbrian.tuya.TuyaStatusItem
import com.example.aibutlerbrian.ui.saveBedroomAdbPort
import com.example.aibutlerbrian.ui.saveRoomHost
import com.example.aibutlerbrian.widget.BasicsWidgetCommandExecutor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/**
 * StateFlow coordinator for V2 Concept B (Split Scene Deck + Gesture Trackpad).
 *
 * Reuses existing TuyaCloudClient, LeproCloudClient, LightingSceneStore, MacroRunner, DrumAndBassController,
 * and routes all TV remote actions strictly through [TvTransport] (Living Room TCL ADB :5555).
 */
class V2DeckController(
    context: Context,
    private val scope: CoroutineScope,
    val tvTransport: TvTransport = LivingRoomTclAdbTransport(context),
    private val tuyaClient: TuyaCloudClient = TuyaCloudClient(),
) {
    private val appContext = context.applicationContext
    private val leproClient by lazy { LeproCloudClient() }

    private val _uiState = MutableStateFlow(V2UiState())
    val uiState: StateFlow<V2UiState> = _uiState.asStateFlow()

    private var lastTuyaSyncError: String? = null

    fun initialize() {
        LightingSceneStore.ensureLoaded(appContext)
        MacroPrefs.loadActivePresetState(appContext)
        refreshAll(includeTuyaSync = true)
    }

    fun refreshAll(includeTuyaSync: Boolean = true) {
        scope.launch {
            probeTclHealth()
        }
        if (includeTuyaSync) {
            scope.launch {
                syncTuyaDevicesAndScenes()
            }
        } else {
            updateTuyaHealthDot()
        }
    }

    fun refreshTclHealth() {
        scope.launch {
            _uiState.update {
                it.copy(
                    health = it.health.copy(
                        tclStatus = HealthStatus.CHECKING,
                        tclDetail = "Checking ${tvTransport.endpointLabel()}…",
                    )
                )
            }
            probeTclHealth()
        }
    }

    fun refreshTuya() {
        scope.launch {
            syncTuyaDevicesAndScenes()
        }
    }

    private suspend fun probeTclHealth() {
        val endpoint = tvTransport.endpointLabel()
        val result = tvTransport.probeHealth()
        val (status, detail) = V2HealthClassifier.classifyTclProbe(result, endpoint)
        _uiState.update {
            it.copy(
                health = it.health.copy(
                    tclStatus = status,
                    tclDetail = detail,
                )
            )
        }
    }

    private fun adaptLeproDeviceToTuya(leproDev: LeproDevice): TuyaDevice {
        val workMode = if (leproDev.isColourMode) "colour" else "white"
        return TuyaDevice(
            id = "lepro:${leproDev.id}",
            name = leproDev.name,
            category = "dj",
            productName = "Lepro+ Smart Bulb",
            online = leproDev.online,
            status = buildList {
                add(TuyaStatusItem("switch_led", leproDev.isOn))
                add(TuyaStatusItem("bright_value_v2", (leproDev.brightnessPercent * 10).coerceIn(10, 1000)))
                add(TuyaStatusItem("work_mode", workMode))
                if (leproDev.isColourMode) {
                    add(
                        TuyaStatusItem(
                            "colour_data_v2",
                            TuyaHsvColor(
                                h = leproDev.hue,
                                s = leproDev.saturation.coerceIn(0, 1000),
                                v = (leproDev.brightnessPercent * 10).coerceIn(10, 1000),
                            ),
                        )
                    )
                }
            },
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer", "{\"min\":10,\"max\":1000}"),
                TuyaDeviceFunction("colour_data_v2", "Json"),
                TuyaDeviceFunction("work_mode", "Enum"),
            ),
        )
    }

    private suspend fun syncTuyaDevicesAndScenes() {
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        _uiState.update {
            it.copy(
                isLoadingTuya = true,
                health = it.health.copy(
                    tuyaStatus = HealthStatus.CHECKING,
                    tuyaDetail = "Syncing lights…",
                ),
            )
        }

        val result = withContext(Dispatchers.IO) {
            runCatching {
                supervisorScope {
                    val tuyaDevsDef = async {
                        if (tuyaCreds.isConfigured) {
                            runCatching {
                                tuyaClient.getUserDevices(
                                    credentials = tuyaCreds,
                                    refreshStatuses = true,
                                    fetchFunctions = true,
                                )
                            }.getOrDefault(emptyList())
                        } else emptyList()
                    }
                    val tuyaScenesDef = async {
                        if (tuyaCreds.isConfigured) {
                            runCatching { tuyaClient.getUserScenes(tuyaCreds) }.getOrNull()
                        } else null
                    }
                    val leproDevsDef = async {
                        if (leproCreds.isConfigured) {
                            runCatching {
                                leproClient.getDevices(
                                    context = appContext,
                                    credentials = leproCreds,
                                    queryLiveStates = true,
                                )
                            }.getOrDefault(emptyList())
                        } else emptyList()
                    }

                    val tuyaDevs = tuyaDevsDef.await()
                    val tuyaScenes = tuyaScenesDef.await()
                    val leproDevs = leproDevsDef.await()

                    val adaptedLeproBulbs = leproDevs.map { adaptLeproDeviceToTuya(it) }
                    val tuyaBulbs = tuyaDevs.filter {
                        it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice
                    }

                    val combinedBulbs = (adaptedLeproBulbs + tuyaBulbs).distinctBy { it.id }
                    Triple(combinedBulbs, tuyaScenes, tuyaDevs)
                }
            }
        }

        result.fold(
            onSuccess = { (combinedBulbs, scenes, _) ->
                lastTuyaSyncError = null
                if (!scenes.isNullOrEmpty()) {
                    LightingSceneStore.updateSyncedTuyaScenes(appContext, scenes)
                    LightingSceneStore.autoMatchSpotlightScenes(appContext, scenes)
                    LightingSceneStore.autoMatchBrothersScenes(appContext, scenes)
                }
                val bigLamp = BasicsWidgetCommandExecutor.findBigLampDevice(combinedBulbs)
                    ?: combinedBulbs.firstOrNull()
                val others = combinedBulbs.filter { it.id != bigLamp?.id }
                _uiState.update {
                    it.copy(
                        isLoadingTuya = false,
                        tuyaDevices = combinedBulbs,
                        bigLampDevice = bigLamp,
                        otherSmartBulbs = others,
                    )
                }
                updateTuyaHealthDot()
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                val msg = err.message?.take(70) ?: "Sync failed"
                lastTuyaSyncError = msg
                _uiState.update {
                    it.copy(
                        isLoadingTuya = false,
                        lastErrorMessage = "Sync error: $msg",
                    )
                }
                updateTuyaHealthDot()
            },
        )
    }

    private fun updateTuyaHealthDot() {
        val creds = TuyaPrefs.loadCredentials(appContext)
        val bulbs = _uiState.value.tuyaDevices
        val (status, detail) = V2HealthClassifier.classifyTuyaState(
            isConfigured = creds.isConfigured,
            smartBulbs = bulbs,
            lastError = lastTuyaSyncError,
        )
        _uiState.update {
            it.copy(
                health = it.health.copy(
                    tuyaStatus = status,
                    tuyaDetail = detail,
                )
            )
        }
    }

    // -------------------------------------------------------------------------
    // UI State Helpers (Sheets, Trackpad Flip, Banners)
    // -------------------------------------------------------------------------

    fun toggleTrackpadFace() {
        _uiState.update {
            val next = if (it.trackpadFace == TrackpadFace.GESTURE_PAD) {
                TrackpadFace.KEYPAD_0_9
            } else {
                TrackpadFace.GESTURE_PAD
            }
            it.copy(trackpadFace = next)
        }
    }

    fun openQuickSheet(target: QuickSheetTarget) {
        _uiState.update { it.copy(activeSheet = target, lastErrorMessage = null) }
    }

    fun dismissQuickSheet() {
        _uiState.update { it.copy(activeSheet = null) }
    }

    fun setSettingsSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = visible) }
    }

    fun setFullLightingSetupVisible(visible: Boolean) {
        _uiState.update {
            it.copy(
                showFullLightingSetup = visible,
                showSettingsSheet = if (visible) false else it.showSettingsSheet,
            )
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(lastStatusMessage = null, lastErrorMessage = null) }
    }

    // -------------------------------------------------------------------------
    // Top-Half Pinned & Discovered Tile Actions
    // -------------------------------------------------------------------------

    fun toggleBigLamp() {
        val existing = _uiState.value.bigLampDevice
        if (existing != null) {
            toggleBulb(existing.id, tileId = V2TileIds.BIG_LAMP)
            return
        }
        runTileTask(V2TileIds.BIG_LAMP) {
            syncTuyaDevicesAndScenes()
            val found = _uiState.value.bigLampDevice
                ?: throw IllegalStateException("Big Lamp not found in Tuya Cloud")
            val targetOn = !found.isOn
            executeBulbPower(found, targetOn)
        }
    }

    fun openBigLampSheet() {
        val existing = _uiState.value.bigLampDevice
        if (existing != null) {
            openQuickSheet(QuickSheetTarget.BulbControl(existing.id))
        } else {
            scope.launch {
                syncTuyaDevicesAndScenes()
                val found = _uiState.value.bigLampDevice
                if (found != null) {
                    openQuickSheet(QuickSheetTarget.BulbControl(found.id))
                } else {
                    _uiState.update {
                        it.copy(lastErrorMessage = "Big Lamp not found — check Tuya in Settings.")
                    }
                }
            }
        }
    }

    fun toggleBulb(deviceId: String, tileId: String = V2TileIds.bulb(deviceId)) {
        val device = _uiState.value.findBulb(deviceId) ?: return
        val targetOn = !device.isOn
        runTileTask(tileId) {
            executeBulbPower(device, targetOn)
        }
    }

    fun selectRoomFilter(filter: RoomFilter) {
        _uiState.update { it.copy(roomFilter = filter) }
    }

    private suspend fun executeBulbPower(device: TuyaDevice, turnOn: Boolean): String {
        if (device.id.startsWith("lepro:")) {
            val rawId = device.id.removePrefix("lepro:")
            val leproCreds = LeproPrefs.loadCredentials(appContext)
            if (!leproCreds.isConfigured) throw IllegalStateException("Lepro+ credentials not configured.")
            val previous = device
            applyOptimisticDevice(device.withUpdatedPowerState(turnOn))
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    leproClient.setDevicesPower(appContext, leproCreds, listOf(rawId), turnOn)
                }
            }
            return res.fold(
                onSuccess = { "${device.name} ${if (turnOn) "ON" else "OFF"}" },
                onFailure = { err ->
                    applyOptimisticDevice(previous)
                    throw IllegalStateException("Lepro (${device.name}): ${err.message ?: "power failed"}")
                },
            )
        }

        val creds = TuyaPrefs.loadCredentials(appContext)
        if (!creds.isConfigured) {
            throw IllegalStateException("Configure Tuya credentials in Settings first.")
        }
        val switchCode = device.switchCode ?: "switch_led"
        val previous = device
        applyOptimisticDevice(device.withUpdatedPowerState(turnOn))
        val res = withContext(Dispatchers.IO) {
            runCatching {
                tuyaClient.setDevicePower(
                    credentials = creds,
                    deviceId = device.id,
                    switchCode = switchCode,
                    isOn = turnOn,
                )
            }
        }
        return res.fold(
            onSuccess = {
                lastTuyaSyncError = null
                updateTuyaHealthDot()
                "${device.name} ${if (turnOn) "ON" else "OFF"}"
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                applyOptimisticDevice(previous)
                throw IllegalStateException(
                    TuyaBulbDpHelper.formatTuyaRejection(device.name, "power", err)
                )
            },
        )
    }

    fun applyBulbBrightness(deviceId: String, brightnessPercent: Int) {
        val device = _uiState.value.findBulb(deviceId) ?: return
        val clamped = brightnessPercent.coerceIn(1, 100)
        scope.launch {
            if (device.id.startsWith("lepro:")) {
                val rawId = device.id.removePrefix("lepro:")
                val leproCreds = LeproPrefs.loadCredentials(appContext)
                if (!leproCreds.isConfigured) return@launch
                val previous = device
                var optimistic = device.withUpdatedPowerState(true)
                optimistic = optimistic.withUpdatedStatus("bright_value_v2", clamped * 10)
                applyOptimisticDevice(optimistic)
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        leproClient.setDevicesBrightness(appContext, leproCreds, listOf(rawId), clamped)
                    }
                }
                res.fold(
                    onSuccess = {
                        _uiState.update { it.copy(lastStatusMessage = "${device.name} → $clamped%", lastErrorMessage = null) }
                    },
                    onFailure = { err ->
                        applyOptimisticDevice(previous)
                        _uiState.update { it.copy(lastErrorMessage = "Lepro (${device.name}): ${err.message}") }
                    },
                )
                return@launch
            }

            val creds = TuyaPrefs.loadCredentials(appContext)
            if (!creds.isConfigured) {
                _uiState.update { it.copy(lastErrorMessage = "Configure Tuya credentials in Settings.") }
                return@launch
            }
            val commands = TuyaBulbDpHelper.buildBrightnessCommands(device, clamped, turnOn = true)
            if (commands.isEmpty()) {
                _uiState.update { it.copy(lastErrorMessage = "${device.name} has no brightness DP.") }
                return@launch
            }
            val previous = device
            val optimistic = if (device.workMode.equals("colour", ignoreCase = true) && device.colourCode != null) {
                val hsv = device.colourHsv
                device.withUpdatedColourHsv(
                    hue = hsv?.h ?: 30,
                    saturation = hsv?.s ?: 1000,
                    brightnessPercent = clamped,
                )
            } else {
                val bCode = device.brightnessCode
                var updated = device.withUpdatedPowerState(true)
                if (bCode != null) {
                    updated = updated.withUpdatedStatus(bCode, device.percentToRawBrightness(clamped))
                }
                updated
            }
            applyOptimisticDevice(optimistic)

            val res = withContext(Dispatchers.IO) {
                runCatching {
                    tuyaClient.sendDeviceCommands(creds, device.id, commands)
                }
            }
            res.fold(
                onSuccess = {
                    lastTuyaSyncError = null
                    updateTuyaHealthDot()
                    _uiState.update {
                        it.copy(
                            lastStatusMessage = "${device.name} → $clamped%",
                            lastErrorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    applyOptimisticDevice(previous)
                    _uiState.update {
                        it.copy(
                            lastErrorMessage = TuyaBulbDpHelper.formatTuyaRejection(
                                device.name,
                                "brightness",
                                err,
                            )
                        )
                    }
                },
            )
        }
    }

    fun applyBulbColour(
        deviceId: String,
        hue: Int,
        saturationPercent: Int = 100,
        brightnessPercent: Int? = null,
        colorLabel: String = "Colour",
    ) {
        val device = _uiState.value.findBulb(deviceId) ?: return
        val clampedBright = (brightnessPercent ?: device.effectiveBrightnessPercent).coerceIn(1, 100)
        scope.launch {
            if (device.id.startsWith("lepro:")) {
                val rawId = device.id.removePrefix("lepro:")
                val leproCreds = LeproPrefs.loadCredentials(appContext)
                if (!leproCreds.isConfigured) return@launch
                val previous = device
                applyOptimisticDevice(device.withUpdatedColourHsv(hue, saturationPercent * 10, clampedBright))
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        leproClient.setDevicesColor(appContext, leproCreds, listOf(rawId), hue, saturationPercent, clampedBright, turnOn = true)
                    }
                }
                res.fold(
                    onSuccess = {
                        _uiState.update { it.copy(lastStatusMessage = "${device.name} → $colorLabel", lastErrorMessage = null) }
                    },
                    onFailure = { err ->
                        applyOptimisticDevice(previous)
                        _uiState.update { it.copy(lastErrorMessage = "Lepro (${device.name}): ${err.message}") }
                    },
                )
                return@launch
            }

            val creds = TuyaPrefs.loadCredentials(appContext)
            if (!creds.isConfigured) {
                _uiState.update { it.copy(lastErrorMessage = "Configure Tuya credentials in Settings.") }
                return@launch
            }
            val commands = TuyaBulbDpHelper.buildColourCommands(
                device = device,
                hue = hue,
                saturationPercent = saturationPercent,
                brightnessPercent = clampedBright,
                turnOn = true,
            )
            if (commands.isEmpty()) {
                _uiState.update {
                    it.copy(lastErrorMessage = "${device.name} does not expose colour_data / colour_data_v2.")
                }
                return@launch
            }
            val previous = device
            applyOptimisticDevice(
                device.withUpdatedColourHsv(
                    hue = hue,
                    saturation = (saturationPercent * 10).coerceIn(0, 1000),
                    brightnessPercent = clampedBright,
                )
            )
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    tuyaClient.sendDeviceCommands(creds, device.id, commands)
                }
            }
            res.fold(
                onSuccess = {
                    lastTuyaSyncError = null
                    updateTuyaHealthDot()
                    _uiState.update {
                        it.copy(
                            lastStatusMessage = "${device.name} → $colorLabel",
                            lastErrorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    applyOptimisticDevice(previous)
                    _uiState.update {
                        it.copy(
                            lastErrorMessage = TuyaBulbDpHelper.formatTuyaRejection(
                                device.name,
                                colorLabel,
                                err,
                            )
                        )
                    }
                },
            )
        }
    }

    fun applyBulbWarmWhite(
        deviceId: String,
        tempPercent: Int = 15,
        brightnessPercent: Int? = null,
    ) {
        val device = _uiState.value.findBulb(deviceId) ?: return
        val clampedTemp = tempPercent.coerceIn(0, 100)
        val clampedBright = (brightnessPercent ?: device.effectiveBrightnessPercent).coerceIn(1, 100)
        scope.launch {
            if (device.id.startsWith("lepro:")) {
                val rawId = device.id.removePrefix("lepro:")
                val leproCreds = LeproPrefs.loadCredentials(appContext)
                if (!leproCreds.isConfigured) return@launch
                val previous = device
                var optimistic = device.withUpdatedPowerState(true)
                optimistic = optimistic.withUpdatedStatus("work_mode", "white")
                applyOptimisticDevice(optimistic)
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        leproClient.setDevicesColourTemp(appContext, leproCreds, listOf(rawId), tempPercent, clampedBright, turnOn = true)
                    }
                }
                res.fold(
                    onSuccess = {
                        _uiState.update { it.copy(lastStatusMessage = "${device.name} → White ($clampedBright%)", lastErrorMessage = null) }
                    },
                    onFailure = { err ->
                        applyOptimisticDevice(previous)
                        _uiState.update { it.copy(lastErrorMessage = "Lepro (${device.name}): ${err.message}") }
                    },
                )
                return@launch
            }

            val creds = TuyaPrefs.loadCredentials(appContext)
            if (!creds.isConfigured) {
                _uiState.update { it.copy(lastErrorMessage = "Configure Tuya credentials in Settings.") }
                return@launch
            }
            val previous = device
            var optimistic = device.withUpdatedPowerState(true)
            if (device.hasWorkMode) optimistic = optimistic.withUpdatedStatus("work_mode", "white")
            device.tempCode?.let { optimistic = optimistic.withUpdatedStatus(it, device.percentToRawTemp(clampedTemp)) }
            device.brightnessCode?.let {
                optimistic = optimistic.withUpdatedStatus(it, device.percentToRawBrightness(clampedBright))
            }
            applyOptimisticDevice(optimistic)

            val res = withContext(Dispatchers.IO) {
                runCatching {
                    if (device.tempCode != null) {
                        tuyaClient.setDeviceColourTemp(
                            credentials = creds,
                            device = device,
                            tempPercent = clampedTemp,
                            brightnessPercent = clampedBright,
                            turnOn = true,
                        )
                    } else {
                        tuyaClient.setDeviceWarmWhite(
                            credentials = creds,
                            device = device,
                            brightnessPercent = clampedBright,
                            turnOn = true,
                        )
                    }
                }
            }
            res.fold(
                onSuccess = {
                    lastTuyaSyncError = null
                    updateTuyaHealthDot()
                    _uiState.update {
                        it.copy(
                            lastStatusMessage = "${device.name} → White ($clampedBright%)",
                            lastErrorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    applyOptimisticDevice(previous)
                    _uiState.update {
                        it.copy(
                            lastErrorMessage = TuyaBulbDpHelper.formatTuyaRejection(
                                device.name,
                                "white mode",
                                err,
                            )
                        )
                    }
                },
            )
        }
    }

    fun toggleSpots() {
        val currentlyOn = LightingSceneStore.spotlightShadowState.value.isOn
        val preset = if (currentlyOn) SpotlightPreset.OFF else SpotlightPreset.ON
        triggerSpotsPreset(preset)
    }

    fun triggerSpotsPreset(preset: SpotlightPreset) {
        runTileTask(V2TileIds.SPOTS) {
            val res = LightingSceneStore.triggerSpotlightPreset(
                context = appContext,
                preset = preset,
                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
            )
            res.getOrThrow()
        }
    }

    fun triggerDynamicSpotScene(option: DynamicSpotlightSceneOption) {
        runTileTask(V2TileIds.SPOTS) {
            LightingSceneStore.triggerDynamicSpotlightScene(appContext, option).getOrThrow()
        }
    }

    fun toggleBrothers() {
        val currentlyOn = LightingSceneStore.brothersShadowState.value.isOn
        val preset = if (currentlyOn) BrothersPreset.OFF else BrothersPreset.ON
        triggerBrothersPreset(preset)
    }

    fun triggerBrothersPreset(preset: BrothersPreset) {
        runTileTask(V2TileIds.BROTHERS) {
            val res = LightingSceneStore.triggerBrothersPreset(
                context = appContext,
                preset = preset,
                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
            )
            res.getOrThrow()
        }
    }

    fun runCinemaQuick() {
        val preset = MacroPrefs.activePreset.value ?: CinemaPreset.HORROR
        runCinemaPreset(preset)
    }

    fun runCinemaPreset(preset: CinemaPreset) {
        runTileTask(V2TileIds.CINEMA) {
            if (DrumAndBassController.state.value.isActive) {
                DrumAndBassController.stopParty(appContext)
            }
            val result = MacroRunner.runCinemaPreset(appContext, preset)
            if (!result.success) {
                throw IllegalStateException(result.summary)
            }
            _uiState.update { it.copy(warmRelaxActive = false) }
            result.summary
        }
    }

    fun runMacro(macro: MacroType) {
        runTileTask(V2TileIds.CINEMA) {
            if (DrumAndBassController.state.value.isActive) {
                DrumAndBassController.stopParty(appContext)
            }
            val result = when (macro) {
                MacroType.CINEMA -> MacroRunner.runCinemaMode(appContext)
                MacroType.GOODNIGHT -> MacroRunner.runGoodnightMode(appContext)
            }
            if (!result.success) {
                throw IllegalStateException(result.summary)
            }
            _uiState.update { it.copy(warmRelaxActive = false) }
            result.summary
        }
    }

    fun runWarmRelax(brightnessPercent: Int = 55) {
        runTileTask(V2TileIds.WARM_RELAX) {
            if (DrumAndBassController.state.value.isActive) {
                DrumAndBassController.stopParty(appContext)
            }
            val creds = TuyaPrefs.loadCredentials(appContext)
            if (!creds.isConfigured) {
                throw IllegalStateException("Configure Tuya credentials in Settings first.")
            }
            val bulbs = _uiState.value.tuyaDevices.ifEmpty {
                withContext(Dispatchers.IO) {
                    tuyaClient.getUserDevices(creds, refreshStatuses = false, fetchFunctions = true)
                        .filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice }
                }
            }
            val roomAssignments = TuyaPrefs.loadRoomAssignments(appContext)
            val livingRoomBulbs = bulbs.filter { bulb ->
                bulb.online && TuyaPrefs.resolveRoom(
                    roomAssignments,
                    TuyaPrefs.bulbAssignmentKey(bulb.id),
                    bulb.name,
                ) == LightingRoom.LIVING_ROOM
            }.ifEmpty { bulbs.filter { it.online } }

            var successCount = 0
            var firstError: Throwable? = null
            withContext(Dispatchers.IO) {
                supervisorScope {
                    val jobs = livingRoomBulbs.map { bulb ->
                        async {
                            runCatching {
                                tuyaClient.setDeviceWarmWhite(
                                    credentials = creds,
                                    device = bulb,
                                    brightnessPercent = brightnessPercent,
                                    turnOn = true,
                                )
                            }.onSuccess {
                                successCount++
                            }.onFailure { err ->
                                if (firstError == null) firstError = err
                            }
                        }
                    }
                    val spotsJob = async {
                        runCatching {
                            LightingSceneStore.triggerSpotlightPreset(
                                context = appContext,
                                preset = SpotlightPreset.WARM_WHITE,
                                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
                            )
                        }
                    }
                    jobs.awaitAll()
                    spotsJob.await()
                }
            }

            if (successCount == 0 && firstError != null) {
                throw IllegalStateException(
                    TuyaBulbDpHelper.formatTuyaRejection("Warm / Relax", "scene", firstError!!)
                )
            }
            _uiState.update { it.copy(warmRelaxActive = true) }
            "Warm / Relax ($brightnessPercent%) • $successCount ${if (successCount == 1) "bulb" else "bulbs"}"
        }
    }

    fun runAllOff() {
        runTileTask(V2TileIds.ALL_OFF) {
            if (DrumAndBassController.state.value.isActive) {
                DrumAndBassController.stopParty(appContext)
            }
            val (ok, summary) = MacroRunner.runAllLightsOff(appContext)
            if (LightingSceneStore.brothersShadowState.value.isOn) {
                runCatching {
                    LightingSceneStore.triggerBrothersPreset(
                        context = appContext,
                        preset = BrothersPreset.OFF,
                        preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
                    )
                }
            }
            _uiState.update { state ->
                state.copy(
                    warmRelaxActive = false,
                    tuyaDevices = state.tuyaDevices.map { it.withUpdatedPowerState(false) },
                    bigLampDevice = state.bigLampDevice?.withUpdatedPowerState(false),
                    otherSmartBulbs = state.otherSmartBulbs.map { it.withUpdatedPowerState(false) },
                )
            }
            if (!ok) throw IllegalStateException(summary)
            summary
        }
    }

    fun runRoomBulbsOff(room: LightingRoom) {
        runTileTask(V2TileIds.ALL_OFF) {
            val creds = TuyaPrefs.loadCredentials(appContext)
            if (!creds.isConfigured) {
                throw IllegalStateException("Configure Tuya credentials in Settings first.")
            }
            val assignments = TuyaPrefs.loadRoomAssignments(appContext)
            val targets = _uiState.value.tuyaDevices.filter { bulb ->
                TuyaPrefs.resolveRoom(
                    assignments,
                    TuyaPrefs.bulbAssignmentKey(bulb.id),
                    bulb.name,
                ) == room
            }
            if (targets.isEmpty()) {
                throw IllegalStateException("No ${room.label} bulbs found.")
            }
            var turnedOff = 0
            withContext(Dispatchers.IO) {
                supervisorScope {
                    targets.map { bulb ->
                        async {
                            runCatching {
                                tuyaClient.setDevicePower(
                                    credentials = creds,
                                    deviceId = bulb.id,
                                    switchCode = bulb.switchCode ?: "switch_led",
                                    isOn = false,
                                )
                            }.onSuccess {
                                turnedOff++
                                applyOptimisticDevice(bulb.withUpdatedPowerState(false))
                            }
                        }
                    }.awaitAll()
                }
            }
            "${room.label} off ($turnedOff/${targets.size})"
        }
    }

    fun runSpotsAndBrothersOff() {
        runTileTask(V2TileIds.ALL_OFF) {
            val spotsRes = LightingSceneStore.triggerSpotlightPreset(
                context = appContext,
                preset = SpotlightPreset.OFF,
                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
            )
            val brothersRes = LightingSceneStore.triggerBrothersPreset(
                context = appContext,
                preset = BrothersPreset.OFF,
                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
            )
            if (spotsRes.isFailure && brothersRes.isFailure) {
                throw spotsRes.exceptionOrNull() ?: IllegalStateException("Spots & Brothers off failed")
            }
            "Spots & Brothers OFF"
        }
    }

    fun toggleDrumAndBass() {
        runTileTask(V2TileIds.DRUM_AND_BASS) {
            if (DrumAndBassController.state.value.isActive) {
                DrumAndBassController.stopParty(appContext)
            } else {
                _uiState.update { it.copy(warmRelaxActive = false) }
                DrumAndBassController.startParty(
                    context = appContext,
                    preferTv = false,
                    tvRoom = TvRoom.LIVING_ROOM,
                )
            }
        }
    }

    fun activateSavedScene(scene: SavedLightingScene) {
        runTileTask(V2TileIds.scene(scene.id)) {
            val outcome = LightingSceneStore.activateScene(appContext, scene)
            if (!outcome.success) {
                throw IllegalStateException(outcome.summary)
            }
            outcome.summary
        }
    }

    // -------------------------------------------------------------------------
    // TV Trackpad & Keypad Actions (Strictly Living Room TCL TV via TvTransport)
    // -------------------------------------------------------------------------

    fun sendPowerTap() {
        dispatchTvAction("Power") {
            val adbRes = tvTransport.sendPowerWake()
            if (adbRes.isSuccess) {
                adbRes
            } else {
                val creds = TuyaPrefs.loadCredentials(appContext)
                if (creds.isConfigured) {
                    val irRes = tuyaClient.sendTvPowerViaIr(creds, turnOn = true)
                    if (irRes.isSuccess) return@dispatchTvAction irRes
                }
                Result.failure(
                    IllegalStateException(
                        "TCL unreachable in deep sleep. Hold ⏻ or use Tuya IR in Settings."
                    )
                )
            }
        }
    }

    fun sendPowerLongPress() {
        dispatchTvAction("Sleep") {
            val adbRes = tvTransport.sendPowerSleep()
            if (adbRes.isSuccess) {
                adbRes
            } else {
                val creds = TuyaPrefs.loadCredentials(appContext)
                if (creds.isConfigured) {
                    val irRes = tuyaClient.sendTvPowerViaIr(creds, turnOn = false)
                    if (irRes.isSuccess) return@dispatchTvAction irRes
                }
                Result.failure(
                    IllegalStateException(
                        "TCL unreachable. Configure Tuya IR TV in Settings."
                    )
                )
            }
        }
    }

    fun sendDpad(direction: DpadDirection) {
        dispatchTvAction(direction.label) { tvTransport.sendDpad(direction) }
    }

    fun sendOk() {
        dispatchTvAction("OK") { tvTransport.sendOk() }
    }

    fun sendBack() {
        dispatchTvAction("Back") { tvTransport.sendBack() }
    }

    fun sendHome() {
        dispatchTvAction("Home") { tvTransport.sendHome() }
    }

    fun sendVolumeStep(up: Boolean) {
        dispatchTvAction(if (up) "Vol +" else "Vol −") { tvTransport.sendVolumeStep(up) }
    }

    fun sendMute() {
        dispatchTvAction("Mute") { tvTransport.sendMute() }
    }

    fun sendDigit(digit: Int) {
        dispatchTvAction("Ch $digit") { tvTransport.sendDigit(digit) }
    }

    fun sendTvGuide() {
        dispatchTvAction("TV Guide") { tvTransport.sendTvGuide() }
    }

    private fun dispatchTvAction(label: String, action: suspend () -> Result<String>) {
        _uiState.update { it.copy(lastTvFeedback = "TCL · $label") }
        scope.launch {
            val res = action()
            res.fold(
                onSuccess = { msg ->
                    _uiState.update {
                        it.copy(
                            lastTvFeedback = "TCL · $msg",
                            health = it.health.copy(
                                tclStatus = HealthStatus.ONLINE,
                                tclDetail = "ADB active (${tvTransport.endpointLabel()})",
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    val reason = err.message?.take(60) ?: "TCL offline"
                    _uiState.update {
                        it.copy(
                            lastTvFeedback = "TCL error",
                            lastErrorMessage = "TCL ($label): $reason",
                            health = it.health.copy(
                                tclStatus = HealthStatus.OFFLINE,
                                tclDetail = "Offline (${tvTransport.endpointLabel()})",
                            ),
                        )
                    }
                },
            )
        }
    }

    // -------------------------------------------------------------------------
    // Settings Sheet Save Helpers
    // -------------------------------------------------------------------------

    fun saveTvEndpoints(
        livingRoomIp: String,
        livingRoomPort: Int,
        bedroomIp: String,
        bedroomPort: Int,
    ) {
        LivingRoomTclPrefs.saveEndpoint(appContext, livingRoomIp, livingRoomPort)
        saveRoomHost(appContext, TvRoom.BEDROOM, bedroomIp)
        saveBedroomAdbPort(appContext, bedroomPort)
        tvTransport.resetConnection()
        FireTvAdbClient.resetClient()
        _uiState.update {
            it.copy(
                lastStatusMessage = "Saved TCL ${tvTransport.endpointLabel()}",
                lastErrorMessage = null,
            )
        }
        refreshTclHealth()
    }

    fun saveTuyaCredentials(accessId: String, accessSecret: String, userUid: String) {
        TuyaPrefs.saveCredentials(appContext, accessId, accessSecret, userUid)
        tuyaClient.invalidateToken()
        _uiState.update {
            it.copy(
                lastStatusMessage = "Saved Tuya credentials — syncing…",
                lastErrorMessage = null,
            )
        }
        refreshTuya()
    }

    // -------------------------------------------------------------------------
    // Internals
    // -------------------------------------------------------------------------

    private fun applyOptimisticDevice(updated: TuyaDevice) {
        _uiState.update { state ->
            val updatedList = state.tuyaDevices.map { if (it.id == updated.id) updated else it }
            val updatedBig = if (state.bigLampDevice?.id == updated.id) updated else state.bigLampDevice
            val updatedOthers = state.otherSmartBulbs.map { if (it.id == updated.id) updated else it }
            state.copy(
                tuyaDevices = updatedList,
                bigLampDevice = updatedBig,
                otherSmartBulbs = updatedOthers,
            )
        }
    }

    private fun runTileTask(tileId: String, block: suspend () -> String) {
        if (tileId in _uiState.value.busyTileIds) return
        scope.launch {
            _uiState.update {
                it.copy(
                    busyTileIds = it.busyTileIds + tileId,
                    lastErrorMessage = null,
                )
            }
            try {
                val summary = block()
                _uiState.update {
                    it.copy(
                        busyTileIds = it.busyTileIds - tileId,
                        lastStatusMessage = summary,
                        lastErrorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(busyTileIds = it.busyTileIds - tileId) }
                throw e
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        busyTileIds = it.busyTileIds - tileId,
                        lastErrorMessage = e.message?.take(110) ?: "Command failed",
                    )
                }
            }
        }
    }
}
