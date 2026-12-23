package com.example.aibutlerbrian.voice

import android.content.Context
import android.util.Log
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.FireTvAdbClient
import com.example.aibutlerbrian.androidtv.RemoteMessage
import com.example.aibutlerbrian.cinema.CinemaModeManager
import com.example.aibutlerbrian.cinema.CinemaPhase
import com.example.aibutlerbrian.cinema.CinemaPrefs
import com.example.aibutlerbrian.lepro.LeproCloudClient
import com.example.aibutlerbrian.lepro.LeproCredentials
import com.example.aibutlerbrian.lepro.LeproDevice
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.lighting.BrothersPreset
import com.example.aibutlerbrian.lighting.LightingAutomation
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SpotlightPreset
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.MacroRunner
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaCloudClient
import com.example.aibutlerbrian.tuya.TuyaCredentials
import com.example.aibutlerbrian.tuya.TuyaDevice
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.ui.TvRemoteManager
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

enum class BrianVoiceScene(val displayName: String) {
    GOODNIGHT("Goodnight"),
    EVENING("Evening"),
    FILMS("Films"),
}

enum class BrianVoiceIntent {
    SCENE,
    CINEMA_PRESET,
    CINEMA_ON,
    CINEMA_OFF,
    INTERMISSION,
    PAUSE,
    ALL_LIGHTS_ON,
    ALL_LIGHTS_OFF,
    LIGHT_DEVICE_ON,
    LIGHT_DEVICE_OFF,
    SPOTLIGHT_SCENE,
    BROTHERS_SCENE,
    TV_ON,
    TV_OFF,
    TV_CHANNEL_UP,
    TV_CHANNEL_DOWN,
    TV_CHANNEL_NUMBER,
    TV_VOLUME_UP,
    TV_VOLUME_DOWN,
    TV_MUTE,
    TV_NAV,
    TV_APP_LAUNCH,
}

sealed class BrianVoiceCommand(val intent: BrianVoiceIntent) {
    data class Scene(val scene: BrianVoiceScene) : BrianVoiceCommand(BrianVoiceIntent.SCENE)
    data class CinemaPresetCommand(val preset: CinemaPreset) : BrianVoiceCommand(BrianVoiceIntent.CINEMA_PRESET)
    data object CinemaOn : BrianVoiceCommand(BrianVoiceIntent.CINEMA_ON)
    data object CinemaOff : BrianVoiceCommand(BrianVoiceIntent.CINEMA_OFF)
    data object Intermission : BrianVoiceCommand(BrianVoiceIntent.INTERMISSION)
    data object Pause : BrianVoiceCommand(BrianVoiceIntent.PAUSE)

    data class AllLights(val turnOn: Boolean) : BrianVoiceCommand(
        if (turnOn) BrianVoiceIntent.ALL_LIGHTS_ON else BrianVoiceIntent.ALL_LIGHTS_OFF
    )

    data class LightDevice(val targetName: String, val turnOn: Boolean) : BrianVoiceCommand(
        if (turnOn) BrianVoiceIntent.LIGHT_DEVICE_ON else BrianVoiceIntent.LIGHT_DEVICE_OFF
    )

    data class SpotlightScene(val colorQuery: String) : BrianVoiceCommand(
        BrianVoiceIntent.SPOTLIGHT_SCENE
    )

    data class BrothersScene(val preset: BrothersPreset) : BrianVoiceCommand(
        BrianVoiceIntent.BROTHERS_SCENE
    )

    data class TvPower(val turnOn: Boolean) : BrianVoiceCommand(
        if (turnOn) BrianVoiceIntent.TV_ON else BrianVoiceIntent.TV_OFF
    )

    data class TvChannelStep(val up: Boolean) : BrianVoiceCommand(
        if (up) BrianVoiceIntent.TV_CHANNEL_UP else BrianVoiceIntent.TV_CHANNEL_DOWN
    )

    data class TvChannelNumber(val digits: String) : BrianVoiceCommand(
        BrianVoiceIntent.TV_CHANNEL_NUMBER
    )

    data class TvVolume(val up: Boolean, val steps: Int = 1) : BrianVoiceCommand(
        if (up) BrianVoiceIntent.TV_VOLUME_UP else BrianVoiceIntent.TV_VOLUME_DOWN
    )

    data object TvMute : BrianVoiceCommand(BrianVoiceIntent.TV_MUTE)

    data class TvNav(val key: AndroidTvKey, val label: String) : BrianVoiceCommand(
        BrianVoiceIntent.TV_NAV
    )

    data class TvAppLaunch(val appLabel: String, val launchTarget: String) : BrianVoiceCommand(
        BrianVoiceIntent.TV_APP_LAUNCH
    )

    internal fun describe(): String = when (this) {
        is Scene -> "Scene(${scene.displayName})"
        is CinemaPresetCommand -> "CinemaPreset(${preset.label})"
        CinemaOn -> "CinemaOn"
        CinemaOff -> "CinemaOff"
        Intermission -> "Intermission"
        Pause -> "Pause"
        is AllLights -> "AllLights(turnOn=$turnOn)"
        is LightDevice -> "LightDevice(target='$targetName', turnOn=$turnOn)"
        is SpotlightScene -> "SpotlightScene(color='$colorQuery', transport=TuyaScene)"
        is BrothersScene -> "BrothersScene(preset=${preset.label}, transport=TuyaScene)"
        is TvPower -> "TvPower(turnOn=$turnOn, transport=TuyaIR)"
        is TvChannelStep -> "TvChannelStep(up=$up, transport=TuyaIR)"
        is TvChannelNumber -> "TvChannelNumber(digits='$digits', transport=AndroidTvProto)"
        is TvVolume -> "TvVolume(up=$up, steps=$steps, transport=AndroidTvProto)"
        TvMute -> "TvMute(transport=AndroidTvProto)"
        is TvNav -> "TvNav(key=$key, label='$label', transport=AndroidTvProto)"
        is TvAppLaunch -> "TvAppLaunch(app='$appLabel', target='$launchTarget', transport=AndroidTvProto)"
    }
}

data class BrianVoiceRouteResult(
    val intent: BrianVoiceIntent,
    val transcript: String,
    val message: String,
    val success: Boolean,
)

/**
 * Routes recognized voice transcripts to Brian app actions:
 * - Cinema Mode, Intermission, and TV pause
 * - All lights & named lights/groups (TuyaCloudClient + LeproCloudClient)
 * - TV power and channel up/down (Tuya IR blaster)
 * - TV numbers, volume, mute, navigation, and app launch including discovery+ (AndroidTvProto)
 */
object BrianVoiceCommandRouter {
    const val TAG = "BrianVoice"
    const val DISCOVERY_PLUS_PACKAGE = "com.discovery.dplay"
    const val DISCOVERY_PLUS_DEEP_LINK = RemoteMessage.AppLinkLaunchRequest.DISCOVERY_PLUS_DEEP_LINK

    private val tuyaClient by lazy { TuyaCloudClient() }
    private val leproClient by lazy { LeproCloudClient() }

    private val NON_ALPHANUMERIC = Regex("[^a-z0-9\\s]")
    private val MULTI_WHITESPACE = Regex("\\s+")

    private val LEADING_WRAPPERS = Regex(
        """^(?:(?:hey|ok|okay)\s+)?brian\s+|^(?:please|can you|could you|would you)\s+"""
    )
    private val TRAILING_WRAPPERS = Regex(
        """\s+(?:please|thanks|thank you|for me|now)$"""
    )

    private val ALL_LIGHTS_ACTION_FIRST = Regex(
        """^(?:(?:turn|switch|put)\s+)?(on|off)\s+(?:all(?:\s+of)?\s+)?(?:the\s+)?(?:lights|bulbs|lamps)$"""
    )
    private val ALL_LIGHTS_TARGET_FIRST = Regex(
        """^(?:(?:turn|switch|put)\s+)?(?:all(?:\s+of)?\s+)?(?:the\s+)?(?:lights|bulbs|lamps|every light)\s+(on|off)$"""
    )

    private val TV_POWER_ACTION_FIRST = Regex(
        """^(?:turn|switch|power|shut)\s+(on|off)\s+(?:the\s+)?(?:tv|telly|television)$"""
    )
    private val TV_POWER_TARGET_FIRST = Regex(
        """^(?:(?:turn|switch|power|shut)\s+)?(?:the\s+)?(?:tv|telly|television)\s+(on|off)$"""
    )
    private val TV_WAKE_PATTERN = Regex(
        """^(?:wake(?:\s+up)?)\s+(?:the\s+)?(?:tv|telly|television)$"""
    )
    private val TV_SLEEP_PATTERN = Regex(
        """^(?:sleep|put\s+(?:the\s+)?(?:tv|telly|television)\s+to\s+sleep)\s*(?:the\s+)?(?:tv|telly|television)?$"""
    )

    private val BEDROOM_TV_PHRASE = Regex(
        """\b(?:bedroom\s+(?:tv|telly|television|firestick|fire\s+stick|fire\s+tv)|firestick|fire\s+stick|fire\s+tv)\b"""
    )
    private val LIVING_ROOM_TV_PHRASE = Regex(
        """\b(?:living\s+room\s+(?:tv|telly|television)|lounge\s+(?:tv|telly|television)|tcl\s+tv)\b"""
    )

    private val CHANNEL_NUMBER_PATTERN = Regex(
        """^(?:(?:go to|switch to|change to|put on|tune to|select)\s+)?(?:tv\s+)?(?:channel|press|number)\s+(.+)$"""
    )

    private val VOLUME_UP_STEP_PATTERN = Regex(
        """^(?:(?:tv\s+)?volume\s+(?:up|plus)|(?:turn|put)\s+(?:up\s+(?:the\s+)?volume|(?:the\s+)?volume\s+up)|increase\s+(?:the\s+)?volume|(?:tv\s+)?louder)(?:\s+(?:by\s+)?([a-z0-9]+))?$"""
    )
    private val VOLUME_DOWN_STEP_PATTERN = Regex(
        """^(?:(?:tv\s+)?volume\s+(?:down|minus)|(?:turn|put)\s+(?:down\s+(?:the\s+)?volume|(?:the\s+)?volume\s+down)|(?:decrease|lower)\s+(?:the\s+)?volume|(?:tv\s+)?(?:quieter|softer))(?:\s+(?:by\s+)?([a-z0-9]+))?$"""
    )

