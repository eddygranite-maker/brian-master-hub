package com.example.aibutlerbrian.briefing

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.example.aibutlerbrian.MainActivity
import com.example.aibutlerbrian.R
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MorningBriefingService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopped = AtomicBoolean(false)
    private var textToSpeech: TextToSpeech? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_BRIEFING) {
            stopped.set(true)
            stopPlaybackAndFinish()
            return START_NOT_STICKY
        }

        stopped.set(false)
        val isScheduled = intent?.action == ACTION_SCHEDULED_BRIEFING
        val config = MorningBriefingScheduler.loadConfig(this)

        startForeground(
            NOTIFICATION_ID,
            briefingNotification(
                title = "Brian is preparing your briefing",
                text = "Checking ${config.locationName} weather, schedule, and reminders…",
            ),
        )

        if (isScheduled) {
            MorningBriefingScheduler.ensureScheduled(this)
        }

        executor.execute {
            val briefing = MorningBriefingBuilder.build(this)
            if (stopped.get()) return@execute
            getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION_ID,
                briefingNotification(
                    title = "Brian's Morning Briefing",
                    text = briefing,
                ),
            )
            mainHandler.post {
                if (!stopped.get()) {
                    speak(briefing, useAlarmUsage = isScheduled)
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun speak(briefing: String, useAlarmUsage: Boolean) {
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = TextToSpeech(this) { status ->
            if (stopped.get() || status != TextToSpeech.SUCCESS) {
                stopPlaybackAndFinish()
                return@TextToSpeech
            }

            val speaker = textToSpeech ?: return@TextToSpeech
            speaker.language = Locale.UK
            speaker.setSpeechRate(0.96f)
            speaker.setPitch(1.0f)

            // Prefer an offline high-quality en-GB voice when available.
            runCatching {
                val ukVoice = speaker.voices
                    ?.filter { it.locale == Locale.UK && !it.isNetworkConnectionRequired }
                    ?.maxByOrNull { it.quality }
                if (ukVoice != null) {
                    speaker.voice = ukVoice
                }
            }

            speaker.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(
                        if (useAlarmUsage) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA
                    )
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            speaker.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { stopPlaybackAndFinish() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { stopPlaybackAndFinish() }
                    }
                }
            )
            speaker.speak(
                briefing,
                TextToSpeech.QUEUE_FLUSH,
                null,
                UTTERANCE_ID,
            )
        }
    }

    private fun stopPlaybackAndFinish() {
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun briefingNotification(title: String, text: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openBrianPendingIntent())
            .addAction(0, "Stop Briefing", stopBriefingPendingIntent())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()

    private fun openBrianPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun stopBriefingPendingIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, MorningBriefingService::class.java).apply {
            action = ACTION_STOP_BRIEFING
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Morning briefing",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Brian's spoken daily morning briefing"
            }
        )
    }

    override fun onDestroy() {
        stopped.set(true)
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SCHEDULED_BRIEFING =
            "com.example.aibutlerbrian.action.MORNING_BRIEFING"
        const val ACTION_PLAY_NOW =
            "com.example.aibutlerbrian.action.PLAY_MORNING_BRIEFING"
        const val ACTION_STOP_BRIEFING =
            "com.example.aibutlerbrian.action.STOP_MORNING_BRIEFING"
        private const val CHANNEL_ID = "brian_morning_briefing"
        private const val NOTIFICATION_ID = 930
        private const val UTTERANCE_ID = "brian-morning-briefing"
    }
}
