package com.example.aibutlerbrian.macros

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.cinema.CinemaBangPrefs
import com.example.aibutlerbrian.cinema.CinemaBangService
import com.example.aibutlerbrian.cinema.CinemaPrefs
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.ui.TvRemoteManager
import com.example.aibutlerbrian.ui.loadSelectedTvRoom
import com.example.aibutlerbrian.voice.GeminiLiveTools
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class MacroType(val key: String, val label: String) {
    CINEMA("cinema", "Cinema Mode"),
    GOODNIGHT("goodnight", "Goodnight Mode");

    companion object {
        fun fromName(raw: String): MacroType? {
            val norm = raw.trim().lowercase(Locale.UK)
                .replace('-', ' ')
                .replace('_', ' ')
                .replace(Regex("\\s+"), " ")
            return when {
                norm in setOf("cinema", "cinema mode", "movie", "movie mode", "films", "film mode") -> CINEMA
                norm in setOf("goodnight", "good night", "goodnight mode", "bedtime", "night", "sleep") -> GOODNIGHT
                norm.contains("cinema") -> CINEMA
                norm.contains("goodnight") || norm.contains("good night") || norm.contains("bedtime") -> GOODNIGHT
                else -> null
            }
        }
    }
}

enum class CinemaPreset(
    val id: String,
    val label: String,
    val colorName: String,
    val hsv: Triple<Int, Int, Int>, // Hue (0-360), Tuya Sat (0-1000), Tuya Val (0-1000)
    val flashTarget: String = "big_lamp",
    val bigLampFlashEnabled: Boolean = true,
    val littleLampFlashAutoStart: Boolean = false,
) {
    HORROR(
        id = "horror",
        label = "Horror",
        colorName = "Red",
        hsv = Triple(0, 1000, 1000),
    ),
    DOCS(
        id = "docs",
        label = "Docs",
        colorName = "Blue",
        hsv = Triple(240, 1000, 1000),
    ),
    WILDLIFE(
        id = "wildlife",
        label = "Wildlife",
        colorName = "Green",
        hsv = Triple(120, 1000, 1000),
    );

    val spotlightPreset: SpotlightPreset
        get() = when (this) {
            HORROR -> SpotlightPreset.RED
            DOCS -> SpotlightPreset.BLUE
            WILDLIFE -> SpotlightPreset.GREEN
        }

    val swatchHex: Long
        get() = when (this) {
            HORROR -> 0xFFE24C4BL
            DOCS -> 0xFF3B82F6L
            WILDLIFE -> 0xFF22C55EL
        }

    val brightnessPercent: Int
        get() = (hsv.third / 10).coerceIn(1, 100)

    companion object {
        private val DOC_WORD_REGEX = Regex("""\bdocs?\b""")
        private val NON_ALPHANUMERIC_REGEX = Regex("[^a-z0-9\\s]")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val VOICE_LEADING_VERBS = Regex(
            """^(?:(?:turn|switch|put)\s+on|set|activate|start|enable|run|use)\s+"""
        )
        private val VOICE_LEADING_TURN_TARGET = Regex("""^(?:turn|switch|put)\s+(.+?)\s+on$""")
        private val VOICE_TRAILING_SCENE_SUFFIX = Regex(
            """(?:\s+(?:lighting|lights|light|mode|preset|scene|theme))+$"""
        )

        private fun normalizeAlias(raw: String): String = raw
            .trim()
            .lowercase(Locale.UK)
            .replace(NON_ALPHANUMERIC_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

        fun fromId(id: String?): CinemaPreset? =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }

        fun fromName(raw: String): CinemaPreset? {
            val norm = normalizeAlias(raw)
            if (norm.isEmpty()) return null
            return when {
                norm in setOf("horror", "scary", "red") || norm.contains("horror") -> HORROR
                norm in setOf("docs", "doc", "documentary", "documentaries", "blue", "underwater", "under water") ||
                    norm.contains("underwater") ||
                    norm.contains("under water") ||
                    norm.contains("documentar") ||
                    DOC_WORD_REGEX.containsMatchIn(norm) -> DOCS
                norm in setOf("wildlife", "nature", "green", "jungle") ||
                    norm.contains("wildlife") ||
                    norm.contains("jungle") -> WILDLIFE
                else -> null
            }
        }

        /**
         * Resolves voice/concierge scene phrases (e.g. "jungle", "jungle lighting", "underwater",
         * "wildlife mode", "docs", "horror") without matching bare colour words or "off" commands.
         */
        fun fromVoiceSceneAlias(raw: String): CinemaPreset? {
            var norm = normalizeAlias(raw)
            if (norm.isEmpty()) return null
            if (Regex("""\boff\b""").containsMatchIn(norm)) return null

            VOICE_LEADING_TURN_TARGET.matchEntire(norm)?.let { match ->
                norm = match.groupValues[1].trim()
            }
            norm = norm.replace(VOICE_LEADING_VERBS, "").trim()
            norm = norm.replace(Regex("""^(?:the|my)\s+"""), "").trim()
            norm = norm.replace(VOICE_TRAILING_SCENE_SUFFIX, "").trim()
            if (norm.isEmpty()) return null

            return when (norm) {
                "horror", "scary" -> HORROR
                "docs", "doc", "documentary", "documentaries", "underwater", "under water" -> DOCS
                "wildlife", "nature", "jungle" -> WILDLIFE
                else -> null
            }
        }

        /**
         * Returns true when a Saved Scene name duplicates one of the built-in Cinema Genre Presets
         * (Horror -> Red, Docs -> Blue / underwater, Wildlife -> Green / jungle) so the daily
         * Lighting screen does not render redundant cards.
         */
        fun isDuplicateSavedSceneName(sceneName: String): Boolean {
            val norm = normalizeAlias(sceneName)
                .replace(VOICE_TRAILING_SCENE_SUFFIX, "")
                .trim()
            return norm in setOf(
                "horror",
                "jungle",
                "underwater",
                "under water",
                "docs",
                "wildlife",
            )
        }
    }
}

