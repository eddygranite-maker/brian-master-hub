package com.example.aibutlerbrian.widget

import android.content.Context
import androidx.core.content.edit
import com.example.aibutlerbrian.androidtv.AdbMouseClient
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPresetLightTarget
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.ui.DEFAULT_LIVING_ROOM_IP
import com.example.aibutlerbrian.ui.TV_PREFS_NAME
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Command execution backend for the "AI Brian Basics" home-screen widget.
 *
 * Strictly locked to:
 * - Tuya Cloud (`Big Lamp` switch_led + `spots on` / `spots off` Tap-to-Run scenes)
 * - Living Room TCL TV over ADB (reads Living Room IP & ADB port directly from SharedPreferences,
 *   ignoring the active Cinema tab room toggle and never routing to Bedroom Fire Stick).
 */
object BasicsWidgetCommandExecutor {
    private const val WIDGET_CACHE_PREFS = "ai_brian_basics_widget_cache"
    private const val KEY_BIG_LAMP_DEVICE_ID = "big_lamp_device_id"
    private const val KEY_LIVING_ROOM_TV_IP = "living_room_tv_ip"
    private const val KEY_LIVING_ROOM_ADB_PORT = "living_room_tv_adb_port"

    const val DEFAULT_LIVING_ROOM_ADB_PORT = AdbMouseClient.DEFAULT_ADB_PORT
    const val COMMAND_TIMEOUT_MS = 12_000L

    // Android TV / TCL ADB KeyCodes
    const val KEYCODE_HOME = 3
    const val KEYCODE_BACK = 4
    const val KEYCODE_0 = 7
    const val KEYCODE_1 = 8
    const val KEYCODE_2 = 9
    const val KEYCODE_3 = 10
    const val KEYCODE_4 = 11
    const val KEYCODE_5 = 12
    const val KEYCODE_6 = 13
    const val KEYCODE_7 = 14
    const val KEYCODE_8 = 15
    const val KEYCODE_9 = 16
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_DPAD_CENTER = 23
    const val KEYCODE_VOLUME_UP = 24
    const val KEYCODE_VOLUME_DOWN = 25
    const val KEYCODE_VOLUME_MUTE = 164
    const val KEYCODE_GUIDE = 172

    const val TCL_TV_PACKAGE = "com.tcl.tv"
    const val CMD_CHECK_FOREGROUND = "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"
    const val CMD_TCL_EPG_START = "am start -a android.intent.action.VIEW -d app://com.tcl.tv/epg"
    const val TCL_EPG_DOUBLE_START_DELAY_MS = 400L

    private val tuyaClient by lazy { TuyaCloudClient() }

    private var cachedEndpoint: Pair<String, Int>? = null
    private var cachedLivingRoomClient: AdbMouseClient? = null

    /**
     * Reads the Living Room TCL TV IP and ADB port directly from SharedPreferences,
     * completely independent of whichever room is selected in the Cinema tab.
     */
    fun loadLivingRoomAdbEndpoint(context: Context): Pair<String, Int> {
        val sp = context.applicationContext.getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        val host = sp.getString(KEY_LIVING_ROOM_TV_IP, DEFAULT_LIVING_ROOM_IP)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_LIVING_ROOM_IP
        val port = sp.getInt(KEY_LIVING_ROOM_ADB_PORT, DEFAULT_LIVING_ROOM_ADB_PORT)
            .takeIf { it in 1..65535 }
            ?: DEFAULT_LIVING_ROOM_ADB_PORT
        return host to port
    }

    @Synchronized
    private fun getOrCreateLivingRoomClient(context: Context): AdbMouseClient {
        val endpoint = loadLivingRoomAdbEndpoint(context)
        val existing = cachedLivingRoomClient
        if (existing != null && cachedEndpoint == endpoint) {
            return existing
        }
        existing?.disconnectAsync()
        val created = AdbMouseClient(
            context = context.applicationContext,
            host = endpoint.first,
            port = endpoint.second,
        )
        cachedEndpoint = endpoint
        cachedLivingRoomClient = created
        return created
    }

