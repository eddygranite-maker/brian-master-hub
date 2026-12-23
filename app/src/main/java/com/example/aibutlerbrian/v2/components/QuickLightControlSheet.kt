package com.example.aibutlerbrian.v2.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.BrothersShadowState
import com.example.aibutlerbrian.lighting.DynamicSpotlightSceneOption
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.lighting.SpotlightShadowState
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassState
import com.example.aibutlerbrian.macros.MacroType
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.AuraWildlifeGreen
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.ui.theme.ObsidianTextMuted
import com.example.aibutlerbrian.ui.theme.ObsidianTextPrimary
import com.example.aibutlerbrian.ui.theme.ObsidianTextSecondary
import com.example.aibutlerbrian.v2.QuickSheetTarget
import com.example.aibutlerbrian.v2.TuyaBulbDpHelper
import kotlin.math.roundToInt

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.tooling.preview.Preview
import com.example.aibutlerbrian.tuya.TuyaDeviceFunction
import com.example.aibutlerbrian.tuya.TuyaHsvColor
import com.example.aibutlerbrian.tuya.TuyaStatusItem
import com.example.aibutlerbrian.v2.RoomFilter

private data class BulbColorSwatch(
    val label: String,
    val hue: Int,
    val color: Color,
)

private val BULB_COLOR_SWATCHES = listOf(
    BulbColorSwatch("Red", 0, Color(0xFFE24C4B)),
    BulbColorSwatch("Amber", 28, Color(0xFFF59E0B)),
    BulbColorSwatch("Gold", 45, Color(0xFFE5C07B)),
    BulbColorSwatch("Green", 120, Color(0xFF22C55E)),
    BulbColorSwatch("Cyan", 185, Color(0xFF06B6D4)),
    BulbColorSwatch("Blue", 230, Color(0xFF3B82F6)),
    BulbColorSwatch("Purple", 275, Color(0xFFA855F7)),
    BulbColorSwatch("Pink", 325, Color(0xFFEC4899)),
)

