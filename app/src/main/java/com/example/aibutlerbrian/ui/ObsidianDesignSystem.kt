package com.example.aibutlerbrian.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassState
import com.example.aibutlerbrian.ui.theme.AuraAmber
import com.example.aibutlerbrian.ui.theme.AuraDocsBlue
import com.example.aibutlerbrian.ui.theme.AuraHorrorRed
import com.example.aibutlerbrian.ui.theme.AuraWildlifeGreen
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface

internal fun auraColorForPreset(preset: CinemaPreset?): Color = when (preset) {
    CinemaPreset.HORROR -> AuraHorrorRed
    CinemaPreset.DOCS -> AuraDocsBlue
    CinemaPreset.WILDLIFE -> AuraWildlifeGreen
    null -> AuraAmber
}

internal fun auraLabelForPreset(preset: CinemaPreset?): String = when (preset) {
    CinemaPreset.HORROR -> "Horror • Crimson"
    CinemaPreset.DOCS -> "Docs • Cobalt"
    CinemaPreset.WILDLIFE -> "Wildlife • Emerald"
    null -> "Lounge • Warm Amber"
}

@Composable
internal fun rememberAnimatedAuraColor(preset: CinemaPreset?): Color {
    val target = auraColorForPreset(preset)
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "ambientAuraColor",
    )
    return animated
}

/**
 * Animated ambient radial-gradient header that smoothly transitions color
 * according to the active Cinema Genre Preset (Horror=Red, Docs=Blue,
 * Wildlife=Green, Default/Lounge=Warm Amber).
 */
@Composable
internal fun AmbientAuraHeader(
    title: String,
    subtitle: String,
    activePreset: CinemaPreset?,
    isDemoMode: Boolean,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val auraColor = rememberAnimatedAuraColor(activePreset)
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val radius = size.width * 0.92f
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            auraColor.copy(alpha = 0.28f),
                            auraColor.copy(alpha = 0.09f),
                            bgColor.copy(alpha = 0f),
                        ),
                        center = Offset(size.width * 0.5f, -size.height * 0.2f),
                        radius = radius.coerceAtLeast(1f),
                    )
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        softWrap = false,
                        maxLines = 1,
                    )
                    if (isDemoMode) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = ChampagneGold.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                        ) {
                            Text(
                                text = "DEMO",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = ChampagneGold,
                                softWrap = false,
                                maxLines = 1,
                            )
                        }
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
                            .background(auraColor),
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = trailing,
            )
        }
    }
}

/**
 * Animated multi-bar audio-pulse visualizer shown when Drum & Bass party mode is active.
 */
@Composable
internal fun AudioPulseIndicator(
    isActive: Boolean,
    accentColor: Color,
    liveLevel: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "partyAudioPulse")
    val p1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseBar1",
    )
    val p2 by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 410, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseBar2",
    )
    val p3 by transition.animateFloat(
        initialValue = 0.40f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 610, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseBar3",
    )
    val p4 by transition.animateFloat(
        initialValue = 0.70f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 470, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseBar4",
    )

    val boost = liveLevel.coerceIn(0f, 1f) * 0.35f
    val bars = if (isActive) {
        listOf(
            (p1 + boost).coerceIn(0.2f, 1f),
            (p2 + boost).coerceIn(0.2f, 1f),
            (p3 + boost).coerceIn(0.2f, 1f),
            (p4 + boost).coerceIn(0.2f, 1f),
        )
    } else {
        listOf(0.22f, 0.22f, 0.22f, 0.22f)
    }

    Row(
        modifier = modifier.height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        bars.forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((20.dp * fraction).coerceAtLeast(4.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isActive) accentColor else MaterialTheme.colorScheme.outline),
            )
        }
    }
}

/**
 * Crisp bespoke vector icons for the 4 flagship navigation tabs and floating AI Brian CTA.
 */
internal enum class FlagshipIconType {
    HOME,
    CINEMA,
    LIGHTS,
    SYSTEM,
    VOICE_MIC,
}

