package com.example.aibutlerbrian.voice

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.MainActivity
import com.example.aibutlerbrian.R
import com.example.aibutlerbrian.accessibility.BrianAccessibilityService
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class BrianWakeWordService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isStarting = AtomicBoolean(false)

    @Volatile
    private var isListening = false

    @Volatile
    private var audioRecord: AudioRecord? = null

    private var keywordSpotter: KeywordSpotter? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> startWakeWordListener()
            else -> {
                startForeground(NOTIFICATION_ID, listeningNotification("Preparing Hey Brian…"))
                startWakeWordListener()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isListening = false
        releaseAudio()
        worker.shutdownNow()
        keywordSpotter?.release()
        keywordSpotter = null
        super.onDestroy()
    }

    private fun startWakeWordListener() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            updateNotification("Microphone permission is required")
            return
        }
        if (isListening || !isStarting.compareAndSet(false, true)) return

        worker.execute {
            try {
                updateNotification("Preparing offline wake word…")
                val modelDir = ensureModel()
                val spotter = keywordSpotter ?: createKeywordSpotter(modelDir).also {
                    keywordSpotter = it
                }
                listen(spotter)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                updateNotification("Hey Brian could not start")
            } finally {
                isStarting.set(false)
            }
        }
    }

    private fun createKeywordSpotter(modelDir: File): KeywordSpotter {
        val keywordFile = File(modelDir, KEYWORDS_FILE)
        keywordFile.writeText("$HEY_BRIAN_TOKENS :2.5 #0.25 @HEY_BRIAN\n")

        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = File(modelDir, ENCODER_FILE).absolutePath,
                decoder = File(modelDir, DECODER_FILE).absolutePath,
                joiner = File(modelDir, JOINER_FILE).absolutePath,
            ),
            tokens = File(modelDir, TOKENS_FILE).absolutePath,
            numThreads = 2,
            modelType = "zipformer2",
        )
        return KeywordSpotter(
            config = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                keywordsFile = keywordFile.absolutePath,
                keywordsScore = 2.5f,
                keywordsThreshold = 0.25f,
                numTrailingBlanks = 2,
            )
        )
    }

    private fun listen(spotter: KeywordSpotter) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) error("Invalid audio buffer")

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer * 2,
        )
        audioRecord = recorder
        val stream = spotter.createStream()
        val buffer = ShortArray(1600)
        var detected = false

        try {
            recorder.startRecording()
            isListening = true
            updateNotification("Listening for “Hey Brian”")

            while (isListening && !Thread.currentThread().isInterrupted) {
                val count = recorder.read(buffer, 0, buffer.size)
                if (count <= 0) continue
                val samples = FloatArray(count) { buffer[it] / 32768.0f }
                stream.acceptWaveform(samples, SAMPLE_RATE)

                while (spotter.isReady(stream)) {
                    spotter.decode(stream)
                    if (spotter.getResult(stream).keyword.isNotBlank()) {
                        spotter.reset(stream)
                        detected = true
                        isListening = false
                        break
                    }
                }
            }
        } finally {
            isListening = false
            stream.release()
            releaseAudio()
        }

        if (detected) {
            updateNotification("Brian heard you — listening for your request")
            mainHandler.post { openVoiceCommand() }
        }
    }

    private fun releaseAudio() {
        val recorder = audioRecord
        audioRecord = null
        try {
            recorder?.stop()
        } catch (_: Exception) {
            // The recorder may already be stopped.
        }
        recorder?.release()
    }

    private fun openVoiceCommand() {
        if (BrianAccessibilityService.openBrianVoiceCommand()) return

        val intent = Intent(this, VoiceCommandActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            showTapToSpeakNotification()
        }
    }

    private fun ensureModel(): File {
        val modelRoot = File(filesDir, "sherpa_models")
        val modelDir = File(modelRoot, MODEL_DIRECTORY)
        val requiredFiles = listOf(ENCODER_FILE, DECODER_FILE, JOINER_FILE, TOKENS_FILE)
        if (requiredFiles.all { File(modelDir, it).isFile }) return modelDir

        modelRoot.mkdirs()
        val archive = File(cacheDir, "brian-kws-model.tar.bz2")
        downloadModel(archive)
        extractRequiredModelFiles(archive, modelRoot)
        archive.delete()

        if (!requiredFiles.all { File(modelDir, it).isFile }) {
            error("Wake-word model is incomplete")
        }
        return modelDir
    }

    private fun downloadModel(destination: File) {
        val connection = URL(MODEL_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "AI-Brian/1.6")
        connection.connect()
        if (connection.responseCode !in 200..299) {
            connection.disconnect()
            error("Model download failed")
        }
        connection.inputStream.use { input ->
            FileOutputStream(destination).use { output -> input.copyTo(output) }
        }
        connection.disconnect()
    }

    private fun extractRequiredModelFiles(archive: File, destination: File) {
        val requiredNames = setOf(ENCODER_FILE, DECODER_FILE, JOINER_FILE, TOKENS_FILE)
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tar ->
            var entry = tar.nextTarEntry
            while (entry != null) {
                val fileName = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && fileName in requiredNames) {
                    val targetDir = File(destination, MODEL_DIRECTORY).apply { mkdirs() }
                    val output = File(targetDir, fileName)
                    val safeRoot = targetDir.canonicalPath + File.separator
                    if (!output.canonicalPath.startsWith(safeRoot)) {
                        throw SecurityException("Unsafe model archive path")
                    }
                    FileOutputStream(output).use { tar.copyTo(it) }
                }
                entry = tar.nextTarEntry
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                LISTENING_CHANNEL,
                "Hey Brian listening",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Keeps offline wake-word listening active"
                setSound(null, null)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ACTION_CHANNEL,
                "Brian voice requests",
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
    }

    private fun listeningNotification(status: String) = NotificationCompat.Builder(
        this,
        LISTENING_CHANNEL,
    )
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("AI Brian")
        .setContentText(status)
        .setOngoing(true)
        .setContentIntent(mainPendingIntent())
        .addAction(0, "Stop", stopPendingIntent())
        .build()

    private fun updateNotification(status: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, listeningNotification(status))
    }

    private fun showTapToSpeakNotification() {
        val voiceIntent = Intent(this, VoiceCommandActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            3,
            voiceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, ACTION_CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Brian heard you")
            .setContentText("Tap to say your request")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .build()
        getSystemService(NotificationManager::class.java).notify(WAKE_NOTIFICATION_ID, notification)
    }

    private fun mainPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        1,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun stopPendingIntent(): PendingIntent = PendingIntent.getService(
        this,
        2,
        Intent(this, BrianWakeWordService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_RESUME = "com.example.aibutlerbrian.action.RESUME_WAKE_WORD"
        private const val ACTION_STOP = "com.example.aibutlerbrian.action.STOP_WAKE_WORD"
        private const val LISTENING_CHANNEL = "brian_wake_word"
        private const val ACTION_CHANNEL = "brian_voice_action"
        private const val NOTIFICATION_ID = 1401
        private const val WAKE_NOTIFICATION_ID = 1402
        private const val SAMPLE_RATE = 16_000
        private const val MODEL_DIRECTORY =
            "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01"
        private const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/" +
                "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2"
        private const val ENCODER_FILE = "encoder-epoch-12-avg-2-chunk-16-left-64.onnx"
        private const val DECODER_FILE = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx"
        private const val JOINER_FILE = "joiner-epoch-12-avg-2-chunk-16-left-64.onnx"
        private const val TOKENS_FILE = "tokens.txt"
        private const val KEYWORDS_FILE = "hey_brian_keywords.txt"

        // Generated with the official model's SentencePiece vocabulary.
        const val HEY_BRIAN_TOKENS = "▁HE Y ▁B RI AN"
    }
}
