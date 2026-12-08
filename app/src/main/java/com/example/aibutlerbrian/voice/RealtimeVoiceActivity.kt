package com.example.aibutlerbrian.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.aibutlerbrian.ui.theme.AIButlerBrianTheme
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

/**
 * Direct standalone Gemini Live API voice screen ("Talk to Brian" / Live Voice).
 * Connects directly to Google's BidiGenerateContent WebSocket using GEMINI_API_KEY
 * compiled from local.properties (or an optional in-app key override) — no custom server needed.
 */
class RealtimeVoiceActivity : ComponentActivity() {
    private var statusText by mutableStateOf("Preparing Gemini Live Voice…")
    private var transcriptText by mutableStateOf(
        "Brian is connecting directly to Gemini Live. The wake-word listener has been paused."
    )
    private var isMuted by mutableStateOf(false)
    private var isConnected by mutableStateOf(false)

    private val recording = AtomicBoolean(false)
    private val microphoneMuted = AtomicBoolean(false)
    private val handledCalls = mutableSetOf<String>()
    private val recordExecutor = Executors.newSingleThreadExecutor()
    private val playbackExecutor = Executors.newSingleThreadExecutor()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var echoCanceler: AcousticEchoCanceler? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    private var assistantTranscript = StringBuilder()
    private var userTranscript = StringBuilder()
    private val playbackGeneration = AtomicInteger(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stopService(Intent(this, BrianWakeWordService::class.java))

        setContent {
            AIButlerBrianTheme {
                NativeVoiceScreen(
                    status = statusText,
                    transcript = transcriptText,
                    connected = isConnected,
                    muted = isMuted,
                    onMute = {
                        val muted = !isMuted
                        isMuted = muted
                        microphoneMuted.set(muted)
                    },
                    onFinish = { finish() },
                )
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            statusText = "Microphone permission needed"
            transcriptText = "Allow microphone access for AI Brian, then reopen Live Voice."
            return
        }

        val voiceConfig = LiveVoicePrefs.load(this)
        if (!voiceConfig.isConfigured) {
            showError(
                "Gemini API key not configured. Add GEMINI_API_KEY to local.properties (or open Brian → Settings → Gemini Live Voice)."
            )
            return
        }

        lifecycleScope.launch {
            try {
                // Load live light names, spotlight colours & saved scenes in parallel with the
                // brief pause that lets the wake-word AudioRecord release the microphone cleanly.
                val contextDeferred = async(Dispatchers.IO) {
                    GeminiLiveTools.loadSessionContext(this@RealtimeVoiceActivity)
                }
                delay(500)
                val sessionContext = contextDeferred.await()
                if (!isFinishing && !isDestroyed) {
                    connectGeminiLive(voiceConfig, sessionContext)
                }
            } catch (error: Exception) {
                showError(error.message ?: "Brian could not start Gemini Live Voice.")
            }
        }
    }

    override fun onStop() {
        super.onStop()
        recording.set(false)
        releaseAudio()
        webSocket?.cancel()
        webSocket = null
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        recording.set(false)
        releaseAudio()
        webSocket?.close(1000, "Brian conversation finished")
        webSocket = null
        recordExecutor.shutdownNow()
        playbackExecutor.shutdownNow()
        httpClient.dispatcher.executorService.shutdown()
        runCatching { resumeWakeWord() }
        super.onDestroy()
    }

    private fun connectGeminiLive(
        config: GeminiLiveConfig,
        sessionContext: GeminiLiveSessionContext,
    ) {
        statusText = "Connecting to Gemini Live…"
        val url = GEMINI_LIVE_WS_BASE + "?key=" + Uri.encode(config.apiKey)
        val request = Request.Builder()
            .url(url)
            .build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                this@RealtimeVoiceActivity.webSocket = webSocket
                Log.d(TAG, "Gemini Live WebSocket opened; sending setup for ${config.model}")
                val setupPayload = buildSetupPayload(config, sessionContext)
                webSocket.send(setupPayload.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                this@RealtimeVoiceActivity.webSocket = webSocket
                handleRawServerMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // Gemini Live API sends JSON responses as UTF-8 binary WebSocket frames.
                this@RealtimeVoiceActivity.webSocket = webSocket
                handleRawServerMessage(bytes.utf8())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val httpDetail = response?.let { " (HTTP ${it.code})" }.orEmpty()
                Log.w(TAG, "Gemini Live WebSocket failure$httpDetail: ${t.message}", t)
                runOnUiThread {
                    if (!isFinishing) {
                        showError(
                            "Gemini Live connection failed$httpDetail. ${t.message ?: "Check your internet connection and API key."}"
                        )
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "Gemini Live WebSocket closing ($code): $reason")
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "Gemini Live WebSocket closed ($code): $reason")
                runOnUiThread {
                    if (!isFinishing) {
                        val detail = buildString {
                            if (code != 1000) append(code)
                            if (reason.isNotBlank()) {
                                if (isNotEmpty()) append(": ")
                                append(reason)
                            }
                        }
                        val suffix = detail.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        showError("Conversation ended$suffix. Reopen Live Voice to reconnect.")
                    }
                }
            }
        })
    }

    private fun handleRawServerMessage(rawJson: String) {
        val message = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        runOnUiThread { handleGeminiEvent(message) }
    }

    private fun handleGeminiEvent(event: JSONObject) {
        if (isFinishing || isDestroyed) return

        // 1. Setup handshake complete -> start streaming mic audio
        if (event.has("setupComplete")) {
            Log.d(TAG, "Gemini Live setupComplete received")
            isConnected = true
            statusText = "Listening"
            transcriptText = "Speak to Brian — change bulb colours & brightness, set spotlight colours, activate lighting scenes, or control the TV."
            startNativeAudio()
            return
        }

        // 2. Server-sent GoAway warning
        if (event.has("goAway")) {
            statusText = "Session ending soon"
            return
        }

        // 3. Tool / function calls from Gemini
        event.optJSONObject("toolCall")?.let { toolCall ->
            val functionCalls = toolCall.optJSONArray("functionCalls")
            if (functionCalls != null && functionCalls.length() > 0) {
                handleFunctionCalls(functionCalls)
            }
        }

        // 4. Server content (audio chunks, transcripts, interruptions, turn completion)
        event.optJSONObject("serverContent")?.let { content ->
            if (content.optBoolean("interrupted", false)) {
                flushPlayback()
                assistantTranscript = StringBuilder()
                statusText = "Listening"
            }

            content.optJSONObject("inputTranscription")?.optString("text")
                ?.takeIf { it.isNotBlank() }
                ?.let { chunk ->
                    userTranscript.append(chunk)
                    transcriptText = "You: " + userTranscript.toString().trim().takeLast(500)
                }

            content.optJSONObject("outputTranscription")?.optString("text")
                ?.takeIf { it.isNotBlank() }
                ?.let { chunk ->
                    userTranscript = StringBuilder()
                    assistantTranscript.append(chunk)
                    transcriptText = assistantTranscript.toString().trim().takeLast(600)
                }

            val modelTurn = content.optJSONObject("modelTurn")
            val parts = modelTurn?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inlineData = part.optJSONObject("inlineData")
                    if (inlineData != null) {
                        val mimeType = inlineData.optString("mimeType")
                        val audioData = inlineData.optString("data")
                        if (mimeType.startsWith("audio/pcm", ignoreCase = true) && audioData.isNotBlank()) {
                            statusText = "Brian is speaking"
                            playAudioChunk(audioData)
                        }
                    }
                    val textPart = part.optString("text")
                    if (textPart.isNotBlank() && !part.optBoolean("thought", false) && assistantTranscript.isEmpty()) {
                        transcriptText = textPart.takeLast(600)
                    }
                }
            }

            if (content.optBoolean("turnComplete", false)) {
                assistantTranscript = StringBuilder()
                userTranscript = StringBuilder()
                if (isConnected) {
                    statusText = "Listening"
                }
            }
        }
    }

    private fun handleFunctionCalls(callsArray: JSONArray) {
        val calls = (0 until callsArray.length()).mapNotNull { callsArray.optJSONObject(it) }
        if (calls.isEmpty()) return

        lifecycleScope.launch {
            val responses = JSONArray()
            for (call in calls) {
                val id = call.optString("id")
                val name = call.optString("name")
                if (id.isNotBlank() && !handledCalls.add(id)) continue

                statusText = GeminiLiveTools.statusLabelForTool(name)
                val args = call.optJSONObject("args") ?: JSONObject()
                val result = withContext(Dispatchers.IO) {
                    GeminiLiveTools.executeToolCall(this@RealtimeVoiceActivity, name, args)
                }
                transcriptText = result.message

                val responseItem = JSONObject()
                    .put("name", name)
                    .put("response", result.payload)
                if (id.isNotBlank()) {
                    responseItem.put("id", id)
                }
                responses.put(responseItem)
            }
            if (responses.length() > 0 && isConnected) {
                sendEvent(
                    JSONObject().put(
                        "toolResponse",
                        JSONObject().put("functionResponses", responses),
                    )
                )
            }
        }
    }

    private fun buildSetupPayload(
        config: GeminiLiveConfig,
        sessionContext: GeminiLiveSessionContext,
    ): JSONObject {
        val setup = JSONObject()
            .put("model", config.model)
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", config.voiceName),
                            ),
                        ),
                    ),
            )
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put("text", GeminiLiveTools.buildSystemPrompt(sessionContext))
                    ),
                ),
            )
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put(
                "tools",
                JSONArray().put(
                    JSONObject().put(
                        "functionDeclarations",
                        GeminiLiveTools.buildToolDeclarations(),
                    )
                ),
            )

        return JSONObject().put("setup", setup)
    }

    private fun startNativeAudio() {
        if (!recording.compareAndSet(false, true)) return

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            recording.set(false)
            showError("Microphone permission is required for Live Voice.")
            return
        }

        try {
            val minRecordBuffer = AudioRecord.getMinBufferSize(
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minRecordBuffer <= 0) error("Android could not create a microphone buffer.")

            val recorder = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(INPUT_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(minRecordBuffer * 2, 6_400))
                .build()
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                error("Android could not initialise Brian's microphone.")
            }
            audioRecord = recorder

            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                        enabled = true
                    }
                }.getOrNull()
            }

            val minPlaybackBuffer = AudioTrack.getMinBufferSize(
                OUTPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val player = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(OUTPUT_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(max(minPlaybackBuffer * 2, 9_600))
                .build()
            if (player.state != AudioTrack.STATE_INITIALIZED) {
                player.release()
                error("Android could not initialise Brian's speaker audio.")
            }

            audioTrack = player
            player.play()
            recorder.startRecording()

            recordExecutor.execute {
                // 1,600 samples at 16 kHz = 100 ms chunks of 16-bit little-endian PCM
                val samples = ShortArray(1_600)
                while (recording.get() && !Thread.currentThread().isInterrupted) {
                    val count = recorder.read(samples, 0, samples.size)
                    if (count < 0) break
                    if (count == 0 || microphoneMuted.get()) continue
                    val bytes = ByteArray(count * 2)
                    for (index in 0 until count) {
                        val sample = samples[index].toInt()
                        bytes[index * 2] = (sample and 0xff).toByte()
                        bytes[index * 2 + 1] = ((sample shr 8) and 0xff).toByte()
                    }
                    val audioChunk = JSONObject()
                        .put("mimeType", "audio/pcm;rate=$INPUT_SAMPLE_RATE")
                        .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    sendEvent(
                        JSONObject().put(
                            "realtimeInput",
                            JSONObject().put("audio", audioChunk),
                        )
                    )
                }
            }
        } catch (error: SecurityException) {
            recording.set(false)
            releaseAudio()
            runOnUiThread {
                showError("Microphone permission was rejected. Enable it in Android Settings.")
            }
        } catch (error: Exception) {
            recording.set(false)
            releaseAudio()
            runOnUiThread {
                showError(error.message ?: "Native Android audio could not start.")
            }
        }
    }

    private fun playAudioChunk(encodedAudio: String) {
        val bytes = try {
            Base64.decode(encodedAudio, Base64.DEFAULT)
        } catch (_: Exception) {
            return
        }
        val generation = playbackGeneration.get()
        if (playbackExecutor.isShutdown) return
        playbackExecutor.execute {
            try {
                if (generation != playbackGeneration.get()) return@execute
                audioTrack?.write(bytes, 0, bytes.size, AudioTrack.WRITE_BLOCKING)
            } catch (_: Exception) {
                // The activity may have closed while queued audio was playing.
            }
        }
    }

    private fun flushPlayback() {
        playbackGeneration.incrementAndGet()
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (_: Exception) {
            // Playback may not have started yet.
        }
    }

    private fun sendEvent(event: JSONObject) {
        webSocket?.send(event.toString())
    }

    @Synchronized
    private fun releaseAudio() {
        val aec = echoCanceler
        echoCanceler = null
        runCatching { aec?.release() }

        val recorder = audioRecord
        audioRecord = null
        try {
            recorder?.stop()
        } catch (_: Exception) {
            // Already stopped.
        }
        recorder?.release()

        val player = audioTrack
        audioTrack = null
        try {
            player?.stop()
        } catch (_: Exception) {
            // Already stopped.
        }
        player?.release()
    }

    private fun showError(message: String) {
        recording.set(false)
        releaseAudio()
        webSocket?.cancel()
        webSocket = null
        isConnected = false
        statusText = "Live Voice stopped"
        transcriptText = message
    }

    private fun resumeWakeWord() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, BrianWakeWordService::class.java)
                .setAction(BrianWakeWordService.ACTION_RESUME),
        )
    }

    companion object {
        private const val TAG = "BrianGeminiLive"
        private const val GEMINI_LIVE_WS_BASE =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val INPUT_SAMPLE_RATE = 16_000
        private const val OUTPUT_SAMPLE_RATE = 24_000
    }
}

@Composable
private fun NativeVoiceScreen(
    status: String,
    transcript: String,
    connected: Boolean,
    muted: Boolean,
    onMute: () -> Unit,
    onFinish: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF071713),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Talk to Brian",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF7F1DF),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = status,
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFFDFC477),
            )
            Spacer(modifier = Modifier.height(32.dp))
            Column(
                modifier = Modifier
                    .size(190.dp)
                    .clip(CircleShape)
                    .background(
                        if (connected && !muted) Color(0xFFB68B32) else Color(0xFF285446)
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = if (muted) "Muted" else if (connected) "Listening" else "Preparing",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.height(32.dp))
            Text(
                text = transcript,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFF7F1DF),
            )
            Spacer(modifier = Modifier.height(32.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onMute,
                    enabled = connected,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Text(if (muted) "Unmute" else "Mute")
                }
                Button(
                    onClick = onFinish,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6F2929)),
                ) {
                    Text("Finish")
                }
            }
        }
    }
}
