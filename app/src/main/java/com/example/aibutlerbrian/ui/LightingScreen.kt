package com.example.aibutlerbrian.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.cinema.CinemaBangAccent
import com.example.aibutlerbrian.cinema.CinemaBangPrefs
import com.example.aibutlerbrian.cinema.CinemaBangService
import com.example.aibutlerbrian.lepro.LeproApiException
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproCredentials
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.AutomationTargetScope
import com.example.aibutlerbrian.lighting.LightingAutomation
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.lighting.SpotlightShadowState
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.macros.MacroType
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaApiException
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaCredentials
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaLocalClient
import com.example.aibutlerbrian.tuya.TuyaPrefs
import java.util.Locale
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal val sharedTuyaClient = TuyaCloudClient()
internal val sharedLeproClient = LeproCloudClient()

internal val BulbOnGold = Color(0xFFD8B76B)
internal val OnlineGreen = Color(0xFF4CAF50)
internal val OfflineMuted = Color(0xFF8A9690)
internal val ErrorBorderRed = Color(0xFFE24C4B)
internal val ErrorBgDark = Color(0xFF331818)
internal val ErrorTextLight = Color(0xFFFFB4AB)
internal val SuccessBgDark = Color(0xFF1A3024)
internal val SuccessTextLight = Color(0xFFA7E3B8)

internal fun formatTuyaError(prefix: String, error: Throwable): String {
    return if (error is TuyaApiException) {
        val codeText = error.code?.toString() ?: "unknown"
        val msgText = error.tuyaMessage?.takeIf { it.isNotBlank() }
            ?: error.message
            ?: "Command failed"
        "$prefix — Tuya error $codeText: $msgText\nEndpoint: ${error.endpoint}"
    } else {
        "$prefix — ${error.message ?: "Command failed"}"
    }
}

internal fun formatLeproError(prefix: String, error: Throwable): String {
    return if (error is LeproApiException) {
        val parts = buildList {
            error.httpStatus?.let { add("HTTP $it") }
            error.code?.let { add("code $it") }
        }
        val statusPrefix = if (parts.isNotEmpty()) " (${parts.joinToString(", ")})" else ""
        "$prefix — Lepro$statusPrefix: ${error.detail}\nEndpoint: ${error.endpoint}"
    } else {
        "$prefix — Lepro error: ${error.message ?: "Command failed"}"
    }
}

/**
 * Page 2: Clean & Simple Daily Lighting View.
 * - Header with "Lighting" on the left and prominent "Setup" button on the right.
 * - Master All Lights On / Off controls at the top.
 * - Saved Scenes Grid (tapping activates smart bulbs + Tuya Tap-to-Run IR spotlight Scene ID).
 * - Simple On / Off toggle switches for individual lights & groups (including IR Spotlights).
 * - No colour pickers, sliders, or scene creation forms here (those live on Page 3: Lighting Setup).
 */
