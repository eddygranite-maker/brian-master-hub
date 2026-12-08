package com.example.aibutlerbrian.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.example.aibutlerbrian.BuildConfig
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
import kotlinx.coroutines.launch

private const val MORNING_BRIEFING_PREFS = "ai_brian_morning_briefing"
private const val MORNING_BRIEFING_ENABLED_KEY = "enabled"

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
    onTalkToBrian: () -> Unit,
    onLiveVoice: () -> Unit,
    onOpenLightingSetup: () -> Unit,
    onOpenRemote: () -> Unit,
    onVoiceStatusUpdate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val themePreset by BrianThemeStore.preset.collectAsState()
    var liveVoiceConfig by remember { mutableStateOf(LiveVoicePrefs.load(context)) }
    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var showLiveVoiceDialog by remember { mutableStateOf(false) }
    var showTuyaDialog by remember { mutableStateOf(false) }
    var showLeproDialog by remember { mutableStateOf(false) }

    var wakeWordActive by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var briefingEnabled by remember {
        mutableStateOf(
            context.getSharedPreferences(MORNING_BRIEFING_PREFS, Context.MODE_PRIVATE)
                .getBoolean(MORNING_BRIEFING_ENABLED_KEY, true)
        )
    }
    var runningQuickCommand by remember { mutableStateOf<String?>(null) }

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
            onVoiceStatusUpdate("Started offline 'Hey Brian' wake-word listener.")
        } else {
            context.stopService(intent)
            wakeWordActive = false
            onVoiceStatusUpdate("Stopped 'Hey Brian' wake-word listener.")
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
                                    text = "Voice commands, scenes & realtime conversation",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // Primary triggers
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = onTalkToBrian,
                                modifier = Modifier.weight(1.2f),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp),
                            ) {
                                Text("🎙 Talk to Brian", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onLiveVoice,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp),
                            ) {
                                Text("🔊 Live Voice", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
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

            // Morning Briefing & System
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
                            text = "Preferences & System",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Daily Morning Briefing (09:30)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Spoken weather, tasks & schedule summary",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = briefingEnabled,
                                onCheckedChange = { enabled ->
                                    briefingEnabled = enabled
                                    context.getSharedPreferences(MORNING_BRIEFING_PREFS, Context.MODE_PRIVATE)
                                        .edit {
                                            putBoolean(MORNING_BRIEFING_ENABLED_KEY, enabled)
                                        }
                                    if (enabled) {
                                        MorningBriefingScheduler.scheduleNext(context)
                                    }
                                },
                            )
                        }

                        OutlinedButton(
                            onClick = { MorningBriefingScheduler.triggerNow(context) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("▶ Play Morning Briefing Now", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text(
                            text = "App v${BuildConfig.VERSION_NAME} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n" +
                                "Permissions — Mic: ${if (hasMicPermission) "Granted" else "Denied"} • Calendar: ${if (hasCalendarPermission) "Granted" else "Not granted"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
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
private fun LiveVoiceSettingsDialog(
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
                Text(
                    text = if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
                        "Connects directly to Gemini Live (${initialConfig.shortModelLabel}) using the key from local.properties. Leave the field blank to keep using it."
                    } else {
                        "Connects directly to Gemini Live (${initialConfig.shortModelLabel}) with no custom server. Paste your Gemini API key below or set GEMINI_API_KEY in local.properties."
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