enum class CinemaPresetLightTarget(val key: String, val label: String) {
    BIG("big_lamp", "Big"),
    LITTLE("little_lamp", "Little"),
    BROTHERS("brothers", "Brothers"),
}

data class ActiveCinemaPresetState(
    val preset: CinemaPreset? = null,
    val flashTarget: String = "big_lamp",
    val bigLampFlashEnabled: Boolean = true,
    val littleLampFlashAutoStart: Boolean = false,
)

enum class CinemaSpotlightMode(val key: String, val label: String, val preset: SpotlightPreset) {
    OFF("off", "Off", SpotlightPreset.OFF),
    WARM_WHITE("warm_white", "Warm White", SpotlightPreset.WARM_WHITE);

    companion object {
        fun fromKey(key: String?): CinemaSpotlightMode =
            entries.firstOrNull { it.key == key } ?: OFF
    }
}

data class CinemaMacroConfig(
    val savedSceneId: String = "",
    val spotlightMode: CinemaSpotlightMode = CinemaSpotlightMode.OFF,
    val launchAppName: String = "",
    val volumeStepAdjust: Int = 0,
    val openLeproApp: Boolean = true,
) {
    val safeVolumeAdjust: Int get() = volumeStepAdjust.coerceIn(-10, 10)
}

data class LeproLaunchResult(
    val launched: Boolean,
    val statusMessage: String,
    val resolvedPackage: String? = null,
)

data class MacroRunResult(
    val macro: MacroType,
    val success: Boolean,
    val summary: String,
)

object MacroPrefs {
    private const val PREFS_NAME = "ai_brian_macros"
    private const val KEY_CINEMA_SCENE_ID = "cinema_scene_id"
    private const val KEY_CINEMA_SPOTLIGHT_MODE = "cinema_spotlight_mode"
    private const val KEY_CINEMA_LAUNCH_APP = "cinema_launch_app"
    private const val KEY_CINEMA_VOLUME_ADJUST = "cinema_volume_adjust"
    private const val KEY_CINEMA_OPEN_LEPRO_APP = "cinema_open_lepro_app"
    private const val KEY_ACTIVE_PRESET_ID = "cinema_active_preset_id"
    private const val KEY_ACTIVE_FLASH_TARGET = "cinema_active_flash_target"
    private const val KEY_ACTIVE_BIG_LAMP_FLASH = "cinema_active_big_lamp_flash"
    private const val KEY_ACTIVE_LITTLE_LAMP_FLASH_AUTO = "cinema_active_little_lamp_flash_auto"

    private val _activePreset = MutableStateFlow<CinemaPreset?>(null)
    val activePreset: StateFlow<CinemaPreset?> = _activePreset.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadActivePresetState(context: Context): ActiveCinemaPresetState {
        val sp = prefs(context)
        val preset = CinemaPreset.fromId(sp.getString(KEY_ACTIVE_PRESET_ID, null))
        _activePreset.value = preset
        return ActiveCinemaPresetState(
            preset = preset,
            flashTarget = sp.getString(KEY_ACTIVE_FLASH_TARGET, preset?.flashTarget ?: "big_lamp")
                .orEmpty()
                .ifBlank { "big_lamp" },
            bigLampFlashEnabled = sp.getBoolean(KEY_ACTIVE_BIG_LAMP_FLASH, preset?.bigLampFlashEnabled ?: true),
            littleLampFlashAutoStart = sp.getBoolean(
                KEY_ACTIVE_LITTLE_LAMP_FLASH_AUTO,
                preset?.littleLampFlashAutoStart ?: false,
            ),
        )
    }