    internal fun buildKeyEventCommand(keyCode: Int): String = "input keyevent $keyCode"

    internal fun isTclTvInForeground(dumpsysOutput: String): Boolean =
        dumpsysOutput.lowercase(Locale.UK).contains(TCL_TV_PACKAGE)

    internal fun isTclTvEpgOpen(dumpsysOutput: String): Boolean {
        val lower = dumpsysOutput.lowercase(Locale.UK)
        return lower.contains(TCL_TV_PACKAGE) &&
            (lower.contains("epg") || lower.contains("guide"))
    }

    internal fun findBigLampDevice(devices: List<TuyaDevice>): TuyaDevice? {
        val smartLights = devices.filter { it.isControllableLight && !it.usesInfraredApi && !it.isIrLightDevice }
        smartLights.firstOrNull {
            MacroRunner.matchesCinemaPresetTarget(it.name) == CinemaPresetLightTarget.BIG
        }?.let { return it }
        return smartLights.firstOrNull { dev ->
            val lower = dev.name.trim().lowercase(Locale.UK)
            lower == "big lamp" || lower.contains("big lamp") || lower == "big"
        }
    }

    internal fun formatShortError(error: Throwable?, fallback: String): String {
        val raw = error?.message?.trim().orEmpty()
        val cleaned = raw
            .replace(Regex("\\s+"), " ")
            .removePrefix("java.io.IOException:")
            .removePrefix("java.net.ConnectException:")
            .removePrefix("java.net.SocketTimeoutException:")
            .trim()
        val chosen = cleaned.ifBlank { fallback }
        return if (chosen.length > 56) chosen.take(55).trimEnd() + "…" else chosen
    }

