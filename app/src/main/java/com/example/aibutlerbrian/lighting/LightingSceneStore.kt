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
    RED("red", "Red", 0xFFE24C4B, "red"),
    BLUE("blue", "Blue", 0xFF3B82F6, "blue"),
    GREEN("green", "Green", 0xFF22C55E, "green"),
    WARM_WHITE("warm_white", "Warm White", 0xFFFFD27D, "white"),
    OFF("off", "Off", 0xFF525B56, null);

    companion object {
        fun fromKey(key: String?): SpotlightPreset? =
            entries.firstOrNull { it.key == key }
    }
}

data class SpotlightSceneMapping(
    val presetKey: String,
    val tuyaHomeId: String = "",
    val tuyaSceneId: String = "",
    val tuyaSceneName: String = "",
) {
    val isMapped: Boolean get() = tuyaHomeId.isNotBlank() && tuyaSceneId.isNotBlank()
}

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

    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    private val _scenes = MutableStateFlow<List<SavedLightingScene>>(emptyList())
    val scenes: StateFlow<List<SavedLightingScene>> = _scenes.asStateFlow()

    private val _spotlightShadowState = MutableStateFlow(SpotlightShadowState())
    val spotlightShadowState: StateFlow<SpotlightShadowState> = _spotlightShadowState.asStateFlow()

    private val _spotlightMappings = MutableStateFlow<Map<String, SpotlightSceneMapping>>(emptyMap())
    val spotlightMappings: StateFlow<Map<String, SpotlightSceneMapping>> = _spotlightMappings.asStateFlow()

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

    internal fun findBestTuyaSceneForPreset(
        preset: SpotlightPreset,
        scenes: List<TuyaScene>,
    ): TuyaScene? {
        val keywords = when (preset) {
            SpotlightPreset.RED -> listOf("red")
            SpotlightPreset.BLUE -> listOf("blue")
            SpotlightPreset.GREEN -> listOf("green")
            SpotlightPreset.WARM_WHITE -> listOf("warm white", "warm", "white")
            SpotlightPreset.OFF -> listOf("off")
        }
        // Prefer scenes that mention "spot" + the color keyword
        val spotScenes = scenes.filter {
            val lower = it.name.lowercase(Locale.UK)
            lower.contains("spot")
        }
        for (kw in keywords) {
            spotScenes.firstOrNull { it.name.lowercase(Locale.UK).contains(kw) }?.let { return it }
        }
        for (kw in keywords) {
            scenes.firstOrNull { it.name.lowercase(Locale.UK).contains(kw) }?.let { return it }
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
                        ?: try {
                            tuyaClient.getUserScenes(tuyaCreds)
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
     * Triggers a Tuya IR Spotlight preset button:
     * 1. Fires the mapped Tuya Tap-to-Run Scene ID (preferred).
     * 2. Falls back to Tuya IR device command if no Tap-to-Run Scene ID is mapped yet.
     * 3. Always saves the new active colour + Scene ID locally as the spotlights' shadow state.
     */
    suspend fun triggerSpotlightPreset(
        context: Context,
        preset: SpotlightPreset,
        fallbackIrSpotDevice: TuyaDevice? = null,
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
                    message = "Spotlights → ${preset.label} (Tuya Scene: $usedSceneName)."
                } else {
                    // Try discovering a matching Tap-to-Run scene on the fly if none mapped yet
                    val discovered = try {
                        tuyaClient.getUserScenes(tuyaCreds)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val autoScene = findBestTuyaSceneForPreset(preset, discovered)
                    if (autoScene != null) {
                        saveSpotlightMapping(appContext, preset, autoScene.homeId, autoScene.id, autoScene.name)
                        tuyaClient.triggerScene(tuyaCreds, autoScene.homeId, autoScene.id)
                        usedHomeId = autoScene.homeId
                        usedSceneId = autoScene.id
                        usedSceneName = autoScene.name
                        message = "Spotlights → ${preset.label} (auto-matched Tuya Scene: ${autoScene.name})."
                    } else if (fallbackIrSpotDevice != null && fallbackIrSpotDevice.usesInfraredApi) {
                        if (preset == SpotlightPreset.OFF) {
                            tuyaClient.toggleDevicePower(tuyaCreds, fallbackIrSpotDevice, turnOn = false)
                        } else {
                            tuyaClient.setDeviceColor(
                                credentials = tuyaCreds,
                                device = fallbackIrSpotDevice,
                                hue = when (preset) {
                                    SpotlightPreset.RED -> 0
                                    SpotlightPreset.BLUE -> 240
                                    SpotlightPreset.GREEN -> 120
                                    else -> 38
                                },
                                colorName = preset.irColorName ?: "white",
                                turnOn = true,
                            )
                        }
                        usedHomeId = ""
                        usedSceneId = ""
                        usedSceneName = ""
                        message = "Spotlights → ${preset.label} via IR (${fallbackIrSpotDevice.name}). Map a Tuya Scene ID below for Tap-to-Run."
                    } else {
                        return@withContext Result.failure(
                            IllegalStateException("No Tuya Tap-to-Run Scene ID mapped for Spotlights '${preset.label}'. Map it in Tuya Scene ID Mapping below.")
                        )
                    }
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