    private val APP_LAUNCH_VERB_PATTERN = Regex(
        """^(?:open|launch|start|watch|put on|play)\s+(?:the\s+)?(.+?)(?:\s+app)?(?:\s+on\s+(?:the\s+)?(?:tv|telly|television))?$"""
    )

    private val LIGHT_ACTION_FIRST_PATTERN = Regex(
        """^(?:turn|switch|put)\s+(on|off)\s+(?:the\s+|my\s+)?(.+)$"""
    )
    private val LIGHT_TARGET_FIRST_PATTERN = Regex(
        """^(?:turn|switch|put)\s+(?:the\s+|my\s+)?(.+?)\s+(on|off)$"""
    )
    private val LIGHT_BARE_TARGET_PATTERN = Regex(
        """^(?:the\s+|my\s+)?(.+?)\s+(on|off)$"""
    )

    private val SPOTLIGHT_COLOR_COMMAND_PATTERN = Regex(
        """^(?:(?:turn|switch|set|change|put)\s+)?(?:the\s+|my\s+)?(?:ir\s+)?(?:spots|spotlights?)(?:\s+to)?\s+(.+)$"""
    )

    private val SPOTLIGHT_FADE_VERB_FIRST_PATTERN = Regex(
        """^(?:fade|rainbow)\s+(?:the\s+|my\s+)?(?:ir\s+)?(?:spots|spotlights?)$"""
    )

    private val BROTHERS_MODE_COMMAND_PATTERN = Regex(
        """^(?:(?:turn|switch|set|change|put)\s+)?(?:the\s+|my\s+)?brothers?(?:\s+to)?\s+(.+)$"""
    )

    private val BLOCKED_BARE_FIRST_WORDS = setOf(
        "what", "who", "where", "when", "why", "how",
        "is", "are", "was", "were", "do", "does", "did",
        "can", "could", "would", "will", "should",
        "tell", "add", "remind", "set", "play", "open",
        "launch", "start", "go", "watch", "show", "keep",
        "leave", "hold", "hang", "carry", "get", "take",
        "come", "move", "whats"
    )

    private val GENERIC_LIGHT_WORDS = setOf(
        "light", "lights", "lamp", "lamps", "bulb", "bulbs", "the", "my", "in"
    )

    private data class TvAppSpec(
        val label: String,
        val launchTarget: String,
        val aliases: List<String>,
        val allowBarePhrase: Boolean = false,
    )

    private val TV_APP_SPECS = listOf(
        TvAppSpec(
            label = "discovery+",
            launchTarget = RemoteMessage.AppLinkLaunchRequest.DISCOVERY_PLUS_DEEP_LINK,
            aliases = listOf("discovery plus", "discovery"),
            allowBarePhrase = true,
        ),
        TvAppSpec(
            label = "Netflix",
            launchTarget = RemoteMessage.AppLinkLaunchRequest.NETFLIX_DEEP_LINK,
            aliases = listOf("netflix"),
        ),
        TvAppSpec(
            label = "Disney+",
            launchTarget = RemoteMessage.AppLinkLaunchRequest.DISNEY_PLUS_DEEP_LINK,
            aliases = listOf("disney plus", "disney"),
        ),
        TvAppSpec(
            label = "BBC iPlayer",
            launchTarget = RemoteMessage.AppLinkLaunchRequest.BBC_IPLAYER_DEEP_LINK,
            aliases = listOf("bbc iplayer", "iplayer"),
        ),
        TvAppSpec(
            label = "ITVX",
            launchTarget = "https://www.itv.com",
            aliases = listOf("itvx", "itv hub", "itv"),
        ),
        TvAppSpec(
            label = "Channel 4",
            launchTarget = "https://www.channel4.com",
            aliases = listOf("channel 4", "channel four", "all 4", "all four"),
        ),
        TvAppSpec(
            label = "5",
            launchTarget = "https://www.channel5.com",
            aliases = listOf("channel 5", "channel five", "my5", "my 5"),
        ),
        TvAppSpec(
            label = "Pluto TV",
            launchTarget = "https://pluto.tv",
            aliases = listOf("pluto tv", "pluto"),
        ),
        TvAppSpec(
            label = "Blaze",
            launchTarget = "https://blaze.tv",
            aliases = listOf("blaze tv", "blaze"),
        ),
        TvAppSpec(
            label = "Plex",
            launchTarget = "https://app.plex.tv",
            aliases = listOf("plex"),
        ),
        TvAppSpec(
            label = "Rakuten TV",
            launchTarget = "https://www.rakuten.tv",
            aliases = listOf("rakuten tv", "rakuten"),
        ),
        TvAppSpec(
            label = "DocPlay",
            launchTarget = "https://www.docplay.com",
            aliases = listOf("docplay", "doc play"),
        ),
        TvAppSpec(
            label = "Paramount+",
            launchTarget = "https://www.paramountplus.com",
            aliases = listOf("paramount plus", "paramount"),
        ),
        TvAppSpec(
            label = "Prime Video",
            launchTarget = RemoteMessage.AppLinkLaunchRequest.PRIME_VIDEO_DEEP_LINK,
            aliases = listOf("prime video", "amazon prime video", "amazon prime"),
        ),
        TvAppSpec(
            label = "YouTube Music",
            launchTarget = "https://music.youtube.com",
            aliases = listOf("youtube music"),
        ),
        TvAppSpec(
            label = "YouTube",
            launchTarget = RemoteMessage.AppLinkLaunchRequest.YOUTUBE_DEEP_LINK,
            aliases = listOf("youtube"),
        ),
        TvAppSpec(
            label = "Tubi",
            launchTarget = "https://tubitv.com",
            aliases = listOf("tubi tv", "tubi"),
        ),
        TvAppSpec(
            label = "Red Bull TV",
            launchTarget = "https://www.redbull.com/tv",
            aliases = listOf("red bull tv", "red bull"),
        ),
    )

    internal fun normalizeTranscript(raw: String): String = raw
        .lowercase(Locale.UK)
        .replace("+", " plus ")
        .replace(NON_ALPHANUMERIC, " ")
        .replace(MULTI_WHITESPACE, " ")
        .trim()

    private fun stripPoliteWrappers(normalized: String): String {
        var current = normalized
        while (true) {
            val next = current
                .replace(LEADING_WRAPPERS, "")
                .replace(TRAILING_WRAPPERS, "")
                .trim()
            if (next == current) return current
            current = next
        }
    }

    internal fun detectExplicitTvRoom(rawTranscript: String): TvRoom? {
        val norm = normalizeTranscript(rawTranscript)
        if (norm.isBlank()) return null
        if (BEDROOM_TV_PHRASE.containsMatchIn(norm)) return TvRoom.BEDROOM
        if (LIVING_ROOM_TV_PHRASE.containsMatchIn(norm)) return TvRoom.LIVING_ROOM
        return null
    }

    internal fun canonicalizeTvRoomMentions(text: String): String {
        val replaced = text
            .replace(BEDROOM_TV_PHRASE, "tv")
            .replace(LIVING_ROOM_TV_PHRASE, "tv")
            .replace(MULTI_WHITESPACE, " ")
            .trim()
        return replaced
    }

    fun matchIntent(rawTranscript: String): BrianVoiceIntent? =
        matchCommand(rawTranscript)?.intent

