package com.example.aibutlerbrian.voice

import android.content.Context
import androidx.core.content.edit
import com.example.aibutlerbrian.BuildConfig

data class GeminiLiveConfig(
    val apiKey: String = "",
    val model: String = LiveVoicePrefs.DEFAULT_MODEL,
    val voiceName: String = LiveVoicePrefs.DEFAULT_VOICE,
    val isUsingCustomKey: Boolean = false,
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    val shortModelLabel: String
        get() = model.removePrefix("models/").ifBlank { LiveVoicePrefs.DEFAULT_MODEL.removePrefix("models/") }
}

/**
 * Resolves direct Gemini Live API settings for standalone on-device Live Voice.
 * Uses GEMINI_API_KEY compiled from local.properties by default, with optional
 * on-device override and voice selection stored in SharedPreferences.
 */
object LiveVoicePrefs {
    private const val PREFS_NAME = "ai_brian_gemini_live_prefs"
    private const val KEY_API_KEY = "gemini_api_key_override"
    private const val KEY_VOICE_NAME = "gemini_voice_name"

    const val DEFAULT_MODEL = "models/gemini-2.5-flash-native-audio-preview"
    const val DEFAULT_VOICE = "Charon"
    val AVAILABLE_VOICES = listOf("Charon", "Fenrir", "Puck", "Kore", "Aoede")

    internal fun resolveApiKey(
        storedOverride: String?,
        liveApiKeyDefault: String = BuildConfig.GEMINI_LIVE_API_KEY,
        geminiApiKeyDefault: String = BuildConfig.GEMINI_API_KEY,
    ): String {
        return storedOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: liveApiKeyDefault.trim().takeIf { it.isNotEmpty() }
            ?: geminiApiKeyDefault.trim()
    }

    fun load(context: Context): GeminiLiveConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedOverride = prefs.getString(KEY_API_KEY, null)?.trim().orEmpty()
        val resolvedKey = resolveApiKey(savedOverride)
        val rawModel = BuildConfig.GEMINI_LIVE_MODEL.trim().ifBlank { DEFAULT_MODEL }
        val resolvedModel = if (rawModel.startsWith("models/")) rawModel else "models/$rawModel"
        val savedVoice = prefs.getString(KEY_VOICE_NAME, null)?.trim()
            ?.takeIf { it in AVAILABLE_VOICES }
            ?: DEFAULT_VOICE

        return GeminiLiveConfig(
            apiKey = resolvedKey,
            model = resolvedModel,
            voiceName = savedVoice,
            isUsingCustomKey = savedOverride.isNotEmpty(),
        )
    }

    fun save(context: Context, apiKeyOverride: String, voiceName: String): GeminiLiveConfig {
        val cleanKey = apiKeyOverride.trim()
        val cleanVoice = voiceName.trim().takeIf { it in AVAILABLE_VOICES } ?: DEFAULT_VOICE
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                if (cleanKey.isBlank()) {
                    remove(KEY_API_KEY)
                } else {
                    putString(KEY_API_KEY, cleanKey)
                }
                putString(KEY_VOICE_NAME, cleanVoice)
            }
        return load(context)
    }
}
