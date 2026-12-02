package com.example.aibutlerbrian.home

import android.content.Context
import androidx.activity.ComponentActivity

sealed interface HomeCommandResult {
    data class Completed(val message: String) : HomeCommandResult
    data class NotLinked(val message: String) : HomeCommandResult
    data class DeviceNotFound(
        val requestedName: String,
        val availableNames: List<String>,
    ) : HomeCommandResult
    data class Unsupported(val message: String) : HomeCommandResult
    data class Failed(val message: String) : HomeCommandResult
}

object GoogleHomeController {
    private const val DISABLED_MESSAGE =
        "Google Home control is temporarily disabled in this build."

    fun registerPermissionCaller(activity: ComponentActivity) {
        // Temporarily stubbed while play-services-home SDK is unavailable on public Maven.
    }

    suspend fun requestAccess(context: Context): String {
        return DISABLED_MESSAGE
    }

    suspend fun setOnOff(
        context: Context,
        requestedDeviceName: String,
        turnOn: Boolean,
    ): HomeCommandResult {
        return HomeCommandResult.Unsupported(DISABLED_MESSAGE)
    }
}