    suspend fun executeAction(
        context: Context,
        actionType: String,
        keyCode: Int = -1,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            withTimeout(COMMAND_TIMEOUT_MS) {
                when (actionType) {
                    ACTION_BIG_LAMP_ON -> setBigLampPower(context, turnOn = true)
                    ACTION_BIG_LAMP_OFF -> setBigLampPower(context, turnOn = false)
                    ACTION_SPOTS_ON -> setSpotsPower(context, turnOn = true)
                    ACTION_SPOTS_OFF -> setSpotsPower(context, turnOn = false)
                    ACTION_TCL_KEYEVENT -> {
                        if (keyCode <= 0) {
                            Result.failure(IllegalArgumentException("Missing TV keycode"))
                        } else {
                            sendLivingRoomKeyEvent(context, keyCode)
                        }
                    }
                    ACTION_TCL_TV_GUIDE -> sendLivingRoomTvGuide(context)
                    else -> Result.failure(IllegalArgumentException("Unknown widget action"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private suspend fun setBigLampPower(context: Context, turnOn: Boolean): Result<String> {
        val appContext = context.applicationContext
        val creds = TuyaPrefs.loadCredentials(appContext)
        if (!creds.isConfigured) {
            return Result.failure(IllegalStateException("Tuya credentials not configured"))
        }

        val cachePrefs = appContext.getSharedPreferences(WIDGET_CACHE_PREFS, Context.MODE_PRIVATE)
        val cachedId = cachePrefs.getString(KEY_BIG_LAMP_DEVICE_ID, null)?.trim().orEmpty()

        if (cachedId.isNotEmpty()) {
            val quickAttempt = runCatching {
                tuyaClient.setDevicePower(
                    credentials = creds,
                    deviceId = cachedId,
                    switchCode = "switch_led",
                    isOn = turnOn,
                )
            }
            if (quickAttempt.isSuccess) {
                return Result.success(if (turnOn) "Big Lamp ON" else "Big Lamp OFF")
            }
            // Cached ID may be stale; fall through to re-discover
            cachePrefs.edit { remove(KEY_BIG_LAMP_DEVICE_ID) }
        }

        val devices = try {
            tuyaClient.getUserDevices(
                credentials = creds,
                refreshStatuses = false,
                fetchFunctions = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return Result.failure(e)
        }

        val bigLamp = findBigLampDevice(devices)
            ?: return Result.failure(IllegalStateException("Big Lamp not found in Tuya"))

        cachePrefs.edit { putString(KEY_BIG_LAMP_DEVICE_ID, bigLamp.id) }

        return runCatching {
            tuyaClient.setDevicePower(
                credentials = creds,
                deviceId = bigLamp.id,
                switchCode = "switch_led",
                isOn = turnOn,
            )
            if (turnOn) "Big Lamp ON" else "Big Lamp OFF"
        }
    }

    private suspend fun setSpotsPower(context: Context, turnOn: Boolean): Result<String> {
        val appContext = context.applicationContext
        LightingSceneStore.ensureLoaded(appContext)
        val preset = if (turnOn) SpotlightPreset.ON else SpotlightPreset.OFF
        return LightingSceneStore.triggerSpotlightPreset(
            context = appContext,
            preset = preset,
            preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
        )
    }

    private suspend fun sendLivingRoomKeyEvent(context: Context, keyCode: Int): Result<String> {
        val client = getOrCreateLivingRoomClient(context)
        return client.execShellWithOutput(buildKeyEventCommand(keyCode)).map {
            "TCL key $keyCode"
        }
    }

    /**
     * Living Room TCL TV Guide:
     * 1. Send KEYCODE_GUIDE (172) first.
     * 2. If `com.tcl.tv` is not in the foreground or the guide fails to open, run
     *    `am start -a android.intent.action.VIEW -d app://com.tcl.tv/epg`, wait ~400 ms,
     *    and send the same `am start` command a second time so `TVActivity` handles the EPG URI.
     */
    private suspend fun sendLivingRoomTvGuide(context: Context): Result<String> {
        val client = getOrCreateLivingRoomClient(context)

        val preFocus = client.execShellWithOutput(CMD_CHECK_FOREGROUND).getOrDefault("")
        val keyRes = client.execShellWithOutput(buildKeyEventCommand(KEYCODE_GUIDE))
        if (keyRes.isFailure) {
            return Result.failure(keyRes.exceptionOrNull() ?: IllegalStateException("TCL TV offline"))
        }

        val wasTclForeground = isTclTvInForeground(preFocus)
        val guideOpened = if (wasTclForeground) {
            delay(180L)
            val postFocus = client.execShellWithOutput(CMD_CHECK_FOREGROUND).getOrDefault("")
            isTclTvEpgOpen(postFocus)
        } else {
            false
        }

        if (!wasTclForeground || !guideOpened) {
            val firstStart = client.execShellWithOutput(CMD_TCL_EPG_START)
            if (firstStart.isFailure) {
                return Result.failure(firstStart.exceptionOrNull() ?: IllegalStateException("TCL TV Guide failed"))
            }
            delay(TCL_EPG_DOUBLE_START_DELAY_MS)
            val secondStart = client.execShellWithOutput(CMD_TCL_EPG_START)
            if (secondStart.isFailure) {
                return Result.failure(secondStart.exceptionOrNull() ?: IllegalStateException("TCL TV Guide failed"))
            }
        }
        return Result.success("TCL TV Guide")
    }

    const val ACTION_BIG_LAMP_ON = "big_lamp_on"
    const val ACTION_BIG_LAMP_OFF = "big_lamp_off"
    const val ACTION_SPOTS_ON = "spots_on"
    const val ACTION_SPOTS_OFF = "spots_off"
    const val ACTION_TCL_KEYEVENT = "tcl_keyevent"
    const val ACTION_TCL_TV_GUIDE = "tcl_tv_guide"
    const val ACTION_DISMISS_ERROR = "dismiss_error"
}
