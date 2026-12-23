package com.example.aibutlerbrian.lighting

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class SpotlightPreset(
    val key: String,
    val label: String,
    val swatchHex: Long,
    val irColorName: String?,
) {
    ON("on", "On", 0xFFE5C07B, null),
    OFF("off", "Off", 0xFF525B56, null),
    RED("red", "Red", 0xFFE24C4B, "red"),
    BLUE("blue", "Blue", 0xFF3B82F6, "blue"),
    GREEN("green", "Green", 0xFF22C55E, "green"),
    WARM_WHITE("warm_white", "Warm White", 0xFFFFD27D, "white"),
    FADE("fade", "Fade", 0xFFE5C07B, null);

    val isRainbowEffect: Boolean get() = this == FADE

    companion object {
        val COLOR_PRESETS: List<SpotlightPreset> = listOf(RED, BLUE, GREEN, WARM_WHITE, FADE)

        fun fromKey(key: String?): SpotlightPreset? =
            entries.firstOrNull { it.key == key }
    }
}

enum class BrothersPreset(
    val key: String,
    val label: String,
    val swatchHex: Long,
    val sceneHint: String,
) {
    ON("on", "On", 0xFFE5C07B, "e.g. brothers on / turn on brothers"),
    OFF("off", "Off", 0xFF525B56, "e.g. brothers off / turn off brothers"),
    DAY("day", "Day", 0xFFFFE49E, "e.g. turn brothers to day"),
    NIGHT("night", "Night", 0xFF6366F1, "e.g. turn brothers to night"),
    COLOUR_PLUS("colour_plus", "Colour+", 0xFFA855F7, "e.g. brothers plus colour");

    companion object {
        val MODE_PRESETS: List<BrothersPreset> = listOf(DAY, NIGHT, COLOUR_PLUS)

        fun fromKey(key: String?): BrothersPreset? =
            entries.firstOrNull { it.key == key }
    }
}

data class BrothersShadowState(
    val activeKey: String = BrothersPreset.OFF.key,
    val activeLabel: String = BrothersPreset.OFF.label,
    val tuyaHomeId: String = "",
    val tuyaSceneId: String = "",
    val tuyaSceneName: String = "",
    val updatedAtMillis: Long = 0L,
) {
    val isOn: Boolean get() = activeKey != BrothersPreset.OFF.key
    val hasSceneId: Boolean get() = tuyaHomeId.isNotBlank() && tuyaSceneId.isNotBlank()
}

data class SpotlightSceneMapping(
    val presetKey: String,
    val tuyaHomeId: String = "",
    val tuyaSceneId: String = "",
    val tuyaSceneName: String = "",
) {
    val isMapped: Boolean get() = tuyaHomeId.isNotBlank() && tuyaSceneId.isNotBlank()
}

data class DynamicSpotlightSceneOption(
    val colorKey: String,
    val label: String,
    val swatchHex: Long,
    val tuyaHomeId: String,
    val tuyaSceneId: String,
    val tuyaSceneName: String,
    val isRainbowEffect: Boolean = false,
)

data class SpotlightShadowState(
    val activeColorKey: String = SpotlightPreset.OFF.key,
    val activeColorLabel: String = SpotlightPreset.OFF.label,
    val tuyaHomeId: String = "",
    val tuyaSceneId: String = "",
    val tuyaSceneName: String = "",
    val updatedAtMillis: Long = 0L,
) {
    val isOn: Boolean get() = activeColorKey != SpotlightPreset.OFF.key
    val hasSceneId: Boolean get() = tuyaHomeId.isNotBlank() && tuyaSceneId.isNotBlank()
}

enum class BulbProvider(val key: String) {
    TUYA("tuya"),
    LEPRO("lepro");

    companion object {
        fun fromKey(key: String?): BulbProvider =
            entries.firstOrNull { it.key == key } ?: TUYA
    }
}

data class BulbSnapshot(
    val provider: BulbProvider,
    val deviceId: String,
    val deviceName: String,
    val onlineAtCapture: Boolean,
    val isOn: Boolean,
    val workMode: String? = null,
    val brightnessPercent: Int? = null,
    val colourTempPercent: Int? = null,
    val hue: Int? = null,
    val saturation: Int? = null,
)

