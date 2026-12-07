package com.example.aibutlerbrian.lighting

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import java.time.Duration
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class AutomationTargetScope(val key: String, val label: String) {
    ALL_LIGHTS("all", "All Lights"),
    LIVING_ROOM("living_room", "Living Room"),
    BEDROOM("bedroom", "Bedroom"),
    SELECTED_DEVICES("selected", "Specific Lights");

    companion object {
        fun fromKey(key: String?): AutomationTargetScope =
            entries.firstOrNull { it.key == key } ?: ALL_LIGHTS
    }
}

data class LightingAutomation(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
    val turnOn: Boolean,
    val targetScope: AutomationTargetScope = AutomationTargetScope.ALL_LIGHTS,
    val selectedDeviceKeys: Set<String> = emptySet(),
    val lastRunSummary: String = "",
) {
    val safeHour: Int get() = hour.coerceIn(0, 23)
    val safeMinute: Int get() = minute.coerceIn(0, 59)

    fun formattedTime(): String = String.format(Locale.UK, "%02d:%02d", safeHour, safeMinute)

    fun targetDescription(): String = when (targetScope) {
        AutomationTargetScope.ALL_LIGHTS -> "All Lights"
        AutomationTargetScope.LIVING_ROOM -> "Living Room"
        AutomationTargetScope.BEDROOM -> "Bedroom"
        AutomationTargetScope.SELECTED_DEVICES -> {
            val count = selectedDeviceKeys.size
            if (count == 0) "No lights selected" else "$count selected ${if (count == 1) "light" else "lights"}"
        }
    }
}

data class LightingAutomationRunResult(
    val automationId: String,
    val success: Boolean,
    val summary: String,
)

class LightingAutomationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val automationId = inputData.getString(LightingAutomationManager.KEY_AUTOMATION_ID)
            ?.trim()
            .orEmpty()
        if (automationId.isEmpty()) {
            Log.d(LightingAutomationManager.TAG, "Worker started with empty automation ID; skipping.")
            return Result.success()
        }

        val automation = LightingAutomationManager.findAutomation(applicationContext, automationId)
        if (automation == null) {
            Log.d(LightingAutomationManager.TAG, "Automation '$automationId' no longer exists; cancelling.")
            return Result.success()
        }
        if (!automation.enabled) {
            Log.d(LightingAutomationManager.TAG, "Automation '${automation.name}' is disabled; skipping.")
            return Result.success()
        }

        Log.d(
            LightingAutomationManager.TAG,
            "Firing scheduled automation '${automation.name}' (${automation.formattedTime()}, turnOn=${automation.turnOn}, scope=${automation.targetScope})"
        )
        val runResult = LightingAutomationManager.executeAutomation(applicationContext, automation)
        LightingAutomationManager.recordLastRunSummary(applicationContext, automation.id, runResult.summary)

        // Schedule the next daily run (tomorrow at the configured time).
        LightingAutomationManager.scheduleAutomation(
            context = applicationContext,
            automation = automation,
            forceNextDayIfWithinGrace = true,
        )
        return Result.success()
    }
}

/**
 * Lightweight SharedPreferences + WorkManager scheduler for daily time-based
 * lighting automations across both TuyaCloudClient and LeproCloudClient.
 */
object LightingAutomationManager {
    const val TAG = "BrianLightingAuto"
    const val KEY_AUTOMATION_ID = "automation_id"

    private const val PREFS_NAME = "ai_brian_lighting_automations"
    private const val KEY_AUTOMATIONS_JSON = "automations_json"
    private const val WORK_TAG = "brian_lighting_automation"
    private const val RESCHEDULE_GRACE_SECONDS = 90L

    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    fun tuyaDeviceKey(deviceId: String): String = "tuya:$deviceId"
    fun leproDeviceKey(deviceId: String): String = "lepro:$deviceId"

    fun newAutomationId(): String = "auto_${UUID.randomUUID().toString().take(8)}"

