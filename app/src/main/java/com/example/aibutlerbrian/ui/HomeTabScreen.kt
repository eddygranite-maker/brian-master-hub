package com.example.aibutlerbrian.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.cinema.CinemaBangAccent
import com.example.aibutlerbrian.cinema.CinemaBangService
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassController
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.macros.MacroType
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Tab 1: Home — Flagship Atmosphere Dashboard.
 * - Animated Ambient Aura header responding to the active Cinema Genre Preset
 * - Active Atmosphere Hero Card (current mood, IR Spots shadow state, flash target, Cinema/Goodnight pills)
 * - Cinema Genre Presets (Horror -> Red, Docs -> Blue, Wildlife -> Green) with spring animation & haptics
 * - All Lights On / Off segmented obsidian pill
 * - Floating AI Brian voice trigger button
 */
@Composable
internal fun HomeTabScreen(
    onLaunchVoice: () -> Unit,
    onOpenCinema: () -> Unit,
    onOpenLights: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val demoState by BoardroomDemoStore.state.collectAsState()
    val livePreset by MacroPrefs.activePreset.collectAsState()
    val liveSpotShadow by LightingSceneStore.spotlightShadowState.collectAsState()
    val savedScenes by LightingSceneStore.scenes.collectAsState()
    val cinemaBangState by CinemaBangService.state.collectAsState()
    val partyState by DrumAndBassController.state.collectAsState()

    val activePreset = if (demoState.enabled) demoState.activePreset else livePreset
    val spotShadow = if (demoState.enabled) demoState.spotlightShadow else liveSpotShadow
    val bangActive = if (demoState.enabled) demoState.cinemaBangActive else cinemaBangState.isRunning
    val auraColor = rememberAnimatedAuraColor(activePreset)

    var runningPreset by remember { mutableStateOf<CinemaPreset?>(null) }
    var runningMacro by remember { mutableStateOf<MacroType?>(null) }
    var isBulkPowerBusy by remember { mutableStateOf(false) }
    var lastPowerActionOn by remember { mutableStateOf<Boolean?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    val cinemaConfig = remember(savedScenes, demoState.enabled) {
        MacroPrefs.loadCinemaConfig(context)
    }

    LaunchedEffect(Unit) {
        LightingSceneStore.ensureLoaded(context)
        MacroPrefs.loadActivePresetState(context)
    }

    fun triggerGenrePreset(preset: CinemaPreset) {
        if (runningPreset != null || runningMacro != null || isBulkPowerBusy) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        if (partyState.isActive) {
            scope.launch { DrumAndBassController.stopParty(context, isDemoMode = demoState.enabled) }
        }
        if (demoState.enabled) {
            statusBanner = BoardroomDemoStore.applyGenrePreset(preset)
            return
        }
        scope.launch {
            runningPreset = preset
            try {
                val res = MacroRunner.runCinemaPreset(context, preset)
                if (res.success) {
                    statusBanner = res.summary
                } else {
                    inlineError = res.summary
                }
            } catch (e: Exception) {
                inlineError = e.message ?: "${preset.label} preset failed."
            } finally {
                runningPreset = null
            }
        }
    }

    fun triggerMacro(type: MacroType) {
        if (runningPreset != null || runningMacro != null || isBulkPowerBusy) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        if (partyState.isActive) {
            scope.launch { DrumAndBassController.stopParty(context, isDemoMode = demoState.enabled) }
        }
        if (demoState.enabled) {
            statusBanner = when (type) {
                MacroType.CINEMA -> BoardroomDemoStore.applyCinemaMode()
                MacroType.GOODNIGHT -> BoardroomDemoStore.applyGoodnight()
            }
            return
        }
        scope.launch {
            runningMacro = type
            try {
                val res = when (type) {
                    MacroType.CINEMA -> MacroRunner.runCinemaMode(context)
                    MacroType.GOODNIGHT -> MacroRunner.runGoodnightMode(context)
                }
                if (res.success) {
                    statusBanner = res.summary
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

    fun triggerAllLights(turnOn: Boolean) {
        if (isBulkPowerBusy || runningPreset != null || runningMacro != null) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        inlineError = null
        lastPowerActionOn = turnOn
        if (demoState.enabled) {
            statusBanner = BoardroomDemoStore.setAllLightsPower(turnOn)
            return
        }
        scope.launch {
            isBulkPowerBusy = true
            try {
                if (!turnOn) {
                    MacroPrefs.saveActivePreset(context, null)
                    val (ok, summary) = MacroRunner.runAllLightsOff(context)
                    if (ok) statusBanner = summary else inlineError = summary
                } else {
                    val tuyaCreds = TuyaPrefs.loadCredentials(context)
                    val leproCreds = LeproPrefs.loadCredentials(context)
                    if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
                        inlineError = "Configure Tuya or Lepro+ in System, or enable Boardroom Demo Mode."
                        return@launch
                    }
                    val summary = coroutineScope {
                        val tuyaJob = if (tuyaCreds.isConfigured) {
                            async {
                                runCatching {
                                    val bulbs = sharedTuyaClient.getUserDevices(
                                        credentials = tuyaCreds,
                                        refreshStatuses = false,
                                        fetchFunctions = true,
                                    ).filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice && it.canTogglePower }
                                    val okCount = bulbs.map { dev ->
                                        async {
                                            runCatching {
                                                sharedTuyaClient.toggleDevicePower(tuyaCreds, dev, true)
                                            }.isSuccess
                                        }
                                    }.awaitAll().count { it }
                                    okCount to bulbs.size
                                }.getOrDefault(0 to 0)
                            }
                        } else null

                        val leproJob = if (leproCreds.isConfigured) {
                            async {
                                runCatching {
                                    val devices = sharedLeproClient.getDevices(context, leproCreds, queryLiveStates = false)
                                    if (devices.isNotEmpty()) {
                                        sharedLeproClient.setDevicesPower(context, leproCreds, devices.map { it.id }, true)
                                    }
                                    devices.size to devices.size
                                }.getOrDefault(0 to 0)
                            }
                        } else null

                        val spotJob = async {
                            LightingSceneStore.triggerSpotlightPreset(context, SpotlightPreset.WARM_WHITE).isSuccess
                        }

                        val t = tuyaJob?.await() ?: (0 to 0)
                        val l = leproJob?.await() ?: (0 to 0)
                        val spotOk = spotJob.await()
                        val totalOk = t.first + l.first
                        val totalAll = t.second + l.second
                        buildString {
                            append("All Lights On")
                            if (totalAll > 0) append(" • $totalOk/$totalAll bulbs")
                            if (spotOk) append(" • Spots Warm White")
                        }
                    }
                    statusBanner = summary
                }
            } catch (e: Exception) {
                inlineError = e.message ?: "Could not toggle all lights."
            } finally {
                isBulkPowerBusy = false
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            AmbientAuraHeader(
                title = "Home",
                subtitle = auraLabelForPreset(activePreset),
                activePreset = activePreset,
                isDemoMode = demoState.enabled,
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Inline status / error banners
                if (!inlineError.isNullOrBlank()) {
                    item(key = "home_error") {
                        InlineErrorCard(
                            title = "Lighting Notice",
                            message = inlineError.orEmpty(),
                            onDismiss = { inlineError = null },
                        )
                    }
                }

                if (!statusBanner.isNullOrBlank()) {
                    item(key = "home_banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, auraColor.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(auraColor),
                                )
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

                // 1. Active Atmosphere Hero Card
                item(key = "hero_atmosphere") {
                    ActiveAtmosphereHeroCard(
                        activePreset = activePreset,
                        auraColor = auraColor,
                        spotlightLabel = spotShadow.activeColorLabel,
                        isDemoMode = demoState.enabled,
                        demoOnCount = demoState.onBulbCount,
                        demoTotalCount = demoState.bulbs.size,
                        bangActive = bangActive,
                        openLeproEnabled = cinemaConfig.openLeproApp,
                        runningMacro = runningMacro,
                        onRunCinemaMode = { triggerMacro(MacroType.CINEMA) },
                        onRunGoodnight = { triggerMacro(MacroType.GOODNIGHT) },
                        onOpenCinema = onOpenCinema,
                        onOpenLights = onOpenLights,
                    )
                }

                // 2. Cinema Genre Presets (Horror -> Red, Docs -> Blue, Wildlife -> Green)
                item(key = "genre_presets_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Cinema Genre Presets",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = "Flash: Big Lamp",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChampagneGold,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CinemaPreset.entries.forEach { preset ->
                                val swatch = Color(preset.swatchHex)
                                val isSelected = activePreset == preset
                                val isBusy = runningPreset == preset
                                val canTap = runningPreset == null && runningMacro == null && !isBulkPowerBusy

                                val cardBg by animateColorAsState(
                                    targetValue = if (isSelected) swatch.copy(alpha = 0.22f) else ObsidianSurface,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    label = "presetBg_${preset.id}",
                                )
                                val borderColor by animateColorAsState(
                                    targetValue = if (isSelected) swatch else ObsidianHairline,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    label = "presetBorder_${preset.id}",
                                )
                                val borderWidth by animateDpAsState(
                                    targetValue = if (isSelected) 1.6.dp else 1.dp,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    label = "presetStroke_${preset.id}",
                                )

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable(enabled = canTap) { triggerGenrePreset(preset) },
                                    shape = RoundedCornerShape(18.dp),
                                    color = cardBg,
                                    border = BorderStroke(borderWidth, borderColor),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 14.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(swatch.copy(alpha = if (isSelected) 0.32f else 0.16f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isBusy) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = swatch,
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(swatch),
                                                )
                                            }
                                        }
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            softWrap = false,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = preset.colorName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) swatch else MaterialTheme.colorScheme.onSurfaceVariant,
                                            softWrap = false,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Targets Big, Little (static), Spots & Brothers • Voice aliases: “jungle” & “underwater”",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 2b. Drum & Bass Party Quick-Action Card
                item(key = "home_dnb_party_card") {
                    DrumAndBassPartyCard(
                        partyState = partyState,
                        onStartParty = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            inlineError = null
                            scope.launch {
                                statusBanner = DrumAndBassController.startParty(
                                    context = context,
                                    preferTv = false,
                                    isDemoMode = demoState.enabled,
                                )
                            }
                        },
                        onStopParty = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            inlineError = null
                            scope.launch {
                                statusBanner = DrumAndBassController.stopParty(
                                    context = context,
                                    isDemoMode = demoState.enabled,
                                )
                            }
                        },
                    )
                }

                // 3. All Lights On / Off Segmented Obsidian Pill
                item(key = "all_lights_pill") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Master Lighting",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(999.dp),
                            color = ObsidianSurface,
                            border = BorderStroke(1.dp, ObsidianHairline),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val onActive = if (demoState.enabled) demoState.onBulbCount > 0 else lastPowerActionOn == true
                                val offActive = if (demoState.enabled) demoState.onBulbCount == 0 else lastPowerActionOn == false

                                val onBg by animateColorAsState(
                                    targetValue = if (onActive) ChampagneGold else Color.Transparent,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                    label = "allOnBg",
                                )
                                val offBg by animateColorAsState(
                                    targetValue = if (offActive) ObsidianSurfaceElevated else Color.Transparent,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                    label = "allOffBg",
                                )

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(enabled = !isBulkPowerBusy) { triggerAllLights(true) },
                                    shape = RoundedCornerShape(999.dp),
                                    color = onBg,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 13.dp, horizontal = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (isBulkPowerBusy && lastPowerActionOn == true) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = if (onActive) ObsidianBg else ChampagneGold,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = "☀ All Lights On",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = if (onActive) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                            softWrap = false,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(enabled = !isBulkPowerBusy) { triggerAllLights(false) },
                                    shape = RoundedCornerShape(999.dp),
                                    color = offBg,
                                    border = if (offActive) BorderStroke(1.dp, ObsidianHairline) else null,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 13.dp, horizontal = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (isBulkPowerBusy && lastPowerActionOn == false) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = ChampagneGold,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = "☾ All Lights Off",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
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
        }

        // Floating AI Brian Voice Trigger Button
        Surface(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLaunchVoice()
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 18.dp),
            shape = RoundedCornerShape(999.dp),
            color = ChampagneGold,
            contentColor = ObsidianBg,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                FlagshipVectorIcon(
                    type = FlagshipIconType.VOICE_MIC,
                    tint = ObsidianBg,
                    size = 20.dp,
                )
                Text(
                    text = "AI Brian",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = ObsidianBg,
                    softWrap = false,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ActiveAtmosphereHeroCard(
    activePreset: CinemaPreset?,
    auraColor: Color,
    spotlightLabel: String,
    isDemoMode: Boolean,
    demoOnCount: Int,
    demoTotalCount: Int,
    bangActive: Boolean,
    openLeproEnabled: Boolean,
    runningMacro: MacroType?,
    onRunCinemaMode: () -> Unit,
    onRunGoodnight: () -> Unit,
    onOpenCinema: () -> Unit,
    onOpenLights: () -> Unit,
) {
    val moodTitle = activePreset?.label ?: "Lounge"
    val moodSubtitle = when (activePreset) {
        CinemaPreset.HORROR -> "Crimson theatre wash • Big Lamp flash target • Little static"
        CinemaPreset.DOCS -> "Cobalt documentary aura • Big Lamp flash target • Little static"
        CinemaPreset.WILDLIFE -> "Emerald nature canopy • Big Lamp flash target • Little static"
        null -> if (isDemoMode) {
            "$demoOnCount/$demoTotalCount bulbs active • IR Spots: $spotlightLabel"
        } else {
            "Warm ambient living space • IR Spots: $spotlightLabel"
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, auraColor.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                auraColor.copy(alpha = 0.20f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.12f),
                            radius = size.width * 0.85f,
                        )
                    )
                }
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "ACTIVE ATMOSPHERE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = auraColor,
                    softWrap = false,
                    maxLines = 1,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (bangActive) CinemaBangAccent else auraColor),
                        )
                        Text(
                            text = if (bangActive) "Cinema Bang Live" else "Spots: $spotlightLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            softWrap = false,
                            maxLines = 1,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = moodTitle,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = moodSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Quick status chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onOpenLights,
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianSurfaceElevated.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Text(
                        text = if (openLeproEnabled) "Lepro Auto-Open: On" else "Lepro Auto-Open: Off",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
                Surface(
                    onClick = onOpenCinema,
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianSurfaceElevated.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Text(
                        text = "Cinema Deck →",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ChampagneGold,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }

            HorizontalDivider(color = ObsidianHairline)

            // Primary Room Macros: Cinema Mode & Goodnight
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = onRunCinemaMode,
                    enabled = runningMacro == null,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = ChampagneGold.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 11.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (runningMacro == MacroType.CINEMA) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ChampagneGold,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = "🎬 Cinema Mode",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = ChampagneGold,
                            softWrap = false,
                            maxLines = 1,
                        )
                    }
                }

                Surface(
                    onClick = onRunGoodnight,
                    enabled = runningMacro == null,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 11.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (runningMacro == MacroType.GOODNIGHT) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = "🌙 Goodnight",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            softWrap = false,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
