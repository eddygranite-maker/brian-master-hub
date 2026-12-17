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
import androidx.activity.result.contract.ActivityResultContracts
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
import com.example.aibutlerbrian.BuildConfig
import com.example.aibutlerbrian.ui.theme.AIButlerBrianTheme
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

private const val GEMINI_LIVE_MODEL = "models/gemini-2.5-flash-native-audio-preview"
private const val GEMINI_LIVE_WS_BASE =
    "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

/**
 * Direct standalone Gemini Live API voice screen ("Talk to Brian" / Live Voice).
 * Connects directly to Google's BidiGenerateContent WebSocket using BuildConfig.GEMINI_API_KEY
 * from local.properties (or an optional in-app override) — no custom server required.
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

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startLiveSession()
        } else {
            showError(
                title = "Microphone Permission Denied",
                detail = "RECORD_AUDIO permission was denied. Allow microphone access in Android Settings, then reopen Talk to Brian.",
            )
        }
    }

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

        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMicPermission) {
            statusText = "Requesting microphone permission…"
            transcriptText = "Please allow microphone access so Brian can hear you."
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        startLiveSession()
    }

    private fun startLiveSession() {
        val voiceConfig = LiveVoicePrefs.load(this)
        val effectiveKey = voiceConfig.apiKey
            .ifBlank { BuildConfig.GEMINI_LIVE_API_KEY.trim() }
            .ifBlank { BuildConfig.GEMINI_API_KEY.trim() }
        if (effectiveKey.isBlank()) {
            showError(
                title = "Missing GEMINI_LIVE_API_KEY",
                detail = "Missing GEMINI_LIVE_API_KEY (or GEMINI_API_KEY) in local.properties",
            )
            return
        }

        val resolvedConfig = voiceConfig.copy(
            apiKey = effectiveKey,
            model = voiceConfig.model.ifBlank { GEMINI_LIVE_MODEL },
        )

        lifecycleScope.launch {
            try {
                // Brief pause so the wake-word AudioRecord releases the microphone cleanly.
                delay(450)
                connectGeminiLive(resolvedConfig)
            } catch (error: Exception) {
                showError(
                    title = "Startup Exception (${error.javaClass.simpleName})",
                    detail = error.message ?: error.toString(),
                    throwable = error,
                )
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

    private fun connectGeminiLive(config: GeminiLiveConfig) {
        statusText = "Connecting to Gemini Live…"
        transcriptText = "Opening direct WebSocket (${config.model})…"
        val url = "$GEMINI_LIVE_WS_BASE?key=${Uri.encode(config.apiKey)}"
        val request = Request.Builder()
            .url(url)
            .build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                this@RealtimeVoiceActivity.webSocket = webSocket
                Log.d(TAG, "Gemini Live WebSocket opened (HTTP ${response.code}); sending setup for ${config.model}")
                val setupPayload = buildSetupPayload(config)
                val sent = webSocket.send(setupPayload.toString())
                if (!sent) {
                    runOnUiThread {
                        if (!isFinishing) {
                            showError(
                                title = "Setup Send Failed",
                                detail = "WebSocket opened (HTTP ${response.code}), but sending the JSON setup message failed.",
                            )
                        }
                    }
                }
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
                val httpCode = response?.code
                val httpMessage = response?.message?.takeIf { it.isNotBlank() }
                val bodySnippet = runCatching {
                    response?.body?.string()?.trim()?.take(300)
                }.getOrNull()?.takeIf { it.isNotBlank() }

                val title = if (httpCode != null) {
                    "WebSocket Failed (HTTP $httpCode)"
                } else {
                    "WebSocket Failed (${t.javaClass.simpleName})"
                }
                val detail = buildString {
                    if (httpCode != null) {
                        append("HTTP $httpCode")
                        if (httpMessage != null) append(" $httpMessage")
                        append('\n')
                    }
                    if (!t.message.isNullOrBlank()) {
                        append("${t.javaClass.simpleName}: ${t.message}")
                    } else {
                        append(t.toString())
                    }
                    if (bodySnippet != null) {
                        append("\nResponse: $bodySnippet")
                    }
                }
                runOnUiThread {
                    if (!isFinishing) {
                        showError(title = title, detail = detail, throwable = t)
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.w(TAG, "Gemini Live WebSocket closing (code=$code, reason=$reason)")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.w(TAG, "Gemini Live WebSocket closed (code=$code, reason=$reason)")
                runOnUiThread {
                    if (!isFinishing) {
                        val reasonText = reason.ifBlank { "No close reason returned by server." }
                        showError(
                            title = "WebSocket Closed (Code $code)",
                            detail = "Close code $code: $reasonText\nModel: ${config.model}",
                        )
                    }
                }
            }
        })
    }

    private fun handleRawServerMessage(rawJson: String) {
        val message = runCatching { JSONObject(rawJson) }.getOrElse { parseErr ->
            Log.e(TAG, "Failed to parse Gemini Live frame: ${rawJson.take(250)}", parseErr)
            return
        }
        runOnUiThread { handleGeminiEvent(message) }
    }

    private fun handleGeminiEvent(event: JSONObject) {
        if (isFinishing || isDestroyed) return

        // Surface explicit server error frames immediately
        event.optJSONObject("error")?.let { errObj ->
            val errCode = errObj.optInt("code", -1)
            val errStatus = errObj.optString("status")
            val errMsg = errObj.optString("message").ifBlank { errObj.toString() }
            val title = buildString {
                append("Gemini API Error")
                if (errCode > 0) append(" ($errCode)")
                if (errStatus.isNotBlank()) append(" $errStatus")
            }
            showError(title = title, detail = errMsg)
            return
        }

        // 1. Setup handshake complete -> start streaming mic audio
        if (event.has("setupComplete")) {
            Log.d(TAG, "Gemini Live setupComplete received")
            isConnected = true
            statusText = "Listening"
            transcriptText = "Speak to Brian — toggle lights, save Tuya Scene IDs, capture a Lighting Snapshot, or control the TV."
            startNativeAudio()
            return
        }

        // 2. Server-sent GoAway warning
        if (event.has("goAway")) {
            val timeLeft = event.optJSONObject("goAway")?.optString("timeLeft").orEmpty()
            statusText = if (timeLeft.isNotBlank()) "Session ending ($timeLeft)" else "Session ending soon"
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
                    if (textPart.isNotBlank() && assistantTranscript.isEmpty()) {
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
                val result = GeminiLiveTools.executeToolCall(this@RealtimeVoiceActivity, name, args)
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

    private fun buildSetupPayload(config: GeminiLiveConfig): JSONObject {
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
                    JSONArray().put(JSONObject().put("text", GeminiLiveTools.buildSystemPrompt())),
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
            showError(
                title = "Microphone Permission Missing",
                detail = "RECORD_AUDIO permission is required before capturing audio.",
            )
            return
        }

        try {
            val minRecordBuffer = AudioRecord.getMinBufferSize(
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minRecordBuffer <= 0) error("AudioRecord.getMinBufferSize returned $minRecordBuffer.")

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
                error("AudioRecord failed to initialize (state=${recorder.state}).")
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
                error("AudioTrack failed to initialize (state=${player.state}).")
            }

            audioTrack = player
            player.play()
            recorder.startRecording()

            recordExecutor.execute {
                // 1,600 samples at 16 kHz = 100 ms chunks of 16-bit little-endian mono PCM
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
                    val mediaChunk = JSONObject()
                        .put("mimeType", "audio/pcm;rate=$INPUT_SAMPLE_RATE")
                        .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    sendEvent(
                        JSONObject().put(
                            "realtimeInput",
                            JSONObject().put("mediaChunks", JSONArray().put(mediaChunk)),
                        )
                    )
                }
            }
        } catch (error: SecurityException) {
            recording.set(false)
            releaseAudio()
            runOnUiThread {
                showError(
                    title = "Microphone SecurityException",
                    detail = error.message ?: "RECORD_AUDIO permission was rejected by Android.",
                    throwable = error,
                )
            }
        } catch (error: Exception) {
            recording.set(false)
            releaseAudio()
            runOnUiThread {
                showError(
                    title = "Audio Error (${error.javaClass.simpleName})",
                    detail = error.message ?: error.toString(),
                    throwable = error,
                )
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

    private fun showError(title: String, detail: String, throwable: Throwable? = null) {
        Log.e(TAG, "$title: $detail", throwable)
        recording.set(false)
        releaseAudio()
        webSocket?.cancel()
        webSocket = null
        isConnected = false
        statusText = title
        transcriptText = detail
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
                textAlign = TextAlign.Center,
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
