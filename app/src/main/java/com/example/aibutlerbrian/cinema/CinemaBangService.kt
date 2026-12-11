package com.example.aibutlerbrian.cinema

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.MainActivity
import com.example.aibutlerbrian.R
import com.example.aibutlerbrian.tuya.TuyaLocalClient
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CinemaBangUiState(
    val isRunning: Boolean = false,
    val isConnected: Boolean = false,
    val bassLevel: Float = 0f,
    val baselineLevel: Float = 0f,
    val thresholdLevel: Float = 0.25f,
    val flashCount: Int = 0,
    val lastFlashAtMillis: Long = 0L,
    val lastError: String? = null,
    val statusText: String = "Standby",
)

data class BassFrameAnalysis(
    val shortRms: Float,
    val baselineRms: Float,
    val thresholdRms: Float,
    val bassMeter: Float,
    val baselineMeter: Float,
    val thresholdMeter: Float,
    val triggered: Boolean,
)

/**
 * Pure DSP bass-spike detector:
 * - 2-pole low-pass filter (~180 Hz cutoff at 16 kHz) attenuates speech & high-frequency dialogue.
 * - Rolling 3-second ambient baseline (150 x 20ms frames) adapts to background music/room noise.
 * - Triggers only on sudden sharp sub-bass/bass impacts exceeding the sensitivity multiplier
 *   with a mandatory 600ms cooldown so flashes look punchy rather than strobing.
 */
class BassSpikeDetector(
    sampleRateHz: Int = SAMPLE_RATE,
    cutoffHz: Float = LOW_PASS_CUTOFF_HZ,
    private val cooldownMs: Long = FLASH_COOLDOWN_MS,
) {
    private val alpha: Float
    private var lpStage1 = 0f
    private var lpStage2 = 0f

    private val baselineRing = FloatArray(BASELINE_WINDOW_FRAMES)
    private var ringIndex = 0
    private var ringCount = 0
    private var ringSum = 0f

    private var prevFrameRms = 0f
    private var lastTriggerMillis = -cooldownMs

    init {
        val rc = 1.0 / (2.0 * PI * cutoffHz.toDouble())
        val dt = 1.0 / sampleRateHz.toDouble()
        alpha = (dt / (rc + dt)).toFloat().coerceIn(0.01f, 0.5f)
    }

    fun reset() {
        lpStage1 = 0f
        lpStage2 = 0f
        baselineRing.fill(0f)
        ringIndex = 0
        ringCount = 0
        ringSum = 0f
        prevFrameRms = 0f
        lastTriggerMillis = -cooldownMs
    }

    fun processFrame(
        samples: ShortArray,
        sampleCount: Int,
        thresholdMultiplier: Float,
        nowMillis: Long,
    ): BassFrameAnalysis {
        val count = sampleCount.coerceIn(0, samples.size)
        if (count == 0) {
            return BassFrameAnalysis(
                shortRms = 0f,
                baselineRms = 0f,
                thresholdRms = MIN_SPIKE_RMS_FLOOR,
                bassMeter = 0f,
                baselineMeter = 0f,
                thresholdMeter = normalizeForMeter(MIN_SPIKE_RMS_FLOOR),
                triggered = false,
            )
        }

        // 2-pole cascaded IIR low-pass filter (~180 Hz) + frame RMS
        var sumSq = 0.0
        for (i in 0 until count) {
            val normalized = samples[i] / 32768.0f
            lpStage1 += alpha * (normalized - lpStage1)
            lpStage2 += alpha * (lpStage1 - lpStage2)
            val v = lpStage2.toDouble()
            sumSq += v * v
        }
        val shortRms = sqrt(sumSq / count.toDouble()).toFloat()

        val currentBaseline = if (ringCount > 0) ringSum / ringCount else shortRms
        val effectiveBaseline = max(currentBaseline, MIN_BASELINE_FLOOR)
        val thresholdRms = max(effectiveBaseline * thresholdMultiplier, MIN_SPIKE_RMS_FLOOR)

        val warmedUp = ringCount >= WARMUP_FRAMES
        val cooldownReady = (nowMillis - lastTriggerMillis) >= cooldownMs
        val isSharpOnset = shortRms >= prevFrameRms * 1.12f || shortRms >= thresholdRms * 1.20f

        val triggered = warmedUp && cooldownReady && shortRms >= thresholdRms && isSharpOnset
        if (triggered) {
            lastTriggerMillis = nowMillis
        }

        // Feed the rolling 3-second ambient baseline (clamping spikes so explosions don't poison baseline)
        val baselineSample = if (ringCount >= WARMUP_FRAMES) {
            shortRms.coerceAtMost(max(currentBaseline * 1.85f, MIN_SPIKE_RMS_FLOOR))
        } else {
            shortRms
        }
        if (ringCount < BASELINE_WINDOW_FRAMES) {
            baselineRing[ringIndex] = baselineSample
            ringSum += baselineSample
            ringCount++
        } else {
            ringSum -= baselineRing[ringIndex]
            baselineRing[ringIndex] = baselineSample
            ringSum += baselineSample
        }
        ringIndex = (ringIndex + 1) % BASELINE_WINDOW_FRAMES
        prevFrameRms = shortRms

        val updatedBaseline = if (ringCount > 0) ringSum / ringCount else 0f
        return BassFrameAnalysis(
            shortRms = shortRms,
            baselineRms = updatedBaseline,
            thresholdRms = thresholdRms,
            bassMeter = normalizeForMeter(shortRms),
            baselineMeter = normalizeForMeter(updatedBaseline),
            thresholdMeter = normalizeForMeter(thresholdRms),
            triggered = triggered,
        )
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 320 // 20ms at 16 kHz
        const val LOW_PASS_CUTOFF_HZ = 180f
        const val BASELINE_WINDOW_FRAMES = 150 // 150 * 20ms = 3.0s rolling ambient baseline
        const val WARMUP_FRAMES = 10 // 200ms warm-up to skip mic start transient
        const val FLASH_COOLDOWN_MS = 600L

        const val MIN_BASELINE_FLOOR = 0.008f
        const val MIN_SPIKE_RMS_FLOOR = 0.032f

        /**
         * Maps raw RMS (typically 0.0..0.35 for low-passed bass) into 0.0..1.0 for UI meter bars.
         */
        internal fun normalizeForMeter(rms: Float): Float =
            sqrt((rms.coerceAtLeast(0f) / 0.32f).coerceIn(0f, 1f))
    }
}