    fun matchCommand(rawTranscript: String): BrianVoiceCommand? {
        val normalized = normalizeTranscript(rawTranscript)
        if (normalized.isBlank()) return null
        val rawText = stripPoliteWrappers(normalized)
        if (rawText.isBlank()) return null
        val explicitRoom = detectExplicitTvRoom(rawText)
        val text = if (explicitRoom != null) canonicalizeTvRoomMentions(rawText) else rawText
        if (text.isBlank()) return null

        // 1. Multi-device Scenes (Goodnight, Evening, Films, Cinema Mode, Intermission) & Pause
        when {
            text.contains("cinema off") ||
                text.contains("cinema mode off") ||
                text.contains("movie mode off") ||
                text.contains("film mode off") ||
                text.contains("turn off cinema") ||
                text.contains("turn cinema off") ||
                text.contains("turn cinema mode off") ||
                text.contains("exit cinema") ||
                text.contains("exit movie mode") ||
                text.contains("exit film mode") ||
                text.contains("stop cinema") -> return BrianVoiceCommand.CinemaOff

            text.contains("goodnight") ||
                text.contains("good night") ||
                text.contains("bedtime") ||
                text.contains("bed time") ||
                text == "night night" ||
                text == "time for bed" -> return BrianVoiceCommand.Scene(BrianVoiceScene.GOODNIGHT)

            text == "evening" ||
                text == "evening mode" ||
                text == "evening scene" ||
                text == "evening time" ||
                text == "start evening" ||
                text == "start evening mode" ||
                text == "activate evening mode" ||
                text == "turn on evening mode" -> return BrianVoiceCommand.Scene(BrianVoiceScene.EVENING)

            text == "films" ||
                text == "film" ||
                text.contains("film mode") ||
                text.contains("films mode") ||
                text.contains("film scene") ||
                text.contains("films scene") ||
                text.contains("movie mode") ||
                text.contains("movies mode") ||
                text.contains("movie scene") -> return BrianVoiceCommand.Scene(BrianVoiceScene.FILMS)

            text.contains("cinema mode") ||
                text.contains("cinema on") ||
                text.contains("turn on cinema") ||
                text.contains("movie time") -> return BrianVoiceCommand.CinemaOn

            text.contains("intermission") -> return BrianVoiceCommand.Intermission

            text == "pause" ||
                text == "pause tv" ||
                text == "pause the tv" ||
                text == "unpause" ||
                text == "play pause" ||
                text.contains("pause") -> return BrianVoiceCommand.Pause
        }

        // 2. TV App Launch (e.g. "open Discovery Plus" / "discovery+" -> com.discovery.dplay)
        matchTvAppLaunch(text)?.let { return it }

        // 2b. Cinema Genre Presets (Horror -> Red, Docs/Underwater -> Blue, Wildlife/Jungle -> Green)
        CinemaPreset.fromVoiceSceneAlias(text)?.let { preset ->
            return BrianVoiceCommand.CinemaPresetCommand(preset)
        }

        // 3. TV Power (routed to Tuya IR blaster for Living Room, HDMI-CEC Wake/Sleep ADB for Bedroom Fire TV)
        TV_POWER_ACTION_FIRST.matchEntire(text)?.let { match ->
            return BrianVoiceCommand.TvPower(turnOn = match.groupValues[1] == "on")
        }
        TV_POWER_TARGET_FIRST.matchEntire(text)?.let { match ->
            return BrianVoiceCommand.TvPower(turnOn = match.groupValues[1] == "on")
        }
        if (TV_WAKE_PATTERN.matches(text)) {
            return BrianVoiceCommand.TvPower(turnOn = true)
        }
        if (explicitRoom != null && (text == "sleep tv" || text == "put tv to sleep" || text == "tv sleep")) {
            return BrianVoiceCommand.TvPower(turnOn = false)
        }

        // 4. TV Channel Up / Down (routed to Tuya IR blaster)
        when (text) {
            "channel up", "tv channel up", "channel plus", "tv channel plus",
            "next channel", "go up a channel", "up a channel", "channel higher" ->
                return BrianVoiceCommand.TvChannelStep(up = true)

            "channel down", "tv channel down", "channel minus", "tv channel minus",
            "previous channel", "prev channel", "last channel",
            "go down a channel", "down a channel", "channel lower" ->
                return BrianVoiceCommand.TvChannelStep(up = false)
        }

        // 5. TV Channel Numbers / Digits (routed to AndroidTvProto)
        CHANNEL_NUMBER_PATTERN.matchEntire(text)?.let { match ->
            val digits = parseSpokenDigits(match.groupValues[1])
            if (digits != null) {
                return BrianVoiceCommand.TvChannelNumber(digits)
            }
        }

        // 6. TV Mute (routed to AndroidTvProto / Bedroom Fire TV ADB)
        val tvStripped = text.replace(Regex("""\s+on\s+(?:the\s+)?tv$"""), "").trim()
        if (tvStripped in setOf("mute", "mute tv", "mute the tv", "tv mute", "unmute", "unmute tv", "unmute the tv", "toggle mute")) {
            return BrianVoiceCommand.TvMute
        }

        // 7. TV Volume Up / Down (routed to AndroidTvProto / Bedroom Fire TV ADB)
        val volumeText = tvStripped
            .replace(Regex("""^(?:the\s+)?tv\s+"""), "tv ")
            .trim()
        VOLUME_UP_STEP_PATTERN.matchEntire(volumeText)?.let { match ->
            val steps = parseOptionalStepCount(match.groupValues[1])
            return BrianVoiceCommand.TvVolume(up = true, steps = steps)
        }
        VOLUME_DOWN_STEP_PATTERN.matchEntire(volumeText)?.let { match ->
            val steps = parseOptionalStepCount(match.groupValues[1])
            return BrianVoiceCommand.TvVolume(up = false, steps = steps)
        }

        // 8. TV Navigation (routed to AndroidTvProto / Bedroom Fire TV ADB)
        matchTvNavigation(tvStripped)?.let { return it }

        // 9. All Lights (routed to TuyaCloudClient + LeproCloudClient)
        ALL_LIGHTS_ACTION_FIRST.matchEntire(text)?.let { match ->
            return BrianVoiceCommand.AllLights(turnOn = match.groupValues[1] == "on")
        }
        ALL_LIGHTS_TARGET_FIRST.matchEntire(text)?.let { match ->
            return BrianVoiceCommand.AllLights(turnOn = match.groupValues[1] == "on")
        }

        // 10. Synced `spots <colour>` & `spots fade` / `fade the spots` Tap-to-Run scenes
        matchSpotlightColorCommand(text)?.let { return it }

        // 11. Individual Lights / Groups by Name (routed to TuyaCloudClient + LeproCloudClient,
        //     with Spots & Brothers ON/OFF auto-triggering Tuya Tap-to-Run scenes)
        matchNamedLightCommand(text)?.let { return it }

        // 12. Brothers Tap-to-Run modes ("turn brothers to day/night", "brothers plus colour")
        matchBrothersModeCommand(text)?.let { return it }

        return null
    }

    private fun matchTvAppLaunch(text: String): BrianVoiceCommand.TvAppLaunch? {
        // Direct bare phrase (e.g. "discovery+" or "discovery plus")
        for (spec in TV_APP_SPECS) {
            if (spec.allowBarePhrase && spec.aliases.any { text == it || text == "$it app" || text == "$it on tv" || text == "$it on the tv" }) {
                return BrianVoiceCommand.TvAppLaunch(spec.label, spec.launchTarget)
            }
        }

        val match = APP_LAUNCH_VERB_PATTERN.matchEntire(text) ?: return null
        val requested = match.groupValues[1].trim()
        if (requested.isBlank()) return null

        for (spec in TV_APP_SPECS) {
            if (spec.aliases.any { alias -> requested == alias }) {
                return BrianVoiceCommand.TvAppLaunch(spec.label, spec.launchTarget)
            }
        }
        return null
    }

    private fun matchTvNavigation(text: String): BrianVoiceCommand.TvNav? = when (text) {
        "up", "tv up", "go up", "move up", "navigate up", "press up", "dpad up" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.DPadUp, "Up")