    fun defaultAutomations(): List<LightingAutomation> = listOf(
        LightingAutomation(
            id = "evening_lights_on",
            name = "Evening Lights On",
            enabled = false,
            hour = 19,
            minute = 0,
            turnOn = true,
            targetScope = AutomationTargetScope.LIVING_ROOM,
        ),
        LightingAutomation(
            id = "bedtime_all_off",
            name = "All Lights Off",
            enabled = false,
            hour = 23,
            minute = 0,
            turnOn = false,
            targetScope = AutomationTargetScope.ALL_LIGHTS,
        ),
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAutomations(context: Context): List<LightingAutomation> {
        val raw = prefs(context).getString(KEY_AUTOMATIONS_JSON, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultAutomations()
            persistAutomations(context, defaults)
            return defaults
        }
        return decodeAutomations(raw).ifEmpty {
            val defaults = defaultAutomations()
            persistAutomations(context, defaults)
            defaults
        }
    }

    fun findAutomation(context: Context, automationId: String): LightingAutomation? =
        loadAutomations(context).firstOrNull { it.id == automationId }

    fun upsertAutomation(context: Context, automation: LightingAutomation): List<LightingAutomation> {
        val cleaned = automation.copy(
            name = automation.name.trim().ifBlank {
                if (automation.turnOn) "Lights On" else "Lights Off"
            },
            hour = automation.safeHour,
            minute = automation.safeMinute,
        )
        val existing = loadAutomations(context).toMutableList()
        val idx = existing.indexOfFirst { it.id == cleaned.id }
        if (idx >= 0) {
            existing[idx] = cleaned
        } else {
            existing.add(cleaned)
        }
        persistAutomations(context, existing)
        if (cleaned.enabled) {
            scheduleAutomation(context, cleaned)
        } else {
            cancelAutomation(context, cleaned.id)
        }
        return existing
    }

    fun setAutomationEnabled(
        context: Context,
        automationId: String,
        enabled: Boolean,
    ): List<LightingAutomation> {
        val existing = loadAutomations(context).toMutableList()
        val idx = existing.indexOfFirst { it.id == automationId }
        if (idx < 0) return existing
        val updated = existing[idx].copy(enabled = enabled)
        existing[idx] = updated
        persistAutomations(context, existing)
        if (enabled) {
            scheduleAutomation(context, updated)
        } else {
            cancelAutomation(context, updated.id)
        }
        return existing
    }

    fun deleteAutomation(context: Context, automationId: String): List<LightingAutomation> {
        val updated = loadAutomations(context).filterNot { it.id == automationId }
        persistAutomations(context, updated)
        cancelAutomation(context, automationId)
        return updated
    }

    fun recordLastRunSummary(context: Context, automationId: String, summary: String) {
        val existing = loadAutomations(context).toMutableList()
        val idx = existing.indexOfFirst { it.id == automationId }
        if (idx < 0) return
        existing[idx] = existing[idx].copy(lastRunSummary = summary)
        persistAutomations(context, existing)
    }

    fun syncAllSchedules(context: Context) {
        val automations = loadAutomations(context)
        for (automation in automations) {
            if (automation.enabled) {
                scheduleAutomation(context, automation, replaceExisting = false)
            } else {
                cancelAutomation(context, automation.id)
            }
        }
    }

    fun scheduleAutomation(
        context: Context,
        automation: LightingAutomation,
        replaceExisting: Boolean = true,
        forceNextDayIfWithinGrace: Boolean = false,
    ) {
        val delayMs = computeInitialDelayMillis(
            hour = automation.safeHour,
            minute = automation.safeMinute,
            now = ZonedDateTime.now(),
            graceSeconds = if (forceNextDayIfWithinGrace) RESCHEDULE_GRACE_SECONDS else 0L,
        )
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<LightingAutomationWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_AUTOMATION_ID to automation.id))
            .setConstraints(constraints)
            .addTag(WORK_TAG)
            .build()