    fun saveActivePreset(context: Context, preset: CinemaPreset?): ActiveCinemaPresetState {
        _activePreset.value = preset
        prefs(context).edit {
            if (preset == null) {
                remove(KEY_ACTIVE_PRESET_ID)
                putString(KEY_ACTIVE_FLASH_TARGET, "big_lamp")
                putBoolean(KEY_ACTIVE_BIG_LAMP_FLASH, true)
                putBoolean(KEY_ACTIVE_LITTLE_LAMP_FLASH_AUTO, false)
            } else {
                putString(KEY_ACTIVE_PRESET_ID, preset.id)
                putString(KEY_ACTIVE_FLASH_TARGET, preset.flashTarget)
                putBoolean(KEY_ACTIVE_BIG_LAMP_FLASH, preset.bigLampFlashEnabled)
                putBoolean(KEY_ACTIVE_LITTLE_LAMP_FLASH_AUTO, preset.littleLampFlashAutoStart)
            }
        }
        return loadActivePresetState(context)
    }

    fun loadCinemaConfig(context: Context): CinemaMacroConfig {
        val sp = prefs(context)
        return CinemaMacroConfig(
            savedSceneId = sp.getString(KEY_CINEMA_SCENE_ID, "").orEmpty().trim(),
            spotlightMode = CinemaSpotlightMode.fromKey(sp.getString(KEY_CINEMA_SPOTLIGHT_MODE, null)),
            launchAppName = sp.getString(KEY_CINEMA_LAUNCH_APP, "").orEmpty().trim(),
            volumeStepAdjust = sp.getInt(KEY_CINEMA_VOLUME_ADJUST, 0).coerceIn(-10, 10),
            openLeproApp = sp.getBoolean(KEY_CINEMA_OPEN_LEPRO_APP, true),
        )
    }

    fun saveCinemaConfig(context: Context, config: CinemaMacroConfig): CinemaMacroConfig {
        val clean = config.copy(
            savedSceneId = config.savedSceneId.trim(),
            launchAppName = config.launchAppName.trim(),
            volumeStepAdjust = config.safeVolumeAdjust,
        )
        prefs(context).edit {
            putString(KEY_CINEMA_SCENE_ID, clean.savedSceneId)
            putString(KEY_CINEMA_SPOTLIGHT_MODE, clean.spotlightMode.key)
            putString(KEY_CINEMA_LAUNCH_APP, clean.launchAppName)
            putInt(KEY_CINEMA_VOLUME_ADJUST, clean.volumeStepAdjust)
            putBoolean(KEY_CINEMA_OPEN_LEPRO_APP, clean.openLeproApp)
        }
        return clean
    }
}

/**
 * Reusable full-room macro runner that chains smart lighting scenes, Tuya Tap-to-Run
 * IR spotlights (with Shadow State updates), and Android TV commands in sequence.
 */
object MacroRunner {
    private const val TAG = "BrianMacroRunner"

    private val runMutex = Mutex()
    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    suspend fun runMacroByName(context: Context, macroName: String): MacroRunResult {
        CinemaPreset.fromName(macroName)?.let { preset ->
            return runCinemaPreset(context, preset)
        }
        val type = MacroType.fromName(macroName)
            ?: return MacroRunResult(
                macro = MacroType.CINEMA,
                success = false,
                summary = "Unknown macro '$macroName'. Supported macros are 'cinema', 'goodnight', 'horror', 'docs' (underwater), and 'wildlife' (jungle).",
            )
        return when (type) {
            MacroType.CINEMA -> runCinemaMode(context)
            MacroType.GOODNIGHT -> runGoodnightMode(context)
        }
    }

    /**
     * Cinema Mode:
     * 1. Activates the chosen saved Lighting scene (or dims Living Room smart bulbs to Cinema dim %).
     * 2. Sets Tuya IR Spotlights to Warm White or Off via Tap-to-Run scene (updating Shadow State).
     * 3. Wakes TV, optionally launches the chosen streaming app, and adjusts volume if configured.
     */
    suspend fun runCinemaMode(context: Context): MacroRunResult = runMutex.withLock {
        val appContext = context.applicationContext
        LightingSceneStore.ensureLoaded(appContext)
        val macroConfig = MacroPrefs.loadCinemaConfig(appContext)
        val cinemaSettings = CinemaPrefs.loadSettings(appContext)

        withContext(Dispatchers.IO) {
            val steps = mutableListOf<String>()
            var anySuccess = false

            // Step 1: Saved Lighting Scene or dimmed ambient smart bulbs
            val chosenScene = macroConfig.savedSceneId
                .takeIf { it.isNotBlank() }
                ?.let { id -> LightingSceneStore.scenes.value.firstOrNull { it.id == id } }

            if (chosenScene != null) {
                val outcome = LightingSceneStore.activateScene(appContext, chosenScene)
                if (outcome.success) anySuccess = true
                steps.add(if (outcome.success) "Scene '${chosenScene.name}'" else "Scene failed")
            } else {
                val dimResult = dimLivingRoomSmartBulbs(appContext, cinemaSettings.dimPercent)
                if (dimResult.first) anySuccess = true
                if (dimResult.second.isNotBlank()) steps.add(dimResult.second)
            }

            // Step 2: IR Spotlights via Tap-to-Run scene (updates local shadow state)
            val spotResult = LightingSceneStore.triggerSpotlightPreset(
                context = appContext,
                preset = macroConfig.spotlightMode.preset,
            )
            spotResult.onSuccess {
                anySuccess = true
                steps.add("Spotlights ${macroConfig.spotlightMode.label}")
            }.onFailure { err ->
                Log.d(TAG, "Cinema spotlight Tap-to-Run skipped/failed: ${err.message}")
            }

            // Step 3: TV wake + optional streaming app launch + optional volume adjustment
            val tvStep = runCinemaTvSequence(appContext, macroConfig)
            if (tvStep.first) anySuccess = true
            if (tvStep.second.isNotBlank()) steps.add(tvStep.second)

            // Step 4: Optional auto-start Cinema Bang local impact-flash mode
            val bangConfig = CinemaBangPrefs.loadConfig(appContext)
            if (bangConfig.autoStartWithCinemaMode && bangConfig.hasLanTarget) {
                val started = CinemaBangService.start(appContext)
                if (started) {
                    anySuccess = true
                    steps.add("Cinema Bang live")
                } else {
                    steps.add("Cinema Bang needs mic permission")
                }
            }

            // Step 5: Auto-launch Lepro app at the end of Cinema Mode (if enabled)
            if (macroConfig.openLeproApp) {
                val leproLaunch = launchLeproApp(context)
                if (leproLaunch.launched) {
                    anySuccess = true
                }
                steps.add(leproLaunch.statusMessage)
            }

            val summary = if (steps.isEmpty()) {
                "Cinema Mode triggered."
            } else {
                "Cinema Mode — ${steps.joinToString(" • ")}"
            }
            Log.d(TAG, "runCinemaMode completed: success=$anySuccess, summary='$summary'")
            MacroRunResult(
                macro = MacroType.CINEMA,
                success = anySuccess,
                summary = summary,
            )
        }
    }

