package com.example.aibutlerbrian.tv

import android.content.Context

enum class TvRoom(val displayName: String) {
    LIVING_ROOM("Living Room"),
    BEDROOM("Bedroom")
}

enum class RemoteCommand(val displayName: String) {
    POWER("Power"),
    INPUT("Input"),
    UP("Up"),
    DOWN("Down"),
    LEFT("Left"),
    RIGHT("Right"),
    OK("OK"),
    BACK("Back"),
    HOME("Home"),
    MENU("Menu"),
    VOLUME_UP("Volume up"),
    VOLUME_DOWN("Volume down"),
    MUTE("Mute"),
    CHANNEL_UP("Channel up"),
    CHANNEL_DOWN("Channel down"),
    PLAY_PAUSE("Play or pause"),
    REWIND("Rewind"),
    FAST_FORWARD("Fast forward"),
    NETFLIX("Netflix"),
    PRIME_VIDEO("Prime Video"),
    YOUTUBE("YouTube"),
    BBC_IPLAYER("BBC iPlayer"),
    PARAMOUNT_PLUS("Paramount+")
}

data class RemoteCommandResult(
    val wasSent: Boolean,
    val message: String
)

/**
 * Single entry point for television commands.
 *
 * The remote UI is complete, but the physical transport deliberately remains disabled until
 * the UltraBright/Tuya device identity and supported integration route are confirmed. The
 * eventual cloud or local-network client can be added here without changing the remote screen.
 */
object IrRemoteController {
    private const val PREFERENCES_NAME = "brian_tv_remote"

    fun isConfigured(context: Context, room: TvRoom): Boolean {
        return context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getBoolean(configurationKey(room), false)
    }

    fun send(
        context: Context,
        room: TvRoom,
        command: RemoteCommand
    ): RemoteCommandResult {
        if (!isConfigured(context, room)) {
            val setupName = if (room == TvRoom.LIVING_ROOM) {
                "the living-room IR blaster"
            } else {
                "the bedroom TV control"
            }
            return RemoteCommandResult(
                wasSent = false,
                message = "Connect $setupName first. ${command.displayName} is ready to assign."
            )
        }

        // This path stays closed until a verified UltraBright/Tuya transport is installed.
        return RemoteCommandResult(
            wasSent = false,
            message = "${command.displayName} is assigned, but the IR connection still needs its transport."
        )
    }

    private fun configurationKey(room: TvRoom): String {
        return "${room.name.lowercase()}_configured"
    }
}
