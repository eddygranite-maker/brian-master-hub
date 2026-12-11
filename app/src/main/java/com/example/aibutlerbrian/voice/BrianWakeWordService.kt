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
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.MainActivity
import com.example.aibutlerbrian.R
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
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BrianWakeWordService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isStarting = AtomicBoolean(false)
    private val pendingReload = AtomicBoolean(false)
    private val recognitionSessionId = AtomicInteger(0)

    @Volatile
    private var isDestroyed = false

    @Volatile
    private var isListening = false

    @Volatile
    private var isRecognizing = false

    @Volatile
    private var audioRecord: AudioRecord? = null

    private var keywordSpotter: KeywordSpotter? = null
    private var loadedTuning: WakeWordTuning? = null

    // Must only be created, accessed, and destroyed on the main thread.
    private var speechRecognizer: SpeechRecognizer? = null
    private var endOfSpeechResumeRunnable: Runnable? = null

    private val startSpeechRunnable = Runnable {
        startSpeechRecognitionOnMainThread()
    }

    private val resumeWakeWordRunnable = Runnable {
        if (!isDestroyed && !isRecognizing) {
            startWakeWordListener()
        }
    }

    override fun onCreate() {
        super.onCreate()
        isDestroyed = false
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                val tuning = WakeWordPrefs.loadTuning(this)
                startForeground(
                    NOTIFICATION_ID,
                    listeningNotification("Listening for “Hey Brian” (${tuning.levelLabel})"),
                )
                startWakeWordListener()
            }

            ACTION_RELOAD -> {
                val tuning = WakeWordPrefs.loadTuning(this)
                startForeground(
                    NOTIFICATION_ID,
                    listeningNotification("Reloading “Hey Brian” (${tuning.levelLabel})…"),
                )
                reloadWakeWordListener()
            }

            else -> {
                startForeground(NOTIFICATION_ID, listeningNotification("Preparing Hey Brian…"))
                startWakeWordListener()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isDestroyed = true
        isListening = false
        isRecognizing = false
        recognitionSessionId.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)
        endOfSpeechResumeRunnable = null
        destroySpeechRecognizerOnMainThread()
        releaseAudio()
        serviceScope.cancel()
        worker.shutdownNow()
        keywordSpotter?.release()
        keywordSpotter = null
        loadedTuning = null
        super.onDestroy()
    }

    private fun reloadWakeWordListener() {
        if (isDestroyed) return
        pendingReload.set(true)
        mainHandler.removeCallbacks(resumeWakeWordRunnable)

        if (isRecognizing) {
            // Will automatically rebuild with the newly saved sensitivity once recognition finishes.
            Log.d(TAG, "Wake-word reload queued until active speech recognition finishes")
            return
        }

        if (isListening || isStarting.get()) {
            // Unblock recorder.read(...) so the worker loop exits, rebuilds the spotter, and restarts.
            isListening = false
            releaseAudio()
            return
        }

        worker.execute {
            if (isDestroyed) return@execute
            if (pendingReload.getAndSet(false)) {
                keywordSpotter?.release()
                keywordSpotter = null
                loadedTuning = null
            }
            mainHandler.post(resumeWakeWordRunnable)
        }
    }

    private fun startWakeWordListener() {
        if (isDestroyed || isRecognizing) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            updateNotification("Microphone permission is required")
            return
        }
        if (isListening || !isStarting.compareAndSet(false, true)) return

        worker.execute {
            var wakeDetected = false
            var shouldRestartForReload = false
            try {
                val tuning = WakeWordPrefs.loadTuning(this)
                updateNotification("Preparing offline wake word (${tuning.levelLabel})…")
                val modelDir = ensureModel()
                val existingSpotter = keywordSpotter
                val needsRebuild = pendingReload.getAndSet(false) ||
                    existingSpotter == null ||
                    loadedTuning != tuning
                val spotter = if (needsRebuild) {
                    existingSpotter?.release()
                    keywordSpotter = null
                    loadedTuning = null
                    createKeywordSpotter(modelDir, tuning).also {
                        keywordSpotter = it
                        loadedTuning = tuning
                    }
                } else {
                    existingSpotter
                }
                wakeDetected = listen(spotter, tuning)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                Log.d(TAG, "Wake-word listener failed: ${e.message}")
                updateNotification("Hey Brian could not start")
            } finally {
                isListening = false
                releaseAudio()
                if (pendingReload.getAndSet(false) && !isDestroyed && !isRecognizing) {
                    keywordSpotter?.release()
                    keywordSpotter = null
                    loadedTuning = null
                    shouldRestartForReload = true
                }
                isStarting.set(false)
            }

            if (shouldRestartForReload && !isDestroyed && !isRecognizing) {
                Log.d(TAG, "Restarting wake-word listener with updated sensitivity")
                mainHandler.removeCallbacks(resumeWakeWordRunnable)
                mainHandler.post(resumeWakeWordRunnable)
            } else if (wakeDetected && !isDestroyed) {
                isRecognizing = true
                updateNotification("Brian heard you — listening for your command")
                Log.d(
                    TAG,
                    "Wake-word AudioRecord stopped and released; waiting ${MIC_RELEASE_DELAY_MS}ms before starting SpeechRecognizer"
                )
                mainHandler.removeCallbacks(resumeWakeWordRunnable)
                mainHandler.removeCallbacks(startSpeechRunnable)
                mainHandler.postDelayed(startSpeechRunnable, MIC_RELEASE_DELAY_MS)
            }
        }
    }

    private fun createKeywordSpotter(modelDir: File, tuning: WakeWordTuning): KeywordSpotter {
        val tokensFile = File(modelDir, TOKENS_FILE)
        val validTokens = runCatching {
            if (tokensFile.isFile) WakeWordPrefs.parseValidTokens(tokensFile.readText()) else emptySet()
        }.getOrDefault(emptySet())

        val keywordFile = File(modelDir, KEYWORDS_FILE)
        val keywordsContent = WakeWordPrefs.buildKeywordsFileContent(
            primaryTokens = HEY_BRIAN_TOKENS,
            tuning = tuning,
            validTokens = validTokens,
        )
        keywordFile.writeText(keywordsContent)

        Log.d(
            TAG,
            "Creating KeywordSpotter: sensitivity=${tuning.sensitivityPercent}% (${tuning.levelLabel}), " +
                "score=${tuning.keywordsScore}, threshold=${tuning.keywordsThreshold}, " +
                "trailingBlanks=${tuning.numTrailingBlanks}, variants=${keywordsContent.lines().count { it.isNotBlank() }}"
        )

        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = File(modelDir, ENCODER_FILE).absolutePath,
                decoder = File(modelDir, DECODER_FILE).absolutePath,
                joiner = File(modelDir, JOINER_FILE).absolutePath,
            ),
            tokens = tokensFile.absolutePath,
            numThreads = 2,
            modelType = "zipformer2",
        )
        return KeywordSpotter(
            config = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                keywordsFile = keywordFile.absolutePath,
                keywordsScore = tuning.keywordsScore,
                keywordsThreshold = tuning.keywordsThreshold,
                numTrailingBlanks = tuning.numTrailingBlanks,
            )
        )
    }

    private fun openAudioRecord(bufferBytes: Int): AudioRecord {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.MIC to "MIC",
        )
        var lastError: Throwable? = null
        for ((source, label) in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    Log.d(TAG, "AudioRecord initialized using $label source")
                    return candidate
                }
                candidate.release()
                Log.w(TAG, "AudioRecord ($label) failed to initialize; trying fallback")
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "AudioRecord ($label) threw ${e.message}; trying fallback")
            }
        }
        throw IllegalStateException(
            "AudioRecord failed to initialize on VOICE_RECOGNITION and MIC",
            lastError,
        )
    }

    private fun listen(spotter: KeywordSpotter, tuning: WakeWordTuning): Boolean {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) error("Invalid audio buffer")

        val recorder = openAudioRecord(minBuffer * 2)

        audioRecord = recorder
        val stream = spotter.createStream()
        val buffer = ShortArray(1600)
        var detected = false

        try {
            recorder.startRecording()
            isListening = true
            updateNotification("Listening for “Hey Brian” (${tuning.levelLabel} • ${tuning.sensitivityPercent}%)")

            while (isListening && !isDestroyed && !Thread.currentThread().isInterrupted) {
                val count = recorder.read(buffer, 0, buffer.size)
                if (count < 0) {
                    // AudioRecord was stopped/released (e.g., during live reload) or hit a read error.
                    break
                }
                if (count == 0) continue
                val samples = FloatArray(count) { buffer[it] / 32768.0f }
                stream.acceptWaveform(samples, SAMPLE_RATE)

                while (spotter.isReady(stream)) {
                    spotter.decode(stream)
                    val keyword = spotter.getResult(stream).keyword
                    if (keyword.isNotBlank()) {
                        Log.d(TAG, "Wake word triggered: '$keyword' (${tuning.levelLabel} ${tuning.sensitivityPercent}%)")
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

        return detected
    }

    @Synchronized
    private fun releaseAudio() {
        val recorder = audioRecord
        audioRecord = null
        if (recorder != null) {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: Exception) {
                // The recorder may already be stopped.
            }
            try {
                recorder.release()
            } catch (_: Exception) {
                // Ignore release errors during teardown.
            }
        }
    }

    private fun startSpeechRecognitionOnMainThread() {
        if (isDestroyed) return

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.d(TAG, "SpeechRecognizer unavailable on this device; resuming wake-word listening")
            updateNotification("Speech recognition unavailable")
            finishRecognitionAndResumeWakeWord()
            return
        }

        destroySpeechRecognizerOnMainThread()

        val sessionId = recognitionSessionId.incrementAndGet()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "SpeechRecognizer ready for speech (session=$sessionId)")
            }

            override fun onBeginningOfSpeech() {
                Log.d(TAG, "SpeechRecognizer beginning of speech (session=$sessionId)")
            }

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                if (sessionId != recognitionSessionId.get()) return
                Log.d(TAG, "SpeechRecognizer onEndOfSpeech (session=$sessionId) — scheduling wake-word resume")
                scheduleEndOfSpeechResume(sessionId)
            }

            override fun onError(error: Int) {
                if (sessionId != recognitionSessionId.get()) return
                cancelEndOfSpeechResume()
                Log.d(
                    TAG,
                    "SpeechRecognizer onError: code=$error (${speechErrorName(error)}, session=$sessionId)"
                )
                finishRecognitionAndResumeWakeWord()
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != recognitionSessionId.get()) return
                cancelEndOfSpeechResume()
                val matches = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                    .filter { it.isNotBlank() }
                val primaryText = matches.firstOrNull().orEmpty()
                Log.d(
                    TAG,
                    "SpeechRecognizer onResults received: '$primaryText' (all=$matches, session=$sessionId)"
                )
                finishRecognitionAndResumeWakeWord()
                if (matches.isNotEmpty()) {
                    dispatchRecognizedCommand(matches)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-GB")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }

        try {
            Log.d(TAG, "SpeechRecognizer starting listening on main thread (session=$sessionId)")
            recognizer.startListening(recognizerIntent)
        } catch (e: Exception) {
            Log.d(TAG, "SpeechRecognizer startListening failed: ${e.message}")
            finishRecognitionAndResumeWakeWord()
        }
    }

    private fun scheduleEndOfSpeechResume(sessionId: Int) {
        cancelEndOfSpeechResume()
        val fallback = Runnable {
            if (!isDestroyed && isRecognizing && sessionId == recognitionSessionId.get()) {
                Log.d(
                    TAG,
                    "SpeechRecognizer onEndOfSpeech timeout (session=$sessionId) — resuming wake-word listening"
                )
                finishRecognitionAndResumeWakeWord()
            }
        }
        endOfSpeechResumeRunnable = fallback
        mainHandler.postDelayed(fallback, END_OF_SPEECH_RESUME_DELAY_MS)
    }

    private fun cancelEndOfSpeechResume() {
        endOfSpeechResumeRunnable?.let { mainHandler.removeCallbacks(it) }
        endOfSpeechResumeRunnable = null
    }

    private fun finishRecognitionAndResumeWakeWord() {
        cancelEndOfSpeechResume()
        recognitionSessionId.incrementAndGet()
        destroySpeechRecognizerOnMainThread()
        isRecognizing = false
        if (isDestroyed) return
        mainHandler.removeCallbacks(resumeWakeWordRunnable)
        mainHandler.postDelayed(resumeWakeWordRunnable, WAKE_WORD_RESUME_DELAY_MS)
    }

    private fun destroySpeechRecognizerOnMainThread() {
        val recognizer = speechRecognizer
        speechRecognizer = null
        if (recognizer != null) {
            try {
                recognizer.cancel()
            } catch (_: Exception) {
                // Ignore cancel failure.
            }
            try {
                recognizer.destroy()
            } catch (_: Exception) {
                // Ignore destroy failure.
            }
        }
    }

    private fun dispatchRecognizedCommand(matches: List<String>) {
        serviceScope.launch {
            val routed = BrianVoiceCommandRouter.routeCandidates(applicationContext, matches)
            if (routed != null) {
                mainHandler.post {
                    if (!isDestroyed) {
                        Toast.makeText(applicationContext, routed.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun speechErrorName(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
        SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT"
        else -> "ERROR_UNKNOWN($error)"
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
        private const val TAG = "BrianVoice"
        const val ACTION_RESUME = "com.example.aibutlerbrian.action.RESUME_WAKE_WORD"
        const val ACTION_RELOAD = "com.example.aibutlerbrian.action.RELOAD_WAKE_WORD"
        private const val ACTION_STOP = "com.example.aibutlerbrian.action.STOP_WAKE_WORD"
        private const val LISTENING_CHANNEL = "brian_wake_word"
        private const val ACTION_CHANNEL = "brian_voice_action"
        private const val NOTIFICATION_ID = 1401
        private const val SAMPLE_RATE = 16_000
        private const val MIC_RELEASE_DELAY_MS = 200L
        private const val WAKE_WORD_RESUME_DELAY_MS = 120L
        private const val END_OF_SPEECH_RESUME_DELAY_MS = 2_500L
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
