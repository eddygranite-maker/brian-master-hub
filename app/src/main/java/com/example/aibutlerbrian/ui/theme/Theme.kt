package com.example.aibutlerbrian.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val AIBrianColorScheme = darkColorScheme(
    primary = SageGreen,
    onPrimary = Charcoal,
    primaryContainer = DeepForest,
    onPrimaryContainer = SoftWhite,
    secondary = WarmGold,
    onSecondary = Charcoal,
    background = Charcoal,
    onBackground = SoftWhite,
    surface = DarkSurface,
    onSurface = SoftWhite,
    onSurfaceVariant = MutedGreen,
    outline = ForestGreen,
    outlineVariant = DarkOutline
)

@Composable
fun AIButlerBrianTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AIBrianColorScheme,
        typography = Typography,
        content = content
    )
}
