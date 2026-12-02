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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaCredentials
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val sharedTuyaClient = TuyaCloudClient()

private val BulbOnGold = Color(0xFFD8B76B)
private val OnlineGreen = Color(0xFF4CAF50)
private val OfflineMuted = Color(0xFF8A9690)
private val ErrorBorderRed = Color(0xFFE24C4B)
private val ErrorBgDark = Color(0xFF331818)
private val ErrorTextLight = Color(0xFFFFB4AB)
private val SuccessBgDark = Color(0xFF1A3024)
private val SuccessTextLight = Color(0xFFA7E3B8)

@Composable
internal fun LightingScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var credentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var roomAssignments by remember { mutableStateOf(TuyaPrefs.loadRoomAssignments(context)) }
    var selectedRoomKey by rememberSaveable { mutableStateOf(LightingRoom.LIVING_ROOM.key) }
    val selectedRoom = LightingRoom.fromKey(selectedRoomKey) ?: LightingRoom.LIVING_ROOM

    var bulbs by remember { mutableStateOf<List<TuyaDevice>>(emptyList()) }
    var scenes by remember { mutableStateOf<List<TuyaScene>>(emptyList()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isBulkCommandRunning by remember { mutableStateOf(false) }
    var busyDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busySceneIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var inlineError by remember { mutableStateOf<String?>(null) }
    var sceneLoadError by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var hasLoadedOnce by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }

    fun refreshAll(creds: TuyaCredentials = credentials) {
        if (!creds.isConfigured) {
            bulbs = emptyList()
            scenes = emptyList()
            inlineError = null
            sceneLoadError = null
            hasLoadedOnce = false
            return
        }
        scope.launch {
            isRefreshing = true
            inlineError = null
            sceneLoadError = null
            statusBanner = null

            try {
                val (devicesResult, scenesResult) = coroutineScope {
                    val devicesDeferred = async {
                        runCatching {
                            sharedTuyaClient.getUserDevices(creds, refreshStatuses = true)
                        }
                    }
                    val scenesDeferred = async {
                        runCatching {
                            sharedTuyaClient.getTapToRunScenes(creds)
                        }
                    }
                    devicesDeferred.await() to scenesDeferred.await()
                }

                devicesResult.onSuccess { allDevices ->
                    bulbs = allDevices.filter { it.isControllableLight }
                }.onFailure { err ->
                    inlineError = err.message ?: "Failed to load Tuya devices."
                }

                scenesResult.onSuccess { discoveredScenes ->
                    scenes = discoveredScenes
                }.onFailure { err ->
                    sceneLoadError = err.message ?: "Failed to load Tap-to-Run scenes."
                }

                hasLoadedOnce = true
            } finally {
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(credentials) {
        if (credentials.isConfigured) {
            refreshAll(credentials)
        }
    }

    val bulbsByRoom = remember(bulbs, roomAssignments) {
        bulbs.groupBy { device ->
            TuyaPrefs.resolveRoom(
                assignments = roomAssignments,
                itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                itemName = device.name
            )
        }
    }
    val scenesByRoom = remember(scenes, roomAssignments) {
        scenes.groupBy { scene ->
            TuyaPrefs.resolveRoom(
                assignments = roomAssignments,
                itemKey = TuyaPrefs.sceneAssignmentKey(scene.id),
                itemName = scene.name
            )
        }
    }

    val currentRoomBulbs = bulbsByRoom[selectedRoom].orEmpty()
    val currentRoomScenes = scenesByRoom[selectedRoom].orEmpty()

    fun toggleBulb(device: TuyaDevice, turnOn: Boolean) {
        val switchCode = device.switchCode
        if (switchCode == null) {
            inlineError = "${device.name} does not expose a supported power control (switch_led, switch_1, switch, or power)."
            return
        }
        val commandValue = device.powerCommandValue(switchCode, turnOn)
        scope.launch {
            busyDeviceIds = busyDeviceIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.setDevicePower(
                    credentials = credentials,
                    deviceId = device.id,
                    switchCode = switchCode,
                    isOn = turnOn,
                    commandValue = commandValue
                )
                bulbs = bulbs.map { item ->
                    if (item.id == device.id) item.withUpdatedStatus(switchCode, commandValue) else item
                }
                statusBanner = "${device.name} turned ${if (turnOn) "on" else "off"}."
            } catch (e: Exception) {
                inlineError = "${device.name}: ${e.message ?: "command failed"}"
            } finally {
                busyDeviceIds = busyDeviceIds - device.id
            }
        }
    }

    fun setBulbBrightness(device: TuyaDevice, targetPercent: Int) {
        val brightnessCode = device.brightnessCode ?: return
        val rawValue = device.percentToRawBrightness(targetPercent)
        val switchCodeToTurnOn = if (!device.isOn) device.switchCode else null
        scope.launch {
            busyDeviceIds = busyDeviceIds + device.id
            inlineError = null
            try {
                sharedTuyaClient.setDeviceBrightness(
                    credentials = credentials,
                    deviceId = device.id,
                    brightnessCode = brightnessCode,
                    brightnessValue = rawValue,
                    turnOnSwitchCode = switchCodeToTurnOn
                )
                bulbs = bulbs.map { item ->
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
                inlineError = "${device.name}: ${e.message ?: "brightness command failed"}"
            } finally {
                busyDeviceIds = busyDeviceIds - device.id
            }
        }
    }

    fun setRoomPower(turnOn: Boolean) {
        val targets = currentRoomBulbs.filter { it.switchCode != null }
        if (targets.isEmpty()) {
            statusBanner = "No controllable lights in ${selectedRoom.label}."
            return
        }
        scope.launch {
            isBulkCommandRunning = true
            inlineError = null
            statusBanner = null
            try {
                val results = coroutineScope {
                    targets.map { device ->
                        async {
                            val code = device.switchCode!!
                            val commandValue = device.powerCommandValue(code, turnOn)
                            val outcome = runCatching {
                                sharedTuyaClient.setDevicePower(
                                    credentials = credentials,
                                    deviceId = device.id,
                                    switchCode = code,
                                    isOn = turnOn,
                                    commandValue = commandValue
                                )
                            }
                            Triple(device, code to commandValue, outcome)
                        }
                    }.awaitAll()
                }

                val succeededById = results
                    .filter { it.third.isSuccess }
                    .associate { it.first.id to it.second }
                if (succeededById.isNotEmpty()) {
                    bulbs = bulbs.map { item ->
                        val update = succeededById[item.id]
                        if (update != null) item.withUpdatedStatus(update.first, update.second) else item
                    }
                }

                val failures = results.mapNotNull { (device, _, outcome) ->
                    outcome.exceptionOrNull()?.let { err ->
                        "${device.name}: ${err.message ?: "failed"}"
                    }
                }
                if (failures.isNotEmpty()) {
                    inlineError = failures.joinToString("\n")
                }
                if (succeededById.isNotEmpty()) {
                    val action = if (turnOn) "on" else "off"
                    statusBanner = "Turned $action ${succeededById.size}/${targets.size} lights in ${selectedRoom.label}."
                }
            } finally {
                isBulkCommandRunning = false
            }
        }
    }

    fun triggerTapToRunScene(scene: TuyaScene) {
        scope.launch {
            busySceneIds = busySceneIds + scene.id
            inlineError = null
            try {
                sharedTuyaClient.triggerScene(credentials, scene)
                statusBanner = "Triggered scene \"${scene.name}\"."
            } catch (e: Exception) {
                inlineError = "Scene \"${scene.name}\": ${e.message ?: "trigger failed"}"
            } finally {
                busySceneIds = busySceneIds - scene.id
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Top bar: Back, Title, Refresh, Settings Gear
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("← Back")
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lighting",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        !credentials.isConfigured -> "Tap ⚙ to configure Tuya EU"
                        isRefreshing -> "Syncing with Tuya Cloud…"
                        else -> "Tuya Cloud EU • ${bulbs.size} lights, ${scenes.size} scenes"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = { refreshAll() },
                enabled = credentials.isConfigured && !isRefreshing,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("↻", fontSize = 17.sp)
                }
            }

            OutlinedButton(
                onClick = { showSettingsDialog = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("⚙", fontSize = 17.sp)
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
                    val count = bulbsByRoom[room].orEmpty().size + scenesByRoom[room].orEmpty().size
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

        // Master All On / All Off Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { setRoomPower(true) },
                enabled = credentials.isConfigured && currentRoomBulbs.isNotEmpty() && !isBulkCommandRunning && !isRefreshing,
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
                enabled = credentials.isConfigured && currentRoomBulbs.isNotEmpty() && !isBulkCommandRunning && !isRefreshing,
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

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!inlineError.isNullOrBlank()) {
                item(key = "inline_error") {
                    InlineErrorCard(
                        title = "Tuya Error",
                        message = inlineError.orEmpty(),
                        onDismiss = { inlineError = null },
                        onRetry = if (credentials.isConfigured) {
                            { refreshAll() }
                        } else null
                    )
                }
            }

            if (!statusBanner.isNullOrBlank()) {
                item(key = "status_banner") {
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
                }
            }

            if (!credentials.isConfigured) {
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
                                text = "Connect Tuya Cloud (EU)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Enter your Tuya IoT Project Access ID, Access Secret, and linked app User UID to control smart bulbs and Tap-to-Run IR lighting scenes.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { showSettingsDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("⚙ Open Tuya Settings")
                            }
                        }
                    }
                }
            } else {
                // Lights & IR Devices Section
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
                            text = "${currentRoomBulbs.size} ${if (currentRoomBulbs.size == 1) "light" else "lights"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (currentRoomBulbs.isEmpty()) {
                    item(key = "bulbs_empty") {
                        val otherRoomCount = bulbsByRoom[selectedRoom.other()].orEmpty().size
                        EmptySectionCard(
                            text = when {
                                isRefreshing && !hasLoadedOnce -> "Loading Tuya devices…"
                                otherRoomCount > 0 ->
                                    "No lights assigned to ${selectedRoom.label}. Check ${selectedRoom.other().label} ($otherRoomCount) to reassign lights here."
                                else ->
                                    "No controllable Tuya lights found. Tap ↻ to refresh or check your User UID in ⚙ Settings."
                            }
                        )
                    }
                } else {
                    items(currentRoomBulbs, key = { "bulb_${it.id}" }) { device ->
                        BulbControlCard(
                            device = device,
                            assignedRoom = selectedRoom,
                            isBusy = device.id in busyDeviceIds || isBulkCommandRunning,
                            onToggle = { turnOn -> toggleBulb(device, turnOn) },
                            onBrightnessCommit = { percent -> setBulbBrightness(device, percent) },
                            onAssignRoom = { targetRoom ->
                                roomAssignments = TuyaPrefs.setRoomAssignment(
                                    context = context,
                                    itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                                    room = targetRoom
                                )
                            }
                        )
                    }
                }

                // Scenes / IR Lights Section
                item(key = "scenes_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Scenes / IR Lights",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${currentRoomScenes.size} in ${selectedRoom.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Tap-to-Run scenes (e.g. Spots & Brothers)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!sceneLoadError.isNullOrBlank()) {
                    item(key = "scene_load_error") {
                        InlineErrorCard(
                            title = "Could not load Tap-to-Run scenes",
                            message = sceneLoadError.orEmpty(),
                            onDismiss = { sceneLoadError = null },
                            onRetry = { refreshAll() }
                        )
                    }
                }

                if (currentRoomScenes.isEmpty() && sceneLoadError.isNullOrBlank()) {
                    item(key = "scenes_empty") {
                        val otherRoomSceneCount = scenesByRoom[selectedRoom.other()].orEmpty().size
                        EmptySectionCard(
                            text = when {
                                isRefreshing && !hasLoadedOnce -> "Loading Tap-to-Run scenes…"
                                otherRoomSceneCount > 0 ->
                                    "No scenes assigned to ${selectedRoom.label}. Check ${selectedRoom.other().label} ($otherRoomSceneCount) to reassign scenes here."
                                else ->
                                    "No Tap-to-Run scenes found for this Tuya home."
                            }
                        )
                    }
                } else {
                    items(currentRoomScenes, key = { "scene_${it.id}" }) { scene ->
                        SceneTriggerCard(
                            scene = scene,
                            assignedRoom = selectedRoom,
                            isBusy = scene.id in busySceneIds,
                            onTrigger = { triggerTapToRunScene(scene) },
                            onAssignRoom = { targetRoom ->
                                roomAssignments = TuyaPrefs.setRoomAssignment(
                                    context = context,
                                    itemKey = TuyaPrefs.sceneAssignmentKey(scene.id),
                                    room = targetRoom
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        TuyaSettingsDialog(
            initialCredentials = credentials,
            onDismiss = { showSettingsDialog = false },
            onSave = { accessId, accessSecret, userUid ->
                val saved = TuyaPrefs.saveCredentials(
                    context = context,
                    accessId = accessId,
                    accessSecret = accessSecret,
                    userUid = userUid
                )
                sharedTuyaClient.invalidateToken()
                credentials = saved
                showSettingsDialog = false
                if (saved.isConfigured) {
                    refreshAll(saved)
                }
            }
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
                            if (device.isIrLightDevice) {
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
                        enabled = device.switchCode != null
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
private fun SceneTriggerCard(
    scene: TuyaScene,
    assignedRoom: LightingRoom,
    isBusy: Boolean,
    onTrigger: () -> Unit,
    onAssignRoom: (LightingRoom) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onTrigger,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Triggering ${scene.name}…")
                } else {
                    Text(
                        text = "✦  ${scene.name}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                                    append(" (${result.lightCount} light(s))")
                                    append(" and ${result.sceneCount} Tap-to-Run scene(s).")
                                    if (!result.sceneWarning.isNullOrBlank()) {
                                        append("\nScene note: ${result.sceneWarning}")
                                    }
                                }
                            } catch (e: Exception) {
                                testErrorMessage = e.message ?: "Connection test failed."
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
