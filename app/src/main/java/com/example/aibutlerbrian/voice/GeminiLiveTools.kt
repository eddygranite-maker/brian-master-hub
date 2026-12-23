package com.example.aibutlerbrian.voice

import android.content.Context
import android.util.Log
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.FireTvAdbClient
import com.example.aibutlerbrian.androidtv.RemoteMessage
import com.example.aibutlerbrian.home.GoogleHomeController
import com.example.aibutlerbrian.home.HomeCommandResult
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.ui.ChecklistItem
import com.example.aibutlerbrian.ui.SavedAppointment
import com.example.aibutlerbrian.ui.TvRemoteManager
import com.example.aibutlerbrian.ui.loadChecklist
import com.example.aibutlerbrian.ui.loadSavedAppointments
import com.example.aibutlerbrian.ui.loadSelectedTvRoom
import com.example.aibutlerbrian.ui.saveChecklist
import com.example.aibutlerbrian.ui.saveSavedAppointments
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

data class GeminiToolResult(
    val ok: Boolean,
    val message: String,
    val payload: JSONObject,
)

data class GeminiLiveSessionContext(
    val lightNames: List<String> = emptyList(),
    val spotlightColors: List<String> = emptyList(),
    val savedSceneNames: List<String> = emptyList(),
)

sealed class ParsedBulbColor(val label: String) {
    data class Hsv(
        val displayLabel: String,
        val hue: Int,
        val saturation: Int,
        val impliedBrightnessPercent: Int? = null,
    ) : ParsedBulbColor(displayLabel)

    data class WhiteTemp(
        val displayLabel: String,
        val tempPercent: Int,
    ) : ParsedBulbColor(displayLabel)

    data object KeepCurrentColor : ParsedBulbColor("current colour")
}

/**
 * Gemini Live API function calling declarations and execution handlers for Brian.
 *
 * Exposed tools:
 * - [TOOL_SET_BULB_COLOR]: Set smart bulb colour (name or hex) and optional brightness (1–100) for Tuya & Lepro+ bulbs.
 * - [TOOL_SET_SPOTLIGHT_COLOR]: Trigger a Tuya Tap-to-Run scene for any IR Spotlight colour/mode & update local shadow state.
 * - [TOOL_ACTIVATE_LIGHTING_SCENE]: Activate the closest matching saved Lighting Snapshot scene or built-in scene.
 * - [TOOL_TOGGLE_LIGHTS]: Toggle all lights, named Tuya/Lepro+/Google Home lights, or IR Spotlights on/off.
 * - [TOOL_SAVE_TUYA_SCENE_ID]: Save/map a Tuya Tap-to-Run Scene ID (or auto-sync from Tuya Cloud) for Spotlight presets.
 * - [TOOL_TRIGGER_LIGHTING_SNAPSHOT]: Capture live smart bulbs + IR spotlight shadow state and save a reusable scene.
 * - [TOOL_CONTROL_HOME_DEVICE]: General smart-home / TV control catch-all (TV power, channels, volume, apps, routines).
 */
object GeminiLiveTools {
    private const val TAG = "BrianGeminiTools"
    private const val SESSION_CACHE_TTL_MS = 5 * 60 * 1000L

    const val TOOL_SET_BULB_COLOR = "set_bulb_color"
    const val TOOL_SET_SPOTLIGHT_COLOR = "set_spotlight_color"
    const val TOOL_ACTIVATE_LIGHTING_SCENE = "activate_lighting_scene"
    const val TOOL_TV_LAUNCH_APP = "tv_launch_app"
    const val TOOL_TV_CONTROL = "tv_control"
    const val TOOL_ADD_SHOPPING_ITEM = "add_shopping_item"
    const val TOOL_ADD_SCHEDULE_ITEM = "add_schedule_item"
    const val TOOL_RUN_MACRO = "run_macro"
    const val TOOL_TOGGLE_LIGHTS = "toggle_lights"
    const val TOOL_SAVE_TUYA_SCENE_ID = "save_tuya_scene_id"
    const val TOOL_TRIGGER_LIGHTING_SNAPSHOT = "trigger_lighting_snapshot"
    const val TOOL_CONTROL_HOME_DEVICE = "control_home_device"

    internal data class TvAppEntry(
        val label: String,
        val deepLink: String?,
        val aliases: List<String>,
        val phoneOnly: Boolean = deepLink == null,
    )

    internal val SUPPORTED_TV_APPS: List<TvAppEntry> = listOf(
        TvAppEntry("BBC iPlayer", RemoteMessage.AppLinkLaunchRequest.BBC_IPLAYER_DEEP_LINK, listOf("bbc iplayer", "iplayer", "bbc")),
        TvAppEntry("ITVX", "https://www.itv.com", listOf("itvx", "itv hub", "itv")),
        TvAppEntry("Channel 4", "https://www.channel4.com", listOf("channel 4", "channel four", "all 4", "all four", "4od")),
        TvAppEntry("5", "https://www.channel5.com", listOf("5", "channel 5", "channel five", "my5", "my 5", "demand 5")),
        TvAppEntry("Pluto TV", "https://pluto.tv", listOf("pluto tv", "pluto")),
        TvAppEntry("Blaze", "https://blaze.tv", listOf("blaze", "blaze tv", "blaze uk")),
        TvAppEntry("Plex", "https://app.plex.tv", listOf("plex")),
        TvAppEntry("Rakuten TV", "https://www.rakuten.tv", listOf("rakuten tv", "rakuten")),
        TvAppEntry("discovery+", RemoteMessage.AppLinkLaunchRequest.DISCOVERY_PLUS_DEEP_LINK, listOf("discovery+", "discovery plus", "discovery")),
        TvAppEntry("DocPlay", "https://www.docplay.com", listOf("docplay", "doc play")),
        TvAppEntry("Paramount+", "https://www.paramountplus.com", listOf("paramount+", "paramount plus", "paramount")),
        TvAppEntry("Prime Video", RemoteMessage.AppLinkLaunchRequest.PRIME_VIDEO_DEEP_LINK, listOf("prime video", "amazon prime video", "amazon prime", "prime")),
        TvAppEntry("Netflix", RemoteMessage.AppLinkLaunchRequest.NETFLIX_DEEP_LINK, listOf("netflix")),
        TvAppEntry("Disney+", RemoteMessage.AppLinkLaunchRequest.DISNEY_PLUS_DEEP_LINK, listOf("disney+", "disney plus", "disney")),
        TvAppEntry("YouTube", RemoteMessage.AppLinkLaunchRequest.YOUTUBE_DEEP_LINK, listOf("youtube", "yt")),
        TvAppEntry("YouTube Music", "https://music.youtube.com", listOf("youtube music", "yt music")),
        TvAppEntry("Google TV", "https://tv.google.com", listOf("google tv", "google play movies")),
        TvAppEntry("Tubi", "https://tubitv.com", listOf("tubi", "tubi tv")),
        TvAppEntry("Red Bull TV", "https://www.redbull.com/tv", listOf("red bull tv", "red bull")),
        TvAppEntry("Freeview", null, listOf("freeview", "freeview play"), phoneOnly = true),
        TvAppEntry("IMDb", null, listOf("imdb"), phoneOnly = true),
        TvAppEntry("Documentaries", null, listOf("documentaries", "documentary", "curiosity stream", "curiositystream"), phoneOnly = true),
    )

    internal val TV_LAUNCHABLE_APP_NAMES: List<String> =
        SUPPORTED_TV_APPS.filterNot { it.phoneOnly }.map { it.label }

    internal val TV_CONTROL_ACTIONS = listOf(
        "power",
        "power_on",
        "power_off",
        "volume_up",
        "volume_down",
        "mute",
        "play_pause",
        "home",
        "back",
        "up",
        "down",
        "left",
        "right",
        "select",
        "guide",
        "live_tv",
    )

    private val DEFAULT_SPOTLIGHT_COLORS = listOf(
        "red", "blue", "green", "warm white", "purple", "orange", "pink", "fade", "on", "off",
    )
    private val BUILTIN_SCENE_NAMES = listOf(
        "Goodnight",
        "Evening",
        "Films",
        "Cinema Mode",
        "Horror",
        "Docs",
        "Wildlife",
    )

    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    private data class CachedHomeInventory(
        val tuyaLights: List<TuyaDevice>,
        val leproLights: List<LeproDevice>,
        val tuyaScenes: List<TuyaScene>,
        val loadedAtMillis: Long,
    ) {
        fun isFresh(nowMillis: Long = System.currentTimeMillis()): Boolean =
            nowMillis - loadedAtMillis < SESSION_CACHE_TTL_MS
    }

    @Volatile
    private var cachedInventory: CachedHomeInventory? = null

