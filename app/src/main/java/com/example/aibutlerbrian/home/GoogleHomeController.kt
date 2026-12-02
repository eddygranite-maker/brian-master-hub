package com.example.aibutlerbrian.home

import android.content.Context
import androidx.activity.ComponentActivity
import com.google.home.FactoryRegistry
import com.google.home.Home
import com.google.home.HomeClient
import com.google.home.HomeConfig
import com.google.home.HomeException
import com.google.home.PermissionsResultStatus
import com.google.home.PermissionsState
import com.google.home.matter.standard.ColorTemperatureLightDevice
import com.google.home.matter.standard.DimmableLightDevice
import com.google.home.matter.standard.ExtendedColorLightDevice
import com.google.home.matter.standard.LevelControl
import com.google.home.matter.standard.OnOff
import com.google.home.matter.standard.OnOffLightDevice
import com.google.home.matter.standard.OnOffLightSwitchDevice
import com.google.home.matter.standard.OnOffPluginUnitDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import java.util.Locale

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
    private val registry = FactoryRegistry(
        traits = listOf(OnOff, LevelControl),
        types = listOf(
            OnOffLightDevice,
            DimmableLightDevice,
            ColorTemperatureLightDevice,
            ExtendedColorLightDevice,
            OnOffLightSwitchDevice,
            OnOffPluginUnitDevice,
        ),
    )

    @Volatile
    private var homeClient: HomeClient? = null

    private fun client(context: Context): HomeClient {
        return homeClient ?: synchronized(this) {
            homeClient ?: Home.getClient(
                context.applicationContext,
                HomeConfig(
                    coroutineContext = Dispatchers.IO,
                    factoryRegistry = registry,
                ),
            ).also { homeClient = it }
        }
    }

    fun registerPermissionCaller(activity: ComponentActivity) {
        client(activity).registerActivityResultCallerForPermissions(activity)
    }

    suspend fun permissionStatus(context: Context): PermissionsState {
        return client(context)
            .hasPermissions()
            .first { it != PermissionsState.PERMISSIONS_STATE_UNINITIALIZED }
    }

    suspend fun requestAccess(context: Context): String {
        return try {
            val result = client(context).requestPermissions()
            when (result.status) {
                PermissionsResultStatus.SUCCESS ->
                    "Google Home is linked to Brian."
                PermissionsResultStatus.CANCELLED ->
                    "Google Home linking was cancelled."
                PermissionsResultStatus.ERROR ->
                    result.errorMessage ?: "Google Home linking failed."
            }
        } catch (error: HomeException) {
            error.message ?: "Google Home linking failed."
        } catch (error: Exception) {
            error.message ?: "Google Home linking failed."
        }
    }

    suspend fun setOnOff(
        context: Context,
        requestedDeviceName: String,
        turnOn: Boolean,
    ): HomeCommandResult {
        val client = client(context)
        return try {
            val permissionState = permissionStatus(context)
            if (permissionState != PermissionsState.GRANTED) {
                return HomeCommandResult.NotLinked(
                    "Link Google Home from Brian's Personal tab first."
                )
            }

            val devices = client.devices().list().toList()
            val targetName = canonicalDeviceName(requestedDeviceName)
            val device = devices.firstOrNull {
                canonicalDeviceName(it.name) == targetName
            } ?: devices
                .filter {
                    val candidate = canonicalDeviceName(it.name)
                    candidate.contains(targetName) || targetName.contains(candidate)
                }
                .singleOrNull()

            if (device == null) {
                return HomeCommandResult.DeviceNotFound(
                    requestedName = requestedDeviceName,
                    availableNames = devices.map { it.name }.sorted().take(8),
                )
            }

            val onOffTrait = device.types()
                .first()
                .asSequence()
                .mapNotNull { it.trait(OnOff) }
                .firstOrNull()
                ?: return HomeCommandResult.Unsupported(
                    "${device.name} does not expose an on/off control."
                )

            if (turnOn) {
                onOffTrait.on()
            } else {
                onOffTrait.off()
            }

            HomeCommandResult.Completed(
                "${device.name} turned ${if (turnOn) "on" else "off"}."
            )
        } catch (error: HomeException) {
            HomeCommandResult.Failed(
                error.message ?: "Google Home could not control that device."
            )
        } catch (error: Exception) {
            HomeCommandResult.Failed(
                error.message ?: "Google Home could not control that device."
            )
        }
    }

    private fun canonicalDeviceName(value: String): String {
        val spokenAliases = mapOf(
            "big thing" to "big lamp",
            "big lamb" to "big lamp",
            "little lamb" to "little lamp",
            "small lamp" to "little lamp",
        )
        val normalized = value
            .lowercase(Locale.UK)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        return spokenAliases[normalized] ?: normalized
    }
}
