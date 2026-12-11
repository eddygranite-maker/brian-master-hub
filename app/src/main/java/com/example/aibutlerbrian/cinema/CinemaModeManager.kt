package com.example.aibutlerbrian.cinema

import android.content.Context
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.ui.TvRemoteManager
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

enum class CinemaPhase {
    INACTIVE,
    ACTIVE,
    INTERMISSION
}

data class CinemaState(
    val phase: CinemaPhase = CinemaPhase.INACTIVE,
    val isRunning: Boolean = false,
    val statusLine: String = "Wake TV, kill glare lights & dim ambient bulbs.",
    val activeDimPercent: Int = CinemaSettings.DEFAULT_DIM_PERCENT
)

data class CinemaActivationResult(
    val shouldOpenStreamingScreen: Boolean,
    val summary: String
)

/**
 * Coordinates TCL TV (port 6466), Tuya IR + Wi-Fi lights, and Lepro+ bulbs
 * concurrently using supervisorScope on Dispatchers.IO so an individual device
 * error never cancels the rest of the routine.
 */
object CinemaModeManager {
    private val actionMutex = Mutex()
    private val tuyaClient = TuyaCloudClient()
    private val leproClient = LeproCloudClient()

    private val _state = MutableStateFlow(CinemaState())
    val state: StateFlow<CinemaState> = _state.asStateFlow()

    suspend fun activateCinema(context: Context): CinemaActivationResult = actionMutex.withLock {
        val appContext = context.applicationContext
        val settings = CinemaPrefs.loadSettings(appContext)
        _state.value = _state.value.copy(
            isRunning = true,
            statusLine = "Activating Cinema Mode (dim ${settings.dimPercent}%)…",
            activeDimPercent = settings.dimPercent
        )

        val responses = withContext(Dispatchers.IO) {
            supervisorScope {
                val tvDeferred = async {
                    runTvCinemaWakeAndLaunch(appContext, settings)
                }
                val tuyaDeferred = async {
                    runTuyaCinemaActivate(appContext, settings.dimPercent)
                }
                val leproDeferred = async {
                    runLeproLivingRoomBrightness(appContext, settings.dimPercent)
                }

                buildList {
                    add(tvDeferred.await())
                    addAll(tuyaDeferred.await())
                    add(leproDeferred.await())
                }.filter { it.isNotBlank() }
            }
        }

        val allResponses = responses.toMutableList()
        if (MacroPrefs.loadCinemaConfig(appContext).openLeproApp) {
            val leproLaunch = MacroRunner.launchLeproApp(context)
            allResponses.add(leproLaunch.statusMessage)
        }

        val summary = allResponses.joinToString(" • ").ifBlank { "Cinema Mode active." }
        _state.value = CinemaState(
            phase = CinemaPhase.ACTIVE,
            isRunning = false,
            statusLine = summary,
            activeDimPercent = settings.dimPercent
        )

        CinemaActivationResult(
            shouldOpenStreamingScreen = settings.autoLaunch == CinemaAutoLaunch.OPEN_STREAMING,
            summary = summary
        )
    }

    suspend fun toggleIntermission(context: Context): String = actionMutex.withLock {
        val appContext = context.applicationContext
        val settings = CinemaPrefs.loadSettings(appContext)
        val enteringIntermission = _state.value.phase != CinemaPhase.INTERMISSION
        val targetBrightness = if (enteringIntermission) {
            CinemaSettings.RESTORE_BRIGHTNESS_PERCENT
        } else {
            settings.dimPercent
        }

        _state.value = _state.value.copy(
            isRunning = true,
            statusLine = if (enteringIntermission) {
                "Pausing TV & raising lights to $targetBrightness%…"
            } else {
                "Resuming playback & dimming lights to $targetBrightness%…"
            },
            activeDimPercent = settings.dimPercent
        )

        val responses = withContext(Dispatchers.IO) {
            supervisorScope {
                val tvDeferred = async {
                    if (enteringIntermission) {
                        val mode = settings.pauseKeyMode
                        TvRemoteManager.sendKeyOnTv(appContext, mode.tvKey, mode.label).fold(
                            onSuccess = { "TV: Paused" },
                            onFailure = { "TV: ${shortErr(it)}" }
                        )
                    } else {
                        TvRemoteManager.sendKeyOnTv(
                            appContext,
                            AndroidTvKey.MediaPlayPause,
                            "Play/Pause"
                        ).fold(
                            onSuccess = { "TV: Resumed" },
                            onFailure = { "TV: ${shortErr(it)}" }
                        )
                    }
                }
                // Keep Spots & Brothers OFF — only adjust little lamp / Living Room ambient bulbs
                val tuyaDeferred = async {
                    runTuyaAmbientBrightnessOnly(appContext, targetBrightness)
                }
                val leproDeferred = async {
                    runLeproLivingRoomBrightness(appContext, targetBrightness)
                }

                buildList {
                    add(tvDeferred.await())
                    addAll(tuyaDeferred.await())
                    add(leproDeferred.await())
                }.filter { it.isNotBlank() }
            }
        }

        val prefix = if (enteringIntermission) "Intermission" else "Cinema"
        val summary = "$prefix — ${responses.joinToString(" • ")}"
        _state.value = CinemaState(
            phase = if (enteringIntermission) CinemaPhase.INTERMISSION else CinemaPhase.ACTIVE,
            isRunning = false,
            statusLine = summary,
            activeDimPercent = settings.dimPercent
        )
        summary
    }