    /**
     * Loads the current light names, spotlight colours/Tap-to-Run scenes, and saved Snapshot scene names
     * on a background dispatcher so Brian's Gemini Live systemInstruction knows exact names to pass.
     */
    suspend fun loadSessionContext(context: Context): GeminiLiveSessionContext {
        val appContext = context.applicationContext
        LightingSceneStore.ensureLoaded(appContext)

        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        val fetched = withTimeoutOrNull(4_000L) {
            withContext(Dispatchers.IO) {
                supervisorScope {
                    val tuyaDevicesDeferred: Deferred<List<TuyaDevice>>? = if (tuyaCreds.isConfigured) {
                        async {
                            try {
                                tuyaClient.getUserDevices(
                                    credentials = tuyaCreds,
                                    refreshStatuses = false,
                                    fetchFunctions = true,
                                ).filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.d(TAG, "Session context Tuya devices unavailable: ${e.message}")
                                emptyList()
                            }
                        }
                    } else {
                        null
                    }

                    val leproDevicesDeferred: Deferred<List<LeproDevice>>? = if (leproCreds.isConfigured) {
                        async {
                            try {
                                leproClient.getDevices(
                                    context = appContext,
                                    credentials = leproCreds,
                                    queryLiveStates = false,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.d(TAG, "Session context Lepro devices unavailable: ${e.message}")
                                emptyList()
                            }
                        }
                    } else {
                        null
                    }

                    val tuyaScenesDeferred: Deferred<List<TuyaScene>>? = if (tuyaCreds.isConfigured) {
                        async {
                            try {
                                tuyaClient.getUserScenes(tuyaCreds)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.d(TAG, "Session context Tuya scenes unavailable: ${e.message}")
                                emptyList()
                            }
                        }
                    } else {
                        null
                    }

                    val tuyaLights = tuyaDevicesDeferred?.await().orEmpty()
                    val leproLights = leproDevicesDeferred?.await().orEmpty()
                    val tuyaScenes = tuyaScenesDeferred?.await().orEmpty()
                    Triple(tuyaLights, leproLights, tuyaScenes)
                }
            }
        }

        val tuyaLights = fetched?.first.orEmpty()
        val leproLights = fetched?.second.orEmpty()
        val tuyaScenes = fetched?.third.orEmpty()

        if (tuyaLights.isNotEmpty() || leproLights.isNotEmpty() || tuyaScenes.isNotEmpty()) {
            cachedInventory = CachedHomeInventory(
                tuyaLights = tuyaLights,
                leproLights = leproLights,
                tuyaScenes = tuyaScenes,
                loadedAtMillis = System.currentTimeMillis(),
            )
            if (tuyaScenes.isNotEmpty()) {
                TvRemoteManager.autoMatchTvGuideScene(appContext, tuyaScenes, overwriteExisting = false)
            }
        }

        val savedScenes = LightingSceneStore.scenes.value
        val fallbackBulbNames = savedScenes
            .flatMap { scene -> scene.bulbs.map { it.deviceName } }
            .filter { it.isNotBlank() }

        val lightNames = buildList {
            tuyaLights.forEach { add(it.name) }
            leproLights.forEach { add(it.name) }
            if (isEmpty()) {
                fallbackBulbNames.forEach { add(it) }
            }
            add("living room")
            add("bedroom")
            add("all")
        }.distinctBy { it.lowercase(Locale.UK) }

        val mappedSpotlightLabels = LightingSceneStore.spotlightMappings.value.values
            .filter { it.isMapped }
            .map { mapping ->
                val label = LightingSceneStore.spotlightColorLabel(mapping.presetKey).lowercase(Locale.UK)
                if (mapping.tuyaSceneName.isNotBlank()) "$label (${mapping.tuyaSceneName})" else label
            }

        val discoveredSpotlightScenes = tuyaScenes
            .filter { it.name.lowercase(Locale.UK).contains("spot") }
            .map { it.name }

        val spotlightColors = buildList {
            addAll(mappedSpotlightLabels)
            addAll(discoveredSpotlightScenes)
            addAll(DEFAULT_SPOTLIGHT_COLORS)
        }.distinctBy { it.lowercase(Locale.UK) }

        val savedSceneNames = buildList {
            savedScenes
                .filterNot { CinemaPreset.isDuplicateSavedSceneName(it.name) }
                .forEach { add(it.name) }
            BUILTIN_SCENE_NAMES.forEach { add(it) }
        }.distinctBy { it.lowercase(Locale.UK) }

        return GeminiLiveSessionContext(
            lightNames = lightNames,
            spotlightColors = spotlightColors,
            savedSceneNames = savedSceneNames,
        )
    }

    fun buildSystemPrompt(sessionContext: GeminiLiveSessionContext? = null): String = buildString {
        append(
            "You are Brian, Ed's calm, witty British personal butler and smart-home assistant. " +
                "Keep spoken answers concise and natural. " +
                "You have live smart-home tools — always invoke the matching tool instead of pretending to do an action: " +
                "1) Use set_bulb_color to change the colour (name or hex) and/or brightness (1-100) of any smart bulb, room ('bedroom', 'living room'), or 'all' lights. " +
                "2) Use set_spotlight_color to set the IR spotlights to any colour or mode (e.g. red, blue, green, purple, orange, pink, warm white, fade, on, off) via Tuya Tap-to-Run scenes. " +
                "3) Use activate_lighting_scene (with sceneName) to activate any saved Lighting Snapshot scene, built-in scene (Goodnight, Evening, Films, Cinema Mode), or Cinema Genre Preset: Horror (Red), Docs (Blue — also map 'underwater' to Docs), and Wildlife (Green — also map 'jungle' or 'jungle lighting' to Wildlife). " +
                "4) Use tv_launch_app (with appName and optional room='living_room'|'bedroom') to launch streaming apps on either the Living Room TCL TV or the Bedroom Fire TV Stick (pass room='bedroom' whenever Ed says 'bedroom tv' or 'bedroom firestick'). " +
                "5) Use tv_control (with action, optional steps, and optional room='living_room'|'bedroom') for TV power (power, power_on, power_off), volume up/down (e.g. steps=5), mute, play/pause, home, back, directional navigation (up/down/left/right), select, guide, and live_tv. " +
                "Map phrases like 'Open the TV guide', 'Show the EPG', 'What's on TV', or 'Switch to Live TV' directly to tv_control(action='guide') or tv_control(action='live_tv') (both trigger the mapped Tuya IR 'tv guide' Tap-to-Run scene). " +
                "6) Use run_macro (with macroName='cinema', 'goodnight', 'horror', 'docs', or 'wildlife') for full-room Cinema Mode, Goodnight, or Cinema Genre Preset routines ('jungle'/'jungle lighting' -> 'wildlife', 'underwater' -> 'docs'). " +
                "7) Use add_shopping_item (with item) when Ed asks to add something to his shopping list. " +
                "8) Use add_schedule_item (with title and dateTime) when Ed asks to add an appointment, reminder, or task to his Schedule. " +
                "9) Use toggle_lights to turn all lights, a named light/group, or the spotlights on or off. " +
                "10) Use save_tuya_scene_id when Ed asks to save, map, or auto-sync a Tuya Tap-to-Run Scene ID for a spotlight colour. " +
                "11) Use trigger_lighting_snapshot when Ed asks to capture or save the current lights as a new lighting scene. " +
                "12) Use control_home_device for channel numbers, channel up/down, or any other smart-home command. "
        )
        append("Supported Streaming TV apps: ${TV_LAUNCHABLE_APP_NAMES.joinToString(", ")}. ")
        if (sessionContext != null) {
            if (sessionContext.lightNames.isNotEmpty()) {
                append("Available light names & groups: ${sessionContext.lightNames.joinToString(", ")}. ")
            }
            if (sessionContext.spotlightColors.isNotEmpty()) {
                append("Available spotlight colours & Tap-to-Run scenes: ${sessionContext.spotlightColors.joinToString(", ")}. ")
            }
            if (sessionContext.savedSceneNames.isNotEmpty()) {
                append("Available lighting scenes: ${sessionContext.savedSceneNames.joinToString(", ")}. ")
            }
        }
        append(
            "Pass the closest matching name from the available lists when calling tools. " +
                "Ask for clarification if a required name or Scene ID is missing or ambiguous. " +
                "Never operate locks, alarms, cooking, or safety equipment. " +
                "Wait for every tool result and confirm the outcome briefly out loud."
        )
    }

    fun buildToolDeclarations(): JSONArray = JSONArray()
        .put(
            JSONObject()
                .put("name", TOOL_SET_BULB_COLOR)
                .put(
                    "description",
                    "Set the colour (colour name or hex code) and optional brightness (1-100) of one or more Tuya or Lepro+ smart bulbs, a room group (e.g. 'bedroom', 'living room'), or 'all' lights.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "lightName",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Name of the smart light or group, e.g. 'big lamp', 'little lamp', 'bedside light', 'bedroom', 'living room', or 'all'.",
                                        ),
                                )
                                .put(
                                    "color",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Colour name (e.g. 'blue', 'red', 'green', 'purple', 'orange', 'pink', 'cyan', 'warm white', 'cool white', 'daylight', or 'keep' for brightness-only) or hex code (e.g. '#FF5500').",
                                        ),
                                )
                                .put(
                                    "brightness",
                                    JSONObject()
                                        .put("type", "INTEGER")
                                        .put(
                                            "description",
                                            "Optional brightness percentage from 1 to 100.",
                                        ),
                                ),
                        )
                        .put("required", JSONArray().put("lightName").put("color")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_SET_SPOTLIGHT_COLOR)
                .put(
                    "description",
                    "Set the IR spotlights to a colour or mode by matching and triggering the corresponding Tuya Tap-to-Run Scene ID and updating local spotlight shadow state.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put(
                                "color",
                                JSONObject()
                                    .put("type", "STRING")
                                    .put(
                                        "description",
                                        "Requested spotlight colour or mode, e.g. 'red', 'blue', 'green', 'purple', 'orange', 'pink', 'warm white', 'fade', 'on', or 'off'.",
                                    ),
                            ),
                        )
                        .put("required", JSONArray().put("color")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_ACTIVATE_LIGHTING_SCENE)
                .put(
                    "description",
                    "Activate a Cinema Genre Preset (Horror -> Red, Docs -> Blue [alias: underwater], Wildlife -> Green [alias: jungle / jungle lighting]), the closest matching saved Lighting Snapshot scene, or a built-in scene such as Goodnight, Evening, Films, or Cinema Mode.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put(
                                "sceneName",
                                JSONObject()
                                    .put("type", "STRING")
                                    .put(
                                        "description",
                                        "Name of the Cinema Genre Preset, saved Lighting Snapshot scene, or built-in scene (e.g. 'Horror', 'Docs', 'Wildlife', 'jungle', 'underwater', 'Cosy Evening', 'Goodnight', 'Evening', 'Films', 'Cinema Mode').",
                                    ),
                            ),
                        )
                        .put("required", JSONArray().put("sceneName")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_TOGGLE_LIGHTS)
                .put(
                    "description",
                    "Turn all lights on/off, toggle an individual Tuya/Lepro+ smart light or group by name, or toggle the Tuya IR Spotlights.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "target",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Use 'all' for all lights, 'spotlights' or 'spots' for the IR spotlights, or a light/group name like 'big lamp', 'little lamp', 'bedside light', 'bedroom', or 'living room'.",
                                        ),
                                )
                                .put(
                                    "turn_on",
                                    JSONObject()
                                        .put("type", "BOOLEAN")
                                        .put("description", "true to turn on, false to turn off."),
                                )
                                .put(
                                    "spotlight_color",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Optional IR spotlight colour/mode when controlling spotlights (e.g. 'red', 'blue', 'green', 'purple', 'orange', 'pink', 'warm_white', 'fade', 'on', 'off').",
                                        ),
                                ),
                        )
                        .put("required", JSONArray().put("target").put("turn_on")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_SAVE_TUYA_SCENE_ID)
                .put(
                    "description",
                    "Save or update a Tuya Tap-to-Run Scene ID mapping for an IR Spotlight colour preset (red, blue, green, warm_white, off), or auto-sync spotlight Tap-to-Run Scene IDs from Tuya Cloud.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "preset",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Spotlight preset to map: 'red', 'blue', 'green', 'warm_white', 'off', or 'auto_sync' to auto-match all presets from Tuya Cloud.",
                                        ),
                                )
                                .put(
                                    "tuya_scene_id",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "The Tuya Tap-to-Run Scene ID to save. Optional if preset is 'auto_sync' or tuya_scene_name matches a synced Tuya scene.",
                                        ),
                                )
                                .put(
                                    "tuya_home_id",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Optional Tuya Home ID. If omitted, Brian fills it automatically from existing mappings or Tuya Cloud.",
                                        ),
                                )
                                .put(
                                    "tuya_scene_name",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Optional friendly name or existing Tuya Tap-to-Run scene name (e.g. 'spots to blue').",
                                        ),
                                ),
                        )
                        .put("required", JSONArray().put("preset")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_TRIGGER_LIGHTING_SNAPSHOT)
                .put(
                    "description",
                    "Capture a live Lighting Snapshot of all smart bulbs (Tuya and Lepro+, flagging any offline bulbs) plus the local Tuya IR Spotlight shadow state, and save it as a named scene on the Lighting screen.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "scene_name",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Name for the saved lighting scene (e.g. 'Cosy Evening', 'Movie Night', 'Reading').",
                                        ),
                                )
                                .put(
                                    "overwrite_existing",
                                    JSONObject()
                                        .put("type", "BOOLEAN")
                                        .put(
                                            "description",
                                            "When true (default), overwrites an existing saved scene with the same name instead of creating a duplicate.",
                                        ),
                                ),
                        )
                        .put("required", JSONArray().put("scene_name")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_CONTROL_HOME_DEVICE)
                .put(
                    "description",
                    "Run general smart-home or TV commands (TV power, channel up/down/number, volume, mute, navigation, opening TV apps like Discovery+, Netflix, YouTube, Disney+, Prime Video, BBC iPlayer).",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "command",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Natural-language command such as 'turn off tv', 'channel up', 'volume down', or 'open discovery plus'.",
                                        ),
                                )
                                .put(
                                    "device",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("description", "Optional specific device name."),
                                )
                                .put(
                                    "turn_on",
                                    JSONObject()
                                        .put("type", "BOOLEAN")
                                        .put("description", "Optional explicit true for on, false for off."),
                                ),
                        )
                        .put("required", JSONArray().put("command")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_TV_LAUNCH_APP)
                .put(
                    "description",
                    "Launch a streaming app on the Living Room TCL Android TV or Bedroom Fire TV Stick.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "appName",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Name of the streaming app to launch on the TV (e.g. Netflix, BBC iPlayer, YouTube, ITVX, Channel 4, 5, discovery+, Prime Video, Disney+, Paramount+, Pluto TV, Blaze, Plex, Rakuten TV, DocPlay, Google TV, Tubi, Red Bull TV, YouTube Music).",
                                        ),
                                )
                                .put(
                                    "room",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Optional TV room: 'living_room' (default TCL TV) or 'bedroom' (Bedroom Fire TV Stick).",
                                        ),
                                ),
                        )
                        .put("required", JSONArray().put("appName")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_TV_CONTROL)
                .put(
                    "description",
                    "Control the paired Android TV remote (power, volume up/down with optional step count, mute, play/pause, home, back, directional navigation, select, and guide/live_tv via the mapped Tuya IR 'tv guide' Tap-to-Run scene).",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "action",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("enum", JSONArray(TV_CONTROL_ACTIONS))
                                        .put(
                                            "description",
                                            "Remote action to send to the TV.",
                                        ),
                                )
                                .put(
                                    "steps",
                                    JSONObject()
                                        .put("type", "INTEGER")
                                        .put(
                                            "description",
                                            "Optional repeat count (default 1, e.g. 5 for 'turn volume down 5 notches').",
                                        ),
                                )
                                .put(
                                    "room",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put(
                                            "description",
                                            "Optional TV room: 'living_room' (default TCL TV) or 'bedroom' (Bedroom Fire TV Stick).",
                                        ),
                                ),
                        )
                        .put("required", JSONArray().put("action")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_ADD_SHOPPING_ITEM)
                .put(
                    "description",
                    "Append an item (or comma-separated items) to Ed's Shopping hub list.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "item",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("description", "Item to add to the shopping list, e.g. 'semi-skimmed milk' or 'AA batteries'."),
                                )
                                .put(
                                    "list",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("enum", JSONArray().put("food").put("general"))
                                        .put("description", "Optional target list: 'food' (default) or 'general'."),
                                ),
                        )
                        .put("required", JSONArray().put("item")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_ADD_SCHEDULE_ITEM)
                .put(
                    "description",
                    "Add a reminder, task, or appointment to Ed's Schedule hub.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "title",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("description", "Short title of the appointment, reminder, or task."),
                                )
                                .put(
                                    "dateTime",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("description", "When it is scheduled, e.g. 'Today at 3pm', 'Tomorrow 10:30am', or 'Friday 14:00'."),
                                ),
                        )
                        .put("required", JSONArray().put("title").put("dateTime")),
                ),
        )
        .put(
            JSONObject()
                .put("name", TOOL_RUN_MACRO)
                .put(
                    "description",
                    "Run a full-room macro or Cinema Genre Preset chaining lighting, Tuya IR spotlights, and TV control ('cinema', 'goodnight', 'horror', 'docs' [alias: underwater], or 'wildlife' [alias: jungle]).",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put(
                                "macroName",
                                JSONObject()
                                    .put("type", "STRING")
                                    .put("enum", JSONArray().put("cinema").put("goodnight").put("horror").put("docs").put("wildlife"))
                                    .put("description", "Macro or genre preset to execute: 'cinema', 'goodnight', 'horror', 'docs' (underwater), or 'wildlife' (jungle)."),
                            ),
                        )
                        .put("required", JSONArray().put("macroName")),
                ),
        )

    fun statusLabelForTool(toolName: String): String = when (toolName) {
        TOOL_SET_BULB_COLOR -> "Setting bulb colour…"
        TOOL_SET_SPOTLIGHT_COLOR -> "Setting spotlight colour…"
        TOOL_ACTIVATE_LIGHTING_SCENE -> "Activating lighting scene…"
        TOOL_TV_LAUNCH_APP -> "Launching TV app…"
        TOOL_TV_CONTROL -> "Controlling TV…"
        TOOL_ADD_SHOPPING_ITEM -> "Adding to Shopping list…"
        TOOL_ADD_SCHEDULE_ITEM -> "Saving to Schedule…"
        TOOL_RUN_MACRO -> "Running room macro…"
        TOOL_TOGGLE_LIGHTS -> "Controlling lights…"
        TOOL_SAVE_TUYA_SCENE_ID -> "Saving Tuya Scene ID…"
        TOOL_TRIGGER_LIGHTING_SNAPSHOT -> "Capturing Lighting Snapshot…"
        else -> "Controlling your home…"
    }

    suspend fun executeToolCall(
        context: Context,
        name: String,
        args: JSONObject,
    ): GeminiToolResult {
        Log.d(TAG, "Executing Gemini tool '$name' with args=$args")
        return try {
            withTimeout(20_000) {
                when (name) {
                    TOOL_SET_BULB_COLOR -> handleSetBulbColor(context, args)
                    TOOL_SET_SPOTLIGHT_COLOR -> handleSetSpotlightColor(context, args)
                    TOOL_ACTIVATE_LIGHTING_SCENE -> handleActivateLightingScene(context, args)
                    TOOL_TV_LAUNCH_APP -> handleTvLaunchApp(context, args)
                    TOOL_TV_CONTROL -> handleTvControl(context, args)
                    TOOL_ADD_SHOPPING_ITEM -> handleAddShoppingItem(context, args)
                    TOOL_ADD_SCHEDULE_ITEM -> handleAddScheduleItem(context, args)
                    TOOL_RUN_MACRO -> handleRunMacro(context, args)
                    TOOL_TOGGLE_LIGHTS -> handleToggleLights(context, args)
                    TOOL_SAVE_TUYA_SCENE_ID -> handleSaveTuyaSceneId(context, args)
                    TOOL_TRIGGER_LIGHTING_SNAPSHOT -> handleTriggerLightingSnapshot(context, args)
                    TOOL_CONTROL_HOME_DEVICE -> handleControlHomeDevice(context, args)
                    else -> failure("Unsupported tool '$name'.")
                }
            }
        } catch (_: TimeoutCancellationException) {
            failure("Command timed out after 20 seconds. Its outcome is unknown; do not retry automatically.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Tool '$name' failed: ${e.message}", e)
            failure(e.message ?: "Could not execute '$name'. Check your connection and try again.")
        }
    }

    private suspend fun handleSetBulbColor(context: Context, args: JSONObject): GeminiToolResult {
        val appContext = context.applicationContext
        val lightName = args.optString("lightName")
            .ifBlank { args.optString("light_name") }
            .ifBlank { args.optString("target") }
            .trim()
        if (lightName.isBlank()) {
            return failure("Please specify which light to change (e.g. 'big lamp', 'bedroom', or 'all').")
        }

        val rawColor = args.optString("color").trim()
        val brightness = parseOptionalBrightness(args)

        // If the user asked for spotlights through set_bulb_color, delegate smoothly.
        if (isSpotlightTarget(lightName)) {
            val spotColor = rawColor.ifBlank { "on" }
            return handleSetSpotlightColor(appContext, JSONObject().put("color", spotColor))
        }

        val parsedColor = when {
            rawColor.isBlank() && brightness != null -> ParsedBulbColor.KeepCurrentColor
            rawColor.isBlank() -> return failure("Please specify a colour or brightness for $lightName.")
            else -> parseBulbColor(rawColor)
                ?: return failure(
                    "Could not recognise colour '$rawColor'. Try a colour name like red, blue, purple, warm white, cool white, or a hex code like #FF5500."
                )
        }

        if (parsedColor is ParsedBulbColor.KeepCurrentColor && brightness == null) {
            return failure("Please specify either a colour or a brightness percentage (1-100) for $lightName.")
        }

        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)
        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            return failure("Neither Tuya nor Lepro+ lighting is configured yet.")
        }

        return withContext(Dispatchers.IO) {
            val (tuyaLights, leproLights) = loadSmartBulbsForExecution(appContext, tuyaCreds, leproCreds)
            if (tuyaLights.isEmpty() && leproLights.isEmpty()) {
                return@withContext failure("No synced Tuya or Lepro+ smart bulbs were found.")
            }

            val matchedTuya: List<TuyaDevice>
            val matchedLepro: List<LeproDevice>

            val roomQuery = BrianVoiceCommandRouter.resolveRoomGroupQuery(lightName)
            when {
                isAllLightsTarget(lightName) -> {
                    matchedTuya = tuyaLights
                    matchedLepro = leproLights
                }
                roomQuery != null -> {
                    val tuyaAssignments = TuyaPrefs.loadRoomAssignments(appContext)
                    val leproAssignments = LeproPrefs.loadRoomAssignments(appContext)
                    matchedTuya = tuyaLights.filter { dev ->
                        TuyaPrefs.resolveRoom(tuyaAssignments, TuyaPrefs.bulbAssignmentKey(dev.id), dev.name) == roomQuery
                    }
                    matchedLepro = leproLights.filter { dev ->
                        LeproPrefs.resolveRoom(leproAssignments, LeproPrefs.bulbAssignmentKey(dev.id), dev.name) == roomQuery
                    }
                }
                else -> {
                    val scoredTuya = tuyaLights
                        .map { it to BrianVoiceCommandRouter.matchLightDeviceScore(lightName, it.name) }
                        .filter { it.second >= 65 }
                    val scoredLepro = leproLights
                        .map { it to BrianVoiceCommandRouter.matchLightDeviceScore(lightName, it.name) }
                        .filter { it.second >= 65 }
                    val maxScore = max(
                        scoredTuya.maxOfOrNull { it.second } ?: 0,
                        scoredLepro.maxOfOrNull { it.second } ?: 0,
                    )
                    val threshold = if (maxScore >= 95) 95 else 65
                    matchedTuya = scoredTuya.filter { it.second >= threshold }.map { it.first }
                    matchedLepro = scoredLepro.filter { it.second >= threshold }.map { it.first }
                }
            }

            if (matchedTuya.isEmpty() && matchedLepro.isEmpty()) {
                val allNames = (tuyaLights.map { it.name } + leproLights.map { it.name }).distinct()
                return@withContext failure(
                    "Could not find a light matching '$lightName'. Available lights: ${allNames.joinToString()}."
                )
            }

            val dispatchResults = supervisorScope {
                val tuyaJobs: List<Deferred<Pair<String, String?>>> =
                    if (tuyaCreds.isConfigured) {
                        matchedTuya.map { device ->
                            async {
                                try {
                                    applyColorToTuyaDevice(tuyaCreds, device, parsedColor, brightness)
                                    device.name to null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Log.w(TAG, "set_bulb_color Tuya '${device.name}' failed: ${e.message}")
                                    device.name to (e.message ?: "Tuya error")
                                }
                            }
                        }
                    } else {
                        emptyList()
                    }

                val leproJob: Deferred<List<Pair<String, String?>>>? =
                    if (matchedLepro.isNotEmpty() && leproCreds.isConfigured) {
                        async {
                            try {
                                applyColorToLeproDevices(appContext, leproCreds, matchedLepro, parsedColor, brightness)
                                matchedLepro.map { it.name to null }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "set_bulb_color Lepro failed: ${e.message}")
                                matchedLepro.map { it.name to (e.message ?: "Lepro error") }
                            }
                        }
                    } else {
                        null
                    }

                tuyaJobs.awaitAll() + (leproJob?.await().orEmpty())
            }

            val okNames = dispatchResults.filter { it.second == null }.map { it.first }
            val failures = dispatchResults.mapNotNull { (n, err) -> err?.let { "$n: $it" } }

            if (okNames.isEmpty()) {
                return@withContext failure(
                    "Could not update ${lightName}: ${failures.joinToString("; ")}."
                )
            }

            val targetDesc = when {
                isAllLightsTarget(lightName) -> "all lights (${okNames.size})"
                okNames.size == 1 -> okNames.first()
                roomQuery != null -> "${roomQuery.label} lights (${okNames.joinToString()})"
                else -> okNames.joinToString()
            }

            val actionDesc = when (parsedColor) {
                is ParsedBulbColor.KeepCurrentColor -> "to ${brightness}% brightness"
                is ParsedBulbColor.WhiteTemp -> if (brightness != null) {
                    "to ${parsedColor.displayLabel} at $brightness% brightness"
                } else {
                    "to ${parsedColor.displayLabel}"
                }
                is ParsedBulbColor.Hsv -> if (brightness != null) {
                    "to ${parsedColor.displayLabel} at $brightness% brightness"
                } else {
                    "to ${parsedColor.displayLabel}"
                }
            }

            val statusMsg = buildString {
                append("Set $targetDesc $actionDesc")
                if (failures.isNotEmpty()) {
                    append(" (failed: ${failures.joinToString("; ")})")
                }
            }

            val extra = JSONObject()
                .put("lightName", lightName)
                .put("matchedLights", JSONArray(okNames))
                .put("color", parsedColor.label)
            if (brightness != null) {
                extra.put("brightness", brightness)
            }
            success(statusMsg, extra)
        }
    }

    private suspend fun loadSmartBulbsForExecution(
        appContext: Context,
        tuyaCreds: com.example.aibutlerbrian.tuya.TuyaCredentials,
        leproCreds: com.example.aibutlerbrian.lepro.LeproCredentials,
    ): Pair<List<TuyaDevice>, List<LeproDevice>> {
        val cached = cachedInventory
        if (cached != null && cached.isFresh()) {
            val tuyaOk = !tuyaCreds.isConfigured || cached.tuyaLights.isNotEmpty()
            val leproOk = !leproCreds.isConfigured || cached.leproLights.isNotEmpty()
            if (tuyaOk && leproOk) {
                return cached.tuyaLights to cached.leproLights
            }
        }

        return supervisorScope {
            val tuyaDef: Deferred<List<TuyaDevice>>? = if (tuyaCreds.isConfigured) {
                async {
                    try {
                        tuyaClient.getUserDevices(
                            credentials = tuyaCreds,
                            refreshStatuses = false,
                            fetchFunctions = true,
                        ).filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Tuya bulb discovery failed: ${e.message}")
                        emptyList()
                    }
                }
            } else {
                null
            }

            val leproDef: Deferred<List<LeproDevice>>? = if (leproCreds.isConfigured) {
                async {
                    try {
                        leproClient.getDevices(
                            context = appContext,
                            credentials = leproCreds,
                            queryLiveStates = false,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Lepro bulb discovery failed: ${e.message}")
                        emptyList()
                    }
                }
            } else {
                null
            }

            val tuyaLights = tuyaDef?.await().orEmpty()
            val leproLights = leproDef?.await().orEmpty()
            if (tuyaLights.isNotEmpty() || leproLights.isNotEmpty()) {
                val existingScenes = cachedInventory?.tuyaScenes.orEmpty()
                cachedInventory = CachedHomeInventory(
                    tuyaLights = tuyaLights,
                    leproLights = leproLights,
                    tuyaScenes = existingScenes,
                    loadedAtMillis = System.currentTimeMillis(),
                )
            }
            tuyaLights to leproLights
        }
    }

    private suspend fun applyColorToTuyaDevice(
        creds: com.example.aibutlerbrian.tuya.TuyaCredentials,
        device: TuyaDevice,
        color: ParsedBulbColor,
        brightnessPercent: Int?,
    ) {
        when (color) {
            is ParsedBulbColor.Hsv -> {
                val effectiveBrightness = brightnessPercent ?: color.impliedBrightnessPercent ?: 100
                tuyaClient.setDeviceColor(
                    credentials = creds,
                    device = device,
                    hue = color.hue,
                    saturation = color.saturation,
                    brightnessPercent = effectiveBrightness,
                    colorName = color.displayLabel,
                    turnOn = true,
                )
            }
            is ParsedBulbColor.WhiteTemp -> {
                if (device.tempCode != null) {
                    tuyaClient.setDeviceColourTemp(
                        credentials = creds,
                        device = device,
                        tempPercent = color.tempPercent,
                        brightnessPercent = brightnessPercent,
                        turnOn = true,
                    )
                } else if (brightnessPercent != null && device.brightnessCode != null) {
                    tuyaClient.setDeviceBrightness(
                        credentials = creds,
                        deviceId = device.id,
                        brightnessCode = device.brightnessCode!!,
                        brightnessValue = device.percentToRawBrightness(brightnessPercent),
                        turnOnSwitchCode = device.switchCode,
                    )
                } else {
                    tuyaClient.toggleDevicePower(creds, device, turnOn = true)
                }
            }
            is ParsedBulbColor.KeepCurrentColor -> {
                val bCode = device.brightnessCode
                if (brightnessPercent != null && bCode != null) {
                    tuyaClient.setDeviceBrightness(
                        credentials = creds,
                        deviceId = device.id,
                        brightnessCode = bCode,
                        brightnessValue = device.percentToRawBrightness(brightnessPercent),
                        turnOnSwitchCode = device.switchCode,
                    )
                } else {
                    tuyaClient.toggleDevicePower(creds, device, turnOn = true)
                }
            }
        }
    }

    private suspend fun applyColorToLeproDevices(
        appContext: Context,
        creds: com.example.aibutlerbrian.lepro.LeproCredentials,
        devices: List<LeproDevice>,
        color: ParsedBulbColor,
        brightnessPercent: Int?,
    ) {
        val ids = devices.map { it.id }
        when (color) {
            is ParsedBulbColor.Hsv -> {
                val effectiveBrightness = brightnessPercent ?: color.impliedBrightnessPercent ?: 100
                leproClient.setDevicesColor(
                    context = appContext,
                    credentials = creds,
                    deviceIds = ids,
                    hue = color.hue,
                    saturation = color.saturation,
                    brightnessPercent = effectiveBrightness,
                    turnOn = true,
                )
            }
            is ParsedBulbColor.WhiteTemp -> {
                leproClient.setDevicesColourTemp(
                    context = appContext,
                    credentials = creds,
                    deviceIds = ids,
                    tempPercent = color.tempPercent,
                    brightnessPercent = brightnessPercent,
                    turnOn = true,
                )
            }
            is ParsedBulbColor.KeepCurrentColor -> {
                if (brightnessPercent != null) {
                    leproClient.setDevicesBrightness(
                        context = appContext,
                        credentials = creds,
                        deviceIds = ids,
                        brightnessPercent = brightnessPercent,
                        turnOn = true,
                    )
                } else {
                    leproClient.setDevicesPower(
                        context = appContext,
                        credentials = creds,
                        deviceIds = ids,
                        isOn = true,
                    )
                }
            }
        }
    }

    private suspend fun handleSetSpotlightColor(context: Context, args: JSONObject): GeminiToolResult {
        val color = args.optString("color")
            .ifBlank { args.optString("preset") }
            .trim()
        if (color.isBlank()) {
            return failure("Please specify a spotlight colour or mode (e.g. red, blue, green, purple, orange, pink, fade, on, or off).")
        }

        val cachedScenes = cachedInventory?.takeIf { it.isFresh() }?.tuyaScenes
        val result = LightingSceneStore.triggerSpotlightColor(
            context = context,
            colorQuery = color,
            preloadedScenes = cachedScenes,
        )
        return result.fold(
            onSuccess = { statusMsg ->
                val shadow = LightingSceneStore.spotlightShadowState.value
                success(
                    statusMsg,
                    JSONObject()
                        .put("color", shadow.activeColorKey)
                        .put("shadow_label", shadow.activeColorLabel)
                        .put("tuya_scene_id", shadow.tuyaSceneId)
                        .put("tuya_scene_name", shadow.tuyaSceneName),
                )
            },
            onFailure = { err ->
                failure(err.message ?: "Could not set spotlights to '$color'.")
            },
        )
    }

    private suspend fun handleToggleLights(context: Context, args: JSONObject): GeminiToolResult {
        val target = args.optString("target").trim()
        if (target.isBlank()) {
            return failure("A target light name, 'all', or 'spotlights' is required.")
        }
        val turnOn = args.optBoolean("turn_on", true)
        val spotlightColor = args.optString("spotlight_color").trim()

        // 1. Tuya IR Spotlights (fires mapped Tap-to-Run Scene ID + saves local shadow state)
        if (isSpotlightTarget(target) || spotlightColor.isNotBlank()) {
            val requestedColor = when {
                spotlightColor.isNotBlank() -> spotlightColor
                !turnOn -> "off"
                else -> "on"
            }
            // Prefer extended triggerSpotlightColor; fall back to warm_white if "on" has no dedicated scene.
            val cachedScenes = cachedInventory?.takeIf { it.isFresh() }?.tuyaScenes
            val primary = LightingSceneStore.triggerSpotlightColor(context, requestedColor, cachedScenes)
            val resolved = if (primary.isFailure && requestedColor == "on") {
                LightingSceneStore.triggerSpotlightColor(context, SpotlightPreset.WARM_WHITE.key, cachedScenes)
            } else {
                primary
            }
            return resolved.fold(
                onSuccess = { msg ->
                    val shadow = LightingSceneStore.spotlightShadowState.value
                    success(
                        msg,
                        JSONObject()
                            .put("target", "spotlights")
                            .put("preset", shadow.activeColorKey)
                            .put("shadow_label", shadow.activeColorLabel),
                    )
                },
                onFailure = { err ->
                    failure(err.message ?: "Could not set spotlights to '$requestedColor'.")
                },
            )
        }

        // 2. All lights across Tuya + Lepro+
        if (isAllLightsTarget(target)) {
            val phrase = if (turnOn) "turn on all lights" else "turn off all lights"
            val routed = BrianVoiceCommandRouter.route(context, phrase)
            return if (routed != null) {
                if (routed.success) {
                    success(routed.message, JSONObject().put("target", "all").put("turn_on", turnOn))
                } else {
                    failure(routed.message)
                }
            } else {
                failure("Could not route all-lights command.")
            }
        }

        // 3. Individual Tuya / Lepro+ smart light or group by name
        val phrase = if (turnOn) "turn on $target" else "turn off $target"
        val routed = BrianVoiceCommandRouter.route(context, phrase)
        if (routed != null && routed.success) {
            return success(routed.message, JSONObject().put("target", target).put("turn_on", turnOn))
        }

        // 4. Fallback to Google Home on/off if Tuya/Lepro didn't match
        val ghResult = GoogleHomeController.setOnOff(context, target, turnOn)
        val ghMessage = when (ghResult) {
            is HomeCommandResult.Completed -> ghResult.message
            is HomeCommandResult.NotLinked -> routed?.message ?: ghResult.message
            is HomeCommandResult.DeviceNotFound -> routed?.message
                ?: ("Device '$target' was not found. Available Google Home devices: " + ghResult.availableNames.joinToString())
            is HomeCommandResult.Unsupported -> ghResult.message
            is HomeCommandResult.Failed -> routed?.message ?: ghResult.message
        }
        return if (ghResult is HomeCommandResult.Completed) {
            success(ghMessage, JSONObject().put("target", target).put("turn_on", turnOn))
        } else {
            failure(ghMessage)
        }
    }

    private suspend fun handleSaveTuyaSceneId(context: Context, args: JSONObject): GeminiToolResult {
        LightingSceneStore.ensureLoaded(context)
        val presetRaw = args.optString("preset").trim()
        val tuyaSceneIdInput = args.optString("tuya_scene_id").trim()
        val tuyaHomeIdInput = args.optString("tuya_home_id").trim()
        val tuyaSceneNameInput = args.optString("tuya_scene_name").trim()

        // Option A: Auto-discover and save all spotlight Tap-to-Run Scene IDs from Tuya Cloud
        if (isAutoSyncPreset(presetRaw)) {
            val creds = TuyaPrefs.loadCredentials(context)
            if (!creds.isConfigured) {
                return failure("Tuya Cloud credentials are not configured yet. Set them in Brian → Settings → Tuya Cloud.")
            }
            val discovered = tuyaClient.getUserScenes(creds)
            if (discovered.isEmpty()) {
                return failure("No Tuya Tap-to-Run scenes were returned from Tuya Cloud.")
            }
            val matched = LightingSceneStore.autoMatchSpotlightScenes(
                context = context,
                discoveredScenes = discovered,
                overwriteExisting = true,
            )
            val savedSummary = LightingSceneStore.spotlightMappings.value.values
                .filter { it.isMapped }
                .joinToString { "${it.presetKey}=${it.tuyaSceneName.ifBlank { it.tuyaSceneId }}" }
            val msg = if (matched > 0) {
                "Auto-matched and saved $matched Tuya Tap-to-Run spotlight scene(s): $savedSummary."
            } else {
                "Synced ${discovered.size} Tuya scene(s), but none matched spotlight colour keywords."
            }
            return success(
                msg,
                JSONObject()
                    .put("matched_count", matched)
                    .put("discovered_count", discovered.size),
            )
        }

        // Option B: Save a specific spotlight preset -> Tuya Tap-to-Run Scene ID
        val preset = parseSpotlightPreset(presetRaw)
            ?: return failure(
                "Unknown spotlight preset '$presetRaw'. Use red, blue, green, warm_white, off, or auto_sync."
            )

        var resolvedSceneId = tuyaSceneIdInput
        var resolvedHomeId = tuyaHomeIdInput
        var resolvedSceneName = tuyaSceneNameInput

        val needsSceneLookup = resolvedSceneId.isBlank() && resolvedSceneName.isNotBlank()
        val needsHomeIdLookup = resolvedHomeId.isBlank()
        if (needsSceneLookup || needsHomeIdLookup) {
            if (resolvedHomeId.isBlank()) {
                resolvedHomeId = LightingSceneStore.spotlightMappings.value.values
                    .firstOrNull { it.tuyaHomeId.isNotBlank() }
                    ?.tuyaHomeId
                    .orEmpty()
            }

            if (needsSceneLookup || resolvedHomeId.isBlank()) {
                val creds = TuyaPrefs.loadCredentials(context)
                if (creds.isConfigured) {
                    val discovered: List<TuyaScene> = try {
                        tuyaClient.getUserScenes(creds)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (resolvedSceneId.isBlank() && resolvedSceneName.isNotBlank()) {
                        val lower = resolvedSceneName.lowercase(Locale.UK)
                        val match = discovered.firstOrNull { it.name.equals(resolvedSceneName, ignoreCase = true) }
                            ?: discovered.firstOrNull { it.name.lowercase(Locale.UK).contains(lower) }
                        if (match != null) {
                            resolvedSceneId = match.id
                            if (resolvedHomeId.isBlank()) resolvedHomeId = match.homeId
                            resolvedSceneName = match.name
                        }
                    }
                    if (resolvedHomeId.isBlank() && resolvedSceneId.isNotBlank()) {
                        val byId = discovered.firstOrNull { it.id == resolvedSceneId }
                        resolvedHomeId = byId?.homeId
                            ?: discovered.firstOrNull { it.homeId.isNotBlank() }?.homeId.orEmpty()
                        if (resolvedSceneName.isBlank() && byId != null) {
                            resolvedSceneName = byId.name
                        }
                    }
                }
            }
        }

        if (resolvedSceneId.isBlank()) {
            return failure(
                "Please provide the Tuya Tap-to-Run Scene ID (or an exact Tuya scene name) to save for Spotlights ${preset.label}."
            )
        }

        LightingSceneStore.saveSpotlightMapping(
            context = context,
            preset = preset,
            tuyaHomeId = resolvedHomeId,
            tuyaSceneId = resolvedSceneId,
            tuyaSceneName = resolvedSceneName.ifBlank { "Spotlights ${preset.label}" },
        )

        val homeNote = if (resolvedHomeId.isNotBlank()) " (Home ID $resolvedHomeId)" else " (no Home ID found yet — you can add it in Lighting Setup if needed)"
        val msg = "Saved Tuya Tap-to-Run Scene ID '$resolvedSceneId' for Spotlights ${preset.label}$homeNote."
        return success(
            msg,
            JSONObject()
                .put("preset", preset.key)
                .put("tuya_scene_id", resolvedSceneId)
                .put("tuya_home_id", resolvedHomeId)
                .put("tuya_scene_name", resolvedSceneName.ifBlank { "Spotlights ${preset.label}" }),
        )
    }

    private suspend fun handleTriggerLightingSnapshot(context: Context, args: JSONObject): GeminiToolResult {
        LightingSceneStore.ensureLoaded(context)
        val sceneName = args.optString("scene_name")
            .ifBlank { args.optString("sceneName") }
            .trim()
        if (sceneName.isBlank()) {
            return failure("Please tell me what name to save the Lighting Snapshot under.")
        }
        val overwriteExisting = args.optBoolean("overwrite_existing", true)

        val snapshot = LightingSceneStore.captureLiveSnapshot(context)
        val existing = if (overwriteExisting) {
            LightingSceneStore.scenes.value.firstOrNull { it.name.equals(sceneName, ignoreCase = true) }
        } else {
            null
        }
        val saved = LightingSceneStore.saveSceneFromSnapshot(
            context = context,
            name = sceneName,
            snapshot = snapshot,
            existingId = existing?.id,
        )

        val onlineCount = snapshot.bulbs.count { it.onlineAtCapture }
        val offlineNames = snapshot.offlineBulbNames
        val spotlightLabel = snapshot.spotlightState?.activeColorLabel ?: "not set"
        val verb = if (existing != null) "Updated" else "Saved"

        val msg = buildString {
            append("$verb lighting snapshot '${saved.name}' with $onlineCount online bulb(s)")
            if (offlineNames.isNotEmpty()) {
                append(" (${offlineNames.size} offline: ${offlineNames.joinToString()})")
            }
            append(" and IR spotlights set to $spotlightLabel. It is now ready on your Lighting page.")
            if (snapshot.warnings.isNotEmpty()) {
                append(" Warnings: ${snapshot.warnings.joinToString("; ")}.")
            }
        }

        val offlineArray = JSONArray().apply { offlineNames.forEach { put(it) } }
        return success(
            msg,
            JSONObject()
                .put("scene_id", saved.id)
                .put("scene_name", saved.name)
                .put("overwrote_existing", existing != null)
                .put("bulbs_captured", snapshot.bulbs.size)
                .put("online_bulbs", onlineCount)
                .put("offline_bulbs", offlineArray)
                .put("spotlight_state", spotlightLabel),
        )
    }

    private suspend fun handleActivateLightingScene(context: Context, args: JSONObject): GeminiToolResult {
        LightingSceneStore.ensureLoaded(context)
        val sceneName = args.optString("sceneName")
            .ifBlank { args.optString("scene_name") }
            .trim()
        if (sceneName.isBlank()) {
            return failure("Please specify which lighting scene to activate.")
        }

        // 1. Check Cinema Genre Presets & legacy voice aliases first
        //    ("jungle"/"jungle lighting" -> Wildlife [Green], "underwater" -> Docs [Blue], "horror" -> Horror [Red])
        CinemaPreset.fromVoiceSceneAlias(sceneName)?.let { preset ->
            val result = MacroRunner.runCinemaPreset(context.applicationContext, preset)
            return if (result.success) {
                success(
                    result.summary,
                    JSONObject()
                        .put("sceneName", preset.label)
                        .put("preset", preset.id)
                        .put("color", preset.colorName),
                )
            } else {
                failure(result.summary)
            }
        }

        // 2. Check user's saved Lighting Snapshot scenes (closest name match)
        val matchedSaved = findMatchingSavedScene(sceneName, LightingSceneStore.scenes.value)
        if (matchedSaved != null) {
            val outcome = LightingSceneStore.activateScene(context, matchedSaved)
            return if (outcome.success) {
                success(
                    outcome.summary,
                    JSONObject()
                        .put("scene_id", outcome.sceneId)
                        .put("sceneName", outcome.sceneName)
                        .put("bulbs_in_scene", matchedSaved.bulbs.size)
                        .put("spotlight_triggered", outcome.spotlightTriggered),
                )
            } else {
                failure(outcome.summary)
            }
        }

        // 3. Fall back to built-in Brian voice scenes (goodnight, evening, films, cinema mode)
        val routed = BrianVoiceCommandRouter.route(context, sceneName)
        if (routed != null) {
            return if (routed.success) {
                success(routed.message, JSONObject().put("sceneName", sceneName))
            } else {
                failure(routed.message)
            }
        }

        val availableNames = LightingSceneStore.scenes.value
            .filterNot { CinemaPreset.isDuplicateSavedSceneName(it.name) }
            .map { it.name }
        val availableHint = if (availableNames.isNotEmpty()) {
            " Saved scenes: ${availableNames.joinToString()}. Genre presets: Horror, Docs (underwater), Wildlife (jungle)."
        } else {
            " Built-in scenes: Goodnight, Evening, Films, Cinema Mode, Horror, Docs (underwater), Wildlife (jungle)."
        }
        return failure("No lighting scene matched '$sceneName'.$availableHint")
    }

    private suspend fun handleControlHomeDevice(context: Context, args: JSONObject): GeminiToolResult {
        val commandText = args.optString("command").trim()
        val device = args.optString("device").trim()
        val hasTurnOn = args.has("turn_on") && !args.isNull("turn_on")
        val turnOn = if (hasTurnOn) args.optBoolean("turn_on") else null

        val effectiveCommand = commandText.ifBlank {
            if (device.isNotBlank() && turnOn != null) {
                if (turnOn) "turn on $device" else "turn off $device"
            } else {
                ""
            }
        }

        if (effectiveCommand.isNotBlank()) {
            val routed = BrianVoiceCommandRouter.route(context, effectiveCommand)
            if (routed != null) {
                return if (routed.success) {
                    success(routed.message, JSONObject().put("command", effectiveCommand))
                } else {
                    failure(routed.message)
                }
            }
        }

        if (device.isNotBlank() && turnOn != null) {
            val result = GoogleHomeController.setOnOff(context, device, turnOn)
            val message = when (result) {
                is HomeCommandResult.Completed -> result.message
                is HomeCommandResult.NotLinked -> result.message
                is HomeCommandResult.DeviceNotFound ->
                    "Device name was missing or ambiguous. Ask Ed to choose: " +
                        result.availableNames.joinToString()
                is HomeCommandResult.Unsupported -> result.message
                is HomeCommandResult.Failed -> result.message
            }
            return if (result is HomeCommandResult.Completed) {
                success(message, JSONObject().put("device", device).put("turn_on", turnOn))
            } else {
                failure(message)
            }
        }

        return failure("No matching smart-home device, TV command, or scene found for '$effectiveCommand'.")
    }

    private fun resolveTvRoomFromArgs(context: Context, args: JSONObject, extraHint: String = ""): TvRoom {
        val rawRoom = args.optString("room")
            .ifBlank { args.optString("tvRoom") }
            .ifBlank { args.optString("target") }
            .trim()
        val combined = "$rawRoom $extraHint".lowercase(Locale.UK)
        if (combined.contains("bedroom") || combined.contains("firestick") || combined.contains("fire stick") || combined.contains("fire tv")) {
            return TvRoom.BEDROOM
        }
        if (combined.contains("living") || combined.contains("lounge") || combined.contains("tcl")) {
            return TvRoom.LIVING_ROOM
        }
        return loadSelectedTvRoom(context.applicationContext)
    }

    private suspend fun handleTvLaunchApp(context: Context, args: JSONObject): GeminiToolResult {
        val requestedName = args.optString("appName")
            .ifBlank { args.optString("app_name") }
            .ifBlank { args.optString("app") }
            .trim()
        if (requestedName.isBlank()) {
            return failure(
                "Please tell me which streaming app to launch on the TV (e.g. Netflix, BBC iPlayer, YouTube, ITVX, discovery+)."
            )
        }

        val targetRoom = resolveTvRoomFromArgs(context, args, requestedName)
        val cleanedAppName = BrianVoiceCommandRouter.canonicalizeTvRoomMentions(requestedName)
            .replace(Regex("""(?i)\s+on\s+(?:the\s+)?tv$"""), "")
            .trim()
            .ifBlank { requestedName }

        val app = findMatchingTvApp(cleanedAppName)
            ?: return failure(
                "I couldn't find a TV app matching '$requestedName'. Supported TV apps: ${TV_LAUNCHABLE_APP_NAMES.joinToString()}."
            )

        if (app.phoneOnly || app.deepLink.isNullOrBlank()) {
            return failure("${app.label} is only available on this phone, not as a TV app launch.")
        }

        val appContext = context.applicationContext
        val roomName = if (targetRoom == TvRoom.BEDROOM) "Bedroom Fire TV" else targetRoom.displayName
        val result = if (targetRoom == TvRoom.BEDROOM) {
            FireTvAdbClient.launchApp(
                context = appContext,
                appNameOrPackage = app.label,
                ensureAwake = true,
            )
        } else {
            TvRemoteManager.launchOnTv(
                context = appContext,
                uri = app.deepLink,
                appLabel = app.label,
                ensureAwake = true,
            )
        }
        return result.fold(
            onSuccess = {
                success(
                    "Launched ${app.label} on $roomName",
                    JSONObject()
                        .put("appName", app.label)
                        .put("tvRoom", roomName)
                        .put("uri", app.deepLink),
                )
            },
            onFailure = { err ->
                failure(err.message ?: "Failed to launch ${app.label} on $roomName.")
            },
        )
    }

    private suspend fun handleTvControl(context: Context, args: JSONObject): GeminiToolResult {
        val rawAction = args.optString("action").trim()
        val action = parseTvControlAction(rawAction)
            ?: return failure(
                "Unknown TV action '$rawAction'. Supported actions: ${TV_CONTROL_ACTIONS.joinToString()}."
            )

        val steps = parseTvControlSteps(args)
        val appContext = context.applicationContext
        val targetRoom = resolveTvRoomFromArgs(context, args, rawAction)
        val roomName = if (targetRoom == TvRoom.BEDROOM) "Bedroom Fire TV" else targetRoom.displayName

        val outcome: Result<String> = if (targetRoom == TvRoom.BEDROOM) {
            when (action) {
                "power_on" -> FireTvAdbClient.sendPower(appContext, turnOn = true)
                "power_off" -> FireTvAdbClient.sendPower(appContext, turnOn = false)
                "power" -> FireTvAdbClient.togglePower(appContext)
                "volume_up" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_VOLUME_UP, steps, "Volume Up", gapMs = 80L)
                "volume_down" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_VOLUME_DOWN, steps, "Volume Down", gapMs = 80L)
                "mute" -> FireTvAdbClient.sendKeyEvent(appContext, FireTvAdbClient.KEYCODE_VOLUME_MUTE, "Mute")
                "play_pause" -> FireTvAdbClient.sendKeyEvent(appContext, FireTvAdbClient.KEYCODE_MEDIA_PLAY_PAUSE, "Play/Pause")
                "home" -> FireTvAdbClient.sendKeyEvent(appContext, FireTvAdbClient.KEYCODE_HOME, "Home")
                "back" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_BACK, steps, "Back", gapMs = 100L)
                "up" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_DPAD_UP, steps, "Up", gapMs = 90L)
                "down" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_DPAD_DOWN, steps, "Down", gapMs = 90L)
                "left" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_DPAD_LEFT, steps, "Left", gapMs = 90L)
                "right" -> FireTvAdbClient.sendKeyEvents(appContext, FireTvAdbClient.KEYCODE_DPAD_RIGHT, steps, "Right", gapMs = 90L)
                "select" -> FireTvAdbClient.sendKeyEvent(appContext, FireTvAdbClient.KEYCODE_DPAD_CENTER, "Select")
                else -> Result.failure(IllegalArgumentException("Action '$action' is not supported on Bedroom Fire TV."))
            }
        } else {
            when (action) {
                "power", "power_on", "power_off" -> TvRemoteManager.sendPowerOnTv(appContext, allowTuyaFallback = true)
                "volume_up" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.VolumeUp },
                    label = if (steps > 1) "Volume Up ×$steps" else "Volume Up",
                    gapMs = 80L,
                )
                "volume_down" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.VolumeDown },
                    label = if (steps > 1) "Volume Down ×$steps" else "Volume Down",
                    gapMs = 80L,
                )
                "mute" -> TvRemoteManager.sendKeyOnTv(appContext, AndroidTvKey.Mute, "Mute")
                "play_pause" -> TvRemoteManager.sendKeyOnTv(appContext, AndroidTvKey.MediaPlayPause, "Play/Pause")
                "home" -> TvRemoteManager.sendKeyOnTv(appContext, AndroidTvKey.Home, "Home")
                "back" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.Back },
                    label = "Back",
                    gapMs = 100L,
                )
                "up" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.DPadUp },
                    label = "Up",
                    gapMs = 90L,
                )
                "down" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.DPadDown },
                    label = "Down",
                    gapMs = 90L,
                )
                "left" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.DPadLeft },
                    label = "Left",
                    gapMs = 90L,
                )
                "right" -> TvRemoteManager.sendKeysOnTv(
                    context = appContext,
                    keys = List(steps) { AndroidTvKey.DPadRight },
                    label = "Right",
                    gapMs = 90L,
                )
                "select" -> TvRemoteManager.sendKeyOnTv(appContext, AndroidTvKey.DPadCenter, "Select")
                "guide", "live_tv" -> TvRemoteManager.openTvGuide(
                    context = appContext,
                    preloadedScenes = cachedInventory?.takeIf { it.isFresh() }?.tuyaScenes,
                )
                else -> Result.failure(IllegalArgumentException("Unsupported TV action '$action'."))
            }
        }

        return outcome.fold(
            onSuccess = {
                val stepWord = if (steps == 1) "step" else "steps"
                val statusMsg = when (action) {
                    "power" -> "Toggled power on $roomName"
                    "power_on" -> "Woke $roomName (HDMI-CEC On)"
                    "power_off" -> "Put $roomName to sleep (HDMI-CEC Off)"
                    "volume_up" -> "Raised TV volume by $steps $stepWord"
                    "volume_down" -> "Lowered TV volume by $steps $stepWord"
                    "mute" -> "Toggled mute on $roomName"
                    "play_pause" -> "Toggled play/pause on $roomName"
                    "home" -> "Returned to Home screen on $roomName"
                    "back" -> if (steps > 1) "Pressed Back $steps times on $roomName" else "Pressed Back on $roomName"
                    "up", "down", "left", "right" -> {
                        val dir = action.replaceFirstChar { it.uppercaseChar() }
                        if (steps > 1) "Moved $dir $steps times on $roomName" else "Moved $dir on $roomName"
                    }
                    "select" -> "Pressed Select on $roomName"
                    "guide" -> "Opened the TV guide on $roomName"
                    "live_tv" -> "Switched to Live TV on $roomName"
                    else -> "Sent $action to $roomName"
                }
                success(
                    statusMsg,
                    JSONObject()
                        .put("action", action)
                        .put("steps", steps)
                        .put("tvRoom", roomName),
                )
            },
            onFailure = { err ->
                failure(err.message ?: "Failed to send TV action '$action' to $roomName.")
            },
        )
    }

    private fun handleAddShoppingItem(context: Context, args: JSONObject): GeminiToolResult {
        val rawItem = args.optString("item").trim()
        if (rawItem.isBlank()) {
            return failure("Please tell me what item to add to your shopping list.")
        }
        val listArg = args.optString("list").trim().lowercase(Locale.UK)
        val isGeneral = listArg == "general"
        val storageKey = if (isGeneral) "general_shopping" else "food_shopping"
        val listLabel = if (isGeneral) "General Shop List" else "Food Shop List"

        val itemsToAdd = rawItem
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (itemsToAdd.isEmpty()) {
            return failure("Please specify an item to add to your shopping list.")
        }

        val appContext = context.applicationContext
        val existing = loadChecklist(appContext, storageKey).toMutableList()
        val baseId = System.nanoTime()
        itemsToAdd.forEachIndexed { idx, text ->
            existing.add(
                ChecklistItem(
                    id = baseId + idx,
                    text = text,
                    isPartDone = false,
                    isDone = false,
                )
            )
        }
        saveChecklist(appContext, storageKey, existing)

        val summary = if (itemsToAdd.size == 1) {
            "Added ${itemsToAdd.first()} to $listLabel"
        } else {
            "Added ${itemsToAdd.joinToString(", ")} to $listLabel"
        }
        return success(
            summary,
            JSONObject()
                .put("item", rawItem)
                .put("list", listLabel)
                .put("count", itemsToAdd.size),
        )
    }

    private fun handleAddScheduleItem(context: Context, args: JSONObject): GeminiToolResult {
        val title = args.optString("title").trim()
        val dateTime = args.optString("dateTime")
            .ifBlank { args.optString("date_time") }
            .ifBlank { args.optString("when") }
            .trim()
        if (title.isBlank()) {
            return failure("Please tell me the title of the reminder or event to add to your Schedule.")
        }

        val appContext = context.applicationContext
        val whenLabel = dateTime.ifBlank { "Today" }
        val existingAppointments = loadSavedAppointments(appContext).toMutableList()
        existingAppointments.add(
            0,
            SavedAppointment(
                id = System.nanoTime(),
                title = title,
                whenText = whenLabel,
            )
        )
        saveSavedAppointments(appContext, existingAppointments)

        // Also mirror today-dated reminders into Schedule -> To-Do Today so they show in daily tasks.
        val lowerWhen = whenLabel.lowercase(Locale.UK)
        val todayIso = LocalDate.now().toString()
        if (lowerWhen.contains("today") || lowerWhen.contains(todayIso) || dateTime.isBlank()) {
            val todayList = loadChecklist(appContext, "work_today").toMutableList()
            val taskText = if (dateTime.isNotBlank() && !lowerWhen.equals("today")) {
                "$title ($dateTime)"
            } else {
                title
            }
            todayList.add(
                ChecklistItem(
                    id = System.nanoTime() + 1L,
                    text = taskText,
                    dueDate = todayIso,
                )
            )
            saveChecklist(appContext, "work_today", todayList)
        }

        val summary = "Added '$title' ($whenLabel) to your Schedule"
        return success(
            summary,
            JSONObject()
                .put("title", title)
                .put("dateTime", whenLabel),
        )
    }

    private suspend fun handleRunMacro(context: Context, args: JSONObject): GeminiToolResult {
        val macroName = args.optString("macroName")
            .ifBlank { args.optString("macro_name") }
            .ifBlank { args.optString("macro") }
            .trim()
        if (macroName.isBlank()) {
            return failure("Please specify which macro to run: 'cinema' or 'goodnight'.")
        }
        val result = MacroRunner.runMacroByName(context.applicationContext, macroName)
        return if (result.success) {
            success(
                result.summary,
                JSONObject().put("macroName", result.macro.key),
            )
        } else {
            failure(result.summary)
        }
    }

    // ---- Pure helpers (tested on JVM without Android framework stubs) ----

    internal fun findMatchingTvApp(rawName: String): TvAppEntry? {
        val norm = normalizeTvQuery(rawName)
        if (norm.isEmpty()) return null

        // 1. Exact label or alias match
        SUPPORTED_TV_APPS.firstOrNull { entry ->
            normalizeTvQuery(entry.label) == norm ||
                entry.aliases.any { normalizeTvQuery(it) == norm }
        }?.let { return it }

        // 2. Containment match (prefer closest length match, avoiding single-char false hits like "5")
        val candidates = SUPPORTED_TV_APPS.mapNotNull { entry ->
            val keys = (listOf(entry.label) + entry.aliases)
                .map(::normalizeTvQuery)
                .filter { it.length >= 2 }
            val bestDelta = keys.mapNotNull { key ->
                if (key.contains(norm) || norm.contains(key)) abs(key.length - norm.length) else null
            }.minOrNull()
            bestDelta?.let { entry to it }
        }
        return candidates.minByOrNull { it.second }?.first
    }

    private fun normalizeTvQuery(raw: String): String = raw
        .trim()
        .lowercase(Locale.UK)
        .replace("+", " plus ")
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    internal fun parseTvControlAction(raw: String): String? {
        val norm = raw.trim().lowercase(Locale.UK)
            .replace('-', '_')
            .replace(Regex("\\s+"), "_")
        return when (norm) {
            "power", "tv_power", "power_toggle", "turn_off", "turn_on", "sleep" -> "power"
            "power_on", "wake", "wakeup", "wake_up" -> "power_on"
            "power_off", "standby" -> "power_off"
            "volume_up", "vol_up", "louder", "increase_volume" -> "volume_up"
            "volume_down", "vol_down", "quieter", "decrease_volume", "lower_volume" -> "volume_down"
            "mute", "unmute", "toggle_mute" -> "mute"
            "play_pause", "play", "pause", "media_play_pause", "resume" -> "play_pause"
            "home", "home_screen" -> "home"
            "back", "return" -> "back"
            "up", "dpad_up" -> "up"
            "down", "dpad_down" -> "down"
            "left", "dpad_left" -> "left"
            "right", "dpad_right" -> "right"
            "select", "ok", "enter", "confirm", "dpad_center" -> "select"
            "guide", "tv_guide", "epg", "open_guide", "show_guide", "program_guide", "programme_guide", "whats_on" -> "guide"
            "live_tv", "livetv", "tv", "watch_tv", "broadcast_tv" -> "live_tv"
            else -> null
        }
    }

    internal fun parseTvControlSteps(args: JSONObject): Int {
        if (!args.has("steps") || args.isNull("steps")) return 1
        val raw = args.opt("steps")
        val value = when (raw) {
            is Number -> raw.toDouble().roundToInt()
            is String -> raw.trim().toDoubleOrNull()?.roundToInt()
            else -> null
        } ?: 1
        return value.coerceIn(1, 20)
    }

    internal fun parseOptionalBrightness(args: JSONObject): Int? {
        if (!args.has("brightness") || args.isNull("brightness")) return null
        val raw = args.opt("brightness")
        val value = when (raw) {
            is Number -> raw.toDouble().roundToInt()
            is String -> raw.trim().removeSuffix("%").trim().toDoubleOrNull()?.roundToInt()
            else -> null
        } ?: return null
        return value.coerceIn(1, 100)
    }

    /**
     * Parses a spoken colour name (e.g. "blue", "warm white", "purple", "daylight")
     * or hex code (e.g. "#FF5500", "00BFFF", "#F0A") into a [ParsedBulbColor].
     */
    internal fun parseBulbColor(rawColor: String): ParsedBulbColor? {
        val trimmed = rawColor.trim()
        if (trimmed.isEmpty()) return null

        // 1. Hex code (#RGB, #RRGGBB, or bare RRGGBB)
        parseHexColor(trimmed)?.let { return it }

        // 2. Normalize named colour
        val norm = trimmed.lowercase(Locale.UK)
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

        if (norm in setOf("keep", "same", "unchanged", "current", "current color", "current colour", "brightness")) {
            return ParsedBulbColor.KeepCurrentColor
        }

        // 3. White / colour-temperature names
        return when (norm) {
            "warm white", "warm", "soft white", "cosy", "cozy", "candle", "candlelight", "warm glow" ->
                ParsedBulbColor.WhiteTemp("warm white", 15)
            "white", "neutral white", "natural white", "pure white", "normal white" ->
                ParsedBulbColor.WhiteTemp("white", 50)
            "cool white", "cool", "cold white", "daylight", "bright white", "crisp white" ->
                ParsedBulbColor.WhiteTemp("cool white", 95)

            // 4. Named RGB/HSV colours
            "red", "crimson", "scarlet", "ruby" -> ParsedBulbColor.Hsv(norm, hue = 0, saturation = 1000)
            "coral", "salmon" -> ParsedBulbColor.Hsv(norm, hue = 14, saturation = 820)
            "orange", "tangerine" -> ParsedBulbColor.Hsv(norm, hue = 25, saturation = 1000)
            "amber", "sunset" -> ParsedBulbColor.Hsv(norm, hue = 35, saturation = 1000)
            "peach" -> ParsedBulbColor.Hsv(norm, hue = 28, saturation = 620)
            "gold", "golden" -> ParsedBulbColor.Hsv(norm, hue = 45, saturation = 950)
            "yellow" -> ParsedBulbColor.Hsv(norm, hue = 55, saturation = 1000)
            "lime", "chartreuse" -> ParsedBulbColor.Hsv(norm, hue = 85, saturation = 1000)
            "green", "emerald", "forest green" -> ParsedBulbColor.Hsv(norm, hue = 120, saturation = 1000)
            "mint" -> ParsedBulbColor.Hsv(norm, hue = 148, saturation = 680)
            "teal" -> ParsedBulbColor.Hsv(norm, hue = 175, saturation = 950)
            "cyan", "aqua" -> ParsedBulbColor.Hsv(norm, hue = 185, saturation = 1000)
            "turquoise" -> ParsedBulbColor.Hsv(norm, hue = 178, saturation = 850)
            "sky blue", "light blue", "ice blue" -> ParsedBulbColor.Hsv(norm, hue = 205, saturation = 750)
            "blue", "royal blue", "deep blue", "navy", "cobalt" -> ParsedBulbColor.Hsv(norm, hue = 240, saturation = 1000)
            "indigo" -> ParsedBulbColor.Hsv(norm, hue = 262, saturation = 1000)
            "purple", "violet" -> ParsedBulbColor.Hsv(norm, hue = 280, saturation = 1000)
            "lavender", "lilac" -> ParsedBulbColor.Hsv(norm, hue = 275, saturation = 550)
            "magenta", "fuchsia" -> ParsedBulbColor.Hsv(norm, hue = 305, saturation = 1000)
            "pink", "hot pink", "rose" -> ParsedBulbColor.Hsv(norm, hue = 330, saturation = 900)
            "light pink", "soft pink" -> ParsedBulbColor.Hsv(norm, hue = 335, saturation = 550)
            else -> null
        }
    }

    private fun parseHexColor(raw: String): ParsedBulbColor.Hsv? {
        val hex = when {
            raw.startsWith("#") -> raw.drop(1)
            raw.length == 6 && raw.all { it.isHexDigit() } -> raw
            else -> return null
        }
        val expanded = when {
            hex.length == 3 && hex.all { it.isHexDigit() } ->
                buildString(6) { hex.forEach { ch -> append(ch); append(ch) } }
            hex.length == 6 && hex.all { it.isHexDigit() } -> hex
            else -> return null
        }

        val r = expanded.substring(0, 2).toInt(16) / 255.0
        val g = expanded.substring(2, 4).toInt(16) / 255.0
        val b = expanded.substring(4, 6).toInt(16) / 255.0

        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin

        val hueDeg = when {
            delta == 0.0 -> 0.0
            cMax == r -> 60.0 * (((g - b) / delta) % 6.0)
            cMax == g -> 60.0 * (((b - r) / delta) + 2.0)
            else -> 60.0 * (((r - g) / delta) + 4.0)
        }.let { h -> if (h < 0.0) h + 360.0 else h }

        val sat = if (cMax == 0.0) 0.0 else delta / cMax
        val vPct = (cMax * 100.0).roundToInt().coerceIn(1, 100)

        return ParsedBulbColor.Hsv(
            displayLabel = "#${expanded.uppercase(Locale.UK)}",
            hue = hueDeg.roundToInt().coerceIn(0, 360),
            saturation = (sat * 1000.0).roundToInt().coerceIn(0, 1000),
            impliedBrightnessPercent = vPct,
        )
    }

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    internal fun parseSpotlightPreset(raw: String): SpotlightPreset? {
        val norm = raw.trim().lowercase(Locale.UK)
            .replace('-', '_')
            .replace(' ', '_')
        return when (norm) {
            "red" -> SpotlightPreset.RED
            "blue" -> SpotlightPreset.BLUE
            "green" -> SpotlightPreset.GREEN
            "warm_white", "warmwhite", "warm", "white", "on" -> SpotlightPreset.WARM_WHITE
            "off" -> SpotlightPreset.OFF
            else -> null
        }
    }

    internal fun isAutoSyncPreset(raw: String): Boolean {
        val norm = raw.trim().lowercase(Locale.UK).replace('-', '_').replace(' ', '_')
        return norm in setOf("auto_sync", "autosync", "auto", "sync", "sync_all", "discover")
    }

    internal fun isSpotlightTarget(target: String): Boolean {
        val norm = target.trim().lowercase(Locale.UK)
        return norm == "spots" ||
            norm == "spot" ||
            norm == "spotlights" ||
            norm == "spotlight" ||
            norm == "ir spotlights" ||
            norm == "ir spots" ||
            norm.contains("spotlight")
    }

    internal fun isAllLightsTarget(target: String): Boolean {
        val norm = target.trim().lowercase(Locale.UK)
        return norm in setOf("all", "all lights", "lights", "everything", "all lamps", "every light")
    }

    internal fun findMatchingSavedScene(
        query: String,
        scenes: List<SavedLightingScene>,
    ): SavedLightingScene? {
        val cleaned = query.trim().lowercase(Locale.UK)
        if (cleaned.isEmpty() || scenes.isEmpty()) return null

        // 1. Exact case-insensitive match
        scenes.firstOrNull { it.name.trim().lowercase(Locale.UK) == cleaned }?.let { return it }

        val normQuery = cleaned.replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        if (normQuery.isEmpty()) return null

        // 2. Normalized exact match
        scenes.firstOrNull { scene ->
            val normCand = scene.name.lowercase(Locale.UK)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            normCand == normQuery
        }?.let { return it }

        // 3. Closest substring containment match (prefer smallest length delta)
        val containmentMatches = scenes.mapNotNull { scene ->
            val normCand = scene.name.lowercase(Locale.UK)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (normCand.isNotEmpty() && (normCand.contains(normQuery) || normQuery.contains(normCand))) {
                scene to abs(normCand.length - normQuery.length)
            } else {
                null
            }
        }
        containmentMatches.minByOrNull { it.second }?.let { return it.first }

        // 4. Closest token overlap match
        val queryTokens = normQuery.split(" ").filter { it.isNotBlank() }.toSet()
        if (queryTokens.isEmpty()) return null
        return scenes.mapNotNull { scene ->
            val candTokens = scene.name.lowercase(Locale.UK)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(" ")
                .filter { it.isNotBlank() }
                .toSet()
            if (candTokens.isEmpty()) return@mapNotNull null
            val common = queryTokens.intersect(candTokens).size
            if (common == 0) return@mapNotNull null
            val score = (2.0 * common) / (queryTokens.size + candTokens.size)
            if (score >= 0.5) scene to score else null
        }.maxByOrNull { it.second }?.first
    }

    private fun success(message: String, extra: JSONObject = JSONObject()): GeminiToolResult {
        extra.put("ok", true)
        extra.put("status", message)
        extra.put("message", message)
        return GeminiToolResult(ok = true, message = message, payload = extra)
    }

    private fun failure(message: String): GeminiToolResult {
        val obj = JSONObject()
            .put("ok", false)
            .put("status", message)
            .put("message", message)
        return GeminiToolResult(ok = false, message = message, payload = obj)
    }
}