        "down", "tv down", "go down", "move down", "navigate down", "press down", "dpad down" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.DPadDown, "Down")

        "left", "tv left", "go left", "move left", "navigate left", "press left", "dpad left" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.DPadLeft, "Left")

        "right", "tv right", "go right", "move right", "navigate right", "press right", "dpad right" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.DPadRight, "Right")

        "ok", "select", "enter", "tv ok", "tv select", "press ok", "press select", "press enter", "click ok" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.DPadCenter, "OK")

        "back", "tv back", "go back", "press back", "navigate back" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.Back, "Back")

        "home", "tv home", "go home", "press home", "home screen", "tv home screen" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.Home, "Home")

        "menu", "tv menu", "open menu", "press menu" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.Menu, "Menu")

        "guide", "tv guide", "open guide", "press guide" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.Guide, "Guide")

        "info", "tv info", "press info" ->
            BrianVoiceCommand.TvNav(AndroidTvKey.Info, "Info")

        else -> null
    }

    private fun matchNamedLightCommand(text: String): BrianVoiceCommand.LightDevice? {
        LIGHT_ACTION_FIRST_PATTERN.matchEntire(text)?.let { match ->
            val turnOn = match.groupValues[1] == "on"
            val target = cleanLightTarget(match.groupValues[2])
            if (target.isNotBlank()) {
                return BrianVoiceCommand.LightDevice(targetName = target, turnOn = turnOn)
            }
        }
        LIGHT_TARGET_FIRST_PATTERN.matchEntire(text)?.let { match ->
            val target = cleanLightTarget(match.groupValues[1])
            val turnOn = match.groupValues[2] == "on"
            if (target.isNotBlank()) {
                return BrianVoiceCommand.LightDevice(targetName = target, turnOn = turnOn)
            }
        }
        LIGHT_BARE_TARGET_PATTERN.matchEntire(text)?.let { match ->
            val target = cleanLightTarget(match.groupValues[1])
            val turnOn = match.groupValues[2] == "on"
            val words = target.split(" ").filter { it.isNotBlank() }
            if (words.isNotEmpty() && words.size <= 4 && words.first() !in BLOCKED_BARE_FIRST_WORDS) {
                return BrianVoiceCommand.LightDevice(targetName = target, turnOn = turnOn)
            }
        }
        return null
    }

    private fun cleanLightTarget(rawTarget: String): String = rawTarget
        .replace(Regex("^(?:the|my)\\s+"), "")
        .trim()

    internal fun isSpotlightTargetName(targetName: String): Boolean {
        val norm = normalizeTranscript(targetName)
            .replace(Regex("^(?:the|my|ir)\\s+"), "")
            .trim()
        return norm in setOf("spot", "spots", "spotlight", "spotlights", "ir spots", "ir spotlights")
    }

    internal fun isBrothersTargetName(targetName: String): Boolean {
        val norm = normalizeTranscript(targetName)
            .replace(Regex("^(?:the|my)\\s+"), "")
            .trim()
        return norm == "brother" || norm == "brothers" || norm == "brothers light" || norm == "brothers lights"
    }

    private fun matchSpotlightColorCommand(text: String): BrianVoiceCommand.SpotlightScene? {
        if (SPOTLIGHT_FADE_VERB_FIRST_PATTERN.matches(text) ||
            text in setOf("turn on spots fade", "spots fade on", "start spots fade", "activate spots fade")
        ) {
            return BrianVoiceCommand.SpotlightScene(colorQuery = "fade")
        }
        val match = SPOTLIGHT_COLOR_COMMAND_PATTERN.matchEntire(text) ?: return null
        val remainder = match.groupValues[1].trim()
        if (remainder.isBlank() || remainder == "on" || remainder == "off") return null
        // Guard against unrelated sentences with too many words
        val words = remainder.split(" ").filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 4) return null
        if (words.first() in BLOCKED_BARE_FIRST_WORDS) return null
        return BrianVoiceCommand.SpotlightScene(colorQuery = remainder)
    }

    private fun matchBrothersModeCommand(text: String): BrianVoiceCommand.BrothersScene? {
        val match = BROTHERS_MODE_COMMAND_PATTERN.matchEntire(text) ?: return null
        val remainder = match.groupValues[1].trim()
        val preset = when (remainder) {
            "day", "daytime", "day mode" -> BrothersPreset.DAY
            "night", "nighttime", "night mode" -> BrothersPreset.NIGHT
            "plus colour", "plus color", "colour plus", "color plus", "colour", "color" -> BrothersPreset.COLOUR_PLUS
            else -> null
        } ?: return null
        return BrianVoiceCommand.BrothersScene(preset = preset)
    }

    private fun parseOptionalStepCount(raw: String): Int {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return 1
        val parsed = cleaned.toIntOrNull() ?: parseSpokenDigits(cleaned)?.toIntOrNull() ?: 1
        return parsed.coerceIn(1, 10)
    }

    internal fun parseSpokenDigits(raw: String): String? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        val compact = cleaned.replace(" ", "")
        if (compact.all { it.isDigit() } && compact.length in 1..5) {
            return compact
        }

        val tokens = cleaned.split(" ").filter { it.isNotBlank() && it != "and" }
        if (tokens.isEmpty()) return null

        val singleDigits = mapOf(
            "zero" to "0", "oh" to "0", "o" to "0",
            "one" to "1", "two" to "2", "to" to "2", "too" to "2",
            "three" to "3", "four" to "4", "for" to "4",
            "five" to "5", "six" to "6", "seven" to "7",
            "eight" to "8", "nine" to "9",
        )
        val teens = mapOf(
            "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
            "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
            "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
        )
        val tens = mapOf(
            "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
            "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
        )

        // Digit-by-digit sequence (e.g. "one zero one", "4 0 1")
        if (tokens.all { it in singleDigits || (it.length == 1 && it[0].isDigit()) }) {
            val joined = tokens.joinToString("") { singleDigits[it] ?: it }
            return joined.takeIf { it.length in 1..5 }
        }

        // Compound English number (e.g. "twenty four", "one hundred one", "twelve")
        var total = 0
        var current = 0
        var consumedAny = false
        for (token in tokens) {
            val numeric = token.toIntOrNull()
            when {
                numeric != null -> {
                    current += numeric
                    consumedAny = true
                }
                token in singleDigits -> {
                    current += singleDigits.getValue(token).toInt()
                    consumedAny = true
                }
                token in teens -> {
                    current += teens.getValue(token)
                    consumedAny = true
                }
                token in tens -> {
                    current += tens.getValue(token)
                    consumedAny = true
                }
                token == "hundred" -> {
                    current = (if (current == 0) 1 else current) * 100
                    consumedAny = true
                }
                else -> return null
            }
        }
        total += current
        if (!consumedAny || total < 0 || total > 99999) return null
        return total.toString()
    }

    internal fun matchLightDeviceScore(rawQuery: String, rawDeviceName: String): Int {
        val query = normalizeTranscript(rawQuery).replace(Regex("^(?:the|my)\\s+"), "").trim()
        val device = normalizeTranscript(rawDeviceName).replace(Regex("^(?:the|my)\\s+"), "").trim()
        if (query.isBlank() || device.isBlank()) return 0

        if (device == query) return 100

        val queryStem = stemPhrase(query)
        val deviceStem = stemPhrase(device)
        if (deviceStem == queryStem) return 95

        val queryCore = stripGenericLightWords(query)
        val deviceCore = stripGenericLightWords(device)
        val queryCoreStem = stemPhrase(queryCore)
        val deviceCoreStem = stemPhrase(deviceCore)

        if (queryCore.isNotBlank() && deviceCore.isNotBlank() &&
            (deviceCore == queryCore || deviceCoreStem == queryCoreStem)
        ) {
            return 95
        }

        val deviceTokens = deviceStem.split(" ").filter { it.isNotBlank() }
        val queryTokens = queryStem.split(" ").filter { it.isNotBlank() }
        val queryCoreTokens = queryCoreStem.split(" ").filter { it.isNotBlank() }

        // Phrase containment on word boundaries (e.g. "spot" / "spots" matches "Living Room Spots" or "Spot 1")
        if (" $deviceStem ".contains(" $queryStem ") ||
            (queryCoreStem.length >= 3 && " $deviceStem ".contains(" $queryCoreStem "))
        ) {
            return 85
        }

        // Query contains the full device name (e.g. "spots light" matches "Spots")
        if (deviceStem.length >= 3 && " $queryStem ".contains(" $deviceStem ")) {
            return 75
        }

        // All significant query tokens present in device tokens
        val effectiveQueryTokens = queryCoreTokens.ifEmpty { queryTokens }
        if (effectiveQueryTokens.isNotEmpty() &&
            effectiveQueryTokens.all { qTok ->
                deviceTokens.any { dTok ->
                    dTok == qTok ||
                        (qTok.length >= 4 && dTok.length >= 4 && (dTok.startsWith(qTok) || qTok.startsWith(dTok)))
                }
            }
        ) {
            return 65
        }

        return 0
    }

    internal fun resolveRoomGroupQuery(rawQuery: String): LightingRoom? {
        val cleaned = normalizeTranscript(rawQuery)
            .replace(Regex("^(?:the|my)\\s+"), "")
            .replace(Regex("\\s+(?:lights|light|lamps|lamp|bulbs|bulb)$"), "")
            .trim()
        return when (cleaned) {
            "living room", "lounge", "front room", "sitting room" -> LightingRoom.LIVING_ROOM
            "bedroom", "bed room" -> LightingRoom.BEDROOM
            else -> null
        }
    }

    private fun stemToken(token: String): String =
        if (token.length >= 4 && token.endsWith("s") && !token.endsWith("ss")) {
            token.dropLast(1)
        } else {
            token
        }

    private fun stemPhrase(phrase: String): String = phrase
        .split(" ")
        .filter { it.isNotBlank() }
        .joinToString(" ") { stemToken(it) }

    private fun stripGenericLightWords(phrase: String): String = phrase
        .split(" ")
        .filter { it.isNotBlank() && it !in GENERIC_LIGHT_WORDS }
        .joinToString(" ")

    private fun digitKeyFor(ch: Char): AndroidTvKey? = when (ch) {
        '0' -> AndroidTvKey.Digit0
        '1' -> AndroidTvKey.Digit1
        '2' -> AndroidTvKey.Digit2
        '3' -> AndroidTvKey.Digit3
        '4' -> AndroidTvKey.Digit4
        '5' -> AndroidTvKey.Digit5
        '6' -> AndroidTvKey.Digit6
        '7' -> AndroidTvKey.Digit7
        '8' -> AndroidTvKey.Digit8
        '9' -> AndroidTvKey.Digit9
        else -> null
    }

    suspend fun routeCandidates(
        context: Context,
        transcripts: List<String>,
        defaultTvRoom: TvRoom = TvRoom.LIVING_ROOM,
    ): BrianVoiceRouteResult? {
        for (candidate in transcripts) {
            val command = matchCommand(candidate)
            if (command != null) {
                Log.d(TAG, "Command router matched ${command.describe()} from candidate='$candidate'")
                return executeCommand(context, command, candidate, defaultTvRoom)
            }
        }
        Log.d(TAG, "Command router: no matching action for candidates=$transcripts")
        return null
    }

    suspend fun route(
        context: Context,
        transcript: String,
        defaultTvRoom: TvRoom = TvRoom.LIVING_ROOM,
    ): BrianVoiceRouteResult? {
        val command = matchCommand(transcript) ?: run {
            Log.d(TAG, "Command router: no matching action for '$transcript'")
            return null
        }
        Log.d(TAG, "Command router matched ${command.describe()} for transcript='$transcript'")
        return executeCommand(context, command, transcript, defaultTvRoom)
    }

    private suspend fun executeCommand(
        context: Context,
        command: BrianVoiceCommand,
        transcript: String,
        defaultTvRoom: TvRoom = TvRoom.LIVING_ROOM,
    ): BrianVoiceRouteResult {
        val appContext = context.applicationContext
        val normalized = normalizeTranscript(transcript)
        val targetTvRoom = detectExplicitTvRoom(transcript) ?: defaultTvRoom
        val useBedroomFireTv = targetTvRoom == TvRoom.BEDROOM
        Log.d(TAG, "Dispatching ${command.describe()} (intent=${command.intent}, room=$targetTvRoom, normalized='$normalized')")

        val routeResult = try {
            when (command) {
                is BrianVoiceCommand.Scene -> {
                    executeScene(appContext, command, transcript)
                }

                is BrianVoiceCommand.CinemaPresetCommand -> {
                    val result = MacroRunner.runCinemaPreset(appContext, command.preset)
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = result.summary,
                        success = result.success,
                    )
                }

                BrianVoiceCommand.CinemaOn -> {
                    val result = CinemaModeManager.activateCinema(appContext)
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = result.summary,
                        success = true,
                    )
                }

                BrianVoiceCommand.CinemaOff -> {
                    val summary = CinemaModeManager.exitCinema(appContext)
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = summary,
                        success = true,
                    )
                }

                BrianVoiceCommand.Intermission -> {
                    val summary = CinemaModeManager.toggleIntermission(appContext)
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = summary,
                        success = true,
                    )
                }

                BrianVoiceCommand.Pause -> {
                    if (useBedroomFireTv) {
                        val result = FireTvAdbClient.sendKeyEvent(
                            context = appContext,
                            keyCode = FireTvAdbClient.KEYCODE_MEDIA_PLAY_PAUSE,
                            label = "Play/Pause",
                        )
                        val message = result.fold(
                            onSuccess = { it },
                            onFailure = { it.message ?: "Failed to pause Bedroom Fire TV." },
                        )
                        BrianVoiceRouteResult(
                            intent = command.intent,
                            transcript = transcript,
                            message = message,
                            success = result.isSuccess,
                        )
                    } else if (CinemaModeManager.state.value.phase != CinemaPhase.INACTIVE) {
                        val summary = CinemaModeManager.toggleIntermission(appContext)
                        BrianVoiceRouteResult(
                            intent = command.intent,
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
                        BrianVoiceRouteResult(
                            intent = command.intent,
                            transcript = transcript,
                            message = message,
                            success = result.isSuccess,
                        )
                    }
                }

                is BrianVoiceCommand.AllLights -> {
                    executeAllLights(appContext, command, transcript)
                }

                is BrianVoiceCommand.LightDevice -> {
                    executeNamedLight(appContext, command, transcript)
                }

                is BrianVoiceCommand.SpotlightScene -> {
                    executeSpotlightScene(appContext, command, transcript)
                }

                is BrianVoiceCommand.BrothersScene -> {
                    executeBrothersScene(appContext, command, transcript)
                }

                is BrianVoiceCommand.TvPower -> {
                    val result = if (useBedroomFireTv) {
                        FireTvAdbClient.sendPower(
                            context = appContext,
                            turnOn = command.turnOn,
                        )
                    } else {
                        TvRemoteManager.sendTuyaIrTvPower(
                            context = appContext,
                            turnOn = command.turnOn,
                        )
                    }
                    val fallbackErr = if (useBedroomFireTv) {
                        if (command.turnOn) "Failed to wake Bedroom Fire TV." else "Failed to sleep Bedroom Fire TV."
                    } else {
                        if (command.turnOn) "Failed to turn on TV via Tuya IR." else "Failed to turn off TV via Tuya IR."
                    }
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: fallbackErr },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }

                is BrianVoiceCommand.TvChannelStep -> {
                    val dirLabel = if (command.up) "up" else "down"
                    val result = if (useBedroomFireTv) {
                        FireTvAdbClient.sendKeyEvent(
                            context = appContext,
                            keyCode = if (command.up) FireTvAdbClient.KEYCODE_CHANNEL_UP else FireTvAdbClient.KEYCODE_CHANNEL_DOWN,
                            label = if (command.up) "Channel Up" else "Channel Down",
                        )
                    } else {
                        TvRemoteManager.sendTuyaIrTvChannel(
                            context = appContext,
                            up = command.up,
                        )
                    }
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to send TV channel $dirLabel." },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }

                is BrianVoiceCommand.TvChannelNumber -> {
                    val keys = command.digits.mapNotNull(::digitKeyFor)
                    val result = TvRemoteManager.sendKeysOnTv(
                        context = appContext,
                        keys = keys,
                        label = "Channel ${command.digits}",
                    )
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to send channel ${command.digits} to TV." },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }

                is BrianVoiceCommand.TvVolume -> {
                    val key = if (command.up) AndroidTvKey.VolumeUp else AndroidTvKey.VolumeDown
                    val dirLabel = if (command.up) "Volume Up" else "Volume Down"
                    val label = if (command.steps > 1) "$dirLabel ×${command.steps}" else dirLabel
                    val result = if (useBedroomFireTv) {
                        FireTvAdbClient.sendKeyEvents(
                            context = appContext,
                            keyCode = if (command.up) FireTvAdbClient.KEYCODE_VOLUME_UP else FireTvAdbClient.KEYCODE_VOLUME_DOWN,
                            steps = command.steps,
                            label = dirLabel,
                            gapMs = 80L,
                        )
                    } else {
                        TvRemoteManager.sendKeysOnTv(
                            context = appContext,
                            keys = List(command.steps) { key },
                            label = label,
                            gapMs = 80L,
                        )
                    }
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to send $label to TV." },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }

                BrianVoiceCommand.TvMute -> {
                    val result = if (useBedroomFireTv) {
                        FireTvAdbClient.sendKeyEvent(
                            context = appContext,
                            keyCode = FireTvAdbClient.KEYCODE_VOLUME_MUTE,
                            label = "Mute",
                        )
                    } else {
                        TvRemoteManager.sendKeyOnTv(
                            context = appContext,
                            key = AndroidTvKey.Mute,
                            keyLabel = "Mute",
                        )
                    }
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to mute TV." },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }

                is BrianVoiceCommand.TvNav -> {
                    val result = if (useBedroomFireTv) {
                        FireTvAdbClient.sendAndroidTvKey(
                            context = appContext,
                            key = command.key,
                            label = command.label,
                        )
                    } else if (command.key == AndroidTvKey.Guide || command.key == AndroidTvKey.Tv) {
                        TvRemoteManager.openTvGuide(appContext)
                    } else {
                        TvRemoteManager.sendKeyOnTv(
                            context = appContext,
                            key = command.key,
                            keyLabel = command.label,
                        )
                    }
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to send ${command.label} to TV." },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = message,
                        success = result.isSuccess,
                    )
                }

                is BrianVoiceCommand.TvAppLaunch -> {
                    val result = if (useBedroomFireTv) {
                        FireTvAdbClient.launchApp(
                            context = appContext,
                            appNameOrPackage = command.appLabel,
                            ensureAwake = true,
                        )
                    } else {
                        TvRemoteManager.launchOnTv(
                            context = appContext,
                            uri = command.launchTarget,
                            appLabel = command.appLabel,
                            ensureAwake = true,
                        )
                    }
                    val message = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Failed to open ${command.appLabel} on TV." },
                    )
                    BrianVoiceRouteResult(
                        intent = command.intent,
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
            Log.d(TAG, "Command router error executing ${command.describe()}: $errorMessage")
            BrianVoiceRouteResult(
                intent = command.intent,
                transcript = transcript,
                message = errorMessage,
                success = false,
            )
        }

        Log.d(
            TAG,
            "Dispatch result for ${command.describe()}: success=${routeResult.success}, msg='${routeResult.message}'"
        )
        return routeResult
    }

    private data class SceneInventory(
        val tuyaCreds: TuyaCredentials,
        val leproCreds: LeproCredentials,
        val tuyaDevices: List<TuyaDevice>,
        val tuyaLights: List<TuyaDevice>,
        val leproDevices: List<LeproDevice>,
        val tuyaScenes: List<TuyaScene>,
        val localAutomations: List<LightingAutomation>,
        val discoveryErrors: List<String>,
    )

    private data class MatchedSceneDevices(
        val tuya: List<TuyaDevice>,
        val lepro: List<LeproDevice>,
    ) {
        val isEmpty: Boolean get() = tuya.isEmpty() && lepro.isEmpty()
    }

    private suspend fun loadSceneInventory(
        appContext: Context,
        includeTuyaScenes: Boolean,
    ): SceneInventory {
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)
        val localAutomations = LightingAutomationManager.loadAutomations(appContext)

        return withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaDevicesDeferred: Deferred<Result<List<TuyaDevice>>>? = if (tuyaCreds.isConfigured) {
                    async<Result<List<TuyaDevice>>> {
                        try {
                            val all = tuyaClient.getUserDevices(
                                credentials = tuyaCreds,
                                refreshStatuses = false,
                                fetchFunctions = true,
                            )
                            Result.success(all)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "Scene Tuya device discovery error: ${e.message}")
                            Result.failure<List<TuyaDevice>>(e)
                        }
                    }
                } else {
                    null
                }

                val tuyaScenesDeferred: Deferred<Result<List<TuyaScene>>>? =
                    if (includeTuyaScenes && tuyaCreds.isConfigured) {
                        async<Result<List<TuyaScene>>> {
                            try {
                                Result.success(tuyaClient.getUserScenes(tuyaCreds))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.d(TAG, "Scene Tuya automation/scene discovery error: ${e.message}")
                                Result.failure<List<TuyaScene>>(e)
                            }
                        }
                    } else {
                        null
                    }

                val leproDevicesDeferred: Deferred<Result<List<LeproDevice>>>? = if (leproCreds.isConfigured) {
                    async<Result<List<LeproDevice>>> {
                        try {
                            Result.success(
                                leproClient.getDevices(
                                    context = appContext,
                                    credentials = leproCreds,
                                    queryLiveStates = false,
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "Scene Lepro device discovery error: ${e.message}")
                            Result.failure<List<LeproDevice>>(e)
                        }
                    }
                } else {
                    null
                }

                val tuyaRes = tuyaDevicesDeferred?.await()
                val tuyaScenesRes = tuyaScenesDeferred?.await()
                val leproRes = leproDevicesDeferred?.await()

                val rawTuya = tuyaRes?.getOrNull().orEmpty()
                val controllableTuya = rawTuya.filter {
                    !it.isRawHub && !it.category.equals("infrared_tv", ignoreCase = true) && it.canTogglePower
                }
                val tuyaLights = controllableTuya.filter { it.isControllableLight }
                val leproDevices = leproRes?.getOrNull().orEmpty()
                val tuyaScenes = tuyaScenesRes?.getOrNull().orEmpty()

                val errors = buildList {
                    tuyaRes?.exceptionOrNull()?.message?.let { add("Tuya: $it") }
                    leproRes?.exceptionOrNull()?.message?.let { add("Lepro: $it") }
                }

                Log.d(
                    TAG,
                    "Scene inventory loaded: tuyaDevices=${controllableTuya.map { it.name }}, " +
                        "leproDevices=${leproDevices.map { it.name }}, " +
                        "tuyaScenes=${tuyaScenes.map { it.name }}, " +
                        "localAutomations=${localAutomations.map { it.name }}"
                )

                SceneInventory(
                    tuyaCreds = tuyaCreds,
                    leproCreds = leproCreds,
                    tuyaDevices = controllableTuya,
                    tuyaLights = tuyaLights,
                    leproDevices = leproDevices,
                    tuyaScenes = tuyaScenes,
                    localAutomations = localAutomations,
                    discoveryErrors = errors,
                )
            }
        }
    }

    private fun matchSceneDevicesByNames(
        inventory: SceneInventory,
        targetNames: List<String>,
        sceneLabel: String,
    ): MatchedSceneDevices {
        val tuyaById = linkedMapOf<String, TuyaDevice>()
        val leproById = linkedMapOf<String, LeproDevice>()

        for (target in targetNames) {
            val exactTuya = inventory.tuyaDevices.filter { it.name.equals(target, ignoreCase = true) }
            val exactLepro = inventory.leproDevices.filter { it.name.equals(target, ignoreCase = true) }

            val matchedTuya: List<TuyaDevice>
            val matchedLepro: List<LeproDevice>

            if (exactTuya.isNotEmpty() || exactLepro.isNotEmpty()) {
                matchedTuya = exactTuya
                matchedLepro = exactLepro
            } else {
                val scoredTuya = inventory.tuyaDevices
                    .map { it to matchLightDeviceScore(target, it.name) }
                    .filter { it.second >= 65 }
                val scoredLepro = inventory.leproDevices
                    .map { it to matchLightDeviceScore(target, it.name) }
                    .filter { it.second >= 65 }

                val maxScore = maxOf(
                    scoredTuya.maxOfOrNull { it.second } ?: 0,
                    scoredLepro.maxOfOrNull { it.second } ?: 0,
                )
                val threshold = if (maxScore >= 95) 95 else 65
                matchedTuya = scoredTuya.filter { it.second >= threshold }.map { it.first }
                matchedLepro = scoredLepro.filter { it.second >= threshold }.map { it.first }
            }

            Log.d(
                TAG,
                "Scene[$sceneLabel] target '$target' matched Tuya=${matchedTuya.map { it.name }}, Lepro=${matchedLepro.map { it.name }}"
            )
            matchedTuya.forEach { tuyaById[it.id] = it }
            matchedLepro.forEach { leproById[it.id] = it }
        }

        return MatchedSceneDevices(
            tuya = tuyaById.values.toList(),
            lepro = leproById.values.toList(),
        )
    }

    private suspend fun dispatchScenePower(
        appContext: Context,
        inventory: SceneInventory,
        tuyaTargets: List<TuyaDevice>,
        leproTargets: List<LeproDevice>,
        turnOn: Boolean,
        logPrefix: String,
    ): List<Pair<String, String?>> = withContext(Dispatchers.IO) {
        val actionWord = if (turnOn) "ON" else "OFF"
        supervisorScope {
            val tuyaJobs: List<Deferred<Pair<String, String?>>> = tuyaTargets.map { device ->
                async<Pair<String, String?>> {
                    try {
                        tuyaClient.toggleDevicePower(inventory.tuyaCreds, device, turnOn)
                        Log.d(TAG, "$logPrefix Tuya '${device.name}' -> $actionWord OK")
                        device.name to null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val err = e.message ?: "Tuya error"
                        Log.d(TAG, "$logPrefix Tuya '${device.name}' -> $actionWord FAILED: $err")
                        device.name to err
                    }
                }
            }

            val leproJob: Deferred<List<Pair<String, String?>>>? =
                if (leproTargets.isNotEmpty() && inventory.leproCreds.isConfigured) {
                    async<List<Pair<String, String?>>> {
                        try {
                            leproClient.setDevicesPower(
                                context = appContext,
                                credentials = inventory.leproCreds,
                                deviceIds = leproTargets.map { it.id },
                                isOn = turnOn,
                            )
                            leproTargets.map { dev ->
                                Log.d(TAG, "$logPrefix Lepro '${dev.name}' -> $actionWord OK")
                                dev.name to null
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val err = e.message ?: "Lepro error"
                            Log.d(TAG, "$logPrefix Lepro ${leproTargets.map { it.name }} -> $actionWord FAILED: $err")
                            leproTargets.map { it.name to err }
                        }
                    }
                } else {
                    null
                }

            tuyaJobs.awaitAll() + (leproJob?.await().orEmpty())
        }
    }

    private suspend fun dispatchSceneColor(
        appContext: Context,
        inventory: SceneInventory,
        tuyaTargets: List<TuyaDevice>,
        leproTargets: List<LeproDevice>,
        hue: Int,
        brightnessPercent: Int,
        colorName: String,
        turnOn: Boolean,
        logPrefix: String,
    ): List<Pair<String, String?>> = withContext(Dispatchers.IO) {
        supervisorScope {
            val tuyaJobs: List<Deferred<Pair<String, String?>>> = tuyaTargets.map { device ->
                async<Pair<String, String?>> {
                    try {
                        tuyaClient.setDeviceColor(
                            credentials = inventory.tuyaCreds,
                            device = device,
                            hue = hue,
                            saturation = 1000,
                            brightnessPercent = brightnessPercent,
                            colorName = colorName,
                            turnOn = turnOn,
                        )
                        Log.d(
                            TAG,
                            "$logPrefix Tuya '${device.name}' -> ON=$turnOn color=$colorName brightness=$brightnessPercent% OK"
                        )
                        device.name to null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val err = e.message ?: "Tuya color error"
                        Log.d(TAG, "$logPrefix Tuya '${device.name}' -> color=$colorName FAILED: $err")
                        device.name to err
                    }
                }
            }

            val leproJob: Deferred<List<Pair<String, String?>>>? =
                if (leproTargets.isNotEmpty() && inventory.leproCreds.isConfigured) {
                    async<List<Pair<String, String?>>> {
                        try {
                            leproClient.setDevicesColor(
                                context = appContext,
                                credentials = inventory.leproCreds,
                                deviceIds = leproTargets.map { it.id },
                                hue = hue,
                                saturation = 1000,
                                brightnessPercent = brightnessPercent,
                                turnOn = turnOn,
                            )
                            leproTargets.map { dev ->
                                Log.d(
                                    TAG,
                                    "$logPrefix Lepro '${dev.name}' -> ON=$turnOn color=$colorName brightness=$brightnessPercent% OK"
                                )
                                dev.name to null
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val err = e.message ?: "Lepro color error"
                            Log.d(TAG, "$logPrefix Lepro ${leproTargets.map { it.name }} -> color=$colorName FAILED: $err")
                            leproTargets.map { it.name to err }
                        }
                    }
                } else {
                    null
                }

            tuyaJobs.awaitAll() + (leproJob?.await().orEmpty())
        }
    }

    private suspend fun executeScene(
        appContext: Context,
        command: BrianVoiceCommand.Scene,
        transcript: String,
    ): BrianVoiceRouteResult {
        Log.d(TAG, "Scene matched: ${command.scene.displayName} (transcript='$transcript')")
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)
        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            return BrianVoiceRouteResult(
                intent = command.intent,
                transcript = transcript,
                message = "Neither Tuya nor Lepro+ lighting is configured.",
                success = false,
            )
        }

        return when (command.scene) {
            BrianVoiceScene.GOODNIGHT -> executeGoodnightScene(appContext, command, transcript)
            BrianVoiceScene.EVENING -> executeEveningScene(appContext, command, transcript)
            BrianVoiceScene.FILMS -> executeFilmsScene(appContext, command, transcript)
        }
    }

    /**
     * Goodnight scene:
     * Step 1: Turn OFF all lights and "monstersaurus".
     * Step 2 (only after Step 1 completes): Turn ON "bedside light", "minisaurus", and "brothers".
     */
    private suspend fun executeGoodnightScene(
        appContext: Context,
        command: BrianVoiceCommand.Scene,
        transcript: String,
    ): BrianVoiceRouteResult {
        val inventory = loadSceneInventory(appContext, includeTuyaScenes = false)

        // Step 1: All lights + "monstersaurus" OFF
        val monstersaurusMatched = matchSceneDevicesByNames(inventory, listOf("monstersaurus"), "Goodnight-Step1")
        val step1Tuya = (inventory.tuyaLights + monstersaurusMatched.tuya).distinctBy { it.id }
        val step1Lepro = (inventory.leproDevices + monstersaurusMatched.lepro).distinctBy { it.id }

        Log.d(
            TAG,
            "Scene[Goodnight] Step 1 starting: turning OFF Tuya=${step1Tuya.map { it.name }}, Lepro=${step1Lepro.map { it.name }}"
        )
        val step1Results = dispatchScenePower(
            appContext = appContext,
            inventory = inventory,
            tuyaTargets = step1Tuya,
            leproTargets = step1Lepro,
            turnOn = false,
            logPrefix = "Scene[Goodnight] Step 1",
        )
        val step1Ok = step1Results.count { it.second == null }
        Log.d(TAG, "Scene[Goodnight] Step 1 complete: $step1Ok/${step1Results.size} turned OFF")

        // Brief settle pause after Step 1 finishes before starting Step 2
        if (step1Results.isNotEmpty()) {
            delay(150L)
        }

        // Step 2 (only after Step 1 completes): Turn ON "bedside light", "minisaurus", and "brothers"
        val step2Matched = matchSceneDevicesByNames(
            inventory = inventory,
            targetNames = listOf("bedside light", "minisaurus", "brothers"),
            sceneLabel = "Goodnight-Step2",
        )
        Log.d(
            TAG,
            "Scene[Goodnight] Step 2 starting: turning ON Tuya=${step2Matched.tuya.map { it.name }}, Lepro=${step2Matched.lepro.map { it.name }}"
        )
        val step2Results = dispatchScenePower(
            appContext = appContext,
            inventory = inventory,
            tuyaTargets = step2Matched.tuya,
            leproTargets = step2Matched.lepro,
            turnOn = true,
            logPrefix = "Scene[Goodnight] Step 2",
        )
        val step2Ok = step2Results.count { it.second == null }
        val step2Names = step2Results.filter { it.second == null }.map { it.first }
        Log.d(TAG, "Scene[Goodnight] Step 2 complete: $step2Ok/${step2Results.size} turned ON ($step2Names)")

        val totalOk = step1Ok + step2Ok
        val message = when {
            totalOk > 0 -> {
                val onPart = if (step2Names.isNotEmpty()) {
                    "ON: ${step2Names.joinToString()}"
                } else {
                    "Step 2 targets not found"
                }
                "Goodnight — OFF $step1Ok/${step1Results.size} lights • $onPart."
            }
            inventory.discoveryErrors.isNotEmpty() ->
                "Goodnight scene failed: ${inventory.discoveryErrors.joinToString("; ")}."
            else ->
                "Goodnight scene found no matching synced devices."
        }

        return BrianVoiceRouteResult(
            intent = command.intent,
            transcript = transcript,
            message = message,
            success = totalOk > 0,
        )
    }

    /**
     * Evening scene:
     * Turn ON "big lamp" and "little lamp".
     */
    private suspend fun executeEveningScene(
        appContext: Context,
        command: BrianVoiceCommand.Scene,
        transcript: String,
    ): BrianVoiceRouteResult {
        val inventory = loadSceneInventory(appContext, includeTuyaScenes = false)
        val matched = matchSceneDevicesByNames(
            inventory = inventory,
            targetNames = listOf("big lamp", "little lamp"),
            sceneLabel = "Evening",
        )

        if (matched.isEmpty) {
            val msg = if (inventory.discoveryErrors.isNotEmpty()) {
                "Evening scene failed: ${inventory.discoveryErrors.joinToString("; ")}."
            } else {
                "Evening scene could not find 'big lamp' or 'little lamp'."
            }
            Log.d(TAG, "Scene[Evening] no targets matched: $msg")
            return BrianVoiceRouteResult(
                intent = command.intent,
                transcript = transcript,
                message = msg,
                success = false,
            )
        }

        val results = dispatchScenePower(
            appContext = appContext,
            inventory = inventory,
            tuyaTargets = matched.tuya,
            leproTargets = matched.lepro,
            turnOn = true,
            logPrefix = "Scene[Evening]",
        )
        val okNames = results.filter { it.second == null }.map { it.first }
        val failures = results.mapNotNull { (name, err) -> err?.let { "$name: $it" } }

        val message = when {
            okNames.isNotEmpty() && failures.isEmpty() ->
                "Evening mode — turned on ${okNames.joinToString()}."
            okNames.isNotEmpty() ->
                "Evening mode — turned on ${okNames.joinToString()} (failed: ${failures.joinToString("; ")})."
            else ->
                "Evening mode failed: ${failures.joinToString("; ")}."
        }

        return BrianVoiceRouteResult(
            intent = command.intent,
            transcript = transcript,
            message = message,
            success = okNames.isNotEmpty(),
        )
    }

    /**
     * Films scene ("films", "film mode", "movie mode"):
     * - Turn ON "big lamp" and "little lamp", set brightness to 30%, and set color to blue.
     * - Turn ON "spots" and trigger the existing "spots to blue" automation (or set "spots"
     *   color to blue directly if no matching automation is found).
     * - Turn ON "brothers".
     */
    private suspend fun executeFilmsScene(
        appContext: Context,
        command: BrianVoiceCommand.Scene,
        transcript: String,
    ): BrianVoiceRouteResult {
        val inventory = loadSceneInventory(appContext, includeTuyaScenes = true)

        val lampsMatched = matchSceneDevicesByNames(inventory, listOf("big lamp", "little lamp"), "Films-Lamps")
        val spotsMatched = matchSceneDevicesByNames(inventory, listOf("spots"), "Films-Spots")
        val brothersMatched = matchSceneDevicesByNames(inventory, listOf("brothers"), "Films-Brothers")

        return withContext(Dispatchers.IO) {
            supervisorScope {
                val lampsJob: Deferred<List<Pair<String, String?>>> = async<List<Pair<String, String?>>> {
                    if (lampsMatched.isEmpty) {
                        Log.d(TAG, "Scene[Films] no devices matched for 'big lamp' / 'little lamp'")
                        emptyList()
                    } else {
                        dispatchSceneColor(
                            appContext = appContext,
                            inventory = inventory,
                            tuyaTargets = lampsMatched.tuya,
                            leproTargets = lampsMatched.lepro,
                            hue = 240,
                            brightnessPercent = 30,
                            colorName = "blue",
                            turnOn = true,
                            logPrefix = "Scene[Films] Lamps",
                        )
                    }
                }

                val spotsJob: Deferred<List<Pair<String, String?>>> = async<List<Pair<String, String?>>> {
                    val out = mutableListOf<Pair<String, String?>>()

                    // 1. Turn ON "spots"
                    if (!spotsMatched.isEmpty) {
                        out.addAll(
                            dispatchScenePower(
                                appContext = appContext,
                                inventory = inventory,
                                tuyaTargets = spotsMatched.tuya,
                                leproTargets = spotsMatched.lepro,
                                turnOn = true,
                                logPrefix = "Scene[Films] Spots-On",
                            )
                        )
                    } else {
                        Log.d(TAG, "Scene[Films] no synced device matched 'spots'")
                    }

                    // 2. Trigger existing "spots to blue" automation (Tuya Tap-to-Run or local automation)
                    val matchedTuyaScene = inventory.tuyaScenes.firstOrNull {
                        it.name.equals("spots to blue", ignoreCase = true) ||
                            normalizeTranscript(it.name) == "spots to blue"
                    }
                    val matchedLocalAuto = inventory.localAutomations.firstOrNull {
                        it.name.equals("spots to blue", ignoreCase = true) ||
                            normalizeTranscript(it.name) == "spots to blue"
                    }

                    var automationSucceeded = false
                    if (matchedTuyaScene != null && inventory.tuyaCreds.isConfigured) {
                        try {
                            tuyaClient.triggerScene(
                                credentials = inventory.tuyaCreds,
                                homeId = matchedTuyaScene.homeId,
                                sceneId = matchedTuyaScene.id,
                            )
                            Log.d(
                                TAG,
                                "Scene[Films] triggered Tuya automation '${matchedTuyaScene.name}' (id=${matchedTuyaScene.id}) OK"
                            )
                            out.add("${matchedTuyaScene.name} (automation)" to null)
                            automationSucceeded = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val err = e.message ?: "Tuya scene trigger error"
                            Log.d(TAG, "Scene[Films] Tuya automation '${matchedTuyaScene.name}' FAILED: $err")
                            out.add("${matchedTuyaScene.name} (automation)" to err)
                        }
                    } else if (matchedLocalAuto != null) {
                        val runRes = LightingAutomationManager.executeAutomation(appContext, matchedLocalAuto)
                        Log.d(
                            TAG,
                            "Scene[Films] triggered local automation '${matchedLocalAuto.name}': success=${runRes.success}, msg='${runRes.summary}'"
                        )
                        out.add("${matchedLocalAuto.name} (automation)" to if (runRes.success) null else runRes.summary)
                        automationSucceeded = runRes.success
                    } else {
                        Log.d(TAG, "Scene[Films] no automation named 'spots to blue' found; falling back to direct blue color on spots")
                    }

                    // 3. Fallback: set "spots" color to blue directly if no matching automation succeeded
                    if (!automationSucceeded && !spotsMatched.isEmpty) {
                        out.addAll(
                            dispatchSceneColor(
                                appContext = appContext,
                                inventory = inventory,
                                tuyaTargets = spotsMatched.tuya,
                                leproTargets = spotsMatched.lepro,
                                hue = 240,
                                brightnessPercent = 100,
                                colorName = "blue",
                                turnOn = false,
                                logPrefix = "Scene[Films] Spots-BlueFallback",
                            )
                        )
                    }

                    out
                }

                val brothersJob: Deferred<List<Pair<String, String?>>> = async<List<Pair<String, String?>>> {
                    if (brothersMatched.isEmpty) {
                        Log.d(TAG, "Scene[Films] no devices matched for 'brothers'")
                        emptyList()
                    } else {
                        dispatchScenePower(
                            appContext = appContext,
                            inventory = inventory,
                            tuyaTargets = brothersMatched.tuya,
                            leproTargets = brothersMatched.lepro,
                            turnOn = true,
                            logPrefix = "Scene[Films] Brothers",
                        )
                    }
                }

                val allResults = lampsJob.await() + spotsJob.await() + brothersJob.await()
                val okItems = allResults.filter { it.second == null }.map { it.first }.distinct()
                val failItems = allResults.mapNotNull { (name, err) -> err?.let { "$name: $it" } }

                Log.d(
                    TAG,
                    "Scene[Films] completed: ok=$okItems, failures=$failItems"
                )

                val message = when {
                    okItems.isNotEmpty() && failItems.isEmpty() ->
                        "Films mode — ${okItems.joinToString()}."
                    okItems.isNotEmpty() ->
                        "Films mode — ${okItems.joinToString()} (failed: ${failItems.joinToString("; ")})."
                    failItems.isNotEmpty() ->
                        "Films mode failed: ${failItems.joinToString("; ")}."
                    inventory.discoveryErrors.isNotEmpty() ->
                        "Films mode failed: ${inventory.discoveryErrors.joinToString("; ")}."
                    else ->
                        "Films mode found no matching synced devices or automations."
                }

                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = message,
                    success = okItems.isNotEmpty(),
                )
            }
        }
    }

    private suspend fun executeAllLights(
        appContext: Context,
        command: BrianVoiceCommand.AllLights,
        transcript: String,
    ): BrianVoiceRouteResult {
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)
        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            return BrianVoiceRouteResult(
                intent = command.intent,
                transcript = transcript,
                message = "Neither Tuya nor Lepro+ lighting is configured.",
                success = false,
            )
        }

        val actionWord = if (command.turnOn) "on" else "off"
        return withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaDeferred: Deferred<CloudDispatchOutcome>? = if (tuyaCreds.isConfigured) {
                    async<CloudDispatchOutcome> {
                        try {
                            val devices = tuyaClient.getUserDevices(
                                credentials = tuyaCreds,
                                refreshStatuses = false,
                                fetchFunctions = true,
                            ).filter { it.isControllableLight && it.canTogglePower }

                            if (devices.isEmpty()) {
                                CloudDispatchOutcome("Tuya", 0, 0, null)
                            } else {
                                val outcomes: List<Boolean> = devices.map { device ->
                                    async<Boolean> {
                                        try {
                                            tuyaClient.toggleDevicePower(tuyaCreds, device, command.turnOn)
                                            true
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Log.d(TAG, "AllLights Tuya failed for '${device.name}': ${e.message}")
                                            false
                                        }
                                    }
                                }.awaitAll()
                                val ok = outcomes.count { it }
                                CloudDispatchOutcome("Tuya", ok, devices.size, if (ok == 0) "Tuya lights failed" else null)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "AllLights Tuya error: ${e.message}")
                            CloudDispatchOutcome("Tuya", 0, 0, e.message ?: "Tuya error")
                        }
                    }
                } else {
                    null
                }

                val leproDeferred: Deferred<CloudDispatchOutcome>? = if (leproCreds.isConfigured) {
                    async<CloudDispatchOutcome> {
                        try {
                            val devices = leproClient.getDevices(
                                context = appContext,
                                credentials = leproCreds,
                                queryLiveStates = false,
                            )
                            if (devices.isEmpty()) {
                                CloudDispatchOutcome("Lepro", 0, 0, null)
                            } else {
                                leproClient.setDevicesPower(
                                    context = appContext,
                                    credentials = leproCreds,
                                    deviceIds = devices.map { it.id },
                                    isOn = command.turnOn,
                                )
                                CloudDispatchOutcome("Lepro", devices.size, devices.size, null)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "AllLights Lepro error: ${e.message}")
                            CloudDispatchOutcome("Lepro", 0, 0, e.message ?: "Lepro error")
                        }
                    }
                } else {
                    null
                }

                val results = listOfNotNull(tuyaDeferred?.await(), leproDeferred?.await())
                val totalOk = results.sumOf { it.succeeded }
                val totalAttempted = results.sumOf { it.attempted }
                val errors = results.mapNotNull { it.error }

                Log.d(
                    TAG,
                    "AllLights($actionWord) breakdown: ${results.joinToString { "${it.provider}=${it.succeeded}/${it.attempted}${it.error?.let { e -> " ($e)" } ?: ""}" }}"
                )

                val message = when {
                    totalOk > 0 && errors.isEmpty() ->
                        "Turned $actionWord all lights ($totalOk/$totalAttempted)."
                    totalOk > 0 ->
                        "Turned $actionWord $totalOk/$totalAttempted lights (${errors.joinToString("; ")})."
                    errors.isNotEmpty() ->
                        "Could not turn $actionWord lights: ${errors.joinToString("; ")}."
                    else ->
                        "No controllable Tuya or Lepro lights found."
                }

                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = message,
                    success = totalOk > 0,
                )
            }
        }
    }

    private suspend fun executeSpotlightScene(
        appContext: Context,
        command: BrianVoiceCommand.SpotlightScene,
        transcript: String,
    ): BrianVoiceRouteResult {
        LightingSceneStore.ensureLoaded(appContext)
        val synced = LightingSceneStore.syncedTuyaScenes.value
        val dynamicOptions = LightingSceneStore.extractDynamicSpotlightColors(synced)
        val normQuery = normalizeTranscript(command.colorQuery)
        val normKey = LightingSceneStore.normalizeSpotlightColorKey(command.colorQuery)

        val matchedDynamic = dynamicOptions.firstOrNull { opt ->
            normalizeTranscript(opt.label) == normQuery ||
                opt.colorKey == normKey ||
                normalizeTranscript(opt.tuyaSceneName) == "spots $normQuery"
        }

        val outcome = if (matchedDynamic != null) {
            LightingSceneStore.triggerDynamicSpotlightScene(appContext, matchedDynamic)
        } else {
            LightingSceneStore.triggerSpotlightColor(
                context = appContext,
                colorQuery = command.colorQuery,
                preloadedScenes = synced.takeIf { it.isNotEmpty() },
            )
        }

        return outcome.fold(
            onSuccess = { msg ->
                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = msg,
                    success = true,
                )
            },
            onFailure = { err ->
                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = err.message ?: "Could not trigger spots '${command.colorQuery}'.",
                    success = false,
                )
            },
        )
    }

    private suspend fun executeBrothersScene(
        appContext: Context,
        command: BrianVoiceCommand.BrothersScene,
        transcript: String,
    ): BrianVoiceRouteResult {
        LightingSceneStore.ensureLoaded(appContext)
        val synced = LightingSceneStore.syncedTuyaScenes.value
        val outcome = LightingSceneStore.triggerBrothersPreset(
            context = appContext,
            preset = command.preset,
            preloadedScenes = synced.takeIf { it.isNotEmpty() },
        )
        return outcome.fold(
            onSuccess = { msg ->
                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = msg,
                    success = true,
                )
            },
            onFailure = { err ->
                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = err.message ?: "Could not trigger Brothers ${command.preset.label}.",
                    success = false,
                )
            },
        )
    }

    private suspend fun executeNamedLight(
        appContext: Context,
        command: BrianVoiceCommand.LightDevice,
        transcript: String,
    ): BrianVoiceRouteResult {
        val tuyaCreds = TuyaPrefs.loadCredentials(appContext)
        val leproCreds = LeproPrefs.loadCredentials(appContext)
        if (!tuyaCreds.isConfigured && !leproCreds.isConfigured) {
            return BrianVoiceRouteResult(
                intent = command.intent,
                transcript = transcript,
                message = "Neither Tuya nor Lepro+ lighting is configured.",
                success = false,
            )
        }

        // Route "spots on" / "spots off" directly to the Tuya Tap-to-Run spotlight scene first
        if (isSpotlightTargetName(command.targetName) && tuyaCreds.isConfigured) {
            LightingSceneStore.ensureLoaded(appContext)
            val preset = if (command.turnOn) SpotlightPreset.ON else SpotlightPreset.OFF
            val spotResult = LightingSceneStore.triggerSpotlightPreset(
                context = appContext,
                preset = preset,
                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
            )
            if (spotResult.isSuccess) {
                return BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = spotResult.getOrDefault("Spotlights → ${preset.label}."),
                    success = true,
                )
            }
        }

        // Route "brothers on" / "brothers off" directly to the Tuya Tap-to-Run Brothers scene first
        if (isBrothersTargetName(command.targetName) && tuyaCreds.isConfigured) {
            LightingSceneStore.ensureLoaded(appContext)
            val preset = if (command.turnOn) BrothersPreset.ON else BrothersPreset.OFF
            val brothersResult = LightingSceneStore.triggerBrothersPreset(
                context = appContext,
                preset = preset,
                preloadedScenes = LightingSceneStore.syncedTuyaScenes.value.takeIf { it.isNotEmpty() },
            )
            if (brothersResult.isSuccess) {
                return BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = brothersResult.getOrDefault("Brothers → ${preset.label}."),
                    success = true,
                )
            }
        }

        val actionWord = if (command.turnOn) "on" else "off"
        return withContext(Dispatchers.IO) {
            supervisorScope {
                val tuyaListDeferred: Deferred<Result<List<TuyaDevice>>>? = if (tuyaCreds.isConfigured) {
                    async<Result<List<TuyaDevice>>> {
                        try {
                            Result.success(
                                tuyaClient.getUserDevices(
                                    credentials = tuyaCreds,
                                    refreshStatuses = false,
                                    fetchFunctions = true,
                                ).filter { it.isControllableLight && it.canTogglePower }
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "NamedLight Tuya discovery error: ${e.message}")
                            Result.failure<List<TuyaDevice>>(e)
                        }
                    }
                } else {
                    null
                }

                val leproListDeferred: Deferred<Result<List<LeproDevice>>>? = if (leproCreds.isConfigured) {
                    async<Result<List<LeproDevice>>> {
                        try {
                            Result.success(
                                leproClient.getDevices(
                                    context = appContext,
                                    credentials = leproCreds,
                                    queryLiveStates = false,
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "NamedLight Lepro discovery error: ${e.message}")
                            Result.failure<List<LeproDevice>>(e)
                        }
                    }
                } else {
                    null
                }

                val tuyaDevicesResult = tuyaListDeferred?.await()
                val leproDevicesResult = leproListDeferred?.await()

                val tuyaLights: List<TuyaDevice> = tuyaDevicesResult?.getOrNull().orEmpty()
                val leproLights: List<LeproDevice> = leproDevicesResult?.getOrNull().orEmpty()

                val discoveryErrors = buildList {
                    tuyaDevicesResult?.exceptionOrNull()?.message?.let { add("Tuya: $it") }
                    leproDevicesResult?.exceptionOrNull()?.message?.let { add("Lepro: $it") }
                }

                val roomQuery = resolveRoomGroupQuery(command.targetName)
                val matchedTuya: List<TuyaDevice>
                val matchedLepro: List<LeproDevice>

                if (roomQuery != null) {
                    val tuyaAssignments = TuyaPrefs.loadRoomAssignments(appContext)
                    val leproAssignments = LeproPrefs.loadRoomAssignments(appContext)
                    matchedTuya = tuyaLights.filter { device ->
                        TuyaPrefs.resolveRoom(
                            assignments = tuyaAssignments,
                            itemKey = TuyaPrefs.bulbAssignmentKey(device.id),
                            itemName = device.name,
                        ) == roomQuery
                    }
                    matchedLepro = leproLights.filter { device ->
                        LeproPrefs.resolveRoom(
                            assignments = leproAssignments,
                            itemKey = LeproPrefs.bulbAssignmentKey(device.id),
                            itemName = device.name,
                        ) == roomQuery
                    }
                } else {
                    val scoredTuya = tuyaLights
                        .map { it to matchLightDeviceScore(command.targetName, it.name) }
                        .filter { it.second >= 65 }
                    val scoredLepro = leproLights
                        .map { it to matchLightDeviceScore(command.targetName, it.name) }
                        .filter { it.second >= 65 }

                    val maxScore = maxOf(
                        scoredTuya.maxOfOrNull { it.second } ?: 0,
                        scoredLepro.maxOfOrNull { it.second } ?: 0,
                    )
                    val threshold = if (maxScore >= 95) 95 else 65
                    matchedTuya = scoredTuya.filter { it.second >= threshold }.map { it.first }
                    matchedLepro = scoredLepro.filter { it.second >= threshold }.map { it.first }
                }

                val matchedNames = matchedTuya.map { it.name } + matchedLepro.map { it.name }
                Log.d(
                    TAG,
                    "NamedLight('${command.targetName}' -> $actionWord): matched Tuya=${matchedTuya.map { it.name }}, Lepro=${matchedLepro.map { it.name }}"
                )

                if (matchedTuya.isEmpty() && matchedLepro.isEmpty()) {
                    val allNames = (tuyaLights.map { it.name } + leproLights.map { it.name }).distinct()
                    val msg = when {
                        allNames.isNotEmpty() ->
                            "Could not find a light named '${command.targetName}'. Available: ${allNames.joinToString()}."
                        discoveryErrors.isNotEmpty() ->
                            "Could not load lights: ${discoveryErrors.joinToString("; ")}."
                        else ->
                            "No synced Tuya or Lepro lights found for '${command.targetName}'."
                    }
                    return@supervisorScope BrianVoiceRouteResult(
                        intent = command.intent,
                        transcript = transcript,
                        message = msg,
                        success = false,
                    )
                }

                val tuyaExec: List<Deferred<Pair<String, String?>>> = matchedTuya.map { device ->
                    async<Pair<String, String?>> {
                        try {
                            tuyaClient.toggleDevicePower(tuyaCreds, device, command.turnOn)
                            device.name to null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "NamedLight Tuya toggle failed for '${device.name}': ${e.message}")
                            device.name to (e.message ?: "Tuya error")
                        }
                    }
                }

                val leproExec: Deferred<List<Pair<String, String?>>>? = if (matchedLepro.isNotEmpty()) {
                    async<List<Pair<String, String?>>> {
                        try {
                            leproClient.setDevicesPower(
                                context = appContext,
                                credentials = leproCreds,
                                deviceIds = matchedLepro.map { it.id },
                                isOn = command.turnOn,
                            )
                            matchedLepro.map { it.name to null }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.d(TAG, "NamedLight Lepro toggle failed: ${e.message}")
                            matchedLepro.map { it.name to (e.message ?: "Lepro error") }
                        }
                    }
                } else {
                    null
                }

                val dispatchPairs = tuyaExec.awaitAll() + (leproExec?.await().orEmpty())
                val succeededNames = dispatchPairs.filter { it.second == null }.map { it.first }
                val failures = dispatchPairs.mapNotNull { (name, err) -> err?.let { "$name: $it" } }

                val message = when {
                    succeededNames.isNotEmpty() && failures.isEmpty() ->
                        "Turned $actionWord ${succeededNames.joinToString()}."
                    succeededNames.isNotEmpty() ->
                        "Turned $actionWord ${succeededNames.joinToString()} (failed: ${failures.joinToString("; ")})."
                    else ->
                        "Failed to turn $actionWord ${matchedNames.joinToString()}: ${failures.joinToString("; ")}."
                }

                BrianVoiceRouteResult(
                    intent = command.intent,
                    transcript = transcript,
                    message = message,
                    success = succeededNames.isNotEmpty(),
                )
            }
        }
    }

    private data class CloudDispatchOutcome(
        val provider: String,
        val succeeded: Int,
        val attempted: Int,
        val error: String?,
    )
}
