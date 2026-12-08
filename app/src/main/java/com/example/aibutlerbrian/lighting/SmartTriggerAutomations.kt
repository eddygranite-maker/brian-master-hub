package com.example.aibutlerbrian.lighting

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.aibutlerbrian.briefing.MorningBriefingScheduler
import com.example.aibutlerbrian.voice.BrianVoiceCommandRouter
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class SmartTriggerConfig(
    val sunsetEnabled: Boolean = false,
    val sunsetSceneId: String = "",
    val sunsetOffsetMinutes: Int = DEFAULT_SUNSET_OFFSET_MINUTES,
    val lastSunsetTimeIso: String = "",
    val lastSunsetRunSummary: String = "",
    val welcomeHomeEnabled: Boolean = false,
    val welcomeHomeSceneId: String = "",
    val homeWifiSsid: String = "",
    val welcomeOnlyAfterSunset: Boolean = true,
    val welcomeStartHour: Int = 17,
    val welcomeEndHour: Int = 23,
    val minAwayMinutes: Int = DEFAULT_MIN_AWAY_MINUTES,
    val lastAwayAtMillis: Long = 0L,
    val wasOnHomeWifi: Boolean = false,
    val lastWelcomeRunMillis: Long = 0L,
    val lastWelcomeRunSummary: String = "",
) {
    val formattedLastSunset: String
        get() = lastSunsetTimeIso
            .takeIf { it.isNotBlank() }
            ?.let { raw ->
                runCatching {
                    ZonedDateTime.parse(raw)
                        .format(DateTimeFormatter.ofPattern("HH:mm", Locale.UK))
                }.getOrNull()
            }
            .orEmpty()

    companion object {
        const val DEFAULT_SUNSET_OFFSET_MINUTES = 20
        const val DEFAULT_MIN_AWAY_MINUTES = 15
    }
}

class SunsetSchedulerWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val config = SmartTriggerManager.loadConfig(applicationContext)
        if (!config.sunsetEnabled && !config.welcomeHomeEnabled) {
            return Result.success()
        }
        val scheduled = SmartTriggerManager.refreshSunsetAndSchedule(applicationContext)
        return if (scheduled || !config.sunsetEnabled) Result.success() else Result.retry()
    }
}

class SunsetTriggerWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val config = SmartTriggerManager.loadConfig(applicationContext)
        if (!config.sunsetEnabled) return Result.success()
        SmartTriggerManager.executeSunsetTrigger(applicationContext)
        // Re-fetch & schedule tomorrow's sunset trigger.
        SmartTriggerManager.enqueueSunsetRefresh(applicationContext, replaceExisting = true)
        return Result.success()
    }
}

class WelcomeHomeWifiWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val config = SmartTriggerManager.loadConfig(applicationContext)
        if (!config.welcomeHomeEnabled || config.homeWifiSsid.isBlank()) {
            return Result.success()
        }
        SmartTriggerManager.evaluateCurrentWifiState(applicationContext)
        return Result.success()
    }
}

/**
 * Manages lightweight background smart-home automations via Android WorkManager:
 * 1. Daily Sunset Trigger (fetches sunset from Open-Meteo and activates a saved scene 20 min prior).
 * 2. Wi-Fi "Welcome Home" Trigger (fires a saved scene when reconnecting to the configured home SSID
 *    after being away >= 15 minutes, gated on after-sunset or evening hours).
 */
object SmartTriggerManager {
    private const val TAG = "BrianSmartTriggers"
    private const val PREFS_NAME = "ai_brian_smart_triggers"
    private const val WELCOME_COOLDOWN_MS = 30 * 60 * 1000L

    private const val KEY_SUNSET_ENABLED = "sunset_enabled"
    private const val KEY_SUNSET_SCENE_ID = "sunset_scene_id"
    private const val KEY_SUNSET_OFFSET_MIN = "sunset_offset_min"
    private const val KEY_LAST_SUNSET_ISO = "last_sunset_iso"
    private const val KEY_LAST_SUNSET_SUMMARY = "last_sunset_summary"