    /**
     * Goodnight Mode:
     * 1. Turns ALL smart bulbs (Tuya + Lepro+) off.
     * 2. Triggers the Tuya IR Spotlight Off Tap-to-Run scene (updating Shadow State).
     * 3. Sends power off to the Living Room TV.
     */
    suspend fun runGoodnightMode(context: Context): MacroRunResult = runMutex.withLock {
        val appContext = context.applicationContext
        LightingSceneStore.ensureLoaded(appContext)

        withContext(Dispatchers.IO) {
            val steps = mutableListOf<String>()
            var anySuccess = false

            // Step 0: Clear active genre preset & stop Cinema Bang local impact-flash listener if running
            MacroPrefs.saveActivePreset(appContext, null)
            if (CinemaBangService.state.value.isRunning) {
                CinemaBangService.stop(appContext)
                steps.add("Cinema Bang off")
            }

            // Step 1 & 2: All smart bulbs off + IR Spotlights Off Tap-to-Run scene
            val lightsOff = executeAllLightsOffUnlocked(appContext)
            if (lightsOff.first) anySuccess = true
            steps.add(lightsOff.second)

            // Step 3: Power off Living Room TV
            val roomName = loadSelectedTvRoom(appContext).displayName
            val tvResult = TvRemoteManager.sendPowerOnTv(appContext, allowTuyaFallback = true)
            tvResult.onSuccess {
                anySuccess = true
                steps.add("$roomName off")
            }.onFailure { err ->
                steps.add("TV: ${shortErr(err)}")
            }

            val summary = "Goodnight — ${steps.joinToString(" • ")}"
            Log.d(TAG, "runGoodnightMode completed: success=$anySuccess, summary='$summary'")
            MacroRunResult(
                macro = MacroType.GOODNIGHT,
                success = anySuccess,
                summary = summary,
            )
        }
    }