internal fun resolveBulbRoom(device: TuyaDevice): LightingRoom {
    val lower = device.name.lowercase(java.util.Locale.UK)
    return if (lower.contains("bed")) {
        LightingRoom.BEDROOM
    } else {
        LightingRoom.LIVING_ROOM
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun QuickLightControlSheet(
    target: QuickSheetTarget,
    bulbDevice: TuyaDevice?,
    allBulbs: List<TuyaDevice> = emptyList(),
    selectedRoomFilter: RoomFilter = RoomFilter.ALL,
    onSelectRoomFilter: (RoomFilter) -> Unit = {},
    spotlightShadow: SpotlightShadowState,
    dynamicSpotScenes: List<DynamicSpotlightSceneOption>,
    brothersShadow: BrothersShadowState,
    savedScenes: List<SavedLightingScene>,
    partyState: DrumAndBassState,
    statusMessage: String?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onToggleBulbPower: (String) -> Unit,
    onSetBulbBrightness: (String, Int) -> Unit,
    onSetBulbColour: (String, Int, Int, Int, String) -> Unit,
    onSetBulbWarmWhite: (String, Int, Int) -> Unit,
    onTriggerSpotsPreset: (SpotlightPreset) -> Unit,
    onTriggerDynamicSpot: (DynamicSpotlightSceneOption) -> Unit,
    onTriggerBrothersPreset: (BrothersPreset) -> Unit,
    onRunCinemaPreset: (CinemaPreset) -> Unit,
    onRunMacro: (MacroType) -> Unit,
    onToggleDrumAndBass: () -> Unit,
    onRunWarmRelax: (Int) -> Unit,
    onActivateSavedScene: (SavedLightingScene) -> Unit,
    onRunAllOff: () -> Unit,
    onRunRoomOff: (LightingRoom) -> Unit,
    onRunSpotsAndBrothersOff: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = ObsidianTextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Inline status / Tuya rejection feedback inside the sheet
            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AuraHorrorRed.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, AuraHorrorRed.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = errorMessage,
                        color = Color(0xFFFCA5A5),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            } else if (!statusMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianHairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = statusMessage,
                        color = ChampagneGold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }

            when (target) {
                QuickSheetTarget.LightsPanel -> {
                    LightsControlPanelContent(
                        selectedRoom = selectedRoomFilter,
                        onSelectRoom = onSelectRoomFilter,
                        bulbs = allBulbs,
                        spotlightShadow = spotlightShadow,
                        dynamicSpotScenes = dynamicSpotScenes,
                        brothersShadow = brothersShadow,
                        errorMessage = null,
                        statusMessage = null,
                        onToggleBulbPower = onToggleBulbPower,
                        onSetBulbBrightness = onSetBulbBrightness,
                        onSetBulbColour = onSetBulbColour,
                        onSetBulbWarmWhite = onSetBulbWarmWhite,
                        onTriggerSpotsPreset = onTriggerSpotsPreset,
                        onTriggerDynamicSpot = onTriggerDynamicSpot,
                        onTriggerBrothersPreset = onTriggerBrothersPreset,
                        onRunSpotsAndBrothersOff = onRunSpotsAndBrothersOff,
                    )
                }

                is QuickSheetTarget.BulbControl -> {
                    if (bulbDevice == null) {
                        Text(
                            text = "Bulb unavailable — sync Tuya in Settings.",
                            color = ObsidianTextSecondary,
                            fontSize = 14.sp,
                        )
                    } else {
                        BulbSheetContent(
                            device = bulbDevice,
                            onTogglePower = { onToggleBulbPower(bulbDevice.id) },
                            onSetBrightness = { pct -> onSetBulbBrightness(bulbDevice.id, pct) },
                            onSetColour = { h, s, b, label ->
                                onSetBulbColour(bulbDevice.id, h, s, b, label)
                            },
                            onSetWarmWhite = { temp, bright ->
                                onSetBulbWarmWhite(bulbDevice.id, temp, bright)
                            },
                        )
                    }
                }

                QuickSheetTarget.SpotsControl -> {
                    SheetHeader(
                        title = "Spotlights (Tap-to-Run)",
                        subtitle = "Active: ${spotlightShadow.activeColorLabel}",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SpotlightPreset.entries.forEach { preset ->
                            val selected = spotlightShadow.activeColorKey == preset.key
                            SheetChip(
                                label = if (preset == SpotlightPreset.FADE) "✦ Fade (spots fade)" else preset.label,
                                swatch = Color(preset.swatchHex),
                                selected = selected,
                                onClick = { onTriggerSpotsPreset(preset) },
                            )
                        }
                    }

                    if (dynamicSpotScenes.isNotEmpty()) {
                        Text(
                            text = "DISCOVERED SPOTS SCENES",
                            color = ObsidianTextMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            dynamicSpotScenes.forEach { opt ->
                                SheetChip(
                                    label = opt.label,
                                    swatch = Color(opt.swatchHex),
                                    selected = spotlightShadow.tuyaSceneId == opt.tuyaSceneId,
                                    onClick = { onTriggerDynamicSpot(opt) },
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = ObsidianHairline)
                    PartyModeRow(partyState = partyState, onToggle = onToggleDrumAndBass)
                }

                QuickSheetTarget.BrothersControl -> {
                    SheetHeader(
                        title = "Brothers (Tap-to-Run)",
                        subtitle = "Active: ${brothersShadow.activeLabel}",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BrothersPreset.entries.forEach { preset ->
                            SheetChip(
                                label = preset.label,
                                swatch = Color(preset.swatchHex),
                                selected = brothersShadow.activeKey == preset.key,
                                onClick = { onTriggerBrothersPreset(preset) },
                            )
                        }
                    }
                }

                QuickSheetTarget.CinemaControl -> {
                    SheetHeader(
                        title = "Cinema & Party Modes",
                        subtitle = "Genre lighting, macros & Drum & Bass",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CinemaPreset.entries.forEach { preset ->
                            SheetChip(
                                label = "${preset.label} (${preset.colorName})",
                                swatch = Color(preset.swatchHex),
                                selected = false,
                                onClick = { onRunCinemaPreset(preset) },
                            )
                        }
                        SheetChip(
                            label = "Cinema Mode",
                            swatch = ChampagneGold,
                            selected = false,
                            onClick = { onRunMacro(MacroType.CINEMA) },
                        )
                        SheetChip(
                            label = "Goodnight",
                            swatch = Color(0xFF6366F1),
                            selected = false,
                            onClick = { onRunMacro(MacroType.GOODNIGHT) },
                        )
                    }
                    HorizontalDivider(color = ObsidianHairline)
                    PartyModeRow(partyState = partyState, onToggle = onToggleDrumAndBass)
                }

                QuickSheetTarget.WarmRelaxControl -> {
                    SheetHeader(
                        title = "Warm / Relax & Saved Scenes",
                        subtitle = "Warm white lounge brightness or saved snapshots",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "Cozy 30%" to 30,
                            "Lounge 55%" to 55,
                            "Warm 80%" to 80,
                            "Bright 100%" to 100,
                        ).forEach { (label, pct) ->
                            SheetChip(
                                label = label,
                                swatch = Color(0xFFFFD27D),
                                selected = false,
                                onClick = { onRunWarmRelax(pct) },
                            )
                        }
                    }

                    if (savedScenes.isNotEmpty()) {
                        HorizontalDivider(color = ObsidianHairline)
                        Text(
                            text = "SAVED SCENES",
                            color = ObsidianTextMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            savedScenes.forEach { scene ->
                                SheetChip(
                                    label = scene.name,
                                    swatch = ChampagneGold,
                                    selected = false,
                                    onClick = { onActivateSavedScene(scene) },
                                )
                            }
                        }
                    }
                }

                QuickSheetTarget.AllOffControl -> {
                    SheetHeader(
                        title = "Power Off Scope",
                        subtitle = "Turn off everything or a specific group",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SheetChip(
                            label = "All Lights Off",
                            swatch = AuraHorrorRed,
                            selected = false,
                            onClick = onRunAllOff,
                        )
                        SheetChip(
                            label = "Living Room Bulbs Off",
                            swatch = Color(0xFF94A3B8),
                            selected = false,
                            onClick = { onRunRoomOff(LightingRoom.LIVING_ROOM) },
                        )
                        SheetChip(
                            label = "Bedroom Bulbs Off",
                            swatch = Color(0xFF94A3B8),
                            selected = false,
                            onClick = { onRunRoomOff(LightingRoom.BEDROOM) },
                        )
                        SheetChip(
                            label = "Spots & Brothers Off",
                            swatch = Color(0xFF94A3B8),
                            selected = false,
                            onClick = onRunSpotsAndBrothersOff,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulbSheetContent(
    device: TuyaDevice,
    onTogglePower: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    onSetColour: (hue: Int, satPct: Int, brightPct: Int, label: String) -> Unit,
    onSetWarmWhite: (tempPct: Int, brightPct: Int) -> Unit,
) {
    val dp = remember(device) { TuyaBulbDpHelper.describe(device) }
    var brightnessSlider by remember(device.id) {
        mutableFloatStateOf(device.effectiveBrightnessPercent.toFloat())
    }
    var hueSlider by remember(device.id) {
        mutableFloatStateOf((device.colourHsv?.h ?: 30).toFloat())
    }

    LaunchedEffect(device.effectiveBrightnessPercent) {
        brightnessSlider = device.effectiveBrightnessPercent.toFloat()
    }
    LaunchedEffect(device.colourHsv?.h) {
        device.colourHsv?.h?.let { hueSlider = it.toFloat() }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name,
                color = ObsidianTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (device.online) AuraWildlifeGreen else AuraHorrorRed),
                )
                Text(
                    text = "${if (device.online) "Online" else "Offline"} • ${dp.colourDpBadge}",
                    color = ObsidianTextSecondary,
                    fontSize = 11.sp,
                )
            }
        }
        Switch(
            checked = device.isOn,
            onCheckedChange = { onTogglePower() },
        )
    }

    if (dp.brightnessCode != null || dp.supportsColour) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Brightness",
                    color = ObsidianTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${brightnessSlider.roundToInt()}%",
                    color = ChampagneGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Slider(
                value = brightnessSlider,
                onValueChange = { brightnessSlider = it },
                valueRange = 1f..100f,
                onValueChangeFinished = {
                    onSetBrightness(brightnessSlider.roundToInt())
                },
                colors = SliderDefaults.colors(
                    thumbColor = ChampagneGold,
                    activeTrackColor = ChampagneGold,
                ),
            )
        }
    }

    // White temperature presets
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "WHITE MODE",
            color = ObsidianTextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetChip(
                label = "Warm",
                swatch = Color(0xFFFFD27D),
                selected = device.workMode.equals("white", ignoreCase = true),
                onClick = { onSetWarmWhite(15, brightnessSlider.roundToInt()) },
            )
            if (dp.tempCode != null) {
                SheetChip(
                    label = "Neutral",
                    swatch = Color(0xFFFFF4DC),
                    selected = false,
                    onClick = { onSetWarmWhite(50, brightnessSlider.roundToInt()) },
                )
                SheetChip(
                    label = "Cool",
                    swatch = Color(0xFFDCEBFF),
                    selected = false,
                    onClick = { onSetWarmWhite(90, brightnessSlider.roundToInt()) },
                )
            }
        }
    }

    // Colour mode swatches + Hue bar (strictly switches work_mode = "colour" without bright_value)
    if (dp.supportsColour) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "COLOUR (${dp.colourCode})",
                color = ObsidianTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BULB_COLOR_SWATCHES.forEach { swatch ->
                    SheetChip(
                        label = swatch.label,
                        swatch = swatch.color,
                        selected = device.workMode.equals("colour", ignoreCase = true) &&
                            kotlin.math.abs((device.colourHsv?.h ?: -999) - swatch.hue) <= 12,
                        onClick = {
                            hueSlider = swatch.hue.toFloat()
                            onSetColour(
                                swatch.hue,
                                100,
                                brightnessSlider.roundToInt(),
                                swatch.label,
                            )
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Fine Hue",
                    color = ObsidianTextSecondary,
                    fontSize = 12.sp,
                )
                Text(
                    text = "${hueSlider.roundToInt()}°",
                    color = Color.hsv(hueSlider.coerceIn(0f, 360f), 0.85f, 0.95f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Slider(
                value = hueSlider,
                onValueChange = { hueSlider = it },
                valueRange = 0f..360f,
                onValueChangeFinished = {
                    onSetColour(
                        hueSlider.roundToInt(),
                        100,
                        brightnessSlider.roundToInt(),
                        "Hue ${hueSlider.roundToInt()}°",
                    )
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.hsv(hueSlider.coerceIn(0f, 360f), 0.9f, 1f),
                    activeTrackColor = Color.hsv(hueSlider.coerceIn(0f, 360f), 0.85f, 0.9f),
                ),
            )
        }
    }
}

@Composable
private fun PartyModeRow(
    partyState: DrumAndBassState,
    onToggle: () -> Unit,
) {
    val accent = Color(partyState.currentColorHex)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (partyState.isActive) accent.copy(alpha = 0.2f) else ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, if (partyState.isActive) accent else ObsidianHairline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !partyState.isBusy, onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (partyState.isActive) "Stop Drum & Bass Party" else "Start Drum & Bass Party",
                    color = ObsidianTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = partyState.statusSummary,
                    color = ObsidianTextSecondary,
                    fontSize = 11.sp,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (partyState.isActive) "■ STOP" else "⚡ GO",
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun SheetHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            color = ObsidianTextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            color = ObsidianTextSecondary,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun SheetChip(
    label: String,
    swatch: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) swatch.copy(alpha = 0.22f) else ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) swatch else ObsidianHairline),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(swatch),
            )
            Text(
                text = label,
                color = ObsidianTextPrimary,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LightsControlPanelContent(
    selectedRoom: RoomFilter,
    onSelectRoom: (RoomFilter) -> Unit,
    bulbs: List<TuyaDevice>,
    spotlightShadow: SpotlightShadowState,
    dynamicSpotScenes: List<DynamicSpotlightSceneOption>,
    brothersShadow: BrothersShadowState,
    errorMessage: String?,
    statusMessage: String?,
    onToggleBulbPower: (String) -> Unit,
    onSetBulbBrightness: (String, Int) -> Unit,
    onSetBulbColour: (String, Int, Int, Int, String) -> Unit,
    onSetBulbWarmWhite: (String, Int, Int) -> Unit,
    onTriggerSpotsPreset: (SpotlightPreset) -> Unit,
    onTriggerDynamicSpot: (DynamicSpotlightSceneOption) -> Unit,
    onTriggerBrothersPreset: (BrothersPreset) -> Unit,
    onRunSpotsAndBrothersOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val filteredBulbs = remember(bulbs, selectedRoom) {
        when (selectedRoom) {
            RoomFilter.ALL -> bulbs
            RoomFilter.LIVING_ROOM -> bulbs.filter { resolveBulbRoom(it) == LightingRoom.LIVING_ROOM }
            RoomFilter.BEDROOM -> bulbs.filter { resolveBulbRoom(it) == LightingRoom.BEDROOM }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SheetHeader(
            title = "Lights Control Panel",
            subtitle = "Smart bulbs, Tuya IR Spotlights & Brothers",
        )

        // Room filter pills
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoomFilter.entries.forEach { filter ->
                val selected = selectedRoom == filter
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) ChampagneGold.copy(alpha = 0.22f) else ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, if (selected) ChampagneGold else ObsidianHairline),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectRoom(filter) },
                ) {
                    Text(
                        text = filter.label,
                        color = if (selected) ChampagneGold else ObsidianTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Smart Bulbs Cards
        if (filteredBulbs.isNotEmpty()) {
            Text(
                text = "SMART BULBS (${filteredBulbs.size})",
                color = ObsidianTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            )
            filteredBulbs.forEach { device ->
                SmartBulbControlCard(
                    device = device,
                    onTogglePower = { onToggleBulbPower(device.id) },
                    onSetBrightness = { pct -> onSetBulbBrightness(device.id, pct) },
                    onSetColour = { h, s, b, label -> onSetBulbColour(device.id, h, s, b, label) },
                    onSetWarmWhite = { temp, bright -> onSetBulbWarmWhite(device.id, temp, bright) },
                )
            }
        } else {
            Text(
                text = "No smart bulbs in this room.",
                color = ObsidianTextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        // Tuya IR Spotlights Card (Living Room / All)
        if (selectedRoom == RoomFilter.ALL || selectedRoom == RoomFilter.LIVING_ROOM) {
            SpotlightsControlCard(
                spotlightShadow = spotlightShadow,
                dynamicSpotScenes = dynamicSpotScenes,
                onTriggerPreset = onTriggerSpotsPreset,
                onTriggerDynamicSpot = onTriggerDynamicSpot,
            )

            BrothersControlCard(
                brothersShadow = brothersShadow,
                onTriggerPreset = onTriggerBrothersPreset,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartBulbControlCard(
    device: TuyaDevice,
    onTogglePower: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    onSetColour: (hue: Int, satPct: Int, brightPct: Int, label: String) -> Unit,
    onSetWarmWhite: (tempPct: Int, brightPct: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dp = remember(device) { TuyaBulbDpHelper.describe(device) }
    var brightnessSlider by remember(device.id) {
        mutableFloatStateOf(device.effectiveBrightnessPercent.toFloat())
    }
    var hueSlider by remember(device.id) {
        mutableFloatStateOf((device.colourHsv?.h ?: 30).toFloat())
    }

    LaunchedEffect(device.effectiveBrightnessPercent) {
        brightnessSlider = device.effectiveBrightnessPercent.toFloat()
    }
    LaunchedEffect(device.colourHsv?.h) {
        device.colourHsv?.h?.let { hueSlider = it.toFloat() }
    }

    val providerLabel = if (device.productName.contains("Lepro", ignoreCase = true) || device.id.startsWith("lepro:")) {
        "Lepro+"
    } else {
        "Tuya"
    }
    val roomLabel = resolveBulbRoom(device).label

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianHairline),
        modifier = modifier.fillMaxWidth(),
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = device.name,
                            color = ObsidianTextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ChampagneGold.copy(alpha = 0.15f),
                            border = BorderStroke(0.5.dp, ChampagneGold.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = "$providerLabel • $roomLabel",
                                color = ChampagneGold,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (device.online) AuraWildlifeGreen else AuraHorrorRed),
                        )
                        Text(
                            text = "${if (device.online) "Online" else "Offline"} • ${dp.colourDpBadge}",
                            color = ObsidianTextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
                Switch(
                    checked = device.isOn,
                    onCheckedChange = { onTogglePower() },
                )
            }

            if (dp.brightnessCode != null || dp.supportsColour) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Brightness",
                            color = ObsidianTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${brightnessSlider.roundToInt()}%",
                            color = ChampagneGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = brightnessSlider,
                        onValueChange = { brightnessSlider = it },
                        valueRange = 1f..100f,
                        onValueChangeFinished = {
                            onSetBrightness(brightnessSlider.roundToInt())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = ChampagneGold,
                            activeTrackColor = ChampagneGold,
                        ),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SheetChip(
                    label = "Warm White",
                    swatch = Color(0xFFFFD27D),
                    selected = device.workMode.equals("white", ignoreCase = true),
                    onClick = { onSetWarmWhite(15, brightnessSlider.roundToInt()) },
                )
                if (dp.tempCode != null) {
                    SheetChip(
                        label = "Neutral",
                        swatch = Color(0xFFFFF4DC),
                        selected = false,
                        onClick = { onSetWarmWhite(50, brightnessSlider.roundToInt()) },
                    )
                    SheetChip(
                        label = "Cool",
                        swatch = Color(0xFFDCEBFF),
                        selected = false,
                        onClick = { onSetWarmWhite(90, brightnessSlider.roundToInt()) },
                    )
                }
            }

            if (dp.supportsColour) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "COLOUR DOTS & FINE HUE",
                        color = ObsidianTextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BULB_COLOR_SWATCHES.forEach { swatch ->
                            SheetChip(
                                label = swatch.label,
                                swatch = swatch.color,
                                selected = device.workMode.equals("colour", ignoreCase = true) &&
                                    kotlin.math.abs((device.colourHsv?.h ?: -999) - swatch.hue) <= 12,
                                onClick = {
                                    hueSlider = swatch.hue.toFloat()
                                    onSetColour(
                                        swatch.hue,
                                        100,
                                        brightnessSlider.roundToInt(),
                                        swatch.label,
                                    )
                                },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Custom Hue",
                            color = ObsidianTextSecondary,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = "${hueSlider.roundToInt()}°",
                            color = Color.hsv(hueSlider.coerceIn(0f, 360f), 0.85f, 0.95f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = hueSlider,
                        onValueChange = { hueSlider = it },
                        valueRange = 0f..360f,
                        onValueChangeFinished = {
                            onSetColour(
                                hueSlider.roundToInt(),
                                100,
                                brightnessSlider.roundToInt(),
                                "Hue ${hueSlider.roundToInt()}°",
                            )
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.hsv(hueSlider.coerceIn(0f, 360f), 0.9f, 1f),
                            activeTrackColor = Color.hsv(hueSlider.coerceIn(0f, 360f), 0.85f, 0.9f),
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpotlightsControlCard(
    spotlightShadow: SpotlightShadowState,
    dynamicSpotScenes: List<DynamicSpotlightSceneOption>,
    onTriggerPreset: (SpotlightPreset) -> Unit,
    onTriggerDynamicSpot: (DynamicSpotlightSceneOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianHairline),
        modifier = modifier.fillMaxWidth(),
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
                        text = "Tuya IR Spotlights",
                        color = ObsidianTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "IR Shadow State • ${spotlightShadow.activeColorLabel}",
                        color = ObsidianTextSecondary,
                        fontSize = 11.sp,
                    )
                }
                Switch(
                    checked = spotlightShadow.isOn,
                    onCheckedChange = { turnOn ->
                        onTriggerPreset(if (turnOn) SpotlightPreset.ON else SpotlightPreset.OFF)
                    },
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpotlightPreset.entries.forEach { preset ->
                    val selected = spotlightShadow.activeColorKey == preset.key
                    SheetChip(
                        label = if (preset == SpotlightPreset.FADE) "✦ Fade (spots fade)" else preset.label,
                        swatch = Color(preset.swatchHex),
                        selected = selected,
                        onClick = { onTriggerPreset(preset) },
                    )
                }
            }

            if (dynamicSpotScenes.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    dynamicSpotScenes.forEach { opt ->
                        SheetChip(
                            label = opt.label,
                            swatch = Color(opt.swatchHex),
                            selected = spotlightShadow.tuyaSceneId == opt.tuyaSceneId,
                            onClick = { onTriggerDynamicSpot(opt) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrothersControlCard(
    brothersShadow: BrothersShadowState,
    onTriggerPreset: (BrothersPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianHairline),
        modifier = modifier.fillMaxWidth(),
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
                        text = "Brothers",
                        color = ObsidianTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "IR Shadow State • ${brothersShadow.activeLabel}",
                        color = ObsidianTextSecondary,
                        fontSize = 11.sp,
                    )
                }
                Switch(
                    checked = brothersShadow.isOn,
                    onCheckedChange = { turnOn ->
                        onTriggerPreset(if (turnOn) BrothersPreset.ON else BrothersPreset.OFF)
                    },
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrothersPreset.entries.forEach { preset ->
                    SheetChip(
                        label = preset.label,
                        swatch = Color(preset.swatchHex),
                        selected = brothersShadow.activeKey == preset.key,
                        onClick = { onTriggerPreset(preset) },
                    )
                }
            }
        }
    }
}

@Preview(name = "Lights Control Panel Preview", showBackground = true, backgroundColor = 0xFF0B0F17)
@Composable
fun LightsControlPanelPreview() {
    val sampleBulbs = listOf(
        TuyaDevice(
            id = "lepro_big_lamp",
            name = "big lamp",
            category = "dj",
            productName = "Lepro+ Smart Bulb",
            online = true,
            status = listOf(
                TuyaStatusItem("switch_led", true),
                TuyaStatusItem("bright_value_v2", 800),
                TuyaStatusItem("work_mode", "colour"),
                TuyaStatusItem("colour_data_v2", TuyaHsvColor(45, 1000, 800)),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer", "{\"min\":10,\"max\":1000}"),
                TuyaDeviceFunction("colour_data_v2", "Json"),
            ),
        ),
        TuyaDevice(
            id = "little_lamp",
            name = "little lamp",
            category = "dj",
            productName = "Tuya RGB Bulb",
            online = true,
            status = listOf(
                TuyaStatusItem("switch_led", true),
                TuyaStatusItem("bright_value_v2", 650),
                TuyaStatusItem("work_mode", "white"),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer", "{\"min\":10,\"max\":1000}"),
            ),
        ),
        TuyaDevice(
            id = "lepro_bedroom",
            name = "Bedroom",
            category = "dj",
            productName = "Lepro+ Smart Bulb",
            online = true,
            status = listOf(
                TuyaStatusItem("switch_led", false),
                TuyaStatusItem("bright_value_v2", 500),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer", "{\"min\":10,\"max\":1000}"),
            ),
        ),
        TuyaDevice(
            id = "lepro_hallway",
            name = "Hall Way",
            category = "dj",
            productName = "Lepro+ Smart Bulb",
            online = true,
            status = listOf(
                TuyaStatusItem("switch_led", true),
                TuyaStatusItem("bright_value_v2", 1000),
            ),
            functions = listOf(
                TuyaDeviceFunction("switch_led", "Boolean"),
                TuyaDeviceFunction("bright_value_v2", "Integer", "{\"min\":10,\"max\":1000}"),
            ),
        ),
    )

    var roomFilter by remember { mutableStateOf(RoomFilter.ALL) }

    MaterialTheme {
        Surface(color = Color(0xFF0B0F17), modifier = Modifier.padding(16.dp)) {
            LightsControlPanelContent(
                selectedRoom = roomFilter,
                onSelectRoom = { roomFilter = it },
                bulbs = sampleBulbs,
                spotlightShadow = SpotlightShadowState(activeColorKey = "warm_white", activeColorLabel = "Warm White"),
                dynamicSpotScenes = emptyList(),
                brothersShadow = BrothersShadowState(activeKey = "day", activeLabel = "Day"),
                errorMessage = null,
                statusMessage = "Sample Preview • 4 Bulbs Loaded",
                onToggleBulbPower = {},
                onSetBulbBrightness = { _, _ -> },
                onSetBulbColour = { _, _, _, _, _ -> },
                onSetBulbWarmWhite = { _, _, _ -> },
                onTriggerSpotsPreset = {},
                onTriggerDynamicSpot = {},
                onTriggerBrothersPreset = {},
                onRunSpotsAndBrothersOff = {},
            )
        }
    }
}