    suspend fun exitCinema(context: Context): String = actionMutex.withLock {
        val appContext = context.applicationContext
        val restorePercent = CinemaSettings.RESTORE_BRIGHTNESS_PERCENT
        _state.value = _state.value.copy(
            isRunning = true,
            statusLine = "Exiting Cinema Mode & restoring lights to $restorePercent%…"
        )

        // Restore little lamp + Living Room Lepro bulbs to 80% WITHOUT turning off the TV.
        val responses = withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaDeferred = async {
                    runTuyaAmbientBrightnessOnly(appContext, restorePercent)
                }
                val leproDeferred = async {
                    runLeproLivingRoomBrightness(appContext, restorePercent)
                }
                buildList {
                    addAll(tuyaDeferred.await())
                    add(leproDeferred.await())
                }.filter { it.isNotBlank() }
            }
        }

        val summary = "Exited (TV left on) — ${responses.joinToString(" • ")}"
        _state.value = CinemaState(
            phase = CinemaPhase.INACTIVE,
            isRunning = false,
            statusLine = summary,
            activeDimPercent = CinemaPrefs.loadSettings(appContext).dimPercent
        )
        summary
    }

    private suspend fun runTvCinemaWakeAndLaunch(
        context: Context,
        settings: CinemaSettings
    ): String {
        val wakeResult = TvRemoteManager.sendKeyOnTv(
            context = context,
            key = AndroidTvKey.Wakeup,
            keyLabel = "Wakeup"
        )
        if (wakeResult.isFailure) {
            return "TV: ${shortErr(wakeResult.exceptionOrNull())}"
        }

        val deepLink = settings.autoLaunch.tvDeepLink
        if (!deepLink.isNullOrBlank()) {
            delay(350L)
            val launchResult = TvRemoteManager.launchOnTv(
                context = context,
                uri = deepLink,
                appLabel = settings.autoLaunch.label,
                ensureAwake = false
            )
            return launchResult.fold(
                onSuccess = { "TV: Awake + ${settings.autoLaunch.label}" },
                onFailure = { "TV: Awake (${settings.autoLaunch.label} failed)" }
            )
        }
        return "TV: Awake"
    }

    private suspend fun runTuyaCinemaActivate(
        context: Context,
        dimPercent: Int
    ): List<String> {
        val creds = TuyaPrefs.loadCredentials(context)
        if (!creds.isConfigured) {
            return listOf("Tuya: Not configured")
        }
        val allDevices = try {
            tuyaClient.getUserDevices(creds, refreshStatuses = false, fetchFunctions = true)
        } catch (e: Exception) {
            return listOf("Tuya: ${shortErr(e)}")
        }
        val assignments = TuyaPrefs.loadRoomAssignments(context)
        val lights = allDevices.filter { it.isControllableLight }
        if (lights.isEmpty()) {
            return listOf("Tuya: No lights")
        }

        return supervisorScope {
            lights.mapNotNull { device ->
                when {
                    isGlareIrLight(device) -> async {
                        runCatching {
                            tuyaClient.toggleDevicePower(creds, device, turnOn = false)
                        }.fold(
                            onSuccess = { "${device.name}: Off" },
                            onFailure = { "${device.name}: Failed" }
                        )
                    }

                    isLivingRoomAmbientTuyaBulb(device, assignments) -> async {
                        runCatching {
                            setTuyaBulbBrightnessOrPower(creds, device, dimPercent)
                        }.fold(
                            onSuccess = { "${device.name}: $dimPercent%" },
                            onFailure = { "${device.name}: Failed" }
                        )
                    }

                    else -> null
                }
            }.awaitAll()
        }.ifEmpty { listOf("Tuya: No Living Room targets") }
    }

    private suspend fun runTuyaAmbientBrightnessOnly(
        context: Context,
        targetPercent: Int
    ): List<String> {
        val creds = TuyaPrefs.loadCredentials(context)
        if (!creds.isConfigured) {
            return emptyList()
        }
        val allDevices = try {
            tuyaClient.getUserDevices(creds, refreshStatuses = false, fetchFunctions = true)
        } catch (e: Exception) {
            return listOf("Tuya: ${shortErr(e)}")
        }
        val assignments = TuyaPrefs.loadRoomAssignments(context)
        val ambientBulbs = allDevices.filter {
            it.isControllableLight && isLivingRoomAmbientTuyaBulb(it, assignments)
        }
        if (ambientBulbs.isEmpty()) {
            return emptyList()
        }
        return supervisorScope {
            ambientBulbs.map { device ->
                async {
                    runCatching {
                        setTuyaBulbBrightnessOrPower(creds, device, targetPercent)
                    }.fold(
                        onSuccess = { "${device.name}: $targetPercent%" },
                        onFailure = { "${device.name}: Failed" }
                    )
                }
            }.awaitAll()
        }
    }

    private suspend fun setTuyaBulbBrightnessOrPower(
        creds: com.example.aibutlerbrian.tuya.TuyaCredentials,
        device: TuyaDevice,
        targetPercent: Int
    ) {
        val bCode = device.brightnessCode
        if (bCode != null) {
            val raw = device.percentToRawBrightness(targetPercent)
            tuyaClient.setDeviceBrightness(
                credentials = creds,
                deviceId = device.id,
                brightnessCode = bCode,
                brightnessValue = raw,
                turnOnSwitchCode = device.switchCode
            )
        } else {
            tuyaClient.toggleDevicePower(creds, device, turnOn = true)
        }
    }

    private suspend fun runLeproLivingRoomBrightness(
        context: Context,
        targetPercent: Int
    ): String {
        val creds = LeproPrefs.loadCredentials(context)
        if (!creds.isConfigured) {
            return "Lepro: Not configured"
        }
        val devices = try {
            leproClient.getDevices(context, creds, queryLiveStates = false)
        } catch (e: Exception) {
            return "Lepro: ${shortErr(e)}"
        }
        val assignments = LeproPrefs.loadRoomAssignments(context)
        val livingRoomIds = devices.filter { device ->
            LeproPrefs.resolveRoom(
                assignments = assignments,
                itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                itemName = device.name
            ) == LightingRoom.LIVING_ROOM
        }.map { it.id }

        if (livingRoomIds.isEmpty()) {
            return "Lepro: 0 in Living Room"
        }

        return runCatching {
            leproClient.setDevicesBrightness(
                context = context,
                credentials = creds,
                deviceIds = livingRoomIds,
                brightnessPercent = targetPercent,
                turnOn = true
            )
        }.fold(
            onSuccess = { "Lepro (${livingRoomIds.size}): $targetPercent%" },
            onFailure = { "Lepro: ${shortErr(it)}" }
        )
    }

    private fun isGlareIrLight(device: TuyaDevice): Boolean {
        val lower = device.name.lowercase()
        return device.usesInfraredApi ||
            device.isIrLightDevice ||
            lower.contains("spot") ||
            lower.contains("brother")
    }

    private fun isLivingRoomAmbientTuyaBulb(
        device: TuyaDevice,
        assignments: Map<String, LightingRoom>
    ): Boolean {
        if (isGlareIrLight(device)) return false
        if (device.name.contains("little lamp", ignoreCase = true)) return true
        val room = TuyaPrefs.resolveRoom(
            assignments = assignments,
            itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
            itemName = device.name
        )
        return room == LightingRoom.LIVING_ROOM
    }

    private fun shortErr(err: Throwable?): String {
        val raw = err?.message?.trim().orEmpty()
        if (raw.isEmpty()) return "Failed"
        return if (raw.length > 44) raw.take(44) + "…" else raw
    }
}
