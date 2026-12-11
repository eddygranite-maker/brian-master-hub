package com.example.aibutlerbrian.cinema

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.tuya.TuyaLocalClient
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val CinemaBangAccent = Color(0xFFFF7A2F)
private val CinemaBangSuccessBg = Color(0xFF1A3024)
private val CinemaBangSuccessText = Color(0xFFA7E3B8)
private val CinemaBangErrorBg = Color(0xFF331818)
private val CinemaBangErrorText = Color(0xFFFFB4AB)
private val CinemaBangErrorBorder = Color(0xFFE24C4B)

/**
 * Lighting Setup configuration card for "Cinema Bang" local impact-flash mode (Little Lamp).
 */
@Composable
fun CinemaBangConfigCard(
    onStatusMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bangState by CinemaBangService.state.collectAsState()
    val testClient = remember { TuyaLocalClient() }

    var config by remember { mutableStateOf(CinemaBangPrefs.loadConfig(context)) }
    var deviceIdInput by remember { mutableStateOf(config.deviceId) }
    var localKeyInput by remember { mutableStateOf(config.localKey) }
    var localIpInput by remember { mutableStateOf(config.localIp) }
    var sensitivitySlider by remember { mutableFloatStateOf(config.safeSensitivity) }
    var baselineSlider by remember { mutableIntStateOf(config.safeBaselineBrightness) }

    var showProtocolMenu by remember { mutableStateOf(false) }
    var isScanningLan by remember { mutableStateOf(false) }
    var isTestingFlash by remember { mutableStateOf(false) }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    fun persistConfig(updated: CinemaBangConfig) {
        val saved = CinemaBangPrefs.saveConfig(context, updated)
        config = saved
        deviceIdInput = saved.deviceId
        localKeyInput = saved.localKey
        localIpInput = saved.localIp
        sensitivitySlider = saved.safeSensitivity
        baselineSlider = saved.safeBaselineBrightness
        CinemaBangService.reloadConfig(context)
    }

    fun currentDraftConfig(): CinemaBangConfig = config.copy(
        deviceId = deviceIdInput.trim(),
        localKey = localKeyInput,
        localIp = localIpInput.trim(),
        bassSensitivity = sensitivitySlider,
        baselineBrightnessPercent = baselineSlider,
    )

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            val saved = CinemaBangPrefs.saveConfig(context, currentDraftConfig())
            config = saved
            CinemaBangService.start(context)
            feedbackIsError = false
            feedbackText = "Cinema Bang listener started."
            onStatusMessage("Cinema Bang armed on ${saved.localIp.ifBlank { "Little Lamp" }}.")
        } else {
            feedbackIsError = true
            feedbackText = "Microphone permission is required to listen for bass impacts."
        }
    }

    fun startOrStopCinemaBang() {
        if (bangState.isRunning) {
            CinemaBangService.stop(context)
            feedbackIsError = false
            feedbackText = "Cinema Bang stopped."
            onStatusMessage("Cinema Bang stopped.")
            return
        }
        val draft = currentDraftConfig()
        persistConfig(draft)
        val validationError = TuyaLocalClient.validateConfig(draft)
        if (validationError != null) {
            feedbackIsError = true
            feedbackText = validationError
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        CinemaBangService.start(context)
        feedbackIsError = false
        feedbackText = "Cinema Bang active on ${draft.localIp} (v${draft.protocol.version})."
        onStatusMessage("Cinema Bang started for Little Lamp (${draft.localIp}).")
    }

    // Surface service-reported errors directly in the config card
    LaunchedEffect(bangState.lastError) {
        val err = bangState.lastError
        if (!err.isNullOrBlank()) {
            feedbackIsError = true
            feedbackText = err
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (bangState.isRunning) 1.5.dp else 1.dp,
            color = if (bangState.isRunning) CinemaBangAccent else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + Live status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "💥 Cinema Bang (Little Lamp LAN)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Zero-lag local TCP 6668 bass-impact flash (category: ${config.category})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (bangState.isRunning) CinemaBangAccent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (bangState.isRunning) CinemaBangAccent else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (bangState.isRunning) CinemaBangAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                        )
                        Text(
                            text = if (bangState.isRunning) "LIVE" else "OFF",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (bangState.isRunning) CinemaBangAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Device ID & Local Key (pre-filled defaults for Little Lamp, editable)
            OutlinedTextField(
                value = deviceIdInput,
                onValueChange = {
                    deviceIdInput = it
                    persistConfig(currentDraftConfig().copy(deviceId = it.trim()))
                },
                label = { Text("Device ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = localKeyInput,
                onValueChange = {
                    localKeyInput = it
                    persistConfig(currentDraftConfig().copy(localKey = it))
                },
                label = { Text("Local Key (16 chars)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // Local IP + Scan LAN button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = localIpInput,
                    onValueChange = {
                        localIpInput = it
                        persistConfig(currentDraftConfig().copy(localIp = it.trim()))
                    },
                    label = { Text("Local IP (LAN)") },
                    placeholder = { Text("e.g. 192.168.0.55") },
                    singleLine = true,
                    modifier = Modifier.weight(1.35f),
                )

                OutlinedButton(
                    onClick = {
                        if (isScanningLan) return@OutlinedButton
                        scope.launch {
                            isScanningLan = true
                            feedbackText = null
                            try {
                                val targetId = deviceIdInput.trim()
                                val scan = TuyaLocalClient.scanLanForDevice(
                                    targetDeviceId = targetId,
                                    timeoutMs = 5_500L,
                                )
                                scan.onSuccess { res ->
                                    val found = res.matchedDevice
                                    if (found != null) {
                                        localIpInput = found.ip
                                        persistConfig(
                                            currentDraftConfig().copy(
                                                localIp = found.ip,
                                                protocol = found.protocol,
                                            )
                                        )
                                        feedbackIsError = false
                                        feedbackText = "Found Little Lamp at ${found.ip} (Protocol v${found.protocol.version}, UDP ${found.sourcePort})."
                                        onStatusMessage("Cinema Bang LAN scan matched ${found.ip} (v${found.protocol.version}).")
                                    } else if (res.allDevices.isNotEmpty()) {
                                        val listText = res.allDevices.joinToString { "${it.deviceId.take(8)}…@${it.ip}(v${it.protocol.version})" }
                                        feedbackIsError = true
                                        feedbackText = "Device $targetId not heard on UDP 6666/6667. Heard other Tuya devices: $listText"
                                    } else {
                                        feedbackIsError = true
                                        feedbackText = "No Tuya UDP broadcasts heard on 6666/6667 in 5.5s. Confirm phone & bulb share the same Wi-Fi LAN or enter IP manually."
                                    }
                                }.onFailure { err ->
                                    feedbackIsError = true
                                    feedbackText = err.message ?: "LAN scan failed."
                                }
                            } finally {
                                isScanningLan = false
                            }
                        }
                    },
                    enabled = !isScanningLan,
                    modifier = Modifier.weight(0.95f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 14.dp),
                ) {
                    if (isScanningLan) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan…", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("Scan LAN", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }

            // Protocol Version dropdown (3.3 / 3.4 / 3.5) + DP 27 fallback toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showProtocolMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "Protocol: v${config.protocol.version} ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    DropdownMenu(
                        expanded = showProtocolMenu,
                        onDismissRequest = { showProtocolMenu = false },
                    ) {
                        TuyaLocalProtocol.entries.forEach { proto ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = when (proto) {
                                            TuyaLocalProtocol.V3_3 -> "v3.3 (AES-ECB + CRC32)"
                                            TuyaLocalProtocol.V3_4 -> "v3.4 (Session AES-ECB + HMAC)"
                                            TuyaLocalProtocol.V3_5 -> "v3.5 (Session AES-GCM 6699)"
                                        }
                                    )
                                },
                                onClick = {
                                    showProtocolMenu = false
                                    persistConfig(currentDraftConfig().copy(protocol = proto))
                                },
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        persistConfig(currentDraftConfig().copy(useDp27MusicData = !config.useDp27MusicData))
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = if (config.useDp27MusicData) "Mode: DP 27" else "Mode: DP 20/22/24",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Test Flash + Start / Stop buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (isTestingFlash) return@OutlinedButton
                        val draft = currentDraftConfig()
                        persistConfig(draft)
                        scope.launch {
                            isTestingFlash = true
                            feedbackText = null
                            try {
                                val res = testClient.triggerImpactFlash(draft)
                                res.onSuccess { msg ->
                                    feedbackIsError = false
                                    feedbackText = msg
                                    onStatusMessage(msg)
                                }.onFailure { err ->
                                    feedbackIsError = true
                                    feedbackText = err.message ?: "Test flash failed."
                                }
                            } finally {
                                isTestingFlash = false
                            }
                        }
                    },
                    enabled = !isTestingFlash,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    if (isTestingFlash) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Flashing…", fontSize = 12.sp)
                    } else {
                        Text("⚡ Test Flash", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Button(
                    onClick = ::startOrStopCinemaBang,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    Text(
                        text = if (bangState.isRunning) "■ Stop Listener" else "▶ Start Listener",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (!feedbackText.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = if (feedbackIsError) CinemaBangErrorBg else CinemaBangSuccessBg,
                    border = BorderStroke(
                        1.dp,
                        if (feedbackIsError) CinemaBangErrorBorder else MaterialTheme.colorScheme.outline,
                    ),
                ) {
                    Text(
                        text = feedbackText.orEmpty(),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (feedbackIsError) CinemaBangErrorText else CinemaBangSuccessText,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Live Bass Meter Bar
            val previewThresholdMultiplier = currentDraftConfig().spikeThresholdMultiplier
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (bangState.isRunning) {
                            "Live Bass Meter (<180Hz) • ${bangState.flashCount} flash${if (bangState.flashCount == 1) "" else "es"}"
                        } else {
                            "Live Bass Meter (start listener to tune live)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f× spike", previewThresholdMultiplier),
                        style = MaterialTheme.typography.labelSmall,
                        color = CinemaBangAccent,
                        fontWeight = FontWeight.Bold,
                    )
                }

                BassLevelMeterBar(
                    bassLevel = if (bangState.isRunning) bangState.bassLevel else 0f,
                    baselineLevel = if (bangState.isRunning) bangState.baselineLevel else 0f,
                    thresholdLevel = if (bangState.isRunning) {
                        bangState.thresholdLevel
                    } else {
                        ((1.1f - sensitivitySlider) * 0.7f).coerceIn(0.15f, 0.85f)
                    },
                    isRunning = bangState.isRunning,
                )
            }

            // Bass Sensitivity slider
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Bass Sensitivity",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${(sensitivitySlider * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = sensitivitySlider,
                    onValueChange = { sensitivitySlider = it },
                    onValueChangeFinished = {
                        persistConfig(currentDraftConfig().copy(bassSensitivity = sensitivitySlider))
                    },
                    valueRange = CinemaBangPrefs.MIN_SENSITIVITY..CinemaBangPrefs.MAX_SENSITIVITY,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Cinema Baseline Brightness slider (default 12%)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cinema Baseline Brightness (warm dim)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "$baselineSlider%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = baselineSlider.toFloat(),
                    onValueChange = { baselineSlider = it.roundToInt().coerceIn(1, 50) },
                    onValueChangeFinished = {
                        persistConfig(currentDraftConfig().copy(baselineBrightnessPercent = baselineSlider))
                    },
                    valueRange = 1f..50f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Auto-start with Cinema Mode (and auto-stop on Goodnight)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-start with Cinema Mode",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Arms Cinema Bang when Cinema Mode runs and stops it on Goodnight.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.autoStartWithCinemaMode,
                    onCheckedChange = { enabled ->
                        persistConfig(currentDraftConfig().copy(autoStartWithCinemaMode = enabled))
                    },
                )
            }
        }
    }
}

@Composable
private fun BassLevelMeterBar(
    bassLevel: Float,
    baselineLevel: Float,
    thresholdLevel: Float,
    isRunning: Boolean,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val baselineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val clampedBass = bassLevel.coerceIn(0f, 1f)
    val clampedBase = baselineLevel.coerceIn(0f, 1f)
    val clampedThresh = thresholdLevel.coerceIn(0.05f, 0.98f)
    val activeFillColor = if (clampedBass >= clampedThresh && isRunning) {
        CinemaBangAccent
    } else {
        Color(0xFFD8B76B)
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(trackColor),
    ) {
        val w = size.width
        val h = size.height
        val corner = CornerRadius(h / 2f, h / 2f)

        // Ambient 3-second baseline band
        if (clampedBase > 0f) {
            drawRoundRect(
                color = baselineColor,
                topLeft = Offset.Zero,
                size = Size(w * clampedBase, h),
                cornerRadius = corner,
            )
        }

        // Live bass RMS level bar
        if (clampedBass > 0f) {
            drawRoundRect(
                color = activeFillColor,
                topLeft = Offset.Zero,
                size = Size(w * clampedBass, h),
                cornerRadius = corner,
            )
        }

        // Trigger threshold vertical marker line
        val markerX = (w * clampedThresh).coerceIn(2f, w - 2f)
        drawLine(
            color = CinemaBangAccent,
            start = Offset(markerX, 0f),
            end = Offset(markerX, h),
            strokeWidth = 4f,
        )
    }
}
