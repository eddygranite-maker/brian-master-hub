package com.example.aibutlerbrian.briefing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Triggered by [android.app.AlarmManager] at the configured daily briefing time (default 09:30).
 * Starts [MorningBriefingService] as a foreground service and ensures the next day's alarm is armed.
 */
class MorningBriefingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MorningBriefingService.ACTION_SCHEDULED_BRIEFING) return
        val config = MorningBriefingScheduler.loadConfig(context)
        if (!config.enabled) {
            MorningBriefingScheduler.cancel(context)
            return
        }
        try {
            ContextCompat.startForegroundService(
                context.applicationContext,
                Intent(context.applicationContext, MorningBriefingService::class.java).apply {
                    action = MorningBriefingService.ACTION_SCHEDULED_BRIEFING
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start MorningBriefingService from alarm: ${e.message}", e)
            MorningBriefingScheduler.scheduleNext(context)
        }
    }

    companion object {
        private const val TAG = "BrianMorningBriefing"
    }
}
