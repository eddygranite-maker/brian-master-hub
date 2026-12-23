package com.example.aibutlerbrian.androidtv

import android.content.Context
import com.example.aibutlerbrian.tv.TvRoom
import com.example.aibutlerbrian.ui.DEFAULT_BEDROOM_FIRE_TV_IP
import com.example.aibutlerbrian.ui.DEFAULT_BEDROOM_FIRE_TV_PORT
import com.example.aibutlerbrian.ui.loadBedroomAdbPort
import com.example.aibutlerbrian.ui.loadRoomHost
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FireTvConfig(
    val host: String = DEFAULT_BEDROOM_FIRE_TV_IP,
    val port: Int = DEFAULT_BEDROOM_FIRE_TV_PORT,
) {
    val endpointLabel: String get() = "$host:$port"
}

/**
 * Pure-Kotlin ADB over TCP controller for the Bedroom Amazon Fire TV Stick (`192.168.0.168:5555`).
 * Reuses [AdbMouseClient]'s persistent RSA keypair & ADB v1 transport so Fire OS only prompts
 * for network ADB authorization once.
 */
object FireTvAdbClient {
    const val KEYCODE_HOME = 3
    const val KEYCODE_BACK = 4
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_DPAD_CENTER = 23
    const val KEYCODE_VOLUME_UP = 24
    const val KEYCODE_VOLUME_DOWN = 25
    const val KEYCODE_POWER = 26
    const val KEYCODE_MENU = 82
    const val KEYCODE_MEDIA_PLAY_PAUSE = 85
    const val KEYCODE_MEDIA_NEXT = 87
    const val KEYCODE_MEDIA_PREVIOUS = 88
    const val KEYCODE_MEDIA_REWIND = 89
    const val KEYCODE_MEDIA_FAST_FORWARD = 90
    const val KEYCODE_VOLUME_MUTE = 164
    const val KEYCODE_CHANNEL_UP = 166
    const val KEYCODE_CHANNEL_DOWN = 167
    const val KEYCODE_SLEEP = 223
    const val KEYCODE_WAKEUP = 224

    internal data class FireOsAppSpec(
        val id: String,
        val label: String,
        val packages: List<String>,
        val aliases: List<String>,
    )

    internal val FIRE_OS_APPS: List<FireOsAppSpec> = listOf(
        FireOsAppSpec(
            id = "netflix",
            label = "Netflix",
            packages = listOf("com.netflix.ninja"),
            aliases = listOf("netflix"),
        ),
        FireOsAppSpec(
            id = "youtube",
            label = "YouTube",
            packages = listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv"),
            aliases = listOf("youtube", "yt"),
        ),
        FireOsAppSpec(
            id = "prime_video",
            label = "Prime Video",
            packages = listOf("com.amazon.firebat", "com.amazon.avod.thirdpartyclient"),
            aliases = listOf("prime video", "amazon prime", "amazon prime video", "prime"),
        ),
        FireOsAppSpec(
            id = "disney_plus",
            label = "Disney+",
            packages = listOf("com.disney.disneyplus"),
            aliases = listOf("disney+", "disney plus", "disney"),
        ),
        FireOsAppSpec(
            id = "bbc_iplayer",
            label = "BBC iPlayer",
            packages = listOf("com.bbc.iplayer", "bbc.iplayer.android"),
            aliases = listOf("bbc iplayer", "iplayer", "bbc"),
        ),
        FireOsAppSpec(
            id = "itvx",
            label = "ITVX",
            packages = listOf("com.itv.itvplayer", "air.ITVMobilePlayer"),
            aliases = listOf("itvx", "itv", "itv hub"),
        ),
        FireOsAppSpec(
            id = "channel_4",
            label = "Channel 4",
            packages = listOf("com.channel4.ondemand"),
            aliases = listOf("channel 4", "channel four", "all 4", "all four"),
        ),
        FireOsAppSpec(
            id = "channel_5",
            label = "5",
            packages = listOf("com.channel5.my5", "com.mobileiq.demand5"),
            aliases = listOf("5", "channel 5", "channel five", "my5", "my 5"),
        ),
        FireOsAppSpec(
            id = "discovery_plus",
            label = "discovery+",
            packages = listOf("com.discovery.dplay", "com.discovery.discoveryplus.mobile"),
            aliases = listOf("discovery+", "discovery plus", "discovery"),
        ),
        FireOsAppSpec(
            id = "paramount_plus",
            label = "Paramount+",
            packages = listOf("com.cbs.ca", "com.paramount.plus"),
            aliases = listOf("paramount+", "paramount plus", "paramount"),
        ),
        FireOsAppSpec(
            id = "pluto_tv",
            label = "Pluto TV",
            packages = listOf("tv.pluto.android"),
            aliases = listOf("pluto tv", "pluto"),
        ),
        FireOsAppSpec(
            id = "plex",
            label = "Plex",
            packages = listOf("com.plexapp.android"),
            aliases = listOf("plex"),
        ),
        FireOsAppSpec(
            id = "tubi",
            label = "Tubi",
            packages = listOf("com.tubitv"),
            aliases = listOf("tubi", "tubi tv"),
        ),
    )

