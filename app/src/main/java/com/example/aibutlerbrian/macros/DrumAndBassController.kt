package com.example.aibutlerbrian.macros

import android.Manifest
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.cinema.CinemaBangPrefs
import com.example.aibutlerbrian.cinema.CinemaBangService
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.ui.BoardroomDemoStore
import com.example.aibutlerbrian.ui.TvRemoteManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

data class RaveColorFrame(
    val label: String,
    val hue: Int,
    val colorHex: Long,
    val spotlightPreset: SpotlightPreset,
)

data class DrumAndBassState(
    val isActive: Boolean = false,
    val isBusy: Boolean = false,
    val currentColorLabel: String = "Ultraviolet",
    val currentColorHex: Long = 0xFFA855F7L,
    val cycleStep: Int = 0,
    val startedCinemaBang: Boolean = false,
    val statusSummary: String = "175 BPM YouTube + Music/Rave Lights",
)

/**
 * Coordinates the "Drum & Bass" party mode:
 * - Launches YouTube search for `"drum and bass mix 175 bpm"` (or TCL TV YouTube if active,
 *   with browser fallback to `https://www.youtube.com/results?search_query=drum+and+bass+mix`).
 * - Switches Big Lamp (and any bulb supporting `music` in `work_mode`) into Tuya Music Mode.
 * - Falls back to Tuya fast multi-colour `scene` mode, local LAN Cinema Bang bass flashing,
 *   and a cleanly cancellable rave colour-cycle loop across Spots, Brothers, and RGB bulbs.
 * - Provides [stopParty] to cancel the loop, stop Cinema Bang (if started by party mode),
 *   and return lights to calm Warm White Lounge state.
 */
object DrumAndBassController {
    private const val TAG = "BrianDrumAndBass"

    const val YOUTUBE_PACKAGE = "com.google.android.youtube"
    const val DNB_SEARCH_QUERY = "drum and bass mix 175 bpm"
    const val DNB_FALLBACK_URL = "https://www.youtube.com/results?search_query=drum+and+bass+mix"

    internal val RAVE_FRAMES = listOf(
        RaveColorFrame("Ultraviolet", hue = 285, colorHex = 0xFFA855F7L, spotlightPreset = SpotlightPreset.BLUE),
        RaveColorFrame("Acid Green", hue = 120, colorHex = 0xFF22C55EL, spotlightPreset = SpotlightPreset.GREEN),
        RaveColorFrame("Electric Cyan", hue = 188, colorHex = 0xFF06B6D4L, spotlightPreset = SpotlightPreset.BLUE),
        RaveColorFrame("Crimson", hue = 0, colorHex = 0xFFE24C4BL, spotlightPreset = SpotlightPreset.RED),
        RaveColorFrame("Neon Pink", hue = 328, colorHex = 0xFFEC4899L, spotlightPreset = SpotlightPreset.RED),
    )

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    private val _state = MutableStateFlow(DrumAndBassState())
    val state: StateFlow<DrumAndBassState> = _state.asStateFlow()

    @Volatile
    private var raveLoopJob: Job? = null

