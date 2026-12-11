package com.example.aibutlerbrian.voice

import android.content.Context
import androidx.core.content.edit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Computed Sherpa-ONNX KeywordSpotter parameters derived from a normalized
 * wake-word sensitivity value in [WakeWordPrefs.MIN_SENSITIVITY]..[WakeWordPrefs.MAX_SENSITIVITY].
 */
data class WakeWordTuning(
    val sensitivity: Float,
    val keywordsScore: Float,
    val keywordsThreshold: Float,
    val numTrailingBlanks: Int,
    val includeNearVariants: Boolean,
) {
    val sensitivityPercent: Int
        get() = (sensitivity * 100f).roundToInt().coerceIn(30, 100)

    val levelLabel: String
        get() = when {
            sensitivity >= 0.88f -> "Max"
            sensitivity >= 0.65f -> "High"
            else -> "Normal"
        }

    companion object {
        fun fromSensitivity(rawSensitivity: Float): WakeWordTuning {
            val clamped = rawSensitivity.coerceIn(
                WakeWordPrefs.MIN_SENSITIVITY,
                WakeWordPrefs.MAX_SENSITIVITY,
            )
            // At 0.50 (Normal): threshold=0.25, score=2.50, trailingBlanks=2 (original baseline).
            // At 0.75 (High, new default): threshold=0.155, score=3.15, trailingBlanks=1.
            // At 0.95 (Max): threshold=0.079, score=3.67, trailingBlanks=1.
            val threshold = (0.44f - clamped * 0.38f).coerceIn(0.05f, 0.35f)
            val score = (1.20f + clamped * 2.60f).coerceIn(2.0f, 3.8f)
            val trailingBlanks = if (clamped >= 0.65f) 1 else 2
            val includeNearVariants = clamped >= 0.65f

            return WakeWordTuning(
                sensitivity = clamped,
                keywordsScore = score,
                keywordsThreshold = threshold,
                numTrailingBlanks = trailingBlanks,
                includeNearVariants = includeNearVariants,
            )
        }
    }
}

enum class WakeWordSensitivityPreset(
    val label: String,
    val sensitivity: Float,
) {
    NORMAL("Normal", 0.50f),
    HIGH("High", 0.75f),
    MAX("Max", 0.95f),
}

/**
 * SharedPreferences persistence and keyword-file builder for offline "Hey Brian"
 * wake-word sensitivity tuning.
 */
object WakeWordPrefs {
    private const val PREFS_NAME = "ai_brian_wake_word_prefs"
    private const val KEY_SENSITIVITY = "wake_word_sensitivity"

    const val MIN_SENSITIVITY = 0.30f
    const val MAX_SENSITIVITY = 1.00f
    const val DEFAULT_SENSITIVITY = 0.75f

    private val NEAR_VARIANT_CANDIDATES: List<Pair<String, String>> = listOf(
        "▁HE Y ▁B R Y AN" to "@HEY_BRYAN",
        "▁HE Y ▁B R I AN" to "@HEY_BRIAN_ALT",
        "▁HE Y ▁B RA IN" to "@HEY_BRAIN",
        "▁H I ▁B RI AN" to "@HI_BRIAN",
        "▁HI ▁B RI AN" to "@HI_BRIAN_2",
        "▁O K ▁B RI AN" to "@OK_BRIAN",
        "▁O K AY ▁B RI AN" to "@OKAY_BRIAN",
        "▁A ▁B RI AN" to "@A_BRIAN",
    )

    fun loadSensitivity(context: Context): Float {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getFloat(KEY_SENSITIVITY, DEFAULT_SENSITIVITY)
        return raw.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
    }

    fun saveSensitivity(context: Context, sensitivity: Float): Float {
        val clamped = sensitivity.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putFloat(KEY_SENSITIVITY, clamped)
            }
        return clamped
    }

    fun loadTuning(context: Context): WakeWordTuning =
        WakeWordTuning.fromSensitivity(loadSensitivity(context))

    /**
     * Parses a Sherpa-ONNX `tokens.txt` file into the set of valid SentencePiece token strings.
     */
    internal fun parseValidTokens(tokensFileContent: String): Set<String> =
        tokensFileContent
            .lineSequence()
            .mapNotNull { line ->
                val token = line.trim().substringBefore(' ').trim()
                token.takeIf { it.isNotEmpty() }
            }
            .toSet()

    /**
     * Builds the Sherpa-ONNX `keywords.txt` content for the given [tuning].
     * Always includes the canonical `HEY_BRIAN_TOKENS` entry, and when [WakeWordTuning.includeNearVariants]
     * is enabled, appends common pronunciation/BPE near-variants whose tokens are all present in [validTokens].
     */
    internal fun buildKeywordsFileContent(
        primaryTokens: String,
        tuning: WakeWordTuning,
        validTokens: Set<String> = emptySet(),
    ): String {
        val primaryScore = String.format(Locale.US, "%.2f", tuning.keywordsScore)
        val primaryThreshold = String.format(Locale.US, "%.3f", tuning.keywordsThreshold)

        val lines = mutableListOf<String>()
        lines += "$primaryTokens :$primaryScore #$primaryThreshold @HEY_BRIAN"

        if (tuning.includeNearVariants && validTokens.isNotEmpty()) {
            val variantScore = String.format(
                Locale.US,
                "%.2f",
                (tuning.keywordsScore - 0.15f).coerceAtLeast(2.0f),
            )
            val variantThreshold = String.format(
                Locale.US,
                "%.3f",
                (tuning.keywordsThreshold + 0.03f).coerceAtMost(0.35f),
            )
            val seenTokens = mutableSetOf(primaryTokens.trim())

            for ((candidateTokens, tag) in NEAR_VARIANT_CANDIDATES) {
                val trimmed = candidateTokens.trim()
                if (trimmed in seenTokens) continue
                val parts = trimmed.split(' ').filter { it.isNotBlank() }
                if (parts.isNotEmpty() && parts.all { it in validTokens }) {
                    seenTokens += trimmed
                    lines += "$trimmed :$variantScore #$variantThreshold $tag"
                }
            }
        }

        return lines.joinToString(separator = "\n", postfix = "\n")
    }
}
