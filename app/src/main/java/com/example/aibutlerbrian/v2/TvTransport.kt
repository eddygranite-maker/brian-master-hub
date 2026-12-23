package com.example.aibutlerbrian.v2

import android.content.Context
import androidx.core.content.edit
import com.example.aibutlerbrian.androidtv.AdbMouseClient
import com.example.aibutlerbrian.androidtv.AdbMouseState
import com.example.aibutlerbrian.ui.DEFAULT_LIVING_ROOM_IP
import com.example.aibutlerbrian.ui.TV_PREFS_NAME
import com.example.aibutlerbrian.widget.BasicsWidgetCommandExecutor
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Swappable TV remote transport abstraction so V2 Concept B's Gesture Trackpad &
 * 0–9 keypad can run over Living Room TCL ADB (:5555) today and swap in
 * Android TV Remote Protocol v2 (:6466) later without rewriting any UI.
 */
interface TvTransport {
    val label: String
    fun endpointLabel(): String
    suspend fun probeHealth(): Result<String>
    suspend fun sendPowerWake(): Result<String>
    suspend fun sendPowerSleep(): Result<String>
    suspend fun sendDpad(direction: DpadDirection): Result<String>
    suspend fun sendOk(): Result<String>
    suspend fun sendBack(): Result<String>
    suspend fun sendHome(): Result<String>
    suspend fun sendVolumeStep(up: Boolean): Result<String>
    suspend fun sendMute(): Result<String>
    suspend fun sendDigit(digit: Int): Result<String>
    suspend fun sendTvGuide(): Result<String>
    fun resetConnection()
}

internal object TclAdbKeyCodes {
    const val POWER = 26
    const val WAKEUP = 224
    const val HOME = BasicsWidgetCommandExecutor.KEYCODE_HOME
    const val BACK = BasicsWidgetCommandExecutor.KEYCODE_BACK
    const val DPAD_UP = BasicsWidgetCommandExecutor.KEYCODE_DPAD_UP
    const val DPAD_DOWN = BasicsWidgetCommandExecutor.KEYCODE_DPAD_DOWN
    const val DPAD_LEFT = BasicsWidgetCommandExecutor.KEYCODE_DPAD_LEFT
    const val DPAD_RIGHT = BasicsWidgetCommandExecutor.KEYCODE_DPAD_RIGHT
    const val DPAD_CENTER = BasicsWidgetCommandExecutor.KEYCODE_DPAD_CENTER
    const val VOLUME_UP = BasicsWidgetCommandExecutor.KEYCODE_VOLUME_UP
    const val VOLUME_DOWN = BasicsWidgetCommandExecutor.KEYCODE_VOLUME_DOWN
    const val VOLUME_MUTE = BasicsWidgetCommandExecutor.KEYCODE_VOLUME_MUTE
    const val GUIDE = BasicsWidgetCommandExecutor.KEYCODE_GUIDE

    fun forDpad(direction: DpadDirection): Int = when (direction) {
        DpadDirection.UP -> DPAD_UP
        DpadDirection.DOWN -> DPAD_DOWN
        DpadDirection.LEFT -> DPAD_LEFT
        DpadDirection.RIGHT -> DPAD_RIGHT
    }

    fun forDigit(digit: Int): Int = when (digit) {
        0 -> BasicsWidgetCommandExecutor.KEYCODE_0
        1 -> BasicsWidgetCommandExecutor.KEYCODE_1
        2 -> BasicsWidgetCommandExecutor.KEYCODE_2
        3 -> BasicsWidgetCommandExecutor.KEYCODE_3
        4 -> BasicsWidgetCommandExecutor.KEYCODE_4
        5 -> BasicsWidgetCommandExecutor.KEYCODE_5
        6 -> BasicsWidgetCommandExecutor.KEYCODE_6
        7 -> BasicsWidgetCommandExecutor.KEYCODE_7
        8 -> BasicsWidgetCommandExecutor.KEYCODE_8
        9 -> BasicsWidgetCommandExecutor.KEYCODE_9
        else -> throw IllegalArgumentException("Digit must be in 0..9 (got $digit)")
    }

    fun keyEventShellCommand(keyCode: Int): String =
        BasicsWidgetCommandExecutor.buildKeyEventCommand(keyCode)
}