    private const val KEY_WELCOME_ENABLED = "welcome_enabled"
    private const val KEY_WELCOME_SCENE_ID = "welcome_scene_id"
    private const val KEY_HOME_WIFI_SSID = "home_wifi_ssid"
    private const val KEY_WELCOME_AFTER_SUNSET = "welcome_after_sunset"
    private const val KEY_WELCOME_START_HOUR = "welcome_start_hour"
    private const val KEY_WELCOME_END_HOUR = "welcome_end_hour"
    private const val KEY_MIN_AWAY_MIN = "min_away_min"
    private const val KEY_LAST_AWAY_MS = "last_away_ms"
    private const val KEY_WAS_ON_HOME_WIFI = "was_on_home_wifi"
    private const val KEY_LAST_WELCOME_MS = "last_welcome_ms"
    private const val KEY_LAST_WELCOME_SUMMARY = "last_welcome_summary"

    private const val WORK_SUNSET_REFRESH_PERIODIC = "brian_sunset_refresh_periodic"
    private const val WORK_SUNSET_REFRESH_NOW = "brian_sunset_refresh_now"
    private const val WORK_SUNSET_TRIGGER = "brian_sunset_trigger"
    private const val WORK_WELCOME_WIFI_PERIODIC = "brian_welcome_wifi_periodic"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var networkCallbackRegistered = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(context: Context): SmartTriggerConfig {
        val sp = prefs(context)
        return SmartTriggerConfig(
            sunsetEnabled = sp.getBoolean(KEY_SUNSET_ENABLED, false),
            sunsetSceneId = sp.getString(KEY_SUNSET_SCENE_ID, "").orEmpty().trim(),
            sunsetOffsetMinutes = sp.getInt(KEY_SUNSET_OFFSET_MIN, SmartTriggerConfig.DEFAULT_SUNSET_OFFSET_MINUTES)
                .coerceIn(0, 120),
            lastSunsetTimeIso = sp.getString(KEY_LAST_SUNSET_ISO, "").orEmpty().trim(),
            lastSunsetRunSummary = sp.getString(KEY_LAST_SUNSET_SUMMARY, "").orEmpty().trim(),
            welcomeHomeEnabled = sp.getBoolean(KEY_WELCOME_ENABLED, false),
            welcomeHomeSceneId = sp.getString(KEY_WELCOME_SCENE_ID, "").orEmpty().trim(),
            homeWifiSsid = sp.getString(KEY_HOME_WIFI_SSID, "").orEmpty().trim(),
            welcomeOnlyAfterSunset = sp.getBoolean(KEY_WELCOME_AFTER_SUNSET, true),
            welcomeStartHour = sp.getInt(KEY_WELCOME_START_HOUR, 17).coerceIn(0, 23),
            welcomeEndHour = sp.getInt(KEY_WELCOME_END_HOUR, 23).coerceIn(0, 23),
            minAwayMinutes = sp.getInt(KEY_MIN_AWAY_MIN, SmartTriggerConfig.DEFAULT_MIN_AWAY_MINUTES)
                .coerceIn(1, 240),
            lastAwayAtMillis = sp.getLong(KEY_LAST_AWAY_MS, 0L),
            wasOnHomeWifi = sp.getBoolean(KEY_WAS_ON_HOME_WIFI, false),
            lastWelcomeRunMillis = sp.getLong(KEY_LAST_WELCOME_MS, 0L),
            lastWelcomeRunSummary = sp.getString(KEY_LAST_WELCOME_SUMMARY, "").orEmpty().trim(),
        )
    }

