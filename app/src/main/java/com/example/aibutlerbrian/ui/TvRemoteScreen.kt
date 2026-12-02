package com.example.aibutlerbrian.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvState
import com.example.aibutlerbrian.tv.TvRoom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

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

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })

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
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                onClick = { sendTvKey(AndroidTvKey.TvPower, "Power") }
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

        // 3. Center area: HorizontalPager with 2 pages (D-Pad & 3x4 Number Pad) + dot indicators
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                if (page == 0) {
                    CircularDPadPage(
                        onUp = { sendTvKey(AndroidTvKey.DPadUp, "Up") },
                        onDown = { sendTvKey(AndroidTvKey.DPadDown, "Down") },
                        onLeft = { sendTvKey(AndroidTvKey.DPadLeft, "Left") },
                        onRight = { sendTvKey(AndroidTvKey.DPadRight, "Right") },
                        onOk = { sendTvKey(AndroidTvKey.DPadCenter, "OK") }
                    )
                } else {
                    NumberPadPage(
                        onKey = { key, label -> sendTvKey(key, label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Page dot indicators
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(2) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(if (selected) 10.dp else 7.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) RemoteAccent else RemoteTextMuted.copy(alpha = 0.35f)
                            )
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            }
                    )
                }
            }
        }

        // 4. Bottom cluster: Left VOL pill | Center 2x3 circular grid | Right CH pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp),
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
                        symbol = if (pagerState.currentPage == 0) "123" else "✛",
                        label = if (pagerState.currentPage == 0) "Pad" else "D-Pad",
                        highlighted = pagerState.currentPage == 1,
                        onClick = {
                            scope.launch {
                                val next = if (pagerState.currentPage == 0) 1 else 0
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
                onTopClick = { sendTvKey(AndroidTvKey.ChannelUp, "Channel Up") },
                onBottomClick = { sendTvKey(AndroidTvKey.ChannelDown, "Channel Down") }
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
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val diameter = minOf(maxWidth, maxHeight, 250.dp).coerceAtLeast(160.dp)
        val okSize = diameter * 0.36f
        val arrowPadding = diameter * 0.08f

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
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rowItems.forEach { (label, key) ->
                    val isUtility = label == "TV" || label == "Menu"
                    Surface(
                        onClick = { onKey(key, label) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (isUtility) RemoteButtonElevated else RemoteButtonBg,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                color = if (isUtility) RemoteAccent else RemoteTextPrimary,
                                fontSize = if (isUtility) 14.sp else 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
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
