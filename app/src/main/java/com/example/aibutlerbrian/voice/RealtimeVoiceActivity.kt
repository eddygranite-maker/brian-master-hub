package com.example.aibutlerbrian.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.aibutlerbrian.home.GoogleHomeController
import com.example.aibutlerbrian.home.HomeCommandResult
import com.example.aibutlerbrian.ui.theme.AIButlerBrianTheme
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

class RealtimeVoiceActivity : ComponentActivity() {
    private var statusText by mutableStateOf("Preparing OpenAI live voice…")
    private var transcriptText by mutableStateOf(
        "Brian is connecting. The wake-word listener has been stopped."
    )
    private var isMuted by mutableStateOf(false)
    private var isConnected by mutableStateOf(false)

    private val recording = AtomicBoolean(false)
    private val microphoneMuted = AtomicBoolean(false)
    private val handledCalls = mutableSetOf<String>()
    private val recordExecutor = Executors.newSingleThreadExecutor()
    private val playbackExecutor = Executors.newSingleThreadExecutor()
    private val httpClient = OkHttpClient.Builder()
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    private var assistantTranscript = StringBuilder()
    private val playbackGeneration = java.util.concurrent.atomic.AtomicInteger(0)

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

        lifecycleScope.launch {
            try {
                delay(700)
                val token = withContext(Dispatchers.IO) { fetchOpenAiToken() }
                connectOpenAi(token)
            } catch (error: Exception) {
                showError(error.message ?: "Brian could not start live voice.")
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

    private fun connectOpenAi(token: JSONObject) {
        statusText = "Connecting to Brian…"
        val request = Request.Builder()
            .url("wss://api.openai.com/v1/realtime?model=" + Uri.encode(token.getString("model")))
            .header("Authorization", "Bearer " + token.getString("value"))
            .build()
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(socket: WebSocket, text: String) {
                this@RealtimeVoiceActivity.webSocket = socket
                val event = runCatching { JSONObject(text) }.getOrNull() ?: return
                runOnUiThread { handleOpenAiEvent(event) }
            }
            override fun onFailure(socket: WebSocket, error: Throwable, response: Response?) {
                runOnUiThread { if (!isFinishing) showError("Voice connection failed. Check your connection and reopen Live Voice.") }
            }
            override fun onClosed(socket: WebSocket, code: Int, reason: String) {
                runOnUiThread { if (!isFinishing) showError("Conversation ended. Reopen Live Voice to reconnect.") }
            }
        })
    }

    private fun handleOpenAiEvent(event: JSONObject) {
        if (isFinishing || isDestroyed) return
        when (event.optString("type")) {
            "session.created" -> {
                isConnected = true
                statusText = "Listening"
                transcriptText = "Speak to Brian. Linked lights and plugs support on/off commands."
                startNativeAudio()
            }
            "response.output_audio.delta" -> {
                statusText = "Brian is speaking"
                playAudioChunk(event.optString("delta"))
            }
            "response.output_audio_transcript.delta" -> {
                assistantTranscript.append(event.optString("delta"))
                transcriptText = assistantTranscript.toString().takeLast(600)
            }
            "conversation.item.input_audio_transcription.completed" -> {
                transcriptText = "You: " + event.optString("transcript")
            }
            "input_audio_buffer.speech_started" -> {
                flushPlayback()
                assistantTranscript = StringBuilder()
                statusText = "Listening"
            }
            "response.done" -> {
                assistantTranscript = StringBuilder()
                val response = event.optJSONObject("response") ?: return
                if (response.optString("status") == "failed") {
                    showError("Brian could not answer. Check the voice service and try again.")
                    return
                }
                val output = response.optJSONArray("output") ?: JSONArray()
                val calls = (0 until output.length()).mapNotNull { output.optJSONObject(it) }
                    .filter { it.optString("type") == "function_call" }
                if (calls.isEmpty()) { statusText = "Listening"; return }
                lifecycleScope.launch {
                    statusText = "Controlling your home"
                    var executed = false
                    for (call in calls) {
                        val id = call.optString("call_id")
                        if (id.isBlank() || !handledCalls.add(id)) continue
                        executed = true
                        val result = executeHomeTool(call)
                        sendEvent(JSONObject().put("type", "conversation.item.create").put("item",
                            JSONObject().put("type", "function_call_output").put("call_id", id)
                                .put("output", result.toString())))
                    }
                    if (executed && isConnected) sendEvent(JSONObject().put("type", "response.create"))
                }
            }
            "error" -> showError("The voice service reported an error. Reopen Live Voice to try again.")
        }
    }

