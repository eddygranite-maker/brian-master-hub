package com.example.aibutlerbrian.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.androidtv.AndroidTvDevice
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvRemote
import com.example.aibutlerbrian.androidtv.AndroidTvState
import com.example.aibutlerbrian.tv.RemoteCommand
import com.example.aibutlerbrian.tv.TvRoom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

private const val TV_PREFS_NAME = "brian_tv_remote"
private const val DEFAULT_LIVING_ROOM_IP = "192.168.0.234"

private val RemoteBodyTop = Color(0xFF25282D)
private val RemoteBodyBottom = Color(0xFF0D0F12)
private val RemoteButton = Color(0xFF34383F)
private val RemoteButtonPressed = Color(0xFF4B515B)
private val RemoteText = Color(0xFFF4F4F4)
private val RemoteMutedText = Color(0xFFAEB4BE)
private val RemoteAccent = Color(0xFFD8B35C)
private val RemotePower = Color(0xFFE24C4B)
private val RemoteConnectedDot = Color(0xFF4CAF50)
private val RemotePendingDot = Color(0xFFFFB74D)

private fun loadRoomHost(context: Context, room: TvRoom): String {
    val prefs = context.getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
    val defaultIp = if (room == TvRoom.LIVING_ROOM) DEFAULT_LIVING_ROOM_IP else ""
    return prefs.getString(hostPreferenceKey(room), defaultIp)?.trim().orEmpty()
}