    /**
     * Runs a Cinema Mode genre preset (Horror -> Red, Docs -> Blue, Wildlife -> Green):
     * 1. Records the active preset with Big Lamp designated as flash target (`big_lamp`) and
     *    Little Lamp static (`littleLampFlashAutoStart = false`), stopping Cinema Bang on Little Lamp if active.
     * 2. Applies the preset's colour across all four targets: Big (`big lamp`), Little (`little lamp`),
     *    Spots (`spotlights`), and Brothers (`brothers`), gracefully skipping any unmapped or offline target.
     * 3. Auto-launches the installed "Lepro" app if "Open Lepro app on Cinema Mode" is enabled.
     */
    suspend fun runCinemaPreset(
        context: Context,
        preset: CinemaPreset,
    ): MacroRunResult = runMutex.withLock {
        val appContext = context.applicationContext
        LightingSceneStore.ensureLoaded(appContext)
        val macroConfig = MacroPrefs.loadCinemaConfig(appContext)
        MacroPrefs.saveActivePreset(appContext, preset)

        // Keep Little Lamp on its static preset colour unless explicitly overridden
        if (!preset.littleLampFlashAutoStart && CinemaBangService.state.value.isRunning) {
            CinemaBangService.stop(appContext)
        }

        withContext(Dispatchers.IO) {
            val steps = mutableListOf<String>()
            var anySuccess = false

            val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
            val leproCreds = LeproPrefs.loadCredentials(appContext)
            val (hue, sat, _) = preset.hsv
            val brightnessPercent = preset.brightnessPercent

            val (tuyaBulbs, leproBulbs, tuyaScenes) = supervisorScope {
                val tuyaDevicesDef: Deferred<List<TuyaDevice>>? = if (tuyaCreds.isConfigured) {
                    async {
                        runCatching {
                            tuyaClient.getUserDevices(
                                credentials = tuyaCreds,
                                refreshStatuses = false,
                                fetchFunctions = true,
                            ).filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice }
                        }.onFailure {
                            Log.w(TAG, "CinemaPreset(${preset.id}) Tuya discovery failed: ${it.message}")
                        }.getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                val leproDevicesDef: Deferred<List<LeproDevice>>? = if (leproCreds.isConfigured) {
                    async {
                        runCatching {
                            leproClient.getDevices(
                                context = appContext,
                                credentials = leproCreds,
                                queryLiveStates = false,
                            )
                        }.onFailure {
                            Log.w(TAG, "CinemaPreset(${preset.id}) Lepro discovery failed: ${it.message}")
                        }.getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                val tuyaScenesDef: Deferred<List<TuyaScene>>? = if (tuyaCreds.isConfigured) {
                    async {
                        runCatching { tuyaClient.getUserScenes(tuyaCreds) }
                            .getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                Triple(
                    tuyaDevicesDef?.await().orEmpty(),
                    leproDevicesDef?.await().orEmpty(),
                    tuyaScenesDef?.await().orEmpty(),
                )
            }

            val targetTuya = tuyaBulbs.filter { matchesCinemaPresetTarget(it.name) != null }
            val targetLepro = leproBulbs.filter { matchesCinemaPresetTarget(it.name) != null }
            val brothersCoveredBySmartBulb = (targetTuya.map { it.name } + targetLepro.map { it.name })
                .any { matchesCinemaPresetTarget(it) == CinemaPresetLightTarget.BROTHERS }

            val dispatchOutcomes = supervisorScope {
                val tuyaJobs = targetTuya.map { dev ->
                    async {
                        if (!dev.online) {
                            "${dev.name} (offline)" to false
                        } else {
                            val ok = runCatching {
                                tuyaClient.setDeviceColor(
                                    credentials = tuyaCreds,
                                    device = dev,
                                    hue = hue,
                                    saturation = sat,
                                    brightnessPercent = brightnessPercent,
                                    colorName = preset.colorName,
                                    turnOn = true,
                                )
                            }.onFailure {
                                Log.w(TAG, "CinemaPreset(${preset.id}) Tuya '${dev.name}' failed: ${it.message}")
                            }.isSuccess
                            dev.name to ok
                        }
                    }
                }

                val leproJobs = targetLepro.map { dev ->
                    async {
                        if (!dev.online) {
                            "${dev.name} (offline)" to false
                        } else {
                            val ok = runCatching {
                                leproClient.setDevicesColor(
                                    context = appContext,
                                    credentials = leproCreds,
                                    deviceIds = listOf(dev.id),
                                    hue = hue,
                                    saturation = sat,
                                    brightnessPercent = brightnessPercent,
                                    turnOn = true,
                                )
                            }.onFailure {
                                Log.w(TAG, "CinemaPreset(${preset.id}) Lepro '${dev.name}' failed: ${it.message}")
                            }.isSuccess
                            dev.name to ok
                        }
                    }
                }

                val spotsJob = async {
                    val res = LightingSceneStore.triggerSpotlightPreset(
                        context = appContext,
                        preset = preset.spotlightPreset,
                        preloadedScenes = tuyaScenes.takeIf { it.isNotEmpty() },
                    )
                    "Spots" to res.isSuccess
                }

                val brothersSceneJob: Deferred<Pair<String, Boolean>?>? =
                    if (!brothersCoveredBySmartBulb && tuyaCreds.isConfigured && tuyaScenes.isNotEmpty()) {
                    async {
                        val brothersScene = findBrothersTuyaScene(preset, tuyaScenes)
                        if (brothersScene != null) {
                            val ok = runCatching {
                                tuyaClient.triggerScene(tuyaCreds, brothersScene.homeId, brothersScene.id)
                            }.onFailure {
                                Log.w(TAG, "CinemaPreset(${preset.id}) Brothers scene failed: ${it.message}")
                            }.isSuccess
                            "Brothers" to ok
                        } else {
                            null
                        }
                    }
                } else {
                    null
                }

                buildList {
                    addAll(tuyaJobs.awaitAll())
                    addAll(leproJobs.awaitAll())
                    add(spotsJob.await())
                    brothersSceneJob?.await()?.let { add(it) }
                }
            }

            val succeededNames = dispatchOutcomes.filter { it.second }.map { it.first }
            val skippedCount = dispatchOutcomes.count { !it.second }
            if (succeededNames.isNotEmpty()) {
                anySuccess = true
                steps.add("${preset.colorName}: ${succeededNames.joinToString()}")
            } else {
                steps.add("${preset.colorName} (no mapped online targets)")
            }
            if (skippedCount > 0 && succeededNames.isNotEmpty()) {
                steps.add("$skippedCount skipped")
            }
            if (preset.bigLampFlashEnabled) {
                steps.add("Flash: Big Lamp")
            }

            // Auto-launch Lepro app after applying preset colours (if toggle is enabled)
            if (macroConfig.openLeproApp) {
                val leproLaunch = launchLeproApp(context)
                if (leproLaunch.launched) {
                    anySuccess = true
                }
                steps.add(leproLaunch.statusMessage)
            }

            val summary = "${preset.label} (${preset.colorName}) — ${steps.joinToString(" • ")}"
            Log.d(TAG, "runCinemaPreset(${preset.id}) completed: success=$anySuccess, summary='$summary'")
            MacroRunResult(
                macro = MacroType.CINEMA,
                success = anySuccess,
                summary = summary,
            )
        }
    }

    /**
     * Matches smart bulb device names belonging to the 3 non-IR Cinema preset targets:
     * Big (`big lamp`), Little (`little lamp`), and Brothers (`brothers`).
     * (Spots is targeted separately via Tuya Tap-to-Run scenes in `LightingSceneStore`.)
     */
    internal fun matchesCinemaPresetTarget(deviceName: String): CinemaPresetLightTarget? {
        val norm = deviceName
            .trim()
            .lowercase(Locale.UK)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (norm.isEmpty()) return null
        return when {
            norm.contains("brother") -> CinemaPresetLightTarget.BROTHERS
            norm == "big" || norm.contains("big lamp") || norm.startsWith("big ") -> CinemaPresetLightTarget.BIG
            norm == "little" || norm.contains("little lamp") || norm.startsWith("little ") -> CinemaPresetLightTarget.LITTLE
            else -> null
        }
    }

    /**
     * Finds a Tuya Tap-to-Run scene matching `"brothers"` + the preset's colour (`red`/`blue`/`green`),
     * used as a fallback if Brothers is controlled via IR Tap-to-Run rather than a smart bulb.
     */
    internal fun findBrothersTuyaScene(preset: CinemaPreset, scenes: List<TuyaScene>): TuyaScene? {
        if (scenes.isEmpty()) return null
        val colorWord = preset.colorName.lowercase(Locale.UK)
        return scenes.firstOrNull { scene ->
            val norm = scene.name.trim().lowercase(Locale.UK)
            norm.contains("brother") && norm.contains(colorWord)
        }
    }

    internal val FALLBACK_LEPRO_PACKAGES = listOf(
        "com.lepro.smart",
        "com.lepro.light",
        "com.lepro.lampux",
        "com.lepro.home",
        "com.lepro.app",
        "com.lepro.ai",
        "com.lepro.iot",
        "com.lepro.leproplus",
        "com.innovation.lepro",
        "com.lepro.smartlife",
    )

    /**
     * Picks the best Lepro package from `(packageName, appLabel)` launcher entries:
     * 1. Exact case-insensitive label `"Lepro"`
     * 2. Label `"Lepro+"` or starting with `"Lepro "` / containing `"lepro"`
     * 3. Known Lepro package name match
     */
    internal fun selectLeproPackage(installedLaunchables: List<Pair<String, String>>): String? {
        if (installedLaunchables.isEmpty()) return null
        fun norm(s: String) = s.trim().lowercase(Locale.UK)

        installedLaunchables.firstOrNull { (_, label) -> norm(label) == "lepro" }
            ?.let { return it.first }
        installedLaunchables.firstOrNull { (_, label) -> norm(label) == "lepro+" }
            ?.let { return it.first }
        installedLaunchables.firstOrNull { (_, label) ->
            val n = norm(label)
            n.startsWith("lepro ") || n.contains("lepro")
        }?.let { return it.first }
        installedLaunchables.firstOrNull { (pkg, _) ->
            val p = norm(pkg)
            p in FALLBACK_LEPRO_PACKAGES || p.contains("lepro")
        }?.let { return it.first }
        return null
    }

    internal fun buildLeproPackageCandidates(
        configuredPackage: String,
        resolvedPackage: String?,
    ): List<String> = buildList {
        val cleanConfigured = configuredPackage.trim()
        if (cleanConfigured.isNotEmpty()) add(cleanConfigured)
        val cleanResolved = resolvedPackage?.trim().orEmpty()
        if (cleanResolved.isNotEmpty()) add(cleanResolved)
        addAll(FALLBACK_LEPRO_PACKAGES)
    }.distinct()

    /**
     * Resolves and launches the installed "Lepro" app via [PackageManager.getLaunchIntentForPackage]
     * with [Intent.FLAG_ACTIVITY_NEW_TASK] and [Intent.FLAG_ACTIVITY_CLEAR_TOP].
     * Prefers the configured/BuildConfig `LEPRO_PACKAGE_NAME` when set, then auto-detected Lepro launcher,
     * then known fallback packages. Never throws; returns a clear human-readable status message.
     */
    suspend fun launchLeproApp(context: Context): LeproLaunchResult {
        val pm = context.packageManager
        val configuredPkg = LeproPrefs.loadLaunchPackageName(context)
        val resolvedPkg: String? = runCatching {
            val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherQuery, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherQuery, 0)
            }
            val launchables = activities.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName?.trim().orEmpty()
                if (pkg.isBlank() || pkg == context.packageName) return@mapNotNull null
                val label = runCatching { info.loadLabel(pm)?.toString().orEmpty() }.getOrDefault("")
                pkg to label
            }
            selectLeproPackage(launchables)
        }.getOrNull()

        val launchIntent: Pair<String, Intent>? = buildLeproPackageCandidates(configuredPkg, resolvedPkg)
            .firstNotNullOfOrNull { pkg ->
                runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()?.let { intent ->
                    pkg to intent
                }
            }

        if (launchIntent == null) {
            return LeproLaunchResult(
                launched = false,
                statusMessage = "Lepro app not found on this phone",
            )
        }

        val (pkgName, intent) = launchIntent
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        return withContext(Dispatchers.Main.immediate) {
            try {
                context.startActivity(intent)
                Log.d(TAG, "Launched Lepro app ($pkgName) at end of Cinema Mode")
                LeproLaunchResult(
                    launched = true,
                    statusMessage = "Opened Lepro",
                    resolvedPackage = pkgName,
                )
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "Lepro launch activity not found ($pkgName): ${e.message}")
                LeproLaunchResult(
                    launched = false,
                    statusMessage = "Lepro app could not be opened (not found)",
                    resolvedPackage = pkgName,
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "Android blocked launching Lepro ($pkgName): ${e.message}")
                LeproLaunchResult(
                    launched = false,
                    statusMessage = "Lepro launch blocked by Android background restriction",
                    resolvedPackage = pkgName,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to launch Lepro ($pkgName): ${e.message}")
                LeproLaunchResult(
                    launched = false,
                    statusMessage = "Couldn't open Lepro (${e.message?.take(48) ?: "launch blocked"})",
                    resolvedPackage = pkgName,
                )
            }
        }
    }

    /**
     * Turns off all smart bulbs (Tuya non-IR + Lepro+) and triggers the Tuya IR Spotlight Off
     * Tap-to-Run scene (updating Shadow State). Shared by Quick Settings Tile and Goodnight Mode.
     */
    suspend fun runAllLightsOff(context: Context): Pair<Boolean, String> = runMutex.withLock {
        val appContext = context.applicationContext
        LightingSceneStore.ensureLoaded(appContext)
        withContext(Dispatchers.IO) {
            executeAllLightsOffUnlocked(appContext)
        }
    }

    private suspend fun executeAllLightsOffUnlocked(appContext: Context): Pair<Boolean, String> = supervisorScope {
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        val tuyaDeferred: Deferred<Pair<Int, Int>>? = if (tuyaCreds.isConfigured) {
            async {
                try {
                    val smartBulbs = tuyaClient.getUserDevices(
                        credentials = tuyaCreds,
                        refreshStatuses = false,
                        fetchFunctions = true,
                    ).filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice && it.canTogglePower }

                    val results = smartBulbs.map { bulb ->
                        async {
                            runCatching { tuyaClient.toggleDevicePower(tuyaCreds, bulb, turnOn = false) }.isSuccess
                        }
                    }.awaitAll()
                    results.count { it } to smartBulbs.size
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "AllLightsOff Tuya failed: ${e.message}")
                    0 to 0
                }
            }
        } else {
            null
        }

        val leproDeferred: Deferred<Pair<Int, Int>>? = if (leproCreds.isConfigured) {
            async {
                try {
                    val devices = leproClient.getDevices(
                        context = appContext,
                        credentials = leproCreds,
                        queryLiveStates = false,
                    )
                    if (devices.isNotEmpty()) {
                        leproClient.setDevicesPower(
                            context = appContext,
                            credentials = leproCreds,
                            deviceIds = devices.map { it.id },
                            isOn = false,
                        )
                    }
                    devices.size to devices.size
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "AllLightsOff Lepro failed: ${e.message}")
                    0 to 0
                }
            }
        } else {
            null
        }

