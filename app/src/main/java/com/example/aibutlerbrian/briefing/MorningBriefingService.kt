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

class MorningBriefingService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var textToSpeech: TextToSpeech? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            briefingNotification(
                title = "Brian is preparing your briefing",
                text = "Checking today's weather, appointments and tasks."
            )
        )
        MorningBriefingScheduler.scheduleNext(this)

        executor.execute {
            val briefing = MorningBriefingBuilder.build(this)
            getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION_ID,
                briefingNotification(
                    title = "Your morning briefing",
                    text = briefing
                )
            )
            mainHandler.post { speak(briefing) }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun speak(briefing: String) {
        textToSpeech?.shutdown()
        textToSpeech = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                stopSelf()
                return@TextToSpeech
            }

            val speaker = textToSpeech ?: return@TextToSpeech
            speaker.language = Locale.UK
            speaker.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            speaker.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { stopSelf() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { stopSelf() }
                    }
                }
            )
            speaker.speak(
                briefing,
                TextToSpeech.QUEUE_FLUSH,
                null,
                UTTERANCE_ID
            )
        }
    }

    private fun briefingNotification(title: String, text: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openBrianPendingIntent())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()

    private fun openBrianPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Morning briefing",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Brian's spoken 09:30 morning briefing"
            }
        )
    }

    override fun onDestroy() {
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
        private const val CHANNEL_ID = "brian_morning_briefing"
        private const val NOTIFICATION_ID = 930
        private const val UTTERANCE_ID = "brian-morning-briefing"
    }
}
