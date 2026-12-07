package com.example.aibutlerbrian.cinema

import android.content.Context
import com.example.aibutlerbrian.androidtv.AndroidTvKey

enum class CinemaAutoLaunch(
    val key: String,
    val label: String,
    val tvDeepLink: String?
) {
    NONE("none", "None", null),
    OPEN_STREAMING("streaming_screen", "Open Streaming Screen", null),
    NETFLIX("netflix", "Netflix", "https://www.netflix.com"),
    BBC_IPLAYER("bbc_iplayer", "BBC iPlayer", "https://www.bbc.co.uk/iplayer"),
    PLEX("plex", "Plex", "plex://"),
    PRIME_VIDEO("prime_video", "Prime Video", "https://app.primevideo.com"),
    YOUTUBE("youtube", "YouTube", "https://www.youtube.com");

    companion object {
        fun fromKey(key: String?): CinemaAutoLaunch =
            entries.firstOrNull { it.key == key } ?: OPEN_STREAMING
    }
}

enum class CinemaPauseKeyMode(
    val key: String,
    val label: String,
    val tvKey: AndroidTvKey
) {
    PLAY_PAUSE_85("play_pause_85", "Play/Pause (85)", AndroidTvKey.MediaPlayPause),
    PAUSE_127("pause_127", "Pause (127)", AndroidTvKey.MediaPause);

    companion object {
        fun fromKey(key: String?): CinemaPauseKeyMode =
            entries.firstOrNull { it.key == key } ?: PLAY_PAUSE_85
    }
}

data class CinemaSettings(
    val dimPercent: Int = DEFAULT_DIM_PERCENT,
    val autoLaunch: CinemaAutoLaunch = CinemaAutoLaunch.OPEN_STREAMING,
    val pauseKeyMode: CinemaPauseKeyMode = CinemaPauseKeyMode.PLAY_PAUSE_85
) {
    companion object {
        const val MIN_DIM_PERCENT = 5
        const val MAX_DIM_PERCENT = 40
        const val DEFAULT_DIM_PERCENT = 15
        const val RESTORE_BRIGHTNESS_PERCENT = 80
    }
}

object CinemaPrefs {
    private const val PREFS_NAME = "brian_cinema_mode"
    private const val KEY_DIM_PERCENT = "dim_percent"
    private const val KEY_AUTO_LAUNCH = "auto_launch"
    private const val KEY_PAUSE_KEY_MODE = "pause_key_mode"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(context: Context): CinemaSettings {
        val sp = prefs(context)
        val dim = sp.getInt(KEY_DIM_PERCENT, CinemaSettings.DEFAULT_DIM_PERCENT)
            .coerceIn(CinemaSettings.MIN_DIM_PERCENT, CinemaSettings.MAX_DIM_PERCENT)
        val autoLaunch = CinemaAutoLaunch.fromKey(sp.getString(KEY_AUTO_LAUNCH, null))
        val pauseMode = CinemaPauseKeyMode.fromKey(sp.getString(KEY_PAUSE_KEY_MODE, null))
        return CinemaSettings(
            dimPercent = dim,
            autoLaunch = autoLaunch,
            pauseKeyMode = pauseMode
        )
    }

    fun saveSettings(context: Context, settings: CinemaSettings): CinemaSettings {
        val cleaned = settings.copy(
            dimPercent = settings.dimPercent.coerceIn(
                CinemaSettings.MIN_DIM_PERCENT,
                CinemaSettings.MAX_DIM_PERCENT
            )
        )
        prefs(context).edit()
            .putInt(KEY_DIM_PERCENT, cleaned.dimPercent)
            .putString(KEY_AUTO_LAUNCH, cleaned.autoLaunch.key)
            .putString(KEY_PAUSE_KEY_MODE, cleaned.pauseKeyMode.key)
            .apply()
        return cleaned
    }
}