data class SavedLightingScene(
    val id: String,
    val name: String,
    val bulbs: List<BulbSnapshot>,
    val spotlightState: SpotlightShadowState?,
    val offlineBulbNames: List<String> = emptyList(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
) {
    fun subtitle(): String {
        val parts = mutableListOf<String>()
        val onlineCount = bulbs.count { it.onlineAtCapture }
        val totalBulbs = bulbs.size
        if (totalBulbs > 0) {
            parts.add(
                if (onlineCount == totalBulbs) {
                    "$totalBulbs ${if (totalBulbs == 1) "bulb" else "bulbs"}"
                } else {
                    "$onlineCount/$totalBulbs online"
                }
            )
        }
        spotlightState?.let { spots ->
            parts.add("Spots: ${spots.activeColorLabel}")
        }
        return parts.joinToString(" • ").ifBlank { "Empty scene" }
    }
}

data class CapturedLightingSnapshot(
    val bulbs: List<BulbSnapshot>,
    val spotlightState: SpotlightShadowState,
    val offlineBulbNames: List<String>,
    val warnings: List<String>,
) {
    fun previewSummary(): String {
        val onlineCount = bulbs.count { it.onlineAtCapture }
        val base = buildString {
            append("Captured $onlineCount/${bulbs.size} online smart ")
            append(if (bulbs.size == 1) "bulb" else "bulbs")
            append(" • Spotlights: ${spotlightState.activeColorLabel}")
            if (spotlightState.hasSceneId) {
                append(" (Scene ID saved)")
            }
        }
        return if (offlineBulbNames.isEmpty()) {
            base
        } else {
            "$base • Offline: ${offlineBulbNames.joinToString()}"
        }
    }
}

data class SceneActivationOutcome(
    val sceneId: String,
    val sceneName: String,
    val success: Boolean,
    val summary: String,
    val spotlightTriggered: Boolean = false,
)

/**
 * Persistent store and execution engine for:
 * - Saved lighting scenes (smart bulb capability-filtered snapshots + IR spotlight shadow state)
 * - Tuya IR spotlight Tap-to-Run Scene ID mappings & local shadow state
 */
object LightingSceneStore {
    const val TAG = "BrianLightingScenes"

    private const val PREFS_NAME = "ai_brian_lighting_scenes"
    private const val KEY_SCENES_JSON = "saved_scenes_json"
    private const val KEY_SPOTLIGHT_SHADOW_JSON = "spotlight_shadow_json"
    private const val KEY_SPOTLIGHT_MAPPINGS_JSON = "spotlight_mappings_json"
    private const val KEY_BROTHERS_SHADOW_JSON = "brothers_shadow_json"
    private const val KEY_BROTHERS_MAPPINGS_JSON = "brothers_mappings_json"
    private const val KEY_SYNCED_TUYA_SCENES_JSON = "synced_tuya_scenes_json"

    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    private val _scenes = MutableStateFlow<List<SavedLightingScene>>(emptyList())
    val scenes: StateFlow<List<SavedLightingScene>> = _scenes.asStateFlow()

    private val _spotlightShadowState = MutableStateFlow(SpotlightShadowState())
    val spotlightShadowState: StateFlow<SpotlightShadowState> = _spotlightShadowState.asStateFlow()

    private val _spotlightMappings = MutableStateFlow<Map<String, SpotlightSceneMapping>>(emptyMap())
    val spotlightMappings: StateFlow<Map<String, SpotlightSceneMapping>> = _spotlightMappings.asStateFlow()

    private val _brothersShadowState = MutableStateFlow(BrothersShadowState())
    val brothersShadowState: StateFlow<BrothersShadowState> = _brothersShadowState.asStateFlow()

    private val _brothersMappings = MutableStateFlow<Map<String, SpotlightSceneMapping>>(emptyMap())
    val brothersMappings: StateFlow<Map<String, SpotlightSceneMapping>> = _brothersMappings.asStateFlow()

    private val _syncedTuyaScenes = MutableStateFlow<List<TuyaScene>>(emptyList())
    val syncedTuyaScenes: StateFlow<List<TuyaScene>> = _syncedTuyaScenes.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        if (loadedFromPrefs) return
        synchronized(this) {
            if (loadedFromPrefs) return
            val sp = prefs(context)
            _scenes.value = sp.getString(KEY_SCENES_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?.let(::decodeScenes)
                .orEmpty()
            _spotlightShadowState.value = sp.getString(KEY_SPOTLIGHT_SHADOW_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?.let(::decodeShadowState)
                ?: SpotlightShadowState()
            _spotlightMappings.value = sp.getString(KEY_SPOTLIGHT_MAPPINGS_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?.let(::decodeMappings)
                .orEmpty()
            _brothersShadowState.value = sp.getString(KEY_BROTHERS_SHADOW_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?.let(::decodeBrothersShadowState)
                ?: BrothersShadowState()
            _brothersMappings.value = sp.getString(KEY_BROTHERS_MAPPINGS_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?.let(::decodeMappings)
                .orEmpty()
            _syncedTuyaScenes.value = sp.getString(KEY_SYNCED_TUYA_SCENES_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?.let(::decodeSyncedTuyaScenes)
                .orEmpty()
            loadedFromPrefs = true
        }
    }

    fun newSceneId(): String = "scene_${UUID.randomUUID().toString().take(8)}"

    fun saveSceneFromSnapshot(
        context: Context,
        name: String,
        snapshot: CapturedLightingSnapshot,
        existingId: String? = null,
    ): SavedLightingScene {
        ensureLoaded(context)
        val cleanedName = name.trim().ifBlank { "My Scene" }
        val scene = SavedLightingScene(
            id = existingId ?: newSceneId(),
            name = cleanedName,
            bulbs = snapshot.bulbs,
            spotlightState = snapshot.spotlightState,
            offlineBulbNames = snapshot.offlineBulbNames,
            updatedAtMillis = System.currentTimeMillis(),
        )
        val updated = _scenes.value.toMutableList()
        val idx = updated.indexOfFirst { it.id == scene.id }
        if (idx >= 0) {
            updated[idx] = scene
        } else {
            updated.add(0, scene)
        }
        persistScenes(context, updated)
        return scene
    }

    fun renameScene(context: Context, sceneId: String, newName: String): List<SavedLightingScene> {
        ensureLoaded(context)
        val cleaned = newName.trim()
        if (cleaned.isEmpty()) return _scenes.value
        val updated = _scenes.value.map { scene ->
            if (scene.id == sceneId) {
                scene.copy(name = cleaned, updatedAtMillis = System.currentTimeMillis())
            } else {
                scene
            }
        }
        persistScenes(context, updated)
        return updated
    }

    fun deleteScene(context: Context, sceneId: String): List<SavedLightingScene> {
        ensureLoaded(context)
        val updated = _scenes.value.filterNot { it.id == sceneId }
        persistScenes(context, updated)
        return updated
    }

    fun saveSpotlightMapping(
        context: Context,
        preset: SpotlightPreset,
        tuyaHomeId: String,
        tuyaSceneId: String,
        tuyaSceneName: String = "",
    ): Map<String, SpotlightSceneMapping> {
        ensureLoaded(context)
        val updated = _spotlightMappings.value.toMutableMap()
        val cleanedSceneId = tuyaSceneId.trim()
        val cleanedHomeId = tuyaHomeId.trim()
        if (cleanedSceneId.isEmpty()) {
            updated.remove(preset.key)
        } else {
            updated[preset.key] = SpotlightSceneMapping(
                presetKey = preset.key,
                tuyaHomeId = cleanedHomeId,
                tuyaSceneId = cleanedSceneId,
                tuyaSceneName = tuyaSceneName.trim(),
            )
        }
        persistMappings(context, updated)
        return updated
    }

    fun saveCustomSpotlightMapping(
        context: Context,
        colorKey: String,
        tuyaHomeId: String,
        tuyaSceneId: String,
        tuyaSceneName: String = "",
    ): Map<String, SpotlightSceneMapping> {
        ensureLoaded(context)
        val normalizedKey = normalizeSpotlightColorKey(colorKey)
        if (normalizedKey.isEmpty()) return _spotlightMappings.value
        val updated = _spotlightMappings.value.toMutableMap()
        val cleanedSceneId = tuyaSceneId.trim()
        val cleanedHomeId = tuyaHomeId.trim()
        if (cleanedSceneId.isEmpty()) {
            updated.remove(normalizedKey)
        } else {
            updated[normalizedKey] = SpotlightSceneMapping(
                presetKey = normalizedKey,
                tuyaHomeId = cleanedHomeId,
                tuyaSceneId = cleanedSceneId,
                tuyaSceneName = tuyaSceneName.trim(),
            )
        }
        persistMappings(context, updated)
        return updated
    }

    fun updateSyncedTuyaScenes(context: Context, scenes: List<TuyaScene>) {
        ensureLoaded(context)
        _syncedTuyaScenes.value = scenes
        prefs(context).edit {
            putString(KEY_SYNCED_TUYA_SCENES_JSON, encodeSyncedTuyaScenes(scenes))
        }
    }

    /**
     * Auto-matches a colour swatch hex to a dynamic spotlight scene label
     * (Red, Blue, Green, Purple, Orange, Pink, Yellow, Cyan, Warm White, etc.,
     * with a neutral fallback for custom names).
     */
    internal fun swatchHexForColorName(rawLabel: String): Long {
        val norm = rawLabel.trim().lowercase(Locale.UK)
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
        return when {
            norm == "on" -> SpotlightPreset.ON.swatchHex
            norm == "off" -> SpotlightPreset.OFF.swatchHex
            norm.contains("warm") || norm.contains("soft white") || norm.contains("candle") -> 0xFFFFD27DL
            norm.contains("cool white") || norm.contains("daylight") || norm == "white" -> 0xFFF5F6F8L
            norm.contains("red") || norm.contains("crimson") || norm.contains("scarlet") -> 0xFFE24C4BL
            norm.contains("orange") || norm.contains("amber") || norm.contains("peach") || norm.contains("coral") -> 0xFFFF8A2BL
            norm.contains("yellow") || norm.contains("gold") -> 0xFFFACC15L
            norm.contains("green") || norm.contains("emerald") || norm.contains("lime") || norm.contains("jungle") -> 0xFF22C55EL
            norm.contains("cyan") || norm.contains("aqua") || norm.contains("turquoise") || norm.contains("teal") -> 0xFF06B6D4L
            norm.contains("sky blue") || norm.contains("light blue") || norm.contains("ice") -> 0xFF38BDF8L
            norm.contains("blue") || norm.contains("navy") || norm.contains("cobalt") -> 0xFF3B82F6L
            norm.contains("purple") || norm.contains("violet") || norm.contains("lavender") || norm.contains("lilac") || norm.contains("indigo") -> 0xFFA855F7L
            norm.contains("pink") || norm.contains("magenta") || norm.contains("rose") || norm.contains("fuchsia") -> 0xFFEC4899L
            norm.contains("fade") || norm.contains("rainbow") || norm.contains("smooth") || norm.contains("cycle") || norm.contains("flash") || norm.contains("strobe") -> 0xFFE5C07BL
            else -> 0xFF94A3B8L
        }
    }

    internal fun swatchHexForShadowState(shadow: SpotlightShadowState): Long {
        SpotlightPreset.fromKey(shadow.activeColorKey)?.let { return it.swatchHex }
        return swatchHexForColorName(shadow.activeColorLabel.ifBlank { shadow.activeColorKey })
    }

    /**
     * Detects every synced Tuya Tap-to-Run scene whose name starts with `"spots "`
     * (case-insensitive, excluding `spots on` and `spots off`), strips `"spots "`
     * (and optional `"to "`), capitalises the label, auto-matches a swatch colour,
     * and deduplicates scenes with identical names (keeping the first match).
     */
    internal fun extractDynamicSpotlightColors(scenes: List<TuyaScene>): List<DynamicSpotlightSceneOption> {
        if (scenes.isEmpty()) return emptyList()
        val seenKeys = LinkedHashSet<String>()
        val result = mutableListOf<DynamicSpotlightSceneOption>()

        for (scene in scenes) {
            val trimmedName = scene.name.trim().replace(Regex("\\s+"), " ")
            if (!trimmedName.startsWith("spots ", ignoreCase = true)) continue

            var remainder = trimmedName.substring(6).trim()
            if (remainder.startsWith("to ", ignoreCase = true) && remainder.length > 3) {
                remainder = remainder.substring(3).trim()
            }
            if (remainder.isBlank()) continue

            val lowerRemainder = remainder.lowercase(Locale.UK)
            if (lowerRemainder == "on" || lowerRemainder == "off") continue

            val dedupeKey = lowerRemainder
            if (!seenKeys.add(dedupeKey)) continue

            val label = remainder
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ") { word ->
                    word.replaceFirstChar { ch -> ch.titlecase(Locale.UK) }
                }
            val colorKey = normalizeSpotlightColorKey(remainder).ifBlank { dedupeKey.replace(' ', '_') }
            val isRainbow = colorKey == SpotlightPreset.FADE.key ||
                lowerRemainder.contains("fade") ||
                lowerRemainder.contains("rainbow") ||
                lowerRemainder.contains("cycle")
            result.add(
                DynamicSpotlightSceneOption(
                    colorKey = colorKey,
                    label = label,
                    swatchHex = swatchHexForColorName(label),
                    tuyaHomeId = scene.homeId,
                    tuyaSceneId = scene.id,
                    tuyaSceneName = scene.name,
                    isRainbowEffect = isRainbow,
                )
            )
        }
        return result
    }

    /**
     * Triggers a specific dynamic Tuya Tap-to-Run spotlight colour scene directly by its synced
     * Scene ID and updates the local Spotlights Shadow State text and indicator dot to match.
     */
    suspend fun triggerDynamicSpotlightScene(
        context: Context,
        option: DynamicSpotlightSceneOption,
    ): Result<String> {
        ensureLoaded(context)
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        if (!tuyaCreds.isConfigured) {
            return Result.failure(IllegalStateException("Configure Tuya Cloud credentials first."))
        }

        return withContext(Dispatchers.IO) {
            try {
                tuyaClient.triggerScene(tuyaCreds, option.tuyaHomeId, option.tuyaSceneId)
                val standardPreset = SpotlightPreset.fromKey(option.colorKey)
                if (standardPreset != null) {
                    saveSpotlightMapping(
                        context = appContext,
                        preset = standardPreset,
                        tuyaHomeId = option.tuyaHomeId,
                        tuyaSceneId = option.tuyaSceneId,
                        tuyaSceneName = option.tuyaSceneName,
                    )
                } else {
                    saveCustomSpotlightMapping(
                        context = appContext,
                        colorKey = option.colorKey,
                        tuyaHomeId = option.tuyaHomeId,
                        tuyaSceneId = option.tuyaSceneId,
                        tuyaSceneName = option.tuyaSceneName,
                    )
                }
                val shadow = SpotlightShadowState(
                    activeColorKey = option.colorKey,
                    activeColorLabel = option.label,
                    tuyaHomeId = option.tuyaHomeId,
                    tuyaSceneId = option.tuyaSceneId,
                    tuyaSceneName = option.tuyaSceneName,
                    updatedAtMillis = System.currentTimeMillis(),
                )
                updateShadowState(appContext, shadow)
                Result.success("Spotlights → ${option.label} (Tap-to-Run: ${option.tuyaSceneName}).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.d(TAG, "Dynamic spotlight scene '${option.tuyaSceneName}' failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    fun updateShadowState(context: Context, state: SpotlightShadowState): SpotlightShadowState {
        ensureLoaded(context)
        _spotlightShadowState.value = state
        prefs(context).edit {
            putString(KEY_SPOTLIGHT_SHADOW_JSON, encodeShadowState(state).toString())
        }
        return state
    }

    /**
     * Auto-matches discovered Tuya Tap-to-Run scenes to spotlight presets
     * (e.g., "spots to blue" -> BLUE, "spots off" -> OFF) when not already mapped.
     */
    fun autoMatchSpotlightScenes(
        context: Context,
        discoveredScenes: List<TuyaScene>,
        overwriteExisting: Boolean = false,
    ): Int {
        ensureLoaded(context)
        if (discoveredScenes.isEmpty()) return 0
        val updated = _spotlightMappings.value.toMutableMap()
        var matchedCount = 0

        for (preset in SpotlightPreset.entries) {
            if (!overwriteExisting && updated[preset.key]?.isMapped == true) continue
            val match = findBestTuyaSceneForPreset(preset, discoveredScenes) ?: continue
            updated[preset.key] = SpotlightSceneMapping(
                presetKey = preset.key,
                tuyaHomeId = match.homeId,
                tuyaSceneId = match.id,
                tuyaSceneName = match.name,
            )
            matchedCount++
        }
        if (matchedCount > 0) {
            persistMappings(context, updated)
        }
        return matchedCount
    }

    fun saveBrothersMapping(
        context: Context,
        preset: BrothersPreset,
        tuyaHomeId: String,
        tuyaSceneId: String,
        tuyaSceneName: String = "",
    ): Map<String, SpotlightSceneMapping> {
        ensureLoaded(context)
        val updated = _brothersMappings.value.toMutableMap()
        val cleanedSceneId = tuyaSceneId.trim()
        val cleanedHomeId = tuyaHomeId.trim()
        if (cleanedSceneId.isEmpty()) {
            updated.remove(preset.key)
        } else {
            updated[preset.key] = SpotlightSceneMapping(
                presetKey = preset.key,
                tuyaHomeId = cleanedHomeId,
                tuyaSceneId = cleanedSceneId,
                tuyaSceneName = tuyaSceneName.trim(),
            )
        }
        persistBrothersMappings(context, updated)
        return updated
    }

    fun updateBrothersShadowState(context: Context, state: BrothersShadowState): BrothersShadowState {
        ensureLoaded(context)
        _brothersShadowState.value = state
        prefs(context).edit {
            putString(KEY_BROTHERS_SHADOW_JSON, encodeBrothersShadowState(state).toString())
        }
        return state
    }

    /**
     * Auto-matches discovered Tuya Tap-to-Run scenes to Brothers presets
     * (e.g., "brothers on", "turn on brothers", "brothers off", "turn brothers to day",
     * "turn brothers to night", "brothers plus colour") when not already mapped.
     */
    fun autoMatchBrothersScenes(
        context: Context,
        discoveredScenes: List<TuyaScene>,
        overwriteExisting: Boolean = false,
    ): Int {
        ensureLoaded(context)
        if (discoveredScenes.isEmpty()) return 0
        val updated = _brothersMappings.value.toMutableMap()
        var matchedCount = 0

        for (preset in BrothersPreset.entries) {
            if (!overwriteExisting && updated[preset.key]?.isMapped == true) continue
            val match = findBestTuyaSceneForBrothersPreset(preset, discoveredScenes) ?: continue
            updated[preset.key] = SpotlightSceneMapping(
                presetKey = preset.key,
                tuyaHomeId = match.homeId,
                tuyaSceneId = match.id,
                tuyaSceneName = match.name,
            )
            matchedCount++
        }
        if (matchedCount > 0) {
            persistBrothersMappings(context, updated)
        }
        return matchedCount
    }

    private fun matchesWordOrPhrase(text: String, keyword: String): Boolean {
        val lower = text.lowercase(Locale.UK)
        return if (keyword.length <= 3 && !keyword.contains(' ')) {
            Regex("""(?i)(^|[^a-z0-9])${Regex.escape(keyword)}($|[^a-z0-9])""").containsMatchIn(lower)
        } else {
            lower.contains(keyword)
        }
    }

    internal fun findBestTuyaSceneForBrothersPreset(
        preset: BrothersPreset,
        scenes: List<TuyaScene>,
    ): TuyaScene? {
        if (scenes.isEmpty()) return null
        val brotherScenes = scenes.filter { it.name.lowercase(Locale.UK).contains("brother") }
        if (brotherScenes.isEmpty()) return null

        val exactPhrases = when (preset) {
            BrothersPreset.ON -> listOf("brothers on", "turn on brothers", "turn brothers on", "brother on")
            BrothersPreset.OFF -> listOf("brothers off", "turn off brothers", "turn brothers off", "brother off")
            BrothersPreset.DAY -> listOf("turn brothers to day", "brothers to day", "brothers day")
            BrothersPreset.NIGHT -> listOf("turn brothers to night", "brothers to night", "brothers night")
            BrothersPreset.COLOUR_PLUS -> listOf(
                "brothers plus colour",
                "brothers plus color",
                "brothers colour+",
                "brothers color+",
                "brothers colour plus",
                "brothers color plus",
            )
        }

        for (phrase in exactPhrases) {
            brotherScenes.firstOrNull { it.name.trim().lowercase(Locale.UK) == phrase }?.let { return it }
        }
        for (phrase in exactPhrases) {
            brotherScenes.firstOrNull { it.name.lowercase(Locale.UK).contains(phrase) }?.let { return it }
        }

        return when (preset) {
            BrothersPreset.ON -> brotherScenes.firstOrNull { scene ->
                val lower = scene.name.lowercase(Locale.UK)
                matchesWordOrPhrase(lower, "on") &&
                    !matchesWordOrPhrase(lower, "off") &&
                    !matchesWordOrPhrase(lower, "day") &&
                    !matchesWordOrPhrase(lower, "night") &&
                    !lower.contains("colour") &&
                    !lower.contains("color")
            }
            BrothersPreset.OFF -> brotherScenes.firstOrNull { matchesWordOrPhrase(it.name, "off") }
            BrothersPreset.DAY -> brotherScenes.firstOrNull { matchesWordOrPhrase(it.name, "day") }
            BrothersPreset.NIGHT -> brotherScenes.firstOrNull { matchesWordOrPhrase(it.name, "night") }
            BrothersPreset.COLOUR_PLUS -> brotherScenes.firstOrNull { scene ->
                val lower = scene.name.lowercase(Locale.UK)
                lower.contains("plus colour") ||
                    lower.contains("plus color") ||
                    lower.contains("colour+") ||
                    lower.contains("color+") ||
                    lower.contains("colour") ||
                    lower.contains("color")
            }
        }
    }

    suspend fun triggerBrothersPreset(
        context: Context,
        preset: BrothersPreset,
        preloadedScenes: List<TuyaScene>? = null,
    ): Result<String> {
        ensureLoaded(context)
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val mapping = _brothersMappings.value[preset.key]

        if (!tuyaCreds.isConfigured) {
            return Result.failure(IllegalStateException("Configure Tuya Cloud credentials first."))
        }

        return withContext(Dispatchers.IO) {
            try {
                val message: String
                val usedHomeId: String
                val usedSceneId: String
                val usedSceneName: String

                if (mapping != null && mapping.isMapped) {
                    tuyaClient.triggerScene(tuyaCreds, mapping.tuyaHomeId, mapping.tuyaSceneId)
                    usedHomeId = mapping.tuyaHomeId
                    usedSceneId = mapping.tuyaSceneId
                    usedSceneName = mapping.tuyaSceneName.ifBlank { "Brothers ${preset.label}" }
                    message = "Brothers → ${preset.label} (Tap-to-Run: $usedSceneName)."
                } else {
                    val discovered = preloadedScenes?.takeIf { it.isNotEmpty() }
                        ?: tuyaClient.getUserScenes(tuyaCreds)
                    val autoScene = findBestTuyaSceneForBrothersPreset(preset, discovered)
                        ?: return@withContext Result.failure(
                            IllegalStateException(
                                "No Tuya Tap-to-Run Scene mapped for Brothers '${preset.label}'. " +
                                    "Open System → Sync Tuya Scenes to fetch and map your Brothers scenes."
                            )
                        )
                    saveBrothersMapping(appContext, preset, autoScene.homeId, autoScene.id, autoScene.name)
                    tuyaClient.triggerScene(tuyaCreds, autoScene.homeId, autoScene.id)
                    usedHomeId = autoScene.homeId
                    usedSceneId = autoScene.id
                    usedSceneName = autoScene.name
                    message = "Brothers → ${preset.label} (Tap-to-Run: ${autoScene.name})."
                }

                val shadow = BrothersShadowState(
                    activeKey = preset.key,
                    activeLabel = preset.label,
                    tuyaHomeId = usedHomeId,
                    tuyaSceneId = usedSceneId,
                    tuyaSceneName = usedSceneName,
                    updatedAtMillis = System.currentTimeMillis(),
                )
                updateBrothersShadowState(appContext, shadow)
                Log.d(TAG, "Brothers preset '${preset.label}' triggered & shadow saved: $shadow")
                Result.success(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.d(TAG, "Brothers preset '${preset.label}' failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    internal fun findBestTuyaSceneForPreset(
        preset: SpotlightPreset,
        scenes: List<TuyaScene>,
    ): TuyaScene? {
        val spotScenes = scenes.filter { it.name.lowercase(Locale.UK).contains("spot") }
        if (preset == SpotlightPreset.ON) {
            val onPhrases = listOf("spots on", "spot on", "turn on spots", "turn spots on")
            for (p in onPhrases) {
                spotScenes.firstOrNull { it.name.trim().lowercase(Locale.UK) == p }?.let { return it }
            }
            for (p in onPhrases) {
                spotScenes.firstOrNull { it.name.lowercase(Locale.UK).contains(p) }?.let { return it }
            }
            spotScenes.firstOrNull { scene ->
                val lower = scene.name.lowercase(Locale.UK)
                matchesWordOrPhrase(lower, "on") &&
                    !matchesWordOrPhrase(lower, "off") &&
                    !matchesWordOrPhrase(lower, "red") &&
                    !matchesWordOrPhrase(lower, "blue") &&
                    !matchesWordOrPhrase(lower, "green") &&
                    !lower.contains("warm") &&
                    !lower.contains("white")
            }?.let { return it }
            return null
        }

        val keywords = when (preset) {
            SpotlightPreset.RED -> listOf("red")
            SpotlightPreset.BLUE -> listOf("blue")
            SpotlightPreset.GREEN -> listOf("green")
            SpotlightPreset.WARM_WHITE -> listOf("warm white", "warm", "white")
            SpotlightPreset.FADE -> listOf("spots fade", "spot fade", "fade")
            SpotlightPreset.OFF -> listOf("spots off", "spot off", "off")
            SpotlightPreset.ON -> listOf("spots on", "spot on", "on")
        }
        // Prefer scenes that mention "spot" + the keyword
        for (kw in keywords) {
            spotScenes.firstOrNull { matchesWordOrPhrase(it.name, kw) }?.let { return it }
        }
        for (kw in keywords) {
            scenes.firstOrNull { matchesWordOrPhrase(it.name, kw) }?.let { return it }
        }
        return null
    }

    internal fun normalizeSpotlightColorKey(raw: String): String {
        val cleaned = raw.trim().lowercase(Locale.UK)
            .replace('-', '_')
            .replace(Regex("\\s+"), "_")
            .replace(Regex("[^a-z0-9_]"), "")
        return when (cleaned) {
            "warmwhite", "warm", "soft_white", "white" -> SpotlightPreset.WARM_WHITE.key
            "violet" -> "purple"
            "magenta", "hot_pink" -> "pink"
            "amber" -> "orange"
            "aqua", "turquoise" -> "cyan"
            "colour_fade", "color_fade", "rainbow", "cycle" -> "fade"
            else -> cleaned
        }
    }

    internal fun spotlightColorLabel(colorKey: String): String {
        SpotlightPreset.fromKey(colorKey)?.let { return it.label }
        return colorKey
            .replace('_', ' ')
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch -> ch.titlecase(Locale.UK) }
            }
            .ifBlank { "Custom" }
    }

    internal fun spotlightColorKeywords(rawColor: String): List<String> {
        val norm = normalizeSpotlightColorKey(rawColor)
        return when (norm) {
            SpotlightPreset.RED.key -> listOf("red")
            SpotlightPreset.BLUE.key -> listOf("blue")
            SpotlightPreset.GREEN.key -> listOf("green")
            SpotlightPreset.WARM_WHITE.key -> listOf("warm white", "warm", "white")
            SpotlightPreset.OFF.key -> listOf("off")
            "on" -> listOf("on")
            "purple" -> listOf("purple", "violet")
            "orange" -> listOf("orange", "amber")
            "pink" -> listOf("pink", "magenta", "rose")
            "yellow" -> listOf("yellow", "gold")
            "cyan" -> listOf("cyan", "aqua", "turquoise", "teal")
            "fade" -> listOf("fade", "smooth", "cycle", "rainbow")
            "flash" -> listOf("flash", "strobe")
            "strobe" -> listOf("strobe", "flash")
            "smooth" -> listOf("smooth", "fade")
            else -> listOf(norm.replace('_', ' ')).filter { it.isNotBlank() }
        }
    }

    /**
     * Finds the best matching Tuya Tap-to-Run scene for any requested spotlight colour or mode
     * (e.g. "red", "blue", "green", "purple", "orange", "pink", "fade", "on", "off").
     * Prefers scenes mentioning "spot" and uses word-boundary matching for short keywords
     * like "on", "off", and "red".
     */
    internal fun findBestTuyaSceneForColor(
        colorQuery: String,
        scenes: List<TuyaScene>,
    ): TuyaScene? {
        if (scenes.isEmpty()) return null
        val cleanedQuery = colorQuery.trim().lowercase(Locale.UK)
        if (cleanedQuery.isEmpty()) return null

        // 1. Direct scene-name match first
        scenes.firstOrNull { it.name.trim().lowercase(Locale.UK) == cleanedQuery }?.let { return it }

        val keywords = spotlightColorKeywords(cleanedQuery)
        if (keywords.isEmpty()) return null

        val spotScenes = scenes.filter { it.name.lowercase(Locale.UK).contains("spot") }

        fun matchesKeyword(sceneName: String, keyword: String): Boolean {
            val lower = sceneName.lowercase(Locale.UK)
            return if (keyword.length <= 3) {
                Regex("""(?i)(^|[^a-z0-9])${Regex.escape(keyword)}($|[^a-z0-9])""").containsMatchIn(lower)
            } else {
                lower.contains(keyword)
            }
        }

        for (kw in keywords) {
            spotScenes.firstOrNull { matchesKeyword(it.name, kw) }?.let { return it }
        }
        for (kw in keywords) {
            scenes.firstOrNull { matchesKeyword(it.name, kw) }?.let { return it }
        }
        return null
    }

    /**
     * Triggers any spotlight colour or mode (including extended colours like purple, orange,
     * pink, fade, on, off) by matching a saved Tuya Tap-to-Run Scene ID or discovering one from
     * Tuya Cloud, then updating the local IR spotlight shadow state.
     */
    suspend fun triggerSpotlightColor(
        context: Context,
        colorQuery: String,
        preloadedScenes: List<TuyaScene>? = null,
    ): Result<String> {
        ensureLoaded(context)
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val colorKey = normalizeSpotlightColorKey(colorQuery)
        if (colorKey.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please specify a spotlight colour or mode."))
        }
        if (!tuyaCreds.isConfigured) {
            return Result.failure(IllegalStateException("Configure Tuya Cloud credentials first."))
        }

        val label = spotlightColorLabel(colorKey)
        val standardPreset = SpotlightPreset.fromKey(colorKey)
        val savedMapping = _spotlightMappings.value[colorKey]

        return withContext(Dispatchers.IO) {
            try {
                val usedHomeId: String
                val usedSceneId: String
                val usedSceneName: String

                if (savedMapping != null && savedMapping.isMapped) {
                    tuyaClient.triggerScene(tuyaCreds, savedMapping.tuyaHomeId, savedMapping.tuyaSceneId)
                    usedHomeId = savedMapping.tuyaHomeId
                    usedSceneId = savedMapping.tuyaSceneId
                    usedSceneName = savedMapping.tuyaSceneName.ifBlank { "Spotlights $label" }
                } else {
                    val discovered = preloadedScenes?.takeIf { it.isNotEmpty() }
                        ?: _syncedTuyaScenes.value.takeIf { it.isNotEmpty() }
                        ?: try {
                            tuyaClient.getUserScenes(tuyaCreds).also {
                                if (it.isNotEmpty()) updateSyncedTuyaScenes(appContext, it)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }

                    val matchedScene = findBestTuyaSceneForColor(colorQuery, discovered)
                        ?: return@withContext Result.failure(
                            IllegalStateException(
                                buildString {
                                    append("No Tuya Tap-to-Run scene matched spotlights '$colorQuery'.")
                                    val spotNames = discovered
                                        .filter { it.name.lowercase(Locale.UK).contains("spot") }
                                        .map { it.name }
                                    if (spotNames.isNotEmpty()) {
                                        append(" Available spotlight scenes: ${spotNames.joinToString()}.")
                                    }
                                }
                            )
                        )

                    tuyaClient.triggerScene(tuyaCreds, matchedScene.homeId, matchedScene.id)
                    if (standardPreset != null) {
                        saveSpotlightMapping(
                            context = appContext,
                            preset = standardPreset,
                            tuyaHomeId = matchedScene.homeId,
                            tuyaSceneId = matchedScene.id,
                            tuyaSceneName = matchedScene.name,
                        )
                    } else {
                        saveCustomSpotlightMapping(
                            context = appContext,
                            colorKey = colorKey,
                            tuyaHomeId = matchedScene.homeId,
                            tuyaSceneId = matchedScene.id,
                            tuyaSceneName = matchedScene.name,
                        )
                    }
                    usedHomeId = matchedScene.homeId
                    usedSceneId = matchedScene.id
                    usedSceneName = matchedScene.name
                }

                val shadow = SpotlightShadowState(
                    activeColorKey = colorKey,
                    activeColorLabel = label,
                    tuyaHomeId = usedHomeId,
                    tuyaSceneId = usedSceneId,
                    tuyaSceneName = usedSceneName,
                    updatedAtMillis = System.currentTimeMillis(),
                )
                updateShadowState(appContext, shadow)
                val shortStatus = when (colorKey) {
                    SpotlightPreset.OFF.key -> "Turned spots off"
                    "on" -> "Turned spots on"
                    else -> "Triggered spots to ${label.lowercase(Locale.UK)}"
                }
                Log.d(TAG, "Spotlight color '$colorQuery' triggered scene '$usedSceneName' ($usedSceneId) & shadow updated")
                Result.success(shortStatus)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.d(TAG, "Spotlight color '$colorQuery' failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    /**
     * Triggers a Tuya IR Spotlight preset button strictly via Tuya Tap-to-Run Scenes
     * (`POST /v1.0/homes/{home_id}/scenes/{scene_id}/trigger`):
     * 1. Fires the mapped Tuya Tap-to-Run Scene ID if saved.
     * 2. Otherwise auto-matches a synced Tap-to-Run scene from Tuya Cloud and saves the mapping.
     * 3. Always saves the new active colour + Scene ID locally as the spotlights' shadow state
     *    for Snapshot Current Lights (never calls raw `/v2.0/infrareds/.../command`).
     */
    suspend fun triggerSpotlightPreset(
        context: Context,
        preset: SpotlightPreset,
        preloadedScenes: List<TuyaScene>? = null,
    ): Result<String> {
        ensureLoaded(context)
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val mapping = _spotlightMappings.value[preset.key]

        if (!tuyaCreds.isConfigured) {
            return Result.failure(IllegalStateException("Configure Tuya Cloud credentials first."))
        }

        return withContext(Dispatchers.IO) {
            try {
                val message: String
                val usedHomeId: String
                val usedSceneId: String
                val usedSceneName: String

                if (mapping != null && mapping.isMapped) {
                    tuyaClient.triggerScene(tuyaCreds, mapping.tuyaHomeId, mapping.tuyaSceneId)
                    usedHomeId = mapping.tuyaHomeId
                    usedSceneId = mapping.tuyaSceneId
                    usedSceneName = mapping.tuyaSceneName.ifBlank { preset.label }
                    message = "Spotlights → ${preset.label} (Tap-to-Run: $usedSceneName)."
                } else {
                    val discovered = preloadedScenes?.takeIf { it.isNotEmpty() }
                        ?: tuyaClient.getUserScenes(tuyaCreds)
                    val autoScene = findBestTuyaSceneForPreset(preset, discovered)
                        ?: return@withContext Result.failure(
                            IllegalStateException(
                                "No Tuya Tap-to-Run Scene mapped for Spotlights '${preset.label}'. " +
                                    "Tap 'Sync Tuya Scenes' in Lighting Setup to fetch and map your scenes."
                            )
                        )
                    saveSpotlightMapping(appContext, preset, autoScene.homeId, autoScene.id, autoScene.name)
                    tuyaClient.triggerScene(tuyaCreds, autoScene.homeId, autoScene.id)
                    usedHomeId = autoScene.homeId
                    usedSceneId = autoScene.id
                    usedSceneName = autoScene.name
                    message = "Spotlights → ${preset.label} (Tap-to-Run: ${autoScene.name})."
                }

                val shadow = SpotlightShadowState(
                    activeColorKey = preset.key,
                    activeColorLabel = preset.label,
                    tuyaHomeId = usedHomeId,
                    tuyaSceneId = usedSceneId,
                    tuyaSceneName = usedSceneName,
                    updatedAtMillis = System.currentTimeMillis(),
                )
                updateShadowState(appContext, shadow)
                Log.d(TAG, "Spotlight preset '${preset.label}' triggered & shadow saved: $shadow")
                Result.success(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.d(TAG, "Spotlight preset '${preset.label}' failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    /**
     * Captures live state from all synced Tuya & Lepro+ smart bulbs (filtered by each
     * bulb's actual capabilities and flagging offline bulbs) combined with the local
     * shadow state for the Tuya IR spotlights.
     */
    suspend fun captureLiveSnapshot(context: Context): CapturedLightingSnapshot {
        ensureLoaded(context)
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)
        val currentShadow = _spotlightShadowState.value

        return withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaDeferred: Deferred<Result<List<TuyaDevice>>>? = if (tuyaCreds.isConfigured) {
                    async<Result<List<TuyaDevice>>> {
                        try {
                            Result.success(
                                tuyaClient.getUserDevices(
                                    credentials = tuyaCreds,
                                    refreshStatuses = true,
                                    fetchFunctions = true,
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure<List<TuyaDevice>>(e)
                        }
                    }
                } else {
                    null
                }

                val leproDeferred: Deferred<Result<List<LeproDevice>>>? = if (leproCreds.isConfigured) {
                    async<Result<List<LeproDevice>>> {
                        try {
                            Result.success(
                                leproClient.getDevices(
                                    context = appContext,
                                    credentials = leproCreds,
                                    queryLiveStates = true,
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure<List<LeproDevice>>(e)
                        }
                    }
                } else {
                    null
                }

                val tuyaResult = tuyaDeferred?.await()
                val leproResult = leproDeferred?.await()

                val warnings = mutableListOf<String>()
                tuyaResult?.exceptionOrNull()?.message?.let { warnings.add("Tuya: $it") }
                leproResult?.exceptionOrNull()?.message?.let { warnings.add("Lepro+: $it") }

                val smartTuyaBulbs = tuyaResult?.getOrNull().orEmpty().filter { device ->
                    device.isControllableLight && !device.usesInfraredApi && !device.isIrLightDevice
                }
                val leproBulbs = leproResult?.getOrNull().orEmpty()

                val capturedBulbs = buildList {
                    smartTuyaBulbs.forEach { add(captureTuyaBulbSnapshot(it)) }
                    leproBulbs.forEach { add(captureLeproBulbSnapshot(it)) }
                }
                val offlineNames = capturedBulbs
                    .filter { !it.onlineAtCapture }
                    .map { it.deviceName }

                Log.d(
                    TAG,
                    "Captured snapshot: ${capturedBulbs.size} bulbs (${offlineNames.size} offline: $offlineNames), spotlightShadow=$currentShadow"
                )
                CapturedLightingSnapshot(
                    bulbs = capturedBulbs,
                    spotlightState = currentShadow,
                    offlineBulbNames = offlineNames,
                    warnings = warnings,
                )
            }
        }
    }

    /**
     * Filters a Tuya smart bulb's snapshot strictly by its advertised/reported DP capabilities.
     */
    internal fun captureTuyaBulbSnapshot(device: TuyaDevice): BulbSnapshot {
        val supportsBrightness = device.brightnessCode != null
        val supportsTemp = device.tempCode != null
        val supportsColour = device.colourCode != null
        val hsv = if (supportsColour) device.colourHsv else null
        val mode = if (device.hasWorkMode) device.workMode else null

        val effectiveBrightness = when {
            mode == "colour" && hsv != null ->
                ((hsv.v - 10) * 99 / 990 + 1).coerceIn(1, 100)
            supportsBrightness -> device.brightnessPercent
            else -> null
        }

        return BulbSnapshot(
            provider = BulbProvider.TUYA,
            deviceId = device.id,
            deviceName = device.name,
            onlineAtCapture = device.online,
            isOn = device.isOn,
            workMode = mode,
            brightnessPercent = effectiveBrightness,
            colourTempPercent = if (supportsTemp) device.tempPercent else null,
            hue = hsv?.h,
            saturation = hsv?.s,
        )
    }

    internal fun captureLeproBulbSnapshot(device: LeproDevice): BulbSnapshot {
        return BulbSnapshot(
            provider = BulbProvider.LEPRO,
            deviceId = device.id,
            deviceName = device.name,
            onlineAtCapture = device.online,
            isOn = device.isOn,
            workMode = if (device.isColourMode) "colour" else "white",
            brightnessPercent = device.brightnessPercent,
            colourTempPercent = if (!device.isColourMode) device.colourTempPercent else null,
            hue = if (device.isColourMode) device.hue else null,
            saturation = if (device.isColourMode) device.saturation else null,
        )
    }

    /**
     * Activates a saved scene: dispatches all stored smart bulb states (Tuya + Lepro+)
     * AND triggers the saved Tuya Tap-to-Run Scene ID for the IR spotlights concurrently.
     */
    suspend fun activateScene(
        context: Context,
        scene: SavedLightingScene,
    ): SceneActivationOutcome {
        ensureLoaded(context)
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        return withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaSnapshots = scene.bulbs.filter { it.provider == BulbProvider.TUYA }
                val leproSnapshots = scene.bulbs.filter { it.provider == BulbProvider.LEPRO }

                // Load Tuya device metadata once so DP codes/ranges are exact
                val tuyaDevicesByIdDeferred: Deferred<Map<String, TuyaDevice>>? =
                    if (tuyaSnapshots.isNotEmpty() && tuyaCreds.isConfigured) {
                        async<Map<String, TuyaDevice>> {
                            try {
                                tuyaClient.getUserDevices(
                                    credentials = tuyaCreds,
                                    refreshStatuses = false,
                                    fetchFunctions = true,
                                ).associateBy { it.id }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyMap()
                            }
                        }
                    } else {
                        null
                    }

                // Trigger IR Spotlight Tap-to-Run Scene ID in parallel
                val spotlightDeferred: Deferred<Pair<Boolean, String?>>? =
                    scene.spotlightState?.let { savedSpot ->
                        val liveMapping = _spotlightMappings.value[savedSpot.activeColorKey]
                        val homeId = savedSpot.tuyaHomeId.ifBlank { liveMapping?.tuyaHomeId.orEmpty() }
                        val sceneId = savedSpot.tuyaSceneId.ifBlank { liveMapping?.tuyaSceneId.orEmpty() }
                        val sceneName = savedSpot.tuyaSceneName.ifBlank { liveMapping?.tuyaSceneName.orEmpty() }

                        if (tuyaCreds.isConfigured && homeId.isNotBlank() && sceneId.isNotBlank()) {
                            async<Pair<Boolean, String?>> {
                                try {
                                    tuyaClient.triggerScene(tuyaCreds, homeId, sceneId)
                                    updateShadowState(
                                        appContext,
                                        savedSpot.copy(
                                            tuyaHomeId = homeId,
                                            tuyaSceneId = sceneId,
                                            tuyaSceneName = sceneName,
                                            updatedAtMillis = System.currentTimeMillis(),
                                        )
                                    )
                                    Log.d(TAG, "Scene '${scene.name}' triggered Tuya spotlight scene '$sceneName' ($sceneId)")
                                    true to null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    val err = e.message ?: "Spotlight scene failed"
                                    Log.d(TAG, "Scene '${scene.name}' spotlight trigger error: $err")
                                    false to "Spotlights: $err"
                                }
                            }
                        } else {
                            null
                        }
                    }

                // Dispatch Lepro+ bulb snapshots in parallel
                val leproDeferred: Deferred<List<Pair<String, String?>>>? =
                    if (leproSnapshots.isNotEmpty() && leproCreds.isConfigured) {
                        async<List<Pair<String, String?>>> {
                            val outcomes = mutableListOf<Pair<String, String?>>()
                            val offIds = leproSnapshots.filter { !it.isOn }
                            if (offIds.isNotEmpty()) {
                                try {
                                    leproClient.setDevicesPower(
                                        context = appContext,
                                        credentials = leproCreds,
                                        deviceIds = offIds.map { it.deviceId },
                                        isOn = false,
                                    )
                                    offIds.forEach { outcomes.add(it.deviceName to null) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    val err = e.message ?: "Lepro error"
                                    offIds.forEach { outcomes.add(it.deviceName to err) }
                                }
                            }
                            for (snap in leproSnapshots.filter { it.isOn }) {
                                try {
                                    when {
                                        snap.workMode == "colour" && snap.hue != null -> {
                                            leproClient.setDeviceColor(
                                                context = appContext,
                                                credentials = leproCreds,
                                                deviceId = snap.deviceId,
                                                hue = snap.hue,
                                                saturation = snap.saturation ?: 1000,
                                                brightnessPercent = snap.brightnessPercent ?: 100,
                                                turnOn = true,
                                            )
                                        }
                                        snap.colourTempPercent != null -> {
                                            leproClient.setDeviceColourTemp(
                                                context = appContext,
                                                credentials = leproCreds,
                                                deviceId = snap.deviceId,
                                                tempPercent = snap.colourTempPercent,
                                                brightnessPercent = snap.brightnessPercent,
                                                turnOn = true,
                                            )
                                        }
                                        snap.brightnessPercent != null -> {
                                            leproClient.setDeviceBrightness(
                                                context = appContext,
                                                credentials = leproCreds,
                                                deviceId = snap.deviceId,
                                                brightnessPercent = snap.brightnessPercent,
                                                turnOn = true,
                                            )
                                        }
                                        else -> {
                                            leproClient.setDevicePower(
                                                context = appContext,
                                                credentials = leproCreds,
                                                deviceId = snap.deviceId,
                                                isOn = true,
                                            )
                                        }
                                    }
                                    outcomes.add(snap.deviceName to null)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    outcomes.add(snap.deviceName to (e.message ?: "Lepro error"))
                                }
                            }
                            outcomes
                        }
                    } else {
                        null
                    }

                // Dispatch Tuya bulb snapshots concurrently
                val tuyaDevicesById = tuyaDevicesByIdDeferred?.await().orEmpty()
                val tuyaJobs: List<Deferred<Pair<String, String?>>> =
                    if (tuyaCreds.isConfigured) {
                        tuyaSnapshots.map { snap ->
                            async<Pair<String, String?>> {
                                val device = tuyaDevicesById[snap.deviceId]
                                try {
                                    if (device != null) {
                                        applyTuyaSnapshot(tuyaCreds, device, snap)
                                    } else {
                                        tuyaClient.setDevicePower(
                                            credentials = tuyaCreds,
                                            deviceId = snap.deviceId,
                                            switchCode = "switch_led",
                                            isOn = snap.isOn,
                                        )
                                    }
                                    snap.deviceName to null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    snap.deviceName to (e.message ?: "Tuya error")
                                }
                            }
                        }
                    } else {
                        emptyList()
                    }

                val bulbResults = tuyaJobs.awaitAll() + (leproDeferred?.await().orEmpty())
                val spotOutcome = spotlightDeferred?.await()

                val okBulbs = bulbResults.count { it.second == null }
                val failures = bulbResults.mapNotNull { (n, err) -> err?.let { "$n: $it" } }.toMutableList()
                spotOutcome?.second?.let { failures.add(it) }
                val spotOk = spotOutcome?.first == true

                val anySuccess = okBulbs > 0 || spotOk
                val summary = buildString {
                    append("Activated '${scene.name}'")
                    val parts = mutableListOf<String>()
                    if (bulbResults.isNotEmpty()) {
                        parts.add("$okBulbs/${bulbResults.size} bulbs")
                    }
                    if (spotOk) {
                        parts.add("Spotlights → ${scene.spotlightState?.activeColorLabel.orEmpty()}")
                    }
                    if (parts.isNotEmpty()) {
                        append(" (${parts.joinToString(" • ")})")
                    }
                    if (failures.isNotEmpty()) {
                        append(" — failed: ${failures.joinToString("; ")}")
                    }
                }

                Log.d(TAG, "Scene activation result: success=$anySuccess, summary='$summary'")
                SceneActivationOutcome(
                    sceneId = scene.id,
                    sceneName = scene.name,
                    success = anySuccess,
                    summary = summary,
                    spotlightTriggered = spotOk,
                )
            }
        }
    }

    private suspend fun applyTuyaSnapshot(
        creds: com.example.aibutlerbrian.tuya.TuyaCredentials,
        device: TuyaDevice,
        snap: BulbSnapshot,
    ) {
        if (!snap.isOn) {
            tuyaClient.toggleDevicePower(creds, device, turnOn = false)
            return
        }
        when {
            snap.workMode == "colour" && snap.hue != null && device.colourCode != null -> {
                tuyaClient.setDeviceColor(
                    credentials = creds,
                    device = device,
                    hue = snap.hue,
                    saturation = snap.saturation ?: 1000,
                    brightnessPercent = snap.brightnessPercent ?: 100,
                    turnOn = true,
                )
            }
            snap.colourTempPercent != null && device.tempCode != null -> {
                tuyaClient.setDeviceColourTemp(
                    credentials = creds,
                    device = device,
                    tempPercent = snap.colourTempPercent,
                    brightnessPercent = snap.brightnessPercent,
                    turnOn = true,
                )
            }
            snap.brightnessPercent != null && device.brightnessCode != null -> {
                val bCode = device.brightnessCode!!
                tuyaClient.setDeviceBrightness(
                    credentials = creds,
                    deviceId = device.id,
                    brightnessCode = bCode,
                    brightnessValue = device.percentToRawBrightness(snap.brightnessPercent),
                    turnOnSwitchCode = device.switchCode,
                )
            }
            else -> {
                tuyaClient.toggleDevicePower(creds, device, turnOn = true)
            }
        }
    }

    private fun persistScenes(context: Context, list: List<SavedLightingScene>) {
        _scenes.value = list
        prefs(context).edit {
            putString(KEY_SCENES_JSON, encodeScenes(list))
        }
    }

    private fun persistMappings(context: Context, map: Map<String, SpotlightSceneMapping>) {
        _spotlightMappings.value = map
        prefs(context).edit {
            putString(KEY_SPOTLIGHT_MAPPINGS_JSON, encodeMappings(map))
        }
    }

    private fun persistBrothersMappings(context: Context, map: Map<String, SpotlightSceneMapping>) {
        _brothersMappings.value = map
        prefs(context).edit {
            putString(KEY_BROTHERS_MAPPINGS_JSON, encodeMappings(map))
        }
    }

    internal fun encodeScenes(list: List<SavedLightingScene>): String {
        val array = JSONArray()
        for (scene in list) {
            val bulbsArr = JSONArray()
            for (b in scene.bulbs) {
                val obj = JSONObject()
                    .put("provider", b.provider.key)
                    .put("deviceId", b.deviceId)
                    .put("deviceName", b.deviceName)
                    .put("onlineAtCapture", b.onlineAtCapture)
                    .put("isOn", b.isOn)
                b.workMode?.let { obj.put("workMode", it) }
                b.brightnessPercent?.let { obj.put("brightnessPercent", it) }
                b.colourTempPercent?.let { obj.put("colourTempPercent", it) }
                b.hue?.let { obj.put("hue", it) }
                b.saturation?.let { obj.put("saturation", it) }
                bulbsArr.put(obj)
            }
            val offlineArr = JSONArray()
            scene.offlineBulbNames.forEach { offlineArr.put(it) }
            val sceneObj = JSONObject()
                .put("id", scene.id)
                .put("name", scene.name)
                .put("bulbs", bulbsArr)
                .put("offlineBulbNames", offlineArr)
                .put("updatedAtMillis", scene.updatedAtMillis)
            scene.spotlightState?.let {
                sceneObj.put("spotlightState", encodeShadowState(it))
            }
            array.put(sceneObj)
        }
        return array.toString()
    }

    internal fun decodeScenes(raw: String): List<SavedLightingScene> {
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val bulbsArr = obj.optJSONArray("bulbs")
                    val bulbs = buildList {
                        if (bulbsArr != null) {
                            for (bIdx in 0 until bulbsArr.length()) {
                                val bo = bulbsArr.optJSONObject(bIdx) ?: continue
                                val did = bo.optString("deviceId").trim()
                                if (did.isEmpty()) continue
                                add(
                                    BulbSnapshot(
                                        provider = BulbProvider.fromKey(bo.optString("provider")),
                                        deviceId = did,
                                        deviceName = bo.optString("deviceName").ifBlank { did },
                                        onlineAtCapture = bo.optBoolean("onlineAtCapture", true),
                                        isOn = bo.optBoolean("isOn", false),
                                        workMode = bo.optString("workMode").takeIf { it.isNotBlank() },
                                        brightnessPercent = if (bo.has("brightnessPercent")) bo.optInt("brightnessPercent") else null,
                                        colourTempPercent = if (bo.has("colourTempPercent")) bo.optInt("colourTempPercent") else null,
                                        hue = if (bo.has("hue")) bo.optInt("hue") else null,
                                        saturation = if (bo.has("saturation")) bo.optInt("saturation") else null,
                                    )
                                )
                            }
                        }
                    }
                    val offlineArr = obj.optJSONArray("offlineBulbNames")
                    val offlineNames = buildList {
                        if (offlineArr != null) {
                            for (oIdx in 0 until offlineArr.length()) {
                                val n = offlineArr.optString(oIdx).trim()
                                if (n.isNotEmpty()) add(n)
                            }
                        }
                    }
                    val spotObj = obj.optJSONObject("spotlightState")
                    add(
                        SavedLightingScene(
                            id = id,
                            name = obj.optString("name").trim().ifBlank { "Saved Scene" },
                            bulbs = bulbs,
                            spotlightState = spotObj?.let(::decodeShadowStateObj),
                            offlineBulbNames = offlineNames,
                            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeShadowState(state: SpotlightShadowState): JSONObject = JSONObject()
        .put("activeColorKey", state.activeColorKey)
        .put("activeColorLabel", state.activeColorLabel)
        .put("tuyaHomeId", state.tuyaHomeId)
        .put("tuyaSceneId", state.tuyaSceneId)
        .put("tuyaSceneName", state.tuyaSceneName)
        .put("updatedAtMillis", state.updatedAtMillis)

    private fun decodeShadowState(raw: String): SpotlightShadowState? = try {
        decodeShadowStateObj(JSONObject(raw))
    } catch (_: Exception) {
        null
    }

    private fun decodeShadowStateObj(obj: JSONObject): SpotlightShadowState {
        val key = obj.optString("activeColorKey").ifBlank { SpotlightPreset.OFF.key }
        val fallbackLabel = SpotlightPreset.fromKey(key)?.label ?: "Off"
        return SpotlightShadowState(
            activeColorKey = key,
            activeColorLabel = obj.optString("activeColorLabel").ifBlank { fallbackLabel },
            tuyaHomeId = obj.optString("tuyaHomeId").trim(),
            tuyaSceneId = obj.optString("tuyaSceneId").trim(),
            tuyaSceneName = obj.optString("tuyaSceneName").trim(),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
        )
    }

    private fun encodeBrothersShadowState(state: BrothersShadowState): JSONObject = JSONObject()
        .put("activeKey", state.activeKey)
        .put("activeLabel", state.activeLabel)
        .put("tuyaHomeId", state.tuyaHomeId)
        .put("tuyaSceneId", state.tuyaSceneId)
        .put("tuyaSceneName", state.tuyaSceneName)
        .put("updatedAtMillis", state.updatedAtMillis)

    private fun decodeBrothersShadowState(raw: String): BrothersShadowState? = try {
        val obj = JSONObject(raw)
        val key = obj.optString("activeKey").ifBlank { BrothersPreset.OFF.key }
        val fallbackLabel = BrothersPreset.fromKey(key)?.label ?: "Off"
        BrothersShadowState(
            activeKey = key,
            activeLabel = obj.optString("activeLabel").ifBlank { fallbackLabel },
            tuyaHomeId = obj.optString("tuyaHomeId").trim(),
            tuyaSceneId = obj.optString("tuyaSceneId").trim(),
            tuyaSceneName = obj.optString("tuyaSceneName").trim(),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
        )
    } catch (_: Exception) {
        null
    }

    private fun encodeSyncedTuyaScenes(scenes: List<TuyaScene>): String {
        val arr = JSONArray()
        for (scene in scenes) {
            arr.put(
                JSONObject()
                    .put("id", scene.id)
                    .put("homeId", scene.homeId)
                    .put("name", scene.name)
            )
        }
        return arr.toString()
    }

    private fun decodeSyncedTuyaScenes(raw: String): List<TuyaScene> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val homeId = obj.optString("homeId").trim()
                    val name = obj.optString("name").trim()
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        add(TuyaScene(id = id, homeId = homeId, name = name))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeMappings(map: Map<String, SpotlightSceneMapping>): String {
        val obj = JSONObject()
        for ((key, mapping) in map) {
            obj.put(
                key,
                JSONObject()
                    .put("presetKey", mapping.presetKey)
                    .put("tuyaHomeId", mapping.tuyaHomeId)
                    .put("tuyaSceneId", mapping.tuyaSceneId)
                    .put("tuyaSceneName", mapping.tuyaSceneName)
            )
        }
        return obj.toString()
    }

    private fun decodeMappings(raw: String): Map<String, SpotlightSceneMapping> {
        return try {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = obj.optJSONObject(key) ?: continue
                    val sceneId = item.optString("tuyaSceneId").trim()
                    if (sceneId.isNotEmpty()) {
                        put(
                            key,
                            SpotlightSceneMapping(
                                presetKey = item.optString("presetKey").ifBlank { key },
                                tuyaHomeId = item.optString("tuyaHomeId").trim(),
                                tuyaSceneId = sceneId,
                                tuyaSceneName = item.optString("tuyaSceneName").trim(),
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
