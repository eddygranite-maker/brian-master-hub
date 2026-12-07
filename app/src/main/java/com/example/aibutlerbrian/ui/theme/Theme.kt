package com.example.aibutlerbrian.ui.theme

import android.content.Context
import androidx.core.content.edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BrianThemePreset(val key: String, val label: String) {
    FOREST_DARK("forest_dark", "Forest Dark"),
    MIDNIGHT_SLATE("midnight_slate", "Midnight"),
    WARM_CHARCOAL("warm_charcoal", "Warm Gold");

    companion object {
        fun fromKey(key: String?): BrianThemePreset =
            entries.firstOrNull { it.key == key } ?: FOREST_DARK
    }
}

object BrianThemeStore {
    private const val PREFS_NAME = "ai_brian_theme_prefs"
    private const val KEY_THEME = "theme_preset"

    private val _preset = MutableStateFlow(BrianThemePreset.FOREST_DARK)
    val preset: StateFlow<BrianThemePreset> = _preset.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val saved = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME, null)
        _preset.value = BrianThemePreset.fromKey(saved)
        loaded = true
    }

    fun setPreset(context: Context, preset: BrianThemePreset) {
        _preset.value = preset
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_THEME, preset.key)
            }
    }
}

private val ForestDarkColorScheme = darkColorScheme(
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
    outlineVariant = DarkOutline,
)

private val MidnightSlateColorScheme = darkColorScheme(
    primary = Color(0xFF93C5FD),
    onPrimary = Color(0xFF0B1220),
    primaryContainer = Color(0xFF172540),
    onPrimaryContainer = Color(0xFFF1F5F9),
    secondary = WarmGold,
    onSecondary = Color(0xFF0B1220),
    background = Color(0xFF0B111C),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF131D2E),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF9FB0C8),
    outline = Color(0xFF47628A),
    outlineVariant = Color(0xFF28374E),
)

private val WarmCharcoalColorScheme = darkColorScheme(
    primary = WarmGold,
    onPrimary = Color(0xFF17130C),
    primaryContainer = Color(0xFF312817),
    onPrimaryContainer = Color(0xFFF7F4EE),
    secondary = SageGreen,
    onSecondary = Color(0xFF17130C),
    background = Color(0xFF12100D),
    onBackground = Color(0xFFF7F4EE),
    surface = Color(0xFF1D1A15),
    onSurface = Color(0xFFF7F4EE),
    onSurfaceVariant = Color(0xFFC8BFB0),
    outline = Color(0xFF7D6B48),
    outlineVariant = Color(0xFF423A2D),
)

@Composable
fun AIButlerBrianTheme(
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        BrianThemeStore.ensureLoaded(context)
    }
    val preset by BrianThemeStore.preset.collectAsState()
    val scheme = when (preset) {
        BrianThemePreset.FOREST_DARK -> ForestDarkColorScheme
        BrianThemePreset.MIDNIGHT_SLATE -> MidnightSlateColorScheme
        BrianThemePreset.WARM_CHARCOAL -> WarmCharcoalColorScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography,
        content = content,
    )
}
