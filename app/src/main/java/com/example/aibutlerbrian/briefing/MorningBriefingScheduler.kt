package com.example.aibutlerbrian.briefing

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.time.ZonedDateTime
import java.util.Locale

data class MorningBriefingConfig(
    val enabled: Boolean = true,
    val hour: Int = MorningBriefingScheduler.DEFAULT_HOUR,
    val minute: Int = MorningBriefingScheduler.DEFAULT_MINUTE,
    val locationName: String = MorningBriefingScheduler.DEFAULT_LOCATION_NAME,
    val latitude: Double = MorningBriefingScheduler.DEFAULT_LATITUDE,
    val longitude: Double = MorningBriefingScheduler.DEFAULT_LONGITUDE,
) {
    val formattedTime: String
        get() = String.format(Locale.UK, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    val formattedCoordinates: String
        get() = String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
}

object MorningBriefingScheduler {
    const val PREFERENCES = "ai_brian_morning_briefing"
    const val ENABLED_KEY = "enabled"
    private const val HOUR_KEY = "hour"
    private const val MINUTE_KEY = "minute"
    private const val LOCATION_NAME_KEY = "location_name"
    private const val LATITUDE_KEY = "latitude"
    private const val LONGITUDE_KEY = "longitude"

    const val DEFAULT_HOUR = 9
    const val DEFAULT_MINUTE = 30
    const val DEFAULT_LOCATION_NAME = "Petersfield"
    const val DEFAULT_LATITUDE = 51.0037
    const val DEFAULT_LONGITUDE = -0.9356

    private const val REQUEST_CODE = 930

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun loadConfig(context: Context): MorningBriefingConfig {
        val sp = prefs(context)
        val enabled = sp.getBoolean(ENABLED_KEY, true)
        val hour = sp.getInt(HOUR_KEY, DEFAULT_HOUR).coerceIn(0, 23)
        val minute = sp.getInt(MINUTE_KEY, DEFAULT_MINUTE).coerceIn(0, 59)
        val locationName = sp.getString(LOCATION_NAME_KEY, DEFAULT_LOCATION_NAME)
            .orEmpty()
            .trim()
            .ifBlank { DEFAULT_LOCATION_NAME }
        val lat = sp.getString(LATITUDE_KEY, null)?.toDoubleOrNull() ?: DEFAULT_LATITUDE
        val lon = sp.getString(LONGITUDE_KEY, null)?.toDoubleOrNull() ?: DEFAULT_LONGITUDE
        return MorningBriefingConfig(
            enabled = enabled,
            hour = hour,
            minute = minute,
            locationName = locationName,
            latitude = lat.coerceIn(-90.0, 90.0),
            longitude = lon.coerceIn(-180.0, 180.0),
        )
    }

    fun saveConfig(context: Context, config: MorningBriefingConfig): MorningBriefingConfig {
        val clean = config.copy(
            hour = config.hour.coerceIn(0, 23),
            minute = config.minute.coerceIn(0, 59),
            locationName = config.locationName.trim().ifBlank { DEFAULT_LOCATION_NAME },
            latitude = config.latitude.coerceIn(-90.0, 90.0),
            longitude = config.longitude.coerceIn(-180.0, 180.0),
        )
        prefs(context).edit {
            putBoolean(ENABLED_KEY, clean.enabled)
            putInt(HOUR_KEY, clean.hour)
            putInt(MINUTE_KEY, clean.minute)
            putString(LOCATION_NAME_KEY, clean.locationName)
            putString(LATITUDE_KEY, clean.latitude.toString())
            putString(LONGITUDE_KEY, clean.longitude.toString())
        }
        if (clean.enabled) {
            scheduleNext(context)
        } else {
            cancel(context)
        }
        return clean
    }

    fun ensureScheduled(context: Context) {
        val sp = prefs(context)
        if (!sp.contains(ENABLED_KEY)) {
            sp.edit { putBoolean(ENABLED_KEY, true) }
        }
        if (sp.getBoolean(ENABLED_KEY, true)) {
            scheduleNext(context)
        } else {
            cancel(context)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.applicationContext.getSystemService(AlarmManager::class.java)
        return alarmManager?.canScheduleExactAlarms() == true
    }

    internal fun computeNextTriggerTime(
        now: ZonedDateTime,
        hour: Int,
        minute: Int,
    ): ZonedDateTime {
        var candidate = now
            .withHour(hour.coerceIn(0, 23))
            .withMinute(minute.coerceIn(0, 59))
            .withSecond(0)
            .withNano(0)
        if (!candidate.isAfter(now)) {
            candidate = candidate.plusDays(1)
        }
        return candidate
    }

    fun scheduleNext(context: Context) {
        val appContext = context.applicationContext
        val config = loadConfig(appContext)
        if (!config.enabled) {
            cancel(appContext)
            return
        }

        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val nextBriefing = computeNextTriggerTime(
            now = ZonedDateTime.now(),
            hour = config.hour,
            minute = config.minute,
        )
        val pendingIntent = alarmPendingIntent(appContext)
        val triggerAtMillis = nextBriefing.toInstant().toEpochMilli()

        if (canScheduleExactAlarms(appContext)) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(alarmPendingIntent(appContext))
    }

    fun triggerNow(context: Context) {
        val appContext = context.applicationContext
        ContextCompat.startForegroundService(
            appContext,
            Intent(appContext, MorningBriefingService::class.java).apply {
                action = MorningBriefingService.ACTION_PLAY_NOW
            },
        )
    }

    fun stopNow(context: Context) {
        val appContext = context.applicationContext
        appContext.startService(
            Intent(appContext, MorningBriefingService::class.java).apply {
                action = MorningBriefingService.ACTION_STOP_BRIEFING
            },
        )
    }

    private fun alarmPendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, MorningBriefingAlarmReceiver::class.java).apply {
            action = MorningBriefingService.ACTION_SCHEDULED_BRIEFING
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
