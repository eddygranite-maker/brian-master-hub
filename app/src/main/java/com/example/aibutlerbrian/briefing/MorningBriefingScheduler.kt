package com.example.aibutlerbrian.briefing

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import java.time.ZonedDateTime

object MorningBriefingScheduler {
    private const val PREFERENCES = "ai_brian_morning_briefing"
    private const val ENABLED_KEY = "enabled"
    private const val REQUEST_CODE = 930

    fun ensureScheduled(context: Context) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (!preferences.contains(ENABLED_KEY)) {
            preferences.edit().putBoolean(ENABLED_KEY, true).apply()
        }
        if (preferences.getBoolean(ENABLED_KEY, true)) {
            scheduleNext(context)
        }
    }

    fun scheduleNext(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val now = ZonedDateTime.now()
        var nextBriefing = now
            .withHour(9)
            .withMinute(30)
            .withSecond(0)
            .withNano(0)
        if (!nextBriefing.isAfter(now)) {
            nextBriefing = nextBriefing.plusDays(1)
        }

        val pendingIntent = PendingIntent.getForegroundService(
            context,
            REQUEST_CODE,
            Intent(context, MorningBriefingService::class.java).apply {
                action = MorningBriefingService.ACTION_SCHEDULED_BRIEFING
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        ) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextBriefing.toInstant().toEpochMilli(),
                pendingIntent
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextBriefing.toInstant().toEpochMilli(),
                pendingIntent
            )
        }
    }

    fun triggerNow(context: Context) {
        ContextCompat.startForegroundService(
            context,
            Intent(context, MorningBriefingService::class.java).apply {
                action = MorningBriefingService.ACTION_PLAY_NOW
            }
        )
    }
}