    private var cachedEndpoint: Pair<String, Int>? = null
    private var cachedClient: AdbMouseClient? = null

    private val _lastAwakeState = MutableStateFlow(true)
    val lastAwakeState: StateFlow<Boolean> = _lastAwakeState.asStateFlow()

    fun loadConfig(context: Context): FireTvConfig {
        val appContext = context.applicationContext
        return FireTvConfig(
            host = loadRoomHost(appContext, TvRoom.BEDROOM),
            port = loadBedroomAdbPort(appContext),
        )
    }

    @Synchronized
    fun getOrCreateClient(
        context: Context,
        hostOverride: String? = null,
        portOverride: Int? = null,
    ): AdbMouseClient {
        val cfg = loadConfig(context)
        val host = hostOverride?.trim()?.takeIf { it.isNotEmpty() } ?: cfg.host
        val port = (portOverride ?: cfg.port).coerceIn(1, 65535)
        val endpoint = host to port
        val existing = cachedClient
        if (existing != null && cachedEndpoint == endpoint) {
            return existing
        }
        existing?.disconnectAsync()
        val created = AdbMouseClient(
            context = context.applicationContext,
            host = host,
            port = port,
        )
        cachedEndpoint = endpoint
        cachedClient = created
        return created
    }

    @Synchronized
    fun resetClient() {
        cachedClient?.disconnectAsync()
        cachedClient = null
        cachedEndpoint = null
    }

    internal fun mapAndroidTvKeyToKeyCode(key: AndroidTvKey): Int? = when (key) {
        AndroidTvKey.DPadUp -> KEYCODE_DPAD_UP
        AndroidTvKey.DPadDown -> KEYCODE_DPAD_DOWN
        AndroidTvKey.DPadLeft -> KEYCODE_DPAD_LEFT
        AndroidTvKey.DPadRight -> KEYCODE_DPAD_RIGHT
        AndroidTvKey.DPadCenter -> KEYCODE_DPAD_CENTER
        AndroidTvKey.Back -> KEYCODE_BACK
        AndroidTvKey.Home -> KEYCODE_HOME
        AndroidTvKey.Menu -> KEYCODE_MENU
        AndroidTvKey.MediaPlayPause -> KEYCODE_MEDIA_PLAY_PAUSE
        AndroidTvKey.MediaNext -> KEYCODE_MEDIA_NEXT
        AndroidTvKey.MediaPrevious -> KEYCODE_MEDIA_PREVIOUS
        AndroidTvKey.MediaRewind -> KEYCODE_MEDIA_REWIND
        AndroidTvKey.MediaFastForward -> KEYCODE_MEDIA_FAST_FORWARD
        AndroidTvKey.VolumeUp -> KEYCODE_VOLUME_UP
        AndroidTvKey.VolumeDown -> KEYCODE_VOLUME_DOWN
        AndroidTvKey.Mute -> KEYCODE_VOLUME_MUTE
        AndroidTvKey.ChannelUp, AndroidTvKey.PageUp -> KEYCODE_CHANNEL_UP
        AndroidTvKey.ChannelDown, AndroidTvKey.PageDown -> KEYCODE_CHANNEL_DOWN
        AndroidTvKey.Wakeup -> KEYCODE_WAKEUP
        AndroidTvKey.Sleep -> KEYCODE_SLEEP
        AndroidTvKey.Power -> KEYCODE_POWER
        else -> null
    }