/**
 * Foreground microphone service for "Cinema Bang" local impact-flash mode.
 * Keeps listening even with the screen locked, maintains a warm TCP 6668 socket to Little Lamp,
 * and fires zero-lag DP 27 / DP 20-24 flashes on sudden sub-bass/bass impacts.
 */
class CinemaBangService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val localClient = TuyaLocalClient()
    private val detector = BassSpikeDetector()

    @Volatile
    private var currentConfig: CinemaBangConfig = CinemaBangConfig()

    @Volatile
    private var isDestroyed = false

    @Volatile
    private var audioRecord: AudioRecord? = null

    private var listenerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var activeFlashJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        isDestroyed = false
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAndTearDown()
                return START_NOT_STICKY
            }

            ACTION_RELOAD_CONFIG -> {
                currentConfig = CinemaBangPrefs.loadConfig(this)
                if (_state.value.isRunning) {
                    updateNotification(buildNotificationText(_state.value.flashCount, currentConfig))
                    serviceScope.launch {
                        val res = localClient.ensureConnected(currentConfig)
                        _state.update { st ->
                            st.copy(
                                isConnected = res.isSuccess,
                                lastError = res.exceptionOrNull()?.message,
                                statusText = if (res.isSuccess) {
                                    "Listening • ${currentConfig.localIp} (v${currentConfig.protocol.version})"
                                } else {
                                    res.exceptionOrNull()?.message ?: "Waiting for Little Lamp"
                                },
                            )
                        }
                    }
                }
                return START_STICKY
            }

            else -> {
                currentConfig = CinemaBangPrefs.loadConfig(this)
                startAsForeground("Starting Cinema Bang…")
                startCinemaBangLoop()
                return START_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isDestroyed = true
        listenerJob?.cancel()
        heartbeatJob?.cancel()
        activeFlashJob?.cancel()
        releaseAudio()
        serviceScope.launch { localClient.disconnect() }
        serviceScope.cancel()
        _state.value = CinemaBangUiState(
            isRunning = false,
            isConnected = false,
            statusText = "Standby",
        )
        super.onDestroy()
    }

    private fun stopAndTearDown() {
        listenerJob?.cancel()
        heartbeatJob?.cancel()
        activeFlashJob?.cancel()
        releaseAudio()
        _state.value = CinemaBangUiState(
            isRunning = false,
            isConnected = false,
            statusText = "Standby",
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startCinemaBangLoop() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            val msg = "Microphone permission is required for Cinema Bang."
            _state.value = CinemaBangUiState(isRunning = false, lastError = msg, statusText = msg)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        if (listenerJob?.isActive == true) {
            return
        }

        detector.reset()
        _state.value = CinemaBangUiState(
            isRunning = true,
            isConnected = false,
            statusText = "Connecting to ${currentConfig.localIp.ifBlank { "Little Lamp" }}…",
        )

        // Warm up TCP 6668 socket and set initial Cinema baseline dim
        serviceScope.launch {
            val cfg = currentConfig
            val baselineResult = localClient.setCinemaBaseline(cfg)
            baselineResult.onSuccess {
                _state.update {
                    it.copy(
                        isConnected = true,
                        lastError = null,
                        statusText = "Listening • ${cfg.localIp} (v${cfg.protocol.version})",
                    )
                }
                updateNotification(buildNotificationText(_state.value.flashCount, cfg))
            }.onFailure { err ->
                val msg = err.message ?: "Could not connect to Little Lamp on LAN"
                Log.w(TAG, "Cinema Bang initial LAN connect warning: $msg")
                _state.update {
                    it.copy(
                        isConnected = false,
                        lastError = msg,
                        statusText = "Mic live • $msg",
                    )
                }
                updateNotification("Cinema Bang • $msg")
            }
        }

        // Keep TCP socket warm with periodic heartbeats
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive && !isDestroyed) {
                delay(HEARTBEAT_INTERVAL_MS)
                val cfg = currentConfig
                if (cfg.hasLanTarget) {
                    val hb = localClient.sendHeartbeat(cfg)
                    _state.update { st ->
                        st.copy(
                            isConnected = hb.isSuccess,
                            lastError = if (hb.isSuccess) null else st.lastError,
                        )
                    }
                }
            }
        }

        // Audio capture + low-pass bass-spike detector loop
        listenerJob = serviceScope.launch {
            val minBuffer = AudioRecord.getMinBufferSize(
                BassSpikeDetector.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) {
                val msg = "Invalid audio buffer size on this device."
                _state.update { it.copy(isRunning = false, lastError = msg, statusText = msg) }
                stopAndTearDown()
                return@launch
            }

            val recorder = try {
                openAudioRecord(max(minBuffer * 2, BassSpikeDetector.FRAME_SAMPLES * 4))
            } catch (e: Exception) {
                val msg = e.message ?: "Could not open microphone for Cinema Bang."
                _state.update { it.copy(isRunning = false, lastError = msg, statusText = msg) }
                stopAndTearDown()
                return@launch
            }

            audioRecord = recorder
            val frame = ShortArray(BassSpikeDetector.FRAME_SAMPLES)
            var lastMeterEmitMillis = 0L

            try {
                recorder.startRecording()
                while (isActive && !isDestroyed) {
                    val read = recorder.read(frame, 0, frame.size)
                    if (read < 0) break
                    if (read == 0) continue

                    val now = System.currentTimeMillis()
                    val cfg = currentConfig
                    val analysis = detector.processFrame(
                        samples = frame,
                        sampleCount = read,
                        thresholdMultiplier = cfg.spikeThresholdMultiplier,
                        nowMillis = now,
                    )

                    if (analysis.triggered) {
                        dispatchImpactFlash(cfg, now)
                    }

                    // Emit live bass meter updates at ~20 fps for smooth UI tuning without churn
                    if (analysis.triggered || now - lastMeterEmitMillis >= METER_UPDATE_INTERVAL_MS) {
                        lastMeterEmitMillis = now
                        _state.update { st ->
                            st.copy(
                                isRunning = true,
                                bassLevel = analysis.bassMeter,
                                baselineLevel = analysis.baselineMeter,
                                thresholdLevel = analysis.thresholdMeter,
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cinema Bang audio loop error: ${e.message}", e)
                _state.update { it.copy(lastError = e.message ?: "Audio listener stopped.") }
            } finally {
                releaseAudio()
            }
        }
    }

    private fun dispatchImpactFlash(config: CinemaBangConfig, triggeredAtMillis: Long) {
        if (activeFlashJob?.isActive == true) return
        activeFlashJob = serviceScope.launch {
            val result = localClient.triggerImpactFlash(config)
            result.onSuccess {
                val updatedCount = _state.value.flashCount + 1
                _state.update { st ->
                    st.copy(
                        isConnected = true,
                        flashCount = updatedCount,
                        lastFlashAtMillis = triggeredAtMillis,
                        lastError = null,
                        statusText = "Listening • $updatedCount flash${if (updatedCount == 1) "" else "es"}",
                    )
                }
                updateNotification(buildNotificationText(updatedCount, config))
            }.onFailure { err ->
                val msg = err.message ?: "Local flash failed"
                Log.w(TAG, "Cinema Bang flash failed: $msg")
                _state.update { st ->
                    st.copy(
                        isConnected = false,
                        lastError = msg,
                        statusText = "Flash error: $msg",
                    )
                }
            }
        }
    }

    private fun openAudioRecord(bufferBytes: Int): AudioRecord {
        val sources = listOf(
            MediaRecorder.AudioSource.UNPROCESSED to "UNPROCESSED",
            MediaRecorder.AudioSource.MIC to "MIC",
        )
        var lastError: Throwable? = null
        for ((source, label) in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    BassSpikeDetector.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    Log.d(TAG, "CinemaBang AudioRecord initialized using $label")
                    return candidate
                }
                candidate.release()
                Log.w(TAG, "CinemaBang AudioRecord ($label) failed to initialize; trying fallback")
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "CinemaBang AudioRecord ($label) threw ${e.message}; trying fallback")
            }
        }
        throw IllegalStateException("AudioRecord failed on UNPROCESSED and MIC", lastError)
    }

    @Synchronized
    private fun releaseAudio() {
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching {
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            }
            runCatching { rec.release() }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Cinema Bang Bass Listener",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Listens for movie bass impacts to flash Little Lamp locally"
                setSound(null, null)
            }
        )
    }

    private fun startAsForeground(status: String) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(status: String) {
        if (isDestroyed) return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotificationText(flashCount: Int, config: CinemaBangConfig): String {
        val target = config.localIp.ifBlank { "LAN bulb" }
        return if (flashCount > 0) {
            "Active on $target • $flashCount impact flash${if (flashCount == 1) "" else "es"}"
        } else {
            "Listening for bass impacts on $target (${config.sensitivityPercent}%)"
        }
    }

    private fun buildNotification(status: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Cinema Bang")
        .setContentText(status)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                1410,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        )
        .addAction(
            0,
            "Stop",
            PendingIntent.getService(
                this,
                1411,
                Intent(this, CinemaBangService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val TAG = "CinemaBangService"
        private const val CHANNEL_ID = "brian_cinema_bang"
        private const val NOTIFICATION_ID = 1412
        private const val HEARTBEAT_INTERVAL_MS = 15_000L
        private const val METER_UPDATE_INTERVAL_MS = 50L

        const val ACTION_START = "com.example.aibutlerbrian.action.START_CINEMA_BANG"
        const val ACTION_STOP = "com.example.aibutlerbrian.action.STOP_CINEMA_BANG"
        const val ACTION_RELOAD_CONFIG = "com.example.aibutlerbrian.action.RELOAD_CINEMA_BANG"

        private val _state = MutableStateFlow(CinemaBangUiState())
        val state: StateFlow<CinemaBangUiState> = _state.asStateFlow()

        fun start(context: Context): Boolean {
            val appContext = context.applicationContext
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            val intent = Intent(appContext, CinemaBangService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(appContext, intent)
            return true
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            if (_state.value.isRunning) {
                runCatching {
                    appContext.startService(
                        Intent(appContext, CinemaBangService::class.java).setAction(ACTION_STOP)
                    )
                }.onFailure {
                    appContext.stopService(Intent(appContext, CinemaBangService::class.java))
                }
            } else {
                appContext.stopService(Intent(appContext, CinemaBangService::class.java))
            }
        }

        fun reloadConfig(context: Context) {
            if (!_state.value.isRunning) return
            val appContext = context.applicationContext
            runCatching {
                appContext.startService(
                    Intent(appContext, CinemaBangService::class.java).setAction(ACTION_RELOAD_CONFIG)
                )
            }
        }
    }
}