private fun saveRoomHost(context: Context, room: TvRoom, host: String) {
    context.getSharedPreferences(TV_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(hostPreferenceKey(room), host.trim())
        .apply()
}

private fun hostPreferenceKey(room: TvRoom): String = "${room.name.lowercase()}_tv_ip"

private fun RemoteCommand.toAppLaunchUri(): String? = when (this) {
    RemoteCommand.NETFLIX -> "https://www.netflix.com/"
    RemoteCommand.PRIME_VIDEO -> "https://www.primevideo.com/"
    RemoteCommand.YOUTUBE -> "https://www.youtube.com/"
    RemoteCommand.BBC_IPLAYER -> "https://www.bbc.co.uk/iplayer"
    RemoteCommand.PARAMOUNT_PLUS -> "https://www.paramountplus.com/"
    else -> null
}

private fun RemoteCommand.toAndroidTvKey(): AndroidTvKey? = when (this) {
    RemoteCommand.POWER -> AndroidTvKey.TvPower
    RemoteCommand.INPUT -> AndroidTvKey.TvInput
    RemoteCommand.UP -> AndroidTvKey.DPadUp
    RemoteCommand.DOWN -> AndroidTvKey.DPadDown
    RemoteCommand.LEFT -> AndroidTvKey.DPadLeft
    RemoteCommand.RIGHT -> AndroidTvKey.DPadRight
    RemoteCommand.OK -> AndroidTvKey.DPadCenter
    RemoteCommand.BACK -> AndroidTvKey.Back
    RemoteCommand.HOME -> AndroidTvKey.Home
    RemoteCommand.MENU -> AndroidTvKey.Menu
    RemoteCommand.VOLUME_UP -> AndroidTvKey.VolumeUp
    RemoteCommand.VOLUME_DOWN -> AndroidTvKey.VolumeDown
    RemoteCommand.MUTE -> AndroidTvKey.Mute
    RemoteCommand.CHANNEL_UP -> AndroidTvKey.ChannelUp
    RemoteCommand.CHANNEL_DOWN -> AndroidTvKey.ChannelDown
    RemoteCommand.PLAY_PAUSE -> AndroidTvKey.MediaPlayPause
    RemoteCommand.REWIND -> AndroidTvKey.MediaRewind
    RemoteCommand.FAST_FORWARD -> AndroidTvKey.MediaFastForward
    RemoteCommand.NETFLIX,
    RemoteCommand.PRIME_VIDEO,
    RemoteCommand.YOUTUBE,
    RemoteCommand.BBC_IPLAYER,
    RemoteCommand.PARAMOUNT_PLUS -> null
}

@Composable
fun TvRemoteScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedRoom by rememberSaveable { mutableStateOf(TvRoom.LIVING_ROOM) }
    var savedHost by remember(selectedRoom) {
        mutableStateOf(loadRoomHost(context, selectedRoom))
    }
    var hostInput by remember(selectedRoom, savedHost) {
        mutableStateOf(savedHost)
    }
    var statusMessage by remember(selectedRoom) {
        mutableStateOf(
            if (savedHost.isBlank()) {
                "Enter your ${selectedRoom.displayName} TV IP address below to pair over Wi-Fi."
            } else {
                "Tap Pair TV or Connect TV below to control ${selectedRoom.displayName}."
            }
        )
    }
    var pairingRevision by remember { mutableIntStateOf(0) }
    var pairingRequest by remember { mutableStateOf<CompletableDeferred<String?>?>(null) }
    var pairingCode by remember { mutableStateOf("") }

    val remote = remember(selectedRoom, savedHost) {
        if (savedHost.isBlank()) {
            null
        } else {
            AndroidTvRemote(
                context = context.applicationContext,
                device = AndroidTvDevice(
                    name = selectedRoom.displayName,
                    host = savedHost
                )
            )
        }
    }

    DisposableEffect(remote) {
        onDispose {
            pairingRequest?.complete(null)
            pairingRequest = null
            remote?.disconnect()
        }
    }

    val connectionState by (remote?.state?.collectAsState()
        ?: remember { mutableStateOf<AndroidTvState>(AndroidTvState.Idle) })
    val isConnected = connectionState is AndroidTvState.Active
    val isPaired = remember(remote, pairingRevision) { remote?.isPaired == true }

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
                statusMessage = "Starting Wi-Fi pairing with $savedHost — look at your TV screen."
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
                    statusMessage = "Pairing did not finish: ${
                        result.exceptionOrNull()?.message ?: "cancelled"
                    }"
                }
            }
        }
    }

    fun send(command: RemoteCommand) {
        val activeRemote = remote
        if (activeRemote == null) {
            statusMessage = "Enter the ${selectedRoom.displayName} TV IP address below first."
            Toast.makeText(context, statusMessage, Toast.LENGTH_SHORT).show()
            return
        }
        if (!isConnected) {
            statusMessage = "Connect to ${selectedRoom.displayName} ($savedHost) first."
            Toast.makeText(context, statusMessage, Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val launchUri = command.toAppLaunchUri()
            if (launchUri != null) {
                activeRemote.launchApp(launchUri)
                statusMessage = "Launching ${command.displayName} on ${selectedRoom.displayName}."
            } else {
                val key = command.toAndroidTvKey() ?: return@launch
                activeRemote.sendKey(key)
                statusMessage = "Sent ${command.displayName} to ${selectedRoom.displayName}."
            }
        }
    }

    if (pairingRequest != null) {
        AlertDialog(
            onDismissRequest = {
                pairingRequest?.complete(null)
                pairingRequest = null
            },
            title = { Text("Enter the TV pairing code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "A 6-character code should now be showing on ${selectedRoom.displayName}. " +
                            "Enter it below (digits 0–9 and letters A–F)."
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

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = onBack) {
                    Text("Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TV Remote",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Brian Wi-Fi TV control",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            RoomSelector(
                selectedRoom = selectedRoom,
                onRoomSelected = { selectedRoom = it }
            )
        }

        item {
            RemoteControl(
                room = selectedRoom,
                connectionState = connectionState,
                onCommand = ::send
            )
        }

        item {
            ConnectionCard(
                room = selectedRoom,
                hostInput = hostInput,
                savedHost = savedHost,
                isPaired = isPaired,
                connectionState = connectionState,
                statusMessage = statusMessage,
                onHostInputChange = { hostInput = it },
                onSaveHost = {
                    val cleaned = hostInput.trim()
                    saveRoomHost(context, selectedRoom, cleaned)
                    savedHost = cleaned
                    statusMessage = if (cleaned.isBlank()) {
                        "Cleared IP address for ${selectedRoom.displayName}."
                    } else {
                        "Saved ${selectedRoom.displayName} IP: $cleaned"
                    }
                },
                onPairOrConnect = ::startPairOrConnect,
                onDisconnect = {
                    remote?.disconnect()
                    statusMessage = "Disconnected from ${selectedRoom.displayName}."
                },
                onForgetPairing = {
                    remote?.unpair()
                    pairingRevision++
                    statusMessage = "Cleared saved pairing for ${selectedRoom.displayName}."
                }
            )
        }
    }
}

@Composable
private fun RoomSelector(
    selectedRoom: TvRoom,
    onRoomSelected: (TvRoom) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TvRoom.entries.forEach { room ->
            val selected = room == selectedRoom
            if (selected) {
                Button(
                    onClick = { onRoomSelected(room) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(room.displayName)
                }
            } else {
                OutlinedButton(
                    onClick = { onRoomSelected(room) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(room.displayName)
                }
            }
        }
    }
}

@Composable
private fun RemoteControl(
    room: TvRoom,
    connectionState: AndroidTvState,
    onCommand: (RemoteCommand) -> Unit
) {
    val dotColor = when (connectionState) {
        is AndroidTvState.Active -> RemoteConnectedDot
        is AndroidTvState.Connecting,
        is AndroidTvState.Reconnecting -> RemotePendingDot
        is AndroidTvState.Error -> RemotePower
        is AndroidTvState.Idle -> RemoteMutedText.copy(alpha = 0.45f)
    }

    Column(
        modifier = Modifier
            .width(328.dp)
            .clip(RoundedCornerShape(42.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(RemoteBodyTop, RemoteBodyBottom)
                )
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(42.dp)
            )
            .padding(horizontal = 22.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RemoteCircleButton(
                label = "Power",
                symbol = "⏻",
                color = RemotePower,
                onClick = { onCommand(RemoteCommand.POWER) }
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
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
                        text = "BRIAN",
                        color = RemoteAccent,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )
                }
                Text(
                    text = if (room == TvRoom.LIVING_ROOM) "LIVING ROOM" else "BEDROOM",
                    color = RemoteMutedText,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp
                )
            }
            RemoteCircleButton(
                label = "Input",
                symbol = "INPUT",
                color = RemoteButton,
                onClick = { onCommand(RemoteCommand.INPUT) }
            )
        }

        AppShortcutRows(onCommand)
        DirectionPad(onCommand)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            RemoteRoundTextButton("BACK", "↩") { onCommand(RemoteCommand.BACK) }
            RemoteRoundTextButton("HOME", "⌂") { onCommand(RemoteCommand.HOME) }
            RemoteRoundTextButton("MENU", "☰") { onCommand(RemoteCommand.MENU) }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Rocker(
                topLabel = "+",
                middleLabel = "VOL",
                bottomLabel = "−",
                topDescription = "Volume up",
                bottomDescription = "Volume down",
                onTop = { onCommand(RemoteCommand.VOLUME_UP) },
                onBottom = { onCommand(RemoteCommand.VOLUME_DOWN) },
                modifier = Modifier.weight(1f)
            )
            RemoteTallButton(
                label = "MUTE",
                symbol = "◖",
                onClick = { onCommand(RemoteCommand.MUTE) },
                modifier = Modifier.weight(0.82f)
            )
            Rocker(
                topLabel = "+",
                middleLabel = "CH",
                bottomLabel = "−",
                topDescription = "Channel up",
                bottomDescription = "Channel down",
                onTop = { onCommand(RemoteCommand.CHANNEL_UP) },
                onBottom = { onCommand(RemoteCommand.CHANNEL_DOWN) },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            RemoteRoundTextButton("REWIND", "◀◀") { onCommand(RemoteCommand.REWIND) }
            RemoteRoundTextButton("PLAY", "▶Ⅱ") { onCommand(RemoteCommand.PLAY_PAUSE) }
            RemoteRoundTextButton("FORWARD", "▶▶") {
                onCommand(RemoteCommand.FAST_FORWARD)
            }
        }
    }
}

@Composable
private fun AppShortcutRows(onCommand: (RemoteCommand) -> Unit) {
    val firstRow = listOf(
        Triple("NETFLIX", Color(0xFFE50914), RemoteCommand.NETFLIX),
        Triple("PRIME", Color(0xFF1A98FF), RemoteCommand.PRIME_VIDEO),
        Triple("YOUTUBE", Color(0xFFFF3D34), RemoteCommand.YOUTUBE)
    )
    val secondRow = listOf(
        Triple("BBC iPLAYER", Color(0xFF8C55D8), RemoteCommand.BBC_IPLAYER),
        Triple("PARAMOUNT+", Color(0xFF0064FF), RemoteCommand.PARAMOUNT_PLUS)
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        AppShortcutRow(firstRow, onCommand)
        AppShortcutRow(secondRow, onCommand)
    }
}

@Composable
private fun AppShortcutRow(
    shortcuts: List<Triple<String, Color, RemoteCommand>>,
    onCommand: (RemoteCommand) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        shortcuts.forEach { (label, color, command) ->
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = label
                    }
                    .clickable { onCommand(command) },
                shape = RoundedCornerShape(9.dp),
                color = color.copy(alpha = 0.92f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectionPad(onCommand: (RemoteCommand) -> Unit) {
    Box(
        modifier = Modifier
            .size(206.dp)
            .clip(CircleShape)
            .background(RemoteButton)
            .border(1.dp, Color.White.copy(alpha = 0.1f), CircleShape)
    ) {
        DirectionButton(
            symbol = "▲",
            description = "Up",
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(width = 82.dp, height = 68.dp),
            onClick = { onCommand(RemoteCommand.UP) }
        )
        DirectionButton(
            symbol = "▼",
            description = "Down",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(width = 82.dp, height = 68.dp),
            onClick = { onCommand(RemoteCommand.DOWN) }
        )
        DirectionButton(
            symbol = "◀",
            description = "Left",
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(width = 68.dp, height = 82.dp),
            onClick = { onCommand(RemoteCommand.LEFT) }
        )
        DirectionButton(
            symbol = "▶",
            description = "Right",
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(width = 68.dp, height = 82.dp),
            onClick = { onCommand(RemoteCommand.RIGHT) }
        )
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .size(78.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = "OK"
                }
                .clickable { onCommand(RemoteCommand.OK) },
            shape = CircleShape,
            color = RemoteBodyBottom,
            border = androidx.compose.foundation.BorderStroke(
                2.dp,
                RemoteAccent.copy(alpha = 0.7f)
            )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "OK",
                    color = RemoteText,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun DirectionButton(
    symbol: String,
    description: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(symbol, color = RemoteMutedText, fontSize = 18.sp)
    }
}

@Composable
private fun RemoteCircleButton(
    label: String,
    symbol: String,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(48.dp)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = color,
        tonalElevation = 4.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                color = RemoteText,
                fontSize = if (symbol.length > 2) 8.sp else 21.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun RemoteRoundTextButton(
    label: String,
    symbol: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            modifier = Modifier
                .size(46.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                }
                .clickable(onClick = onClick),
            shape = CircleShape,
            color = RemoteButton
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(symbol, color = RemoteText, fontSize = 15.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = RemoteMutedText, fontSize = 8.sp)
    }
}

@Composable
private fun Rocker(
    topLabel: String,
    middleLabel: String,
    bottomLabel: String,
    topDescription: String,
    bottomDescription: String,
    onTop: () -> Unit,
    onBottom: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(RemoteButton)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(45.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = topDescription
                }
                .clickable(onClick = onTop),
            contentAlignment = Alignment.Center
        ) {
            Text(topLabel, color = RemoteText, fontSize = 22.sp)
        }
        Text(
            middleLabel,
            color = RemoteAccent,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(45.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = bottomDescription
                }
                .clickable(onClick = onBottom),
            contentAlignment = Alignment.Center
        ) {
            Text(bottomLabel, color = RemoteText, fontSize = 24.sp)
        }
    }
}

@Composable
private fun RemoteTallButton(
    label: String,
    symbol: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .aspectRatio(0.72f)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = RemoteButtonPressed
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(symbol, color = RemoteText, fontSize = 22.sp)
            Text(label, color = RemoteMutedText, fontSize = 8.sp)
        }
    }
}

