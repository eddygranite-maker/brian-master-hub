package com.example.aibutlerbrian.ui

import android.content.Context
import com.example.aibutlerbrian.androidtv.AndroidTvDevice
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvRemote
import com.example.aibutlerbrian.androidtv.AndroidTvState
import com.example.aibutlerbrian.androidtv.RemoteMessage
import com.example.aibutlerbrian.androidtv.TvChannelKeyMode
import com.example.aibutlerbrian.androidtv.TvPowerKeyMode
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tv.TvRoom
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val TV_PREFS_NAME = "brian_tv_remote"
internal const val DEFAULT_LIVING_ROOM_IP = "192.168.0.234"
internal const val DEFAULT_BEDROOM_FIRE_TV_IP = "192.168.0.168"
internal const val DEFAULT_BEDROOM_FIRE_TV_PORT = 5555
private const val PREF_SELECTED_ROOM = "selected_tv_room"
private const val PREF_BEDROOM_ADB_PORT = "bedroom_tv_adb_port"
private const val PREF_TV_POWER_KEY_MODE = "tv_power_key_mode"
private const val PREF_TV_CHANNEL_KEY_MODE = "tv_channel_key_mode"
private const val PREF_TV_GUIDE_HOME_ID = "tv_guide_tuya_home_id"
private const val PREF_TV_GUIDE_SCENE_ID = "tv_guide_tuya_scene_id"
private const val PREF_TV_GUIDE_SCENE_NAME = "tv_guide_tuya_scene_name"

internal data class TvGuideSceneMapping(
    val tuyaHomeId: String = "",
    val tuyaSceneId: String = "",
    val tuyaSceneName: String = "",
) {
    val isMapped: Boolean get() = tuyaHomeId.isNotBlank() && tuyaSceneId.isNotBlank()
}

internal fun loadTvGuideSceneMapping(context: Context): TvGuideSceneMapping {
    val sp = context.applicationContext.getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
    return TvGuideSceneMapping(
        tuyaHomeId = sp.getString(PREF_TV_GUIDE_HOME_ID, "").orEmpty().trim(),
        tuyaSceneId = sp.getString(PREF_TV_GUIDE_SCENE_ID, "").orEmpty().trim(),
        tuyaSceneName = sp.getString(PREF_TV_GUIDE_SCENE_NAME, "").orEmpty().trim(),
    )
}

internal fun saveTvGuideSceneMapping(
    context: Context,
    tuyaHomeId: String,
    tuyaSceneId: String,
    tuyaSceneName: String = "",
): TvGuideSceneMapping {
    val cleanHome = tuyaHomeId.trim()
    val cleanScene = tuyaSceneId.trim()
    val cleanName = tuyaSceneName.trim()
    val editor = context.applicationContext
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
    if (cleanScene.isEmpty()) {
        editor
            .remove(PREF_TV_GUIDE_HOME_ID)
            .remove(PREF_TV_GUIDE_SCENE_ID)
            .remove(PREF_TV_GUIDE_SCENE_NAME)
            .apply()
        return TvGuideSceneMapping()
    }
    editor
        .putString(PREF_TV_GUIDE_HOME_ID, cleanHome)
        .putString(PREF_TV_GUIDE_SCENE_ID, cleanScene)
        .putString(PREF_TV_GUIDE_SCENE_NAME, cleanName)
        .apply()
    return TvGuideSceneMapping(
        tuyaHomeId = cleanHome,
        tuyaSceneId = cleanScene,
        tuyaSceneName = cleanName,
    )
}

internal fun loadTvPowerKeyMode(context: Context): TvPowerKeyMode {
    val saved = context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(PREF_TV_POWER_KEY_MODE, null)
    return TvPowerKeyMode.fromPrefKey(saved)
}

internal fun saveTvPowerKeyMode(context: Context, mode: TvPowerKeyMode) {
    context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_TV_POWER_KEY_MODE, mode.prefKey)
        .apply()
}

internal fun loadTvChannelKeyMode(context: Context): TvChannelKeyMode {
    val saved = context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(PREF_TV_CHANNEL_KEY_MODE, null)
    return TvChannelKeyMode.fromPrefKey(saved)
}

