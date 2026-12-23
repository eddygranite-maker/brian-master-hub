package com.example.aibutlerbrian.v2.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ChampagneGoldContainer
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianOutline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceBright
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.ui.theme.ObsidianTextMuted
import com.example.aibutlerbrian.ui.theme.ObsidianTextPrimary
import com.example.aibutlerbrian.ui.theme.ObsidianTextSecondary
import com.example.aibutlerbrian.v2.DpadDirection
import com.example.aibutlerbrian.v2.TrackpadFace
import com.example.aibutlerbrian.v2.TrackpadGestureMath
import kotlin.math.hypot
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GestureTrackpadDeck(
    face: TrackpadFace,
    tvFeedback: String?,
    onToggleFace: () -> Unit,
    onPowerTap: () -> Unit = {},
    onPowerLongPress: () -> Unit = {},
    onDpad: (DpadDirection) -> Unit,
    onOk: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onTvGuide: () -> Unit,
    onMute: () -> Unit,
    onVolumeStep: (Boolean) -> Unit,
    onDigit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Utility strip + 0–9 Flip Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Power Button (Tap = Wake/Refresh, Hold = Sleep)
            Surface(
                shape = CircleShape,
                color = AuraHorrorRed.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, AuraHorrorRed.copy(alpha = 0.75f)),
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onPowerTap,
                        onLongClick = onPowerLongPress,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "⏻",
                        color = Color(0xFFFCA5A5),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            TrackpadActionPill(
                label = "Back",
                onClick = onBack,
                modifier = Modifier.weight(1f),
            )
            TrackpadActionPill(
                label = "Home",
                onClick = onHome,
                modifier = Modifier.weight(1f),
            )
            TrackpadActionPill(
                label = "Guide",
                onClick = onTvGuide,
                modifier = Modifier.weight(1f),
            )
            TrackpadActionPill(
                label = "Mute",
                onClick = onMute,
                modifier = Modifier.weight(1f),
            )
            // Flip Pill: Pad <-> 0-9 Keypad
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (face == TrackpadFace.KEYPAD_0_9) ChampagneGoldContainer else ObsidianSurfaceBright,
                border = BorderStroke(
                    1.dp,
                    if (face == TrackpadFace.KEYPAD_0_9) ChampagneGold else ObsidianOutline,
                ),
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onToggleFace),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (face == TrackpadFace.GESTURE_PAD) "0–9" else "Pad",
                        color = ChampagneGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Main surface: Gesture Pad + Right-edge Volume Rail, or flipped 0–9 Keypad
        AnimatedContent(
            targetState = face,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "trackpadFaceFlip",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { currentFace ->
            when (currentFace) {
                TrackpadFace.GESTURE_PAD -> {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GesturePadSurface(
                            tvFeedback = tvFeedback,
                            onDpad = onDpad,
                            onOk = onOk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        RightEdgeVolumeRail(
                            onVolumeStep = onVolumeStep,
                            modifier = Modifier
                                .width(56.dp)
                                .fillMaxHeight(),
                        )
                    }
                }

                TrackpadFace.KEYPAD_0_9 -> {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NumericKeypadPanel(
                            onDigit = onDigit,
                            onBack = onBack,
                            onOk = onOk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        RightEdgeVolumeRail(
                            onVolumeStep = onVolumeStep,
                            modifier = Modifier
                                .width(56.dp)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GesturePadSurface(
    tvFeedback: String?,
    onDpad: (DpadDirection) -> Unit,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val stepThresholdPx = with(density) { 44.dp.toPx() }
    val tapSlopPx = with(density) { 18.dp.toPx() }

    var activeDirection by remember { mutableStateOf<DpadDirection?>(null) }
    var okFlashTick by remember { mutableLongStateOf(0L) }
    var dirFlashTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(dirFlashTick) {
        if (dirFlashTick > 0L) {
            delay(220L)
            activeDirection = null
        }
    }

    var okPulsing by remember { mutableStateOf(false) }
    LaunchedEffect(okFlashTick) {
        if (okFlashTick > 0L) {
            okPulsing = true
            delay(200L)
            okPulsing = false
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = ObsidianSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (activeDirection != null || okPulsing) {
                ChampagneGold.copy(alpha = 0.65f)
            } else {
                ObsidianHairline
            },
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(stepThresholdPx, tapSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var accX = 0f
                        var accY = 0f
                        var maxTravel = 0f
                        var emittedSwipe = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                break
                            }
                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                accX += delta.x
                                accY += delta.y
                                val travel = hypot(
                                    (change.position.x - startPos.x).toDouble(),
                                    (change.position.y - startPos.y).toDouble(),
                                ).toFloat()
                                if (travel > maxTravel) maxTravel = travel

                                val step = TrackpadGestureMath.consumeDpadStep(
                                    accumulatedX = accX,
                                    accumulatedY = accY,
                                    stepThresholdPx = stepThresholdPx,
                                )
                                accX = step.remainingX
                                accY = step.remainingY
                                if (step.direction != null) {
                                    emittedSwipe = true
                                    activeDirection = step.direction
                                    dirFlashTick = System.nanoTime()
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDpad(step.direction)
                                }
                                change.consume()
                            }
                        }

                        if (!emittedSwipe && maxTravel <= tapSlopPx) {
                            okFlashTick = System.nanoTime()
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOk()
                        }
                    }
                },
        ) {
            // Subtle tactile dot grid
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 28.dp.toPx()
                val radius = 1.3.dp.toPx()
                var x = step
                while (x < size.width) {
                    var y = step
                    while (y < size.height) {
                        drawCircle(
                            color = ObsidianOutline.copy(alpha = 0.25f),
                            radius = radius,
                            center = Offset(x, y),
                        )
                        y += step
                    }
                    x += step
                }
            }

            // Directional edge indicators
            Text(
                text = "▲",
                color = if (activeDirection == DpadDirection.UP) ChampagneGold else ObsidianTextMuted,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
            )
            Text(
                text = "▼",
                color = if (activeDirection == DpadDirection.DOWN) ChampagneGold else ObsidianTextMuted,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            )
            Text(
                text = "◀",
                color = if (activeDirection == DpadDirection.LEFT) ChampagneGold else ObsidianTextMuted,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp),
            )
            Text(
                text = "▶",
                color = if (activeDirection == DpadDirection.RIGHT) ChampagneGold else ObsidianTextMuted,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
            )

            // Center OK target visual
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (okPulsing) ChampagneGoldContainer else ObsidianSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (okPulsing) ChampagneGold else ObsidianHairline,
                    ),
                    modifier = Modifier.size(62.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "OK",
                            color = if (okPulsing) ChampagneGold else ObsidianTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = tvFeedback ?: "Swipe arrows • Tap OK",
                    color = ObsidianTextMuted,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

/**
 * Dedicated right-edge vertical drag rail for TCL TV volume.
 * Drag up = Vol+, drag down = Vol−, tap top half = Vol+, tap bottom half = Vol−.
 */
@Composable
private fun RightEdgeVolumeRail(
    onVolumeStep: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val stepPx = with(density) { 28.dp.toPx() }
    val tapSlopPx = with(density) { 14.dp.toPx() }

    var lastStepUp by remember { mutableStateOf<Boolean?>(null) }
    var flashTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(flashTick) {
        if (flashTick > 0L) {
            delay(240L)
            lastStepUp = null
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(
            1.dp,
            if (lastStepUp != null) ChampagneGold.copy(alpha = 0.7f) else ObsidianHairline,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(stepPx, tapSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var accDy = 0f
                        var maxTravel = 0f
                        var emittedDrag = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) break

                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                accDy += delta.y
                                val travel = kotlin.math.abs(change.position.y - startPos.y)
                                if (travel > maxTravel) maxTravel = travel

                                val result = TrackpadGestureMath.consumeVolumeSteps(
                                    accumulatedDy = accDy,
                                    stepThresholdPx = stepPx,
                                )
                                accDy = result.remainingDy
                                if (result.steps != 0) {
                                    emittedDrag = true
                                    val isUp = result.steps > 0
                                    val count = kotlin.math.abs(result.steps).coerceAtMost(3)
                                    repeat(count) {
                                        onVolumeStep(isUp)
                                    }
                                    lastStepUp = isUp
                                    flashTick = System.nanoTime()
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                change.consume()
                            }
                        }

                        if (!emittedDrag && maxTravel <= tapSlopPx) {
                            val tapTopHalf = startPos.y < (size.height / 2f)
                            lastStepUp = tapTopHalf
                            flashTick = System.nanoTime()
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onVolumeStep(tapTopHalf)
                        }
                    }
                }
                .padding(vertical = 12.dp),
        ) {
            Text(
                text = "+",
                color = if (lastStepUp == true) ChampagneGold else ObsidianTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(14.dp)
                            .height(2.dp)
                            .background(ObsidianOutline.copy(alpha = 0.6f), RoundedCornerShape(1.dp)),
                    )
                }
                Text(
                    text = "VOL",
                    color = if (lastStepUp != null) ChampagneGold else ObsidianTextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(14.dp)
                            .height(2.dp)
                            .background(ObsidianOutline.copy(alpha = 0.6f), RoundedCornerShape(1.dp)),
                    )
                }
            }

            Text(
                text = "−",
                color = if (lastStepUp == false) ChampagneGold else ObsidianTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun TrackpadActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianHairline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = ObsidianTextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
