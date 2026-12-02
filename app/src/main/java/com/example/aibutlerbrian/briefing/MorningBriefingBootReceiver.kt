package com.example.aibutlerbrian.briefing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class MorningBriefingBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmPermissionReceiver.ACTION_EXACT_ALARM_PERMISSION_CHANGED -> {
                MorningBriefingScheduler.ensureScheduled(context)
            }
        }
    }
}

object AlarmPermissionReceiver {
    const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
}