internal fun saveTvChannelKeyMode(context: Context, mode: TvChannelKeyMode) {
    context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_TV_CHANNEL_KEY_MODE, mode.prefKey)
        .apply()
}

internal fun loadSelectedTvRoom(context: Context): TvRoom {
    val saved = context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(PREF_SELECTED_ROOM, TvRoom.LIVING_ROOM.name)
    return TvRoom.entries.firstOrNull { it.name == saved } ?: TvRoom.LIVING_ROOM
}

internal fun saveSelectedTvRoom(context: Context, room: TvRoom) {
    context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_SELECTED_ROOM, room.name)
        .apply()
}

internal fun loadRoomHost(context: Context, room: TvRoom): String {
    val prefs = context.getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
    val defaultIp = when (room) {
        TvRoom.LIVING_ROOM -> DEFAULT_LIVING_ROOM_IP
        TvRoom.BEDROOM -> DEFAULT_BEDROOM_FIRE_TV_IP
    }
    return prefs.getString("${room.name.lowercase()}_tv_ip", defaultIp)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: defaultIp
}

internal fun saveRoomHost(context: Context, room: TvRoom, host: String) {
    context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString("${room.name.lowercase()}_tv_ip", host.trim())
        .apply()
}

internal fun loadBedroomAdbPort(context: Context): Int {
    val saved = context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .getInt(PREF_BEDROOM_ADB_PORT, DEFAULT_BEDROOM_FIRE_TV_PORT)
    return saved.takeIf { it in 1..65535 } ?: DEFAULT_BEDROOM_FIRE_TV_PORT
}

internal fun saveBedroomAdbPort(context: Context, port: Int) {
    val safePort = port.coerceIn(1, 65535)
    context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putInt(PREF_BEDROOM_ADB_PORT, safePort)
        .apply()
}

/**
 * Process-scoped holder for the active Wi-Fi Android TV session so that
 * Entertainment → TV, Entertainment → Streaming, and Entertainment → Music
 * all share the same live mTLS connection without tearing it down on screen
 * transitions.
 */
internal object TvRemoteManager {
    private val connectScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tuyaClient = TuyaCloudClient()
    private var cachedRoom: TvRoom? = null
    private var cachedHost: String? = null
    private var cachedRemote: AndroidTvRemote? = null

    @Synchronized
    fun getOrCreateRemote(
        context: Context,
        room: TvRoom = loadSelectedTvRoom(context),
        hostOverride: String? = null
    ): AndroidTvRemote? {
        val host = (hostOverride ?: loadRoomHost(context, room))
            .trim()
            .ifBlank { if (room == TvRoom.LIVING_ROOM) DEFAULT_LIVING_ROOM_IP else "" }
        if (host.isBlank()) return null

        val existing = cachedRemote
        if (existing != null && cachedRoom == room && cachedHost == host) {
            return existing
        }

        existing?.disconnect()
        val created = AndroidTvRemote(
            context = context.applicationContext,
            device = AndroidTvDevice(
                name = room.displayName,
                host = host
            )
        )
        cachedRoom = room
        cachedHost = host
        cachedRemote = created
        return created
    }

    @Synchronized
    fun activeRemoteOrDefault(context: Context): AndroidTvRemote? {
        val existing = cachedRemote
        if (existing != null && cachedRoom == TvRoom.LIVING_ROOM) return existing
        val host = loadRoomHost(context, TvRoom.LIVING_ROOM).ifBlank { DEFAULT_LIVING_ROOM_IP }
        return getOrCreateRemote(context, TvRoom.LIVING_ROOM, host)
    }

