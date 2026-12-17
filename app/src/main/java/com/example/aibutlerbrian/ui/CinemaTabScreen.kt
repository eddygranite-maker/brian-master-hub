package com.example.aibutlerbrian.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvState
import com.example.aibutlerbrian.cinema.CinemaBangAccent
import com.example.aibutlerbrian.cinema.CinemaBangPrefs
import com.example.aibutlerbrian.cinema.CinemaBangService
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.macros.DrumAndBassController
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.tuya.TuyaLocalClient
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.voice.BrianVoiceCommandRouter
import kotlinx.coroutines.launch

private data class UkStreamTile(
    val id: String,
    val label: String,
    val badge: String,
    val accent: Color,
    val tvDeepLink: String,
    val phonePackages: List<String>,
)

private val ukStreamingTiles = listOf(
    UkStreamTile("bbc_iplayer", "BBC iPlayer", "BBC", Color(0xFF9E255C), "https://www.bbc.co.uk/iplayer", listOf("bbc.iplayer.android")),
    UkStreamTile("itvx", "ITVX", "ITVX", Color(0xFF2E6B42), "https://www.itv.com", listOf("air.ITVMobilePlayer", "com.itv.itvplayer")),
    UkStreamTile("channel_4", "Channel 4", "C4", Color(0xFF284D6B), "https://www.channel4.com", listOf("com.channel4.ondemand")),
    UkStreamTile("channel_5", "5", "5", Color(0xFF4C3785), "https://www.channel5.com", listOf("com.mobileiq.demand5", "com.channel5.my5")),
    UkStreamTile("netflix", "Netflix", "N", Color(0xFF9E1F1F), "https://www.netflix.com/title", listOf("com.netflix.mediaclient", "com.netflix.ninja")),
    UkStreamTile("prime_video", "Prime Video", "Prime", Color(0xFF1D6E8F), "https://app.primevideo.com", listOf("com.amazon.avod.thirdpartyclient")),
    UkStreamTile("discovery_plus", "discovery+", "d+", Color(0xFF245BA3), "https://www.discoveryplus.com/", listOf("com.discovery.discoveryplus.mobile", "com.discovery.dplay")),
    UkStreamTile("disney_plus", "Disney+", "D+", Color(0xFF1E3E8A), "https://www.disneyplus.com", listOf("com.disney.disneyplus")),
    UkStreamTile("paramount_plus", "Paramount+", "P+", Color(0xFF1E5291), "https://www.paramountplus.com", listOf("com.cbs.ca", "com.cbs.app", "com.paramount.plus")),
    UkStreamTile("youtube", "YouTube", "YT", Color(0xFFB3261E), "https://www.youtube.com", listOf("com.google.android.youtube")),
    UkStreamTile("pluto_tv", "Pluto TV", "Pluto", Color(0xFF2B3B5E), "https://pluto.tv", listOf("tv.pluto.android")),
    UkStreamTile("plex", "Plex", "Plex", Color(0xFFA67417), "https://app.plex.tv", listOf("com.plexapp.android")),
    UkStreamTile("blaze", "Blaze", "Blaze", Color(0xFFAD431B), "https://blaze.tv", listOf("uk.co.blaze.android", "com.aetn.blaze.uk")),
    UkStreamTile("rakuten_tv", "Rakuten TV", "RTV", Color(0xFF997A1A), "https://www.rakuten.tv", listOf("tv.wuaki.apptv", "com.rakuten.tv")),
    UkStreamTile("docplay", "DocPlay", "DocP", Color(0xFF2B5B73), "https://www.docplay.com", listOf("com.docplay.android")),
    UkStreamTile("tubi", "Tubi", "Tubi", Color(0xFF7A2882), "https://tubitv.com", listOf("com.tubitv")),
)

/**
 * Tab 2: Cinema — Unified Entertainment Deck.
 * - Unified TV Concierge input (routes voice/text queries to TV, streaming & genre presets)
 * - Cinema Bang toggle with animated audio-pulse indicator when active
 * - UK Streaming app quick-launch grid (TCL TV / Phone toggle)
 * - Clean TV / soundbar remote controls (+ Full Remote sheet access for pairing/ADB mouse)
 */
