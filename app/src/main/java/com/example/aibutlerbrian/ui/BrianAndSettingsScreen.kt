package com.example.aibutlerbrian.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.BuildConfig
import com.example.aibutlerbrian.briefing.MorningBriefingConfig
import com.example.aibutlerbrian.briefing.MorningBriefingScheduler
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.ui.theme.BrianThemePreset
import com.example.aibutlerbrian.ui.theme.BrianThemeStore
import com.example.aibutlerbrian.voice.BrianVoiceCommandRouter
import com.example.aibutlerbrian.voice.BrianWakeWordService
import com.example.aibutlerbrian.voice.GeminiLiveConfig
import com.example.aibutlerbrian.voice.LiveVoicePrefs
import com.example.aibutlerbrian.voice.WakeWordPrefs
import com.example.aibutlerbrian.voice.WakeWordSensitivityPreset
import com.example.aibutlerbrian.voice.WakeWordTuning
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * Page 6: Live Brian & Settings.
 * - Top Section — Live Brian: dedicated voice/assistant interface, status indicator,
 *   quick voice triggers, wake-word controls, and one-tap scene/voice command triggers.
 * - Bottom Section — Settings: Tuya Cloud & Lepro+ API keys, Morning Briefing, Theme,
 *   TV IP summary, and system/permissions status.
 */
