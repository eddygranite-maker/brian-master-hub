package com.example.aibutlerbrian.v2.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.lighting.BrothersShadowState
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.lighting.SpotlightShadowState
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassState
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceBright
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.ui.theme.ObsidianTextMuted
import com.example.aibutlerbrian.ui.theme.ObsidianTextPrimary
import com.example.aibutlerbrian.ui.theme.ObsidianTextSecondary
import com.example.aibutlerbrian.v2.V2TileIds
import com.example.aibutlerbrian.v2.V2UiState

@Composable
internal fun SplitSceneDeck(
    uiState: V2UiState,
    spotlightShadow: SpotlightShadowState,
    brothersShadow: BrothersShadowState,
    activeCinemaPreset: CinemaPreset?,
    savedScenes: List<SavedLightingScene>,
    partyState: DrumAndBassState,
    onBigLampBodyTap: () -> Unit,
    onBigLampChevronTap: () -> Unit,
    onSpotsBodyTap: () -> Unit,
    onSpotsChevronTap: () -> Unit,
    onBrothersBodyTap: () -> Unit,
    onBrothersChevronTap: () -> Unit,
    onCinemaBodyTap: () -> Unit,
    onCinemaChevronTap: () -> Unit,
    onWarmRelaxBodyTap: () -> Unit,
    onWarmRelaxChevronTap: () -> Unit,
    onAllOffBodyTap: () -> Unit,
    onAllOffChevronTap: () -> Unit,
    onBulbBodyTap: (String) -> Unit,
    onBulbChevronTap: (String) -> Unit,
    onTriggerSpotsFade: () -> Unit,
    onToggleDrumAndBass: () -> Unit,
    onActivateSavedScene: (SavedLightingScene) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bigLamp = uiState.bigLampDevice
    val bigLampSubtitle = when {
        bigLamp == null && uiState.isLoadingTuya -> "Syncing…"
        bigLamp == null -> "Tap to sync"
        !bigLamp.online -> "Offline"
        bigLamp.isOn -> "On • ${bigLamp.effectiveBrightnessPercent}%"
        else -> "Off"
    }

    val spotsSubtitle = if (spotlightShadow.isOn) {
        spotlightShadow.activeColorLabel
    } else {
        "Off"
    }
    val spotsAccent = when (spotlightShadow.activeColorKey) {
        SpotlightPreset.RED.key -> Color(0xFFE24C4B)
        SpotlightPreset.BLUE.key -> Color(0xFF3B82F6)
        SpotlightPreset.GREEN.key -> Color(0xFF22C55E)
        SpotlightPreset.FADE.key -> Color(0xFFA855F7)
        else -> ChampagneGold
    }

    val brothersSubtitle = if (brothersShadow.isOn) {
        brothersShadow.activeLabel
    } else {
        "Off"
    }
    val brothersAccent = when (brothersShadow.activeKey) {
        "night" -> Color(0xFF6366F1)
        "colour_plus" -> Color(0xFFA855F7)
        else -> ChampagneGold
    }

    val cinemaSubtitle = activeCinemaPreset?.let { "${it.label} (${it.colorName})" } ?: "Horror / Docs"
    val cinemaAccent = activeCinemaPreset?.let { Color(it.swatchHex) } ?: AuraHorrorRed

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Row 1: Big Lamp + Spots
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SplitDeckTile(
                title = bigLamp?.name ?: "Big Lamp",
                subtitle = bigLampSubtitle,
                accentColor = ChampagneGold,
                isActive = bigLamp?.isOn == true,
                isBusy = V2TileIds.BIG_LAMP in uiState.busyTileIds,
                onBodyClick = onBigLampBodyTap,
                onChevronClick = onBigLampChevronTap,
                modifier = Modifier.weight(1f),
            )
            SplitDeckTile(
                title = "Spots",
                subtitle = spotsSubtitle,
                accentColor = spotsAccent,
                isActive = spotlightShadow.isOn,
                isBusy = V2TileIds.SPOTS in uiState.busyTileIds,
                onBodyClick = onSpotsBodyTap,
                onChevronClick = onSpotsChevronTap,
                modifier = Modifier.weight(1f),
            )
        }

        // Row 2: Brothers + Cinema
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SplitDeckTile(
                title = "Brothers",
                subtitle = brothersSubtitle,
                accentColor = brothersAccent,
                isActive = brothersShadow.isOn,
                isBusy = V2TileIds.BROTHERS in uiState.busyTileIds,
                onBodyClick = onBrothersBodyTap,
                onChevronClick = onBrothersChevronTap,
                modifier = Modifier.weight(1f),
            )
            SplitDeckTile(
                title = "Cinema",
                subtitle = cinemaSubtitle,
                accentColor = cinemaAccent,
                isActive = activeCinemaPreset != null,
                isBusy = V2TileIds.CINEMA in uiState.busyTileIds,
                onBodyClick = onCinemaBodyTap,
                onChevronClick = onCinemaChevronTap,
                modifier = Modifier.weight(1f),
            )
        }

        // Row 3: Warm / Relax + All Off
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SplitDeckTile(
                title = "Warm / Relax",
                subtitle = if (uiState.warmRelaxActive) "Lounge 55%" else "Warm White",
                accentColor = Color(0xFFFFD27D),
                isActive = uiState.warmRelaxActive,
                isBusy = V2TileIds.WARM_RELAX in uiState.busyTileIds,
                onBodyClick = onWarmRelaxBodyTap,
                onChevronClick = onWarmRelaxChevronTap,
                modifier = Modifier.weight(1f),
            )
            SplitDeckTile(
                title = "All Off",
                subtitle = "Room / All",
                accentColor = Color(0xFF94A3B8),
                isActive = false,
                isBusy = V2TileIds.ALL_OFF in uiState.busyTileIds,
                onBodyClick = onAllOffBodyTap,
                onChevronClick = onAllOffChevronTap,
                modifier = Modifier.weight(1f),
            )
        }

        // Quick Mood & Saved Scenes Strip (always keeps Spots Fade + Drum & Bass one tap away)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DeckQuickPill(
                label = if (partyState.isActive) "■ Stop D&B" else "⚡ Drum & Bass",
                accent = Color(partyState.currentColorHex),
                isActive = partyState.isActive,
                isBusy = partyState.isBusy || V2TileIds.DRUM_AND_BASS in uiState.busyTileIds,
                onClick = onToggleDrumAndBass,
            )
            DeckQuickPill(
                label = "✦ Spots Fade",
                accent = Color(0xFFA855F7),
                isActive = spotlightShadow.activeColorKey == SpotlightPreset.FADE.key,
                isBusy = V2TileIds.SPOTS in uiState.busyTileIds,
                onClick = onTriggerSpotsFade,
            )
            savedScenes.forEach { scene ->
                DeckQuickPill(
                    label = scene.name,
                    accent = ChampagneGold,
                    isActive = false,
                    isBusy = V2TileIds.scene(scene.id) in uiState.busyTileIds,
                    onClick = { onActivateSavedScene(scene) },
                )
            }
        }

        // Discovered Tuya Bulbs beyond Big Lamp
        if (uiState.otherSmartBulbs.isNotEmpty()) {
            Text(
                text = "MORE BULBS",
                color = ObsidianTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.1.sp,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp),
            )
            uiState.otherSmartBulbs.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { bulb ->
                        DiscoveredBulbTile(
                            bulb = bulb,
                            isBusy = V2TileIds.bulb(bulb.id) in uiState.busyTileIds,
                            onBodyClick = { onBulbBodyTap(bulb.id) },
                            onChevronClick = { onBulbChevronTap(bulb.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredBulbTile(
    bulb: TuyaDevice,
    isBusy: Boolean,
    onBodyClick: () -> Unit,
    onChevronClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = when {
        !bulb.online -> "Offline"
        bulb.isOn -> "On • ${bulb.effectiveBrightnessPercent}%"
        else -> "Off"
    }
    SplitDeckTile(
        title = bulb.name,
        subtitle = subtitle,
        accentColor = ChampagneGold,
        isActive = bulb.isOn && bulb.online,
        isBusy = isBusy,
        onBodyClick = onBodyClick,
        onChevronClick = onChevronClick,
        modifier = modifier,
    )
}

/**
 * Chunky split tile:
 * - Main body (~74% width): tap to immediately run/toggle
 * - Right chevron zone (min 46dp wide, full tile height): tap to open quick brightness/colour/preset sheet
 */
@Composable
internal fun SplitDeckTile(
    title: String,
    subtitle: String,
    accentColor: Color,
    isActive: Boolean,
    isBusy: Boolean,
    onBodyClick: () -> Unit,
    onChevronClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val bgColor by animateColorAsState(
        targetValue = if (isActive) ObsidianSurfaceBright else ObsidianSurfaceElevated,
        label = "tileBg_$title",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) accentColor.copy(alpha = 0.65f) else ObsidianHairline,
        label = "tileBorder_$title",
    )

    Surface(
        modifier = modifier.height(68.dp),
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Primary tap body
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(enabled = !isBusy) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onBodyClick()
                    }
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (isActive) accentColor else ObsidianTextMuted.copy(alpha = 0.4f)
                        ),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = title,
                        color = ObsidianTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        color = if (isActive) accentColor else ObsidianTextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = accentColor,
                    )
                }
            }

            // Hairline divider between body and chevron zone
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .padding(vertical = 10.dp)
                    .background(ObsidianHairline),
            )

            // Corner / side chevron trigger for quick sheet
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .fillMaxHeight()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChevronClick()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "⌄",
                    color = if (isActive) accentColor else ObsidianTextSecondary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun DeckQuickPill(
    label: String,
    accent: Color,
    isActive: Boolean,
    isBusy: Boolean,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isActive) accent.copy(alpha = 0.2f) else ObsidianSurface,
        border = BorderStroke(
            1.dp,
            if (isActive) accent.copy(alpha = 0.8f) else ObsidianHairline,
        ),
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = !isBusy) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.8.dp,
                    color = accent,
                )
            }
            Text(
                text = label,
                color = if (isActive) ObsidianTextPrimary else ObsidianTextSecondary,
                fontSize = 12.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}