@Composable
internal fun LightingScreen(
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedScenes by LightingSceneStore.scenes.collectAsState()
    val visibleSavedScenes = remember(savedScenes) {
        savedScenes.filterNot { CinemaPreset.isDuplicateSavedSceneName(it.name) }
    }
    val spotlightShadow by LightingSceneStore.spotlightShadowState.collectAsState()
    val cinemaBangState by CinemaBangService.state.collectAsState()

    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var tuyaRoomAssignments by remember { mutableStateOf(TuyaPrefs.loadRoomAssignments(context)) }
    var leproRoomAssignments by remember { mutableStateOf(LeproPrefs.loadRoomAssignments(context)) }

    var tuyaBulbs by remember { mutableStateOf<List<TuyaDevice>>(emptyList()) }
    var leproBulbs by remember { mutableStateOf<List<LeproDevice>>(emptyList()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isBulkCommandRunning by remember { mutableStateOf(false) }
    var runningMacro by remember { mutableStateOf<MacroType?>(null) }
    var runningCinemaPreset by remember { mutableStateOf<CinemaPreset?>(null) }
    var activeCinemaPreset by remember {
        mutableStateOf(MacroPrefs.loadActivePresetState(context).preset)
    }
    var activatingSceneId by remember { mutableStateOf<String?>(null) }
    var busyTuyaDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busyLeproDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isSpotlightsBusy by remember { mutableStateOf(false) }

    var inlineError by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var hasLoadedOnce by remember { mutableStateOf(false) }

    val cinemaBangMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            CinemaBangService.start(context)
            statusBanner = "Cinema Bang live — listening for bass impacts."
        } else {
            inlineError = "Microphone permission is required for Cinema Bang."
        }
    }

    fun toggleCinemaBangFromDailyView() {
        if (cinemaBangState.isRunning) {
            CinemaBangService.stop(context)
            statusBanner = "Cinema Bang stopped."
            return
        }
        val bangConfig = CinemaBangPrefs.loadConfig(context)
        val validationError = TuyaLocalClient.validateConfig(bangConfig)
        if (validationError != null) {
            inlineError = "$validationError Open Setup → Cinema Bang to scan LAN."
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            cinemaBangMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        CinemaBangService.start(context)
        inlineError = null
        statusBanner = "Cinema Bang live on Little Lamp (${bangConfig.localIp})."
    }

    val anyConfigured = tuyaCredentials.isConfigured || leproCredentials.isConfigured
    val totalLightCount = tuyaBulbs.size + leproBulbs.size
    val irSpotDevice = remember(tuyaBulbs) {
        tuyaBulbs.firstOrNull {
            (it.usesInfraredApi || it.isIrLightDevice) &&
                it.name.lowercase(Locale.UK).contains("spot")
        }
    }

    fun refreshAll(
        tuyaCreds: TuyaCredentials = TuyaPrefs.loadCredentials(context),
        leproCreds: LeproCredentials = LeproPrefs.loadCredentials(context),
    ) {
        tuyaCredentials = tuyaCreds
        leproCredentials = leproCreds
        tuyaRoomAssignments = TuyaPrefs.loadRoomAssignments(context)
        leproRoomAssignments = LeproPrefs.loadRoomAssignments(context)

        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            tuyaBulbs = emptyList()
            leproBulbs = emptyList()
            inlineError = null
            hasLoadedOnce = true
            return
        }

        scope.launch {
            isRefreshing = true
            inlineError = null
            try {
                val (tuyaResult, leproResult) = coroutineScope {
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
                    tuyaDeferred?.await() to leproDeferred?.await()
                }

                val errors = mutableListOf<String>()
                if (tuyaResult != null) {
                    tuyaResult.onSuccess { all ->
                        tuyaBulbs = all.filter { it.isControllableLight }
                    }.onFailure { err ->
                        errors.add(formatTuyaError("Tuya", err))
                    }
                } else {
                    tuyaBulbs = emptyList()
                }

                if (leproResult != null) {
                    leproResult.onSuccess { discovered ->
                        leproBulbs = discovered
                    }.onFailure { err ->
                        errors.add(formatLeproError("Lepro+", err))
                    }
                } else {
                    leproBulbs = emptyList()
                }

                if (errors.isNotEmpty()) {
                    inlineError = errors.joinToString("\n\n")
                }
                hasLoadedOnce = true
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

    fun setAllLightsPower(turnOn: Boolean) {
        val tuyaTargets = tuyaBulbs.filter { it.canTogglePower }
        val leproTargets = leproBulbs
        val totalTargets = tuyaTargets.size + leproTargets.size
        if (totalTargets == 0) {
            statusBanner = "No synced lights yet. Open Setup to connect Tuya or Lepro+."
            return
        }

        scope.launch {
            isBulkCommandRunning = true
            inlineError = null
            statusBanner = null
            try {
                val (tuyaResults, leproOutcome) = coroutineScope {
                    val tuyaDeferred: Deferred<List<Pair<TuyaDevice, Result<Boolean>>>> = async {
                        tuyaTargets.map { device ->
                            async<Pair<TuyaDevice, Result<Boolean>>> {
                                val res = if (device.id == irSpotDevice?.id) {
                                    val spotPreset = if (turnOn) SpotlightPreset.WARM_WHITE else SpotlightPreset.OFF
                                    LightingSceneStore.triggerSpotlightPreset(
                                        context = context,
                                        preset = spotPreset,
                                    ).map { true }
                                } else {
                                    runCatching {
                                        sharedTuyaClient.toggleDevicePower(
                                            credentials = tuyaCredentials,
                                            device = device,
                                            turnOn = turnOn,
                                        )
                                    }
                                }
                                device to res
                            }
                        }.awaitAll()
                    }
                    val leproDeferred: Deferred<Result<Unit>>? =
                        if (leproTargets.isNotEmpty() && leproCredentials.isConfigured) {
                            async<Result<Unit>> {
                                runCatching {
                                    sharedLeproClient.setDevicesPower(
                                        context = context,
                                        credentials = leproCredentials,
                                        deviceIds = leproTargets.map { it.id },
                                        isOn = turnOn,
                                    )
                                }
                            }
                        } else {
                            null
                        }
                    tuyaDeferred.await() to leproDeferred?.await()
                }

                val succeededTuyaIds = tuyaResults
                    .filter { it.second.isSuccess }
                    .map { it.first.id }
                    .toSet()
                if (succeededTuyaIds.isNotEmpty()) {
                    tuyaBulbs = tuyaBulbs.map { item ->
                        if (item.id in succeededTuyaIds) item.withUpdatedPowerState(turnOn) else item
                    }
                }

                var succeededLeproCount = 0
                val failures = mutableListOf<String>()
                tuyaResults.forEach { (device, res) ->
                    res.exceptionOrNull()?.let { failures.add(formatTuyaError(device.name, it)) }
                }
                leproOutcome?.onSuccess {
                    val ids = leproTargets.map { it.id }.toSet()
                    leproBulbs = leproBulbs.map { item ->
                        if (item.id in ids) item.copy(isOn = turnOn, online = true) else item
                    }
                    succeededLeproCount = leproTargets.size
                }?.onFailure { err ->
                    failures.add(formatLeproError("Lepro+", err))
                }

                if (failures.isNotEmpty()) {
                    inlineError = failures.joinToString("\n\n")
                }
                val totalOk = succeededTuyaIds.size + succeededLeproCount
                if (totalOk > 0) {
                    val verb = if (turnOn) "on" else "off"
                    statusBanner = "Turned $verb $totalOk/$totalTargets lights."
                }
            } finally {
                isBulkCommandRunning = false
            }
        }
    }

    fun toggleSpotlightsViaShadow(turnOn: Boolean) {
        if (isSpotlightsBusy) return
        scope.launch {
            isSpotlightsBusy = true
            inlineError = null
            statusBanner = null
            try {
                val preset = if (turnOn) SpotlightPreset.WARM_WHITE else SpotlightPreset.OFF
                val result = LightingSceneStore.triggerSpotlightPreset(
                    context = context,
                    preset = preset,
                )
                result.onSuccess { msg ->
                    statusBanner = msg
                }.onFailure { err ->
                    inlineError = err.message ?: "Spotlights command failed."
                }
            } finally {
                isSpotlightsBusy = false
            }
        }
    }

    fun toggleTuyaBulb(device: TuyaDevice, turnOn: Boolean) {
        if (device.id == irSpotDevice?.id) {
            toggleSpotlightsViaShadow(turnOn)
            return
        }
        if (!device.canTogglePower) return
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            statusBanner = null
            try {
                sharedTuyaClient.toggleDevicePower(
                    credentials = tuyaCredentials,
                    device = device,
                    turnOn = turnOn,
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) item.withUpdatedPowerState(turnOn) else item
                }
                statusBanner = "${device.name} turned ${if (turnOn) "on" else "off"}."
            } catch (e: Exception) {
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyTuyaDeviceIds = busyTuyaDeviceIds - device.id
            }
        }
    }

    fun toggleLeproBulb(device: LeproDevice, turnOn: Boolean) {
        scope.launch {
            busyLeproDeviceIds = busyLeproDeviceIds + device.id
            inlineError = null
            statusBanner = null
            try {
                sharedLeproClient.setDevicePower(
                    context = context,
                    credentials = leproCredentials,
                    deviceId = device.id,
                    isOn = turnOn,
                )
                leproBulbs = leproBulbs.map { item ->
                    if (item.id == device.id) item.copy(isOn = turnOn, online = true) else item
                }
                statusBanner = "${device.name} turned ${if (turnOn) "on" else "off"}."
            } catch (e: Exception) {
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    fun runRoomMacro(type: MacroType) {
        if (runningMacro != null || runningCinemaPreset != null || isBulkCommandRunning) return
        scope.launch {
            runningMacro = type
            inlineError = null
            statusBanner = null
            try {
                val res = when (type) {
                    MacroType.CINEMA -> MacroRunner.runCinemaMode(context)
                    MacroType.GOODNIGHT -> MacroRunner.runGoodnightMode(context)
                }
                if (type == MacroType.GOODNIGHT) {
                    activeCinemaPreset = null
                }
                if (res.success) {
                    statusBanner = res.summary
                    refreshAll()
                } else {
                    inlineError = res.summary
                }
            } catch (e: Exception) {
                inlineError = e.message ?: "${type.label} failed."
            } finally {
                runningMacro = null
            }
        }
    }

    fun runGenrePreset(preset: CinemaPreset) {
        if (runningMacro != null || runningCinemaPreset != null || isBulkCommandRunning) return
        scope.launch {
            runningCinemaPreset = preset
            inlineError = null
            statusBanner = null
            try {
                val res = MacroRunner.runCinemaPreset(context, preset)
                activeCinemaPreset = preset
                if (res.success) {
                    statusBanner = res.summary
                    if (anyConfigured) refreshAll()
                } else {
                    inlineError = res.summary
                }
            } catch (e: Exception) {
                inlineError = e.message ?: "${preset.label} preset failed."
            } finally {
                runningCinemaPreset = null
            }
        }
    }

    fun activateSavedScene(scene: SavedLightingScene) {
        if (activatingSceneId != null) return
        scope.launch {
            activatingSceneId = scene.id
            inlineError = null
            statusBanner = null
            try {
                val outcome = LightingSceneStore.activateScene(context, scene)
                if (outcome.success) {
                    statusBanner = outcome.summary
                    refreshAll()
                } else {
                    inlineError = outcome.summary
                }
            } finally {
                activatingSceneId = null
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        // Header: "Lighting" on the left, prominent "Setup" button on the right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lighting",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        !anyConfigured -> "Open Setup to connect Tuya or Lepro+"
                        isRefreshing -> "Syncing lights…"
                        else -> "$totalLightCount ${if (totalLightCount == 1) "light" else "lights"} • ${visibleSavedScenes.size} ${if (visibleSavedScenes.size == 1) "scene" else "scenes"}"
                    },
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
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("↻", fontSize = 16.sp)
                }
            }

            Button(
                onClick = onOpenSetup,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("⚙ Setup", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Master All Lights On / Off
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { setAllLightsPower(true) },
                enabled = anyConfigured && totalLightCount > 0 && !isBulkCommandRunning && !isRefreshing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                Text(
                    text = if (isBulkCommandRunning) "Working…" else "☀ All Lights On",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = { setAllLightsPower(false) },
                enabled = anyConfigured && totalLightCount > 0 && !isBulkCommandRunning && !isRefreshing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                Text(
                    text = "☾ All Lights Off",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (!inlineError.isNullOrBlank()) {
            InlineErrorCard(
                title = "Lighting Error",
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
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Section 0: Full-Room Macro Modes (Cinema Mode + Cinema Bang toggle side-by-side, Goodnight below)
            item(key = "room_macros_row") {
                val cinemaCfg = remember(savedScenes) { MacroPrefs.loadCinemaConfig(context) }
                val cinemaSceneName = savedScenes.firstOrNull { it.id == cinemaCfg.savedSceneId }?.name
                val cinemaSubtitle = buildString {
                    append(cinemaSceneName ?: "Dim lights")
                    append(" • Spots ${cinemaCfg.spotlightMode.label}")
                    if (cinemaCfg.launchAppName.isNotBlank()) {
                        append(" • ${cinemaCfg.launchAppName}")
                    }
                    if (cinemaCfg.openLeproApp) {
                        append(" • Lepro")
                    }
                }
                val bangCfg = remember(cinemaBangState.isRunning) { CinemaBangPrefs.loadConfig(context) }
                val bangSubtitle = when {
                    cinemaBangState.isRunning && cinemaBangState.flashCount > 0 ->
                        "ON • ${cinemaBangState.flashCount} flash${if (cinemaBangState.flashCount == 1) "" else "es"} • Tap to stop"
                    cinemaBangState.isRunning ->
                        "ON • Listening (<180Hz) • Tap to stop"
                    bangCfg.localIp.isNotBlank() ->
                        "Off • ${bangCfg.localIp} • Tap to arm"
                    else ->
                        "Off • Tap Setup to Scan LAN"
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MacroModeTileCard(
                            icon = "🎬",
                            title = "Cinema Mode",
                            subtitle = cinemaSubtitle,
                            accent = BulbOnGold,
                            isRunning = runningMacro == MacroType.CINEMA,
                            enabled = runningMacro == null && runningCinemaPreset == null && !isBulkCommandRunning,
                            onClick = { runRoomMacro(MacroType.CINEMA) },
                            modifier = Modifier.weight(1f),
                        )
                        MacroModeTileCard(
                            icon = "💥",
                            title = if (cinemaBangState.isRunning) "Cinema Bang • ON" else "Cinema Bang",
                            subtitle = bangSubtitle,
                            accent = if (cinemaBangState.isRunning) CinemaBangAccent else MaterialTheme.colorScheme.outline,
                            isRunning = false,
                            enabled = true,
                            onClick = ::toggleCinemaBangFromDailyView,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Cinema Genre Presets: Horror (Red), Docs (Blue), Wildlife (Green)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            activeCinemaPreset?.let { Color(it.swatchHex).copy(alpha = 0.7f) }
                                ?: MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Cinema Genre Presets",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (cinemaCfg.openLeproApp) {
                                        "Flash: Big Lamp • Opens Lepro"
                                    } else {
                                        "Flash: Big Lamp"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CinemaPreset.entries.forEach { preset ->
                                    val swatch = Color(preset.swatchHex)
                                    val isSelected = activeCinemaPreset == preset
                                    val isBusy = runningCinemaPreset == preset
                                    val canTap = runningMacro == null && runningCinemaPreset == null && !isBulkCommandRunning
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = canTap) { runGenrePreset(preset) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isSelected) {
                                            swatch.copy(alpha = 0.24f)
                                        } else {
                                            swatch.copy(alpha = 0.10f)
                                        },
                                        border = BorderStroke(
                                            width = if (isSelected) 1.6.dp else 1.dp,
                                            color = if (isSelected) swatch else swatch.copy(alpha = 0.45f),
                                        ),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                if (isBusy) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(12.dp),
                                                        strokeWidth = 2.dp,
                                                        color = swatch,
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
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                )
                                            }
                                            Text(
                                                text = preset.colorName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "Targets Big, Little (static), Spots & Brothers",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    MacroModeTileCard(
                        icon = "🌙",
                        title = "Goodnight",
                        subtitle = "All lights & spots off • TV off • Stops Cinema Bang",
                        accent = MaterialTheme.colorScheme.primary,
                        isRunning = runningMacro == MacroType.GOODNIGHT,
                        enabled = runningMacro == null && runningCinemaPreset == null && !isBulkCommandRunning,
                        onClick = { runRoomMacro(MacroType.GOODNIGHT) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Section 1: Saved Scenes Grid
            item(key = "scenes_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Saved Scenes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(
                        onClick = onOpenSetup,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Manage →", fontSize = 12.sp)
                    }
                }
            }

            if (visibleSavedScenes.isEmpty()) {
                item(key = "scenes_empty") {
                    Card(
                        onClick = onOpenSetup,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                    text = "No custom saved scenes yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Open Setup to dial in lights and snapshot a custom scene.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "›",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                val sceneRows = visibleSavedScenes.chunked(2)
                items(sceneRows, key = { row -> row.joinToString("_") { it.id } }) { rowScenes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowScenes.forEach { scene ->
                            SavedSceneTileCard(
                                scene = scene,
                                isActivating = activatingSceneId == scene.id,
                                enabled = activatingSceneId == null,
                                onClick = { activateSavedScene(scene) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowScenes.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Section 2: Quick Power Controls (Simple On / Off toggles only)
            item(key = "lights_header") {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Lights & Groups",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Quick On / Off",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Dedicated IR Spotlights quick toggle when no synced IR Spot device is in tuyaBulbs yet
            if (irSpotDevice == null && tuyaCredentials.isConfigured) {
                item(key = "ir_spotlights_shadow_row") {
                    SimpleLightToggleRow(
                        title = "IR Spotlights",
                        subtitle = "IR Shadow State • ${spotlightShadow.activeColorLabel}",
                        isOn = spotlightShadow.isOn,
                        isOnline = true,
                        isBusy = isSpotlightsBusy || isBulkCommandRunning,
                        onToggle = { checked -> toggleSpotlightsViaShadow(checked) },
                    )
                }
            }

            if (!anyConfigured) {
                item(key = "setup_prompt") {
                    Card(
                        onClick = onOpenSetup,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Connect Smart Lighting",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Tap Setup to connect Tuya Cloud and Lepro+, map IR Spotlight scenes, and snapshot your rooms.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (totalLightCount == 0) {
                item(key = "lights_empty") {
                    EmptySectionCard(
                        text = if (isRefreshing && !hasLoadedOnce) {
                            "Loading Tuya & Lepro+ lights…"
                        } else {
                            "No controllable lights found. Tap ↻ to refresh or open Setup."
                        },
                    )
                }
            } else {
                items(tuyaBulbs, key = { "simple_tuya_${it.id}" }) { device ->
                    val room = TuyaPrefs.resolveRoom(
                        assignments = tuyaRoomAssignments,
                        itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                        itemName = device.name,
                    )
                    val isSpot = device.id == irSpotDevice?.id
                    val subtitle = buildString {
                        append(room.label)
                        if (isSpot) {
                            append(" • IR (${spotlightShadow.activeColorLabel})")
                        } else if (device.usesInfraredApi || device.isIrLightDevice) {
                            append(" • IR")
                        } else {
                            append(" • Tuya")
                        }
                        if (!device.online) {
                            append(" • Offline")
                        }
                    }
                    SimpleLightToggleRow(
                        title = device.name,
                        subtitle = subtitle,
                        isOn = if (isSpot) spotlightShadow.isOn else device.isOn,
                        isOnline = device.online,
                        isBusy = if (isSpot) {
                            isSpotlightsBusy || isBulkCommandRunning
                        } else {
                            device.id in busyTuyaDeviceIds || isBulkCommandRunning
                        },
                        enabled = device.canTogglePower,
                        onToggle = { checked -> toggleTuyaBulb(device, checked) },
                    )
                }

                items(leproBulbs, key = { "simple_lepro_${it.id}" }) { device ->
                    val room = LeproPrefs.resolveRoom(
                        assignments = leproRoomAssignments,
                        itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                        itemName = device.name,
                    )
                    val subtitle = buildString {
                        append(room.label)
                        append(" • Lepro+")
                        if (!device.online) {
                            append(" • Offline")
                        }
                    }
                    SimpleLightToggleRow(
                        title = device.name,
                        subtitle = subtitle,
                        isOn = device.isOn,
                        isOnline = device.online,
                        isBusy = device.id in busyLeproDeviceIds || isBulkCommandRunning,
                        onToggle = { checked -> toggleLeproBulb(device, checked) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MacroModeTileCard(
    icon: String,
    title: String,
    subtitle: String,
    accent: Color,
    isRunning: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = icon, fontSize = 18.sp)
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        text = "Run ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SavedSceneTileCard(
    scene: SavedLightingScene,
    isActivating: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spotPreset = SpotlightPreset.fromKey(scene.spotlightState?.activeColorKey)
    val accentColor = spotPreset?.let { Color(it.swatchHex) } ?: BulbOnGold

    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                )
                if (isActivating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        text = "▶",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SimpleLightToggleRow(
    title: String,
    subtitle: String,
    isOn: Boolean,
    isOnline: Boolean,
    isBusy: Boolean,
    enabled: Boolean = true,
    onToggle: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isOn) BulbOnGold.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (isOn) BulbOnGold.copy(alpha = 0.22f)
                        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isOn) "☀" else "☾",
                    fontSize = 16.sp,
                    color = if (isOn) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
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
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Switch(
                    checked = isOn,
                    onCheckedChange = onToggle,
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
internal fun RoomAssignmentRow(
    assignedRoom: LightingRoom,
    onAssignRoom: (LightingRoom) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Room:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LightingRoom.entries.forEach { room ->
            val selected = room == assignedRoom
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = !selected) { onAssignRoom(room) },
                shape = RoundedCornerShape(999.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Text(
                    text = room.label,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
internal fun InlineErrorCard(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = ErrorBgDark,
        border = BorderStroke(1.dp, ErrorBorderRed),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = ErrorTextLight,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = ErrorTextLight,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (onRetry != null) {
                    TextButton(onClick = onRetry) {
                        Text("Retry", color = ErrorTextLight)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Dismiss", color = ErrorTextLight)
                }
            }
        }
    }
}

@Composable
internal fun EmptySectionCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun LeproSettingsDialog(
    initialCredentials: LeproCredentials,
    onDismiss: () -> Unit,
    onSaveAndConnected: (credentials: LeproCredentials, devices: List<LeproDevice>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(initialCredentials.email) }
    var password by remember { mutableStateOf(initialCredentials.password) }
    var showPassword by remember { mutableStateOf(false) }

    var isTesting by remember { mutableStateOf(false) }
    var testSuccessMessage by remember { mutableStateOf<String?>(null) }
    var testErrorMessage by remember { mutableStateOf<String?>(null) }

    val draftCredentials = LeproCredentials(
        email = email.trim(),
        password = password,
    )

    AlertDialog(
        onDismissRequest = { if (!isTesting) onDismiss() },
        title = {
            Text(
                text = "Lepro+ Cloud Settings",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Endpoint: ${LeproCloudClient.DEFAULT_BASE_URL}\nUse your secondary Lepro+ account so your main app stays signed in. Stored locally on this device only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        testSuccessMessage = null
                        testErrorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Lepro Email") },
                    singleLine = true,
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        testSuccessMessage = null
                        testErrorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Lepro Password") },
                    singleLine = true,
                    visualTransformation = if (showPassword) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(
                            onClick = { showPassword = !showPassword },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(if (showPassword) "Hide" else "Show")
                        }
                    },
                )

                if (!testSuccessMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = SuccessBgDark,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Text(
                            text = testSuccessMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = SuccessTextLight,
                        )
                    }
                }

                if (!testErrorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = ErrorBgDark,
                        border = BorderStroke(1.dp, ErrorBorderRed),
                    ) {
                        Text(
                            text = testErrorMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = ErrorTextLight,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        isTesting = true
                        testSuccessMessage = null
                        testErrorMessage = null
                        try {
                            val saved = LeproPrefs.saveCredentials(
                                context = context,
                                email = draftCredentials.email,
                                password = draftCredentials.password,
                            )
                            val result = sharedLeproClient.testConnection(context, saved)
                            testSuccessMessage = "Connected! Found ${result.deviceCount} bulb(s) via ${result.mqttHost}:${result.mqttPort}."
                            onSaveAndConnected(saved, result.devices)
                        } catch (e: Exception) {
                            testErrorMessage = formatLeproError("Save & Test", e)
                        } finally {
                            isTesting = false
                        }
                    }
                },
                enabled = draftCredentials.isConfigured && !isTesting,
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Testing…")
                } else {
                    Text("Save & Test")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isTesting,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun TuyaSettingsDialog(
    initialCredentials: TuyaCredentials,
    onDismiss: () -> Unit,
    onSave: (accessId: String, accessSecret: String, userUid: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var accessId by remember(initialCredentials) { mutableStateOf(initialCredentials.accessId) }
    var accessSecret by remember(initialCredentials) { mutableStateOf(initialCredentials.accessSecret) }
    var userUid by remember(initialCredentials) { mutableStateOf(initialCredentials.userUid) }
    var showSecret by remember { mutableStateOf(false) }

    var isTesting by remember { mutableStateOf(false) }
    var testSuccessMessage by remember { mutableStateOf<String?>(null) }
    var testErrorMessage by remember { mutableStateOf<String?>(null) }

    val draftCredentials = TuyaCredentials(
        accessId = accessId.trim(),
        accessSecret = accessSecret.trim(),
        userUid = userUid.trim(),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tuya Cloud Settings",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Endpoint: ${TuyaCloudClient.DEFAULT_BASE_URL}\nStored locally on this device only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = accessId,
                    onValueChange = {
                        accessId = it
                        testSuccessMessage = null
                        testErrorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Access ID (Client ID)") },
                    singleLine = true,
                )

                OutlinedTextField(
                    value = accessSecret,
                    onValueChange = {
                        accessSecret = it
                        testSuccessMessage = null
                        testErrorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Access Secret") },
                    singleLine = true,
                    visualTransformation = if (showSecret) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(
                            onClick = { showSecret = !showSecret },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(if (showSecret) "Hide" else "Show")
                        }
                    },
                )

                OutlinedTextField(
                    value = userUid,
                    onValueChange = {
                        userUid = it
                        testSuccessMessage = null
                        testErrorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("User UID") },
                    placeholder = { Text("e.g. eu169...") },
                    singleLine = true,
                )

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            isTesting = true
                            testSuccessMessage = null
                            testErrorMessage = null
                            try {
                                val testClient = TuyaCloudClient()
                                val result = testClient.testConnection(draftCredentials)
                                testSuccessMessage = buildString {
                                    append("Connected! Found ${result.deviceCount} device(s)")
                                    append(" (${result.lightCount} light(s)")
                                    if (result.irLightCount > 0) {
                                        append(", ${result.irLightCount} IR")
                                    }
                                    append(").")
                                }
                            } catch (e: Exception) {
                                testErrorMessage = formatTuyaError("Connection test", e)
                            } finally {
                                isTesting = false
                            }
                        }
                    },
                    enabled = draftCredentials.isConfigured && !isTesting,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Testing Connection…")
                    } else {
                        Text("Test Connection")
                    }
                }

                if (!testSuccessMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = SuccessBgDark,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Text(
                            text = testSuccessMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = SuccessTextLight,
                        )
                    }
                }

                if (!testErrorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = ErrorBgDark,
                        border = BorderStroke(1.dp, ErrorBorderRed),
                    ) {
                        Text(
                            text = testErrorMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = ErrorTextLight,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(accessId, accessSecret, userUid) },
                enabled = draftCredentials.isConfigured && !isTesting,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun LightingAutomationsCard(
    automations: List<LightingAutomation>,
    runningAutomationId: String?,
    onToggleEnabled: (LightingAutomation, Boolean) -> Unit,
    onEdit: (LightingAutomation) -> Unit,
    onRunNow: (LightingAutomation) -> Unit,
    onAddNew: () -> Unit,
) {
    val activeCount = automations.count { it.enabled }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (activeCount > 0) 1.2.dp else 1.dp,
            color = if (activeCount > 0) BulbOnGold.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "⏰ Automations",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (activeCount == 0) {
                            "Daily Tuya & Lepro+ schedules (none active)"
                        } else {
                            "$activeCount active daily ${if (activeCount == 1) "schedule" else "schedules"}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onAddNew,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text("+ Add", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (automations.isEmpty()) {
                Text(
                    text = "Tap + Add to schedule daily lights on/off across Tuya and Lepro+.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                automations.forEachIndexed { index, automation ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val isRunning = runningAutomationId == automation.id
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onEdit(automation) },
                            ) {
                                Text(
                                    text = automation.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val actionLabel = if (automation.turnOn) "☀ On" else "☾ Off"
                                Text(
                                    text = "${automation.formattedTime()} • $actionLabel • ${automation.targetDescription()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (automation.enabled) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (automation.lastRunSummary.isNotBlank()) {
                                    Text(
                                        text = "Last: ${automation.lastRunSummary}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Switch(
                                checked = automation.enabled,
                                onCheckedChange = { checked -> onToggleEnabled(automation, checked) },
                                enabled = !isRunning,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onEdit(automation) },
                                enabled = !isRunning,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text("Edit Time & Lights", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { onRunNow(automation) },
                                enabled = runningAutomationId == null,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                if (isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text("Run Now", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LightingAutomationEditorDialog(
    initialAutomation: LightingAutomation,
    isNew: Boolean,
    tuyaBulbs: List<TuyaDevice>,
    leproBulbs: List<LeproDevice>,
    onDismiss: () -> Unit,
    onSave: (LightingAutomation) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember(initialAutomation.id) { mutableStateOf(initialAutomation.name) }
    var enabled by remember(initialAutomation.id) { mutableStateOf(initialAutomation.enabled) }
    var hour by remember(initialAutomation.id) { mutableIntStateOf(initialAutomation.safeHour) }
    var minute by remember(initialAutomation.id) { mutableIntStateOf(initialAutomation.safeMinute) }
    var turnOn by remember(initialAutomation.id) { mutableStateOf(initialAutomation.turnOn) }
    var targetScope by remember(initialAutomation.id) { mutableStateOf(initialAutomation.targetScope) }
    var selectedDeviceKeys by remember(initialAutomation.id) { mutableStateOf(initialAutomation.selectedDeviceKeys) }

    val formattedTime = String.format(Locale.UK, "%02d:%02d", hour, minute)
    val canSave = name.trim().isNotBlank() &&
        (targetScope != AutomationTargetScope.SELECTED_DEVICES || selectedDeviceKeys.isNotEmpty())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isNew) "New Lighting Schedule" else "Edit Schedule",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Schedule Name") },
                    placeholder = { Text("e.g. Evening Lights On") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Action",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (turnOn) {
                            Button(
                                onClick = { turnOn = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("☀ Turn On", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { turnOn = false },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("☾ Turn Off", fontSize = 12.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { turnOn = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("☀ Turn On", fontSize = 12.sp)
                            }
                            Button(
                                onClick = { turnOn = false },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("☾ Turn Off", fontSize = 12.sp)
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Daily Time",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = formattedTime,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = BulbOnGold,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(
                                    onClick = { hour = (hour + 23) % 24 },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                ) { Text("−", fontSize = 18.sp) }
                                Text(
                                    text = String.format(Locale.UK, "%02dh", hour),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                TextButton(
                                    onClick = { hour = (hour + 1) % 24 },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                ) { Text("+", fontSize = 18.sp) }
                            }
                        }

                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(
                                    onClick = { minute = (minute + 55) % 60 },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                ) { Text("−", fontSize = 18.sp) }
                                Text(
                                    text = String.format(Locale.UK, "%02dm", minute),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                TextButton(
                                    onClick = { minute = (minute + 5) % 60 },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                ) { Text("+", fontSize = 18.sp) }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val presets = listOf(18 to 0, 19 to 0, 22 to 30, 23 to 0)
                        presets.forEach { (ph, pm) ->
                            val label = String.format(Locale.UK, "%02d:%02d", ph, pm)
                            OutlinedButton(
                                onClick = {
                                    hour = ph
                                    minute = pm
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                            ) {
                                Text(label, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Rooms / Lights",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val scopeRows = AutomationTargetScope.entries.chunked(2)
                    scopeRows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { option ->
                                val selected = targetScope == option
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { targetScope = option },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (targetScope == AutomationTargetScope.SELECTED_DEVICES) {
                        val allOptions = buildList {
                            tuyaBulbs.forEach { add(LightingAutomationManager.tuyaDeviceKey(it.id) to "${it.name} (Tuya)") }
                            leproBulbs.forEach { add(LightingAutomationManager.leproDeviceKey(it.id) to "${it.name} (Lepro+)") }
                        }
                        if (allOptions.isEmpty()) {
                            Text(
                                text = "Refresh lights first so synced Tuya and Lepro+ devices appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            allOptions.forEach { (key, label) ->
                                val checked = key in selectedDeviceKeys
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            selectedDeviceKeys = if (checked) {
                                                selectedDeviceKeys - key
                                            } else {
                                                selectedDeviceKeys + key
                                            }
                                        }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedDeviceKeys = if (isChecked) {
                                                selectedDeviceKeys + key
                                            } else {
                                                selectedDeviceKeys - key
                                            }
                                        },
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Schedule Enabled",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                    )
                }

                if (onDelete != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ErrorBorderRed),
                    ) {
                        Text("Delete Schedule", color = ErrorTextLight)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initialAutomation.copy(
                            name = name.trim(),
                            enabled = enabled,
                            hour = hour,
                            minute = minute,
                            turnOn = turnOn,
                            targetScope = targetScope,
                            selectedDeviceKeys = selectedDeviceKeys,
                        ),
                    )
                },
                enabled = canSave,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