    private suspend fun ensureConnected(context: Context): Result<AndroidTvRemote> {
        val remote = activeRemoteOrDefault(context)
            ?: return Result.failure(
                IllegalStateException("No TV IP configured. Open Entertainment → TV → ⚙ to set up $DEFAULT_LIVING_ROOM_IP.")
            )
        val host = remote.device.host

        if (!remote.isPaired) {
            return Result.failure(
                IllegalStateException("TV ($host) is not paired yet. Open Entertainment → TV → ⚙ to pair first.")
            )
        }

        val currentState = remote.state.value
        if (currentState !is AndroidTvState.Active) {
            if (currentState is AndroidTvState.Idle || currentState is AndroidTvState.Error) {
                connectScope.launch { remote.connect() }
            }
            val settled = withTimeoutOrNull(8_000L) {
                remote.state.first { state ->
                    state is AndroidTvState.Active || state is AndroidTvState.Error
                }
            }
            if (settled !is AndroidTvState.Active) {
                val errText = when (val st = remote.state.value) {
                    is AndroidTvState.Error -> st.message
                    is AndroidTvState.Reconnecting -> st.reason ?: "reconnecting (attempt ${st.attempt})"
                    else -> "timed out connecting to $host"
                }
                return Result.failure(
                    IllegalStateException("Could not connect to TV ($host): $errText")
                )
            }
        }
        return Result.success(remote)
    }

    /**
     * Launches a TV app `https://` deep-link URL on the TCL / Android TV over the
     * active Wi-Fi session (mapping known package names or `market://launch?id=`
     * URIs to `https://` deep links so the TV never closes the TLS socket).
     * If not yet connected, auto-connects to the saved host (default 192.168.0.234)
     * first. When [ensureAwake] is true, sends an idempotent KEYCODE_WAKEUP first
     * so a standby TV wakes cleanly before receiving RemoteAppLinkLaunchRequest.
     */
    suspend fun launchOnTv(
        context: Context,
        uri: String,
        appLabel: String,
        ensureAwake: Boolean = false
    ): Result<String> {
        val resolvedUri = RemoteMessage.AppLinkLaunchRequest.resolveDeepLink(uri)
        if (resolvedUri.isBlank() ||
            resolvedUri.startsWith("market://", ignoreCase = true) ||
            !resolvedUri.contains("://")
        ) {
            return Result.failure(
                IllegalArgumentException(
                    "Unsupported TV app launch URI for $appLabel: '$uri' (an https:// deep-link URL is required)."
                )
            )
        }
        val remote = ensureConnected(context).getOrElse { return Result.failure(it) }
        if (ensureAwake) {
            runCatching { remote.sendKey(AndroidTvKey.Wakeup) }
            delay(350L)
        }
        remote.launchApp(resolvedUri)
        return Result.success("Launched $appLabel ($resolvedUri) on ${remote.device.name} (${remote.device.host}).")
    }

    suspend fun sendKeyOnTv(
        context: Context,
        key: AndroidTvKey,
        keyLabel: String
    ): Result<String> {
        val remote = ensureConnected(context).getOrElse { return Result.failure(it) }
        remote.sendKey(key)
        return Result.success("Sent $keyLabel to ${remote.device.name}.")
    }

    internal fun findBestTvGuideTuyaScene(scenes: List<TuyaScene>): TuyaScene? {
        if (scenes.isEmpty()) return null
        fun norm(name: String): String = name
            .trim()
            .lowercase(Locale.UK)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val nonSpotScenes = scenes.filterNot { norm(it.name).contains("spot") }
        val pool = nonSpotScenes.ifEmpty { scenes }

        // 1. Exact case-insensitive match for "tv guide"
        pool.firstOrNull { norm(it.name) == "tv guide" }?.let { return it }
        // 2. Contains "tv guide"
        pool.firstOrNull { norm(it.name).contains("tv guide") }?.let { return it }
        // 3. Contains "guide" or "epg" (preferring names that also mention "tv")
        pool.firstOrNull {
            val n = norm(it.name)
            n.contains("tv") && (n.contains("guide") || n.contains("epg"))
        }?.let { return it }
        pool.firstOrNull {
            val n = norm(it.name)
            n.contains("guide") || n.contains("epg")
        }?.let { return it }
        // 4. Fallback to "live tv"
        pool.firstOrNull { norm(it.name) == "live tv" || norm(it.name).contains("live tv") }?.let { return it }
        return null
    }

    fun autoMatchTvGuideScene(
        context: Context,
        discoveredScenes: List<TuyaScene>,
        overwriteExisting: Boolean = false,
    ): TvGuideSceneMapping? {
        val existing = loadTvGuideSceneMapping(context)
        if (!overwriteExisting && existing.isMapped) return existing
        val matched = findBestTvGuideTuyaScene(discoveredScenes) ?: return null
        return saveTvGuideSceneMapping(
            context = context,
            tuyaHomeId = matched.homeId,
            tuyaSceneId = matched.id,
            tuyaSceneName = matched.name,
        )
    }