    fun saveConfig(context: Context, config: SmartTriggerConfig): SmartTriggerConfig {
        val clean = config.copy(
            sunsetSceneId = config.sunsetSceneId.trim(),
            welcomeHomeSceneId = config.welcomeHomeSceneId.trim(),
            homeWifiSsid = normalizeSsid(config.homeWifiSsid),
            sunsetOffsetMinutes = config.sunsetOffsetMinutes.coerceIn(0, 120),
            minAwayMinutes = config.minAwayMinutes.coerceIn(1, 240),
            welcomeStartHour = config.welcomeStartHour.coerceIn(0, 23),
            welcomeEndHour = config.welcomeEndHour.coerceIn(0, 23),
        )
        prefs(context).edit {
            putBoolean(KEY_SUNSET_ENABLED, clean.sunsetEnabled)
            putString(KEY_SUNSET_SCENE_ID, clean.sunsetSceneId)
            putInt(KEY_SUNSET_OFFSET_MIN, clean.sunsetOffsetMinutes)
            putString(KEY_LAST_SUNSET_ISO, clean.lastSunsetTimeIso)
            putString(KEY_LAST_SUNSET_SUMMARY, clean.lastSunsetRunSummary)
            putBoolean(KEY_WELCOME_ENABLED, clean.welcomeHomeEnabled)
            putString(KEY_WELCOME_SCENE_ID, clean.welcomeHomeSceneId)
            putString(KEY_HOME_WIFI_SSID, clean.homeWifiSsid)
            putBoolean(KEY_WELCOME_AFTER_SUNSET, clean.welcomeOnlyAfterSunset)
            putInt(KEY_WELCOME_START_HOUR, clean.welcomeStartHour)
            putInt(KEY_WELCOME_END_HOUR, clean.welcomeEndHour)
            putInt(KEY_MIN_AWAY_MIN, clean.minAwayMinutes)
            putLong(KEY_LAST_AWAY_MS, clean.lastAwayAtMillis)
            putBoolean(KEY_WAS_ON_HOME_WIFI, clean.wasOnHomeWifi)
            putLong(KEY_LAST_WELCOME_MS, clean.lastWelcomeRunMillis)
            putString(KEY_LAST_WELCOME_SUMMARY, clean.lastWelcomeRunSummary)
        }
        syncAll(context)
        return clean
    }