        val spotDeferred = async {
            LightingSceneStore.triggerSpotlightPreset(
                context = appContext,
                preset = SpotlightPreset.OFF,
            )
        }

        val (tuyaOk, tuyaTotal) = tuyaDeferred?.await() ?: (0 to 0)
        val (leproOk, leproTotal) = leproDeferred?.await() ?: (0 to 0)
        val spotResult = spotDeferred.await()

        val bulbsOk = tuyaOk + leproOk
        val bulbsTotal = tuyaTotal + leproTotal
        val spotOk = spotResult.isSuccess
        val anySuccess = bulbsOk > 0 || spotOk

        val parts = mutableListOf<String>()
        if (bulbsTotal > 0) {
            parts.add("$bulbsOk/$bulbsTotal bulbs off")
        }
        if (spotOk) {
            parts.add("Spotlights off")
        }
        val msg = if (parts.isEmpty()) {
            "No configured lights responded."
        } else {
            parts.joinToString(" • ")
        }
        anySuccess to msg
    }

    private suspend fun dimLivingRoomSmartBulbs(
        appContext: Context,
        dimPercent: Int,
    ): Pair<Boolean, String> = supervisorScope {
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        val tuyaDeferred: Deferred<Int>? = if (tuyaCreds.isConfigured) {
            async {
                try {
                    val assignments = TuyaPrefs.loadRoomAssignments(appContext)
                    val devices = tuyaClient.getUserDevices(
                        credentials = tuyaCreds,
                        refreshStatuses = false,
                        fetchFunctions = true,
                    ).filter { dev ->
                        dev.isControllableLight && !dev.usesInfraredApi && !dev.isIrLightDevice &&
                            TuyaPrefs.resolveRoom(assignments, TuyaPrefs.bulbAssignmentKey(dev.id), dev.name) == LightingRoom.LIVING_ROOM
                    }
                    devices.map { dev ->
                        async {
                            runCatching {
                                val bCode = dev.brightnessCode
                                if (bCode != null) {
                                    tuyaClient.setDeviceBrightness(
                                        credentials = tuyaCreds,
                                        deviceId = dev.id,
                                        brightnessCode = bCode,
                                        brightnessValue = dev.percentToRawBrightness(dimPercent),
                                        turnOnSwitchCode = dev.switchCode,
                                    )
                                } else {
                                    tuyaClient.toggleDevicePower(tuyaCreds, dev, turnOn = true)
                                }
                            }.isSuccess
                        }
                    }.awaitAll().count { it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
            }
        } else {
            null
        }

        val leproDeferred: Deferred<Int>? = if (leproCreds.isConfigured) {
            async {
                try {
                    val assignments = LeproPrefs.loadRoomAssignments(appContext)
                    val ids = leproClient.getDevices(
                        context = appContext,
                        credentials = leproCreds,
                        queryLiveStates = false,
                    ).filter { dev ->
                        LeproPrefs.resolveRoom(assignments, LeproPrefs.bulbAssignmentKey(dev.id), dev.name) == LightingRoom.LIVING_ROOM
                    }.map { it.id }
                    if (ids.isNotEmpty()) {
                        leproClient.setDevicesBrightness(
                            context = appContext,
                            credentials = leproCreds,
                            deviceIds = ids,
                            brightnessPercent = dimPercent,
                            turnOn = true,
                        )
                    }
                    ids.size
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
            }
        } else {
            null
        }

        val okCount = (tuyaDeferred?.await() ?: 0) + (leproDeferred?.await() ?: 0)
        if (okCount > 0) {
            true to "Dimmed $okCount bulb(s) to $dimPercent%"
        } else {
            false to "Lights unchanged"
        }
    }

    private suspend fun runCinemaTvSequence(
        appContext: Context,
        config: CinemaMacroConfig,
    ): Pair<Boolean, String> {
        val parts = mutableListOf<String>()
        var tvOk = false

        val requestedApp = config.launchAppName.takeIf { it.isNotBlank() }
        val tvApp = requestedApp?.let { GeminiLiveTools.findMatchingTvApp(it) }
            ?.takeIf { !it.phoneOnly && !it.deepLink.isNullOrBlank() }

        if (tvApp != null && !tvApp.deepLink.isNullOrBlank()) {
            val launchRes = TvRemoteManager.launchOnTv(
                context = appContext,
                uri = tvApp.deepLink,
                appLabel = tvApp.label,
                ensureAwake = true,
            )
            launchRes.onSuccess {
                tvOk = true
                parts.add("Launched ${tvApp.label}")
            }.onFailure { err ->
                parts.add("TV: ${shortErr(err)}")
            }
        } else {
            val wakeRes = TvRemoteManager.sendKeyOnTv(appContext, AndroidTvKey.Wakeup, "Wakeup")
            wakeRes.onSuccess {
                tvOk = true
                parts.add("TV awake")
            }.onFailure { err ->
                parts.add("TV: ${shortErr(err)}")
            }
        }

        val volDelta = config.safeVolumeAdjust
        if (tvOk && volDelta != 0) {
            delay(250L)
            val key = if (volDelta > 0) AndroidTvKey.VolumeUp else AndroidTvKey.VolumeDown
            val count = abs(volDelta)
            val volRes = TvRemoteManager.sendKeysOnTv(
                context = appContext,
                keys = List(count) { key },
                label = if (volDelta > 0) "Vol +$count" else "Vol -$count",
                gapMs = 80L,
            )
            volRes.onSuccess {
                parts.add(if (volDelta > 0) "Vol +$count" else "Vol -$count")
            }
        }

        return tvOk to parts.joinToString(", ")
    }

    private fun shortErr(err: Throwable?): String {
        val raw = err?.message?.trim().orEmpty()
        if (raw.isEmpty()) return "Unavailable"
        return if (raw.length > 42) raw.take(42) + "…" else raw
    }
}