@Composable
internal fun CinemaTabScreen(
    onOpenFullRemote: () -> Unit,
    onOpenAllStreaming: () -> Unit,
    onLaunchVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val demoState by BoardroomDemoStore.state.collectAsState()
    val livePreset by MacroPrefs.activePreset.collectAsState()
    val cinemaBangState by CinemaBangService.state.collectAsState()
    val partyState by DrumAndBassController.state.collectAsState()

    val activePreset = if (demoState.enabled) demoState.activePreset else livePreset
    val bangRunning = if (demoState.enabled) demoState.cinemaBangActive else cinemaBangState.isRunning
    val bangFlashes = if (demoState.enabled) demoState.cinemaBangFlashCount else cinemaBangState.flashCount
    val auraColor = rememberAnimatedAuraColor(activePreset)

    val remote = remember { TvRemoteManager.activeRemoteOrDefault(context) }
    val tvState by (remote?.state?.collectAsState()
        ?: remember { mutableStateOf<AndroidTvState>(AndroidTvState.Idle) })
    val tvHost = remote?.device?.host ?: DEFAULT_LIVING_ROOM_IP

    var conciergeInput by rememberSaveable { mutableStateOf("") }
    var isRunningConcierge by remember { mutableStateOf(false) }
    var targetOnTv by rememberSaveable { mutableStateOf(true) }
    var launchingAppId by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            CinemaBangService.start(context)
            statusMessage = "Cinema Bang armed — listening for sub-bass impacts."
        } else {
            errorMessage = "Microphone permission is required for Cinema Bang."
        }
    }

    LaunchedEffect(remote) {
        if (!demoState.enabled && remote != null && remote.isPaired && remote.state.value is AndroidTvState.Idle) {
            remote.connect()
        }
    }

    fun toggleCinemaBang() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        errorMessage = null
        if (demoState.enabled) {
            statusMessage = BoardroomDemoStore.toggleCinemaBang()
            return
        }
        if (cinemaBangState.isRunning) {
            CinemaBangService.stop(context)
            statusMessage = "Cinema Bang stopped."
            return
        }
        val bangConfig = CinemaBangPrefs.loadConfig(context)
        val validationError = TuyaLocalClient.validateConfig(bangConfig)
        if (validationError != null) {
            errorMessage = "$validationError Open System → Cinema Bang to scan LAN."
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        CinemaBangService.start(context)
        statusMessage = "Cinema Bang armed on ${bangConfig.localIp}."
    }

    fun runConciergeQuery(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty() || isRunningConcierge) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        errorMessage = null
        if (demoState.enabled) {
            CinemaPreset.fromVoiceSceneAlias(query)?.let { preset ->
                statusMessage = BoardroomDemoStore.applyGenrePreset(preset)
                conciergeInput = ""
                return
            }
            val lower = query.lowercase()
            statusMessage = when {
                lower.contains("cinema") -> BoardroomDemoStore.applyCinemaMode()
                lower.contains("goodnight") -> BoardroomDemoStore.applyGoodnight()
                else -> BoardroomDemoStore.recordTvAction("Demo Concierge: Executed “$query” on Living Room TV.")
            }
            conciergeInput = ""
            return
        }

        scope.launch {
            isRunningConcierge = true
            try {
                val res = BrianVoiceCommandRouter.route(context, query)
                if (res != null) {
                    if (res.success) {
                        statusMessage = res.message
                        conciergeInput = ""
                    } else {
                        errorMessage = res.message
                    }
                } else {
                    errorMessage = "Concierge didn't match “$query”. Try “Open BBC iPlayer”, “TV Guide”, “Volume down 3”, or “Jungle lighting”."
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "Concierge command failed."
            } finally {
                isRunningConcierge = false
            }
        }
    }

    fun launchStreamTile(tile: UkStreamTile) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        errorMessage = null
        if (demoState.enabled) {
            val dest = if (targetOnTv) "Living Room TV" else "This Phone"
            statusMessage = BoardroomDemoStore.recordTvAction("Demo: Launched ${tile.label} on $dest.")
            return
        }
        if (!targetOnTv) {
            val intent = tile.phonePackages.firstNotNullOfOrNull { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg)
            }
            if (intent != null) {
                runCatching {
                    context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    statusMessage = "Opened ${tile.label} on this phone."
                }.onFailure {
                    errorMessage = "Could not open ${tile.label} on this phone."
                }
            } else {
                errorMessage = "${tile.label} is not installed on this phone."
            }
            return
        }
        if (launchingAppId != null) return
        scope.launch {
            launchingAppId = tile.id
            statusMessage = "Waking TV & launching ${tile.label}…"
            try {
                val result = TvRemoteManager.launchOnTv(
                    context = context,
                    uri = tile.tvDeepLink,
                    appLabel = tile.label,
                    ensureAwake = true,
                )
                result.onSuccess { statusMessage = it }
                    .onFailure { errorMessage = it.message ?: "Could not launch ${tile.label}." }
            } finally {
                launchingAppId = null
            }
        }
    }

    fun sendRemoteKey(key: AndroidTvKey, label: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        errorMessage = null
        if (demoState.enabled) {
            statusMessage = BoardroomDemoStore.recordTvAction("Demo Remote: Sent $label to Living Room TV.")
            return
        }
        scope.launch {
            val res = TvRemoteManager.sendKeyOnTv(context, key, label)
            res.onSuccess { statusMessage = it }
                .onFailure { errorMessage = it.message ?: "Could not send $label." }
        }
    }

    fun sendPower() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        errorMessage = null
        if (demoState.enabled) {
            statusMessage = BoardroomDemoStore.recordTvAction("Demo Remote: Toggled Living Room TV Power.")
            return
        }
        scope.launch {
            val res = TvRemoteManager.sendPowerOnTv(context, allowTuyaFallback = true)
            res.onSuccess { statusMessage = it }
                .onFailure { errorMessage = it.message ?: "TV power command failed." }
        }
    }

    fun sendGuide() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        errorMessage = null
        if (demoState.enabled) {
            statusMessage = BoardroomDemoStore.recordTvAction("Demo Remote: Opened TV Guide (EPG).")
            return
        }
        scope.launch {
            val res = TvRemoteManager.openTvGuide(context)
            res.onSuccess { statusMessage = it }
                .onFailure { errorMessage = it.message ?: "TV Guide command failed." }
        }
    }

    fun sendChannel(up: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        errorMessage = null
        if (demoState.enabled) {
            statusMessage = BoardroomDemoStore.recordTvAction("Demo Remote: Channel ${if (up) "Up" else "Down"}.")
            return
        }
        scope.launch {
            val res = TvRemoteManager.sendChannelStepOnTv(context, up = up)
            res.onSuccess { statusMessage = it }
                .onFailure { errorMessage = it.message ?: "Channel command failed." }
        }
    }

    val tvHeaderStatus = if (demoState.enabled) {
        demoState.lastTvStatus
    } else {
        when (val st = tvState) {
            is AndroidTvState.Active -> "Living Room TV • Connected ($tvHost)"
            is AndroidTvState.Connecting -> "Connecting to TV ($tvHost)…"
            is AndroidTvState.Reconnecting -> "Reconnecting (${st.attempt})…"
            is AndroidTvState.Error -> "TV: ${st.message}"
            is AndroidTvState.Idle -> if (remote?.isPaired == true) "Living Room TV • Ready ($tvHost)" else "TV not paired — tap Full Remote"
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        AmbientAuraHeader(
            title = "Cinema",
            subtitle = tvHeaderStatus,
            activePreset = activePreset,
            isDemoMode = demoState.enabled,
            trailing = {
                OutlinedButton(
                    onClick = onOpenFullRemote,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ObsidianHairline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "Full Remote",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ChampagneGold,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!errorMessage.isNullOrBlank()) {
                item(key = "cinema_error") {
                    InlineErrorCard(
                        title = "Cinema Notice",
                        message = errorMessage.orEmpty(),
                        onDismiss = { errorMessage = null },
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                item(key = "cinema_status") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurfaceElevated,
                        border = BorderStroke(1.dp, auraColor.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(auraColor),
                            )
                            Text(
                                text = statusMessage.orEmpty(),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 1. Unified TV Concierge Input
            item(key = "tv_concierge_card") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "TV Concierge",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLaunchVoice()
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = ChampagneGold.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.5f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    FlagshipVectorIcon(
                                        type = FlagshipIconType.VOICE_MIC,
                                        tint = ChampagneGold,
                                        size = 14.dp,
                                    )
                                    Text(
                                        text = "Voice",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ChampagneGold,
                                        softWrap = false,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = conciergeInput,
                                onValueChange = { conciergeInput = it },
                                modifier = Modifier.weight(1f),
                                placeholder = {
                                    Text(
                                        text = "e.g. Open Netflix, TV Guide, Jungle lighting…",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = { runConciergeQuery(conciergeInput) }
                                ),
                            )
                            Button(
                                onClick = { runConciergeQuery(conciergeInput) },
                                enabled = conciergeInput.isNotBlank() && !isRunningConcierge,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ChampagneGold,
                                    contentColor = ObsidianBg,
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                if (isRunningConcierge) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = ObsidianBg,
                                    )
                                } else {
                                    Text("Go", fontWeight = FontWeight.Bold, softWrap = false, maxLines = 1)
                                }
                            }
                        }

                        // Quick Concierge suggestion pills
                        val suggestions = listOf("TV Guide", "Cinema Mode", "Jungle", "Underwater")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            suggestions.forEach { prompt ->
                                Surface(
                                    onClick = { runConciergeQuery(prompt) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = ObsidianSurfaceElevated,
                                    border = BorderStroke(1.dp, ObsidianHairline),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = prompt,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            softWrap = false,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Cinema Bang Toggle Card with Animated Audio-Pulse Indicator
            item(key = "cinema_bang_toggle_card") {
                val bangBorderColor by animateColorAsState(
                    targetValue = if (bangRunning) CinemaBangAccent else ObsidianHairline,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "cinemaBangBorder",
                )
                val bangBgColor by animateColorAsState(
                    targetValue = if (bangRunning) CinemaBangAccent.copy(alpha = 0.14f) else ObsidianSurface,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "cinemaBangBg",
                )

                Surface(
                    onClick = ::toggleCinemaBang,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = bangBgColor,
                    border = BorderStroke(if (bangRunning) 1.5.dp else 1.dp, bangBorderColor),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    if (bangRunning) CinemaBangAccent.copy(alpha = 0.24f)
                                    else ObsidianSurfaceElevated
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            AudioPulseIndicator(
                                isActive = bangRunning,
                                accentColor = CinemaBangAccent,
                                liveLevel = if (demoState.enabled) 0.55f else cinemaBangState.bassLevel,
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (bangRunning) "Cinema Bang • Active" else "Cinema Bang",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (bangRunning) {
                                    "Listening (<180Hz) • $bangFlashes impact flash${if (bangFlashes == 1) "" else "es"} • Tap to stop"
                                } else {
                                    "Local TCP 6668 sub-bass impact flash • Tap to arm"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (bangRunning) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (bangRunning) CinemaBangAccent else ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, if (bangRunning) CinemaBangAccent else ObsidianHairline),
                        ) {
                            Text(
                                text = if (bangRunning) "LIVE" else "ARM",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                                color = if (bangRunning) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                softWrap = false,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // 2b. Drum & Bass Party Mode (prefers TCL TV YouTube if paired, else phone YouTube)
            item(key = "cinema_dnb_party_card") {
                DrumAndBassPartyCard(
                    partyState = partyState,
                    onStartParty = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        errorMessage = null
                        scope.launch {
                            statusMessage = DrumAndBassController.startParty(
                                context = context,
                                preferTv = targetOnTv,
                                isDemoMode = demoState.enabled,
                            )
                        }
                    },
                    onStopParty = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        errorMessage = null
                        scope.launch {
                            statusMessage = DrumAndBassController.stopParty(
                                context = context,
                                isDemoMode = demoState.enabled,
                            )
                        }
                    },
                )
            }

            // 3. UK Streaming App Quick-Launch Grid
            item(key = "uk_streaming_grid") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "UK Streaming",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    onClick = { targetOnTv = !targetOnTv },
                                    shape = RoundedCornerShape(999.dp),
                                    color = ObsidianSurfaceElevated,
                                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.45f)),
                                ) {
                                    Text(
                                        text = if (targetOnTv) "📺 TCL TV" else "📱 Phone",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ChampagneGold,
                                        softWrap = false,
                                        maxLines = 1,
                                    )
                                }
                                Surface(
                                    onClick = onOpenAllStreaming,
                                    shape = RoundedCornerShape(999.dp),
                                    color = ObsidianSurfaceElevated,
                                    border = BorderStroke(1.dp, ObsidianHairline),
                                ) {
                                    Text(
                                        text = "All →",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        softWrap = false,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        ukStreamingTiles.chunked(4).forEach { rowTiles ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowTiles.forEach { tile ->
                                    val isBusy = launchingAppId == tile.id
                                    Surface(
                                        onClick = { launchStreamTile(tile) },
                                        enabled = launchingAppId == null,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        color = ObsidianSurfaceElevated,
                                        border = BorderStroke(1.dp, tile.accent.copy(alpha = 0.45f)),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 4.dp, vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(tile.accent),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (isBusy) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp,
                                                        color = Color.White,
                                                    )
                                                } else {
                                                    Text(
                                                        text = tile.badge,
                                                        color = Color.White,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        softWrap = false,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = tile.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Clean TV / Soundbar Remote Controls
            item(key = "tv_remote_deck") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Header row: Title + Power & Guide
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "TV & Soundbar Remote",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    onClick = ::sendGuide,
                                    shape = RoundedCornerShape(999.dp),
                                    color = ObsidianSurfaceElevated,
                                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.55f)),
                                ) {
                                    Text(
                                        text = "📺 Guide",
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ChampagneGold,
                                        softWrap = false,
                                        maxLines = 1,
                                    )
                                }
                                Surface(
                                    onClick = ::sendPower,
                                    shape = CircleShape,
                                    color = Color(0xFFE24C4B),
                                ) {
                                    Box(
                                        modifier = Modifier.size(34.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "⏻",
                                            color = Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }

                        // Media transport bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val transport = listOf(
                                Triple("⏮", "Prev", AndroidTvKey.MediaPrevious),
                                Triple("⏪", "Rew", AndroidTvKey.MediaRewind),
                                Triple("⏯", "Play/Pause", AndroidTvKey.MediaPlayPause),
                                Triple("⏩", "FF", AndroidTvKey.MediaFastForward),
                                Triple("⏭", "Next", AndroidTvKey.MediaNext),
                            )
                            transport.forEach { (sym, label, key) ->
                                val isPrimary = key == AndroidTvKey.MediaPlayPause
                                Surface(
                                    onClick = { sendRemoteKey(key, label) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isPrimary) ChampagneGold.copy(alpha = 0.16f) else ObsidianSurfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isPrimary) ChampagneGold.copy(alpha = 0.55f) else ObsidianHairline,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = sym,
                                            fontSize = 15.sp,
                                            color = if (isPrimary) ChampagneGold else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }

                        // Center remote deck: VOL rocker | Compact D-Pad | CH rocker
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(156.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // VOL Rocker
                            CompactRockerPill(
                                label = "VOL",
                                topSymbol = "+",
                                bottomSymbol = "−",
                                onTop = { sendRemoteKey(AndroidTvKey.VolumeUp, "Volume Up") },
                                onBottom = { sendRemoteKey(AndroidTvKey.VolumeDown, "Volume Down") },
                            )

                            // Compact D-Pad
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RemotePadButton(
                                    label = "▲",
                                    modifier = Modifier.width(68.dp).height(44.dp),
                                    onClick = { sendRemoteKey(AndroidTvKey.DPadUp, "Up") },
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RemotePadButton(
                                        label = "◀",
                                        modifier = Modifier.width(54.dp).height(46.dp),
                                        onClick = { sendRemoteKey(AndroidTvKey.DPadLeft, "Left") },
                                    )
                                    Surface(
                                        onClick = { sendRemoteKey(AndroidTvKey.DPadCenter, "OK") },
                                        modifier = Modifier.size(54.dp),
                                        shape = CircleShape,
                                        color = ChampagneGold,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "OK",
                                                color = ObsidianBg,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                            )
                                        }
                                    }
                                    RemotePadButton(
                                        label = "▶",
                                        modifier = Modifier.width(54.dp).height(46.dp),
                                        onClick = { sendRemoteKey(AndroidTvKey.DPadRight, "Right") },
                                    )
                                }
                                RemotePadButton(
                                    label = "▼",
                                    modifier = Modifier.width(68.dp).height(44.dp),
                                    onClick = { sendRemoteKey(AndroidTvKey.DPadDown, "Down") },
                                )
                            }

                            // CH Rocker
                            CompactRockerPill(
                                label = "CH",
                                topSymbol = "▲",
                                bottomSymbol = "▼",
                                onTop = { sendChannel(up = true) },
                                onBottom = { sendChannel(up = false) },
                            )
                        }

                        // Utility row: Back | Home | Mute
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                Triple("↩ Back", "Back", AndroidTvKey.Back),
                                Triple("⌂ Home", "Home", AndroidTvKey.Home),
                                Triple("🔇 Mute", "Mute", AndroidTvKey.Mute),
                            ).forEach { (display, label, key) ->
                                Surface(
                                    onClick = { sendRemoteKey(key, label) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    color = ObsidianSurfaceElevated,
                                    border = BorderStroke(1.dp, ObsidianHairline),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = display,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            softWrap = false,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactRockerPill(
    label: String,
    topSymbol: String,
    bottomSymbol: String,
    onTop: () -> Unit,
    onBottom: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .width(54.dp)
            .height(148.dp),
        shape = RoundedCornerShape(27.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianHairline),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable(onClick = onTop),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = topSymbol,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = ChampagneGold,
                softWrap = false,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable(onClick = onBottom),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = bottomSymbol,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun RemotePadButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianHairline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