    fun syncAll(context: Context) {
        val appContext = context.applicationContext
        val config = loadConfig(appContext)
        val wm = WorkManager.getInstance(appContext)

        if (config.sunsetEnabled || (config.welcomeHomeEnabled && config.welcomeOnlyAfterSunset)) {
            val periodicRefresh = PeriodicWorkRequestBuilder<SunsetSchedulerWorker>(12, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_SUNSET_REFRESH_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicRefresh,
            )
            enqueueSunsetRefresh(appContext, replaceExisting = false)
        } else {
            wm.cancelUniqueWork(WORK_SUNSET_REFRESH_PERIODIC)
            wm.cancelUniqueWork(WORK_SUNSET_REFRESH_NOW)
            wm.cancelUniqueWork(WORK_SUNSET_TRIGGER)
        }

        if (!config.sunsetEnabled) {
            wm.cancelUniqueWork(WORK_SUNSET_TRIGGER)
        }

        if (config.welcomeHomeEnabled && config.homeWifiSsid.isNotBlank()) {
            val wifiWork = PeriodicWorkRequestBuilder<WelcomeHomeWifiWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_WELCOME_WIFI_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                wifiWork,
            )
            registerConnectivityMonitor(appContext)
        } else {
            wm.cancelUniqueWork(WORK_WELCOME_WIFI_PERIODIC)
        }
    }

    fun enqueueSunsetRefresh(context: Context, replaceExisting: Boolean) {
        val request = OneTimeWorkRequestBuilder<SunsetSchedulerWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            WORK_SUNSET_REFRESH_NOW,
            if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    suspend fun refreshSunsetAndSchedule(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val briefingLoc = MorningBriefingScheduler.loadConfig(appContext)
        val config = loadConfig(appContext)

        val endpoint = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=%.5f&longitude=%.5f" +
                "&daily=sunset&timezone=auto&forecast_days=2",
            briefingLoc.latitude,
            briefingLoc.longitude,
        )

        val sunsets = try {
            val req = Request.Builder().url(endpoint).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                parseOpenMeteoSunsets(resp.body?.string().orEmpty(), ZoneId.systemDefault())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Open-Meteo sunset fetch failed: ${e.message}")
            return@withContext false
        }

        if (sunsets.isEmpty()) return@withContext false

        val now = ZonedDateTime.now()
        val todaySunset = sunsets.first()
        prefs(appContext).edit {
            putString(KEY_LAST_SUNSET_ISO, todaySunset.toString())
        }

        if (config.sunsetEnabled) {
            val triggerAt = computeNextSunsetTrigger(sunsets, now, config.sunsetOffsetMinutes)
            if (triggerAt != null) {
                val delayMs = Duration.between(now, triggerAt).toMillis().coerceAtLeast(1_000L)
                val req = OneTimeWorkRequestBuilder<SunsetTriggerWorker>()
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .build()
                WorkManager.getInstance(appContext).enqueueUniqueWork(
                    WORK_SUNSET_TRIGGER,
                    ExistingWorkPolicy.REPLACE,
                    req,
                )
                Log.d(TAG, "Scheduled Sunset Trigger for $triggerAt (delay ${delayMs / 60_000L} min)")
            }
        }
        true
    }

    suspend fun executeSunsetTrigger(context: Context): String {
        val appContext = context.applicationContext
        val config = loadConfig(appContext)
        val summary = activateConfiguredScene(
            appContext = appContext,
            sceneId = config.sunsetSceneId,
            fallbackLabel = "Sunset",
        )
        prefs(appContext).edit {
            putString(KEY_LAST_SUNSET_SUMMARY, summary)
        }
        return summary
    }

    suspend fun executeWelcomeHomeNow(context: Context): String {
        val appContext = context.applicationContext
        val config = loadConfig(appContext)
        val summary = activateConfiguredScene(
            appContext = appContext,
            sceneId = config.welcomeHomeSceneId,
            fallbackLabel = "Welcome Home",
        )
        prefs(appContext).edit {
            putLong(KEY_LAST_WELCOME_MS, System.currentTimeMillis())
            putString(KEY_LAST_WELCOME_SUMMARY, summary)
        }
        return summary
    }

    suspend fun evaluateCurrentWifiState(
        context: Context,
        explicitSsid: String? = null,
    ) {
        val appContext = context.applicationContext
        val config = loadConfig(appContext)
        if (!config.welcomeHomeEnabled || config.homeWifiSsid.isBlank()) return

        val currentSsid = normalizeSsid(explicitSsid ?: readConnectedWifiSsid(appContext))
        val isOnHome = currentSsid.isNotBlank() &&
            currentSsid.equals(config.homeWifiSsid, ignoreCase = true)
        val nowMillis = System.currentTimeMillis()

        if (!isOnHome) {
            if (config.wasOnHomeWifi || config.lastAwayAtMillis == 0L) {
                prefs(appContext).edit {
                    putBoolean(KEY_WAS_ON_HOME_WIFI, false)
                    putLong(KEY_LAST_AWAY_MS, nowMillis)
                }
            }
            return
        }

        val todaySunset = config.lastSunsetTimeIso
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { ZonedDateTime.parse(it) }.getOrNull() }

        val shouldFire = shouldTriggerWelcomeHome(
            config = config,
            now = ZonedDateTime.now(),
            currentSsid = currentSsid,
            todaySunset = todaySunset,
        )

        prefs(appContext).edit {
            putBoolean(KEY_WAS_ON_HOME_WIFI, true)
            putLong(KEY_LAST_AWAY_MS, 0L)
        }

        if (shouldFire) {
            Log.d(TAG, "Welcome Home Wi-Fi matched '${config.homeWifiSsid}'; triggering scene.")
            executeWelcomeHomeNow(appContext)
        }
    }

    fun registerConnectivityMonitor(context: Context) {
        if (networkCallbackRegistered) return
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                monitorScope.launch {
                    val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                    val ssid = extractSsidFromCapabilities(caps)
                    evaluateCurrentWifiState(appContext, explicitSsid = ssid)
                }
            }

            override fun onLost(network: Network) {
                val cfg = loadConfig(appContext)
                if (cfg.welcomeHomeEnabled) {
                    prefs(appContext).edit {
                        putBoolean(KEY_WAS_ON_HOME_WIFI, false)
                        putLong(KEY_LAST_AWAY_MS, System.currentTimeMillis())
                    }
                }
            }
        }

        try {
            cm.registerNetworkCallback(request, callback)
            networkCallbackRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Could not register Wi-Fi connectivity monitor: ${e.message}")
        }
    }

    fun readConnectedWifiSsid(context: Context): String {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        val caps = runCatching { cm?.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val fromCaps = extractSsidFromCapabilities(caps)
        if (fromCaps.isNotBlank()) return fromCaps

        return try {
            val wm = appContext.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")
            normalizeSsid(wm?.connectionInfo?.ssid)
        } catch (_: SecurityException) {
            ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractSsidFromCapabilities(caps: NetworkCapabilities?): String {
        if (caps == null) return ""
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val info = caps.transportInfo as? WifiInfo
            normalizeSsid(info?.ssid)
        } else {
            ""
        }
    }

    private suspend fun activateConfiguredScene(
        appContext: Context,
        sceneId: String,
        fallbackLabel: String,
    ): String {
        LightingSceneStore.ensureLoaded(appContext)
        val scene = sceneId.takeIf { it.isNotBlank() }?.let { id ->
            LightingSceneStore.scenes.value.firstOrNull { it.id == id }
        }
        return if (scene != null) {
            LightingSceneStore.activateScene(appContext, scene).summary
        } else {
            val routed = BrianVoiceCommandRouter.route(appContext, "turn on living room lights")
            routed?.message ?: "$fallbackLabel: select a saved Lighting scene in Lighting Setup."
        }
    }

    // ---- Pure unit-testable helpers ----

    internal fun normalizeSsid(raw: String?): String {
        val trimmed = raw.orEmpty().trim().removeSurrounding("\"")
        if (trimmed.equals("<unknown ssid>", ignoreCase = true) || trimmed.equals("0x", ignoreCase = true)) {
            return ""
        }
        return trimmed
    }

    internal fun parseOpenMeteoSunsets(rawJson: String, zoneId: ZoneId): List<ZonedDateTime> {
        return try {
            val daily = JSONObject(rawJson).optJSONObject("daily") ?: return emptyList()
            val sunsetArr = daily.optJSONArray("sunset") ?: return emptyList()
            buildList {
                for (i in 0 until sunsetArr.length()) {
                    val iso = sunsetArr.optString(i).trim()
                    if (iso.isEmpty()) continue
                    val parsed = runCatching { LocalDateTime.parse(iso).atZone(zoneId) }.getOrNull()
                    if (parsed != null) add(parsed)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun computeNextSunsetTrigger(
        sunsets: List<ZonedDateTime>,
        now: ZonedDateTime,
        offsetMinutes: Int = SmartTriggerConfig.DEFAULT_SUNSET_OFFSET_MINUTES,
    ): ZonedDateTime? {
        return sunsets
            .map { it.minusMinutes(offsetMinutes.toLong()) }
            .firstOrNull { it.isAfter(now) }
    }

    internal fun shouldTriggerWelcomeHome(
        config: SmartTriggerConfig,
        now: ZonedDateTime,
        currentSsid: String,
        todaySunset: ZonedDateTime?,
    ): Boolean {
        if (!config.welcomeHomeEnabled) return false
        val targetSsid = normalizeSsid(config.homeWifiSsid)
        if (targetSsid.isEmpty()) return false
        if (!normalizeSsid(currentSsid).equals(targetSsid, ignoreCase = true)) return false

        val nowMs = now.toInstant().toEpochMilli()
        if (config.wasOnHomeWifi) return false
        if (config.lastAwayAtMillis <= 0L) return false
        val awayMinutes = (nowMs - config.lastAwayAtMillis) / 60_000L
        if (awayMinutes < config.minAwayMinutes) return false

        if (config.lastWelcomeRunMillis > 0L && (nowMs - config.lastWelcomeRunMillis) < WELCOME_COOLDOWN_MS) {
            return false
        }

        val inTimeWindow = if (config.welcomeOnlyAfterSunset && todaySunset != null && todaySunset.toLocalDate() == now.toLocalDate()) {
            !now.isBefore(todaySunset.minusMinutes(config.sunsetOffsetMinutes.toLong()))
        } else {
            val h = now.hour
            if (config.welcomeStartHour <= config.welcomeEndHour) {
                h in config.welcomeStartHour..config.welcomeEndHour
            } else {
                h >= config.welcomeStartHour || h <= config.welcomeEndHour
            }
        }
        return inTimeWindow
    }
}
