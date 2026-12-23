package com.example.aibutlerbrian.v2.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ChampagneGoldContainer
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.ui.theme.ObsidianTextPrimary
import com.example.aibutlerbrian.ui.theme.ObsidianTextSecondary

@Composable
internal fun NumericKeypadPanel(
    onDigit: (Int) -> Unit,
    onBack: () -> Unit,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val rows = listOf(
            listOf(1, 2, 3),
            listOf(4, 5, 6),
            listOf(7, 8, 9),
        )
        rows.forEach { rowDigits ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowDigits.forEach { digit ->
                    KeypadButton(
                        label = digit.toString(),
                        isAccent = false,
                        onClick = { onDigit(digit) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
        // Bottom row: Back, 0, OK
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KeypadButton(
                label = "← Back",
                isAccent = false,
                isSecondaryLabel = true,
                onClick = onBack,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            KeypadButton(
                label = "0",
                isAccent = false,
                onClick = { onDigit(0) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            KeypadButton(
                label = "OK",
                isAccent = true,
                onClick = onOk,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun KeypadButton(
    label: String,
    isAccent: Boolean,
    isSecondaryLabel: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        shape = RoundedCornerShape(14.dp),
        color = if (isAccent) ChampagneGoldContainer else ObsidianSurfaceElevated,
        border = BorderStroke(
            1.dp,
            if (isAccent) ChampagneGold.copy(alpha = 0.7f) else ObsidianHairline,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = when {
                    isAccent -> ChampagneGold
                    isSecondaryLabel -> ObsidianTextSecondary
                    else -> ObsidianTextPrimary
                },
                fontSize = if (isSecondaryLabel) 14.sp else 20.sp,
                fontWeight = if (isAccent) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}