        val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(automation.id),
            policy,
            request,
        )
        Log.d(
            TAG,
            "Scheduled '${automation.name}' (${automation.formattedTime()}) in ${delayMs / 1000L}s (policy=$policy)"
        )
    }

    fun cancelAutomation(context: Context, automationId: String) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName(automationId))
        Log.d(TAG, "Cancelled schedule for automation '$automationId'")
    }

    internal fun uniqueWorkName(automationId: String): String =
        "lighting_automation_$automationId"

    internal fun computeInitialDelayMillis(
        hour: Int,
        minute: Int,
        now: ZonedDateTime = ZonedDateTime.now(),
        graceSeconds: Long = 0L,
    ): Long {
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMinute = minute.coerceIn(0, 59)
        var target = now
            .withHour(clampedHour)
            .withMinute(clampedMinute)
            .withSecond(0)
            .withNano(0)
        val threshold = now.plusSeconds(graceSeconds.coerceAtLeast(0L))
        if (!target.isAfter(threshold)) {
            target = target.plusDays(1)
        }
        return Duration.between(now, target).toMillis().coerceAtLeast(1_000L)
    }

    suspend fun executeAutomation(
        context: Context,
        automation: LightingAutomation,
    ): LightingAutomationRunResult {
        val appContext = context.applicationContext
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)

        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            return LightingAutomationRunResult(
                automationId = automation.id,
                success = false,
                summary = "Neither Tuya nor Lepro+ is configured.",
            )
        }

        if (automation.targetScope == AutomationTargetScope.SELECTED_DEVICES &&
            automation.selectedDeviceKeys.isEmpty()
        ) {
            return LightingAutomationRunResult(
                automationId = automation.id,
                success = false,
                summary = "${automation.name}: no specific lights selected.",
            )
        }

        val actionWord = if (automation.turnOn) "on" else "off"
        return withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaDeferred: Deferred<ProviderOutcome>? = if (tuyaCreds.isConfigured) {
                    async<ProviderOutcome> {
                        try {
                            val allLights = tuyaClient.getUserDevices(
                                credentials = tuyaCreds,
                                refreshStatuses = false,
                                fetchFunctions = true,
                            ).filter { it.isControllableLight && it.canTogglePower }

                            val tuyaAssignments = TuyaPrefs.loadRoomAssignments(appContext)
                            val targets = filterTuyaTargets(allLights, tuyaAssignments, automation)
                            if (targets.isEmpty()) {
                                ProviderOutcome("Tuya", 0, 0, null)
                            } else {
                                val outcomes = targets.map { device ->
                                    async<Boolean> {
                                        try {
                                            tuyaClient.toggleDevicePower(tuyaCreds, device, automation.turnOn)
                                            true
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Log.d(TAG, "Automation '${automation.name}' Tuya failed for '${device.name}': ${e.message}")
                                            false
                                        }
                                    }
                                }.awaitAll()
                                val ok = outcomes.count { it }
                                ProviderOutcome(
                                    provider = "Tuya",
                                    succeeded = ok,
                                    attempted = targets.size,
                                    error = if (ok == 0) "Tuya command failed" else null,
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "Automation '${automation.name}' Tuya error: ${e.message}")
                            ProviderOutcome("Tuya", 0, 0, e.message ?: "Tuya error")
                        }
                    }
                } else {
                    null
                }

                val leproDeferred: Deferred<ProviderOutcome>? = if (leproCreds.isConfigured) {
                    async<ProviderOutcome> {
                        try {
                            val allLights = leproClient.getDevices(
                                context = appContext,
                                credentials = leproCreds,
                                queryLiveStates = false,
                            )
                            val leproAssignments = LeproPrefs.loadRoomAssignments(appContext)
                            val targets = filterLeproTargets(allLights, leproAssignments, automation)
                            if (targets.isEmpty()) {
                                ProviderOutcome("Lepro", 0, 0, null)
                            } else {
                                leproClient.setDevicesPower(
                                    context = appContext,
                                    credentials = leproCreds,
                                    deviceIds = targets.map { it.id },
                                    isOn = automation.turnOn,
                                )
                                ProviderOutcome("Lepro", targets.size, targets.size, null)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "Automation '${automation.name}' Lepro error: ${e.message}")
                            ProviderOutcome("Lepro", 0, 0, e.message ?: "Lepro error")
                        }
                    }
                } else {
                    null
                }

                val outcomes = listOfNotNull(tuyaDeferred?.await(), leproDeferred?.await())
                val totalOk = outcomes.sumOf { it.succeeded }
                val totalAttempted = outcomes.sumOf { it.attempted }
                val errors = outcomes.mapNotNull { it.error }

                val summary = when {
                    totalOk > 0 && errors.isEmpty() ->
                        "${automation.name}: turned $actionWord $totalOk/$totalAttempted lights."
                    totalOk > 0 ->
                        "${automation.name}: turned $actionWord $totalOk/$totalAttempted lights (${errors.joinToString("; ")})."
                    errors.isNotEmpty() ->
                        "${automation.name} failed: ${errors.joinToString("; ")}."
                    else ->
                        "${automation.name}: no matching lights found for ${automation.targetDescription()}."
                }

                Log.d(TAG, "Automation run finished: success=${totalOk > 0}, summary='$summary'")
                LightingAutomationRunResult(
                    automationId = automation.id,
                    success = totalOk > 0,
                    summary = summary,
                )
            }
        }
    }

    private fun filterTuyaTargets(
        devices: List<TuyaDevice>,
        assignments: Map<String, LightingRoom>,
        automation: LightingAutomation,
    ): List<TuyaDevice> = when (automation.targetScope) {
        AutomationTargetScope.ALL_LIGHTS -> devices
        AutomationTargetScope.LIVING_ROOM -> devices.filter { device ->
            TuyaPrefs.resolveRoom(
                assignments = assignments,
                itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                itemName = device.name,
            ) == LightingRoom.LIVING_ROOM
        }
        AutomationTargetScope.BEDROOM -> devices.filter { device ->
            TuyaPrefs.resolveRoom(
                assignments = assignments,
                itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                itemName = device.name,
            ) == LightingRoom.BEDROOM
        }
        AutomationTargetScope.SELECTED_DEVICES -> devices.filter { device ->
            tuyaDeviceKey(device.id) in automation.selectedDeviceKeys
        }
    }

    private fun filterLeproTargets(
        devices: List<LeproDevice>,
        assignments: Map<String, LightingRoom>,
        automation: LightingAutomation,
    ): List<LeproDevice> = when (automation.targetScope) {
        AutomationTargetScope.ALL_LIGHTS -> devices
        AutomationTargetScope.LIVING_ROOM -> devices.filter { device ->
            LeproPrefs.resolveRoom(
                assignments = assignments,
                itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                itemName = device.name,
            ) == LightingRoom.LIVING_ROOM
        }
        AutomationTargetScope.BEDROOM -> devices.filter { device ->
            LeproPrefs.resolveRoom(
                assignments = assignments,
                itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                itemName = device.name,
            ) == LightingRoom.BEDROOM
        }
        AutomationTargetScope.SELECTED_DEVICES -> devices.filter { device ->
            leproDeviceKey(device.id) in automation.selectedDeviceKeys
        }
    }

    private fun persistAutomations(context: Context, automations: List<LightingAutomation>) {
        prefs(context).edit()
            .putString(KEY_AUTOMATIONS_JSON, encodeAutomations(automations))
            .apply()
    }

    internal fun encodeAutomations(automations: List<LightingAutomation>): String {
        val array = JSONArray()
        for (item in automations) {
            val keysArray = JSONArray()
            item.selectedDeviceKeys.sorted().forEach { keysArray.put(it) }
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("enabled", item.enabled)
                    .put("hour", item.safeHour)
                    .put("minute", item.safeMinute)
                    .put("turnOn", item.turnOn)
                    .put("scope", item.targetScope.key)
                    .put("selectedDeviceKeys", keysArray)
                    .put("lastRunSummary", item.lastRunSummary)
            )
        }
        return array.toString()
    }

    internal fun decodeAutomations(raw: String): List<LightingAutomation> {
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val keysJson = obj.optJSONArray("selectedDeviceKeys")
                    val selectedKeys = buildSet {
                        if (keysJson != null) {
                            for (k in 0 until keysJson.length()) {
                                val value = keysJson.optString(k).trim()
                                if (value.isNotEmpty()) add(value)
                            }
                        }
                    }
                    add(
                        LightingAutomation(
                            id = id,
                            name = obj.optString("name").trim().ifBlank { "Lighting Schedule" },
                            enabled = obj.optBoolean("enabled", false),
                            hour = obj.optInt("hour", 19).coerceIn(0, 23),
                            minute = obj.optInt("minute", 0).coerceIn(0, 59),
                            turnOn = obj.optBoolean("turnOn", true),
                            targetScope = AutomationTargetScope.fromKey(obj.optString("scope")),
                            selectedDeviceKeys = selectedKeys,
                            lastRunSummary = obj.optString("lastRunSummary").trim(),
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private data class ProviderOutcome(
        val provider: String,
        val succeeded: Int,
        val attempted: Int,
        val error: String?,
    )
}