    suspend fun syncTvGuideScenes(
        context: Context,
        overwriteExisting: Boolean = false,
    ): Result<Pair<List<TuyaScene>, TvGuideSceneMapping?>> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val creds = TuyaPrefs.loadCredentials(appContext)
        if (!creds.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Configure Tuya Cloud credentials in Brian → Settings first.")
            )
        }
        try {
            val discovered = tuyaClient.getUserScenes(creds)
            val matched = autoMatchTvGuideScene(appContext, discovered, overwriteExisting)
            Result.success(discovered to matched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Opens the TV Guide / Live TV on TCL UK Android TV by triggering the mapped
     * Tuya IR Tap-to-Run scene (`POST /v1.0/homes/{home_id}/scenes/{scene_id}/trigger`).
     * Auto-matches the synced Tuya scene named `"tv guide"` (case-insensitive) on first use
     * if no scene has been manually mapped yet.
     */
    suspend fun openTvGuide(
        context: Context,
        preloadedScenes: List<TuyaScene>? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val creds = TuyaPrefs.loadCredentials(appContext)
        if (!creds.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Configure Tuya Cloud credentials in Brian → Settings to use TV Guide.")
            )
        }

        try {
            val saved = loadTvGuideSceneMapping(appContext)
            if (saved.isMapped) {
                tuyaClient.triggerScene(creds, saved.tuyaHomeId, saved.tuyaSceneId)
                val label = saved.tuyaSceneName.ifBlank { "tv guide" }
                return@withContext Result.success("Triggered Tuya TV Guide scene ($label).")
            }

            val discovered = preloadedScenes?.takeIf { it.isNotEmpty() }
                ?: tuyaClient.getUserScenes(creds)
            val matched = findBestTvGuideTuyaScene(discovered)
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        "No Tuya Tap-to-Run scene named 'tv guide' was found. " +
                            "Open TV Settings (⚙) or Lighting Setup → Sync Tuya Scenes to pick one."
                    )
                )

            saveTvGuideSceneMapping(appContext, matched.homeId, matched.id, matched.name)
            tuyaClient.triggerScene(creds, matched.homeId, matched.id)
            Result.success("Triggered Tuya TV Guide scene (${matched.name}).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun sendKeysOnTv(
        context: Context,
        keys: List<AndroidTvKey>,
        label: String,
        gapMs: Long = 120L
    ): Result<String> {
        if (keys.isEmpty()) {
            return Result.failure(IllegalArgumentException("No TV keys to send."))
        }
        val remote = ensureConnected(context).getOrElse { return Result.failure(it) }
        keys.forEachIndexed { index, key ->
            remote.sendKey(key)
            if (index < keys.lastIndex && gapMs > 0L) {
                delay(gapMs)
            }
        }
        return Result.success("Sent $label to ${remote.device.name}.")
    }

    /**
     * Fires Tuya IR TV power if Tuya Cloud credentials and an IR TV remote are configured.
     */
    suspend fun sendTuyaIrTvPower(
        context: Context,
        turnOn: Boolean = false
    ): Result<String> {
        val creds = TuyaPrefs.loadCredentials(context.applicationContext)
        if (!creds.isConfigured) {
            return Result.failure(IllegalStateException("Tuya Cloud credentials are not configured."))
        }
        return tuyaClient.sendTvPowerViaIr(creds, turnOn = turnOn)
    }

    /**
     * Fires Tuya IR TV Channel Up / Channel Down if Tuya Cloud credentials and an IR TV remote
     * are configured.
     */
    suspend fun sendTuyaIrTvChannel(
        context: Context,
        up: Boolean
    ): Result<String> {
        val creds = TuyaPrefs.loadCredentials(context.applicationContext)
        if (!creds.isConfigured) {
            return Result.failure(IllegalStateException("Tuya Cloud credentials are not configured."))
        }
        return tuyaClient.sendTvChannelViaIr(creds, up = up)
    }

    /**
     * Sends TV Power using the configured [TvPowerKeyMode]:
     * - [TvPowerKeyMode.SLEEP_223]: KEYCODE_SLEEP (223) SHORT
     * - [TvPowerKeyMode.POWER_26_LONG]: KEYCODE_POWER (26) START_LONG + 150ms + END_LONG
     * - [TvPowerKeyMode.TUYA_IR]: Tuya Infrared v2.0 Power command
     *
     * When [allowTuyaFallback] is true and a Wi-Fi Android TV send fails, falls back
     * automatically to Tuya IR TV power if configured.
     */
    suspend fun sendPowerOnTv(
        context: Context,
        modeOverride: TvPowerKeyMode? = null,
        allowTuyaFallback: Boolean = true
    ): Result<String> {
        val appContext = context.applicationContext
        val mode = modeOverride ?: loadTvPowerKeyMode(appContext)
        if (mode == TvPowerKeyMode.TUYA_IR) {
            return sendTuyaIrTvPower(appContext, turnOn = false)
        }

        val wifiResult = ensureConnected(appContext).fold(
            onSuccess = { remote ->
                try {
                    val message = when (mode) {
                        TvPowerKeyMode.SLEEP_223 -> {
                            remote.sendKey(AndroidTvKey.Sleep)
                            "Sent Sleep (223) to ${remote.device.name}."
                        }

                        TvPowerKeyMode.POWER_26_LONG -> {
                            remote.longPress(AndroidTvKey.Power, holdMs = 150L)
                            "Sent Power (26 Down+Up) to ${remote.device.name}."
                        }

                        TvPowerKeyMode.TUYA_IR -> error("Handled above")
                    }
                    Result.success(message)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            },
            onFailure = { Result.failure(it) }
        )
        if (wifiResult.isSuccess || !allowTuyaFallback) {
            return wifiResult
        }

        val creds = TuyaPrefs.loadCredentials(appContext)
        if (creds.isConfigured) {
            val irResult = tuyaClient.sendTvPowerViaIr(creds, turnOn = false)
            if (irResult.isSuccess) {
                return irResult
            }
        }
        return wifiResult
    }

    /**
     * Sends Channel Up / Channel Down using the configured [TvChannelKeyMode]:
     * - [TvChannelKeyMode.PAGE_92_93]: KEYCODE_PAGE_UP (92) / KEYCODE_PAGE_DOWN (93) SHORT
     * - [TvChannelKeyMode.CHANNEL_166_167_LONG]: KEYCODE_CHANNEL_UP (166) / DOWN (167) START_LONG + END_LONG
     * - [TvChannelKeyMode.CHANNEL_166_167_SHORT]: KEYCODE_CHANNEL_UP (166) / DOWN (167) SHORT
     */
    suspend fun sendChannelStepOnTv(
        context: Context,
        up: Boolean,
        modeOverride: TvChannelKeyMode? = null
    ): Result<String> {
        val appContext = context.applicationContext
        val mode = modeOverride ?: loadTvChannelKeyMode(appContext)
        val remote = ensureConnected(appContext).getOrElse { return Result.failure(it) }
        val directionLabel = if (up) "Up" else "Down"
        return when (mode) {
            TvChannelKeyMode.PAGE_92_93 -> {
                val key = if (up) AndroidTvKey.PageUp else AndroidTvKey.PageDown
                remote.sendKey(key)
                Result.success("Sent Page $directionLabel (${key.wire.wire}) to ${remote.device.name}.")
            }

            TvChannelKeyMode.CHANNEL_166_167_LONG -> {
                val key = if (up) AndroidTvKey.ChannelUp else AndroidTvKey.ChannelDown
                remote.longPress(key, holdMs = 120L)
                Result.success("Sent Channel $directionLabel (${key.wire.wire} Down+Up) to ${remote.device.name}.")
            }

            TvChannelKeyMode.CHANNEL_166_167_SHORT -> {
                val key = if (up) AndroidTvKey.ChannelUp else AndroidTvKey.ChannelDown
                remote.sendKey(key)
                Result.success("Sent Channel $directionLabel (${key.wire.wire}) to ${remote.device.name}.")
            }
        }
    }
}