internal object LivingRoomTclPrefs {
    private const val KEY_LIVING_ROOM_TV_IP = "living_room_tv_ip"
    private const val KEY_LIVING_ROOM_ADB_PORT = "living_room_tv_adb_port"

    fun loadEndpoint(context: Context): Pair<String, Int> =
        BasicsWidgetCommandExecutor.loadLivingRoomAdbEndpoint(context.applicationContext)

    fun saveEndpoint(context: Context, host: String, port: Int): Pair<String, Int> {
        val cleanedHost = host.trim().ifBlank { DEFAULT_LIVING_ROOM_IP }
        val safePort = port.coerceIn(1, 65535)
        context.applicationContext
            .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_LIVING_ROOM_TV_IP, cleanedHost)
                putInt(KEY_LIVING_ROOM_ADB_PORT, safePort)
            }
        return cleanedHost to safePort
    }
}

/**
 * Strict Living Room TCL TV ADB (:5555) transport.
 *
 * Reads Living Room IP & ADB port directly via [LivingRoomTclPrefs.loadEndpoint]
 * (ignoring the Cinema tab room selector and never redirecting to Bedroom Fire Stick).
 */
class LivingRoomTclAdbTransport(
    context: Context,
) : TvTransport {
    private val appContext: Context = context.applicationContext

    override val label: String = "TCL Living Room"

    @Volatile
    private var cachedEndpoint: Pair<String, Int>? = null

    @Volatile
    private var cachedClient: AdbMouseClient? = null

    override fun endpointLabel(): String {
        val (host, port) = LivingRoomTclPrefs.loadEndpoint(appContext)
        return "$host:$port"
    }

    @Synchronized
    private fun getOrCreateClient(): AdbMouseClient {
        val endpoint = LivingRoomTclPrefs.loadEndpoint(appContext)
        val existing = cachedClient
        if (existing != null && cachedEndpoint == endpoint) {
            return existing
        }
        existing?.disconnectAsync()
        val created = AdbMouseClient(
            context = appContext,
            host = endpoint.first,
            port = endpoint.second,
        )
        cachedEndpoint = endpoint
        cachedClient = created
        return created
    }

    @Synchronized
    override fun resetConnection() {
        cachedClient?.disconnectAsync()
        cachedClient = null
        cachedEndpoint = null
    }

    override suspend fun probeHealth(): Result<String> = withContext(Dispatchers.IO) {
        val (host, port) = LivingRoomTclPrefs.loadEndpoint(appContext)
        val client = cachedClient
        if (client != null && cachedEndpoint == (host to port)) {
            when (client.state.value) {
                is AdbMouseState.Connected -> return@withContext Result.success("ADB connected ($host:$port)")
                is AdbMouseState.AwaitingAuthorization -> {
                    return@withContext Result.failure(IllegalStateException("Allow ADB prompt on TCL ($host:$port)"))
                }
                else -> Unit
            }
        }
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), PROBE_TIMEOUT_MS)
            }
            Result.success("Reachable ($host:$port)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun isTvAwakeFromDumpsys(dumpsysOutput: String): Boolean {
        val lower = dumpsysOutput.lowercase(java.util.Locale.US)
        return lower.contains("mwakefulness=awake") ||
            lower.contains("display power: state=on") ||
            lower.contains("mholdingdisplaywakelock=true") ||
            lower.contains("state=on")
    }

    override suspend fun sendPowerWake(): Result<String> = withContext(Dispatchers.IO) {
        try {
            withTimeout(COMMAND_TIMEOUT_MS) {
                val client = getOrCreateClient()
                val powerDump = client.execShellWithOutput("dumpsys power").getOrDefault("")
                val isAwake = isTvAwakeFromDumpsys(powerDump)

                val keyToCall = TclAdbKeyCodes.keyEventShellCommand(TclAdbKeyCodes.WAKEUP)
                val keyRes = client.execShellWithOutput(keyToCall)
                if (keyRes.isSuccess) {
                    if (!isAwake) {
                        Result.success("TCL Woke Up (224)")
                    } else {
                        Result.success("TCL Awake (Hold ⏻ to sleep)")
                    }
                } else {
                    Result.failure(keyRes.exceptionOrNull() ?: IllegalStateException("TCL ADB key event failed"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    override suspend fun sendPowerSleep(): Result<String> = withContext(Dispatchers.IO) {
        try {
            withTimeout(COMMAND_TIMEOUT_MS) {
                val client = getOrCreateClient()
                val keyToCall = TclAdbKeyCodes.keyEventShellCommand(TclAdbKeyCodes.POWER)
                val keyRes = client.execShellWithOutput(keyToCall)
                if (keyRes.isSuccess) {
                    Result.success("TCL Sleep (26)")
                } else {
                    Result.failure(keyRes.exceptionOrNull() ?: IllegalStateException("TCL ADB key event failed"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    override suspend fun sendDpad(direction: DpadDirection): Result<String> =
        sendKeyEvent(TclAdbKeyCodes.forDpad(direction), direction.label)

    override suspend fun sendOk(): Result<String> =
        sendKeyEvent(TclAdbKeyCodes.DPAD_CENTER, "OK")

    override suspend fun sendBack(): Result<String> =
        sendKeyEvent(TclAdbKeyCodes.BACK, "Back")

    override suspend fun sendHome(): Result<String> =
        sendKeyEvent(TclAdbKeyCodes.HOME, "Home")

    override suspend fun sendVolumeStep(up: Boolean): Result<String> =
        sendKeyEvent(
            keyCode = if (up) TclAdbKeyCodes.VOLUME_UP else TclAdbKeyCodes.VOLUME_DOWN,
            actionLabel = if (up) "Vol +" else "Vol −",
        )

    override suspend fun sendMute(): Result<String> =
        sendKeyEvent(TclAdbKeyCodes.VOLUME_MUTE, "Mute")

    override suspend fun sendDigit(digit: Int): Result<String> =
        sendKeyEvent(TclAdbKeyCodes.forDigit(digit), "Ch $digit")

    /**
     * Living Room TCL TV Guide with EPG deep-link fallback (`app://com.tcl.tv/epg`),
     * matching [BasicsWidgetCommandExecutor]'s proven sequence.
     */
    override suspend fun sendTvGuide(): Result<String> = withContext(Dispatchers.IO) {
        try {
            withTimeout(COMMAND_TIMEOUT_MS) {
                val client = getOrCreateClient()
                val preFocus = client.execShellWithOutput(BasicsWidgetCommandExecutor.CMD_CHECK_FOREGROUND)
                    .getOrDefault("")
                val keyRes = client.execShellWithOutput(
                    TclAdbKeyCodes.keyEventShellCommand(TclAdbKeyCodes.GUIDE)
                )
                if (keyRes.isFailure) {
                    return@withTimeout Result.failure(
                        keyRes.exceptionOrNull() ?: IllegalStateException("TCL TV offline")
                    )
                }

                val wasTclForeground = BasicsWidgetCommandExecutor.isTclTvInForeground(preFocus)
                val guideOpened = if (wasTclForeground) {
                    delay(180L)
                    val postFocus = client.execShellWithOutput(BasicsWidgetCommandExecutor.CMD_CHECK_FOREGROUND)
                        .getOrDefault("")
                    BasicsWidgetCommandExecutor.isTclTvEpgOpen(postFocus)
                } else {
                    false
                }

                if (!wasTclForeground || !guideOpened) {
                    val firstStart = client.execShellWithOutput(BasicsWidgetCommandExecutor.CMD_TCL_EPG_START)
                    if (firstStart.isFailure) {
                        return@withTimeout Result.failure(
                            firstStart.exceptionOrNull() ?: IllegalStateException("TCL TV Guide failed")
                        )
                    }
                    delay(BasicsWidgetCommandExecutor.TCL_EPG_DOUBLE_START_DELAY_MS)
                    val secondStart = client.execShellWithOutput(BasicsWidgetCommandExecutor.CMD_TCL_EPG_START)
                    if (secondStart.isFailure) {
                        return@withTimeout Result.failure(
                            secondStart.exceptionOrNull() ?: IllegalStateException("TCL TV Guide failed")
                        )
                    }
                }
                Result.success("TV Guide")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private suspend fun sendKeyEvent(keyCode: Int, actionLabel: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                withTimeout(COMMAND_TIMEOUT_MS) {
                    val client = getOrCreateClient()
                    client.execShellWithOutput(TclAdbKeyCodes.keyEventShellCommand(keyCode)).map {
                        actionLabel
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }

    companion object {
        private const val PROBE_TIMEOUT_MS = 1_500
        private const val COMMAND_TIMEOUT_MS = 8_000L
    }
}