@Composable
internal fun FlagshipVectorIcon(
    type: FlagshipIconType,
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(
            width = (w * 0.085f).coerceAtLeast(1.8f),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        when (type) {
            FlagshipIconType.HOME -> {
                val roof = Path().apply {
                    moveTo(w * 0.14f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.48f)
                }
                drawPath(roof, color = tint, style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.24f, h * 0.44f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.44f)
                }
                drawPath(body, color = tint, style = stroke)
                drawLine(
                    color = tint,
                    start = Offset(w * 0.42f, h * 0.84f),
                    end = Offset(w * 0.42f, h * 0.60f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.42f, h * 0.60f),
                    end = Offset(w * 0.58f, h * 0.60f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.58f, h * 0.60f),
                    end = Offset(w * 0.58f, h * 0.84f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            FlagshipIconType.CINEMA -> {
                // Sleek widescreen display + play triangle + stand
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke,
                )
                val play = Path().apply {
                    moveTo(w * 0.44f, h * 0.34f)
                    lineTo(w * 0.62f, h * 0.44f)
                    lineTo(w * 0.44f, h * 0.54f)
                    close()
                }
                drawPath(play, color = tint)
                drawLine(
                    color = tint,
                    start = Offset(w * 0.34f, h * 0.82f),
                    end = Offset(w * 0.66f, h * 0.82f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            FlagshipIconType.LIGHTS -> {
                // Bulb silhouette + warm rays
                drawCircle(
                    color = tint,
                    radius = w * 0.24f,
                    center = Offset(w * 0.50f, h * 0.42f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.40f, h * 0.73f),
                    end = Offset(w * 0.60f, h * 0.73f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.43f, h * 0.85f),
                    end = Offset(w * 0.57f, h * 0.85f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                // Top & side rays
                drawLine(tint, Offset(w * 0.50f, h * 0.08f), Offset(w * 0.50f, h * 0.12f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.14f, h * 0.42f), Offset(w * 0.19f, h * 0.42f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.81f, h * 0.42f), Offset(w * 0.86f, h * 0.42f), stroke.width, StrokeCap.Round)
            }

            FlagshipIconType.SYSTEM -> {
                // Three precision control sliders
                val ys = listOf(h * 0.26f, h * 0.50f, h * 0.74f)
                val knobs = listOf(w * 0.34f, w * 0.66f, w * 0.44f)
                ys.forEachIndexed { idx, y ->
                    drawLine(
                        color = tint,
                        start = Offset(w * 0.14f, y),
                        end = Offset(w * 0.86f, y),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = ObsidianBg,
                        radius = w * 0.095f,
                        center = Offset(knobs[idx], y),
                    )
                    drawCircle(
                        color = tint,
                        radius = w * 0.095f,
                        center = Offset(knobs[idx], y),
                        style = stroke,
                    )
                }
            }

            FlagshipIconType.VOICE_MIC -> {
                // Studio microphone capsule + cradle + base
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.36f, h * 0.14f),
                    size = Size(w * 0.28f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 15f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.22f, h * 0.28f),
                    size = Size(w * 0.56f, h * 0.42f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.70f),
                    end = Offset(w * 0.50f, h * 0.86f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.36f, h * 0.86f),
                    end = Offset(w * 0.64f, h * 0.86f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

internal val ObsidianCardBorder = BorderStroke(1.dp, ObsidianHairline)
internal val ObsidianCardColor = ObsidianSurface

/**
 * Prominent Obsidian & Ambient Aura "Drum & Bass" party quick-action card with
 * animated rave border/pulse and a clear "Stop Party / Return to Normal" toggle.
 */
@Composable
internal fun DrumAndBassPartyCard(
    partyState: DrumAndBassState,
    onStartParty: () -> Unit,
    onStopParty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeAccent by animateColorAsState(
        targetValue = if (partyState.isActive) Color(partyState.currentColorHex) else Color(0xFFA855F7),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dnbPartyAccent",
    )
    val cardBg by animateColorAsState(
        targetValue = if (partyState.isActive) activeAccent.copy(alpha = 0.16f) else ObsidianSurface,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "dnbPartyBg",
    )

    Surface(
        onClick = {
            if (!partyState.isBusy) {
                if (partyState.isActive) onStopParty() else onStartParty()
            }
        },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = cardBg,
        border = BorderStroke(
            width = if (partyState.isActive) 1.6.dp else 1.dp,
            color = if (partyState.isActive) activeAccent else activeAccent.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(activeAccent.copy(alpha = if (partyState.isActive) 0.28f else 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (partyState.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = activeAccent,
                        )
                    } else if (partyState.isActive) {
                        AudioPulseIndicator(
                            isActive = true,
                            accentColor = activeAccent,
                            liveLevel = 0.75f,
                        )
                    } else {
                        Text(text = "🎧", fontSize = 20.sp)
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (partyState.isActive) "Drum & Bass • LIVE" else "Drum & Bass",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            softWrap = false,
                            maxLines = 1,
                        )
                        if (partyState.isActive) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(activeAccent),
                            )
                        }
                    }
                    Text(
                        text = if (partyState.isActive) {
                            "Rave cycle: ${partyState.currentColorLabel} • Big Lamp Music / Rave Lights"
                        } else {
                            "175 BPM YouTube + Big Lamp Music Mode & Rave Cycle"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (partyState.isActive) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }

            Surface(
                onClick = {
                    if (!partyState.isBusy) {
                        if (partyState.isActive) onStopParty() else onStartParty()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (partyState.isActive) Color(0xFFE24C4B) else activeAccent,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 11.dp, horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (partyState.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = ObsidianBg,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = if (partyState.isActive) {
                            "■ Stop Party / Return to Normal"
                        } else {
                            "▶ Launch Drum & Bass Party"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (partyState.isActive) Color.White else ObsidianBg,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
