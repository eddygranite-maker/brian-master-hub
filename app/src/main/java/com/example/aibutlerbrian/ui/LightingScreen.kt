package com.example.aibutlerbrian.ui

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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.cinema.CinemaModeCard
import com.example.aibutlerbrian.lepro.LeproApiException
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproCredentials
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.AutomationTargetScope
import com.example.aibutlerbrian.lighting.LightingAutomation
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaApiException
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaCredentials
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val sharedTuyaClient = TuyaCloudClient()
private val sharedLeproClient = LeproCloudClient()

private val BulbOnGold = Color(0xFFD8B76B)
private val OnlineGreen = Color(0xFF4CAF50)
private val OfflineMuted = Color(0xFF8A9690)
private val ErrorBorderRed = Color(0xFFE24C4B)
private val ErrorBgDark = Color(0xFF331818)
private val ErrorTextLight = Color(0xFFFFB4AB)
private val SuccessBgDark = Color(0xFF1A3024)
private val SuccessTextLight = Color(0xFFA7E3B8)

private fun formatTuyaError(prefix: String, error: Throwable): String {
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

private fun formatLeproError(prefix: String, error: Throwable): String {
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

@Composable
internal fun LightingScreen(
    onBack: () -> Unit,
    onOpenStreaming: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var tuyaRoomAssignments by remember { mutableStateOf(TuyaPrefs.loadRoomAssignments(context)) }
    var leproRoomAssignments by remember { mutableStateOf(LeproPrefs.loadRoomAssignments(context)) }
    var selectedRoomKey by rememberSaveable { mutableStateOf(LightingRoom.LIVING_ROOM.key) }
    val selectedRoom = LightingRoom.fromKey(selectedRoomKey) ?: LightingRoom.LIVING_ROOM

    var tuyaBulbs by remember { mutableStateOf<List<TuyaDevice>>(emptyList()) }
    var leproBulbs by remember { mutableStateOf<List<LeproDevice>>(emptyList()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isBulkCommandRunning by remember { mutableStateOf(false) }
    var busyTuyaDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busyLeproDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var inlineError by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var hasLoadedOnce by remember { mutableStateOf(false) }

    var showTuyaSettingsDialog by remember { mutableStateOf(false) }
    var showLeproSettingsDialog by remember { mutableStateOf(false) }
    var automations by remember { mutableStateOf(LightingAutomationManager.loadAutomations(context)) }
    var editingAutomation by remember { mutableStateOf<LightingAutomation?>(null) }
    var isCreatingNewAutomation by remember { mutableStateOf(false) }
    var runningAutomationId by remember { mutableStateOf<String?>(null) }

    val anyConfigured = tuyaCredentials.isConfigured || leproCredentials.isConfigured

    fun refreshAll(
        tuyaCreds: TuyaCredentials = tuyaCredentials,
        leproCreds: LeproCredentials = leproCredentials
    ) {
        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            tuyaBulbs = emptyList()
            leproBulbs = emptyList()
            inlineError = null
            statusBanner = null
            hasLoadedOnce = false
            return
        }
        scope.launch {
            isRefreshing = true
            inlineError = null
            statusBanner = null

            try {
                val (tuyaResult, leproResult) = coroutineScope {
                    val tuyaDeferred = if (tuyaCreds.isConfigured) {
                        async {
                            runCatching {
                                sharedTuyaClient.getUserDevices(
                                    tuyaCreds,
                                    refreshStatuses = true,
                                    fetchFunctions = true
                                )
                            }
                        }
                    } else {
                        null
                    }
                    val leproDeferred = if (leproCreds.isConfigured) {
                        async {
                            runCatching {
                                sharedLeproClient.getDevices(
                                    context = context,
                                    credentials = leproCreds,
                                    queryLiveStates = true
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
                    tuyaResult.onSuccess { allDevices ->
                        tuyaBulbs = allDevices.filter { it.isControllableLight }
                    }.onFailure { err ->
                        errors.add(formatTuyaError("Tuya devices", err))
                    }
                } else {
                    tuyaBulbs = emptyList()
                }

                if (leproResult != null) {
                    leproResult.onSuccess { discoveredLepro ->
                        leproBulbs = discoveredLepro
                    }.onFailure { err ->
                        errors.add(formatLeproError("Lepro devices", err))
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
        LightingAutomationManager.syncAllSchedules(context)
        if (tuyaCredentials.isConfigured || leproCredentials.isConfigured) {
            refreshAll(tuyaCredentials, leproCredentials)
        }
    }

    val tuyaBulbsByRoom = remember(tuyaBulbs, tuyaRoomAssignments) {
        tuyaBulbs.groupBy { device ->
            TuyaPrefs.resolveRoom(
                assignments = tuyaRoomAssignments,
                itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                itemName = device.name
            )
        }
    }
    val leproBulbsByRoom = remember(leproBulbs, leproRoomAssignments) {
        leproBulbs.groupBy { device ->
            LeproPrefs.resolveRoom(
                assignments = leproRoomAssignments,
                itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                itemName = device.name
            )
        }
    }

    val currentRoomTuyaBulbs = tuyaBulbsByRoom[selectedRoom].orEmpty()
    val currentRoomLeproBulbs = leproBulbsByRoom[selectedRoom].orEmpty()
    val currentRoomTotalCount = currentRoomTuyaBulbs.size + currentRoomLeproBulbs.size
    val totalLightCount = tuyaBulbs.size + leproBulbs.size

    fun toggleTuyaBulb(device: TuyaDevice, turnOn: Boolean) {
        if (!device.canTogglePower) {
            statusBanner = null
            inlineError = "${device.name} does not expose a supported power control (IR command, switch_led, switch_1, switch, or power)."
            return
        }
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            statusBanner = null
            try {
                sharedTuyaClient.toggleDevicePower(
                    credentials = tuyaCredentials,
                    device = device,
                    turnOn = turnOn
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) item.withUpdatedPowerState(turnOn) else item
                }
                statusBanner = "${device.name} turned ${if (turnOn) "on" else "off"}."
            } catch (e: Exception) {
                statusBanner = null
                inlineError = formatTuyaError(device.name, e)
            } finally {
                busyTuyaDeviceIds = busyTuyaDeviceIds - device.id
            }
        }
    }

    fun setTuyaBulbBrightness(device: TuyaDevice, targetPercent: Int) {
        val brightnessCode = device.brightnessCode ?: return
        val rawValue = device.percentToRawBrightness(targetPercent)
        val switchCodeToTurnOn = if (!device.isOn) device.switchCode else null
        scope.launch {
            busyTuyaDeviceIds = busyTuyaDeviceIds + device.id
            inlineError = null
            statusBanner = null
            try {
                sharedTuyaClient.setDeviceBrightness(
                    credentials = tuyaCredentials,
                    deviceId = device.id,
                    brightnessCode = brightnessCode,
                    brightnessValue = rawValue,
                    turnOnSwitchCode = switchCodeToTurnOn
                )
                tuyaBulbs = tuyaBulbs.map { item ->
                    if (item.id == device.id) {
                        var updated = item.withUpdatedStatus(brightnessCode, rawValue)
                        if (switchCodeToTurnOn != null) {
                            updated = updated.withUpdatedStatus(switchCodeToTurnOn, true)
                        }
                        updated
                    } else {
                        item
                    }
                }
                statusBanner = "${device.name} brightness set to $targetPercent%."
            } catch (e: Exception) {
                statusBanner = null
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
                    isOn = turnOn
                )
                leproBulbs = leproBulbs.map { item ->
                    if (item.id == device.id) item.copy(isOn = turnOn, online = true) else item
                }
                statusBanner = "${device.name} turned ${if (turnOn) "on" else "off"}."
            } catch (e: Exception) {
                statusBanner = null
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    fun setLeproBulbBrightness(device: LeproDevice, targetPercent: Int) {
        val rawValue = LeproDevice.percentToRawBrightness(targetPercent)
        val turnOnIfOff = !device.isOn
        scope.launch {
            busyLeproDeviceIds = busyLeproDeviceIds + device.id
            inlineError = null
            statusBanner = null
            try {
                sharedLeproClient.setDeviceBrightness(
                    context = context,
                    credentials = leproCredentials,
                    deviceId = device.id,
                    brightnessPercent = targetPercent,
                    turnOn = turnOnIfOff
                )
                leproBulbs = leproBulbs.map { item ->
                    if (item.id == device.id) {
                        item.copy(
                            isOn = if (turnOnIfOff) true else item.isOn,
                            brightnessRaw = rawValue,
                            online = true
                        )
                    } else {
                        item
                    }
                }
                statusBanner = "${device.name} brightness set to $targetPercent%."
            } catch (e: Exception) {
                statusBanner = null
                inlineError = formatLeproError(device.name, e)
            } finally {
                busyLeproDeviceIds = busyLeproDeviceIds - device.id
            }
        }
    }

    fun setRoomPower(turnOn: Boolean) {
        val tuyaTargets = currentRoomTuyaBulbs.filter { it.canTogglePower }
        val leproTargets = currentRoomLeproBulbs
        val totalTargets = tuyaTargets.size + leproTargets.size
        if (totalTargets == 0) {
            statusBanner = "No controllable lights in ${selectedRoom.label}."
            return
        }
        scope.launch {
            isBulkCommandRunning = true
            inlineError = null
            statusBanner = null
            try {
                val (tuyaResults, leproOutcome) = coroutineScope {
                    val tuyaDeferred = async {
                        tuyaTargets.map { device ->
                            async {
                                val outcome = runCatching {
                                    sharedTuyaClient.toggleDevicePower(
                                        credentials = tuyaCredentials,
                                        device = device,
                                        turnOn = turnOn
                                    )
                                }
                                device to outcome
                            }
                        }.awaitAll()
                    }
                    val leproDeferred = if (leproTargets.isNotEmpty() && leproCredentials.isConfigured) {
                        async {
                            runCatching {
                                sharedLeproClient.setDevicesPower(
                                    context = context,
                                    credentials = leproCredentials,
                                    deviceIds = leproTargets.map { it.id },
                                    isOn = turnOn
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

                tuyaResults.forEach { (device, outcome) ->
                    outcome.exceptionOrNull()?.let { err ->
                        failures.add(formatTuyaError(device.name, err))
                    }
                }

                if (leproOutcome != null) {
                    leproOutcome.onSuccess {
                        val targetIds = leproTargets.map { it.id }.toSet()
                        leproBulbs = leproBulbs.map { item ->
                            if (item.id in targetIds) item.copy(isOn = turnOn, online = true) else item
                        }
                        succeededLeproCount = leproTargets.size
                    }.onFailure { err ->
                        failures.add(formatLeproError("Lepro (${selectedRoom.label})", err))
                    }
                }

                if (failures.isNotEmpty()) {
                    inlineError = failures.joinToString("\n\n")
                }

                val totalSucceeded = succeededTuyaIds.size + succeededLeproCount
                if (totalSucceeded > 0) {
                    val action = if (turnOn) "on" else "off"
                    statusBanner = "Turned $action $totalSucceeded/$totalTargets lights in ${selectedRoom.label}."
                }
            } finally {
                isBulkCommandRunning = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Top bar: Back, Title, Refresh, Lepro Settings, Tuya Settings Gear
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text("← Back", fontSize = 13.sp)
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lighting",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        !anyConfigured -> "Configure Tuya or Lepro+"
                        isRefreshing -> "Syncing clouds…"
                        tuyaCredentials.isConfigured && leproCredentials.isConfigured ->
                            "$totalLightCount lights • ${tuyaBulbs.size} Tuya, ${leproBulbs.size} Lepro+"
                        leproCredentials.isConfigured ->
                            "Lepro+ EU • ${leproBulbs.size} ${if (leproBulbs.size == 1) "light" else "lights"}"
                        else ->
                            "Tuya EU • ${tuyaBulbs.size} ${if (tuyaBulbs.size == 1) "light" else "lights"}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = { refreshAll() },
                enabled = anyConfigured && !isRefreshing,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("↻", fontSize = 16.sp)
                }
            }

            OutlinedButton(
                onClick = { showLeproSettingsDialog = true },
                shape = RoundedCornerShape(12.dp),
                border = if (leproCredentials.isConfigured) {
                    BorderStroke(1.dp, BulbOnGold.copy(alpha = 0.8f))
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text("Lepro", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = { showTuyaSettingsDialog = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text("⚙", fontSize = 16.sp)
            }
        }

        // Room Tabs: Living Room | Bedroom
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LightingRoom.entries.forEach { room ->
                    val isSelected = room == selectedRoom
                    val count = tuyaBulbsByRoom[room].orEmpty().size + leproBulbsByRoom[room].orEmpty().size
                    val label = if (count > 0) "${room.label} ($count)" else room.label
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedRoomKey = room.key },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                        border = if (isSelected) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Master All On / All Off Buttons (controls both Tuya and Lepro+ lights in the active room)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { setRoomPower(true) },
                enabled = anyConfigured && currentRoomTotalCount > 0 && !isBulkCommandRunning && !isRefreshing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Text(
                    text = if (isBulkCommandRunning) "Working…" else "☀ All On",
                    fontWeight = FontWeight.SemiBold
                )
            }
            OutlinedButton(
                onClick = { setRoomPower(false) },
                enabled = anyConfigured && currentRoomTotalCount > 0 && !isBulkCommandRunning && !isRefreshing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Text(
                    text = "☾ All Off",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Pinned error / status banners so HTTP/MQTT failures are always immediately visible
        if (!inlineError.isNullOrBlank()) {
            InlineErrorCard(
                title = "Lighting Error",
                message = inlineError.orEmpty(),
                onDismiss = { inlineError = null },
                onRetry = if (anyConfigured) {
                    { refreshAll() }
                } else null
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (!statusBanner.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SuccessBgDark,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = SuccessTextLight
                    )
                    TextButton(
                        onClick = { statusBanner = null },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("OK", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "cinema_mode_card") {
                CinemaModeCard(
                    onOpenStreaming = onOpenStreaming,
                    onLightsChanged = {
                        if (anyConfigured) {
                            refreshAll(tuyaCredentials, leproCredentials)
                        }
                    }
                )
            }

            item(key = "lighting_automations_card") {
                LightingAutomationsCard(
                    automations = automations,
                    runningAutomationId = runningAutomationId,
                    onToggleEnabled = { automation, enabled ->
                        automations = LightingAutomationManager.setAutomationEnabled(
                            context = context,
                            automationId = automation.id,
                            enabled = enabled,
                        )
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
                            statusBanner = null
                            try {
                                val res = LightingAutomationManager.executeAutomation(context, automation)
                                LightingAutomationManager.recordLastRunSummary(context, automation.id, res.summary)
                                automations = LightingAutomationManager.loadAutomations(context)
                                if (res.success) {
                                    statusBanner = res.summary
                                    if (anyConfigured) {
                                        refreshAll(tuyaCredentials, leproCredentials)
                                    }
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

            if (!anyConfigured) {
                item(key = "setup_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Connect Smart Lighting Clouds",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Connect Tuya Cloud (EU) for Tuya bulbs & IR lights, and/or Lepro+ for your Lepro smart bulbs.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { showTuyaSettingsDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("⚙ Open Tuya Settings")
                            }
                            OutlinedButton(
                                onClick = { showLeproSettingsDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("💡 Open Lepro+ Settings")
                            }
                        }
                    }
                }
            } else {
                // Combined Lights Section (Tuya + Lepro+)
                item(key = "bulbs_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Lights — ${selectedRoom.label}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$currentRoomTotalCount ${if (currentRoomTotalCount == 1) "light" else "lights"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (currentRoomTotalCount == 0) {
                    item(key = "bulbs_empty") {
                        val otherRoomCount = tuyaBulbsByRoom[selectedRoom.other()].orEmpty().size +
                            leproBulbsByRoom[selectedRoom.other()].orEmpty().size
                        EmptySectionCard(
                            text = when {
                                isRefreshing && !hasLoadedOnce -> "Loading Tuya & Lepro+ lights…"
                                otherRoomCount > 0 ->
                                    "No lights assigned to ${selectedRoom.label}. Check ${selectedRoom.other().label} ($otherRoomCount) to reassign lights here."
                                else ->
                                    "No controllable lights found. Tap ↻ to refresh or check your Tuya / Lepro+ settings."
                            }
                        )
                    }
                } else {
                    items(currentRoomTuyaBulbs, key = { "tuya_${it.id}" }) { device ->
                        BulbControlCard(
                            device = device,
                            assignedRoom = selectedRoom,
                            isBusy = device.id in busyTuyaDeviceIds || isBulkCommandRunning,
                            onToggle = { turnOn -> toggleTuyaBulb(device, turnOn) },
                            onBrightnessCommit = { percent -> setTuyaBulbBrightness(device, percent) },
                            onAssignRoom = { targetRoom ->
                                tuyaRoomAssignments = TuyaPrefs.setRoomAssignment(
                                    context = context,
                                    itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                                    room = targetRoom
                                )
                            }
                        )
                    }

                    items(currentRoomLeproBulbs, key = { "lepro_${it.id}" }) { device ->
                        LeproBulbControlCard(
                            device = device,
                            assignedRoom = selectedRoom,
                            isBusy = device.id in busyLeproDeviceIds || isBulkCommandRunning,
                            onToggle = { turnOn -> toggleLeproBulb(device, turnOn) },
                            onBrightnessCommit = { percent -> setLeproBulbBrightness(device, percent) },
                            onAssignRoom = { targetRoom ->
                                leproRoomAssignments = LeproPrefs.setRoomAssignment(
                                    context = context,
                                    itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                                    room = targetRoom
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    if (showTuyaSettingsDialog) {
        TuyaSettingsDialog(
            initialCredentials = tuyaCredentials,
            onDismiss = { showTuyaSettingsDialog = false },
            onSave = { accessId, accessSecret, userUid ->
                val saved = TuyaPrefs.saveCredentials(
                    context = context,
                    accessId = accessId,
                    accessSecret = accessSecret,
                    userUid = userUid
                )
                sharedTuyaClient.invalidateToken()
                tuyaCredentials = saved
                showTuyaSettingsDialog = false
                if (saved.isConfigured) {
                    refreshAll(tuyaCreds = saved, leproCreds = leproCredentials)
                }
            }
        )
    }

    if (showLeproSettingsDialog) {
        LeproSettingsDialog(
            initialCredentials = leproCredentials,
            onDismiss = { showLeproSettingsDialog = false },
            onSaveAndConnected = { savedCreds, discoveredDevices ->
                leproCredentials = savedCreds
                leproBulbs = discoveredDevices
                hasLoadedOnce = true
                inlineError = null
                statusBanner = "Connected to Lepro+ (${discoveredDevices.size} ${if (discoveredDevices.size == 1) "bulb" else "bulbs"})."
                showLeproSettingsDialog = false
            }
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
                statusBanner = if (updated.enabled) {
                    "Saved '${updated.name}' (${updated.formattedTime()} • ${updated.targetDescription()})."
                } else {
                    "Saved '${updated.name}' (disabled)."
                }
                editingAutomation = null
                isCreatingNewAutomation = false
            },
            onDelete = if (!isCreatingNewAutomation) {
                {
                    automations = LightingAutomationManager.deleteAutomation(context, draft.id)
                    statusBanner = "Deleted '${draft.name}'."
                    editingAutomation = null
                    isCreatingNewAutomation = false
                }
            } else {
                null
            },
        )
    }
}

@Composable
private fun BulbControlCard(
    device: TuyaDevice,
    assignedRoom: LightingRoom,
    isBusy: Boolean,
    onToggle: (Boolean) -> Unit,
    onBrightnessCommit: (Int) -> Unit,
    onAssignRoom: (LightingRoom) -> Unit
) {
    var sliderValue by remember(device.id, device.brightnessPercent) {
        mutableFloatStateOf(device.brightnessPercent.toFloat())
    }
    var isDraggingSlider by remember(device.id) { mutableStateOf(false) }

    val displayPercent = sliderValue.roundToInt().coerceIn(1, 100)
    val borderColor = if (device.isOn) {
        BulbOnGold.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (device.isOn) BulbOnGold.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (device.isOn) "☀" else "☾",
                        fontSize = 19.sp,
                        color = if (device.isOn) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (device.online) OnlineGreen else OfflineMuted)
                        )
                        val stateSummary = buildString {
                            append(if (device.online) "Online" else "Offline")
                            if (device.usesInfraredApi || device.isIrLightDevice) {
                                append(" • IR")
                            }
                            append(" • ")
                            append(if (device.isOn) "On" else "Off")
                            if (device.brightnessCode != null) {
                                append(" • $displayPercent%")
                            }
                        }
                        Text(
                            text = stateSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Switch(
                        checked = device.isOn,
                        onCheckedChange = { checked -> onToggle(checked) },
                        enabled = device.canTogglePower
                    )
                }
            }

            if (device.brightnessCode != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Brightness",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$displayPercent%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDraggingSlider || device.isOn) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = sliderValue,
                        onValueChange = { newVal ->
                            isDraggingSlider = true
                            sliderValue = newVal
                        },
                        onValueChangeFinished = {
                            isDraggingSlider = false
                            onBrightnessCommit(sliderValue.roundToInt().coerceIn(1, 100))
                        },
                        valueRange = 1f..100f,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            RoomAssignmentRow(
                assignedRoom = assignedRoom,
                onAssignRoom = onAssignRoom
            )
        }
    }
}

@Composable
private fun LeproBulbControlCard(
    device: LeproDevice,
    assignedRoom: LightingRoom,
    isBusy: Boolean,
    onToggle: (Boolean) -> Unit,
    onBrightnessCommit: (Int) -> Unit,
    onAssignRoom: (LightingRoom) -> Unit
) {
    var sliderValue by remember(device.id, device.brightnessPercent) {
        mutableFloatStateOf(device.brightnessPercent.toFloat())
    }
    var isDraggingSlider by remember(device.id) { mutableStateOf(false) }

    val displayPercent = sliderValue.roundToInt().coerceIn(1, 100)
    val borderColor = if (device.isOn) {
        BulbOnGold.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (device.isOn) BulbOnGold.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (device.isOn) "☀" else "☾",
                        fontSize = 19.sp,
                        color = if (device.isOn) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (device.online) OnlineGreen else OfflineMuted)
                        )
                        val stateSummary = buildString {
                            append(if (device.online) "Online" else "Offline")
                            append(" • Lepro+")
                            append(" • ")
                            append(if (device.isOn) "On" else "Off")
                            append(" • $displayPercent%")
                        }
                        Text(
                            text = stateSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Switch(
                        checked = device.isOn,
                        onCheckedChange = { checked -> onToggle(checked) }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Brightness",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$displayPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDraggingSlider || device.isOn) BulbOnGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(
                    value = sliderValue,
                    onValueChange = { newVal ->
                        isDraggingSlider = true
                        sliderValue = newVal
                    },
                    onValueChangeFinished = {
                        isDraggingSlider = false
                        onBrightnessCommit(sliderValue.roundToInt().coerceIn(1, 100))
                    },
                    valueRange = 1f..100f,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            RoomAssignmentRow(
                assignedRoom = assignedRoom,
                onAssignRoom = onAssignRoom
            )
        }
    }
}

@Composable
private fun RoomAssignmentRow(
    assignedRoom: LightingRoom,
    onAssignRoom: (LightingRoom) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Room:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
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
                    }
                )
            }
        }
    }
}

@Composable
private fun InlineErrorCard(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = ErrorBgDark,
        border = BorderStroke(1.dp, ErrorBorderRed)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = ErrorTextLight
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = ErrorTextLight
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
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
private fun EmptySectionCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LeproSettingsDialog(
    initialCredentials: LeproCredentials,
    onDismiss: () -> Unit,
    onSaveAndConnected: (credentials: LeproCredentials, devices: List<LeproDevice>) -> Unit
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
        password = password
    )

    AlertDialog(
        onDismissRequest = { if (!isTesting) onDismiss() },
        title = {
            Text(
                text = "Lepro+ Cloud Settings",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Endpoint: ${LeproCloudClient.DEFAULT_BASE_URL}\nUse your secondary Lepro+ account so your main app stays signed in. Stored locally on this device only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    singleLine = true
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
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(if (showPassword) "Hide" else "Show")
                        }
                    }
                )

                if (!testSuccessMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = SuccessBgDark,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = testSuccessMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = SuccessTextLight
                        )
                    }
                }

                if (!testErrorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = ErrorBgDark,
                        border = BorderStroke(1.dp, ErrorBorderRed)
                    ) {
                        Text(
                            text = testErrorMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = ErrorTextLight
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
                                password = draftCredentials.password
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
                enabled = draftCredentials.isConfigured && !isTesting
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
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
                enabled = !isTesting
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun TuyaSettingsDialog(
    initialCredentials: TuyaCredentials,
    onDismiss: () -> Unit,
    onSave: (accessId: String, accessSecret: String, userUid: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var accessId by remember { mutableStateOf(initialCredentials.accessId) }
    var accessSecret by remember { mutableStateOf(initialCredentials.accessSecret) }
    var userUid by remember { mutableStateOf(initialCredentials.userUid) }
    var showSecret by remember { mutableStateOf(false) }

    var isTesting by remember { mutableStateOf(false) }
    var testSuccessMessage by remember { mutableStateOf<String?>(null) }
    var testErrorMessage by remember { mutableStateOf<String?>(null) }

    val draftCredentials = TuyaCredentials(
        accessId = accessId.trim(),
        accessSecret = accessSecret.trim(),
        userUid = userUid.trim()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tuya Cloud Settings",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Endpoint: ${TuyaCloudClient.DEFAULT_BASE_URL}\nStored locally on this device only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    singleLine = true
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
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(if (showSecret) "Hide" else "Show")
                        }
                    }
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
                    singleLine = true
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
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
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
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = testSuccessMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = SuccessTextLight
                        )
                    }
                }

                if (!testErrorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = ErrorBgDark,
                        border = BorderStroke(1.dp, ErrorBorderRed)
                    ) {
                        Text(
                            text = testErrorMessage.orEmpty(),
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = ErrorTextLight
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(accessId, accessSecret, userUid) },
                enabled = draftCredentials.isConfigured && !isTesting
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun LightingAutomationsCard(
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
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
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
                                    .clickable { onEdit(automation) }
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
private fun LightingAutomationEditorDialog(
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

                // Action: Turn On / Turn Off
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
                        val onSelected = turnOn
                        if (onSelected) {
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

                // Daily Time Picker (Hour + Minute steppers + quick presets)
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
                        // Hour stepper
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

                        // Minute stepper (5-min increments)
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

                    // Quick time presets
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

                // Target Scope: All Lights / Living Room / Bedroom / Specific Lights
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

                // Enable toggle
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
                        )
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
