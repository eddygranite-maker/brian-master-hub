package com.example.aibutlerbrian.ui

import android.content.Context
import com.example.aibutlerbrian.androidtv.AndroidTvDevice
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvRemote
import com.example.aibutlerbrian.androidtv.AndroidTvState
import com.example.aibutlerbrian.tv.TvRoom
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
     * Launches a TV app URI on the TCL / Android TV over the active Wi-Fi
     * session. If not yet connected, auto-connects to the saved host
     * (default 192.168.0.234) first. When [ensureAwake] is true, sends an
     * idempotent KEYCODE_WAKEUP first so a standby TV wakes cleanly before
     * receiving RemoteAppLinkLaunchRequest.
     */
    suspend fun launchOnTv(
        context: Context,
        uri: String,
        appLabel: String,
        ensureAwake: Boolean = false
    ): Result<String> {
        val remote = ensureConnected(context).getOrElse { return Result.failure(it) }
        if (ensureAwake) {
            runCatching { remote.sendKey(AndroidTvKey.Wakeup) }
            delay(350L)
        }
        remote.launchApp(uri)
        return Result.success("Launched $appLabel on ${remote.device.name} (${remote.device.host}).")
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
}
