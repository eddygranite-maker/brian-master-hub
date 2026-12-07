package com.example.aibutlerbrian.voice

import android.content.Context
import android.util.Log
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.cinema.CinemaModeManager
import com.example.aibutlerbrian.cinema.CinemaPhase
import com.example.aibutlerbrian.cinema.CinemaPrefs
import com.example.aibutlerbrian.ui.TvRemoteManager
import java.util.Locale
import kotlinx.coroutines.CancellationException

enum class BrianVoiceIntent {
    CINEMA_ON,
    CINEMA_OFF,
    INTERMISSION,
    PAUSE,
    TV_OFF,
}

data class BrianVoiceRouteResult(
    val intent: BrianVoiceIntent,
    val transcript: String,
    val message: String,
    val success: Boolean,
)

/**
 * Routes recognized lowercase voice transcripts to existing Brian app actions
 * (Cinema Mode, Intermission / Android TV pause, and Android TV power off).
 */
object BrianVoiceCommandRouter {
    const val TAG = "BrianVoice"

    private val NON_ALPHANUMERIC = Regex("[^a-z0-9\\s]")
    private val MULTI_WHITESPACE = Regex("\\s+")

    internal fun normalizeTranscript(raw: String): String = raw
        .lowercase(Locale.UK)
        .replace(NON_ALPHANUMERIC, " ")
        .replace(MULTI_WHITESPACE, " ")
        .trim()

    fun matchIntent(rawTranscript: String): BrianVoiceIntent? {
        val text = normalizeTranscript(rawTranscript)
        if (text.isBlank()) return null

        return when {
            text.contains("cinema off") ||
                text.contains("cinema mode off") ||
                text.contains("turn off cinema") ||
                text.contains("exit cinema") ||
                text.contains("lights on") -> BrianVoiceIntent.CINEMA_OFF

            text.contains("cinema mode") ||
                text.contains("movie time") -> BrianVoiceIntent.CINEMA_ON

            text.contains("intermission") -> BrianVoiceIntent.INTERMISSION

            text.contains("pause") -> BrianVoiceIntent.PAUSE

            text.contains("tv off") ||
                text.contains("turn off tv") ||
                text.contains("turn off the tv") ||
                text.contains("switch off tv") ||
                text.contains("switch off the tv") ||
                text.contains("power off tv") ||
                text.contains("power off the tv") -> BrianVoiceIntent.TV_OFF

            else -> null
        }
    }

    suspend fun routeCandidates(
        context: Context,
        transcripts: List<String>,
    ): BrianVoiceRouteResult? {
        for (candidate in transcripts) {
            val intent = matchIntent(candidate)
            if (intent != null) {
                return executeIntent(context, intent, candidate)
            }
        }
        Log.d(TAG, "Command router: no matching action for candidates=$transcripts")
        return null
    }

    suspend fun route(
        context: Context,
        transcript: String,
    ): BrianVoiceRouteResult? {
        val intent = matchIntent(transcript) ?: run {
            Log.d(TAG, "Command router: no matching action for '$transcript'")
            return null
        }
        return executeIntent(context, intent, transcript)
    }

    private suspend fun executeIntent(
        context: Context,
        intent: BrianVoiceIntent,
        transcript: String,
    ): BrianVoiceRouteResult {
        val appContext = context.applicationContext
        val normalized = normalizeTranscript(transcript)
        Log.d(TAG, "Command router matched $intent for transcript='$normalized'")

        return try {
            when (intent) {
                BrianVoiceIntent.CINEMA_ON -> {
                    val result = CinemaModeManager.activateCinema(appContext)
                    Log.d(TAG, "CinemaModeManager ON completed: ${result.summary}")
                    BrianVoiceRouteResult(
                        intent = intent,
                        transcript = transcript,
                        message = result.summary,
                        success = true,
                    )
                }

                BrianVoiceIntent.CINEMA_OFF -> {
                    val summary = CinemaModeManager.exitCinema(appContext)
                    Log.d(TAG, "CinemaModeManager OFF completed: $summary")
                    BrianVoiceRouteResult(
                        intent = intent,
                        transcript = transcript,
                        message = summary,
                        success = true,
                    )
                }

                BrianVoiceIntent.INTERMISSION -> {
                    val summary = CinemaModeManager.toggleIntermission(appContext)
                    Log.d(TAG, "CinemaModeManager Intermission toggled: $summary")
                    BrianVoiceRouteResult(
                        intent = intent,
                        transcript = transcript,
                        message = summary,
                        success = true,
                    )
                }

                BrianVoiceIntent.PAUSE -> {
                    if (CinemaModeManager.state.value.phase != CinemaPhase.INACTIVE) {
                        val summary = CinemaModeManager.toggleIntermission(appContext)
                        Log.d(TAG, "Pause routed to CinemaModeManager Intermission: $summary")
                        BrianVoiceRouteResult(
                            intent = intent,
                            transcript = transcript,
                            message = summary,
                            success = true,
                        )
                    } else {
                        val pauseMode = CinemaPrefs.loadSettings(appContext).pauseKeyMode
                        val result = TvRemoteManager.sendKeyOnTv(
                            context = appContext,
                            key = pauseMode.tvKey,
                            keyLabel = pauseMode.label,
                        )
                        val message = result.fold(
                            onSuccess = { it },
                            onFailure = { it.message ?: "Failed to pause TV." },
                        )
                        Log.d(TAG, "Pause routed to AndroidTvProto (${pauseMode.tvKey.wire}): success=${result.isSuccess}, msg=$message")
                        BrianVoiceRouteResult(
                            intent = intent,
                            transcript = transcript,
                            message = message,
                            success = result.isSuccess,
                        )
                    }
                }

                BrianVoiceIntent.TV_OFF -> {
                    val result = TvRemoteManager.sendKeyOnTv(
                        context = appContext,
                        key = AndroidTvKey.TvPower,
                        keyLabel = "TV Power",
                    )
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to power off TV." },
                    )
                    Log.d(TAG, "TV Off routed to AndroidTvProto (${AndroidTvKey.TvPower.wire}): success=${result.isSuccess}, msg=$message")
                    BrianVoiceRouteResult(
                        intent = intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorMessage = e.message ?: "Voice command failed."
            Log.d(TAG, "Command router error executing $intent: $errorMessage")
            BrianVoiceRouteResult(
                intent = intent,
                transcript = transcript,
                message = errorMessage,
                success = false,
            )
        }
    }
}
