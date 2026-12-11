package com.example.aibutlerbrian.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.androidtv.AdbMouseClient
import com.example.aibutlerbrian.androidtv.AdbMouseManager
import com.example.aibutlerbrian.androidtv.AdbMouseState
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvState
import com.example.aibutlerbrian.androidtv.TvChannelKeyMode
import com.example.aibutlerbrian.androidtv.TvPowerKeyMode
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.tuya.TuyaScene
import com.example.aibutlerbrian.tv.TvRoom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

private val RemoteBodyTop = Color(0xFF202724)
private val RemoteBodyBottom = Color(0xFF0E1311)
private val RemoteButtonBg = Color(0xFF2B3430)
private val RemoteButtonElevated = Color(0xFF39443F)
private val RemoteTextPrimary = Color(0xFFF3F6F4)
private val RemoteTextMuted = Color(0xFFA7B5AD)
private val RemoteAccent = Color(0xFFD8B76B)
private val RemotePowerRed = Color(0xFFE24C4B)
private val StatusGreen = Color(0xFF4CAF50)
private val StatusAmber = Color(0xFFFFB74D)
private val StatusRed = Color(0xFFE24C4B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvRemoteScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedRoom by rememberSaveable { mutableStateOf(loadSelectedTvRoom(context)) }
    var savedHost by remember(selectedRoom) {
        mutableStateOf(loadRoomHost(context, selectedRoom))
    }
    var hostInput by remember(selectedRoom, savedHost) {
        mutableStateOf(savedHost)
    }
    var pairingRevision by remember { mutableIntStateOf(0) }
    var statusMessage by remember(selectedRoom) {
        mutableStateOf(
            if (savedHost.isBlank()) "Tap ⚙ to enter TV IP and pair."
            else "Tap ⚙ for Wi-Fi TV settings."
        )
    }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var powerKeyMode by remember { mutableStateOf(loadTvPowerKeyMode(context)) }
    var channelKeyMode by remember { mutableStateOf(loadTvChannelKeyMode(context)) }
    val tuyaConfigured = remember(showSettingsSheet) {
        TuyaPrefs.loadCredentials(context).isConfigured
    }
    var tvGuideMapping by remember { mutableStateOf(loadTvGuideSceneMapping(context)) }
    var discoveredTvGuideScenes by remember { mutableStateOf<List<TuyaScene>>(emptyList()) }
    var isSyncingTvGuideScenes by remember { mutableStateOf(false) }
    var showKeyboardDialog by remember { mutableStateOf(false) }
    var keyboardText by remember { mutableStateOf("") }
    var pairingRequest by remember { mutableStateOf<CompletableDeferred<String?>?>(null) }
    var pairingCode by remember { mutableStateOf("") }

    val remote = remember(selectedRoom, savedHost, pairingRevision) {
        TvRemoteManager.getOrCreateRemote(context, selectedRoom, savedHost)
    }

    val connectionState by (remote?.state?.collectAsState()
        ?: remember { mutableStateOf<AndroidTvState>(AndroidTvState.Idle) })
    val isConnected = connectionState is AndroidTvState.Active
    val isPaired = remember(remote, pairingRevision) { remote?.isPaired == true }

    // Auto-connect seamlessly when entering the remote if already paired and idle.
    LaunchedEffect(remote, isPaired) {
        val activeRemote = remote ?: return@LaunchedEffect
        if (activeRemote.isPaired && activeRemote.state.value is AndroidTvState.Idle) {
            activeRemote.connect()
        }
    }

    LaunchedEffect(showSettingsSheet) {
        if (showSettingsSheet) {
            tvGuideMapping = loadTvGuideSceneMapping(context)
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })

    val effectiveAdbHost = savedHost.ifBlank { DEFAULT_LIVING_ROOM_IP }
    val adbMouse = remember(effectiveAdbHost) {
        AdbMouseManager.getOrCreateClient(context, effectiveAdbHost)
    }
    val adbState by (adbMouse?.state?.collectAsState()
        ?: remember { mutableStateOf<AdbMouseState>(AdbMouseState.Disconnected) })
    val cursorPos by (adbMouse?.cursor?.collectAsState()
        ?: remember { mutableStateOf(AdbMouseClient.DEFAULT_SCREEN_WIDTH / 2 to AdbMouseClient.DEFAULT_SCREEN_HEIGHT / 2) })

    val initialScreenSize = remember { AdbMouseManager.loadScreenSize(context) }
    var adbWidthInput by remember { mutableStateOf(initialScreenSize.first.toString()) }
    var adbHeightInput by remember { mutableStateOf(initialScreenSize.second.toString()) }
    var pointerSpeed by remember { mutableFloatStateOf(AdbMouseManager.loadPointerSpeed(context)) }

    // Auto-connect ADB TCP (port 5555) when switching to the Mouse panel.
    LaunchedEffect(pagerState.currentPage, adbMouse) {
        if (pagerState.currentPage == 2 && adbMouse != null) {
            val st = adbMouse.state.value
            if (st is AdbMouseState.Disconnected || st is AdbMouseState.Error) {
                adbMouse.connect()
            }
        }
    }

    fun runAdbAction(actionLabel: String, block: suspend (AdbMouseClient) -> Result<Unit>) {
        val client = adbMouse
        if (client == null) {
            Toast.makeText(context, "Configure TV IP in Settings (⚙) first.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val result = block(client)
            result.onFailure { err ->
                Toast.makeText(
                    context,
                    "$actionLabel failed: ${err.message ?: "ADB error"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun openFullCursorApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(AdbMouseClient.FULL_CURSOR_APP_PACKAGE)
        if (intent == null) {
            Toast.makeText(
                context,
                "ADB Mouse app (${AdbMouseClient.FULL_CURSOR_APP_PACKAGE}) is not installed.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        try {
            context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(context, "Could not launch Full Cursor App.", Toast.LENGTH_SHORT).show()
        }
    }

    fun sendTvKey(key: AndroidTvKey, label: String) {
        val activeRemote = remote
        if (activeRemote == null) {
            showSettingsSheet = true
            Toast.makeText(context, "Configure TV IP in Settings (⚙) first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isConnected) {
            scope.launch {
                if (activeRemote.isPaired) {
                    statusMessage = "Connecting to $savedHost…"
                    val result = TvRemoteManager.sendKeyOnTv(context, key, label)
                    result.onFailure {
                        Toast.makeText(context, it.message ?: "TV not connected", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    showSettingsSheet = true
                    Toast.makeText(context, "Pair with $savedHost in Settings (⚙) first.", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        scope.launch {
            activeRemote.sendKey(key)
        }
    }

    fun sendTvPower(modeOverride: TvPowerKeyMode? = null) {
        val effectiveMode = modeOverride ?: powerKeyMode
        scope.launch {
            val result = TvRemoteManager.sendPowerOnTv(
                context = context,
                modeOverride = effectiveMode,
                allowTuyaFallback = true
            )
            result.onFailure {
                Toast.makeText(
                    context,
                    it.message ?: "TV power command failed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun sendTvGuide() {
        scope.launch {
            val result = TvRemoteManager.openTvGuide(
                context = context,
                preloadedScenes = discoveredTvGuideScenes.takeIf { it.isNotEmpty() }
            )
            result.onSuccess {
                tvGuideMapping = loadTvGuideSceneMapping(context)
            }.onFailure { err ->
                if (!loadTvGuideSceneMapping(context).isMapped) {
                    showSettingsSheet = true
                }
                Toast.makeText(
                    context,
                    err.message ?: "TV Guide Tuya scene failed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun sendTvChannelStep(up: Boolean) {
        val activeRemote = remote
        if (activeRemote == null) {
            showSettingsSheet = true
            Toast.makeText(context, "Configure TV IP in Settings (⚙) first.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val result = TvRemoteManager.sendChannelStepOnTv(
                context = context,
                up = up,
                modeOverride = channelKeyMode
            )
            result.onFailure {
                if (!activeRemote.isPaired) {
                    showSettingsSheet = true
                }
                Toast.makeText(
                    context,
                    it.message ?: "Channel command failed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun startPairOrConnect() {
        val cleaned = hostInput.trim()
        if (cleaned.isBlank()) {
            statusMessage = "Enter a valid TV IP address first."
            Toast.makeText(context, statusMessage, Toast.LENGTH_SHORT).show()
            return
        }
        if (cleaned != savedHost) {
            saveRoomHost(context, selectedRoom, cleaned)
            savedHost = cleaned
            statusMessage = "Saved TV IP $cleaned. Tap Connect or Pair again."
            return
        }
        val activeRemote = remote ?: return
        scope.launch {
            if (activeRemote.isPaired) {
                statusMessage = "Connecting to ${selectedRoom.displayName} ($savedHost)…"
                activeRemote.connect()
            } else {
                statusMessage = "Starting pairing with $savedHost — check your TV screen."
                val result = activeRemote.pair {
                    val deferred = CompletableDeferred<String?>()
                    pairingCode = ""
                    pairingRequest = deferred
                    deferred.await()
                }
                pairingRevision++
                if (result.isSuccess) {
                    statusMessage = "Paired with ${selectedRoom.displayName}. Connecting…"
                    activeRemote.connect()
                } else {
                    statusMessage = "Pairing failed: ${result.exceptionOrNull()?.message ?: "cancelled"}"
                }
            }
        }
    }

    // ---- Main Compact Non-Scrolling Single-Screen Remote ----
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(RemoteBodyTop, RemoteBodyBottom)
                )
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Top bar: Settings gear (left) | TV name + live green/red status dot (center) | Red Power (right)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularIconButton(
                    symbol = "⚙",
                    contentDesc = "TV Settings",
                    containerColor = RemoteButtonBg,
                    size = 44.dp,
                    onClick = { showSettingsSheet = true }
                )
                CircularIconButton(
                    symbol = "←",
                    contentDesc = "Back",
                    containerColor = RemoteButtonBg,
                    size = 40.dp,
                    onClick = onBack
                )
            }

            // Center TV name + live status dot (tappable to open Settings sheet)
            val statusDotColor = when (connectionState) {
                is AndroidTvState.Active -> StatusGreen
                is AndroidTvState.Connecting,
                is AndroidTvState.Reconnecting -> StatusAmber
                is AndroidTvState.Error,
                is AndroidTvState.Idle -> StatusRed
            }
            val statusSubtext = when (val st = connectionState) {
                is AndroidTvState.Active -> "Connected"
                is AndroidTvState.Connecting -> "Connecting…"
                is AndroidTvState.Reconnecting -> "Reconnecting (${st.attempt})…"
                is AndroidTvState.Error -> "Error"
                is AndroidTvState.Idle -> if (isPaired) "Disconnected" else "Not paired"
            }

            Surface(
                onClick = { showSettingsSheet = true },
                shape = RoundedCornerShape(999.dp),
                color = RemoteButtonBg.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = selectedRoom.displayName,
                            color = RemoteTextPrimary,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = statusSubtext,
                            color = RemoteTextMuted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            CircularIconButton(
                symbol = "⏻",
                contentDesc = "Power",
                containerColor = RemotePowerRed,
                size = 46.dp,
                onClick = { sendTvPower() }
            )
        }

        // 2. Media row: 5 circular buttons — Previous, Rewind, Play/Pause, Fast Forward, Next
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularIconButton(
                symbol = "⏮",
                contentDesc = "Previous",
                size = 48.dp,
                onClick = { sendTvKey(AndroidTvKey.MediaPrevious, "Previous") }
            )
            CircularIconButton(
                symbol = "⏪",
                contentDesc = "Rewind",
                size = 48.dp,
                onClick = { sendTvKey(AndroidTvKey.MediaRewind, "Rewind") }
            )
            CircularIconButton(
                symbol = "⏯",
                contentDesc = "Play or Pause",
                containerColor = RemoteButtonElevated,
                size = 52.dp,
                onClick = { sendTvKey(AndroidTvKey.MediaPlayPause, "Play/Pause") }
            )
            CircularIconButton(
                symbol = "⏩",
                contentDesc = "Fast Forward",
                size = 48.dp,
                onClick = { sendTvKey(AndroidTvKey.MediaFastForward, "Fast Forward") }
            )
            CircularIconButton(
                symbol = "⏭",
                contentDesc = "Next",
                size = 48.dp,
                onClick = { sendTvKey(AndroidTvKey.MediaNext, "Next") }
            )
        }

        // 3. Center area: HorizontalPager with 3 pages (D-Pad, Numpad, Mouse) + compact tab/Guide strip
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 216.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = pagerState.currentPage != 2,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 180.dp)
                    .fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> CircularDPadPage(
                        onUp = { sendTvKey(AndroidTvKey.DPadUp, "Up") },
                        onDown = { sendTvKey(AndroidTvKey.DPadDown, "Down") },
                        onLeft = { sendTvKey(AndroidTvKey.DPadLeft, "Left") },
                        onRight = { sendTvKey(AndroidTvKey.DPadRight, "Right") },
                        onOk = { sendTvKey(AndroidTvKey.DPadCenter, "OK") }
                    )

                    1 -> NumberPadPage(
                        onKey = { key, label ->
                            if (label == "TV") sendTvGuide() else sendTvKey(key, label)
                        }
                    )

                    else -> MouseTrackpadPage(
                        adbState = adbState,
                        host = effectiveAdbHost,
                        cursorPos = cursorPos,
                        screenSize = adbMouse?.currentScreenSize
                            ?: (AdbMouseClient.DEFAULT_SCREEN_WIDTH to AdbMouseClient.DEFAULT_SCREEN_HEIGHT),
                        pointerSpeed = pointerSpeed,
                        onConnectClick = {
                            runAdbAction("ADB Connect") { it.connect() }
                        },
                        onMoveDelta = { dx, dy ->
                            adbMouse?.moveCursorBy(dx, dy, pointerSpeed)
                        },
                        onLeftClick = {
                            runAdbAction("Left Click") { it.leftClick() }
                        },
                        onRightClickBack = {
                            runAdbAction("Right Click (Back)") { it.rightClickBack() }
                        },
                        onScroll = { scrollDown ->
                            runAdbAction("Scroll") { it.scrollVertical(scrollDown) }
                        },
                        onPointerSpeedChange = { speed ->
                            pointerSpeed = speed
                            AdbMouseManager.savePointerSpeed(context, speed)
                        },
                        onOpenFullCursorApp = ::openFullCursorApp
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 3-panel tab strip (D-Pad | Numpad | Mouse) + compact Guide button (2-step 170 → 172)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pageLabels = listOf("D-Pad", "Numpad", "Mouse")
                pageLabels.forEachIndexed { index, tabLabel ->
                    val selected = pagerState.currentPage == index
                    Surface(
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) RemoteButtonElevated else RemoteButtonBg.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) RemoteAccent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.08f)
                        )
                    ) {
                        Text(
                            text = tabLabel,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
                            color = if (selected) RemoteAccent else RemoteTextMuted,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
                Surface(
                    onClick = { sendTvGuide() },
                    shape = RoundedCornerShape(999.dp),
                    color = RemoteButtonElevated,
                    border = BorderStroke(1.dp, RemoteAccent.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = "📺 Guide",
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
                        color = RemoteTextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }

        // 4. Bottom cluster: Left VOL pill | Center 2x3 circular grid | Right CH pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(146.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left vertical pill: VOL (+ / -)
            VerticalRockerPill(
                label = "VOL",
                topSymbol = "+",
                bottomSymbol = "−",
                topContentDesc = "Volume Up",
                bottomContentDesc = "Volume Down",
                onTopClick = { sendTvKey(AndroidTvKey.VolumeUp, "Volume Up") },
                onBottomClick = { sendTvKey(AndroidTvKey.VolumeDown, "Volume Down") }
            )

            // Center 2x3 grid of circular buttons
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LabeledCircularButton(
                        symbol = "⌨",
                        label = "Keys",
                        onClick = {
                            val activeRemote = remote
                            if (activeRemote == null || !isConnected) {
                                Toast.makeText(
                                    context,
                                    "Connect to your TV first to send text.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@LabeledCircularButton
                            }
                            activeRemote.openImePrompt()
                            keyboardText = activeRemote.imePrompt.value?.value.orEmpty()
                            showKeyboardDialog = true
                        }
                    )
                    LabeledCircularButton(
                        symbol = "⌂",
                        label = "Home",
                        onClick = { sendTvKey(AndroidTvKey.Home, "Home") }
                    )
                    LabeledCircularButton(
                        symbol = when (pagerState.currentPage) {
                            0 -> "123"
                            1 -> "🖱"
                            else -> "✛"
                        },
                        label = when (pagerState.currentPage) {
                            0 -> "Pad"
                            1 -> "Mouse"
                            else -> "D-Pad"
                        },
                        highlighted = pagerState.currentPage != 0,
                        onClick = {
                            scope.launch {
                                val next = (pagerState.currentPage + 1) % 3
                                pagerState.animateScrollToPage(next)
                            }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LabeledCircularButton(
                        symbol = "🔇",
                        label = "Mute",
                        onClick = { sendTvKey(AndroidTvKey.Mute, "Mute") }
                    )
                    LabeledCircularButton(
                        symbol = "🎙",
                        label = "Mic",
                        onClick = { sendTvKey(AndroidTvKey.Search, "Voice Search") }
                    )
                    LabeledCircularButton(
                        symbol = "↩",
                        label = "Back",
                        onClick = { sendTvKey(AndroidTvKey.Back, "Back") }
                    )
                }
            }

            // Right vertical pill: CH (^ / v)
            VerticalRockerPill(
                label = "CH",
                topSymbol = "▲",
                bottomSymbol = "▼",
                topContentDesc = "Channel Up",
                bottomContentDesc = "Channel Down",
                onTopClick = { sendTvChannelStep(up = true) },
                onBottomClick = { sendTvChannelStep(up = false) }
            )
        }
    }

    // ---- Keyboard Text Input Dialog (sends text to TV via sendImeText) ----
    if (showKeyboardDialog) {
        AlertDialog(
            onDismissRequest = {
                showKeyboardDialog = false
                remote?.closeImePrompt()
            },
            title = { Text("Type on TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Focus a search or text box on your TV, then type below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = keyboardText,
                        onValueChange = { updated ->
                            keyboardText = updated
                            scope.launch {
                                remote?.sendImeText(updated)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("TV text") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            remote?.sendImeText(keyboardText)
                            remote?.sendImeEnter()
                        }
                        showKeyboardDialog = false
                        remote?.closeImePrompt()
                    }
                ) {
                    Text("Send & Enter")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            scope.launch { remote?.sendImeText(keyboardText) }
                        }
                    ) {
                        Text("Send")
                    }
                    TextButton(
                        onClick = {
                            showKeyboardDialog = false
                            remote?.closeImePrompt()
                        }
                    ) {
                        Text("Close")
                    }
                }
            }
        )
    }

    // ---- Wi-Fi TV Settings Bottom Sheet ----
    if (showSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val stateSummary = when (val st = connectionState) {
            is AndroidTvState.Active -> "Connected to ${selectedRoom.displayName} ($savedHost)"
            is AndroidTvState.Connecting -> "Connecting to $savedHost…"
            is AndroidTvState.Reconnecting -> {
                val detail = st.reason?.takeIf { it.isNotBlank() }
                if (detail != null) {
                    "Reconnecting to $savedHost (attempt ${st.attempt}): $detail"
                } else {
                    "Reconnecting to $savedHost (attempt ${st.attempt})…"
                }
            }
            is AndroidTvState.Error -> "Connection error: ${st.message}"
            is AndroidTvState.Idle -> when {
                savedHost.isBlank() -> "No TV IP address saved yet"
                isPaired -> "Paired with $savedHost (not connected)"
                else -> "Ready to pair with $savedHost"
            }
        }

        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Wi-Fi TV Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                // Room selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvRoom.entries.forEach { room ->
                        val selected = room == selectedRoom
                        if (selected) {
                            Button(
                                onClick = {
                                    selectedRoom = room
                                    saveSelectedTvRoom(context, room)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(room.displayName)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    selectedRoom = room
                                    saveSelectedTvRoom(context, room)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(room.displayName)
                            }
                        }
                    }
                }

                Text(
                    text = stateSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = hostInput,
                        onValueChange = { hostInput = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("${selectedRoom.displayName} TV IP") },
                        placeholder = { Text(DEFAULT_LIVING_ROOM_IP) },
                        singleLine = true
                    )
                    OutlinedButton(
                        onClick = {
                            val cleaned = hostInput.trim()
                            saveRoomHost(context, selectedRoom, cleaned)
                            savedHost = cleaned
                            statusMessage = if (cleaned.isBlank()) {
                                "Cleared IP for ${selectedRoom.displayName}."
                            } else {
                                "Saved IP: $cleaned"
                            }
                        },
                        enabled = hostInput.trim() != savedHost
                    ) {
                        Text("Save")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = ::startPairOrConnect,
                        modifier = Modifier.weight(1f),
                        enabled = hostInput.trim().isNotBlank() &&
                            connectionState !is AndroidTvState.Active &&
                            connectionState !is AndroidTvState.Connecting
                    ) {
                        Text(
                            when {
                                connectionState is AndroidTvState.Active -> "Connected"
                                connectionState is AndroidTvState.Connecting -> "Connecting…"
                                isPaired -> "Connect"
                                else -> "Pair TV"
                            }
                        )
                    }

                    if (connectionState is AndroidTvState.Active ||
                        connectionState is AndroidTvState.Connecting ||
                        connectionState is AndroidTvState.Reconnecting
                    ) {
                        OutlinedButton(
                            onClick = {
                                remote?.disconnect()
                                statusMessage = "Disconnected from ${selectedRoom.displayName}."
                            }
                        ) {
                            Text("Disconnect")
                        }
                    }

                    if (isPaired) {
                        OutlinedButton(
                            onClick = {
                                remote?.unpair()
                                pairingRevision++
                                statusMessage = "Forgot saved pairing for ${selectedRoom.displayName}."
                            }
                        ) {
                            Text("Forget")
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Power Key Mode (Sleep 223 / Power 26 Down+Up / Tuya IR Power)
                Text(
                    text = "Power Button Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Replaces TV_POWER (177). Automatically falls back to Tuya IR if Wi-Fi fails.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TvPowerKeyMode.entries.forEach { mode ->
                        val selected = mode == powerKeyMode
                        if (selected) {
                            Button(
                                onClick = {
                                    powerKeyMode = mode
                                    saveTvPowerKeyMode(context, mode)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    powerKeyMode = mode
                                    saveTvPowerKeyMode(context, mode)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (tuyaConfigured) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val res = TvRemoteManager.sendTuyaIrTvPower(context)
                                val msg = res.fold(
                                    onSuccess = { it },
                                    onFailure = { it.message ?: "Tuya IR Power failed." }
                                )
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Fire Tuya IR TV Power Now")
                    }
                }

                // Channel Up/Down Mode (Page 92/93 Short / Ch 166/167 Down+Up / Ch 166/167 Short)
                Text(
                    text = "Channel Up / Down Keycode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TvChannelKeyMode.entries.forEach { mode ->
                        val selected = mode == channelKeyMode
                        if (selected) {
                            Button(
                                onClick = {
                                    channelKeyMode = mode
                                    saveTvChannelKeyMode(context, mode)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    channelKeyMode = mode
                                    saveTvChannelKeyMode(context, mode)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // TV Guide / Live TV (Tuya IR Tap-to-Run Scene)
                Text(
                    text = "TV Guide (Tuya Tap-to-Run Scene)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (tvGuideMapping.isMapped) {
                        val mappedName = tvGuideMapping.tuyaSceneName.ifBlank { tvGuideMapping.tuyaSceneId }
                        "Mapped to: $mappedName (${tvGuideMapping.tuyaSceneId.take(12)}). Used by Guide, Numpad TV, and Brian voice."
                    } else if (tuyaConfigured) {
                        "Not mapped yet — auto-matches your synced Tuya scene named 'tv guide' on first press, or tap Sync below."
                    } else {
                        "Configure Tuya Cloud credentials in Brian → Settings to trigger the 'tv guide' IR scene."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isSyncingTvGuideScenes) return@OutlinedButton
                            scope.launch {
                                isSyncingTvGuideScenes = true
                                try {
                                    val res = TvRemoteManager.syncTvGuideScenes(context, overwriteExisting = false)
                                    res.onSuccess { (scenes, matched) ->
                                        discoveredTvGuideScenes = scenes
                                        tvGuideMapping = loadTvGuideSceneMapping(context)
                                        val msg = if (matched != null && matched.isMapped) {
                                            "Synced ${scenes.size} Tuya scene(s) • TV Guide → ${matched.tuyaSceneName.ifBlank { matched.tuyaSceneId }}"
                                        } else {
                                            "Synced ${scenes.size} Tuya scene(s) — pick your TV Guide scene below."
                                        }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(
                                            context,
                                            err.message ?: "Failed to sync Tuya scenes",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } finally {
                                    isSyncingTvGuideScenes = false
                                }
                            }
                        },
                        enabled = tuyaConfigured && !isSyncingTvGuideScenes,
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        if (isSyncingTvGuideScenes) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Syncing…", fontSize = 11.sp)
                        } else {
                            Text(
                                text = if (discoveredTvGuideScenes.isNotEmpty()) {
                                    "Sync Tuya (${discoveredTvGuideScenes.size})"
                                } else {
                                    "Sync Tuya Scenes"
                                },
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = { sendTvGuide() },
                        enabled = tuyaConfigured,
                        modifier = Modifier.weight(0.9f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Text("Test Guide", fontSize = 11.sp, maxLines = 1)
                    }

                    if (tvGuideMapping.isMapped) {
                        TextButton(
                            onClick = {
                                tvGuideMapping = saveTvGuideSceneMapping(context, "", "", "")
                                Toast.makeText(context, "Cleared TV Guide Tuya scene mapping.", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Text("Clear", fontSize = 11.sp, color = RemotePowerRed)
                        }
                    }
                }

                if (discoveredTvGuideScenes.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Pick synced Tuya scene for TV Guide:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        discoveredTvGuideScenes.forEach { scene ->
                            val isSelected = tvGuideMapping.tuyaSceneId == scene.id
                            Surface(
                                onClick = {
                                    tvGuideMapping = saveTvGuideSceneMapping(
                                        context = context,
                                        tuyaHomeId = scene.homeId,
                                        tuyaSceneId = scene.id,
                                        tuyaSceneName = scene.name
                                    )
                                    Toast.makeText(
                                        context,
                                        "TV Guide mapped to '${scene.name}'.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = scene.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Scene: ${scene.id} • Home: ${scene.homeId}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Text(
                                            text = "Active ✓",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // ADB Mouse (port 5555) settings & adjustable TV screen coordinates
                val adbSummary = when (val st = adbState) {
                    is AdbMouseState.Connected -> "Connected to ${st.host}:${st.port}"
                    is AdbMouseState.AwaitingAuthorization -> "Awaiting TV Authorization — allow debugging prompt on TCL TV"
                    is AdbMouseState.Connecting -> "Connecting to ${st.host}:${st.port}…"
                    is AdbMouseState.Error -> "ADB error (${st.host}:${st.port}): ${st.message}"
                    is AdbMouseState.Disconnected -> "Disconnected ($effectiveAdbHost:5555)"
                }

                Text(
                    text = "ADB Mouse (port 5555)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = adbSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = adbWidthInput,
                        onValueChange = { raw -> adbWidthInput = raw.filter { it.isDigit() }.take(4) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Width") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = adbHeightInput,
                        onValueChange = { raw -> adbHeightInput = raw.filter { it.isDigit() }.take(4) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Height") },
                        singleLine = true
                    )
                    OutlinedButton(
                        onClick = {
                            val w = adbWidthInput.toIntOrNull() ?: AdbMouseClient.DEFAULT_SCREEN_WIDTH
                            val h = adbHeightInput.toIntOrNull() ?: AdbMouseClient.DEFAULT_SCREEN_HEIGHT
                            AdbMouseManager.saveScreenSize(context, w, h)
                            adbWidthInput = w.coerceIn(320, 7680).toString()
                            adbHeightInput = h.coerceIn(240, 4320).toString()
                            Toast.makeText(context, "Saved mouse bounds ${adbWidthInput}×${adbHeightInput}", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Apply")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            adbWidthInput = "1920"
                            adbHeightInput = "1080"
                            AdbMouseManager.saveScreenSize(context, 1920, 1080)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("1080p")
                    }
                    OutlinedButton(
                        onClick = {
                            adbWidthInput = "3840"
                            adbHeightInput = "2160"
                            AdbMouseManager.saveScreenSize(context, 3840, 2160)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("4K")
                    }
                    Button(
                        onClick = {
                            if (adbState is AdbMouseState.Connected) {
                                scope.launch { adbMouse?.disconnect() }
                            } else {
                                runAdbAction("ADB Connect") { it.connect() }
                            }
                        },
                        modifier = Modifier.weight(1.3f)
                    ) {
                        Text(if (adbState is AdbMouseState.Connected) "Disconnect" else "Connect :5555")
                    }
                }
            }
        }
    }

    // ---- 6-Character Pairing Code Dialog ----
    if (pairingRequest != null) {
        AlertDialog(
            onDismissRequest = {
                pairingRequest?.complete(null)
                pairingRequest = null
            },
            title = { Text("Enter TV pairing code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "A 6-character code should now be showing on ${selectedRoom.displayName}. " +
                            "Enter it below (0–9 and A–F)."
                    )
                    OutlinedTextField(
                        value = pairingCode,
                        onValueChange = { raw ->
                            pairingCode = raw
                                .uppercase()
                                .filter { ch -> ch in '0'..'9' || ch in 'A'..'F' }
                                .take(6)
                        },
                        label = { Text("Pairing code") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pairingRequest?.complete(pairingCode)
                        pairingRequest = null
                    },
                    enabled = pairingCode.length >= 4
                ) {
                    Text("Pair")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pairingRequest?.complete(null)
                        pairingRequest = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ---- Remote Visual Components ----

@Composable
private fun CircularDPadPage(
    onUp: () -> Unit,
    onDown: () -> Unit,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onOk: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        val diameter = minOf(maxWidth, maxHeight, 248.dp)
        val okSize = diameter * 0.36f
        val arrowPadding = diameter * 0.06f

        Box(
            modifier = Modifier
                .size(diameter)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(RemoteButtonElevated, RemoteButtonBg)
                    )
                )
                .border(1.5.dp, Color.White.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            // Up
            DPadDirectionButton(
                symbol = "▲",
                contentDesc = "Up",
                onClick = onUp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = arrowPadding)
                    .size(diameter * 0.28f)
            )
            // Down
            DPadDirectionButton(
                symbol = "▼",
                contentDesc = "Down",
                onClick = onDown,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = arrowPadding)
                    .size(diameter * 0.28f)
            )
            // Left
            DPadDirectionButton(
                symbol = "◀",
                contentDesc = "Left",
                onClick = onLeft,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = arrowPadding)
                    .size(diameter * 0.28f)
            )
            // Right
            DPadDirectionButton(
                symbol = "▶",
                contentDesc = "Right",
                onClick = onRight,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = arrowPadding)
                    .size(diameter * 0.28f)
            )

            // Center OK button
            Surface(
                onClick = onOk,
                modifier = Modifier.size(okSize),
                shape = CircleShape,
                color = RemoteBodyBottom,
                border = BorderStroke(1.5.dp, RemoteAccent.copy(alpha = 0.7f)),
                shadowElevation = 4.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "OK",
                        color = RemoteAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun DPadDirectionButton(
    symbol: String,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = contentDesc
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = RemoteTextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun NumberPadPage(
    onKey: (AndroidTvKey, String) -> Unit
) {
    val rows = listOf(
        listOf(
            "1" to AndroidTvKey.Digit1,
            "2" to AndroidTvKey.Digit2,
            "3" to AndroidTvKey.Digit3
        ),
        listOf(
            "4" to AndroidTvKey.Digit4,
            "5" to AndroidTvKey.Digit5,
            "6" to AndroidTvKey.Digit6
        ),
        listOf(
            "7" to AndroidTvKey.Digit7,
            "8" to AndroidTvKey.Digit8,
            "9" to AndroidTvKey.Digit9
        ),
        listOf(
            "TV" to AndroidTvKey.TvInput,
            "0" to AndroidTvKey.Digit0,
            "Menu" to AndroidTvKey.Menu
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rowItems.forEach { (label, key) ->
                    val isUtility = label == "TV" || label == "Menu"
                    Surface(
                        onClick = { onKey(key, label) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isUtility) RemoteButtonElevated else RemoteButtonBg,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                color = if (isUtility) RemoteAccent else RemoteTextPrimary,
                                fontSize = if (isUtility) 13.sp else 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalRockerPill(
    label: String,
    topSymbol: String,
    bottomSymbol: String,
    topContentDesc: String,
    bottomContentDesc: String,
    onTopClick: () -> Unit,
    onBottomClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(56.dp)
            .fillMaxHeight(),
        shape = RoundedCornerShape(28.dp),
        color = RemoteButtonBg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .semantics {
                        role = Role.Button
                        contentDescription = topContentDesc
                    }
                    .clickable(onClick = onTopClick),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = topSymbol,
                    color = RemoteTextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = label,
                color = RemoteTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .semantics {
                        role = Role.Button
                        contentDescription = bottomContentDesc
                    }
                    .clickable(onClick = onBottomClick),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = bottomSymbol,
                    color = RemoteTextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun CircularIconButton(
    symbol: String,
    contentDesc: String,
    onClick: () -> Unit,
    size: Dp = 48.dp,
    containerColor: Color = RemoteButtonBg
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(size)
            .semantics {
                role = Role.Button
                contentDescription = contentDesc
            },
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                color = RemoteTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun LabeledCircularButton(
    symbol: String,
    label: String,
    onClick: () -> Unit,
    highlighted: Boolean = false
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                },
            shape = CircleShape,
            color = if (highlighted) RemoteButtonElevated else RemoteButtonBg,
            border = BorderStroke(
                1.dp,
                if (highlighted) RemoteAccent.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.08f)
            )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = symbol,
                    color = if (highlighted) RemoteAccent else RemoteTextPrimary,
                    fontSize = if (symbol.length > 2) 13.sp else 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Text(
            text = label,
            color = RemoteTextMuted,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun MouseTrackpadPage(
    adbState: AdbMouseState,
    host: String,
    cursorPos: Pair<Int, Int>,
    screenSize: Pair<Int, Int>,
    pointerSpeed: Float,
    onConnectClick: () -> Unit,
    onMoveDelta: (Float, Float) -> Unit,
    onLeftClick: () -> Unit,
    onRightClickBack: () -> Unit,
    onScroll: (scrollDown: Boolean) -> Unit,
    onPointerSpeedChange: (Float) -> Unit,
    onOpenFullCursorApp: () -> Unit
) {
    val dotColor = when (adbState) {
        is AdbMouseState.Connected -> StatusGreen
        is AdbMouseState.AwaitingAuthorization,
        is AdbMouseState.Connecting -> StatusAmber
        is AdbMouseState.Error,
        is AdbMouseState.Disconnected -> StatusRed
    }
    val statusText = when (adbState) {
        is AdbMouseState.Connected -> "Connected to ${adbState.host}:${adbState.port}"
        is AdbMouseState.AwaitingAuthorization -> "Awaiting TV Authorization"
        is AdbMouseState.Connecting -> "Connecting $host:5555…"
        is AdbMouseState.Error -> "ADB error — tap to retry"
        is AdbMouseState.Disconnected -> "Tap to connect $host:5555"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header: ADB connection status (left) + Open Full Cursor App button (right)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                onClick = onConnectClick,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                color = RemoteButtonBg.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = statusText,
                        color = RemoteTextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                onClick = onOpenFullCursorApp,
                shape = RoundedCornerShape(10.dp),
                color = RemoteButtonElevated,
                border = BorderStroke(1.dp, RemoteAccent.copy(alpha = 0.7f))
            ) {
                Text(
                    text = "Open Full Cursor App",
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    color = RemoteAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        // Dedicated Left Click & Right Click (Back) buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onLeftClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(12.dp),
                color = RemoteButtonBg,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Left Click",
                        color = RemoteTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Surface(
                onClick = onRightClickBack,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(12.dp),
                color = RemoteButtonBg,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Right Click (Back)",
                        color = RemoteTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Main touch-tracking pad + vertical Scroll strip on the right edge
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Large dark touch-tracking pad
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF101513))
                    .border(
                        1.dp,
                        if (adbState is AdbMouseState.Connected) RemoteAccent.copy(alpha = 0.32f)
                        else Color.White.copy(alpha = 0.1f),
                        RoundedCornerShape(16.dp)
                    )
                    .pointerInput(pointerSpeed) {
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            firstDown.consume()
                            val downTime = System.currentTimeMillis()
                            var maxPointers = 1
                            var totalDistance = 0f

                            while (true) {
                                val event = awaitPointerEvent()
                                val activeChanges = event.changes.filter { it.pressed }
                                if (event.changes.size > maxPointers) {
                                    maxPointers = event.changes.size
                                }
                                if (activeChanges.isEmpty()) {
                                    break
                                }
                                if (activeChanges.size == 1 && maxPointers == 1) {
                                    val delta = activeChanges.first().positionChange()
                                    if (delta != Offset.Zero) {
                                        totalDistance += hypot(delta.x, delta.y)
                                        onMoveDelta(delta.x, delta.y)
                                        activeChanges.first().consume()
                                    }
                                } else {
                                    activeChanges.forEach { change ->
                                        val delta = change.positionChange()
                                        totalDistance += hypot(delta.x, delta.y)
                                        change.consume()
                                    }
                                }
                            }

                            val elapsed = System.currentTimeMillis() - downTime
                            when {
                                maxPointers >= 2 && totalDistance < 48f && elapsed < 450L -> {
                                    onRightClickBack()
                                }
                                maxPointers == 1 && totalDistance < 18f && elapsed < 350L -> {
                                    onLeftClick()
                                }
                            }
                        }
                    }
            ) {
                // Live proportional crosshair indicator of tracked TV coordinates
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = screenSize.first.coerceAtLeast(1).toFloat()
                    val h = screenSize.second.coerceAtLeast(1).toFloat()
                    val cx = (cursorPos.first / w).coerceIn(0f, 1f) * size.width
                    val cy = (cursorPos.second / h).coerceIn(0f, 1f) * size.height

                    // Subtle center guide crosshair
                    drawLine(
                        color = Color.White.copy(alpha = 0.04f),
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = 1f
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.04f),
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = 1f
                    )

                    // Tracked cursor ring + center dot
                    drawCircle(
                        color = RemoteAccent.copy(alpha = 0.25f),
                        radius = 16f,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = RemoteAccent,
                        radius = 5.5f,
                        center = Offset(cx, cy)
                    )
                }

                Text(
                    text = "${cursorPos.first}, ${cursorPos.second} • Tap: Click • 2-Finger: Back",
                    color = RemoteTextMuted.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // Dedicated vertical Scroll strip on the right edge
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1A221F))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            var accumY = 0f
                            var triggeredDragScroll = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.pressed } ?: break
                                val dy = change.positionChange().y
                                change.consume()
                                accumY += dy
                                if (abs(accumY) >= 52f) {
                                    onScroll(accumY > 0f)
                                    accumY = 0f
                                    triggeredDragScroll = true
                                }
                            }

                            if (!triggeredDragScroll) {
                                val tappedLowerHalf = down.position.y >= size.height / 2f
                                onScroll(tappedLowerHalf)
                            }
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "▲",
                        color = RemoteTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "SCR",
                        color = RemoteTextMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "▼",
                        color = RemoteTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Pointer Speed slider
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Speed",
                color = RemoteTextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = pointerSpeed,
                onValueChange = onPointerSpeedChange,
                valueRange = 0.5f..4.0f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = RemoteAccent,
                    activeTrackColor = RemoteAccent,
                    inactiveTrackColor = RemoteButtonElevated
                )
            )
            Text(
                text = String.format(Locale.UK, "%.1fx", pointerSpeed),
                color = RemoteAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
