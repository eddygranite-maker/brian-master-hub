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
import com.example.aibutlerbrian.tv.TvRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val TV_PREFS_NAME = "brian_tv_remote"
internal const val DEFAULT_LIVING_ROOM_IP = "192.168.0.234"
private const val PREF_SELECTED_ROOM = "selected_tv_room"
private const val PREF_TV_POWER_KEY_MODE = "tv_power_key_mode"
private const val PREF_TV_CHANNEL_KEY_MODE = "tv_channel_key_mode"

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
    val defaultIp = if (room == TvRoom.LIVING_ROOM) DEFAULT_LIVING_ROOM_IP else ""
    return prefs.getString("${room.name.lowercase()}_tv_ip", defaultIp)?.trim().orEmpty()
}

internal fun saveRoomHost(context: Context, room: TvRoom, host: String) {
    context
        .getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString("${room.name.lowercase()}_tv_ip", host.trim())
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
        if (existing != null) return existing
        val room = loadSelectedTvRoom(context)
        val host = loadRoomHost(context, room).ifBlank { DEFAULT_LIVING_ROOM_IP }
        return getOrCreateRemote(context, room, host)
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

    /**
     * Opens the TV Guide / EPG on the active Android TV / TCL TV:
     * sends `KEYCODE_TV` (170 — matching the TCL TV-with-antennas button) first,
     * with `KEYCODE_GUIDE` (172) and the TCL EPG deep-link (`app://com.tcl.tv/epg`)
     * ready as fallbacks if the primary send fails or a fallback is requested.
     */
    suspend fun openTvGuide(
        context: Context,
        preferGuideKey: Boolean = false,
        fallbackToDeepLink: Boolean = true,
    ): Result<String> {
        val remote = ensureConnected(context).getOrElse { return Result.failure(it) }
        val primaryKey = if (preferGuideKey) AndroidTvKey.Guide else AndroidTvKey.Tv
        val secondaryKey = if (preferGuideKey) AndroidTvKey.Tv else AndroidTvKey.Guide

        val primaryAttempt = runCatching {
            remote.sendKey(primaryKey)
            "Opened TV Guide (${primaryKey.wire.wire}) on ${remote.device.name}."
        }
        if (primaryAttempt.isSuccess) return primaryAttempt

        val secondaryAttempt = runCatching {
            remote.sendKey(secondaryKey)
            "Opened TV Guide (${secondaryKey.wire.wire}) on ${remote.device.name}."
        }
        if (secondaryAttempt.isSuccess) return secondaryAttempt

        if (fallbackToDeepLink) {
            val deepLinkAttempt = runCatching {
                remote.launchApp(RemoteMessage.AppLinkLaunchRequest.TCL_EPG_DEEP_LINK)
                "Opened TV Guide (${RemoteMessage.AppLinkLaunchRequest.TCL_EPG_DEEP_LINK}) on ${remote.device.name}."
            }
            if (deepLinkAttempt.isSuccess) return deepLinkAttempt
        }

        return primaryAttempt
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