@Composable
internal fun BrianAndSettingsScreen(
    voiceMessage: String,
    onLiveVoice: () -> Unit,
    onOpenLightingSetup: () -> Unit,
    onOpenRemote: () -> Unit,
    onVoiceStatusUpdate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val themePreset by BrianThemeStore.preset.collectAsState()
    var liveVoiceConfig by remember { mutableStateOf(LiveVoicePrefs.load(context)) }
    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var briefingConfig by remember { mutableStateOf(MorningBriefingScheduler.loadConfig(context)) }
    var showLiveVoiceDialog by remember { mutableStateOf(false) }
    var showTuyaDialog by remember { mutableStateOf(false) }
    var showLeproDialog by remember { mutableStateOf(false) }
    var showBriefingLocationDialog by remember { mutableStateOf(false) }

    var wakeWordActive by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var wakeWordSensitivity by remember {
        mutableFloatStateOf(WakeWordPrefs.loadSensitivity(context))
    }
    var runningQuickCommand by remember { mutableStateOf<String?>(null) }

    fun checkNotificationsGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    var canScheduleExactAlarms by remember {
        mutableStateOf(MorningBriefingScheduler.canScheduleExactAlarms(context))
    }
    var hasNotificationPermission by remember {
        mutableStateOf(checkNotificationsGranted())
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted || checkNotificationsGranted()
        if (granted) {
            onVoiceStatusUpdate("Notifications enabled for Brian's Morning Briefing.")
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canScheduleExactAlarms = MorningBriefingScheduler.canScheduleExactAlarms(context)
                hasNotificationPermission = checkNotificationsGranted()
                briefingConfig = MorningBriefingScheduler.loadConfig(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openBriefingTimePicker() {
        TimePickerDialog(
            context,
            { _, selectedHour, selectedMinute ->
                briefingConfig = MorningBriefingScheduler.saveConfig(
                    context,
                    briefingConfig.copy(hour = selectedHour, minute = selectedMinute),
                )
                onVoiceStatusUpdate("Morning Briefing time set to ${briefingConfig.formattedTime}.")
            },
            briefingConfig.hour,
            briefingConfig.minute,
            true,
        ).show()
    }

    fun requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}"),
                    )
                )
            }
        }
    }

    fun requestNotificationsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val hasMicPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
    val hasCalendarPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED
    val livingRoomTvIp = remember { loadRoomHost(context, TvRoom.LIVING_ROOM).ifBlank { DEFAULT_LIVING_ROOM_IP } }

    fun toggleWakeWord(enable: Boolean) {
        if (enable && !hasMicPermission) {
            onVoiceStatusUpdate("Microphone permission is required for Hey Brian wake-word listening.")
            return
        }
        val intent = Intent(context, BrianWakeWordService::class.java)
        if (enable) {
            ContextCompat.startForegroundService(context, intent)
            wakeWordActive = true
            val tuning = WakeWordTuning.fromSensitivity(wakeWordSensitivity)
            onVoiceStatusUpdate("Started offline 'Hey Brian' wake-word listener (${tuning.levelLabel} • ${tuning.sensitivityPercent}%).")
        } else {
            context.stopService(intent)
            wakeWordActive = false
            onVoiceStatusUpdate("Stopped 'Hey Brian' wake-word listener.")
        }
    }

    fun applyWakeWordSensitivity(newValue: Float) {
        val saved = WakeWordPrefs.saveSensitivity(context, newValue)
        wakeWordSensitivity = saved
        val tuning = WakeWordTuning.fromSensitivity(saved)
        if (wakeWordActive && hasMicPermission) {
            val reloadIntent = Intent(context, BrianWakeWordService::class.java).apply {
                action = BrianWakeWordService.ACTION_RELOAD
            }
            ContextCompat.startForegroundService(context, reloadIntent)
            onVoiceStatusUpdate(
                "Wake-word sensitivity set to ${tuning.levelLabel} (${tuning.sensitivityPercent}%) — listener reloaded."
            )
        } else {
            onVoiceStatusUpdate(
                "Wake-word sensitivity saved: ${tuning.levelLabel} (${tuning.sensitivityPercent}%)."
            )
        }
    }

    fun runQuickVoicePhrase(phrase: String) {
        if (runningQuickCommand != null) return
        scope.launch {
            runningQuickCommand = phrase
            try {
                val res = BrianVoiceCommandRouter.route(context, phrase)
                onVoiceStatusUpdate(res?.message ?: "No route matched for '$phrase'.")
            } finally {
                runningQuickCommand = null
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Brian & Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Live voice assistant & system preferences",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (hasMicPermission && wakeWordActive) SuccessBgDark else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (hasMicPermission && wakeWordActive) OnlineGreen.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (hasMicPermission && wakeWordActive) OnlineGreen else OfflineMuted),
                    )
                    Text(
                        text = if (hasMicPermission && wakeWordActive) "Listening" else "Standby",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasMicPermission && wakeWordActive) SuccessTextLight else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- TOP SECTION: LIVE BRIAN ----
            item(key = "live_brian_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = "🎙", fontSize = 22.sp)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Live Brian",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Direct Gemini Live conversation & smart-home tools",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // Primary trigger — direct Gemini Live Voice
                        Button(
                            onClick = onLiveVoice,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 13.dp),
                        ) {
                            Text("🎙 Talk to Brian (Live Voice)", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }

                        // Status / latest transcript box
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = voiceMessage,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        // Wake-word toggle row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Offline “Hey Brian” Wake Word",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (hasMicPermission) {
                                        "Hands-free local wake-word detection"
                                    } else {
                                        "Grant Microphone permission in Android settings"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = wakeWordActive && hasMicPermission,
                                onCheckedChange = ::toggleWakeWord,
                                enabled = hasMicPermission,
                            )
                        }

                        // Wake-word sensitivity slider & presets (Normal / High / Max)
                        val liveWakeTuning = WakeWordTuning.fromSensitivity(wakeWordSensitivity)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Wake Word Sensitivity",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = "${liveWakeTuning.levelLabel} (${liveWakeTuning.sensitivityPercent}%)",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WakeWordSensitivityPreset.entries.forEach { preset ->
                                    val isSelected = abs(wakeWordSensitivity - preset.sensitivity) < 0.06f
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { applyWakeWordSensitivity(preset.sensitivity) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }

                            Slider(
                                value = wakeWordSensitivity,
                                onValueChange = { wakeWordSensitivity = it },
                                onValueChangeFinished = { applyWakeWordSensitivity(wakeWordSensitivity) },
                                valueRange = WakeWordPrefs.MIN_SENSITIVITY..WakeWordPrefs.MAX_SENSITIVITY,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Text(
                                text = "Applies live to “Hey Brian” detection. Higher catches softer or faster cues; lower reduces TV false triggers.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Quick scene & voice command triggers
                        Text(
                            text = "Quick Voice Triggers",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val quickPhrases = listOf(
                            listOf("Evening", "Films", "Goodnight"),
                            listOf("All lights off", "Open discovery+"),
                        )
                        quickPhrases.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                row.forEach { phrase ->
                                    val isRunning = runningQuickCommand == phrase
                                    OutlinedButton(
                                        onClick = { runQuickVoicePhrase(phrase) },
                                        enabled = runningQuickCommand == null,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                    ) {
                                        if (isRunning) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        } else {
                                            Text(phrase, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- BOTTOM SECTION: SETTINGS ----
            item(key = "settings_header") {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            // API Keys & Integrations
            item(key = "settings_api_card") {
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
                            text = "API Keys & Device Integrations",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )

                        SettingsActionRow(
                            title = "Gemini Live Voice",
                            subtitle = if (liveVoiceConfig.isConfigured) {
                                val source = if (liveVoiceConfig.isUsingCustomKey) "In-app key" else "local.properties"
                                "Direct • ${liveVoiceConfig.voiceName} • $source"
                            } else {
                                "Not configured — add GEMINI_API_KEY in local.properties or tap here"
                            },
                            badge = if (liveVoiceConfig.isConfigured) "Direct" else "Setup",
                            highlighted = liveVoiceConfig.isConfigured,
                            onClick = { showLiveVoiceDialog = true },
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SettingsActionRow(
                            title = "Tuya Cloud (EU)",
                            subtitle = if (tuyaCredentials.isConfigured) {
                                "Configured • UID ${tuyaCredentials.userUid.take(10)}…"
                            } else {
                                "Not configured — tap to add Access ID, Secret & UID"
                            },
                            badge = if (tuyaCredentials.isConfigured) "Connected" else "Setup",
                            highlighted = tuyaCredentials.isConfigured,
                            onClick = { showTuyaDialog = true },
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SettingsActionRow(
                            title = "Lepro+ Cloud",
                            subtitle = if (leproCredentials.isConfigured) {
                                "Configured • ${leproCredentials.email}"
                            } else {
                                "Not configured — tap to sign in"
                            },
                            badge = if (leproCredentials.isConfigured) "Connected" else "Setup",
                            highlighted = leproCredentials.isConfigured,
                            onClick = { showLeproDialog = true },
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SettingsActionRow(
                            title = "Lighting Setup & Spotlight Scenes",
                            subtitle = "Snapshots, RGB/CCT manual controls & Tuya Scene IDs",
                            badge = "Open",
                            highlighted = false,
                            onClick = onOpenLightingSetup,
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SettingsActionRow(
                            title = "Living Room TV (Android TV Remote)",
                            subtitle = "Saved IP: $livingRoomTvIp",
                            badge = "Remote",
                            highlighted = false,
                            onClick = onOpenRemote,
                        )
                    }
                }
            }

            // Theme selector
            item(key = "settings_theme_card") {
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
                            text = "Appearance & Theme",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BrianThemePreset.entries.forEach { option ->
                                val selected = option == themePreset
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { BrianThemeStore.setPreset(context, option) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Morning Briefing Card
            item(key = "settings_morning_briefing_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        1.dp,
                        if (briefingConfig.enabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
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
                                    text = "Morning Briefing",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (briefingConfig.enabled) {
                                        "Daily at ${briefingConfig.formattedTime} • Open-Meteo & Gemini script"
                                    } else {
                                        "Daily schedule paused"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = briefingConfig.enabled,
                                onCheckedChange = { enabled ->
                                    briefingConfig = MorningBriefingScheduler.saveConfig(
                                        context,
                                        briefingConfig.copy(enabled = enabled),
                                    )
                                    onVoiceStatusUpdate(
                                        if (enabled) {
                                            "Morning Briefing armed for ${briefingConfig.formattedTime} daily."
                                        } else {
                                            "Morning Briefing disabled."
                                        }
                                    )
                                },
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SettingsActionRow(
                            title = "Briefing Time",
                            subtitle = "Tap to pick the daily alarm time",
                            badge = briefingConfig.formattedTime,
                            highlighted = briefingConfig.enabled,
                            onClick = ::openBriefingTimePicker,
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SettingsActionRow(
                            title = "Weather Location",
                            subtitle = "${briefingConfig.locationName} (${briefingConfig.formattedCoordinates})",
                            badge = "Edit",
                            highlighted = false,
                            onClick = { showBriefingLocationDialog = true },
                        )

                        if (!canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = ErrorBgDark,
                                border = BorderStroke(1.dp, ErrorBorderRed.copy(alpha = 0.7f)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Alarms & Reminders permission needed for exact ${briefingConfig.formattedTime} delivery.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ErrorTextLight,
                                    )
                                    OutlinedButton(
                                        onClick = ::requestExactAlarmPermission,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                    ) {
                                        Text("Allow Alarms & Reminders", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = ErrorBgDark,
                                border = BorderStroke(1.dp, ErrorBorderRed.copy(alpha = 0.7f)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Notifications permission is needed to show the briefing banner and Stop Briefing button.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ErrorTextLight,
                                    )
                                    OutlinedButton(
                                        onClick = ::requestNotificationsPermission,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                    ) {
                                        Text("Allow Notifications", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    MorningBriefingScheduler.triggerNow(context)
                                    onVoiceStatusUpdate("Playing Morning Briefing (${briefingConfig.locationName})…")
                                },
                                modifier = Modifier.weight(1.4f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("▶ Play Briefing Now", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = {
                                    MorningBriefingScheduler.stopNow(context)
                                    onVoiceStatusUpdate("Stopped Morning Briefing.")
                                },
                                modifier = Modifier.weight(0.75f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Stop", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // System & Permissions
            item(key = "settings_system_card") {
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
                            text = "System & Permissions",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )

                        Text(
                            text = "App v${BuildConfig.VERSION_NAME} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n" +
                                "Permissions — Mic: ${if (hasMicPermission) "Granted" else "Denied"} • " +
                                "Calendar: ${if (hasCalendarPermission) "Granted" else "Not granted"} • " +
                                "Exact Alarm: ${if (canScheduleExactAlarms) "Allowed" else "Needs permission"} • " +
                                "Notifications: ${if (hasNotificationPermission) "Allowed" else "Denied"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showBriefingLocationDialog) {
        BriefingLocationDialog(
            initialConfig = briefingConfig,
            onDismiss = { showBriefingLocationDialog = false },
            onSave = { name, lat, lon ->
                briefingConfig = MorningBriefingScheduler.saveConfig(
                    context,
                    briefingConfig.copy(
                        locationName = name,
                        latitude = lat,
                        longitude = lon,
                    ),
                )
                showBriefingLocationDialog = false
                onVoiceStatusUpdate(
                    "Morning Briefing weather set to ${briefingConfig.locationName} (${briefingConfig.formattedCoordinates})."
                )
            },
        )
    }

    if (showLiveVoiceDialog) {
        LiveVoiceSettingsDialog(
            initialConfig = liveVoiceConfig,
            onDismiss = { showLiveVoiceDialog = false },
            onSave = { apiKeyOverride, voiceName ->
                liveVoiceConfig = LiveVoicePrefs.save(context, apiKeyOverride, voiceName)
                showLiveVoiceDialog = false
                onVoiceStatusUpdate(
                    if (liveVoiceConfig.isConfigured) {
                        "Gemini Live Voice ready (${liveVoiceConfig.voiceName})."
                    } else {
                        "No Gemini API key set."
                    }
                )
            },
        )
    }

    if (showTuyaDialog) {
        TuyaSettingsDialog(
            initialCredentials = tuyaCredentials,
            onDismiss = { showTuyaDialog = false },
            onSave = { accessId, accessSecret, userUid ->
                val saved = TuyaPrefs.saveCredentials(context, accessId, accessSecret, userUid)
                sharedTuyaClient.invalidateToken()
                tuyaCredentials = saved
                showTuyaDialog = false
                onVoiceStatusUpdate("Saved Tuya Cloud credentials.")
            },
        )
    }

    if (showLeproDialog) {
        LeproSettingsDialog(
            initialCredentials = leproCredentials,
            onDismiss = { showLeproDialog = false },
            onSaveAndConnected = { savedCreds, devices ->
                leproCredentials = savedCreds
                showLeproDialog = false
                onVoiceStatusUpdate("Connected to Lepro+ (${devices.size} bulb(s)).")
            },
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    badge: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (highlighted) SuccessBgDark else MaterialTheme.colorScheme.primaryContainer,
        ) {
            Text(
                text = badge,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) SuccessTextLight else MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
internal fun LiveVoiceSettingsDialog(
    initialConfig: GeminiLiveConfig,
    onDismiss: () -> Unit,
    onSave: (apiKeyOverride: String, voiceName: String) -> Unit,
) {
    var apiKeyOverride by remember(initialConfig) {
        mutableStateOf(if (initialConfig.isUsingCustomKey) initialConfig.apiKey else "")
    }
    var selectedVoice by remember(initialConfig) { mutableStateOf(initialConfig.voiceName) }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gemini Live Voice", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val hasBuiltInGeminiKey = BuildConfig.GEMINI_LIVE_API_KEY.isNotBlank() || BuildConfig.GEMINI_API_KEY.isNotBlank()
                Text(
                    text = if (hasBuiltInGeminiKey) {
                        "Connects directly to Gemini Live (${initialConfig.shortModelLabel}) using the key from local.properties. Leave the field blank to keep using it."
                    } else {
                        "Connects directly to Gemini Live (${initialConfig.shortModelLabel}) with no custom server. Paste your Gemini API key below or set GEMINI_LIVE_API_KEY in local.properties."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Brian's Voice",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LiveVoicePrefs.AVAILABLE_VOICES.forEach { voice ->
                        val selected = voice == selectedVoice
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedVoice = voice },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = voice,
                                    fontSize = 11.sp,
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
                OutlinedTextField(
                    value = apiKeyOverride,
                    onValueChange = { apiKeyOverride = it },
                    label = {
                        Text(
                            if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
                                "Optional Key Override"
                            } else {
                                "Gemini API Key"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "Hide" else "Show", fontSize = 12.sp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(apiKeyOverride, selectedVoice) },
                enabled = apiKeyOverride.trim().isNotEmpty() || BuildConfig.GEMINI_API_KEY.isNotBlank(),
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
private fun BriefingLocationDialog(
    initialConfig: MorningBriefingConfig,
    onDismiss: () -> Unit,
    onSave: (locationName: String, latitude: Double, longitude: Double) -> Unit,
) {
    var town by remember(initialConfig) { mutableStateOf(initialConfig.locationName) }
    var latText by remember(initialConfig) { mutableStateOf(initialConfig.latitude.toString()) }
    var lonText by remember(initialConfig) { mutableStateOf(initialConfig.longitude.toString()) }

    val parsedLat = latText.trim().toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    val parsedLon = lonText.trim().toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Briefing Weather Location", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Uses Open-Meteo (free, no API key). Defaults to Petersfield, UK (51.0037, -0.9356).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = town,
                    onValueChange = { town = it },
                    label = { Text("Town / Area Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = { lonText = it },
                        label = { Text("Longitude") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    onClick = {
                        town = MorningBriefingScheduler.DEFAULT_LOCATION_NAME
                        latText = MorningBriefingScheduler.DEFAULT_LATITUDE.toString()
                        lonText = MorningBriefingScheduler.DEFAULT_LONGITUDE.toString()
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text("Reset to Petersfield, UK", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedLat != null && parsedLon != null) {
                        onSave(town.trim().ifBlank { MorningBriefingScheduler.DEFAULT_LOCATION_NAME }, parsedLat, parsedLon)
                    }
                },
                enabled = parsedLat != null && parsedLon != null,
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
