package com.example.aibutlerbrian.voice

import android.content.Context
import android.util.Log
import com.example.aibutlerbrian.home.GoogleHomeController
import com.example.aibutlerbrian.home.HomeCommandResult
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SavedLightingScene
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class GeminiToolResult(
    val ok: Boolean,
    val message: String,
    val payload: JSONObject,
)

/**
 * Gemini Live API function calling declarations and execution handlers for Brian.
 *
 * Exposed tools:
 * - [TOOL_TOGGLE_LIGHTS]: Toggle all lights, named Tuya/Lepro+/Google Home lights, or IR Spotlights.
 * - [TOOL_SAVE_TUYA_SCENE_ID]: Save/map a Tuya Tap-to-Run Scene ID (or auto-sync from Tuya Cloud) for Spotlight presets.
 * - [TOOL_TRIGGER_LIGHTING_SNAPSHOT]: Capture live smart bulbs + IR spotlight shadow state and save a reusable scene.
 * - [TOOL_ACTIVATE_LIGHTING_SCENE]: Activate a saved Lighting Snapshot scene or built-in scene (goodnight, evening, films).
 * - [TOOL_CONTROL_HOME_DEVICE]: General smart-home / TV control catch-all (TV power, channels, volume, apps, routines).
 */
object GeminiLiveTools {
    private const val TAG = "BrianGeminiTools"

    const val TOOL_TOGGLE_LIGHTS = "toggle_lights"
    const val TOOL_SAVE_TUYA_SCENE_ID = "save_tuya_scene_id"
    const val TOOL_TRIGGER_LIGHTING_SNAPSHOT = "trigger_lighting_snapshot"
    const val TOOL_ACTIVATE_LIGHTING_SCENE = "activate_lighting_scene"
    const val TOOL_CONTROL_HOME_DEVICE = "control_home_device"

    private val tuyaClient by lazy { TuyaCloudClient() }

    fun buildSystemPrompt(): String =
        "You are Brian, Ed's calm, witty British personal butler and smart-home assistant. " +
            "Keep spoken answers concise and natural. " +
            "You have live smart-home tools — always invoke the matching tool instead of pretending to do an action: " +
            "1) Use toggle_lights to turn all lights on/off, toggle any named light or group (e.g. big lamp, little lamp, bedside light, brothers, minisaurus), or set the IR spotlights to red, blue, green, warm white, or off. " +
            "2) Use save_tuya_scene_id when Ed asks to save, map, or link a Tuya Tap-to-Run Scene ID to a spotlight colour (red, blue, green, warm_white, off), or to auto-sync Tuya spotlight scenes. " +
            "3) Use trigger_lighting_snapshot when Ed asks to snapshot, capture, or save the current lights as a lighting scene. " +
            "4) Use activate_lighting_scene when Ed asks to activate a saved lighting scene or built-in scene (goodnight, evening, films, cinema mode). " +
            "5) Use control_home_device for TV controls (power, channels, volume, mute, navigation, opening apps like Discovery+ or Netflix) or other home commands. " +
            "Ask for clarification if a required name or Scene ID is missing or ambiguous. " +
            "Never operate locks, alarms, cooking, or safety equipment. " +
            "Wait for every tool result and report successes, offline bulbs, or errors honestly."

