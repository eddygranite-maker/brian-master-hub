package com.example.aibutlerbrian.v2

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.DrumAndBassController
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.ui.LightingSetupScreen
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianTextMuted
import com.example.aibutlerbrian.v2.components.GestureTrackpadDeck
import com.example.aibutlerbrian.v2.components.HealthStatusBar
import com.example.aibutlerbrian.v2.components.QuickLightControlSheet
import com.example.aibutlerbrian.v2.components.SplitSceneDeck
import com.example.aibutlerbrian.v2.components.V2QuickSettingsSheet
import com.example.aibutlerbrian.voice.RealtimeVoiceActivity
import kotlinx.coroutines.delay

/**
 * V2 Concept B root screen:
 * - Compact Header: live TCL & Tuya health dots + Live Voice & Quick Settings buttons
 * - Top Half (~47%): Chunky Split Scene Deck (6 pinned tiles + Spots Fade / D&B / discovered bulbs)
 * - Bottom Half (~53%): Living Room TCL Gesture Trackpad + Right-Edge Volume Rail + 0–9 Flip Pill
 */
@Composable
fun V2DeckTrackpadScreen(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(context) { V2DeckController(context = context, scope = scope) }

    val uiState by controller.uiState.collectAsState()
    val spotlightShadow by LightingSceneStore.spotlightShadowState.collectAsState()
    val brothersShadow by LightingSceneStore.brothersShadowState.collectAsState()
    val syncedTuyaScenes by LightingSceneStore.syncedTuyaScenes.collectAsState()
    val savedScenes by LightingSceneStore.scenes.collectAsState()
    val activeCinemaPreset by MacroPrefs.activePreset.collectAsState()
    val partyState by DrumAndBassController.state.collectAsState()

    val dynamicSpotScenes = remember(syncedTuyaScenes) {
        LightingSceneStore.extractDynamicSpotlightColors(syncedTuyaScenes)
    }

    LaunchedEffect(controller) {
        controller.initialize()
        while (true) {
            delay(25_000L)
            controller.refreshAll(includeTuyaSync = false)
        }
    }

    BackHandler(enabled = uiState.showFullLightingSetup) {
        controller.setFullLightingSetupVisible(false)
    }

    if (uiState.showFullLightingSetup) {
        LightingSetupScreen(
            onBack = {
                controller.setFullLightingSetupVisible(false)
                controller.refreshTuya()
            },
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        HealthStatusBar(
            health = uiState.health,
            onTapTclDot = controller::refreshTclHealth,
            onTapTuyaDot = controller::refreshTuya,
            onLaunchVoice = {
                context.startActivity(Intent(context, RealtimeVoiceActivity::class.java))
            },
            onOpenLightsPanel = { controller.openQuickSheet(QuickSheetTarget.LightsPanel) },
            onOpenSettings = { controller.setSettingsSheetVisible(true) },
        )

        // Short dismissable error / status banner (surfaces Tuya DP rejections or TCL errors)
        val errorMsg = uiState.lastErrorMessage
        val statusMsg = uiState.lastStatusMessage
        if (!errorMsg.isNullOrBlank() || !statusMsg.isNullOrBlank()) {
            val isError = !errorMsg.isNullOrBlank()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isError) AuraHorrorRed.copy(alpha = 0.16f) else ObsidianSurface,
                border = BorderStroke(
                    1.dp,
                    if (isError) AuraHorrorRed.copy(alpha = 0.65f) else ObsidianHairline,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .clickable(onClick = controller::dismissBanner),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = errorMsg ?: statusMsg.orEmpty(),
                        color = if (isError) Color(0xFFFCA5A5) else ChampagneGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "✕",
                        color = ObsidianTextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }

        // Top Half: Split Scene & Light Deck
        SplitSceneDeck(
            uiState = uiState,
            spotlightShadow = spotlightShadow,
            brothersShadow = brothersShadow,
            activeCinemaPreset = activeCinemaPreset,
            savedScenes = savedScenes,
            partyState = partyState,
            onBigLampBodyTap = controller::toggleBigLamp,
            onBigLampChevronTap = controller::openBigLampSheet,
            onSpotsBodyTap = controller::toggleSpots,
            onSpotsChevronTap = { controller.openQuickSheet(QuickSheetTarget.SpotsControl) },
            onBrothersBodyTap = controller::toggleBrothers,
            onBrothersChevronTap = { controller.openQuickSheet(QuickSheetTarget.BrothersControl) },
            onCinemaBodyTap = controller::runCinemaQuick,
            onCinemaChevronTap = { controller.openQuickSheet(QuickSheetTarget.CinemaControl) },
            onWarmRelaxBodyTap = { controller.runWarmRelax(55) },
            onWarmRelaxChevronTap = { controller.openQuickSheet(QuickSheetTarget.WarmRelaxControl) },
            onAllOffBodyTap = controller::runAllOff,
            onAllOffChevronTap = { controller.openQuickSheet(QuickSheetTarget.AllOffControl) },
            onBulbBodyTap = { id -> controller.toggleBulb(id) },
            onBulbChevronTap = { id -> controller.openQuickSheet(QuickSheetTarget.BulbControl(id)) },
            onTriggerSpotsFade = { controller.triggerSpotsPreset(SpotlightPreset.FADE) },
            onToggleDrumAndBass = controller::toggleDrumAndBass,
            onActivateSavedScene = controller::activateSavedScene,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.47f),
        )

        HorizontalDivider(
            color = ObsidianHairline,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        )

        // Bottom Half: Living Room TCL Gesture Trackpad + Volume Rail + 0–9 Flip Pill
        GestureTrackpadDeck(
            face = uiState.trackpadFace,
            tvFeedback = uiState.lastTvFeedback,
            onToggleFace = controller::toggleTrackpadFace,
            onPowerTap = controller::sendPowerTap,
            onPowerLongPress = controller::sendPowerLongPress,
            onDpad = controller::sendDpad,
            onOk = controller::sendOk,
            onBack = controller::sendBack,
            onHome = controller::sendHome,
            onTvGuide = controller::sendTvGuide,
            onMute = controller::sendMute,
            onVolumeStep = controller::sendVolumeStep,
            onDigit = controller::sendDigit,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.53f),
        )
    }

    // Contextual Chevron Bottom Sheet
    uiState.activeSheet?.let { sheetTarget ->
        val bulb = (sheetTarget as? QuickSheetTarget.BulbControl)?.let { uiState.findBulb(it.deviceId) }
        QuickLightControlSheet(
            target = sheetTarget,
            bulbDevice = bulb,
            allBulbs = uiState.tuyaDevices,
            selectedRoomFilter = uiState.roomFilter,
            onSelectRoomFilter = controller::selectRoomFilter,
            spotlightShadow = spotlightShadow,
            dynamicSpotScenes = dynamicSpotScenes,
            brothersShadow = brothersShadow,
            savedScenes = savedScenes,
            partyState = partyState,
            statusMessage = uiState.lastStatusMessage,
            errorMessage = uiState.lastErrorMessage,
            onDismiss = controller::dismissQuickSheet,
            onToggleBulbPower = { id -> controller.toggleBulb(id) },
            onSetBulbBrightness = controller::applyBulbBrightness,
            onSetBulbColour = controller::applyBulbColour,
            onSetBulbWarmWhite = controller::applyBulbWarmWhite,
            onTriggerSpotsPreset = controller::triggerSpotsPreset,
            onTriggerDynamicSpot = controller::triggerDynamicSpotScene,
            onTriggerBrothersPreset = controller::triggerBrothersPreset,
            onRunCinemaPreset = controller::runCinemaPreset,
            onRunMacro = controller::runMacro,
            onToggleDrumAndBass = controller::toggleDrumAndBass,
            onRunWarmRelax = controller::runWarmRelax,
            onActivateSavedScene = controller::activateSavedScene,
            onRunAllOff = controller::runAllOff,
            onRunRoomOff = controller::runRoomBulbsOff,
            onRunSpotsAndBrothersOff = controller::runSpotsAndBrothersOff,
        )
    }

    // Lightweight V2 Settings Sheet
    if (uiState.showSettingsSheet) {
        V2QuickSettingsSheet(
            health = uiState.health,
            onDismiss = { controller.setSettingsSheetVisible(false) },
            onSaveTvEndpoints = controller::saveTvEndpoints,
            onSaveTuyaCredentials = controller::saveTuyaCredentials,
            onResyncTuya = controller::refreshTuya,
            onOpenFullLightingSetup = { controller.setFullLightingSetupVisible(true) },
        )
    }
}
