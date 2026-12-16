package com.example.aibutlerbrian.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BrianThemePreset(val key: String, val label: String) {
    OBSIDIAN_AURA("obsidian_aura", "Obsidian"),
    FOREST_DARK("forest_dark", "Forest"),
    MIDNIGHT_SLATE("midnight_slate", "Midnight"),
    WARM_CHARCOAL("warm_charcoal", "Gold");

    companion object {
        fun fromKey(key: String?): BrianThemePreset =
            entries.firstOrNull { it.key == key } ?: OBSIDIAN_AURA
    }
}

object BrianThemeStore {
    private const val PREFS_NAME = "ai_brian_theme_prefs"
    private const val KEY_THEME = "theme_preset"

    private val _preset = MutableStateFlow(BrianThemePreset.OBSIDIAN_AURA)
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

private val ObsidianAuraColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = ObsidianBg,
    primaryContainer = ChampagneGoldContainer,
    onPrimaryContainer = ChampagneGoldSoft,
    secondary = Color(0xFF9EB4D8),
    onSecondary = ObsidianBg,
    secondaryContainer = Color(0xFF1C2330),
    onSecondaryContainer = ObsidianTextPrimary,
    tertiary = AuraWildlifeGreen,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = ObsidianTextSecondary,
    outline = ObsidianOutline,
    outlineVariant = ObsidianHairline,
)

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
    surfaceVariant = Color(0xFF1E2D27),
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
    surfaceVariant = Color(0xFF1B2840),
    onSurfaceVariant = Color(0xFF9FB0C8),
    outline = Color(0xFF47628A),
    outlineVariant = Color(0xFF28374E),
)

private val WarmCharcoalColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = Color(0xFF17130C),
    primaryContainer = Color(0xFF312817),
    onPrimaryContainer = Color(0xFFF7F4EE),
    secondary = SageGreen,
    onSecondary = Color(0xFF17130C),
    background = Color(0xFF100F0D),
    onBackground = Color(0xFFF7F4EE),
    surface = Color(0xFF191714),
    onSurface = Color(0xFFF7F4EE),
    surfaceVariant = Color(0xFF23201B),
    onSurfaceVariant = Color(0xFFC8BFB0),
    outline = Color(0xFF7D6B48),
    outlineVariant = Color(0xFF352F25),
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
        BrianThemePreset.OBSIDIAN_AURA -> ObsidianAuraColorScheme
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