    internal fun buildYouTubeSearchIntent(): Intent = Intent(Intent.ACTION_SEARCH).apply {
        setPackage(YOUTUBE_PACKAGE)
        putExtra(SearchManager.QUERY, DNB_SEARCH_QUERY)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    internal fun buildYouTubeFallbackBrowserIntent(): Intent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(DNB_FALLBACK_URL),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Launches YouTube with Drum & Bass mix search:
     * - If [preferTv] is true and the TCL/Android TV is paired, launches YouTube search URL on TV first.
     * - Otherwise opens the YouTube Android app via [Intent.ACTION_SEARCH] (`com.google.android.youtube`),
     *   falling back to the web search URL if YouTube is unavailable.
     */
    suspend fun launchDrumAndBassYouTube(
        context: Context,
        preferTv: Boolean = false,
    ): String {
        if (preferTv) {
            val remote = TvRemoteManager.activeRemoteOrDefault(context)
            if (remote?.isPaired == true) {
                val tvOutcome = TvRemoteManager.launchOnTv(
                    context = context,
                    uri = DNB_FALLBACK_URL,
                    appLabel = "YouTube (Drum & Bass)",
                    ensureAwake = true,
                )
                if (tvOutcome.isSuccess) {
                    return "YouTube Drum & Bass on TV"
                }
            }
        }

        return withContext(Dispatchers.Main.immediate) {
            try {
                context.startActivity(buildYouTubeSearchIntent())
                "Opened YouTube (175 BPM DnB)"
            } catch (_: ActivityNotFoundException) {
                try {
                    context.startActivity(buildYouTubeFallbackBrowserIntent())
                    "Opened YouTube web search"
                } catch (e: Exception) {
                    Log.w(TAG, "YouTube web fallback failed: ${e.message}")
                    "Could not open YouTube"
                }
            } catch (e: Exception) {
                Log.w(TAG, "YouTube search launch failed: ${e.message}")
                runCatching {
                    context.startActivity(buildYouTubeFallbackBrowserIntent())
                    "Opened YouTube web search"
                }.getOrDefault("Could not open YouTube")
            }
        }
    }

    suspend fun startParty(
        context: Context,
        preferTv: Boolean = false,
        isDemoMode: Boolean = false,
    ): String {
        val appContext = context.applicationContext
        raveLoopJob?.cancel()
        raveLoopJob = null

        if (isDemoMode) {
            val initialFrame = RAVE_FRAMES.first()
            BoardroomDemoStore.applyRaveStep(
                hue = initialFrame.hue,
                colorLabel = initialFrame.label,
                accentHex = initialFrame.colorHex,
                spotPreset = initialFrame.spotlightPreset,
            )
            val summary = "Demo Party Live — YouTube 175 BPM • Big Lamp Music Mode • Rave cycle active"
            _state.value = DrumAndBassState(
                isActive = true,
                isBusy = false,
                currentColorLabel = initialFrame.label,
                currentColorHex = initialFrame.colorHex,
                cycleStep = 1,
                startedCinemaBang = true,
                statusSummary = summary,
            )
            raveLoopJob = controllerScope.launch {
                var idx = 1
                while (isActive) {
                    delay(900L)
                    val frame = RAVE_FRAMES[idx % RAVE_FRAMES.size]
                    BoardroomDemoStore.applyRaveStep(
                        hue = frame.hue,
                        colorLabel = frame.label,
                        accentHex = frame.colorHex,
                        spotPreset = frame.spotlightPreset,
                    )
                    _state.update { st ->
                        st.copy(
                            currentColorLabel = frame.label,
                            currentColorHex = frame.colorHex,
                            cycleStep = idx,
                        )
                    }
                    idx++
                }
            }
            return summary
        }

        _state.update { it.copy(isBusy = true, statusSummary = "Starting Drum & Bass mode…") }

        val steps = mutableListOf<String>()

        // 1. Launch YouTube Drum & Bass mix
        val ytStatus = launchDrumAndBassYouTube(context, preferTv = preferTv)
        steps.add(ytStatus)

        // 2. Discover bulbs & scenes, put Big Lamp / music-capable bulbs into Music Mode with Scene/Cycle fallbacks
        LightingSceneStore.ensureLoaded(appContext)
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        val (tuyaBulbs, leproBulbs, tuyaScenes) = withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaDef: Deferred<List<TuyaDevice>>? = if (tuyaCreds.isConfigured) {
                    async {
                        runCatching {
                            tuyaClient.getUserDevices(
                                credentials = tuyaCreds,
                                refreshStatuses = false,
                                fetchFunctions = true,
                            ).filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice && it.online }
                        }.getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                val leproDef: Deferred<List<LeproDevice>>? = if (leproCreds.isConfigured) {
                    async {
                        runCatching {
                            leproClient.getDevices(appContext, leproCreds, queryLiveStates = false)
                                .filter { it.online }
                        }.getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                val scenesDef: Deferred<List<TuyaScene>>? = if (tuyaCreds.isConfigured) {
                    async {
                        runCatching { tuyaClient.getUserScenes(tuyaCreds) }.getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                Triple(
                    tuyaDef?.await().orEmpty(),
                    leproDef?.await().orEmpty(),
                    scenesDef?.await().orEmpty(),
                )
            }
        }

        val musicSucceeded = mutableListOf<String>()
        val sceneSucceeded = mutableListOf<String>()
        val cycleTuyaBulbs = mutableListOf<TuyaDevice>()

        withContext(Dispatchers.IO) {
            supervisorScope {
                tuyaBulbs.map { device ->
                    async {
                        val isBigLamp = MacroRunner.matchesCinemaPresetTarget(device.name) == CinemaPresetLightTarget.BIG
                        val isPartyTarget = isBigLamp ||
                            device.supportsMusicMode ||
                            MacroRunner.matchesCinemaPresetTarget(device.name) != null
                        if (!isPartyTarget) return@async null

                        if (isBigLamp || device.supportsMusicMode) {
                            val musicOk = runCatching {
                                tuyaClient.setDeviceMusicMode(tuyaCreds, device)
                            }.isSuccess
                            if (musicOk) {
                                return@async Triple("music", device.name, device)
                            }
                        }

                        // Fallback 1: fast multi-colour Tuya scene mode
                        if (device.supportsSceneMode) {
                            val sceneOk = runCatching {
                                tuyaClient.setDeviceRaveSceneMode(tuyaCreds, device)
                            }.isSuccess
                            if (sceneOk) {
                                return@async Triple("scene", device.name, device)
                            }
                        }

                        // Fallback 2: include in local rave colour-cycle loop
                        if (device.colourCode != null) {
                            return@async Triple("cycle", device.name, device)
                        }
                        null
                    }
                }.awaitAll().filterNotNull().forEach { (mode, name, device) ->
                    when (mode) {
                        "music" -> musicSucceeded.add(name)
                        "scene" -> sceneSucceeded.add(name)
                        "cycle" -> cycleTuyaBulbs.add(device)
                    }
                }
            }
        }

        val cycleLeproBulbs = leproBulbs.filter {
            MacroRunner.matchesCinemaPresetTarget(it.name) != null || it.name.contains("lamp", ignoreCase = true)
        }.ifEmpty { leproBulbs }

        if (musicSucceeded.isNotEmpty()) {
            steps.add("Music Mode: ${musicSucceeded.joinToString()}")
        }
        if (sceneSucceeded.isNotEmpty()) {
            steps.add("Rave Scene: ${sceneSucceeded.joinToString()}")
        }

        // 3. Arm local LAN Cinema Bang bass-impact flashing if configured and mic granted
        var startedBangHere = false
        val bangConfig = CinemaBangPrefs.loadConfig(appContext)
        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (bangConfig.hasLanTarget && hasMic && !CinemaBangService.state.value.isRunning) {
            if (CinemaBangService.start(appContext)) {
                startedBangHere = true
                steps.add("Cinema Bang live")
            }
        }

        // 4. Start rapid rave colour-cycle loop on Spots, Brothers scenes, Lepro & fallback Tuya bulbs
        val shouldRunCycle = cycleTuyaBulbs.isNotEmpty() ||
            cycleLeproBulbs.isNotEmpty() ||
            tuyaCreds.isConfigured

        if (shouldRunCycle) {
            steps.add("Rave cycle active")
            raveLoopJob = controllerScope.launch {
                var stepIdx = 0
                while (isActive) {
                    val frame = RAVE_FRAMES[stepIdx % RAVE_FRAMES.size]
                    _state.update { st ->
                        st.copy(
                            currentColorLabel = frame.label,
                            currentColorHex = frame.colorHex,
                            cycleStep = stepIdx,
                        )
                    }

                    supervisorScope {
                        // Cycle Spots via mapped Tuya Tap-to-Run scenes
                        if (tuyaCreds.isConfigured) {
                            launch {
                                LightingSceneStore.triggerSpotlightPreset(
                                    context = appContext,
                                    preset = frame.spotlightPreset,
                                    preloadedScenes = tuyaScenes.takeIf { it.isNotEmpty() },
                                )
                            }
                        }

                        // Cycle fallback Tuya RGB bulbs (e.g. Brothers / Little Lamp)
                        cycleTuyaBulbs.forEach { dev ->
                            launch {
                                runCatching {
                                    tuyaClient.setDeviceColor(
                                        credentials = tuyaCreds,
                                        device = dev,
                                        hue = frame.hue,
                                        saturation = 1000,
                                        brightnessPercent = 100,
                                        colorName = frame.label,
                                        turnOn = true,
                                    )
                                }
                            }
                        }

                        // Cycle Lepro+ RGB bulbs (e.g. Big Lamp / Brothers)
                        if (cycleLeproBulbs.isNotEmpty() && leproCreds.isConfigured) {
                            launch {
                                runCatching {
                                    leproClient.setDevicesColor(
                                        context = appContext,
                                        credentials = leproCreds,
                                        deviceIds = cycleLeproBulbs.map { it.id },
                                        hue = frame.hue,
                                        saturation = 1000,
                                        brightnessPercent = 100,
                                        turnOn = true,
                                    )
                                }
                            }
                        }

                        // Trigger Brothers IR Tuya scene if Brothers isn't a smart bulb
                        val brothersPreset = when (frame.spotlightPreset) {
                            SpotlightPreset.RED -> CinemaPreset.HORROR
                            SpotlightPreset.GREEN -> CinemaPreset.WILDLIFE
                            else -> CinemaPreset.DOCS
                        }
                        val brothersScene = MacroRunner.findBrothersTuyaScene(brothersPreset, tuyaScenes)
                        if (brothersScene != null && tuyaCreds.isConfigured) {
                            launch {
                                runCatching {
                                    tuyaClient.triggerScene(tuyaCreds, brothersScene.homeId, brothersScene.id)
                                }
                            }
                        }
                    }

                    stepIdx++
                    delay(2_400L)
                }
            }
        }

        val summary = "Drum & Bass — ${steps.joinToString(" • ")}"
        _state.value = DrumAndBassState(
            isActive = true,
            isBusy = false,
            currentColorLabel = RAVE_FRAMES.first().label,
            currentColorHex = RAVE_FRAMES.first().colorHex,
            cycleStep = 0,
            startedCinemaBang = startedBangHere,
            statusSummary = summary,
        )
        return summary
    }

    /**
     * Stops the Drum & Bass rave colour cycle cleanly, disarms Cinema Bang if started by party mode,
     * and returns smart bulbs + IR Spotlights to normal Warm White Lounge lighting.
     */
    suspend fun stopParty(
        context: Context,
        isDemoMode: Boolean = false,
    ): String {
        val appContext = context.applicationContext
        val wasStartedBang = _state.value.startedCinemaBang
        raveLoopJob?.cancel()
        raveLoopJob = null

        if (isDemoMode) {
            val msg = BoardroomDemoStore.returnToNormalLounge()
            _state.value = DrumAndBassState(isActive = false, statusSummary = msg)
            return msg
        }

        _state.update { it.copy(isBusy = true, statusSummary = "Stopping party & restoring normal lights…") }

        if (wasStartedBang && CinemaBangService.state.value.isRunning) {
            CinemaBangService.stop(appContext)
        }
        MacroPrefs.saveActivePreset(appContext, null)

        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        withContext(Dispatchers.IO) {
            supervisorScope {
                if (tuyaCreds.isConfigured) {
                    launch {
                        LightingSceneStore.triggerSpotlightPreset(appContext, SpotlightPreset.WARM_WHITE)
                    }
                    launch {
                        val bulbs = runCatching {
                            tuyaClient.getUserDevices(tuyaCreds, refreshStatuses = false, fetchFunctions = true)
                                .filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice && it.online }
                        }.getOrDefault(emptyList())
                        bulbs.forEach { dev ->
                            launch {
                                runCatching {
                                    tuyaClient.setDeviceWarmWhite(tuyaCreds, dev, brightnessPercent = 70, turnOn = true)
                                }
                            }
                        }
                    }
                }
                if (leproCreds.isConfigured) {
                    launch {
                        val devices = runCatching {
                            leproClient.getDevices(appContext, leproCreds, queryLiveStates = false)
                        }.getOrDefault(emptyList())
                        if (devices.isNotEmpty()) {
                            runCatching {
                                leproClient.setDevicesColourTemp(
                                    context = appContext,
                                    credentials = leproCreds,
                                    deviceIds = devices.map { it.id },
                                    tempPercent = 15,
                                    brightnessPercent = 70,
                                    turnOn = true,
                                )
                            }
                        }
                    }
                }
            }
        }

        val summary = "Party stopped — lights returned to normal Warm White."
        _state.value = DrumAndBassState(isActive = false, isBusy = false, statusSummary = summary)
        return summary
    }

    fun resetForTest() {
        raveLoopJob?.cancel()
        raveLoopJob = null
        _state.value = DrumAndBassState()
    }
}