@Composable
private fun ConnectionCard(
    room: TvRoom,
    hostInput: String,
    savedHost: String,
    isPaired: Boolean,
    connectionState: AndroidTvState,
    statusMessage: String,
    onHostInputChange: (String) -> Unit,
    onSaveHost: () -> Unit,
    onPairOrConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onForgetPairing: () -> Unit
) {
    val stateSummary = when (connectionState) {
        is AndroidTvState.Active -> "Connected to ${room.displayName} ($savedHost)"
        is AndroidTvState.Connecting -> "Connecting to $savedHost…"
        is AndroidTvState.Reconnecting -> {
            val detail = connectionState.reason?.takeIf { it.isNotBlank() }
            if (detail != null) {
                "Reconnecting to $savedHost (attempt ${connectionState.attempt}): $detail"
            } else {
                "Reconnecting to $savedHost (attempt ${connectionState.attempt})…"
            }
        }
        is AndroidTvState.Error -> "Connection error: ${connectionState.message}"
        is AndroidTvState.Idle -> if (savedHost.isBlank()) {
            "No TV IP address saved yet"
        } else if (isPaired) {
            "Paired with $savedHost (not connected)"
        } else {
            "Ready to pair with $savedHost"
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Wi-Fi TV connection",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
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
                    onValueChange = onHostInputChange,
                    modifier = Modifier.weight(1f),
                    label = { Text("${room.displayName} TV IP") },
                    placeholder = { Text("e.g. 192.168.0.234") },
                    singleLine = true
                )
                OutlinedButton(
                    onClick = onSaveHost,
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
                    onClick = onPairOrConnect,
                    modifier = Modifier.weight(1f),
                    enabled = hostInput.trim().isNotBlank() &&
                        connectionState !is AndroidTvState.Active &&
                        connectionState !is AndroidTvState.Connecting
                ) {
                    Text(
                        when {
                            connectionState is AndroidTvState.Active -> "Connected"
                            connectionState is AndroidTvState.Connecting -> "Connecting…"
                            isPaired -> "Connect TV"
                            else -> "Pair TV"
                        }
                    )
                }

                if (connectionState is AndroidTvState.Active ||
                    connectionState is AndroidTvState.Connecting ||
                    connectionState is AndroidTvState.Reconnecting
                ) {
                    OutlinedButton(onClick = onDisconnect) {
                        Text("Disconnect")
                    }
                } else if (isPaired) {
                    OutlinedButton(onClick = onForgetPairing) {
                        Text("Forget")
                    }
                }
            }
        }
    }
}