    internal fun resolveFireOsPackages(appNameOrIdOrPackage: String): Pair<String, List<String>>? {
        val raw = appNameOrIdOrPackage.trim()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase(Locale.UK)
            .replace("+", " plus ")
            .replace(Regex("[^a-z0-9.\\s_]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // Direct package name passed (e.g. com.netflix.ninja)
        if (raw.contains('.') && !raw.contains(' ') && !raw.startsWith("http", ignoreCase = true)) {
            val matchedSpec = FIRE_OS_APPS.firstOrNull { spec ->
                spec.packages.any { it.equals(raw, ignoreCase = true) }
            }
            return (matchedSpec?.label ?: raw) to (matchedSpec?.packages ?: listOf(raw))
        }

        // Match by id, label, or alias
        FIRE_OS_APPS.firstOrNull { spec ->
            spec.id.equals(raw, ignoreCase = true) ||
                spec.label.equals(raw, ignoreCase = true) ||
                spec.aliases.any { alias ->
                    val normAlias = alias.lowercase(Locale.UK)
                        .replace("+", " plus ")
                        .replace(Regex("[^a-z0-9\\s]"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    lower == normAlias || lower == spec.id
                }
        }?.let { return it.label to it.packages }

        // Partial contains fallback for URLs or app labels (e.g. "https://www.netflix.com/title")
        FIRE_OS_APPS.firstOrNull { spec ->
            spec.aliases.any { alias ->
                alias.length >= 3 && lower.contains(alias.lowercase(Locale.UK))
            }
        }?.let { return it.label to it.packages }

        return null
    }

    internal fun buildMonkeyLaunchCommand(packageName: String): String =
        "monkey -p $packageName -c android.intent.category.LEANBACK_LAUNCHER 1"

    internal fun buildAmStartFallbackCommand(packageName: String): String =
        "am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER $packageName"

    internal fun isMonkeyLaunchFailure(output: String): Boolean {
        val lower = output.lowercase(Locale.UK)
        return lower.contains("no activities found") ||
            lower.contains("monkey aborted") ||
            lower.contains("error") ||
            lower.contains("exception") ||
            lower.contains("not found")
    }

    internal fun isAmStartFailure(output: String): Boolean {
        val lower = output.lowercase(Locale.UK)
        return lower.contains("error:") ||
            lower.contains("unable to resolve") ||
            lower.contains("does not exist") ||
            lower.contains("securityexception")
    }

    suspend fun sendKeyEvent(
        context: Context,
        keyCode: Int,
        label: String = "Key $keyCode",
    ): Result<String> {
        val client = getOrCreateClient(context)
        val res = client.execShellWithOutput("input keyevent $keyCode")
        return res.map {
            if (keyCode == KEYCODE_WAKEUP) _lastAwakeState.value = true
            if (keyCode == KEYCODE_SLEEP) _lastAwakeState.value = false
            "Sent $label to Bedroom Fire TV (${client.host}:${client.port})."
        }
    }

    suspend fun sendAndroidTvKey(
        context: Context,
        key: AndroidTvKey,
        label: String,
    ): Result<String> {
        val keyCode = mapAndroidTvKeyToKeyCode(key)
            ?: return Result.failure(IllegalArgumentException("Key '$label' is not mapped for Bedroom Fire TV."))
        return sendKeyEvent(context, keyCode, label)
    }

    suspend fun sendKeyEvents(
        context: Context,
        keyCode: Int,
        steps: Int,
        label: String,
        gapMs: Long = 80L,
    ): Result<String> {
        val count = steps.coerceIn(1, 10)
        val client = getOrCreateClient(context)
        for (i in 0 until count) {
            val stepRes = client.execShellWithOutput("input keyevent $keyCode")
            if (stepRes.isFailure) {
                return Result.failure(stepRes.exceptionOrNull() ?: IllegalStateException("Fire TV ADB command failed."))
            }
            if (i < count - 1 && gapMs > 0L) {
                delay(gapMs)
            }
        }
        val suffix = if (count > 1) " ×$count" else ""
        return Result.success("Sent $label$suffix to Bedroom Fire TV (${client.host}:${client.port}).")
    }

    /**
     * Controls Bedroom Fire TV Stick HDMI-CEC power:
     * - `turnOn = true` sends `KEYCODE_WAKEUP` (224)
     * - `turnOn = false` sends `KEYCODE_SLEEP` (223)
     */
    suspend fun sendPower(
        context: Context,
        turnOn: Boolean,
    ): Result<String> {
        val keyCode = if (turnOn) KEYCODE_WAKEUP else KEYCODE_SLEEP
        val label = if (turnOn) "Wake (HDMI-CEC On)" else "Sleep (HDMI-CEC Off)"
        return sendKeyEvent(context, keyCode, label)
    }

    suspend fun togglePower(context: Context): Result<String> {
        val nextTurnOn = !_lastAwakeState.value
        return sendPower(context, turnOn = nextTurnOn)
    }

    /**
     * Launches a Fire OS app over ADB using:
     * 1. `monkey -p <package> -c android.intent.category.LEANBACK_LAUNCHER 1`
     * 2. Fallback: `am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER <package>`
     * Tries all candidate packages (e.g. `com.amazon.firetv.youtube` -> `com.google.android.youtube.tv`).
     */
    suspend fun launchApp(
        context: Context,
        appNameOrPackage: String,
        ensureAwake: Boolean = true,
    ): Result<String> {
        val resolved = resolveFireOsPackages(appNameOrPackage)
            ?: return Result.failure(
                IllegalArgumentException(
                    "No Fire TV package mapping for '$appNameOrPackage'. Try Netflix, YouTube, Prime Video, or Disney+."
                )
            )
        val (label, packages) = resolved
        val client = getOrCreateClient(context)

        if (ensureAwake) {
            runCatching { client.execShellWithOutput("input keyevent $KEYCODE_WAKEUP") }
            _lastAwakeState.value = true
            delay(250L)
        }

        var lastError: Throwable? = null
        for (pkg in packages) {
            val monkeyRes = client.execShellWithOutput(buildMonkeyLaunchCommand(pkg))
            if (monkeyRes.isSuccess) {
                val out = monkeyRes.getOrDefault("")
                if (!isMonkeyLaunchFailure(out)) {
                    return Result.success("Launched $label ($pkg) on Bedroom Fire TV (${client.host}:${client.port}).")
                }
            } else {
                lastError = monkeyRes.exceptionOrNull()
                // If socket/ADB connection failed altogether, abort early rather than retrying every package.
                break
            }

            // Fallback: am start with LEANBACK_LAUNCHER
            val amRes = client.execShellWithOutput(buildAmStartFallbackCommand(pkg))
            if (amRes.isSuccess) {
                val amOut = amRes.getOrDefault("")
                if (!isAmStartFailure(amOut)) {
                    return Result.success("Launched $label ($pkg) on Bedroom Fire TV (${client.host}:${client.port}).")
                }
            } else {
                lastError = amRes.exceptionOrNull()
                break
            }
        }

        return Result.failure(
            lastError ?: IllegalStateException(
                "Could not launch $label on Bedroom Fire TV (${client.host}:${client.port}) — tried ${packages.joinToString()}."
            )
        )
    }

    /**
     * Opens a YouTube search URL on Bedroom Fire TV via ADB `am start -a android.intent.action.VIEW`,
     * falling back to launching the Fire OS YouTube app (`com.amazon.firetv.youtube` / `com.google.android.youtube.tv`).
     */
    suspend fun launchYouTubeSearch(
        context: Context,
        searchUrl: String,
    ): Result<String> {
        val client = getOrCreateClient(context)
        runCatching { client.execShellWithOutput("input keyevent $KEYCODE_WAKEUP") }
        _lastAwakeState.value = true
        delay(250L)

        val safeUrl = searchUrl.trim().replace("'", "")
        val viewRes = client.execShellWithOutput(
            "am start -a android.intent.action.VIEW -d '$safeUrl'"
        )
        if (viewRes.isSuccess && !isAmStartFailure(viewRes.getOrDefault(""))) {
            return Result.success("Launched YouTube Drum & Bass on Bedroom Fire TV (${client.host}:${client.port}).")
        }
        return launchApp(context, "youtube", ensureAwake = false)
    }
}
