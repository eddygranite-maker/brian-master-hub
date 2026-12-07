package com.example.aibutlerbrian.cinema

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val CinemaGold = Color(0xFFD8B76B)
private val CinemaAmber = Color(0xFFFFB74D)
private val CinemaSurfaceHighlight = Color(0xFF231F16)

@Composable
internal fun CinemaModeCard(
    onOpenStreaming: () -> Unit,
    onLightsChanged: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cinemaState by CinemaModeManager.state.collectAsState()
    var settings by remember { mutableStateOf(CinemaPrefs.loadSettings(context)) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    val isActive = cinemaState.phase != CinemaPhase.INACTIVE
    val isIntermission = cinemaState.phase == CinemaPhase.INTERMISSION

    val borderColor = when (cinemaState.phase) {
        CinemaPhase.ACTIVE -> CinemaGold.copy(alpha = 0.8f)
        CinemaPhase.INTERMISSION -> CinemaAmber.copy(alpha = 0.85f)
        CinemaPhase.INACTIVE -> MaterialTheme.colorScheme.outlineVariant
    }

    val containerColor = when (cinemaState.phase) {
        CinemaPhase.ACTIVE, CinemaPhase.INTERMISSION -> CinemaSurfaceHighlight
        CinemaPhase.INACTIVE -> MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top header: icon + title + active badge + gear icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (isActive) CinemaGold.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "🎬",
                        fontSize = 19.sp
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Cinema Mode",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val (badgeText, badgeBg, badgeFg) = when (cinemaState.phase) {
                            CinemaPhase.ACTIVE -> Triple(
                                "ACTIVE • ${cinemaState.activeDimPercent}%",
                                CinemaGold.copy(alpha = 0.22f),
                                CinemaGold
                            )
                            CinemaPhase.INTERMISSION -> Triple(
                                "INTERMISSION • 80%",
                                CinemaAmber.copy(alpha = 0.24f),
                                CinemaAmber
                            )
                            CinemaPhase.INACTIVE -> Triple(
                                "OFF",
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = badgeBg,
                            border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = badgeText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                color = badgeFg,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    Text(
                        text = cinemaState.statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        settings = CinemaPrefs.loadSettings(context)
                        showSettingsDialog = true
                    },
                    enabled = !cinemaState.isRunning,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("⚙", fontSize = 16.sp)
                }
            }

            // Action row
            if (!isActive) {
                Button(
                    onClick = {
                        scope.launch {
                            val result = CinemaModeManager.activateCinema(context)
                            onLightsChanged()
                            if (result.shouldOpenStreamingScreen) {
                                onOpenStreaming()
                            }
                        }
                    },
                    enabled = !cinemaState.isRunning,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 11.dp)
                ) {
                    if (cinemaState.isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Activating Cinema Mode…", fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            text = "🎬 Activate Cinema Mode (${settings.dimPercent}%)",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                CinemaModeManager.toggleIntermission(context)
                                onLightsChanged()
                            }
                        },
                        enabled = !cinemaState.isRunning,
                        modifier = Modifier.weight(1.45f),
                        shape = RoundedCornerShape(14.dp),
                        colors = if (isIntermission) {
                            ButtonDefaults.buttonColors(
                                containerColor = CinemaGold,
                                contentColor = Color(0xFF14120C)
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                    ) {
                        if (cinemaState.isRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Working…", fontWeight = FontWeight.SemiBold)
                        } else {
                            Text(
                                text = if (isIntermission) "▶ Resume Cinema" else "⏸ Pause / Intermission",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                CinemaModeManager.exitCinema(context)
                                onLightsChanged()
                            }
                        },
                        enabled = !cinemaState.isRunning,
                        modifier = Modifier.weight(0.85f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = "Exit",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        CinemaSettingsDialog(
            initialSettings = settings,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                settings = CinemaPrefs.saveSettings(context, updated)
                showSettingsDialog = false
            }
        )
    }
}

@Composable
private fun CinemaSettingsDialog(
    initialSettings: CinemaSettings,
    onDismiss: () -> Unit,
    onSave: (CinemaSettings) -> Unit
) {
    var dimSlider by remember { mutableFloatStateOf(initialSettings.dimPercent.toFloat()) }
    var autoLaunch by remember { mutableStateOf(initialSettings.autoLaunch) }
    var pauseKeyMode by remember { mutableStateOf(initialSettings.pauseKeyMode) }
    val dimPercent = dimSlider.roundToInt()
        .coerceIn(CinemaSettings.MIN_DIM_PERCENT, CinemaSettings.MAX_DIM_PERCENT)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Cinema Mode Settings",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Cinema dim percentage (5%–40%)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Cinema Dim Level",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "$dimPercent%",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CinemaGold
                        )
                    }
                    Slider(
                        value = dimSlider,
                        onValueChange = { dimSlider = it },
                        valueRange = CinemaSettings.MIN_DIM_PERCENT.toFloat()..CinemaSettings.MAX_DIM_PERCENT.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Applies to little lamp & Living Room Lepro bulbs (5%–40%).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 2. Pause keycode mode (Play/Pause 85 vs Pause 127)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Intermission Pause Keycode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CinemaPauseKeyMode.entries.forEach { mode ->
                            val selected = mode == pauseKeyMode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { pauseKeyMode = mode },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color.Transparent
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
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

                // 3. Auto-launch TV app
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "On Activate: Launch",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    CinemaAutoLaunch.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { autoLaunch = option }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = option == autoLaunch,
                                onClick = { autoLaunch = option }
                            )
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (option == autoLaunch) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        CinemaSettings(
                            dimPercent = dimPercent,
                            autoLaunch = autoLaunch,
                            pauseKeyMode = pauseKeyMode
                        )
                    )
                }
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
