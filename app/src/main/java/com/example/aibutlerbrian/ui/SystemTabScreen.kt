package com.example.aibutlerbrian.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.example.aibutlerbrian.BuildConfig
import com.example.aibutlerbrian.androidtv.FireTvAdbClient
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.ui.theme.BrianThemePreset
import com.example.aibutlerbrian.ui.theme.BrianThemeStore
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.voice.LiveVoicePrefs
import kotlinx.coroutines.launch

/**
 * Tab 4: System — Consolidated Configuration & Developer Setup.
 * - Boardroom Demo Mode toggle (instant local lighting/TV simulation without network errors)
 * - Tuya Cloud, Lepro+ Cloud & Gemini Live API Settings
 * - TV Settings (Living Room TCL TV + Bedroom Fire TV Stick ADB IP/Port)
 * - Collapsible Tuya Spotlight & Brothers Scene ID Mappings
 * - Cinema Mode Macro setup (including "Open Lepro app on Cinema Mode" toggle)
 * - Appearance theme selector + shortcuts to Snapshots/Automations, Voice & Wake Word, and Personal Hubs
 */
@Composable
internal fun SystemTabScreen(
    onOpenFullLightingSetup: () -> Unit,
    onOpenVoiceAndBriefing: () -> Unit,
    onOpenPersonalHubs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val demoState by BoardroomDemoStore.state.collectAsState()
    val livePreset by MacroPrefs.activePreset.collectAsState()
    val savedScenes by LightingSceneStore.scenes.collectAsState()
    val spotlightMappings by LightingSceneStore.spotlightMappings.collectAsState()
    val brothersMappings by LightingSceneStore.brothersMappings.collectAsState()
    val syncedTuyaScenes by LightingSceneStore.syncedTuyaScenes.collectAsState()
    val themePreset by BrianThemeStore.preset.collectAsState()

    val activePreset = if (demoState.enabled) demoState.activePreset else livePreset
    val auraColor = rememberAnimatedAuraColor(activePreset)

    var tuyaCredentials by remember { mutableStateOf(TuyaPrefs.loadCredentials(context)) }
    var leproCredentials by remember { mutableStateOf(LeproPrefs.loadCredentials(context)) }
    var liveVoiceConfig by remember { mutableStateOf(LiveVoicePrefs.load(context)) }
    var cinemaMacroConfig by remember { mutableStateOf(MacroPrefs.loadCinemaConfig(context)) }
    var tvGuideMapping by remember { mutableStateOf(loadTvGuideSceneMapping(context)) }
    val discoveredTuyaScenes = syncedTuyaScenes

    val initialFireTv = remember { FireTvAdbClient.loadConfig(context) }
    var bedroomIpInput by rememberSaveable { mutableStateOf(initialFireTv.host) }
    var bedroomPortInput by rememberSaveable { mutableStateOf(initialFireTv.port.toString()) }
    val livingRoomIp = remember { loadRoomHost(context, TvRoom.LIVING_ROOM) }

    var showSpotlightMapping by rememberSaveable { mutableStateOf(false) }
    var showBrothersMapping by rememberSaveable { mutableStateOf(false) }
    var isSyncingTuyaScenes by remember { mutableStateOf(false) }
    var editingMappingPreset by remember { mutableStateOf<SpotlightPreset?>(null) }
    var editingBrothersPreset by remember { mutableStateOf<BrothersPreset?>(null) }
    var editingTvGuideMapping by remember { mutableStateOf(false) }

    var showTuyaDialog by remember { mutableStateOf(false) }
    var showLeproDialog by remember { mutableStateOf(false) }
    var showLiveVoiceDialog by remember { mutableStateOf(false) }

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        LightingSceneStore.ensureLoaded(context)
        tvGuideMapping = loadTvGuideSceneMapping(context)
    }

    fun syncTuyaScenes() {
        if (!tuyaCredentials.isConfigured) {
            showTuyaDialog = true
            return
        }
        scope.launch {
            isSyncingTuyaScenes = true
            inlineError = null
            try {
                val scenes = sharedTuyaClient.getUserScenes(tuyaCredentials)
                LightingSceneStore.updateSyncedTuyaScenes(context, scenes)
                val matchedSpots = LightingSceneStore.autoMatchSpotlightScenes(
                    context = context,
                    discoveredScenes = scenes,
                    overwriteExisting = false,
                )
                val matchedBrothers = LightingSceneStore.autoMatchBrothersScenes(
                    context = context,
                    discoveredScenes = scenes,
                    overwriteExisting = false,
                )
                TvRemoteManager.autoMatchTvGuideScene(context, scenes, overwriteExisting = false)
                tvGuideMapping = loadTvGuideSceneMapping(context)
                statusBanner = "Synced ${scenes.size} Tuya scenes ($matchedSpots spot, $matchedBrothers Brothers auto-mapped)."
            } catch (e: Exception) {
                inlineError = formatTuyaError("Sync Tuya Scenes", e)
            } finally {
                isSyncingTuyaScenes = false
            }
        }
    }

    val mappedCount = SpotlightPreset.entries.count { spotlightMappings[it.key]?.isMapped == true }
    val brothersMappedCount = BrothersPreset.entries.count { brothersMappings[it.key]?.isMapped == true }

    Column(modifier = modifier.fillMaxSize()) {
        AmbientAuraHeader(
            title = "System",
            subtitle = if (demoState.enabled) {
                "Boardroom Demo Mode active • v${BuildConfig.VERSION_NAME}"
            } else {
                "Cloud credentials, LAN config & mappings • v${BuildConfig.VERSION_NAME}"
            },
            activePreset = activePreset,
            isDemoMode = demoState.enabled,
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!inlineError.isNullOrBlank()) {
                item(key = "sys_error") {
                    InlineErrorCard(
                        title = "System Notice",
                        message = inlineError.orEmpty(),
                        onDismiss = { inlineError = null },
                    )
                }
            }

            if (!statusBanner.isNullOrBlank()) {
                item(key = "sys_banner") {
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

            // 1. Boardroom Demo Mode (Featured)
            item(key = "sys_boardroom_demo_card") {
                val demoBorder by animateColorAsState(
                    targetValue = if (demoState.enabled) ChampagneGold else ObsidianHairline,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "demoCardBorder",
                )
                val demoBg by animateColorAsState(
                    targetValue = if (demoState.enabled) ChampagneGold.copy(alpha = 0.12f) else ObsidianSurface,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "demoCardBg",
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = demoBg,
                    border = BorderStroke(if (demoState.enabled) 1.5.dp else 1.dp, demoBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Boardroom Demo Mode",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Text(
                                text = "Simulates instant lighting, IR spotlight, Brothers, and TV responses locally without network errors.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = demoState.enabled,
                            onCheckedChange = { enabled ->
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                BoardroomDemoStore.setEnabled(context, enabled)
                                statusBanner = if (enabled) {
                                    "Boardroom Demo Mode enabled — all controls simulate instantaneously."
                                } else {
                                    "Boardroom Demo Mode disabled — live cloud & LAN backends active."
                                }
                            },
                        )
                    }
                }
            }

            // 2. Cloud Credentials & API Settings (Tuya Cloud, Lepro+, Gemini Live)
            item(key = "sys_cloud_settings_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Cloud & API Credentials",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        SystemConfigRow(
                            title = "Tuya Cloud Settings",
                            subtitle = if (tuyaCredentials.isConfigured) {
                                "Connected • UID ${tuyaCredentials.userUid.take(10)}…"
                            } else {
                                "Add Access ID, Secret & User UID"
                            },
                            badge = if (tuyaCredentials.isConfigured) "Connected" else "Configure",
                            highlighted = tuyaCredentials.isConfigured,
                            onClick = { showTuyaDialog = true },
                        )

                        HorizontalDivider(color = ObsidianHairline)

                        SystemConfigRow(
                            title = "Lepro+ Cloud Settings",
                            subtitle = if (leproCredentials.isConfigured) {
                                "Connected • ${leproCredentials.email}"
                            } else {
                                "Sign in with secondary Lepro+ account"
                            },
                            badge = if (leproCredentials.isConfigured) "Connected" else "Configure",
                            highlighted = leproCredentials.isConfigured,
                            onClick = { showLeproDialog = true },
                        )

                        HorizontalDivider(color = ObsidianHairline)

                        SystemConfigRow(
                            title = "Gemini Live Voice",
                            subtitle = if (liveVoiceConfig.isConfigured) {
                                "Direct • Voice: ${liveVoiceConfig.voiceName}"
                            } else {
                                "Configure GEMINI_API_KEY & Brian's voice"
                            },
                            badge = if (liveVoiceConfig.isConfigured) "Ready" else "Configure",
                            highlighted = liveVoiceConfig.isConfigured,
                            onClick = { showLiveVoiceDialog = true },
                        )
                    }
                }
            }

            // 2b. TV Settings (Living Room TCL TV & Bedroom Fire TV Stick ADB)
            item(key = "sys_tv_settings_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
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
                                text = "TV Settings",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Living Room: $livingRoomIp",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        HorizontalDivider(color = ObsidianHairline)

                        Text(
                            text = "Bedroom TV (Fire Stick)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ChampagneGold,
                        )
                        Text(
                            text = "ADB over Wi-Fi for D-Pad, volume, HDMI-CEC Wake/Sleep & Fire OS apps.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = bedroomIpInput,
                                onValueChange = { bedroomIpInput = it },
                                label = { Text("IP Address", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1.45f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            OutlinedTextField(
                                value = bedroomPortInput,
                                onValueChange = { raw -> bedroomPortInput = raw.filter { it.isDigit() }.take(5) },
                                label = { Text("ADB Port", fontSize = 11.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.85f),
                                shape = RoundedCornerShape(12.dp),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Button(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val cleanHost = bedroomIpInput.trim().ifBlank { DEFAULT_BEDROOM_FIRE_TV_IP }
                                    val cleanPort = bedroomPortInput.trim().toIntOrNull()?.coerceIn(1, 65535)
                                        ?: DEFAULT_BEDROOM_FIRE_TV_PORT
                                    bedroomIpInput = cleanHost
                                    bedroomPortInput = cleanPort.toString()
                                    saveRoomHost(context, TvRoom.BEDROOM, cleanHost)
                                    saveBedroomAdbPort(context, cleanPort)
                                    FireTvAdbClient.resetClient()
                                    statusBanner = "Saved Bedroom Fire TV ($cleanHost:$cleanPort)."
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ChampagneGold,
                                    contentColor = ObsidianBg,
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = "Save Bedroom TV",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // 3. Collapsible Tuya Spotlight Scene ID Mapping (collapsed by default, includes spots on)
            item(key = "sys_spotlight_mapping_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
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
                                    text = "Tuya Spotlight Scene ID Mapping",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (discoveredTuyaScenes.isNotEmpty()) {
                                        "${discoveredTuyaScenes.size} Tap-to-Run scenes loaded • Tap Map to edit"
                                    } else {
                                        "Map IR Spotlights & TV Guide to Tuya Tap-to-Run IDs"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = ::syncTuyaScenes,
                                enabled = !isSyncingTuyaScenes,
                                modifier = Modifier.weight(1.2f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, ObsidianHairline),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                            ) {
                                if (isSyncingTuyaScenes) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = ChampagneGold,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Syncing…", fontSize = 12.sp, color = ChampagneGold)
                                } else {
                                    Text(
                                        text = "Sync Tuya Scenes",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        softWrap = false,
                                        maxLines = 1,
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showSpotlightMapping = !showSpotlightMapping
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (showSpotlightMapping) ChampagneGold else ObsidianSurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (showSpotlightMapping) ChampagneGold else ChampagneGold.copy(alpha = 0.55f),
                                ),
                            ) {
                                Text(
                                    text = if (showSpotlightMapping) "Hide Map" else "Map ($mappedCount/${SpotlightPreset.entries.size})",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (showSpotlightMapping) ObsidianBg else ChampagneGold,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }

                        AnimatedVisibility(visible = showSpotlightMapping) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HorizontalDivider(color = ObsidianHairline)
                                SpotlightPreset.entries.forEach { preset ->
                                    val mapping = spotlightMappings[preset.key]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { editingMappingPreset = preset }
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
                                                color = if (mapping?.isMapped == true) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = "Edit ›",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ChampagneGold,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }

                                HorizontalDivider(color = ObsidianHairline)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { editingTvGuideMapping = true }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(text = "📺", fontSize = 14.sp)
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
                                            color = if (tvGuideMapping.isMapped) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "Edit ›",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ChampagneGold,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3b. Collapsible Tuya Brothers Scene ID Mapping (On, Off, Day, Night, Colour+)
            item(key = "sys_brothers_mapping_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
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
                                    text = "Tuya Brothers Scene ID Mapping",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "On, Off, Day, Night & Colour+ Tap-to-Run IDs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showBrothersMapping = !showBrothersMapping
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (showBrothersMapping) ChampagneGold else ObsidianSurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (showBrothersMapping) ChampagneGold else ChampagneGold.copy(alpha = 0.55f),
                                ),
                            ) {
                                Text(
                                    text = if (showBrothersMapping) "Hide Map" else "Map ($brothersMappedCount/${BrothersPreset.entries.size})",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (showBrothersMapping) ObsidianBg else ChampagneGold,
                                    softWrap = false,
                                    maxLines = 1,
                                )
                            }
                        }

                        AnimatedVisibility(visible = showBrothersMapping) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HorizontalDivider(color = ObsidianHairline)
                                BrothersPreset.entries.forEach { preset ->
                                    val mapping = brothersMappings[preset.key]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { editingBrothersPreset = preset }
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
                                                color = if (mapping?.isMapped == true) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = "Edit ›",
                                            style = MaterialTheme.typography.labelMedium,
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

            // 4. Cinema Mode Macro Setup (includes "Open Lepro app on Cinema Mode" toggle)
            item(key = "sys_cinema_macro_card") {
                CinemaMacroSetupCard(
                    config = cinemaMacroConfig,
                    savedScenes = savedScenes,
                    onUpdateConfig = { updated ->
                        cinemaMacroConfig = MacroPrefs.saveCinemaConfig(context, updated)
                        statusBanner = "Saved Cinema Mode settings."
                    },
                )
            }

            // 5. Theme Selector
            item(key = "sys_theme_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Appearance",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BrianThemePreset.entries.forEach { option ->
                                val selected = option == themePreset
                                Surface(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        BrianThemeStore.setPreset(context, option)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) ChampagneGold else ObsidianSurfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) ChampagneGold else ObsidianHairline,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.labelSmall,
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
                }
            }

            // 7. Advanced Tools & Personal Hubs
            item(key = "sys_advanced_tools_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Advanced Setup & Hubs",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )

                        SystemConfigRow(
                            title = "Snapshots, RGB & Automations",
                            subtitle = "Snapshot Current Lights, custom scene manager, Sunset & Welcome Home",
                            badge = "Open",
                            highlighted = false,
                            onClick = onOpenFullLightingSetup,
                        )

                        HorizontalDivider(color = ObsidianHairline)

                        SystemConfigRow(
                            title = "Wake Word & Morning Briefing",
                            subtitle = "Offline “Hey Brian” sensitivity, daily briefing time & permissions",
                            badge = "Open",
                            highlighted = false,
                            onClick = onOpenVoiceAndBriefing,
                        )

                        HorizontalDivider(color = ObsidianHairline)

                        SystemConfigRow(
                            title = "Personal Hubs (Shopping, Schedule & More)",
                            subtitle = "Music, Watchlist, Shopping, Schedule, Comms, Apps & Work",
                            badge = "Open",
                            highlighted = false,
                            onClick = onOpenPersonalHubs,
                        )

                        HorizontalDivider(color = ObsidianHairline)

                        Text(
                            text = "AI Butler Brian v${BuildConfig.VERSION_NAME} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    // ---- Dialogs ----
    if (showTuyaDialog) {
        TuyaSettingsDialog(
            initialCredentials = tuyaCredentials,
            onDismiss = { showTuyaDialog = false },
            onSave = { accessId, accessSecret, userUid ->
                val saved = TuyaPrefs.saveCredentials(context, accessId, accessSecret, userUid)
                sharedTuyaClient.invalidateToken()
                tuyaCredentials = saved
                showTuyaDialog = false
                statusBanner = "Saved Tuya Cloud credentials."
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
                statusBanner = "Connected to Lepro+ (${devices.size} bulb(s))."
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
                statusBanner = if (liveVoiceConfig.isConfigured) {
                    "Gemini Live Voice ready (${liveVoiceConfig.voiceName})."
                } else {
                    "No Gemini API key set."
                }
            },
        )
    }

    editingMappingPreset?.let { preset ->
        SpotlightMappingEditorDialog(
            preset = preset,
            currentMapping = spotlightMappings[preset.key],
            discoveredScenes = discoveredTuyaScenes,
            isSyncingScenes = isSyncingTuyaScenes,
            onSyncScenes = ::syncTuyaScenes,
            onDismiss = { editingMappingPreset = null },
            onSave = { homeId, sceneId, sceneName ->
                LightingSceneStore.saveSpotlightMapping(context, preset, homeId, sceneId, sceneName)
                statusBanner = if (sceneId.isBlank()) {
                    "Cleared mapping for Spotlights ${preset.label}."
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
            onSyncScenes = ::syncTuyaScenes,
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
            onSyncScenes = ::syncTuyaScenes,
            onDismiss = { editingTvGuideMapping = false },
            onSave = { homeId, sceneId, sceneName ->
                tvGuideMapping = saveTvGuideSceneMapping(context, homeId, sceneId, sceneName)
                statusBanner = if (sceneId.isBlank()) {
                    "Cleared Tuya mapping for TV Guide."
                } else {
                    "Mapped TV Guide → ${sceneName.ifBlank { sceneId }}."
                }
                editingTvGuideMapping = false
            },
        )
    }
}

@Composable
private fun SystemConfigRow(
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
                color = MaterialTheme.colorScheme.onSurface,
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
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (highlighted) ChampagneGold.copy(alpha = 0.16f) else ObsidianSurfaceElevated,
            border = BorderStroke(
                1.dp,
                if (highlighted) ChampagneGold.copy(alpha = 0.6f) else ObsidianHairline,
            ),
        ) {
            Text(
                text = badge,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = false,
                maxLines = 1,
            )
        }
    }
}