    fun buildToolDeclarations(): JSONArray = JSONArray()
        .put(
            JSONObject()
                .put("name", TOOL_TOGGLE_LIGHTS)
                .put(
                    "description",
                    "Turn all lights on/off, toggle an individual Tuya/Lepro+ smart light or group by name, or control the Tuya IR Spotlights.",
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
                                            "Use 'all' for all lights, 'spotlights' or 'spots' for the IR spotlights, or a light/group name like 'big lamp', 'little lamp', 'bedside light', 'brothers', or 'minisaurus'.",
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
                                            "Optional IR spotlight colour preset when controlling spotlights: 'red', 'blue', 'green', 'warm_white', or 'off'.",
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
                .put("name", TOOL_ACTIVATE_LIGHTING_SCENE)
                .put(
                    "description",
                    "Activate a saved Lighting Snapshot scene from the Lighting screen (applying smart bulb states and the saved Tuya Tap-to-Run Spotlight Scene ID) or a built-in scene such as goodnight, evening, films, or cinema mode.",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put(
                                "scene_name",
                                JSONObject()
                                    .put("type", "STRING")
                                    .put(
                                        "description",
                                        "Name of the saved lighting scene or built-in scene (e.g. 'Cosy Evening', 'Goodnight', 'Evening', 'Films', 'Cinema Mode').",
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

    fun statusLabelForTool(toolName: String): String = when (toolName) {
        TOOL_TOGGLE_LIGHTS -> "Controlling lights…"
        TOOL_SAVE_TUYA_SCENE_ID -> "Saving Tuya Scene ID…"
        TOOL_TRIGGER_LIGHTING_SNAPSHOT -> "Capturing Lighting Snapshot…"
        TOOL_ACTIVATE_LIGHTING_SCENE -> "Activating lighting scene…"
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
                    TOOL_TOGGLE_LIGHTS -> handleToggleLights(context, args)
                    TOOL_SAVE_TUYA_SCENE_ID -> handleSaveTuyaSceneId(context, args)
                    TOOL_TRIGGER_LIGHTING_SNAPSHOT -> handleTriggerLightingSnapshot(context, args)
                    TOOL_ACTIVATE_LIGHTING_SCENE -> handleActivateLightingScene(context, args)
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

    private suspend fun handleToggleLights(context: Context, args: JSONObject): GeminiToolResult {
        val target = args.optString("target").trim()
        if (target.isBlank()) {
            return failure("A target light name, 'all', or 'spotlights' is required.")
        }
        val turnOn = args.optBoolean("turn_on", true)
        val spotlightColor = args.optString("spotlight_color").trim()

        // 1. Tuya IR Spotlights (fires mapped Tap-to-Run Scene ID + saves local shadow state)
        if (isSpotlightTarget(target) || spotlightColor.isNotBlank()) {
            val preset = when {
                !turnOn && spotlightColor.isBlank() -> SpotlightPreset.OFF
                spotlightColor.isNotBlank() -> parseSpotlightPreset(spotlightColor)
                    ?: return failure(
                        "Unknown spotlight colour '$spotlightColor'. Supported presets are red, blue, green, warm_white, and off."
                    )
                else -> SpotlightPreset.WARM_WHITE
            }
            val result = LightingSceneStore.triggerSpotlightPreset(context, preset)
            return result.fold(
                onSuccess = { msg ->
                    success(
                        msg,
                        JSONObject()
                            .put("target", "spotlights")
                            .put("preset", preset.key)
                            .put("shadow_label", preset.label),
                    )
                },
                onFailure = { err ->
                    failure(err.message ?: "Could not trigger spotlights preset '${preset.label}'.")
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

        // Try fetching Tuya scenes if we need to resolve a scene name -> ID or auto-fill Home ID
        val needsSceneLookup = resolvedSceneId.isBlank() && resolvedSceneName.isNotBlank()
        val needsHomeIdLookup = resolvedHomeId.isBlank()
        if (needsSceneLookup || needsHomeIdLookup) {
            // Check existing local mappings first for Home ID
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
        val sceneName = args.optString("scene_name").trim()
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
        val sceneName = args.optString("scene_name").trim()
        if (sceneName.isBlank()) {
            return failure("Please specify which lighting scene to activate.")
        }

        // 1. Check user's saved Lighting Snapshot scenes first
        val matchedSaved = findMatchingSavedScene(sceneName, LightingSceneStore.scenes.value)
        if (matchedSaved != null) {
            val outcome = LightingSceneStore.activateScene(context, matchedSaved)
            return if (outcome.success) {
                success(
                    outcome.summary,
                    JSONObject()
                        .put("scene_id", outcome.sceneId)
                        .put("scene_name", outcome.sceneName)
                        .put("bulbs_in_scene", matchedSaved.bulbs.size)
                        .put("spotlight_triggered", outcome.spotlightTriggered),
                )
            } else {
                failure(outcome.summary)
            }
        }

        // 2. Fall back to built-in Brian voice scenes (goodnight, evening, films, cinema mode)
        val routed = BrianVoiceCommandRouter.route(context, sceneName)
        if (routed != null) {
            return if (routed.success) {
                success(routed.message, JSONObject().put("scene_name", sceneName))
            } else {
                failure(routed.message)
            }
        }

        val availableNames = LightingSceneStore.scenes.value.map { it.name }
        val availableHint = if (availableNames.isNotEmpty()) {
            " Saved scenes: ${availableNames.joinToString()}."
        } else {
            " Built-in scenes: Goodnight, Evening, Films, Cinema Mode."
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

    // ---- Pure helpers (tested on JVM without Android framework stubs) ----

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
        scenes.firstOrNull { it.name.trim().lowercase(Locale.UK) == cleaned }?.let { return it }
        return scenes.firstOrNull {
            val candidate = it.name.trim().lowercase(Locale.UK)
            candidate.contains(cleaned) || cleaned.contains(candidate)
        }
    }

    private fun success(message: String, extra: JSONObject = JSONObject()): GeminiToolResult {
        extra.put("ok", true)
        extra.put("message", message)
        return GeminiToolResult(ok = true, message = message, payload = extra)
    }

    private fun failure(message: String): GeminiToolResult {
        val obj = JSONObject()
            .put("ok", false)
            .put("message", message)
        return GeminiToolResult(ok = false, message = message, payload = obj)
    }
}