    private suspend fun executeHomeTool(call: JSONObject): JSONObject {
        return try {
            require(call.optString("name") == HOME_TOOL_NAME) { "Unsupported command." }
            val args = JSONObject(call.getString("arguments"))
            val device = args.getString("device").trim()
            require(device.isNotBlank() && device.length <= 120) { "A device name is required." }
            require(args.get("turn_on") is Boolean) { "An explicit on/off choice is required." }
            val result = kotlinx.coroutines.withTimeout(15_000) {
                GoogleHomeController.setOnOff(this@RealtimeVoiceActivity, device, args.getBoolean("turn_on"))
            }
            val message = when (result) {
                is HomeCommandResult.Completed -> result.message
                is HomeCommandResult.NotLinked -> result.message
                is HomeCommandResult.DeviceNotFound -> "Device name was missing or ambiguous. Ask Ed to choose: " + result.availableNames.joinToString()
                is HomeCommandResult.Unsupported -> result.message
                is HomeCommandResult.Failed -> result.message
            }
            transcriptText = message
            JSONObject().put("ok", result is HomeCommandResult.Completed).put("message", message)
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            JSONObject().put("ok", false).put("message", "Command timed out. Its outcome is unknown; do not retry automatically.")
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            JSONObject().put("ok", false).put("message", "Could not execute that command. Ask Ed to check the device and connection.")
        }
    }

    private fun startNativeAudio() {
        if (!recording.compareAndSet(false, true)) return

        try {
            val minRecordBuffer = AudioRecord.getMinBufferSize(
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minRecordBuffer <= 0) error("Android could not create a microphone buffer.")

            val recorder = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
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
                    sendEvent(JSONObject().put("type", "input_audio_buffer.append")
                        .put("audio", Base64.encodeToString(bytes, Base64.NO_WRAP)))
                }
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

    private fun fetchOpenAiToken(): JSONObject {
        val apiUrl = BuildConfig.BRIAN_API_URL.trim().trimEnd('/')
        val appToken = BuildConfig.BRIAN_APP_TOKEN.trim()
        if (apiUrl.isBlank() || appToken.isBlank()) {
            error("Brian needs the secure server connection in gradle.properties.")
        }

        val endpoint = if (apiUrl.endsWith("/api/chat")) {
            apiUrl.removeSuffix("/api/chat") + "/api/realtime-token"
        } else {
            "$apiUrl/api/realtime-token"
        }

        require(URL(endpoint).protocol == "https") { "Brian's voice server must use HTTPS." }
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-brian-token", appToken)
        }

        return try {
            connection.outputStream.use { it.write("{}".toByteArray()) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val serverMessage = runCatching {
                    JSONObject(body).optString("error")
                }.getOrNull()
                error(serverMessage?.takeIf { it.isNotBlank() } ?: "Voice server error $status.")
            }

            JSONObject(body).also {
                require(it.optString("value").isNotBlank() && it.optString("model").isNotBlank()) {
                    "The voice server did not return a session token."
                }
            }
        } finally {
            connection.disconnect()
        }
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
        private const val HOME_TOOL_NAME = "control_home_device"
        private const val INPUT_SAMPLE_RATE = 24_000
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
